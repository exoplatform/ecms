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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.apache.commons.lang3.StringUtils;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.services.cms.BasePath;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.AccessControlEntry;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;

import io.meeds.social.space.security.SpaceSecurityAudit;
import io.meeds.social.space.security.model.SpaceSecuritySettings;
import io.meeds.social.space.security.service.SpaceSecurityService;

/**
 * Decides, from the document as stored, which space a document belongs to,
 * and opens the operations that decide whether the platform may grant access
 * to it on a user's behalf under the space's security settings.
 */
public class DocumentSpaceGuard {

  public static final String   EXO_RESTORE_PATH          = "exo:restorePath";

  public static final String   EXO_RESTORE_LOCATION      = "exo:restoreLocation";

  public static final String   ACCESS_MANAGEMENT_LIMITED = "documents.space.accessManagementLimited";

  public static final String   KEPT_INSIDE_SHARE         = "documents.space.keptInside.share";

  public static final String   CHANGE_PERMISSIONS_ACTION = "changePermissions";

  public static final String   KEPT_INSIDE_COPY_MOVE_SHORTCUT = "documents.space.keptInside.copyMoveShortcut";

  public static final String   MOVE_ATTACHMENT_ACTION    = "moveAttachment";

  public static final String   KEPT_INSIDE_DOWNLOAD      = "documents.space.keptInside.download";

  public static final String   DOWNLOAD_ACTION           = "download";

  /** The stored types a reading route serves of an image only */
  public static final List<String> IMAGE_TYPES           = List.of("image/");

  /** The stored types the legacy WebDAV's readers display: images, and the players' video and audio */
  public static final List<String> MEDIA_TYPES           = List.of("image/", "video/", "audio/");

  private static final String  EXO_PRIVILEGEABLE         = "exo:privilegeable";

  private static final String  NT_FILE                   = "nt:file";

  private static final String  NT_RESOURCE               = "nt:resource";

  private static final String  NT_FROZEN_NODE            = "nt:frozenNode";

  private static final String  JCR_CONTENT               = "jcr:content";

  private static final String  JCR_MIME_TYPE             = "jcr:mimeType";

  private static final Log     LOG                       = ExoLogger.getLogger(DocumentSpaceGuard.class);

  private static final String  SPACES_SEGMENT   = "/spaces/";

  /** The documents' mark of a folder of the bin, which is never an item deleted */
  private static final String  EXO_RECYCLE_BIN_FOLDER = "exo:recycleBinFolder";

  /** The root of the documents the DLP quarantines, which carry their restore path */
  private static final String  QUARANTINE_ROOT  = "/Quarantine";

  private static final String  PERSONAL_DRIVE_FOLDER = "Private";

  private static final String  SPACE_DRIVE_FOLDER    = "Documents";

  private final SpaceService   spaceService;

  private final SpaceSecurityService spaceSecurityService;

  private final NodeHierarchyCreator nodeHierarchyCreator;

  private final LinkManager    linkManager;

  private final TrashService   trashService;

  private final RepositoryService repositoryService;

  public DocumentSpaceGuard(SpaceService spaceService,
                            SpaceSecurityService spaceSecurityService,
                            NodeHierarchyCreator nodeHierarchyCreator,
                            LinkManager linkManager,
                            TrashService trashService,
                            RepositoryService repositoryService) {
    this.spaceService = spaceService;
    this.spaceSecurityService = spaceSecurityService;
    this.nodeHierarchyCreator = nodeHierarchyCreator;
    this.linkManager = linkManager;
    this.trashService = trashService;
    this.repositoryService = repositoryService;
  }

  /**
   * @return a guard over the platform's services
   */
  public static DocumentSpaceGuard getInstance() {
    return new DocumentSpaceGuard(CommonsUtils.getService(SpaceService.class),
                                  CommonsUtils.getService(SpaceSecurityService.class),
                                  CommonsUtils.getService(NodeHierarchyCreator.class),
                                  CommonsUtils.getService(LinkManager.class),
                                  CommonsUtils.getService(TrashService.class),
                                  CommonsUtils.getService(RepositoryService.class));
  }

