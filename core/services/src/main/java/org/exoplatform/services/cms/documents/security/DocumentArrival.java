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
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.NodeIterator;
import javax.jcr.RepositoryException;
import javax.jcr.Value;
import javax.jcr.query.Query;

import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.AccessControlEntry;
import org.exoplatform.services.jcr.access.AccessControlList;
import org.exoplatform.services.jcr.access.AccessManager;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.datamodel.QPath;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;

import io.meeds.social.space.security.SpaceSecurityAudit;

/**
 * Hands a node that arrived in a space's drive from outside it, moved or
 * copied there, the access the space gives: on the arriving node, and on each
 * node below it that carries its own access list, every entry naming the
 * node's owner is removed, but for the permissions its parent folder grants
 * that same user by an entry of its own list, the parent's owner being someone
 * else; then each of those nodes takes the entries of the folder the arrival
 * lands in, merged identity by identity, when the user who copied or moved it
 * could read it where it came from, the platform administrators' entry
 * counting as no read, or when its read was checked when it was linked to the
 * entity it is copied from ({@link ArrivalOrigin#linked}): a
 * node that user could not read keeps its own list, without its owner's
 * entries, and takes nothing, its list becoming the administrators' entry
 * alone, every right, when nothing else is left. The removal reads only a
 * node's own list and its parent's, so its outcome does not depend on the
 * order in which the nodes are reached; the folder lies outside the arriving
 * subtree. The same rules apply node by node through {@link #handleNode},
 * which a restore from the trash or the quarantine, its user being the one who
 * restored the node, the retry of a failure and the upgrade step call; an
 * arrival step that names no origin merges nothing. Such a request may count,
 * in the creator's verdict and in the read at an arrival step's origin, the
 * access the node keeps for its restore from a Recycle Bin, which the Recycle
 * Bin's restore gives back once the rules have run: the node is decided on the
 * list it then holds, and that access is never written here. It is not given
 * back when its give-back fails or the share service cannot make a space
 * share, nor by any other way out of the trash, the trash's own restores
 * included (EXO-97850): such a node is decided on access it does not get.
 */
public class DocumentArrival {

  public static final String           SOURCE_ARRIVAL    = "arrival";

  public static final String           SOURCE_RESTORE    = "restore";

  public static final String           SOURCE_RETRY      = "retry";

  public static final String           SOURCE_UPGRADE    = "upgrade";

  /**
   * The entry written alone when the rules leave a node's list empty, which
   * the repository refuses to save
   */
  public static final String           ADMINISTRATORS    = "*:/platform/administrators";

  private static final String          EXO_PRIVILEGEABLE = "exo:privilegeable";

  private static final String          EXO_OWNEABLE      = "exo:owneable";

  private static final String          MANAGER           = "manager";

  private static final Log             LOG               = ExoLogger.getLogger(DocumentArrival.class);

  private final DocumentSpaceGuard     guard;

  private final ArrivalFailureRecorder recorder;

  private final RepositoryService      repositoryService;

  private final SpaceService           spaceService;

  private final Authenticator          authenticator;

  public DocumentArrival(DocumentSpaceGuard guard,
                         ArrivalFailureRecorder recorder,
                         RepositoryService repositoryService,
                         SpaceService spaceService,
                         Authenticator authenticator) {
    this.guard = guard;
    this.recorder = recorder;
    this.repositoryService = repositoryService;
    this.spaceService = spaceService;
    this.authenticator = authenticator;
  }

