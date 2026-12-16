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
package org.exoplatform.services.cms.webdav;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.jcr.Item;
import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriInfo;

import org.exoplatform.commons.api.settings.ExoFeatureService;
import org.apache.commons.chain.Context;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.ecms.test.DumpThreadLocalSessionProviderService;
import org.exoplatform.services.cms.documents.AutoVersionService;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.jcrext.activity.ActivityCommonService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.command.action.Action;
import org.exoplatform.services.command.action.ActionMatcher;
import org.exoplatform.services.ext.action.InvocationContext;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.jcr.impl.ext.action.SessionActionCatalog;
import org.exoplatform.services.jcr.impl.ext.action.SessionEventMatcher;
import org.exoplatform.services.jcr.observation.ExtendedEvent;
import org.exoplatform.services.listener.Event;
import org.exoplatform.services.listener.Listener;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.rest.impl.uri.UriBuilderImpl;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.wcm.BaseWCMTestCase;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;

/**
 * A removal over the legacy WebDAV endpoint is refused, before anything is
 * removed, for a user without the REMOVE right on the node or on a node below
 * it. For a user holding it, the activities of the removed documents and the
 * shortcuts of the removed node are removed, and for a shortcut only the
 * shortcut is removed.
 */
public class TestWebDavDeleteRemovalSideEffects extends BaseWCMTestCase {

  private static final String OWNER = "john";

  private static final String READER = "marry";

  private static final String[] READ = new String[] { PermissionType.READ };

  private static final String[] ADD = new String[] { PermissionType.READ, PermissionType.ADD_NODE, PermissionType.SET_PROPERTY };

  /** The personal folder of the owner, where the repository's hierarchy places it */
  private static final String OWNER_HOME = "/Users/j___/jo___/joh___/john";

  private static final String FOLDER_NAME = "deleteSideEffectsFolder";

  private static final String FOLDER_PATH = "/Users/" + FOLDER_NAME;

  /**
   * The documents whose activity the listener of the activities would remove
   */
  private static final List<String> REMOVED = new CopyOnWriteArrayList<>();

  private static volatile boolean recording;

  private static final Listener<Object, Node> RECORDER = new Listener<>() {
    @Override
    public void onEvent(Event<Object, Node> event) throws Exception {
      if (recording) {
        REMOVED.add(event.getData().getPath());
      }
    }
  };

  private static ListenerService recorderHost;

  /**
   * The paths of the nodes the repository started to remove: the actions bound
   * to the removal of a node run then, before the right to remove is checked
   */
  private static final List<String> REMOVAL_STARTED = new CopyOnWriteArrayList<>();

  private static final Action REMOVAL_RECORDER = new Action() {
    @Override
    public boolean execute(Context context) throws Exception {
      Item item = (Item) context.get(InvocationContext.CURRENT_ITEM);
      if (recording && item != null) {
        REMOVAL_STARTED.add(item.getPath());
      }
      return false;
    }
  };

  private ActionMatcher removalMatcher;

  private Node usersRoot;

  private boolean usersRootCreated;

  private Node folder;

  private WebDavServiceImpl service;

  @Override
  public void setUp() throws Exception {
    super.setUp();
    ListenerService listenerService = getService(ListenerService.class);
    if (recorderHost != listenerService) {
      listenerService.addListener(ActivityCommonService.FILE_REMOVE_ACTIVITY, RECORDER);
      recorderHost = listenerService;
    }
    REMOVED.clear();
    REMOVAL_STARTED.clear();
    removalMatcher = new SessionEventMatcher(ExtendedEvent.NODE_REMOVED, null, true, null, null, null, null);
    getService(SessionActionCatalog.class).addAction(removalMatcher, REMOVAL_RECORDER);
    recording = true;
    usersRoot = session.getRootNode().hasNode("Users") ? session.getRootNode().getNode("Users") : null;
    if (usersRoot == null) {
      usersRoot = session.getRootNode().addNode("Users", "nt:unstructured");
      usersRootCreated = true;
    }
    folder = usersRoot.addNode(FOLDER_NAME, "nt:unstructured");
    folder.addMixin("exo:privilegeable");
    ((ExtendedNode) folder).setPermissions(Map.of(OWNER, PermissionType.ALL, READER, READ));
    session.save();
    service = newService(repositoryService);
  }

