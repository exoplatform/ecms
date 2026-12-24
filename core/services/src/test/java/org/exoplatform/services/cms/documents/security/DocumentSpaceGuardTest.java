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
package org.exoplatform.services.cms.documents.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.Workspace;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.services.cms.BasePath;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;

import io.meeds.social.space.security.SpaceSecurityAudit;
import io.meeds.social.space.security.model.SpaceSecuritySettings;
import io.meeds.social.space.security.service.SpaceSecurityService;

/**
 * Pins which space a document belongs to, decided from the node as stored,
 * and the grant decisions under "Limit Access Management".
 */
@RunWith(MockitoJUnitRunner.class)
public class DocumentSpaceGuardTest {

  private static final String           DOCUMENT_PATH = "/Groups/spaces/marketing/Documents/a.docx";

  private static final String           MARY_HOME     = "/Users/m___/ma___/mar___/mary";

  @Mock
  private SpaceService                  spaceService;

  @Mock
  private SpaceSecurityService          spaceSecurityService;

  @Mock
  private NodeHierarchyCreator          nodeHierarchyCreator;

  @Mock
  private LinkManager                   linkManager;

  @Mock
  private TrashService                  trashService;

  @Mock
  private RepositoryService             repositoryService;

  private MockedStatic<SpaceSecurityAudit> audit;

  private DocumentSpaceGuard            guard;

  private Space                         space;

  @Before
  public void setUp() throws Exception {
    audit = mockStatic(SpaceSecurityAudit.class);
    guard = spy(new DocumentSpaceGuard(spaceService,
                                       spaceSecurityService,
                                       nodeHierarchyCreator,
                                       linkManager,
                                       trashService,
                                       repositoryService));
    ExtendedNode trashHome = mock(ExtendedNode.class);
    lenient().when(trashHome.getPath()).thenReturn("/Trash");
    lenient().when(trashService.getTrashHomeNode()).thenReturn(trashHome);
    lenient().when(trashService.isInTrash(any())).thenAnswer(invocation -> ((Node) invocation.getArgument(0)).getPath()
                                                                                                         .startsWith("/Trash/"));
    lenient().when(nodeHierarchyCreator.getJcrPath(BasePath.CMS_GROUPS_PATH)).thenReturn("/Groups");
    space = new Space();
    space.setId(5L);
    space.setGroupId("/spaces/marketing");
    lenient().when(spaceService.getSpaceByGroupId("/spaces/marketing")).thenReturn(space);
  }

  @After
  public void tearDown() {
    audit.close();
  }

  @Test
  public void testSpaceOfADocumentInASpaceDrive() throws Exception {
    assertEquals(space, guard.getDocumentSpace(node(DOCUMENT_PATH)));
  }

  @Test
  public void testSpaceOfAPersonalDocument() throws Exception {
    assertNull(guard.getDocumentSpace(node("/Users/m___/ma___/mar___/mary/Private/a.docx")));
  }

  @Test
  public void testSpaceOfASymlinkIsItsTarget() throws Exception {
    ExtendedNode link = node("/Groups/spaces/other/Documents/Shared/a.docx");
    ExtendedNode target = node(DOCUMENT_PATH);
    when(linkManager.isLink(link)).thenReturn(true);
    when(linkManager.getTarget(link, true)).thenReturn(target);
    assertEquals(space, guard.getDocumentSpace(link));
  }

  @Test
  public void testSpaceOfAVersionIsItsVersionableNode() throws Exception {
    ExtendedNode version = node("/jcr:system/jcr:versionStorage/x/1/jcr:frozenNode");
    when(version.isNodeType("nt:frozenNode")).thenReturn(true);
    Property frozenUuid = mock(Property.class);
    when(frozenUuid.getString()).thenReturn("doc-id");
    when(version.getProperty("jcr:frozenUuid")).thenReturn(frozenUuid);
    ExtendedSession session = mock(ExtendedSession.class);
    when(version.getSession()).thenReturn(session);
    ExtendedNode document = node(DOCUMENT_PATH);
    when(session.getNodeByIdentifier("doc-id")).thenReturn(document);
    assertEquals(space, guard.getDocumentSpace(version));
  }

  @Test
  public void testSpaceOfATrashedDocumentIsItsRestorePath() throws Exception {
    ExtendedNode trashedDocument = nodeInWorkspace("/Trash/folder/a.docx");
    doReturn(new RestoreLocation("/Trash/folder", "/Groups/spaces/marketing/Documents/folder")).when(guard)
                                                                                             .getRestoreLocation("collaboration",
                                                                                                                 "/Trash",
                                                                                                                 "/Trash/folder/a.docx");

    assertEquals(space, guard.getDocumentSpace(trashedDocument));
    verify(trashedDocument, never()).getParent();
  }

  @Test
  public void testSpaceOfAQuarantinedDocumentIsItsRestorePath() throws Exception {
    ExtendedNode quarantinedDocument = nodeInWorkspace("/Quarantine/a.docx[2]");
    doReturn(new RestoreLocation("/Quarantine/a.docx[2]", "/Groups/spaces/marketing/Documents/a.docx")).when(guard)
                                                                                                        .getRestoreLocation("collaboration",
                                                                                                                            "/Quarantine",
                                                                                                                            "/Quarantine/a.docx[2]");

    assertEquals(space, guard.getDocumentSpace(quarantinedDocument));
  }

  /**
   * The Recycle Bin keeps an item deleted from a space under that space's bin
   * folder, <trash home>/Groups/spaces/<x>/<item>: the space is read from the
   * restore path of the item trashed, the node carrying exo:restoreLocation,
   * followed by the document's path below it, never from the first folder
   * under the trash home (pinned on the repository,
   * DocumentSpaceGuardRepositoryTest). Mutant: the stored path read without
   * the restore location getRestoreLocation answers, no space found.
   */
  @Test
  public void testSpaceOfADocumentInASpacesBinIsReadFromTheItemTrashed() throws Exception {
    String path = "/Trash/Groups/spaces/marketing/folder/a.docx";
    ExtendedNode trashedDocument = nodeInWorkspace(path);
    doReturn(new RestoreLocation("/Trash/Groups/spaces/marketing/folder",
                                 "/Groups/spaces/marketing/Documents/folder")).when(guard)
                                                                              .getRestoreLocation("collaboration", "/Trash", path);

    assertEquals(space, guard.getDocumentSpace(trashedDocument));
    assertEquals("/Groups/spaces/marketing", guard.getStoredDriveRoot(trashedDocument));
  }

