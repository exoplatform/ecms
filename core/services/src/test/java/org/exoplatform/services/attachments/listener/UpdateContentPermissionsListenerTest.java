/*
 * Copyright (C) 2024 eXo Platform SAS.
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
 *
*/
package org.exoplatform.services.attachments.listener;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.security.AccessControlException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.jcr.AccessDeniedException;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.storage.AttachmentStorage;
import org.exoplatform.services.attachments.utils.Utils;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentGrantOperation;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.AccessControlEntry;
import org.exoplatform.services.jcr.access.AccessControlList;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.app.ThreadLocalSessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.listener.Event;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityRegistry;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.social.core.space.model.Space;

public class UpdateContentPermissionsListenerTest {

  private static final String               WORKSPACE = "collaboration";

  private SessionProvider                   threadSessionProvider;

  private SessionProviderService            sessionProviderService;

  private RepositoryService                 repositoryService;

  private AttachmentStorage                 attachmentStorage;

  private TrashService                      trashService;

  private ManageableRepository              repository;

  private Session                           systemSession;

  private SessionProvider                   userSessionProvider;

  private ExtendedSession                   userSession;

  private IdentityRegistry                  identityRegistry;

  private UpdateContentPermissionsListener  listener;

  private MockedStatic<Utils>               utils;

  private MockedStatic<CommonsUtils>        commonsUtils;

  private MockedStatic<PortalContainer>     portalContainer;

  private MockedStatic<ExoContainerContext> exoContainerContext;

  @Before
  public void setUp() throws Exception {
    sessionProviderService = new ThreadLocalSessionProviderService();
    threadSessionProvider = sessionProviderService.getSessionProvider(null);
    sessionProviderService.setSessionProvider(null, null);
    repositoryService = mock(RepositoryService.class);
    attachmentStorage = mock(AttachmentStorage.class);
    repository = mock(ManageableRepository.class);
    RepositoryEntry repositoryEntry = new RepositoryEntry();
    repositoryEntry.setName("repository");
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    systemSession = mock(Session.class);
    // the user who changes the permissions reads every node of the tests, through a session of their own
    Identity userIdentity = new Identity("john");
    identityRegistry = mock(IdentityRegistry.class);
    when(identityRegistry.getIdentity("john")).thenReturn(userIdentity);
    userSession = mock(ExtendedSession.class);
    userSessionProvider = mock(SessionProvider.class);
    when(userSessionProvider.getSession(WORKSPACE, repository)).thenReturn(userSession);
    utils = mockStatic(Utils.class);
    commonsUtils = mockStatic(CommonsUtils.class);
    portalContainer = mockStatic(PortalContainer.class);
    exoContainerContext = mockStatic(ExoContainerContext.class);
    exoContainerContext.when(() -> ExoContainerContext.getService(SessionProviderService.class))
                       .thenReturn(sessionProviderService);
    exoContainerContext.when(() -> ExoContainerContext.getService(IdentityRegistry.class)).thenReturn(identityRegistry);
    commonsUtils.when(CommonsUtils::getRestContextName).thenReturn("rest");
    commonsUtils.when(CommonsUtils::getCurrentDomain).thenReturn("https://exoplatform.com");
    portalContainer.when(PortalContainer::getCurrentPortalContainerName).thenReturn("portal");
    utils.when(() -> Utils.getSystemSession(sessionProviderService, repositoryService)).thenReturn(systemSession);
    utils.when(() -> Utils.getCurrentWorkspace(repositoryService)).thenReturn(WORKSPACE);
    utils.when(() -> Utils.getUserSessionProvider(repositoryService, userIdentity)).thenReturn(userSessionProvider);
    trashService = mock(TrashService.class);
    // The space decisions are UpdateContentPermissionsListenerGrantTest's: here
    // every grant is allowed
    DocumentGrantOperation grantOperation = mock(DocumentGrantOperation.class);
    when(grantOperation.canGrant(any(), anyString())).thenReturn(true);
    DocumentSpaceGuard documentSpaceGuard = mock(DocumentSpaceGuard.class);
    when(documentSpaceGuard.newGrantOperation(any(), anyString())).thenReturn(grantOperation);
    listener = new UpdateContentPermissionsListener(repositoryService, attachmentStorage, trashService) {
      @Override
      protected DocumentSpaceGuard getDocumentSpaceGuard() {
        return documentSpaceGuard;
      }
    };
  }

