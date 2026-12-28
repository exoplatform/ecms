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
import org.exoplatform.services.attachments.model.ActivityFileAttachment;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.model.AttachmentLink;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.wcm.core.NodeLocation;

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
   * @throws ObjectNotFoundException when the attachment does not exist or the
   *           user can't read it, a shortcut read as itself; for an entity type
   *           whose
   *           {@link org.exoplatform.services.attachments.plugin.AttachmentACLPlugin#readsWithoutAdministrators}
   *           answers true, when the user reads it only through the platform
   *           administrators' entry
   * @throws io.meeds.social.space.security.exception.ActivityAttachmentRefusedException
   *           when the attachment's space keeps its documents inside and the
   *           entity does not lie in that space alone, as the entity type's
   *           plugin names its spaces: nothing is linked
   */
  Attachment linkAttachmentToEntity(long userIdentityId,
                                    long entityId,
                                    String entityType,
                                    String attachmentId) throws IllegalAccessException, ObjectNotFoundException;

  /**
   * Links to an entity a file its creator brought to it, which already lies in
   * the entity's folder, <code>&lt;entity type&gt;/&lt;entity id&gt;</code> at
   * the root of its space's drive. Unlike
   * {@link #linkAttachmentToEntity(long, long, String, String)}, a space
   * keeping its documents inside accepts it though the creator is not its
   * member: the file is theirs, not a document leaving the space. The caller
   * tells that the file is the creator's own, never one of the space's
   * documents: it is a trusted service, and no REST endpoint calls this.
   *
   * @param userIdentityId the entity's creator's
   *          {@link org.exoplatform.social.core.identity.model.Identity}
   *          identifier
   * @param entityId entity id
   * @param entityType entity type
   * @param attachmentId attachment jcr uuid to be linked
   * @return the linked {@link Attachment}
   * @throws IllegalAccessException when user is not allowed to edit the entity
   * @throws ObjectNotFoundException when the attachment does not exist or the
   *           user can't read it
   * @throws io.meeds.social.space.security.exception.ActivityAttachmentRefusedException
   *           when the attachment's space keeps its documents inside and the
   *           file lies elsewhere than in the entity's folder, is a shortcut,
   *           or someone else than the entity's creator puts the entity outside
   *           that space: nothing is linked
   */
  Attachment linkCreatorAttachmentToEntity(long userIdentityId,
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
   * @throws ObjectNotFoundException when an attachment added to the list is
   *           not found or the user can't read it, as
   *           {@link #linkAttachmentToEntity} decides it, before any removal or
   *           link
   * @throws IllegalAccessException when user is not allowed to access the entity
   * @throws io.meeds.social.space.security.exception.ActivityAttachmentRefusedException
   *           when the space of an attachment added to the list keeps its
   *           documents inside and the entity does not lie in that space
   *           alone, as {@link #linkAttachmentToEntity} decides it, before any
   *           removal or link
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
   * @throws IllegalAccessException when the user may not edit the entity
   * @throws io.meeds.social.space.security.exception.SpaceSecurityRefusedException
   *           when a space's security settings refuse the move, its message
   *           the refusal's code: a DocumentKeptInsideRefusedException when
   *           the attachment's space keeps its documents inside and the
   *           destination folder lies outside it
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
   * Lists the links of one entity type in the order of their identifiers,
   * after a given one: a key that pages through every link of the type and
   * stays exact while links are removed between pages, where an offset would
   * skip some. For an upgrade's use: no user's right is checked, and no REST
   * endpoint reaches it.
   *
   * @param entityType the entity type, whatever its case
   * @param afterLinkId the identifier after which the page starts, 0 for the
   *          first page
   * @param limit the most links returned, positive
   * @return the links, in the order of their identifiers; empty past the last
   * @throws IllegalArgumentException when the entity type is blank or the
   *           limit is not positive
   */
  List<AttachmentLink> getAttachmentLinksByEntityType(String entityType, long afterLinkId, int limit);

  /**
   * Removes one link as the system, the document left untouched: no user's
   * right is checked, for an upgrade's use only, and no REST endpoint reaches
   * it. A link already removed is left as it is.
   *
   * @param linkId the link's identifier
   */
  void deleteAttachmentLink(long linkId);

  /**
   * Mark document as viewed
   *
   * @param nodeId              document node id
   * @param viewer              document viewer username
   * @return total number of views
   */
  long markAttachmentAsViewed(String nodeId, String viewer);

  /**
   * Resolves the files an activity's download archives, each as the archive
   * reads it through the current user's session: by its id first, then by its
   * path when the id names nothing the user reads. Under "Keep documents inside
   * the space", one file of a space that keeps its documents inside refuses the
   * whole download, whatever path its entry also names.
   *
   * @param files the files the download names
   * @return the location of each file the user reads, by its node's own
   *         workspace and path, so that the archive reads the node decided; a
   *         file the user reads neither by id nor by path, or that the trash
   *         hides from the user, is left out
   * @throws DocumentKeptInsideRefusedException when one of the files lies in a
   *           space that keeps its documents inside, carrying the code
   *           documents.space.keptInside.download
   * @throws ObjectNotFoundException when every file is left out: the user
   *           reads none, or the trash hides from the user the ones they read
   */
  NodeLocation[] getDownloadLocations(List<ActivityFileAttachment> files) throws DocumentKeptInsideRefusedException,
                                                                             ObjectNotFoundException;
}
