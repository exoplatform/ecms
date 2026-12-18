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
package org.exoplatform.wcm.connector.collaboration;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.util.List;

import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.Value;
import javax.jcr.version.Version;
import javax.jcr.version.VersionHistory;
import javax.ws.rs.core.Response;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;

/**
 * The download of a file in the trash, asked for by its path, with or without
 * a version, is served to the platform administrators only (EXO-93306).
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class DownloadConnectorTest {

  private static final String        WORKSPACE = "collaboration";

  private static final String        PATH      = "Users/m/mary/report.pdf";

  @Mock
  private SessionProvider            sessionProvider;

  @Mock
  private ManageableRepository       repository;

  @Mock
  private Session                    session;

  @Mock
  private TrashService               trashService;

  private MockedStatic<WCMCoreUtils> wcmCoreUtils;

  private MockedStatic<DocumentSpaceGuard> documentSpaceGuard;

  private DownloadConnector          connector;

  @Before
  public void setUp() throws Exception {
    wcmCoreUtils = mockStatic(WCMCoreUtils.class);
    // No space keeps its documents inside here: the guard deciding it is a mock
    DocumentSpaceGuard guard = mock(DocumentSpaceGuard.class);
    documentSpaceGuard = mockStatic(DocumentSpaceGuard.class,
                                    invocation -> "getInstance".equals(invocation.getMethod().getName()) ? guard
                                                                                                         : invocation.callRealMethod());
    wcmCoreUtils.when(WCMCoreUtils::getUserSessionProvider).thenReturn(sessionProvider);
    wcmCoreUtils.when(WCMCoreUtils::getRepository).thenReturn(repository);
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(TrashService.class)).thenReturn(trashService);
    when(sessionProvider.getSession(WORKSPACE, repository)).thenReturn(session);
    connector = new DownloadConnector();
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
    documentSpaceGuard.close();
    wcmCoreUtils.close();
  }

  @Test
  public void testAFileOutOfTheTrashIsDownloaded() throws Exception {
    file();
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.OK.getStatusCode(), connector.download(WORKSPACE, PATH, null).getStatus());
  }

  @Test
  public void testAFileInTheTrashIsNotFoundForAUser() throws Exception {
    Node file = file();
    when(trashService.isInTrash(file)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), connector.download(WORKSPACE, PATH, null).getStatus());
    verify(file, never()).getNode("jcr:content");
  }

  @Test
  public void testAFileInTheTrashIsNotFoundWithoutIdentity() throws Exception {
    Node file = file();
    when(trashService.isInTrash(file)).thenReturn(true);

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), connector.download(WORKSPACE, PATH, null).getStatus());
    verify(file, never()).getNode("jcr:content");
  }

  @Test
  public void testAFileInTheTrashIsDownloadedByAnAdministrator() throws Exception {
    Node file = file();
    when(trashService.isInTrash(file)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(administrator()));

    assertEquals(Response.Status.OK.getStatusCode(), connector.download(WORKSPACE, PATH, null).getStatus());
  }

  @Test
  public void testAFileThatCannotBeTestedForTheTrashIsNotFound() throws Exception {
    Node file = file();
    when(trashService.isInTrash(file)).thenThrow(new RepositoryException("down"));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), connector.download(WORKSPACE, PATH, null).getStatus());
    verify(file, never()).getNode("jcr:content");
  }

  @Test
  public void testAVersionOfAFileInTheTrashIsNotFoundForAUser() throws Exception {
    Node file = file();
    when(trashService.isInTrash(file)).thenReturn(true);
    versionOf(file, "1.0");
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), connector.download(WORKSPACE, PATH, "1.0").getStatus());
    verify(file, never()).getVersionHistory();
  }

  @Test
  public void testAVersionOfAFileInTheTrashIsDownloadedByAnAdministrator() throws Exception {
    Node file = file();
    when(trashService.isInTrash(file)).thenReturn(true);
    versionOf(file, "1.0");
    ConversationState.setCurrent(new ConversationState(administrator()));

    assertEquals(Response.Status.OK.getStatusCode(), connector.download(WORKSPACE, PATH, "1.0").getStatus());
  }

  @Test
  public void testAVersionOfAFileOutOfTheTrashIsDownloaded() throws Exception {
    Node file = file();
    versionOf(file, "1.0");
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.OK.getStatusCode(), connector.download(WORKSPACE, PATH, "1.0").getStatus());
  }

  @Test
  public void testAVersionAskedForByItsOwnPathIsNotFoundWhenItsFileIsInTheTrash() throws Exception {
    Node versioned = mock(Node.class);
    when(trashService.isInTrash(versioned)).thenReturn(true);
    Node frozen = frozenVersionOf(versioned);
    when(session.getItem("/jcr:system/jcr:versionStorage/1/1.0/jcr:frozenNode")).thenReturn(frozen);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(),
                 connector.download(WORKSPACE, "jcr:system/jcr:versionStorage/1/1.0/jcr:frozenNode", null).getStatus());
    verify(frozen, never()).getNode("jcr:content");
  }

  /** The file at the path of the requests, which the caller reads. */
  private Node file() throws Exception {
    Node file = fileNode();
    when(session.getItem("/" + PATH)).thenReturn(file);
    return file;
  }

  private Node fileNode() throws Exception {
    Node content = mock(Node.class);
    Property data = mock(Property.class);
    when(data.getStream()).thenReturn(new ByteArrayInputStream(new byte[] { 1 }));
    when(content.getProperty("jcr:data")).thenReturn(data);
    Property mimeType = mock(Property.class);
    when(mimeType.getString()).thenReturn("application/pdf");
    when(content.getProperty("jcr:mimeType")).thenReturn(mimeType);
    Node file = mock(Node.class);
    when(file.getName()).thenReturn("report.pdf");
    when(file.getNode("jcr:content")).thenReturn(content);
    when(file.isNodeType("nt:file")).thenReturn(true);
    return file;
  }

  /** A version of the given file in its version history. */
  private void versionOf(Node file, String name) throws Exception {
    Node frozen = frozenVersionOf(file);
    Version version = mock(Version.class);
    when(version.getNode("jcr:frozenNode")).thenReturn(frozen);
    VersionHistory history = mock(VersionHistory.class);
    when(history.getVersion(name)).thenReturn(version);
    when(file.getVersionHistory()).thenReturn(history);
  }

  /** The frozen node of a version of the given file, which reads its own content. */
  private Node frozenVersionOf(Node file) throws Exception {
    Property versionedUuid = mock(Property.class);
    when(versionedUuid.getString()).thenReturn("versioned-uuid");
    Node frozen = fileNode();
    when(frozen.isNodeType("nt:frozenNode")).thenReturn(true);
    when(frozen.isNodeType("nt:file")).thenReturn(false);
    Value primaryType = mock(Value.class);
    when(primaryType.getString()).thenReturn("nt:file");
    Property frozenPrimaryType = mock(Property.class);
    when(frozenPrimaryType.getValue()).thenReturn(primaryType);
    when(frozen.getProperty("jcr:frozenPrimaryType")).thenReturn(frozenPrimaryType);
    when(frozen.getProperty("jcr:frozenUuid")).thenReturn(versionedUuid);
    when(frozen.getSession()).thenReturn(session);
    when(session.getNodeByUUID("versioned-uuid")).thenReturn(file);
    return frozen;
  }

  private static Identity administrator() {
    return new Identity("root", List.of(new MembershipEntry("/platform/administrators", "member")));
  }
}
