/*
 * Copyright (C) 2003-2021 eXo Platform SAS.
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
 */
package org.exoplatform.wcm.ext.component.document.service;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;

import javax.jcr.AccessDeniedException;
import javax.jcr.Node;
import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.ValueFormatException;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.picocontainer.Startable;

import org.exoplatform.commons.utils.ISO8601;
import org.exoplatform.ecm.utils.permission.PermissionUtil;
import org.exoplatform.services.cms.BasePath;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentGrantOperation;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.social.core.activity.model.ExoSocialActivity;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.manager.ActivityManager;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.wcm.ext.component.activity.FileUIActivity;
import org.exoplatform.wcm.ext.component.activity.listener.Utils;

/**
 * Created by The eXo Platform SAS Author : eXoPlatform exo@exoplatform.com Nov
 * 19, 2014
 */
public class ShareDocumentService implements IShareDocumentService, Startable {

  public static final String     SHARED_TEMPLATE_PARAMS_PREFIX = "Shared_";

  public static final Log        LOG                           = ExoLogger.getLogger(ShareDocumentService.class);

  public static final String     MIX_PRIVILEGEABLE             = "exo:privilegeable";

  public static final boolean    POST_ACTIVITY                 = true;

  public static final String     ID                            = "id";

  public static final String     REPOSITORY                    = "REPOSITORY";

  public static final String     WORKSPACE                     = "WORKSPACE";

  public static final String     DOCPATH                       = "DOCPATH";

  public static final String     WORKSPACE_NAME                = "collaboration";

  public static final String     LINK_PARAM                    = "link";

  public static final String     IS_SYMLINK                    = "isSymlink";

  public static final String     TEMPLATE_PARAMS_SEPARATOR     = "|@|";

  private SessionProviderService sessionProviderService;

  private LinkManager            linkManager;

  private SpaceService           spaceService;

  private RepositoryService      repoService;

  private ActivityManager        activityManager;

  private IdentityManager        identityManager;

  public ShareDocumentService(RepositoryService repositoryService,
                              LinkManager linkManager,
                              IdentityManager identityManager,
                              ActivityManager activityManager,
                              SpaceService spaceService,
                              SessionProviderService sessionProviderService) {
    this.repoService = repositoryService;
    this.sessionProviderService = sessionProviderService;
    this.linkManager = linkManager;
    this.spaceService = spaceService;
    this.activityManager = activityManager;
    this.identityManager = identityManager;
  }

  /*
   * {@inheritDoc}
   */
  @Override
  public String publishDocumentToSpace(String space, Node currentNode, String comment, String perm) {
    return publishDocumentToSpace(space, currentNode, comment, perm, POST_ACTIVITY);
  }

