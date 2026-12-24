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
 */
package org.exoplatform.services.cms.documents.security;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.jcr.Node;
import javax.jcr.Session;
import javax.jcr.Value;
import javax.jcr.version.Version;

import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.CredentialsImpl;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.wcm.BaseWCMTestCase;
import org.exoplatform.social.core.space.model.Space;

/**
 * Pins on the repository what the guard reads and writes there: the restore
 * path a trashed document's space is resolved from, read through a system
 * session from the node trashed with it, the access list put back after a
 * version restore, which the next version carries, and the entries a document
 * holds as its own.
 */
public class DocumentSpaceGuardRepositoryTest extends BaseWCMTestCase {

  private static final String TRASH       = "/Trash";

  private static final String QUARANTINE  = "/Quarantine";

  private static final String SPACE_DRIVE = "/Groups/spaces/guardbin";

  private TrashService       trashService;

  private DocumentSpaceGuard guard;

  @Override
  public void setUp() throws Exception {
    super.setUp();
    applySystemSession();
    trashService = container.getComponentInstanceOfType(TrashService.class);
    guard = new DocumentSpaceGuard(null,
                                   null,
                                   container.getComponentInstanceOfType(NodeHierarchyCreator.class),
                                   null,
                                   trashService,
                                   repositoryService);
  }

  @Override
  public void tearDown() throws Exception {
    removeTestNodes();
    session.logout();
    super.tearDown();
  }

  public void testTheRestorePathOfATrashedFolderIsReadThroughASystemSession() throws Exception {
    Node trashHome = addNewNode("Trash");
    Node testNode = addNewNode("GuardTestNode");
    Node folder = testNode.addNode("folder");
    folder.addNode("a.docx");
    session.save();
    trashService.moveToTrash(folder, sessionProvider, 0);
    session.save();

    String workspace = trashService.getTrashHomeNode().getSession().getWorkspace().getName();
    String trashedPath = trashService.getTrashHomeNode().getPath() + "/folder";
    assertEquals(new RestoreLocation(trashedPath, "/GuardTestNode/folder"),
                 guard.getRestoreLocation(workspace, TRASH, trashedPath + "/a.docx"));
    assertNull(guard.getRestoreLocation(workspace, TRASH, TRASH + "/missing"));

    trashHome.remove();
    testNode.remove();
    session.save();
  }

  /**
   * The Recycle Bin keeps the items deleted from a space's drive in that
   * space's bin folder, <trash home>/Groups/spaces/<x>, built as documents
   * builds it (JCRDocumentsUtil#getRecycleBinFolder, TrashStorageImpl): its
   * levels carry no exo:restoreLocation, the first one is readable by the
   * system only, and only the item moved in carries exo:restoreLocation and
   * its restore path, not what a deleted folder holds. A document deleted on
   * its own and one below a deleted folder belong to the space's drive by the
   * restore path of the item deleted; the item's folder is the one it was
   * taken from, the document below it keeps its parent; a bin folder belongs
   * to no drive. Mutant: the restore path of the first level under the trash
   * home read, which carries none: no drive.
   */
  public void testADocumentInASpacesBinFolderBelongsToTheDriveItWasDeletedFrom() throws Exception {
    addNewNode("Trash");
    createDrive();
    String binFolder = binFolder();
    String item = deleteIntoBinFolder(SPACE_DRIVE + "/Documents/b.docx", binFolder);
    String deletedFolder = deleteIntoBinFolder(SPACE_DRIVE + "/Documents/folder", binFolder);
    String document = deletedFolder + "/a.docx";
    assertFalse(((Node) session.getItem(document)).isNodeType(DocumentSpaceGuard.EXO_RESTORE_LOCATION));

    assertEquals(SPACE_DRIVE, guard.getStoredDriveRoot((Node) session.getItem(item)));
    assertEquals(SPACE_DRIVE, guard.getStoredDriveRoot((Node) session.getItem(document)));
    assertEquals(SPACE_DRIVE + "/Documents", guard.getStoredParentPath((Node) session.getItem(item)));
    assertEquals(SPACE_DRIVE + "/Documents", guard.getStoredParentPath((Node) session.getItem(deletedFolder)));
    assertEquals(deletedFolder, guard.getStoredParentPath((Node) session.getItem(document)));
    assertNull(guard.getStoredDriveRoot((Node) session.getItem(binFolder)));
    assertNull(guard.getStoredParentPath((Node) session.getItem(TRASH + "/Groups")));
  }

