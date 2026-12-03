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
 * What {@link DocumentArrival#handleNode} did on a node
 */
public enum NodeArrivalStatus {

  /** The node's list was written */
  WRITTEN,

  /** The rules leave the node's list as it is: nothing was written */
  UNCHANGED,

  /** No node has that id any more */
  GONE,

  /**
   * The node no longer belongs to the space: its own path lies outside the
   * space's drive, or, for a trashed or quarantined node, its restore path
   * does; or it no longer lies under the request's path
   */
  MOVED_OUT,

  /**
   * The node carries no access list of its own, and the request gives no
   * starting list
   */
  NO_LIST,

  /** A guarded write found a list other than the expected one */
  CHANGED,

  /**
   * The folder an arrival step merges is gone, or no longer lies in the space's
   * drive by its own path, trashed or moved into another drive: nothing was
   * written
   */
  FOLDER_OUTSIDE,

  /**
   * A read or the write failed: the node keeps its list, logged at ERROR with
   * its id
   */
  FAILED

}
