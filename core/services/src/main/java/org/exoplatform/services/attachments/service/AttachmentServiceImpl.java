/*
 * Copyright (C) 2021 eXo Platform SAS.
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, see<http://www.gnu.org/licenses/>.
 */
package org.exoplatform.services.attachments.service;

import java.security.AccessControlException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import javax.jcr.*;

import org.apache.commons.lang3.StringUtils;

import io.meeds.portal.plugin.AclPlugin;
import io.meeds.social.space.security.exception.ActivityAttachmentRefusedException;
import io.meeds.social.space.security.exception.SpaceSecurityRefusedException;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.ecm.utils.permission.PermissionUtil;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.services.attachments.model.Permission;
import org.exoplatform.services.attachments.model.ActivityFileAttachment;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.model.AttachmentLink;
import org.exoplatform.services.attachments.plugin.AttachmentACLPlugin;
import org.exoplatform.services.attachments.storage.AttachmentStorage;
import org.exoplatform.services.attachments.utils.EntityBuilder;
import org.exoplatform.services.attachments.utils.Utils;
import org.exoplatform.services.cms.documents.DocumentService;
import org.exoplatform.services.cms.documents.NewDocumentTemplate;
import org.exoplatform.services.cms.documents.NewDocumentTemplateProvider;
import org.exoplatform.services.cms.documents.security.DocumentArrival;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.wcm.core.NodeLocation;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;

import static org.exoplatform.services.cms.impl.Utils.cleanNameWithAccents;
import static org.exoplatform.services.cms.impl.Utils.isHiddenInTrash;

public class AttachmentServiceImpl implements AttachmentService {

  private static final Log                 LOG        = ExoLogger.getExoLogger(AttachmentServiceImpl.class);

  private static final int                 MAX_WARNED_ENTITY_TYPES = 100;

  private RepositoryService                repositoryService;

  private SessionProviderService           sessionProviderService;

  private AttachmentStorage                attachmentStorage;

  private DocumentService                  documentService;

  private IdentityManager                  identityManager;

  private ManageDriveService               manageDriveService;

  private NodeHierarchyCreator             nodeHierarchyCreator;

  private NodeFinder                       nodeFinder;

  private LinkManager                      linkManager;

  private Map<String, AttachmentEntityTypePlugin> attachmentPlugins;

  private Map<String, AttachmentACLPlugin> aclPlugins = new HashMap<>();

  private final Set<String>                warnedEntityTypes = ConcurrentHashMap.newKeySet();

  private UserACL                          userAcl;

  public AttachmentServiceImpl(AttachmentStorage attachmentStorage,
                               RepositoryService repositoryService,
                               SessionProviderService sessionProviderService,
                               DocumentService documentService,
                               IdentityManager identityManager,
                               ManageDriveService manageDriveService,
                               NodeHierarchyCreator nodeHierarchyCreator,
                               NodeFinder nodeFinder,
                               LinkManager linkManager) {

    this.attachmentStorage = attachmentStorage;
    this.repositoryService = repositoryService;
    this.sessionProviderService = sessionProviderService;
    this.documentService = documentService;
    this.identityManager = identityManager;
    this.manageDriveService = manageDriveService;
    this.nodeHierarchyCreator = nodeHierarchyCreator;
    this.nodeFinder = nodeFinder;
    this.linkManager = linkManager;
    this.attachmentPlugins = new HashMap<>();
  }

  @Override
  public Attachment linkAttachmentToEntity(long userIdentityId,
                                           long entityId,
                                           String entityType,
                                           String attachmentId) throws IllegalAccessException,
                                                                                          ObjectNotFoundException {
    return linkAttachmentToEntity(userIdentityId, entityId, entityType, attachmentId, false);
  }

  @Override
  public Attachment linkCreatorAttachmentToEntity(long userIdentityId,
                                                  long entityId,
                                                  String entityType,
                                                  String attachmentId) throws IllegalAccessException, ObjectNotFoundException {
    return linkAttachmentToEntity(userIdentityId, entityId, entityType, attachmentId, true);
  }

  private Attachment linkAttachmentToEntity(long userIdentityId,
                                            long entityId,
                                            String entityType,
                                            String attachmentId,
                                            boolean creatorsOwn) throws IllegalAccessException, ObjectNotFoundException {
    if (entityId <= 0) {
      throw new IllegalArgumentException("Entity Id must be positive");
    }

    if (StringUtils.isBlank(entityType)) {
      throw new IllegalArgumentException("Entity type is mandatory");
    }

    if (StringUtils.isBlank(attachmentId)) {
      throw new IllegalArgumentException("attachments Id must not be empty");
    }

    if (userIdentityId <= 0) {
      throw new IllegalAccessException("User identity must be positive");
    }

    Identity userIdentity = identityManager.getIdentity(String.valueOf(userIdentityId));
    if (userIdentity == null) {
      throw new IllegalAccessException("User with name " + userIdentityId + " doesn't exist");
    }

    // Both rights are checked before the entity type plugin prepares the link
    checkCanEditEntity(userIdentityId, entityType, entityId);
    checkCanReadAttachment(entityType, attachmentId, userIdentity);
    checkCanAttachInside(entityType, entityId, attachmentId, creatorsOwn ? userIdentity.getRemoteId() : null);

    List<String> attachmentIds = getAttachmentEntityTypePlugin(entityType).getlinkedAttachments(entityType,
                                                                                               entityId,
                                                                                               attachmentId,
                                                                                               userIdentity.getRemoteId());

    for (String attachment : attachmentIds) {
      attachmentStorage.linkAttachmentToEntity(entityId, entityType, attachment);
    }
    return getAttachmentByIdByEntity(entityType, entityId, attachmentId, userIdentityId);
  }

