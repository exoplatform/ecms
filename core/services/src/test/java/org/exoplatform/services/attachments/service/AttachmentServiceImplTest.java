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
package org.exoplatform.services.attachments.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.atLeastOnce;

import java.security.AccessControlException;
import java.util.List;
import java.util.Set;

import javax.jcr.AccessDeniedException;
import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import javax.jcr.ItemNotFoundException;

import org.junit.Before;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.model.AttachmentContextEntity;
import org.exoplatform.services.attachments.model.Permission;
import org.exoplatform.services.attachments.plugin.AttachmentACLPlugin;
import org.exoplatform.services.attachments.storage.AttachmentStorage;
import org.exoplatform.services.attachments.utils.EntityBuilder;
import org.exoplatform.services.attachments.utils.Utils;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.services.cms.documents.DocumentService;
import org.exoplatform.services.cms.documents.security.DocumentArrival;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import io.meeds.portal.plugin.AclPlugin;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;

import io.meeds.social.space.security.exception.ActivityAttachmentRefusedException;

/**
 * The attachment writes that start from the list of an entity's attachments,
 * as the storage builds it for the current user: an attachment the user can't
 * read is in that list with {@code acl.canAccess == false}, and it was never
 * shown to them, so a save of what they were shown must not detach it. And the
 * move of an attachment to another folder, which gives it that folder's
 * visibility.
 */
public class AttachmentServiceImplTest {

  private static final long       USER_IDENTITY_ID  = 5;

  private static final long       ENTITY_ID         = 1;

  private static final String     ENTITY_TYPE       = "task";

  private static final String     ATTACHMENT_ID     = "attachment-uuid";

  private static final String     ATTACHMENT_NAME   = "docx3.docx";

  private static final String     ATTACHMENT_PATH   = "/Groups/spaces/space/Documents/Activity Stream Documents/"
      + ATTACHMENT_NAME;

  private static final String     DESTINATION_PATH  = "/Groups/spaces/space/Documents/folder1";

  private final AttachmentStorage attachmentStorage = mock(AttachmentStorage.class);

  private static final String     DOCUMENT_ID       = "doc1";

  private static final String     DOCUMENT_PATH     = "/Users/doc1";

  private static final String     LINK_ID           = "link1";

  private static final String     LINK_PATH         = "/Groups/spaces/space/Documents/task/1/doc1";

  private final ExtendedSession   session           = mock(ExtendedSession.class);

  private final AttachmentACLPlugin aclPlugin       = mock(AttachmentACLPlugin.class);

  private final LinkManager     linkManager       = mock(LinkManager.class);

  private final UserACL         userAcl           = mock(UserACL.class);

  private final DocumentSpaceGuard guard          = mock(DocumentSpaceGuard.class);

  private final ManageDriveService manageDriveService = mock(ManageDriveService.class);

  private final org.exoplatform.services.security.Identity securityIdentity =
                                                                              mock(org.exoplatform.services.security.Identity.class);

  private AttachmentServiceImpl   attachmentService;

  @Before
  public void setUp() throws Exception {
    SessionProviderService sessionProviderService = mock(SessionProviderService.class);
    RepositoryService repositoryService = mock(RepositoryService.class);
    SessionProvider sessionProvider = mock(SessionProvider.class);
    ManageableRepository repository = mock(ManageableRepository.class);
    RepositoryEntry repositoryEntry = mock(RepositoryEntry.class);
    Node documentNode = mock(Node.class);
    when(sessionProviderService.getSessionProvider(null)).thenReturn(sessionProvider);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(repositoryEntry.getDefaultWorkspaceName()).thenReturn("collaboration");
    when(sessionProvider.getSession("collaboration", repository)).thenReturn(session);
    when(session.getNodeByIdentifier(DOCUMENT_ID)).thenReturn(documentNode);
    when(documentNode.getPath()).thenReturn(DOCUMENT_PATH);
    when(aclPlugin.getEntityType()).thenReturn(ENTITY_TYPE);
    IdentityManager identityManager = mock(IdentityManager.class);
    Identity socialIdentity = mock(Identity.class);
    when(socialIdentity.getRemoteId()).thenReturn("john");
    when(identityManager.getIdentity(String.valueOf(USER_IDENTITY_ID))).thenReturn(socialIdentity);
    when(userAcl.getUserIdentity("john")).thenReturn(securityIdentity);
    when(attachmentStorage.getAttachmentItemByEntity(anyLong(), anyString(), anyString())).thenReturn(new Attachment());

    attachmentService = spy(new AttachmentServiceImpl(attachmentStorage,
                                                      repositoryService,
                                                      sessionProviderService,
                                                      mock(DocumentService.class),
                                                      identityManager,
                                                      manageDriveService,
                                                      mock(NodeHierarchyCreator.class),
                                                      mock(NodeFinder.class),
                                                      linkManager));
    // The user may detach every attachment of the entity: the JCR and ACL-plugin
    // checks are not under test, the service's decision on what it detaches is
    doReturn(true).when(attachmentService).canDetach(anyLong(), anyString(), anyLong(), anyString());
    doReturn(userAcl).when(attachmentService).getUserAcl();
    doNothing().when(attachmentService).logNoAclPlugin(anyString());
    // no space keeps its documents inside, but where a test says so
    doReturn(guard).when(attachmentService).getDocumentSpaceGuard();
  }

