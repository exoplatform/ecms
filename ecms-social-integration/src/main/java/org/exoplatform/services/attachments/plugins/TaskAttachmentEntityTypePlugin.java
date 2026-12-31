/*
 * Copyright (C) 2022 eXo Platform SAS.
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
package org.exoplatform.services.attachments.plugins;

import org.exoplatform.services.cms.documents.security.DocumentGrantOperation;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.social.core.space.model.Space;
import org.apache.commons.lang3.StringUtils;
import org.exoplatform.services.attachments.service.AttachmentEntityTypePlugin;
import org.exoplatform.services.attachments.utils.Utils;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.AccessControlEntry;
import org.exoplatform.services.jcr.access.AccessControlList;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityRegistry;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.service.ProjectService;
import org.exoplatform.task.service.TaskService;

import javax.jcr.*;
import java.util.*;

import static org.exoplatform.services.attachments.utils.Utils.EXO_SYMLINK_UUID;
import static org.exoplatform.services.wcm.core.NodetypeConstant.*;

/**
 * Plugin to define how and where files attached to tasks are stored
 */
public class TaskAttachmentEntityTypePlugin extends AttachmentEntityTypePlugin {

  private static final Log           LOG                      = ExoLogger.getExoLogger(TaskAttachmentEntityTypePlugin.class);

  private final TaskService          taskService;

  private final ProjectService       projectService;

  private final NodeHierarchyCreator nodeHierarchyCreator;

  private final SessionProviderService sessionProviderService;

  private final RepositoryService repositoryService;

  private final IdentityRegistry     identityRegistry;

  private final Authenticator        authenticator;

  public static final String         DOCUMENTS_NODE           = "Documents";

  private static final String        DEFAULT_GROUPS_HOME_PATH = "/Groups"; //NOSONAR

  public static final String         GROUPS_PATH_ALIAS        = "groupsPath";

  public TaskAttachmentEntityTypePlugin(TaskService taskService,
                                        ProjectService projectService,
                                        NodeHierarchyCreator nodeHierarchyCreator,
                                        SessionProviderService sessionProviderService,
                                        RepositoryService repositoryService,
                                        IdentityRegistry identityRegistry,
                                        Authenticator authenticator) {
    this.taskService = taskService;
    this.projectService = projectService;
    this.nodeHierarchyCreator = nodeHierarchyCreator;
    this.repositoryService = repositoryService;
    this.sessionProviderService = sessionProviderService;
    this.identityRegistry = identityRegistry;
    this.authenticator = authenticator;
  }

  @Override
  @SuppressWarnings("deprecation")
  public List<String> getlinkedAttachments(String entityType, long entityId, String attachmentId) {
    return getlinkedAttachments(entityType, entityId, attachmentId, getCurrentUser());
  }

