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
package org.exoplatform.services.attachments.plugin;

import org.exoplatform.container.component.BaseComponentPlugin;
import org.exoplatform.services.security.Identity;

/**
 * A plugin that will be used by AttachmentService to check ACL of attachments
 */
public abstract class AttachmentACLPlugin extends BaseComponentPlugin {

  /**
   * @return entity types that plugin handles
   */
  public abstract String getEntityType();

  /**
   * Checks whether the user has access to a given entity
   *
   * @param identityId user technical {@link Identity} identifier
   * @param entityType entity type where the attachment has been added
   * @param entityId entity identifier on which the attachment has been added
   * @return true if the user can view the attachments of entity, else false.
   */
  public abstract boolean canView(long identityId, String entityType, String entityId);

  /**
   * Checks whether the user can edit an attachment from the given entity
   *
   * @param identityId user technical {@link Identity} identifier
   * @param entityType entity type where the attachment has been added
   * @param entityId entity identifier on which the attachment has been added
   * @return true if the user can edit the attachment from entity, else false.
   */
  public abstract boolean canEdit(long identityId, String entityType, String entityId);

  /**
   * Checks whether the user can detach an attachment from the given entity
   *
   * @param identityId user technical {@link Identity} identifier
   * @param entityType entity type where the attachment has been added
   * @param entityId entity identifier on which the attachment has been added
   * @return true if the user can delete the attachment from entity, else false.
   */
  public abstract boolean canDetach(long identityId, String entityType, String entityId);

  /**
   * Tells whether a document is linked to an entity of this type only when its
   * user reads it without the *:/platform/administrators entry
   * ({@link org.exoplatform.services.cms.documents.security.DocumentArrival#readsWithoutAdministrators}):
   * every platform administrator holds that entry, which gives access for
   * administering, not for the entity's use. False by default: the user's own
   * read decides.
   *
   * @return true when the platform administrators' entry is not counted as the
   *         user's read when a document is linked to an entity of this type
   */
  public boolean readsWithoutAdministrators() {
    return false;
  }

}