  /**
   * The folder a node of the trash is stored in: for the item trashed itself,
   * under a bin folder or directly under the trash home, the folder its
   * restore path lies in; for a node of a trashed folder, its parent; for an
   * unmarked node directly under the trash home, and for an item with no
   * restore path, none. Mutants: the item's own parent read, a bin folder;
   * the trash home answered for an unmarked node directly under it; the
   * restore parent read for a node of a trashed folder.
   */
  @Test
  public void testTheStoredParentOfANodeInTheTrash() throws Exception {
    String item = "/Trash/Groups/spaces/marketing/a.docx";
    doReturn(new RestoreLocation(item, "/Groups/spaces/marketing/Documents/f/a.docx")).when(guard)
                                                                                    .getRestoreLocation("collaboration",
                                                                                                        "/Trash",
                                                                                                        item);
    assertEquals("/Groups/spaces/marketing/Documents/f", guard.getStoredParentPath(nodeInWorkspace(item)));

    String child = "/Trash/Groups/spaces/marketing/folder/a.docx";
    doReturn(new RestoreLocation("/Trash/Groups/spaces/marketing/folder",
                                 "/Groups/spaces/marketing/Documents/folder")).when(guard)
                                                                              .getRestoreLocation("collaboration",
                                                                                                  "/Trash",
                                                                                                  child);
    assertEquals("/Trash/Groups/spaces/marketing/folder", guard.getStoredParentPath(nodeInWorkspace(child)));

    doReturn(null).when(guard).getRestoreLocation("collaboration", "/Trash", "/Trash/Groups");
    assertNull(guard.getStoredParentPath(nodeInWorkspace("/Trash/Groups")));

    doReturn(new RestoreLocation("/Trash/b.docx", null)).when(guard).getRestoreLocation("collaboration", "/Trash", "/Trash/b.docx");
    assertNull(guard.getStoredParentPath(nodeInWorkspace("/Trash/b.docx")));

    assertEquals("/Groups/spaces/marketing/Documents", guard.getStoredParentPath(node(DOCUMENT_PATH)));
  }

  /**
   * The restore location is the outermost node carrying exo:restoreLocation
   * below the trash home, read through a system session: a folder of the bin
   * left with a mark after a failed removal is no item, and a mark a
   * document of a trashed folder kept from an earlier stay in the trash is
   * not read. The ecms test repository does not register documents'
   * exo:recycleBinFolder, so this case is pinned on mocks. Mutants: a marked
   * folder of the bin read as the item; the nearest mark read, the
   * document's stale one.
   */
  @Test
  public void testTheRestoreLocationIsTheOutermostItemBelowTheTrashHomeAndNoFolderOfTheBin() throws Exception {
    Session systemSession = mock(Session.class);
    SessionProvider systemProvider = mock(SessionProvider.class);
    ManageableRepository repository = mock(ManageableRepository.class);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    when(systemProvider.getSession("collaboration", repository)).thenReturn(systemSession);
    String folder = "/Trash/Groups/spaces/marketing/folder";
    binNode(systemSession, "/Trash/Groups", true, true, null);
    binNode(systemSession, "/Trash/Groups/spaces", false, true, null);
    binNode(systemSession, "/Trash/Groups/spaces/marketing", false, true, null);
    binNode(systemSession, folder, true, false, "/Groups/spaces/marketing/Documents/folder");
    binNode(systemSession, folder + "/a.docx", true, false, "/Groups/spaces/sales/Documents/a.docx");
    try (MockedStatic<SessionProvider> providers = mockStatic(SessionProvider.class)) {
      providers.when(SessionProvider::createSystemProvider).thenReturn(systemProvider);

      assertEquals(new RestoreLocation(folder, "/Groups/spaces/marketing/Documents/folder"),
                   guard.getRestoreLocation("collaboration", "/Trash", folder + "/a.docx"));
    }
    verify(systemProvider).close();
  }

  /**
   * The trash home unreadable, a trashed document's space fails to resolve,
   * so the callers fail closed, while a document of a space's drive, of the
   * quarantine or of a personal drive is still resolved, the trash home never
   * read for them. Mutants: the unreadable trash home taken for no trash, a
   * trashed document of a space answered as no space's; the trash home read
   * for every document outside the groups' drives, a personal one refused.
   */
  @Test
  public void testTheSpaceOfATrashedDocumentFailsWhenTheTrashHomeCannotBeRead() throws Exception {
    when(trashService.getTrashHomeNode()).thenReturn(null);
    ExtendedNode quarantinedDocument = nodeInWorkspace("/Quarantine/a.docx");
    doReturn(new RestoreLocation("/Quarantine/a.docx", "/Groups/spaces/marketing/Documents/a.docx")).when(guard)
                                                                                                     .getRestoreLocation("collaboration",
                                                                                                                         "/Quarantine",
                                                                                                                         "/Quarantine/a.docx");

    assertThrows(RepositoryException.class, () -> guard.getDocumentSpace(nodeInWorkspace("/Trash/folder/a.docx")));
    assertNull(guard.getDocumentSpace(node("/Users/m___/ma___/mar___/mary/Private/a.docx")));
    assertEquals(space, guard.getDocumentSpace(node("/Groups/spaces/marketing/Documents/a.docx")));
    assertEquals(space, guard.getDocumentSpace(quarantinedDocument));
  }

  @Test
  public void testATrashedDocumentWithNoRestorePathBelongsToNoSpace() throws Exception {
    ExtendedNode trashedDocument = nodeInWorkspace("/Trash/a.docx");
    doReturn(new RestoreLocation("/Trash/a.docx", null)).when(guard).getRestoreLocation("collaboration", "/Trash", "/Trash/a.docx");
    ExtendedNode unmarkedDocument = nodeInWorkspace("/Trash/Groups/b.docx");
    doReturn(null).when(guard).getRestoreLocation("collaboration", "/Trash", "/Trash/Groups/b.docx");

    assertNull(guard.getDocumentSpace(trashedDocument));
    assertNull(guard.getDocumentSpace(unmarkedDocument));
  }

  @Test
  public void testAPersonalDocumentBelongsToNoSpaceWithoutReadingAboveIt() throws Exception {
    // the user's session cannot read the folders above the user's own drive
    ExtendedNode personalDocument = node("/Users/j___/jo___/joh___/john/Private/plan.docx");
    lenient().when(personalDocument.getDepth()).thenReturn(7);
    lenient().when(personalDocument.getParent()).thenThrow(new AccessDeniedException("Access denied"));

    assertNull(guard.getDocumentSpace(personalDocument));
    assertTrue(guard.newGrantOperation("john", DocumentGrantOperation.SOURCE_TASK)
                    .canGrant(personalDocument, "*:/spaces/target"));
    verify(personalDocument, never()).getParent();
    verify(guard, never()).getRestoreLocation(anyString(), anyString(), anyString());
  }

