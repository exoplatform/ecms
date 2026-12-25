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

import javax.jcr.AccessDeniedException;
import javax.jcr.Node;
import javax.jcr.Session;

import javax.jcr.ItemNotFoundException;

import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.model.Permission;
import org.exoplatform.services.attachments.plugin.AttachmentACLPlugin;
import org.exoplatform.services.attachments.storage.AttachmentStorage;
import org.exoplatform.services.attachments.utils.EntityBuilder;
import org.exoplatform.services.attachments.utils.Utils;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.services.cms.documents.DocumentService;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import io.meeds.portal.plugin.AclPlugin;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.manager.IdentityManager;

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

  private final IdentityManager identityManager   = mock(IdentityManager.class);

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
    // A rule that gives no right to attach of its own answers with its right to
    // edit
    doCallRealMethod().when(aclPlugin).canAttach(anyLong(), anyString(), anyString());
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
                                                      mock(ManageDriveService.class),
                                                      mock(NodeHierarchyCreator.class),
                                                      mock(NodeFinder.class),
                                                      linkManager));
    // The user may detach every attachment of the entity: the JCR and ACL-plugin
    // checks are not under test, the service's decision on what it detaches is
    doReturn(true).when(attachmentService).canDetach(anyLong(), anyString(), anyLong(), anyString());
    doReturn(userAcl).when(attachmentService).getUserAcl();
    doNothing().when(attachmentService).logNoAclPlugin(anyString());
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
    ExtendedSession session = mock(ExtendedSession.class);
    when(session.getNodeByUUID(ATTACHMENT_ID)).thenReturn(attachmentNode);
    when(session.getNodeByIdentifier(ATTACHMENT_ID)).thenReturn(attachmentNode);
    move(session, destinationFolder, "activity", 0);
    return session;
  }

  private void move(Session session, Node destinationFolder, String entityType, long entityId) throws Exception {
    try (MockedStatic<Utils> utils = mockStatic(Utils.class, CALLS_REAL_METHODS);
        MockedStatic<EntityBuilder> entityBuilder = mockStatic(EntityBuilder.class)) {
      utils.when(() -> Utils.getSession(any(), any())).thenReturn(session);
      utils.when(() -> Utils.getCurrentWorkspace(any())).thenReturn("collaboration");
      utils.when(() -> Utils.getParentFolderNode(any(), any(), any(), any(), any(), any())).thenReturn(destinationFolder);
      entityBuilder.when(() -> EntityBuilder.fromAttachmentNode(any(), any(), any(), any(), any(), any()))
                   .thenReturn(new Attachment());

      attachmentService.moveAttachmentToNewPath(USER_IDENTITY_ID,
                                                ATTACHMENT_ID,
                                                ".spaces.space",
                                                "folder1",
                                                entityType,
                                                entityId);
    }
  }

  private static Node attachmentNode(boolean hidden) throws Exception {
    Node node = mock(Node.class);
    when(node.getPath()).thenReturn(ATTACHMENT_PATH);
    when(node.getName()).thenReturn(ATTACHMENT_NAME);
    when(node.isNodeType(NodetypeConstant.EXO_HIDDENABLE)).thenReturn(hidden);
    return node;
  }

  private static Node folder(boolean hidden) throws Exception {
    Node folder = mock(Node.class);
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
   * A link and a change of the list ask the right to attach, not the right to
   * edit, which the list of attachments still shows.
   */
  @Test
  public void attachmentsAreAddedOnTheRightToAttachNotOnTheRightToEdit() throws Exception {
    attachmentService.addACLPlugin(aclPlugin);
    when(aclPlugin.canEdit(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(true);
    doReturn(false).when(aclPlugin).canAttach(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID));

    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID,
                                                                ENTITY_ID,
                                                                ENTITY_TYPE.toUpperCase(),
                                                                DOCUMENT_ID));
    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.updateEntityAttachments(USER_IDENTITY_ID,
                                                                 ENTITY_ID,
                                                                 ENTITY_TYPE,
                                                                 List.of(DOCUMENT_ID)));

    assertTrue(attachmentService.canEdit(USER_IDENTITY_ID, ENTITY_TYPE, ENTITY_ID, DOCUMENT_ID));
    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
  }

  /**
   * A rule that gives no right to attach of its own answers with its right to
   * edit.
   */
  @Test
  public void aRuleAttachesWithItsRightToEditByDefault() {
    AttachmentACLPlugin plugin = mock(AttachmentACLPlugin.class, CALLS_REAL_METHODS);
    doReturn(true).when(plugin).canEdit(1L, ENTITY_TYPE, String.valueOf(ENTITY_ID));
    doReturn(false).when(plugin).canEdit(2L, ENTITY_TYPE, String.valueOf(ENTITY_ID));

    assertTrue(plugin.canAttach(1L, ENTITY_TYPE, String.valueOf(ENTITY_ID)));
    assertFalse(plugin.canAttach(2L, ENTITY_TYPE, String.valueOf(ENTITY_ID)));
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
   * A type no access control covers takes no detach from a user, whatever their
   * rights on the document.
   */
  @Test
  public void aTypeWithNoRuleTakesNoDetach() throws Exception {
    doCallRealMethod().when(attachmentService).canDetach(anyLong(), anyString(), anyLong(), anyString());
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, "workflow")).thenReturn(List.of(visible(DOCUMENT_ID)));

    assertFalse(attachmentService.canDetach(USER_IDENTITY_ID, "workflow", ENTITY_ID, DOCUMENT_ID));
    assertFalse(attachmentService.canDetach(USER_IDENTITY_ID, "workflow", ENTITY_ID, ""));
    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.deleteAttachmentItemById(USER_IDENTITY_ID, ENTITY_ID, "workflow", DOCUMENT_ID));
    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.deleteAllEntityAttachments(USER_IDENTITY_ID, ENTITY_ID, "workflow"));
    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.updateEntityAttachments(USER_IDENTITY_ID, ENTITY_ID, "workflow", List.of()));
    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
  }

  /**
   * The files of a type with no rule are still listed, shown with the document's
   * own view and edit rights and as not removable.
   */
  @Test
  public void theFilesOfATypeWithNoRuleAreListedAsNotRemovable() throws Exception {
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, "workflow")).thenReturn(List.of(visible(DOCUMENT_ID)));

    List<Attachment> attachments = attachmentService.getAttachmentsByEntity(USER_IDENTITY_ID, ENTITY_ID, "workflow");

    assertEquals(1, attachments.size());
    assertTrue(attachments.get(0).getAcl().isCanView());
    assertTrue(attachments.get(0).getAcl().isCanEdit());
    assertFalse(attachments.get(0).getAcl().isCanDetach());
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
   * own case.
   */
  @Test
  public void aMixedCaseObjectTypeIsCoveredOnlyWhenSentWithItsOwnCase() throws Exception {
    when(userAcl.hasAclPlugin("agendaEvent")).thenReturn(true);
    when(userAcl.hasPermission("agendaEvent", "1", AclPlugin.EDIT_PERMISSION_TYPE, securityIdentity)).thenReturn(true);
    doReturn(new Attachment()).when(attachmentService)
                              .getAttachmentByIdByEntity("agendaEvent", ENTITY_ID, DOCUMENT_ID, USER_IDENTITY_ID);

    attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, "agendaEvent", DOCUMENT_ID);
    verify(attachmentStorage).linkAttachmentToEntity(ENTITY_ID, "agendaEvent", DOCUMENT_ID);

    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, "agendaevent", DOCUMENT_ID));
    verify(attachmentStorage, never()).linkAttachmentToEntity(ENTITY_ID, "agendaevent", DOCUMENT_ID);
    verify(userAcl, never()).hasPermission(eq("agendaevent"), anyString(), anyString(), any(org.exoplatform.services.security.Identity.class));
  }

  /**
   * An id that is not positive names no object. Mutant: the portal rule grants
   * it a right, or refuses zero only.
   */
  @Test
  public void anIdThatIsNotPositiveGetsNoRightFromThePortalRule() {
    when(userAcl.hasPermission(anyString(), anyString(), anyString(), any(org.exoplatform.services.security.Identity.class))).thenReturn(true);
    EntityAcl portalRule = new ObjectEntityAcl(userAcl, identityManager, "activity");

    for (long entityId : new long[] { 0, -1 }) {
      assertFalse(portalRule.canView(USER_IDENTITY_ID, entityId));
      assertFalse(portalRule.canEdit(USER_IDENTITY_ID, entityId));
      assertFalse(portalRule.canAttach(USER_IDENTITY_ID, entityId));
      assertFalse(portalRule.canDetach(USER_IDENTITY_ID, entityId));
    }
    verify(userAcl, never()).hasPermission(anyString(), anyString(), anyString(), any(org.exoplatform.services.security.Identity.class));
  }

  /**
   * A type no access control covers takes no attachment from a user, and is
   * logged once.
   */
  @Test
  public void aTypeWithNoRuleTakesNoAttachmentAndWarnsOnce() throws Exception {
    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, ENTITY_ID, "workflow", DOCUMENT_ID));
    assertThrows(IllegalAccessException.class,
                 () -> attachmentService.updateEntityAttachments(USER_IDENTITY_ID,
                                                                 ENTITY_ID,
                                                                 "Workflow",
                                                                 List.of(DOCUMENT_ID)));
    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());

    assertTrue(attachmentService.canView(USER_IDENTITY_ID, "workflow", ENTITY_ID, DOCUMENT_ID));
    assertTrue(attachmentService.canEdit(USER_IDENTITY_ID, "Workflow", ENTITY_ID, DOCUMENT_ID));
    doThrow(new AccessControlException("read")).when(session).checkPermission(DOCUMENT_PATH, PermissionType.READ);
    assertFalse(attachmentService.canView(USER_IDENTITY_ID, "workflow", ENTITY_ID, DOCUMENT_ID));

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
    attachmentService.addACLPlugin(aclPlugin);
    when(aclPlugin.canEdit(USER_IDENTITY_ID, ENTITY_TYPE, String.valueOf(ENTITY_ID))).thenReturn(true);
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
   * The list asks each right of the entity's rule once, whatever the number of
   * files, and the right on each document file by file.
   */
  @Test
  public void aListAsksTheEntityRuleOnceAndEachDocumentsRightPerFile() throws Exception {
    attachmentService.addACLPlugin(aclPlugin);
    String entityId = String.valueOf(ENTITY_ID);
    when(aclPlugin.canView(USER_IDENTITY_ID, ENTITY_TYPE, entityId)).thenReturn(true);
    when(aclPlugin.canEdit(USER_IDENTITY_ID, ENTITY_TYPE, entityId)).thenReturn(true);
    when(aclPlugin.canDetach(USER_IDENTITY_ID, ENTITY_TYPE, entityId)).thenReturn(true);
    documentNode("doc2", "/Users/doc2");
    documentNode("doc3", "/Users/doc3");
    doThrow(new AccessControlException("edit")).when(session).checkPermission("/Users/doc2", PermissionType.SET_PROPERTY);
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, ENTITY_TYPE)).thenReturn(List.of(visible(DOCUMENT_ID),
                                                                                             visible("doc2"),
                                                                                             visible("doc3")));

    List<Attachment> attachments = attachmentService.getAttachmentsByEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE);

    for (Attachment attachment : attachments) {
      assertTrue(attachment.getId(), attachment.getAcl().isCanView());
      assertTrue(attachment.getId(), attachment.getAcl().isCanDetach());
      assertEquals(attachment.getId(), !"doc2".equals(attachment.getId()), attachment.getAcl().isCanEdit());
    }
    verify(aclPlugin, times(1)).canView(USER_IDENTITY_ID, ENTITY_TYPE, entityId);
    verify(aclPlugin, times(1)).canEdit(USER_IDENTITY_ID, ENTITY_TYPE, entityId);
    verify(aclPlugin, times(1)).canDetach(USER_IDENTITY_ID, ENTITY_TYPE, entityId);
  }

  /**
   * The entity's rule is asked only for a right the user holds on a document: a
   * list of files the user can't read is returned without asking it.
   */
  @Test
  public void aListAsksTheEntityRuleOnlyForARightHeldOnADocument() throws Exception {
    attachmentService.addACLPlugin(aclPlugin);
    doThrow(new IllegalArgumentException("identity")).when(aclPlugin).canView(eq(0L), anyString(), anyString());
    doThrow(new IllegalArgumentException("identity")).when(aclPlugin).canEdit(eq(0L), anyString(), anyString());
    doThrow(new IllegalArgumentException("identity")).when(aclPlugin).canDetach(eq(0L), anyString(), anyString());
    doThrow(new AccessControlException("read")).when(session).checkPermission(eq(DOCUMENT_PATH), anyString());
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, ENTITY_TYPE)).thenReturn(List.of(hidden(DOCUMENT_ID)));

    List<Attachment> attachments = attachmentService.getAttachmentsByEntity(0, ENTITY_ID, ENTITY_TYPE);

    assertEquals(1, attachments.size());
    assertFalse(attachments.get(0).getAcl().isCanView());
    assertFalse(attachments.get(0).getAcl().isCanEdit());
    assertFalse(attachments.get(0).getAcl().isCanDetach());
    verify(aclPlugin, never()).canView(anyLong(), anyString(), anyString());
    verify(aclPlugin, never()).canEdit(anyLong(), anyString(), anyString());
    verify(aclPlugin, never()).canDetach(anyLong(), anyString(), anyString());
  }

  /**
   * Every right the entity's rule refuses is refused on each file of the list.
   */
  @Test
  public void aListGivesNoRightTheEntityRuleRefuses() throws Exception {
    attachmentService.addACLPlugin(aclPlugin);
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, ENTITY_TYPE)).thenReturn(List.of(visible(DOCUMENT_ID)));

    Permission acl = attachmentService.getAttachmentsByEntity(USER_IDENTITY_ID, ENTITY_ID, ENTITY_TYPE).get(0).getAcl();

    assertTrue(acl.isCanAccess());
    assertFalse(acl.isCanView());
    assertFalse(acl.isCanEdit());
    assertFalse(acl.isCanDetach());
  }

  /**
   * A list of a portal object type is detachable file by file on the right to
   * remove the document.
   */
  @Test
  public void aListOfAPortalObjectTypeIsDetachableOnTheRightToRemoveEachDocument() throws Exception {
    when(userAcl.hasAclPlugin("activity")).thenReturn(true);
    when(userAcl.hasPermission("activity", "1", AclPlugin.VIEW_PERMISSION_TYPE, securityIdentity)).thenReturn(true);
    when(userAcl.hasPermission("activity", "1", AclPlugin.EDIT_PERMISSION_TYPE, securityIdentity)).thenReturn(true);
    documentNode("doc2", "/Users/doc2");
    doThrow(new AccessControlException("remove")).when(session).checkPermission("/Users/doc2", PermissionType.REMOVE);
    when(attachmentStorage.getAttachmentsByEntity(ENTITY_ID, "activity")).thenReturn(List.of(visible(DOCUMENT_ID),
                                                                                             visible("doc2")));

    List<Attachment> attachments = attachmentService.getAttachmentsByEntity(USER_IDENTITY_ID, ENTITY_ID, "activity");

    assertTrue(attachments.get(0).getAcl().isCanDetach());
    assertFalse(attachments.get(1).getAcl().isCanDetach());
    assertTrue(attachments.get(1).getAcl().isCanView());
    assertTrue(attachments.get(1).getAcl().isCanEdit());
    verify(userAcl, times(1)).hasPermission("activity", "1", AclPlugin.VIEW_PERMISSION_TYPE, securityIdentity);
  }

  /**
   * A file is moved before its entity is saved: the right to edit the document
   * decides, and the entity's rule is not asked.
   */
  @Test
  public void aMoveForAnEntityNotSavedYetAsksTheRightToEditTheDocument() throws Exception {
    attachmentService.addACLPlugin(aclPlugin);
    ExtendedSession moveSession = mock(ExtendedSession.class);
    Node node = attachmentNode(false);
    when(moveSession.getNodeByUUID(ATTACHMENT_ID)).thenReturn(node);
    when(moveSession.getNodeByIdentifier(ATTACHMENT_ID)).thenReturn(node);

    move(moveSession, folder(false), ENTITY_TYPE, 0);

    verify(moveSession).checkPermission(ATTACHMENT_PATH, PermissionType.SET_PROPERTY);
    verify(moveSession).move(anyString(), anyString());

    doThrow(new AccessControlException("edit")).when(moveSession)
                                               .checkPermission(ATTACHMENT_PATH, PermissionType.SET_PROPERTY);
    assertThrows(IllegalAccessException.class, () -> move(moveSession, folder(false), ENTITY_TYPE, 0));

    verify(moveSession, times(1)).move(anyString(), anyString());
    verify(aclPlugin, never()).canEdit(anyLong(), anyString(), anyString());
  }

  /**
   * A file of a saved entity is moved on the answer of the entity's rule, the
   * right to edit the document being held.
   */
  @Test
  public void aMoveForASavedEntityIsRefusedWhenItsRuleRefusesTheEdit() throws Exception {
    attachmentService.addACLPlugin(aclPlugin);
    ExtendedSession moveSession = mock(ExtendedSession.class);
    Node node = attachmentNode(false);
    when(moveSession.getNodeByUUID(ATTACHMENT_ID)).thenReturn(node);
    when(moveSession.getNodeByIdentifier(ATTACHMENT_ID)).thenReturn(node);

    assertThrows(IllegalAccessException.class, () -> move(moveSession, folder(false), ENTITY_TYPE, 5));

    verify(aclPlugin).canEdit(USER_IDENTITY_ID, ENTITY_TYPE, "5");
    verify(moveSession, never()).move(anyString(), anyString());
  }

  /**
   * An entity without an id takes no link, change of list or detach.
   */
  @Test
  public void anEntityNotSavedYetTakesNoLinkUpdateOrDetach() throws Exception {
    attachmentService.addACLPlugin(aclPlugin);

    assertThrows(IllegalArgumentException.class,
                 () -> attachmentService.linkAttachmentToEntity(USER_IDENTITY_ID, 0, ENTITY_TYPE, DOCUMENT_ID));
    assertThrows(IllegalArgumentException.class,
                 () -> attachmentService.updateEntityAttachments(USER_IDENTITY_ID, 0, ENTITY_TYPE, List.of(DOCUMENT_ID)));
    assertThrows(IllegalArgumentException.class,
                 () -> attachmentService.deleteAttachmentItemById(USER_IDENTITY_ID, 0, ENTITY_TYPE, DOCUMENT_ID));
    assertThrows(IllegalArgumentException.class,
                 () -> attachmentService.deleteAllEntityAttachments(USER_IDENTITY_ID, 0, ENTITY_TYPE));

    verify(attachmentStorage, never()).linkAttachmentToEntity(anyLong(), anyString(), anyString());
    verify(attachmentStorage, never()).deleteAttachmentItemByIdByEntity(anyLong(), anyString(), anyString());
  }

  /**
   * Registers a readable document of the repository
   */
  private void documentNode(String documentId, String path) throws Exception {
    Node node = mock(Node.class);
    when(node.getPath()).thenReturn(path);
    when(session.getNodeByIdentifier(documentId)).thenReturn(node);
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
