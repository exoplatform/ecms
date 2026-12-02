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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.NodeIterator;
import javax.jcr.RepositoryException;
import javax.jcr.query.Query;

import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.AccessControlEntry;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.social.core.space.model.Space;

import io.meeds.social.space.security.SpaceSecurityAudit;

/**
 * Hands a node that arrived in a space's drive from outside it, moved or
 * copied there, the access the space gives: on the arriving node, and on each
 * node below it that carries its own access list, every entry naming the
 * node's owner is removed, but for the permissions its parent folder grants
 * that same user by an entry of its own list, the parent's owner being someone
 * else; then each of those nodes takes the entries of the folder the arrival
 * lands in, merged identity by identity. The removal reads only a node's own
 * list and its parent's, so its outcome does not depend on the order in which
 * the nodes are reached; the folder lies outside the arriving subtree.
 */
public class DocumentArrival {

  public static final String           SOURCE_ARRIVAL    = "arrival";

  private static final String          EXO_PRIVILEGEABLE = "exo:privilegeable";

  private static final Log             LOG               = ExoLogger.getLogger(DocumentArrival.class);

  private final DocumentSpaceGuard     guard;

  private final ArrivalFailureRecorder recorder;

  private final RepositoryService      repositoryService;

  public DocumentArrival(DocumentSpaceGuard guard, ArrivalFailureRecorder recorder, RepositoryService repositoryService) {
    this.guard = guard;
    this.recorder = recorder;
    this.repositoryService = repositoryService;
  }

  /**
   * @return an arrival over the platform's services
   */
  public static DocumentArrival getInstance() {
    return new DocumentArrival(DocumentSpaceGuard.getInstance(),
                               ArrivalFailureRecorder.getInstance(),
                               CommonsUtils.getService(RepositoryService.class));
  }

  /**
   * Tells whether a node coming from a path arrives in a space's drive: its
   * destination folder lies in a space's drive and the path lies outside that
   * drive, compared by path segments. The trash and the quarantine lie outside
   * every drive.
   *
   * @param sourcePath the path the node comes from
   * @param destinationFolder the folder the node lands in
   * @return the space the node arrives in, or null
   * @throws RepositoryException when the folder's space cannot be resolved
   */
  public Space getArrivalSpace(String sourcePath, Node destinationFolder) throws RepositoryException {
    Space space = guard.getDocumentSpace(destinationFolder);
    if (space == null) {
      return null;
    }
    String driveRoot = guard.getDriveRoot(space);
    return isAtOrBelow(sourcePath, driveRoot) ? null : space;
  }

  /**
   * Runs the arrival on a node already committed at its destination, through
   * system sessions. The nodes it handles are selected once; each is read
   * again at its turn and handled only while it still lies under the arriving
   * node and carries its own list. Each removal commits on its own and is
   * logged. A node whose read or write fails keeps its list, logged at ERROR
   * and recorded for the retry, and the walk goes on; a document kept checked
   * in is checked out before its write, and that checkout commits on its own.
   * Two windows remain: a change committed between a node's re-check and its
   * write, and a node moved elsewhere in the same drive between the selection
   * and its turn, which is skipped and keeps its creator's entry. When the
   * statement fails, the arriving node's subtree is walked instead; when that
   * walk fails too, the arriving node is recorded alone, with its destination
   * folder, and the nodes below it are neither handled nor recorded: the
   * outcome is a failure.
   *
   * @param workspace the node's workspace
   * @param nodeId the arriving node's id
   * @param space the space it arrives in
   * @return what the arrival did
   */
  public ArrivalOutcome arrive(String workspace, String nodeId, Space space) {
    ArrivalOutcome outcome = new ArrivalOutcome();
    String drive = guard.getDriveRoot(space);
    String arrivingPath;
    String folderId = null;
    Map<String, List<String>> folderEntries;
    List<String> selection;
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    try {
      ExtendedSession session = (ExtendedSession) systemProvider.getSession(workspace, repositoryService.getCurrentRepository());
      Node arriving = session.getNodeByIdentifier(nodeId);
      arrivingPath = arriving.getPath();
      Node folder = arriving.getParent();
      folderId = ((ExtendedNode) folder).getIdentifier();
      folderEntries = getEntries((ExtendedNode) folder);
      selection = selectOrWalk(session, arriving, arrivingPath);
      selection.remove(nodeId);
      selection.add(0, nodeId);
    } catch (ItemNotFoundException e) {
      LOG.debug("Node {} is gone before its arrival in space {}", nodeId, space.getSpaceId());
      return outcome;
    } catch (Exception e) {
      LOG.error("Arrival of node {} in space {} failed before any node was handled", nodeId, space.getSpaceId(), e);
      recorder.record(ArrivalFailureRecord.arrival(nodeId, workspace, drive, folderId, null));
      outcome.addFailure(nodeId);
      return outcome;
    } finally {
      systemProvider.close();
    }
    for (String id : selection) {
      handle(workspace, id, arrivingPath, folderId, folderEntries, space, drive, outcome);
    }
    return outcome;
  }

