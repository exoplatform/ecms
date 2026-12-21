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
 * One failure on a node of a space's drive, recorded for the retry. An access
 * list is held identity by identity, as {@link DocumentSpaceGuard#getAccessList}
 * reads it; null stands for a list that could not be read, or for a node that
 * reads its parent's.
 *
 * @param failureCase what failed
 * @param nodeId the node's id
 * @param workspace the node's workspace
 * @param drive the path of the space's drive the node was in when it failed;
 *          for an arrival, the drive of its destination folder
 * @param destinationFolderId for an arrival, the folder whose entries the node
 *          takes; null when the arriving node or its parent could not be read,
 *          the retry then reading the node's current parent, its drive check
 *          clearing a node moved out since. For a restore, the folder the
 *          restore landed in
 * @param accessList for an arrival, the node's list as the arrival left it;
 *          null when its read failed, when the arrival failed before any node
 *          was handled, for a copy kept after its deletion failed, or for a
 *          node kept over the file it replaced, or moved from another
 *          workspace, whose arrival could not be decided, the retry then
 *          starting from the node's current list. For a restore, the node's
 *          list as it came back; null when its read failed, the restore then
 *          having decided no verdict on it
 * @param before for a version restore, the list the document held before it,
 *          null for a document that read its parent's
 * @param broughtBack for a version restore, the list the document holds once
 *          its put-back failed, read through a session of its own; null when
 *          its read failed, or for a document left with no list of its own
 * @param keptAncestorId for a restore, the node's nearest ancestor in the
 *          restored subtree that carries its own list and that the restore
 *          kept, as the restore decided it; null for none
 * @param actorId for an arrival, the user who copied or moved the node, for a
 *          restore, the user who restored it, whose reading of it at its
 *          source decides whether it takes the folder's entries; null when no
 *          user was known, or for a record written before the arrival read
 *          it, the retry then merging nothing
 * @param sourceWorkspace for an arrival or a restore, the workspace the node
 *          came from; null when the arrival named none, the retry then
 *          reading the node's own workspace
 * @param sourcePath for an arrival or a restore, the path the node itself
 *          came from, in the trash or the quarantine for a restore; null when
 *          the path of a node below the arriving one could not be read or the
 *          arrival named none, the user's ownership then counting for nothing
 *          at the retry
 * @param readChecked for an arrival, true when the node's read was checked
 *          when it was linked to the entity it was copied from
 *          ({@link ArrivalOrigin#linked}), the retry then merging whoever
 *          copied it; null for any other record, a record written without it
 *          included, read as false
 * @param ownDrive for a restore, true when it was named as bringing the node
 *          back to the drive it was deleted from, by the Recycle Bin's restore
 *          or a move back through its drive mark ({@link RecycleBinDriveMark}),
 *          which is no arrival: the retry applies 480367's rule to the node
 *          whatever its list, and merges no folder's entries; null for any
 *          other record, a restore not named so and a record written without
 *          it included, read as false
 */
public record ArrivalFailureRecord(ArrivalFailureCase failureCase,
                                   String nodeId,
                                   String workspace,
                                   String drive,
                                   String destinationFolderId,
                                   Map<String, List<String>> accessList,
                                   Map<String, List<String>> before,
                                   Map<String, List<String>> broughtBack,
                                   String keptAncestorId,
                                   String actorId,
                                   String sourceWorkspace,
                                   String sourcePath,
                                   Boolean readChecked,
                                   Boolean ownDrive) {

  /**
   * @param nodeId the node's id
   * @param workspace the node's workspace
   * @param drive the path of the destination folder's drive
   * @param destinationFolderId the folder whose entries the node takes
   * @param accessList the node's list as the arrival left it, null in the
   *          cases the record's own accessList names
   * @param origin who brought the node and the path it came from, the node's
   *          own
   * @return the record of a failed arrival
   */
  public static ArrivalFailureRecord arrival(String nodeId,
                                             String workspace,
                                             String drive,
                                             String destinationFolderId,
                                             Map<String, List<String>> accessList,
                                             ArrivalOrigin origin) {
    return new ArrivalFailureRecord(ArrivalFailureCase.ARRIVAL,
                                    nodeId,
                                    workspace,
                                    drive,
                                    destinationFolderId,
                                    accessList,
                                    null,
                                    null,
                                    null,
                                    origin.actorId(),
                                    origin.workspace(),
                                    origin.path(),
                                    readChecked(origin),
                                    null);
  }

  /**
   * @param nodeId the node's id
   * @param workspace the node's workspace
   * @param drive the path of the drive of the space the restore brought the
   *          node back to
   * @param accessList the node's list as it came back, null when its read
   *          failed
   * @param landingFolderId the folder the restore landed in
   * @param keptAncestorId the node's nearest kept ancestor in the restored
   *          subtree, null for none
   * @param origin who restored the node and the path it came from in the trash
   *          or the quarantine, the node's own
   * @return the record of a restore from the trash or the quarantine that
   *         was not named as back to the node's own drive, whose
   *         handling of the node failed
   */
  public static ArrivalFailureRecord restore(String nodeId,
                                             String workspace,
                                             String drive,
                                             Map<String, List<String>> accessList,
                                             String landingFolderId,
                                             String keptAncestorId,
                                             ArrivalOrigin origin) {
    return restore(nodeId, workspace, drive, accessList, landingFolderId, keptAncestorId, origin, false);
  }

  /**
   * @param nodeId the node's id
   * @param workspace the node's workspace
   * @param drive the path of the drive of the space the restore brought the
   *          node back to
   * @param accessList the node's list as it came back, null when its read
   *          failed
   * @param landingFolderId the folder the restore landed in
   * @param keptAncestorId the node's nearest kept ancestor in the restored
   *          subtree, null for none
   * @param origin who restored the node and the path it came from in the trash
   *          or the quarantine, the node's own
   * @param ownDrive whether the restore was named as bringing the node back to
   *          the drive it was deleted from
   * @return the record of a restore from the trash or the quarantine whose
   *         handling of the node failed
   */
  public static ArrivalFailureRecord restore(String nodeId,
                                             String workspace,
                                             String drive,
                                             Map<String, List<String>> accessList,
                                             String landingFolderId,
                                             String keptAncestorId,
                                             ArrivalOrigin origin,
                                             boolean ownDrive) {
    return new ArrivalFailureRecord(ArrivalFailureCase.RESTORE,
                                    nodeId,
                                    workspace,
                                    drive,
                                    landingFolderId,
                                    accessList,
                                    null,
                                    null,
                                    keptAncestorId,
                                    origin.actorId(),
                                    origin.workspace(),
                                    origin.path(),
                                    readChecked(origin),
                                    ownDrive ? Boolean.TRUE : null);
  }

  /**
   * @param nodeId the document's id
   * @param workspace the document's workspace
   * @param drive the path of the document's drive
   * @param before the list the document held before the restore
   * @param broughtBack the list the document holds once its put-back failed,
   *          null when its read failed
   * @return the record of a version restore whose put-back failed
   */
  public static ArrivalFailureRecord versionRestore(String nodeId,
                                                    String workspace,
                                                    String drive,
                                                    Map<String, List<String>> before,
                                                    Map<String, List<String>> broughtBack) {
    return new ArrivalFailureRecord(ArrivalFailureCase.VERSION_RESTORE,
                                    nodeId,
                                    workspace,
                                    drive,
                                    null,
                                    null,
                                    before,
                                    broughtBack,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null);
  }

  /**
   * @return the origin an arrival's or a restore's record names, for the
   *         retry
   */
  public ArrivalOrigin toOrigin() {
    return ArrivalOrigin.recorded(actorId, sourceWorkspace, sourcePath, Boolean.TRUE.equals(readChecked));
  }

  /**
   * @return true for a restore's record named as bringing the node back to
   *         the drive it was deleted from, which the retry
   *         handles by 480367's rule alone
   */
  public boolean returnsToItsDrive() {
    return failureCase == ArrivalFailureCase.RESTORE && Boolean.TRUE.equals(ownDrive);
  }

  private static Boolean readChecked(ArrivalOrigin origin) {
    return origin.readChecked() ? Boolean.TRUE : null;
  }

}