  /*
   * {@inheritDoc}
   */
  @Override
  public String publishDocumentToSpace(String space, Node currentNode, String comment, String perm, Boolean postActivity) {
    Node rootSpace = null;
    Node shared = null;
    try {
      if (isInTrash(currentNode)) {
        // A document in the trash is shared to no space: it is given no access, no link and no activity
        LOG.debug("Document {} is in the trash: it is not shared to the space {}", currentNode.getPath(), space);
        return "";
      }
      SessionProvider sessionProvider = sessionProviderService.getSystemSessionProvider(null);
      ManageableRepository repository = repoService.getCurrentRepository();
      Session session = sessionProvider.getSession(repository.getConfiguration().getDefaultWorkspaceName(), repository);
      // add symlink to destination space
      NodeHierarchyCreator nodeCreator = WCMCoreUtils.getService(NodeHierarchyCreator.class);
      nodeCreator.getJcrPath(BasePath.CMS_GROUPS_PATH);

      rootSpace = (Node) session.getItem(nodeCreator.getJcrPath(BasePath.CMS_GROUPS_PATH) + space);
      rootSpace = rootSpace.getNode("Documents");
      if (!rootSpace.hasNode("Shared")) {
        shared = rootSpace.addNode("Shared");
      } else {
        shared = rootSpace.getNode("Shared");
      }
      if (currentNode.isNodeType(NodetypeConstant.EXO_SYMLINK))
        currentNode = linkManager.getTarget(currentNode);
      // Update permission
      String tempPerms = perm.toString();// Avoid ref back to UIFormSelectBox
                                         // options
      if (!tempPerms.equals(PermissionType.READ))
        tempPerms = PermissionType.READ + "," + PermissionType.ADD_NODE + "," + PermissionType.SET_PROPERTY + "," +
            PermissionType.REMOVE;
      if (PermissionUtil.canChangePermission(currentNode)) {
        setSpacePermission(currentNode, space, tempPerms.split(","));
      } else if (PermissionUtil.canRead(currentNode)) {
        SessionProvider systemSessionProvider = SessionProvider.createSystemProvider();
        Session systemSession = systemSessionProvider.getSession(session.getWorkspace().getName(), repository);
        Node _node = (Node) systemSession.getItem(currentNode.getPath());
        setSpacePermission(_node, space, tempPerms.split(","));
      }
      currentNode.getSession().save();
      Node link = linkManager.createLink(shared, currentNode);
      String nodeMimeType = Utils.getMimeType(currentNode);
      link.addMixin(NodetypeConstant.MIX_FILE_TYPE);
      link.setProperty(NodetypeConstant.EXO_FILE_TYPE, nodeMimeType);
      rootSpace.save();
      // Share activity
      if (postActivity) {
        try {
          ExoSocialActivity activity = null;
          if (currentNode.getPrimaryNodeType().getName().equals(NodetypeConstant.NT_FILE)) {
            activity = Utils.createShareActivity(link, "", Utils.SHARE_FILE, comment, perm);
          } else {
            activity = Utils.createShareActivity(link, "", Utils.SHARE_CONTENT, comment, perm);
          }
          link.save();
          return activity.getId();
        } catch (Exception e1) {
          if (LOG.isErrorEnabled())
            LOG.error(e1.getMessage(), e1);
        }
      }
      if (link.canAddMixin(NodetypeConstant.MIX_REFERENCEABLE)) {
        link.addMixin(NodetypeConstant.MIX_REFERENCEABLE);
        link.save();
        return link.getUUID();
      }
    } catch (RepositoryException e) {
      if (LOG.isErrorEnabled())
        LOG.error(e.getMessage(), e);
    } catch (Exception e) {
      if (LOG.isErrorEnabled())
        LOG.error(e.getMessage(), e);
    }
    return "";
  }

  /*
   * (non-Javadoc)
   * @see org.exoplatform.ecm.webui.component.explorer.popup.service.
   * IShareDocumentService#publishDocumentToUser(java.lang.String,
   * javax.jcr.Node, java.lang.String, java.lang.String)
   */
  @Override
  public void publishDocumentToUser(String user, Node currentNode, String comment, String perm) {
    Node userPrivateNode = null;
    Node shared = null;
    try {
      SessionProvider sessionProvider = sessionProviderService.getSystemSessionProvider(null);
      ManageableRepository repository = repoService.getCurrentRepository();
      Session session = sessionProvider.getSession(repository.getConfiguration().getDefaultWorkspaceName(), repository);
      // add symlink to destination user
      userPrivateNode = getPrivateUserNode(sessionProvider, user);
      userPrivateNode = userPrivateNode.getNode("Documents");
      if (!userPrivateNode.hasNode("Shared")) {
        shared = userPrivateNode.addNode("Shared");
      } else {
        shared = userPrivateNode.getNode("Shared");
      }
      if (currentNode.isNodeType(NodetypeConstant.EXO_SYMLINK))
        currentNode = linkManager.getTarget(currentNode);
      // Update permission
      String tempPerms = perm.toString();// Avoid ref back to UIFormSelectBox
                                         // options
      if (!tempPerms.equals(PermissionType.READ))
        tempPerms = PermissionType.READ + "," + PermissionType.ADD_NODE + "," + PermissionType.SET_PROPERTY + "," +
            PermissionType.REMOVE;
      if (PermissionUtil.canChangePermission(currentNode)) {
        setUserPermission(currentNode, user, tempPerms.split(","));
      } else if (PermissionUtil.canRead(currentNode)) {
        SessionProvider systemSessionProvider = SessionProvider.createSystemProvider();
        Session systemSession = systemSessionProvider.getSession(session.getWorkspace().getName(), repository);
        Node _node = (Node) systemSession.getItem(currentNode.getPath());
        setUserPermission(_node, user, tempPerms.split(","));
      }
      currentNode.getSession().save();
      Node link = linkManager.createLink(shared, currentNode);
      String nodeMimeType = Utils.getMimeType(currentNode);
      link.addMixin(NodetypeConstant.MIX_FILE_TYPE);
      link.setProperty(NodetypeConstant.EXO_FILE_TYPE, nodeMimeType);
      userPrivateNode.save();
    } catch (RepositoryException e) {
      if (LOG.isErrorEnabled())
        LOG.error(e.getMessage(), e);
    } catch (Exception e) {
      if (LOG.isErrorEnabled())
        LOG.error(e.getMessage(), e);
    }
  }

