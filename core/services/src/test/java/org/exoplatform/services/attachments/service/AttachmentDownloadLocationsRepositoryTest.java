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
package org.exoplatform.services.attachments.service;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.List;

import javax.jcr.Node;
import javax.jcr.RepositoryException;

import org.mockito.MockedStatic;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.services.attachments.model.ActivityFileAttachment;
import org.exoplatform.services.attachments.model.ActivityFilesDownloadResource;
import org.exoplatform.services.attachments.storage.AttachmentStorage;
import org.exoplatform.services.cms.documents.DocumentService;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.BaseWCMTestCase;
import org.exoplatform.services.wcm.core.NodeLocation;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;

import io.meeds.social.space.security.SpaceSecurityAudit;

/**
 * Under "Keep documents inside the space", an activity's download resolves each
 * file as its archive reads it, by id first, then by path, and is refused when
 * one of them lies in such a space; the archive is built from the nodes so
 * resolved, each decided again when the download is fetched (EXO-93225, row
 * #24). Pinned on the repository, through the archive's own lookup.
 */
public class AttachmentDownloadLocationsRepositoryTest extends BaseWCMTestCase {

  private static final String   DRIVE    = "/Groups/spaces/keptdownload";

  private static final String   PERSONAL = "/Users/keptdownloadUser";

  private boolean               groupsCreated;

  private boolean               usersCreated;

  private AttachmentServiceImpl attachmentService;

  private DocumentSpaceGuard    guard;

  private Space                 space;

  private String                protectedId;

  private String                readableId;

  @Override
  public void setUp() throws Exception {
    super.setUp();
    applySystemSession();
    Node root = session.getRootNode();
    groupsCreated = !root.hasNode("Groups");
    Node groups = groupsCreated ? root.addNode("Groups", "nt:unstructured") : root.getNode("Groups");
    Node spaces = groups.hasNode("spaces") ? groups.getNode("spaces") : groups.addNode("spaces", "nt:unstructured");
    Node drive = spaces.addNode("keptdownload", "nt:folder");
    usersCreated = !root.hasNode("Users");
    Node users = usersCreated ? root.addNode("Users", "nt:unstructured") : root.getNode("Users");
    Node personal = users.addNode("keptdownloadUser", "nt:folder");
    protectedId = ((ExtendedNode) addFile(drive, "report.docx")).getIdentifier();
    readableId = ((ExtendedNode) addFile(personal, "notes.docx")).getIdentifier();
    session.save();

    space = new Space();
    space.setId(9L);
    guard = spy(DocumentSpaceGuard.getInstance());
    doAnswer(invocation -> {
      String path = invocation.getArgument(0);
      return path != null && path.startsWith(DRIVE + "/") ? space : null;
    }).when(guard).getPathSpace(any());
    doReturn(true).when(guard).isDocumentsKeptInside(space);
    attachmentService = spy(new AttachmentServiceImpl(mock(AttachmentStorage.class),
                                                      repositoryService,
                                                      sessionProviderService_,
                                                      mock(DocumentService.class),
                                                      mock(IdentityManager.class),
                                                      mock(ManageDriveService.class),
                                                      mock(NodeHierarchyCreator.class),
                                                      mock(NodeFinder.class),
                                                      container.getComponentInstanceOfType(LinkManager.class)));
    doReturn(guard).when(attachmentService).getDocumentSpaceGuard();
    applyUserSession("john", "gtn", COLLABORATION_WS);
  }

  @Override
  public void tearDown() throws Exception {
    applySystemSession();
    session.refresh(false);
    session.getRootNode().getNode("Groups/spaces/keptdownload").remove();
    session.getRootNode().getNode("Users/keptdownloadUser").remove();
    if (groupsCreated) {
      session.getRootNode().getNode("Groups").remove();
    }
    if (usersCreated) {
      session.getRootNode().getNode("Users").remove();
    }
    session.save();
    super.tearDown();
  }

  /**
   * The id of a document of the space sent with the path of a file the user
   * reads is refused, nobody exempt, a platform administrator included: the
   * archive would read the id. Mutant: the entries
   * decided by their path.
   */
  public void testAProtectedIdSentWithAReadablePathIsRefused() throws Exception {
    List<ActivityFileAttachment> download = List.of(file(protectedId, PERSONAL + "/notes.docx"));
    Identity administrator = new Identity("root", List.of(new MembershipEntry("/platform/administrators", "*")));
    try {
      for (Identity identity : List.of(new Identity("john"), administrator)) {
        ConversationState.setCurrent(new ConversationState(identity));
        DocumentKeptInsideRefusedException refusal = assertThrows(DocumentKeptInsideRefusedException.class,
                                                                  () -> attachmentService.getDownloadLocations(download));
        assertEquals(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD, refusal.getMessageCode());
        assertEquals(9L, refusal.getSpaceId());
        assertEquals(protectedId, refusal.getDocumentId());
      }
    } finally {
      ConversationState.setCurrent(null);
    }
  }