  @Override
  public void updateEntityAttachments(long userIdentityId,
                                      long entityId,
                                      String entityType,
                                      List<String> attachmentIds) throws IllegalAccessException, ObjectNotFoundException {
    if (entityId <= 0) {
      throw new IllegalArgumentException("Entity Id must be positive");
    }

    if (StringUtils.isEmpty(entityType)) {
      throw new IllegalArgumentException("Entity type is mandatory");
    }

    if (userIdentityId <= 0) {
      throw new IllegalAccessException("User identity must be positive");
    }

    attachmentIds.forEach(attachmentId -> {
      if (StringUtils.isBlank(attachmentId)) {
        throw new IllegalArgumentException("attachmentId must not be empty");
      }
    });

    List<Attachment> existingEntityAttachments;
    try {
      existingEntityAttachments = attachmentStorage.getAttachmentsByEntity(entityId, entityType);
    } catch (Exception e) {
      throw new IllegalStateException("Can't get attachments of entity with type " + entityType + " and id " + entityId, e);
    }
    List<String> existingAttachmentsIds = existingEntityAttachments.stream().map(Attachment::getId).collect(Collectors.toList());
    // Every right is checked before the first removal or link, so a refused id
    // leaves the entity untouched
    List<String> newAttachmentIds = attachmentIds.stream()
                                                 .filter(id -> !existingAttachmentsIds.contains(id) && StringUtils.isNotEmpty(id))
                                                 .toList();
    if (!newAttachmentIds.isEmpty()) {
      checkCanEditEntity(userIdentityId, entityType, entityId);
      Identity userIdentity = identityManager.getIdentity(String.valueOf(userIdentityId));
      for (String newAttachmentId : newAttachmentIds) {
        checkCanReadAttachment(entityType, newAttachmentId, userIdentity);
      }
      for (String newAttachmentId : newAttachmentIds) {
        checkCanAttachInside(entityType, entityId, newAttachmentId, null);
      }
    }
    // delete removed attachments, except the ones the user can't see: the list
    // sent back holds only what the user was shown
    if (attachmentIds.isEmpty()) {
      deleteAllEntityAttachments(userIdentityId, entityId, entityType);
    } else {
      for (Attachment existingAttachment : existingEntityAttachments) {
        String attachmentId = existingAttachment.getId();
        if (!attachmentIds.contains(attachmentId) && attachmentId != null && !isHiddenToUser(existingAttachment)) {
          deleteAttachmentItemById(userIdentityId, entityId, entityType, attachmentId);
        }
      }
    }

    // attach new added files
    if (attachmentIds != null && !attachmentIds.isEmpty()) {
      for (String attachmentId : attachmentIds) {
        if (!existingAttachmentsIds.contains(attachmentId) && StringUtils.isNotEmpty(attachmentId)) {
          linkAttachmentToEntity(userIdentityId, entityId, entityType, attachmentId);
        }
      }
    }
  }

  private void checkCanEditEntity(long userIdentityId, String entityType, long entityId) throws IllegalAccessException {
    EntityAcl entityAcl = resolveEntityAcl(entityType);
    if (entityAcl != null && !entityAcl.canEdit(userIdentityId, entityId)) {
      throw new IllegalAccessException("User with identity id " + userIdentityId + " is not allowed to edit the entity with type "
          + entityType + " and id " + entityId);
    }
  }

  /**
   * The storage keeps the entity type in upper case, so the rule of an entity
   * type is found whatever the case of the type it is asked for
   */
  private AttachmentACLPlugin findAclPlugin(String entityType) {
    AttachmentACLPlugin attachmentACLPlugin = this.aclPlugins.get(entityType);
    if (attachmentACLPlugin == null) {
      attachmentACLPlugin = this.aclPlugins.entrySet()
                                           .stream()
                                           .filter(entry -> StringUtils.equalsIgnoreCase(entry.getKey(), entityType))
                                           .map(Map.Entry::getValue)
                                           .findFirst()
                                           .orElse(null);
    }
    return attachmentACLPlugin;
  }

  /**
   * Resolves the access control of an entity type: the
   * {@link AttachmentACLPlugin} registered for it, else the portal
   * {@link AclPlugin} of the same object type, else none, in which case only the
   * document permissions apply (logged once per type).
   */
  private EntityAcl resolveEntityAcl(String entityType) {
    AttachmentACLPlugin attachmentACLPlugin = findAclPlugin(entityType);
    if (attachmentACLPlugin != null) {
      return new PluginEntityAcl(attachmentACLPlugin);
    }
    UserACL acl = getUserAcl();
    String objectType = acl == null ? null : findAclObjectType(acl, entityType);
    if (objectType != null) {
      return new ObjectEntityAcl(acl, identityManager, objectType);
    }
    warnNoAclPlugin(entityType);
    return null;
  }