  private Node getPrivateUserNode(SessionProvider sessionProvider, String user) throws Exception,
                                                                                PathNotFoundException,
                                                                                RepositoryException {
    NodeHierarchyCreator nodeCreator = WCMCoreUtils.getService(NodeHierarchyCreator.class);
    String privateRelativePath = nodeCreator.getJcrPath("userPrivate");
    Node userNode = nodeCreator.getUserNode(sessionProvider, user);
    return userNode.getNode(privateRelativePath);
  }

  /*
   * (non-Javadoc)
   * @see org.exoplatform.ecm.webui.component.explorer.popup.service.
   * IShareDocumentService#unpublishDocumentToUser(java.lang.String,
   * javax.jcr.ExtendedNode)
   */
  @Override
  public void unpublishDocumentToUser(String user, ExtendedNode node) {
    Node userPrivateNode = null;
    Node sharedNode = null;
    try {
      SessionProvider sessionProvider = sessionProviderService.getSystemSessionProvider(null);
      // remove symlink from destination user
      userPrivateNode = getPrivateUserNode(sessionProvider, user);
      userPrivateNode = userPrivateNode.getNode("Documents");
      sharedNode = userPrivateNode.getNode("Shared");
      sharedNode.getNode(node.getName()).remove();

      removeUserPermission(node, user);

      node.getSession().save();
      userPrivateNode.save();

    } catch (RepositoryException e) {
      if (LOG.isErrorEnabled())
        LOG.error(e.getMessage(), e);
    } catch (Exception e) {
      if (LOG.isErrorEnabled())
        LOG.error(e.getMessage(), e);
    }
  }

  /*
   * (non-Javadoc)
   * @see org.exoplatform.ecm.webui.component.explorer.popup.service.
   * IShareDocumentService#unpublishDocumentToSpace(java.lang.String,
   * javax.jcr.ExtendedNode)
   */
  @Override
  public void unpublishDocumentToSpace(String space, ExtendedNode node) {
    Node rootSpace = null;
    Node sharedNode = null;
    try {
      SessionProvider sessionProvider = sessionProviderService.getSystemSessionProvider(null);
      ManageableRepository repository = repoService.getCurrentRepository();
      Session session = sessionProvider.getSession(repository.getConfiguration().getDefaultWorkspaceName(), repository);
      // remove symlink to destination space
      NodeHierarchyCreator nodeCreator = WCMCoreUtils.getService(NodeHierarchyCreator.class);

      rootSpace = (Node) session.getItem(nodeCreator.getJcrPath(BasePath.CMS_GROUPS_PATH) + space);
      rootSpace = rootSpace.getNode("Documents");
      if (rootSpace.hasNode("Shared")) {
        sharedNode = rootSpace.getNode("Shared");
        sharedNode.getNode(node.getName()).remove();
        rootSpace.save();
      }

      removeSpacePermission(node, space);
      node.getSession().save();
    } catch (RepositoryException e) {
      if (LOG.isErrorEnabled())
        LOG.error(e.getMessage(), e);
    } catch (Exception e) {
      if (LOG.isErrorEnabled())
        LOG.error(e.getMessage(), e);
    }
  }

