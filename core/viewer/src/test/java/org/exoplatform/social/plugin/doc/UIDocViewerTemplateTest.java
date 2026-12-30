/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package org.exoplatform.social.plugin.doc;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import javax.jcr.Node;

import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.groovyscript.GroovyTemplate;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.wcm.utils.Utils;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.wcm.connector.collaboration.OpenInOfficeConnector;
import org.exoplatform.webui.application.WebuiRequestContext;

/**
 * The box that {@code UIDocViewer.gtmpl}, shipped by the
 * {@code ecm-wcm-extension} web application, shows for a file that no viewer
 * handles.
 */
public class UIDocViewerTemplateTest {

  private static final Path   TEMPLATE      =
                                       Path.of("../../ecm-wcm-extension/src/main/webapp/groovy/social/plugin/doc/UIDocViewer.gtmpl");

  private static final String FILE_NAME     = "<span class=\"nameDoc\">report.pdf</span>";

  private static final String MESSAGE       = "<h4>File.view.label.not-viewable</h4>";

  private static final String DOWNLOAD_LINK = "href=\"/rest/contents/download/collaboration/Users/john/report.pdf\"";

  @Test
  public void boxLinksToTheFileWhenDownloadIsActivated() throws Exception {
    String box = render(true);

    assertTrue(box, box.contains(FILE_NAME));
    assertTrue(box, box.contains(MESSAGE));
    assertTrue(box, box.contains(DOWNLOAD_LINK));
  }

  @Test
  public void boxHasNoLinkToTheFileWhenDownloadIsDeactivated() throws Exception {
    String box = render(false);

    assertTrue(box, box.contains(FILE_NAME));
    assertTrue(box, box.contains(MESSAGE));
    assertFalse(box, box.contains("/contents/download/"));
  }

  private String render(boolean downloadActivated) throws Exception {
    Node file = mock(Node.class, RETURNS_DEEP_STUBS);
    when(file.getName()).thenReturn("report.pdf");
    when(file.getPath()).thenReturn("/Users/john/report.pdf");
    when(file.getSession().getWorkspace().getName()).thenReturn("collaboration");
    when(file.getNode("jcr:content").getProperty("jcr:mimeType").getString()).thenReturn("application/pdf");

    UIDocViewer viewer = mock(UIDocViewer.class);
    when(viewer.getNode()).thenReturn(file);
    when(viewer.getApplicationComponent(RepositoryService.class)).thenReturn(mock(RepositoryService.class, RETURNS_DEEP_STUBS));

    OpenInOfficeConnector openInOffice = mock(OpenInOfficeConnector.class);
    when(openInOffice.getDocumentInfos("report.pdf")).thenReturn(new String[] { "open.label", "openClass" });

    StringWriter box = new StringWriter();
    try (MockedStatic<Utils> utils = mockStatic(Utils.class);
        MockedStatic<WCMCoreUtils> services = mockStatic(WCMCoreUtils.class)) {
      utils.when(() -> Utils.getRealNode(file)).thenReturn(file);
      utils.when(() -> Utils.getTitle(file)).thenReturn("report.pdf");
      utils.when(() -> Utils.getRestContextName(any())).thenReturn("rest");
      utils.when(() -> Utils.encodePath(anyString(), anyString())).thenAnswer(invocation -> invocation.getArgument(0));
      utils.when(Utils::isDownloadDocumentActivated).thenReturn(downloadActivated);
      services.when(() -> WCMCoreUtils.getService(OpenInOfficeConnector.class)).thenReturn(openInOffice);

      new GroovyTemplate(Files.readString(TEMPLATE)).render(box, Map.of("uicomponent", viewer, "_ctx", new Context()));
    }
    return box.toString();
  }

  /** The {@code _ctx} of the template: a label is rendered as its key. */
  public static class Context {

    public WebuiRequestContext getRequestContext() {
      return mock(WebuiRequestContext.class, RETURNS_DEEP_STUBS);
    }

    public String appRes(String key) {
      return key;
    }
  }
}