  /**
   * A document may keep the restore location of an earlier stay in the trash
   * once back in a drive: documents clears it when a folder holding it is
   * trashed in one save, never when the folder is cloned into the trash, and
   * ecms' TrashService never clears it. Here the document came back to
   * another space's drive before its folder was deleted, in the bin and
   * directly under the trash home: it belongs to the drive its folder was
   * deleted from, and keeps that folder as its own. Mutant: the nearest
   * restore location read, the document's stale one: the other space's
   * drive.
   */
  public void testAMarkLeftOnADocumentByAnEarlierStayInTheTrashIsNotRead() throws Exception {
    addNewNode("Trash");
    createDrive();
    Node document = (Node) session.getItem(SPACE_DRIVE + "/Documents/folder/a.docx");
    document.addMixin(DocumentSpaceGuard.EXO_RESTORE_LOCATION);
    document.setProperty(DocumentSpaceGuard.EXO_RESTORE_PATH, "/Groups/spaces/guardother/Documents/a.docx");
    session.save();
    String deletedFolder = deleteIntoBinFolder(SPACE_DRIVE + "/Documents/folder", binFolder());

    assertEquals(SPACE_DRIVE, guard.getStoredDriveRoot((Node) session.getItem(deletedFolder + "/a.docx")));
    assertEquals(deletedFolder, guard.getStoredParentPath((Node) session.getItem(deletedFolder + "/a.docx")));

    createDrive();
    document = (Node) session.getItem(SPACE_DRIVE + "/Documents/folder/a.docx");
    document.addMixin(DocumentSpaceGuard.EXO_RESTORE_LOCATION);
    document.setProperty(DocumentSpaceGuard.EXO_RESTORE_PATH, "/Groups/spaces/guardother/Documents/a.docx");
    session.save();
    trashService.moveToTrash((Node) session.getItem(SPACE_DRIVE + "/Documents/folder"), sessionProvider, 0);
    session.save();
    Node trashed = (Node) session.getItem(TRASH + "/folder/a.docx");
    assertTrue(trashed.isNodeType(DocumentSpaceGuard.EXO_RESTORE_LOCATION));

    assertEquals(SPACE_DRIVE, guard.getStoredDriveRoot(trashed));
    assertEquals(TRASH + "/folder", guard.getStoredParentPath(trashed));
  }

  /**
   * The layout the trash had before the Recycle Bin, still the one of ecms'
   * TrashService: the item deleted lies directly under the trash home. Read
   * the same way.
   */
  public void testADocumentDeletedDirectlyUnderTheTrashHomeBelongsToTheDriveItWasDeletedFrom() throws Exception {
    addNewNode("Trash");
    createDrive();
    trashService.moveToTrash((Node) session.getItem(SPACE_DRIVE + "/Documents/folder"), sessionProvider, 0);
    session.save();
    String document = TRASH + "/folder/a.docx";

    assertEquals(SPACE_DRIVE, guard.getStoredDriveRoot((Node) session.getItem(document)));
    assertEquals(SPACE_DRIVE + "/Documents", guard.getStoredParentPath((Node) session.getItem(TRASH + "/folder")));
    assertEquals(TRASH + "/folder", guard.getStoredParentPath((Node) session.getItem(document)));
  }

  /**
   * A document the DLP quarantines carries exo:restoreLocation and its
   * restore path, as dlp's FileDlpConnector writes them.
   */
  public void testAQuarantinedDocumentBelongsToTheDriveItWasTakenFrom() throws Exception {
    createDrive();
    addNewNode("Quarantine");
    session.getWorkspace().move(SPACE_DRIVE + "/Documents/b.docx", QUARANTINE + "/b.docx");
    Node quarantined = (Node) session.getItem(QUARANTINE + "/b.docx");
    quarantined.addMixin(DocumentSpaceGuard.EXO_RESTORE_LOCATION);
    quarantined.setProperty(DocumentSpaceGuard.EXO_RESTORE_PATH, SPACE_DRIVE + "/Documents/b.docx");
    session.save();

    assertEquals(SPACE_DRIVE, guard.getStoredDriveRoot((Node) session.getItem(QUARANTINE + "/b.docx")));
    assertEquals(SPACE_DRIVE + "/Documents", guard.getStoredParentPath((Node) session.getItem(QUARANTINE + "/b.docx")));
  }

