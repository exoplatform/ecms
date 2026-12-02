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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.slf4j.LoggerFactory;

import org.exoplatform.services.cms.BasePath;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.wcm.BaseWCMTestCase;
import org.exoplatform.social.core.space.model.Space;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.meeds.social.space.security.SpaceSecurityAudit;

/**
 * Pins the arrival on the test repository: the Listing's statement run by the
 * JCR engine, the nodes created by their users, a node moved into a space's
 * drive, then handed the space's access; and each case the walk meets when a
 * node changed between the selection and its turn.
 */
public class DocumentArrivalRepositoryTest extends BaseWCMTestCase {

  private static final String         DRIVE       = "/Groups/spaces/arrivalsales";

  private static final String         DESTINATION = DRIVE + "/Documents/dest";

  private static final String         SOURCE      = "/ArrivalSource";

  private static final List<String>   ALL         = Arrays.asList(PermissionType.ALL);

  private DocumentSpaceGuard          guard;

  private DocumentSpaceGuard          reader;

  private ArrivalFailureRecorder      recorder;

  private Space                       space;

  private Logger                      auditLogger;

  private Level                       auditLevel;

  private ListAppender<ILoggingEvent> audit;

  @Override
  public void setUp() throws Exception {
    super.setUp();
    applySystemSession();
    NodeHierarchyCreator nodeHierarchyCreator = container.getComponentInstanceOfType(NodeHierarchyCreator.class);
    assertEquals("/Groups", nodeHierarchyCreator.getJcrPath(BasePath.CMS_GROUPS_PATH));
    guard = spy(new DocumentSpaceGuard(null,
                                       null,
                                       nodeHierarchyCreator,
                                       null,
                                       container.getComponentInstanceOfType(TrashService.class),
                                       repositoryService));
    reader = new DocumentSpaceGuard(null, null, nodeHierarchyCreator, null, null, repositoryService);
    recorder = mock(ArrivalFailureRecorder.class);
    space = mock(Space.class);
    when(space.getSpaceId()).thenReturn(3L);
    when(space.getGroupId()).thenReturn("/spaces/arrivalsales");
    remove(SOURCE);
    remove(DRIVE);
    folder(DESTINATION,
           list("manager:/spaces/arrivalsales", ALL, "*:/spaces/arrivalsales", List.of("read"), "*:/platform/administrators", ALL));
    folder(SOURCE, list("john", ALL, "marry", ALL, "*:/platform/administrators", ALL));
    auditLogger = (Logger) LoggerFactory.getLogger(SpaceSecurityAudit.LOGGER_NAME);
    auditLevel = auditLogger.getLevel();
    auditLogger.setLevel(Level.INFO);
    audit = new ListAppender<>();
    audit.start();
    auditLogger.addAppender(audit);
  }

  @Override
  public void tearDown() throws Exception {
    auditLogger.detachAppender(audit);
    auditLogger.setLevel(auditLevel);
    applySystemSession();
    remove(SOURCE);
    remove(DRIVE);
    session.logout();
    super.tearDown();
  }

  public void testAPersonalDocumentSharedOnceLosesItsCreatorEntryAndTakesTheFolderEntries() throws Exception {
    String id = created("john", SOURCE + "/doc", list("john", ALL, "james", List.of("read")));
    moveIntoDestination("doc");

    ArrivalOutcome outcome = newArrival().arrive(COLLABORATION_WS, id, space);

    assertEquals(list("james",
                      List.of("read"),
                      "manager:/spaces/arrivalsales",
                      ALL,
                      "*:/spaces/arrivalsales",
                      List.of("read"),
                      "*:/platform/administrators",
                      ALL),
                 accessList(DESTINATION + "/doc"));
    assertEquals(1, outcome.getRemovals());
    assertTrue(outcome.isComplete());
    assertEquals(List.of("event=CREATOR_ACCESS_REMOVED space=3 document=" + id + " user=john source=arrival"), auditLines());
  }

  public void testANodeWhoseOnlyIdentityIsItsCreatorTakesTheFolderEntries() throws Exception {
    String id = created("john", SOURCE + "/doc", list("john", ALL));
    moveIntoDestination("doc");

    ArrivalOutcome outcome = newArrival().arrive(COLLABORATION_WS, id, space);

    assertEquals(accessList(DESTINATION), accessList(DESTINATION + "/doc"));
    assertTrue(outcome.isComplete());
  }

