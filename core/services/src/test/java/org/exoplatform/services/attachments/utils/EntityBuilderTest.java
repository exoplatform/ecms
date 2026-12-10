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
package org.exoplatform.services.attachments.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import javax.jcr.AccessDeniedException;

import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.ecm.utils.permission.PermissionUtil;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.rest.model.AttachmentEntity;
import org.exoplatform.services.cms.documents.DocumentService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.cms.mimetype.DMSMimeTypeResolver;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.impl.core.NodeImpl;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.social.core.manager.IdentityManager;

public class EntityBuilderTest {

  private static final String   WORKSPACE         = "collaboration";

  private final RepositoryService repositoryService = mock(RepositoryService.class);

  private final DocumentService   documentService   = mock(DocumentService.class);

  private final LinkManager       linkManager       = mock(LinkManager.class);

  private final ExtendedSession   session           = mock(ExtendedSession.class);

  /**
   * A symlink the user can read, one in a folder whose ACL grants them read,
   * whose target they can't read: the attachment is private to them, and the
   * rest of the entity's attachments can still be listed. Mutant: without the
   * guard the {@link AccessDeniedException} escapes and the whole list fails.
   */
  @Test
  public void symlinkWithUnreadableTargetIsAPrivateAttachment() throws Exception {
    NodeImpl linkNode = mock(NodeImpl.class);
    when(session.getNodeByIdentifier("link-id")).thenReturn(linkNode);
    when(linkManager.isLink(linkNode)).thenReturn(true);
    when(linkManager.getTarget(linkNode)).thenThrow(new AccessDeniedException("Access denied for requester"));

    Attachment attachment = EntityBuilder.fromAttachmentNode(repositoryService,
                                                             documentService,
                                                             linkManager,
                                                             WORKSPACE,
                                                             session,
                                                             "link-id");

    assertPrivate(attachment, "link-id");
  }

  /**
   * A node the user can't read at all, the case the builder already handled
   */
  @Test
  public void unreadableNodeIsAPrivateAttachment() throws Exception {
    when(session.getNodeByIdentifier("file-id")).thenThrow(new AccessDeniedException("Access denied for requester"));

    Attachment attachment = EntityBuilder.fromAttachmentNode(repositoryService,
                                                             documentService,
                                                             linkManager,
                                                             WORKSPACE,
                                                             session,
                                                             "file-id");

    assertPrivate(attachment, "file-id");
  }

  /**
   * A file shared with a user reaches them as a link in their drive, and their
   * favorite holds the link's identifier: the attachment keeps it as its id and
   * gives the shared document's as sourceID, which the editor and the preview
   * open. Mutant: without it the editor gets the link, which it refuses as not
   * being a file.
   */
  @Test
  public void symlinkAttachmentCarriesItsTargetAsSourceID() throws Exception {
    NodeImpl linkNode = mockDocumentNode("link-id", "/Users/r___/ro___/roo___/root/Private/Documents/Shared/report.docx");
    NodeImpl targetNode = mockDocumentNode("target-id", "/Users/j___/jo___/joh___/john/Private/Documents/report.docx");
    when(session.getNodeByIdentifier("link-id")).thenReturn(linkNode);
    when(linkManager.isLink(linkNode)).thenReturn(true);
    when(linkManager.getTarget(linkNode)).thenReturn(targetNode);

    Attachment attachment = buildAttachment("link-id");

    assertEquals("link-id", attachment.getId());
    assertEquals("target-id", attachment.getSourceID());
  }

  /**
   * A document that is not a link is opened by its own identifier. Mutant:
   * setting sourceID whatever the node gives a document its own id twice.
   */
  @Test
  public void documentAttachmentHasNoSourceID() throws Exception {
    NodeImpl fileNode = mockDocumentNode("file-id", "/Users/j___/jo___/joh___/john/Private/Documents/report.docx");
    when(session.getNodeByIdentifier("file-id")).thenReturn(fileNode);

    Attachment attachment = buildAttachment("file-id");

    assertEquals("file-id", attachment.getId());
    assertNull(attachment.getSourceID());
  }

