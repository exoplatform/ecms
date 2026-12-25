/*
 * Copyright (C) 2003-2008 eXo Platform SAS.
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, see<http://www.gnu.org/licenses/>.
 */
package org.exoplatform.services.cms.documents.impl;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import javax.jcr.Node;
import javax.jcr.NodeIterator;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.Value;
import javax.jcr.nodetype.NoSuchNodeTypeException;
import javax.jcr.query.Query;
import javax.jcr.query.QueryManager;
import javax.jcr.query.QueryResult;
import javax.jcr.version.VersionException;

import org.gatein.pc.api.PortletInvoker;
import org.gatein.pc.api.info.PortletInfo;
import org.gatein.pc.api.info.PreferencesInfo;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.ecm.utils.permission.PermissionUtil;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.RecycleBinDriveMark;
import org.exoplatform.services.cms.impl.Utils;
import org.exoplatform.services.cms.jcrext.activity.ActivityCommonService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.impl.core.ItemImpl;
import org.exoplatform.services.jcr.impl.core.SessionImpl;
import org.exoplatform.services.jcr.impl.core.query.QueryImpl;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.wcm.ext.component.document.service.IShareDocumentService;

/**
 * Created by The eXo Platform SARL Author : Dang Van Minh
 * minh.dang@exoplatform.com Oct 6, 2009 3:39:53 AM
 */
public class TrashServiceImpl implements TrashService {

  private static final String FILE_EXPLORER_PORTLET = "FileExplorerPortlet";
  final static public String EXO_TOTAL = "exo:total";
  final static public String MIX_REFERENCEABLE = "mix:referenceable";
  final static public String UUID         = "exo:uuid";
  final static public String SYMLINK      = "exo:symlink";
  final static public String EXO_WORKSPACE = "exo:workspace";
  final static public String EXO_TARGETWS = "exo:targetWorkspace";
  final static public String EXO_TARGETPATH = "exo:targetPath";

  private RepositoryService repositoryService;
  private LinkManager linkManager;
  private String trashWorkspace_;
  private String trashHome_;
  private ExoCache<String, Object> cache;

  /** The log. */
  private static final Log LOG = ExoLogger.getLogger(TrashServiceImpl.class.getName());

  public TrashServiceImpl(RepositoryService repositoryService,
                          LinkManager linkManager,
                          InitParams initParams) throws Exception {
    this.repositoryService = repositoryService;
    this.linkManager = linkManager;
    this.trashWorkspace_ = initParams.getValueParam("trashWorkspace").getValue();
    this.trashHome_ = initParams.getValueParam("trashHomeNodePath").getValue();
    ExoContainer manager = ExoContainerContext.getCurrentContainer();
    PortletInvoker portletInvoker = (PortletInvoker)manager.getComponentInstance(PortletInvoker.class);
    if (portletInvoker != null) {
      Set<org.gatein.pc.api.Portlet> portlets = portletInvoker.getPortlets();
      for (org.gatein.pc.api.Portlet portlet : portlets) {
        PortletInfo info = portlet.getInfo();
        String portletName = info.getName();
        if (FILE_EXPLORER_PORTLET.equalsIgnoreCase(portletName)) {
          PreferencesInfo prefs = info.getPreferences();
          String trashWorkspace = prefs.getPreference("trashWorkspace").getDefaultValue().get(0);
          String trashHome = prefs.getPreference("trashHomeNodePath").getDefaultValue().get(0);
          if (trashWorkspace != null && !trashWorkspace.equals(this.trashWorkspace_)) {
            this.trashWorkspace_ = trashWorkspace;
          }

          if (trashHome != null && !trashHome.equals(this.trashHome_)) {
            this.trashHome_ = trashHome;
          }
          break;
        }
      }
    }
  }


  /**
   * {@inheritDoc}
   */
  public String moveToTrash(Node node, SessionProvider sessionProvider) throws Exception {
    return moveToTrash(node, sessionProvider, 0);
  }


