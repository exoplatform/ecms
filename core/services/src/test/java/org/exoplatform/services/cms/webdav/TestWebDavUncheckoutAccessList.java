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
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import javax.jcr.InvalidItemStateException;
import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.ws.rs.core.Response;

import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.exoplatform.commons.api.settings.ExoFeatureService;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.ecms.test.DumpThreadLocalSessionProviderService;
import org.exoplatform.services.cms.documents.AutoVersionService;
import org.exoplatform.services.cms.documents.security.ArrivalFailureCase;
import org.exoplatform.services.cms.documents.security.ArrivalFailureRecord;
import org.exoplatform.services.cms.documents.security.ArrivalFailureRecorder;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.access.AccessControlEntry;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.impl.core.SessionImpl;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.wcm.BaseWCMTestCase;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;


/**
 * Cancelling the checkout of a document over the legacy WebDAV endpoint leaves
 * its access list as it is.
 */
public class TestWebDavUncheckoutAccessList extends BaseWCMTestCase {

  private static final String   MEMBER  = "member";

  private static final String   EDITOR  = "editor";

  private static final String   CANCELLER = "john";

  private static final String[] EDIT    = new String[] { PermissionType.READ, PermissionType.ADD_NODE,
      PermissionType.SET_PROPERTY, PermissionType.REMOVE };

  private static final String[] READ    = new String[] { PermissionType.READ };

  private Node                  usersRoot;

  private boolean               usersRootCreated;

  private Node                  folder;

  private WebDavServiceImpl     service;

  private ManageableRepository  currentRepository;

  @Override
  public void setUp() throws Exception {
    super.setUp();
    usersRoot = session.getRootNode().hasNode("Users") ? session.getRootNode().getNode("Users") : null;
    if (usersRoot == null) {
      usersRoot = session.getRootNode().addNode("Users", "nt:unstructured");
      usersRootCreated = true;
    }
    folder = usersRoot.addNode("uncheckoutFolder", "nt:unstructured");
    session.save();
    currentRepository = repositoryService.getCurrentRepository();
    service = newService(repositoryService);
    ConversationState.setCurrent(new ConversationState(new Identity(CANCELLER)));
  }

  @Override
  public void tearDown() throws Exception {
    ConversationState.setCurrent(null);
    applySystemSession();
    session.refresh(false);
    session.getRootNode().getNode("Users/uncheckoutFolder").remove();
    if (usersRootCreated) {
      session.getRootNode().getNode("Users").remove();
    }
    session.save();
    super.tearDown();
  }

  public void testADocumentWithoutAListOfItsOwnStillReadsItsFoldersList() throws Exception {
    // The canceller edits the document through its folder's list
    folder.addMixin("exo:privilegeable");
    ((ExtendedNode) folder).setPermissions(Map.of(CANCELLER, EDIT, MEMBER, READ));
    session.save();
    Node document = addVersionedFile("no-own-list.txt");
    document.checkin();
    document.checkout();
    String uuid = document.getUUID();

    Response response = cancel("no-own-list.txt");

    assertEquals(200, response.getStatus());
    Node cancelled = reload(uuid);
    assertFalse(cancelled.isCheckedOut());
    assertFalse(cancelled.isNodeType("exo:privilegeable"));
    assertEquals(entriesOf(session.getRootNode().getNode("Users/uncheckoutFolder")), entriesOf(cancelled));
  }

  public void testANonVersionableDocumentStillAnswersConflict() throws Exception {
    Node file = folder.addNode("not-versionable.txt", "nt:file");
    Node resource = file.addNode("jcr:content", "nt:resource");
    resource.setProperty("jcr:mimeType", "text/plain");
    resource.setProperty("jcr:lastModified", Calendar.getInstance());
    resource.setProperty("jcr:data", new ByteArrayInputStream("content".getBytes(StandardCharsets.UTF_8)));
    session.save();

    Response response = cancel("not-versionable.txt");

    assertEquals(409, response.getStatus());
  }

  public void testAnAddedShareIsKept() throws Exception {
    Node document = addVersionedFile("share-added.txt");
    document.checkin();
    document.checkout();
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermissions(Map.of(CANCELLER, EDIT, MEMBER, READ));
    session.save();

    String uuid = document.getUUID();
    Response response = cancel("share-added.txt");

    assertEquals(200, response.getStatus());
    Node cancelled = reload(uuid);
    assertFalse(cancelled.isCheckedOut());
    assertTrue(cancelled.isNodeType("exo:privilegeable"));
    assertEquals(Set.of(CANCELLER + " read", CANCELLER + " add_node", CANCELLER + " set_property", CANCELLER + " remove",
                        MEMBER + " read"),
                 entriesOf(cancelled));
  }