  /**
   * The favorites drawer reads the attachment through GET /attachments/{id},
   * which answers this REST entity, not the attachment itself. Mutant: the
   * entity built without it drops the sourceID before the response goes out.
   */
  @Test
  public void restEntityKeepsTheSourceIDOfALink() {
    Attachment attachment = new Attachment();
    attachment.setId("link-id");
    attachment.setSourceID("target-id");

    AttachmentEntity attachmentEntity = EntityBuilder.fromAttachment(mock(IdentityManager.class), attachment);

    assertEquals("link-id", attachmentEntity.getId());
    assertEquals("target-id", attachmentEntity.getSourceID());
  }

  /**
   * A clone of an attachment keeps its sourceID, and keeps it apart from the
   * other String fields its all-args constructor takes by position. Mutants: the
   * clone passing null or the version in the sourceID's place, or the sourceID
   * in another field's place.
   */
  @Test
  public void clonedAttachmentKeepsItsSourceID() {
    Attachment attachment = new Attachment();
    attachment.setDownloadUrl("download-url");
    attachment.setOpenUrl("open-url");
    attachment.setVersion("version");
    attachment.setSourceID("target-id");

    Attachment clone = attachment.clone();

    assertEquals(attachment, clone);
    assertEquals("download-url", clone.getDownloadUrl());
    assertEquals("open-url", clone.getOpenUrl());
    assertEquals("version", clone.getVersion());
    assertEquals("target-id", clone.getSourceID());
  }

  /**
   * A clone of the REST entity keeps its sourceID, and keeps it apart from the
   * other String fields its all-args constructor takes by position. Mutants: the
   * clone passing null or the version in the sourceID's place, or the sourceID
   * in another field's place.
   */
  @Test
  public void clonedRestEntityKeepsItsSourceID() {
    AttachmentEntity attachmentEntity = new AttachmentEntity();
    attachmentEntity.setDownloadUrl("download-url");
    attachmentEntity.setOpenUrl("open-url");
    attachmentEntity.setVersion("version");
    attachmentEntity.setSourceID("target-id");

    AttachmentEntity clone = attachmentEntity.clone();

    assertEquals(attachmentEntity, clone);
    assertEquals("download-url", clone.getDownloadUrl());
    assertEquals("open-url", clone.getOpenUrl());
    assertEquals("version", clone.getVersion());
    assertEquals("target-id", clone.getSourceID());
  }

  private Attachment buildAttachment(String attachmentId) throws Exception {
    RepositoryService repositories = mock(RepositoryService.class, RETURNS_DEEP_STUBS);
    when(repositories.getCurrentRepository().getConfiguration().getName()).thenReturn("repository");
    try (MockedStatic<WCMCoreUtils> wcmCoreUtils = mockStatic(WCMCoreUtils.class);
        MockedStatic<DMSMimeTypeResolver> mimeTypeResolver = mockStatic(DMSMimeTypeResolver.class);
        MockedStatic<PermissionUtil> permissionUtil = mockStatic(PermissionUtil.class)) {
      wcmCoreUtils.when(WCMCoreUtils::getRestContextName).thenReturn("rest");
      mimeTypeResolver.when(DMSMimeTypeResolver::getInstance).thenReturn(mock(DMSMimeTypeResolver.class));
      return EntityBuilder.fromAttachmentNode(repositories, documentService, linkManager, WORKSPACE, session, attachmentId);
    }
  }

  private static NodeImpl mockDocumentNode(String identifier, String path) throws Exception {
    NodeImpl node = mock(NodeImpl.class, RETURNS_DEEP_STUBS);
    when(node.getIdentifier()).thenReturn(identifier);
    when(node.getPath()).thenReturn(path);
    when(node.hasProperty(anyString())).thenReturn(false);
    when(node.getNode("jcr:content").getProperty("jcr:data").getLength()).thenReturn(10L);
    return node;
  }

  private static void assertPrivate(Attachment attachment, String attachmentId) {
    assertNotNull(attachment);
    assertEquals(attachmentId, attachment.getId());
    assertNull(attachment.getTitle());
    assertNull(attachment.getPath());
    assertNull(attachment.getSourceID());
    assertNotNull(attachment.getAcl());
    assertFalse(attachment.getAcl().isCanAccess());
  }
}
