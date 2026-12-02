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
package org.exoplatform.services.cms.webdav;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.lang.reflect.Field;
import java.net.URI;
import java.security.AccessControlException;
import java.util.List;
import java.util.Map;

import javax.jcr.Node;
import javax.jcr.NodeIterator;
import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.Workspace;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriInfo;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;

import org.exoplatform.common.http.HTTPStatus;
import org.exoplatform.commons.api.settings.ExoFeatureService;
import org.exoplatform.commons.utils.MimeTypeResolver;
import org.exoplatform.services.cms.documents.security.ArrivalFailureRecord;
import org.exoplatform.services.cms.documents.security.ArrivalFailureRecorder;
import org.exoplatform.services.cms.documents.security.ArrivalOutcome;
import org.exoplatform.services.cms.documents.security.DocumentArrival;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.social.core.space.model.Space;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Pins what the legacy WebDAV does for US14: a COPY or a MOVE into a folder
 * giving add_node without set_property is refused before anything is written,
 * the folder being read from the Destination and the Depth as jcr reads them;
 * a copy that lands in a space's drive from outside it takes the space's
 * access, or the request fails; a move's name and title are written through a
 * system session; a version restore keeps a space document's access list, and
 * a put-back that fails is recorded.
 */
public class WebDavServiceImplArrivalTest {

  private static final String REPO_PATH          = "collaboration/Users/j___/jo___/joh___/john/Private/report.docx";

  private static final String SOURCE_PATH        = "/Users/j___/jo___/joh___/john/Private/report.docx";

  private static final String FOLDER_PATH        = "/Groups/spaces/sales/Documents/folder";

  private static final String DESTINATION_PATH   = FOLDER_PATH + "/report.docx";

  private static final String DESTINATION_HEADER = "http://localhost:8080/rest/jcr/repository/collaboration" + DESTINATION_PATH;

  private WebDavServiceImpl   webDavService;

  private NodeFinder          nodeFinder;

  private UriInfo             uriInfo;

  private Session             writingSession;

  private ExtendedSession     systemSession;

  private ExtendedNode        restoredDocument;

  private ExtendedNode        folder;

  private DocumentArrival     arrival;

  private ArrivalFailureRecorder recorder;

  private DocumentSpaceGuard  guard;

  private Space               space;

  private ExtendedNode        systemFolder;

  private final List<Node>    folderChildren = new java.util.ArrayList<>();

  private final List<Node>    addedByCopy    = new java.util.ArrayList<>();

  private Response            copyResponse   = Response.status(HTTPStatus.CREATED).build();

  @Before
  public void setUp() throws Exception {
    webDavService = mock(WebDavServiceImpl.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));
    ExoFeatureService featureService = mock(ExoFeatureService.class);
    when(featureService.isActiveFeature(anyString())).thenReturn(true);
    setField("exoFeatureService", featureService);
    MimeTypeResolver mimeTypeResolver = new MimeTypeResolver();
    setField("mimeTypeResolver", mimeTypeResolver);
    nodeFinder = mock(NodeFinder.class);
    setField("nodeFinder", nodeFinder);
    RepositoryService repositoryService = mock(RepositoryService.class);
    setField("repositoryService", repositoryService);
    ManageableRepository repository = mock(ManageableRepository.class);
    RepositoryEntry repositoryEntry = new RepositoryEntry();
    repositoryEntry.setName("repository");
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    systemSession = mock(ExtendedSession.class);
    when(repository.getSystemSession("collaboration")).thenReturn(systemSession);

    Node source = node(SOURCE_PATH, mock(Node.class));
    Node destinationFolderItem = node(FOLDER_PATH, mock(Node.class));
    when(nodeFinder.getItem(anyString(), anyString(), anyBoolean())).thenAnswer(invocation -> {
      String path = invocation.getArgument(1);
      if (path.equals(SOURCE_PATH)) {
        return source;
      } else if (path.equals(FOLDER_PATH)) {
        return destinationFolderItem;
      }
      throw new PathNotFoundException(path);
    });

    uriInfo = mock(UriInfo.class);
    when(uriInfo.getPath()).thenReturn("http://localhost:8080/rest");
    when(uriInfo.getBaseUri()).thenReturn(new URI("http://localhost:8080/rest"));

    writingSession = mock(Session.class);
    doReturn(writingSession).when(webDavService).getWritingSession(eq("repository"), anyString(), any());
    folder = mock(ExtendedNode.class);
    when(writingSession.getItem(FOLDER_PATH)).thenReturn(folder);
    when(writingSession.getItem(DESTINATION_PATH)).thenReturn(folder);

