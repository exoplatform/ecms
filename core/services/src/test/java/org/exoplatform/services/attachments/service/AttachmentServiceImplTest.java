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
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

import java.security.AccessControlException;
import java.util.List;

import javax.jcr.Node;

import javax.jcr.ItemNotFoundException;

import org.junit.Before;
import org.junit.Test;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.model.Permission;
import org.exoplatform.services.attachments.plugin.AttachmentACLPlugin;
import org.exoplatform.services.attachments.storage.AttachmentStorage;
import org.exoplatform.portal.config.UserACL;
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
 * shown to them, so a save of what they were shown must not detach it.
 */
public class AttachmentServiceImplTest {

  private static final long       USER_IDENTITY_ID  = 5;

  private static final long       ENTITY_ID         = 1;

  private static final String     ENTITY_TYPE       = "task";

  private final AttachmentStorage attachmentStorage = mock(AttachmentStorage.class);

  private static final String     DOCUMENT_ID       = "doc1";

  private static final String     DOCUMENT_PATH     = "/Users/doc1";

  private final ExtendedSession   session           = mock(ExtendedSession.class);

  private final AttachmentACLPlugin aclPlugin       = mock(AttachmentACLPlugin.class);

  private final UserACL         userAcl           = mock(UserACL.class);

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
                                                      mock(ManageDriveService.class),
                                                      mock(NodeHierarchyCreator.class),
                                                      mock(NodeFinder.class),
                                                      mock(LinkManager.class)));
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
