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
package org.exoplatform.wcm.ext.component.document.service.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.ws.rs.core.CacheControl;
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
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.web.WebAppController;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@RunWith(MockitoJUnitRunner.Silent.class)
public class ContentViewerRESTServiceTest {

  private static final String      WORKSPACE        = "collaboration";

  private static final String      TARGET_WORKSPACE = "dms-system";

  @Mock
  private RepositoryService        repositoryService;

  @Mock
  private ManageableRepository     repository;

  @Mock
  private ExtendedSession          session;

  @Mock
  private TrashService             trashService;

  private MockedStatic<WCMCoreUtils> wcmCoreUtils;

  private ContentViewerRESTService contentViewerRESTService;

  @Before
  public void setUp() throws Exception {
    wcmCoreUtils = mockStatic(WCMCoreUtils.class);
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(TrashService.class)).thenReturn(trashService);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    RepositoryEntry repositoryEntry = mock(RepositoryEntry.class);
    when(repositoryEntry.getName()).thenReturn("repository");
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(repository.login(WORKSPACE)).thenReturn(session);
    contentViewerRESTService = new ContentViewerRESTService(mock(WebAppController.class), repositoryService);
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
    wcmCoreUtils.close();
  }

  @Test
  public void testTheContentOfADocumentInTheTrashIsNotFoundForAUser() throws Exception {
    Node node = mock(Node.class);
    when(session.getNodeByIdentifier("uuid")).thenReturn(node);
    when(trashService.isInTrash(node)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = getContent();

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(session).logout();
  }

  @Test
  public void testTheContentOfADocumentInTheTrashIsAnsweredToAnAdministrator() throws Exception {
    Node node = mock(Node.class);
    when(session.getNodeByIdentifier("uuid")).thenReturn(node);
    when(trashService.isInTrash(node)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(administrator()));

    Response response = getContent();

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    verify(trashService).isInTrash(node);
  }

  @Test
  public void testTheContentOfALinkToADocumentInTheTrashIsNotFoundForAUser() throws Exception {
    Node target = mock(Node.class);
    when(trashService.isInTrash(target)).thenReturn(true);
    ExtendedSession targetSession = linkTo(target);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = getContent();

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(targetSession).getNodeByUUID("target");
  }

  @Test
  public void testTheContentOfALinkToADocumentInTheTrashIsAnsweredToAnAdministrator() throws Exception {
    Node target = mock(Node.class);
    when(trashService.isInTrash(target)).thenReturn(true);
    linkTo(target);
    ConversationState.setCurrent(new ConversationState(administrator()));

    Response response = getContent();

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    verify(trashService).isInTrash(target);
  }

  @Test
  public void testTheContentOfADocumentThatCannotBeTestedForTheTrashIsNotFound() throws Exception {
    Node node = mock(Node.class);
    when(session.getNodeByIdentifier("uuid")).thenReturn(node);
    when(trashService.isInTrash(node)).thenThrow(new RepositoryException("down"));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = getContent();

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(session).logout();
  }

  @Test
  public void testTheContentOfALinkToADocumentThatCannotBeTestedForTheTrashIsNotFound() throws Exception {
    Node target = mock(Node.class);
    when(trashService.isInTrash(target)).thenThrow(new RepositoryException("down"));
    linkTo(target);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = getContent();

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertNoStore(response);
  }

  /** A link the caller reads, to the given target. */
  private ExtendedSession linkTo(Node target) throws Exception {
    Node link = mock(Node.class);
    when(link.isNodeType(NodetypeConstant.EXO_SYMLINK)).thenReturn(true);
    Property workspace = mock(Property.class);
    when(workspace.getString()).thenReturn(TARGET_WORKSPACE);
    when(link.getProperty(NodetypeConstant.EXO_WORKSPACE)).thenReturn(workspace);
    Property targetUuid = mock(Property.class);
    when(targetUuid.getString()).thenReturn("target");
    when(link.getProperty(NodetypeConstant.EXO_UUID)).thenReturn(targetUuid);
    when(session.getNodeByIdentifier("uuid")).thenReturn(link);
    ExtendedSession targetSession = mock(ExtendedSession.class);
    when(repository.login(TARGET_WORKSPACE)).thenReturn(targetSession);
    when(targetSession.getNodeByUUID("target")).thenReturn(target);
    return targetSession;
  }

  @Test
  public void testTheContentOfAVersionOfADocumentInTheTrashIsNotFoundForAUser() throws Exception {
    Node document = mock(Node.class);
    when(trashService.isInTrash(document)).thenReturn(true);
    Node version = versionOf(document);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = getContent();

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(version, never()).getNode(anyString());
  }

  @Test
  public void testTheContentOfAVersionWhoseDocumentCannotBeFoundIsNotFoundForAUser() throws Exception {
    versionOf(mock(Node.class));
    when(session.getNodeByUUID("versioned-uuid")).thenThrow(new ItemNotFoundException());
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), getContent().getStatus());
  }

  @Test
  public void testTheContentOfAVersionOfADocumentInTheTrashIsAnsweredToAnAdministrator() throws Exception {
    Node document = mock(Node.class);
    when(trashService.isInTrash(document)).thenReturn(true);
    versionOf(document);
    ConversationState.setCurrent(new ConversationState(administrator()));

    assertEquals(Response.Status.OK.getStatusCode(), getContent().getStatus());
  }

  /**
   * A version of the given document, as the viewer meets it: a frozen node,
   * which lives under the version storage and holds the identifier of the node
   * it versions.
   */
  private Node versionOf(Node document) throws Exception {
    Property versionedUuid = mock(Property.class);
    when(versionedUuid.getString()).thenReturn("versioned-uuid");
    Node version = mock(Node.class);
    when(version.isNodeType("nt:frozenNode")).thenReturn(true);
    when(version.getProperty("jcr:frozenUuid")).thenReturn(versionedUuid);
    when(version.getSession()).thenReturn(session);
    when(session.getNodeByUUID("versioned-uuid")).thenReturn(document);
    when(session.getNodeByIdentifier("uuid")).thenReturn(version);
    return version;
  }

  private static Identity administrator() {
    return new Identity("root", List.of(new MembershipEntry("/platform/administrators", "member")));
  }

  @Test
  public void testTheContentIsNotRenderedForAUserWhoCannotReadTheDocument() throws Exception {
    when(session.getNodeByIdentifier("uuid")).thenThrow(new AccessDeniedException());
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = getContent();

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(repository, never()).getSystemSession(any());
    verify(session).logout();
  }

  @Test
  public void testTheTargetOfALinkIsReadAsTheCaller() throws Exception {
    Node link = mock(Node.class);
    when(link.isNodeType(NodetypeConstant.EXO_SYMLINK)).thenReturn(true);
    Property workspace = mock(Property.class);
    when(workspace.getString()).thenReturn(TARGET_WORKSPACE);
    when(link.getProperty(NodetypeConstant.EXO_WORKSPACE)).thenReturn(workspace);
    Property targetUuid = mock(Property.class);
    when(targetUuid.getString()).thenReturn("target");
    when(link.getProperty(NodetypeConstant.EXO_UUID)).thenReturn(targetUuid);
    when(session.getNodeByIdentifier("uuid")).thenReturn(link);
    ExtendedSession targetSession = mock(ExtendedSession.class);
    when(repository.login(TARGET_WORKSPACE)).thenReturn(targetSession);
    when(targetSession.getNodeByUUID("target")).thenThrow(new AccessDeniedException());
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = getContent();

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(targetSession).getNodeByUUID("target");
    verify(repository, never()).getSystemSession(any());
  }

  @Test
  public void testTheAnswerForADocumentTheCallerCanReadIsKeptOutOfCachesAndTheSessionIsClosed() throws Exception {
    when(session.getNodeByIdentifier("uuid")).thenReturn(mock(Node.class));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = getContent();

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(session).logout();
  }

  @Test
  public void testTheContentOfAMissingDocumentIsNotFound() throws Exception {
    when(session.getNodeByIdentifier("uuid")).thenThrow(new ItemNotFoundException());
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = getContent();

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertNoStore(response);
  }

  @Test
  public void testAnAnonymousCallerIsAskedToSignIn() throws Exception {
    when(session.getNodeByIdentifier("uuid")).thenThrow(new AccessDeniedException());
    ConversationState.setCurrent(new ConversationState(new Identity(IdentityConstants.ANONIM)));

    Response response = getContent();

    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(repository, never()).getSystemSession(any());
  }

  @Test
  public void testACallWithoutIdentityIsRefused() throws Exception {
    Response response = getContent();

    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(repository, never()).getSystemSession(any());
  }

  @Test
  public void testTheTargetOfALinkTheCallerCanReadIsReadAsTheCaller() throws Exception {
    Node link = mock(Node.class);
    when(link.isNodeType(NodetypeConstant.EXO_SYMLINK)).thenReturn(true);
    Property workspace = mock(Property.class);
    when(workspace.getString()).thenReturn(TARGET_WORKSPACE);
    when(link.getProperty(NodetypeConstant.EXO_WORKSPACE)).thenReturn(workspace);
    Property targetUuid = mock(Property.class);
    when(targetUuid.getString()).thenReturn("target");
    when(link.getProperty(NodetypeConstant.EXO_UUID)).thenReturn(targetUuid);
    when(session.getNodeByIdentifier("uuid")).thenReturn(link);
    ExtendedSession targetSession = mock(ExtendedSession.class);
    when(repository.login(TARGET_WORKSPACE)).thenReturn(targetSession);
    when(targetSession.getNodeByUUID("target")).thenReturn(mock(Node.class));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = getContent();

    assertEquals("the target the caller can read is not refused", Response.Status.OK.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(targetSession).getNodeByUUID("target");
    verify(repository, never()).getSystemSession(any());
    verify(targetSession).logout();
  }

  @Test
  public void testTheContentIsRefusedWhenTheConversationStateHasNoIdentity() throws Exception {
    ConversationState.setCurrent(new ConversationState((Identity) null));

    Response response = getContent();

    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(repository, never()).login(any(String.class));
  }

  private static void assertNoStore(Response response) {
    CacheControl cacheControl = (CacheControl) response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL);
    assertNotNull("the answer carries a Cache-Control header", cacheControl);
    assertTrue(cacheControl.isPrivate());
    assertTrue(cacheControl.isNoStore());
  }

  private Response getContent() throws Exception {
    return contentViewerRESTService.getContent(mock(HttpServletRequest.class),
                                               mock(HttpServletResponse.class),
                                               "repository",
                                               WORKSPACE,
                                               "uuid");
  }
}