  /**
   * UserACL doesn't list its plugins: the object type is looked up as asked,
   * then in lower case, upper case and capitalized
   */
  private static String findAclObjectType(UserACL acl, String entityType) {
    if (StringUtils.isBlank(entityType)) {
      return null;
    }
    Set<String> candidates = new LinkedHashSet<>(List.of(entityType,
                                                         entityType.toLowerCase(),
                                                         entityType.toUpperCase(),
                                                         StringUtils.capitalize(entityType.toLowerCase())));
    return candidates.stream().filter(acl::hasAclPlugin).findFirst().orElse(null);
  }

  private void warnNoAclPlugin(String entityType) {
    if (StringUtils.isBlank(entityType) || warnedEntityTypes.size() >= MAX_WARNED_ENTITY_TYPES) {
      return;
    }
    String type = StringUtils.left(entityType.replaceAll("[\\p{Cntrl}]", "_"), 64);
    if (warnedEntityTypes.add(type.toLowerCase())) {
      logNoAclPlugin(type);
    }
  }

  protected void logNoAclPlugin(String entityType) {
    LOG.warn("No access control plugin covers attachment entity type '{}': only the document permissions apply", entityType);
  }

  protected UserACL getUserAcl() {
    if (userAcl == null) {
      userAcl = ExoContainerContext.getService(UserACL.class);
    }
    return userAcl;
  }

  /**
   * Checks that a user may link a document to an entity: the current session
   * reads its node, a shortcut read as itself; for an entity type whose
   * {@link AttachmentACLPlugin#readsWithoutAdministrators} answers true, the
   * user also reads that node without the platform administrators' entry. A
   * node read only through that entry is answered as one the user cannot read.
   *
   * @param entityType the type of the entity linked to
   * @param attachmentId the node's identifier
   * @param user the user who links it; null reads nothing where the
   *          administrators' entry is not counted
   * @throws ObjectNotFoundException when the node does not exist or the user
   *           cannot read it
   * @throws IllegalStateException when the node or its access list cannot be
   *           read
   */
  private void checkCanReadAttachment(String entityType, String attachmentId, Identity user) throws ObjectNotFoundException {
    boolean canRead;
    try {
      canRead = checkAttachmentJCRPermission(attachmentId, PermissionType.READ);
    } catch (IllegalStateException e) {
      if (e.getCause() instanceof ItemNotFoundException) {
        throw new ObjectNotFoundException("Attachment with id " + attachmentId + " not found");
      }
      throw e;
    }
    if (canRead && isReadWithoutAdministrators(entityType)) {
      canRead = readsWithoutAdministrators(attachmentId, user);
    }
    if (!canRead) {
      throw new ObjectNotFoundException("Attachment with id " + attachmentId + " not found");
    }
  }

  /**
   * @return whether the ACL plugin of an entity type counts no platform
   *         administrators' entry as its user's read; false for a type with no
   *         ACL plugin
   */
  private boolean isReadWithoutAdministrators(String entityType) {
    AttachmentACLPlugin attachmentACLPlugin = findAclPlugin(entityType);
    return attachmentACLPlugin != null && attachmentACLPlugin.readsWithoutAdministrators();
  }

  /**
   * Refuses to attach a document of a space keeping its documents inside to an
   * entity that does not lie in that space alone, as the entity type's plugin
   * names the spaces the entity lies in. Nobody is exempt. Read through the
   * user's session, whose read right on the attachment is checked before.
   *
   * @param creator the user who brings a file of their own to the entity they
   *          created, whose being outside the space then doesn't count, as long
   *          as the file, no shortcut, lies in the entity's folder; null for
   *          any other link
   * @throws ActivityAttachmentRefusedException when the entity lies in no
   *           space, or in another space than the document's
   */
  private void checkCanAttachInside(String entityType, long entityId, String attachmentId, String creator) {
    DocumentSpaceGuard guard = getDocumentSpaceGuard();
    try {
      Session session = Utils.getSession(sessionProviderService, repositoryService);
      Node attachmentNode = ((ExtendedSession) session).getNodeByIdentifier(attachmentId);
      Space space = guard.getKeptInsideSpace(attachmentNode, new HashMap<>());
      if (space == null) {
        return;
      }
      AttachmentEntityTypePlugin plugin = getAttachmentEntityTypePlugin(entityType);
      Set<Long> entitySpaceIds = creator != null && isFileOfEntityFolder(attachmentNode, space, entityType, entityId)
                                                                                    ? plugin.getEntitySpaceIds(entityId, creator)
                                                                                    : plugin.getEntitySpaceIds(entityId);
      if (!liesInSpaceAlone(entitySpaceIds, space)) {
        throw new ActivityAttachmentRefusedException(ActivityAttachmentRefusedException.KEPT_INSIDE_ATTACH,
                                                     space.getSpaceId(),
                                                     guard.getDocumentIdentifier(attachmentNode),
                                                     ActivityAttachmentRefusedException.ATTACH_ACTION);
      }
    } catch (RepositoryException e) {
      throw new IllegalStateException("Whether the space of attachment " + attachmentId
          + " keeps its documents inside could not be read", e);
    }
  }