  /**
   * A user may read a document below a deleted folder, through an entry of
   * its own, and neither that folder nor the bin folders above it: the
   * restore location is read through a system session. Mutant: the folders
   * above the document read through the user's session, no restore location
   * found, no drive.
   */
  public void testTheRestoreLocationOfADocumentReadByAUserIsReadThroughASystemSession() throws Exception {
    addNewNode("Trash");
    createDrive();
    Node folder = (Node) session.getItem(SPACE_DRIVE + "/Documents/folder");
    folder.addMixin("exo:privilegeable");
    ((ExtendedNode) folder).setPermissions(Map.of("*:/spaces/guardbin", PermissionType.ALL));
    Node document = folder.getNode("a.docx");
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermissions(Map.of("john", new String[] { PermissionType.READ }));
    session.save();
    String deletedFolder = deleteIntoBinFolder(SPACE_DRIVE + "/Documents/folder", binFolder());

    Session johnSession = repository.login(new CredentialsImpl("john", "gtn".toCharArray()), COLLABORATION_WS);
    try {
      assertFalse(johnSession.itemExists(deletedFolder));
      Node johnsDocument = (Node) johnSession.getItem(deletedFolder + "/a.docx");

      assertEquals(SPACE_DRIVE, guard.getStoredDriveRoot(johnsDocument));
    } finally {
      johnSession.logout();
    }
  }

  /**
   * The personal drive a shortcut may move within (D-13's reach) is the
   * Private folder of its user's home, where the repository's hierarchy
   * places it
   */
  public void testThePersonalDriveIsThePrivateFolderOfTheUsersHome() throws Exception {
    String root = guard.getPersonalDriveRoot("john");

    assertEquals("/Users/j___/jo___/joh___/john/Private", root);
    assertTrue(session.itemExists(root));
  }

  /**
   * The version restored predates the document's own access list: the restore
   * takes it away, and the guard puts it back.
   */
  public void testAnAccessListTakenAwayByAVersionRestoreIsPutBack() throws Exception {
    Node testNode = addNewNode("GuardVersionNode");
    Node document = versionedDocument(testNode);
    Version firstVersion = document.checkin();
    document.checkout();
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermission("*:/spaces/team", new String[] { "read" });
    ((ExtendedNode) document).removePermission("any");
    document.save();
    Map<String, List<String>> accessList = guard.getAccessList(document);
    assertEquals(List.of("read"), accessList.get("*:/spaces/team"));

    // the restore leaves the node checked in, with the version's mixins: none
    document.restore(firstVersion, true);
    document = session.getRootNode().getNode("GuardVersionNode/document");
    assertFalse(document.isCheckedOut());
    assertNull(guard.getAccessList(document));
    guard.restoreAccessList(document, accessList);

    assertEquals(accessList, guard.getAccessList(session.getRootNode().getNode("GuardVersionNode/document")));
    testNode.remove();
    session.save();
  }

  /**
   * The version restored has an access list of its own, the document has
   * none: the guard lets it read its parent's again.
   */
  public void testAnAccessListGivenByAVersionRestoreIsTakenAway() throws Exception {
    Node testNode = addNewNode("GuardVersionNode");
    Node document = versionedDocument(testNode);
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermission("*:/spaces/team", new String[] { "read" });
    document.save();
    Version firstVersion = document.checkin();
    document.checkout();
    document.removeMixin("exo:privilegeable");
    document.save();
    assertNull(guard.getAccessList(document));

    document.restore(firstVersion, true);
    document = session.getRootNode().getNode("GuardVersionNode/document");
    assertNotNull(guard.getAccessList(document));
    guard.restoreAccessList(document, null);

    assertNull(guard.getAccessList(session.getRootNode().getNode("GuardVersionNode/document")));
    testNode.remove();
    session.save();
  }

  /**
   * The documents storage restores a version in the user's session, puts the
   * access list back through a system session, then checks the document in
   * from the user's session: the new version carries the list put back, so a
   * later restore of it brings back the kept list, not the one the restore
   * set. Mutant: a put-back the restoring session does not see leaves the
   * version with no access list of its own.
   */
  public void testAListPutBackThroughAnotherSessionReachesTheNextVersion() throws Exception {
    Node testNode = addNewNode("GuardVersionNode");
    Node document = versionedDocument(testNode);
    Version firstVersion = document.checkin();
    document.checkout();
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermission("*:/spaces/team", new String[] { "read" });
    ((ExtendedNode) document).removePermission("any");
    document.save();
    String uuid = document.getUUID();
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    try {
      Session otherSession = systemProvider.getSession(COLLABORATION_WS, repository);
      assertNotSame(session, otherSession);
      Map<String, List<String>> accessList = guard.getAccessList(otherSession.getNodeByUUID(uuid));
      document.restore(firstVersion, true);
      if (!document.isCheckedOut()) {
        document.checkout();
      }
      guard.restoreAccessList(otherSession.getNodeByUUID(uuid), accessList);

      Version nextVersion = document.checkin();

      List<String> versionPermissions = new ArrayList<>();
      for (Value value : nextVersion.getNode("jcr:frozenNode").getProperty("exo:permissions").getValues()) {
        versionPermissions.add(value.getString());
      }
      assertTrue(versionPermissions.toString(), versionPermissions.contains("*:/spaces/team read"));
      assertFalse(versionPermissions.toString(), versionPermissions.contains("any read"));
    } finally {
      systemProvider.close();
    }
    testNode.remove();
    session.save();
  }

