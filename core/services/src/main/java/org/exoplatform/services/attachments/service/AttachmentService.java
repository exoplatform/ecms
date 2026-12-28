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
package org.exoplatform.services.attachments.service;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.model.AttachmentLink;
import org.exoplatform.services.security.Identity;

import java.util.Collection;
import java.util.List;

public interface AttachmentService {

  /**
   * Retrieve the list of attachments linked to the given entity.
   *
   * @param userIdentityId user
   *          {@link org.exoplatform.social.core.identity.model.Identity}
   *          identifier
   * @param entityId entity id
   * @param entityType entity type
   * @return {@link List} of {@link Attachment} accessible to user
   * @throws IllegalAccessException when user is not allowed to access the entity
   */
  List<Attachment> getAttachmentsByEntity(long userIdentityId, long entityId, String entityType) throws IllegalAccessException;

  /**
   * Retrieve an attachment with its jcr uuid linked to the given entity.
   *
   * @param entityType entity type
   * @param entityId entity id
   * @param attachmentId attachment jcr uuid
   * @param userIdentityId user
   *          {@link org.exoplatform.social.core.identity.model.Identity}
   *          identifier
   * @return the {@link Attachment} linked to the given entity
   * @throws IllegalStateException when user is not allowed to access the entity
   */
  Attachment getAttachmentByIdByEntity(String entityType,
                                       long entityId,
                                       String attachmentId,
                                       long userIdentityId) throws IllegalStateException;

  /**
   * Get an attachment with its jcr uuid
   * 
   * @param attachmentId attachment jcr uuid
   * @return {@link Attachment}
   */
  Attachment getAttachmentById(String attachmentId) throws ObjectNotFoundException;

  /**
   * link an attachment with its jcr uuid to a given entity.
   *
   * @param userIdentityId user
   *          {@link org.exoplatform.social.core.identity.model.Identity}
   *          identifier
   * @param entityId entity id
   * @param entityType entity type
   * @param attachmentId attachment jcr uuid to be linked
   * @return the linked {@link Attachment}
   * @throws IllegalAccessException when user is not allowed to edit the entity
   * @throws ObjectNotFoundException when the attachment does not exist or the user can't read it
   */
  Attachment linkAttachmentToEntity(long userIdentityId,
                                    long entityId,
                                    String entityType,
                                    String attachmentId) throws IllegalAccessException, ObjectNotFoundException;

  /**
   * update an existing list of attachment ids linked to a given entity.
   * 
   * @param userIdentityId user
   *          {@link org.exoplatform.social.core.identity.model.Identity}
   *          identifier
   * @param entityId entity id
   * @param entityType entity type
   * @param attachmentIds list of {@link Attachment} jcr uuid.
   * @throws ObjectNotFoundException when the attachment identified by its jcr
   *           uuid is not found
   * @throws IllegalAccessException when user is not allowed to access the entity
   */
  void updateEntityAttachments(long userIdentityId,
                               long entityId,
                               String entityType,
                               List<String> attachmentIds) throws ObjectNotFoundException, IllegalAccessException;

  /**
   * Delete all attachments linked to a given entity.
   * 
   * @param userIdentityId user
   *          {@link org.exoplatform.social.core.identity.model.Identity}
   *          identifier
   * @param entityId entity id
   * @param entityType entity type
   * @throws ObjectNotFoundException when the attachment identified by its jcr
   *           uuid is not found
   * @throws IllegalAccessException when user is not allowed to access the entity
   */
  void deleteAllEntityAttachments(long userIdentityId, long entityId, String entityType) throws ObjectNotFoundException,
                                                                                         IllegalAccessException;

  /**
   * Delete an attachment with its jcr uuid linked to a given entity.
   * 
   * @param userIdentityId user
   *          {@link org.exoplatform.social.core.identity.model.Identity}
   *          identifier
   * @param entityId entity id
   * @param entityType entity type
   * @param attachmentId attachment jcr uuid
   * @throws ObjectNotFoundException when the attachment identified by its jcr
   *           uuid is not found
   * @throws IllegalAccessException when user is not allowed to access the entity
   */
  void deleteAttachmentItemById(long userIdentityId,
                                long entityId,
                                String entityType,
                                String attachmentId) throws ObjectNotFoundException, IllegalAccessException;