  @Override
  public List<String> getlinkedAttachments(String entityType, long entityId, String attachmentId, String username) {

    SessionProvider sessionProvider = sessionProviderService.getSessionProvider(null);
    try {
      TaskDto task = taskService.getTask(entityId);
      // The task creator may view the task's attachments (TaskAttachmentACLPlugin)
      // from outside the project's space, as the requester of a process request, so
      // the file is made readable for them as for the project participants, when no
      // change of membership or assignment ends that right and no participant identity
      // already covers them: a creator who reads through a participant group keeps
      // reading through it, and no personal entry outlives that membership. The
      // assignee and the coworkers, admitted by the same rule, are not granted here:
      // they change over the task's life, and a grant taken when the file is linked
      // would have to be revoked with them.
      Set<String> taskPermittedIdentities = new HashSet<>(projectService.getParticipator(task.getStatus().getProject().getId()));
      String taskCreator = task.getCreatedBy();
      if (StringUtils.isBlank(taskCreator) || !isCreatorGrantDue(task, taskPermittedIdentities)) {
        taskCreator = null;
      } else {
        taskPermittedIdentities.add(taskCreator);
      }

      ManageableRepository repository = repositoryService.getCurrentRepository();
      Session userSession = sessionProvider.getSession(repository.getConfiguration().getDefaultWorkspaceName(), repository);

      // check if content is still there
      Node attachmentNode = Utils.getNodeByIdentifier(userSession, attachmentId);
      if (attachmentNode == null) {
        return Collections.singletonList(attachmentId);
      }

      // Check if the content is symlink, then get the original content
      if (attachmentNode.isNodeType(EXO_SYMLINK)) {
        String sourceNodeId = attachmentNode.getProperty(EXO_SYMLINK_UUID).getString();
        Node originalNode = Utils.getNodeByIdentifier(userSession, sourceNodeId);
        if (originalNode != null) {
          attachmentNode = originalNode;
        }
      }

      List<String> linkNodes = new ArrayList<>();
      DocumentGrantOperation grantOperation = getDocumentSpaceGuard().newGrantOperation(username,
                                                                                        DocumentGrantOperation.SOURCE_TASK);
      // The space whose drive holds the document: its own space links the
      // document itself, any other space a symlink
      Space documentSpace = getDocumentSpace(attachmentNode);
      Set<String> heldIdentities = getHeldIdentities(attachmentNode, taskPermittedIdentities);
      for (String permittedIdentity : taskPermittedIdentities) {
        if (!heldIdentities.contains(permittedIdentity) && !grantOperation.canGrant(attachmentNode, permittedIdentity)) {
          // A grant is due, and the document's space keeps the task's audience
          // out of its access list
          continue;
        }
        boolean ownSpace = documentSpace != null && permittedIdentity.contains(":/spaces/")
                           && documentSpace.getGroupId().equals(permittedIdentity.split(":")[1]);
        if (permittedIdentity.contains(":/spaces/")) {
          String groupId = permittedIdentity.split(":")[1];
          if (ownSpace && !linkNodes.contains(attachmentId)) {
            linkNodes.add(attachmentId);
          } else {
            // Create a symlink in Document app of the space if the task belongs to a
            // project of a space
            Node rootNode = getGroupNode(nodeHierarchyCreator, userSession, groupId);
            if (rootNode != null) {
              Node parentNode = getDestinationFolder(rootNode, task.getId());
              // We won't add the file symlink as attachment if another file exists with the same name
              if(!parentNode.hasNode(attachmentNode.getName())) {
                Node linkNode = Utils.createSymlink(attachmentNode, parentNode, permittedIdentity);
                if (linkNode != null) {
                  linkNodes.add(((ExtendedNode) linkNode).getIdentifier());
                  // The symlink is readable by the space only: a creator outside it reads it too
                  if (taskCreator != null) {
                    grantReadPermission(linkNode, taskCreator);
                  }
                }
              }
            }
          }
        }
        // set read permission for users or groups different from spaces
        grantReadPermission(attachmentNode, permittedIdentity);
      }
      if(linkNodes.isEmpty()) {
        return Collections.singletonList(attachmentId);
      }
      return linkNodes;
    } catch (Exception e) {
      LOG.error("Error getting linked documents {}", attachmentId, e);
    }
    return Collections.singletonList(attachmentId);
  }

  protected DocumentSpaceGuard getDocumentSpaceGuard() {
    return DocumentSpaceGuard.getInstance();
  }

  private Space getDocumentSpace(Node document) {
    try {
      return getDocumentSpaceGuard().getDocumentSpace(document);
    } catch (RepositoryException e) {
      LOG.warn("Can't read the space of a task attachment: it is linked through a symlink", e);
      return null;
    }
  }

  private String getCurrentUser() {
    ConversationState conversationState = ConversationState.getCurrent();
    return conversationState == null || conversationState.getIdentity() == null ? null
                                                                                : conversationState.getIdentity().getUserId();
  }

  @Override
  public String getEntityType() {
    return "task";
  }

  /**
   * Tells whether the creator of a task needs a read grant of their own on its
   * files: no identity already granted covers them, and they view the task by a
   * right that no change of membership or assignment ends, since the grant is
   * not revoked: the project names no space, or its managers name the creator
   * and no space, or the task keeps its creator's access
   * ({@link TaskService#isCreatorAccessKept(long)}).
   *
   * @param task the task, with a creator
   * @param identities the identities granted on the files
   * @return true when the creator is to be granted
   */
  private boolean isCreatorGrantDue(TaskDto task, Set<String> identities) {
    Set<String> managers = task.getStatus().getProject().getManager();
    boolean namedOrNoSpace = !namesSpace(managers)
                             && (!namesSpace(identities) || managers != null && managers.contains(task.getCreatedBy()));
    return !isCoveredBy(resolveIdentity(task.getCreatedBy()), identities)
        && (namedOrNoSpace || taskService.isCreatorAccessKept(task.getId()));
  }

  /**
   * Tells whether the permissions of a project name a space.
   *
   * @param permissions the managers or the participants of the project,
   *          possibly null
   * @return true when one of them is a membership of a space
   */
  private boolean namesSpace(Set<String> permissions) {
    return permissions != null && permissions.stream().anyMatch(permission -> permission.contains(":/spaces/"));
  }