  @Override
  public void shareDocumentActivityToSpace(ExoSocialActivity sharedActivity) throws Exception {
    if (sharedActivity == null) {
      throw new IllegalArgumentException("activity is mandarory");
    }
    if (sharedActivity.isComment() || sharedActivity.getActivityStream() == null) {
      throw new IllegalArgumentException("comment is not allowed");
    }
    String sharedActivityId = sharedActivity.getId();
    String originalActivityId = sharedActivity.getTemplateParams().get("originalActivityId");
    String spacePrettyName = sharedActivity.getActivityStream().getPrettyId();
    Space targetSpace = spaceService.getSpaceByPrettyName(spacePrettyName);
    Identity posterIdentity = identityManager.getIdentity(sharedActivity.getPosterId());
    String posterUsername = posterIdentity.getRemoteId();
    if (spaceService.canRedactOnSpace(targetSpace, posterUsername)) {
      Map<String, String> originalActivityTemplateParams = activityManager.getActivity(originalActivityId).getTemplateParams();
      String[] originalActivityFilesWorkspaces = getParameterValues(originalActivityTemplateParams, WORKSPACE);
      if (originalActivityFilesWorkspaces == null) {
        originalActivityFilesWorkspaces = getParameterValues(originalActivityTemplateParams, WORKSPACE_NAME);
      }
      if (originalActivityFilesWorkspaces == null || originalActivityFilesWorkspaces.length == 0) {
        LOG.warn("Can't share document of activity {} to space of activity {}, because param {} is empty",
                 originalActivityId,
                 sharedActivityId,
                 WORKSPACE);
        return;
      }
      String[] originalActivityFilesIds = getParameterValues(originalActivityTemplateParams, ID);
      if (originalActivityFilesIds == null || originalActivityFilesIds.length == 0) {
        LOG.warn("Can't share document of activity {} to space of activity {}, because param {} is empty",
                 originalActivityId,
                 sharedActivityId,
                 ID);
        return;
      }
      Map<String, String> templateParams = new HashMap<>();
      concatenateParam(templateParams, "originalActivityId", originalActivityId);
      DocumentGrantOperation grantOperation =
                                            getDocumentSpaceGuard().newGrantOperation(posterUsername,
                                                                                      DocumentGrantOperation.SOURCE_ACTIVITY_SHARE);
      if (originalActivityFilesIds != null && originalActivityFilesIds.length > 0) {
        for (int i = 0; i < originalActivityFilesIds.length; i++) {
          String originalActivityFileWorkspace = "collaboration";
          if (originalActivityFilesWorkspaces != null
              && originalActivityFilesWorkspaces.length == originalActivityFilesIds.length
              && StringUtils.isNotBlank(originalActivityFilesWorkspaces[i])) {
            originalActivityFileWorkspace = originalActivityFilesWorkspaces[i];
          }

          if (!canRead(posterUsername, originalActivityFileWorkspace, originalActivityFilesIds[i])) {
            LOG.warn("Document {} of activity {} not shared to space {} by activity {}: its sharer {} can't read it",
                     originalActivityFilesIds[i],
                     originalActivityId,
                     targetSpace.getGroupId(),
                     sharedActivityId,
                     posterUsername);
            continue;
          }
          ExtendedSession originalActivityFileNodeSession = (ExtendedSession) WCMCoreUtils.getSystemSessionProvider()
                                                                                          .getSession(originalActivityFileWorkspace,
                                                                                                      repoService.getCurrentRepository());
          Node originalActivityFileNode = originalActivityFileNodeSession.getNodeByIdentifier(originalActivityFilesIds[i]);
          // A shortcut gives access to its document: what the document holds
          // decides, never the shortcut's own list
          Node document = getSharedDocument(originalActivityFileNode);
          if (document == null) {
            continue;
          }
          String target = "*:" + targetSpace.getGroupId();
          boolean targetHeld = DocumentGrantOperation.holdsRead(document, target);
          if (targetHeld ? !grantOperation.canShareToReader(document, target) : !grantOperation.canGrant(document, target)) {
            // The activity is shared without giving the target space access to,
            // or a shortcut of, this document; a space whose own READ entry the
            // document holds is granted nothing, so only "Keep documents inside
            // the space" decides its shortcut
            continue;
          }

          String targetSpaceFileNodeUUID = publishDocumentToSpace(targetSpace.getGroupId(),
                                                                  originalActivityFileNode,
                                                                  "",
                                                                  PermissionType.READ,
                                                                  false);
          if (StringUtils.isEmpty(targetSpaceFileNodeUUID)) {
            // Nothing was shared, such as a document in the trash: the activity
            // names the other files only, and a document in the trash that the
            // poster reads keeps the space for its restore, which shares it,
            // unless the document holds the space's own READ entry already.
            if (!targetHeld) {
              keepSpaceShareForRestore(originalActivityFileNode, targetSpace.getGroupId(), posterUsername);
            }
            continue;
          }
          Node targetSpaceFileNode = originalActivityFileNode.getSession().getNodeByUUID(targetSpaceFileNodeUUID);
          concatenateParam(templateParams, SHARED_TEMPLATE_PARAMS_PREFIX + FileUIActivity.ID, targetSpaceFileNodeUUID);
          String repository = ((ManageableRepository) targetSpaceFileNode.getSession().getRepository()).getConfiguration()
                                                                                                       .getName();
          concatenateParam(templateParams, SHARED_TEMPLATE_PARAMS_PREFIX + REPOSITORY, repository);
          String workspace = targetSpaceFileNode.getSession().getWorkspace().getName();
          concatenateParam(templateParams, SHARED_TEMPLATE_PARAMS_PREFIX + WORKSPACE, workspace);

          concatenateParam(templateParams,
                           SHARED_TEMPLATE_PARAMS_PREFIX + FileUIActivity.CONTENT_LINK,
                           Utils.getContentLink(targetSpaceFileNode));
          String state;
          try {
            state =
                  targetSpaceFileNode.hasProperty(Utils.CURRENT_STATE_PROP) ?
                                                                            targetSpaceFileNode.getProperty(Utils.CURRENT_STATE_PROP)
                                                                                               .getValue()
                                                                                               .getString() :
                                                                            "";
          } catch (Exception e) {
            state = "";
          }
          concatenateParam(templateParams, SHARED_TEMPLATE_PARAMS_PREFIX + FileUIActivity.STATE, state);

          /** The date formatter. */
          DateFormat dateFormatter = null;
          dateFormatter = new SimpleDateFormat(ISO8601.SIMPLE_DATETIME_FORMAT);
          String strDateCreated = "";
          if (targetSpaceFileNode.hasProperty(NodetypeConstant.EXO_DATE_CREATED)) {
            Calendar dateCreated = targetSpaceFileNode.getProperty(NodetypeConstant.EXO_DATE_CREATED).getDate();
            strDateCreated = dateFormatter.format(dateCreated.getTime());
            concatenateParam(templateParams, SHARED_TEMPLATE_PARAMS_PREFIX + FileUIActivity.DATE_CREATED, strDateCreated);
          }
          String strLastModified = "";
          if (targetSpaceFileNode.hasNode(NodetypeConstant.JCR_CONTENT)) {
            Node contentNode = targetSpaceFileNode.getNode(NodetypeConstant.JCR_CONTENT);
            if (contentNode.hasProperty(NodetypeConstant.JCR_LAST_MODIFIED)) {
              Calendar lastModified = contentNode.getProperty(NodetypeConstant.JCR_LAST_MODIFIED)
                                                 .getDate();
              strLastModified = dateFormatter.format(lastModified.getTime());
              concatenateParam(templateParams, SHARED_TEMPLATE_PARAMS_PREFIX + FileUIActivity.LAST_MODIFIED, strLastModified);
            }
          }

          concatenateParam(templateParams,
                           SHARED_TEMPLATE_PARAMS_PREFIX + FileUIActivity.MIME_TYPE,
                           Utils.getMimeType(originalActivityFileNode));
          concatenateParam(templateParams,
                           SHARED_TEMPLATE_PARAMS_PREFIX + FileUIActivity.IMAGE_PATH,
                           Utils.getIllustrativeImage(targetSpaceFileNode));
          String nodeTitle;
          try {
            nodeTitle = org.exoplatform.services.wcm.utils.Utils.getTitle(targetSpaceFileNode);
          } catch (Exception e1) {
            nodeTitle = "";
          }
          concatenateParam(templateParams, SHARED_TEMPLATE_PARAMS_PREFIX + FileUIActivity.DOCUMENT_TITLE, nodeTitle);
          concatenateParam(templateParams, SHARED_TEMPLATE_PARAMS_PREFIX + FileUIActivity.DOCUMENT_VERSION, "");
          concatenateParam(templateParams,
                           SHARED_TEMPLATE_PARAMS_PREFIX + FileUIActivity.DOCUMENT_SUMMARY,
                           Utils.getFirstSummaryLines(Utils.getSummary(targetSpaceFileNode), Utils.MAX_SUMMARY_CHAR_COUNT));
          concatenateParam(templateParams, SHARED_TEMPLATE_PARAMS_PREFIX + DOCPATH, targetSpaceFileNode.getPath());
          concatenateParam(templateParams, SHARED_TEMPLATE_PARAMS_PREFIX + LINK_PARAM, "");// to
          // check
          // if
          // necessary
          concatenateParam(templateParams, SHARED_TEMPLATE_PARAMS_PREFIX + IS_SYMLINK, "true");
          concatenateParam(templateParams, SHARED_TEMPLATE_PARAMS_PREFIX + "originalFileSize", getSize(originalActivityFileNode));
          concatenateParam(templateParams,
                           SHARED_TEMPLATE_PARAMS_PREFIX + "originalFileDownloadUrl",
                           org.exoplatform.services.wcm.utils.Utils.getDownloadRestServiceLink(originalActivityFileNode));
        }
      }

      // create activity
      sharedActivity.setTemplateParams(templateParams);
      activityManager.updateActivity(sharedActivity);
    }
  }