  /**
   * Resolves the space a document belongs to from its stored path: a version
   * by its versionable node, a symlink by its target, a trashed or
   * quarantined node by the restore path of the node trashed or quarantined
   * with it, the outermost below the trash home or the quarantine root that
   * carries exo:restoreLocation, a folder of the bin left aside, whatever
   * folders of the bin lie between that node and the trash home, read through
   * a system session ({@link #getRestoreLocation}). The path alone decides
   * otherwise: nothing above the document is read with the caller's session,
   * which may not read the folders above its own drive. A personal drive
   * belongs to no space; a sub-space is a space of its own.
   *
   * @param node a document, a version, a symlink or a folder
   * @return the space whose drive holds it, or null
   * @throws RepositoryException when the node, its target or its versionable
   *           node cannot be read, or the trash home for a trashed node: the
   *           caller fails closed
   */
  public Space getDocumentSpace(Node node) throws RepositoryException {
    Node document = node;
    if (document.isNodeType("nt:frozenNode")) {
      String versionableId = document.getProperty("jcr:frozenUuid").getString();
      document = ((ExtendedSession) document.getSession()).getNodeByIdentifier(versionableId);
    }
    if (linkManager.isLink(document)) {
      document = linkManager.getTarget(document, true);
    }
    return getPathSpace(getStoredPath(document));
  }

  /**
   * Reads, from a path alone, the space whose drive it lies in, as
   * {@link #getDocumentSpace} reads a stored path. The node need not exist,
   * and no link on the path is followed.
   *
   * @param path a node's path
   * @return the space whose drive holds the path, or null
   */
  public Space getPathSpace(String path) {
    String spacesRoot = nodeHierarchyCreator.getJcrPath(BasePath.CMS_GROUPS_PATH) + SPACES_SEGMENT;
    if (path == null || !path.startsWith(spacesRoot)) {
      return null;
    }
    String groupName = StringUtils.substringBefore(path.substring(spacesRoot.length()), "/");
    return StringUtils.isBlank(groupName) ? null : spaceService.getSpaceByGroupId(SPACES_SEGMENT + groupName);
  }

  /**
   * Reads "Keep documents inside the space" from the space's committed
   * settings. A space whose settings row is gone, or whose settings cannot be
   * read, is taken to keep its documents inside: a refusal it decides fails
   * closed.
   *
   * @param space a space
   * @return whether the space keeps its documents inside
   */
  public boolean isDocumentsKeptInside(Space space) {
    try {
      return spaceSecurityService.isDocumentsKeptInside(spaceSecurityService.getSettings(space.getSpaceId()));
    } catch (ObjectNotFoundException e) {
      return true;
    } catch (RuntimeException e) {
      LOG.warn("Whether space {} keeps its documents inside could not be read: taken as kept inside", space.getSpaceId(), e);
      return true;
    }
  }

  /**
   * Decides a copy, a move or a shortcut of a document under "Keep documents
   * inside the space": while its space keeps its documents inside, the
   * document may go only to a folder of that same space. Another space, a
   * sub-space, a personal drive or a folder in no space is outside it, and so
   * is a destination whose space cannot be read. Nobody is exempt.
   *
   * @param source the document copied, moved or linked to; a symlink is
   *          decided as its target
   * @param destination the folder it goes to, a folder shortcut deciding as
   *          its target; null when it cannot be read
   * @return the space the operation would take the document out of, whose
   *         "Keep documents inside the space" refuses it; null when the
   *         document may go there
   * @throws RepositoryException when the source's space cannot be read: the
   *           caller writes nothing
   */
  public Space getLeftKeptInsideSpace(Node source, Node destination) throws RepositoryException {
    Space space = getDocumentSpace(source);
    if (space == null || !isDocumentsKeptInside(space)) {
      return null;
    }
    return isInSpace(destination, space) ? null : space;
  }

