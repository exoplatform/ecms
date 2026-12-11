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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;

import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.Session;
import javax.ws.rs.core.HttpHeaders;
import javax.ws.rs.core.Response;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;

/**
 * A file is downloaded from the caller's session, so the answer that serves it
 * tells a shared cache not to keep it (EXO-95755).
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class DownloadConnectorCacheControlTest {

  private static final String        WORKSPACE = "collaboration";

  private static final String        PATH      = "Users/m/mary/Private/report.png";

  @Mock
  private SessionProvider            sessionProvider;

  @Mock
  private ManageableRepository       repository;

  @Mock
  private Session                    session;

  @Mock
  private TrashService               trashService;

  private MockedStatic<WCMCoreUtils> wcmCoreUtils;

  private DownloadConnector          connector;

  @Before
  public void setUp() throws Exception {
    wcmCoreUtils = mockStatic(WCMCoreUtils.class);
    // no node of these tests is in the trash, whatever trash rule the connector applies
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(TrashService.class)).thenReturn(trashService);
    wcmCoreUtils.when(WCMCoreUtils::getUserSessionProvider).thenReturn(sessionProvider);
    wcmCoreUtils.when(WCMCoreUtils::getRepository).thenReturn(repository);
    when(sessionProvider.getSession(WORKSPACE, repository)).thenReturn(session);
    connector = new DownloadConnector();
  }

  @After
  public void tearDown() {
    wcmCoreUtils.close();
  }

  @Test
  public void testTheDownloadOfAFileIsPrivate() throws Exception {
    Node file = file();
    when(session.getItem("/" + PATH)).thenReturn(file);

    Response response = connector.download(WORKSPACE, PATH, null);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertEquals("private", response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL));
    assertNotNull("the file keeps its attachment name", response.getMetadata().getFirst("Content-Disposition"));
  }

  /**
   * An nt:file, named like {@link #PATH}, whose content holds image bytes.
   */
  private static Node file() throws Exception {
    Node file = mock(Node.class);
    Node content = mock(Node.class);
    Property data = mock(Property.class);
    when(data.getStream()).thenReturn(new ByteArrayInputStream(new byte[] { 1, 2, 3 }));
    Property mimeType = mock(Property.class);
    when(mimeType.getString()).thenReturn("image/png");
    when(file.getName()).thenReturn("report.png");
    when(file.isNodeType("nt:file")).thenReturn(true);
    when(file.getNode("jcr:content")).thenReturn(content);
    when(content.getProperty("jcr:data")).thenReturn(data);
    when(content.getProperty("jcr:mimeType")).thenReturn(mimeType);
    return file;
  }
}