  /**
   * Mutant: the nodes below the arriving one taking the moved folder's
   * entries, not the destination folder's, widens the folder's shares to them.
   */
  public void testEachNodeBelowAMovedFolderTakesTheDestinationEntries() throws Exception {
    String folderId = created("john", SOURCE + "/folder", list("john", ALL, "james", List.of("read")));
    String fileId = created("john", SOURCE + "/folder/f1", list("john", ALL, "marry", List.of("read")));
    created("john", SOURCE + "/folder/f2", null);
    moveIntoDestination("folder");
    List<String> selected = new ArrayList<>();

    ArrivalOutcome outcome = arrivalRecordingTheSelection(selected).arrive(COLLABORATION_WS, folderId, space);

    assertEquals(List.of(fileId), selected);
    Map<String, List<String>> destination = accessList(DESTINATION);
    assertEquals(merged(list("james", List.of("read")), destination), accessList(DESTINATION + "/folder"));
    assertEquals(merged(list("marry", List.of("read")), destination), accessList(DESTINATION + "/folder/f1"));
    assertNull(accessList(DESTINATION + "/folder/f2"));
    assertEquals(2, outcome.getRemovals());
    assertEquals(2, auditLines().size());
    assertTrue(auditLines().get(1), auditLines().stream().anyMatch(line -> line.contains("document=" + fileId)));
  }

  /**
   * A folder someone else created names the creator of a file inside it: the
   * file keeps what the folder grants them by name. Mutant: no exception, the
   * file loses the creator's entry.
   */
  public void testTheParentsOwnEntryForTheCreatorIsKept() throws Exception {
    String folderId = created("marry", SOURCE + "/request", list("marry", ALL, "john", ALL));
    created("john", SOURCE + "/request/attachment", list("john", ALL));
    moveIntoDestination("request");

    newArrival().arrive(COLLABORATION_WS, folderId, space);

    Map<String, List<String>> destination = accessList(DESTINATION);
    assertEquals(merged(list("john", ALL), destination), accessList(DESTINATION + "/request/attachment"));
    assertEquals(merged(list("john", ALL), destination), accessList(DESTINATION + "/request"));
  }

  /**
   * Three levels: john's folder G naming john, marry's folder P under it with
   * no list of its own, john's file f under P naming john: f loses john's
   * entry, P giving nothing back.
   */
  public void testAFileBelowAFolderWithNoListOfItsOwnLosesItsCreatorEntry() throws Exception {
    String folderId = created("john", SOURCE + "/G", list("john", ALL, "marry", ALL, "james", List.of("read")));
    created("marry", SOURCE + "/G/P", null);
    String fileId = created("john", SOURCE + "/G/P/f", list("john", ALL));
    moveIntoDestination("G");
    List<String> selected = new ArrayList<>();

    ArrivalOutcome outcome = arrivalRecordingTheSelection(selected).arrive(COLLABORATION_WS, folderId, space);

    assertEquals(List.of(fileId), selected);
    assertEquals(accessList(DESTINATION), accessList(DESTINATION + "/G/P/f"));
    assertFalse(accessList(DESTINATION + "/G").containsKey("john"));
    assertEquals(2, outcome.getRemovals());
  }

  public void testTheStatementSelectsBelowAPathHoldingAQuote() throws Exception {
    String folderId = created("john", SOURCE + "/it's", list("john", ALL));
    String childId = created("john", SOURCE + "/it's/child", list("john", ALL));
    moveIntoDestination("it's");
    List<String> selected = new ArrayList<>();

    ArrivalOutcome outcome = arrivalRecordingTheSelection(selected).arrive(COLLABORATION_WS, folderId, space);

    assertEquals(List.of(childId), selected);
    assertEquals(accessList(DESTINATION), accessList(DESTINATION + "/it's/child"));
    assertEquals(2, outcome.getRemovals());
  }