  /**
   * Refuses, as {@link #getLeftKeptInsideSpace} decides, a copy, a move or a
   * shortcut that would take a document out of its space.
   *
   * @param source the document copied, moved or linked to
   * @param destination the folder it goes to; null when it cannot be read
   * @param action the operation, reported when the refusal is logged
   * @throws DocumentKeptInsideRefusedException when the operation leaves a
   *           space keeping its documents inside, carrying the identifier of
   *           the document decided, a symlink's target's
   *           ({@link #getDocumentIdentifier})
   * @throws RepositoryException when the source's space cannot be read
   */
  public void checkCanLeaveSpace(Node source, Node destination, String action) throws DocumentKeptInsideRefusedException,
                                                                                     RepositoryException {
    Space space = getLeftKeptInsideSpace(source, destination);
    if (space != null) {
      throw new DocumentKeptInsideRefusedException(KEPT_INSIDE_COPY_MOVE_SHORTCUT,
                                                   space.getSpaceId(),
                                                   getDocumentIdentifier(source),
                                                   action);
    }
  }

  /**
   * Reads, as {@link #getDocumentSpace} resolves it, the space a document
   * belongs to when that space keeps its documents inside: nobody may
   * download such a document, and a reading route serves it only as what a
   * browser displays (D-18). Each space is decided once per map, so a request
   * deciding several documents reads a space's settings once.
   *
   * @param node a document, a version, a symlink or a folder; a symlink whose
   *          target is gone is decided by its own stored path
   * @param decided the spaces already decided by this request, by id, which
   *          this call completes
   * @return the space keeping its documents inside that holds the document,
   *         or null
   * @throws RepositoryException when the document's space cannot be read: the
   *           caller fails closed
   */
  public Space getKeptInsideSpace(Node node, Map<Long, Boolean> decided) throws RepositoryException {
    Space space = getDecidedSpace(node);
    return space != null && decided.computeIfAbsent(space.getSpaceId(), spaceId -> isDocumentsKeptInside(space)) ? space : null;
  }

  /**
   * Tells, for a control's display only, whether the space of a document keeps
   * its documents inside: read from the space's cached display settings, as
   * every listing reads them (TR-P1), never from the committed row a refusal
   * decides on ({@link #getKeptInsideSpace}). A control the flag disables is a
   * convenience, the routes refuse. The space is resolved as
   * {@link #getKeptInsideSpace} resolves it; a space whose display settings
   * cannot be read flags the document.
   *
   * @param node a document, a version, a symlink or a folder
   * @param decided the spaces already decided by this listing, by id, which
   *          this call completes
   * @return whether the document's download controls are shown disabled
   * @throws RepositoryException when the document's space cannot be read: the
   *           caller flags the document
   */
  public boolean isShownKeptInside(Node node, Map<Long, Boolean> decided) throws RepositoryException {
    Space space = getDecidedSpace(node);
    return space != null && decided.computeIfAbsent(space.getSpaceId(), spaceId -> isDocumentsKeptInsideShown(space));
  }

  /**
   * Refuses the download of a document whose space keeps its documents inside,
   * as {@link #getKeptInsideSpace} decides it. Nobody is exempt.
   *
   * @param node the document asked for; a symlink is decided as its target, a
   *          version as its versionable document
   * @param action the operation, reported when the refusal is logged
   * @throws DocumentKeptInsideRefusedException when the document's space keeps
   *           its documents inside, carrying the code
   *           {@link #KEPT_INSIDE_DOWNLOAD} and the identifier of the document
   *           decided ({@link #getDocumentIdentifier})
   * @throws RepositoryException when the document's space cannot be read: the
   *           caller fails closed
   */
  public void checkCanDownload(Node node, String action) throws DocumentKeptInsideRefusedException, RepositoryException {
    Space space = getKeptInsideSpace(node, new HashMap<>());
    if (space != null) {
      throw newDownloadRefusal(space, node, action);
    }
  }