  public void testARevokedShareStaysRevoked() throws Exception {
    Node document = addVersionedFile("share-revoked.txt");
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermissions(Map.of(CANCELLER, EDIT, MEMBER, READ));
    session.save();
    document.checkin();
    document.checkout();
    ((ExtendedNode) document).setPermissions(Map.of(CANCELLER, EDIT, EDITOR, READ));
    session.save();

    String uuid = document.getUUID();
    Response response = cancel("share-revoked.txt");

    assertEquals(200, response.getStatus());
    Node cancelled = reload(uuid);
    assertFalse(cancelled.isCheckedOut());
    Set<String> entries = entriesOf(cancelled);
    assertTrue(entries.contains(EDITOR + " read"));
    assertFalse(entries.contains(MEMBER + " read"));
  }

  public void testARemovedPrivateListStaysRemoved() throws Exception {
    // Once its own list is removed, the canceller edits the document through its folder's list
    folder.addMixin("exo:privilegeable");
    ((ExtendedNode) folder).setPermissions(Map.of(CANCELLER, EDIT, EDITOR, READ));
    session.save();
    Node document = addVersionedFile("list-removed.txt");
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermissions(Map.of(CANCELLER, EDIT, MEMBER, READ));
    session.save();
    document.checkin();
    document.checkout();
    document.removeMixin("exo:privilegeable");
    session.save();

    String uuid = document.getUUID();
    Response response = cancel("list-removed.txt");

    assertEquals(200, response.getStatus());
    Node cancelled = reload(uuid);
    assertFalse(cancelled.isCheckedOut());
    assertFalse(cancelled.isNodeType("exo:privilegeable"));
    assertEquals(entriesOf(session.getRootNode().getNode("Users/uncheckoutFolder")), entriesOf(cancelled));
  }

  public void testACancellerGrantedOnlyByTheCurrentListKeepsTheAccess() throws Exception {
    Node document = addVersionedFile("granted-later.txt");
    document.checkin();
    document.checkout();
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermissions(Map.of(CANCELLER, EDIT, EDITOR, READ));
    session.save();

    String uuid = document.getUUID();
    Response response = cancel("granted-later.txt");

    assertEquals(200, response.getStatus());
    Node cancelled = reload(uuid);
    assertTrue(cancelled.isNodeType("exo:privilegeable"));
    assertTrue(entriesOf(cancelled).containsAll(Set.of(CANCELLER + " add_node", CANCELLER + " set_property", EDITOR + " read")));
  }

  public void testADocumentLockedByAnotherUserAnswersLockedAndKeepsItsList() throws Exception {
    Node document = addVersionedFile("locked.txt");
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermissions(Map.of(CANCELLER, EDIT, MEMBER, READ));
    session.save();
    document.checkin();
    document.checkout();
    document.addMixin("mix:lockable");
    session.save();
    document.lock(true, false);
    Set<String> before = entriesOf(document);

    String uuid = document.getUUID();
    Response response = cancel("locked.txt");

    assertEquals(423, response.getStatus());
    Node locked = reload(uuid);
    assertTrue(locked.isCheckedOut());
    assertEquals(before, entriesOf(locked));
  }

  public void testAFailureWhilePuttingTheListBackIsLoggedAndRethrown() throws Exception {
    Node document = addVersionedFile("put-back-fails.txt");
    String uuid = document.getUUID();
    document.checkin();
    document.checkout();
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermissions(Map.of(CANCELLER, EDIT, MEMBER, READ));
    session.save();
    // The first system session reads the list, the second one has to put it back
    ManageableRepository failingRepository = spy(currentRepository);
    AtomicInteger systemSessions = new AtomicInteger();
    doAnswer(invocation -> {
      if (systemSessions.incrementAndGet() > 1) {
        throw new RepositoryException("refused");
      }
      return invocation.callRealMethod();
    }).when(failingRepository).getSystemSession(anyString());
    org.exoplatform.services.jcr.RepositoryService failingService = spy(repositoryService);
    doAnswer(invocation -> failingRepository).when(failingService).getCurrentRepository();
    WebDavServiceImpl failingWebDav = newService(failingService);
    Logger logger = (Logger) LoggerFactory.getLogger(WebDavServiceImpl.class.getName());
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    Level level = logger.getLevel();
    logger.setLevel(Level.ERROR);

    applyUserSession(CANCELLER, "gtn", COLLABORATION_WS);
    try {
      failingWebDav.uncheckout(REPO_NAME, "collaboration/Users/uncheckoutFolder/put-back-fails.txt", null, null);
      fail("The failure must reach the caller");
    } catch (IllegalStateException e) {
      assertEquals("refused", e.getCause().getMessage());
    } finally {
      applySystemSession();
      logger.detachAppender(appender);
      logger.setLevel(level);
    }
    assertTrue(appender.list.stream()
                            .anyMatch(event -> event.getLevel() == Level.ERROR
                                && event.getFormattedMessage().contains(uuid)
                                && event.getFormattedMessage().contains("access list could not be kept")));
  }