  /**
   * @return true when the node, no shortcut, whose target is another document,
   *         lies right in the entity's folder at the root of the space's drive;
   *         its path is read, not its folder, which the user may not read
   */
  private boolean isFileOfEntityFolder(Node node, Space space, String entityType, long entityId) throws RepositoryException {
    if (node.isNodeType(NodetypeConstant.EXO_SYMLINK)) {
      return false;
    }
    DriveData drive;
    try {
      drive = manageDriveService.getGroupDrive(space.getGroupId());
    } catch (Exception e) {
      throw new RepositoryException("The drive of the space " + space.getGroupId() + " can't be read", e);
    }
    String path = node.getPath();
    return drive != null
        && path.substring(0, path.lastIndexOf('/')).equals(drive.getHomePath() + "/" + entityType + "/" + entityId);
  }

  private static boolean liesInSpaceAlone(Set<Long> entitySpaceIds, Space space) {
    return entitySpaceIds != null && !entitySpaceIds.isEmpty()
        && entitySpaceIds.stream().allMatch(spaceId -> spaceId != null && spaceId == space.getSpaceId());
  }

  /**
   * @return whether a user reads a node, read as itself through the current
   *         session, without the platform administrators' entry
   */
  private boolean readsWithoutAdministrators(String attachmentId, Identity user) {
    try {
      Session session = Utils.getSession(sessionProviderService, repositoryService);
      Node attachmentNode = ((ExtendedSession) session).getNodeByIdentifier(attachmentId);
      org.exoplatform.services.security.Identity identity = user == null ? null
                                                                          : getUserAcl().getUserIdentity(user.getRemoteId());
      return getDocumentArrival().readsWithoutAdministrators(attachmentNode, identity);
    } catch (RepositoryException e) {
      throw new IllegalStateException("Can't read the access list of attachment node with id " + attachmentId, e);
    }
  }

  @Override
  public void deleteAllEntityAttachments(long userIdentityId, long entityId, String entityType) throws ObjectNotFoundException,
                                                                                                IllegalAccessException {
    if (entityId <= 0) {
      throw new IllegalArgumentException("Entity Id must be positive");
    }

    if (StringUtils.isEmpty(entityType)) {
      throw new IllegalArgumentException("Entity type is mandatory");
    }

    if (userIdentityId <= 0) {
      throw new IllegalAccessException("User identity must be positive");
    }

    Identity userIdentity = identityManager.getIdentity(String.valueOf(userIdentityId));
    boolean canDetach = canDetach(userIdentityId, entityType, entityId, "");
    if (userIdentity == null || !canDetach) {
      throw new IllegalAccessException("User with name " + userIdentityId + " doesn't exist");
    }

    List<Attachment> existingEntityAttachments;
    try {
      existingEntityAttachments = attachmentStorage.getAttachmentsByEntity(entityId, entityType);
    } catch (Exception e) {
      throw new IllegalStateException("Can't get attachments of entity with type " + entityType + " and id " + entityId, e);
    }
    if (existingEntityAttachments.isEmpty()) {
      throw new ObjectNotFoundException("Entity with id " + entityId + " and type" + entityType + " has no attachment linked");
    }

    // The attachments the user can't see stay linked: they were never shown to them
    for (Attachment existingAttachment : existingEntityAttachments) {
      if (!isHiddenToUser(existingAttachment)) {
        deleteAttachmentItemById(userIdentityId, entityId, entityType, existingAttachment.getId());
      }
    }
  }

  /**
   * @param attachment an attachment of an entity, as the storage builds it for
   *          the current user
   * @return true when the current user can't read the attachment's node, so
   *         that it was not shown to them
   */
  private static boolean isHiddenToUser(Attachment attachment) {
    return attachment.getAcl() != null && !attachment.getAcl().isCanAccess();
  }

  @Override
  public void deleteAttachmentItemById(long userIdentityId,
                                       long entityId,
                                       String entityType,
                                       String attachmentId) throws ObjectNotFoundException, IllegalAccessException {
    if (entityId <= 0) {
      throw new IllegalArgumentException("Entity Id must be positive");
    }

    if (StringUtils.isEmpty(entityType)) {
      throw new IllegalArgumentException("Entity type is mandatory");
    }

    if (userIdentityId <= 0) {
      throw new IllegalAccessException("User identity must be positive");
    }

    if (StringUtils.isBlank(attachmentId)) {
      throw new IllegalAccessException("AttachmentId must not be empty");
    }

    Identity userIdentity = identityManager.getIdentity(String.valueOf(userIdentityId));
    boolean canDetach = canDetach(userIdentityId, entityType, entityId, attachmentId);
    if (userIdentity == null || !canDetach) {
      throw new IllegalAccessException("User with name " + userIdentityId + " doesn't exist");
    }

    try {
      Attachment attachment = attachmentStorage.getAttachmentItemByEntity(entityId, entityType, attachmentId);
      if (attachment == null) {
        throw new ObjectNotFoundException("Attachment with id" + attachmentId + " linked to entity with id " + entityId
            + " and type" + entityType + " not found");
      }
    } catch (Exception e) {
      throw new IllegalStateException("Can't get attachment with jcr uuid " + attachmentId + " of entity with type " + entityType
          + " and id " + entityId);
    }

    attachmentStorage.deleteAttachmentItemByIdByEntity(entityId, entityType, attachmentId);
  }