  /**
   * @param space the space keeping its documents inside that holds the
   *          document, as {@link #getKeptInsideSpace} returns it
   * @param node the document asked for
   * @param action the operation, reported when the refusal is logged
   * @return the refusal of a download of the document, with the code
   *         {@link #KEPT_INSIDE_DOWNLOAD}, naming the document decided
   *         ({@link #getDocumentIdentifier}); a reading route that serves the
   *         document only as what a browser displays answers it for anything
   *         else
   * @throws RepositoryException when the node's own identifier cannot be read
   */
  public DocumentKeptInsideRefusedException newDownloadRefusal(Space space, Node node, String action) throws RepositoryException {
    return new DocumentKeptInsideRefusedException(KEPT_INSIDE_DOWNLOAD, space.getSpaceId(), getDocumentIdentifier(node), action);
  }

  /**
   * Tells whether a file's content is stored with one of the given types, as
   * its jcr:mimeType holds it: the type the file was stored with, never one
   * guessed from its name or asked by the client.
   *
   * @param file an nt:file, the frozen node of an nt:file's version, or an
   *          nt:resource
   * @param typePrefixes the accepted types, each a top-level type and its
   *          slash ({@link #IMAGE_TYPES}, {@link #MEDIA_TYPES})
   * @return true when the stored type starts with one of them, whatever its
   *         case; false for any other node, and for a content that stores no
   *         type
   * @throws RepositoryException when the node or its content cannot be read
   */
  public static boolean isStoredAs(Node file, List<String> typePrefixes) throws RepositoryException {
    String mimeType = getStoredMimeType(file);
    if (mimeType == null) {
      return false;
    }
    String storedType = mimeType.trim().toLowerCase(Locale.ROOT);
    return typePrefixes.stream().anyMatch(storedType::startsWith);
  }

  /**
   * Decides a move as {@link #getLeftKeptInsideSpace} decides it, but for a
   * shortcut that stays in the personal documents of the user who moves it: a
   * shortcut to a space's document lying in that user's personal drive may
   * move to that drive's root or to any folder under it, since it gives
   * nobody new access there; copying it, or moving it anywhere else, is
   * decided as its target. A document of a space lies in its space's drive,
   * so only a shortcut can lie in a personal drive and be decided as a space's
   * document. The paths compared are those the repository reports: the
   * shortcut's own, and the destination's, a folder shortcut followed to its
   * target through a system session; the personal drive is the Private folder
   * of the user's home, read through a system session. When any of them cannot
   * be read, the move is decided as its target.
   *
   * @param source the document moved; a symlink is decided as its target
   * @param destination the folder it goes to, a folder shortcut deciding as
   *          its target; null when it cannot be read
   * @param username the user who moves it
   * @return the space the move would take the document out of, whose "Keep
   *         documents inside the space" refuses it; null when the document may
   *         go there
   * @throws RepositoryException when the source's space cannot be read: the
   *           caller writes nothing
   */
  public Space getLeftKeptInsideSpaceOnMove(Node source, Node destination, String username) throws RepositoryException {
    Space space = getLeftKeptInsideSpace(source, destination);
    return space == null || staysInPersonalDrive(source, destination, username) ? null : space;
  }

  /**
   * Names the document a decision on a node is about, as
   * {@link #getDocumentSpace} resolves it for a symlink: its target, read
   * through a system session. A refusal is logged with this identifier, next
   * to the space it names.
   *
   * @param node a document, a folder or a symlink
   * @return the target's identifier for a symlink, the node's own otherwise or
   *         when the target cannot be read
   * @throws RepositoryException when the node's own identifier cannot be read
   */
  public String getDocumentIdentifier(Node node) throws RepositoryException {
    if (linkManager.isLink(node)) {
      try {
        return ((ExtendedNode) linkManager.getTarget(node, true)).getIdentifier();
      } catch (RepositoryException e) {
        LOG.debug("The target of a symlink could not be read: it is named by its own identifier", e);
      }
    }
    return ((ExtendedNode) node).getIdentifier();
  }

