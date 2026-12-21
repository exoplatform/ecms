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
package org.exoplatform.services.cms.documents.security;

/**
 * A rule applied to one node's access list, about the entry naming the node's
 * owner. A rule that removes the owner's permissions keeps those the folder
 * the node is stored in grants the same user by an entry of its own list, the
 * folder's owner being someone else: the node's parent, or, for the node
 * trashed or quarantined itself, the folder its restore path lies in, the one
 * it was taken from ({@link DocumentSpaceGuard#getStoredParentPath}).
 */
public enum NodeArrivalRule {

  /**
   * The owner's other permissions are removed, then the entries of the folder
   * the node arrives in are merged, identity by identity: a node moved or
   * copied into a space's drive, or one a restore from the trash or the
   * quarantine brings back that the space does not keep, unless that restore
   * was named as back to the node's own drive ({@link RecycleBinDriveMark}).
   */
  ARRIVAL,

  /**
   * The owner's other permissions are removed and nothing is merged: a node
   * whose merge waits on an ancestor not handled yet.
   */
  REMOVAL,

  /**
   * As {@link #REMOVAL}, unless the owner is still a member of the space and
   * no other entry of the list matches them, through a membership they hold
   * or any: then the list is kept as it is. A node the space keeps, as the
   * upgrade step and a restore of a space's own document read it, and any
   * node a restore named as back to its own drive brings back.
   */
  MEMBER_KEEP

}