  @Override
  public void tearDown() throws Exception {
    recording = false;
    getService(SessionActionCatalog.class).getAllEntries().remove(removalMatcher);
    ConversationState.setCurrent(null);
    applySystemSession();
    session.refresh(false);
    if (session.getRootNode().hasNode(FOLDER_PATH.substring(1))) {
      session.getRootNode().getNode(FOLDER_PATH.substring(1)).remove();
    }
    if (usersRootCreated) {
      session.getRootNode().getNode("Users").remove();
    }
    session.save();
    super.tearDown();
  }

  public void testAReaderDeletingAFileIsRefusedAndTheActivityOfTheFileStays() throws Exception {
    addFile(folder, "refused.docx");

    Response response = delete(READER, FOLDER_NAME + "/refused.docx");

    assertEquals(403, response.getStatus());
    assertEquals("Forbidden", response.getEntity());
    assertTrue("the file was removed", exists("refused.docx"));
    assertTrue("the activity of the file was removed: " + REMOVED, REMOVED.isEmpty());
    assertTrue("the removal of the file was started: " + REMOVAL_STARTED, REMOVAL_STARTED.isEmpty());
  }

  public void testAnEditorDeletingAFileRemovesItWithItsActivity() throws Exception {
    addFile(folder, "removed.docx");

    Response response = delete(OWNER, FOLDER_NAME + "/removed.docx");

    assertEquals(204, response.getStatus());
    assertFalse("the file stays", exists("removed.docx"));
    assertEquals(List.of(FOLDER_PATH + "/removed.docx"), REMOVED);
    assertEquals(List.of(FOLDER_PATH + "/removed.docx"), REMOVAL_STARTED);
  }

  public void testAReaderDeletingAFolderIsRefusedAndNoActivityOfItsFilesIsRemoved() throws Exception {
    Node tree = folder.addNode("refused-tree", "nt:folder");
    addFile(tree, "first.docx");
    addFile(tree, "second.docx");
    session.save();

    Response response = delete(READER, FOLDER_NAME + "/refused-tree");

    assertEquals(403, response.getStatus());
    assertTrue("the folder was removed", exists("refused-tree/first.docx"));
    assertTrue("an activity of its files was removed: " + REMOVED, REMOVED.isEmpty());
    assertTrue("the removal of the folder was started: " + REMOVAL_STARTED, REMOVAL_STARTED.isEmpty());
  }

  /**
   * The editor may remove the folder and one of its files, and may not remove
   * the other file, which has a list of its own: the repository refuses the
   * whole removal, so no activity of the folder is removed.
   */
  public void testAnEditorLackingTheRightOnAFileOfAFolderRemovesNoActivityOfTheFolder() throws Exception {
    Node tree = folder.addNode("mixed-tree", "nt:folder");
    addFile(tree, "own.docx");
    Node protectedFile = addFile(tree, "protected.docx");
    protectedFile.addMixin("exo:privilegeable");
    ((ExtendedNode) protectedFile).setPermissions(Map.of(OWNER, READ, READER, READ));
    session.save();

    Response response = delete(OWNER, FOLDER_NAME + "/mixed-tree");

    assertEquals(403, response.getStatus());
    assertTrue("the folder was removed", exists("mixed-tree/own.docx"));
    assertTrue("an activity of its files was removed: " + REMOVED, REMOVED.isEmpty());
    assertTrue("the removal of the folder was started: " + REMOVAL_STARTED, REMOVAL_STARTED.isEmpty());
  }

  public void testAnEditorDeletingAFolderRemovesItWithTheActivitiesOfItsFiles() throws Exception {
    Node tree = folder.addNode("removed-tree", "nt:folder");
    addFile(tree, "first.docx");
    addFile(tree, "second.docx");
    session.save();

    Response response = delete(OWNER, FOLDER_NAME + "/removed-tree");

    assertEquals(204, response.getStatus());
    assertFalse("the folder stays", exists("removed-tree"));
    assertEquals(2, REMOVED.size());
    assertTrue(REMOVED.contains(FOLDER_PATH + "/removed-tree/first.docx"));
    assertTrue(REMOVED.contains(FOLDER_PATH + "/removed-tree/second.docx"));
  }