  /**
   * @param space a space
   * @return the path of the space's drive, at or under which lies every node
   *         that {@link #getDocumentSpace} resolves to the space by its own
   *         path; a version, a symlink, or a trashed or quarantined node it
   *         resolves to the space by another path need not lie there
   */
  public String getDriveRoot(Space space) {
    return nodeHierarchyCreator.getJcrPath(BasePath.CMS_GROUPS_PATH) + space.getGroupId();
  }

  /**
   * Reads, from a path alone, the space drive it lies in, as
   * {@link #getDocumentSpace} reads a stored path: the segment after the
   * spaces' root names the drive, never a prefix of it.
   *
   * @param path a node's path
   * @return the path of the space drive holding it, or null for a path
   *         outside every space drive
   */
  public String getDriveRootOf(String path) {
    String spacesRoot = nodeHierarchyCreator.getJcrPath(BasePath.CMS_GROUPS_PATH) + SPACES_SEGMENT;
    if (path == null || !path.startsWith(spacesRoot)) {
      return null;
    }
    String groupName = StringUtils.substringBefore(path.substring(spacesRoot.length()), "/");
    return StringUtils.isBlank(groupName) ? null : spacesRoot + groupName;
  }

  /**
   * Reads the space drive a node belongs to by its own stored path: its path,
   * or, for a trashed or quarantined node, the path its restore path gives
   * it. A link is not followed to its target.
   *
   * @param node a node
   * @return the path of the space drive holding it, or null for a node
   *         outside every space drive
   * @throws RepositoryException when the node's path or its restore path
   *           cannot be read, or the trash home for a trashed node
   */
  public String getStoredDriveRoot(Node node) throws RepositoryException {
    return getDriveRootOf(getStoredPath(node));
  }

  /**
   * Reads the path of the folder a node lies in where it is stored: its
   * parent's path, or, for the node trashed or quarantined itself (see
   * {@link #getRestoreLocation}), the parent of its restore path, the folder
   * it was taken from, whether it lies directly under the trash home or under
   * a folder of the bin. A node deeper in a trashed or quarantined folder
   * keeps its parent.
   *
   * @param node a node
   * @return the folder's path, null for the node trashed or quarantined with
   *         no restore path, and for any other node directly under the trash
   *         home or the quarantine root, a folder of the bin included
   * @throws RepositoryException when the node's path, its restore location or
   *           the trash home for a trashed node cannot be read
   */
  public String getStoredParentPath(Node node) throws RepositoryException {
    String path = node.getPath();
    int index = path.lastIndexOf('/');
    String parentPath = index > 0 ? path.substring(0, index) : "/";
    String root = getTrashOrQuarantineRoot(node);
    if (root == null) {
      return parentPath;
    }
    RestoreLocation location = getRestoreLocation(node.getSession().getWorkspace().getName(), root, path);
    if (location == null || !location.itemPath().equals(path)) {
      return parentPath.equals(root) ? null : parentPath;
    }
    String restorePath = location.restorePath();
    int restoreIndex = restorePath == null ? -1 : restorePath.lastIndexOf('/');
    return restoreIndex > 0 ? restorePath.substring(0, restoreIndex) : null;
  }

  /**
   * @param actor the user on whose behalf the platform grants access, null
   *          when unknown
   * @param source the grant's source, reported when it is skipped
   * @return an operation deciding grants, reading each space's settings once
   */
  public DocumentGrantOperation newGrantOperation(String actor, String source) {
    return new DocumentGrantOperation(this, spaceSecurityService, actor, source);
  }

  /**
   * Decides, on the committed settings and rows, whether the user may change
   * the document's access list under its space's "Limit Access Management"
   * setting. A refusal is logged with its channel; a document whose space or
   * settings cannot be read is refused.
   *
   * @param document a document, a version, a symlink or a folder
   * @param username the user changing the access list
   * @param channel the channel of the change, reported on a refusal; null to
   *          decide without reporting
   * @return true when the change may be made
   */
  public boolean canManageAccess(Node document, String username, String channel) {
    return getAccessChangeRefusal(document, username, channel, false) == null;
  }