  /**
   * Removes the owner's entries the parent's own list does not grant them, then
   * merges the destination folder's entries, as a node's list then reads.
   *
   * @param node the node's current list
   * @param owner the node's owner
   * @param parentList the parent's own list, null when it has none
   * @param parentOwner the parent's owner
   * @param folderEntries the destination folder's entries
   * @return the list the node keeps
   */
  static Map<String, List<String>> arrivingList(Map<String, List<String>> node,
                                                String owner,
                                                Map<String, List<String>> parentList,
                                                String parentOwner,
                                                Map<String, List<String>> folderEntries) {
    Map<String, List<String>> list = new LinkedHashMap<>();
    node.forEach((identity, permissions) -> list.put(identity, new ArrayList<>(permissions)));
    List<String> ownerPermissions = list.get(owner);
    if (ownerPermissions != null) {
      List<String> granted = parentList == null || owner.equals(parentOwner) ? List.of()
                                                                              : parentList.getOrDefault(owner, List.of());
      ownerPermissions.retainAll(granted);
      if (ownerPermissions.isEmpty()) {
        list.remove(owner);
      }
    }
    folderEntries.forEach((identity, permissions) -> {
      List<String> merged = list.computeIfAbsent(identity, key -> new ArrayList<>());
      permissions.stream().filter(permission -> !merged.contains(permission)).forEach(merged::add);
    });
    return list;
  }

  private void handle(String workspace,
                      String id,
                      String arrivingPath,
                      String folderId,
                      Map<String, List<String>> folderEntries,
                      Space space,
                      String drive,
                      ArrivalOutcome outcome) {
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    Map<String, List<String>> current = null;
    try {
      ExtendedSession session = (ExtendedSession) systemProvider.getSession(workspace, repositoryService.getCurrentRepository());
      ExtendedNode node;
      String owner;
      Map<String, List<String>> parentList;
      String parentOwner;
      try {
        node = (ExtendedNode) session.getNodeByIdentifier(id);
        if (!isAtOrBelow(node.getPath(), arrivingPath)) {
          LOG.debug("Node {} left the arriving node's path before its turn and is skipped", id);
          return;
        }
        current = guard.getAccessList(node);
        if (current == null) {
          LOG.debug("Node {} no longer carries an access list of its own and is skipped", id);
          return;
        }
        owner = node.getACL().getOwner();
        ExtendedNode parent = (ExtendedNode) node.getParent();
        parentList = guard.getAccessList(parent);
        parentOwner = parent.getACL().getOwner();
      } catch (ItemNotFoundException e) {
        LOG.debug("Node {} is gone before its turn and is skipped", id);
        return;
      } catch (Exception e) {
        LOG.error("Arrival of node {} in space {}: the node could not be read, it is left as it is", id, space.getSpaceId(), e);
        recorder.record(ArrivalFailureRecord.arrival(id, workspace, drive, folderId, null));
        outcome.addFailure(id);
        return;
      }
      Map<String, List<String>> list = arrivingList(current, owner, parentList, parentOwner, folderEntries);
      if (list.equals(current)) {
        return;
      }
      writeAccessList(node, list);
      if (removesOwnerPermission(current, list, owner)) {
        outcome.addRemoval();
        SpaceSecurityAudit.creatorAccessRemoved(space.getSpaceId(), id, owner, SOURCE_ARRIVAL);
      }
    } catch (Exception e) {
      LOG.error("Arrival of node {} in space {}: its access list could not be written, it is left as it is",
                id,
                space.getSpaceId(),
                e);
      recorder.record(ArrivalFailureRecord.arrival(id, workspace, drive, folderId, current));
      outcome.addFailure(id);
    } finally {
      systemProvider.close();
    }
  }

