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

import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

/**
 * The drive a node was taken out of, as the Recycle Bin records it when it
 * deletes a node: the owner of that drive (exo:recycleBinOwner). A move that
 * puts the node back into that drive is a restore to its own drive, which the
 * arrival in a space does not handle as an arrival: the node keeps its own
 * access, as the Recycle Bin gives it back (Architects Lead, 481581, 481621).
 * documents implements it, since it owns the mark, the drive rule and the
 * listener that follows the moves; with no implementation registered nothing
 * records a drive, and nothing arrives either.
 */
public interface RecycleBinDriveMark {

  /**
   * Records on a node taken out of a drive the drive it was taken from, as the
   * Recycle Bin's deletion does: the owner of the drive the path lies in, none
   * for a path in no drive. The change is pending in the node's session.
   *
   * @param node the node taken out of its folder
   * @param takenFromPath the path it was taken from
   * @throws RepositoryException when the drive or the node cannot be read, or
   *           the mark cannot be set
   */
  void mark(Node node, String takenFromPath) throws RepositoryException;

  /**
   * Moves a node back through the workspace of a session, a move persisted at
   * once. When the node records the drive the destination lies in, the move
   * listener takes it as a restore to its own drive.
   *
   * @param session the session whose workspace moves the node
   * @param sourcePath the node's path
   * @param restorePath the path it goes back to
   * @throws RepositoryException when the node cannot be read or moved
   */
  void moveBack(Session session, String sourcePath, String restorePath) throws RepositoryException;

  /**
   * Takes the mark off a node put back, once {@link #moveBack} has moved it,
   * since its test reads the mark. The change is pending in the node's
   * session.
   *
   * @param node the node put back
   * @throws RepositoryException when the mark cannot be removed
   */
  void unmark(Node node) throws RepositoryException;

}
