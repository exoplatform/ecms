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

import java.util.List;
import java.util.concurrent.Callable;

import javax.jcr.Node;
import javax.jcr.RepositoryException;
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
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.cms.thumbnail.ThumbnailService;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;

/**
 * The thumbnail of a node in the trash, asked for by its identifier, is served
 * to the platform administrators only (EXO-93306).
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class ThumbnailRESTServiceTest {

  private static final String                WORKSPACE = "collaboration";

  @Mock
  private RepositoryService                  repositoryService;

  @Mock
  private ThumbnailService                   thumbnailService;

  @Mock
  private NodeFinder                         nodeFinder;

  @Mock
  private LinkManager                        linkManager;

  @Mock
  private SessionProvider                    sessionProvider;

  @Mock
  private ManageableRepository               repository;

  @Mock
  private ExtendedSession                    session;

  @Mock
  private TrashService                       trashService;

  private MockedStatic<WCMCoreUtils>         wcmCoreUtils;

  private MockedStatic<DocumentSpaceGuard> documentSpaceGuard;

  private MockedStatic<SessionProviderService> sessionProviderService;

  private ThumbnailRESTService               service;

  @Before
  public void setUp() throws Exception {
    wcmCoreUtils = mockStatic(WCMCoreUtils.class);
    // No space keeps its documents inside here: the guard deciding it is a mock
    DocumentSpaceGuard guard = mock(DocumentSpaceGuard.class);
    documentSpaceGuard = mockStatic(DocumentSpaceGuard.class,
                                    invocation -> "getInstance".equals(invocation.getMethod().getName()) ? guard
                                                                                                         : invocation.callRealMethod());
    wcmCoreUtils.when(WCMCoreUtils::getUserSessionProvider).thenReturn(sessionProvider);
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(TrashService.class)).thenReturn(trashService);
    sessionProviderService = mockStatic(SessionProviderService.class);
    sessionProviderService.when(SessionProviderService::getRepository).thenReturn(repository);
    when(sessionProvider.getSession(WORKSPACE, repository)).thenReturn(session);
    service = new ThumbnailRESTService(repositoryService, thumbnailService, nodeFinder, linkManager);
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
    sessionProviderService.close();
    documentSpaceGuard.close();
    wcmCoreUtils.close();
  }

  @Test
  public void testTheThumbnailOfAnImageOutOfTheTrashIsServed() throws Exception {
    Node image = mock(Node.class);
    when(session.getNodeByIdentifier("image")).thenReturn(image);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.OK.getStatusCode(), thumbnail().getStatus());
    verify(thumbnailService).isEnableThumbnail();
  }

  @Test
  public void testTheThumbnailOfAnImageInTheTrashIsNotFoundForAUser() throws Exception {
    Node image = mock(Node.class);
    when(session.getNodeByIdentifier("image")).thenReturn(image);
    when(trashService.isInTrash(image)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), thumbnail().getStatus());
    verify(thumbnailService, never()).isEnableThumbnail();
  }

  @Test
  public void testTheThumbnailOfAnImageInTheTrashIsNotFoundWithoutIdentity() throws Exception {
    Node image = mock(Node.class);
    when(session.getNodeByIdentifier("image")).thenReturn(image);
    when(trashService.isInTrash(image)).thenReturn(true);

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), thumbnail().getStatus());
    verify(thumbnailService, never()).isEnableThumbnail();
  }

  @Test
  public void testTheThumbnailOfAnImageInTheTrashIsServedToAnAdministrator() throws Exception {
    Node image = mock(Node.class);
    when(session.getNodeByIdentifier("image")).thenReturn(image);
    when(trashService.isInTrash(image)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(administrator()));

    assertEquals(Response.Status.OK.getStatusCode(), thumbnail().getStatus());
    verify(thumbnailService).isEnableThumbnail();
  }

  @Test
  public void testTheThumbnailOfAnImageThatCannotBeTestedForTheTrashIsNotFound() throws Exception {
    Node image = mock(Node.class);
    when(session.getNodeByIdentifier("image")).thenReturn(image);
    when(trashService.isInTrash(image)).thenThrow(new RepositoryException("down"));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), thumbnail().getStatus());
    verify(thumbnailService, never()).isEnableThumbnail();
  }

  @Test
  public void testTheThumbnailOfALinkToAnImageInTheTrashIsNotFoundForAUser() throws Exception {
    Node target = mock(Node.class);
    linkTo(target);
    when(trashService.isInTrash(target)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), thumbnail().getStatus());
    verify(thumbnailService, never()).isEnableThumbnail();
  }

  @Test
  public void testTheThumbnailOfALinkToAnImageInTheTrashIsServedToAnAdministrator() throws Exception {
    Node target = mock(Node.class);
    linkTo(target);
    when(trashService.isInTrash(target)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(administrator()));

    assertEquals(Response.Status.OK.getStatusCode(), thumbnail().getStatus());
    verify(thumbnailService).isEnableThumbnail();
  }

  @Test
  public void testTheThumbnailOfALinkToAnImageOutOfTheTrashIsServed() throws Exception {
    linkTo(mock(Node.class));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.OK.getStatusCode(), thumbnail().getStatus());
    verify(thumbnailService).isEnableThumbnail();
  }

  @Test
  public void testTheThumbnailOfALinkInTheTrashToAnImageOutOfTheTrashIsNotFoundForAUser() throws Exception {
    Node link = linkTo(mock(Node.class));
    when(trashService.isInTrash(link)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), thumbnail().getStatus());
    verify(thumbnailService, never()).isEnableThumbnail();
  }

  @Test
  public void testTheThumbnailOfALinkInTheTrashToAnImageOutOfTheTrashIsServedToAnAdministrator() throws Exception {
    Node link = linkTo(mock(Node.class));
    when(trashService.isInTrash(link)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(administrator()));

    assertEquals(Response.Status.OK.getStatusCode(), thumbnail().getStatus());
    verify(thumbnailService).isEnableThumbnail();
  }

  /** The thumbnail routes of a node asked for by its path, with the status each answers. */
  private java.util.Map<String, Integer> thumbnailsByPath() throws Exception {
    java.util.Map<String, Integer> statuses = new java.util.LinkedHashMap<>();
    statuses.put("medium", statusOf(() -> service.getThumbnailImage("repository", WORKSPACE, "image.png", null)));
    statuses.put("big", statusOf(() -> service.getCoverImage("repository", WORKSPACE, "image.png", null)));
    statuses.put("large", statusOf(() -> service.getLargeImage("repository", WORKSPACE, "image.png", null)));
    statuses.put("small", statusOf(() -> service.getSmallImage("repository", WORKSPACE, "image.png", null)));
    statuses.put("custom", statusOf(() -> service.getCustomImage("size", "repository", WORKSPACE, "image.png", null)));
    return statuses;
  }

  /** The status of the original image of the node at the path of the routes. */
  private int originStatus() {
    return statusOf(() -> service.getOriginImage("repository", WORKSPACE, "image.png", null));
  }

  /** The status a route answers; a route that throws instead of answering fails the test by assertion. */
  private static int statusOf(Callable<Response> route) {
    try {
      return route.call().getStatus();
    } catch (Exception e) {
      throw new AssertionError("the route must answer, it threw " + e, e);
    }
  }

  private void assertAll(int status, java.util.Map<String, Integer> statuses) {
    statuses.forEach((route, actual) -> assertEquals("the " + route + " route", status, actual.intValue()));
  }

  /** A node the caller reads at the path of the routes. */
  private Node nodeAtItsPath(Node node) throws Exception {
    when(nodeFinder.getItem(session, "/image.png")).thenReturn(node);
    return node;
  }

  /** A link the caller reads at the path of the routes, to the given target. */
  private Node linkAtItsPathTo(Node target) throws Exception {
    Node link = nodeAtItsPath(mock(Node.class));
    when(linkManager.isLink(link)).thenReturn(true);
    when(linkManager.getTarget(link)).thenReturn(target);
    return link;
  }

  @Test
  public void testTheThumbnailsOfAnImageAskedByItsPathAreServedOutOfTheTrash() throws Exception {
    nodeAtItsPath(mock(Node.class));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertAll(Response.Status.OK.getStatusCode(), thumbnailsByPath());
    assertEquals(Response.Status.OK.getStatusCode(), originStatus());
  }

  @Test
  public void testTheThumbnailsOfAnImageInTheTrashAskedByItsPathAreNotFoundForAUser() throws Exception {
    Node image = nodeAtItsPath(mock(Node.class));
    when(trashService.isInTrash(image)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertAll(Response.Status.NOT_FOUND.getStatusCode(), thumbnailsByPath());
    verify(thumbnailService, never()).isEnableThumbnail();
  }

  @Test
  public void testTheThumbnailsOfAnImageInTheTrashAskedByItsPathAreNotFoundWithoutIdentity() throws Exception {
    Node image = nodeAtItsPath(mock(Node.class));
    when(trashService.isInTrash(image)).thenReturn(true);

    assertAll(Response.Status.NOT_FOUND.getStatusCode(), thumbnailsByPath());
  }

  @Test
  public void testTheThumbnailsOfAnImageInTheTrashAskedByItsPathAreServedToAnAdministrator() throws Exception {
    Node image = nodeAtItsPath(mock(Node.class));
    when(trashService.isInTrash(image)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(administrator()));

    assertAll(Response.Status.OK.getStatusCode(), thumbnailsByPath());
  }

  @Test
  public void testTheThumbnailsOfAnImageThatCannotBeTestedAskedByItsPathAreNotFound() throws Exception {
    Node image = nodeAtItsPath(mock(Node.class));
    when(trashService.isInTrash(image)).thenThrow(new RepositoryException("down"));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertAll(Response.Status.NOT_FOUND.getStatusCode(), thumbnailsByPath());
  }

  @Test
  public void testTheThumbnailsOfALinkToAnImageInTheTrashAskedByItsPathAreNotFoundForAUser() throws Exception {
    Node target = mock(Node.class);
    linkAtItsPathTo(target);
    when(trashService.isInTrash(target)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertAll(Response.Status.NOT_FOUND.getStatusCode(), thumbnailsByPath());
  }

  @Test
  public void testTheThumbnailsOfALinkInTheTrashAskedByItsPathAreNotFoundForAUser() throws Exception {
    Node link = linkAtItsPathTo(mock(Node.class));
    when(trashService.isInTrash(link)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertAll(Response.Status.NOT_FOUND.getStatusCode(), thumbnailsByPath());
  }

  @Test
  public void testTheThumbnailsOfAMissingNodeAskedByItsPathAreNotFound() throws Exception {
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertAll(Response.Status.NOT_FOUND.getStatusCode(), thumbnailsByPath());
  }

  @Test
  public void testTheOriginalOfAnImageInTheTrashIsNotFoundForAUser() throws Exception {
    Node image = nodeAtItsPath(mock(Node.class));
    when(trashService.isInTrash(image)).thenReturn(true);
    when(thumbnailService.isEnableThumbnail()).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), originStatus());
  }

  @Test
  public void testTheOriginalOfAnImageInTheTrashIsServedToAnAdministrator() throws Exception {
    Node image = nodeAtItsPath(mock(Node.class));
    when(trashService.isInTrash(image)).thenReturn(true);
    when(thumbnailService.isEnableThumbnail()).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(administrator()));

    assertEquals(Response.Status.OK.getStatusCode(), originStatus());
  }

  @Test
  public void testTheOriginalOfALinkToAnImageInTheTrashIsNotFoundForAUser() throws Exception {
    Node target = mock(Node.class);
    linkAtItsPathTo(target);
    when(trashService.isInTrash(target)).thenReturn(true);
    when(thumbnailService.isEnableThumbnail()).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), originStatus());
  }

  @Test
  public void testTheOriginalOfALinkInTheTrashIsNotFoundForAUser() throws Exception {
    Node link = linkAtItsPathTo(mock(Node.class));
    when(trashService.isInTrash(link)).thenReturn(true);
    when(thumbnailService.isEnableThumbnail()).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), originStatus());
  }

  @Test
  public void testTheOriginalOfAnImageThatCannotBeTestedIsNotFound() throws Exception {
    Node image = nodeAtItsPath(mock(Node.class));
    when(trashService.isInTrash(image)).thenThrow(new RepositoryException("down"));
    when(thumbnailService.isEnableThumbnail()).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), originStatus());
  }

  @Test
  public void testTheOriginalOfAMissingNodeIsNotFound() throws Exception {
    when(thumbnailService.isEnableThumbnail()).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), originStatus());
  }

  private Response thumbnail() throws Exception {
    return service.getCustomImage("size", WORKSPACE, "image", null);
  }

  /** A link the caller reads, to the given target. */
  private Node linkTo(Node target) throws Exception {
    Node link = mock(Node.class);
    when(session.getNodeByIdentifier("image")).thenReturn(link);
    when(linkManager.isLink(link)).thenReturn(true);
    when(linkManager.getTarget(link)).thenReturn(target);
    return link;
  }

  private static Identity administrator() {
    return new Identity("root", List.of(new MembershipEntry("/platform/administrators", "member")));
  }
}
