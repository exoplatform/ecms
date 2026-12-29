/*
 * Copyright (C) 2021 eXo Platform SAS.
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
package org.exoplatform.services.attachments.storage;

import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.model.AttachmentContextEntity;
import org.exoplatform.services.attachments.model.AttachmentLink;

import javax.jcr.Session;
import java.util.Collection;
import java.util.List;

public interface AttachmentStorage {
  void linkAttachmentToEntity(long entityId, String entityType, String attachmentsId);

  /**
   * @param entityId entity id
   * @param entityType entity type
   * @return the attachments linked to the entity, as the current user sees
   *         them: one the user can't read carries only its identifier; a
   *         missing, trashed or quarantined node, one the user's session no
   *         longer finds, or one whose shortcut target or content is gone, is
   *         left out; a shortcut listed with its original, or two shortcuts to
   *         the same target, are listed once
   * @throws Exception when any other error prevents building an attachment
   */
  List<Attachment> getAttachmentsByEntity(long entityId, String entityType) throws Exception;

  Attachment getAttachmentItemByEntity(long entityId, String entityType, String attachmentId) throws Exception;

  void deleteAllEntityAttachments(AttachmentContextEntity attachmentContextEntity);

  void deleteAttachmentItemByIdByEntity(long entityId, String entityType, String attachmentId);

  /**
   * @param entityId the entity's identifier
   * @param entityType the entity's type, whatever its case
   * @return the entity's links as they are committed, the newest first
   */
  List<AttachmentLink> getEntityLinks(long entityId, String entityType);

  /**
   * Links a file to an entity, committed apart from the caller's transaction; a
   * link already there is left as it is.
   *
   * @param entityId the entity's identifier
   * @param entityType the entity's type, whatever its case
   * @param attachmentId the file's identifier
   */
  void addEntityLink(long entityId, String entityType, String attachmentId);

  /**
   * Removes the link of a file to an entity, if it is there, committed apart
   * from the caller's transaction.
   *
   * @param entityId the entity's identifier
   * @param entityType the entity's type, whatever its case
   * @param attachmentId the file's identifier
   */
  void removeEntityLink(long entityId, String entityType, String attachmentId);

  /**
   * Puts a file in another's place on an entity, in one transaction apart from
   * the caller's.
   *
   * @param entityId the entity's identifier
   * @param entityType the entity's type, whatever its case
   * @param formerAttachmentId the identifier of the file replaced
   * @param attachmentId the identifier of the file that takes its place
   * @param shortcutIds the identifiers of the shortcuts whose links go too
   * @return false when the former link is gone, nothing being written
   */
  boolean replaceEntityLink(long entityId,
                            String entityType,
                            String formerAttachmentId,
                            String attachmentId,
                            Collection<String> shortcutIds);

}