  @After
  public void tearDown() {
    sessionProviderService.setSessionProvider(null, threadSessionProvider);
    utils.close();
    commonsUtils.close();
    portalContainer.close();
    exoContainerContext.close();
  }

  @Test
  public void testUpdateAttachmentsAndContentImagesPermissions() throws Exception {
    Space space = new Space();
    space.setGroupId("/spaces/test");
    ExtendedNode attachmentNode = nodeWithAccessList();
    when(attachmentNode.getPath()).thenReturn("/Groups/spaces/test/Documents/attachment");
    when(systemSession.getNodeByUUID("123")).thenReturn(attachmentNode);
    ExtendedNode uuidImageNode = nodeWithAccessList();
    when(uuidImageNode.getPath()).thenReturn("/Groups/spaces/test/Documents/uuidImage");
    when(systemSession.getNodeByUUID("123456")).thenReturn(uuidImageNode);
    ExtendedNode pathImageNode = nodeWithAccessList();
    when(pathImageNode.getPath()).thenReturn("/Groups/spaces/test/testimage");
    // a node accepts the mixin once, as a real one does
    when(pathImageNode.canAddMixin(NodetypeConstant.EXO_PRIVILEGEABLE)).thenReturn(true, false);
    when(systemSession.getItem("/Groups/spaces/test/testimage")).thenReturn(pathImageNode);
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_PAGE_VERSIONS")).thenReturn(List.of(attachment("123")));

    listener.onEvent(new Event<>("content.update.permissions",
                                 null,
                                 Map.of("user",
                                        "john",
                                        "entityId",
                                        "1",
                                        "entityType",
                                        "WIKI_PAGE_VERSIONS",
                                        "audience",
                                        "all",
                                        "spaces",
                                        List.of(space),
                                        "content",
                                        "test <p> <img src=\"/portal/rest/images/repository/collaboration/123456\">"
                                            + "<img src=\"https://exoplatform.com/portal/rest/jcr/repository/collaboration/Groups/spaces/test/testimage\">")));

    for (ExtendedNode node : List.of(attachmentNode, uuidImageNode, pathImageNode)) {
      verify(node).setPermission("*:/spaces/test", new String[] { PermissionType.READ });
      verify(node).setPermission("any", new String[] { PermissionType.READ });
      verify(node, times(2)).save();
    }
    verify(pathImageNode).addMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
  }