  /**
   * A document without an access list of its own reads its folder's: the
   * folder's entry for a target is not the document's, so a grant to it is
   * decided. Giving the document a list of its own copies the folder's entries
   * as its own, which is why the grant sites read what the document holds
   * before adding it. Mutant: an access-list-only check counts the folder's
   * entry.
   */
  public void testAnEntryReadFromTheFolderIsNotHeld() throws Exception {
    Node testNode = addNewNode("GuardHeldNode");
    Node folder = testNode.addNode("folder", "nt:unstructured");
    folder.addMixin("exo:privilegeable");
    ((ExtendedNode) folder).setPermission("*:/spaces/team", new String[] { "read" });
    Node document = folder.addNode("document", "nt:unstructured");
    session.save();
    assertFalse(document.isNodeType("exo:privilegeable"));
    assertTrue(((ExtendedNode) document).getACL().getPermissions("*:/spaces/team").contains("read"));

    assertFalse(DocumentGrantOperation.holdsRead(document, "*:/spaces/team"));

    document.addMixin("exo:privilegeable");
    session.save();
    assertTrue(DocumentGrantOperation.holdsRead(document, "*:/spaces/team"));
    ((ExtendedNode) folder).removePermission("*:/spaces/team");
    session.save();
    assertTrue(DocumentGrantOperation.holdsRead(session.getRootNode().getNode("GuardHeldNode/folder/document"),
                                                "*:/spaces/team"));
    testNode.remove();
    session.save();
  }

  /**
   * An engine fact: a node read through a session before a restore that
   * another session runs keeps the list it was read with, even after
   * refresh(false); read again by its id through that session, the same node,
   * which the session pools, is reloaded and shows the restored list; the list
   * put back through it, which checks the restored document out first, is what
   * a third session reads.
   */
  public void testANodeReadBeforeARestoreInAnotherSessionKeepsItsListAfterRefreshUntilReadAgainById() throws Exception {
    Node testNode = addNewNode("GuardRestoreReadNode");
    Node document = versionedDocument(testNode);
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermission("john", new String[] { "read", "add_node", "set_property", "remove" });
    document.save();
    Version firstVersion = document.checkin();
    document.checkout();
    ((ExtendedNode) document).setPermission("*:/spaces/team", new String[] { "read" });
    ((ExtendedNode) document).removePermission("john");
    document.save();
    String id = ((ExtendedNode) document).getIdentifier();
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    try {
      ExtendedSession otherSession = (ExtendedSession) systemProvider.getSession(COLLABORATION_WS, repository);
      Node stored = otherSession.getNodeByIdentifier(id);
      Map<String, List<String>> before = guard.getAccessList(stored);

      document.restore(firstVersion, true);
      stored.refresh(false);

      assertEquals(before, guard.getAccessList(stored));
      Node readAgain = otherSession.getNodeByIdentifier(id);
      assertSame(stored, readAgain);
      Map<String, List<String>> restored = guard.getAccessList(readAgain);
      assertTrue(restored.toString(), restored.containsKey("john"));
      assertFalse(restored.toString(), restored.containsKey("*:/spaces/team"));
      assertFalse(readAgain.isCheckedOut());
      guard.restoreAccessList(readAgain, before);
      SessionProvider thirdProvider = SessionProvider.createSystemProvider();
      try {
        Node readByAnother = ((ExtendedSession) thirdProvider.getSession(COLLABORATION_WS, repository)).getNodeByIdentifier(id);
        assertEquals(before, guard.getAccessList(readByAnother));
        assertTrue(readByAnother.isCheckedOut());
      } finally {
        thirdProvider.close();
      }
    } finally {
      systemProvider.close();
    }
    testNode.remove();
    session.save();
  }

