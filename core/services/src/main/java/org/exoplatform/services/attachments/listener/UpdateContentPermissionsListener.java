/*
 * Copyright (C) 2024 eXo Platform SAS.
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
package org.exoplatform.services.attachments.listener;

import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.storage.AttachmentStorage;
import org.exoplatform.services.attachments.utils.Utils;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentGrantOperation;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.listener.Event;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityRegistry;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.services.listener.Listener;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.UnsupportedRepositoryOperationException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.AccessControlException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class UpdateContentPermissionsListener extends Listener<Map<String, Object>, Space> {

  private final RepositoryService      repositoryService;

  private final AttachmentStorage attachmentStorage;

  private final TrashService           trashService;


  public static final String           QUARANTINE           = "/Quarantine/";

  public static final String           CONTENT              = "content";

  public static final String           SPACES               = "spaces";

  public static final String           AUDIENCE             = "audience";

  public static final String           USER                 = "user";

  public static final String           ALL_AUDIENCE         = "all";

  private static final String          ANY                  = "any";

  private static final String          IMAGE_SRC_REGEX      = "src=\"/portal/rest/images/?(.+)?\"";

  private static final Log             LOG                  = ExoLogger.getLogger(UpdateContentPermissionsListener.class);

  public UpdateContentPermissionsListener(RepositoryService repositoryService,
                                          AttachmentStorage attachmentStorage,
                                          TrashService trashService) {
    this.repositoryService = repositoryService;
    this.attachmentStorage = attachmentStorage;
    this.trashService = trashService;
  }

  @Override
  public void onEvent(Event event) throws Exception {

    SessionProviderService sessionProviderService = ExoContainerContext.getService(SessionProviderService.class);
    SessionProvider currentSessionProvider = sessionProviderService.getSessionProvider(null);
    // set system session provider to avoid SessionProviderService NullPointerException with spring context
    SessionProvider sessionProvider = SessionProvider.createSystemProvider();
    sessionProviderService.setSessionProvider(null, sessionProvider);
    try {
      Map<String, Object> data = (Map<String, Object>) event.getData();
      List<String> attachmentsIds = new ArrayList<>();
      String entityType = data.containsKey("entityType") ? (String) data.get("entityType") : null;
      String entityId = data.containsKey("entityId") ? (String) data.get("entityId") : null;
      // A node is opened to the audience only when the user who changes the permissions can read it
      Identity userIdentity = getUserIdentity(data.get(USER) instanceof String user ? user : null);
      if (userIdentity == null) {
        LOG.warn("The files of the content {} are left as they are: the user who changes its permissions is unknown", entityId);
        return;
      }
      if (StringUtils.isNotEmpty(entityId) && StringUtils.isNotEmpty(entityType)) {
        attachmentsIds.addAll(attachmentStorage.getAttachmentsByEntity(Long.valueOf(entityId), entityType).stream().map(Attachment::getId).toList());
      }
      String audience = (String) data.get(AUDIENCE);
      List<Space> spaces = (List<Space>) data.get(SPACES);
      String content = (String) data.get(CONTENT);
      if (content != null) {
        attachmentsIds.addAll(extractImageAttachmentUuidOrPath(content));
      }
      updateNodePermissions(attachmentsIds,
                            audience,
                            spaces,
                            userIdentity,
                            sessionProviderService,
                            getDocumentSpaceGuard().newGrantOperation(userIdentity.getUserId(),
                                                                      DocumentGrantOperation.SOURCE_NEWS));
    } finally {
      // Give the rest of the caller's thread back the session provider it had
      sessionProviderService.setSessionProvider(null, currentSessionProvider);
      sessionProvider.close();
    }
  }

  protected DocumentSpaceGuard getDocumentSpaceGuard() {
    return DocumentSpaceGuard.getInstance();
  }

  private List<String> extractImageAttachmentUuidOrPath(String content) {
    List<String> imageNodeIds = new ArrayList<>();
    Matcher matcher = Pattern.compile(IMAGE_SRC_REGEX).matcher(content);
    while (matcher.find()) {
      String srcStringPart = matcher.group(1);
      if (srcStringPart.contains("\"")) {
        // content has many images
        matcher = Pattern.compile(IMAGE_SRC_REGEX).matcher(srcStringPart);
        srcStringPart = srcStringPart.substring(0, srcStringPart.indexOf("\""));
      }
      String attachmentNodeId = srcStringPart.substring(srcStringPart.lastIndexOf("/") + 1);
      imageNodeIds.add(attachmentNodeId);
    }
    StringBuilder existingUploadImagesSrcRegex = new StringBuilder();
    existingUploadImagesSrcRegex.append("src=\"");
    existingUploadImagesSrcRegex.append(CommonsUtils.getCurrentDomain());
    existingUploadImagesSrcRegex.append("/");
    existingUploadImagesSrcRegex.append(PortalContainer.getCurrentPortalContainerName());
    existingUploadImagesSrcRegex.append("/");
    existingUploadImagesSrcRegex.append(CommonsUtils.getRestContextName());
    existingUploadImagesSrcRegex.append("/jcr/?(.+)?\"");

    String repositoryAndWorkSpaceSuffix = "/repository/collaboration";
    Matcher pathMatcher = Pattern.compile(existingUploadImagesSrcRegex.toString()).matcher(content);
    while (pathMatcher.find()) {
      String srcStringPart = pathMatcher.group(1);
      if (srcStringPart.contains("\"")) {
        // content has many than images
        pathMatcher = Pattern.compile(existingUploadImagesSrcRegex.toString()).matcher(srcStringPart);
        srcStringPart = srcStringPart.substring(0, srcStringPart.indexOf("\""));
      }
      String imagePath = srcStringPart.substring(srcStringPart.indexOf(repositoryAndWorkSpaceSuffix)
          + repositoryAndWorkSpaceSuffix.length());
      imageNodeIds.add(imagePath);
    }
    return imageNodeIds;
  }

  private void updateNodePermissions(List<String> identifiers,
                                     String audience,
                                     List<Space> spaces,
                                     Identity userIdentity,
                                     SessionProviderService sessionProviderService,
                                     DocumentGrantOperation grantOperation) throws RepositoryException {

    Session session = Utils.getSystemSession(sessionProviderService, repositoryService);
    if (!CollectionUtils.isEmpty(identifiers)) {
      SessionProvider userSessionProvider = Utils.getUserSessionProvider(repositoryService, userIdentity);
      try {
        Session userSession = userSessionProvider.getSession(Utils.getCurrentWorkspace(repositoryService),
                                                             repositoryService.getCurrentRepository());
        for (String attachmentId : identifiers) {
          Node attachmentNode = getNodeReadByUser(session, userSession, attachmentId);
          if (attachmentNode == null) {
            continue;
          }
          // A target whose own READ entry the node holds is due no grant:
          // nothing is decided for it. The node gets an access list of its
          // own only for a write: adding one copies its folder's entries as
          // its own, which a refused grant must not leave behind
          Set<String> heldTargets = getHeldTargets(attachmentNode, spaces, audience);
          if (trashService.isInTrash(attachmentNode)) {
            keepAccessForRestore(userSession, attachmentNode, audience, spaces, heldTargets, grantOperation);
          } else if (!attachmentNode.getPath().startsWith(QUARANTINE)) {
            if (spaces != null) {
              for (Space space : spaces) {
                String target = "*:" + space.getGroupId();
                if (heldTargets.contains(target) || grantOperation.canGrant(attachmentNode, target)) {
                  grantRead(attachmentNode, target);
                }
              }
            }
            // No audience (a draft, or an article posted without publication): the all-users entry is left as it is.
            // It is given to a node, or taken away from it, only where the user can change its permissions
            if (ALL_AUDIENCE.equals(audience)) {
              if (!isReadByAllUsers(attachmentNode)
                  && canChangePermissions(userSession, attachmentNode)
                  && (heldTargets.contains(ANY) || grantOperation.canGrant(attachmentNode, ANY))) {
                grantRead(attachmentNode, ANY);
              }
            } else if (StringUtils.isNotEmpty(audience)
                       && isReadByAllUsers(attachmentNode)
                       && canChangePermissions(userSession, attachmentNode)) {
              addOwnAccessList(attachmentNode);
              ((ExtendedNode) attachmentNode).removePermission(ANY, PermissionType.READ);
              attachmentNode.save();
            }
          }
        }
      } finally {
        userSessionProvider.close();
      }
    }
  }

  /**
   * Gives the node an identifier names, a UUID or a path, when the user can
   * read it: the user's own session is asked, which refuses a node the user
   * has no read right on. A node that can't be resolved, or the user can't
   * read, is left out and does not stop the others: the expected refusals are
   * logged at debug level, any other failure as a warning.
   *
   * @param session the system session, which resolves the identifier
   * @param userSession a session opened as the user
   * @param attachmentId the UUID or the path of the node
   * @return the node of the system session, or null when it is missing, can't
   *         be resolved or the user can't read it
   */
  private Node getNodeReadByUser(Session session, Session userSession, String attachmentId) {
    try {
      Node attachmentNode;
      boolean isNodeUUID = !attachmentId.contains("/");
      if (isNodeUUID) {
        attachmentNode = session.getNodeByUUID(attachmentId);
      } else {
        attachmentNode = (Node) session.getItem(URLDecoder.decode(attachmentId, StandardCharsets.UTF_8));
      }
      ((ExtendedSession) userSession).getNodeByIdentifier(((ExtendedNode) attachmentNode).getIdentifier());
      return attachmentNode;
    } catch (ItemNotFoundException | PathNotFoundException | AccessDeniedException | UnsupportedRepositoryOperationException
             | ClassCastException | IllegalArgumentException e) {
      // a node that is missing, a shortcut, a property, a malformed identifier or a node the user can't read
      LOG.debug("A file of the content is left as it is", e);
      return null;
    } catch (RepositoryException | RuntimeException e) { // NOSONAR one node out of reach must not stop the others
      LOG.warn("A file of the content is left as it is: unexpected failure", e);
      return null;
    }
  }

  private boolean isReadByAllUsers(Node node) throws RepositoryException {
    return ((ExtendedNode) node).getACL().getPermissions(ANY).contains(PermissionType.READ);
  }

  /**
   * Whether the user can change the permissions of a node: the node read
   * through the user's own session answers, as it does before it changes its
   * access list. Any failure reads as no, and the all-users read right of the
   * node is then left as it is.
   *
   * @param userSession a session opened as the user
   * @param node the node of the system session
   * @return true when the user holds the right to change the node's permissions
   */
  private boolean canChangePermissions(Session userSession, Node node) {
    try {
      ((ExtendedNode) ((ExtendedSession) userSession).getNodeByIdentifier(((ExtendedNode) node).getIdentifier()))
                                                     .checkPermission(PermissionType.CHANGE_PERMISSION);
      return true;
    } catch (AccessControlException | AccessDeniedException e) {
      LOG.debug("The all-users read right of a file of the content is left as it is: the user can't change its permissions", e);
      return false;
    } catch (RepositoryException | RuntimeException e) { // NOSONAR a doubt leaves the right as it is
      LOG.warn("The all-users read right of a file of the content is left as it is: unexpected failure", e);
      return false;
    }
  }

  /**
   * Gives the identity of a user: the one registered for a connected user, else
   * the one the authenticator builds.
   *
   * @param username the user name
   * @return the identity, or null when the user name is blank or no identity
   *         can be built for it
   */
  private Identity getUserIdentity(String username) {
    if (StringUtils.isBlank(username)) {
      return null;
    }
    try {
      Identity identity = ExoContainerContext.getService(IdentityRegistry.class).getIdentity(username);
      return identity == null ? ExoContainerContext.getService(Authenticator.class).createIdentity(username) : identity;
    } catch (Exception e) { // NOSONAR no identity, whatever the reason, is no right to read
      LOG.debug("No identity can be built for the user who changes the permissions of a content", e);
      return null;
    }
  }

  /**
   * Gives an identity the read right on a node, keeping every other right it
   * holds there. A node that already gives it the read right, through its own
   * access list or its folder's, is left untouched.
   */
  private void grantRead(Node node, String identity) throws RepositoryException {
    ExtendedNode extendedNode = (ExtendedNode) node;
    if (extendedNode.getACL().getPermissions(identity).contains(PermissionType.READ)) {
      return;
    }
    addOwnAccessList(node);
    Set<String> permissions = new LinkedHashSet<>(extendedNode.getACL().getPermissions(identity));
    permissions.add(PermissionType.READ);
    extendedNode.setPermission(identity, permissions.toArray(new String[0]));
    node.save();
  }

  private void addOwnAccessList(Node node) throws RepositoryException {
    if (node.canAddMixin(NodetypeConstant.EXO_PRIVILEGEABLE)) {
      node.addMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
    }
  }

  /**
   * A document in the trash is given no access while it is there: it keeps the
   * permissions it was deleted with, which its restore relies on. Adding the
   * {@code exo:privilegeable} mixin would copy
   * the trash folder's permissions onto it. The access the content gives is
   * kept for its restore instead ({@link TrashService#keepReadAccess}). The
   * all-users access the content no longer gives is withdrawn, from what is
   * kept and from a document that has permissions of its own. As for a document
   * out of the trash, the all-users access is kept or withdrawn only where the
   * user can change its permissions.
   * <p>
   * The restore gives what is kept as the system, without the user who asked
   * for it: the document's space decides each target here, for that user. A
   * target it refuses is not kept, nor is one whose own READ entry the document
   * holds, which its restore leaves in place and which needs no decision.
   */
  private void keepAccessForRestore(Session userSession,
                                    Node attachmentNode,
                                    String audience,
                                    List<Space> spaces,
                                    Set<String> heldTargets,
                                    DocumentGrantOperation grantOperation) throws RepositoryException {
    if (spaces != null) {
      for (Space space : spaces) {
        String target = "*:" + space.getGroupId();
        if (!heldTargets.contains(target) && grantOperation.canGrant(attachmentNode, target)) {
          trashService.keepReadAccess(attachmentNode, target);
        }
      }
    }
    if (ALL_AUDIENCE.equals(audience)) {
      if (!heldTargets.contains(ANY)
          && canChangePermissions(userSession, attachmentNode)
          && grantOperation.canGrant(attachmentNode, ANY)) {
        trashService.keepReadAccess(attachmentNode, ANY);
      }
    } else if (StringUtils.isNotEmpty(audience) && canChangePermissions(userSession, attachmentNode)) {
      trashService.dropReadAccess(attachmentNode, ANY);
      if (attachmentNode.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)) {
        ((ExtendedNode) attachmentNode).removePermission(ANY, PermissionType.READ);
      }
    }
    attachmentNode.save();
  }

  /**
   * @return the targets of the grants whose own READ entry the node holds,
   *         read before the node gets an access list of its own: adding one
   *         copies its folder's entries as the node's own
   */
  private static Set<String> getHeldTargets(Node node, List<Space> spaces, String audience) {
    Set<String> targets = new HashSet<>();
    if (spaces != null) {
      spaces.forEach(space -> targets.add("*:" + space.getGroupId()));
    }
    if (ALL_AUDIENCE.equals(audience)) {
      targets.add(ANY);
    }
    targets.removeIf(target -> !DocumentGrantOperation.holdsRead(node, target));
    return targets;
  }
}