  @Override
  public List<Attachment> getAttachmentsByEntity(long userIdentityId,
                                                 long entityId,
                                                 String entityType) throws IllegalAccessException {
    if (entityId <= 0) {
      throw new IllegalArgumentException("Entity Id should be positive");
    }

    if (StringUtils.isEmpty(entityType)) {
      throw new IllegalArgumentException("Entity type is mandatory");
    }

    List<Attachment> entityAttachments;
    try {
      entityAttachments = attachmentStorage.getAttachmentsByEntity(entityId, entityType);
    } catch (Exception e) {
      throw new IllegalStateException("Can't get attachments of entity with type " + entityType + " and id " + entityId, e);
    }

    if (!entityAttachments.isEmpty()) {
      entityAttachments.forEach(attachment -> {
        boolean canView = canView(userIdentityId, entityType, entityId, attachment.getId());
        boolean canEdit = canEdit(userIdentityId, entityType, entityId, attachment.getId());
        boolean canDetach = canDetach(userIdentityId, entityType, entityId, attachment.getId());
        Permission attachmentACL = new Permission(attachment.getAcl().isCanAccess(), canView, canDetach, canEdit);
        attachment.setAcl(attachmentACL);
      });
      markKeptInsideSpace(entityAttachments);
    }
    return entityAttachments;
  }

  @Override
  public Attachment getAttachmentByIdByEntity(String entityType, long entityId, String attachmentId, long userIdentityId) {
    Attachment attachment;
    Session session = null;
    try {
      session = Utils.getSession(sessionProviderService, repositoryService);

      attachment = EntityBuilder.fromAttachmentNode(repositoryService,
                                                    documentService,
                                                    linkManager,
                                                    Utils.getCurrentWorkspace(repositoryService),
                                                    session,
                                                    attachmentId);

      boolean canView = canView(userIdentityId, entityType, entityId, attachment.getId());
      boolean canDetach = canDetach(userIdentityId, entityType, entityId, attachment.getId());
      boolean canEdit = canEdit(userIdentityId, entityType, entityId, attachment.getId());
      Permission attachmentACL = new Permission(attachment.getAcl().isCanAccess(), canView, canDetach, canEdit);

      attachment.setAcl(attachmentACL);
      markKeptInsideSpace(session, Collections.singletonList(attachment));
    } catch (Exception e) {
      throw new IllegalStateException("Can't convert attachment JCR node with id " + attachmentId + " to entity", e);
    } finally {
      if (session != null) {
        session.logout();
      }
    }
    return attachment;
  }

  @Override
  public Attachment getAttachmentById(String attachmentId) throws ObjectNotFoundException {
    Session session = null;
    try {
      session = Utils.getSession(sessionProviderService, repositoryService);
      Attachment attachment = EntityBuilder.fromAttachmentNode(repositoryService,
                                                               documentService,
                                                               linkManager,
                                                               Utils.getCurrentWorkspace(repositoryService),
                                                               session,
                                                               attachmentId);
      markKeptInsideSpace(session, Collections.singletonList(attachment));
      return attachment;
    } catch (ObjectNotFoundException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalStateException("Can't convert attachment JCR node with id " + attachmentId + " to entity", e);
    } finally {
      if (session != null) {
        session.logout();
      }
    }
  }