  /**
   * The cancel has to add the private-access mixin, so it checks the document
   * out; the write that fails comes after the document's own list is saved.
   */
  public void testAFailureAfterTheDocumentsOwnListIsSavedChecksTheDocumentInAgain() throws Exception {
    assertACancelFailingOnSaveChecksTheDocumentInAgain("checked-in-again.txt", 2);
  }

  /**
   * The document's own save is the one refused: its mixin and list are still
   * pending, which the check-in refuses until they are dropped.
   */
  public void testAFailureOnTheDocumentsOwnSaveChecksTheDocumentInAgain() throws Exception {
    assertACancelFailingOnSaveChecksTheDocumentInAgain("checked-in-again-own-save.txt", 1);
  }

  private void assertACancelFailingOnSaveChecksTheDocumentInAgain(String fileName, int refusedSave) throws Exception {
    Node document = addVersionedFile(fileName);
    String uuid = document.getUUID();
    document.checkin();
    document.checkout();
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermissions(Map.of(CANCELLER, EDIT, MEMBER, READ));
    session.save();
    // The first system session reads the lists; in the second one, the refusedSave-th save is refused
    ManageableRepository failingRepository = spy(currentRepository);
    AtomicInteger systemSessions = new AtomicInteger();
    AtomicInteger depth = new AtomicInteger();
    doAnswer(invocation -> {
      SessionImpl systemSession;
      depth.incrementAndGet();
      try {
        systemSession = (SessionImpl) invocation.callRealMethod();
      } finally {
        depth.decrementAndGet();
      }
      // the repository's own calls to its overload are not requests for a session
      if (depth.get() > 0 || systemSessions.incrementAndGet() == 1) {
        return systemSession;
      }
      SessionImpl failingSession = spy(systemSession);
      AtomicInteger saves = new AtomicInteger();
      doAnswer(save -> {
        if (saves.incrementAndGet() == refusedSave) {
          throw new RepositoryException("refused");
        }
        return save.callRealMethod();
      }).when(failingSession).save();
      return failingSession;
    }).when(failingRepository).getSystemSession(anyString());
    org.exoplatform.services.jcr.RepositoryService failingService = spy(repositoryService);
    doAnswer(invocation -> failingRepository).when(failingService).getCurrentRepository();
    WebDavServiceImpl failingWebDav = newService(failingService);
    Logger logger = (Logger) LoggerFactory.getLogger(WebDavServiceImpl.class.getName());
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    Level level = logger.getLevel();
    logger.setLevel(Level.ERROR);

    applyUserSession(CANCELLER, "gtn", COLLABORATION_WS);
    try {
      failingWebDav.uncheckout(REPO_NAME, "collaboration/Users/uncheckoutFolder/" + fileName, null, null);
      fail("The failure must reach the caller");
    } catch (IllegalStateException e) {
      assertEquals("refused", e.getCause().getMessage());
    } finally {
      applySystemSession();
      logger.detachAppender(appender);
      logger.setLevel(level);
    }
    assertFalse("the document was left checked out", reload(uuid).isCheckedOut());
    assertTrue(appender.list.stream()
                            .anyMatch(event -> event.getLevel() == Level.ERROR
                                && event.getFormattedMessage().contains(uuid)
                                && event.getFormattedMessage().contains("access list could not be kept")));
  }

  /**
   * A put-back refused on a document of a space drive is recorded for the
   * retry with the drive read before the cancel, the list put back, and the
   * list the document holds, read through a session of its own: the version's,
   * not the refused save's pending one. Mutants: the call to the recording
   * removed, the two lists swapped, the drive not passed.
   */
  public void testAPutBackRefusedInASpaceDriveIsRecordedWithTheListTheDocumentHolds() throws Exception {
    String uuid = addDocumentWhoseVersionHoldsAnotherList("recorded.txt");
    DocumentSpaceGuard guard = guardReadingTheDrive("/Groups/spaces/team");
    ArrivalFailureRecorder recorder = mock(ArrivalFailureRecorder.class);

    cancelFailing("recorded.txt", 1, 0, guard, recorder);

    ArrivalFailureRecord record = recorded(recorder);
    assertEquals(ArrivalFailureCase.VERSION_RESTORE, record.failureCase());
    assertEquals(uuid, record.nodeId());
    assertEquals(COLLABORATION_WS, record.workspace());
    assertEquals("/Groups/spaces/team", record.drive());
    assertEquals(Map.of(CANCELLER, Set.of(EDIT), MEMBER, Set.of(READ)), asSets(record.before()));
    assertEquals(Map.of(CANCELLER, Set.of(EDIT)), asSets(record.broughtBack()));
  }