  /**
   * The arriving folder is named "%": the statement reads that segment as a
   * descendant wildcard and also selects a node of a sibling folder, which the
   * walk skips. Mutant: no path check at the node's turn, the sibling's node
   * loses its creator's entry.
   */
  public void testANodeTheStatementSelectsOutsideTheArrivingPathIsSkipped() throws Exception {
    folder(DESTINATION + "/xay", list("john", ALL, "*:/platform/administrators", ALL));
    String siblingId = createdAt("john", DESTINATION + "/xay/child", list("john", ALL));
    String folderId = created("john", SOURCE + "/%", list("john", ALL));
    moveIntoDestination("%");
    List<String> selected = new ArrayList<>();
    DocumentArrival arrival = new DocumentArrival(guard, recorder, repositoryService) {
      @Override
      List<String> select(ExtendedSession session, String arrivingPath) throws RepositoryException {
        List<String> selection = super.select(session, arrivingPath);
        selected.addAll(selection);
        return selection;
      }
    };

    ArrivalOutcome outcome = arrival.arrive(COLLABORATION_WS, folderId, space);

    assertTrue(selected.toString(), selected.contains(siblingId));
    assertEquals(list("john", ALL), accessList(DESTINATION + "/xay/child"));
    assertFalse(auditLines().stream().anyMatch(line -> line.contains(siblingId)));
    assertEquals(1, outcome.getRemovals());
  }

  /**
   * Between the selection and their turn: a moved, a stripped, a corrected and
   * a deleted node. Each is skipped, or only takes the folder's entries, and
   * none is a failure.
   */
  public void testANodeChangedBetweenTheSelectionAndItsTurn() throws Exception {
    String folderId = created("john", SOURCE + "/folder", list("john", ALL));
    for (String name : List.of("moved", "stripped", "corrected", "deleted")) {
      created("john", SOURCE + "/folder/" + name, list("john", ALL, "james", List.of("read")));
    }
    moveIntoDestination("folder");
    DocumentArrival arrival = arrivalChangingNodesAfterTheSelection(system -> {
      try {
        system.getWorkspace().move(DESTINATION + "/folder/moved", DESTINATION + "/moved");
        Node stripped = (Node) system.getItem(DESTINATION + "/folder/stripped");
        stripped.removeMixin("exo:privilegeable");
        ((ExtendedNode) system.getItem(DESTINATION + "/folder/corrected")).removePermission("john");
        ((Node) system.getItem(DESTINATION + "/folder/deleted")).remove();
        system.save();
      } catch (RepositoryException e) {
        throw new IllegalStateException(e);
      }
    });

    ArrivalOutcome outcome = arrival.arrive(COLLABORATION_WS, folderId, space);

    assertEquals(list("john", ALL, "james", List.of("read")), accessList(DESTINATION + "/moved"));
    assertNull(accessList(DESTINATION + "/folder/stripped"));
    assertEquals(merged(list("james", List.of("read")), accessList(DESTINATION)), accessList(DESTINATION + "/folder/corrected"));
    assertTrue(outcome.isComplete());
    assertEquals(1, outcome.getRemovals());
  }

  /**
   * A node whose read fails at its turn is left as it is and recorded with no
   * list; the walk goes on. Mutant: a failed read counted as a node gone, no
   * record.
   */
  public void testANodeWhoseReadFailsIsLeftAndRecorded() throws Exception {
    String folderId = created("john", SOURCE + "/folder", list("john", ALL));
    String failingId = created("john", SOURCE + "/folder/failing", list("john", ALL, "james", List.of("read")));
    created("john", SOURCE + "/folder/other", list("john", ALL));
    moveIntoDestination("folder");
    String destinationId = ((ExtendedNode) session.getItem(DESTINATION)).getIdentifier();
    doThrow(new RepositoryException("read failure")).when(guard)
                                                    .getAccessList(argThat(node -> pathOf(node).endsWith("/folder/failing")));

    ArrivalOutcome outcome = newArrival().arrive(COLLABORATION_WS, folderId, space);

    assertEquals(List.of(failingId), outcome.getFailedNodeIds());
    assertEquals(2, outcome.getRemovals());
    assertEquals(list("john", ALL, "james", List.of("read")), accessList(DESTINATION + "/folder/failing"));
    assertEquals(accessList(DESTINATION), accessList(DESTINATION + "/folder/other"));
    verify(recorder).record(ArrivalFailureRecord.arrival(failingId, COLLABORATION_WS, DRIVE, destinationId, null));
  }