  @Override
  public Attachment moveAttachmentToNewPath(long userIdentityId,
                                            String attachmentId,
                                            String newPathDrive,
                                            String newPath,
                                            String entityType,
                                            long entityId) throws IllegalAccessException {
    if (userIdentityId <= 0) {
      throw new IllegalArgumentException("User identity must be positive");
    }
    if (StringUtils.isEmpty(attachmentId)) {
      throw new IllegalArgumentException("Attachment id is mandatory");
    }
    if (StringUtils.isEmpty(newPathDrive)) {
      throw new IllegalArgumentException("New destination path's drive must not be empty");
    }
    if (!canEdit(userIdentityId, entityType, entityId, attachmentId)) {
      throw new IllegalAccessException("User with identity id" + userIdentityId + "is not allowed to move attachment with id"
          + attachmentId);
    }

    Session session = null;
    try {
      session = Utils.getSession(sessionProviderService, repositoryService);
      Node attachmentNode = ((ExtendedSession) session).getNodeByIdentifier(attachmentId);
      Node destNode = Utils.getParentFolderNode(session,
                                                manageDriveService,
                                                nodeHierarchyCreator,
                                                nodeFinder,
                                                newPathDrive,
                                                newPath);
      getDocumentSpaceGuard().checkCanLeaveSpace(attachmentNode, destNode, DocumentSpaceGuard.MOVE_ATTACHMENT_ACTION);
      // a move adds the node to the folder: the repository checks only add_node
      // there, while every other addition there also needs set_property
      if (!PermissionUtil.canAddNode(destNode) || !PermissionUtil.canSetProperty(destNode)) {
        throw new AccessDeniedException("The user may not add documents to the destination folder");
      }
      String destPath = destNode.getPath().concat("/").concat(attachmentNode.getName());
      session.move(attachmentNode.getPath(), destPath);
      Utils.applyFolderVisibility(attachmentNode, destNode);
      session.save();
      Attachment movedAttachment = EntityBuilder.fromAttachmentNode(repositoryService,
                                                                    documentService,
                                                                    linkManager,
                                                                    Utils.getCurrentWorkspace(repositoryService),
                                                                    session,
                                                                    attachmentId);
      markKeptInsideSpace(session, Collections.singletonList(movedAttachment));
      return movedAttachment;
    } catch (SpaceSecurityRefusedException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalStateException("Error while trying to move attachment node with id " + attachmentId + " to the new path "
          + newPath, e);
    } finally {
      if (session != null) {
        session.logout();
      }
    }
  }

  @Override
  public Attachment createNewDocument(org.exoplatform.services.security.Identity userIdentity,
                                      String title,
                                      String path,
                                      String pathDrive,
                                      String templateName) throws Exception {
    if (userIdentity == null) {
      throw new IllegalArgumentException("User identity is mandatory");
    }
    if (StringUtils.isEmpty(title)) {
      throw new IllegalArgumentException("New document title is mandatory");
    }
    if (!Utils.isValidDocumentTitle(title)) {
      throw new IllegalArgumentException("New document title is not valid");
    }
    if (StringUtils.isEmpty(path)) {
      throw new IllegalArgumentException("new document path is mandatory");
    }
    if (StringUtils.isEmpty(pathDrive)) {
      throw new IllegalArgumentException("new document path's drive is mandatory");
    }
    if (StringUtils.isEmpty(templateName)) {
      throw new IllegalArgumentException("template name is mandatory");
    }

    Session session = null;

    try {
      session = Utils.getSession(sessionProviderService, repositoryService);
      Node currentNode =
                       Utils.getParentFolderNode(session, manageDriveService, nodeHierarchyCreator, nodeFinder, pathDrive, path);

      if (!PermissionUtil.canAddNode(currentNode)){
        throw new IllegalAccessException("Permission to create a new document is missing");
      }
      title = org.exoplatform.services.cms.impl.Utils.normalizeFileBaseName(title);
      if (currentNode.hasNode(cleanNameWithAccents(title.toLowerCase()))) {
        throw new ItemExistsException("Document with the same name " + title + " already exist in this current path");
      }
      List<NewDocumentTemplate> documentTemplates = getDocumentTemplateList(userIdentity);
      NewDocumentTemplate documentTemplate = documentTemplates.stream()
                                                              .filter(template -> template.getName().equals(templateName))
                                                              .findFirst()
                                                              .orElse(null);
      if (documentTemplate != null) {
        Node createdDocument = documentService.createDocumentFromTemplate(currentNode, title, documentTemplate);
        session.save();
        Attachment attachment = EntityBuilder.fromAttachmentNode(repositoryService,
                                                                 documentService,
                                                                 linkManager,
                                                                 Utils.getCurrentWorkspace(repositoryService),
                                                                 session,
                                                                 createdDocument.getUUID());

        boolean canView = checkAttachmentJCRPermission(attachment.getId(), PermissionType.READ);
        boolean canDetach = checkAttachmentJCRPermission(attachment.getId(), PermissionType.REMOVE);
        boolean canEdit = checkAttachmentJCRPermission(attachment.getId(), PermissionType.SET_PROPERTY);
        Permission attachmentACL = new Permission(attachment.getAcl().isCanAccess(), canView, canDetach, canEdit);

        attachment.setAcl(attachmentACL);
        markKeptInsideSpace(session, Collections.singletonList(attachment));
        return attachment;
      } else {
        throw new IllegalStateException("Document template not available with " + templateName + " as a name");
      }
    } catch (Exception e) {
      LOG.error("Error while trying to create a new document", e);
      throw e;
    } finally {
      if (session != null) {
        session.logout();
      }
    }
  }

  private List<NewDocumentTemplate> getDocumentTemplateList(org.exoplatform.services.security.Identity identity) {
    List<NewDocumentTemplate> options = new ArrayList<>();
    List<NewDocumentTemplateProvider> templateProviders = documentService.getNewDocumentTemplateProviders();
    templateProviders.forEach(provider -> {
      if (provider.getEditor().isAvailableForUser(identity)) {
        options.addAll(provider.getTemplates());
      }
    });
    return options;
  }

