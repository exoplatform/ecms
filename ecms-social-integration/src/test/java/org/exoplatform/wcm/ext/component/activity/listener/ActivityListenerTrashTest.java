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
 *
*/
package org.exoplatform.wcm.ext.component.activity.listener;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.jcr.AccessDeniedException;
import javax.jcr.Property;
import javax.jcr.Session;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;

import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentGrantOperation;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.AccessControlList;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.organization.MembershipHandler;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.impl.MembershipImpl;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.social.core.activity.ActivityLifeCycleEvent;
import org.exoplatform.social.core.activity.model.ExoSocialActivityImpl;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.wcm.ext.component.document.service.IShareDocumentService;

public class ActivityListenerTrashTest {

  private static final String   SPACE_GROUP_ID = "/spaces/team";

  private IShareDocumentService shareDocumentService;

  private TrashService          trashService;

  private ExtendedNode          document;

  private ExtendedNode          shortcut;

  private ExtendedNode          callerDocument;

  private Session               callerSession;

  private MembershipHandler     membershipHandler;

  private MembershipImpl        membership;

  private ManageableRepository  repository;

  private Session               session;

  private ActivityListener      listener;

  private ConversationState     callerState;

  @Before
  public void setUp() throws Exception {
    callerState = ConversationState.getCurrent();
    ConversationState.setCurrent(new ConversationState(new Identity("john")));
    Space space = new Space();
    space.setGroupId(SPACE_GROUP_ID);
    SpaceService spaceService = mock(SpaceService.class);
    when(spaceService.getSpaceByPrettyName("team")).thenReturn(space);
    RepositoryEntry repositoryEntry = new RepositoryEntry();
    repositoryEntry.setDefaultWorkspaceName("collaboration");
    repository = mock(ManageableRepository.class);
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    RepositoryService repositoryService = mock(RepositoryService.class);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    document = mock(ExtendedNode.class);
    // The space's members are not given the document yet
    when(document.getACL()).thenReturn(new AccessControlList("john", new ArrayList<>()));
    session = mock(Session.class);
    when(session.getNodeByUUID("document-id")).thenReturn(document);
    shortcut = mock(ExtendedNode.class);
    when(shortcut.getACL()).thenReturn(new AccessControlList("john", new ArrayList<>()));
    when(shortcut.isNodeType("exo:symlink")).thenReturn(true);
    when(session.getNodeByUUID("shortcut-id")).thenReturn(shortcut);
    Property workspace = stringProperty("collaboration");
    Property uuid = stringProperty("document-id");
    when(shortcut.getProperty("exo:workspace")).thenReturn(workspace);
    when(shortcut.getProperty("exo:uuid")).thenReturn(uuid);
    // The document as the user saving the activity reads it, in a session of their own, and as the system session does
    callerDocument = mock(ExtendedNode.class);
    callerSession = mock(Session.class);
    when(callerSession.getNodeByUUID("document-id")).thenReturn(callerDocument);
    when(repository.login("collaboration")).thenReturn(callerSession);
    LinkManager linkManager = mock(LinkManager.class);
    when(linkManager.getTarget(shortcut, true)).thenReturn(document);
    SessionProvider sessionProvider = mock(SessionProvider.class);
    when(sessionProvider.getSession("collaboration", repository)).thenReturn(session);
    SessionProviderService sessionProviderService = mock(SessionProviderService.class);
    when(sessionProviderService.getSystemSessionProvider(null)).thenReturn(sessionProvider);
    membership = new MembershipImpl();
    membership.setGroupId(SPACE_GROUP_ID);
    membership.setMembershipType("member");
    membershipHandler = mock(MembershipHandler.class);
    when(membershipHandler.findMembershipsByUserAndGroup("john", SPACE_GROUP_ID)).thenReturn(List.of(membership));
    OrganizationService organizationService = mock(OrganizationService.class);
    when(organizationService.getMembershipHandler()).thenReturn(membershipHandler);
    shareDocumentService = mock(IShareDocumentService.class);
    // john posts the activity and reads every document it names, as the
    // poster's read check sees it: the trash guards decide alone
    org.exoplatform.social.core.identity.model.Identity poster = new org.exoplatform.social.core.identity.model.Identity("1");
    poster.setRemoteId("john");
    IdentityManager identityManager = mock(IdentityManager.class);
    when(identityManager.getIdentity("1")).thenReturn(poster);
    when(shareDocumentService.canRead(eq("john"), eq("collaboration"), anyString())).thenReturn(true);
    trashService = mock(TrashService.class);
    // The document's space allows every grant: ActivityListenerSpaceGrantTest
    // pins its refusals
    DocumentGrantOperation grantOperation = mock(DocumentGrantOperation.class);
    when(grantOperation.canGrant(any(), anyString())).thenReturn(true);
    DocumentSpaceGuard documentSpaceGuard = mock(DocumentSpaceGuard.class);
    when(documentSpaceGuard.newGrantOperation(any(), anyString())).thenReturn(grantOperation);
    listener = new ActivityListener(spaceService,
                                    sessionProviderService,
                                    repositoryService,
                                    shareDocumentService,
                                    organizationService,
                                    identityManager,
                                    trashService,
                                    linkManager) {
      @Override
      protected DocumentSpaceGuard getDocumentSpaceGuard() {
        return documentSpaceGuard;
      }
    };
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(callerState);
  }