  /**
   * The attachments of an entity carry, in their ACL, whether the space of
   * their document keeps its documents inside (US6, note 55892): a document
   * whose space cannot be read is marked, and the stub of a document the user
   * cannot read stays unmarked, its node never read. Mutants: the flag never
   * set, not failing closed, set on the stub.
   */
  @Test
  public void testTheAttachmentsOfAnEntityAreMarkedWithTheirSpacesSetting() throws Exception {
    Attachment kept = attachment("kept-id", true);
    Attachment open = attachment("open-id", true);
    Attachment unreadable = attachment("unreadable-id", true);
    Attachment hidden = attachment("hidden-id", false);
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, ENTITY_TYPE)).thenReturn(List.of(kept, open, unreadable, hidden));
    doReturn(true).when(attachmentService).canView(anyLong(), anyString(), anyLong(), anyString());
    doReturn(true).when(attachmentService).canEdit(anyLong(), anyString(), anyLong(), anyString());
    Node keptNode = mock(Node.class);
    when(session.getNodeByIdentifier("kept-id")).thenReturn(keptNode);
    when(session.getNodeByIdentifier("open-id")).thenReturn(mock(Node.class));
    when(session.getNodeByIdentifier("unreadable-id")).thenThrow(new RepositoryException("gone"));
    when(guard.isShownKeptInside(eq(keptNode), any())).thenReturn(true);

    List<Attachment> attachments = attachmentService.getAttachmentsByEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE);

    assertTrue(attachments.get(0).getAcl().isKeptInsideSpace());
    assertFalse(attachments.get(1).getAcl().isKeptInsideSpace());
    assertTrue("a document whose space cannot be read is marked", attachments.get(2).getAcl().isKeptInsideSpace());
    assertFalse("the stub of a document the user cannot read stays unmarked", attachments.get(3).getAcl().isKeptInsideSpace());
    verify(session, never()).getNodeByIdentifier("hidden-id");
  }

  /**
   * The attachment an entity's link answers (linkAttachmentToEntity returns
   * it) carries the flag, and so does the REST entity built from it, which is
   * what the attachments app reads. Mutants: the flag not set on this read,
   * dropped by the ACL rebuilt from the plugins.
   */
  @Test
  public void testTheAttachmentOfALinkIsMarkedWithItsSpacesSetting() throws Exception {
    Attachment kept = attachment("kept-id", true);
    Node keptNode = mock(Node.class);
    when(session.getNodeByIdentifier("kept-id")).thenReturn(keptNode);
    when(guard.isShownKeptInside(eq(keptNode), any())).thenReturn(true);
    doReturn(true).when(attachmentService).canView(anyLong(), anyString(), anyLong(), anyString());
    doReturn(true).when(attachmentService).canEdit(anyLong(), anyString(), anyLong(), anyString());
    Attachment answered;
    try (MockedStatic<EntityBuilder> entityBuilder = mockStatic(EntityBuilder.class, CALLS_REAL_METHODS)) {
      entityBuilder.when(() -> EntityBuilder.fromAttachmentNode(any(), any(), any(), any(), any(), eq("kept-id"))).thenReturn(kept);
      answered = attachmentService.getAttachmentByIdByEntity(ENTITY_TYPE, ENTITY_ID, "kept-id", USER_IDENTITY_ID);
    }

    assertTrue(answered.getAcl().isKeptInsideSpace());
    assertTrue(EntityBuilder.fromAttachment(mock(IdentityManager.class), answered).getAcl().isKeptInsideSpace());
  }

  /**
   * Mutant: without the hidden-attachment guard the unsent hidden id is
   * detached like the unsent visible one.
   */
  @Test
  public void updateKeepsTheAttachmentsHiddenToTheUser() throws Exception {
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, ENTITY_TYPE)).thenReturn(List.of(visible("kept"),
                                                                                             visible("removed"),
                                                                                             hidden("hidden")));

    attachmentService.updateEntityAttachments(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, List.of("kept"));

    verify(attachmentStorage).deleteAttachmentItemByIdByEntity(ENTITY_ID, ENTITY_TYPE, "removed");
    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(ENTITY_ID, ENTITY_TYPE, "kept");
    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(ENTITY_ID, ENTITY_TYPE, "hidden");
    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  /**
   * An empty list detaches everything the user was shown, and nothing else.
   */
  @Test
  public void deleteAllKeepsTheAttachmentsHiddenToTheUser() throws Exception {
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, ENTITY_TYPE)).thenReturn(List.of(visible("removed"),
                                                                                             hidden("hidden")));

    attachmentService.deleteAllEntityAttachments(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE);

    verify(attachmentStorage).deleteAttachmentItemByIdByEntity(ENTITY_ID, ENTITY_TYPE, "removed");
    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(ENTITY_ID, ENTITY_TYPE, "hidden");
  }

  /**
   * An entity whose attachments are all hidden to the user has attachments:
   * nothing is detached and nothing is reported missing.
   */
  @Test
  public void deleteAllWithOnlyHiddenAttachmentsDetachesNothing() throws Exception {
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, ENTITY_TYPE)).thenReturn(List.of(hidden("hidden")));

    attachmentService.deleteAllEntityAttachments(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE);

    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
  }

  /**
   * A file uploaded to the hidden activity folder is hidden; moved to a visible
   * folder, it becomes visible before the session is saved. Mutant: without the
   * visibility alignment the hidden mixin is never removed.
   */
  @Test
  public void moveToVisibleFolderMakesHiddenAttachmentVisible() throws Exception {
    Node attachmentNode = attachmentNode(true);
    Session session = moveAttachment(attachmentNode, folder(false));

    InOrder inOrder = inOrder(session, attachmentNode);
    inOrder.verify(session).move(ATTACHMENT_PATH, DESTINATION_PATH + "/" + ATTACHMENT_NAME);
    inOrder.verify(attachmentNode).removeMixin(NodetypeConstant.EXO_HIDDENABLE);
    inOrder.verify(session).save();
    verify(attachmentNode, never()).addMixin(anyString());
  }

  /**
   * The other branch: a visible file moved to a hidden folder becomes hidden.
   */
  @Test
  public void moveToHiddenFolderHidesVisibleAttachment() throws Exception {
    Node attachmentNode = attachmentNode(false);
    when(attachmentNode.canAddMixin(NodetypeConstant.EXO_HIDDENABLE)).thenReturn(true);
    Session session = moveAttachment(attachmentNode, folder(true));

    InOrder inOrder = inOrder(attachmentNode, session);
    inOrder.verify(attachmentNode).addMixin(NodetypeConstant.EXO_HIDDENABLE);
    inOrder.verify(session).save();
    verify(attachmentNode, never()).removeMixin(anyString());
  }

  /**
   * A file that already has its destination's visibility keeps its mixins.
   */
  @Test
  public void moveBetweenVisibleFoldersKeepsTheMixins() throws Exception {
    Node attachmentNode = attachmentNode(false);
    Session session = moveAttachment(attachmentNode, folder(false));

    verify(session).save();
    verify(attachmentNode, never()).addMixin(anyString());
    verify(attachmentNode, never()).removeMixin(anyString());
  }

  /**
   * A hidden file moved to a hidden folder gets no second mixin, even where the
   * node would accept one. Mutant: without the {@code !nodeHidden} guard, the
   * mixin is added again.
   */
  @Test
  public void moveBetweenHiddenFoldersKeepsTheMixins() throws Exception {
    Node attachmentNode = attachmentNode(true);
    when(attachmentNode.canAddMixin(NodetypeConstant.EXO_HIDDENABLE)).thenReturn(true);
    Session session = moveAttachment(attachmentNode, folder(true));

    verify(session).save();
    verify(attachmentNode, never()).addMixin(anyString());
    verify(attachmentNode, never()).removeMixin(anyString());
  }

  /**
   * A visible file moved to a hidden folder whose node refuses the mixin is
   * left as it is. Mutant: without the {@code canAddMixin} guard the refused
   * mixin is added.
   */
  @Test
  public void moveToHiddenFolderSkipsAMixinTheNodeRefuses() throws Exception {
    Node attachmentNode = attachmentNode(false);
    when(attachmentNode.canAddMixin(NodetypeConstant.EXO_HIDDENABLE)).thenReturn(false);
    Session session = moveAttachment(attachmentNode, folder(true));

    verify(session).save();
    verify(attachmentNode, never()).addMixin(anyString());
  }

  private Session moveAttachment(Node attachmentNode, Node destinationFolder) throws Exception {
    doReturn(true).when(attachmentService).canEdit(anyLong(), anyString(), anyLong(), anyString());
    ExtendedSession session = mock(ExtendedSession.class);
    when(session.getNodeByIdentifier(ATTACHMENT_ID)).thenReturn(attachmentNode);
    // the space rule of a move is not under test here: its guard lets the move go
    doReturn(mock(DocumentSpaceGuard.class)).when(attachmentService).getDocumentSpaceGuard();
    try (MockedStatic<Utils> utils = mockStatic(Utils.class, CALLS_REAL_METHODS);
        MockedStatic<EntityBuilder> entityBuilder = mockStatic(EntityBuilder.class)) {
      utils.when(() -> Utils.getSession(any(), any())).thenReturn(session);
      utils.when(() -> Utils.getCurrentWorkspace(any())).thenReturn("collaboration");
      utils.when(() -> Utils.getParentFolderNode(any(), any(), any(), any(), any(), any())).thenReturn(destinationFolder);
      entityBuilder.when(() -> EntityBuilder.fromAttachmentNode(any(), any(), any(), any(), any(), any()))
                   .thenReturn(new Attachment());

      attachmentService.moveAttachmentToNewPath(USER_IDENTITY_ID, ATTACHMENT_ID, ".spaces.space", "folder1", "activity", 0);
    }
    return session;
  }

  private static Node attachmentNode(boolean hidden) throws Exception {
    Node node = mock(Node.class);
    when(node.getPath()).thenReturn(ATTACHMENT_PATH);
    when(node.getName()).thenReturn(ATTACHMENT_NAME);
    when(node.isNodeType(NodetypeConstant.EXO_HIDDENABLE)).thenReturn(hidden);
    return node;
  }

  private static Node folder(boolean hidden) throws Exception {
    // the destination's add and property rights are read on the extended node, which grants them here
    Node folder = mock(ExtendedNode.class);
    when(folder.getPath()).thenReturn(DESTINATION_PATH);
    when(folder.isNodeType(NodetypeConstant.EXO_HIDDENABLE)).thenReturn(hidden);
    return folder;
  }

  /**
   * Mutant: without the entity edit check the link is stored for a user who
   * can't edit the entity.
   */
  @Test
  public void linkIsRefusedWithoutTheRightToEditTheEntity() {
    attachmentService.addACLPlugin(aclPlugin);
    when(aclPlugin.canEdit(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(false);

    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID));

    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  /**
   * Mutant: without the document read check the link is stored for a user who
   * can't read the document.
   */
  @Test
  public void linkIsRefusedWithoutTheRightToReadTheDocument() throws Exception {
    attachmentService.addACLPlugin(aclPlugin);
    when(aclPlugin.canEdit(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(true);
    doThrow(new AccessControlException("read")).when(session).checkPermission(DOCUMENT_PATH, PermissionType.READ);

    assertThrows(ObjectNotFoundException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID));

    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  @Test
  public void linkIsStoredWithTheRightsToEditTheEntityAndReadTheDocument() throws Exception {
    attachmentService.addACLPlugin(aclPlugin);
    when(aclPlugin.canEdit(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(true);
    Attachment linked = new Attachment();
    doReturn(linked).when(attachmentService).getAttachmentByIdByEntity(ENTITY_TYPE, ENTITY_ID, DOCUMENT_ID, USER_IDENTITY_ID);

    Attachment result = attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);

    assertSame(linked, result);
    verify(session).checkPermission(eq(DOCUMENT_PATH), eq(PermissionType.READ));
    verify(attachmentStorage, times(1)).linkAttachmentToEntity(ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);
  }

  /**
   * For an entity type whose ACL plugin counts no platform administrators'
   * entry, a document its user reads only through that entry is answered as
   * one they cannot read and nothing is linked; the rule reads the node the
   * link names, for the linking user's identity. Mutant: without the gate the
   * link is stored.
   */
  @Test
  public void linkIsRefusedWhenOnlyTheAdministratorsEntryReadsForATypeThatCountsItNot() throws Exception {
    DocumentArrival arrival = readerRuleWithoutAdministrators(false);

    assertThrows(ObjectNotFoundException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID));

    verify(arrival).readsWithoutAdministrators(session.getNodeByIdentifier(DOCUMENT_ID), securityIdentity);
    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  @Test
  public void linkIsStoredWhenTheUserReadsWithoutTheAdministratorsEntryForATypeThatCountsItNot() throws Exception {
    readerRuleWithoutAdministrators(true);
    doReturn(new Attachment()).when(attachmentService).getAttachmentByIdByEntity(ENTITY_TYPE, ENTITY_ID, DOCUMENT_ID, USER_IDENTITY_ID);

    attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);

    verify(attachmentStorage).linkAttachmentToEntity(ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);
  }

  /**
   * A type whose plugin keeps the default counts the entry, as every type did,
   * and never asks the reader rule. Mutants: the gate applied to every type
   * with a plugin, or a default answering true, refuses this link.
   */
  @Test
  public void linkOfATypeWhosePluginKeepsTheDefaultAsksNoReaderRule() throws Exception {
    attachmentService.addACLPlugin(new AttachmentACLPlugin() {
      @Override
      public String getEntityType() {
        return ENTITY_TYPE;
      }

      @Override
      public boolean canView(long identityId, String entityType, String entityId) {
        return true;
      }

      @Override
      public boolean canEdit(long identityId, String entityType, String entityId) {
        return true;
      }

      @Override
      public boolean canDetach(long identityId, String entityType, String entityId) {
        return true;
      }
    });
    DocumentArrival arrival = mock(DocumentArrival.class);
    doReturn(arrival).when(attachmentService).getDocumentArrival();
    doReturn(new Attachment()).when(attachmentService).getAttachmentByIdByEntity(ENTITY_TYPE, ENTITY_ID, DOCUMENT_ID, USER_IDENTITY_ID);

    attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);

    verify(attachmentStorage).linkAttachmentToEntity(ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);
    verify(arrival, never()).readsWithoutAdministrators(any(), any());
  }

  /**
   * An update adding such a document is refused before any removal or link.
   * Mutant: without the gate in the update's checks, the unsent link is
   * removed before the link refuses.
   */
  @Test
  public void updateChangesNothingWhenANewAttachmentIsReadOnlyThroughTheAdministratorsEntry() throws Exception {
    DocumentArrival arrival = readerRuleWithoutAdministrators(false);
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, ENTITY_TYPE)).thenReturn(List.of(visible("removed")));

    assertThrows(ObjectNotFoundException.class,
                 () -> attachmentService.updateEntityAttachments(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, List.of(DOCUMENT_ID)));

    verify(arrival).readsWithoutAdministrators(session.getNodeByIdentifier(DOCUMENT_ID), securityIdentity);
    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
  }

  /**
   * An access list the rule cannot read fails the link, nothing linked, as a
   * node that cannot be read does. Mutant: the failure read as a refusal
   * answers 404 for a repository error.
   */
  @Test
  public void linkFailsWhenTheReaderRuleCannotReadTheAccessList() throws Exception {
    DocumentArrival arrival = readerRuleWithoutAdministrators(false);
    when(arrival.readsWithoutAdministrators(any(), any())).thenThrow(new RepositoryException("access list"));

    assertThrows(IllegalStateException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID));

    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  /**
   * Mutant: without the checks before the removals, the unsent link is removed
   * before the refused id is met.
   */
  @Test
  public void updateChangesNothingWhenOneNewAttachmentIsRefused() throws Exception {
    attachmentService.addACLPlugin(aclPlugin);
    when(aclPlugin.canEdit(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(true);
    Node refusedNode = mock(Node.class);
    when(refusedNode.getPath()).thenReturn("/Users/refused");
    when(session.getNodeByIdentifier("refused")).thenReturn(refusedNode);
    doThrow(new AccessControlException("read")).when(session).checkPermission("/Users/refused", PermissionType.READ);
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, ENTITY_TYPE)).thenReturn(List.of(visible("removed")));

    assertThrows(ObjectNotFoundException.class,
                 () -> attachmentService.updateEntityAttachments(USER_IDENTITY_ID,
                                                                 ENTITY_ID,
                                                                 ENTITY_TYPE,
                                                                 List.of(DOCUMENT_ID, "refused")));

    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
  }

  /**
   * Mutant: with an exact lookup the plugin is not found for another case of
   * the type, and with the caller's string the plugin receives it as typed.
   */
  @Test
  public void taskPluginIsFoundWhateverTheCaseAndReceivesItsOwnType() throws Exception {
    attachmentService.addACLPlugin(aclPlugin);
    when(aclPlugin.canEdit(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(false);
    when(aclPlugin.canView(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(false);
    when(aclPlugin.canDetach(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(false);

    for (String type : List.of("TASK", "Task")) {
      assertFalse(attachmentService.canEdit(USER_IDENTITY_ID, type, ENTITY_ID, null));
      assertFalse(attachmentService.canView(USER_IDENTITY_ID, type, ENTITY_ID, null));
      assertFalse(attachmentService.canDetach(USER_IDENTITY_ID, type, ENTITY_ID, null));
      assertThrows(IllegalAccessException.class,
                   () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, type, DOCUMENT_ID));
    }

    verify(aclPlugin, never()).canEdit(anyLong(), eq("TASK"), anyString());
    verify(aclPlugin, never()).canEdit(anyLong(), eq("Task"), anyString());
    verify(aclPlugin, never()).canView(anyLong(), eq("TASK"), anyString());
    verify(aclPlugin, never()).canDetach(anyLong(), eq("Task"), anyString());
    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  /**
   * A user the entity type's rule admits detaches no attachment they can't read.
   * The repository answers a node the user can't read with an access denied on
   * the lookup. Mutant: with the rule's answer alone the link is deleted.
   */
  @Test
  public void detachIsRefusedForADocumentTheUserCannotRead() throws Exception {
    admitDetachByTheEntityRule(true);
    when(session.getNodeByIdentifier("hidden")).thenThrow(new AccessDeniedException("hidden"));

    assertFalse(attachmentService.canDetach(USER_IDENTITY_ID, ENTITY_TYPE, ENTITY_ID, "hidden"));
    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.deleteAttachmentItemById(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, "hidden"));

    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
  }

  /**
   * The same refusal when the node is found and its read right is denied.
   * Mutant: with the rule's answer alone the link is deleted.
   */
  @Test
  public void detachIsRefusedWhenTheRightToReadTheDocumentIsDenied() throws Exception {
    admitDetachByTheEntityRule(true);
    doThrow(new AccessControlException("read")).when(session).checkPermission(DOCUMENT_PATH, PermissionType.READ);

    assertFalse(attachmentService.canDetach(USER_IDENTITY_ID, ENTITY_TYPE, ENTITY_ID, DOCUMENT_ID));
    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.deleteAttachmentItemById(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID));

    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
  }

  /**
   * Detaching removes the link, never the document: a user who reads it and
   * can't remove it still detaches it. Mutant: asking the right to remove the
   * document refuses the legitimate user.
   */
  @Test
  public void detachIsStoredForAReaderWhoCannotRemoveTheDocument() throws Exception {
    admitDetachByTheEntityRule(true);
    doThrow(new AccessControlException("remove")).when(session).checkPermission(DOCUMENT_PATH, PermissionType.REMOVE);

    assertTrue(attachmentService.canDetach(USER_IDENTITY_ID, ENTITY_TYPE, ENTITY_ID, DOCUMENT_ID));
    attachmentService.deleteAttachmentItemById(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);

    verify(session, atLeastOnce()).checkPermission(eq(DOCUMENT_PATH), eq(PermissionType.READ));
    verify(session, never()).checkPermission(eq(DOCUMENT_PATH), eq(PermissionType.REMOVE));
    verify(linkManager, never()).getTarget(any(Node.class));
    verify(attachmentStorage).deleteAttachmentItemByIdByEntity(ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);
  }

  /**
   * The entity type's rule still decides: a document the user reads is not
   * detached when the rule refuses. Mutant: with the document's read right
   * alone the link is deleted.
   */
  @Test
  public void detachIsRefusedWhenTheEntityRuleRefusesAReadableDocument() throws Exception {
    admitDetachByTheEntityRule(false);

    assertFalse(attachmentService.canDetach(USER_IDENTITY_ID, ENTITY_TYPE, ENTITY_ID, DOCUMENT_ID));
    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.deleteAttachmentItemById(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID));

    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
  }

  /**
   * For a link, the document is the one the link points to: a user who reads
   * the link and not its target detaches nothing. Mutant: a read check that
   * stops at the link node lets the link be deleted.
   */
  @Test
  public void detachIsRefusedForALinkWhoseTargetTheUserCannotRead() throws Exception {
    admitDetachByTheEntityRule(true);
    Node linkNode = linkNode();
    when(linkManager.getTarget(linkNode)).thenThrow(new AccessDeniedException("target"));

    assertFalse(attachmentService.canDetach(USER_IDENTITY_ID, ENTITY_TYPE, ENTITY_ID, LINK_ID));
    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.deleteAttachmentItemById(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, LINK_ID));

    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
  }

  /**
   * A link and its target both read are detached, and a link whose target no
   * longer exists, which has nothing left to read, is detached too. Mutant: a
   * target that can't be resolved refuses a user who reads the link.
   */
  @Test
  public void detachIsStoredForALinkWhoseTargetTheUserReadsOrIsGone() throws Exception {
    admitDetachByTheEntityRule(true);
    Node linkNode = linkNode();
    when(linkManager.getTarget(linkNode)).thenReturn(mock(Node.class));

    assertTrue(attachmentService.canDetach(USER_IDENTITY_ID, ENTITY_TYPE, ENTITY_ID, LINK_ID));
    attachmentService.deleteAttachmentItemById(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, LINK_ID);
    verify(attachmentStorage, times(1)).deleteAttachmentItemByIdByEntity(ENTITY_ID, ENTITY_TYPE, LINK_ID);

    when(linkManager.getTarget(linkNode)).thenThrow(new ItemNotFoundException("gone"));
    assertTrue(attachmentService.canDetach(USER_IDENTITY_ID, ENTITY_TYPE, ENTITY_ID, LINK_ID));
  }

  /**
   * An object type of the portal access control keeps asking the right to
   * remove the document, not only to read it. Mutant: asking the right to read
   * for every type lets a reader detach the activity's document.
   */
  @Test
  public void activityDetachStillAsksTheRightToRemoveTheDocument() throws Exception {
    when(userAcl.hasAclPlugin("activity")).thenReturn(true);
    when(userAcl.hasPermission("activity", "1", AclPlugin.EDIT_PERMISSION_TYPE, securityIdentity)).thenReturn(true);
    doCallRealMethod().when(attachmentService).canDetach(anyLong(), anyString(), anyLong(), anyString());
    assertTrue(attachmentService.canDetach(USER_IDENTITY_ID, "ACTIVITY", ENTITY_ID, DOCUMENT_ID));

    doThrow(new AccessControlException("remove")).when(session).checkPermission(DOCUMENT_PATH, PermissionType.REMOVE);

    assertFalse(attachmentService.canDetach(USER_IDENTITY_ID, "ACTIVITY", ENTITY_ID, DOCUMENT_ID));
    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.deleteAttachmentItemById(USER_IDENTITY_ID, ENTITY_ID, "ACTIVITY", DOCUMENT_ID));
    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
  }

  /**
   * A type no access control covers keeps asking the right to remove the
   * document. Mutant: asking the right to read for every type lets a reader
   * detach the document of such a type.
   */
  @Test
  public void detachOfATypeWithNoRuleStillAsksTheRightToRemoveTheDocument() throws Exception {
    doCallRealMethod().when(attachmentService).canDetach(anyLong(), anyString(), anyLong(), anyString());
    assertTrue(attachmentService.canDetach(USER_IDENTITY_ID, "workflow", ENTITY_ID, DOCUMENT_ID));

    doThrow(new AccessControlException("remove")).when(session).checkPermission(DOCUMENT_PATH, PermissionType.REMOVE);

    assertFalse(attachmentService.canDetach(USER_IDENTITY_ID, "workflow", ENTITY_ID, DOCUMENT_ID));
    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.deleteAttachmentItemById(USER_IDENTITY_ID, ENTITY_ID, "workflow", DOCUMENT_ID));
    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
  }

  /**
   * The entity-wide detach of {@code deleteAllEntityAttachments} asks no
   * document: the rule alone decides, and the repository is not read.
   */
  @Test
  public void detachWithoutADocumentIsTheEntityRuleAlone() throws Exception {
    admitDetachByTheEntityRule(true);
    when(session.getNodeByIdentifier("")).thenThrow(new AccessDeniedException("blank"));

    assertTrue(attachmentService.canDetach(USER_IDENTITY_ID, ENTITY_TYPE, ENTITY_ID, ""));

    verify(session, never()).getNodeByIdentifier(anyString());
  }

  /**
   * Mutant: without the portal ACL fallback an activity is linked for a user
   * who can't edit it.
   */
  @Test
  public void activityLinkIsRefusedWithoutTheRightToEditIt() {
    when(userAcl.hasAclPlugin("activity")).thenReturn(true);
    when(userAcl.hasPermission("activity", "1", AclPlugin.EDIT_PERMISSION_TYPE, securityIdentity)).thenReturn(false);

    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, "activity", DOCUMENT_ID));
    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, "ACTIVITY", DOCUMENT_ID));

    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  @Test
  public void activityLinkIsStoredWithTheRightToEditIt() throws Exception {
    when(userAcl.hasAclPlugin("activity")).thenReturn(true);
    when(userAcl.hasPermission("activity", "1", AclPlugin.EDIT_PERMISSION_TYPE, securityIdentity)).thenReturn(true);
    doReturn(new Attachment()).when(attachmentService).getAttachmentByIdByEntity("ACTIVITY", ENTITY_ID, DOCUMENT_ID, USER_IDENTITY_ID);

    attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, "ACTIVITY", DOCUMENT_ID);

    verify(attachmentStorage).linkAttachmentToEntity(ENTITY_ID, "ACTIVITY", DOCUMENT_ID);
  }

  /**
   * Mutant: with another permission type than the object's own, or without the
   * object check, the answer is the document's alone.
   */
  @Test
  public void activityViewEditAndDetachFollowTheObjectRights() {
    when(userAcl.hasAclPlugin("activity")).thenReturn(true);
    when(userAcl.hasPermission("activity", "1", AclPlugin.VIEW_PERMISSION_TYPE, securityIdentity)).thenReturn(false);
    when(userAcl.hasPermission("activity", "1", AclPlugin.EDIT_PERMISSION_TYPE, securityIdentity)).thenReturn(true);
    doCallRealMethod().when(attachmentService).canDetach(anyLong(), anyString(), anyLong(), anyString());

    assertFalse(attachmentService.canView(USER_IDENTITY_ID, "ACTIVITY", ENTITY_ID, DOCUMENT_ID));
    assertTrue(attachmentService.canEdit(USER_IDENTITY_ID, "ACTIVITY", ENTITY_ID, DOCUMENT_ID));
    assertTrue(attachmentService.canDetach(USER_IDENTITY_ID, "ACTIVITY", ENTITY_ID, DOCUMENT_ID));

    when(userAcl.hasPermission("activity", "1", AclPlugin.EDIT_PERMISSION_TYPE, securityIdentity)).thenReturn(false);
    assertFalse(attachmentService.canEdit(USER_IDENTITY_ID, "ACTIVITY", ENTITY_ID, DOCUMENT_ID));
    assertFalse(attachmentService.canDetach(USER_IDENTITY_ID, "ACTIVITY", ENTITY_ID, DOCUMENT_ID));
    verify(userAcl, never()).hasPermission(anyString(), anyString(), eq(AclPlugin.DELETE_PERMISSION_TYPE), any(org.exoplatform.services.security.Identity.class));
  }

  /**
   * The portal object type is looked up as sent, in lower case, in upper case
   * and capitalized: a mixed-case object type is covered only when sent with its
   * own case, and is otherwise left to the document permissions. Mutant: a
   * case-insensitive lookup of the object type makes the second link refused.
   */
  @Test
  public void aMixedCaseObjectTypeIsCoveredOnlyWhenSentWithItsOwnCase() throws Exception {
    when(userAcl.hasAclPlugin("agendaEvent")).thenReturn(true);
    when(userAcl.hasPermission("agendaEvent", "1", AclPlugin.EDIT_PERMISSION_TYPE, securityIdentity)).thenReturn(false);
    doReturn(new Attachment()).when(attachmentService).getAttachmentByIdByEntity("agendaevent", ENTITY_ID, DOCUMENT_ID, USER_IDENTITY_ID);

    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, "agendaEvent", DOCUMENT_ID));
    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());

    attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, "agendaevent", DOCUMENT_ID);

    verify(attachmentStorage).linkAttachmentToEntity(ENTITY_ID, "agendaevent", DOCUMENT_ID);
    verify(userAcl, never()).hasPermission(eq("agendaevent"), anyString(), anyString(), any(org.exoplatform.services.security.Identity.class));
  }

  /**
   * An attachment moved while its activity is not created yet has no object to
   * check.
   */
  @Test
  public void activityNotCreatedYetHasNoObjectToCheck() {
    when(userAcl.hasAclPlugin("activity")).thenReturn(true);

    assertTrue(attachmentService.canEdit(USER_IDENTITY_ID, "activity", 0, DOCUMENT_ID));
    verify(userAcl, never()).hasPermission(anyString(), anyString(), anyString(), any(org.exoplatform.services.security.Identity.class));
  }

  /**
   * Mutant: without the once-per-type memory the warning is logged on each
   * call; without the fallthrough, the uncovered type is refused or checked
   * against an object.
   */
  @Test
  public void uncoveredTypeKeepsTheDocumentPermissionsAndWarnsOnce() throws Exception {
    Attachment linked = new Attachment();
    doReturn(linked).when(attachmentService).getAttachmentByIdByEntity("workflow", ENTITY_ID, DOCUMENT_ID, USER_IDENTITY_ID);

    assertSame(linked, attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, "workflow", DOCUMENT_ID));
    assertTrue(attachmentService.canView(USER_IDENTITY_ID, "workflow", ENTITY_ID, DOCUMENT_ID));
    assertTrue(attachmentService.canEdit(USER_IDENTITY_ID, "Workflow", ENTITY_ID, DOCUMENT_ID));
    verify(attachmentStorage).linkAttachmentToEntity(ENTITY_ID, "workflow", DOCUMENT_ID);

    doThrow(new AccessControlException("read")).when(session).checkPermission(DOCUMENT_PATH, PermissionType.READ);
    assertFalse(attachmentService.canView(USER_IDENTITY_ID, "workflow", ENTITY_ID, DOCUMENT_ID));
    assertThrows(ObjectNotFoundException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, "workflow", DOCUMENT_ID));

    verify(attachmentService, times(1)).logNoAclPlugin("workflow");
    verify(attachmentService, times(1)).logNoAclPlugin(anyString());
  }

  /**
   * Mutant: with an exact lookup the entity type plugin of another case of the
   * type is not found.
   */
  @Test
  public void entityTypePluginIsFoundWhateverTheCaseOfTheType() {
    AttachmentEntityTypePlugin typePlugin = mock(AttachmentEntityTypePlugin.class);
    when(typePlugin.getEntityType()).thenReturn("task");
    attachmentService.addAttachmentEntityTypePlugin(typePlugin);

    assertSame(typePlugin, attachmentService.getAttachmentEntityTypePlugin("TASK"));
    assertSame(typePlugin, attachmentService.getAttachmentEntityTypePlugin("task"));
    assertFalse(typePlugin == attachmentService.getAttachmentEntityTypePlugin("other"));
  }

  @Test
  public void linkIsRefusedWhenTheDocumentDoesNotExist() throws Exception {
    when(session.getNodeByIdentifier("missing")).thenThrow(new ItemNotFoundException("missing"));

    assertThrows(ObjectNotFoundException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, "missing"));

    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  /**
   * Mutant: with an exact lookup of the type, the rule registered under the
   * lower-case type is not found for the upper-case one.
   */
  @Test
  public void linkIsRefusedWithoutTheRightToEditTheEntityWhateverTheCaseOfItsType() {
    attachmentService.addACLPlugin(aclPlugin);
    when(aclPlugin.canEdit(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(false);

    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID,
                                                                ENTITY_ID,
                                                                ENTITY_TYPE.toUpperCase(),
                                                                DOCUMENT_ID));

    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  @Test
  public void updateIsRefusedWithoutTheRightToEditTheEntityWhateverTheCaseOfItsType() throws Exception {
    attachmentService.addACLPlugin(aclPlugin);
    when(aclPlugin.canEdit(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(false);
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, ENTITY_TYPE.toUpperCase())).thenReturn(List.of(visible("removed")));

    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.updateEntityAttachments(USER_IDENTITY_ID,
                                                                 ENTITY_ID,
                                                                 ENTITY_TYPE.toUpperCase(),
                                                                 List.of(DOCUMENT_ID)));

    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
  }

  /**
   * "Keep documents inside the space" (eXip 7.3.0.51, D-19): a document of such
   * a space is linked to an entity lying in that space alone, as the entity
   * type's plugin names its spaces, and refused otherwise, before the plugin
   * prepares the link. Mutants: the check removed, an entity of several spaces
   * accepted (any instead of all), an entity of no space accepted.
   */
  @Test
  public void aDocumentKeptInsideIsLinkedToAnEntityOfItsSpaceAlone() throws Exception {
    AttachmentEntityTypePlugin typePlugin = keptInsideTypePlugin(Set.of(7L));
    doReturn(new Attachment()).when(attachmentService).getAttachmentByIdByEntity(ENTITY_TYPE, ENTITY_ID, DOCUMENT_ID, USER_IDENTITY_ID);

    attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);

    verify(typePlugin).getlinkedAttachments(ENTITY_TYPE, ENTITY_ID, DOCUMENT_ID, "john");
    verify(attachmentStorage).linkAttachmentToEntity(ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);
  }

  @Test
  public void aDocumentKeptInsideIsRefusedForAnEntityOfAnotherSpace() throws Exception {
    AttachmentEntityTypePlugin typePlugin = keptInsideTypePlugin(Set.of(8L));

    assertAttachRefused(() -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID));

    verify(typePlugin, never()).getlinkedAttachments(anyString(), anyLong(), anyString(), any());
    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  @Test
  public void aDocumentKeptInsideIsRefusedForAnEntityOfItsSpaceAndAnother() throws Exception {
    keptInsideTypePlugin(Set.of(7L, 8L));

    assertAttachRefused(() -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID));

    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  /**
   * A type with no entity type plugin names no space: the bare plugin fails
   * closed
   */
  @Test
  public void aDocumentKeptInsideIsRefusedForAnEntityOfNoSpace() throws Exception {
    keptInsideDocument();

    assertAttachRefused(() -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, "workflow", DOCUMENT_ID));

    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  @Test
  public void aDocumentOfAnotherSpaceIsLinkedAnywhere() throws Exception {
    AttachmentEntityTypePlugin typePlugin = keptInsideTypePlugin(Set.of(8L));
    when(guard.getKeptInsideSpace(any(), any())).thenReturn(null);
    doReturn(new Attachment()).when(attachmentService).getAttachmentByIdByEntity(ENTITY_TYPE, ENTITY_ID, DOCUMENT_ID, USER_IDENTITY_ID);

    attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);

    verify(typePlugin, never()).getEntitySpaceIds(anyLong());
    verify(attachmentStorage).linkAttachmentToEntity(ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);
  }

  /**
   * An attachment list naming one refused document changes nothing: no
   * attachment is detached, none is linked. Mutant: the check moved after the
   * removals.
   */
  @Test
  public void anAttachmentListWithOneRefusedDocumentChangesNothing() throws Exception {
    keptInsideTypePlugin(Set.of(8L));
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, ENTITY_TYPE)).thenReturn(List.of(visible("removed")));

    assertAttachRefused(() -> attachmentService.updateEntityAttachments(USER_IDENTITY_ID,
                                                                       ENTITY_ID,
                                                                       ENTITY_TYPE,
                                                                       List.of(DOCUMENT_ID)));

    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
    verify(attachmentStorage, never()).deleteAllEntityAttachments(nullable(AttachmentContextEntity.class));
    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  /**
   * A file the entity's creator brought to the entity's folder is linked
   * though its creator is no member of the space; the plain link of the same
   * file is refused. Mutant: the creator's link asks the spaces every user
   * decides, or the plain link leaves the creator out.
   */
  @Test
  public void aFileOfTheEntitysCreatorInItsFolderIsLinkedThroughTheCreatorsLinkAlone() throws Exception {
    AttachmentEntityTypePlugin typePlugin = creatorsFile("/Groups/spaces/hr/Documents/" + ENTITY_TYPE + "/" + ENTITY_ID + "/quote.pdf");
    doReturn(new Attachment()).when(attachmentService).getAttachmentByIdByEntity(ENTITY_TYPE, ENTITY_ID, DOCUMENT_ID, USER_IDENTITY_ID);

    assertAttachRefused(() -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID));
    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());

    attachmentService.linkCreatorAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);

    verify(typePlugin).getEntitySpaceIds(ENTITY_ID, "john");
    verify(attachmentStorage).linkAttachmentToEntity(ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);
  }

  /**
   * The creator's link refuses a document lying elsewhere in the space's
   * drive, below the entity's folder, in another entity's or in a folder of
   * the same name elsewhere in the drive, and a shortcut, whose target is
   * another document; it refuses when the drive isn't found. Mutant: the
   * place, the drive or the type of the node not read.
   */
  @Test
  public void theCreatorsLinkRefusesADocumentThatIsNotAFileOfTheEntitysFolder() throws Exception {
    String folder = "/Groups/spaces/hr/Documents/" + ENTITY_TYPE + "/" + ENTITY_ID;
    for (String path : List.of("/Groups/spaces/hr/Documents/quote.pdf", folder + "1/quote.pdf", folder + "/sub/quote.pdf",
                               "/Groups/spaces/hr/Documents/Archive/" + ENTITY_TYPE + "/" + ENTITY_ID + "/quote.pdf")) {
      creatorsFile(path);
      assertAttachRefused(() -> attachmentService.linkCreatorAttachmentToEntity(USER_IDENTITY_ID,
                                                                                ENTITY_ID,
                                                                                ENTITY_TYPE,
                                                                                DOCUMENT_ID));
    }
    creatorsFile(folder + "/quote.pdf");
    when(manageDriveService.getGroupDrive("/spaces/hr")).thenReturn(null);
    assertAttachRefused(() -> attachmentService.linkCreatorAttachmentToEntity(USER_IDENTITY_ID,
                                                                              ENTITY_ID,
                                                                              ENTITY_TYPE,
                                                                              DOCUMENT_ID));
    creatorsFile(folder + "/quote.pdf");
    when(session.getNodeByIdentifier(DOCUMENT_ID).isNodeType("exo:symlink")).thenReturn(true);
    assertAttachRefused(() -> attachmentService.linkCreatorAttachmentToEntity(USER_IDENTITY_ID,
                                                                              ENTITY_ID,
                                                                              ENTITY_TYPE,
                                                                              DOCUMENT_ID));

    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  /**
   * Another user than the creator still puts the entity outside the space, as
   * a type whose plugin doesn't tell its creator apart does.
   */
  @Test
  public void theCreatorsLinkIsRefusedWhenSomeoneElsePutsTheEntityOutsideTheSpace() throws Exception {
    AttachmentEntityTypePlugin typePlugin = creatorsFile("/Groups/spaces/hr/Documents/" + ENTITY_TYPE + "/" + ENTITY_ID + "/quote.pdf");
    when(typePlugin.getEntitySpaceIds(ENTITY_ID, "john")).thenReturn(Set.of(7L, AttachmentEntityTypePlugin.OUTSIDE_SPACES));

    assertAttachRefused(() -> attachmentService.linkCreatorAttachmentToEntity(USER_IDENTITY_ID,
                                                                              ENTITY_ID,
                                                                              ENTITY_TYPE,
                                                                              DOCUMENT_ID));

    AttachmentEntityTypePlugin barePlugin = new AttachmentEntityTypePlugin() {
      @Override
      public Set<Long> getEntitySpaceIds(long entityId) {
        return Set.of(7L, OUTSIDE_SPACES);
      }
    };
    assertEquals(Set.of(7L, AttachmentEntityTypePlugin.OUTSIDE_SPACES), barePlugin.getEntitySpaceIds(ENTITY_ID, "john"));
  }

  /**
   * A document of a space keeping its documents inside, at the given path,
   * for an entity only its creator, john, puts outside that space
   */
  private AttachmentEntityTypePlugin creatorsFile(String path) throws Exception {
    AttachmentEntityTypePlugin typePlugin = keptInsideTypePlugin(Set.of(7L, AttachmentEntityTypePlugin.OUTSIDE_SPACES));
    when(typePlugin.getEntitySpaceIds(ENTITY_ID, "john")).thenReturn(Set.of(7L));
    Node documentNode = session.getNodeByIdentifier(DOCUMENT_ID);
    when(documentNode.getPath()).thenReturn(path);
    DriveData drive = new DriveData();
    drive.setHomePath("/Groups/spaces/hr/Documents");
    when(manageDriveService.getGroupDrive("/spaces/hr")).thenReturn(drive);
    return typePlugin;
  }

  private AttachmentEntityTypePlugin keptInsideTypePlugin(Set<Long> entitySpaceIds) throws Exception {
    keptInsideDocument();
    AttachmentEntityTypePlugin typePlugin = mock(AttachmentEntityTypePlugin.class);
    when(typePlugin.getEntityType()).thenReturn(ENTITY_TYPE);
    when(typePlugin.getEntitySpaceIds(ENTITY_ID)).thenReturn(entitySpaceIds);
    when(typePlugin.getlinkedAttachments(anyString(), anyLong(), anyString(), any())).thenReturn(List.of(DOCUMENT_ID));
    attachmentService.addAttachmentEntityTypePlugin(typePlugin);
    return typePlugin;
  }

  private void keptInsideDocument() throws Exception {
    Space keptInsideSpace = new Space();
    keptInsideSpace.setId(7L);
    keptInsideSpace.setGroupId("/spaces/hr");
    Node documentNode = session.getNodeByIdentifier(DOCUMENT_ID);
    when(guard.getKeptInsideSpace(eq(documentNode), any())).thenReturn(keptInsideSpace);
    when(guard.getDocumentIdentifier(documentNode)).thenReturn(DOCUMENT_ID);
  }

  private void assertAttachRefused(ThrowingRunnable call) {
    ActivityAttachmentRefusedException refusal = assertThrows(ActivityAttachmentRefusedException.class, call);
    assertEquals(ActivityAttachmentRefusedException.KEPT_INSIDE_ATTACH, refusal.getMessageCode());
    assertEquals(7L, refusal.getSpaceId());
    assertEquals(DOCUMENT_ID, refusal.getDocumentId());
    assertEquals(ActivityAttachmentRefusedException.ATTACH_ACTION, refusal.getAction());
  }

  /**
   * Registers the rule of the task entity type with the given answer to a
   * detach, and makes the service decide a detach itself, as in production
   */
  private void admitDetachByTheEntityRule(boolean admitted) {
    attachmentService.addACLPlugin(aclPlugin);
    when(aclPlugin.canDetach(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(admitted);
    doCallRealMethod().when(attachmentService).canDetach(anyLong(), anyString(), anyLong(), anyString());
  }

  /**
   * A readable node of the repository that is a link
   */
  private Node linkNode() throws Exception {
    Node linkNode = mock(Node.class);
    when(linkNode.getPath()).thenReturn(LINK_PATH);
    when(session.getNodeByIdentifier(LINK_ID)).thenReturn(linkNode);
    when(linkManager.isLink(linkNode)).thenReturn(true);
    return linkNode;
  }

  /**
   * The entity type's plugin links the attachment on behalf of the user
   * linking it, named by the service. Mutant: the user-less form leaves the
   * plugin to guess the user from the thread.
   */
  @Test
  public void linkNamesTheUserToTheEntityTypePlugin() throws Exception {
    attachmentService.addACLPlugin(aclPlugin);
    when(aclPlugin.canEdit(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(true);
    AttachmentEntityTypePlugin plugin = mock(AttachmentEntityTypePlugin.class);
    when(plugin.getlinkedAttachments(ENTITY_TYPE, ENTITY_ID, DOCUMENT_ID, "john")).thenReturn(List.of("link-id"));
    doReturn(plugin).when(attachmentService).getAttachmentEntityTypePlugin(ENTITY_TYPE);
    doReturn(new Attachment()).when(attachmentService).getAttachmentByIdByEntity(ENTITY_TYPE, ENTITY_ID, DOCUMENT_ID, USER_IDENTITY_ID);

    attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE, DOCUMENT_ID);

    verify(attachmentStorage).linkAttachmentToEntity(ENTITY_ID, ENTITY_TYPE, "link-id");
  }

  /**
   * @return the reader rule of a type whose ACL plugin counts no platform
   *         administrators' entry, answering for the linking user and the
   *         document's node
   */
  private DocumentArrival readerRuleWithoutAdministrators(boolean reads) throws Exception {
    attachmentService.addACLPlugin(aclPlugin);
    when(aclPlugin.canEdit(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(true);
    when(aclPlugin.readsWithoutAdministrators()).thenReturn(true);
    DocumentArrival arrival = mock(DocumentArrival.class);
    when(arrival.readsWithoutAdministrators(session.getNodeByIdentifier(DOCUMENT_ID), securityIdentity)).thenReturn(reads);
    doReturn(arrival).when(attachmentService).getDocumentArrival();
    return arrival;
  }

  private static Attachment visible(String attachmentId) {
    return attachment(attachmentId, true);
  }

  private static Attachment hidden(String attachmentId) {
    return attachment(attachmentId, false);
  }

  private static Attachment attachment(String attachmentId, boolean canAccess) {
    Attachment attachment = new Attachment();
    attachment.setId(attachmentId);
    Permission acl = new Permission();
    acl.setCanAccess(canAccess);
    attachment.setAcl(acl);
    return attachment;
  }
}