  /**
   * The identities of a space drive root's access list are read through a
   * system session, for the "inside the space" test of a grant (eXip 7.3.0.51);
   * a space with no drive has none. Mutants: the path of the space's group
   * folder read instead of its drive's, an empty set answered.
   */
  public void testTheDriveRootIdentitiesAreReadFromTheSpaceDrive() throws Exception {
    createDrive();
    Node driveRoot = (Node) session.getItem(SPACE_DRIVE + "/Documents");
    driveRoot.addMixin("exo:privilegeable");
    ((ExtendedNode) driveRoot).setPermissions(Map.of("*:/spaces/guardbin",
                                                     PermissionType.ALL,
                                                     "*:/platform/administrators",
                                                     PermissionType.ALL));
    session.save();
    Space space = new Space();
    space.setGroupId("/spaces/guardbin");
    Space spaceWithNoDrive = new Space();
    spaceWithNoDrive.setGroupId("/spaces/guardnodrive");

    assertEquals(Set.of("*:/spaces/guardbin", "*:/platform/administrators"), guard.getDriveRootIdentities(space, driveRoot));
    assertEquals(Set.of(), guard.getDriveRootIdentities(spaceWithNoDrive, driveRoot));
  }

  /**
   * A space's drive holding a document and a folder with a document
   */
  private void createDrive() throws Exception {
    removeIfExists(SPACE_DRIVE);
    Node documents = session.getRootNode();
    for (String name : (SPACE_DRIVE + "/Documents").substring(1).split("/")) {
      documents = documents.hasNode(name) ? documents.getNode(name) : documents.addNode(name, "nt:unstructured");
    }
    documents.addNode("b.docx", "nt:unstructured");
    documents.addNode("folder", "nt:unstructured").addNode("a.docx", "nt:unstructured");
    session.save();
  }

  /**
   * The space's bin folder, built as documents builds it on develop
   * (JCRDocumentsUtil#getRecycleBinFolder): one level per segment of the
   * space's home path, of the trash home's type, the first one readable by
   * the system only, none carrying exo:restoreLocation. There each level also
   * carries documents' exo:recycleBinFolder, which this repository does not
   * register: the guard's skip of a folder of the bin is pinned on mocks
   * (DocumentSpaceGuardTest).
   */
  private String binFolder() throws Exception {
    Node level = (Node) session.getItem(TRASH);
    String levelType = level.getPrimaryNodeType().getName();
    boolean first = true;
    for (String name : SPACE_DRIVE.substring(1).split("/")) {
      if (level.hasNode(name)) {
        level = level.getNode(name);
      } else {
        level = level.addNode(name, levelType);
        if (first) {
          level.addMixin("exo:privilegeable");
          ((ExtendedNode) level).setPermissions(Map.of(IdentityConstants.SYSTEM, PermissionType.ALL));
        }
        session.save();
        level = (Node) session.getItem(level.getPath());
        if (level.isNodeType(DocumentSpaceGuard.EXO_RESTORE_LOCATION)) {
          level.removeMixin(DocumentSpaceGuard.EXO_RESTORE_LOCATION);
          session.save();
        }
      }
      first = false;
    }
    return level.getPath();
  }

  /**
   * Deletes a node as documents' Recycle Bin does on develop
   * (TrashStorageImpl#moveToTrash, #writeRestoreLocation): moved into the bin
   * folder, the item carries exo:restoreLocation, with its restore path, its
   * workspace and its trash id. A mark a node it holds kept from an earlier
   * stay in the trash is left, as documents leaves it when the item is cloned
   * into the trash.
   *
   * @return the item's path in the trash
   */
  private String deleteIntoBinFolder(String path, String binFolder) throws Exception {
    String itemPath = binFolder + path.substring(path.lastIndexOf('/'));
    session.getWorkspace().move(path, itemPath);
    Node item = (Node) session.getItem(itemPath);
    if (!item.isNodeType(DocumentSpaceGuard.EXO_RESTORE_LOCATION)) {
      item.addMixin(DocumentSpaceGuard.EXO_RESTORE_LOCATION);
    }
    item.setProperty(DocumentSpaceGuard.EXO_RESTORE_PATH, path);
    item.setProperty("exo:restoreWorkspace", COLLABORATION_WS);
    item.setProperty("exo:trashId", UUID.randomUUID().toString());
    session.save();
    return itemPath;
  }

  private void removeTestNodes() throws Exception {
    removeIfExists(TRASH);
    removeIfExists(QUARANTINE);
    removeIfExists(SPACE_DRIVE);
  }

  private void removeIfExists(String path) throws Exception {
    if (session.itemExists(path)) {
      session.getItem(path).remove();
      session.save();
    }
  }

  private Node versionedDocument(Node parent) throws Exception {
    Node document = parent.addNode("document", "nt:unstructured");
    document.addMixin("mix:versionable");
    session.save();
    return document;
  }

  private Node addNewNode(String name) throws Exception {
    while (session.getRootNode().hasNode(name)) {
      session.getRootNode().getNode(name).remove();
      session.save();
    }
    Node node = session.getRootNode().addNode(name);
    session.save();
    return node;
  }
}