  /**
   * A shortcut takes the access list of its document when it is created; the
   * one here has been given to the reader. It is the reader's to remove, the
   * document and its activity are not.
   */
  public void testAReaderDeletingItsShortcutOfADocumentItMayOnlyReadKeepsTheActivityOfTheDocument() throws Exception {
    Node target = addFile(folder, "shared.docx");
    addShortcut(target, "shared-shortcut.docx", Map.of(OWNER, PermissionType.ALL, READER, PermissionType.ALL));

    Response response = delete(READER, FOLDER_NAME + "/shortcuts/shared-shortcut.docx");

    assertTrue("the activity of the document was removed: " + REMOVED, REMOVED.isEmpty());
    assertEquals(204, response.getStatus());
    assertFalse("the shortcut stays", exists("shortcuts/shared-shortcut.docx"));
    assertTrue("the document was removed", exists("shared.docx"));
    assertEquals(List.of(FOLDER_PATH + "/shortcuts/shared-shortcut.docx"), REMOVAL_STARTED);
  }

  /**
   * The editor may remove the document: the path of a shortcut is not the
   * document's, so its activity stays.
   */
  public void testAnEditorDeletingItsShortcutOfADocumentItMayRemoveKeepsTheDocumentAndItsActivity() throws Exception {
    Node target = addFile(folder, "owned.docx");
    addShortcut(target, "owned-shortcut.docx", Map.of(OWNER, PermissionType.ALL, READER, READ));

    Response response = delete(OWNER, FOLDER_NAME + "/shortcuts/owned-shortcut.docx");

    assertTrue("the activity of the document was removed: " + REMOVED, REMOVED.isEmpty());
    assertEquals(204, response.getStatus());
    assertFalse("the shortcut stays", exists("shortcuts/owned-shortcut.docx"));
    assertTrue("the document was removed", exists("owned.docx"));
    assertEquals(List.of(FOLDER_PATH + "/shortcuts/owned-shortcut.docx"), REMOVAL_STARTED);
  }

  /**
   * The editor may remove the document and may not remove its shortcut: the
   * removal is refused before anything is removed, and the activity of the
   * document stays.
   */
  public void testAnEditorLackingTheRightOnItsShortcutIsRefusedAndTheActivityOfTheDocumentStays() throws Exception {
    Node target = addFile(folder, "kept.docx");
    addShortcut(target, "kept-shortcut.docx", Map.of(OWNER, READ, READER, PermissionType.ALL));

    Response response = delete(OWNER, FOLDER_NAME + "/shortcuts/kept-shortcut.docx");

    assertTrue("the activity of the document was removed: " + REMOVED, REMOVED.isEmpty());
    assertEquals(403, response.getStatus());
    assertEquals("Forbidden", response.getEntity());
    assertTrue("the shortcut was removed", exists("shortcuts/kept-shortcut.docx"));
    assertTrue("the document was removed", exists("kept.docx"));
    assertTrue("the removal of the shortcut was started: " + REMOVAL_STARTED, REMOVAL_STARTED.isEmpty());
  }

  /**
   * The editor may remove the document and the shortcut of the document: both
   * are removed, with the activity of the document.
   */
  public void testAnEditorDeletingADocumentRemovesItsShortcutItMayRemove() throws Exception {
    Node target = addFile(folder, "linked-removable.docx");
    addShortcut(target, "removable-shortcut.docx", Map.of(OWNER, PermissionType.ALL, READER, READ));

    Response response = delete(OWNER, FOLDER_NAME + "/linked-removable.docx");

    assertEquals(204, response.getStatus());
    assertFalse("the document stays", exists("linked-removable.docx"));
    assertFalse("the shortcut stays", exists("shortcuts/removable-shortcut.docx"));
    assertEquals(List.of(FOLDER_PATH + "/linked-removable.docx"), REMOVED);
  }

