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

import org.exoplatform.services.security.Identity;

/**
 * Who brought a node into a space's drive, by a copy or a move, and where it
 * came from: an arrival merges the destination folder's entries only into a
 * node that user could read there.
 *
 * @param actorId the user who copied or moved the node; null when no user is
 *          known, a user who then reads nothing
 * @param actor that user's identity, with the memberships the check reads;
 *          null when only the id is known, the identity then being built
 *          from it at the node's turn
 * @param workspace the workspace the node came from
 * @param path the path the node came from; null when it is not known, the
 *          user's ownership then counting for no node
 */
public record ArrivalOrigin(String actorId, Identity actor, String workspace, String path) {

  /**
   * @param actor the identity of the user who copied or moved the node, null
   *          when none is known
   * @param workspace the workspace the node came from
   * @param path the path the node came from
   * @return the origin of an arrival made now
   */
  public static ArrivalOrigin of(Identity actor, String workspace, String path) {
    return new ArrivalOrigin(actor == null ? null : actor.getUserId(), actor, workspace, path);
  }

  /**
   * @param actorId the id of the user who copied or moved the node, null when
   *          none was known
   * @param workspace the workspace the node came from
   * @param path the path the node came from
   * @return the origin a failure record kept, its identity built at the
   *         node's turn
   */
  public static ArrivalOrigin recorded(String actorId, String workspace, String path) {
    return new ArrivalOrigin(actorId, null, workspace, path);
  }

  /**
   * @param path the path a node below the arriving one came from
   * @return the same user, coming from that path
   */
  public ArrivalOrigin at(String path) {
    return new ArrivalOrigin(actorId, actor, workspace, path);
  }

}