  /**
   * @return an arrival over the platform's services
   */
  public static DocumentArrival getInstance() {
    return new DocumentArrival(DocumentSpaceGuard.getInstance(),
                               ArrivalFailureRecorder.getInstance(),
                               CommonsUtils.getService(RepositoryService.class),
                               CommonsUtils.getService(SpaceService.class),
                               CommonsUtils.getService(Authenticator.class));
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
   * node and carries its own list. Each node takes the folder's entries when
   * its read was checked when it was linked to the entity it is copied from
   * ({@link ArrivalOrigin#linked}), else only when the origin's user could
   * read it at its own source path, the origin's path followed by the node's
   * path below the arriving node: its list as it
   * stands, which a copy and a move keep, without the {@link #ADMINISTRATORS}
   * entry, read through that workspace's access manager ({@link #readsAtSource}), the user's ownership counting only for an exo:owneable node,
   * whose owner a copy keeps; a node they could not read loses its owner's
   * entries and takes nothing, its list becoming the administrators' entry
   * alone, every right, when nothing else is left, and is logged. Each removal commits on its own and is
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
   * @param origin who copied or moved the node, and the path it came from;
   *          a user no one knows reads nothing
   * @return what the arrival did
   */
  public ArrivalOutcome arrive(String workspace, String nodeId, Space space, ArrivalOrigin origin) {
    return run(workspace, nodeId, space, Objects.requireNonNull(origin, "origin"));
  }

  private ArrivalOutcome run(String workspace, String nodeId, Space space, ArrivalOrigin origin) {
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
      recorder.record(ArrivalFailureRecord.arrival(nodeId, workspace, drive, folderId, null, origin));
      outcome.addFailure(nodeId);
      return outcome;
    } finally {
      systemProvider.close();
    }
    for (String id : selection) {
      handle(workspace, id, nodeId, arrivingPath, folderId, folderEntries, space, drive, origin, outcome);
    }
    return outcome;
  }

  /**
   * Applies rules to one node, through a fresh system session, at the node's
   * turn. The node is read by its id and handled only while it still belongs
   * to the request's space: its own path lies in the space's drive or, for a
   * trashed or quarantined node, its restore path does; and, when the request
   * names a path, while the node still lies at or under it, so that a node
   * moved elsewhere in the drive since its selection is skipped. Without a starting
   * list it must carry a list of its own, and a guarded request writes only
   * while that list, null for a node with none, is the expected one. An
   * arrival step's folder, the one it names or the one the node is stored in,
   * must lie in the space's drive by its own path: a folder gone, trashed or
   * moved into another drive leaves the node unwritten, its creator's entry
   * included, and the caller may then apply a removal step alone. The folder exception
   * reads the folder the node is stored in, the folder its restore path lies
   * in, the one it was taken from, for the node trashed or quarantined itself
   * ({@link DocumentSpaceGuard#getStoredParentPath}). An
   * arrival step naming an origin merges its folder's entries when the node's
   * read was checked when it was linked ({@link ArrivalOrigin#linked}), else
   * only when the origin's user could read the node at the path the step
   * names, as {@link #arrive(String, String, Space, ArrivalOrigin)} reads it,
   * the node otherwise losing its owner's entries alone; a step naming no
   * origin merges nothing. When the request counts the access the node keeps
   * for its restore ({@link NodeArrivalRequest#keptAccessCounts}), read on the
   * node at its turn ({@link #getAccessKeptForRestore}), the creator's verdict
   * reads the list plus that access, and an arrival step's origin reads the
   * node through it too: the node is decided on the list it holds once the
   * Recycle Bin's restore gives that access back, after the rules, but on the
   * paths this class's Javadoc names. That access is never
   * written here: the rules still transform the list itself, and a guarded
   * write still compares the list itself. The
   * rules apply in order, from the starting list or the node's current list;
   * a list they leave empty becomes {@link #ADMINISTRATORS} alone, every
   * right, since the repository refuses to save an empty list. The node is
   * written in one write when the result differs from its current list, a
   * document kept checked in checked out for it, a node with no list of its
   * own given one; when the write takes a permission from the node's owner,
   * CREATOR_ACCESS_REMOVED is logged with the request's source. A read or a
   * write that fails leaves the node's list as it is, logged at ERROR with its
   * id; a document kept checked in stays checked out, its checkout committing
   * on its own.
   * Nothing is recorded: the caller records a failure as it needs, with the
   * list read at the node's turn. One window remains: a change committed
   * between the node's read and its write.
   *
   * @param request the node and the rules
   * @return what was done
   */
  public NodeArrivalOutcome handleNode(NodeArrivalRequest request) {
    String nodeId = request.nodeId();
    Space space = request.space();
    Map<String, List<String>> current = null;
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    try {
      ExtendedSession session = (ExtendedSession) systemProvider.getSession(request.workspace(),
                                                                            repositoryService.getCurrentRepository());
      ExtendedNode node;
      String owner;
      Map<String, List<String>> list;
      try {
        try {
          node = (ExtendedNode) session.getNodeByIdentifier(nodeId);
        } catch (ItemNotFoundException e) {
          LOG.debug("Node {} is gone before its turn", nodeId);
          return NodeArrivalOutcome.of(NodeArrivalStatus.GONE, null);
        }
        if (!guard.getDriveRoot(space).equals(guard.getStoredDriveRoot(node))) {
          LOG.debug("Node {} no longer belongs to space {} and is skipped", nodeId, space.getSpaceId());
          return NodeArrivalOutcome.of(NodeArrivalStatus.MOVED_OUT, null);
        }
        if (request.underPath() != null && !isAtOrBelow(node.getPath(), request.underPath())) {
          LOG.debug("Node {} left the path {} before its turn and is skipped", nodeId, request.underPath());
          return NodeArrivalOutcome.of(NodeArrivalStatus.MOVED_OUT, null);
        }
        current = guard.getAccessList(node);
        if (current == null && request.startingList() == null) {
          LOG.debug("Node {} carries no access list of its own and is skipped", nodeId);
          return NodeArrivalOutcome.of(NodeArrivalStatus.NO_LIST, null);
        }
        if (request.guarded() && !isSameList(current, request.expectedList())) {
          LOG.debug("Node {} holds another list than the expected one and is not written", nodeId);
          return NodeArrivalOutcome.of(NodeArrivalStatus.CHANGED, current);
        }
        owner = node.getACL().getOwner();
        String parentPath = guard.getStoredParentPath(node);
        ExtendedNode parent = parentPath != null && session.itemExists(parentPath) ? (ExtendedNode) session.getItem(parentPath)
                                                                                   : null;
        List<Map<String, List<String>>> folderEntries = getFolderEntries(session, parent, request);
        if (folderEntries == null) {
          LOG.debug("The folder an arrival step merges into node {} is gone or lies outside the drive of space {}",
                    nodeId,
                    space.getSpaceId());
          return NodeArrivalOutcome.of(NodeArrivalStatus.FOLDER_OUTSIDE, current);
        }
        Map<String, List<String>> kept = request.keptAccessCounts() ? getAccessKeptForRestore(node) : Map.of();
        list = applySteps(session,
                          node,
                          owner,
                          request.startingList() == null ? current : request.startingList(),
                          kept,
                          parent,
                          folderEntries,
                          request);
      } catch (Exception e) {
        LOG.error("Node {} of space {} could not be read, it is left as it is", nodeId, space.getSpaceId(), e);
        return NodeArrivalOutcome.of(NodeArrivalStatus.FAILED, current);
      }
      if (isSameList(list, current)) {
        return NodeArrivalOutcome.of(NodeArrivalStatus.UNCHANGED, current);
      }
      writeAccessList(node, list);
      boolean ownerLostPermission = removesOwnerPermission(current == null ? Map.of() : current, list, owner);
      if (ownerLostPermission) {
        SpaceSecurityAudit.creatorAccessRemoved(space.getSpaceId(), nodeId, owner, request.source());
      }
      return new NodeArrivalOutcome(NodeArrivalStatus.WRITTEN, current, ownerLostPermission);
    } catch (Exception e) {
      LOG.error("Node {} of space {}: its access list could not be written, it is left as it is", nodeId, space.getSpaceId(), e);
      return NodeArrivalOutcome.of(NodeArrivalStatus.FAILED, current);
    } finally {
      systemProvider.close();
    }
  }

  /**
   * Tells whether a node's own list shows the space keeps it, as a restore
   * from the trash or the quarantine reads a node it brings back: an entry for
   * the managers, or for every membership, of the space's group gives every
   * right. The access the node keeps for its restore is not read: it gives a
   * read alone, never every right.
   *
   * @param accessList a node's own list, null when it has none
   * @param space the space
   * @return true when the list gives the space's managers every right
   */
  public boolean isKeptBySpace(Map<String, List<String>> accessList, Space space) {
    if (accessList == null) {
      return false;
    }
    List<String> everyRight = Arrays.asList(PermissionType.ALL);
    for (String type : new String[] { MANAGER, MembershipEntry.ANY_TYPE }) {
      List<String> granted = accessList.get(type + ":" + space.getGroupId());
      if (granted != null && granted.containsAll(everyRight)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Reads the access a node keeps for its restore from a Recycle Bin, as
   * {@link TrashService#giveKeptAccess} gives it back once the Recycle Bin's
   * restore has run its arrival, but on the paths this class's Javadoc names:
   * a read for each identity it keeps (the all-users access
   * the bin took off its list among them), and a read for the entry of every
   * membership of each space's group it keeps a share with, the entry a
   * space's share writes.
   *
   * @param node a node
   * @return the read given back, identity by identity; empty for a node that
   *         keeps nothing
   * @throws RepositoryException when the node cannot be read
   */
  static Map<String, List<String>> getAccessKeptForRestore(Node node) throws RepositoryException {
    Map<String, List<String>> kept = new LinkedHashMap<>();
    if (!node.isNodeType(TrashService.EXO_RESTORE_ACCESS)) {
      return kept;
    }
    for (String reader : readValues(node, TrashService.RESTORE_READERS)) {
      kept.put(reader, new ArrayList<>(List.of(PermissionType.READ)));
    }
    for (String spaceGroupId : readValues(node, TrashService.RESTORE_SPACES)) {
      kept.put(MembershipEntry.ANY_TYPE + ":" + spaceGroupId, new ArrayList<>(List.of(PermissionType.READ)));
    }
    return kept;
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
    return merged(withoutOwner(node, owner, parentList, parentOwner), folderEntries);
  }

  /**
   * Removes the owner's entries the parent's own list does not grant them.
   *
   * @param node the node's list
   * @param owner the node's owner
   * @param parentList the parent's own list, null when it has none
   * @param parentOwner the parent's owner
   * @return a new list without them
   */
  static Map<String, List<String>> withoutOwner(Map<String, List<String>> node,
                                                String owner,
                                                Map<String, List<String>> parentList,
                                                String parentOwner) {
    Map<String, List<String>> list = copy(node);
    List<String> ownerPermissions = list.get(owner);
    if (ownerPermissions != null) {
      List<String> granted = parentList == null || owner.equals(parentOwner) ? List.of()
                                                                              : parentList.getOrDefault(owner, List.of());
      ownerPermissions.retainAll(granted);
      if (ownerPermissions.isEmpty()) {
        list.remove(owner);
      }
    }
    return list;
  }

  /**
   * Tells whether the owner of a node the space keeps keeps their entry: they
   * are still a member of the space, read again at each call, and no other
   * entry of the list matches them, through a membership they hold, read
   * through the organization's caches, or any. The list is the one the verdict
   * reads: the node's, plus the access it keeps for its restore when the
   * request counts it.
   */
  boolean keepsMember(Space space, String owner, Map<String, List<String>> list) throws Exception {
    if (!spaceService.isMember(space.getId(), owner)) {
      return false;
    }
    Identity identity = null;
    for (String entry : list.keySet()) {
      if (entry.equals(owner)) {
        continue;
      }
      if (IdentityConstants.ANY.equals(entry)) {
        return false;
      }
      if (entry.indexOf(':') >= 0) {
        if (identity == null) {
          identity = authenticator.createIdentity(owner);
        }
        if (identity.isMemberOf(MembershipEntry.parse(entry))) {
          return false;
        }
      }
    }
    return true;
  }

  private void handle(String workspace,
                      String id,
                      String arrivingId,
                      String arrivingPath,
                      String folderId,
                      Map<String, List<String>> folderEntries,
                      Space space,
                      String drive,
                      ArrivalOrigin origin,
                      ArrivalOutcome outcome) {
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    Map<String, List<String>> current = null;
    // the arriving node came from the origin's own path, known before its read
    ArrivalOrigin nodeOrigin = id.equals(arrivingId) ? origin : null;
    try {
      ExtendedSession session = (ExtendedSession) systemProvider.getSession(workspace, repositoryService.getCurrentRepository());
      ExtendedNode node;
      String owner;
      Map<String, List<String>> parentList;
      String parentOwner;
      boolean merges;
      try {
        node = (ExtendedNode) session.getNodeByIdentifier(id);
        String path = node.getPath();
        if (!isAtOrBelow(path, arrivingPath)) {
          LOG.debug("Node {} left the arriving node's path before its turn and is skipped", id);
          return;
        }
        nodeOrigin = origin.path() == null ? origin : origin.at(origin.path() + path.substring(arrivingPath.length()));
        current = guard.getAccessList(node);
        if (current == null) {
          LOG.debug("Node {} no longer carries an access list of its own and is skipped", id);
          return;
        }
        owner = node.getACL().getOwner();
        ExtendedNode parent = (ExtendedNode) node.getParent();
        parentList = guard.getAccessList(parent);
        parentOwner = parent.getACL().getOwner();
        merges = mergesFolderEntries(session, node, Map.of(), nodeOrigin, space);
      } catch (ItemNotFoundException e) {
        LOG.debug("Node {} is gone before its turn and is skipped", id);
        return;
      } catch (Exception e) {
        LOG.error("Arrival of node {} in space {}: the node could not be read, it is left as it is", id, space.getSpaceId(), e);
        recorder.record(ArrivalFailureRecord.arrival(id, workspace, drive, folderId, null, recorded(origin, nodeOrigin)));
        outcome.addFailure(id);
        return;
      }
      Map<String, List<String>> list = merges ? arrivingList(current, owner, parentList, parentOwner, folderEntries)
                                              : orAdministrators(withoutOwner(current, owner, parentList, parentOwner));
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
      recorder.record(ArrivalFailureRecord.arrival(id, workspace, drive, folderId, current, recorded(origin, nodeOrigin)));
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
    if (!node.isNodeType(EXO_PRIVILEGEABLE)) {
      node.addMixin(EXO_PRIVILEGEABLE);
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

  /**
   * Reads the entries each arrival step merges: those of the folder it names,
   * or of the folder the node is stored in, while that folder lies in the
   * space's drive by its own path.
   *
   * @return the entries by step, null for a step that merges none; null when
   *         a folder is gone or lies outside the drive
   */
  private List<Map<String, List<String>>> getFolderEntries(ExtendedSession session,
                                                           ExtendedNode parent,
                                                           NodeArrivalRequest request) throws RepositoryException {
    String drive = guard.getDriveRoot(request.space());
    List<Map<String, List<String>>> entries = new ArrayList<>();
    for (NodeArrivalStep step : request.steps()) {
      if (step.rule() != NodeArrivalRule.ARRIVAL) {
        entries.add(null);
        continue;
      }
      ExtendedNode folder = step.folderId() == null ? parent : getFolder(session, step.folderId());
      if (folder == null || !drive.equals(guard.getDriveRootOf(folder.getPath()))) {
        return null; // NOSONAR no step is applied when one of them has no folder to merge
      }
      entries.add(getEntries(folder));
    }
    return entries;
  }

  private ExtendedNode getFolder(ExtendedSession session, String folderId) throws RepositoryException {
    try {
      return (ExtendedNode) session.getNodeByIdentifier(folderId);
    } catch (ItemNotFoundException e) {
      return null;
    }
  }

  /**
   * Applies the steps to the starting list, the access the node keeps for its
   * restore, empty unless the request counts it, read by the verdicts alone.
   */
  private Map<String, List<String>> applySteps(ExtendedSession session,
                                               ExtendedNode node,
                                               String owner,
                                               Map<String, List<String>> start,
                                               Map<String, List<String>> kept,
                                               ExtendedNode parent,
                                               List<Map<String, List<String>>> folderEntries,
                                               NodeArrivalRequest request) throws Exception {
    Map<String, List<String>> parentList = parent == null ? null : guard.getAccessList(parent);
    String parentOwner = parent == null ? null : parent.getACL().getOwner();
    Map<String, List<String>> list = copy(start);
    for (int i = 0; i < request.steps().size(); i++) {
      NodeArrivalStep step = request.steps().get(i);
      Map<String, List<String>> withoutOwner = withoutOwner(list, owner, parentList, parentOwner);
      list = switch (step.rule()) {
      case ARRIVAL -> mergesFolderEntries(session, node, kept, step.origin(), request.space()) ? merged(withoutOwner,
                                                                                                       folderEntries.get(i))
                                                                                              : withoutOwner;
      case REMOVAL -> withoutOwner;
      case MEMBER_KEEP -> list.containsKey(owner) && keepsMember(request.space(), owner, merged(list, kept)) ? list
                                                                                                            : withoutOwner;
      };
    }
    return orAdministrators(list);
  }

  /**
   * Tells whether an arrival merges the folder's entries into a node: when its
   * read was checked when it was linked to the entity it is copied from
   * ({@link ArrivalOrigin#linked}), else when the origin's user could read it
   * at the path it came from, through its list or the access it keeps for its
   * restore when that counts; never without an origin, whose user is not
   * known. A node that takes no entries is logged.
   *
   * @param kept the access the node keeps for its restore, read as part of its
   *          list; empty when it does not count
   */
  boolean mergesFolderEntries(ExtendedSession session,
                              ExtendedNode node,
                              Map<String, List<String>> kept,
                              ArrivalOrigin origin,
                              Space space) throws RepositoryException {
    if (origin != null && (origin.readChecked() || readsAtSource(session, node, kept, origin))) {
      return true;
    }
    LOG.info("Node {} arrives in space {} without its folder's entries: {} could not read it at {},"
        + " the platform administrators' entry not counted",
             node.getIdentifier(),
             space.getSpaceId(),
             origin == null || origin.actorId() == null ? "no identified user" : origin.actorId(),
             origin == null ? null : origin.path());
    return false;
  }

  /**
   * Tells whether the user an origin names could read a node at the path it
   * came from: its list as it stands, which a copy and a move keep, through
   * the access manager of the workspace it came from. The
   * {@link #ADMINISTRATORS} entry is left out: every platform administrator
   * holds it, whatever their membership type, and it stands on the list this
   * class writes when it would leave one empty and on the lists documents
   * writes outside a personal drive, so it tells nothing of what the user could read; an entry naming
   * one membership type of that group is a share to its holders and counts.
   * The user's ownership counts only for an exo:owneable
   * node, whose owner a copy keeps, and only at that path; a copy of a node
   * that is not owneable takes its destination folder's owner. A user no one
   * knows, or whose identity cannot be built, reads nothing. The access a
   * node keeps for its restore from a Recycle Bin, when it counts, is read as
   * part of its list: a user who reads a restored node only through the
   * all-users access the bin kept aside could read it in the trash.
   *
   * @param session a session of the node's workspace
   * @param node the node, at its destination
   * @param kept the access the node keeps for its restore, read as part of its
   *          list; empty when it does not count
   * @param origin who brought the node and the path it came from, the node's
   *          own
   * @return true when that user could read the node there through an entry
   *         other than {@link #ADMINISTRATORS}
   * @throws RepositoryException when the node's list or the access manager
   *           cannot be read
   */
  boolean readsAtSource(ExtendedSession session,
                        ExtendedNode node,
                        Map<String, List<String>> kept,
                        ArrivalOrigin origin) throws RepositoryException {
    Identity actor = getActor(origin);
    if (actor == null) {
      return false;
    }
    QPath path = null;
    if (origin.path() != null && node.isNodeType(EXO_OWNEABLE)) {
      path = session.getLocationFactory().parseAbsPath(origin.path()).getInternalPath();
    }
    String workspace = origin.workspace() == null ? session.getWorkspace().getName() : origin.workspace();
    return readsWithoutAdministrators(workspace, node, kept, actor, path);
  }

  /**
   * Tells whether a user reads a node where it stands without the
   * {@link #ADMINISTRATORS} entry, the rule {@link #readsAtSource} applies to
   * an arriving node: the node's own list as it stands, that entry left out,
   * tested for the user's identity through the access manager of the node's
   * workspace at the node's own path, as a session of that user checks a read,
   * with no session of theirs. The user's ownership counts as in such a
   * session: in their own personal folder only. A link is read as itself,
   * never as its target.
   *
   * @param node a node, read through any session
   * @param identity the user's identity, its memberships resolved; null reads
   *          nothing
   * @return true when the user reads the node through an entry other than
   *         {@link #ADMINISTRATORS}
   * @throws RepositoryException when the node's list, its path or the access
   *           manager cannot be read
   */
  public boolean readsWithoutAdministrators(Node node, Identity identity) throws RepositoryException {
    if (identity == null) {
      return false;
    }
    ExtendedSession session = (ExtendedSession) node.getSession();
    QPath path = session.getLocationFactory().parseAbsPath(node.getPath()).getInternalPath();
    return readsWithoutAdministrators(session.getWorkspace().getName(), (ExtendedNode) node, Map.of(), identity, path);
  }

  private boolean readsWithoutAdministrators(String workspace,
                                             ExtendedNode node,
                                             Map<String, List<String>> kept,
                                             Identity identity,
                                             QPath path) throws RepositoryException {
    return getAccessManager(workspace).hasPermission(withoutAdministrators(node.getACL(), kept),
                                                     new String[] { PermissionType.READ },
                                                     identity,
                                                     path);
  }

  /**
   * @param kept the access the node keeps for its restore, added to the list
   * @return a copy of a list, its owner kept, with the access kept added,
   *         without any {@link #ADMINISTRATORS} entry
   */
  private static AccessControlList withoutAdministrators(AccessControlList acl, Map<String, List<String>> kept) {
    List<AccessControlEntry> entries = new ArrayList<>();
    for (AccessControlEntry entry : acl.getPermissionEntries()) {
      if (!ADMINISTRATORS.equals(entry.getIdentity())) {
        entries.add(entry);
      }
    }
    kept.forEach((identity, permissions) -> {
      if (!ADMINISTRATORS.equals(identity)) {
        permissions.forEach(permission -> entries.add(new AccessControlEntry(identity, permission)));
      }
    });
    return new AccessControlList(acl.getOwner(), entries);
  }

  /**
   * @return the access manager a session of a workspace of the current
   *         repository checks with: the workspace's own when one is
   *         configured, else the repository's
   */
  AccessManager getAccessManager(String workspace) throws RepositoryException {
    ManageableRepository repository = repositoryService.getCurrentRepository();
    AccessManager manager = (AccessManager) repository.getWorkspaceContainer(workspace).getComponent(AccessManager.class);
    if (manager == null) {
      throw new RepositoryException("Workspace " + workspace + " has no access manager");
    }
    return manager;
  }

  private Identity getActor(ArrivalOrigin origin) {
    if (origin.actor() != null || origin.actorId() == null) {
      return origin.actor();
    }
    try {
      return authenticator.createIdentity(origin.actorId());
    } catch (Exception e) {
      LOG.warn("The identity of user {} could not be built: they read nothing the arrival handles", origin.actorId(), e);
      return null;
    }
  }

  /**
   * @return the origin a failure record names: the node's own, the arrival's
   *         with no path for a node below the arriving one whose path was not
   *         read
   */
  private static ArrivalOrigin recorded(ArrivalOrigin origin, ArrivalOrigin nodeOrigin) {
    return nodeOrigin == null ? origin.at(null) : nodeOrigin;
  }

  /**
   * @return the list, or the administrators' entry alone, every right, when
   *         it is empty, since the repository refuses to save an empty list
   */
  private static Map<String, List<String>> orAdministrators(Map<String, List<String>> list) {
    if (list.isEmpty()) {
      list.put(ADMINISTRATORS, new ArrayList<>(Arrays.asList(PermissionType.ALL)));
    }
    return list;
  }

  private static Map<String, List<String>> merged(Map<String, List<String>> list, Map<String, List<String>> folderEntries) {
    Map<String, List<String>> merged = copy(list);
    folderEntries.forEach((identity, permissions) -> {
      List<String> held = merged.computeIfAbsent(identity, key -> new ArrayList<>());
      permissions.stream().filter(permission -> !held.contains(permission)).forEach(held::add);
    });
    return merged;
  }

  private static Map<String, List<String>> copy(Map<String, List<String>> list) {
    Map<String, List<String>> copy = new LinkedHashMap<>();
    list.forEach((identity, permissions) -> copy.put(identity, new ArrayList<>(permissions)));
    return copy;
  }

  /**
   * Compares two lists identity by identity, whatever the order of their
   * permissions
   */
  private static boolean isSameList(Map<String, List<String>> first, Map<String, List<String>> second) {
    return Objects.equals(asSets(first), asSets(second));
  }

  private static Map<String, Set<String>> asSets(Map<String, List<String>> list) {
    if (list == null) {
      return null; // NOSONAR a node with no list of its own is told apart from an empty list
    }
    Map<String, Set<String>> sets = new HashMap<>();
    list.forEach((identity, permissions) -> sets.put(identity, new HashSet<>(permissions)));
    return sets;
  }

  private static List<String> readValues(Node node, String property) throws RepositoryException {
    List<String> values = new ArrayList<>();
    if (node.hasProperty(property)) {
      for (Value value : node.getProperty(property).getValues()) {
        values.add(value.getString());
      }
    }
    return values;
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