  /**
   * The editor may remove the document and may read, but not remove, a shortcut
   * of the document, which is removed with it: the removal is refused before
   * anything is removed, and the activity of the document stays.
   */
  public void testAnEditorDeletingADocumentWithAShortcutItMayNotRemoveIsRefusedBeforeAnythingIsRemoved() throws Exception {
    Node target = addFile(folder, "linked.docx");
    addShortcut(target, "unremovable-shortcut.docx", Map.of(OWNER, READ, READER, PermissionType.ALL));

    Response response = delete(OWNER, FOLDER_NAME + "/linked.docx");

    assertEquals(403, response.getStatus());
    assertEquals("Forbidden", response.getEntity());
    assertTrue("the activity of the document was removed: " + REMOVED, REMOVED.isEmpty());
    assertTrue("the removal was started: " + REMOVAL_STARTED, REMOVAL_STARTED.isEmpty());
    assertTrue("the document was removed", exists("linked.docx"));
    assertTrue("the shortcut was removed", exists("shortcuts/unremovable-shortcut.docx"));
  }

  /**
   * Removing a shortcut removes that shortcut only: the other shortcuts of the
   * document stay, even one the user may not remove, which does not refuse the
   * removal.
   */
  public void testRemovingAShortcutKeepsTheOtherShortcutsOfTheDocument() throws Exception {
    Node target = addFile(folder, "twice.docx");
    addShortcut(target, "first-shortcut.docx", Map.of(OWNER, PermissionType.ALL, READER, READ));
    addShortcut(target, "second-shortcut.docx", Map.of(OWNER, READ, READER, PermissionType.ALL));

    Response response = delete(OWNER, FOLDER_NAME + "/shortcuts/first-shortcut.docx");

    assertEquals(204, response.getStatus());
    assertFalse("the shortcut stays", exists("shortcuts/first-shortcut.docx"));
    assertTrue("the other shortcut was removed", exists("shortcuts/second-shortcut.docx"));
    assertTrue("the document was removed", exists("twice.docx"));
    assertTrue("the activity of the document was removed: " + REMOVED, REMOVED.isEmpty());
  }

  /**
   * A shortcut is removed without its document being read: the document may be
   * gone.
   */
  public void testAnEditorDeletingAShortcutOfADocumentThatIsGoneRemovesTheShortcut() throws Exception {
    Node target = addFile(folder, "gone.docx");
    addShortcut(target, "dangling-shortcut.docx", Map.of(OWNER, PermissionType.ALL, READER, READ));
    target.remove();
    session.save();

    Response response = delete(OWNER, FOLDER_NAME + "/shortcuts/dangling-shortcut.docx");

    assertEquals(204, response.getStatus());
    assertFalse("the shortcut stays", exists("shortcuts/dangling-shortcut.docx"));
    assertTrue("the activity of the document was removed: " + REMOVED, REMOVED.isEmpty());
  }

  /**
   * A shortcut is removed without its document being read: the user may have no
   * access to the document.
   */
  public void testAnEditorDeletingAShortcutOfADocumentItCannotReadRemovesTheShortcut() throws Exception {
    Node target = addFile(folder, "private.docx");
    target.addMixin("exo:privilegeable");
    ((ExtendedNode) target).setPermissions(Map.of(READER, PermissionType.ALL));
    session.save();
    addShortcut(target, "private-shortcut.docx", Map.of(OWNER, PermissionType.ALL, READER, READ));

    Response response = delete(OWNER, FOLDER_NAME + "/shortcuts/private-shortcut.docx");

    assertEquals(204, response.getStatus());
    assertFalse("the shortcut stays", exists("shortcuts/private-shortcut.docx"));
    assertTrue("the document was removed", exists("private.docx"));
    assertTrue("the activity of the document was removed: " + REMOVED, REMOVED.isEmpty());
  }