  /**
   * Decides, on the committed settings and roles read once, a change of the
   * document's access list made by a request whose entries are not told apart,
   * the WebDAV ACL method. "Limit Access Management" decides as
   * {@link #canManageAccess}, then "Keep documents inside the space" refuses
   * every such change, since the list may hold an entry outside the space. A
   * refusal is logged with its channel; a document whose space or settings
   * cannot be read is refused.
   *
   * @param document a document, a version, a symlink or a folder
   * @param username the user changing the access list
   * @param channel the channel of the change, reported on a refusal; null to
   *          decide without reporting
   * @return null when the change may be made, else the code of the rule
   *         refusing it
   */
  public String getAccessListChangeRefusal(Node document, String username, String channel) {
    return getAccessChangeRefusal(document, username, channel, true);
  }

  private String getAccessChangeRefusal(Node document, String username, String channel, boolean keptInsideRefuses) {
    try {
      Space space = getDocumentSpace(document);
      if (space == null) {
        return null;
      }
      SpaceSecuritySettings settings = spaceSecurityService.getSettings(space.getSpaceId());
      String refusal;
      if (!spaceSecurityService.canManageDocumentsAccess(space, settings, username)) {
        refusal = ACCESS_MANAGEMENT_LIMITED;
      } else if (keptInsideRefuses && spaceSecurityService.isDocumentsKeptInside(settings)) {
        refusal = KEPT_INSIDE_SHARE;
      } else {
        return null;
      }
      if (channel != null) {
        SpaceSecurityAudit.actionRefused(space.getSpaceId(),
                                         ((ExtendedNode) document).getIdentifier(),
                                         CHANGE_PERMISSIONS_ACTION,
                                         username,
                                         channel);
      }
      return refusal;
    } catch (Exception e) {
      LOG.warn("Access list change refused: the document's space settings could not be read", e);
      return ACCESS_MANAGEMENT_LIMITED;
    }
  }

  /**
   * @param node a node
   * @return the node's own access list, identity by identity, or null when it
   *         has none and reads its parent's
   * @throws RepositoryException when the list cannot be read
   */
  public Map<String, List<String>> getAccessList(Node node) throws RepositoryException {
    if (!node.isNodeType(EXO_PRIVILEGEABLE)) {
      return null;
    }
    Map<String, List<String>> accessList = new LinkedHashMap<>();
    for (AccessControlEntry entry : ((ExtendedNode) node).getACL().getPermissionEntries()) {
      accessList.computeIfAbsent(entry.getIdentity(), identity -> new ArrayList<>()).add(entry.getPermission());
    }
    return accessList;
  }

  /**
   * @param space a space
   * @param document a node of the workspace that holds the space's drive
   * @return the identities of the access list of the space's drive root, read
   *         through a system session; empty when it cannot be read, so that no
   *         identity is taken inside the space on its strength
   */
  public Set<String> getDriveRootIdentities(Space space, Node document) {
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    try {
      Session session = systemProvider.getSession(document.getSession().getWorkspace().getName(),
                                                  repositoryService.getCurrentRepository());
      String driveRootPath = getDriveRoot(space) + "/" + SPACE_DRIVE_FOLDER;
      if (!session.itemExists(driveRootPath)) {
        return Set.of();
      }
      Map<String, List<String>> accessList = getAccessList((Node) session.getItem(driveRootPath));
      return accessList == null ? Set.of() : Set.copyOf(accessList.keySet());
    } catch (Exception e) {
      LOG.warn("The access list of the drive of space {} could not be read: none of its identities is taken inside",
               space.getId(),
               e);
      return Set.of();
    } finally {
      systemProvider.close();
    }
  }

