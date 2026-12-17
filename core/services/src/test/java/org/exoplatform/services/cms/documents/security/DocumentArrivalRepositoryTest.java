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

import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.slf4j.LoggerFactory;

import org.exoplatform.services.cms.BasePath;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.BaseWCMTestCase;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;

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

  private static final String         OTHER_DRIVE = "/Groups/spaces/arrivalother";

  private static final String         TRASH       = "/Trash";

  /** An origin whose read was checked elsewhere: the step merges, whoever brought the node */
  private static final ArrivalOrigin  MERGING     = ArrivalOrigin.linked(null, "collaboration", null);

  private static final String         QUARANTINE  = "/Quarantine";

  private static final List<String>   ALL         = Arrays.asList(PermissionType.ALL);

  private DocumentSpaceGuard          guard;

  private DocumentSpaceGuard          reader;

  private ArrivalFailureRecorder      recorder;

  private SpaceService                spaceService;

  private Authenticator               authenticator;

  private TrashService                trashService;

  private Space                       space;

  private String                      personal;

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
    spaceService = mock(SpaceService.class);
    authenticator = mock(Authenticator.class);
    trashService = container.getComponentInstanceOfType(TrashService.class);
    space = mock(Space.class);
    when(space.getSpaceId()).thenReturn(3L);
    when(space.getId()).thenReturn("3");
    when(space.getGroupId()).thenReturn("/spaces/arrivalsales");
    remove(SOURCE);
    remove(DRIVE);
    remove(OTHER_DRIVE);
    remove(TRASH);
    remove(QUARANTINE);
    folder(TRASH, null);
    folder(DESTINATION,
           list("manager:/spaces/arrivalsales", ALL, "*:/spaces/arrivalsales", List.of("read"), "*:/platform/administrators", ALL));
    folder(SOURCE, list("john", ALL, "marry", ALL, "*:/platform/administrators", ALL));
    personal = newArrival().getAccessManager(COLLABORATION_WS).getPersonalFolderPath("john") + "/ArrivalPersonal";
    remove(personal);
    folder(personal, list("john", ALL, "*:/platform/administrators", ALL));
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
    remove(OTHER_DRIVE);
    remove(TRASH);
    remove(QUARANTINE);
    remove(personal);
    session.logout();
    super.tearDown();
  }

  public void testAPersonalDocumentSharedOnceLosesItsCreatorEntryAndTakesTheFolderEntries() throws Exception {
    String id = created("john", SOURCE + "/doc", list("john", ALL, "james", List.of("read")));
    moveIntoDestination("doc");

    ArrivalOutcome outcome = newArrival().arrive(COLLABORATION_WS, id, space, bySystem("doc"));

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

    ArrivalOutcome outcome = newArrival().arrive(COLLABORATION_WS, id, space, bySystem("doc"));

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

    ArrivalOutcome outcome = arrivalRecordingTheSelection(selected).arrive(COLLABORATION_WS, folderId, space, bySystem("folder"));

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

    newArrival().arrive(COLLABORATION_WS, folderId, space, bySystem("request"));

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

    ArrivalOutcome outcome = arrivalRecordingTheSelection(selected).arrive(COLLABORATION_WS, folderId, space, bySystem("G"));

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

    ArrivalOutcome outcome = arrivalRecordingTheSelection(selected).arrive(COLLABORATION_WS, folderId, space, bySystem("it's"));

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
    DocumentArrival arrival = new DocumentArrival(guard, recorder, repositoryService, spaceService, authenticator) {
      @Override
      List<String> select(ExtendedSession session, String arrivingPath) throws RepositoryException {
        List<String> selection = super.select(session, arrivingPath);
        selected.addAll(selection);
        return selection;
      }
    };

    ArrivalOutcome outcome = arrival.arrive(COLLABORATION_WS, folderId, space, bySystem("%"));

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

    ArrivalOutcome outcome = arrival.arrive(COLLABORATION_WS, folderId, space, bySystem("folder"));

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

    ArrivalOutcome outcome = newArrival().arrive(COLLABORATION_WS, folderId, space, bySystem("folder"));

    assertEquals(List.of(failingId), outcome.getFailedNodeIds());
    assertEquals(2, outcome.getRemovals());
    assertEquals(list("john", ALL, "james", List.of("read")), accessList(DESTINATION + "/folder/failing"));
    assertEquals(accessList(DESTINATION), accessList(DESTINATION + "/folder/other"));
    verify(recorder).record(ArrivalFailureRecord.arrival(failingId, COLLABORATION_WS, DRIVE, destinationId, null, bySystem("folder/failing")));
  }

  /**
   * A node below the arriving one that the repository fails to find by its id
   * at its turn, by an error other than its absence, is left as it is and
   * recorded with the arrival's user and no path: its own source path was
   * never read, so the retry counts that user's ownership for nothing, never
   * at the arriving node's source path, where this node did not come from.
   * Mutant: the record keeps the arrival's path.
   */
  public void testANodeWhosePathIsNotReadIsRecordedWithNoPath() throws Exception {
    String folderId = created("john", SOURCE + "/folder", list("john", ALL));
    String failingId = created("john", SOURCE + "/folder/failing", list("john", ALL, "james", List.of("read")));
    moveIntoDestination("folder");
    String destinationId = ((ExtendedNode) session.getItem(DESTINATION)).getIdentifier();
    DocumentArrival arrival = new DocumentArrival(guard, recorder, failingToFind(failingId, 1), spaceService, authenticator);

    ArrivalOutcome outcome = arrival.arrive(COLLABORATION_WS, folderId, space, bySystem("folder"));

    assertEquals(List.of(failingId), outcome.getFailedNodeIds());
    assertEquals(list("john", ALL, "james", List.of("read")), accessList(DESTINATION + "/folder/failing"));
    verify(recorder).record(ArrivalFailureRecord.arrival(failingId,
                                                         COLLABORATION_WS,
                                                         DRIVE,
                                                         destinationId,
                                                         null,
                                                         bySystem("folder").at(null)));
  }

  /**
   * The arriving node, read by the arrival through its first system session,
   * whose read then fails at its own turn, is left as it is and recorded with
   * the arrival's origin, its path included: that path is the node's own,
   * known without reading it, so the retry counts its user's ownership there.
   * Mutant: the arriving node recorded with no path, as a node below it.
   */
  public void testTheArrivingNodeWhoseReadFailsAtItsTurnIsRecordedWithItsPath() throws Exception {
    String folderId = created("john", SOURCE + "/folder", list("john", ALL, "james", List.of("read")));
    moveIntoDestination("folder");
    String destinationId = ((ExtendedNode) session.getItem(DESTINATION)).getIdentifier();
    DocumentArrival arrival = new DocumentArrival(guard, recorder, failingToFind(folderId, 2), spaceService, authenticator);

    ArrivalOutcome outcome = arrival.arrive(COLLABORATION_WS, folderId, space, bySystem("folder"));

    assertEquals(List.of(folderId), outcome.getFailedNodeIds());
    assertEquals(list("john", ALL, "james", List.of("read")), accessList(DESTINATION + "/folder"));
    verify(recorder).record(ArrivalFailureRecord.arrival(folderId, COLLABORATION_WS, DRIVE, destinationId, null, bySystem("folder")));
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
    DocumentArrival arrival = new DocumentArrival(guard, recorder, repositoryService, spaceService, authenticator) {
      @Override
      void writeAccessList(ExtendedNode node, Map<String, List<String>> list) throws RepositoryException {
        if (node.getIdentifier().equals(failingId)) {
          throw new RepositoryException("write failure");
        }
        super.writeAccessList(node, list);
      }
    };

    ArrivalOutcome outcome = arrival.arrive(COLLABORATION_WS, folderId, space, bySystem("folder"));

    assertEquals(List.of(failingId), outcome.getFailedNodeIds());
    assertEquals(1, outcome.getRemovals());
    assertEquals(list("john", ALL, "james", List.of("read")), accessList(DESTINATION + "/folder/failing"));
    verify(recorder).record(ArrivalFailureRecord.arrival(failingId,
                                                         COLLABORATION_WS,
                                                         DRIVE,
                                                         destinationId,
                                                         list("john", ALL, "james", List.of("read")),
                                                         bySystem("folder/failing")));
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
    DocumentArrival arrival = new DocumentArrival(guard, recorder, repositoryService, spaceService, authenticator) {
      @Override
      List<String> select(ExtendedSession session, String arrivingPath) throws RepositoryException {
        throw new RepositoryException("selection");
      }
    };

    ArrivalOutcome outcome = arrival.arrive(COLLABORATION_WS, folderId, space, bySystem("folder"));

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
    DocumentArrival arrival = new DocumentArrival(guard, recorder, repositoryService, spaceService, authenticator) {
      @Override
      List<String> select(ExtendedSession session, String arrivingPath) throws RepositoryException {
        throw new RepositoryException("selection");
      }

      @Override
      List<String> walk(Node node) throws RepositoryException {
        throw new RepositoryException("walk");
      }
    };

    ArrivalOutcome outcome = arrival.arrive(COLLABORATION_WS, folderId, space, bySystem("folder"));

    assertEquals(List.of(folderId), outcome.getFailedNodeIds());
    assertEquals(list("john", ALL), accessList(DESTINATION + "/folder"));
    verify(recorder).record(ArrivalFailureRecord.arrival(folderId, COLLABORATION_WS, DRIVE, destinationId, null, bySystem("folder")));
  }

  /**
   * A node its mover could not read where it came from keeps its own list,
   * without its owner's entries; the folder they could read takes the
   * destination's entries. Mutants: the reader check removed, every node
   * merged; inverted.
   */
  public void testANodeItsMoverCouldNotReadKeepsItsListWithoutItsOwner() throws Exception {
    String folderId = created("john", SOURCE + "/folder", list("john", ALL, "marry", List.of("read")));
    created("john", SOURCE + "/folder/f1", list("john", ALL, "james", List.of("read")));
    moveIntoDestination("folder");

    ArrivalOutcome outcome = newArrival().arrive(COLLABORATION_WS, folderId, space, by("marry", SOURCE + "/folder"));

    assertTrue(outcome.isComplete());
    assertEquals(2, outcome.getRemovals());
    assertEquals(merged(list("marry", List.of("read")), accessList(DESTINATION)), accessList(DESTINATION + "/folder"));
    assertEquals(list("james", List.of("read")), accessList(DESTINATION + "/folder/f1"));
  }

  /**
   * A node its mover could not read whose only entry is its owner's keeps the
   * administrators' entry alone, the repository refusing an empty list.
   * Mutant: the empty list written, its save refused, the node recorded.
   */
  public void testANodeItsMoverCouldNotReadLeftWithNoEntryKeepsTheAdministratorsAlone() throws Exception {
    String folderId = created("john", SOURCE + "/folder", list("john", ALL, "marry", List.of("read")));
    created("john", SOURCE + "/folder/f1", list("john", ALL));
    moveIntoDestination("folder");

    ArrivalOutcome outcome = newArrival().arrive(COLLABORATION_WS, folderId, space, by("marry", SOURCE + "/folder"));

    assertTrue(outcome.isComplete());
    assertEquals(list(DocumentArrival.ADMINISTRATORS, ALL), accessList(DESTINATION + "/folder/f1"));
    verify(recorder, never()).record(any());
  }

  /**
   * An owneable node in its owner's own personal folder, whose list does not
   * name them, is one they read there: moved by them, it takes the folder's
   * entries. Mutants: ownership never counted; counted at the destination,
   * where it gives nothing.
   */
  public void testAnOwneableNodeItsMoverOwnsInTheirPersonalFolderTakesTheFolderEntries() throws Exception {
    String id = createdOwneable("john", personal + "/doc", list("marry", List.of("read")));
    session.getWorkspace().move(personal + "/doc", DESTINATION + "/doc");

    newArrival().arrive(COLLABORATION_WS, id, space, by("john", personal + "/doc"));

    assertEquals(merged(list("marry", List.of("read")), accessList(DESTINATION)), accessList(DESTINATION + "/doc"));
  }

  /**
   * A node where it stands, read without the platform administrators' entry:
   * a platform administrator holding every membership type of the group reads
   * nothing through that entry alone, a user named on the list reads it, an
   * entry naming one membership type of the group is a share and counts for
   * its holders only, and a user no one identified reads nothing. Mutants: the
   * entry kept, the typed entry left out too, or a missing identity read as
   * one who reads everything.
   */
  public void testANodeWhereItStandsIsReadWithoutTheAdministratorsEntry() throws Exception {
    DocumentArrival arrival = newArrival();
    Identity administrator = identity("root", "manager:/platform/administrators", "member:/platform/administrators");
    created("marry", SOURCE + "/standing", list("marry", ALL, "*:/platform/administrators", ALL));
    Node standing = (Node) session.getItem(SOURCE + "/standing");

    assertFalse(arrival.readsWithoutAdministrators(standing, administrator));
    assertTrue(arrival.readsWithoutAdministrators(standing, identity("marry")));
    assertFalse(arrival.readsWithoutAdministrators(standing, null));

    created("marry",
            SOURCE + "/shared",
            list("marry", ALL, "manager:/platform/administrators", List.of("read"), "*:/platform/administrators", ALL));
    Node shared = (Node) session.getItem(SOURCE + "/shared");

    assertTrue(arrival.readsWithoutAdministrators(shared, administrator));
    assertFalse(arrival.readsWithoutAdministrators(shared, identity("james", "member:/platform/administrators")));
  }

  /**
   * The owner counts where a session of theirs counts them: at the node's own
   * path, in their own personal folder only. Mutant: no path given to the
   * access manager, the owner of a document in their personal folder reads
   * nothing of it.
   */
  public void testANodeWhereItStandsIsReadByItsOwnerInTheirPersonalFolderOnly() throws Exception {
    DocumentArrival arrival = newArrival();
    createdOwneable("john", personal + "/mine", list("marry", List.of("read"), "*:/platform/administrators", ALL));

    assertTrue(arrival.readsWithoutAdministrators((Node) session.getItem(personal + "/mine"), identity("john")));

    session.getWorkspace().move(personal + "/mine", SOURCE + "/mine");

    assertFalse(arrival.readsWithoutAdministrators((Node) session.getItem(SOURCE + "/mine"), identity("john")));
  }

  /**
   * The same owneable node coming from outside its owner's personal folder is
   * one they do not read: it keeps its list.
   */
  public void testAnOwneableNodeItsMoverOwnsOutsideTheirPersonalFolderKeepsItsList() throws Exception {
    String id = createdOwneable("john", personal + "/doc", list("marry", List.of("read")));
    session.getWorkspace().move(personal + "/doc", SOURCE + "/doc");
    moveIntoDestination("doc");

    newArrival().arrive(COLLABORATION_WS, id, space, by("john", SOURCE + "/doc"));

    assertEquals(list("marry", List.of("read")), accessList(DESTINATION + "/doc"));
  }

  /**
   * A node that is not owneable is checked without ownership: copied into a
   * folder its copier owns, it takes that folder's owner, so the copier would
   * read it as its owner though they did not own it at its source. Mutant:
   * ownership counted for every node.
   */
  public void testACopyOfANodeNotOwneableIsCheckedWithoutOwnership() throws Exception {
    folder(DESTINATION, list("manager:/spaces/arrivalsales", ALL, "john", ALL, "*:/platform/administrators", ALL));
    created("john", DESTINATION + "/johns", list("john", ALL, "*:/platform/administrators", ALL));
    createdNotOwneable("john", personal + "/doc", list("marry", List.of("read")));
    session.getWorkspace().copy(personal + "/doc", DESTINATION + "/johns/doc");
    ExtendedNode copy = (ExtendedNode) session.getItem(DESTINATION + "/johns/doc");
    assertFalse(copy.isNodeType("exo:owneable"));
    assertEquals("john", copy.getACL().getOwner());

    newArrival().arrive(COLLABORATION_WS, copy.getIdentifier(), space, by("john", personal + "/doc"));

    assertEquals(list("marry", List.of("read")), accessList(DESTINATION + "/johns/doc"));
  }

  /**
   * An origin naming no path counts the user's ownership for no node, and
   * fails none. Mutant: the missing path read as the text "null", whose
   * parse fails every owneable node.
   */
  public void testAnOriginWithNoPathCountsNoOwnership() throws Exception {
    String id = createdOwneable("john", personal + "/doc", list("marry", List.of("read")));
    session.getWorkspace().move(personal + "/doc", DESTINATION + "/doc");

    ArrivalOutcome outcome = newArrival().arrive(COLLABORATION_WS, id, space, ArrivalOrigin.of(identity("john"), COLLABORATION_WS, null));

    assertTrue(outcome.isComplete());
    verify(recorder, never()).record(any());
    assertEquals(list("marry", List.of("read")), accessList(DESTINATION + "/doc"));
  }

  /**
   * No user known: every node keeps its own list, without its owner's
   * entries. Mutant: an unknown user read as one who reads everything.
   */
  public void testAnArrivalWithNoKnownUserMergesNothing() throws Exception {
    String folderId = created("john", SOURCE + "/folder", list("john", ALL, "marry", List.of("read")));
    created("john", SOURCE + "/folder/f1", list("john", ALL, "james", List.of("read")));
    moveIntoDestination("folder");

    ArrivalOutcome outcome = newArrival().arrive(COLLABORATION_WS,
                                                 folderId,
                                                 space,
                                                 ArrivalOrigin.of(null, COLLABORATION_WS, SOURCE + "/folder"));

    assertTrue(outcome.isComplete());
    assertEquals(list("marry", List.of("read")), accessList(DESTINATION + "/folder"));
    assertEquals(list("james", List.of("read")), accessList(DESTINATION + "/folder/f1"));
  }

  /**
   * The retry's arrival step names the user a failure record kept, whose
   * identity is built from their id at the node's turn. Mutant: a recorded
   * user read as no one.
   */
  public void testARecordedUserIsReadWithTheIdentityBuiltFromTheirId() throws Exception {
    String id = placed("john", "doc", list("john", ALL, "james", List.of("read")));
    when(authenticator.createIdentity("james")).thenReturn(identity("james"));

    NodeArrivalOutcome outcome = newArrival().handleNode(request(id,
                                                                 NodeArrivalStep.arrival(null,
                                                                                         ArrivalOrigin.recorded("james",
                                                                                                                COLLABORATION_WS,
                                                                                                                SOURCE + "/doc")),
                                                                 DocumentArrival.SOURCE_RETRY));

    assertEquals(NodeArrivalStatus.WRITTEN, outcome.status());
    assertEquals(merged(list("james", List.of("read")), accessList(DESTINATION)), accessList(DESTINATION + "/doc"));
  }

  /**
   * A recorded user whose identity cannot be built reads nothing; an arrival
   * step whose user could not read the node removes its owner's entries
   * alone. Mutants: the step merging whoever brought the node; a failed
   * identity read as one who reads everything.
   */
  public void testAnArrivalStepWhoseUserCouldNotReadTheNodeMergesNothing() throws Exception {
    String id = placed("john", "doc", list("john", ALL, "james", List.of("read")));
    when(authenticator.createIdentity("james")).thenThrow(new IllegalStateException("organization"));

    NodeArrivalOutcome outcome = newArrival().handleNode(request(id,
                                                                 NodeArrivalStep.arrival(null,
                                                                                         ArrivalOrigin.recorded("james",
                                                                                                                COLLABORATION_WS,
                                                                                                                SOURCE + "/doc")),
                                                                 DocumentArrival.SOURCE_RETRY));

    assertEquals(NodeArrivalStatus.WRITTEN, outcome.status());
    assertEquals(list("james", List.of("read")), accessList(DESTINATION + "/doc"));
  }

  /**
   * Every platform administrator holds the administrators' entry, which tells
   * nothing of what they could read: moving from the trash into the space a
   * folder whose children the reader rule closed, they leave those children
   * closed, one whose list is that entry alone included, and the folder they
   * read only through that entry keeps its list too; a child they read through
   * an entry naming them, or one membership type of the administrators' group
   * they hold, takes the destination's entries. Mutants: the administrators'
   * entry counted; every entry of the group left out, whatever its membership
   * type; every administrator read as reading nothing; the list read as it
   * stands when leaving that entry out empties it.
   */
  public void testAnAdministratorsMoveOutOfTheTrashLeavesANodeTheReaderRuleClosedClosed() throws Exception {
    folder(TRASH, list(DocumentArrival.ADMINISTRATORS, ALL));
    String folderId = created("john",
                              SOURCE + "/folder",
                              list("john", ALL, "marry", List.of("read"), DocumentArrival.ADMINISTRATORS, ALL));
    created("john", SOURCE + "/folder/closed", list("james", List.of("read"), DocumentArrival.ADMINISTRATORS, ALL));
    created("john", SOURCE + "/folder/alone", list(DocumentArrival.ADMINISTRATORS, ALL));
    folder(SOURCE + "/folder/members", list("james", List.of("read"), "member:/platform/administrators", List.of("read")));
    folder(SOURCE + "/folder/read", list("james", List.of("read"), "root", List.of("read")));
    session.getWorkspace().move(SOURCE + "/folder", TRASH + "/folder");
    session.getWorkspace().move(TRASH + "/folder", DESTINATION + "/folder");

    ArrivalOutcome outcome = newArrival().arrive(COLLABORATION_WS, folderId, space, administratorAt(TRASH + "/folder"));

    assertTrue(outcome.isComplete());
    assertEquals(list("marry", List.of("read"), DocumentArrival.ADMINISTRATORS, ALL), accessList(DESTINATION + "/folder"));
    assertEquals(list("james", List.of("read"), DocumentArrival.ADMINISTRATORS, ALL), accessList(DESTINATION + "/folder/closed"));
    assertEquals(list(DocumentArrival.ADMINISTRATORS, ALL), accessList(DESTINATION + "/folder/alone"));
    assertEquals(merged(list("james", List.of("read"), "member:/platform/administrators", List.of("read")), accessList(DESTINATION)),
                 accessList(DESTINATION + "/folder/members"));
    assertEquals(merged(list("james", List.of("read"), "root", List.of("read")), accessList(DESTINATION)),
                 accessList(DESTINATION + "/folder/read"));
  }

  /**
   * The restore's own entry point, an arrival step naming its administrator
   * restorer: a node whose list is the administrators' entry alone, the list
   * the reader rule leaves on a node it closed when nothing else is left,
   * stays closed. Mutant: the list read as it stands when leaving that entry
   * out empties it.
   */
  public void testAnAdministratorsRestoreStepLeavesANodeWithTheAdministratorsEntryAloneClosed() throws Exception {
    folder(TRASH, list(DocumentArrival.ADMINISTRATORS, ALL));
    String id = created("john", SOURCE + "/doc", list(DocumentArrival.ADMINISTRATORS, ALL));
    session.getWorkspace().move(SOURCE + "/doc", TRASH + "/doc");
    session.getWorkspace().move(TRASH + "/doc", DESTINATION + "/doc");

    NodeArrivalOutcome outcome = newArrival().handleNode(request(id,
                                                                 NodeArrivalStep.arrival(null, administratorAt(TRASH + "/doc")),
                                                                 DocumentArrival.SOURCE_RESTORE));

    assertEquals(NodeArrivalStatus.UNCHANGED, outcome.status());
    assertEquals(list(DocumentArrival.ADMINISTRATORS, ALL), accessList(DESTINATION + "/doc"));
  }

  public void testANodeGoneBeforeItsArrivalIsNoFailure() throws Exception {
    String id = created("john", SOURCE + "/doc", list("john", ALL));
    ((Node) session.getItem(SOURCE + "/doc")).remove();
    session.save();

    ArrivalOutcome outcome = newArrival().arrive(COLLABORATION_WS, id, space, bySystem("doc"));

    assertTrue(outcome.isComplete());
    assertEquals(0, outcome.getRemovals());
    verify(recorder, never()).record(any());
  }

  /**
   * The retry's arrival on one node, with its current parent: the creator's
   * entry goes, the parent's entries are merged, and the audit line names the
   * request's source. Mutant: the line logged with the arrival's source.
   */
  public void testHandleNodeAppliesTheArrivalWithTheNodesCurrentParent() throws Exception {
    String id = placed("john", "doc", list("john", ALL, "james", List.of("read")));

    NodeArrivalOutcome outcome = newArrival().handleNode(request(id, NodeArrivalStep.arrival(null, MERGING), DocumentArrival.SOURCE_RETRY));

    assertEquals(merged(list("james", List.of("read")), accessList(DESTINATION)), accessList(DESTINATION + "/doc"));
    assertEquals(new NodeArrivalOutcome(NodeArrivalStatus.WRITTEN, list("john", ALL, "james", List.of("read")), true), outcome);
    assertEquals(List.of("event=CREATOR_ACCESS_REMOVED space=3 document=" + id + " user=john source=retry"), auditLines());
  }

  /**
   * An arrival step naming a folder, a restore's kept ancestor, takes that
   * folder's entries, not the parent's. Mutant: the folder id ignored.
   */
  public void testAnArrivalStepTakesTheEntriesOfTheFolderItNames() throws Exception {
    folder(DRIVE + "/Documents/kept", list("*:/spaces/arrivalsales", ALL, "*:/platform/administrators", ALL));
    String keptId = ((ExtendedNode) session.getItem(DRIVE + "/Documents/kept")).getIdentifier();
    String id = placed("john", "doc", list("john", ALL));

    newArrival().handleNode(request(id, NodeArrivalStep.arrival(keptId, MERGING), DocumentArrival.SOURCE_ARRIVAL));

    assertEquals(accessList(DRIVE + "/Documents/kept"), accessList(DESTINATION + "/doc"));
  }

  /**
   * A write that takes nothing from the owner logs no removal. Mutant: the
   * line logged on every write.
   */
  public void testAnArrivalThatTakesNothingFromTheOwnerLogsNoRemoval() throws Exception {
    String id = placed("john", "doc", list("james", List.of("read"), "*:/platform/administrators", ALL));

    NodeArrivalOutcome outcome = newArrival().handleNode(request(id, NodeArrivalStep.arrival(null, MERGING), DocumentArrival.SOURCE_RETRY));

    assertEquals(NodeArrivalStatus.WRITTEN, outcome.status());
    assertFalse(outcome.ownerLostPermission());
    assertEquals(List.of(), auditLines());
  }

  /**
   * A removal merges nothing, keeps what the parent's own list grants the
   * creator, and a list it leaves empty holds the platform administrators
   * alone. Mutants: the folder's entries merged; the empty list written,
   * which the repository refuses.
   */
  public void testARemovalMergesNothingAndNeverLeavesTheListEmpty() throws Exception {
    String sharedId = placed("john", "shared", list("john", ALL, "james", List.of("read")));
    String aloneId = placed("john", "alone", list("john", ALL));
    created("marry", SOURCE + "/request", list("marry", ALL, "john", ALL));
    String attachmentId = created("john", SOURCE + "/request/attachment", list("john", ALL));
    moveIntoDestination("request");
    folder(DESTINATION + "/request", list("marry", ALL, "john", List.of("read")));

    newArrival().handleNode(request(sharedId, NodeArrivalStep.removal(), DocumentArrival.SOURCE_RESTORE));
    NodeArrivalOutcome alone = newArrival().handleNode(request(aloneId, NodeArrivalStep.removal(), DocumentArrival.SOURCE_RESTORE));
    newArrival().handleNode(request(attachmentId, NodeArrivalStep.removal(), DocumentArrival.SOURCE_RESTORE));

    assertEquals(list("james", List.of("read")), accessList(DESTINATION + "/shared"));
    assertEquals(NodeArrivalStatus.WRITTEN, alone.status());
    assertEquals(list(DocumentArrival.ADMINISTRATORS, ALL), accessList(DESTINATION + "/alone"));
    assertEquals(list("john", List.of("read")), accessList(DESTINATION + "/request/attachment"));
  }

  /**
   * 480367: a creator still a member whom no other entry of the list matches
   * keeps their entry, a group they do not belong to matching nothing, and
   * nothing is written or logged. Mutants: the membership not read; any group
   * entry taken for a match.
   */
  public void testAMemberWhomNoOtherEntryMatchesKeepsTheirEntry() throws Exception {
    Map<String, List<String>> held = list("john", ALL, "james", List.of("read"), "*:/spaces/other", List.of("read"));
    String id = placed("john", "doc", held);
    when(spaceService.isMember("3", "john")).thenReturn(true);
    when(authenticator.createIdentity("john")).thenReturn(identity("john", "member:/platform/users", "member:/spaces/arrivalsales"));

    NodeArrivalOutcome outcome = newArrival().handleNode(request(id, NodeArrivalStep.memberKeep(), DocumentArrival.SOURCE_UPGRADE));

    assertEquals(NodeArrivalStatus.UNCHANGED, outcome.status());
    assertEquals(held, accessList(DESTINATION + "/doc"));
    assertEquals(List.of(), auditLines());
  }

  /**
   * Another entry matching the member, through a membership they hold, the
   * group's any type included, or any, leaves them access: their entry goes.
   * Mutants: membership entries not matched; any not matched.
   */
  public void testAMemberAnotherEntryMatchesLosesTheirEntry() throws Exception {
    String byGroupId = placed("john", "group", list("john", ALL, "*:/spaces/arrivalsales", List.of("read")));
    String byAnyId = placed("john", "any", list("john", ALL, "any", List.of("read")));
    when(spaceService.isMember("3", "john")).thenReturn(true);
    when(authenticator.createIdentity("john")).thenReturn(identity("john", "member:/spaces/arrivalsales"));

    newArrival().handleNode(request(byGroupId, NodeArrivalStep.memberKeep(), DocumentArrival.SOURCE_UPGRADE));
    newArrival().handleNode(request(byAnyId, NodeArrivalStep.memberKeep(), DocumentArrival.SOURCE_UPGRADE));

    assertEquals(list("*:/spaces/arrivalsales", List.of("read")), accessList(DESTINATION + "/group"));
    assertEquals(list("any", List.of("read")), accessList(DESTINATION + "/any"));
    assertEquals(List.of("event=CREATOR_ACCESS_REMOVED space=3 document=" + byGroupId + " user=john source=upgrade",
                         "event=CREATOR_ACCESS_REMOVED space=3 document=" + byAnyId + " user=john source=upgrade"),
                 auditLines());
  }

  /**
   * A creator no longer a member loses their entry, whatever the rest of the
   * list. Mutant: the membership not read, every creator kept.
   */
  public void testACreatorNoLongerAMemberLosesTheirEntry() throws Exception {
    String id = placed("john", "doc", list("john", ALL, "james", List.of("read")));
    when(spaceService.isMember("3", "john")).thenReturn(false);

    newArrival().handleNode(request(id, NodeArrivalStep.memberKeep(), DocumentArrival.SOURCE_UPGRADE));

    assertEquals(list("james", List.of("read")), accessList(DESTINATION + "/doc"));
  }

  /**
   * 480367 on a node a restore brings back (EXO-95007): the all-users access
   * the Recycle Bin kept aside for the restore matches the creator once it is
   * given back, so a member whom nothing else matches loses their entry when
   * the request counts that access, and keeps it when it does not; the access
   * kept is never written. Mutants: the access kept not read by the
   * creator's verdict; the request's flag ignored, that access always
   * counted; the access kept written with the list.
   */
  public void testACreatorTheAllUsersAccessKeptForTheRestoreMatchesLosesTheirEntryWhenItCounts() throws Exception {
    Map<String, List<String>> held = list("john", ALL, "manager:/spaces/arrivalsales", ALL);
    String countedId = placed("john", "counted", held);
    String ignoredId = placed("john", "ignored", held);
    keptForRestore(DESTINATION + "/counted", IdentityConstants.ANY, null);
    keptForRestore(DESTINATION + "/ignored", IdentityConstants.ANY, null);
    when(spaceService.isMember("3", "john")).thenReturn(true);
    when(authenticator.createIdentity("john")).thenReturn(identity("john", "member:/spaces/arrivalsales"));

    NodeArrivalOutcome counted = newArrival().handleNode(restoring(countedId, NodeArrivalStep.memberKeep(), true));
    NodeArrivalOutcome ignored = newArrival().handleNode(restoring(ignoredId, NodeArrivalStep.memberKeep(), false));

    assertEquals(NodeArrivalStatus.WRITTEN, counted.status());
    assertEquals(list("manager:/spaces/arrivalsales", ALL), accessList(DESTINATION + "/counted"));
    assertEquals(NodeArrivalStatus.UNCHANGED, ignored.status());
    assertEquals(held, accessList(DESTINATION + "/ignored"));
    assertEquals(List.of("event=CREATOR_ACCESS_REMOVED space=3 document=" + countedId + " user=john source=restore"),
                 auditLines());
  }

  /**
   * The access kept for a restore counts as the restore gives it back: a
   * space it keeps a share with as the entry of every membership of the
   * space's group, which matches a member of it; a reader it keeps that is
   * someone else matches nothing. Mutants: the shares kept not read; a share
   * read as its group id alone, which matches no one; every kept reader taken
   * for a match.
   */
  public void testAShareKeptForTheRestoreMatchesTheSpacesMembersAndAnotherReaderNoOne() throws Exception {
    Map<String, List<String>> held = list("john", ALL, "manager:/spaces/arrivalsales", ALL);
    String sharedId = placed("john", "shared", held);
    String otherId = placed("john", "other", held);
    keptForRestore(DESTINATION + "/shared", null, "/spaces/arrivalsales");
    keptForRestore(DESTINATION + "/other", "james", null);
    when(spaceService.isMember("3", "john")).thenReturn(true);
    when(authenticator.createIdentity("john")).thenReturn(identity("john", "member:/spaces/arrivalsales"));

    newArrival().handleNode(restoring(sharedId, NodeArrivalStep.memberKeep(), true));
    newArrival().handleNode(restoring(otherId, NodeArrivalStep.memberKeep(), true));

    assertEquals(list("manager:/spaces/arrivalsales", ALL), accessList(DESTINATION + "/shared"));
    assertEquals(held, accessList(DESTINATION + "/other"));
  }

  /**
   * D-41 on a node the space does not keep (EXO-95007): a restorer who reads
   * it only through the all-users access the Recycle Bin kept aside could
   * read it in the trash, so the node takes the folder's entries when the
   * request counts that access, and loses its owner's entries alone when it
   * does not; the administrators' entry kept for a restore still tells
   * nothing of an administrator's read. Mutants: the access kept not read by
   * the origin's read; the flag ignored; the administrators' entry kept
   * counted.
   */
  public void testARestorerWhoReadsOnlyThroughTheAccessKeptForTheRestoreGivesTheFolderEntries() throws Exception {
    String countedId = placed("john", "counted", list("john", ALL));
    String ignoredId = placed("john", "ignored", list("john", ALL));
    String administeredId = placed("john", "administered", list("john", ALL));
    keptForRestore(DESTINATION + "/counted", IdentityConstants.ANY, null);
    keptForRestore(DESTINATION + "/ignored", IdentityConstants.ANY, null);
    keptForRestore(DESTINATION + "/administered", DocumentArrival.ADMINISTRATORS, null);

    newArrival().handleNode(restoring(countedId, NodeArrivalStep.arrival(null, by("james", TRASH + "/counted")), true));
    newArrival().handleNode(restoring(ignoredId, NodeArrivalStep.arrival(null, by("james", TRASH + "/ignored")), false));
    newArrival().handleNode(restoring(administeredId,
                                      NodeArrivalStep.arrival(null, administratorAt(TRASH + "/administered")),
                                      true));

    assertEquals(merged(list(), accessList(DESTINATION)), accessList(DESTINATION + "/counted"));
    assertEquals(list(DocumentArrival.ADMINISTRATORS, ALL), accessList(DESTINATION + "/ignored"));
    assertEquals(list(DocumentArrival.ADMINISTRATORS, ALL), accessList(DESTINATION + "/administered"));
  }

  public void testANodeGoneBeforeItsTurnIsGone() throws Exception {
    String id = placed("john", "doc", list("john", ALL));
    remove(DESTINATION + "/doc");

    NodeArrivalOutcome outcome = newArrival().handleNode(request(id, NodeArrivalStep.removal(), DocumentArrival.SOURCE_RETRY));

    assertEquals(NodeArrivalOutcome.of(NodeArrivalStatus.GONE, null), outcome);
  }

  /**
   * A node now in another space's drive no longer belongs to the space and is
   * left as it is. Mutant: the drive not checked.
   */
  public void testANodeInAnotherSpacesDriveIsMovedOut() throws Exception {
    folder(OTHER_DRIVE + "/Documents", list("*:/platform/administrators", ALL));
    String id = created("john", SOURCE + "/doc", list("john", ALL));
    session.getWorkspace().move(SOURCE + "/doc", OTHER_DRIVE + "/Documents/doc");

    NodeArrivalOutcome outcome = newArrival().handleNode(request(id, NodeArrivalStep.removal(), DocumentArrival.SOURCE_RETRY));

    assertEquals(NodeArrivalStatus.MOVED_OUT, outcome.status());
    assertEquals(list("john", ALL), accessList(OTHER_DRIVE + "/Documents/doc"));
  }

  /**
   * A trashed node belongs to the space its restore path leads to. Mutant:
   * the node's own path read, the trash lying outside every drive.
   */
  public void testATrashedNodeBelongsToTheSpaceItsRestorePathLeadsTo() throws Exception {
    String insideId = placed("john", "doc", list("john", ALL, "james", List.of("read")));
    String outsideId = created("john", SOURCE + "/other", list("john", ALL));
    trashService.moveToTrash((Node) session.getItem(DESTINATION + "/doc"), sessionProvider, 0);
    trashService.moveToTrash((Node) session.getItem(SOURCE + "/other"), sessionProvider, 0);
    session.save();

    NodeArrivalOutcome inside = newArrival().handleNode(request(insideId, NodeArrivalStep.removal(), DocumentArrival.SOURCE_UPGRADE));
    NodeArrivalOutcome outside = newArrival().handleNode(request(outsideId, NodeArrivalStep.removal(), DocumentArrival.SOURCE_UPGRADE));

    assertEquals(NodeArrivalStatus.WRITTEN, inside.status());
    assertEquals(list("james", List.of("read")), accessList(TRASH + "/doc"));
    assertEquals(NodeArrivalStatus.MOVED_OUT, outside.status());
    assertEquals(list("john", ALL), accessList(TRASH + "/other"));
  }

  /**
   * A node with no list of its own is skipped, unless a starting list is
   * given, which it then takes as a list of its own. Mutants: the starting
   * list ignored; the node left without exo:privilegeable.
   */
  public void testANodeWithNoListOfItsOwnIsSkippedUnlessAStartingListIsGiven() throws Exception {
    String skippedId = placed("john", "skipped", null);
    String givenId = placed("john", "given", null);
    Map<String, List<String>> before = list("james", List.of("read"), "*:/platform/administrators", ALL);

    NodeArrivalOutcome skipped = newArrival().handleNode(request(skippedId, NodeArrivalStep.removal(), DocumentArrival.SOURCE_RETRY));
    NodeArrivalOutcome given = newArrival().handleNode(new NodeArrivalRequest(COLLABORATION_WS,
                                                                              givenId,
                                                                              space,
                                                                              null,
                                                                              List.of(),
                                                                              DocumentArrival.SOURCE_RETRY,
                                                                              before,
                                                                              true,
                                                                              null,
                                                                              false));

    assertEquals(NodeArrivalOutcome.of(NodeArrivalStatus.NO_LIST, null), skipped);
    assertNull(accessList(DESTINATION + "/skipped"));
    assertEquals(NodeArrivalOutcome.of(NodeArrivalStatus.WRITTEN, null), given);
    assertEquals(before, accessList(DESTINATION + "/given"));
  }

  /**
   * A guarded write is made only while the node holds the expected list,
   * whatever the order of its permissions. Mutants: the guard ignored; the
   * lists compared in order.
   */
  public void testAGuardedWriteNeedsTheExpectedList() throws Exception {
    String changedId = placed("john", "changed", list("john", ALL, "james", List.of("read")));
    String expectedId = placed("john", "expected", list("john", ALL, "james", List.of("read")));
    List<String> reversed = new ArrayList<>(ALL);
    Collections.reverse(reversed);

    NodeArrivalOutcome changed = newArrival().handleNode(guarded(changedId, list("john", ALL)));
    NodeArrivalOutcome expected = newArrival().handleNode(guarded(expectedId, list("john", reversed, "james", List.of("read"))));

    assertEquals(NodeArrivalOutcome.of(NodeArrivalStatus.CHANGED, list("john", ALL, "james", List.of("read"))), changed);
    assertEquals(list("john", ALL, "james", List.of("read")), accessList(DESTINATION + "/changed"));
    assertEquals(NodeArrivalStatus.WRITTEN, expected.status());
    assertEquals(list("james", List.of("read")), accessList(DESTINATION + "/expected"));
  }

  /**
   * The rules start from the given list and apply in order: a removal after
   * an arrival keeps the entries the arrival merged. Mutants: the node's
   * current list used; only the last step applied.
   */
  public void testTheStepsApplyInOrderFromTheStartingList() throws Exception {
    String id = placed("john", "doc", list("john", ALL));

    newArrival().handleNode(new NodeArrivalRequest(COLLABORATION_WS,
                                                   id,
                                                   space,
                                                   null,
                                                   List.of(NodeArrivalStep.arrival(null, MERGING), NodeArrivalStep.removal()),
                                                   DocumentArrival.SOURCE_RETRY,
                                                   list("john", ALL, "james", List.of("read")),
                                                   false,
                                                   null,
                                                   false));

    assertEquals(merged(list("james", List.of("read")), accessList(DESTINATION)), accessList(DESTINATION + "/doc"));
  }

  /**
   * A read that fails, a folder that cannot be read, or a write that fails
   * leaves the node as it is and records nothing; the outcome gives back the
   * list read at the node's turn. Mutant: the list read after the failed
   * write given back.
   */
  public void testAFailureLeavesTheNodeAndRecordsNothing() throws Exception {
    String readId = placed("john", "read", list("john", ALL));
    String folderId = placed("john", "folder", list("john", ALL));
    String writeId = placed("john", "write", list("john", ALL, "james", List.of("read")));
    doThrow(new RepositoryException("read failure")).when(guard).getAccessList(argThat(node -> pathOf(node).endsWith("/read")));
    doThrow(new RepositoryException("folder failure")).when(guard)
                                                      .getStoredParentPath(argThat(node -> pathOf(node).endsWith("/folder")));
    DocumentArrival arrival = new DocumentArrival(guard, recorder, repositoryService, spaceService, authenticator) {
      @Override
      void writeAccessList(ExtendedNode node, Map<String, List<String>> list) throws RepositoryException {
        node.setPermissions(permissions(list));
        throw new RepositoryException("write failure");
      }
    };

    NodeArrivalOutcome read = arrival.handleNode(request(readId, NodeArrivalStep.removal(), DocumentArrival.SOURCE_RETRY));
    NodeArrivalOutcome folder = arrival.handleNode(request(folderId, NodeArrivalStep.arrival(null, MERGING), DocumentArrival.SOURCE_RETRY));
    NodeArrivalOutcome write = arrival.handleNode(request(writeId, NodeArrivalStep.removal(), DocumentArrival.SOURCE_RETRY));

    assertEquals(NodeArrivalOutcome.of(NodeArrivalStatus.FAILED, null), read);
    assertEquals(NodeArrivalOutcome.of(NodeArrivalStatus.FAILED, list("john", ALL)), folder);
    assertEquals(NodeArrivalOutcome.of(NodeArrivalStatus.FAILED, list("john", ALL, "james", List.of("read"))), write);
    assertEquals(list("john", ALL, "james", List.of("read")), accessList(DESTINATION + "/write"));
    assertEquals(List.of(), auditLines());
    verify(recorder, never()).record(any());
  }

  /**
   * The trash home unreadable, a trashed node cannot be told from one moved
   * out of the space: the node fails, and a node in the drive is still
   * handled. Mutant: the unreadable trash home taken for no trash, the
   * trashed node reported moved out, which the retry would clear.
   */
  public void testATrashedNodeFailsWhenTheTrashHomeCannotBeRead() throws Exception {
    String trashedId = placed("john", "trashed", list("john", ALL, "james", List.of("read")));
    String inDriveId = placed("john", "doc", list("john", ALL, "james", List.of("read")));
    trashService.moveToTrash((Node) session.getItem(DESTINATION + "/trashed"), sessionProvider, 0);
    session.save();
    TrashService unreadable = mock(TrashService.class);
    when(unreadable.isInTrash(any())).thenAnswer(invocation -> pathOf(invocation.getArgument(0)).startsWith(TRASH + "/"));
    DocumentSpaceGuard blind = new DocumentSpaceGuard(null,
                                                      null,
                                                      container.getComponentInstanceOfType(NodeHierarchyCreator.class),
                                                      null,
                                                      unreadable,
                                                      repositoryService);
    DocumentArrival arrival = new DocumentArrival(blind, recorder, repositoryService, spaceService, authenticator);

    NodeArrivalOutcome trashed = arrival.handleNode(request(trashedId, NodeArrivalStep.removal(), DocumentArrival.SOURCE_UPGRADE));
    NodeArrivalOutcome inDrive = arrival.handleNode(request(inDriveId, NodeArrivalStep.removal(), DocumentArrival.SOURCE_UPGRADE));

    assertEquals(NodeArrivalOutcome.of(NodeArrivalStatus.FAILED, null), trashed);
    assertEquals(list("john", ALL, "james", List.of("read")), accessList(TRASH + "/trashed"));
    assertEquals(NodeArrivalStatus.WRITTEN, inDrive.status());
  }

  /**
   * A node a restore selected below the restored one, moved elsewhere in the
   * drive since, is skipped and keeps its entry; one still under it is
   * handled. Mutant: the request's path ignored.
   */
  public void testANodeThatLeftTheRequestsPathIsSkipped() throws Exception {
    created("john", SOURCE + "/restored", list("john", ALL));
    String stayedId = created("john", SOURCE + "/restored/stayed", list("john", ALL, "james", List.of("read")));
    String leftId = created("john", SOURCE + "/restored/left", list("john", ALL, "james", List.of("read")));
    moveIntoDestination("restored");
    session.getWorkspace().move(DESTINATION + "/restored/left", DESTINATION + "/left");

    NodeArrivalOutcome stayed = newArrival().handleNode(underRestored(stayedId));
    NodeArrivalOutcome left = newArrival().handleNode(underRestored(leftId));

    assertEquals(NodeArrivalStatus.WRITTEN, stayed.status());
    assertEquals(NodeArrivalOutcome.of(NodeArrivalStatus.MOVED_OUT, null), left);
    assertEquals(list("john", ALL, "james", List.of("read")), accessList(DESTINATION + "/left"));
  }

  /**
   * The folder an arrival step names, gone, trashed or moved into another
   * space's drive since, is not merged: the node is left unwritten. Mutants:
   * the folder's drive not checked (another space's groups merged); the
   * folder read by its restore path (the trash's entries merged); a gone
   * folder failing the node.
   */
  public void testAnArrivalStepWhoseFolderLeftTheDriveWritesNothing() throws Exception {
    folder(DRIVE + "/Documents/gone", null);
    folder(DRIVE + "/Documents/trashed", null);
    folder(DRIVE + "/Documents/moved", null);
    folder(OTHER_DRIVE + "/Documents", list("*:/spaces/arrivalother", ALL, "*:/platform/administrators", ALL));
    String goneId = ((ExtendedNode) session.getItem(DRIVE + "/Documents/gone")).getIdentifier();
    String trashedId = ((ExtendedNode) session.getItem(DRIVE + "/Documents/trashed")).getIdentifier();
    String movedId = ((ExtendedNode) session.getItem(DRIVE + "/Documents/moved")).getIdentifier();
    remove(DRIVE + "/Documents/gone");
    trashService.moveToTrash((Node) session.getItem(DRIVE + "/Documents/trashed"), sessionProvider, 0);
    session.save();
    session.getWorkspace().move(DRIVE + "/Documents/moved", OTHER_DRIVE + "/Documents/moved");
    String id = placed("john", "doc", list("john", ALL));

    for (String folderId : List.of(goneId, trashedId, movedId)) {
      NodeArrivalOutcome outcome = newArrival().handleNode(request(id, NodeArrivalStep.arrival(folderId, MERGING), DocumentArrival.SOURCE_RETRY));

      assertEquals(folderId, NodeArrivalOutcome.of(NodeArrivalStatus.FOLDER_OUTSIDE, list("john", ALL)), outcome);
    }
    assertEquals(list("john", ALL), accessList(DESTINATION + "/doc"));
  }

  /**
   * A node trashed on its own sits directly under the trash home, whose list
   * names only the platform administrators: the folder it was taken from, at
   * its restore path, gives the folder exception, and an arrival naming no
   * folder merges that folder's entries; a folder no longer there grants
   * nothing. Mutant: the trash home read as the node's folder.
   */
  public void testANodeDirectlyUnderTheTrashReadsTheFolderItWasTakenFrom() throws Exception {
    folder(TRASH, list("*:/platform/administrators", ALL));
    created("marry", SOURCE + "/request", list("marry", ALL, "john", ALL));
    String removedId = created("john", SOURCE + "/request/removed", list("john", ALL));
    String mergedId = created("john", SOURCE + "/request/merged", list("john", ALL));
    created("marry", SOURCE + "/gone", list("marry", ALL, "john", ALL));
    String orphanId = created("john", SOURCE + "/gone/orphan", list("john", ALL));
    moveIntoDestination("request");
    moveIntoDestination("gone");
    folder(DESTINATION + "/request", list("marry", ALL, "john", List.of("read")));
    for (String path : List.of("/request/removed", "/request/merged", "/gone/orphan")) {
      trashService.moveToTrash((Node) session.getItem(DESTINATION + path), sessionProvider, 0);
      session.save();
    }
    remove(DESTINATION + "/gone");

    newArrival().handleNode(request(removedId, NodeArrivalStep.removal(), DocumentArrival.SOURCE_UPGRADE));
    newArrival().handleNode(request(mergedId, NodeArrivalStep.arrival(null, MERGING), DocumentArrival.SOURCE_RETRY));
    newArrival().handleNode(request(orphanId, NodeArrivalStep.removal(), DocumentArrival.SOURCE_UPGRADE));

    assertEquals(list("john", List.of("read")), accessList(TRASH + "/removed"));
    assertEquals(list("john", List.of("read"), "marry", ALL), accessList(TRASH + "/merged"));
    assertEquals(list(DocumentArrival.ADMINISTRATORS, ALL), accessList(TRASH + "/orphan"));
  }

  /**
   * An arrival naming no folder merges the folder the node is stored in only
   * while that folder lies in the drive: a node inside a trashed folder is
   * left unwritten. Mutant: the drive checked for a named folder only.
   */
  public void testAnArrivalNamingNoFolderInsideATrashedFolderWritesNothing() throws Exception {
    created("john", SOURCE + "/trashedFolder", list("john", ALL));
    String id = created("john", SOURCE + "/trashedFolder/doc", list("john", ALL, "james", List.of("read")));
    moveIntoDestination("trashedFolder");
    trashService.moveToTrash((Node) session.getItem(DESTINATION + "/trashedFolder"), sessionProvider, 0);
    session.save();

    NodeArrivalOutcome outcome = newArrival().handleNode(request(id, NodeArrivalStep.arrival(null, MERGING), DocumentArrival.SOURCE_RETRY));

    assertEquals(NodeArrivalOutcome.of(NodeArrivalStatus.FOLDER_OUTSIDE, list("john", ALL, "james", List.of("read"))), outcome);
    assertEquals(list("john", ALL, "james", List.of("read")), accessList(TRASH + "/trashedFolder/doc"));
  }

  /**
   * A node directly under the quarantine root reads the folder its restore
   * path lies in, the one it was taken from, as one directly under the trash
   * home does. Mutant: the quarantine
   * root not recognised, the node's quarantine path read.
   */
  public void testANodeDirectlyUnderTheQuarantineReadsTheFolderItWasTakenFrom() throws Exception {
    folder(QUARANTINE, list("john", ALL, "*:/platform/administrators", ALL));
    created("marry", SOURCE + "/request", list("marry", ALL, "john", ALL));
    moveIntoDestination("request");
    folder(DESTINATION + "/request", list("marry", ALL, "john", List.of("read")));
    String id = created("john", QUARANTINE + "/attachment", list("john", ALL));
    Node quarantined = (Node) session.getItem(QUARANTINE + "/attachment");
    quarantined.addMixin("exo:restoreLocation");
    quarantined.setProperty("exo:restorePath", DESTINATION + "/request/attachment");
    quarantined.setProperty("exo:restoreWorkspace", COLLABORATION_WS);
    session.save();

    NodeArrivalOutcome outcome = newArrival().handleNode(request(id, NodeArrivalStep.removal(), DocumentArrival.SOURCE_UPGRADE));

    assertEquals(NodeArrivalStatus.WRITTEN, outcome.status());
    assertEquals(list("john", List.of("read")), accessList(QUARANTINE + "/attachment"));
  }

  private NodeArrivalRequest underRestored(String id) {
    return new NodeArrivalRequest(COLLABORATION_WS,
                                  id,
                                  space,
                                  DESTINATION + "/restored",
                                  List.of(NodeArrivalStep.removal()),
                                  DocumentArrival.SOURCE_RESTORE,
                                  null,
                                  false,
                                  null,
                                  false);
  }

  /**
   * @param name the arriving node's path below the source folder
   * @return the origin of an arrival made by the platform itself, which reads
   *         every node
   */
  private ArrivalOrigin bySystem(String name) {
    return ArrivalOrigin.of(new Identity(IdentityConstants.SYSTEM), COLLABORATION_WS, SOURCE + "/" + name);
  }

  private DocumentArrival newArrival() {
    return new DocumentArrival(guard, recorder, repositoryService, spaceService, authenticator);
  }

  /**
   * @param nodeId the node whose lookup by its id fails
   * @param fromSession the first system session in which it fails, counted
   *          from 1 in the order the sessions are opened
   * @return a repository service whose system sessions are the repository's
   *         own, but for a lookup of the given node by its id, which fails
   *         with a repository error from the given session on
   */
  private RepositoryService failingToFind(String nodeId, int fromSession) throws RepositoryException {
    ManageableRepository repository = repositoryService.getCurrentRepository();
    ManageableRepository failing = mock(ManageableRepository.class, delegatesTo(repository));
    AtomicInteger opened = new AtomicInteger();
    doAnswer(invocation -> {
      Session system = repository.getSystemSession(invocation.getArgument(0));
      if (opened.incrementAndGet() < fromSession) {
        return system;
      }
      ExtendedSession failingSession = mock(ExtendedSession.class, delegatesTo(system));
      doThrow(new RepositoryException("read failure")).when(failingSession).getNodeByIdentifier(nodeId);
      return failingSession;
    }).when(failing).getSystemSession(anyString());
    RepositoryService service = mock(RepositoryService.class, delegatesTo(repositoryService));
    doReturn(failing).when(service).getCurrentRepository();
    return service;
  }

  /**
   * An arrival recording what the statement itself selected: the walk that
   * stands in for a failing statement would pass a pin on the result alone.
   */
  private DocumentArrival arrivalRecordingTheSelection(List<String> selected) {
    return new DocumentArrival(guard, recorder, repositoryService, spaceService, authenticator) {
      @Override
      List<String> select(ExtendedSession session, String arrivingPath) throws RepositoryException {
        List<String> selection = super.select(session, arrivingPath);
        selected.addAll(selection);
        return selection;
      }
    };
  }

  private DocumentArrival arrivalChangingNodesAfterTheSelection(Consumer<Session> change) {
    return new DocumentArrival(guard, recorder, repositoryService, spaceService, authenticator) {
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

  /**
   * @return the origin of an arrival a user made, from a path
   */
  private ArrivalOrigin by(String user, String path) {
    return ArrivalOrigin.of(identity(user), COLLABORATION_WS, path);
  }

  /**
   * @return the origin of an arrival a platform administrator made, from a
   *         path, holding two membership types of the administrators' group
   */
  private ArrivalOrigin administratorAt(String path) {
    return ArrivalOrigin.of(identity("root", "manager:/platform/administrators", "member:/platform/administrators"),
                            COLLABORATION_WS,
                            path);
  }

  /**
   * Creates a node as a user, with a list of its own, then removes, as the
   * system, the owneable mixin the workspace's action adds to every new node;
   * the session is the system's again afterwards.
   */
  private void createdNotOwneable(String user, String path, Map<String, List<String>> list) throws Exception {
    applyUserSession(user, "gtn", COLLABORATION_WS);
    try {
      int index = path.lastIndexOf('/');
      Node node = ((Node) session.getItem(path.substring(0, index))).addNode(path.substring(index + 1), "nt:unstructured");
      node.addMixin("exo:privilegeable");
      ((ExtendedNode) node).setPermissions(permissions(list));
      session.save();
    } finally {
      applySystemSession();
    }
    // the save checks the rights left once the ownership is gone, which the list may not give the user
    Node node = (Node) session.getItem(path);
    node.removeMixin("exo:owneable");
    session.save();
    assertFalse(node.isNodeType("exo:owneable"));
  }

  /**
   * Creates an owneable node as a user, with a list of its own, so that the
   * user owns it; the session is the system's again afterwards.
   */
  private String createdOwneable(String user, String path, Map<String, List<String>> list) throws Exception {
    applyUserSession(user, "gtn", COLLABORATION_WS);
    try {
      int index = path.lastIndexOf('/');
      Node node = ((Node) session.getItem(path.substring(0, index))).addNode(path.substring(index + 1), "nt:unstructured");
      node.addMixin("exo:owneable");
      node.addMixin("exo:privilegeable");
      ((ExtendedNode) node).setPermissions(permissions(list));
      session.save();
      assertTrue(node.isNodeType("exo:owneable"));
      assertEquals(user, ((ExtendedNode) node).getACL().getOwner());
      return ((ExtendedNode) node).getIdentifier();
    } finally {
      applySystemSession();
    }
  }

  private NodeArrivalRequest request(String id, NodeArrivalStep step, String source) {
    return NodeArrivalRequest.of(COLLABORATION_WS, id, space, step, source);
  }

  /**
   * @return a restore's request applying one rule to the node's current list,
   *         unguarded, counting or not the access it keeps for its restore
   */
  private NodeArrivalRequest restoring(String id, NodeArrivalStep step, boolean keptAccessCounts) {
    return new NodeArrivalRequest(COLLABORATION_WS,
                                  id,
                                  space,
                                  null,
                                  List.of(step),
                                  DocumentArrival.SOURCE_RESTORE,
                                  null,
                                  false,
                                  null,
                                  keptAccessCounts);
  }

  /**
   * Keeps on a node access for its restore from a Recycle Bin, through the
   * trash service as the bin and its listeners keep it: a reader, a space
   * share, or both.
   */
  private void keptForRestore(String path, String reader, String spaceGroupId) throws Exception {
    Node node = (Node) session.getItem(path);
    if (reader != null) {
      trashService.keepReadAccess(node, reader);
    }
    if (spaceGroupId != null) {
      trashService.keepSpaceShare(node, spaceGroupId);
    }
    session.save();
  }

  private NodeArrivalRequest guarded(String id, Map<String, List<String>> expected) {
    return new NodeArrivalRequest(COLLABORATION_WS,
                                  id,
                                  space,
                                  null,
                                  List.of(NodeArrivalStep.removal()),
                                  DocumentArrival.SOURCE_RETRY,
                                  null,
                                  true,
                                  expected,
                                  false);
  }

  /**
   * Creates a node as a user in the source folder and moves it into the
   * destination folder.
   */
  private String placed(String user, String name, Map<String, List<String>> list) throws Exception {
    String id = created(user, SOURCE + "/" + name, list);
    moveIntoDestination(name);
    return id;
  }

  private static Identity identity(String user, String... memberships) {
    return new Identity(user, Arrays.stream(memberships).map(MembershipEntry::parse).toList());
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