  /**
   * The editor may remove the folder and its readable file, and has no access
   * to the other file, which the editor's own session does not list: the
   * repository refuses the whole removal, so no activity of the folder is
   * removed.
   */
  public void testAnEditorWithNoAccessToAFileOfAFolderRemovesNoActivityOfTheFolder() throws Exception {
    Node tree = folder.addNode("hidden-tree", "nt:folder");
    addFile(tree, "visible.docx");
    Node hiddenFile = addFile(tree, "hidden.docx");
    hiddenFile.addMixin("exo:privilegeable");
    ((ExtendedNode) hiddenFile).setPermissions(Map.of(READER, PermissionType.ALL));
    session.save();

    Response response = delete(OWNER, FOLDER_NAME + "/hidden-tree");

    assertEquals(403, response.getStatus());
    assertTrue("the folder was removed", exists("hidden-tree/visible.docx"));
    assertTrue("an activity of its files was removed: " + REMOVED, REMOVED.isEmpty());
    assertTrue("the removal of the folder was started: " + REMOVAL_STARTED, REMOVAL_STARTED.isEmpty());
  }

  /**
   * When the nodes below cannot be read to check the right, the removal is
   * refused before anything is removed.
   */
  public void testAFailureToReadTheNodesBelowRemovesNoActivity() throws Exception {
    addFile(folder, "unchecked.docx");
    ManageableRepository failingRepository = spy(repositoryService.getCurrentRepository());
    doAnswer(invocation -> {
      throw new RepositoryException("refused");
    }).when(failingRepository).getSystemSession(anyString());
    org.exoplatform.services.jcr.RepositoryService failingService = spy(repositoryService);
    doAnswer(invocation -> failingRepository).when(failingService).getCurrentRepository();
    WebDavServiceImpl failingWebDav = newService(failingService);

    service(OWNER);
    Response response;
    try {
      response = failingWebDav.delete(REPO_NAME, "collaboration" + FOLDER_PATH + "/unchecked.docx", null, null);
    } finally {
      applySystemSession();
    }

    assertTrue("the activity of the file was removed: " + REMOVED, REMOVED.isEmpty());
    assertEquals(403, response.getStatus());
    assertEquals("Forbidden", response.getEntity());
    assertTrue("the file was removed", exists("unchecked.docx"));
    assertTrue("the removal of the file was started: " + REMOVAL_STARTED, REMOVAL_STARTED.isEmpty());
  }

  /**
   * The owner of a file of their own personal folder holds every right on it,
   * though no entry gives them the REMOVE right: the file is removed, with its
   * activity. Mutant: the right checked without the file's path refuses it.
   */
  public void testAnOwnerWithNoRemoveEntryRemovesAFileOfTheirOwnPersonalFolder() throws Exception {
    Node ownFolder = addFolderOwnerMayAddTo(getOwnerHome());
    try {
      addFileAsOwner(ownFolder.getPath(), "own.docx");

      Response response = delete(OWNER, ownFolder.getPath().substring("/Users/".length()) + "/own.docx");

      assertEquals(204, response.getStatus());
      session.refresh(false);
      assertFalse("the file stays", session.itemExists(ownFolder.getPath() + "/own.docx"));
      assertEquals(List.of(ownFolder.getPath() + "/own.docx"), REMOVED);
    } finally {
      session.refresh(false);
      session.getItem(ownFolder.getPath()).remove();
      session.save();
    }
  }

  /**
   * The owner of a folder of their own personal folder removes it with the file
   * it holds: each node below is checked at its own path. Mutant: the nodes
   * below checked without their path refuse it.
   */
  public void testAnOwnerWithNoRemoveEntryRemovesAFolderOfTheirOwnPersonalFolder() throws Exception {
    Node ownFolder = addFolderOwnerMayAddTo(getOwnerHome());
    try {
      service(OWNER);
      try {
        Node tree = ((Node) session.getItem(ownFolder.getPath())).addNode("tree", "nt:folder");
        own(tree);
      } finally {
        applySystemSession();
      }
      addFileAsOwner(ownFolder.getPath() + "/tree", "own.docx");

      Response response = delete(OWNER, ownFolder.getPath().substring("/Users/".length()) + "/tree");

      assertEquals(204, response.getStatus());
      session.refresh(false);
      assertFalse("the folder stays", session.itemExists(ownFolder.getPath() + "/tree"));
    } finally {
      session.refresh(false);
      session.getItem(ownFolder.getPath()).remove();
      session.save();
    }
  }

