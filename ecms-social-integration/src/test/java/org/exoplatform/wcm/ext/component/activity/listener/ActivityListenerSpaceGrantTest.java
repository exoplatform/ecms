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
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import javax.jcr.AccessDeniedException;
import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.Session;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentGrantOperation;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.AccessControlEntry;
import org.exoplatform.services.jcr.access.AccessControlList;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.organization.Membership;
import org.exoplatform.services.organization.MembershipHandler;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.impl.MembershipImpl;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.social.core.activity.ActivityLifeCycleEvent;
import org.exoplatform.social.core.activity.model.ExoSocialActivityImpl;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.wcm.ext.component.document.service.IShareDocumentService;

/**
 * A document posted in another space's stream gives that space access only
 * when the document's space lets the poster manage its access.
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class ActivityListenerSpaceGrantTest {

  private static final String    POSTER       = "mary";

  private static final String    TARGET_GROUP = "/spaces/target";

  @Mock
  private SpaceService           spaceService;

  @Mock
  private SessionProviderService sessionProviderService;

  @Mock
  private RepositoryService      repositoryService;

  @Mock
  private IShareDocumentService  shareDocumentService;

  @Mock
  private OrganizationService    organizationService;

  @Mock
  private DocumentSpaceGuard     guard;

  @Mock
  private DocumentGrantOperation grantOperation;

  @Mock
  private Node                   document;

  @Mock
  private org.exoplatform.social.core.manager.IdentityManager identityManager;

  @Mock
  private TrashService           trashService;

  @Mock
  private LinkManager            linkManager;

  private ActivityListener       listener;

  private ActivityLifeCycleEvent event;

  private Session                session;

  private ManageableRepository   repository;

  @Before
  public void setUp() throws Exception {
    Space targetSpace = new Space();
    targetSpace.setGroupId(TARGET_GROUP);
    when(spaceService.getSpaceByPrettyName("target")).thenReturn(targetSpace);
    SessionProvider sessionProvider = mock(SessionProvider.class);
    when(sessionProviderService.getSystemSessionProvider(null)).thenReturn(sessionProvider);
    repository = mock(ManageableRepository.class);
    RepositoryEntry repositoryEntry = new RepositoryEntry();
    repositoryEntry.setDefaultWorkspaceName("collaboration");
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    session = mock(Session.class);
    when(sessionProvider.getSession("collaboration", repository)).thenReturn(session);
    when(session.getNodeByUUID("documentId")).thenReturn(document);
    MembershipHandler membershipHandler = mock(MembershipHandler.class);
    when(organizationService.getMembershipHandler()).thenReturn(membershipHandler);
    MembershipImpl membership = new MembershipImpl();
    membership.setGroupId(TARGET_GROUP);
    membership.setMembershipType("member");
    when(membershipHandler.findMembershipsByUserAndGroup(POSTER, TARGET_GROUP)).thenReturn(List.<Membership> of(membership));
    ConversationState.setCurrent(new ConversationState(new Identity(POSTER)));
    when(guard.newGrantOperation(POSTER, DocumentGrantOperation.SOURCE_ACTIVITY_POST)).thenReturn(grantOperation);

    listener = spy(new ActivityListener(spaceService,
                                        sessionProviderService,
                                        repositoryService,
                                        shareDocumentService,
                                        organizationService,
                                        identityManager,
                                        trashService,
                                        linkManager));
    doReturn(guard).when(listener).getDocumentSpaceGuard();

    ExoSocialActivityImpl activity = new ExoSocialActivityImpl();
    activity.setTemplateParams(Map.of("id", "documentId"));
    activity.setStreamOwner("target");
    // The listener gives the space only what the poster can read
    activity.setPosterId("posterIdentityId");
    org.exoplatform.social.core.identity.model.Identity posterIdentity =
                                                                     mock(org.exoplatform.social.core.identity.model.Identity.class);
    when(posterIdentity.getRemoteId()).thenReturn(POSTER);
    when(identityManager.getIdentity("posterIdentityId")).thenReturn(posterIdentity);
    when(shareDocumentService.canRead(org.mockito.ArgumentMatchers.eq(POSTER),
                                      org.mockito.ArgumentMatchers.any(),
                                      org.mockito.ArgumentMatchers.any())).thenReturn(true);
    event = new ActivityLifeCycleEvent(null, activity);
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
  }

  @Test
  public void testNoGrantWhenTheDocumentSpaceRefusesThePoster() {
    when(grantOperation.canGrant(document, "*:" + TARGET_GROUP)).thenReturn(false);

    listener.saveActivity(event);

    verify(shareDocumentService, never()).publishDocumentToSpace(anyString(), any(), anyString(), anyString(), anyBoolean());
  }

  /**
   * The target space already reads the document: no grant is due, so none is
   * decided and no skipped grant is reported. Mutant: deciding before checking
   * the access asks the space's decision.
   */
  @Test
  public void testNoGrantDecisionWhenTheTargetSpaceAlreadyReadsTheDocument() throws Exception {
    ExtendedNode readable = mock(ExtendedNode.class);
    AccessControlList accessList = mock(AccessControlList.class);
    when(accessList.getPermissionEntries()).thenReturn(List.of(new AccessControlEntry("*:" + TARGET_GROUP, PermissionType.READ)));
    when(readable.getACL()).thenReturn(accessList);
    when(session.getNodeByUUID("documentId")).thenReturn(readable);

    listener.saveActivity(event);

    verify(grantOperation, never()).canGrant(any(), anyString());
    verify(shareDocumentService, never()).publishDocumentToSpace(anyString(), any(), anyString(), anyString(), anyBoolean());
  }

  @Test
  public void testGrantWhenTheDocumentSpaceLetsThePosterManageAccess() {
    when(grantOperation.canGrant(document, "*:" + TARGET_GROUP)).thenReturn(true);

    listener.saveActivity(event);

    verify(shareDocumentService).publishDocumentToSpace(TARGET_GROUP, document, "", PermissionType.READ, false);
  }

  /**
   * The restore of a document in the trash shares it with the spaces kept on
   * it as the system: the document's space decides when the space is kept.
   * Mutant: keeping without the decision shares the document at its restore
   * for a refused poster.
   */
  @Test
  public void testARefusedPosterKeepsNoSpaceForTheRestoreOfADocumentInTheTrash() throws Exception {
    when(trashService.isInTrash(document)).thenReturn(true);
    when(grantOperation.canGrant(document, "*:" + TARGET_GROUP)).thenReturn(false);

    listener.saveActivity(event);

    verify(grantOperation).canGrant(document, "*:" + TARGET_GROUP);
    verify(trashService, never()).keepSpaceShare(any(), anyString());
    verify(shareDocumentService, never()).publishDocumentToSpace(anyString(), any(), anyString(), anyString(), anyBoolean());
  }

  /**
   * A shortcut gives access to its document: that document is the one decided,
   * and kept nothing when its space refuses the poster.
   */
  @Test
  public void testTheDocumentOfAShortcutIsTheOneDecided() throws Exception {
    Node shortcut = mockShortcut();
    when(trashService.isInTrash(document)).thenReturn(true);
    when(grantOperation.canGrant(document, "*:" + TARGET_GROUP)).thenReturn(false);
    Session userSession = mock(Session.class);
    when(repository.login("collaboration")).thenReturn(userSession);

    listener.saveActivity(event);

    verify(grantOperation).canGrant(document, "*:" + TARGET_GROUP);
    verify(grantOperation, never()).canGrant(shortcut, "*:" + TARGET_GROUP);
    verify(trashService, never()).keepSpaceShare(any(), anyString());
  }

  /**
   * The document of a shortcut, in the trash, holds the space's own READ entry
   * and its shortcut does not: no grant is due, so the space is neither decided
   * nor kept. Mutant: reading the shortcut's list only keeps the space, which
   * the restore shares again though its entry was removed since.
   */
  @Test
  public void testASpaceTheTrashedDocumentOfAShortcutHoldsIsNeitherDecidedNorKept() throws Exception {
    Node shortcut = mockShortcut();
    ExtendedNode heldDocument = mock(ExtendedNode.class);
    when(heldDocument.isNodeType("exo:privilegeable")).thenReturn(true);
    when(heldDocument.getACL()).thenReturn(new AccessControlList("root",
                                                                 List.of(new AccessControlEntry("*:" + TARGET_GROUP,
                                                                                                PermissionType.READ))));
    when(linkManager.getTarget(shortcut, true)).thenReturn(heldDocument);
    when(trashService.isInTrash(heldDocument)).thenReturn(true);
    when(grantOperation.canGrant(any(), anyString())).thenReturn(true);
    Session userSession = mock(Session.class);
    when(repository.login("collaboration")).thenReturn(userSession);

    listener.saveActivity(event);

    verify(grantOperation, never()).canGrant(any(), anyString());
    verify(trashService, never()).keepSpaceShare(any(), anyString());
  }

  /**
   * A shortcut whose document the user saving the activity cannot read is
   * shared with nobody: no grant is due, so none is decided and no skipped
   * grant is reported.
   */
  @Test
  public void testNoGrantDecisionForAShortcutToADocumentTheUserCannotRead() throws Exception {
    mockShortcut();
    Session userSession = mock(Session.class);
    when(userSession.getNodeByUUID("targetId")).thenThrow(new AccessDeniedException("mary cannot read the document"));
    when(repository.login("collaboration")).thenReturn(userSession);

    listener.saveActivity(event);

    verify(grantOperation, never()).canGrant(any(), anyString());
    verify(shareDocumentService, never()).publishDocumentToSpace(anyString(), any(), anyString(), anyString(), anyBoolean());
  }

  /** A shortcut to the document, which the activity names. */
  private Node mockShortcut() throws Exception {
    Node shortcut = mock(Node.class);
    when(shortcut.isNodeType("exo:symlink")).thenReturn(true);
    Property workspace = mock(Property.class);
    when(workspace.getString()).thenReturn("collaboration");
    when(shortcut.getProperty("exo:workspace")).thenReturn(workspace);
    Property uuid = mock(Property.class);
    when(uuid.getString()).thenReturn("targetId");
    when(shortcut.getProperty("exo:uuid")).thenReturn(uuid);
    when(session.getNodeByUUID("documentId")).thenReturn(shortcut);
    when(linkManager.getTarget(shortcut, true)).thenReturn(document);
    return shortcut;
  }
}