  /**
   * A node whose write fails keeps its list, recorded as the arrival left it;
   * the walk goes on and the other removals stay.
   */
  public void testANodeWhoseWriteFailsIsLeftAndRecordedWithItsList() throws Exception {
    String folderId = created("john", SOURCE + "/folder", list("john", ALL));
    String failingId = created("john", SOURCE + "/folder/failing", list("john", ALL, "james", List.of("read")));
    moveIntoDestination("folder");
    String destinationId = ((ExtendedNode) session.getItem(DESTINATION)).getIdentifier();
    DocumentArrival arrival = new DocumentArrival(guard, recorder, repositoryService) {
      @Override
      void writeAccessList(ExtendedNode node, Map<String, List<String>> list) throws RepositoryException {
        if (node.getIdentifier().equals(failingId)) {
          throw new RepositoryException("write failure");
        }
        super.writeAccessList(node, list);
      }
    };

    ArrivalOutcome outcome = arrival.arrive(COLLABORATION_WS, folderId, space);

    assertEquals(List.of(failingId), outcome.getFailedNodeIds());
    assertEquals(1, outcome.getRemovals());
    assertEquals(list("john", ALL, "james", List.of("read")), accessList(DESTINATION + "/folder/failing"));
    verify(recorder).record(ArrivalFailureRecord.arrival(failingId,
                                                         COLLABORATION_WS,
                                                         DRIVE,
                                                         destinationId,
                                                         list("john", ALL, "james", List.of("read"))));
    assertEquals(1, auditLines().size());
  }

  /**
   * The statement failing, the arriving folder's subtree is walked instead
   * and each node below it handled. Mutant: no walk, the nodes below are
   * neither handled nor recorded.
   */
  public void testASelectionThatFailsWalksTheSubtree() throws Exception {
    String folderId = created("john", SOURCE + "/folder", list("john", ALL));
    created("john", SOURCE + "/folder/sub", null);
    created("john", SOURCE + "/folder/sub/child", list("john", ALL, "james", List.of("read")));
    moveIntoDestination("folder");
    DocumentArrival arrival = new DocumentArrival(guard, recorder, repositoryService) {
      @Override
      List<String> select(ExtendedSession session, String arrivingPath) throws RepositoryException {
        throw new RepositoryException("selection");
      }
    };

    ArrivalOutcome outcome = arrival.arrive(COLLABORATION_WS, folderId, space);

    assertTrue(outcome.isComplete());
    assertEquals(2, outcome.getRemovals());
    assertEquals(merged(list("james", List.of("read")), accessList(DESTINATION)), accessList(DESTINATION + "/folder/sub/child"));
  }

  /**
   * The statement and the walk both failing, the arriving node is recorded
   * with its destination folder, and the outcome is a failure. Mutant: the
   * record without the folder, which the retry merges from.
   */
  public void testASelectionAndAWalkThatFailRecordTheArrivingNodeWithItsFolder() throws Exception {
    String folderId = created("john", SOURCE + "/folder", list("john", ALL));
    moveIntoDestination("folder");
    String destinationId = ((ExtendedNode) session.getItem(DESTINATION)).getIdentifier();
    DocumentArrival arrival = new DocumentArrival(guard, recorder, repositoryService) {
      @Override
      List<String> select(ExtendedSession session, String arrivingPath) throws RepositoryException {
        throw new RepositoryException("selection");
      }

      @Override
      List<String> walk(Node node) throws RepositoryException {
        throw new RepositoryException("walk");
      }
    };

    ArrivalOutcome outcome = arrival.arrive(COLLABORATION_WS, folderId, space);

    assertEquals(List.of(folderId), outcome.getFailedNodeIds());
    assertEquals(list("john", ALL), accessList(DESTINATION + "/folder"));
    verify(recorder).record(ArrivalFailureRecord.arrival(folderId, COLLABORATION_WS, DRIVE, destinationId, null));
  }

  public void testANodeGoneBeforeItsArrivalIsNoFailure() throws Exception {
    String id = created("john", SOURCE + "/doc", list("john", ALL));
    ((Node) session.getItem(SOURCE + "/doc")).remove();
    session.save();

    ArrivalOutcome outcome = newArrival().arrive(COLLABORATION_WS, id, space);

    assertTrue(outcome.isComplete());
    assertEquals(0, outcome.getRemovals());
    verify(recorder, never()).record(any());
  }