  @Test
  public void testGrantAllowedWhenLimitAccessManagementIsOff() throws Exception {
    when(spaceSecurityService.getSettings(5L)).thenReturn(new SpaceSecuritySettings(false, false, true));
    assertTrue(guard.newGrantOperation("mary", DocumentGrantOperation.SOURCE_NEWS).canGrant(node(DOCUMENT_PATH), "*:/spaces/target"));
    verify(spaceSecurityService, never()).canManageDocumentsAccess(any(), any(), anyString());
  }

  @Test
  public void testGrantSkippedForARefusedMemberAndSettingsReadOncePerSpace() throws Exception {
    SpaceSecuritySettings settings = new SpaceSecuritySettings(true, false, true);
    when(spaceSecurityService.getSettings(5L)).thenReturn(settings);
    when(spaceSecurityService.canManageDocumentsAccess(space, settings, "mary")).thenReturn(false);
    DocumentGrantOperation operation = guard.newGrantOperation("mary", DocumentGrantOperation.SOURCE_ACTIVITY_SHARE);

    assertFalse(operation.canGrant(node(DOCUMENT_PATH), "*:/spaces/target"));
    assertFalse(operation.canGrant(node("/Groups/spaces/marketing/Documents/b.docx"), "*:/spaces/target"));

    verify(spaceSecurityService, times(1)).getSettings(5L);
    audit.verify(() -> SpaceSecurityAudit.grantSkipped(5L, "id", "*:/spaces/target", "activityShare"), times(2));
  }

  @Test
  public void testGrantAllowedForAPublisher() throws Exception {
    SpaceSecuritySettings settings = new SpaceSecuritySettings(true, false, true);
    when(spaceSecurityService.getSettings(5L)).thenReturn(settings);
    when(spaceSecurityService.canManageDocumentsAccess(space, settings, "pub")).thenReturn(true);
    assertTrue(guard.newGrantOperation("pub", DocumentGrantOperation.SOURCE_TASK).canGrant(node(DOCUMENT_PATH), "mary"));
    audit.verify(() -> SpaceSecurityAudit.grantSkipped(anyLong(), any(), any(), any()), never());
  }

  @Test
  public void testGrantWithNoUserSkippedUnderLimitAccessManagement() throws Exception {
    when(spaceSecurityService.getSettings(5L)).thenReturn(new SpaceSecuritySettings(true, false, true));
    assertFalse(guard.newGrantOperation(null, DocumentGrantOperation.SOURCE_NEWS).canGrant(node(DOCUMENT_PATH), "any"));
    verify(spaceSecurityService, never()).canManageDocumentsAccess(any(), any(), any());
  }

  /**
   * "Keep documents inside the space" refuses, whoever the actor, a grant to a
   * target outside the document's space (eXip 7.3.0.51, rows #10, #12, #13):
   * another space's group, a sub-space (a group of its own, named after the
   * sub-space: here one whose name starts with the space's), a group below the
   * space's group, everyone, a platform group, a user who is not a committed
   * member. A membership of the space's own group, a committed member and an
   * identity of the drive root's access list are granted, the settings read
   * once. Mutants: the rule removed, the classifier inverted, the members read
   * from another space, the drive root's identities left out.
   */
  @Test
  public void testGrantOutsideTheSpaceSkippedWhenItsDocumentsAreKeptInside() throws Exception {
    SpaceSecuritySettings settings = new SpaceSecuritySettings(false, true, true);
    when(spaceSecurityService.getSettings(5L)).thenReturn(settings);
    when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(true);
    when(spaceSecurityService.getCommittedMembers(eq(5L), any())).thenAnswer(invocation -> {
      Collection<String> users = invocation.getArgument(1);
      return users.contains("member") ? Set.of("member") : Set.of();
    });
    doReturn(Set.of("*:/platform/administrators")).when(guard).getDriveRootIdentities(eq(space), any());
    DocumentGrantOperation operation = guard.newGrantOperation("root", DocumentGrantOperation.SOURCE_ACTIVITY_SHARE);
    Node document = node(DOCUMENT_PATH);

    assertFalse(operation.canGrant(document, "*:/spaces/target"));
    assertFalse(operation.canGrant(document, "*:/spaces/marketing_team"));
    assertFalse(operation.canGrant(document, "*:/spaces/marketing/sub"));
    assertFalse(operation.canGrant(document, "any"));
    assertFalse(operation.canGrant(document, "*:/platform/users"));
    assertFalse(operation.canGrant(document, "visitor"));
    assertTrue(operation.canGrant(document, "*:/spaces/marketing"));
    assertTrue(operation.canGrant(document, "member:/spaces/marketing"));
    assertTrue(operation.canGrant(document, "member"));
    assertTrue(operation.canGrant(document, "*:/platform/administrators"));

    verify(spaceSecurityService, times(1)).getSettings(5L);
    verify(spaceSecurityService, never()).canManageDocumentsAccess(any(), any(), anyString());
    audit.verify(() -> SpaceSecurityAudit.grantSkipped(5L, "id", "any", "activityShare"));
    audit.verify(() -> SpaceSecurityAudit.grantSkipped(anyLong(), any(), any(), any()), times(6));
  }

  /**
   * A shortcut for a target that already reads the document grants no access:
   * "Limit Access Management" does not decide it, even for an actor it would
   * refuse, while "Keep documents inside the space" keeps it out of a target
   * outside the document's space, recorded as a skipped grant (eXip 7.3.0.51,
   * row #10). One operation reads a space's settings and its drive root once
   * for both decisions. Mutants: the limit rule asked, the kept-inside rule
   * left out, the settings read per decision.
   */
  @Test
  public void testAShortcutToAReaderIsDecidedByKeepDocumentsInsideAlone() throws Exception {
    SpaceSecuritySettings settings = new SpaceSecuritySettings(true, true, true);
    when(spaceSecurityService.getSettings(5L)).thenReturn(settings);
    when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(true);
    doReturn(Set.of()).when(guard).getDriveRootIdentities(eq(space), any());
    DocumentGrantOperation operation = guard.newGrantOperation("mary", DocumentGrantOperation.SOURCE_ACTIVITY_SHARE);
    Node document = node(DOCUMENT_PATH);

    assertFalse(operation.canShareToReader(document, "*:/spaces/target"));
    assertTrue(operation.canShareToReader(document, "*:/spaces/marketing"));
    verify(spaceSecurityService, never()).canManageDocumentsAccess(any(), any(), any());
    audit.verify(() -> SpaceSecurityAudit.grantSkipped(5L, "id", "*:/spaces/target", "activityShare"));
    when(spaceSecurityService.canManageDocumentsAccess(space, settings, "mary")).thenReturn(true);
    assertFalse(operation.canGrant(document, "*:/spaces/target"));
    verify(spaceSecurityService, times(1)).getSettings(5L);
    verify(guard, times(1)).getDriveRootIdentities(eq(space), any());

    when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(false);
    assertTrue(guard.newGrantOperation("mary", DocumentGrantOperation.SOURCE_ACTIVITY_SHARE)
                    .canShareToReader(document, "*:/spaces/target"));
  }

