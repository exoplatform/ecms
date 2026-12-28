/*
 * Copyright (C) 2022 eXo Platform SAS.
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
 */
package org.exoplatform.services.attachments.service;


import org.exoplatform.container.component.BaseComponentPlugin;


import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.exoplatform.services.attachments.utils.Utils.EMPTY_STRING;

/**
 * This class is the super-class that defines classes which provide the possibility
 * to customize how and where attachments will be saved after they are attached to a specific entity.
 */
public class AttachmentEntityTypePlugin extends BaseComponentPlugin {

  /**
   * Named among an entity's spaces when the entity type's plugin finds, in the
   * audience it reads for the entity's attachments, an identity that lies in
   * none of them, a user who is not their member or a group that is no
   * space's: the entity then lies in no space alone. A plugin naming several
   * spaces need not read that audience, the entity lying in no space alone
   * already
   */
  public static final long OUTSIDE_SPACES = -1L;

  /**
   * Returns the ID of the attachment to link with the entity
   * @param entityType type of the entity
   * @param entityId ID of the entity
   * @param attachmentId the original attachment ID that may be changed after calling this function
   * @return the ID of the attachment to link with provided entity
   * @deprecated override {@link #getlinkedAttachments(String, long, String, String)},
   *             which names the user linking the attachment; not for removal
   */
  @Deprecated(since = "7.3.0")
  public List<String> getlinkedAttachments(String entityType, long entityId, String attachmentId) {
    return Collections.singletonList(attachmentId);
  }

  /**
   * Returns the ID of the attachment to link with the entity, on behalf of the
   * user linking it
   *
   * @param entityType type of the entity
   * @param entityId ID of the entity
   * @param attachmentId the original attachment ID that may be changed after calling this function
   * @param username the user linking the attachment
   * @return the ID of the attachment to link with provided entity
   */
  @SuppressWarnings("deprecation")
  public List<String> getlinkedAttachments(String entityType, long entityId, String attachmentId, String username) {
    return getlinkedAttachments(entityType, entityId, attachmentId);
  }

  /**
   * Names the spaces an entity of this type lies in, so that a document of a
   * space keeping its documents inside is attached only to an entity lying in
   * that space alone. This default names none: a type whose plugin does not
   * override it refuses every such document.
   *
   * @param entityId ID of the entity
   * @return the identifiers of the spaces the entity lies in, with
   *         {@link #OUTSIDE_SPACES} among them when this plugin finds, in
   *         the audience it reads for the entity's attachments, an identity
   *         that lies in none of them; empty when it lies in none, or when
   *         they cannot be told
   */
  public Set<Long> getEntitySpaceIds(long entityId) {
    return Collections.emptySet();
  }

  /**
   * Names the spaces an entity of this type lies in for a file its creator
   * brings to it: a creator who is no member of its space doesn't put it
   * outside that space, anyone else still does. This default makes no
   * difference between the entity's creator and any other user.
   *
   * @param entityId ID of the entity
   * @param creator the user bringing the file, who counts as any other user
   *          when they didn't create the entity
   * @return the spaces, as {@link #getEntitySpaceIds(long)} names them
   */
  public Set<Long> getEntitySpaceIds(long entityId, String creator) {
    return getEntitySpaceIds(entityId);
  }

  /**
   * return the entity type that will be used to map the AttachmentEntityTypePlugin with the entity type
   * @return the entity type
   */
  public String getEntityType() {
    return EMPTY_STRING;
  }
}