  /**
   * Puts back an access list read before a change, through the node's
   * permission API, and saves the node. A change such as a version restore may
   * have taken the node's own access list away, or given it one: the node gets
   * one again, or reads its parent's again. A node a restore left checked in
   * is checked out to be written, as documents are kept.
   *
   * @param node a node
   * @param accessList the access list to keep, null for the parent's
   * @throws RepositoryException when the list cannot be written
   */
  public void restoreAccessList(Node node, Map<String, List<String>> accessList) throws RepositoryException {
    Map<String, List<String>> current = getAccessList(node);
    if (Objects.equals(current, accessList)) {
      return;
    }
    if (!node.isCheckedOut()) {
      node.checkout();
    }
    if (accessList == null) {
      node.removeMixin(EXO_PRIVILEGEABLE);
      node.save();
      return;
    }
    if (current == null) {
      node.addMixin(EXO_PRIVILEGEABLE);
      current = getAccessList(node);
    }
    ExtendedNode extendedNode = (ExtendedNode) node;
    for (String identity : current.keySet()) {
      if (!accessList.containsKey(identity)) {
        extendedNode.removePermission(identity);
      }
    }
    for (Map.Entry<String, List<String>> entry : accessList.entrySet()) {
      if (!entry.getValue().equals(current.get(entry.getKey()))) {
        extendedNode.setPermission(entry.getKey(), entry.getValue().toArray(new String[0]));
      }
    }
    node.save();
  }

  /**
   * @return whether a node lies under the personal drive of a user and a
   *         folder, a folder shortcut followed to its target, is that drive or
   *         lies under it
   */
  private boolean staysInPersonalDrive(Node source, Node destination, String username) {
    if (destination == null || StringUtils.isBlank(username)) {
      return false;
    }
    try {
      String driveRoot = getPersonalDriveRoot(username);
      Node folder = linkManager.isLink(destination) ? linkManager.getTarget(destination, true) : destination;
      String folderPath = folder.getPath();
      return source.getPath().startsWith(driveRoot + "/")
          && (folderPath.equals(driveRoot) || folderPath.startsWith(driveRoot + "/"));
    } catch (Exception e) {
      LOG.warn("Whether a move keeps a shortcut in the personal drive of {} could not be read: decided as its target",
               username,
               e);
      return false;
    }
  }

  /**
   * @param username a user
   * @return the path of the user's personal drive: the Private folder of the
   *         user's home, read through a system session
   * @throws Exception when the user's home cannot be read
   */
  protected String getPersonalDriveRoot(String username) throws Exception {
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    try {
      return nodeHierarchyCreator.getUserNode(systemProvider, username).getPath() + "/" + PERSONAL_DRIVE_FOLDER;
    } finally {
      systemProvider.close();
    }
  }

  private boolean isInSpace(Node node, Space space) {
    if (node == null) {
      return false;
    }
    try {
      Space nodeSpace = getDocumentSpace(node);
      return nodeSpace != null && nodeSpace.getSpaceId() == space.getSpaceId();
    } catch (RepositoryException | RuntimeException e) {
      LOG.warn("The space of a destination could not be read: taken as outside space {}", space.getSpaceId(), e);
      return false;
    }
  }

  private String getStoredPath(Node document) throws RepositoryException {
    String path = document.getPath();
    String groupsRoot = nodeHierarchyCreator.getJcrPath(BasePath.CMS_GROUPS_PATH);
    if (path.startsWith(groupsRoot + "/")) {
      return path;
    }
    String root = getTrashOrQuarantineRoot(document);
    if (root != null) {
      RestoreLocation location = getRestoreLocation(document.getSession().getWorkspace().getName(), root, path);
      if (location != null && location.restorePath() != null) {
        return location.restorePath() + path.substring(location.itemPath().length());
      }
    }
    return path;
  }

  /**
   * @return the space a document belongs to, as {@link #getDocumentSpace}
   *         resolves it, a symlink whose target is gone by its own stored path
   */
  private Space getDecidedSpace(Node node) throws RepositoryException {
    try {
      return getDocumentSpace(node);
    } catch (ItemNotFoundException e) {
      if (!linkManager.isLink(node)) {
        throw e;
      }
      LOG.debug("The target of symlink {} is gone: decided by its own path", node.getPath(), e);
      return getPathSpace(getStoredPath(node));
    }
  }