  @Override
  public void start() {
    // TODO Auto-generated method stub

  }

  @Override
  public void stop() {
    // TODO Auto-generated method stub

  }

  private void removeSpacePermission(ExtendedNode node, String space) {
    try {
      node.removePermission("*:" + space);
      node.save();
    } catch (RepositoryException e) {
      if (LOG.isErrorEnabled())
        LOG.error(e.getMessage(), e);
    }
  }

  private void removeUserPermission(ExtendedNode node, String user) {
    try {
      node.removePermission(user);
      node.save();
    } catch (RepositoryException e) {
      if (LOG.isErrorEnabled())
        LOG.error(e.getMessage(), e);
    }
  }

  private String getMimeType(Node node) {
    try {
      if (node.getPrimaryNodeType().getName().equals(NodetypeConstant.NT_FILE)) {
        if (node.hasNode(NodetypeConstant.JCR_CONTENT))
          return node.getNode(NodetypeConstant.JCR_CONTENT)
                     .getProperty(NodetypeConstant.JCR_MIME_TYPE)
                     .getString();
      }
    } catch (RepositoryException e) {
      if (LOG.isErrorEnabled())
        LOG.error(e.getMessage(), e);
    }
    return "";
  }

  /**
   * Grant view for parent folder when share a document We need grant assess
   * right for parent in case editing the shared documents
   * 
   * @param currentNode
   * @param memberShip
   * @param permissions
   * @throws Exception
   */
  private void setSpacePermission(Node currentNode, String memberShip, String[] permissions) throws Exception {
    ExtendedNode node = (ExtendedNode) currentNode;
    if (node.getACL().getPermissions("*:" + memberShip) == null || node.getACL().getPermissions("*:" + memberShip).size() == 0) {
      if (node.canAddMixin(MIX_PRIVILEGEABLE))
        node.addMixin(MIX_PRIVILEGEABLE);
      node.setPermission("*:" + memberShip, permissions);
      node.save();
    }
  }