  /**
   *{@inheritDoc}
   */
  @Override
  public String moveToTrash(Node node,
                          SessionProvider sessionProvider,
                            int deep) throws Exception {
    ((SessionImpl) node.getSession()).getActionHandler().preRemoveItem((ItemImpl) node);
    String trashId = "-1";
    String nodeName = node.getName();
    Session nodeSession = node.getSession();
    nodeSession.checkPermission(node.getPath(), PermissionType.REMOVE);
    if (deep == 0 && !node.isNodeType(SYMLINK)) {
      try {
        Utils.removeDeadSymlinks(node);
      } catch (Exception e) {
        if (LOG.isWarnEnabled()) {
          LOG.warn(e.getMessage());
        }
      }
    }
    ListenerService listenerService = WCMCoreUtils.getService(ListenerService.class);
    if (node.getPrimaryNodeType().getName().equals(NodetypeConstant.NT_FILE) || node.isNodeType(NodetypeConstant.EXO_SYMLINK)) {
      ActivityCommonService activityService = WCMCoreUtils.getService(ActivityCommonService.class);
      if (activityService.isBroadcastNTFileEvents(node)) {
        listenerService.broadcast(ActivityCommonService.FILE_REMOVE_ACTIVITY, null, node);
      }
    } else {
      listenerService.broadcast(ActivityCommonService.FILE_REMOVE_ACTIVITY, null, node);
    }
    String nodeWorkspaceName = nodeSession.getWorkspace().getName();
    if (!node.isNodeType(EXO_RESTORE_LOCATION)) {
      String restorePath = fixRestorePath(node.getPath());
      ManageableRepository manageableRepository = repositoryService.getCurrentRepository();
      Session trashSession = WCMCoreUtils.getSystemSessionProvider().getSession(this.trashWorkspace_, manageableRepository);
      String actualTrashPath = this.trashHome_ + (this.trashHome_.endsWith("/") ? "" : "/") + fixRestorePath(nodeName);
      if (trashSession.getWorkspace().getName().equals(nodeSession.getWorkspace().getName())) {
        trashSession.getWorkspace().move(node.getPath(), actualTrashPath);
      } else {
        // clone node in trash folder
        trashSession.getWorkspace().clone(nodeWorkspaceName, node.getPath(), actualTrashPath, true);
        node.remove();
      }
      trashId = addRestorePathInfo(nodeName, restorePath, nodeWorkspaceName);
      trashSession.save();
    }
    return trashId;
  }
 
/** Store original path of deleted node.
  * Return restore_id of deleted node. Use when find node in trash to undo
  * @param nodeName name of removed node
  * @param restorePath path of node before removing
  * @param nodeWs node workspace before removing
  * @throws RepositoryException 
  * @throws LockException 
  * @throws ConstraintViolationException 
  * @throws VersionException 
  * @throws NoSuchNodeTypeException 
  */
  private String addRestorePathInfo(String nodeName, String restorePath, String nodeWs) throws Exception {
    String restoreId = java.util.UUID.randomUUID().toString();
    NodeIterator nodes = this.getTrashHomeNode().getNodes(nodeName);
    Node node = null;
    while (nodes.hasNext()) {
      Node currentNode = nodes.nextNode();
      if (node == null) {
        node = currentNode;
      } else {
        if (node.getIndex() < currentNode.getIndex()) {
          node = currentNode;
        }
      }
    }
    if (node != null) {
      node.addMixin(EXO_RESTORE_LOCATION);
      node.setProperty(RESTORE_PATH, restorePath);
      node.setProperty(RESTORE_WORKSPACE, nodeWs);
      node.setProperty(TRASH_ID, restoreId);
      node.save();
    }
    return restoreId;
  }

  /**
   * {@inheritDoc} A node of the trash workspace is moved back through the
   * Recycle Bin's drive mark when one is registered: put back into the drive it
   * was deleted from, it is a restore to its own drive, not an arrival in a
   * space (Architects Lead, 481621).
   */
  public void restoreFromTrash(String trashNodePath,
                               SessionProvider sessionProvider) throws Exception {
    Node trashHomeNode = this.getTrashHomeNode();
    Session trashNodeSession = trashHomeNode.getSession();
    Node trashNode = (Node)trashNodeSession.getItem(trashNodePath);
    String trashWorkspace = trashNodeSession.getWorkspace().getName();
    String restoreWorkspace = trashNode.getProperty(RESTORE_WORKSPACE).getString();
    String restorePath = trashNode.getProperty(RESTORE_PATH).getString();

    ManageableRepository manageableRepository = repositoryService.getCurrentRepository();
    Session restoreSession = sessionProvider.getSession(restoreWorkspace,  manageableRepository);

    String nodeId = ((ExtendedNode) trashNode).getIdentifier();
    if (restoreWorkspace.equals(trashWorkspace)) {
      RecycleBinDriveMark driveMark = getDriveMark();
      if (driveMark == null) {
        trashNodeSession.getWorkspace().move(trashNodePath, restorePath);
      } else {
        driveMark.moveBack(trashNodeSession, trashNodePath, restorePath);
        // Taken off once the node is back, since the move's test reads it.
        driveMark.unmark(((ExtendedSession) restoreSession).getNodeByIdentifier(nodeId));
      }
    } else {
      //clone node
      restoreSession.getWorkspace().clone(
          trashWorkspace, trashNodePath, restorePath, true);
      // A node that is not referenceable has another id in the clone.
      nodeId = clonedNodeId(restoreSession, restorePath);
      trashNodeSession.getItem(trashNodePath).remove();
    }

    removeMixinEXO_RESTORE_LOCATION(restoreSession, restorePath);

    trashNodeSession.save();
    restoreSession.save();
    // The access the trash kept aside comes back, as the Recycle Bin's restore gives it (481664).
    giveKeptAccess(restoreWorkspace, nodeId);
  }