  @Test
  public void testADocumentOfTheTrashKeepsTheSpaceShareForItsRestore() throws Exception {
    when(trashService.isInTrash(document)).thenReturn(true);

    listener.saveActivity(spaceActivityEvent());

    verify(trashService).keepSpaceShare(document, SPACE_GROUP_ID);
    verify(document).save();
    verify(shareDocumentService, never()).publishDocumentToSpace(any(), any(), any(), any(), any());
  }

  /** A shortcut whose document is in the trash keeps the space share on the document, which its restore names. */
  @Test
  public void testAShortcutToADocumentOfTheTrashKeepsTheSpaceShareOnTheDocument() throws Exception {
    when(trashService.isInTrash(document)).thenReturn(true);

    listener.saveActivity(spaceActivityEvent("shortcut-id"));

    verify(trashService).keepSpaceShare(document, SPACE_GROUP_ID);
    verify(document).save();
    verify(trashService, never()).keepSpaceShare(shortcut, SPACE_GROUP_ID);
    verify(trashService, never()).keepSpaceShare(callerDocument, SPACE_GROUP_ID);
    verify(callerSession).logout();
    verify(shareDocumentService, never()).publishDocumentToSpace(any(), any(), any(), any(), any());
  }

  @Test
  public void testAShortcutToADocumentItsCallerCannotReadKeepsNothing() throws Exception {
    when(trashService.isInTrash(document)).thenReturn(true);
    when(callerSession.getNodeByUUID("document-id")).thenThrow(new AccessDeniedException("john cannot read the document"));

    listener.saveActivity(spaceActivityEvent("shortcut-id"));

    verify(trashService, never()).keepSpaceShare(any(), any());
    verify(shareDocumentService, never()).publishDocumentToSpace(any(), any(), any(), any(), any());
    verify(callerSession).logout();
    // A refusal it expects, not a failure of the file
    verify(session, never()).refresh(false);
  }

  /**
   * The document of a shortcut, in the trash, keeps the space for its restore
   * only where the shortcut would be shared outside the trash: the share
   * service reads that document as the user saving the activity, so that
   * user's read counts beside the poster's.
   */
  @Test
  public void testAShortcutToADocumentOfTheTrashThePosterReadsButNotItsCallerKeepsNothing() throws Exception {
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));
    when(membershipHandler.findMembershipsByUserAndGroup("mary", SPACE_GROUP_ID)).thenReturn(List.of(membership));
    when(trashService.isInTrash(document)).thenReturn(true);
    // The session a login opens is the current conversation's: mary's cannot read the document
    Session marySession = mock(Session.class);
    when(marySession.getNodeByUUID("document-id")).thenThrow(new AccessDeniedException("mary cannot read the document"));
    when(repository.login("collaboration")).thenAnswer(invocation -> "mary".equals(ConversationState.getCurrent()
                                                                                                    .getIdentity()
                                                                                                    .getUserId()) ? marySession
                                                                                                                  : callerSession);

    listener.saveActivity(spaceActivityEvent("shortcut-id"));

    verify(shareDocumentService).canRead("john", "collaboration", "shortcut-id");
    verify(trashService, never()).keepSpaceShare(any(), any());
    verify(shareDocumentService, never()).publishDocumentToSpace(any(), any(), any(), any(), any());
  }

  @Test
  public void testAFileThatFailsLeavesTheOthersShared() throws Exception {
    ExtendedNode other = mock(ExtendedNode.class);
    when(other.getACL()).thenReturn(new AccessControlList("john", new ArrayList<>()));
    when(session.getNodeByUUID("other-id")).thenReturn(other);
    when(trashService.isInTrash(document)).thenReturn(true);
    doThrow(new IllegalStateException("The document cannot keep it")).when(trashService).keepSpaceShare(document, SPACE_GROUP_ID);

    listener.saveActivity(spaceActivityEvent("document-id|@|other-id"));

    // What the failing one left unsaved is dropped before the next is shared
    InOrder order = inOrder(session, shareDocumentService);
    order.verify(session).refresh(false);
    order.verify(shareDocumentService).publishDocumentToSpace(SPACE_GROUP_ID, other, "", PermissionType.READ, false);
  }

  @Test
  public void testADocumentOutOfTheTrashIsSharedToTheSpace() throws Exception {
    listener.saveActivity(spaceActivityEvent());

    verify(shareDocumentService).publishDocumentToSpace(SPACE_GROUP_ID, document, "", PermissionType.READ, false);
    verify(trashService, never()).keepSpaceShare(any(), any());
  }

  /** An activity posted in the space team, with the document document-id. */
  private ActivityLifeCycleEvent spaceActivityEvent() {
    return spaceActivityEvent("document-id");
  }

  private static Property stringProperty(String value) throws Exception {
    Property property = mock(Property.class);
    when(property.getString()).thenReturn(value);
    return property;
  }

  /** An activity posted in the space team, with the node of that id. */
  private ActivityLifeCycleEvent spaceActivityEvent(String nodeId) {
    ExoSocialActivityImpl activity = new ExoSocialActivityImpl();
    activity.setTemplateParams(Map.of("id", nodeId));
    activity.setPosterId("1");
    activity.setStreamOwner("team");
    ActivityLifeCycleEvent event = mock(ActivityLifeCycleEvent.class);
    when(event.getActivity()).thenReturn(activity);
    return event;
  }
}