  /**
   * Move an attachment to a new destination path.
   * 
   * @param userIdentityId user
   *          {@link org.exoplatform.social.core.identity.model.Identity}
   *          identifier
   * @param attachmentId the {@link Attachment} jcr uuid to be moved
   * @param newPathDrive the new drive of the new destination path
   * @param newPath the new destination path
   * @param entityType entity type
   * @param entityId entity id
   * @throws IllegalAccessException when user is not allowed to access the entity
   */
  Attachment moveAttachmentToNewPath(long userIdentityId,
                               String attachmentId,
                               String newPathDrive,
                               String newPath,
                               String entityType,
                               long entityId) throws IllegalAccessException;

  /**
   * Creates a new document.
   *
   * @param userIdentity connected user identity
   * @param title the title of the new document
   * @param path the path of the new document
   * @param pathDrive the drive of the path
   * @param templateName the template name
   * @return the attachment created
   * @throws Exception the exception
   */
  Attachment createNewDocument(Identity userIdentity, String title, String path, String pathDrive, String templateName) throws Exception;

  /**
   * Register a new AttachmentEntityTypePlugin
   * @param attachmentEntityTypePlugin
   */
  public void addAttachmentEntityTypePlugin(AttachmentEntityTypePlugin attachmentEntityTypePlugin);

  /**
   * Retrieves a AttachmentEntityTypePlugin from the registered plugins
   * @param entityType
   * @return the registered AttachmentEntityTypePlugin
   */
  public AttachmentEntityTypePlugin getAttachmentEntityTypePlugin (String entityType);

  /**
   * Lists the links of an entity as they are committed, whatever the caller's
   * transaction has already read, a link to a missing file included.
   * For a caller of the platform that has made its own checks: no user's right
   * is checked, no {@link AttachmentEntityTypePlugin} runs, nothing is
   * broadcast, and no REST endpoint reaches it.
   *
   * @param entityId the entity's identifier
   * @param entityType the entity's type, whatever its case
   * @return the links, the newest first
   */
  List<AttachmentLink> getEntityAttachmentLinks(long entityId, String entityType);

  /**
   * Links a file to an entity, in a transaction of its own even when the caller
   * has one open. A link already there is left as it is.
   * For a caller of the platform that has made its own checks: no user's right
   * is checked, no {@link AttachmentEntityTypePlugin} runs, nothing is
   * broadcast, and no REST endpoint reaches it.
   *
   * @param entityId the entity's identifier
   * @param entityType the entity's type, whatever its case
   * @param attachmentId the file's identifier
   */
  void addEntityAttachmentLink(long entityId, String entityType, String attachmentId);

  /**
   * Removes the link of a file to an entity, the file left untouched, in a
   * transaction of its own even when the caller has one open. A link already
   * gone is not an error.
   * For a caller of the platform that has made its own checks: no user's right
   * is checked, no {@link AttachmentEntityTypePlugin} runs, nothing is
   * broadcast, and no REST endpoint reaches it.
   *
   * @param entityId the entity's identifier
   * @param entityType the entity's type, whatever its case
   * @param attachmentId the file's identifier
   */
  void removeEntityAttachmentLink(long entityId, String entityType, String attachmentId);

  /**
   * Puts a file in another's place on an entity: the new link is written, and
   * the former one and those of the given shortcuts are removed, all or none, in
   * a transaction of its own even when the caller has one open.
   * For a caller of the platform that has made its own checks: no user's right
   * is checked, no {@link AttachmentEntityTypePlugin} runs, nothing is
   * broadcast, and no REST endpoint reaches it.
   *
   * @param entityId the entity's identifier
   * @param entityType the entity's type, whatever its case
   * @param formerAttachmentId the identifier of the file replaced
   * @param attachmentId the identifier of the file that takes its place
   * @param shortcutIds the identifiers of the shortcuts whose links are removed
   *          with the former file's, may be empty
   * @return false when the former link is gone, nothing being written
   */
  boolean replaceEntityAttachmentLink(long entityId,
                                      String entityType,
                                      String formerAttachmentId,
                                      String attachmentId,
                                      Collection<String> shortcutIds);

  /**
   * Mark document as viewed
   *
   * @param nodeId              document node id
   * @param viewer              document viewer username
   * @return total number of views
   */
  long markAttachmentAsViewed(String nodeId, String viewer);
}