  /**
   * @return the Recycle Bin's drive mark, null when no addon registers one
   */
  RecycleBinDriveMark getDriveMark() {
    return ExoContainerContext.getService(RecycleBinDriveMark.class);
  }

  /**
   * {@inheritDoc}
   */
  public List<Node> getAllNodeInTrash(SessionProvider sessionProvider) throws Exception {

    StringBuilder query = new StringBuilder("SELECT * FROM nt:base WHERE exo:restorePath IS NOT NULL");

    return selectNodesByQuery(sessionProvider, query.toString(), Query.SQL);
  }

  /**
   * {@inheritDoc}
   */
  public List<Node> getAllNodeInTrashByUser(SessionProvider sessionProvider,
                                            String userName) throws Exception {
    StringBuilder query = new StringBuilder(
        "SELECT * FROM nt:base WHERE exo:restorePath IS NOT NULL AND exo:lastModifier='").append(userName).append("'");
    return selectNodesByQuery(sessionProvider, query.toString(), Query.SQL);
  }


  public void removeRelations(Node node, SessionProvider sessionProvider) throws Exception {
    ManageableRepository manageableRepository = repositoryService.getCurrentRepository();
    String[] workspaces = manageableRepository.getWorkspaceNames();

    String queryString = "SELECT * FROM exo:relationable WHERE exo:relation IS NOT NULL";
    boolean error = false;

    for (String ws : workspaces) {
      Session session = sessionProvider.getSession(ws, manageableRepository);
      QueryManager queryManager = session.getWorkspace().getQueryManager();
      Query query = queryManager.createQuery(queryString, Query.SQL);
      QueryResult queryResult = query.execute();

      NodeIterator iter = queryResult.getNodes();
      while (iter.hasNext()) {
        try {
          iter.nextNode().removeMixin("exo:relationable");
          session.save();
        } catch (Exception e) {
          error = true;
        }
      }
    }
    if (error) throw new Exception("Can't remove exo:relationable of all related nodes");
  }

  /**
   * {@inheritDoc}
   */
  public boolean isInTrash(Node node) throws RepositoryException {
    return node.getPath().startsWith(this.trashHome_) && !node.getPath().equals(this.trashHome_);
  }

  /**
   * {@inheritDoc}
   */
  public Node getTrashHomeNode() {
    try {
      Session session = WCMCoreUtils.getSystemSessionProvider()
                                    .getSession(trashWorkspace_,
                                                repositoryService.getCurrentRepository());
      return (Node) session.getItem(trashHome_);
    } catch (Exception e) {
      return null;
    }

  }
  
  public Node getNodeByTrashId(String trashId) throws RepositoryException{
    QueryResult queryResult;
    NodeIterator iter;
    Session session = WCMCoreUtils.getSystemSessionProvider()
        .getSession(trashWorkspace_,
                    repositoryService.getCurrentRepository());
    QueryManager queryManager = session.getWorkspace().getQueryManager();
    StringBuilder sb = new StringBuilder();
    sb.append("SELECT * from exo:restoreLocation WHERE exo:trashId = '").append(trashId).append("'");
    QueryImpl query = (QueryImpl) queryManager.createQuery(sb.toString(), Query.SQL);
    query.setLimit(1);
    queryResult = query.execute();
    iter = queryResult.getNodes();
    if(iter.hasNext()) return iter.nextNode();
    else return null;
  }

