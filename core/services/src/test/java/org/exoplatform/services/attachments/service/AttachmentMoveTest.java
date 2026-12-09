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
package org.exoplatform.services.attachments.service;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.security.AccessControlException;

import javax.jcr.AccessDeniedException;
import javax.jcr.Node;
import javax.jcr.Session;
import javax.jcr.UnsupportedRepositoryOperationException;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.services.attachments.storage.AttachmentStorage;
import org.exoplatform.services.attachments.utils.Utils;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;

import io.meeds.social.space.security.exception.SpaceSecurityRefusedException;

/**
 * Pins the attachments move into a folder: it adds to the folder only when the
 * user may add a node and set its properties there, before anything moves, as
 * every other addition does once the owner rule no longer gives set_property;
 * and it reads the attachment by its identifier, so a shortcut moves as its
 * link node.
 */
public class AttachmentMoveTest {

  private static final String   ATTACHMENT_ID = "link1";

  private AttachmentServiceImpl attachmentService;

  private Session               session;

  private Node                  attachment;

  private ExtendedNode          destination;

  private MockedStatic<Utils>   utils;

  private DocumentSpaceGuard    guard;

  @Before
  public void setUp() throws Exception {
    attachmentService = spy(new AttachmentServiceImpl(mock(AttachmentStorage.class),
                                                      null,
                                                      null,
                                                      null,
                                                      null,
                                                      null,
                                                      null,
                                                      null,
                                                      null));
    doReturn(true).when(attachmentService).canEdit(1L, "task", 2L, ATTACHMENT_ID);
    guard = mock(DocumentSpaceGuard.class);
    doReturn(guard).when(attachmentService).getDocumentSpaceGuard();
    session = mock(Session.class, withSettings().extraInterfaces(ExtendedSession.class));
    attachment = mock(Node.class);
    when(attachment.getName()).thenReturn("shortcut.docx");
    when(attachment.getPath()).thenReturn("/Users/j___/jo___/joh___/john/Private/shortcut.docx");
    when(((ExtendedSession) session).getNodeByIdentifier(ATTACHMENT_ID)).thenReturn(attachment);
    when(session.getNodeByUUID(ATTACHMENT_ID)).thenThrow(new UnsupportedRepositoryOperationException("not referenceable"));
    destination = mock(ExtendedNode.class);
    when(destination.getPath()).thenReturn("/Groups/spaces/sales/Documents/folder");
    utils = mockStatic(Utils.class);
    utils.when(() -> Utils.getSession(any(), any())).thenReturn(session);
    utils.when(() -> Utils.getParentFolderNode(eq(session), any(), any(), any(), eq("sales"), eq("folder")))
         .thenReturn(destination);
  }

  @After
  public void tearDown() {
    utils.close();
  }

  @Test
  public void testAMoveIntoAFolderGivingAddNodeAloneIsRefusedBeforeAnythingMoves() throws Exception {
    doThrow(new AccessControlException("set_property")).when(destination).checkPermission(PermissionType.SET_PROPERTY);

    assertRefused();
  }

  @Test
  public void testAMoveIntoAFolderGivingSetPropertyAloneIsRefusedBeforeAnythingMoves() throws Exception {
    doThrow(new AccessControlException("add_node")).when(destination).checkPermission(PermissionType.ADD_NODE);

    assertRefused();
  }

  @Test
  public void testAShortcutMovesAsItsLinkNodeIntoAFolderGivingBoth() throws Exception {
    try {
      attachmentService.moveAttachmentToNewPath(1L, ATTACHMENT_ID, "sales", "folder", "task", 2L);
    } catch (IllegalStateException e) {
      // the moved attachment is read back through mocks that build no attachment
    }

    verify(session).move("/Users/j___/jo___/joh___/john/Private/shortcut.docx",
                         "/Groups/spaces/sales/Documents/folder/shortcut.docx");
    verify(session).save();
    verify(guard).checkCanLeaveSpace(attachment, destination, DocumentSpaceGuard.MOVE_ATTACHMENT_ACTION);
  }

  /**
   * "Keep documents inside the space" decides on the destination folder the
   * drive and path resolve to, and its refusal reaches the caller as it is,
   * before anything moves
   */
  @Test
  public void testAMoveTakingADocumentOutOfItsSpaceIsRefusedBeforeAnythingMoves() throws Exception {
    DocumentKeptInsideRefusedException refusal = new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_COPY_MOVE_SHORTCUT,
                                                                                         5L,
                                                                                         ATTACHMENT_ID,
                                                                                         DocumentSpaceGuard.MOVE_ATTACHMENT_ACTION);
    doThrow(refusal).when(guard).checkCanLeaveSpace(attachment, destination, DocumentSpaceGuard.MOVE_ATTACHMENT_ACTION);

    assertSame(refusal,
               assertThrows(DocumentKeptInsideRefusedException.class,
                            () -> attachmentService.moveAttachmentToNewPath(1L, ATTACHMENT_ID, "sales", "folder", "task", 2L)));
    verify(session, never()).move(anyString(), anyString());
    verify(session, never()).save();
  }

  /**
   * Any refusal of a space's security settings reaches the caller as it is,
   * never wrapped by the move's catch-all. Today no rule but "Keep documents
   * inside the space" refuses inside the move: this pin holds the service's
   * contract (note 55892 §4.2, the social refusal type) for the next one.
   */
  @Test
  public void testAnyRefusalOfTheSpaceSettingsReachesTheCallerAsItIs() throws Exception {
    SpaceSecurityRefusedException refusal = new SpaceSecurityRefusedException("documents.space.keptInside.attach");
    // another rule of the space's settings, refusing inside the move as the kept-inside one does
    doAnswer(invocation -> {
      throw refusal;
    }).when(guard).checkCanLeaveSpace(attachment, destination, DocumentSpaceGuard.MOVE_ATTACHMENT_ACTION);

    assertSame(refusal,
               assertThrows(SpaceSecurityRefusedException.class,
                            () -> attachmentService.moveAttachmentToNewPath(1L, ATTACHMENT_ID, "sales", "folder", "task", 2L)));
    verify(session, never()).move(anyString(), anyString());
  }

  private void assertRefused() throws Exception {
    try {
      attachmentService.moveAttachmentToNewPath(1L, ATTACHMENT_ID, "sales", "folder", "task", 2L);
      fail("The move must be refused");
    } catch (IllegalStateException e) {
      assertTrue(String.valueOf(e.getCause()), e.getCause() instanceof AccessDeniedException);
    }
    verify(session, never()).move(anyString(), anyString());
    verify(session, never()).save();
  }

}
