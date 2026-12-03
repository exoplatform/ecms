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

import java.util.List;
import java.util.Map;

/**
 * What {@link DocumentArrival#handleNode} did on one node. It records
 * nothing: a caller that keeps a failure for later records it, with the list
 * read at the node's turn.
 *
 * @param status what was done
 * @param listRead the node's own list as read at its turn, before any write:
 *          null when it carries none, when the handling stopped before reading
 *          it (GONE, MOVED_OUT), or when a read failed
 * @param ownerLostPermission true when the write took a permission from the
 *          node's owner, which the audit line then logged
 */
public record NodeArrivalOutcome(NodeArrivalStatus status, Map<String, List<String>> listRead, boolean ownerLostPermission) {

  /**
   * @param status what was done
   * @param listRead the node's own list as read at its turn
   * @return an outcome that took nothing from the owner
   */
  public static NodeArrivalOutcome of(NodeArrivalStatus status, Map<String, List<String>> listRead) {
    return new NodeArrivalOutcome(status, listRead, false);
  }

}