  /**
   * The readable id sent with the path of a document of the space is served
   * from the node the id names, by that node's own path, so the archive reads
   * what was decided; an id that names nothing falls back to the path, and a
   * file the user reads neither way is left out. Mutants: the location built
   * from the entry's path, or carrying the entry's id.
   */
  public void testTheArchiveReadsTheNodesDecided() throws Exception {
    NodeLocation[] locations = attachmentService.getDownloadLocations(List.of(file(readableId, DRIVE + "/report.docx"),
                                                                              file("missing-id", PERSONAL + "/notes.docx"),
                                                                              file("missing-id", PERSONAL + "/missing.docx")));

    assertEquals(2, locations.length);
    for (NodeLocation location : locations) {
      assertEquals(PERSONAL + "/notes.docx", location.getPath());
      assertEquals(COLLABORATION_WS, location.getWorkspace());
      assertNull(location.getUUID());
    }
  }

  /**
   * A file in the trash keeps its id: a download naming it leaves it out for a
   * user the trash hides it from, and for a request with no identity, as the
   * content download answers it not found; a platform administrator is served
   * it. The shared test fails closed on a node it cannot test
   * (UtilsHiddenInTrashTest). Mutants: the trash test removed (the trashed
   * file archived), the trash read without the identity (the administrator
   * refused).
   */
  public void testAFileInTheTrashIsLeftOutButForAnAdministrator() throws Exception {
    applySystemSession();
    Node trashHome = session.getRootNode().hasNode("Trash") ? null : session.getRootNode().addNode("Trash", "nt:folder");
    // the trash moves the file through the workspace, which reads only saved nodes
    session.save();
    Node trashed = (Node) session.getItem(PERSONAL + "/notes.docx");
    TrashService trashService = container.getComponentInstanceOfType(TrashService.class);
    trashService.moveToTrash(trashed, sessionProvider, 0);
    session.save();
    List<ActivityFileAttachment> download = List.of(file(readableId, PERSONAL + "/notes.docx"));
    applyUserSession("john", "gtn", COLLABORATION_WS);
    try {
      ConversationState.setCurrent(new ConversationState(new Identity("john")));
      assertThrows(ObjectNotFoundException.class, () -> attachmentService.getDownloadLocations(download));

      ConversationState.setCurrent(null);
      assertThrows(ObjectNotFoundException.class, () -> attachmentService.getDownloadLocations(download));

      ConversationState.setCurrent(new ConversationState(new Identity("root",
                                                                      List.of(new MembershipEntry("/platform/administrators",
                                                                                                  "*")))));
      NodeLocation[] locations = attachmentService.getDownloadLocations(download);
      assertEquals(1, locations.length);
      assertEquals(trashService.getTrashHomeNode().getPath() + "/notes.docx", locations[0].getPath());
    } finally {
      ConversationState.setCurrent(null);
      applySystemSession();
      session.refresh(false);
      session.getNodeByUUID(readableId).remove();
      if (trashHome != null) {
        session.getRootNode().getNode("Trash").remove();
      }
      session.save();
    }
  }

  /**
   * A download asked for while the space leaves its documents free is decided
   * again when it is fetched: once the space keeps its documents inside, the
   * fetch of one of its files, or of an archive holding one, is refused before
   * any file is read and logged ACTION_REFUSED with the REST channel, nobody
   * exempt, a platform administrator included. Mutants: the fetch reading its
   * locations undecided; the refusal not logged.
   */
  public void testADownloadIsRefusedAtItsFetchOnceTheSpaceKeepsItsDocumentsInside() throws Exception {
    doReturn(false).when(guard).isDocumentsKeptInside(space);
    NodeLocation[] single = attachmentService.getDownloadLocations(List.of(file(protectedId, DRIVE + "/report.docx")));
    NodeLocation[] archive = attachmentService.getDownloadLocations(List.of(file(readableId, PERSONAL + "/notes.docx"),
                                                                            file(protectedId, DRIVE + "/report.docx")));
    doReturn(true).when(guard).isDocumentsKeptInside(space);

    Identity administrator = new Identity("root", List.of(new MembershipEntry("/platform/administrators", "*")));
    try (MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      for (Identity identity : List.of(new Identity("john"), administrator)) {
        ConversationState.setCurrent(new ConversationState(identity));
        for (NodeLocation[] locations : List.of(single, archive)) {
          IOException failure = assertThrows(IOException.class, () -> fetch(locations));
          DocumentKeptInsideRefusedException refusal = (DocumentKeptInsideRefusedException) failure.getCause();
          assertEquals(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD, refusal.getMessageCode());
          assertEquals(9L, refusal.getSpaceId());
          assertEquals(protectedId, refusal.getDocumentId());
        }
        audit.verify(() -> SpaceSecurityAudit.actionRefused(9L, protectedId, "download", identity.getUserId(), "REST"),
                     times(2));
      }
    } finally {
      ConversationState.setCurrent(null);
    }
  }