  /**
   * The document's own list is put back and a list below it is refused: the
   * document holds the list to put back, nothing is recorded. Mutant: recorded
   * whatever the list the document holds.
   */
  public void testAPutBackRefusedOnlyBelowTheDocumentIsNotRecorded() throws Exception {
    Node document = addVersionedFile("refused-below.txt");
    document.checkin();
    document.checkout();
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermissions(Map.of(CANCELLER, EDIT, MEMBER, READ));
    session.save();
    String uuid = document.getUUID();
    ArrivalFailureRecorder recorder = mock(ArrivalFailureRecorder.class);

    // the document needs the private-access mixin again: its own save is the first, the lists below it the second
    cancelFailing("refused-below.txt", 2, 0, guardReadingTheDrive("/Groups/spaces/team"), recorder);

    assertTrue(reload(uuid).isNodeType("exo:privilegeable"));
    verify(recorder, never()).record(any());
  }

  /**
   * A document outside every space drive is not recorded: the retry handles
   * space drives only. Mutant: recorded whatever its drive.
   */
  public void testAPutBackRefusedOutsideEverySpaceDriveIsNotRecorded() throws Exception {
    addDocumentWhoseVersionHoldsAnotherList("outside.txt");
    ArrivalFailureRecorder recorder = mock(ArrivalFailureRecorder.class);

    cancelFailing("outside.txt", 1, 0, guardReadingTheDrive(null), recorder);

    verify(recorder, never()).record(any());
  }

  /**
   * A document whose drive cannot be read is recorded, with no drive, which
   * the retry clears. Mutant: not recorded when the drive cannot be read.
   */
  public void testAPutBackRefusedOnADocumentWhoseDriveCannotBeReadIsRecordedWithNoDrive() throws Exception {
    addDocumentWhoseVersionHoldsAnotherList("unreadable-drive.txt");
    DocumentSpaceGuard guard = guardReadingTheDrive(null);
    doThrow(new RepositoryException("unreadable")).when(guard).getStoredDriveRoot(any());
    ArrivalFailureRecorder recorder = mock(ArrivalFailureRecorder.class);

    cancelFailing("unreadable-drive.txt", 1, 0, guard, recorder);

    ArrivalFailureRecord record = recorded(recorder);
    assertNull(record.drive());
    assertEquals(Map.of(CANCELLER, Set.of(EDIT)), asSets(record.broughtBack()));
  }

  /**
   * The list the document holds cannot be read after the refusal: the failure
   * is recorded with none. Mutant: not recorded when that read fails.
   */
  public void testAPutBackRefusedOnADocumentThatCannotBeReadAgainIsRecordedWithNoListHeld() throws Exception {
    addDocumentWhoseVersionHoldsAnotherList("unreadable-after.txt");
    ArrivalFailureRecorder recorder = mock(ArrivalFailureRecorder.class);

    // the third system session, the one reading the list held, cannot be opened
    cancelFailing("unreadable-after.txt", 1, 3, guardReadingTheDrive("/Groups/spaces/team"), recorder);

    ArrivalFailureRecord record = recorded(recorder);
    assertEquals("/Groups/spaces/team", record.drive());
    assertEquals(Map.of(CANCELLER, Set.of(EDIT), MEMBER, Set.of(READ)), asSets(record.before()));
    assertNull(record.broughtBack());
  }

  /**
   * The lists below a folder are refused once the folder's own list is put
   * back: the error names the nodes below whose list is not put back, not the
   * folder, nor a node the cancel did not bring back; nothing is recorded.
   * Mutants: the nodes below not named; the folder still named once its list
   * is saved; a node the cancel removed still named.
   */
  public void testAPutBackRefusedBelowAFolderNamesTheNodesNotPutBack() throws Exception {
    Node versionableFolder = addVersionedFolder("named-below");
    Node child = addFileWithList(versionableFolder, "child.txt", Map.of(CANCELLER, PermissionType.ALL, MEMBER, READ));
    String folderUuid = versionableFolder.getUUID();
    String childId = ((ExtendedNode) child).getIdentifier();
    versionableFolder.checkin();
    versionableFolder.checkout();
    ((ExtendedNode) child).setPermissions(Map.of(CANCELLER, PermissionType.ALL, EDITOR, READ));
    Node added = addFileWithList(versionableFolder, "added-after.txt", Map.of(CANCELLER, PermissionType.ALL));
    String addedId = ((ExtendedNode) added).getIdentifier();
    ArrivalFailureRecorder recorder = mock(ArrivalFailureRecorder.class);

    // the folder's own save is the first, the lists below it the second
    String nodes = notPutBackNodesLogged(folderUuid,
                                         () -> cancelFailing("named-below",
                                                             2,
                                                             0,
                                                             guardReadingTheDrive("/Groups/spaces/team"),
                                                             recorder));

    assertTrue(nodes, nodes.contains(childId));
    assertFalse(nodes, nodes.contains(folderUuid));
    assertFalse(nodes, nodes.contains(addedId));
    verify(recorder, never()).record(any());
  }

