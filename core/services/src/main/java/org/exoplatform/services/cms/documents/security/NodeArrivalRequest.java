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

import org.exoplatform.social.core.space.model.Space;

/**
 * What {@link DocumentArrival#handleNode} does on one node of a space's drive,
 * or on a trashed or quarantined node whose restore path leads to one. An
 * access list is held identity by identity, as
 * {@link DocumentSpaceGuard#getAccessList} reads it.
 *
 * @param workspace the node's workspace
 * @param nodeId the node's id
 * @param space the space the node must still belong to at its turn, whose
 *          membership {@link NodeArrivalRule#MEMBER_KEEP} reads and whose id
 *          the audit line carries
 * @param underPath the path the node must still lie at or under at its turn,
 *          a restored node's for the nodes a restore selected below it; null
 *          for no such check
 * @param steps the rules applied in order, from the starting list
 * @param source the audit line's source: {@code arrival} for a node a restore
 *          from the trash or the quarantine brings into the space, D-41's
 *          test reading it as an arrival; {@code restore} for one the space
 *          keeps, or any node a restore named as back to its own drive
 *          ({@link RecycleBinDriveMark}) brings back; {@code retry}; {@code upgrade}
 * @param startingList the list the rules start from; null for the node's
 *          current list
 * @param guarded true when the node is written only while its current list,
 *          null for a node with none of its own, is the expected one
 * @param expectedList the list a guarded write expects
 * @param keptAccessCounts true when the access the node keeps for its restore
 *          from a Recycle Bin ({@link DocumentArrival#getAccessKeptForRestore})
 *          counts in the rules' verdicts, as part of the list the node holds
 *          once that access is given back: a node a restore brings back, one
 *          whose restore the retry decides again, one the upgrade reads in the
 *          trash or the quarantine. That access is never written by the
 *          rules, nor read by a guarded write's comparison; only the Recycle
 *          Bin's restore gives it back, the trash's own restores never do
 *          (EXO-97850).
 */
public record NodeArrivalRequest(String workspace,
                                 String nodeId,
                                 Space space,
                                 String underPath,
                                 List<NodeArrivalStep> steps,
                                 String source,
                                 Map<String, List<String>> startingList,
                                 boolean guarded,
                                 Map<String, List<String>> expectedList,
                                 boolean keptAccessCounts) {

  /**
   * @param workspace the node's workspace
   * @param nodeId the node's id
   * @param space the space the node must still belong to
   * @param step the rule applied to the node's current list
   * @param source the audit line's source
   * @return a request applying one rule to the node's current list, unguarded,
   *         the access the node keeps for a restore not counted
   */
  public static NodeArrivalRequest of(String workspace, String nodeId, Space space, NodeArrivalStep step, String source) {
    return new NodeArrivalRequest(workspace, nodeId, space, null, List.of(step), source, null, false, null, false);
  }

}