  /**
   * Outside their own personal folder, the owner of a file has what its entries
   * give them: with no REMOVE entry, the removal is refused before anything is
   * removed.
   */
  public void testAnOwnerWithNoRemoveEntryIsRefusedOutsideTheirOwnPersonalFolder() throws Exception {
    Node sharedFolder = addFolderOwnerMayAddTo(folder);
    addFileAsOwner(sharedFolder.getPath(), "own.docx");

    Response response = delete(OWNER, FOLDER_NAME + "/" + sharedFolder.getName() + "/own.docx");

    assertEquals(403, response.getStatus());
    assertTrue("the file was removed", exists(sharedFolder.getName() + "/own.docx"));
    assertTrue("the activity of the file was removed: " + REMOVED, REMOVED.isEmpty());
    assertTrue("the removal of the file was started: " + REMOVAL_STARTED, REMOVAL_STARTED.isEmpty());
  }

  /**
   * COPY with the Overwrite header removes the destination file first, through
   * the same deletion. The user may add files to the folder, so the request
   * reaches that deletion, and may only read the file it names.
   */
  public void testAReaderCopyingOverAFileKeepsTheActivityOfTheFile() throws Exception {
    letReaderAddToTheFolder();
    addFile(folder, "source.docx");
    letReaderOnlyRead(addFile(folder, "overwritten.docx"));
    service = spy(service);

    service(READER);
    try {
      service.copy(REPO_NAME,
                   "collaboration" + FOLDER_PATH + "/source.docx",
                   "collaboration" + FOLDER_PATH + "/overwritten.docx",
                   null,
                   null,
                   "infinity",
                   null,
                   uriInfo(),
                   null);
    } finally {
      applySystemSession();
    }

    verify(service).delete(any(), endsWith(FOLDER_PATH + "/overwritten.docx"), any(), any());
    assertTrue("the file was removed", exists("overwritten.docx"));
    assertTrue("the activity of the file was removed: " + REMOVED, REMOVED.isEmpty());
    assertFalse("the removal of the file was started: " + REMOVAL_STARTED,
                REMOVAL_STARTED.contains(FOLDER_PATH + "/overwritten.docx"));
  }

  /**
   * MOVE with the Overwrite header removes the destination file first, through
   * the same deletion. The user may add files to the folder, so the request
   * reaches that deletion, and may only read the files.
   */
  public void testAReaderMovingOverAFileKeepsTheActivityOfTheFile() throws Exception {
    letReaderAddToTheFolder();
    letReaderOnlyRead(addFile(folder, "moved.docx"));
    letReaderOnlyRead(addFile(folder, "replaced.docx"));
    service = spy(service);

    service(READER);
    try {
      service.move(REPO_NAME,
                   "collaboration" + FOLDER_PATH + "/moved.docx",
                   "collaboration" + FOLDER_PATH + "/replaced.docx",
                   null,
                   null,
                   "infinity",
                   null,
                   uriInfo(),
                   null);
    } finally {
      applySystemSession();
    }

    verify(service).delete(any(), endsWith(FOLDER_PATH + "/replaced.docx"), any(), any());
    assertTrue("the file was removed", exists("replaced.docx"));
    assertTrue("the source was removed", exists("moved.docx"));
    assertTrue("the activity of the file was removed: " + REMOVED, REMOVED.isEmpty());
    assertFalse("the removal of the file was started: " + REMOVAL_STARTED,
                REMOVAL_STARTED.contains(FOLDER_PATH + "/replaced.docx"));
  }

  private void letReaderAddToTheFolder() throws Exception {
    ((ExtendedNode) folder).setPermission(READER, ADD);
    session.save();
  }

  private void letReaderOnlyRead(Node file) throws Exception {
    file.addMixin("exo:privilegeable");
    ((ExtendedNode) file).setPermissions(Map.of(OWNER, PermissionType.ALL, READER, READ));
    session.save();
  }

  /** The personal folder of the owner, created when the repository has none yet */
  private Node getOwnerHome() throws Exception {
    getService(NodeHierarchyCreator.class).getUserNode(sessionProvider, OWNER);
    session.refresh(false);
    return (Node) session.getItem(OWNER_HOME);
  }

