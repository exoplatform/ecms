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
 * A plugin that will be used by AttachmentService to check ACL of attachments.
 * An add-on with an entity type of its own either extends this class, giving
 * {@code getEntityType}, {@code canView}, {@code canEdit} and
 * {@code canDetach} ({@code canAttach} answers with {@code canEdit} unless
 * overridden), and registers it on {@code AttachmentService} as a component
 * plugin with the set-method {@code addACLPlugin}, or provides a portal
 * {@code AclPlugin} of the same object type. Until one of the two covers the
 * type, its files stay listed and no user attaches a document to an entity of
 * that type or detaches one.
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
   * Checks whether the user can attach a document to the given entity, by a
   * link or by adding it to its list of attachments. It is the right to edit,
   * unless a plugin gives another one.
   *
   * @param identityId user technical {@link Identity} identifier
   * @param entityType entity type where the attachment is added
   * @param entityId entity identifier on which the attachment is added
   * @return true if the user can attach a document to the entity, else false.
   */
  public boolean canAttach(long identityId, String entityType, String entityId) {
    return canEdit(identityId, entityType, entityId);
  }

  /**
   * Checks whether the user can detach an attachment from the given entity
   *
   * @param identityId user technical {@link Identity} identifier
   * @param entityType entity type where the attachment has been added
   * @param entityId entity identifier on which the attachment has been added
   * @return true if the user can delete the attachment from entity, else false.
   */
  public abstract boolean canDetach(long identityId, String entityType, String entityId);

}
