/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <gnu.org/licenses>.
 */
package org.exoplatform.wcm.connector.collaboration;

import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.jcr.Node;
import javax.ws.rs.core.Response;

import org.exoplatform.BaseConnectorTestCase;

/**
 * The node name a rename computes, on a real repository: it holds no character
 * a JCR name can't hold, each being {@code _}, and this rule doesn't change the
 * title.
 */
public class RenameConnectorNodeNameTest extends BaseConnectorTestCase {

  private static final String JSON      = "application/json";

  private static final String BASE_NODE = "nodeNames";

  /** Gives each node a test adds a name of its own. */
  private int                 nodeCount;

  @Override
  public void setUp() throws Exception {
    super.setUp();
    applyUserSession("root", "gtn", COLLABORATION_WS);
    session.getRootNode().addNode(BASE_NODE, "nt:unstructured");
    session.save();
  }

  @Override
  public void tearDown() throws Exception {
    session.refresh(false);
    if (session.getRootNode().hasNode(BASE_NODE)) {
      session.getRootNode().getNode(BASE_NODE).remove();
      session.save();
    }
    super.tearDown();
  }

  public void testCharacterAJcrNameCantHoldIsReplaced() throws Exception {
    Map<String, String> names = new LinkedHashMap<>();
    names.put("a%2Fb", "a_b");
    names.put("exo%3Areport", "exo_report");
    names.put("a%5B1%5D", "a_1_");
    names.put("a%7Cb", "a_b");
    names.put("a%2Ab", "a_b");
    names.put("a%09b", "a_b");
    names.put("a%0Ab", "a_b");
    names.put("a%0Db", "a_b");
    names.put("a%0Cb", "a_b");
    names.put("x.%2F", "x._");

    assertNodeNames(names);
  }

  public void testTabLineBreakAndFormFeedAreReplaced() throws Exception {
    assertNodeNames(Map.of("a\tb", "a_b", "a\nb", "a_b", "a\rb", "a_b", "a\fb", "a_b"));
  }

  public void testFullWidthSignKeepsItsNodeName() throws Exception {
    assertNodeNames(Map.of("报告：2020.pdf", "bao gao_2020.pdf",
                           "2024／01 report.pdf", "2024_01 report.pdf"));
  }

  public void testTitleOfDotsIsUntitled() throws Exception {
    assertNodeNames(Map.of(".", "untitled", "..", "untitled", "．．", "untitled"));
  }

  public void testTitleWithASpaceAtAnEndIsAcceptedAndItsNodeNameHasNone() throws Exception {
    assertNodeNames(Map.of("Report ", "Report", " Report.pdf", "Report.pdf"));
  }

  public void testOrdinaryTitleKeepsItsNodeName() throws Exception {
    Map<String, String> names = new LinkedHashMap<>();
    names.put("Report.pdf", "Report.pdf");
    names.put("Quarterly Report 2024.docx", "Quarterly Report 2024.docx");
    names.put("Résumé annuel.pdf", "Resume annuel.pdf");
    names.put("Été à Noël.docx", "Ete a Noel.docx");
    names.put("Über Straße.odt", "Uber Straße.odt");
    names.put("Документ.pdf", "Dokument.pdf");
    names.put("报告.pdf", "bao gao.pdf");
    names.put("C++ guide.pdf", "C guide.pdf");
    names.put("a+b.txt", "ab.txt");
    names.put("50%25 off.doc", "50% off.doc");
    names.put("x%20y.pdf", "x y.pdf");
    names.put("L'été.pdf", "L_ete.pdf");
    names.put("file.tar.gz", "file_tar.gz");
    names.put("Meeting Notes", "Meeting Notes");
    names.put("dot.ted.name.v2.final.xlsx", "dot_ted_name_v2_final.xlsx");
    names.put("q&a #1 $5.pdf", "qa 1 5.pdf");
    names.put("semi;colon {y} (z).pdf", "semicolon y z.pdf");
    names.put("Rapport n°5 – final.docx", "Rapport n5  final.docx");
    names.put("Ça coûte 3€.txt", "Ca coute 3.txt");
    names.put("Plan B = A!.pptx", "Plan B  A.pptx");
    names.put("2024-12-24 10h30, v1.csv", "2024-12-24 10h30 v1.csv");
    names.put("a".repeat(200) + ".pdf", "a".repeat(200) + ".pdf");
    names.put("UPPER Case_name-1.PDF", "UPPER Case_name-1.PDF");
    names.put("report (final) v2.pdf", "report final v2.pdf");

    assertNodeNames(names);
  }

  /**
   * Renames a file and a folder to each title and checks the node's name and
   * title, a file keeping its extension in both.
   *
   * @param names the expected node name of each title
   * @throws Exception if the repository fails
   */
  private void assertNodeNames(Map<String, String> names) throws Exception {
    for (Map.Entry<String, String> expected : names.entrySet()) {
      for (String extension : List.of(".pdf", "")) {
        String title = expected.getKey();
        Node parent = session.getRootNode().getNode(BASE_NODE).addNode("node" + nodeCount++, "nt:unstructured");
        Node node;
        if (extension.isEmpty()) {
          node = parent.addNode("original", "nt:folder");
        } else {
          node = parent.addNode("original" + extension, "nt:file");
          Node content = node.addNode("jcr:content", "nt:resource");
          content.setProperty("jcr:data", "content");
          content.setProperty("jcr:mimeType", "application/pdf");
          content.setProperty("jcr:lastModified", Calendar.getInstance());
        }
        session.save();

        Response response = new RenameConnector().rename(JSON, COLLABORATION_WS + ":" + node.getPath(), title);

        assertEquals(title, Response.Status.OK.getStatusCode(), response.getStatus());
        session.refresh(false);
        Node renamed = session.getNodeByUUID((String) response.getEntity());
        assertEquals(title, parent.getPath(), renamed.getParent().getPath());
        assertEquals(title, expected.getValue() + extension, renamed.getName());
        assertEquals(title, title + extension, renamed.getProperty("exo:title").getString());
      }
    }
  }

}