  /**
   * The removal of a list below a folder is refused after the lists below it
   * are put back: the error names the node whose list is not removed, not the
   * nodes whose list is saved. Mutants: a node put back still named; a node
   * with no list to put back still named.
   */
  public void testAPutBackRefusedAtARemovalBelowAFolderNamesOnlyTheNodesNotPutBack() throws Exception {
    Node versionableFolder = addVersionedFolder("named-at-removal");
    Node kept = addFileWithList(versionableFolder, "kept.txt", Map.of(CANCELLER, PermissionType.ALL, MEMBER, READ));
    Node removed = addFileWithList(versionableFolder, "removed.txt", Map.of(CANCELLER, PermissionType.ALL, MEMBER, READ));
    String folderUuid = versionableFolder.getUUID();
    String keptId = ((ExtendedNode) kept).getIdentifier();
    String keptContentId = ((ExtendedNode) kept.getNode("jcr:content")).getIdentifier();
    String removedId = ((ExtendedNode) removed).getIdentifier();
    versionableFolder.checkin();
    versionableFolder.checkout();
    ((ExtendedNode) kept).setPermissions(Map.of(CANCELLER, PermissionType.ALL, EDITOR, READ));
    removed.removeMixin("exo:privilegeable");
    session.save();

    // the folder's own save, the lists below it, then the first removal's save, refused
    String nodes = notPutBackNodesLogged(folderUuid,
                                         () -> cancelFailing("named-at-removal",
                                                             3,
                                                             0,
                                                             guardReadingTheDrive("/Groups/spaces/team"),
                                                             mock(ArrivalFailureRecorder.class)));

    assertTrue(nodes, nodes.contains(removedId));
    assertFalse(nodes, nodes.contains(keptId));
    assertFalse(nodes, nodes.contains(keptContentId));
  }

  /**
   * Once every list is put back, the check-in of a document whose
   * private-access mixin changes fails: the error says its check-in failed,
   * and names no node. Only a repository error reaches that check-in in
   * production; the harness reaches it with saves that return without saving,
   * which the cancel counts as put back and which leave the pending changes
   * the engine's check-in refuses (NodeImpl#checkin). Mutant: the nodes'
   * message whatever is left to put back.
   */
  public void testACancelWhoseCheckInFailsOnceItsListsArePutBackSaysSo() throws Exception {
    Node document = addVersionedFile("not-checked-in.txt");
    document.checkin();
    document.checkout();
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermissions(Map.of(CANCELLER, EDIT, MEMBER, READ));
    session.save();
    String uuid = document.getUUID();
    Logger logger = (Logger) LoggerFactory.getLogger(WebDavServiceImpl.class.getName());
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    Level level = logger.getLevel();
    logger.setLevel(Level.ERROR);

    // every save returns without saving: the first check-in then meets pending changes
    try {
      cancelFailing("not-checked-in.txt", 0, 0, guardReadingTheDrive(null), mock(ArrivalFailureRecorder.class));
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(level);
    }

    String message = appender.list.stream()
                                  .filter(event -> event.getLevel() == Level.ERROR)
                                  .map(ILoggingEvent::getFormattedMessage)
                                  .filter(text -> text.contains("Checkout of document " + uuid))
                                  .findFirst()
                                  .orElseThrow(() -> new AssertionError("no error names the document: " + appender.list));
    assertTrue(message, message.contains("its check-in failed"));
    assertFalse(message, message.contains("were not put back"));
  }

  /**
   * @return what the cancel's error says after "the nodes ": the nodes whose
   *         list is not put back, and the rest of the message
   */
  private String notPutBackNodesLogged(String documentUuid, ThrowingRunnable cancel) throws Exception {
    Logger logger = (Logger) LoggerFactory.getLogger(WebDavServiceImpl.class.getName());
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    Level level = logger.getLevel();
    logger.setLevel(Level.ERROR);
    try {
      cancel.run();
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(level);
    }
    String message = appender.list.stream()
                                  .filter(event -> event.getLevel() == Level.ERROR)
                                  .map(ILoggingEvent::getFormattedMessage)
                                  .filter(text -> text.contains("Checkout of document " + documentUuid))
                                  .findFirst()
                                  .orElseThrow(() -> new AssertionError("no error names the document: " + appender.list));
    int index = message.indexOf("the nodes ");
    assertTrue(message, index >= 0);
    return message.substring(index);
  }