  @Override
  public void keepReadAccess(Node node, String identity) throws RepositoryException {
    keep(node, RESTORE_READERS, identity);
  }

  @Override
  public void dropReadAccess(Node node, String identity) throws RepositoryException {
    drop(node, RESTORE_READERS, identity);
  }

  @Override
  public void keepSpaceShare(Node node, String spaceGroupId) throws RepositoryException {
    keep(node, RESTORE_SPACES, spaceGroupId);
  }

  @Override
  public void dropSpaceShare(Node node, String spaceGroupId) throws RepositoryException {
    drop(node, RESTORE_SPACES, spaceGroupId);
  }

  @Override
  public void giveKeptAccess(String workspace, String nodeId) {
    SessionProvider sessionProvider = SessionProvider.createSystemProvider();
    try {
      Session session = sessionProvider.getSession(workspace, repositoryService.getCurrentRepository());
      for (String identifier : findNodesKeepingAccess(session, ((ExtendedSession) session).getNodeByIdentifier(nodeId))) {
        try {
          // Read again at its turn: a node a trash took back since keeps what
          // it kept, for its next restore.
          Node node = ((ExtendedSession) session).getNodeByIdentifier(identifier);
          if (!isInTrash(node)) {
            giveKeptAccess(node);
          }
        } catch (Exception e) {
          LOG.warn("The access node {} was given while in the trash could not be given back to it", identifier, e);
          session.refresh(false);
        }
      }
    } catch (RepositoryException e) {
      LOG.warn("The access the restored document {} was given while in the trash could not be read", nodeId, e);
    } finally {
      sessionProvider.close();
    }
  }

  private void keep(Node node, String property, String value) throws RepositoryException {
    checkOut(node);
    if (!node.isNodeType(EXO_RESTORE_ACCESS)) {
      node.addMixin(EXO_RESTORE_ACCESS);
    }
    List<String> values = readValues(node, property);
    if (!values.contains(value)) {
      values.add(value);
      writeValues(node, property, values);
    }
  }

  /**
   * Drops a reader or a space from what a node keeps for its restore, and
   * forgets the mixin once the node keeps neither a reader nor a space.
   */
  private void drop(Node node, String property, String value) throws RepositoryException {
    if (!node.isNodeType(EXO_RESTORE_ACCESS)) {
      return;
    }
    checkOut(node);
    List<String> values = readValues(node, property);
    if (values.remove(value)) {
      writeValues(node, property, values);
    }
    if (readValues(node, RESTORE_READERS).isEmpty() && readValues(node, RESTORE_SPACES).isEmpty()) {
      node.removeMixin(EXO_RESTORE_ACCESS);
    }
  }

  /** The identifiers of the restored node, then of each node it holds, that keep access for their restore. */
  private List<String> findNodesKeepingAccess(Session session, Node restored) throws RepositoryException {
    List<String> nodes = new ArrayList<>();
    if (restored.isNodeType(EXO_RESTORE_ACCESS)) {
      nodes.add(((ExtendedNode) restored).getIdentifier());
    }
    String path = restored.getPath();
    // The path is spliced as it is but for a quote: the engine reads a name
    // that is exactly '%' as any name, so what the statement finds is kept
    // only when the restored node holds it.
    String statement = "SELECT * FROM " + EXO_RESTORE_ACCESS + " WHERE jcr:path LIKE '" + path.replace("'", "''") + "/%'";
    Query query = session.getWorkspace().getQueryManager().createQuery(statement, Query.SQL);
    for (NodeIterator iterator = query.execute().getNodes(); iterator.hasNext();) {
      Node node = iterator.nextNode();
      if (node.getPath().startsWith(path + "/")) {
        nodes.add(((ExtendedNode) node).getIdentifier());
      }
    }
    return nodes;
  }