  /**
   * A publisher whom "Limit Access Management" lets grant is still refused a
   * target outside a space keeping its documents inside. Mutant: the kept
   * inside rule read only when Limit Access Management is off.
   */
  @Test
  public void testGrantOutsideTheSpaceSkippedForAPublisherWhenItsDocumentsAreKeptInside() throws Exception {
    SpaceSecuritySettings settings = new SpaceSecuritySettings(true, true, true);
    when(spaceSecurityService.getSettings(5L)).thenReturn(settings);
    when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(true);
    when(spaceSecurityService.canManageDocumentsAccess(space, settings, "pub")).thenReturn(true);
    doReturn(Set.of()).when(guard).getDriveRootIdentities(eq(space), any());
    DocumentGrantOperation operation = guard.newGrantOperation("pub", DocumentGrantOperation.SOURCE_NEWS);

    assertFalse(operation.canGrant(node(DOCUMENT_PATH), "*:/spaces/target"));
    assertTrue(operation.canGrant(node(DOCUMENT_PATH), "*:/spaces/marketing"));
  }

  @Test
  public void testGrantToAUserSkippedWhenItsMembershipCannotBeRead() throws Exception {
    SpaceSecuritySettings settings = new SpaceSecuritySettings(false, true, true);
    when(spaceSecurityService.getSettings(5L)).thenReturn(settings);
    when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(true);
    when(spaceSecurityService.getCommittedMembers(eq(5L), any())).thenThrow(new IllegalStateException("database"));
    doReturn(Set.of()).when(guard).getDriveRootIdentities(eq(space), any());

    assertFalse(guard.newGrantOperation("root", DocumentGrantOperation.SOURCE_TASK).canGrant(node(DOCUMENT_PATH), "member"));
  }

  @Test
  public void testGrantSkippedWhenTheSettingsCannotBeRead() throws Exception {
    when(spaceSecurityService.getSettings(5L)).thenThrow(new ObjectNotFoundException("gone"));
    assertFalse(guard.newGrantOperation("root", DocumentGrantOperation.SOURCE_NEWS).canGrant(node(DOCUMENT_PATH), "any"));
  }