  /** A step that may throw */
  private interface ThrowingRunnable {
    void run() throws Exception;
  }

  /**
   * @return the uuid of a document whose version holds the canceller's entry
   *         alone and whose current list adds the member's
   */
  private String addDocumentWhoseVersionHoldsAnotherList(String name) throws Exception {
    Node document = addVersionedFile(name);
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermissions(Map.of(CANCELLER, EDIT));
    session.save();
    document.checkin();
    document.checkout();
    ((ExtendedNode) document).setPermissions(Map.of(CANCELLER, EDIT, MEMBER, READ));
    session.save();
    return document.getUUID();
  }

  /**
   * @return a guard reading access lists from the repository and the drive
   *         given for every node
   */
  private DocumentSpaceGuard guardReadingTheDrive(String drive) throws Exception {
    DocumentSpaceGuard guard = spy(DocumentSpaceGuard.getInstance());
    doReturn(drive).when(guard).getStoredDriveRoot(any());
    return guard;
  }

  /**
   * Cancels the checkout through a repository whose system sessions, after
   * the first one, which reads the lists, refuse their refusedSave-th save, or,
   * for 0, return from every save without saving, as a save that loses its
   * changes; the refusedSession-th system session asked for cannot be opened,
   * none for 0. The failure reaches the caller.
   */
  private void cancelFailing(String fileName,
                             int refusedSave,
                             int refusedSession,
                             DocumentSpaceGuard guard,
                             ArrivalFailureRecorder recorder) throws Exception {
    ManageableRepository failingRepository = spy(currentRepository);
    AtomicInteger systemSessions = new AtomicInteger();
    AtomicInteger depth = new AtomicInteger();
    doAnswer(invocation -> {
      if (depth.get() == 0 && systemSessions.get() + 1 == refusedSession) {
        systemSessions.incrementAndGet();
        throw new RepositoryException("no session");
      }
      SessionImpl systemSession;
      depth.incrementAndGet();
      try {
        systemSession = (SessionImpl) invocation.callRealMethod();
      } finally {
        depth.decrementAndGet();
      }
      // the repository's own calls to its overload are not requests for a session
      if (depth.get() > 0 || systemSessions.incrementAndGet() == 1) {
        return systemSession;
      }
      SessionImpl failingSession = spy(systemSession);
      AtomicInteger saves = new AtomicInteger();
      doAnswer(save -> {
        if (refusedSave == 0) {
          return null;
        }
        if (saves.incrementAndGet() == refusedSave) {
          throw new RepositoryException("refused");
        }
        return save.callRealMethod();
      }).when(failingSession).save();
      return failingSession;
    }).when(failingRepository).getSystemSession(anyString());
    org.exoplatform.services.jcr.RepositoryService failingService = spy(repositoryService);
    doAnswer(invocation -> failingRepository).when(failingService).getCurrentRepository();
    WebDavServiceImpl failingWebDav = spy(newService(failingService));
    doReturn(guard).when(failingWebDav).getDocumentSpaceGuard();
    doReturn(recorder).when(failingWebDav).getArrivalFailureRecorder();

    applyUserSession(CANCELLER, "gtn", COLLABORATION_WS);
    try {
      failingWebDav.uncheckout(REPO_NAME, "collaboration/Users/uncheckoutFolder/" + fileName, null, null);
      fail("The failure must reach the caller");
    } catch (IllegalStateException e) {
      if (refusedSave > 0) {
        assertEquals("refused", e.getCause().getMessage());
      } else {
        // the check-in refuses the changes the saves left pending
        assertTrue(String.valueOf(e.getCause()), e.getCause() instanceof InvalidItemStateException);
      }
    } finally {
      applySystemSession();
    }
  }

  private ArrivalFailureRecord recorded(ArrivalFailureRecorder recorder) {
    ArgumentCaptor<ArrivalFailureRecord> record = ArgumentCaptor.forClass(ArrivalFailureRecord.class);
    verify(recorder).record(record.capture());
    return record.getValue();
  }