  private boolean isDocumentsKeptInsideShown(Space space) {
    try {
      return spaceSecurityService.isDocumentsKeptInside(spaceSecurityService.getDisplaySettings(space));
    } catch (RuntimeException e) {
      LOG.debug("The display settings of space {} could not be read: its documents are shown kept inside", space.getSpaceId(), e);
      return true;
    }
  }

  private static String getStoredMimeType(Node file) throws RepositoryException {
    Node content;
    if (file.isNodeType(NT_RESOURCE)) {
      content = file;
    } else if (isFile(file) && file.hasNode(JCR_CONTENT)) {
      content = file.getNode(JCR_CONTENT);
    } else {
      return null;
    }
    return content.hasProperty(JCR_MIME_TYPE) ? content.getProperty(JCR_MIME_TYPE).getString() : null;
  }

  private static boolean isFile(Node node) throws RepositoryException {
    return node.isNodeType(NT_FILE)
        || (node.isNodeType(NT_FROZEN_NODE) && NT_FILE.equals(node.getProperty("jcr:frozenPrimaryType").getString()));
  }

  /**
   * @return the trash home's path for a trashed node, the quarantine root for
   *         a quarantined one, null otherwise
   */
  private String getTrashOrQuarantineRoot(Node node) throws RepositoryException {
    String path = node.getPath();
    if (path.startsWith(QUARANTINE_ROOT + "/")) {
      return QUARANTINE_ROOT;
    }
    if (!trashService.isInTrash(node)) {
      return null;
    }
    // the trash home's read answers null on any failure: a trashed node read by its trash path would be taken for one
    // outside every space
    Node trashHome = trashService.getTrashHomeNode();
    if (trashHome == null) {
      throw new RepositoryException("The trash home could not be read: the restore path of trashed node " + path + " is not known");
    }
    String trashRoot = trashHome.getPath();
    return path.startsWith(trashRoot + "/") ? trashRoot : null;
  }

  /**
   * Reads, through a system session, the node trashed or quarantined with a
   * node of the trash or the quarantine: the outermost node at or above it,
   * below the root, that carries exo:restoreLocation, a folder of the bin left
   * aside. The item deleted or quarantined carries it, directly under the root
   * or under the folders of the bin the trash keeps a drive's deleted items
   * in. A node it holds may still carry one from an earlier stay in the trash,
   * which is not read. A folder of the bin carries exo:recycleBinFolder, and a
   * restore location only when the removal of the one an action of the
   * repository gave it failed. The folders of the bin are readable by the
   * system only.
   *
   * @param workspace the node's workspace
   * @param root the trash home or the quarantine root the node lies under
   * @param path the node's path
   * @return the node trashed or quarantined and its restore path, or null when
   *         no node from the path up to the root, a folder of the bin left
   *         aside, carries exo:restoreLocation
   * @throws RepositoryException when a node on the path cannot be read
   */
  protected RestoreLocation getRestoreLocation(String workspace, String root, String path) throws RepositoryException {
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    try {
      Session session = systemProvider.getSession(workspace, repositoryService.getCurrentRepository());
      RestoreLocation location = null;
      for (String itemPath = path; itemPath.startsWith(root + "/"); itemPath = itemPath.substring(0, itemPath.lastIndexOf('/'))) {
        if (!session.itemExists(itemPath)) {
          continue;
        }
        Node item = (Node) session.getItem(itemPath);
        if (item.isNodeType(EXO_RESTORE_LOCATION) && !item.isNodeType(EXO_RECYCLE_BIN_FOLDER)) {
          location = new RestoreLocation(itemPath,
                                         item.hasProperty(EXO_RESTORE_PATH) ? item.getProperty(EXO_RESTORE_PATH).getString()
                                                                            : null);
        }
      }
      return location;
    } finally {
      systemProvider.close();
    }
  }

}