  @Test
  public void testAccessManagementRefusalIsReported() throws Exception {
    SpaceSecuritySettings settings = new SpaceSecuritySettings(true, false, true);
    when(spaceSecurityService.getSettings(5L)).thenReturn(settings);
    when(spaceSecurityService.canManageDocumentsAccess(space, settings, "mary")).thenReturn(false);

    assertFalse(guard.canManageAccess(node(DOCUMENT_PATH), "mary", "legacyWebDAV"));
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "id", "changePermissions", "mary", "legacyWebDAV"));

    assertFalse(guard.canManageAccess(node(DOCUMENT_PATH), "mary", null));
    audit.verify(() -> SpaceSecurityAudit.actionRefused(anyLong(), any(), any(), any(), any()), times(1));
  }

  @Test
  public void testAPersonalPathIsNoSpaceWhateverItsSegments() throws Exception {
    // used only by a resolution that reads the space's name off a personal path
    lenient().when(spaceService.getSpaceByGroupId(anyString())).thenReturn(space);

    assertNull(guard.getDocumentSpace(node("/Users/m___/ma___/mar___/mary/Private/Groups/spaces/marketing/a.docx")));
  }

  @Test
  public void testAGrantOnADocumentOfNoSpaceIsWritten() throws Exception {
    assertTrue(guard.newGrantOperation("mary", DocumentGrantOperation.SOURCE_TASK)
                    .canGrant(node("/Users/m___/ma___/mar___/mary/Private/a.docx"), "john"));
    verify(spaceSecurityService, never()).getSettings(anyLong());
  }

  @Test
  public void testAGrantIsSkippedWhenTheDocumentSpaceCannotBeRead() throws Exception {
    ExtendedNode unreadable = node(DOCUMENT_PATH);
    when(unreadable.isNodeType("nt:frozenNode")).thenThrow(new RepositoryException("unreadable"));

    assertFalse(guard.newGrantOperation("root", DocumentGrantOperation.SOURCE_TASK).canGrant(unreadable, "john"));
  }

  @Test
  public void testTheAccessOfADocumentOfNoSpaceIsManaged() throws Exception {
    assertTrue(guard.canManageAccess(node("/Users/m___/ma___/mar___/mary/Private/a.docx"), "mary", "legacyWebDAV"));
    verify(spaceSecurityService, never()).getSettings(anyLong());
  }

  /**
   * Nobody is exempt: the platform administrator who manages the space's
   * documents' access is refused an access list change while the space keeps
   * its documents inside, and the refusal is reported once, on the settings
   * read once.
   */
  @Test
  public void testAccessListChangeRefusedWhenTheSpaceKeepsItsDocumentsInside() throws Exception {
    SpaceSecuritySettings settings = new SpaceSecuritySettings(false, true, true);
    when(spaceSecurityService.getSettings(5L)).thenReturn(settings);
    when(spaceSecurityService.canManageDocumentsAccess(space, settings, "root")).thenReturn(true);
    when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(true);

    assertEquals(DocumentSpaceGuard.KEPT_INSIDE_SHARE, guard.getAccessListChangeRefusal(node(DOCUMENT_PATH), "root", "legacyWebDAV"));

    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "id", "changePermissions", "root", "legacyWebDAV"));
    verify(spaceSecurityService, times(1)).getSettings(5L);
  }

  @Test
  public void testAccessListChangeRefusedOnLimitedAccessManagementFirst() throws Exception {
    SpaceSecuritySettings settings = new SpaceSecuritySettings(true, true, true);
    when(spaceSecurityService.getSettings(5L)).thenReturn(settings);
    when(spaceSecurityService.canManageDocumentsAccess(space, settings, "mary")).thenReturn(false);
    // read only by a decision asking "Keep documents inside the space" first
    lenient().when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(true);

    assertEquals(DocumentSpaceGuard.ACCESS_MANAGEMENT_LIMITED,
                 guard.getAccessListChangeRefusal(node(DOCUMENT_PATH), "mary", "legacyWebDAV"));
  }

  @Test
  public void testAccessListChangeAllowedWhenNeitherSettingRefuses() throws Exception {
    SpaceSecuritySettings settings = new SpaceSecuritySettings(false, false, true);
    when(spaceSecurityService.getSettings(5L)).thenReturn(settings);
    when(spaceSecurityService.canManageDocumentsAccess(space, settings, "mary")).thenReturn(true);
    when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(false);

    assertNull(guard.getAccessListChangeRefusal(node(DOCUMENT_PATH), "mary", "legacyWebDAV"));
    audit.verify(() -> SpaceSecurityAudit.actionRefused(anyLong(), any(), any(), any(), any()), never());
  }

  @Test
  public void testAccessListChangeOfADocumentOfNoSpaceIsAllowed() throws Exception {
    assertNull(guard.getAccessListChangeRefusal(node("/Users/m___/ma___/mar___/mary/Private/a.docx"), "mary", "legacyWebDAV"));
    verify(spaceSecurityService, never()).getSettings(anyLong());
  }

  @Test
  public void testAccessListChangeRefusedWhenTheSettingsCannotBeRead() throws Exception {
    when(spaceSecurityService.getSettings(5L)).thenThrow(new ObjectNotFoundException("gone"));

    assertEquals(DocumentSpaceGuard.ACCESS_MANAGEMENT_LIMITED,
                 guard.getAccessListChangeRefusal(node(DOCUMENT_PATH), "root", "legacyWebDAV"));
  }

  /**
   * "Limit Access Management" alone decides whether a user manages access:
   * "Keep documents inside the space" refuses only the changes of
   * {@link DocumentSpaceGuard#getAccessListChangeRefusal}.
   */
  @Test
  public void testManagingAccessIgnoresKeepingDocumentsInside() throws Exception {
    SpaceSecuritySettings settings = new SpaceSecuritySettings(false, true, true);
    when(spaceSecurityService.getSettings(5L)).thenReturn(settings);
    when(spaceSecurityService.canManageDocumentsAccess(space, settings, "mary")).thenReturn(true);

    assertTrue(guard.canManageAccess(node(DOCUMENT_PATH), "mary", "legacyWebDAV"));
    verify(spaceSecurityService, never()).isDocumentsKeptInside(any());
  }

  @Test
  public void testAccessManagementIsRefusedWhenTheSettingsCannotBeRead() throws Exception {
    when(spaceSecurityService.getSettings(5L)).thenThrow(new ObjectNotFoundException("gone"));

    assertFalse(guard.canManageAccess(node(DOCUMENT_PATH), "root", "legacyWebDAV"));
  }

  @Test
  public void testTheSpaceOfAPathIsReadFromItsSegmentsWithoutANode() {
    assertEquals(space, guard.getPathSpace("/Groups/spaces/marketing/Documents/new.docx"));
    assertNull(guard.getPathSpace("/Groups/spaces/"));
    assertNull(guard.getPathSpace("/Users/m___/ma___/mar___/mary/Private/new.docx"));
    assertNull(guard.getPathSpace(null));
  }

  @Test
  public void testKeepingDocumentsInsideIsReadFromTheCommittedSettingsAndFailsClosed() throws Exception {
    SpaceSecuritySettings settings = new SpaceSecuritySettings(false, false, true);
    when(spaceSecurityService.getSettings(5L)).thenReturn(settings);
    when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(false, true);
    assertFalse(guard.isDocumentsKeptInside(space));
    assertTrue(guard.isDocumentsKeptInside(space));

    doThrow(new ObjectNotFoundException("gone")).when(spaceSecurityService).getSettings(5L);
    assertTrue(guard.isDocumentsKeptInside(space));

    doThrow(new IllegalStateException("unreadable")).when(spaceSecurityService).getSettings(5L);
    assertTrue(guard.isDocumentsKeptInside(space));
    verify(spaceSecurityService, never()).getDisplaySettings(any());
  }

  /**
   * Another space, a sub-space (a group of its own), a personal drive, a
   * folder of no space, and a destination that cannot be read are outside the
   * space; nobody is exempt, since the decision reads no user
   */
  @Test
  public void testACopyLeavingASpaceThatKeepsItsDocumentsInsideIsRefused() throws Exception {
    keepDocumentsInside(true);
    Space subSpace = new Space();
    subSpace.setId(6L);
    when(spaceService.getSpaceByGroupId("/spaces/marketing_team")).thenReturn(subSpace);
    ExtendedNode unreadable = node("/Groups/spaces/marketing/Documents/folder");
    when(unreadable.getPath()).thenThrow(new AccessDeniedException("unreadable"));

    for (ExtendedNode destination : new ExtendedNode[] { node("/Groups/spaces/sales/Documents/folder"),
                                                          node("/Groups/spaces/marketing_team/Documents"),
                                                          node("/Users/m___/ma___/mar___/mary/Private/folder"),
                                                          node("/Groups/platform/users/Documents"),
                                                          unreadable,
                                                          null }) {
      assertEquals(space, guard.getLeftKeptInsideSpace(node(DOCUMENT_PATH), destination));
    }
    verify(spaceSecurityService, never()).canManageDocumentsAccess(any(), any(), any());
    verify(spaceSecurityService, never()).canManageSpace(any(), any());
  }

  @Test
  public void testACopyInsideTheSpaceIsAllowed() throws Exception {
    keepDocumentsInside(true);
    assertNull(guard.getLeftKeptInsideSpace(node(DOCUMENT_PATH), node("/Groups/spaces/marketing/Documents/folder")));
  }

  @Test
  public void testACopyFromASpaceThatDoesNotKeepItsDocumentsInsideIsAllowed() throws Exception {
    keepDocumentsInside(false);
    ExtendedNode destination = node("/Groups/spaces/sales/Documents/folder");

    assertNull(guard.getLeftKeptInsideSpace(node(DOCUMENT_PATH), destination));
    verify(destination, never()).getPath();
  }

  @Test
  public void testACopyOfADocumentOfNoSpaceIsAllowedWithoutReadingSettings() throws Exception {
    assertNull(guard.getLeftKeptInsideSpace(node("/Users/m___/ma___/mar___/mary/Private/a.docx"),
                                            node("/Groups/spaces/sales/Documents")));
    verify(spaceSecurityService, never()).getSettings(anyLong());
  }

  /**
   * A folder shortcut is decided as its target, and so is a shortcut copied
   * or moved: a link elsewhere to a document of the space is that document
   */
  @Test
  public void testShortcutsAreDecidedAsTheirTargets() throws Exception {
    keepDocumentsInside(true);
    ExtendedNode folderShortcut = node("/Groups/spaces/marketing/Documents/to-sales");
    ExtendedNode salesFolder = node("/Groups/spaces/sales/Documents/folder");
    when(linkManager.isLink(folderShortcut)).thenReturn(true);
    when(linkManager.getTarget(folderShortcut, true)).thenReturn(salesFolder);
    assertEquals(space, guard.getLeftKeptInsideSpace(node(DOCUMENT_PATH), folderShortcut));

    ExtendedNode documentShortcut = node("/Users/m___/ma___/mar___/mary/Private/a.docx");
    ExtendedNode target = node(DOCUMENT_PATH);
    when(linkManager.isLink(documentShortcut)).thenReturn(true);
    when(linkManager.getTarget(documentShortcut, true)).thenReturn(target);
    assertEquals(space, guard.getLeftKeptInsideSpace(documentShortcut, node("/Users/m___/ma___/mar___/mary/Private")));
  }

  @Test
  public void testALeavingCopyIsRefusedWithTheSourceIdentifier() throws Exception {
    keepDocumentsInside(true);

    DocumentKeptInsideRefusedException refusal =
                                               assertThrows(DocumentKeptInsideRefusedException.class,
                                                            () -> guard.checkCanLeaveSpace(node(DOCUMENT_PATH),
                                                                                           node("/Groups/spaces/sales/Documents"),
                                                                                           DocumentSpaceGuard.MOVE_ATTACHMENT_ACTION));
    assertEquals(DocumentSpaceGuard.KEPT_INSIDE_COPY_MOVE_SHORTCUT, refusal.getMessageCode());
    assertEquals(5L, refusal.getSpaceId());
    assertEquals("id", refusal.getDocumentId());
    assertEquals("moveAttachment", refusal.getAction());

    refusal.audit("mary", "REST");
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "id", "moveAttachment", "mary", "REST"));
  }

  /**
   * A shortcut is decided as its target and named by its target's identifier,
   * so the refusal's line pairs the document with the space it names; a
   * target that cannot be read leaves the shortcut named by its own
   */
  @Test
  public void testALeavingShortcutIsRefusedWithItsTargetsIdentifier() throws Exception {
    keepDocumentsInside(true);
    ExtendedNode shortcut = node("/Users/m___/ma___/mar___/mary/Private/a.docx");
    ExtendedNode target = node(DOCUMENT_PATH);
    when(target.getIdentifier()).thenReturn("targetId");
    when(linkManager.isLink(shortcut)).thenReturn(true);
    when(linkManager.getTarget(shortcut, true)).thenReturn(target);
    ExtendedNode destination = node("/Groups/spaces/sales/Documents");

    DocumentKeptInsideRefusedException refusal = assertThrows(DocumentKeptInsideRefusedException.class,
                                                              () -> guard.checkCanLeaveSpace(shortcut, destination, "copy"));
    assertEquals("targetId", refusal.getDocumentId());

    ExtendedNode deadShortcut = node("/Users/m___/ma___/mar___/mary/Private/b.docx");
    when(linkManager.isLink(deadShortcut)).thenReturn(true);
    when(linkManager.getTarget(deadShortcut, true)).thenThrow(new javax.jcr.ItemNotFoundException("gone"));
    assertEquals("id", guard.getDocumentIdentifier(deadShortcut));
  }

  @Test
  public void testAnInsideCopyIsNotRefused() throws Exception {
    keepDocumentsInside(true);
    guard.checkCanLeaveSpace(node(DOCUMENT_PATH), node("/Groups/spaces/marketing/Documents"), "copy");
    audit.verify(() -> SpaceSecurityAudit.actionRefused(anyLong(), any(), any(), any(), any()), never());
  }

  /**
   * D-13's reach: a shortcut to a space's document lying in its mover's
   * personal drive moves within that drive, to its root or to any folder
   * under it. Mutants: without the exemption, without the drive root as a
   * destination, or comparing paths by prefix without their separator, one of
   * these moves is refused or the sibling folder is allowed.
   */
  @Test
  public void testAShortcutMovesWithinItsMoversPersonalDrive() throws Exception {
    keepDocumentsInside(true);
    personalDrive("mary", MARY_HOME);
    ExtendedNode shortcut = shortcut(MARY_HOME + "/Private/Shared/a.docx", node(DOCUMENT_PATH));

    assertNull(guard.getLeftKeptInsideSpaceOnMove(shortcut, node(MARY_HOME + "/Private/Archive/2026"), "mary"));
    assertNull(guard.getLeftKeptInsideSpaceOnMove(shortcut, node(MARY_HOME + "/Private"), "mary"));
    assertEquals(space, guard.getLeftKeptInsideSpaceOnMove(shortcut, node(MARY_HOME + "/PrivateArchive"), "mary"));
  }

  /**
   * Out of the personal drive, the shortcut is decided as its target: another
   * user's drive, the mover's home outside its Private folder, another space,
   * a folder shortcut in the drive leading to another space, and a
   * destination that cannot be read are all outside the space. Mutant:
   * without following the folder shortcut, the move into it is allowed.
   */
  @Test
  public void testAShortcutLeavingItsMoversPersonalDriveIsDecidedAsItsTarget() throws Exception {
    keepDocumentsInside(true);
    personalDrive("mary", MARY_HOME);
    ExtendedNode shortcut = shortcut(MARY_HOME + "/Private/Shared/a.docx", node(DOCUMENT_PATH));
    ExtendedNode salesFolder = node("/Groups/spaces/sales/Documents/folder");
    ExtendedNode toSales = node(MARY_HOME + "/Private/to-sales");
    when(linkManager.isLink(toSales)).thenReturn(true);
    when(linkManager.getTarget(toSales, true)).thenReturn(salesFolder);

    for (ExtendedNode destination : new ExtendedNode[] { node("/Users/j___/jo___/joh___/john/Private/folder"),
                                                          node(MARY_HOME + "/Public"),
                                                          node("/Groups/spaces/sales/Documents"),
                                                          toSales,
                                                          null }) {
      assertEquals(space, guard.getLeftKeptInsideSpaceOnMove(shortcut, destination, "mary"));
    }
  }

  /**
   * The drive is the mover's: a shortcut in someone else's personal drive, or
   * outside the mover's Private folder, is decided as its target, and so is a
   * move with no user. Mutant: without the shortcut's own path checked, the
   * shortcut in the mover's Public folder moves into their drive.
   */
  @Test
  public void testOnlyAShortcutInTheMoversOwnPersonalDriveIsExempt() throws Exception {
    keepDocumentsInside(true);
    personalDrive("mary", MARY_HOME);
    personalDrive("john", "/Users/j___/jo___/joh___/john");
    ExtendedNode marysShortcut = shortcut(MARY_HOME + "/Private/Shared/a.docx", node(DOCUMENT_PATH));
    ExtendedNode publicShortcut = shortcut(MARY_HOME + "/Public/a.docx", node(DOCUMENT_PATH));

    assertEquals(space, guard.getLeftKeptInsideSpaceOnMove(marysShortcut, node(MARY_HOME + "/Private/Archive"), "john"));
    assertEquals(space, guard.getLeftKeptInsideSpaceOnMove(publicShortcut, node(MARY_HOME + "/Private/Archive"), "mary"));
    assertEquals(space, guard.getLeftKeptInsideSpaceOnMove(marysShortcut, node(MARY_HOME + "/Private/Archive"), " "));
    assertEquals(space, guard.getLeftKeptInsideSpaceOnMove(marysShortcut, node(MARY_HOME + "/Private/Archive"), null));
  }

  /**
   * A home that cannot be read leaves the shortcut decided as its target: the
   * move is refused
   */
  @Test
  public void testAShortcutWhoseMoversHomeCannotBeReadIsDecidedAsItsTarget() throws Exception {
    keepDocumentsInside(true);
    when(nodeHierarchyCreator.getUserNode(any(SessionProvider.class), eq("mary"))).thenThrow(new RepositoryException("home"));
    ExtendedNode shortcut = shortcut(MARY_HOME + "/Private/Shared/a.docx", node(DOCUMENT_PATH));

    assertEquals(space, guard.getLeftKeptInsideSpaceOnMove(shortcut, node(MARY_HOME + "/Private/Archive"), "mary"));
  }

  /**
   * A move the space rule does not refuse reads no home, and a move inside
   * the space stays allowed whoever moves it
   */
  @Test
  public void testAMoveTheSpaceRuleAllowsReadsNoHome() throws Exception {
    keepDocumentsInside(true);

    assertNull(guard.getLeftKeptInsideSpaceOnMove(node(DOCUMENT_PATH), node("/Groups/spaces/marketing/Documents/folder"), "mary"));
    assertNull(guard.getLeftKeptInsideSpaceOnMove(node(MARY_HOME + "/Private/a.docx"),
                                                  node("/Groups/spaces/sales/Documents"),
                                                  "mary"));
    verify(nodeHierarchyCreator, never()).getUserNode(any(), any());
  }

  private void personalDrive(String username, String home) throws Exception {
    ExtendedNode userNode = node(home);
    when(nodeHierarchyCreator.getUserNode(any(SessionProvider.class), eq(username))).thenReturn(userNode);
  }

  private ExtendedNode shortcut(String path, ExtendedNode target) throws Exception {
    ExtendedNode shortcut = node(path);
    when(linkManager.isLink(shortcut)).thenReturn(true);
    when(linkManager.getTarget(shortcut, true)).thenReturn(target);
    return shortcut;
  }

  private void keepDocumentsInside(boolean keptInside) throws Exception {
    SpaceSecuritySettings settings = new SpaceSecuritySettings(false, keptInside, true);
    when(spaceSecurityService.getSettings(5L)).thenReturn(settings);
    when(spaceSecurityService.isDocumentsKeptInside(settings)).thenReturn(keptInside);
  }

  private void binNode(Session systemSession,
                       String path,
                       boolean restoreLocation,
                       boolean binFolder,
                       String restorePath) throws Exception {
    Node node = mock(Node.class);
    when(systemSession.itemExists(path)).thenReturn(true);
    when(systemSession.getItem(path)).thenReturn(node);
    when(node.isNodeType(DocumentSpaceGuard.EXO_RESTORE_LOCATION)).thenReturn(restoreLocation);
    lenient().when(node.isNodeType("exo:recycleBinFolder")).thenReturn(binFolder);
    if (restorePath != null) {
      lenient().when(node.hasProperty(DocumentSpaceGuard.EXO_RESTORE_PATH)).thenReturn(true);
      Property property = mock(Property.class);
      lenient().when(property.getString()).thenReturn(restorePath);
      lenient().when(node.getProperty(DocumentSpaceGuard.EXO_RESTORE_PATH)).thenReturn(property);
    }
  }

  private ExtendedNode nodeInWorkspace(String path) throws Exception {
    ExtendedNode node = node(path);
    ExtendedSession session = mock(ExtendedSession.class);
    Workspace workspace = mock(Workspace.class);
    when(workspace.getName()).thenReturn("collaboration");
    when(session.getWorkspace()).thenReturn(workspace);
    when(node.getSession()).thenReturn(session);
    return node;
  }

  /**
   * Under "Keep documents inside the space", a document of such a space is
   * decided as its space, each space read once per decision map; a document of
   * a space that does not keep them inside, or of no space, is not. Mutants:
   * the map not consulted (settings read twice), the setting not read.
   */
  @Test
  public void testTheKeptInsideSpaceOfADocumentIsReadOncePerSpace() throws Exception {
    keepDocumentsInside(true);
    Map<Long, Boolean> decided = new HashMap<>();

    assertEquals(space, guard.getKeptInsideSpace(node(DOCUMENT_PATH), decided));
    assertEquals(space, guard.getKeptInsideSpace(node("/Groups/spaces/marketing/Documents/b.png"), decided));
    assertNull(guard.getKeptInsideSpace(node("/Users/m___/ma___/mar___/mary/Private/a.docx"), decided));
    verify(spaceSecurityService, times(1)).getSettings(5L);

    keepDocumentsInside(false);
    assertNull(guard.getKeptInsideSpace(node(DOCUMENT_PATH), new HashMap<>()));
  }

  /**
   * A shortcut whose target is gone is decided by its own path, as the legacy
   * WebDAV decides it; any other node whose space cannot be read fails closed.
   * Mutants: the gone target rethrown for a shortcut (a reading route answers
   * an error for every broken shortcut), or swallowed for a version.
   */
  @Test
  public void testAShortcutWhoseTargetIsGoneIsDecidedByItsOwnPath() throws Exception {
    keepDocumentsInside(true);
    ExtendedNode link = node(DOCUMENT_PATH);
    when(linkManager.isLink(link)).thenReturn(true);
    when(linkManager.getTarget(link, true)).thenThrow(new ItemNotFoundException("gone"));

    assertEquals(space, guard.getKeptInsideSpace(link, new HashMap<>()));

    ExtendedNode version = node("/jcr:system/jcr:versionStorage/x/1/jcr:frozenNode");
    when(version.isNodeType("nt:frozenNode")).thenReturn(true);
    Property frozenUuid = mock(Property.class);
    when(frozenUuid.getString()).thenReturn("gone-id");
    when(version.getProperty("jcr:frozenUuid")).thenReturn(frozenUuid);
    ExtendedSession session = mock(ExtendedSession.class);
    when(version.getSession()).thenReturn(session);
    when(session.getNodeByIdentifier("gone-id")).thenThrow(new ItemNotFoundException("gone"));
    assertThrows(ItemNotFoundException.class, () -> guard.getKeptInsideSpace(version, new HashMap<>()));
  }

  /**
   * The download of a document of a space keeping its documents inside is
   * refused with the download code, naming the document decided, a shortcut's
   * target; nobody is exempt, the guard reading no user. Mutants: the code of
   * another rule, the shortcut named instead of its target.
   */
  @Test
  public void testTheDownloadOfADocumentOfASpaceKeepingItsDocumentsInsideIsRefused() throws Exception {
    keepDocumentsInside(true);
    ExtendedNode link = node("/Users/m___/ma___/mar___/mary/Private/Documents/a.docx");
    ExtendedNode target = node(DOCUMENT_PATH);
    when(target.getIdentifier()).thenReturn("target-id");
    when(linkManager.isLink(link)).thenReturn(true);
    when(linkManager.getTarget(link, true)).thenReturn(target);

    DocumentKeptInsideRefusedException refusal =
                                               assertThrows(DocumentKeptInsideRefusedException.class,
                                                            () -> guard.checkCanDownload(link, DocumentSpaceGuard.DOWNLOAD_ACTION));
    assertEquals(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD, refusal.getMessageCode());
    assertEquals(5L, refusal.getSpaceId());
    assertEquals("target-id", refusal.getDocumentId());
    assertEquals("download", refusal.getAction());

    guard.checkCanDownload(node("/Users/m___/ma___/mar___/mary/Private/b.docx"), DocumentSpaceGuard.DOWNLOAD_ACTION);
    keepDocumentsInside(false);
    guard.checkCanDownload(target, DocumentSpaceGuard.DOWNLOAD_ACTION);
  }

  /**
   * A download control's display flag reads the space's cached display
   * settings, never the committed row a refusal decides on (note 55892, TR-P1),
   * each space once; a space whose display settings cannot be read flags its
   * documents. Mutants: the committed row read, the failure not flagged.
   */
  @Test
  public void testTheDisplayFlagReadsTheCachedDisplaySettings() throws Exception {
    SpaceSecuritySettings shown = new SpaceSecuritySettings(false, true, true);
    when(spaceSecurityService.getDisplaySettings(space)).thenReturn(shown);
    when(spaceSecurityService.isDocumentsKeptInside(shown)).thenReturn(true);
    Map<Long, Boolean> decided = new HashMap<>();

    assertTrue(guard.isShownKeptInside(node(DOCUMENT_PATH), decided));
    assertTrue(guard.isShownKeptInside(node("/Groups/spaces/marketing/Documents/b.png"), decided));
    assertFalse(guard.isShownKeptInside(node("/Users/m___/ma___/mar___/mary/Private/a.docx"), decided));
    verify(spaceSecurityService, times(1)).getDisplaySettings(space);
    verify(spaceSecurityService, never()).getSettings(anyLong());

    when(spaceSecurityService.getDisplaySettings(space)).thenThrow(new IllegalStateException("cache"));
    assertTrue(guard.isShownKeptInside(node(DOCUMENT_PATH), new HashMap<>()));
  }

  /**
   * A reading route serves a protected document by the type its content was
   * stored with, whatever its case, never by its name: an image for the image
   * routes, an image, a video or an audio file for the legacy WebDAV; a version
   * by its own content; a folder or a content storing no type is no such file.
   * Mutants: the case kept, the prefix list ignored, a frozen file not read as
   * a file.
   */
  @Test
  public void testAFileIsServedForReadingByItsStoredType() throws Exception {
    assertTrue(DocumentSpaceGuard.isStoredAs(file("image/png"), DocumentSpaceGuard.IMAGE_TYPES));
    assertTrue(DocumentSpaceGuard.isStoredAs(file(" IMAGE/PNG"), DocumentSpaceGuard.IMAGE_TYPES));
    assertFalse(DocumentSpaceGuard.isStoredAs(file("video/mp4"), DocumentSpaceGuard.IMAGE_TYPES));
    assertTrue(DocumentSpaceGuard.isStoredAs(file("video/mp4"), DocumentSpaceGuard.MEDIA_TYPES));
    assertTrue(DocumentSpaceGuard.isStoredAs(file("audio/mpeg"), DocumentSpaceGuard.MEDIA_TYPES));
    assertFalse(DocumentSpaceGuard.isStoredAs(file("application/pdf"), DocumentSpaceGuard.MEDIA_TYPES));
    assertFalse(DocumentSpaceGuard.isStoredAs(file("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
                                              DocumentSpaceGuard.MEDIA_TYPES));
    assertFalse(DocumentSpaceGuard.isStoredAs(file(null), DocumentSpaceGuard.MEDIA_TYPES));
    assertFalse(DocumentSpaceGuard.isStoredAs(node("/Groups/spaces/marketing/Documents/folder"), DocumentSpaceGuard.MEDIA_TYPES));

    Node version = file("image/png");
    when(version.isNodeType("nt:file")).thenReturn(false);
    when(version.isNodeType("nt:frozenNode")).thenReturn(true);
    Property frozenType = mock(Property.class);
    when(frozenType.getString()).thenReturn("nt:file");
    when(version.getProperty("jcr:frozenPrimaryType")).thenReturn(frozenType);
    assertTrue(DocumentSpaceGuard.isStoredAs(version, DocumentSpaceGuard.IMAGE_TYPES));

    Node content = file("image/png").getNode("jcr:content");
    when(content.isNodeType("nt:resource")).thenReturn(true);
    assertTrue(DocumentSpaceGuard.isStoredAs(content, DocumentSpaceGuard.IMAGE_TYPES));
  }

  /**
   * An nt:file whose content stores the given type, none for null
   */
  private Node file(String mimeType) throws Exception {
    Node file = mock(Node.class);
    Node content = mock(Node.class);
    lenient().when(file.isNodeType("nt:file")).thenReturn(true);
    lenient().when(file.hasNode("jcr:content")).thenReturn(true);
    lenient().when(file.getNode("jcr:content")).thenReturn(content);
    lenient().when(content.hasProperty("jcr:mimeType")).thenReturn(mimeType != null);
    if (mimeType != null) {
      Property type = mock(Property.class);
      lenient().when(type.getString()).thenReturn(mimeType);
      lenient().when(content.getProperty("jcr:mimeType")).thenReturn(type);
    }
    return file;
  }

  private ExtendedNode node(String path) throws Exception {
    ExtendedNode node = mock(ExtendedNode.class);
    lenient().when(node.getPath()).thenReturn(path);
    lenient().when(node.getIdentifier()).thenReturn("id");
    return node;
  }


  /**
   * The drive a path lies in is read from its segments, as the space of a
   * stored path is: a prefix of another drive's name is not that drive.
   */
  @Test
  public void testTheDriveOfAPathIsReadFromItsSegments() {
    assertEquals("/Groups/spaces/sales", guard.getDriveRootOf("/Groups/spaces/sales/Documents/a.docx"));
    assertEquals("/Groups/spaces/sales", guard.getDriveRootOf("/Groups/spaces/sales"));
    assertEquals("/Groups/spaces/sales2", guard.getDriveRootOf("/Groups/spaces/sales2/Documents/a.docx"));
    assertNull(guard.getDriveRootOf("/Groups/spaces/"));
    assertNull(guard.getDriveRootOf("/Groups/platform/users/Documents/a.docx"));
    assertNull(guard.getDriveRootOf("/Users/j___/jo___/joh___/john/Private/a.docx"));
    assertNull(guard.getDriveRootOf(null));
  }

}