  /**
   * @return the list with each identity's permissions as a set, compared as
   *         the retry compares lists, identity by identity whatever the order
   *         (documents ArrivalRecordFold#isSameList)
   */
  private static Map<String, Set<String>> asSets(Map<String, List<String>> accessList) {
    return accessList == null ? null
                              : accessList.entrySet()
                                          .stream()
                                          .collect(Collectors.toMap(Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
  }

  public void testAShareRevokedOnAFileOfAFolderStaysRevokedWhenItsCheckoutIsCancelled() throws Exception {
    Node versionableFolder = addVersionedFolder("revoked-folder");
    Node child = addFileWithList(versionableFolder, "child.txt", Map.of(CANCELLER, PermissionType.ALL, MEMBER, READ));
    Node deeper = addFileWithList(versionableFolder.addNode("sub", "nt:folder"),
                                  "deeper.txt",
                                  Map.of(CANCELLER, PermissionType.ALL, MEMBER, READ));
    String folderUuid = versionableFolder.getUUID();
    versionableFolder.checkin();
    versionableFolder.checkout();
    ((ExtendedNode) child).setPermissions(Map.of(CANCELLER, PermissionType.ALL, EDITOR, READ));
    ((ExtendedNode) deeper).setPermissions(Map.of(CANCELLER, PermissionType.ALL, EDITOR, READ));
    session.save();

    Response response = cancel("revoked-folder");

    assertEquals(200, response.getStatus());
    reload(folderUuid);
    Set<String> entries = entriesOf(session.getRootNode().getNode("Users/uncheckoutFolder/revoked-folder/child.txt"));
    assertFalse("the revoked share came back: " + entries, entries.contains(MEMBER + " read"));
    assertTrue(entries.contains(EDITOR + " read"));
    Set<String> deeperEntries = entriesOf(session.getRootNode().getNode("Users/uncheckoutFolder/revoked-folder/sub/deeper.txt"));
    assertFalse("the revoked share came back below: " + deeperEntries, deeperEntries.contains(MEMBER + " read"));
    assertTrue(deeperEntries.contains(EDITOR + " read"));
  }

  public void testAListOfItsOwnGainedByAFileOfAFolderAfterTheCheckoutIsKeptWhenItIsCancelled() throws Exception {
    Node versionableFolder = addVersionedFolder("gained-folder");
    Node child = versionableFolder.addNode("child.txt", "nt:file");
    Node resource = child.addNode("jcr:content", "nt:resource");
    resource.setProperty("jcr:mimeType", "text/plain");
    resource.setProperty("jcr:lastModified", Calendar.getInstance());
    resource.setProperty("jcr:data", new ByteArrayInputStream("c".getBytes(StandardCharsets.UTF_8)));
    session.save();
    String folderUuid = versionableFolder.getUUID();
    versionableFolder.checkin();
    versionableFolder.checkout();
    child.addMixin("exo:privilegeable");
    ((ExtendedNode) child).setPermissions(Map.of(CANCELLER, PermissionType.ALL, EDITOR, READ));
    session.save();

    Response response = cancel("gained-folder");

    assertEquals(200, response.getStatus());
    Node cancelled = reload(folderUuid);
    assertTrue(entriesOf(cancelled.getNode("child.txt")).contains(EDITOR + " read"));
    assertFalse(cancelled.isCheckedOut());
  }

  public void testAListOfItsOwnRemovedFromAFileOfAFolderAfterTheCheckoutStaysRemovedWhenItIsCancelled() throws Exception {
    Node versionableFolder = addVersionedFolder("removed-below-folder");
    Node child = addFileWithList(versionableFolder, "child.txt", Map.of(CANCELLER, PermissionType.ALL, MEMBER, READ));
    String folderUuid = versionableFolder.getUUID();
    versionableFolder.checkin();
    versionableFolder.checkout();
    child.removeMixin("exo:privilegeable");
    session.save();

    Response response = cancel("removed-below-folder");

    assertEquals(200, response.getStatus());
    Node cancelled = reload(folderUuid);
    Node cancelledChild = cancelled.getNode("child.txt");
    assertFalse(cancelledChild.isNodeType("exo:privilegeable"));
    assertEquals(entriesOf(cancelled), entriesOf(cancelledChild));
    assertFalse(cancelled.isCheckedOut());
  }

  public void testAListRemovedBelowAFolderThatReadsAChangedListStaysRemovedWhenItIsCancelled() throws Exception {
    Node versionableFolder = addVersionedFolder("stale-parent-folder");
    Node changed = versionableFolder.addNode("changed", "nt:folder");
    changed.addMixin("exo:privilegeable");
    ((ExtendedNode) changed).setPermissions(Map.of(CANCELLER, PermissionType.ALL, "bob", READ));
    session.save();
    Node inheriting = changed.addNode("inheriting", "nt:folder");
    Node removed = addFileWithList(inheriting, "removed.txt", Map.of(CANCELLER, PermissionType.ALL, "bob", READ));
    String folderUuid = versionableFolder.getUUID();
    versionableFolder.checkin();
    versionableFolder.checkout();
    ((ExtendedNode) changed).setPermissions(Map.of(CANCELLER, PermissionType.ALL));
    removed.removeMixin("exo:privilegeable");
    session.save();

    Response response = cancel("stale-parent-folder");

    assertEquals(200, response.getStatus());
    Node cancelled = reload(folderUuid);
    Node cancelledRemoved = cancelled.getNode("changed/inheriting/removed.txt");
    assertFalse(cancelledRemoved.isNodeType("exo:privilegeable"));
    assertFalse("the revoked share came back: " + entriesOf(cancelledRemoved), entriesOf(cancelledRemoved).contains("bob read"));
    assertEquals(entriesOf(cancelled.getNode("changed")), entriesOf(cancelledRemoved));
    assertFalse(cancelled.isCheckedOut());
  }

  public void testAFileOfAFolderKeepsItsListWhenTheCheckoutOfTheFolderIsCancelled() throws Exception {
    Node versionableFolder = addVersionedFolder("untouched-folder");
    Node child = addFileWithList(versionableFolder, "child.txt", Map.of(CANCELLER, PermissionType.ALL, MEMBER, READ));
    Node sub = versionableFolder.addNode("sub", "nt:folder");
    Node deeper = addFileWithList(sub, "deeper.txt", Map.of(CANCELLER, PermissionType.ALL, EDITOR, READ));
    session.save();
    String folderUuid = versionableFolder.getUUID();
    Set<String> childBefore = entriesOf(child);
    Set<String> deeperBefore = entriesOf(deeper);
    versionableFolder.checkin();
    versionableFolder.checkout();

    Response response = cancel("untouched-folder");

    assertEquals(200, response.getStatus());
    reload(folderUuid);
    assertEquals(childBefore, entriesOf(session.getRootNode().getNode("Users/uncheckoutFolder/untouched-folder/child.txt")));
    assertEquals(deeperBefore,
                 entriesOf(session.getRootNode().getNode("Users/uncheckoutFolder/untouched-folder/sub/deeper.txt")));
  }

  private Node addVersionedFolder(String name) throws Exception {
    Node versionableFolder = folder.addNode(name, "nt:folder");
    versionableFolder.addMixin("mix:versionable");
    versionableFolder.addMixin("exo:privilegeable");
    ((ExtendedNode) versionableFolder).setPermissions(Map.of(CANCELLER, PermissionType.ALL));
    session.save();
    return versionableFolder;
  }

  private Node addFileWithList(Node parent, String name, Map<String, String[]> permissions) throws Exception {
    Node file = parent.addNode(name, "nt:file");
    Node resource = file.addNode("jcr:content", "nt:resource");
    resource.setProperty("jcr:mimeType", "text/plain");
    resource.setProperty("jcr:lastModified", Calendar.getInstance());
    resource.setProperty("jcr:data", new ByteArrayInputStream(name.getBytes(StandardCharsets.UTF_8)));
    file.addMixin("exo:privilegeable");
    ((ExtendedNode) file).setPermissions(permissions);
    session.save();
    return file;
  }

  private WebDavServiceImpl newService(org.exoplatform.services.jcr.RepositoryService jcrRepositoryService) throws Exception {
    AutoVersionService autoVersionService = mock(AutoVersionService.class);
    when(autoVersionService.getDriveAutoVersion()).thenReturn(java.util.List.of());
    return new WebDavServiceImpl(new InitParams(),
                                 jcrRepositoryService,
                                 mock(ExoFeatureService.class),
                                 (DumpThreadLocalSessionProviderService) sessionProviderService_,
                                 container,
                                 WCMCoreUtils.getService(NodeFinder.class),
                                 autoVersionService,
                                 mock(ManageDriveService.class));
  }

  /**
   * The canceller's own session cancels the checkout
   */
  private Response cancel(String name) throws Exception {
    applyUserSession(CANCELLER, "gtn", COLLABORATION_WS);
    try {
      return service.uncheckout(REPO_NAME, "collaboration/Users/uncheckoutFolder/" + name, null, null);
    } finally {
      applySystemSession();
    }
  }

  private Node addVersionedFile(String name) throws Exception {
    Node file = folder.addNode(name, "nt:file");
    Node resource = file.addNode("jcr:content", "nt:resource");
    resource.setProperty("jcr:mimeType", "text/plain");
    resource.setProperty("jcr:lastModified", Calendar.getInstance());
    resource.setProperty("jcr:data", new ByteArrayInputStream(name.getBytes(StandardCharsets.UTF_8)));
    file.addMixin("mix:versionable");
    session.save();
    return file;
  }

  private Node reload(String uuid) throws Exception {
    applySystemSession();
    session.refresh(false);
    return session.getNodeByUUID(uuid);
  }

  private Set<String> entriesOf(Node node) throws Exception {
    return ((ExtendedNode) node).getACL()
                                .getPermissionEntries()
                                .stream()
                                .map(AccessControlEntry::getAsString)
                                .collect(Collectors.toSet());
  }
}
