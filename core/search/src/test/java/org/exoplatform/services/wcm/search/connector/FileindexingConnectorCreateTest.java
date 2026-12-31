/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, see<http://www.gnu.org/licenses/>.
 */
package org.exoplatform.services.wcm.search.connector;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Map;

import javax.jcr.Node;

import org.exoplatform.commons.search.domain.Document;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.PropertiesParam;
import org.exoplatform.services.jcr.impl.core.NodeImpl;
import org.exoplatform.services.wcm.search.base.BaseSearchTest;

/**
 * The dates the file connector indexes, read from a file of the test
 * repository: {@code exo:dateCreated}, else {@code jcr:created}, and the
 * modification date the Documents application shows, never
 * {@code exo:lastModifiedDate} while a content date exists.
 */
public class FileindexingConnectorCreateTest extends BaseSearchTest {

  private static final long CREATED      = date(2019, Calendar.MARCH, 12);

  private static final long CONTENT_DATE = date(2021, Calendar.JUNE, 2);

  private Node              folder;

  @Override
  public void setUp() throws Exception {
    super.setUp();
    folder = session.getRootNode().addNode("indexedDatesFolder", "nt:folder");
    session.save();
  }

  @Override
  public void tearDown() throws Exception {
    if (session.getRootNode().hasNode("indexedDatesFolder")) {
      session.getRootNode().getNode("indexedDatesFolder").remove();
      session.save();
    }
    super.tearDown();
  }

  public void testIndexesTheDatesTheDocumentsApplicationShows() throws Exception {
    Node file = addFile("imported.txt");
    file.setProperty("exo:dateCreated", calendar(CREATED));
    file.getNode("jcr:content").setProperty("jcr:lastModified", calendar(CONTENT_DATE));
    file.setProperty("exo:lastModifiedDate", new GregorianCalendar());
    file.setProperty("exo:lastModifier", "mary");
    session.save();
    long nodeCreated = file.getProperty("jcr:created").getDate().getTimeInMillis();
    assertTrue(nodeCreated != CREATED);

    Map<String, String> fields = index(file);

    assertEquals(String.valueOf(CREATED), fields.get("createdDate"));
    assertEquals(String.valueOf(CONTENT_DATE), fields.get("lastUpdatedDate"));
    assertEquals("mary", fields.get("lastModifier"));
  }

  public void testWithoutDateCreatedIndexesTheNodeCreationDate() throws Exception {
    Node file = addFile("plain.txt");
    file.getNode("jcr:content").setProperty("jcr:lastModified", calendar(CONTENT_DATE));
    session.save();
    if (file.hasProperty("exo:dateCreated")) {
      file.getProperty("exo:dateCreated").remove();
      session.save();
    }
    long nodeCreated = file.getProperty("jcr:created").getDate().getTimeInMillis();

    Map<String, String> fields = index(file);

    assertEquals(String.valueOf(nodeCreated), fields.get("createdDate"));
    assertEquals(String.valueOf(CONTENT_DATE), fields.get("lastUpdatedDate"));
  }

  public void testIndexesTheLastModifierWithoutALastModifiedDate() throws Exception {
    Node file = addFile("modifierOnly.txt");
    file.setProperty("exo:lastModifier", "mary");
    session.save();
    if (file.hasProperty("exo:lastModifiedDate")) {
      file.getProperty("exo:lastModifiedDate").remove();
      session.save();
    }
    assertFalse(file.hasProperty("exo:lastModifiedDate"));

    Map<String, String> fields = index(file);

    assertEquals("mary", fields.get("lastModifier"));
  }

  /**
   * @param name the file's node name
   * @return a referenceable {@code nt:file} under the test folder, with a
   *         {@code jcr:content} dated now and the {@code exo:datetime} mixin
   *         that holds {@code exo:dateCreated}, not yet saved
   */
  private Node addFile(String name) throws Exception {
    Node file = folder.addNode(name, "nt:file");
    file.addMixin("mix:referenceable");
    if (!file.isNodeType("exo:datetime")) {
      file.addMixin("exo:datetime");
    }
    if (!file.isNodeType("exo:modify")) {
      file.addMixin("exo:modify");
    }
    Node content = file.addNode("jcr:content", "nt:resource");
    content.setProperty("jcr:mimeType", "text/plain");
    content.setProperty("jcr:lastModified", new GregorianCalendar());
    content.setProperty("jcr:data", new ByteArrayInputStream("content".getBytes(StandardCharsets.UTF_8)));
    return file;
  }

  private Map<String, String> index(Node file) throws Exception {
    Document document = connector().create(((NodeImpl) file).getIdentifier());
    // The connector logs out the system session it read with, the one this
    // test writes through: a new one is opened for the next steps
    applySystemSession();
    assertNotNull("The file is indexed", document);
    return document.getFields();
  }

  private static FileindexingConnector connector() {
    InitParams initParams = new InitParams();
    PropertiesParam constructorParams = new PropertiesParam();
    constructorParams.setName("constructor.params");
    constructorParams.setProperty("index_alias", "file_alias");
    constructorParams.setProperty("index_current", "file");
    initParams.addParameter(constructorParams);
    return new FileindexingConnector(initParams);
  }

  private static Calendar calendar(long millis) {
    Calendar calendar = new GregorianCalendar();
    calendar.setTimeInMillis(millis);
    return calendar;
  }

  private static long date(int year, int month, int day) {
    return new GregorianCalendar(year, month, day, 10, 0).getTimeInMillis();
  }
}