  /**
   * While the space still leaves its documents free, the fetch serves the file
   * decided. Mutant: the fetch refusing whatever the setting.
   */
  public void testADownloadIsServedAtItsFetchWhileTheSpaceLeavesItsDocumentsFree() throws Exception {
    doReturn(false).when(guard).isDocumentsKeptInside(space);
    NodeLocation[] locations = attachmentService.getDownloadLocations(List.of(file(protectedId, DRIVE + "/report.docx")));

    try (InputStream content = fetch(locations)) {
      assertEquals("report.docx", new String(content.readAllBytes(), StandardCharsets.UTF_8));
    }
  }

  /**
   * A fetch whose file's space cannot be read is refused, nothing served: the
   * re-check fails closed. Mutant: the read failure served.
   */
  public void testAFetchWhoseSpaceCannotBeReadIsRefused() throws Exception {
    doReturn(false).when(guard).isDocumentsKeptInside(space);
    NodeLocation[] locations = attachmentService.getDownloadLocations(List.of(file(protectedId, DRIVE + "/report.docx")));
    RepositoryException unreadable = new RepositoryException("the space cannot be read");
    doThrow(unreadable).when(guard).getKeptInsideSpace(any(), any());

    IOException failure = assertThrows(IOException.class, () -> fetch(locations));
    assertSame(unreadable, failure.getCause());
  }

  /**
   * A file the user no longer reads when the download is fetched is left out,
   * as the POST leaves it out, and a download left with no file fails with an
   * IOException, never a NullPointerException. Mutants: the file gone kept as
   * a null node; no check that a file is left.
   */
  public void testAFetchWithNoFileLeftFails() throws Exception {
    // built at the POST, as AttachmentsRestService#getDownloadLink builds it, before the file goes
    ActivityFilesDownloadResource download = download(attachmentService.getDownloadLocations(List.of(file(readableId,
                                                                                                          PERSONAL + "/notes.docx"))));
    applySystemSession();
    session.getNodeByUUID(readableId).remove();
    session.save();
    applyUserSession("john", "gtn", COLLABORATION_WS);

    IOException failure = assertThrows(IOException.class, download::getInputStream);
    assertNull(failure.getCause());
  }

  public void testADownloadOfNothingTheUserReadsIsNotFound() {
    assertThrows(ObjectNotFoundException.class,
                 () -> attachmentService.getDownloadLocations(List.of(file("missing-id", PERSONAL + "/missing.docx"))));
  }

  private InputStream fetch(NodeLocation[] locations) throws IOException {
    return download(locations).getInputStream();
  }

  private ActivityFilesDownloadResource download(NodeLocation[] locations) {
    return new ActivityFilesDownloadResource(locations) {
      @Override
      protected DocumentSpaceGuard getDocumentSpaceGuard() {
        return guard;
      }
    };
  }

  private ActivityFileAttachment file(String id, String path) {
    ActivityFileAttachment file = new ActivityFileAttachment();
    file.setRepository(REPO_NAME);
    file.setWorkspace(COLLABORATION_WS);
    file.setId(id);
    file.setDocPath(path);
    return file;
  }

  private static Node addFile(Node folder, String name) throws Exception {
    Node file = folder.addNode(name, "nt:file");
    file.addMixin("mix:referenceable");
    Node resource = file.addNode("jcr:content", "nt:resource");
    resource.setProperty("jcr:mimeType", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    resource.setProperty("jcr:lastModified", Calendar.getInstance());
    resource.setProperty("jcr:data", new ByteArrayInputStream(name.getBytes(StandardCharsets.UTF_8)));
    return file;
  }
}