  /**
   * @param node a file of a shared activity, read from the system session
   * @return the document it shares, the target of a shortcut read from the
   *         system session, or null when a shortcut's document can't be read:
   *         there is nothing to share, and the other files still are
   */
  private Node getSharedDocument(Node node) {
    try {
      return node.isNodeType(NodetypeConstant.EXO_SYMLINK) ? linkManager.getTarget(node, true) : node;
    } catch (RepositoryException e) {
      LOG.warn("A file of a shared activity is not shared: the document of its shortcut can't be read", e);
      return null;
    }
  }

  /**
   * Keeps the space a shared activity is shared to on a document of the trash,
   * so that the document's restore shares it with that space. A shortcut
   * stands for its target, read from the system session. The space is kept
   * only when the poster reads the document, or the shortcut's target, in a
   * session of their own; otherwise nothing is kept. A document that cannot
   * keep it is logged, and the activity's other files are still shared.
   *
   * @param node a file of the shared activity, or a shortcut to it, read from
   *          the system session
   * @param spaceGroupId the group id of the space the activity is shared to
   * @param posterUsername the user sharing the activity
   */
  private void keepSpaceShareForRestore(Node node, String spaceGroupId, String posterUsername) {
    Node document = null;
    try {
      document = node.isNodeType(NodetypeConstant.EXO_SYMLINK) ? linkManager.getTarget(node, true) : node;
      TrashService trashService = WCMCoreUtils.getService(TrashService.class);
      if (trashService.isInTrash(document) && isReadByPoster(document, posterUsername)) {
        trashService.keepSpaceShare(document, spaceGroupId);
        document.save();
      }
    } catch (RepositoryException | RuntimeException e) {
      LOG.warn("The space {} could not be kept for the restore of a file of a shared activity", spaceGroupId, e);
      if (document != null) {
        try {
          document.getSession().refresh(false);
        } catch (RepositoryException refreshFailure) {
          LOG.warn("The session of a file of a shared activity could not be refreshed", refreshFailure);
        }
      }
    }
  }