    systemFolder = mock(ExtendedNode.class);
    when(systemFolder.getIdentifier()).thenReturn("folder1");
    when(systemFolder.getNodes("report.docx")).thenAnswer(invocation -> iterator(folderChildren.toArray(new Node[0])));
    when(systemSession.getItem(FOLDER_PATH)).thenReturn(systemFolder);
    ExtendedNode madeCopy = named("report.docx", mock(ExtendedNode.class));
    when(madeCopy.getIdentifier()).thenReturn("made1");
    when(madeCopy.getParent()).thenReturn(systemFolder);
    addedByCopy.add(madeCopy);
    arrival = mock(DocumentArrival.class);
    doReturn(arrival).when(webDavService).getDocumentArrival();
    recorder = mock(ArrivalFailureRecorder.class);
    doReturn(recorder).when(webDavService).getArrivalFailureRecorder();
    guard = mock(DocumentSpaceGuard.class);
    doReturn(guard).when(webDavService).getDocumentSpaceGuard();
    space = mock(Space.class);
    when(guard.getDriveRoot(space)).thenReturn("/Groups/spaces/sales");
    when(guard.getDriveRootOf(DESTINATION_PATH)).thenReturn("/Groups/spaces/sales");
    doAnswer(invocation -> {
      folderChildren.addAll(addedByCopy);
      return copyResponse;
    }).when(webDavService).copyThroughJcr(any(), any(), any(), any(), any(), any(), any(), any(), any());
    doReturn(Response.status(HTTPStatus.CREATED).build()).when(webDavService)
                                                         .moveThroughJcr(any(), any(), any(), any(), any(), any(), any(), any(), any());
    ConversationState.setCurrent(new ConversationState(new Identity("john")));
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
  }

  @Test
  public void testACopyIntoAFolderGivingAddNodeAloneIsRefusedBeforeAnythingIsWritten() throws Exception {
    refuseSetProperty();

    for (String depth : new String[] { null, "infinity", "INFINITY" }) {
      Response response = copy(depth);

      assertEquals(depth, HTTPStatus.FORBIDDEN, response.getStatus());
      assertEquals("Adding documents to the destination folder is not allowed", response.getEntity());
    }
    verify(webDavService, never()).copyThroughJcr(any(), any(), any(), any(), any(), any(), any(), any(), any());
  }

  @Test
  public void testACopyIntoAFolderGivingSetPropertyAloneIsRefused() throws Exception {
    doThrow(new AccessControlException("add_node")).when(folder).checkPermission(PermissionType.ADD_NODE);

    assertEquals(HTTPStatus.FORBIDDEN, copy(null).getStatus());
  }

  @Test
  public void testACopyWhoseDestinationIsNotResolvedIsCheckedOnTheHeaderAsReceived() throws Exception {
    doThrow(new RepositoryException("unresolved")).when(nodeFinder).getItem("collaboration", FOLDER_PATH, true);
    refuseSetProperty();

    assertEquals(HTTPStatus.FORBIDDEN, copy(null).getStatus());
    verify(writingSession).getItem(FOLDER_PATH);
  }

  @Test
  public void testACopyOfDepthZeroIsCheckedOnTheDestinationItself() throws Exception {
    ExtendedNode parent = mock(ExtendedNode.class);
    when(writingSession.getItem(FOLDER_PATH)).thenReturn(parent);
    refuseSetProperty();

    for (String depth : new String[] { "0", "00" }) {
      assertEquals(depth, HTTPStatus.FORBIDDEN, copy(depth).getStatus());
    }
    verify(parent, never()).checkPermission(anyString());
  }

  @Test
  public void testACopyOfAnotherDepthIsLeftToTheRepository() throws Exception {
    refuseSetProperty();

    for (String depth : new String[] { "1", "-1", "x" }) {
      assertEquals(depth, HTTPStatus.CREATED, copy(depth).getStatus());
    }
    verify(writingSession, never()).getItem(anyString());
  }

  @Test
  public void testACopyToAMissingFolderIsLeftToTheRepository() throws Exception {
    when(writingSession.getItem(FOLDER_PATH)).thenThrow(new PathNotFoundException(FOLDER_PATH));

    assertEquals(HTTPStatus.CREATED, copy(null).getStatus());
  }

  @Test
  public void testACopyWhoseFolderCannotBeReadIsRefused() throws Exception {
    when(writingSession.getItem(FOLDER_PATH)).thenThrow(new RepositoryException("read"));

    assertEquals(HTTPStatus.FORBIDDEN, copy(null).getStatus());
    verify(webDavService, never()).copyThroughJcr(any(), any(), any(), any(), any(), any(), any(), any(), any());
  }

  @Test
  public void testACopyToAnotherHostIsLeftToTheRepository() throws Exception {
    refuseSetProperty();
    doThrow(new RepositoryException("unresolved")).when(nodeFinder).getItem("collaboration", FOLDER_PATH, true);

    Response response = webDavService.copy("repository",
                                           REPO_PATH,
                                           "http://elsewhere:8080/rest/jcr/repository/collaboration" + DESTINATION_PATH,
                                           null,
                                           null,
                                           null,
                                           null,
                                           uriInfo,
                                           null);

    assertEquals(HTTPStatus.CREATED, response.getStatus());
  }

  @Test
  public void testAMoveIntoAFolderGivingAddNodeAloneIsRefusedBeforeAnythingIsWritten() throws Exception {
    refuseSetProperty();

    Response response = move(null);

    assertEquals(HTTPStatus.INTERNAL_ERROR, response.getStatus());
    assertEquals("Adding documents to the destination folder is not allowed", response.getEntity());
    verify(webDavService, never()).moveThroughJcr(any(), any(), any(), any(), any(), any(), any(), any(), any());
  }

  /**
   * The move is committed before its name and title are written: they are
   * written through a system session, never the mover's, whose own entry the
   * arrival may already have removed.
   */
  @Test
  public void testAMoveWritesItsNameAndTitleThroughASystemSession() throws Exception {
    ExtendedNode moved = movedNode();

    assertEquals(HTTPStatus.CREATED, move(null).getStatus());

    verify(moved).setProperty("exo:name", "report.docx");
    verify(moved).setProperty("exo:title", "report.docx");
    verify(moved).save();
    verify(nodeFinder, never()).getItem("collaboration", DESTINATION_PATH, true);
  }

  @Test
  public void testACopyArrivingInASpaceTakesItsAccess() throws Exception {
    ExtendedNode copy = copyArrivingInTheSpace();
    ArrivalOutcome outcome = mock(ArrivalOutcome.class);
    when(outcome.isComplete()).thenReturn(true);
    when(arrival.arrive("collaboration", "copy1", space)).thenReturn(outcome);

    assertEquals(HTTPStatus.CREATED, copy(null).getStatus());

    verify(arrival).arrive("collaboration", "copy1", space);
    verify(copy, never()).remove();
  }

  @Test
  public void testACopyInsideItsDriveRunsNoArrival() throws Exception {
    copyArrivingInTheSpace();
    when(arrival.getArrivalSpace(eq(SOURCE_PATH), any())).thenReturn(null);

    assertEquals(HTTPStatus.CREATED, copy(null).getStatus());

    verify(arrival, never()).arrive(any(), any(), any());
  }

  @Test
  public void testACopyOfDepthZeroRunsNoArrival() throws Exception {
    copyArrivingInTheSpace();

    assertEquals(HTTPStatus.CREATED, copy("0").getStatus());

    verify(arrival, never()).arrive(any(), any(), any());
  }

  @Test
  public void testACopyOntoAFreeNameWhoseArrivalFailsIsDeleted() throws Exception {
    ExtendedNode copy = copyArrivingInTheSpace();
    failArrival();

    Response response = copy(null);

    assertEquals(HTTPStatus.INTERNAL_ERROR, response.getStatus());
    verify(copy).remove();
    verify(systemSession).save();
    verify(recorder, never()).record(any());
  }

  @Test
  public void testACopyOverAnExistingFileWhoseArrivalFailsIsKept() throws Exception {
    ExtendedNode copy = copyArrivingInTheSpace();
    failArrival();
    copyResponse = Response.status(HTTPStatus.NO_CONTENT).build();

    assertEquals(HTTPStatus.INTERNAL_ERROR, copy(null).getStatus());

    verify(copy, never()).remove();
  }

  @Test
  public void testACopyWhoseDeletionFailsIsRecorded() throws Exception {
    ExtendedNode copy = copyArrivingInTheSpace();
    failArrival();
    doThrow(new RepositoryException("remove")).when(copy).remove();

    assertEquals(HTTPStatus.INTERNAL_ERROR, copy(null).getStatus());

    verify(recorder).record(ArrivalFailureRecord.arrival("copy1", "collaboration", "/Groups/spaces/sales", "folder1", null));
  }

  @Test
  public void testACopyOntoAFreeNameWhoseArrivalCannotBeDecidedIsDeleted() throws Exception {
    ExtendedNode copy = copyArrivingInTheSpace();
    when(arrival.getArrivalSpace(eq(SOURCE_PATH), any())).thenThrow(new RepositoryException("space"));

    assertEquals(HTTPStatus.INTERNAL_ERROR, copy(null).getStatus());

    verify(copy).remove();
    verify(systemSession).save();
    verify(arrival, never()).arrive(any(), any(), any());
  }

  @Test
  public void testACopyOverAFileWhoseArrivalCannotBeDecidedIsRecorded() throws Exception {
    ExtendedNode copy = copyArrivingInTheSpace();
    when(arrival.getArrivalSpace(eq(SOURCE_PATH), any())).thenThrow(new RepositoryException("space"));
    copyResponse = Response.status(HTTPStatus.NO_CONTENT).build();

    assertEquals(HTTPStatus.INTERNAL_ERROR, copy(null).getStatus());

    verify(copy, never()).remove();
    verify(recorder).record(ArrivalFailureRecord.arrival("copy1", "collaboration", "/Groups/spaces/sales", "folder1", null));
  }

  @Test
  public void testACopyOutsideEverySpaceDriveIsNotRead() throws Exception {
    when(guard.getDriveRootOf(DESTINATION_PATH)).thenReturn(null);

    assertEquals(HTTPStatus.CREATED, copy(null).getStatus());

    verify(systemSession, never()).getItem(anyString());
    verify(arrival, never()).getArrivalSpace(any(), any());
  }

  @Test
  public void testACopyFromItsOwnDriveIsNotRead() throws Exception {
    copyArrivingInTheSpace();
    when(arrival.getArrivalSpace(any(), any())).thenThrow(new RepositoryException("space"));
    String source = "collaboration/Groups/spaces/sales/Documents/other/report.docx";
    Node sourceNode = node("/Groups/spaces/sales/Documents/other/report.docx", mock(Node.class));
    doReturn(sourceNode).when(nodeFinder).getItem("collaboration", "/Groups/spaces/sales/Documents/other/report.docx", false);
    copyResponse = Response.status(HTTPStatus.NO_CONTENT).build();

    Response response = webDavService.copy("repository", source, DESTINATION_HEADER, null, null, null, null, uriInfo, null);

    assertEquals(HTTPStatus.NO_CONTENT, response.getStatus());
    verify(systemSession, never()).getItem(anyString());
    verify(recorder, never()).record(any());
  }

  @Test
  public void testACopyFromItsDriveRootIsNotRead() throws Exception {
    copyArrivingInTheSpace();
    doReturn(node("/Groups/spaces/sales", mock(Node.class))).when(nodeFinder).getItem("collaboration", "/Groups/spaces/sales", false);

    Response response = webDavService.copy("repository",
                                           "collaboration/Groups/spaces/sales",
                                           DESTINATION_HEADER,
                                           null,
                                           null,
                                           null,
                                           null,
                                           uriInfo,
                                           null);

    assertEquals(HTTPStatus.CREATED, response.getStatus());
    verify(systemSession, never()).getItem(anyString());
  }

  /**
   * A drive whose name extends the destination drive's is another drive: its
   * copy arrives. Mutant: a prefix comparison of the paths leaves its lists.
   */
  @Test
  public void testACopyFromADriveWhoseNameExtendsTheDestinationDriveArrives() throws Exception {
    ExtendedNode copy = copyArrivingInTheSpace();
    String sourcePath = "/Groups/spaces/sales2/Documents/report.docx";
    doReturn(node(sourcePath, mock(Node.class))).when(nodeFinder).getItem("collaboration", sourcePath, false);
    when(arrival.getArrivalSpace(eq(sourcePath), any())).thenReturn(space);
    ArrivalOutcome outcome = mock(ArrivalOutcome.class);
    when(outcome.isComplete()).thenReturn(true);
    when(arrival.arrive("collaboration", "copy1", space)).thenReturn(outcome);

    Response response = webDavService.copy("repository",
                                           "collaboration" + sourcePath,
                                           DESTINATION_HEADER,
                                           null,
                                           null,
                                           null,
                                           null,
                                           uriInfo,
                                           null);

    assertEquals(HTTPStatus.CREATED, response.getStatus());
    verify(arrival).arrive("collaboration", "copy1", space);
    verify(copy, never()).remove();
  }

  /**
   * A copy that cannot be identified is never deleted by its path, which may
   * name the file the Overwrite step could not delete. Mutant: a deletion by
   * the bare path.
   */
  @Test
  public void testACopyThatCannotBeIdentifiedIsOnlyLogged() throws Exception {
    ExtendedNode copy = copyArrivingInTheSpace();
    ExtendedNode existing = named("report.docx", mock(ExtendedNode.class));
    when(systemSession.getItem(FOLDER_PATH)).thenReturn(systemFolder).thenThrow(new RepositoryException("read"));
    when(systemSession.getItem(DESTINATION_PATH)).thenReturn(existing);

    assertEquals(HTTPStatus.INTERNAL_ERROR, copy(null).getStatus());

    verify(copy, never()).remove();
    verify(existing, never()).remove();
    verify(recorder, never()).record(any());
  }

  /**
   * The folder allows same-name siblings and the Overwrite step could not
   * delete the file there: jcr adds the copy as a new sibling, which the bare
   * path does not name. The arrival runs on the copy, and a failed one deletes
   * the copy, never the file already there. Mutant: the node at the bare path.
   */
  @Test
  public void testACopyAddedBesideAnUndeletedFileIsTheOneThatArrives() throws Exception {
    ExtendedNode copy = copyArrivingInTheSpace();
    ExtendedNode existing = named("report.docx", mock(ExtendedNode.class));
    when(existing.getIdentifier()).thenReturn("existing1");
    when(existing.getParent()).thenReturn(systemFolder);
    folderChildren.add(existing);
    when(systemSession.getItem(DESTINATION_PATH)).thenReturn(existing);
    when(systemSession.getNodeByIdentifier("existing1")).thenReturn(existing);
    failArrival();

    assertEquals(HTTPStatus.INTERNAL_ERROR, copy(null).getStatus());

    verify(arrival).arrive("collaboration", "copy1", space);
    verify(arrival, never()).arrive("collaboration", "existing1", space);
    verify(copy).remove();
    verify(existing, never()).remove();
  }

  /**
   * Another request adds a node of the copy's name before the copy is looked
   * up: with two new nodes of that name, the copy is not identified, and
   * neither is handled nor deleted. Mutant: the last new node taken as the
   * copy.
   */
  @Test
  public void testACopyAmongTwoNewNodesOfItsNameIsNotIdentified() throws Exception {
    ExtendedNode copy = copyArrivingInTheSpace();
    ExtendedNode other = named("report.docx", mock(ExtendedNode.class));
    when(other.getIdentifier()).thenReturn("other1");
    addedByCopy.add(other);
    failArrival();

    assertEquals(HTTPStatus.INTERNAL_ERROR, copy(null).getStatus());

    verify(arrival, never()).arrive(any(), any(), any());
    verify(copy, never()).remove();
    verify(other, never()).remove();
    verify(recorder, never()).record(any());
  }

  @Test
  public void testAMoveBesideAnUndeletedFileWritesTheMovedNode() throws Exception {
    ExtendedNode existing = named("report.docx", mock(ExtendedNode.class));
    ExtendedNode moved = movedNode();
    folderChildren.add(existing);
    when(systemSession.getItem(DESTINATION_PATH)).thenReturn(existing);

    assertEquals(HTTPStatus.CREATED, move(null).getStatus());

    verify(moved).setProperty("exo:title", "report.docx");
    verify(existing, never()).setProperty(anyString(), anyString());
  }

  @Test
  public void testACopyOverAFileThatCannotBeReadIsKeptAndLogged() throws Exception {
    ExtendedNode copy = copyArrivingInTheSpace();
    when(systemSession.getItem(FOLDER_PATH)).thenReturn(systemFolder).thenThrow(new RepositoryException("read"));
    copyResponse = Response.status(HTTPStatus.NO_CONTENT).build();

    assertEquals(HTTPStatus.INTERNAL_ERROR, copy(null).getStatus());

    verify(copy, never()).remove();
    verify(recorder, never()).record(any());
  }

  @Test
  public void testAnUndecidedCopyWhoseDeletionFailsIsRecordedWithItsDrive() throws Exception {
    ExtendedNode copy = copyArrivingInTheSpace();
    when(arrival.getArrivalSpace(eq(SOURCE_PATH), any())).thenThrow(new RepositoryException("space"));
    doThrow(new RepositoryException("remove")).when(copy).remove();

    assertEquals(HTTPStatus.INTERNAL_ERROR, copy(null).getStatus());

    verify(recorder).record(ArrivalFailureRecord.arrival("copy1", "collaboration", "/Groups/spaces/sales", "folder1", null));
  }

  /**
   * The document is read again by its id after the restore, which reloads the
   * node the system session holds: read only before it, the node keeps the list
   * it was read with, the restore having run in another session, and the
   * put-back would compare that list with itself and write nothing. Mutant: the
   * read by id before the restore.
   */
  @Test
  public void testAVersionRestoreKeepsTheAccessListOfASpaceDocument() throws Exception {
    ExtendedNode stored = versionedSpaceDocument(null);
    Map<String, List<String>> accessList = Map.of("*:/spaces/sales", List.of("read"));
    when(guard.getAccessList(stored)).thenReturn(accessList);
    Response restored = Response.ok().build();
    doReturn(restored).when(webDavService).restoreCheckedOutVersion(any(), any(), any(), any());

    assertSame(restored, webDavService.uncheckout("repository", "collaboration" + DESTINATION_PATH, null, null));

    InOrder inOrder = inOrder(webDavService, systemSession, guard);
    inOrder.verify(webDavService).restoreCheckedOutVersion(any(), any(), any(), any());
    inOrder.verify(systemSession).getNodeByIdentifier("document1");
    inOrder.verify(guard).restoreAccessList(restoredDocument, accessList);
  }

  /**
   * The list brought back is read before the put-back, never after it: a
   * failed save leaves its pending changes readable in the session (jcr
   * SessionDataManager#commit puts them back), so a read after the failure
   * would record the put-back's list. The ERROR names the document by its id,
   * or, on the branch a refusal took, by its path. Mutants: the read after the
   * failure; the id and the path swapped.
   */
  @Test
  public void testAVersionRestoreWhosePutBackFailsIsRecorded() throws Exception {
    Logger logger = (Logger) LoggerFactory.getLogger(WebDavServiceImpl.class.getName());
    ListAppender<ILoggingEvent> errors = new ListAppender<>();
    errors.start();
    logger.addAppender(errors);
    try {
      for (String refusal : new String[] { null, DocumentSpaceGuard.ACCESS_MANAGEMENT_LIMITED }) {
        ExtendedNode stored = versionedSpaceDocument(refusal);
        Map<String, List<String>> before = Map.of("*:/spaces/sales", List.of("read"));
        Map<String, List<String>> broughtBack = Map.of("john", List.of("read", "remove"));
        Map<String, List<String>> pendingPutBack = Map.of("*:/spaces/sales", List.of("read"), "john", List.of("read"));
        when(guard.getAccessList(stored)).thenReturn(before);
        when(guard.getAccessList(restoredDocument)).thenReturn(broughtBack, pendingPutBack);
        errors.list.clear();
        doReturn(Response.ok().build()).when(webDavService).restoreCheckedOutVersion(any(), any(), any(), any());
        doThrow(new RepositoryException("put back")).when(guard).restoreAccessList(restoredDocument, before);

        Response response = webDavService.uncheckout("repository", "collaboration" + DESTINATION_PATH, null, null);

        assertEquals(String.valueOf(refusal), HTTPStatus.INTERNAL_ERROR, response.getStatus());
        verify(recorder).record(ArrivalFailureRecord.versionRestore("document1",
                                                                    "collaboration",
                                                                    "/Groups/spaces/sales",
                                                                    before,
                                                                    broughtBack));
        String error = errors.list.stream()
                                  .filter(event -> event.getLevel() == Level.ERROR)
                                  .map(ILoggingEvent::getFormattedMessage)
                                  .findFirst()
                                  .orElse("");
        assertEquals(error, refusal == null, error.contains("document1"));
        assertEquals(error, refusal != null, error.contains("collaboration" + DESTINATION_PATH));
        reset(recorder);
      }
    } finally {
      logger.detachAppender(errors);
    }
  }

  @Test
  public void testAVersionRestoreOutsideASpaceBringsBackTheVersionsList() throws Exception {
    Node document = node(DESTINATION_PATH, mock(Node.class));
    doReturn(document).when(nodeFinder).getItem("collaboration", DESTINATION_PATH, true);
    Response restored = Response.ok().build();
    doReturn(restored).when(webDavService).restoreCheckedOutVersion(any(), any(), any(), any());

    assertSame(restored, webDavService.uncheckout("repository", "collaboration" + DESTINATION_PATH, null, null));

    verify(guard, never()).restoreAccessList(any(), any());
  }

  /**
   * jcr runs a move to another workspace as a copy, which gives the node a new
   * id: the node is the one of its name that the destination folder did not
   * hold before the move. Mutant: the node looked up by its old id.
   */
  @Test
  public void testAMoveToAnotherWorkspaceWritesTheNodeItAdded() throws Exception {
    movedNode();
    ExtendedSession otherSystemSession = mock(ExtendedSession.class);
    ManageableRepository repository = (ManageableRepository) getField("repositoryService", RepositoryService.class).getCurrentRepository();
    when(repository.getSystemSession("dms-system")).thenReturn(otherSystemSession);
    List<Node> otherChildren = new java.util.ArrayList<>();
    ExtendedNode otherFolder = mock(ExtendedNode.class);
    when(otherFolder.getNodes("report.docx")).thenAnswer(invocation -> iterator(otherChildren.toArray(new Node[0])));
    when(otherSystemSession.getItem(FOLDER_PATH)).thenReturn(otherFolder);
    ExtendedNode added = named("report.docx", mock(ExtendedNode.class));
    when(added.getIdentifier()).thenReturn("added1");
    when(added.getParent()).thenReturn(otherFolder);
    when(added.isNodeType("nt:folder")).thenReturn(true);
    doAnswer(invocation -> {
      otherChildren.add(added);
      return Response.status(HTTPStatus.CREATED).build();
    }).when(webDavService).moveThroughJcr(any(), any(), any(), any(), any(), any(), any(), any(), any());

    Response response = webDavService.move("repository",
                                           REPO_PATH,
                                           "http://localhost:8080/rest/jcr/repository/dms-system" + DESTINATION_PATH,
                                           null,
                                           null,
                                           null,
                                           null,
                                           uriInfo,
                                           null);

    assertEquals(HTTPStatus.CREATED, response.getStatus());
    verify(added).setProperty("exo:title", "report.docx");
    verify(added).save();
  }

  /**
   * A move to another workspace is a copy to jcr, which no move listener sees:
   * it takes the arrival, and its node is kept when the arrival fails, never
   * deleted. Mutants: no arrival; the node deleted as a copy onto a free name.
   */
  @Test
  public void testAMoveToAnotherWorkspaceTakesTheArrivalAndKeepsItsNode() throws Exception {
    assertAMoveToAnotherWorkspaceArrives(HTTPStatus.CREATED);
  }

  /**
   * Over an existing file, jcr answers the move to another workspace 204: it
   * takes the arrival as well. Mutant: the arrival on a 201 only.
   */
  @Test
  public void testAMoveToAnotherWorkspaceOverAnExistingFileTakesTheArrival() throws Exception {
    assertAMoveToAnotherWorkspaceArrives(HTTPStatus.NO_CONTENT);
  }

  /**
   * jcr copies, then is refused the source's removal (no remove right: 500; a
   * lock: 423): the node its copy left takes the arrival, and jcr's answer is
   * kept. Mutant: the arrival on a success only.
   */
  @Test
  public void testAMoveToAnotherWorkspaceRefusedAfterItsCopyArrivesItsLeftover() throws Exception {
    assertAMoveToAnotherWorkspaceArrives(HTTPStatus.INTERNAL_ERROR);
    reset(arrival);
    assertAMoveToAnotherWorkspaceArrives(423);
    reset(arrival);
    assertAMoveToAnotherWorkspaceArrives(HTTPStatus.CONFLICT);
  }

  @Test
  public void testAMoveToAnotherWorkspaceRefusedBeforeItsCopyIsAnsweredAsJcrAnswers() throws Exception {
    movedNode();
    ExtendedSession otherSystemSession = mock(ExtendedSession.class);
    ManageableRepository repository = (ManageableRepository) getField("repositoryService", RepositoryService.class).getCurrentRepository();
    when(repository.getSystemSession("dms-system")).thenReturn(otherSystemSession);
    ExtendedNode otherFolder = mock(ExtendedNode.class);
    when(otherFolder.getNodes("report.docx")).thenAnswer(invocation -> iterator());
    when(otherSystemSession.getItem(FOLDER_PATH)).thenReturn(otherFolder);
    Response refused = Response.status(423).build();
    doReturn(refused).when(webDavService).moveThroughJcr(any(), any(), any(), any(), any(), any(), any(), any(), any());

    Response response = webDavService.move("repository",
                                           REPO_PATH,
                                           "http://localhost:8080/rest/jcr/repository/dms-system" + DESTINATION_PATH,
                                           null,
                                           null,
                                           null,
                                           null,
                                           uriInfo,
                                           null);

    assertSame(refused, response);
    verify(arrival, never()).arrive(any(), any(), any());
  }

  /**
   * jcr refuses a move of depth 0 (400), or without Overwrite onto a name its
   * source workspace holds (412), before any copy: a node of that name another
   * request adds meanwhile is not taken for a leftover. Mutant: the arrival on
   * any refusal.
   */
  @Test
  public void testAMoveToAnotherWorkspaceRefusedBeforeAnyCopyRunsNoArrival() throws Exception {
    for (Object[] refusal : new Object[][] { { "0", null, 400 }, { null, "F", 412 } }) {
      reset(arrival);
      movedNode();
      ExtendedSession otherSystemSession = mock(ExtendedSession.class);
      ManageableRepository repository = (ManageableRepository) getField("repositoryService", RepositoryService.class).getCurrentRepository();
      when(repository.getSystemSession("dms-system")).thenReturn(otherSystemSession);
      List<Node> otherChildren = new java.util.ArrayList<>();
      ExtendedNode otherFolder = mock(ExtendedNode.class);
      when(otherFolder.getNodes("report.docx")).thenAnswer(invocation -> iterator(otherChildren.toArray(new Node[0])));
      when(otherSystemSession.getItem(FOLDER_PATH)).thenReturn(otherFolder);
      ExtendedNode concurrent = named("report.docx", mock(ExtendedNode.class));
      when(concurrent.getIdentifier()).thenReturn("concurrent1");
      when(concurrent.getParent()).thenReturn(otherFolder);
      when(arrival.getArrivalSpace(any(), any())).thenReturn(space);
      ArrivalOutcome complete = mock(ArrivalOutcome.class);
      when(complete.isComplete()).thenReturn(true);
      when(arrival.arrive(any(), any(), any())).thenReturn(complete);
      int status = (Integer) refusal[2];
      doAnswer(invocation -> {
        otherChildren.add(concurrent);
        return Response.status(status).build();
      }).when(webDavService).moveThroughJcr(any(), any(), any(), any(), any(), any(), any(), any(), any());

      Response response = webDavService.move("repository",
                                             REPO_PATH,
                                             "http://localhost:8080/rest/jcr/repository/dms-system" + DESTINATION_PATH,
                                             null,
                                             null,
                                             (String) refusal[0],
                                             (String) refusal[1],
                                             uriInfo,
                                             null);

      assertEquals(status, response.getStatus());
      verify(arrival, never()).arrive(any(), any(), any());
    }
  }

  private void assertAMoveToAnotherWorkspaceArrives(int status) throws Exception {
    movedNode();
    ExtendedSession otherSystemSession = mock(ExtendedSession.class);
    ManageableRepository repository = (ManageableRepository) getField("repositoryService", RepositoryService.class).getCurrentRepository();
    when(repository.getSystemSession("dms-system")).thenReturn(otherSystemSession);
    List<Node> otherChildren = new java.util.ArrayList<>();
    ExtendedNode otherFolder = mock(ExtendedNode.class);
    when(otherFolder.getIdentifier()).thenReturn("otherFolder1");
    when(otherFolder.getNodes("report.docx")).thenAnswer(invocation -> iterator(otherChildren.toArray(new Node[0])));
    when(otherSystemSession.getItem(FOLDER_PATH)).thenReturn(otherFolder);
    ExtendedNode added = named("report.docx", mock(ExtendedNode.class));
    when(added.getIdentifier()).thenReturn("added1");
    when(added.getParent()).thenReturn(otherFolder);
    when(added.isNodeType("nt:folder")).thenReturn(true);
    when(otherSystemSession.getNodeByIdentifier("added1")).thenReturn(added);
    when(arrival.getArrivalSpace(SOURCE_PATH, otherFolder)).thenReturn(space);
    ArrivalOutcome outcome = mock(ArrivalOutcome.class);
    when(outcome.isComplete()).thenReturn(false);
    when(outcome.getFailedNodeIds()).thenReturn(List.of("added1"));
    when(arrival.arrive("dms-system", "added1", space)).thenReturn(outcome);
    doAnswer(invocation -> {
      otherChildren.add(added);
      return Response.status(status).build();
    }).when(webDavService).moveThroughJcr(any(), any(), any(), any(), any(), any(), any(), any(), any());

    Response response = webDavService.move("repository",
                                           REPO_PATH,
                                           "http://localhost:8080/rest/jcr/repository/dms-system" + DESTINATION_PATH,
                                           null,
                                           null,
                                           null,
                                           null,
                                           uriInfo,
                                           null);

    assertEquals(status == HTTPStatus.CREATED || status == HTTPStatus.NO_CONTENT ? HTTPStatus.INTERNAL_ERROR : status,
                 response.getStatus());
    verify(arrival).arrive("dms-system", "added1", space);
    verify(added, never()).remove();
  }

  /**
   * The destination's nodes of the copy's name cannot be read before the
   * copy: it is refused before anything is written, never made and left
   * unidentified. Mutant: the copy made anyway.
   */
  @Test
  public void testACopyWhoseDestinationCannotBeReadBeforeItIsRefused() throws Exception {
    copyArrivingInTheSpace();
    when(systemSession.getItem(FOLDER_PATH)).thenThrow(new RepositoryException("read"));

    Response response = copy(null);

    assertEquals(HTTPStatus.INTERNAL_ERROR, response.getStatus());
    assertEquals("The destination could not be read before adding to it", response.getEntity());
    verify(webDavService, never()).copyThroughJcr(any(), any(), any(), any(), any(), any(), any(), any(), any());
  }

  @Test
  public void testAMoveToAnotherWorkspaceWhoseDestinationCannotBeReadIsRefused() throws Exception {
    movedNode();
    ExtendedSession otherSystemSession = mock(ExtendedSession.class);
    ManageableRepository repository = (ManageableRepository) getField("repositoryService", RepositoryService.class).getCurrentRepository();
    when(repository.getSystemSession("dms-system")).thenReturn(otherSystemSession);
    when(otherSystemSession.getItem(FOLDER_PATH)).thenThrow(new RepositoryException("read"));

    Response response = webDavService.move("repository",
                                           REPO_PATH,
                                           "http://localhost:8080/rest/jcr/repository/dms-system" + DESTINATION_PATH,
                                           null,
                                           null,
                                           null,
                                           null,
                                           uriInfo,
                                           null);

    assertEquals(HTTPStatus.INTERNAL_ERROR, response.getStatus());
    verify(webDavService, never()).moveThroughJcr(any(), any(), any(), any(), any(), any(), any(), any(), any());
  }

  private Response copy(String depth) {
    return webDavService.copy("repository", REPO_PATH, DESTINATION_HEADER, null, null, depth, null, uriInfo, null);
  }

  private Response move(String depth) {
    return webDavService.move("repository", REPO_PATH, DESTINATION_HEADER, null, null, depth, null, uriInfo, null);
  }

  private void refuseSetProperty() throws Exception {
    doThrow(new AccessControlException("set_property")).when(folder).checkPermission(PermissionType.SET_PROPERTY);
  }

  private ExtendedNode copyArrivingInTheSpace() throws Exception {
    ExtendedNode copy = named("report.docx", mock(ExtendedNode.class));
    when(copy.getIdentifier()).thenReturn("copy1");
    when(copy.getParent()).thenReturn(systemFolder);
    addedByCopy.clear();
    addedByCopy.add(copy);
    when(systemSession.getNodeByIdentifier("copy1")).thenReturn(copy);
    when(arrival.getArrivalSpace(SOURCE_PATH, systemFolder)).thenReturn(space);
    return copy;
  }

  private void failArrival() {
    ArrivalOutcome outcome = mock(ArrivalOutcome.class);
    when(outcome.isComplete()).thenReturn(false);
    when(outcome.getFailedNodeIds()).thenReturn(List.of("child1"));
    when(arrival.arrive("collaboration", "copy1", space)).thenReturn(outcome);
  }

  private ExtendedNode versionedSpaceDocument(String refusal) throws Exception {
    Node document = node(DESTINATION_PATH, mock(Node.class));
    doReturn(document).when(nodeFinder).getItem("collaboration", DESTINATION_PATH, true);
    when(guard.getAccessListChangeRefusal(document, "john", null)).thenReturn(refusal);
    when(guard.getDocumentSpace(document)).thenReturn(space);
    ExtendedNode stored = mock(ExtendedNode.class);
    when(stored.getIdentifier()).thenReturn("document1");
    when(stored.getSession()).thenReturn(systemSession);
    when(systemSession.getItem(DESTINATION_PATH)).thenReturn(stored);
    restoredDocument = mock(ExtendedNode.class);
    when(systemSession.getNodeByIdentifier("document1")).thenReturn(restoredDocument);
    return stored;
  }

  private static ExtendedNode named(String name, ExtendedNode node) throws Exception {
    when(node.getName()).thenReturn(name);
    return node;
  }

  /**
   * The node a MOVE moves: read by its id before the move, and found by that
   * id after it, never by the destination path
   */
  private ExtendedNode movedNode() throws Exception {
    ExtendedNode source = mock(ExtendedNode.class);
    when(source.getIdentifier()).thenReturn("moved1");
    when(systemSession.getItem(SOURCE_PATH)).thenReturn(source);
    ExtendedNode moved = named("report.docx", mock(ExtendedNode.class));
    when(moved.isNodeType("nt:folder")).thenReturn(true);
    when(systemSession.getNodeByIdentifier("moved1")).thenReturn(moved);
    return moved;
  }

  private static NodeIterator iterator(Node... nodes) {
    java.util.Iterator<Node> iterator = List.of(nodes).iterator();
    return new NodeIterator() {
      private long position;

      @Override
      public Node nextNode() {
        position++;
        return iterator.next();
      }

      @Override
      public void skip(long count) {
        for (long i = 0; i < count; i++) {
          nextNode();
        }
      }

      @Override
      public long getSize() {
        return nodes.length;
      }

      @Override
      public long getPosition() {
        return position;
      }

      @Override
      public boolean hasNext() {
        return iterator.hasNext();
      }

      @Override
      public Object next() {
        return nextNode();
      }
    };
  }

  private static Node node(String path, Node node) throws Exception {
    Session session = mock(Session.class);
    Workspace workspace = mock(Workspace.class);
    when(workspace.getName()).thenReturn("collaboration");
    when(session.getWorkspace()).thenReturn(workspace);
    when(node.getSession()).thenReturn(session);
    when(node.getPath()).thenReturn(path);
    return node;
  }

  private <T> T getField(String name, Class<T> type) throws Exception {
    Field field = WebDavServiceImpl.class.getDeclaredField(name);
    field.setAccessible(true);
    return type.cast(field.get(webDavService));
  }

  private void setField(String name, Object value) throws Exception {
    Field field = WebDavServiceImpl.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(webDavService, value);
  }

}
