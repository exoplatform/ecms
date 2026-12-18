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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.util.List;

import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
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
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.services.wcm.core.WCMService;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;

/**
 * The image of a node in the trash is served to the platform administrators
 * only (EXO-93306).
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class RESTImagesRendererServiceTest {

  private static final String         WORKSPACE = "collaboration";

  @Mock
  private RepositoryService           repositoryService;

  @Mock
  private SessionProviderService      sessionProviderService;

  @Mock
  private SessionProvider             sessionProvider;

  @Mock
  private ManageableRepository        repository;

  @Mock
  private Session                     session;

  @Mock
  private WCMService                  wcmService;

  @Mock
  private TrashService                trashService;

  private MockedStatic<WCMCoreUtils>  wcmCoreUtils;

  private MockedStatic<DocumentSpaceGuard> documentSpaceGuard;

  private RESTImagesRendererService   service;

  @Before
  public void setUp() throws Exception {
    wcmCoreUtils = mockStatic(WCMCoreUtils.class);
    // No space keeps its documents inside here: the guard deciding it is a mock
    DocumentSpaceGuard guard = mock(DocumentSpaceGuard.class);
    documentSpaceGuard = mockStatic(DocumentSpaceGuard.class,
                                    invocation -> "getInstance".equals(invocation.getMethod().getName()) ? guard
                                                                                                         : invocation.callRealMethod());
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(WCMService.class)).thenReturn(wcmService);
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(TrashService.class)).thenReturn(trashService);
    when(sessionProviderService.getSessionProvider(null)).thenReturn(sessionProvider);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    when(sessionProvider.getSession(WORKSPACE, repository)).thenReturn(session);
    service = new RESTImagesRendererService(repositoryService, sessionProviderService);
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
    documentSpaceGuard.close();
    wcmCoreUtils.close();
  }

  @Test
  public void testTheImageOfAFileOutOfTheTrashIsServed() throws Exception {
    Node file = imageFile();
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, "image")).thenReturn(file);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.OK.getStatusCode(), serve().getStatus());
  }

  @Test
  public void testTheImageOfAFileInTheTrashIsNotFoundForAUser() throws Exception {
    Node file = imageFile();
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, "image")).thenReturn(file);
    when(trashService.isInTrash(file)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), serve().getStatus());
    verify(file, never()).getNode("jcr:content");
  }

  @Test
  public void testTheImageOfAFileInTheTrashIsNotFoundWithoutIdentity() throws Exception {
    Node file = imageFile();
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, "image")).thenReturn(file);
    when(trashService.isInTrash(file)).thenReturn(true);

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), serve().getStatus());
    verify(file, never()).getNode("jcr:content");
  }

  @Test
  public void testTheImageOfAFileInTheTrashIsServedToAnAdministrator() throws Exception {
    Node file = imageFile();
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, "image")).thenReturn(file);
    when(trashService.isInTrash(file)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(administrator()));

    assertEquals(Response.Status.OK.getStatusCode(), serve().getStatus());
  }

  @Test
  public void testTheImageOfAFileThatCannotBeTestedForTheTrashIsNotFound() throws Exception {
    Node file = imageFile();
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, "image")).thenReturn(file);
    when(trashService.isInTrash(file)).thenThrow(new RepositoryException("down"));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), serve().getStatus());
    verify(file, never()).getNode("jcr:content");
  }

  @Test
  public void testTheImageOfAVersionedFileInTheTrashIsNotFoundForAUser() throws Exception {
    Node file = imageFile();
    Node versionedChild = versionedChildOf(file);
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, "image")).thenReturn(versionedChild);
    when(trashService.isInTrash(file)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), serve().getStatus());
    verify(file, never()).getNode("jcr:content");
  }

  @Test
  public void testTheImageOfAVersionedFileInTheTrashIsServedToAnAdministrator() throws Exception {
    Node file = imageFile();
    Node versionedChild = versionedChildOf(file);
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, "image")).thenReturn(versionedChild);
    when(trashService.isInTrash(file)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(administrator()));

    assertEquals(Response.Status.OK.getStatusCode(), serve().getStatus());
  }

  @Test
  public void testTheImageOfAVersionedFileOutOfTheTrashIsServed() throws Exception {
    Node file = imageFile();
    Node versionedChild = versionedChildOf(file);
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, "image")).thenReturn(versionedChild);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.OK.getStatusCode(), serve().getStatus());
  }

  @Test
  public void testTheImageOfAVersionOfAFileInTheTrashIsNotFoundForAUser() throws Exception {
    Node file = imageFile();
    when(trashService.isInTrash(file)).thenReturn(true);
    Node version = versionOf(file);
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, "image")).thenReturn(version);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), serve().getStatus());
    verify(version, never()).getNode("jcr:content");
  }

  @Test
  public void testTheImageOfAVersionWhoseFileCannotBeFoundIsNotFoundForAUser() throws Exception {
    Node version = versionOf(imageFile());
    when(session.getNodeByUUID("versioned-uuid")).thenThrow(new ItemNotFoundException());
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, "image")).thenReturn(version);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), serve().getStatus());
  }

  @Test
  public void testTheImageOfAVersionOfAFileInTheTrashIsServedToAnAdministrator() throws Exception {
    Node file = imageFile();
    when(trashService.isInTrash(file)).thenReturn(true);
    Node version = versionOf(file);
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, "image")).thenReturn(version);
    ConversationState.setCurrent(new ConversationState(administrator()));

    assertEquals(Response.Status.OK.getStatusCode(), serve().getStatus());
  }

  /**
   * A version of the given file, as the renderer meets it: a frozen node, which
   * lives under the version storage and holds the identifier of the node it
   * versions. It reads its own content, as a frozen file does.
   */
  private Node versionOf(Node file) throws Exception {
    Property versionedUuid = mock(Property.class);
    when(versionedUuid.getString()).thenReturn("versioned-uuid");
    Node version = mock(Node.class);
    when(version.isNodeType("nt:frozenNode")).thenReturn(true);
    when(version.getProperty("jcr:frozenUuid")).thenReturn(versionedUuid);
    when(version.getSession()).thenReturn(session);
    Node content = file.getNode("jcr:content");
    when(version.getNode("jcr:content")).thenReturn(content);
    wcmCoreUtils.when(() -> WCMCoreUtils.isNodeTypeOrFrozenType(version, NodetypeConstant.NT_FILE)).thenReturn(true);
    when(session.getNodeByUUID("versioned-uuid")).thenReturn(file);
    return version;
  }

  @Test
  public void testAPropertyOfTheNodeItIsAskedForIsServed() throws Exception {
    Node node = mock(Node.class);
    Property image = mock(Property.class);
    when(image.getStream()).thenReturn(mock(InputStream.class));
    when(node.getProperty("exo:image")).thenReturn(image);
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, "image")).thenReturn(node);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.OK.getStatusCode(), service.serveImage("repository", WORKSPACE, "image", "exo:image", null).getStatus());
  }

  @Test
  public void testAPropertyOfAnotherNodeIsNotServed() throws Exception {
    Node node = mock(Node.class);
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, "image")).thenReturn(node);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));
    for (String param : List.of("a/b", "/a", "a/b/c")) {
      Property data = mock(Property.class);
      when(data.getStream()).thenReturn(mock(InputStream.class));
      when(node.getProperty(param)).thenReturn(data);

      assertEquals(param, Response.Status.NOT_FOUND.getStatusCode(),
                   service.serveImage("repository", WORKSPACE, "image", param, null).getStatus());
    }
    verify(node, never()).getProperty(anyString());
  }

  private Response serve() {
    return service.serveImage("repository", WORKSPACE, "image", "file", null);
  }

  private Node imageFile() throws Exception {
    Node content = mock(Node.class);
    Property data = mock(Property.class);
    when(data.getStream()).thenReturn(mock(InputStream.class));
    when(content.getProperty("jcr:data")).thenReturn(data);
    Node file = mock(Node.class);
    when(file.getNode("jcr:content")).thenReturn(content);
    wcmCoreUtils.when(() -> WCMCoreUtils.isNodeTypeOrFrozenType(file, NodetypeConstant.NT_FILE)).thenReturn(true);
    return file;
  }

  /** A child of a version, whose version history is the one of the given file. */
  private Node versionedChildOf(Node file) throws Exception {
    VersionHistory history = mock(VersionHistory.class);
    when(history.getVersionableUUID()).thenReturn("versionable");
    Property childHistory = mock(Property.class);
    when(childHistory.getNode()).thenReturn(history);
    Node versionedChild = mock(Node.class);
    when(versionedChild.isNodeType("nt:versionedChild")).thenReturn(true);
    when(versionedChild.getProperty("jcr:childVersionHistory")).thenReturn(childHistory);
    when(session.getNodeByUUID("versionable")).thenReturn(file);
    return versionedChild;
  }

  private static Identity administrator() {
    return new Identity("root", List.of(new MembershipEntry("/platform/administrators", "member")));
  }
}