  private DocumentArrival newArrival() {
    return new DocumentArrival(guard, recorder, repositoryService);
  }

  /**
   * An arrival recording what the statement itself selected: the walk that
   * stands in for a failing statement would pass a pin on the result alone.
   */
  private DocumentArrival arrivalRecordingTheSelection(List<String> selected) {
    return new DocumentArrival(guard, recorder, repositoryService) {
      @Override
      List<String> select(ExtendedSession session, String arrivingPath) throws RepositoryException {
        List<String> selection = super.select(session, arrivingPath);
        selected.addAll(selection);
        return selection;
      }
    };
  }

  private DocumentArrival arrivalChangingNodesAfterTheSelection(Consumer<Session> change) {
    return new DocumentArrival(guard, recorder, repositoryService) {
      @Override
      List<String> select(ExtendedSession session, String arrivingPath) throws RepositoryException {
        List<String> selection = super.select(session, arrivingPath);
        SessionProvider provider = SessionProvider.createSystemProvider();
        try {
          change.accept(provider.getSession(COLLABORATION_WS, repository));
        } finally {
          provider.close();
        }
        return selection;
      }
    };
  }

  /**
   * Creates a node as a user, so that the user owns it, with a list of its own
   * when one is given; the session is the system's again afterwards.
   */
  private String created(String user, String path, Map<String, List<String>> list) throws Exception {
    return createdAt(user, path, list);
  }

  private String createdAt(String user, String path, Map<String, List<String>> list) throws Exception {
    applyUserSession(user, "gtn", COLLABORATION_WS);
    try {
      int index = path.lastIndexOf('/');
      Node node = ((Node) session.getItem(path.substring(0, index))).addNode(path.substring(index + 1), "nt:unstructured");
      if (list != null) {
        node.addMixin("exo:privilegeable");
        ((ExtendedNode) node).setPermissions(permissions(list));
      }
      session.save();
      assertEquals(user, ((ExtendedNode) node).getACL().getOwner());
      return ((ExtendedNode) node).getIdentifier();
    } finally {
      applySystemSession();
    }
  }

  private void moveIntoDestination(String name) throws Exception {
    session.getWorkspace().move(SOURCE + "/" + name, DESTINATION + "/" + name);
  }

  private void folder(String path, Map<String, List<String>> list) throws Exception {
    Node node = session.getRootNode();
    for (String name : path.substring(1).split("/")) {
      node = node.hasNode(name) ? node.getNode(name) : node.addNode(name, "nt:unstructured");
    }
    if (list != null) {
      node.addMixin("exo:privilegeable");
      ((ExtendedNode) node).setPermissions(permissions(list));
    }
    session.save();
  }

  private void remove(String path) throws Exception {
    if (session.itemExists(path)) {
      session.getItem(path).remove();
      session.save();
    }
  }

  private Map<String, List<String>> accessList(String path) throws Exception {
    session.refresh(false);
    return reader.getAccessList((Node) session.getItem(path));
  }

  private List<String> auditLines() {
    return audit.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
  }

  private static String pathOf(Node node) {
    try {
      return node.getPath();
    } catch (RepositoryException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Map<String, String[]> permissions(Map<String, List<String>> list) {
    Map<String, String[]> permissions = new LinkedHashMap<>();
    list.forEach((identity, granted) -> permissions.put(identity, granted.toArray(new String[0])));
    return permissions;
  }

  private static Map<String, List<String>> merged(Map<String, List<String>> kept, Map<String, List<String>> folder) {
    return DocumentArrival.arrivingList(kept, "nobody", null, null, folder);
  }

  private static Map<String, List<String>> list(Object... identitiesAndPermissions) {
    Map<String, List<String>> list = new LinkedHashMap<>();
    for (int i = 0; i < identitiesAndPermissions.length; i += 2) {
      @SuppressWarnings("unchecked")
      List<String> permissions = (List<String>) identitiesAndPermissions[i + 1];
      list.put((String) identitiesAndPermissions[i], permissions);
    }
    return list;
  }

}