  /**
   * Reads the memberships of a user, signed in or not.
   *
   * @param user the user name
   * @return the user with their memberships, with none when nobody can resolve
   *         them
   */
  private Identity resolveIdentity(String user) {
    Identity identity = identityRegistry.getIdentity(user);
    if (identity == null) {
      try {
        identity = authenticator.createIdentity(user);
      } catch (Exception e) {
        LOG.warn("Can't resolve the memberships of user {}", user, e);
      }
    }
    return identity == null ? new Identity(user) : identity;
  }

  /**
   * Checks whether a user already reads what a set of identities reads: the
   * user is one of them, or holds one of the memberships among them
   *
   * @param identity the user, with their memberships
   * @param identities user names, 'type:/group' memberships or '/group' ids
   * @return true when one of the identities covers the user
   */
  private boolean isCoveredBy(Identity identity, Set<String> identities) {
    if (identities.contains(identity.getUserId())) {
      return true;
    }
    for (String permittedIdentity : identities) {
      MembershipEntry entry = permittedIdentity.startsWith("/") ? new MembershipEntry(permittedIdentity)
                                                                : MembershipEntry.parse(permittedIdentity);
      if (entry != null && identity.isMemberOf(entry)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Grants the read permission on a node to an identity that has none yet
   *
   * @param node the attachment node, or the symlink pointing at it
   * @param identity a user name or a membership expression
   * @throws RepositoryException when the node's ACL can't be read or saved
   */
  private static void grantReadPermission(Node node, String identity) throws RepositoryException {
    if (node.canAddMixin(EXO_PRIVILEGEABLE)) {
      node.addMixin(EXO_PRIVILEGEABLE);
    }
    if (!isPermitted(node, identity)) {
      ((ExtendedNode) node).setPermission(identity, new String[] { PermissionType.READ });
    }
    node.save();
  }

  /**
   * @return the identities whose entry the node's own access list holds: no
   *         grant is due to them. Read before the first grant gives the node
   *         a list of its own, which copies its folder's entries as its own; an
   *         entry the node only reads from its folder does not count
   */
  private static Set<String> getHeldIdentities(Node node, Set<String> identities) throws RepositoryException {
    Set<String> heldIdentities = new HashSet<>();
    if (node.isNodeType(EXO_PRIVILEGEABLE)) {
      for (String identity : identities) {
        if (isPermitted(node, identity)) {
          heldIdentities.add(identity);
        }
      }
    }
    return heldIdentities;
  }

  /**
   * @return true when the node's access list already holds an entry for the
   *         identity: no grant is then due to it
   */
  private static boolean isPermitted(Node node, String identity) throws RepositoryException {
    AccessControlList permsList = ((ExtendedNode) node).getACL();
    return permsList != null && !permsList.getPermissions(identity).isEmpty();
  }

  private Node getDestinationFolder(Node rootNode, Long entityId) {
    Node parentNode;
    try {
      if (rootNode.hasNode("task")) {
        parentNode = rootNode.getNode("task");
      } else {
        parentNode = rootNode.addNode("task", NT_FOLDER);
        rootNode.save();
      }
      if (parentNode.hasNode(String.valueOf(entityId))) {
        return parentNode.getNode(String.valueOf(entityId));
      } else {
        Node taskNode = parentNode.addNode(String.valueOf(entityId), NT_FOLDER);
        parentNode.save();
        return taskNode;
      }
    } catch (RepositoryException repositoryException) {
      LOG.error("Could not create and return parent folder for task {} under root folder {}",
                entityId,
                rootNode,
                repositoryException);
      return rootNode;
    }
  }

  private static Node getGroupNode(NodeHierarchyCreator nodeHierarchyCreator,
                                   Session session,
                                   String groupId) throws RepositoryException {
    String groupsHomePath = getGroupsPath(nodeHierarchyCreator);
    String groupPath = groupsHomePath + groupId + "/" + DOCUMENTS_NODE;
    if (session.itemExists(groupPath)) {
      return (Node) session.getItem(groupPath);
    }
    return null;
  }

  private static String getGroupsPath(NodeHierarchyCreator nodeHierarchyCreator) {
    String groupsPath = nodeHierarchyCreator.getJcrPath(GROUPS_PATH_ALIAS);
    if (StringUtils.isBlank(groupsPath)) {
      groupsPath = DEFAULT_GROUPS_HOME_PATH;
    }
    return groupsPath;
  }
}