  public void addACLPlugin(AttachmentACLPlugin aclPlugin) {
    this.aclPlugins.put(aclPlugin.getEntityType(), aclPlugin);
  }

  public boolean canView(long userIdentityId, String entityType, long entityId, String attachmentId) {
    EntityAcl entityAcl = resolveEntityAcl(entityType);
    boolean jcrViewPermission = true;
    if (!StringUtils.isBlank(attachmentId)) {
      jcrViewPermission = checkAttachmentJCRPermission(attachmentId, PermissionType.READ);
    }
    if (entityAcl == null) {
      return jcrViewPermission;
    }
    return jcrViewPermission && entityAcl.canView(userIdentityId, entityId);
  }

  public boolean canDetach(long userIdentityId, String entityType, long entityId, String attachmentId) {
    EntityAcl entityAcl = resolveEntityAcl(entityType);
    // Detaching removes the link, never the document: when the entity type's rule
    // does not ask for the right to remove the document, the right to read it is
    // still required, as it is to view the attachment. For a link, that right to
    // read is also asked on the document the link points to
    boolean readsDocument = entityAcl != null && !entityAcl.requiresJcrToDetach();
    boolean jcrDetachPermission = true;
    if (!StringUtils.isBlank(attachmentId)) {
      jcrDetachPermission = checkAttachmentJCRPermission(attachmentId,
                                                         readsDocument ? PermissionType.READ : PermissionType.REMOVE,
                                                         readsDocument);
    }

    if (entityAcl == null) {
      return jcrDetachPermission;
    }

    return jcrDetachPermission && entityAcl.canDetach(userIdentityId, entityId);
  }

  public boolean canEdit(long userIdentityId, String entityType, long entityId, String attachmentId) {
    EntityAcl entityAcl = resolveEntityAcl(entityType);
    boolean jcrEditPermission = true;
    if (!StringUtils.isBlank(attachmentId)) {
      jcrEditPermission = checkAttachmentJCRPermission(attachmentId, PermissionType.SET_PROPERTY);
    }
    if (entityAcl == null) {
      return jcrEditPermission;
    }
    return jcrEditPermission && entityAcl.canEdit(userIdentityId, entityId);
  }

  private boolean checkAttachmentJCRPermission(String attachmentId, String permissionType) {
    return checkAttachmentJCRPermission(attachmentId, permissionType, false);
  }

  /**
   * @param attachmentId identifier of the node an entity is linked to
   * @param permissionType the right the current user must hold on that node
   * @param withLinkTarget true to also require the current user to read what the
   *          node points to when it is a link
   * @return true when the current user holds the right
   */
  private boolean checkAttachmentJCRPermission(String attachmentId, String permissionType, boolean withLinkTarget) {
    Session session;
    boolean attachmentPermission = true;
    Node attachmentNode;
    try {
      session = Utils.getSession(sessionProviderService, repositoryService);
      attachmentNode = ((ExtendedSession)session).getNodeByIdentifier(attachmentId);
      session.checkPermission(attachmentNode.getPath(), permissionType);
      if (withLinkTarget) {
        attachmentPermission = isLinkTargetReadable(attachmentNode);
      }
    } catch (AccessControlException | AccessDeniedException e) {
      attachmentPermission = false;
    } catch (RepositoryException e) {
      throw new IllegalStateException("Can't get attachment node with id" + attachmentId, e);
    }
    return attachmentPermission;
  }

  /**
   * @param attachmentNode a node the current user can read
   * @return false when the node is a link whose target the current user's
   *         session refuses to read, true for any other node and for a link whose
   *         target no longer exists, which has no document left to read
   */
  private boolean isLinkTargetReadable(Node attachmentNode) throws RepositoryException {
    if (!linkManager.isLink(attachmentNode)) {
      return true;
    }
    try {
      linkManager.getTarget(attachmentNode);
      return true;
    } catch (AccessDeniedException e) {
      return false;
    } catch (ItemNotFoundException e) {
      return true;
    }
  }

  @Override
  public List<AttachmentLink> getAttachmentLinksByEntityType(String entityType, long afterLinkId, int limit) {
    if (StringUtils.isBlank(entityType)) {
      throw new IllegalArgumentException("Entity type is mandatory");
    }
    if (limit <= 0) {
      throw new IllegalArgumentException("Limit must be positive");
    }
    return attachmentStorage.getAttachmentLinksByEntityType(entityType, afterLinkId, limit);
  }

  @Override
  public void deleteAttachmentLink(long linkId) {
    attachmentStorage.deleteAttachmentLink(linkId);
  }

  public void addAttachmentEntityTypePlugin(AttachmentEntityTypePlugin attachmentEntityTypePlugin) {
    this.attachmentPlugins.put(attachmentEntityTypePlugin.getEntityType(), attachmentEntityTypePlugin);
  }