  @Test
  public void testKeepAllUsersPermissionWhenAudienceIsMissing() throws Exception {
    Space space = new Space();
    space.setGroupId("/spaces/test");
    ExtendedNode firstNode = nodeWithAccessList();
    when(firstNode.getPath()).thenReturn("/Groups/spaces/test/Documents/first");
    when(systemSession.getNodeByUUID("123")).thenReturn(firstNode);
    ExtendedNode secondNode = nodeWithAccessList();
    when(secondNode.getPath()).thenReturn("/Groups/spaces/test/Documents/second");
    when(systemSession.getNodeByUUID("456")).thenReturn(secondNode);
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_DRAFT_PAGES")).thenReturn(List.of(attachment("123"),
                                                                                                attachment("456")));

    listener.onEvent(new Event<>("content.update.permissions",
                                 null,
                                 Map.of("user", "john", "entityId", "1", "entityType", "WIKI_DRAFT_PAGES", "spaces", List.of(space))));

    for (ExtendedNode node : List.of(firstNode, secondNode)) {
      verify(node).setPermission("*:/spaces/test", new String[] { PermissionType.READ });
      verify(node, never()).setPermission("any", new String[] { PermissionType.READ });
      verify(node, never()).removePermission("any", PermissionType.READ);
      verify(node).save();
    }
  }

  @Test
  public void testRemoveAnyPermissionWhenAudienceIsSpace() throws Exception {
    ExtendedNode node = nodeWithAccessList(new AccessControlEntry("any", PermissionType.READ));
    when(node.getPath()).thenReturn("/Groups/spaces/test/Documents/first");
    when(systemSession.getNodeByUUID("123")).thenReturn(node);
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_PAGE_VERSIONS")).thenReturn(List.of(attachment("123")));

    listener.onEvent(new Event<>("content.update.permissions",
                                 null,
                                 Map.of("user", "john", "entityId", "1", "entityType", "WIKI_PAGE_VERSIONS", "audience", "space")));

    verify(node).removePermission("any", PermissionType.READ);
    verify(node, never()).setPermission("any", new String[] { PermissionType.READ });
  }

  @Test
  public void testATrashedDocumentIsGivenNoAccessAndKeepsItForItsRestore() throws Exception {
    ExtendedNode trashedNode = trashedNode("123", true);
    when(trashedNode.canAddMixin(NodetypeConstant.EXO_PRIVILEGEABLE)).thenReturn(true);

    listener.onEvent(new Event<>("content.update.permissions", null, spaceAndAudienceData("all")));

    verify(trashedNode, never()).addMixin(anyString());
    verify(trashedNode, never()).setPermission(anyString(), any(String[].class));
    verify(trashedNode, never()).removePermission(anyString(), anyString());
    verify(trashService).keepReadAccess(trashedNode, "*:/spaces/test");
    verify(trashService).keepReadAccess(trashedNode, "any");
    verify(trashService, never()).dropReadAccess(any(), anyString());
    verify(trashedNode).save();
  }

  @Test
  public void testATrashedDocumentWithPermissionsOfItsOwnLosesTheAllUsersAccess() throws Exception {
    ExtendedNode trashedNode = trashedNode("123", true);

    listener.onEvent(new Event<>("content.update.permissions", null, spaceAndAudienceData("space")));

    verify(trashedNode).removePermission("any", PermissionType.READ);
    verify(trashService).dropReadAccess(trashedNode, "any");
    verify(trashService, never()).keepReadAccess(trashedNode, "any");
    verify(trashService).keepReadAccess(trashedNode, "*:/spaces/test");
    verify(trashedNode).save();
    verify(trashedNode, never()).setPermission(anyString(), any(String[].class));
  }

  @Test
  public void testATrashedDocumentWithoutPermissionsOfItsOwnOnlyLosesTheAllUsersAccessKeptForItsRestore() throws Exception {
    ExtendedNode trashedNode = trashedNode("123", false);

    listener.onEvent(new Event<>("content.update.permissions", null, spaceAndAudienceData("space")));

    verify(trashedNode, never()).removePermission(anyString(), anyString());
    verify(trashedNode, never()).setPermission(anyString(), any(String[].class));
    verify(trashService).dropReadAccess(trashedNode, "any");
    verify(trashService).keepReadAccess(trashedNode, "*:/spaces/test");
  }

  @Test
  public void testATrashedDocumentKeepsItsAllUsersAccessWhenNoAudienceIsGiven() throws Exception {
    ExtendedNode trashedNode = trashedNode("123", true);

    listener.onEvent(new Event<>("content.update.permissions", null, spaceAndAudienceData(null)));

    verify(trashedNode, never()).removePermission(anyString(), anyString());
    verify(trashService, never()).dropReadAccess(any(), anyString());
    verify(trashService, never()).keepReadAccess(trashedNode, "any");
    verify(trashService).keepReadAccess(trashedNode, "*:/spaces/test");
  }
  @Test
  public void testATrashedDocumentKeepsNoAllUsersAccessForItsRestoreWhenTheUserCannotChangeItsPermissions() throws Exception {
    ExtendedNode trashedNode = trashedNode("123", true);
    ExtendedNode userNode = (ExtendedNode) userSession.getNodeByIdentifier(trashedNode.getIdentifier());
    doThrow(new AccessControlException("denied")).when(userNode).checkPermission(PermissionType.CHANGE_PERMISSION);

    listener.onEvent(new Event<>("content.update.permissions", null, spaceAndAudienceData("all")));

    verify(userNode).checkPermission(PermissionType.CHANGE_PERMISSION);
    verify(trashService, never()).keepReadAccess(trashedNode, "any");
    verify(trashService).keepReadAccess(trashedNode, "*:/spaces/test");
  }

  @Test
  public void testATrashedDocumentKeepsItsAllUsersAccessWhenTheUserCannotChangeItsPermissions() throws Exception {
    ExtendedNode trashedNode = trashedNode("123", true);
    ExtendedNode userNode = (ExtendedNode) userSession.getNodeByIdentifier(trashedNode.getIdentifier());
    doThrow(new AccessControlException("denied")).when(userNode).checkPermission(PermissionType.CHANGE_PERMISSION);

    listener.onEvent(new Event<>("content.update.permissions", null, spaceAndAudienceData("space")));

    verify(userNode).checkPermission(PermissionType.CHANGE_PERMISSION);
    verify(trashService, never()).dropReadAccess(any(), anyString());
    verify(trashedNode, never()).removePermission(anyString(), anyString());
    verify(trashService).keepReadAccess(trashedNode, "*:/spaces/test");
  }

  @Test
  public void testATrashedDocumentTheUserCannotReadIsLeftAsItIs() throws Exception {
    ExtendedNode trashedNode = trashedNode("123", true);
    when(userSession.getNodeByIdentifier(trashedNode.getIdentifier())).thenThrow(new AccessDeniedException("denied"));

    listener.onEvent(new Event<>("content.update.permissions", null, spaceAndAudienceData("all")));

    verifyNoInteractions(trashService);
    verify(trashedNode, never()).save();
  }

  @Test
  public void testUpdatePermissionsWithSystemProviderAndRestoreCallerOne() throws Exception {
    SessionProvider callerProvider = SessionProvider.createAnonimProvider();
    sessionProviderService.setSessionProvider(null, callerProvider);
    List<SessionProvider> providersDuringUpdate = new ArrayList<>();
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_DRAFT_PAGES")).thenAnswer(invocation -> {
      providersDuringUpdate.add(sessionProviderService.getSessionProvider(null));
      return List.of();
    });

    listener.onEvent(new Event<>("content.update.permissions", null, eventData()));

    assertEquals(1, providersDuringUpdate.size());
    SessionProvider updateProvider = providersDuringUpdate.get(0);
    assertNotSame(callerProvider, updateProvider);
    assertSame(callerProvider, sessionProviderService.getSessionProvider(null));
    assertTrue("the provider used for the update is closed", isClosed(updateProvider));
    assertFalse("the caller's provider stays open", isClosed(callerProvider));
  }

  @Test
  public void testUpdatePermissionsUsesSystemRights() throws Exception {
    SessionProvider callerProvider = mock(SessionProvider.class);
    when(callerProvider.getSession(WORKSPACE, repository)).thenReturn(mock(ExtendedSession.class));
    sessionProviderService.setSessionProvider(null, callerProvider);
    ExtendedSession repositorySystemSession = mock(ExtendedSession.class);
    when(repository.getSystemSession(WORKSPACE)).thenReturn(repositorySystemSession);
    List<Object> sessionsDuringUpdate = new ArrayList<>();
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_DRAFT_PAGES")).thenAnswer(invocation -> {
      sessionsDuringUpdate.add(sessionProviderService.getSessionProvider(null).getSession(WORKSPACE, repository));
      return List.of();
    });

    listener.onEvent(new Event<>("content.update.permissions", null, eventData()));

    assertEquals(List.of(repositorySystemSession), sessionsDuringUpdate);
  }

  @Test
  public void testRestoreCallerProviderWhenUpdateFails() throws Exception {
    SessionProvider callerProvider = SessionProvider.createAnonimProvider();
    sessionProviderService.setSessionProvider(null, callerProvider);
    List<SessionProvider> providersDuringUpdate = new ArrayList<>();
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_DRAFT_PAGES")).thenAnswer(invocation -> {
      providersDuringUpdate.add(sessionProviderService.getSessionProvider(null));
      return List.of(attachment("123"));
    });
    ExtendedNode node = nodeWithAccessList(new AccessControlEntry("any", PermissionType.READ));
    when(node.getPath()).thenReturn("/Groups/spaces/test/Documents/first");
    doThrow(new RepositoryException("node failure")).when(node).save();
    when(systemSession.getNodeByUUID("123")).thenReturn(node);

    assertThrows(RepositoryException.class,
                 () -> listener.onEvent(new Event<>("content.update.permissions", null, eventData())));

    assertSame(callerProvider, sessionProviderService.getSessionProvider(null));
    assertEquals(1, providersDuringUpdate.size());
    assertTrue("the provider used for the update is closed", isClosed(providersDuringUpdate.get(0)));
    verify(userSessionProvider).close();
  }

  @Test
  public void testTheUserSessionProviderIsClosedAndTheCallerOneKept() throws Exception {
    SessionProvider callerProvider = SessionProvider.createAnonimProvider();
    sessionProviderService.setSessionProvider(null, callerProvider);
    ExtendedNode node = nodeWithAccessList(new AccessControlEntry("any", PermissionType.READ));
    when(node.getPath()).thenReturn("/Groups/spaces/test/Documents/first");
    when(systemSession.getNodeByUUID("123")).thenReturn(node);
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_DRAFT_PAGES")).thenReturn(List.of(attachment("123")));

    listener.onEvent(new Event<>("content.update.permissions", null, eventData()));

    verify(node).removePermission("any", PermissionType.READ);
    verify(userSessionProvider).close();
    assertSame(callerProvider, sessionProviderService.getSessionProvider(null));
  }

  @Test
  public void testAllUsersReadRightIsKeptWhenTheUserCannotChangeThePermissions() throws Exception {
    ExtendedNode node = nodeWithAccessList(new AccessControlEntry("any", PermissionType.READ));
    when(node.getPath()).thenReturn("/Groups/spaces/test/Documents/first");
    ExtendedNode userNode = (ExtendedNode) userSession.getNodeByIdentifier(node.getIdentifier());
    doThrow(new AccessControlException("denied")).when(userNode).checkPermission(PermissionType.CHANGE_PERMISSION);
    when(systemSession.getNodeByUUID("123")).thenReturn(node);
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_DRAFT_PAGES")).thenReturn(List.of(attachment("123")));

    listener.onEvent(new Event<>("content.update.permissions", null, eventData()));

    verify(userNode).checkPermission(PermissionType.CHANGE_PERMISSION);
    verify(node, never()).removePermission(any(), any());
    verify(node, never()).save();
  }

  @Test
  public void testAllUsersReadRightIsKeptWhenTheRightToChangeThePermissionsCannotBeChecked() throws Exception {
    ExtendedNode node = nodeWithAccessList(new AccessControlEntry("any", PermissionType.READ));
    when(node.getPath()).thenReturn("/Groups/spaces/test/Documents/first");
    // the node is read once to see it, then fails when the right is checked
    when(userSession.getNodeByIdentifier(node.getIdentifier())).thenReturn(mock(ExtendedNode.class))
                                                               .thenThrow(new RepositoryException("session failure"));
    when(systemSession.getNodeByUUID("123")).thenReturn(node);
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_DRAFT_PAGES")).thenReturn(List.of(attachment("123")));

    listener.onEvent(new Event<>("content.update.permissions", null, eventData()));

    verify(node, never()).removePermission(any(), any());
    verify(node, never()).save();
  }

  @Test
  public void testAllUsersReadRightIsGivenWhenTheUserCanChangeThePermissions() throws Exception {
    ExtendedNode node = nodeWithAccessList();
    when(node.getPath()).thenReturn("/Groups/spaces/test/Documents/first");
    ExtendedNode userNode = (ExtendedNode) userSession.getNodeByIdentifier(node.getIdentifier());
    when(systemSession.getNodeByUUID("123")).thenReturn(node);
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_PAGE_VERSIONS")).thenReturn(List.of(attachment("123")));

    listener.onEvent(new Event<>("content.update.permissions",
                                 null,
                                 Map.of("user", "john", "entityId", "1", "entityType", "WIKI_PAGE_VERSIONS", "audience", "all")));

    verify(userNode).checkPermission(PermissionType.CHANGE_PERMISSION);
    verify(node).setPermission("any", new String[] { PermissionType.READ });
    verify(node).save();
  }

  @Test
  public void testAllUsersReadRightIsNotGivenWhenTheUserCannotChangeThePermissions() throws Exception {
    ExtendedNode node = nodeWithAccessList();
    when(node.getPath()).thenReturn("/Groups/spaces/test/Documents/first");
    ExtendedNode userNode = (ExtendedNode) userSession.getNodeByIdentifier(node.getIdentifier());
    doThrow(new AccessControlException("denied")).when(userNode).checkPermission(PermissionType.CHANGE_PERMISSION);
    when(systemSession.getNodeByUUID("123")).thenReturn(node);
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_PAGE_VERSIONS")).thenReturn(List.of(attachment("123")));

    listener.onEvent(new Event<>("content.update.permissions",
                                 null,
                                 Map.of("user", "john", "entityId", "1", "entityType", "WIKI_PAGE_VERSIONS", "audience", "all")));

    verify(userNode).checkPermission(PermissionType.CHANGE_PERMISSION);
    verify(node, never()).setPermission(any(), any());
    verify(node, never()).save();
  }

  @Test
  public void testAllUsersReadRightIsNotGivenWhenTheRightToChangeThePermissionsCannotBeChecked() throws Exception {
    ExtendedNode node = nodeWithAccessList();
    when(node.getPath()).thenReturn("/Groups/spaces/test/Documents/first");
    // the node is read once to see it, then fails when the right is checked
    when(userSession.getNodeByIdentifier(node.getIdentifier())).thenReturn(mock(ExtendedNode.class))
                                                               .thenThrow(new RepositoryException("session failure"));
    when(systemSession.getNodeByUUID("123")).thenReturn(node);
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_PAGE_VERSIONS")).thenReturn(List.of(attachment("123")));

    listener.onEvent(new Event<>("content.update.permissions",
                                 null,
                                 Map.of("user", "john", "entityId", "1", "entityType", "WIKI_PAGE_VERSIONS", "audience", "all")));

    verify(node, never()).setPermission(any(), any());
    verify(node, never()).save();
  }

  @Test
  public void testNothingChangesWhenNoIdentityCanBeBuiltForTheUser() throws Exception {
    Authenticator authenticator = mock(Authenticator.class);
    when(authenticator.createIdentity("ghost")).thenThrow(new IllegalStateException("no identity"));
    exoContainerContext.when(() -> ExoContainerContext.getService(Authenticator.class)).thenReturn(authenticator);
    ExtendedNode node = nodeWithAccessList(new AccessControlEntry("any", PermissionType.READ));
    when(node.getPath()).thenReturn("/Groups/spaces/test/Documents/first");
    when(systemSession.getNodeByUUID("123")).thenReturn(node);
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_DRAFT_PAGES")).thenReturn(List.of(attachment("123")));

    listener.onEvent(new Event<>("content.update.permissions",
                                 null,
                                 Map.of("user", "ghost", "entityId", "1", "entityType", "WIKI_DRAFT_PAGES", "audience", "space")));

    verify(node, never()).removePermission(any(), any());
    verify(node, never()).save();
    utils.verify(() -> Utils.getUserSessionProvider(any(), any()), never());
  }

  @Test
  public void testRestoreNoProviderWhenCallerHadNone() throws Exception {
    List<SessionProvider> providersDuringUpdate = new ArrayList<>();
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_DRAFT_PAGES")).thenAnswer(invocation -> {
      providersDuringUpdate.add(sessionProviderService.getSessionProvider(null));
      return List.of();
    });

    listener.onEvent(new Event<>("content.update.permissions", null, eventData()));

    assertEquals(1, providersDuringUpdate.size());
    assertNotNull(providersDuringUpdate.get(0));
    assertNull(sessionProviderService.getSessionProvider(null));
  }

  private Map<String, Object> eventData() {
    return Map.of("user", "john", "entityId", "1", "entityType", "WIKI_DRAFT_PAGES", "audience", "space", "spaces", List.of());
  }

  /**
   * An article of the space /spaces/test, published to the given audience,
   * whose attachment is the node 123
   */
  private Map<String, Object> spaceAndAudienceData(String audience) throws Exception {
    when(attachmentStorage.getAttachmentsByEntity(1L, "WIKI_PAGE_VERSIONS")).thenReturn(List.of(attachment("123")));
    Space space = new Space();
    space.setGroupId("/spaces/test");
    Map<String, Object> data = new HashMap<>();
    data.put("user", "john");
    data.put("entityId", "1");
    data.put("entityType", "WIKI_PAGE_VERSIONS");
    data.put("spaces", List.of(space));
    data.put("audience", audience);
    return data;
  }

  private ExtendedNode trashedNode(String uuid, boolean hasPermissionsOfItsOwn) throws Exception {
    ExtendedNode node = nodeWithAccessList();
    when(node.getPath()).thenReturn("/Trash/Groups/spaces/test/attachment");
    when(node.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)).thenReturn(hasPermissionsOfItsOwn);
    when(systemSession.getNodeByUUID(uuid)).thenReturn(node);
    when(trashService.isInTrash(node)).thenReturn(true);
    return node;
  }

  /**
   * {@link SessionProvider#getSession} checks that its provider is open before
   * anything else: only a closed provider throws this exception and message.
   */
  private boolean isClosed(SessionProvider sessionProvider) {
    try {
      sessionProvider.getSession(WORKSPACE, repository);
      return false;
    } catch (IllegalStateException e) {
      return "Session provider already closed".equals(e.getMessage());
    } catch (Exception e) {
      return false;
    }
  }

  private Attachment attachment(String id) {
    Attachment attachment = new Attachment();
    attachment.setId(id);
    return attachment;
  }

  /**
   * A node of the system session that the user's own session reads, and holds
   * the right to change the permissions of: its checkPermission does not throw.
   */
  private ExtendedNode nodeWithAccessList(AccessControlEntry... entries) throws Exception {
    ExtendedNode node = mock(ExtendedNode.class);
    when(node.getACL()).thenReturn(new AccessControlList("root", new ArrayList<>(List.of(entries))));
    String identifier = UUID.randomUUID().toString();
    when(node.getIdentifier()).thenReturn(identifier);
    when(userSession.getNodeByIdentifier(identifier)).thenReturn(mock(ExtendedNode.class));
    return node;
  }
}