  /**
   * Whether the poster of a shared activity reads the document in a session of
   * their own: the session of the current conversation, the poster's while the
   * activity is shared on their request. A share run in any other conversation,
   * or in none, reads nothing.
   *
   * @param document the document, read from the system session
   * @param posterUsername the user sharing the activity
   */
  private boolean isReadByPoster(Node document, String posterUsername) throws RepositoryException {
    ConversationState conversation = ConversationState.getCurrent();
    if (conversation == null || conversation.getIdentity() == null
        || !StringUtils.equals(posterUsername, conversation.getIdentity().getUserId())) {
      LOG.debug("The document {} is not read as the poster of the shared activity: no space is kept on it",
                document.getPath());
      return false;
    }
    Session posterSession = repoService.getCurrentRepository().login(document.getSession().getWorkspace().getName());
    try {
      ((ExtendedSession) posterSession).getNodeByIdentifier(((ExtendedNode) document).getIdentifier());
      return true;
    } catch (AccessDeniedException e) {
      LOG.debug("The poster of the shared activity cannot read the document {}: no space is kept on it", document.getPath());
      return false;
    } finally {
      posterSession.logout();
    }
  }

  /**
   * @param node the node to share, or a shortcut to it
   * @return whether the document to share, the shortcut's target for a
   *         shortcut, is in the trash
   */
  protected boolean isInTrash(Node node) throws RepositoryException {
    Node document = node.isNodeType(NodetypeConstant.EXO_SYMLINK) ? linkManager.getTarget(node) : node;
    return WCMCoreUtils.getService(TrashService.class).isInTrash(document);
  }

  /**
   * Grant view for parent folder when share a document We need grant assess
   * right for parent in case editing the shared documents
   * 
   * @param currentNode
   * @param username
   * @param permissions
   * @throws Exception
   */
  private void setUserPermission(Node currentNode, String username, String[] permissions) throws Exception {
    ExtendedNode node = (ExtendedNode) currentNode;
    if (node.canAddMixin(MIX_PRIVILEGEABLE))
      node.addMixin(MIX_PRIVILEGEABLE);
    node.setPermission(username, permissions);
    node.save();
  }

  private String[] getParameterValues(Map<String, String> activityParams, String paramName) {
    String[] values = null;
    String value = activityParams.get(paramName);
    if (value == null) {
      value = activityParams.get(paramName.toLowerCase());
    }
    if (value != null) {
      values = value.split(FileUIActivity.SEPARATOR_REGEX);
    }
    return values;
  }

  private void concatenateParam(Map<String, String> activityParams, String paramName, String paramValue) {
    String oldParamValue = activityParams.get(paramName);
    if (StringUtils.isBlank(oldParamValue)) {
      activityParams.put(paramName, paramValue);
    } else {
      activityParams.put(paramName, oldParamValue + TEMPLATE_PARAMS_SEPARATOR + paramValue);
    }
  }

  private String getSize(Node node) {
    double size = 0;
    try {
      if (node.hasNode(org.exoplatform.services.wcm.utils.Utils.JCR_CONTENT)) {
        Node contentNode = node.getNode(org.exoplatform.services.wcm.utils.Utils.JCR_CONTENT);
        if (contentNode.hasProperty(org.exoplatform.services.wcm.utils.Utils.JCR_DATA)) {
          size = contentNode.getProperty(org.exoplatform.services.wcm.utils.Utils.JCR_DATA).getLength();
        }

        return FileUtils.byteCountToDisplaySize((long) size);
      }
    } catch (PathNotFoundException e) {
      return StringUtils.EMPTY;
    } catch (ValueFormatException e) {
      return StringUtils.EMPTY;
    } catch (RepositoryException e) {
      return StringUtils.EMPTY;
    } catch (NullPointerException e) {
      return StringUtils.EMPTY;
    }
    return StringUtils.EMPTY;
  }

  protected DocumentSpaceGuard getDocumentSpaceGuard() {
    return DocumentSpaceGuard.getInstance();
  }

}