  /**
   * {@inheritDoc} The files are read through the current thread's user
   * session and the trash is tested for the current conversation's identity,
   * as the archive itself reads them when its download is fetched
   * (ActivityFilesDownloadResource, through NodeLocation): the decision is
   * made on what the archive will read, for the user it will read it as. The
   * archive decides each file again when its download is fetched, since a
   * space may keep its documents inside by then.
   */
  @Override
  public NodeLocation[] getDownloadLocations(List<ActivityFileAttachment> files) throws DocumentKeptInsideRefusedException,
                                                                                    ObjectNotFoundException {
    DocumentSpaceGuard guard = getDocumentSpaceGuard();
    Map<Long, Boolean> decided = new HashMap<>();
    List<NodeLocation> locations = new ArrayList<>();
    for (ActivityFileAttachment file : files) {
      Node node = readDownloadedFile(file);
      if (node == null || isHiddenInTrash(node)) {
        continue;
      }
      try {
        Space space = guard.getKeptInsideSpace(node, decided);
        if (space != null) {
          throw guard.newDownloadRefusal(space, node, DocumentSpaceGuard.DOWNLOAD_ACTION);
        }
        locations.add(new NodeLocation(file.getRepository(), node.getSession().getWorkspace().getName(), node.getPath(), null, false));
      } catch (RepositoryException e) {
        throw new IllegalStateException("Whether a downloaded file's space keeps its documents inside could not be read", e);
      }
    }
    if (locations.isEmpty()) {
      throw new ObjectNotFoundException("None of the downloaded files was found");
    }
    return locations.toArray(new NodeLocation[0]);
  }

  /**
   * Reads a downloaded file as the archive of an activity's files reads it
   * (ActivityFilesDownloadResource): through the current user's session, by
   * its id first, then by its path. A file in the trash keeps its id, so
   * {@link #getDownloadLocations} leaves out a node hidden in the trash from the
   * current user, as the content download answers it not found.
   *
   * @return the node, or null when the user reads it neither way
   */
  protected Node readDownloadedFile(ActivityFileAttachment file) {
    return NodeLocation.getNodeByLocation(new NodeLocation(file.getRepository(),
                                                           file.getWorkspace(),
                                                           file.getDocPath(),
                                                           file.getId(),
                                                           false));
  }

  /**
   * Marks each attachment the user may access with whether the space of its
   * document keeps its documents inside (note 55892): its download controls
   * are then shown disabled. The document is read through the user's session
   * and flagged as {@link DocumentSpaceGuard#isShownKeptInside} flags it, from
   * the space's cached display settings, a shortcut as its target, each space
   * once; a document whose space cannot be read is marked, as the documents app
   * marks it. The stub of a document the user cannot read stays unmarked.
   */
  private void markKeptInsideSpace(List<Attachment> attachments) {
    Session session = null;
    try {
      session = Utils.getSession(sessionProviderService, repositoryService);
      markKeptInsideSpace(session, attachments);
    } catch (RepositoryException e) {
      throw new IllegalStateException("Can't read the attachments' documents", e);
    } finally {
      if (session != null) {
        session.logout();
      }
    }
  }

  private void markKeptInsideSpace(Session session, List<Attachment> attachments) {
    DocumentSpaceGuard guard = getDocumentSpaceGuard();
    Map<Long, Boolean> decided = new HashMap<>();
    for (Attachment attachment : attachments) {
      if (attachment == null || attachment.getAcl() == null || !attachment.getAcl().isCanAccess()) {
        continue;
      }
      boolean keptInside;
      try {
        Node node = ((ExtendedSession) session).getNodeByIdentifier(attachment.getId());
        keptInside = guard.isShownKeptInside(node, decided);
      } catch (RepositoryException | RuntimeException e) {
        LOG.debug("Whether the space of attachment {} keeps its documents inside could not be read: marked so",
                  attachment.getId(),
                  e);
        keptInside = true;
      }
      attachment.getAcl().setKeptInsideSpace(keptInside);
    }
  }

  /**
   * @return the guard deciding the space rules of a document
   */
  protected DocumentSpaceGuard getDocumentSpaceGuard() {
    return DocumentSpaceGuard.getInstance();
  }

  /**
   * @return the reader rule a link of an entity type that counts no platform
   *         administrators' entry is checked with
   */
  protected DocumentArrival getDocumentArrival() {
    return DocumentArrival.getInstance();
  }

  public AttachmentEntityTypePlugin getAttachmentEntityTypePlugin (String entityType) {
    AttachmentEntityTypePlugin plugin = attachmentPlugins.get(entityType);
    if (plugin == null) {
      plugin = attachmentPlugins.entrySet()
                                .stream()
                                .filter(entry -> StringUtils.equalsIgnoreCase(entry.getKey(), entityType))
                                .map(Map.Entry::getValue)
                                .findFirst()
                                .orElse(null);
    }
    return plugin == null ? new AttachmentEntityTypePlugin() : plugin;
  }

  @Override
  public long markAttachmentAsViewed(String nodeId, String viewer) {
    long views = 0L;
    try {
      Session session = Utils.getSystemSession(sessionProviderService, repositoryService);
      views = Utils.markDocumentAsViewed(session, nodeId, viewer);
    } catch (Exception e) {
      LOG.error("Error while marking document as viewed {}", nodeId, e);
    }
    return views;
  }
}