  /** A folder whose list gives its user every right but the REMOVE one, as the folders of a personal drive do */
  private Node addFolderOwnerMayAddTo(Node parent) throws Exception {
    Node ownerFolder = parent.addNode("ownerFolder", "nt:unstructured");
    ownerFolder.addMixin("exo:privilegeable");
    ((ExtendedNode) ownerFolder).setPermissions(Map.of(OWNER, ADD));
    session.save();
    return ownerFolder;
  }

  private void addFileAsOwner(String parentPath, String name) throws Exception {
    service(OWNER);
    try {
      own(addFile((Node) session.getItem(parentPath), name));
    } finally {
      applySystemSession();
    }
  }

  /** Marks a node its user just created as theirs, as the repository's action does on the platform */
  private void own(Node node) throws Exception {
    if (!node.isNodeType("exo:owneable")) {
      node.addMixin("exo:owneable");
    }
    session.save();
    assertEquals(OWNER, ((ExtendedNode) node).getACL().getOwner());
    assertFalse(((ExtendedNode) node).getACL().getPermissions(OWNER).contains(PermissionType.REMOVE));
  }

  private Response delete(String user, String path) throws Exception {
    service(user);
    try {
      return service.delete(REPO_NAME, "collaboration/Users/" + path, null, null);
    } finally {
      applySystemSession();
    }
  }

  private void service(String user) throws Exception {
    ConversationState.setCurrent(new ConversationState(new Identity(user)));
    applyUserSession(user, "gtn", COLLABORATION_WS);
  }

  private boolean exists(String relativePath) throws Exception {
    applySystemSession();
    session.refresh(false);
    return session.getRootNode().hasNode("Users/" + FOLDER_NAME + "/" + relativePath);
  }

  private Node addFile(Node parent, String name) throws Exception {
    Node file = parent.addNode(name, "nt:file");
    Node resource = file.addNode("jcr:content", "nt:resource");
    resource.setProperty("jcr:mimeType", "text/plain");
    resource.setProperty("jcr:lastModified", Calendar.getInstance());
    resource.setProperty("jcr:data", new ByteArrayInputStream(name.getBytes(StandardCharsets.UTF_8)));
    session.save();
    return file;
  }

  private UriInfo uriInfo() {
    UriInfo uriInfo = mock(UriInfo.class);
    URI base = URI.create("http://localhost/portal/rest/private");
    when(uriInfo.getBaseUriBuilder()).thenAnswer(invocation -> new UriBuilderImpl().uri(base));
    when(uriInfo.getPath()).thenReturn("/private");
    return uriInfo;
  }

  private Node addShortcut(Node target, String name, Map<String, String[]> permissions) throws Exception {
    Node shortcuts = folder.hasNode("shortcuts") ? folder.getNode("shortcuts") : folder.addNode("shortcuts", "nt:unstructured");
    if (!shortcuts.isNodeType("exo:privilegeable")) {
      shortcuts.addMixin("exo:privilegeable");
      ((ExtendedNode) shortcuts).setPermissions(Map.of(OWNER, PermissionType.ALL, READER, PermissionType.ALL));
    }
    session.save();
    Node shortcut = WCMCoreUtils.getService(LinkManager.class).createLink(shortcuts, "exo:symlink", target, name);
    if (!shortcut.isNodeType("exo:privilegeable")) {
      shortcut.addMixin("exo:privilegeable");
    }
    ((ExtendedNode) shortcut).setPermissions(permissions);
    session.save();
    return shortcut;
  }

  private WebDavServiceImpl newService(org.exoplatform.services.jcr.RepositoryService jcrRepositoryService) throws Exception {
    AutoVersionService autoVersionService = mock(AutoVersionService.class);
    when(autoVersionService.getDriveAutoVersion()).thenReturn(List.of());
    return new WebDavServiceImpl(new InitParams(),
                                 jcrRepositoryService,
                                 mock(ExoFeatureService.class),
                                 (DumpThreadLocalSessionProviderService) sessionProviderService_,
                                 container,
                                 WCMCoreUtils.getService(NodeFinder.class),
                                 autoVersionService,
                                 mock(ManageDriveService.class));
  }
}