  /**
   * Replaces the node's access list in one write, so that it is never left
   * empty, and saves it. A document kept checked in is checked out to be
   * written.
   */
  void writeAccessList(ExtendedNode node, Map<String, List<String>> list) throws RepositoryException {
    if (!node.isCheckedOut()) {
      node.checkout();
    }
    Map<String, String[]> permissions = new LinkedHashMap<>();
    list.forEach((identity, granted) -> permissions.put(identity, granted.toArray(new String[0])));
    node.setPermissions(permissions);
    node.save();
  }

  /**
   * Lists the nodes below a node that carry their own access list, by walking
   * its subtree, when the statement fails.
   */
  List<String> walk(Node node) throws RepositoryException {
    List<String> ids = new ArrayList<>();
    NodeIterator children = node.getNodes();
    while (children.hasNext()) {
      Node child = children.nextNode();
      if (child.isNodeType(EXO_PRIVILEGEABLE)) {
        ids.add(((ExtendedNode) child).getIdentifier());
      }
      ids.addAll(walk(child));
    }
    return ids;
  }

  private List<String> selectOrWalk(ExtendedSession session, Node arriving, String arrivingPath) throws RepositoryException {
    try {
      return select(session, arrivingPath);
    } catch (RepositoryException | RuntimeException e) {
      LOG.warn("The selection below {} failed, its subtree is walked instead", arrivingPath, e);
      return walk(arriving);
    }
  }

  /**
   * Selects, once, the nodes below the arriving one that carry their own
   * access list, with the Listing's statement scoped to the arriving path, each
   * quote of the path doubled. A segment that reads as a wildcard may add
   * nodes outside it, which the walk skips.
   */
  List<String> select(ExtendedSession session, String arrivingPath) throws RepositoryException {
    String statement = "SELECT * FROM nt:base WHERE jcr:path LIKE '" + arrivingPath.replace("'", "''")
        + "/%' AND jcr:mixinTypes = '" + EXO_PRIVILEGEABLE + "'";
    Query query = session.getWorkspace().getQueryManager().createQuery(statement, Query.SQL);
    List<String> ids = new ArrayList<>();
    NodeIterator nodes = query.execute().getNodes();
    while (nodes.hasNext()) {
      ids.add(((ExtendedNode) nodes.nextNode()).getIdentifier());
    }
    return ids;
  }

  private static Map<String, List<String>> getEntries(ExtendedNode node) throws RepositoryException {
    Map<String, List<String>> entries = new LinkedHashMap<>();
    for (AccessControlEntry entry : node.getACL().getPermissionEntries()) {
      entries.computeIfAbsent(entry.getIdentity(), identity -> new ArrayList<>()).add(entry.getPermission());
    }
    return entries;
  }

  private static boolean removesOwnerPermission(Map<String, List<String>> before,
                                                Map<String, List<String>> after,
                                                String owner) {
    List<String> held = before.get(owner);
    return held != null && !after.getOrDefault(owner, List.of()).containsAll(held);
  }

  private static boolean isAtOrBelow(String path, String root) {
    return path != null && (path.equals(root) || path.startsWith(root + "/"));
  }

}