  /**
   * Gives a node the read access and the space shares it kept, as the
   * writers that skipped them give them to a document out of the trash. An
   * identity that already reads it keeps the permissions it has, and another
   * gets the read added to the ones it has. What it kept is forgotten last,
   * once all is given. Two readers turn what a node keeps into the entries
   * this gives, a read per reader and the {@code *:<group>} read of each
   * space: DocumentArrival#getAccessKeptForRestore, for the verdicts of a
   * restore taken before this runs, and documents'
   * JCRSpaceDocumentsExposureStorage#getAccessKeptForRestore; a change to what
   * this gives changes both.
   */
  private void giveKeptAccess(Node node) throws Exception {
    checkOut(node);
    for (String reader : readValues(node, RESTORE_READERS)) {
      List<String> permissions = new ArrayList<>(((ExtendedNode) node).getACL().getPermissions(reader));
      if (!permissions.contains(PermissionType.READ)) {
        if (node.canAddMixin(NodetypeConstant.EXO_PRIVILEGEABLE)) {
          node.addMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
        }
        // The permissions of an identity are set all at once.
        permissions.add(PermissionType.READ);
        ((ExtendedNode) node).setPermission(reader, permissions.toArray(new String[0]));
      }
    }
    for (String space : readValues(node, RESTORE_SPACES)) {
      // As the writer, which shares a document with a space that cannot read
      // it: one that reads it through the entry of the whole space, or the
      // all-users access, is not shared.
      if (!PermissionUtil.hasPermissions(node, "*:" + space, new String[] { PermissionType.READ })) {
        getShareDocumentService().publishDocumentToSpace(space, node, "", PermissionType.READ, false);
      }
    }
    node.removeMixin(EXO_RESTORE_ACCESS);
    node.getSession().save();
  }

  /**
   * A checked-in node takes no mixin and no change of it: it is checked out
   * first, at once, as the restore of the Recycle Bin checks out what it
   * restores.
   */
  private static void checkOut(Node node) throws RepositoryException {
    if (!node.isCheckedOut() && node.isNodeType(NodetypeConstant.MIX_VERSIONABLE)) {
      node.checkout();
    }
  }

  private IShareDocumentService getShareDocumentService() {
    return ExoContainerContext.getService(IShareDocumentService.class);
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

  private static void writeValues(Node node, String property, List<String> values) throws RepositoryException {
    if (values.isEmpty()) {
      if (node.hasProperty(property)) {
        node.getProperty(property).remove();
      }
    } else {
      node.setProperty(property, values.toArray(new String[0]));
    }
  }


  private List<Node> selectNodesByQuery(SessionProvider sessionProvider,
                                        String queryString,
                                        String language) throws Exception {
    List<Node> ret = new ArrayList<Node>();
    ManageableRepository manageableRepository = repositoryService.getCurrentRepository();
    Session session = sessionProvider.getSession(this.trashWorkspace_, manageableRepository);
    QueryManager queryManager = session.getWorkspace().getQueryManager();
    Query query = queryManager.createQuery(queryString, language);
    QueryResult queryResult = query.execute();

    NodeIterator iter = queryResult.getNodes();
    while (iter.hasNext()) {
      ret.add(iter.nextNode());
    }

    return ret;
  }

  private String fixRestorePath(String path) {
    int leftBracket = path.lastIndexOf('[');
    int rightBracket = path.lastIndexOf(']');
    if (leftBracket == -1 || rightBracket == -1 ||
        (leftBracket >= rightBracket)) return path;

    try {
      Integer.parseInt(path.substring(leftBracket+1, rightBracket));
    } catch (Exception ex) {
      return path;
    }
    return path.substring(0, leftBracket);
  }

  /**
   * @return the id of the node a clone put at the restore path: when the folder
   *         already holds that name and takes same-name siblings, the clone is
   *         its last child of that name, not the node already at the path
   */
  private static String clonedNodeId(Session session, String restorePath) throws RepositoryException {
    Node sameNameNode = (Node) session.getItem(restorePath);
    NodeIterator sameNameNodes = sameNameNode.getParent().getNodes(sameNameNode.getName());
    Node clone = sameNameNode;
    while (sameNameNodes.hasNext()) {
      clone = sameNameNodes.nextNode();
    }
    return ((ExtendedNode) clone).getIdentifier();
  }

  private void removeMixinEXO_RESTORE_LOCATION(Session session, String restorePath) throws Exception {
    Node sameNameNode = ((Node) session.getItem(restorePath));
    Node parent = sameNameNode.getParent();
    String name = sameNameNode.getName();
    NodeIterator nodeIter = parent.getNodes(name);
    while (nodeIter.hasNext()) {
      Node node = nodeIter.nextNode();
      if (node.isNodeType(EXO_RESTORE_LOCATION))
        node.removeMixin(EXO_RESTORE_LOCATION);
    }
  }

}
