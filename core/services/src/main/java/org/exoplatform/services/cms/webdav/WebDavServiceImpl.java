/*
 * Copyright (C) 2003-2009 eXo Platform SAS.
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
package org.exoplatform.services.cms.webdav;

import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;

import javax.jcr.AccessDeniedException;
import javax.jcr.Item;
import javax.jcr.ItemNotFoundException;
import javax.jcr.NoSuchWorkspaceException;
import javax.jcr.Node;
import javax.xml.namespace.QName;
import javax.jcr.NodeIterator;
import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.ws.rs.DELETE;
import javax.ws.rs.GET;
import javax.ws.rs.HEAD;
import javax.ws.rs.HeaderParam;
import javax.ws.rs.PUT;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.QueryParam;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.HttpHeaders;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.MultivaluedMap;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriInfo;

import org.apache.commons.fileupload2.core.FileUploadException;
import org.apache.commons.lang3.StringUtils;

import org.exoplatform.common.http.HTTPStatus;
import org.exoplatform.common.util.HierarchicalProperty;
import org.exoplatform.commons.api.settings.ExoFeatureService;
import org.exoplatform.commons.utils.MimeTypeResolver;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.ecm.utils.text.Text;
import org.exoplatform.services.cms.CmsService;
import org.exoplatform.services.cms.documents.AutoVersionService;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.impl.Utils;
import org.exoplatform.services.cms.jcrext.activity.ActivityCommonService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.cms.link.LinkUtils;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.AccessControlEntry;
import org.exoplatform.services.jcr.access.AccessManager;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.datamodel.QPath;
import org.exoplatform.services.jcr.ext.app.ThreadLocalSessionProviderService;
import org.exoplatform.services.jcr.impl.core.SessionImpl;
import org.exoplatform.services.jcr.webdav.util.InitParamsDefaults;
import org.exoplatform.services.jcr.webdav.util.TextUtil;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.rest.ExtHttpHeaders;
import org.exoplatform.services.rest.ext.webdav.method.ACL;
import org.exoplatform.services.rest.ext.webdav.method.CHECKIN;
import org.exoplatform.services.rest.ext.webdav.method.CHECKOUT;
import org.exoplatform.services.rest.ext.webdav.method.COPY;
import org.exoplatform.services.rest.ext.webdav.method.LOCK;
import org.exoplatform.services.rest.ext.webdav.method.MKCOL;
import org.exoplatform.services.rest.ext.webdav.method.MOVE;
import org.exoplatform.services.rest.ext.webdav.method.OPTIONS;
import org.exoplatform.services.rest.ext.webdav.method.ORDERPATCH;
import org.exoplatform.services.rest.ext.webdav.method.PROPFIND;
import org.exoplatform.services.rest.ext.webdav.method.PROPPATCH;
import org.exoplatform.services.rest.ext.webdav.method.REPORT;
import org.exoplatform.services.rest.ext.webdav.method.SEARCH;
import org.exoplatform.services.rest.ext.webdav.method.UNCHECKOUT;
import org.exoplatform.services.rest.ext.webdav.method.UNLOCK;
import org.exoplatform.services.rest.ext.webdav.method.VERSIONCONTROL;
import org.exoplatform.services.rest.impl.MultivaluedMapImpl;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.ecm.utils.permission.PermissionUtil;
import org.exoplatform.services.cms.documents.security.ArrivalFailureRecord;
import org.exoplatform.services.cms.documents.security.ArrivalFailureRecorder;
import org.exoplatform.services.cms.documents.security.ArrivalOrigin;
import org.exoplatform.services.cms.documents.security.ArrivalOutcome;
import org.exoplatform.services.cms.documents.security.DocumentArrival;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.jcr.webdav.Depth;
import org.exoplatform.services.jcr.webdav.PreconditionException;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.upload.UploadFileValidator;

/**
 * This class is used to override the default WebDavServiceImpl in order to support symlinks
 *
 * Created by The eXo Platform SAS
 * Author : eXoPlatform
 *          nicolas.filotto@exoplatform.com
 * 9 avr. 2009
 */
@Path("/jcr/")
public class WebDavServiceImpl extends org.exoplatform.services.jcr.webdav.WebDavServiceImpl {

  private static final String       LEGACY_WEBDAV_CHANNEL           = "legacyWebDAV";

  private static final String       GET_ACTION                      = "get";

  private static final String       HEAD_ACTION                     = "head";

  /**
   * The Cache-Control of every answer GET and HEAD give on a node of a space
   * that keeps its documents inside, replacing the one exo-jcr sets: no cache,
   * shared or not, keeps it (TR-S10)
   */
  private static final String       CACHE_CONTROL_NO_STORE          = "private, no-store";

  /** How exo-jcr's GET reads a version named in the path itself */
  private static final String       VERSION_IN_PATH                 = "?version=";

  private static final String       EXO_PERMISSIONS_LOCAL_NAME      = "permissions";

  private static final String       EXO_PREFIX                      = "exo";

  private static final String       EXO_NAMESPACE_HOST              = "exoplatform.com";

  private static final String       EXO_SYMLINK                     = "exo:symlink";

  private static final Set<String>  SHORTCUT_TARGET_LOCAL_NAMES     = Set.of("uuid", "workspace", "primaryType");

  private static final String       SHORTCUT_TARGET_READ_ONLY       = "A shortcut's target cannot be changed";

  private static final String       INFINITY_DEPTH                  = "infinity";

  private static final String       ADDITION_REFUSED                = "Adding documents to the destination folder is not allowed";

  private static final String       ARRIVAL_FAILED                  =
                                                   "The document could not be given the access of the space it was added to";

  private static final String       DESTINATION_FOLDER_NOT_FOUND    = "The destination folder does not exist";

  private static final String       BAD_REQUEST                     = "Bad Request";

  private static final String       DESTINATION_NOT_REPLACED        = "A copy of depth 0 cannot replace an existing destination";

  private static final String       DESTINATION_UNREADABLE          =
                                                           "The destination could not be read before adding to it";

  /**
   * Logger.
   */
  private static final Log          LOG                             =
                                        ExoLogger.getLogger(WebDavServiceImpl.class.getName());

  private final String              POST_UPLOAD_CONTENT_EVENT       = "WebDavService.event.postUpload";

  private final String              PERSONAL_DRIVE_PREFIX           = "/Users/${userId}/Private";

  private final String              GROUP_DRIVE_PREFIX              = "/Groups${groupId}/Documents";

  private static final String       ANONYMOUS_LEGACY_WEBDAV_FEATURE = "anonymousLegacyWebdav";

  private static final String       ALL_FOLDERS_ACCESS_LEGACY_WEBDAV_FEATURE = "allFoldersAccessLegacyWebdav";

  private static final String       USERS_FOLDER_PATH                = "/Users";

  private static final String       GROUPS_FOLDER_PATH               = "/Groups";

  private final String              PERSONAL_GROUP_DRIVE_WORKSPACE  = "collaboration";

  private final NodeFinder          nodeFinder;

  private final RepositoryService   repositoryService;

  private ListenerService           listenerService;

  private final MimeTypeResolver    mimeTypeResolver;

  private final ExoFeatureService   exoFeatureService;

  private final PortalContainer     portalContainer;

  private List<UploadFileValidator> uploadFileValidators;

   public WebDavServiceImpl(InitParams params,
                            RepositoryService repositoryService,
                            ExoFeatureService exoFeatureService,
                            ThreadLocalSessionProviderService sessionProviderService,
                            PortalContainer portalContainer,
                            NodeFinder nodeFinder, AutoVersionService autoVersionService, ManageDriveService manageDriveService) throws Exception
   {
      super(params, repositoryService, sessionProviderService);
      this.portalContainer = portalContainer;
      this.repositoryService = repositoryService;
      this.nodeFinder = nodeFinder;
      this.exoFeatureService = exoFeatureService;
      this.listenerService = WCMCoreUtils.getService(ListenerService.class);
      this.mimeTypeResolver = new MimeTypeResolver();
      this.mimeTypeResolver.setDefaultMimeType(InitParamsDefaults.FILE_MIME_TYPE);

      List<String> lstDriveAutoVersion = autoVersionService.getDriveAutoVersion();
      MultivaluedMap<String, String> allowedAutoVersionPath = new MultivaluedMapImpl();
      if (!lstDriveAutoVersion.isEmpty())
      {
         for (String driverName : lstDriveAutoVersion)
         {
            DriveData driveData = manageDriveService.getDriveByName(StringUtils.trim(driverName));
            if (driveData != null)
            {
               String driveHome = driveData.getHomePath();
               String workspace = driveData.getWorkspace();

               if (driveHome.startsWith(PERSONAL_DRIVE_PREFIX) && PERSONAL_GROUP_DRIVE_WORKSPACE.equals(workspace))
               {
                  allowedAutoVersionPath.add(driveData.getWorkspace(), "/Users");
               }
               else if (driveHome.startsWith(GROUP_DRIVE_PREFIX) && PERSONAL_GROUP_DRIVE_WORKSPACE.equals(workspace))
               {
                  allowedAutoVersionPath.add(driveData.getWorkspace(), "/Groups");
               }
               else
               {
                  allowedAutoVersionPath.add(driveData.getWorkspace(), driveHome);
               }
            }
         }
      }
      webDavServiceInitParams.setAllowedAutoVersionPath(allowedAutoVersionPath);
      webDavServiceInitParams.setEnableAutoVersion(true);
   }

  /**
   * @param destPath the workspace and the path a Destination names after the
   *          request's own path and the repository, as
   *          {@link #getRelativeDestination} reads it
   * @return where the COPY writes: the folder of that path resolved, its links
   *         followed, and the path's name, after the repository's name, which
   *         every reader of a Destination cuts it at, its first occurrence:
   *         without it, a folder of that name on the path would cut it there;
   *         null when the repository answers the folder with a
   *         RepositoryException (missing, not readable). A folder name the
   *         repository cannot parse throws its runtime exception, which the
   *         COPY does not catch
   */
  private String getRealDestinationHeader(String repoName, String destPath) {
    try {
      Item item = nodeFinder.getItem(workspaceName(destPath),
                                     LinkUtils.getParentPath(path(destPath)),
                                     true);
      return repoName + "/" + item.getSession().getWorkspace().getName()
          + LinkUtils.createPath(item.getPath(), LinkUtils.getItemName(path(destPath)));
    } catch (RepositoryException e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + destPath, e);
      }
      return null;
    }
  }

  @CHECKIN
  @Path("/{repoName}/{repoPath:.*}/")
  public Response checkin(@PathParam("repoName") String repoName,
                          @PathParam("repoPath") String repoPath,
                          @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                          @HeaderParam(ExtHttpHeaders.IF) String ifHeader) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "checkin");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }


    try {
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      repoPath = convertRepoPath(repoPath, true);
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    return super.checkin(repoName, repoPath, lockTokenHeader, ifHeader);
  }

  @CHECKOUT
  @Path("/{repoName}/{repoPath:.*}/")
  public Response checkout(@PathParam("repoName") String repoName,
                           @PathParam("repoPath") String repoPath,
                           @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                           @HeaderParam(ExtHttpHeaders.IF) String ifHeader) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "checkout");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }

    try {
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      repoPath = convertRepoPath(repoPath, true);
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    return super.checkout(repoName, repoPath, lockTokenHeader, ifHeader);
  }

  @COPY
  @Path("/{repoName}/{repoPath:.*}/")
  public Response copy(@PathParam("repoName") String repoName,
                       @PathParam("repoPath") String repoPath,
                       @HeaderParam(ExtHttpHeaders.DESTINATION) String destinationHeader,
                       @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                       @HeaderParam(ExtHttpHeaders.IF) String ifHeader,
                       @HeaderParam(ExtHttpHeaders.DEPTH) String depthHeader,
                       @HeaderParam(ExtHttpHeaders.OVERWRITE) String overwriteHeader,
                       @Context UriInfo uriInfo,
                       HierarchicalProperty body) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }

    String relativeDestination = destinationHeader == null ? null
                                                           : readRelativeDestination(uriInfo.getPath(), repoName, destinationHeader);
    String destinationRepoPath = relativeDestination == null ? getDestinationRepoPath(repoName, destinationHeader)
                                                             : normalizePath(relativeDestination);
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath,
                                                               getCopyLandingRepoPath(repoPath, destinationRepoPath, depthHeader),
                                                               "copy");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }
    String realDestinationHeader = relativeDestination == null ? null
                                                               : getRealDestinationHeader(repoName, relativeDestination);
    if (realDestinationHeader != null) {
      destinationHeader = realDestinationHeader;
    }
    Response restrictedDestinationAccessResponse = denyRestrictedDestinationAccessIfNeeded(repoName, destinationHeader);
    if (restrictedDestinationAccessResponse != null) {
      return restrictedDestinationAccessResponse;
    }


    try {
      repoPath = convertRepoPath(repoPath, false);
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    if (refusesDepth(destinationHeader, depthHeader, uriInfo, false)) {
      return Response.status(HTTPStatus.BAD_REQUEST).entity(BAD_REQUEST).build();
    }
    WebDavDestination destination = getDestination(repoName, repoPath, destinationHeader, depthHeader, uriInfo);
    Response additionRefusal = denyAdditionIfNeeded(repoName,
                                                    destination,
                                                    lockTokenHeader,
                                                    ifHeader,
                                                    false,
                                                    !"F".equalsIgnoreCase(overwriteHeader));
    if (additionRefusal != null) {
      return additionRefusal;
    }
    Set<String> siblingsBefore = getSiblingsBeforeArrival(path(repoPath), destination);
    if (siblingsBefore == null) {
      return Response.serverError().entity(DESTINATION_UNREADABLE).build();
    }
    Response response = copyThroughJcr(repoName,
                                       repoPath,
                                       destinationHeader,
                                       lockTokenHeader,
                                       ifHeader,
                                       depthHeader,
                                       overwriteHeader,
                                       uriInfo,
                                       body);
    return arriveIfNeeded(response, workspaceName(repoPath), path(repoPath), destination, siblingsBefore, true);
  }

  /**
   * Copies through jcr's WebDAV
   */
  protected Response copyThroughJcr(String repoName,
                                    String repoPath,
                                    String destinationHeader,
                                    String lockTokenHeader,
                                    String ifHeader,
                                    String depthHeader,
                                    String overwriteHeader,
                                    UriInfo uriInfo,
                                    HierarchicalProperty body) {
    return super.copy(repoName, repoPath, destinationHeader, lockTokenHeader, ifHeader, depthHeader, overwriteHeader, uriInfo, body);
  }

  /**
   * Under "Keep documents inside the space", GET and HEAD refuse the download
   * of a path of a space that keeps its documents inside, decided as
   * {@link #denyKeptInsideAccessIfNeeded} decides every other method, with
   * the code documents.space.keptInside.download; they still serve a file of
   * it for reading ({@link #isServedForReading}), every answer then carrying
   * Cache-Control: no-store, exo-jcr's 304 and 206 included.
   */
  @GET
  @Path("/{repoName}/{repoPath:.*}/")
  public Response get(@PathParam("repoName") String repoName,
                      @PathParam("repoPath") String repoPath,
                      @HeaderParam(ExtHttpHeaders.RANGE) String rangeHeader,
                      @HeaderParam(ExtHttpHeaders.IF_MODIFIED_SINCE) String ifModifiedSince,
                      @HeaderParam(ExtHttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
                      @QueryParam("version") String version,
                      @Context UriInfo uriInfo) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    DocumentKeptInsideRefusedException downloadRefusal;
    try {
      downloadRefusal = getKeptInsideRefusal(repoPath, null, DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD, GET_ACTION);
    } catch (Exception e) {
      LOG.warn("WebDAV {} refused on {}: whether its space keeps its documents inside could not be read", GET_ACTION, repoPath, e);
      return Response.status(HTTPStatus.FORBIDDEN).build();
    }

    try {
      repoPath = convertRepoPath(repoPath, true);
    } catch (PathNotFoundException exc) {
      return downloadRefusal == null ? Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build()
                                     : refuse(downloadRefusal);
    } catch (NoSuchWorkspaceException exc) {
      return downloadRefusal == null ? Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build()
                                     : refuse(downloadRefusal);
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return downloadRefusal == null ? Response.serverError().build() : refuse(downloadRefusal);
    }
    if (downloadRefusal != null && !isServedForReading(repoPath, version)) {
      return refuse(downloadRefusal);
    }
    Response response = super.get(repoName, repoPath, rangeHeader, ifModifiedSince, ifNoneMatch, version, uriInfo);
    if (downloadRefusal != null) {
      response = withNoStore(response);
    }
    if(HTTPStatus.OK == response.getStatus()) {
      return Response.fromResponse(response)
              .header("Access-Control-Allow-Origin", uriInfo.getRequestUri().getHost())
              .header("Access-Control-Allow-Credentials", true)
              .header("Access-Control-Allow-Methods", "ACL, CANCELUPLOAD, CHECKIN, CHECKOUT, COPY, DELETE, GET, HEAD, LOCK, MKCALENDAR, MKCOL, " +
                      "MOVE, OPTIONS, POST, PROPFIND, PROPPATCH, PUT, REPORT, SEARCH, UNCHECKOUT, UNLOCK, UPDATE, VERSION-CONTROL")
              .header("Access-Control-Allow-Headers", "Overwrite, Destination, Content-Type, Depth, User-Agent, Translate, Range, Content-Range," +
                      " Timeout, X-File-Size, X-Requested-With, If-Modified-Since, X-File-Name, Cache-Control, Location, Lock-Token, If")
              .header("Access-Control-Expose-Header", "DAV, content-length, Allow")
              .header("Access-Control-Max-Age", 3600)
              .build();
    }
    return response;
  }

  @HEAD
  @Path("/{repoName}/{repoPath:.*}/")
  public Response head(@PathParam("repoName") String repoName,
                       @PathParam("repoPath") String repoPath,
                       @Context UriInfo uriInfo) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    DocumentKeptInsideRefusedException downloadRefusal;
    try {
      downloadRefusal = getKeptInsideRefusal(repoPath, null, DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD, HEAD_ACTION);
    } catch (Exception e) {
      LOG.warn("WebDAV {} refused on {}: whether its space keeps its documents inside could not be read", HEAD_ACTION, repoPath, e);
      return Response.status(HTTPStatus.FORBIDDEN).build();
    }

    try {
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      repoPath = convertRepoPath(repoPath, true);
    } catch (PathNotFoundException exc) {
      return downloadRefusal == null ? Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build()
                                     : refuse(downloadRefusal);
    } catch (NoSuchWorkspaceException exc) {
      return downloadRefusal == null ? Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build()
                                     : refuse(downloadRefusal);
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return downloadRefusal == null ? Response.serverError().build() : refuse(downloadRefusal);
    }
    if (downloadRefusal == null) {
      return super.head(repoName, repoPath, uriInfo);
    }
    if (!isServedForReading(repoPath, null)) {
      return refuse(downloadRefusal);
    }
    return withNoStore(super.head(repoName, repoPath, uriInfo));
  }

  @LOCK
  @Path("/{repoName}/{repoPath:.*}/")
  public Response lock(@PathParam("repoName") String repoName,
                       @PathParam("repoPath") String repoPath,
                       @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                       @HeaderParam(ExtHttpHeaders.IF) String ifHeader,
                       @HeaderParam(ExtHttpHeaders.DEPTH) String depthHeader,
                       HierarchicalProperty body) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "lock");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }


    try {
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      repoPath = convertRepoPath(repoPath, true);
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    return super.lock(repoName, repoPath, lockTokenHeader, ifHeader, depthHeader, body);
  }

  @UNLOCK
  @Path("/{repoName}/{repoPath:.*}/")
  public Response unlock(@PathParam("repoName") String repoName,
                         @PathParam("repoPath") String repoPath,
                         @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                         @HeaderParam(ExtHttpHeaders.IF) String ifHeader) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "unlock");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }


    try {
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      repoPath = convertRepoPath(repoPath, true);
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    return super.unlock(repoName, repoPath, lockTokenHeader, ifHeader);
  }

  @OPTIONS
  @Path("/{repoName}/{path:.*}/")
  public Response options(@PathParam("path") String path) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(path);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(path, null, "options");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }

    return super.options(path);
  }

  @ORDERPATCH
  @Path("/{repoName}/{repoPath:.*}/")
  public Response order(@PathParam("repoName") String repoName,
                        @PathParam("repoPath") String repoPath,
                        @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                        @HeaderParam(ExtHttpHeaders.IF) String ifHeader,
                        @Context UriInfo uriInfo,
                        HierarchicalProperty body) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "orderpatch");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }


    try {
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      repoPath = convertRepoPath(repoPath, true);
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    return super.order(repoName, repoPath, lockTokenHeader, ifHeader, uriInfo, body);
  }

  @PROPFIND
  @Path("/{repoName}/{repoPath:.*}/")
  public Response propfind(@PathParam("repoName") String repoName,
                           @PathParam("repoPath") String repoPath,
                           @HeaderParam(ExtHttpHeaders.DEPTH) String depthHeader,
                           @Context UriInfo uriInfo,
                           HierarchicalProperty body) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    int fileNameIndex = repoPath.lastIndexOf("/") + 1;
    String cleanPath = repoPath.substring(0, fileNameIndex) + Utils.cleanName(repoPath.substring(fileNameIndex));
    // the path the request resolves is decided, its name cleaned
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(cleanPath, null, "propfind");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }


    try {
      repoPath = convertRepoPath(cleanPath, true);
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    return super.propfind(repoName, repoPath, depthHeader, uriInfo, body);
  }

  @PROPPATCH
  @Path("/{repoName}/{repoPath:.*}/")
  public Response proppatch(@PathParam("repoName") String repoName,
                            @PathParam("repoPath") String repoPath,
                            @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                            @HeaderParam(ExtHttpHeaders.IF) String ifHeader,
                            @Context UriInfo uriInfo,
                            HierarchicalProperty body) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "proppatch");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }


    try {
      repoPath = convertRepoPath(repoPath, true);
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    if (changesAccessList(body)) {
      // The access list is changed through the permission API, never as a property
      return Response.status(HTTPStatus.FORBIDDEN).build();
    }
    if (changesShortcutTarget(repoPath, body)) {
      return Response.status(HTTPStatus.CONFLICT).entity(SHORTCUT_TARGET_READ_ONLY).build();
    }
    return proppatchProperties(repoName, repoPath, lockTokenHeader, ifHeader, uriInfo, body);
  }

  /**
   * Applies a property update that changes no access list
   */
  protected Response proppatchProperties(String repoName,
                                         String repoPath,
                                         String lockTokenHeader,
                                         String ifHeader,
                                         UriInfo uriInfo,
                                         HierarchicalProperty body) {
    return super.proppatch(repoName, repoPath, lockTokenHeader, ifHeader, uriInfo, body);
  }

  @PUT
  @Path("/{repoName}/{repoPath:.*}/")
  public Response put(@PathParam("repoName") String repoName,
                      @PathParam("repoPath") String repoPath,
                      @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                      @HeaderParam(ExtHttpHeaders.IF) String ifHeader,
                      @HeaderParam(ExtHttpHeaders.FILE_NODETYPE) String fileNodeTypeHeader,
                      @HeaderParam(ExtHttpHeaders.CONTENT_NODETYPE) String nodeTypeHeader,
                      @HeaderParam(ExtHttpHeaders.CONTENT_MIXINTYPES) String mixinTypes,
                      @HeaderParam(ExtHttpHeaders.CONTENTTYPE) MediaType mediaType,
                      @HeaderParam(ExtHttpHeaders.USER_AGENT) String userAgent,
                      InputStream inputStream,
                      @Context UriInfo uriInfo) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "put");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }

    Session session = null;
    Item item = null;
    boolean isCreating = false;
    ActivityCommonService activityService = null;
    try {
      String fileName = LinkUtils.getItemName(path(repoPath));
      validateUploadedFile(inputStream, fileName, mediaType.toString());
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      try {
        item = nodeFinder.getItem(workspaceName(repoPath),
                                  LinkUtils.getParentPath(path(normalizePath(repoPath))),
                                  true);
        repoPath = item.getSession().getWorkspace().getName()
            + LinkUtils.createPath(item.getPath(), Text.escapeIllegalJcrChars(Utils.cleanName(fileName)));
        session = item.getSession();
      } catch (PathNotFoundException e) {
        item = nodeFinder.getItem(workspaceName(repoPath),
                                  LinkUtils.getParentPath(path(Text.escapeIllegalJcrChars(repoPath))),
                                  true);
        repoPath = item.getSession().getWorkspace().getName()
            + LinkUtils.createPath(item.getPath(), Text.escapeIllegalJcrChars(Utils.cleanName(fileName)));
        session = item.getSession();
      }
      activityService = WCMCoreUtils.getService(ActivityCommonService.class);
      if (!session.itemExists(path(repoPath))) {
        isCreating = true;
      }
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }

    Response res = super.put(repoName,
                             repoPath,
                             lockTokenHeader,
                             ifHeader,
                             null,
                             nodeTypeHeader,
                             mixinTypes,
                             mediaType,
                             userAgent,
                             inputStream,
                             uriInfo);
    try {

      boolean pushAs = markTempFilesToHidden(repoPath);
      Node currentNode = (Node) session.getItem(path(repoPath));
      if (isCreating) {
        if (userAgent!= null && userAgent.contains("Microsoft")) {
          activityService.setCreating(currentNode, true);
        }
      }else {
        activityService.setCreating(currentNode, false);
      }

      try {
        if(isCreating && pushAs)
          listenerService.broadcast(ActivityCommonService.FILE_CREATED_ACTIVITY, null, currentNode);
        
        if (currentNode.isCheckedOut() && !activityService.isCreating(currentNode) && pushAs)
          listenerService.broadcast(this.POST_UPLOAD_CONTENT_EVENT, this, currentNode);

        } catch (Exception e) {
          if (LOG.isWarnEnabled()) {
            LOG.warn("Cannot broadcast file create activity for the item at " + currentNode.getPath(), e);
          }
        }

    } catch (PathNotFoundException npfe) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(npfe.getMessage()).build();
    } catch (RepositoryException re) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(re.getMessage()).build();
    } catch (Exception e) {
      return Response.serverError().build();
    }

    return res;
  }

  @REPORT
  @Path("/{repoName}/{repoPath:.*}/")
  public Response report(@PathParam("repoName") String repoName,
                         @PathParam("repoPath") String repoPath,
                         @HeaderParam(ExtHttpHeaders.DEPTH) String depthHeader,
                         @Context UriInfo uriInfo,
                         HierarchicalProperty body) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "report");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }


    try {
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      repoPath = convertRepoPath(repoPath, true);
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    return super.report(repoName, repoPath, depthHeader, uriInfo, body);
  }

  @SEARCH
  @Path("/{repoName}/{repoPath:.*}/")
  public Response search(@PathParam("repoName") String repoName,
                         @PathParam("repoPath") String repoPath,
                         @Context UriInfo uriInfo,
                         HierarchicalProperty body) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "search");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }


    try {
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      repoPath = convertRepoPath(repoPath, true);
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    return super.search(repoName, repoPath, uriInfo, body);
  }

  @UNCHECKOUT
  @Path("/{repoName}/{repoPath:.*}/")
  public Response uncheckout(@PathParam("repoName") String repoName,
                             @PathParam("repoPath") String repoPath,
                             @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                             @HeaderParam(ExtHttpHeaders.IF) String ifHeader) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "uncheckout");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }


    try {
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      repoPath = convertRepoPath(repoPath, true);
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    // The document keeps its access list
    DocumentAccess access = readAccess(workspaceName(repoPath), path(repoPath));
    Response response = super.uncheckout(repoName, repoPath, lockTokenHeader, ifHeader);
    if (access != null && response.getStatus() == HTTPStatus.OK) {
      keepAccess(access);
    }
    return response;
  }

  @VERSIONCONTROL
  @Path("/{repoName}/{repoPath:.*}/")
  public Response versionControl(@PathParam("repoName") String repoName,
                                 @PathParam("repoPath") String repoPath,
                                 @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                                 @HeaderParam(ExtHttpHeaders.IF) String ifHeader) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "version-control");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }


    try {
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      repoPath = convertRepoPath(repoPath, true);
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    return super.versionControl(repoName, repoPath, lockTokenHeader, ifHeader);
  }

  @ACL
  @Path("/{repoName}/{repoPath:.*}/")
  public Response acl(@PathParam("repoName") String repoName,
                      @PathParam("repoPath") String repoPath,
                      @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                      @HeaderParam(ExtHttpHeaders.IF) String ifHeader,
                      HierarchicalProperty body) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "acl");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }

    try {
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      repoPath = convertRepoPath(repoPath, true);
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    Response accessManagementResponse = denyAccessManagementIfNeeded(repoPath);
    if (accessManagementResponse != null) {
      return accessManagementResponse;
    }
    return changeAccessList(repoName, repoPath, lockTokenHeader, ifHeader, body);
  }

  /**
   * Applies an ACL request its document's space allows
   */
  protected Response changeAccessList(String repoName,
                                      String repoPath,
                                      String lockTokenHeader,
                                      String ifHeader,
                                      HierarchicalProperty body) {
    return super.acl(repoName, repoPath, lockTokenHeader, ifHeader, body);
  }

  @MOVE
  @Path("/{repoName}/{repoPath:.*}/")
  public Response move(@PathParam("repoName") String repoName,
                       @PathParam("repoPath") String repoPath,
                       @HeaderParam(ExtHttpHeaders.DESTINATION) String destinationHeader,
                       @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                       @HeaderParam(ExtHttpHeaders.IF) String ifHeader,
                       @HeaderParam(ExtHttpHeaders.DEPTH) String depthHeader,
                       @HeaderParam(ExtHttpHeaders.OVERWRITE) String overwriteHeader,
                       @Context UriInfo uriInfo,
                       HierarchicalProperty body) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }

    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, getDestinationRepoPath(repoName, destinationHeader), "move");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }
    Response restrictedDestinationAccessResponse = denyRestrictedDestinationAccessIfNeeded(repoName, destinationHeader);
    if (restrictedDestinationAccessResponse != null) {
      return restrictedDestinationAccessResponse;
    }

    String destHeader;
    try {
      repoPath = convertRepoPath(repoPath, true);
      destHeader = destinationHeader.substring(0, destinationHeader.lastIndexOf("/") + 1)
          + Utils.cleanName(LinkUtils.getItemName(path(URLDecoder.decode(destinationHeader, StandardCharsets.UTF_8))));
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    if (refusesDepth(destinationHeader, depthHeader, uriInfo, true)) {
      return Response.status(HTTPStatus.BAD_REQUEST).entity(BAD_REQUEST).build();
    }
    WebDavDestination destination = getDestination(repoName, repoPath, destHeader, depthHeader, uriInfo);
    Response additionRefusal = denyAdditionIfNeeded(repoName, destination, lockTokenHeader, ifHeader, true, false);
    if (additionRefusal != null) {
      return additionRefusal;
    }
    String movedId = getIdentifier(repoPath);
    boolean otherWorkspace = destination != null && !destination.workspace().equals(workspaceName(repoPath));
    Set<String> siblingsBefore = otherWorkspace ? readSiblingIds(destination) : null;
    if (otherWorkspace && siblingsBefore == null) {
      return Response.serverError().entity(DESTINATION_UNREADABLE).build();
    }
    Response response = moveThroughJcr(repoName,
                                       repoPath,
                                       destHeader,
                                       lockTokenHeader,
                                       ifHeader,
                                       depthHeader,
                                       overwriteHeader,
                                       uriInfo,
                                       body);

    if (response.getStatus() == HTTPStatus.CREATED) {
      updateProperties(movedId, workspaceName(repoPath), destination, otherWorkspace, siblingsBefore);
    }
    if (otherWorkspace && mayHaveCopied(response)) {
      // jcr copies the node to the other workspace, over an existing file too: no move listener sees it arrive
      response = arriveIfNeeded(response, workspaceName(repoPath), path(repoPath), destination, siblingsBefore, false);
    }
    markTempFilesToHidden(repoPath);
    return response;
  }

  /**
   * Moves through jcr's WebDAV
   */
  protected Response moveThroughJcr(String repoName,
                                    String repoPath,
                                    String destinationHeader,
                                    String lockTokenHeader,
                                    String ifHeader,
                                    String depthHeader,
                                    String overwriteHeader,
                                    UriInfo uriInfo,
                                    HierarchicalProperty body) {
    return super.move(repoName, repoPath, destinationHeader, lockTokenHeader, ifHeader, depthHeader, overwriteHeader, uriInfo, body);
  }

  /**
   * Updates exo:name, exo:title and jcr:mimeType of a moved node, through a
   * system session for the mover, who chose them: the move is committed, and
   * the arrival in a space's drive that follows it may already have removed
   * the mover's own entry from the node. A link's target did not move, and is
   * written as the user may write it.
   *
   * @param movedId the moved node's id, read before the move: a move within a
   *          workspace keeps it, while the destination path may name a
   *          same-name sibling
   * @param workspace the moved node's workspace
   * @param destination where the move added the node
   * @param otherWorkspace true for a move to another workspace, which jcr runs
   *          as a copy giving the node a new id
   * @param siblingsBefore for a move to another workspace, the ids of the
   *          destination's nodes of its name before the move, which a move
   *          refused when they could not be read never reaches
   */
  private void updateProperties(String movedId,
                                String workspace,
                                WebDavDestination destination,
                                boolean otherWorkspace,
                                Set<String> siblingsBefore) {
    if (!otherWorkspace && movedId == null) {
      LOG.warn("Moved node not identified before its move: its name and title are left as they are");
      return;
    }
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    try {
      Node destNode;
      if (otherWorkspace) {
        workspace = destination.workspace();
        destNode = getAddedNode(systemProvider.getSession(workspace, repositoryService.getCurrentRepository()),
                                destination,
                                siblingsBefore);
      } else {
        destNode = ((ExtendedSession) systemProvider.getSession(workspace, repositoryService.getCurrentRepository()))
                                                                                                                    .getNodeByIdentifier(movedId);
      }
      if (destNode.isNodeType(EXO_SYMLINK)) {
        destNode = (Node) nodeFinder.getItem(workspace, destNode.getPath(), true);
      }
      String nodeName = destNode.getName();
      destNode.setProperty("exo:name", Text.escapeIllegalJcrChars(Utils.cleanName(nodeName)));
      destNode.setProperty("exo:title", Utils.cleanDocumentTitle(nodeName));
      if (!Utils.isFolder(destNode)) {
        Node content = destNode.getNode("jcr:content");
        String mimeType = mimeTypeResolver.getMimeType(nodeName);
        content.setProperty("jcr:mimeType", mimeType);
        // Change publication status
        ListenerService listenerService =  WCMCoreUtils.getService(ListenerService.class);
        if (destNode.isNodeType("exo:datetime")) {
          destNode.setProperty("exo:dateModified", new GregorianCalendar());
        }
        listenerService.broadcast(CmsService.POST_EDIT_CONTENT_EVENT, destNode.getParent(), destNode);
      }
      destNode.save();     
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot change property of moved node " + movedId, e);
      }
    } finally {
      systemProvider.close();
    }
  }

  /** 
   * Build URI from string. 
   */
  private URI buildURI(String path) throws URISyntaxException {
    try {
      return new URI(path);
    }
    catch (URISyntaxException e) {
      return new URI(TextUtil.escape(path, '%', true));
    }
  }

  /**
   * {@inheritDoc}
   */
  @MKCOL
  @Path("/{repoName}/{repoPath:.*}/")
  public Response mkcol(@PathParam("repoName") String repoName,
                        @PathParam("repoPath") String repoPath,
                        @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                        @HeaderParam(ExtHttpHeaders.IF) String ifHeader,
                        @HeaderParam(ExtHttpHeaders.CONTENT_NODETYPE) String nodeTypeHeader,
                        @HeaderParam(ExtHttpHeaders.CONTENT_MIXINTYPES) String mixinTypesHeader,
                        @Context UriInfo uriInfo) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "mkcol");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }

    try {
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      Item item = nodeFinder.getItem(workspaceName(repoPath), LinkUtils.getParentPath(path(normalizePath(repoPath))), true);
      repoPath =
          item.getSession().getWorkspace().getName() + LinkUtils.createPath(item.getPath(), 
                                                                            Utils.cleanName(LinkUtils.getItemName(path(repoPath))));
    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.CONFLICT).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.CONFLICT).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }
    return super.mkcol(repoName,
                       repoPath,
                       lockTokenHeader,
                       ifHeader,
                       nodeTypeHeader,
                       mixinTypesHeader,
                       uriInfo);
  }

  @DELETE
  @Path("/{repoName}/{repoPath:.*}/")
  public Response delete(@PathParam("repoName") String repoName,
                         @PathParam("repoPath") String repoPath,
                         @HeaderParam(ExtHttpHeaders.LOCKTOKEN) String lockTokenHeader,
                         @HeaderParam(ExtHttpHeaders.IF) String ifHeader) {
    Response anonymousAccessResponse = denyAnonymousAccessIfNeeded();
    if (anonymousAccessResponse != null) {
      return anonymousAccessResponse;
    }
    Response restrictedFolderAccessResponse = denyRestrictedFolderAccessIfNeeded(repoPath);
    if (restrictedFolderAccessResponse != null) {
      return restrictedFolderAccessResponse;
    }
    Response keptInsideResponse = denyKeptInsideAccessIfNeeded(repoPath, null, "delete");
    if (keptInsideResponse != null) {
      return keptInsideResponse;
    }

    Item item = null;
    try {
      repoName = repositoryService.getCurrentRepository().getConfiguration().getName();
      repoPath = convertRepoPath(repoPath, false);

      try {
        item = nodeFinder.getItem(workspaceName(repoPath),
                                  path(normalizePath(repoPath)),
                                  false);        
      } catch (PathNotFoundException e) {
        item = nodeFinder.getItem(workspaceName(repoPath),
                                  path(Text.escapeIllegalJcrChars(repoPath)),
                                  false);        
      }     

    } catch (PathNotFoundException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (NoSuchWorkspaceException exc) {
      return Response.status(HTTPStatus.NOT_FOUND).entity(exc.getMessage()).build();
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot find the item at " + repoName + "/" + repoPath, e);
      }
      return Response.serverError().build();
    }    

    try {
      Node node = (Node)item;
      if (!isRemovalPermitted(repoPath, node)) {
        // A user without the REMOVE right on the node, or on a node below it, is refused before
        // anything is removed
        return Response.status(HTTPStatus.FORBIDDEN).entity("Forbidden").type(MediaType.TEXT_PLAIN).build();
      }
      if (WCMCoreUtils.getService(LinkManager.class).isLink(node)) {
        // A shortcut is removed alone: the activities of its document and its other shortcuts stay
        return super.delete(repoName, repoPath, lockTokenHeader, ifHeader);
      }
      //Broadcast the event when user move node to Trash
      ListenerService listenerService =  WCMCoreUtils.getService(ListenerService.class);
      ActivityCommonService activityService = WCMCoreUtils.getService(ActivityCommonService.class);
      Node parent = node.getParent();
      if (node.getPrimaryNodeType().getName().equals(NodetypeConstant.NT_FILE)) {        
        if (activityService.isBroadcastNTFileEvents(node)) {
          listenerService.broadcast(ActivityCommonService.FILE_REMOVE_ACTIVITY, parent, node);
        }
      } else if(!WCMCoreUtils.isDocumentNodeType(node)){
        Queue<Node> queue = new LinkedList<Node>();
        queue.add(node);

        //Broadcast event to remove file activities
        Node tempNode = null;
        try {
          while (!queue.isEmpty()) {
            tempNode = queue.poll();
            if (WCMCoreUtils.isDocumentNodeType(tempNode) 
                || tempNode.getPrimaryNodeType().getName().equals(NodetypeConstant.NT_FILE)) {
              listenerService.broadcast(ActivityCommonService.FILE_REMOVE_ACTIVITY, tempNode.getParent(), tempNode);
            } else {
              for (NodeIterator iter = tempNode.getNodes(); iter.hasNext(); ) {
                Node childNode = iter.nextNode();
                if(WCMCoreUtils.isDocumentNodeType(childNode) || childNode.isNodeType(NodetypeConstant.NT_UNSTRUCTURED) 
                    || childNode.isNodeType(NodetypeConstant.NT_FOLDER))
                  queue.add(childNode);
              }
            }
          }
        } catch (Exception e) {
          if (LOG.isWarnEnabled()) {
            LOG.warn(e.getMessage());
          }
        }         
      }
      //Remove the symlinks of deleted node. 
      Utils.removeSymlinks(node);
    } catch(Exception ex) {
      if (LOG.isWarnEnabled()) {
        LOG.warn(ex.getMessage());
      }
    }    
    return super.delete(repoName, repoPath, lockTokenHeader, ifHeader);
  }

  /**
   * Whether the current user holds the REMOVE right on a node, on every node
   * below it and on every shortcut of the node that is removed with it, the right
   * the repository checks on each of them when it saves the removal. The nodes
   * below are read through a system session: the user's own session lists only
   * the nodes the user may read, and the repository checks the others as well.
   * A failure to check the node or the nodes below it answers false, so that the removal is refused.
   *
   * @param repoPath the path of the node, for the log
   * @param node the node to remove, read by the user's session
   * @return true when the user may remove the node with everything below it
   */
  private boolean isRemovalPermitted(String repoPath, Node node) {
    Session systemSession = null;
    try {
      SessionImpl userSession = (SessionImpl) node.getSession();
      AccessManager accessManager = userSession.getAccessManager();
      Identity identity = userSession.getUserState().getIdentity();
      systemSession = repositoryService.getCurrentRepository().getSystemSession(userSession.getWorkspace().getName());
      Queue<Node> queue = new LinkedList<>();
      queue.add(((ExtendedSession) systemSession).getNodeByIdentifier(((ExtendedNode) node).getIdentifier()));
      while (!queue.isEmpty()) {
        Node current = queue.poll();
        if (!hasRemoveRight(accessManager, identity, current)) {
          return false;
        }
        for (NodeIterator children = current.getNodes(); children.hasNext();) {
          queue.add(children.nextNode());
        }
      }
      for (Node shortcut : WCMCoreUtils.getService(LinkManager.class).getAllLinks(node, Utils.EXO_SYMLINK)) {
        if (!hasRemoveRight(accessManager, identity, shortcut)) {
          return false;
        }
      }
      return true;
    } catch (Exception e) {
      LOG.warn("Cannot check the REMOVE right on " + repoPath + ", below it and on its shortcuts, the removal is refused", e);
      return false;
    } finally {
      if (systemSession != null) {
        systemSession.logout();
      }
    }
  }

  /**
   * Whether the user holds the REMOVE right on a node, checked at the node's own
   * path as the repository checks it: the owner of a node holds every right on it
   * in their own personal folder, and only there, which a check without the path
   * cannot tell.
   */
  private boolean hasRemoveRight(AccessManager accessManager, Identity identity, Node node) throws RepositoryException {
    ExtendedSession session = (ExtendedSession) node.getSession();
    QPath path = session.getLocationFactory().parseAbsPath(node.getPath()).getInternalPath();
    return accessManager.hasPermission(((ExtendedNode) node).getACL(), new String[] { PermissionType.REMOVE }, identity, path);
  }

  private DocumentAccess readAccess(String workspace, String jcrPath) {
    Session systemSession = null;
    try {
      systemSession = repositoryService.getCurrentRepository().getSystemSession(workspace);
      Node node = systemSession.getRootNode().getNode(TextUtil.relativizePath(jcrPath));
      if (!node.isNodeType(NodetypeConstant.MIX_VERSIONABLE)) {
        return null; // the cancel answers it
      }
      Map<String, Map<String, String[]>> descendants = new LinkedHashMap<>();
      collectDescendantPermissions(node, descendants);
      return newDocumentAccess(workspace,
                               node,
                               node.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE) ? toPermissions(node) : null,
                               descendants);
    } catch (PathNotFoundException e) {
      return null; // the cancel answers it
    } catch (RepositoryException e) {
      throw new IllegalStateException("Cannot read the access list of " + workspace + jcrPath, e);
    } finally {
      if (systemSession != null) {
        systemSession.logout();
      }
    }
  }

  /**
   * Builds the document's access with the space drive it lies in by its stored
   * path, read before the cancel, which a put-back failure names: such a
   * failure is recorded for the retry when the document lies in a space drive,
   * or when that drive cannot be read, with no drive then.
   */
  private DocumentAccess newDocumentAccess(String workspace,
                                           Node node,
                                           Map<String, String[]> ownPermissions,
                                           Map<String, Map<String, String[]>> descendants) throws RepositoryException {
    String uuid = node.getUUID();
    try {
      String drive = getDocumentSpaceGuard().getStoredDriveRoot(node);
      return new DocumentAccess(workspace, uuid, ownPermissions, descendants, drive, drive != null);
    } catch (RepositoryException | RuntimeException e) {
      LOG.debug("The drive of document {} could not be read", uuid, e);
      return new DocumentAccess(workspace, uuid, ownPermissions, descendants, null, true);
    }
  }

  /**
   * Collects, by node id, the own access list of every node below the document
   * that the cancel brings back with it, null for a node that has none, parents
   * before their children: the walk goes down through the non-versionable
   * nodes only, since a versionable one keeps its own history.
   */
  private void collectDescendantPermissions(Node node, Map<String, Map<String, String[]>> descendants) throws RepositoryException {
    NodeIterator children = node.getNodes();
    while (children.hasNext()) {
      Node child = children.nextNode();
      if (child.isNodeType(NodetypeConstant.MIX_VERSIONABLE)) {
        continue;
      }
      descendants.put(((ExtendedNode) child).getIdentifier(),
                      child.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE) ? toPermissions(child) : null);
      collectDescendantPermissions(child, descendants);
    }
  }

  private Map<String, String[]> toPermissions(Node node) throws RepositoryException {
    Map<String, List<String>> permissions = new LinkedHashMap<>();
    for (AccessControlEntry entry : ((ExtendedNode) node).getACL().getPermissionEntries()) {
      permissions.computeIfAbsent(entry.getIdentity(), identity -> new ArrayList<>()).add(entry.getPermission());
    }
    Map<String, String[]> permissionsByIdentity = new LinkedHashMap<>();
    permissions.forEach((identity, types) -> permissionsByIdentity.put(identity, types.toArray(new String[0])));
    return permissionsByIdentity;
  }

  /**
   * Gives the document back its access list after the cancel, through a system
   * session. The document stays checked in, and a new version is created only
   * when the private-access mixin has to be added or removed on the document
   * or on a node below it, which a checked-in node refuses.
   * <p>
   * The lists are read before the cancel and written back after it, so a
   * share changed on the document or below it while the cancel runs is
   * overwritten by the list read earlier: the put-back is not atomic, and the
   * window grows with the size of the folder. It is accepted because the cancel
   * of a checkout is a rare, short action, and the lists are always put back
   * as they were just before it, never as the version holds them. When a write
   * fails, the document is checked in again, and the lists below it that were
   * not put back yet keep the ones the cancel restored, their nodes named in
   * the log; a document of a space drive that does not hold its own list again
   * is recorded for the retry.
   */
  private void keepAccess(DocumentAccess access) {
    Session systemSession = null;
    Node node = null;
    boolean checkedOutHere = false;
    // The nodes whose list is not put back yet, named in the log when a write fails
    Set<String> notPutBack = new LinkedHashSet<>();
    notPutBack.add(access.uuid());
    notPutBack.addAll(access.descendantsPermissions().keySet());
    boolean listsPutBack = false;
    try {
      systemSession = repositoryService.getCurrentRepository().getSystemSession(access.workspace());
      node = systemSession.getNodeByUUID(access.uuid());
      // The private-access mixin may differ from the one read before
      boolean hasOwnPermissions = node.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE);
      // A checked-in document refuses a mixin change on itself or below it
      boolean mixinChange = hasOwnPermissions != (access.ownPermissions() != null)
                            || descendantsNeedMixinChange(systemSession, access);
      if (mixinChange) {
        node.checkout();
        checkedOutHere = true;
      }
      if (access.ownPermissions() != null) {
        if (!hasOwnPermissions) {
          node.addMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
        }
        ((ExtendedNode) node).setPermissions(access.ownPermissions());
      } else if (hasOwnPermissions) {
        // Removing the mixin keeps the list in effect: its folder's is set first
        ((ExtendedNode) node).setPermissions(toPermissions(node.getParent()));
        systemSession.save();
        node.removeMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
      }
      systemSession.save();
      notPutBack.remove(access.uuid());
      // After the document's own list: a node that reads its folder's list reads the one just put back
      keepDescendantsAccess(systemSession, access, notPutBack);
      listsPutBack = true;
      if (mixinChange) {
        node.checkin();
      }
    } catch (RepositoryException | RuntimeException e) {
      if (checkedOutHere) {
        checkInAgain(systemSession, node, e);
      }
      if (listsPutBack) {
        LOG.error("Checkout of document {} cancelled and its access lists put back, but its check-in failed",
                  access.uuid(),
                  e);
      } else {
        LOG.error("Checkout of document {} cancelled, but its access list could not be kept: the access lists of the nodes {} were not put back and may keep the lists of the restored version",
                  access.uuid(),
                  notPutBack,
                  e);
      }
      recordFailure(access);
      throw e instanceof RuntimeException re ? re : new IllegalStateException(e);
    } finally {
      if (systemSession != null) {
        systemSession.logout();
      }
    }
  }

  /**
   * Records a put-back that failed on a document the retry handles, with the
   * list the document holds now, read through a session of its own, which the
   * failed session's pending changes do not reach. Nothing is recorded when
   * the document holds its own list again: only lists below it failed, which
   * a record, holding one node's list, cannot carry.
   */
  private void recordFailure(DocumentAccess access) {
    if (!access.recordsFailure()) {
      return;
    }
    Map<String, List<String>> before = toAccessList(access.ownPermissions());
    Map<String, List<String>> held;
    try {
      held = readAccessList(access.workspace(), access.uuid());
    } catch (RepositoryException | RuntimeException e) {
      LOG.debug("Access list of document {} not readable after its put-back failed", access.uuid(), e);
      getArrivalFailureRecorder().record(ArrivalFailureRecord.versionRestore(access.uuid(),
                                                                             access.workspace(),
                                                                             access.drive(),
                                                                             before,
                                                                             null));
      return;
    }
    if (!Objects.equals(held, before)) {
      getArrivalFailureRecorder().record(ArrivalFailureRecord.versionRestore(access.uuid(),
                                                                             access.workspace(),
                                                                             access.drive(),
                                                                             before,
                                                                             held));
    }
  }

  /**
   * @return a document's access list, read through a system session of its
   *         own, as {@link DocumentSpaceGuard#getAccessList} reads it
   */
  private Map<String, List<String>> readAccessList(String workspace, String uuid) throws RepositoryException {
    Session systemSession = repositoryService.getCurrentRepository().getSystemSession(workspace);
    try {
      return getDocumentSpaceGuard().getAccessList(systemSession.getNodeByUUID(uuid));
    } finally {
      systemSession.logout();
    }
  }

  /**
   * @return own permissions by identity in the form of
   *         {@link DocumentSpaceGuard#getAccessList}, null for none
   */
  private static Map<String, List<String>> toAccessList(Map<String, String[]> permissions) {
    if (permissions == null) {
      return null; // NOSONAR null means no list of its own, as the guard reads it
    }
    Map<String, List<String>> accessList = new LinkedHashMap<>();
    permissions.forEach((identity, types) -> accessList.put(identity, List.of(types)));
    return accessList;
  }

  /**
   * Checks the document in again after a failed put-back, dropping what was
   * not saved. A failure to do so is attached to the original one, which stays
   * the one rethrown.
   */
  private void checkInAgain(Session systemSession, Node node, Exception failure) {
    try {
      systemSession.refresh(false);
      node.checkin();
    } catch (RepositoryException | RuntimeException checkInFailure) {
      failure.addSuppressed(checkInFailure);
    }
  }

  private boolean descendantsNeedMixinChange(Session systemSession, DocumentAccess access) throws RepositoryException {
    for (String descendantId : access.descendantsPermissions().keySet()) {
      try {
        boolean hasOwnList = ((ExtendedSession) systemSession).getNodeByIdentifier(descendantId)
                                                              .isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE);
        if (hasOwnList != (access.descendantsPermissions().get(descendantId) != null)) {
          return true;
        }
      } catch (ItemNotFoundException e) {
        // the cancel did not bring this node back
      }
    }
    return false;
  }

  /**
   * Puts back the lists of the nodes below the document, taking each node out
   * of notPutBack once its list is saved, or when the cancel did not bring it
   * back.
   */
  private void keepDescendantsAccess(Session systemSession,
                                     DocumentAccess access,
                                     Set<String> notPutBack) throws RepositoryException {
    // The lists are put back first and saved once: a node that reads its
    // folder's list only sees a list changed in this session after a save
    for (Map.Entry<String, Map<String, String[]>> descendant : access.descendantsPermissions().entrySet()) {
      Node child = findNode(systemSession, descendant.getKey());
      if (child == null) {
        notPutBack.remove(descendant.getKey()); // the cancel did not bring this node back
        continue;
      }
      if (descendant.getValue() == null) {
        continue; // it has no list to put back: its list, if any, is removed below
      }
      if (!child.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)) {
        child.addMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
      }
      ((ExtendedNode) child).setPermissions(descendant.getValue());
    }
    systemSession.save();
    access.descendantsPermissions().forEach((nodeId, permissions) -> {
      if (permissions != null) {
        notPutBack.remove(nodeId);
      }
    });
    // Then the lists that are gone are removed, parents first, each removal saved
    for (Map.Entry<String, Map<String, String[]>> descendant : access.descendantsPermissions().entrySet()) {
      if (descendant.getValue() != null) {
        continue;
      }
      Node child = findNode(systemSession, descendant.getKey());
      if (child != null && child.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)) {
        // Removing the mixin keeps the list in effect: its folder's is set first
        ((ExtendedNode) child).setPermissions(toPermissions(child.getParent()));
        systemSession.save();
        child.removeMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
        systemSession.save();
      }
      notPutBack.remove(descendant.getKey());
    }
  }

  private Node findNode(Session systemSession, String nodeId) throws RepositoryException {
    try {
      return ((ExtendedSession) systemSession).getNodeByIdentifier(nodeId);
    } catch (ItemNotFoundException e) {
      return null;
    }
  }

  private Response denyAnonymousAccessIfNeeded() {
    boolean isAllowed = !exoFeatureService.isActiveFeature(ANONYMOUS_LEGACY_WEBDAV_FEATURE) && isAnonymousUser();
    return isAllowed ? Response.status(Response.Status.FORBIDDEN).build() : null;
  }

  /**
   * Refuses an access list change of a document of a space whose "Limit
   * Access Management" setting refuses the current user, or whose "Keep
   * documents inside the space" setting is on: the ACL request's entries are
   * not told apart.
   */
  private Response denyAccessManagementIfNeeded(String repoPath) {
    try {
      Node node = (Node) nodeFinder.getItem(workspaceName(repoPath), path(repoPath), true);
      String refusal = getDocumentSpaceGuard().getAccessListChangeRefusal(node, getCurrentUser(), LEGACY_WEBDAV_CHANNEL);
      if (refusal == null) {
        return null;
      }
      return Response.status(HTTPStatus.FORBIDDEN).entity(refusal).build();
    } catch (PathNotFoundException e) {
      return null;
    } catch (Exception e) {
      LOG.warn("Access list change refused on {}: the document could not be read", repoPath, e);
      return Response.status(HTTPStatus.FORBIDDEN).build();
    }
  }

  /**
   * Refuses, under "Keep documents inside the space", every method but GET and
   * HEAD on a path of a space that keeps its documents inside: a path in its
   * drive, once the user's own read reaches that drive (the path names a node the
   * user reads, or the nearest existing folder the user reads above it lies in
   * that drive, on the request's side, links on the way followed or not; a user
   * who reads nothing of it gets the method's own answer, as for a path that does
   * not exist), or one whose node, a link decided as its target as the guard
   * reads it through its own session, belongs to it: DELETE included, though it
   * removes a link alone. A MOVE of a
   * link is refused even within its user's own personal drive, where the
   * documents move lets a shortcut go (D-13's reach): this MOVE resolves the
   * path's final link to its target (convertRepoPath) and moves the target,
   * the space's document. A link whose
   * target is gone is decided by its own path; what the method then does with it
   * is left to the method's own lookup. A path not written yet is decided by its
   * nearest existing folder. A COPY or a MOVE is refused as well when its
   * destination lies in such a space, the destination decided by the folder it
   * lands in: the destination's own folder, or, for a COPY of depth 0, the
   * destination itself. A path is read as the methods resolve it: in its own
   * form, then, when that names nothing, with its illegal characters escaped, as
   * convertRepoPath and PUT read it, at each level of the nearest-folder walk
   * too. Each space is decided once per check, across its path, node and
   * destination; jcr's COPY and MOVE run a DELETE of their destination, which is
   * checked on its own. The refusal is logged with the document decided, when it
   * exists: the node at a path refused by its drive, a link's target for a link
   * refused by its target. A path that cannot be resolved through its links is
   * decided by itself, where the repository then writes; a space whose settings
   * cannot be read refuses.
   *
   * @param repoPath the request's path; PROPFIND, which reads its path with
   *          its name cleaned, passes the cleaned path. PUT and MKCOL, which
   *          clean only the name they create, are decided by the folder they
   *          write in
   * @param destinationRepoPath the destination of a COPY or a MOVE, null
   *          otherwise
   * @param action the request's method, logged as the refused action
   */
  private Response denyKeptInsideAccessIfNeeded(String repoPath, String destinationRepoPath, String action) {
    try {
      DocumentKeptInsideRefusedException refusal = getKeptInsideRefusal(repoPath,
                                                                         destinationRepoPath,
                                                                         DocumentSpaceGuard.KEPT_INSIDE_COPY_MOVE_SHORTCUT,
                                                                         action);
      return refusal == null ? null : refuse(refusal);
    } catch (Exception e) {
      LOG.warn("WebDAV {} refused on {}: whether its space keeps its documents inside could not be read", action, repoPath, e);
      return Response.status(HTTPStatus.FORBIDDEN).build();
    }
  }

  /**
   * Decides a path under "Keep documents inside the space" as
   * {@link #denyKeptInsideAccessIfNeeded} describes it. The refusal is
   * returned, not thrown, so that GET and HEAD, which refuse the download of
   * such a path, can still serve a file of it for reading
   * ({@link #isServedForReading}).
   *
   * @param repoPath the request's path
   * @param destinationRepoPath the destination of a COPY or a MOVE, null
   *          otherwise
   * @param code the refusal's code, its answer's body
   * @param action the request's method, logged as the refused action
   * @return the refusal the path gets, naming its space and the document
   *         decided, the node at a path refused by its drive, a link's target
   *         for a link refused by its target, none when the path names no
   *         node; null when the path is not refused
   * @throws Exception when whether a space keeps its documents inside cannot
   *           be read: the caller refuses
   */
  private DocumentKeptInsideRefusedException getKeptInsideRefusal(String repoPath,
                                                                  String destinationRepoPath,
                                                                  String code,
                                                                  String action) throws Exception {
    DocumentSpaceGuard guard = getDocumentSpaceGuard();
    Map<Long, Boolean> keptInside = new HashMap<>();
    Node node = readNode(repoPath);
    String reachedPath = node == null ? readNearestFolderPath(repoPath) : path(normalizePath(repoPath));
    Space space = getPathKeptInsideSpace(guard, repoPath, reachedPath, keptInside);
    boolean refusedByPath = space != null;
    if (space == null) {
      Node reached = node == null ? readNode(workspaceName(repoPath), reachedPath) : node;
      space = getNodeKeptInsideSpace(guard, reached, keptInside);
    }
    if (space == null && destinationRepoPath != null) {
      String destinationFolderPath = readNearestFolderPath(destinationRepoPath);
      space = getPathKeptInsideSpace(guard, destinationRepoPath, destinationFolderPath, keptInside);
      if (space == null) {
        space = getNodeKeptInsideSpace(guard, readNode(workspaceName(destinationRepoPath), destinationFolderPath), keptInside);
      }
    }
    if (space == null) {
      return null;
    }
    String documentId = null;
    if (node != null) {
      documentId = refusedByPath ? ((ExtendedNode) node).getIdentifier() : guard.getDocumentIdentifier(node);
    }
    return new DocumentKeptInsideRefusedException(code, space.getSpaceId(), documentId, action);
  }

  /**
   * Answers a refusal under "Keep documents inside the space": 403 with its
   * code as body, logged with the legacy WebDAV channel.
   */
  private Response refuse(DocumentKeptInsideRefusedException refusal) {
    refusal.audit(getCurrentUser(), LEGACY_WEBDAV_CHANNEL);
    return Response.status(HTTPStatus.FORBIDDEN).entity(refusal.getMessageCode()).build();
  }

  /**
   * Tells whether GET or HEAD still serve, for reading, a path whose download
   * is refused under "Keep documents inside the space" (D-18): a file whose
   * stored type is an image, a video or an audio file, which rich text, the
   * image and video viewers and the attachments' players read from this URL;
   * for a version, the type its own content stores. A folder, whose GET lists
   * its children, any other node, a version named in the path itself (exo-jcr's
   * GET splits it from the path), and a node or a version that cannot be read
   * are not served.
   *
   * @param resolvedRepoPath the path the method serves, its final link
   *          followed to its target (convertRepoPath), its workspace first
   * @param version the version asked for, null for the file itself
   */
  private boolean isServedForReading(String resolvedRepoPath, String version) {
    if (resolvedRepoPath.contains(VERSION_IN_PATH)) {
      return false;
    }
    try {
      Item item = nodeFinder.getItem(workspaceName(resolvedRepoPath), path(resolvedRepoPath), false);
      if (!item.isNode()) {
        return false;
      }
      Node file = (Node) item;
      if (version != null) {
        file = file.getVersionHistory().getVersion(version).getNode("jcr:frozenNode");
      }
      return DocumentSpaceGuard.isStoredAs(file, DocumentSpaceGuard.MEDIA_TYPES);
    } catch (RepositoryException | RuntimeException e) {
      LOG.debug("WebDAV path {} not served for reading: it could not be read as a file", resolvedRepoPath, e);
      return false;
    }
  }

  /**
   * @return the answer with Cache-Control: no-store in place of whatever
   *         exo-jcr set, or did not set on its 304 and 206 answers
   */
  private static Response withNoStore(Response response) {
    return Response.fromResponse(response).header(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL_NO_STORE).build();
  }

  /**
   * @param reachedPath the path, on the request's side, where the user's own
   *          read stops: the path itself when it names a node, else the
   *          nearest existing folder above it; null when the user reads none
   * @return the space keeping its documents inside whose drive holds the
   *         path, once the user's read stops inside that drive, links on the
   *         way followed or not; null otherwise, so a user who reads nothing
   *         of the drive gets the method's own answer, as for a path that does
   *         not exist. A folder of the path that lies in a space's drive lies
   *         in the drive the path names
   */
  private Space getPathKeptInsideSpace(DocumentSpaceGuard guard,
                                       String repoPath,
                                       String reachedPath,
                                       Map<Long, Boolean> keptInside) {
    Space space = guard.getPathSpace(path(normalizePath(repoPath)));
    return space != null && guard.getPathSpace(reachedPath) != null && isKeptInside(guard, space, keptInside) ? space : null;
  }

  /**
   * @param reached the node the user's own read reaches: the path's node, or
   *          the nearest existing folder above a path not written yet
   * @return the space keeping its documents inside that node belongs to, a
   *         link decided as its target; null when there is none
   */
  private Space getNodeKeptInsideSpace(DocumentSpaceGuard guard,
                                       Node reached,
                                       Map<Long, Boolean> keptInside) throws RepositoryException {
    Space space = reached == null ? null : getNodeSpace(guard, reached);
    return isKeptInside(guard, space, keptInside) ? space : null;
  }

  /**
   * @return the space of a node, a link decided as its target; a link whose
   *         target is gone decided by its own path
   */
  private Space getNodeSpace(DocumentSpaceGuard guard, Node node) throws RepositoryException {
    try {
      return guard.getDocumentSpace(node);
    } catch (ItemNotFoundException e) {
      LOG.debug("WebDAV node {} points to an item that is gone: decided by its own path", node.getPath(), e);
      return guard.getPathSpace(node.getPath());
    }
  }

  private boolean isKeptInside(DocumentSpaceGuard guard, Space space, Map<Long, Boolean> keptInside) {
    return space != null && keptInside.computeIfAbsent(space.getSpaceId(), spaceId -> guard.isDocumentsKeptInside(space));
  }

  /**
   * @return the node a path names, as the methods resolve it: its own form,
   *         then its escaped form when the first names nothing
   */
  private Node readNode(String repoPath) {
    String workspace = workspaceName(repoPath);
    Node node = readNode(workspace, path(normalizePath(repoPath)));
    return node == null ? readNode(workspace, path(Text.escapeIllegalJcrChars(normalizePath(repoPath)))) : node;
  }

  /**
   * @return the path of the nearest existing folder above a path, each level
   *         read in its own form, then in its escaped form, as PUT reads its
   *         parent: the form the user reads; null when the user reads none
   */
  private String readNearestFolderPath(String repoPath) {
    String workspace = workspaceName(repoPath);
    String folderPath = path(normalizePath(repoPath));
    String escapedFolderPath = path(Text.escapeIllegalJcrChars(normalizePath(repoPath)));
    while ((folderPath = parentOf(folderPath)) != null) {
      escapedFolderPath = parentOf(escapedFolderPath);
      if (readNode(workspace, folderPath) != null) {
        return folderPath;
      }
      if (escapedFolderPath != null && !escapedFolderPath.equals(folderPath) && readNode(workspace, escapedFolderPath) != null) {
        return escapedFolderPath;
      }
    }
    return null;
  }

  private static String parentOf(String path) {
    int index = path == null ? -1 : path.lastIndexOf('/');
    return index > 0 ? path.substring(0, index) : null;
  }

  /**
   * @return the node at the path, read through the user's session, the links
   *         on its way followed and a final link read as itself, which the
   *         guard decides as its target through its own session: a property's
   *         node for a property's path, null for no path, when nothing the
   *         user may read lies there, when the path cannot be resolved, or when the
   *         repository cannot parse a name of it (jcr's
   *         LocationFactory#parsePathEntry throws NumberFormatException on a
   *         name ending in a bracket that holds no integer, "Archive [old]"),
   *         which the method then creates under its cleaned name
   */
  private Node readNode(String workspace, String path) {
    if (path == null) {
      return null;
    }
    try {
      Item item = nodeFinder.getItem(workspace, path, false);
      return item.isNode() ? (Node) item : item.getParent();
    } catch (RepositoryException | IllegalArgumentException e) {
      LOG.debug("WebDAV path {} not resolved: decided by its folder", path, e);
      return null;
    }
  }

  private boolean changesAccessList(HierarchicalProperty property) {
    return namesExoProperty(property, Set.of(EXO_PERMISSIONS_LOCAL_NAME));
  }

  /**
   * Tells whether a property update would repoint a shortcut: the target of an
   * exo:symlink is named by its exo:uuid, exo:workspace and exo:primaryType,
   * which its node type leaves writable. A shortcut is pointed at its target
   * where it is created, which decides whether that document may be linked
   * there; a property update never repoints it. The node decided is the one the
   * update writes on, at the path the request resolved: the path's final
   * shortcut followed to its target, so a shortcut is written on only when that
   * target is itself a shortcut. A node whose type cannot be read is taken for
   * a shortcut; a node the user cannot read is left to the update's own answer,
   * which happens only when its read changes between the path's resolution
   * (convertRepoPath, in the same session) and this read.
   *
   * @param repoPath the resolved path, its workspace first
   * @param body the update
   */
  private boolean changesShortcutTarget(String repoPath, HierarchicalProperty body) {
    if (!namesExoProperty(body, SHORTCUT_TARGET_LOCAL_NAMES)) {
      return false;
    }
    Node node = readNode(workspaceName(repoPath), path(repoPath));
    if (node == null) {
      return false;
    }
    try {
      return node.isNodeType(EXO_SYMLINK);
    } catch (RepositoryException e) {
      LOG.debug("The node type of {} could not be read: its property update is refused", repoPath, e);
      return true;
    }
  }

  /**
   * @return whether a property, at any depth of an update, is an exo property
   *         of one of the local names, whatever the namespace spelling the
   *         client uses
   */
  private boolean namesExoProperty(HierarchicalProperty property, Set<String> localNames) {
    if (property == null) {
      return false;
    }
    for (HierarchicalProperty child : property.getChildren()) {
      QName name = child.getName();
      if (name != null
          && localNames.contains(name.getLocalPart())
          && (EXO_PREFIX.equals(name.getPrefix()) || StringUtils.contains(name.getNamespaceURI(), EXO_NAMESPACE_HOST))) {
        return true;
      }
      if (namesExoProperty(child, localNames)) {
        return true;
      }
    }
    return false;
  }

  private String getCurrentUser() {
    Identity identity = getCurrentIdentity();
    return identity == null ? null : identity.getUserId();
  }

  private Identity getCurrentIdentity() {
    ConversationState conversationState = ConversationState.getCurrent();
    return conversationState == null ? null : conversationState.getIdentity();
  }

  protected DocumentSpaceGuard getDocumentSpaceGuard() {
    return DocumentSpaceGuard.getInstance();
  }

  protected DocumentArrival getDocumentArrival() {
    return DocumentArrival.getInstance();
  }

  protected ArrivalFailureRecorder getArrivalFailureRecorder() {
    return ArrivalFailureRecorder.getInstance();
  }

  /**
   * Reads where a COPY or a MOVE adds its node, parsing the Destination and
   * Depth headers as jcr's WebDAV does: the path after the repository's name,
   * then its workspace and its path; a Depth header missing or reading
   * "infinity" in any case means infinity, a number its value. Only the
   * depths jcr accepts reach it, the others being answered first
   * ({@link #refusesDepth}): a MOVE, and a COPY of depth infinity, add the
   * destination node to its parent; a COPY of depth 0 creates, under the
   * destination itself, an empty folder named after the source, only when
   * jcr's Overwrite step neither removes the destination nor answers 412:
   * a depth-0 COPY whose destination is read here reaches jcr only when that
   * destination exists, so with Overwrite F jcr answers 412 whenever the
   * source's workspace holds its path, as it does within one workspace.
   *
   * @return where the node is added, or null when jcr answers without adding:
   *         a Destination it cannot read or on another host, or a Depth its
   *         class refuses
   */
  WebDavDestination getDestination(String repoName,
                                   String repoPath,
                                   String destinationHeader,
                                   String depthHeader,
                                   UriInfo uriInfo) {
    try {
      URI destination = buildURI(destinationHeader);
      if (destination.getHost() != null && !destination.getHost().equals(uriInfo.getBaseUri().getHost())) {
        return null;
      }
      String destinationPath = destination.getPath();
      int repoIndex = destinationPath.indexOf(repoName);
      destinationPath = normalizePath(repoIndex == -1 ? destinationPath
                                                      : destinationPath.substring(repoIndex + repoName.length() + 1));
      String workspace = workspaceName(destinationPath);
      String nodePath = path(destinationPath, false);
      Depth depth = new Depth(depthHeader);
      if (depth.getStringValue().equalsIgnoreCase(INFINITY_DEPTH)) {
        return new WebDavDestination(workspace, nodePath, parentPath(nodePath), true);
      }
      return new WebDavDestination(workspace, nodePath + "/" + getSourceName(repoPath), nodePath, false);
    } catch (PreconditionException | URISyntaxException | RuntimeException e) {
      LOG.debug("Destination {} with depth {} left to the repository", destinationHeader, depthHeader, e);
      return null;
    }
  }

  /**
   * Tells a COPY or a MOVE whose Depth jcr refuses with 400 only after its
   * Overwrite step, as jcr compares it, its text against "infinity" then its
   * value against 0: a MOVE of any depth but infinity, a COPY of neither
   * infinity nor 0. That step deletes an existing target, or, with Overwrite
   * F, answers 412 when the source's workspace holds a node at the
   * destination path: answered 400 here first, after the source's lookup,
   * nothing is deleted. A Destination whose URI cannot be built or on
   * another host, and a Depth its class cannot read, are left to jcr.
   *
   * @return true for a Depth jcr refuses after its Overwrite step
   */
  boolean refusesDepth(String destinationHeader, String depthHeader, UriInfo uriInfo, boolean move) {
    Depth depth;
    try {
      URI destination = buildURI(destinationHeader);
      if (destination.getHost() != null && !destination.getHost().equals(uriInfo.getBaseUri().getHost())) {
        return false;
      }
      depth = new Depth(depthHeader);
    } catch (PreconditionException | URISyntaxException | RuntimeException e) {
      return false;
    }
    boolean infinity = depth.getStringValue().equalsIgnoreCase(INFINITY_DEPTH);
    return move ? !infinity : !infinity && depth.getIntValue() != 0;
  }

  /**
   * Refuses, before anything is written, a COPY or a MOVE adding a node to a
   * folder where the user may add nodes but not set properties: the
   * repository checks only add_node there, while every other addition, and
   * the name and title the move writes, need set_property too. The folder is
   * read through the session jcr's WebDAV writes with. A folder that does not
   * exist and one the user cannot read are answered alike, 409 with a fixed
   * phrase, the status the repository gives a missing parent on every branch
   * of a COPY and a MOVE that adds a node, so that the answer never tells a
   * folder the user cannot read from none; any other failure to read it refuses. The refusal
   * is answered as the repository answers a missing add_node: 403 for a COPY,
   * 500 for a MOVE. A COPY of depth 0 onto an existing destination it may add
   * to, with Overwrite, is answered 409 here: jcr's Overwrite step would
   * remove that destination for good before creating under it, then answer
   * 409; one whose destination the user may not remove, which jcr would leave
   * in place and create under, gets that 409 too.
   *
   * @param replaces true when the request's Overwrite header is not F
   * @return the refusal, or null to go on
   */
  private Response denyAdditionIfNeeded(String repoName,
                                        WebDavDestination destination,
                                        String lockTokenHeader,
                                        String ifHeader,
                                        boolean move,
                                        boolean replaces) {
    if (destination == null) {
      return null;
    }
    try {
      Session session = getWritingSession(repoName, destination.workspace(), lockTokens(lockTokenHeader, ifHeader));
      Node folder = (Node) session.getItem(destination.folderPath());
      if (PermissionUtil.canAddNode(folder) && PermissionUtil.canSetProperty(folder)) {
        return destination.copiesTheSubtree() || !replaces ? null
                                                           : Response.status(HTTPStatus.CONFLICT)
                                                                     .entity(DESTINATION_NOT_REPLACED)
                                                                     .build();
      }
    } catch (PathNotFoundException | AccessDeniedException e) {
      LOG.debug("Addition to {}: the destination folder is missing or unreadable", destination.folderPath(), e);
      return Response.status(HTTPStatus.CONFLICT).entity(DESTINATION_FOLDER_NOT_FOUND).build();
    } catch (Exception e) {
      LOG.warn("Addition to {} refused: the destination folder could not be read", destination.folderPath(), e);
    }
    return Response.status(move ? HTTPStatus.INTERNAL_ERROR : HTTPStatus.FORBIDDEN).entity(ADDITION_REFUSED).build();
  }

  /**
   * @return the session jcr's WebDAV writes a COPY or a MOVE with
   */
  protected Session getWritingSession(String repoName, String workspace, List<String> lockTokens) throws Exception {
    return session(getRepositoryName(repoName), workspace, lockTokens);
  }

  /**
   * Runs the arrival on a copy that lands in a space's drive from outside it,
   * for the user making the request: a node of the copy takes the space's
   * entries only when that user could read it at its source, and keeps its
   * own list without its owner's entries otherwise, the administrators' entry
   * alone standing in when nothing else is left. When the arrival fails
   * on any node, the request fails: a copy made onto a free name is deleted,
   * through a system session; one made over an existing file, which the
   * Overwrite step already removed for good, is kept, its failed nodes logged
   * and recorded for the retry. A copy outside every space drive, or one
   * whose source lies in its drive, by their paths, never arrives and is not
   * read. One in a space drive whose arrival
   * cannot be decided, its read or its space's failing, is handled as when
   * its arrival fails: deleted when made onto a free name, else recorded with
   * that drive; a copy that cannot be identified is only logged, never deleted
   * by its path, which may name another node. A copy whose destination's
   * nodes of its name cannot be read before it is refused before anything is
   * written. One window remains: another request writing onto the copy's name
   * with Overwrite between the copy's commit and its lookup replaces the copy,
   * and its node is then taken for the copy: it takes the arrival, and
   * is deleted when the arrival fails or cannot be decided after a 201. It is
   * accepted because it needs two concurrent writes onto one name inside that
   * interval, and jcr gives no marker that tells the two nodes apart. A MOVE
   * to another workspace, which jcr runs as a copy then a removal of the
   * source, takes the same arrival on the answers jcr can give after its copy
   * ({@link #mayHaveCopied}), its node never deleted: when jcr refuses the
   * removal after its copy committed, the node it left takes the arrival, and
   * jcr's answer is kept. On that refusal a second
   * window remains: when jcr refused at the copy itself and one other request
   * writes onto that name in the meantime, that request's node is taken for
   * the node left; it needs a move to another workspace of depth infinity
   * that jcr refuses with 409, 423 or 500 before its copy (a name the
   * destination folder already holds without Overwrite among them), and one
   * concurrent write onto that name.
   */
  private Response arriveIfNeeded(Response response,
                                  String sourceWorkspace,
                                  String sourcePath,
                                  WebDavDestination destination,
                                  Set<String> siblingsBefore,
                                  boolean byCopy) {
    boolean succeeded = response.getStatus() == HTTPStatus.CREATED || response.getStatus() == HTTPStatus.NO_CONTENT;
    boolean deletable = byCopy && response.getStatus() == HTTPStatus.CREATED;
    if (destination == null || !destination.copiesTheSubtree() || (byCopy && !succeeded)) {
      return response;
    }
    Response failed = succeeded ? Response.serverError().entity(ARRIVAL_FAILED).build() : response;
    String drive = getDocumentSpaceGuard().getDriveRootOf(destination.nodePath());
    if (drive == null || sourcePath.equals(drive) || sourcePath.startsWith(drive + "/")) {
      return response;
    }
    DocumentArrival arrival = getDocumentArrival();
    // an anonymous request, which only the anonymous legacy WebDAV feature lets through, is no identified user
    ArrivalOrigin origin = ArrivalOrigin.of(isAnonymousUser() ? null : getCurrentIdentity(), sourceWorkspace, sourcePath);
    String copyId = null;
    String folderId = null;
    Space space;
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    try {
      Session session = systemProvider.getSession(destination.workspace(), repositoryService.getCurrentRepository());
      Node copy = getAddedNode(session, destination, siblingsBefore);
      copyId = ((ExtendedNode) copy).getIdentifier();
      folderId = ((ExtendedNode) copy.getParent()).getIdentifier();
      space = arrival.getArrivalSpace(sourcePath, copy.getParent());
      if (space == null) {
        return response;
      }
    } catch (Exception e) {
      if (!succeeded && e instanceof PathNotFoundException) {
        // the refused move left nothing at its destination
        return response;
      }
      LOG.error("Node added at {}: whether it arrives in a space could not be read", destination.nodePath(), e);
      if (copyId == null) {
        LOG.error("Node added at {} not identified: any node there keeps its access lists", destination.nodePath());
      } else if (deletable) {
        deleteUndecidedCopy(destination, drive, copyId, folderId, origin);
      } else {
        getArrivalFailureRecorder().record(ArrivalFailureRecord.arrival(copyId, destination.workspace(), drive, folderId, null, origin));
      }
      return failed;
    } finally {
      systemProvider.close();
    }
    ArrivalOutcome outcome = arrival.arrive(destination.workspace(), copyId, space, origin);
    if (outcome.isComplete()) {
      return response;
    }
    if (deletable) {
      deleteCopy(destination.workspace(), copyId, folderId, space, outcome, origin);
    } else {
      LOG.error("Node {} kept, over the file it replaced or moved from another workspace, though its arrival failed on nodes {}",
                copyId,
                outcome.getFailedNodeIds());
    }
    return failed;
  }

  private void deleteCopy(String workspace,
                          String copyId,
                          String folderId,
                          Space space,
                          ArrivalOutcome outcome,
                          ArrivalOrigin origin) {
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    try {
      ExtendedSession session = (ExtendedSession) systemProvider.getSession(workspace, repositoryService.getCurrentRepository());
      session.getNodeByIdentifier(copyId).remove();
      session.save();
      LOG.error("Copy {} deleted after its arrival failed on nodes {}, undoing {} creator entry removals",
                copyId,
                outcome.getFailedNodeIds(),
                outcome.getRemovals());
    } catch (Exception e) {
      LOG.error("Copy {} could not be deleted after its arrival failed on nodes {}: it keeps what the arrival left",
                copyId,
                outcome.getFailedNodeIds(),
                e);
      getArrivalFailureRecorder().record(ArrivalFailureRecord.arrival(copyId,
                                                                      workspace,
                                                                      getDocumentSpaceGuard().getDriveRoot(space),
                                                                      folderId,
                                                                      null,
                                                                      origin));
    } finally {
      systemProvider.close();
    }
  }

  private void deleteUndecidedCopy(WebDavDestination destination,
                                   String drive,
                                   String copyId,
                                   String folderId,
                                   ArrivalOrigin origin) {
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    try {
      ExtendedSession session = (ExtendedSession) systemProvider.getSession(destination.workspace(),
                                                                            repositoryService.getCurrentRepository());
      session.getNodeByIdentifier(copyId).remove();
      session.save();
      LOG.error("Copy {} deleted: whether it arrives in a space could not be read", copyId);
    } catch (Exception e) {
      LOG.error("Copy {} could not be deleted: it keeps its source's access lists", copyId, e);
      getArrivalFailureRecorder().record(ArrivalFailureRecord.arrival(copyId, destination.workspace(), drive, folderId, null, origin));
    } finally {
      systemProvider.close();
    }
  }

  /**
   * Reads, through a system session, the ids of the destination folder's
   * children of the copy's name, before a copy that may arrive in a space's
   * drive: the copy is then the one node of that name the folder did not hold.
   *
   * @return the ids, empty when no arrival is possible or nothing of that name
   *         is there, null when they cannot be read
   */
  private Set<String> getSiblingsBeforeArrival(String sourcePath, WebDavDestination destination) {
    if (destination == null || !destination.copiesTheSubtree()) {
      return Set.of();
    }
    String drive = getDocumentSpaceGuard().getDriveRootOf(destination.nodePath());
    if (drive == null || sourcePath.equals(drive) || sourcePath.startsWith(drive + "/")) {
      return Set.of();
    }
    return readSiblingIds(destination);
  }

  /**
   * @return the ids of the destination folder's children of the added node's
   *         name, read through a system session; empty for a missing folder,
   *         null when they cannot be read
   */
  private Set<String> readSiblingIds(WebDavDestination destination) {
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    try {
      Session session = systemProvider.getSession(destination.workspace(), repositoryService.getCurrentRepository());
      return getSiblingIds(session, destination);
    } catch (PathNotFoundException e) {
      return Set.of();
    } catch (Exception e) {
      LOG.warn("Nodes named as the node added at {} could not be read before it", destination.nodePath(), e);
      return null;
    } finally {
      systemProvider.close();
    }
  }

  /**
   * Reads the node a COPY added: the one child of its name that the folder did
   * not hold before the copy. A folder that allows same-name siblings gets the
   * copy as a new sibling when the Overwrite step could not delete the node
   * already there, which the bare path still names, and another request may
   * add one of that name meanwhile: with more than one new child, the copy is
   * not identified.
   */
  private static Node getAddedNode(Session session, WebDavDestination destination, Set<String> siblingsBefore) throws RepositoryException {
    String name = StringUtils.substringAfterLast(destination.nodePath(), "/");
    NodeIterator children = ((Node) session.getItem(destination.folderPath())).getNodes(name);
    Node added = null;
    while (children.hasNext()) {
      Node child = children.nextNode();
      if (child.getName().equals(name) && !siblingsBefore.contains(((ExtendedNode) child).getIdentifier())) {
        if (added != null) {
          throw new RepositoryException("More than one node named as the copy to " + destination.nodePath() + " was added");
        }
        added = child;
      }
    }
    if (added == null) {
      throw new PathNotFoundException(destination.nodePath());
    }
    return added;
  }

  private static Set<String> getSiblingIds(Session session, WebDavDestination destination) throws RepositoryException {
    String name = StringUtils.substringAfterLast(destination.nodePath(), "/");
    NodeIterator children = ((Node) session.getItem(destination.folderPath())).getNodes(name);
    Set<String> ids = new HashSet<>();
    while (children.hasNext()) {
      Node child = children.nextNode();
      if (child.getName().equals(name)) {
        ids.add(((ExtendedNode) child).getIdentifier());
      }
    }
    return ids;
  }

  private String getIdentifier(String repoPath) {
    SessionProvider systemProvider = SessionProvider.createSystemProvider();
    try {
      Session session = systemProvider.getSession(workspaceName(repoPath), repositoryService.getCurrentRepository());
      return ((ExtendedNode) session.getItem(path(repoPath))).getIdentifier();
    } catch (Exception e) {
      LOG.debug("Node {} not identified before its move", repoPath, e);
      return null;
    } finally {
      systemProvider.close();
    }
  }

  /**
   * Tells whether jcr may have copied the node of a move to another workspace,
   * a move of depth infinity, the only one that reaches jcr
   * ({@link #refusesDepth}): after its copy it answers success, or refuses
   * the source's removal with 409 (the source gone meanwhile), 423 (a lock) or
   * 500 (no remove right); any other answer comes before the copy.
   */
  private static boolean mayHaveCopied(Response response) {
    int status = response.getStatus();
    return status == HTTPStatus.CREATED || status == HTTPStatus.NO_CONTENT || status == HTTPStatus.CONFLICT
        || status == HTTPStatus.LOCKED || status == HTTPStatus.INTERNAL_ERROR;
  }

  private static String parentPath(String path) {
    int index = path.lastIndexOf('/');
    return index <= 0 ? "/" : path.substring(0, index);
  }

  private boolean isAnonymousUser() {
    ConversationState conversationState = ConversationState.getCurrent();
    return conversationState == null
        || conversationState.getIdentity() == null
        || IdentityConstants.ANONIM.equals(conversationState.getIdentity().getUserId());
  }

  private Response denyRestrictedFolderAccessIfNeeded(String repoPath) {
    if (exoFeatureService.isActiveFeature(ALL_FOLDERS_ACCESS_LEGACY_WEBDAV_FEATURE)) {
      return null;
    }
    return isRestrictedLegacyWebdavPath(repoPath) ? Response.status(Response.Status.FORBIDDEN).build() : null;
  }

  /**
   * @param destinationHeader the Destination where the method writes: as sent,
   *          or, for a COPY whose Destination names its target after the
   *          request's own path and the repository, as the COPY rewrites it,
   *          its links followed
   */
  private Response denyRestrictedDestinationAccessIfNeeded(String repoName, String destinationHeader) {
    String destinationRepoPath = getDestinationRepoPath(repoName, destinationHeader);
    return destinationRepoPath == null ? null : denyRestrictedFolderAccessIfNeeded(destinationRepoPath);
  }

  private boolean isRestrictedLegacyWebdavPath(String repoPath) {
    if (StringUtils.isBlank(repoPath)) {
      return true;
    }
    String jcrPath = path(normalizePath(repoPath));
    return !StringUtils.equals(jcrPath, USERS_FOLDER_PATH)
        && !StringUtils.startsWith(jcrPath, USERS_FOLDER_PATH + "/")
        && !StringUtils.equals(jcrPath, GROUPS_FOLDER_PATH)
        && !StringUtils.startsWith(jcrPath, GROUPS_FOLDER_PATH + "/");
  }

  /**
   * @return the workspace and the path a Destination names after the
   *         request's own path and the repository, as requested, no link on
   *         it followed, which {@link #getRealDestinationHeader} then resolves;
   *         null for a Destination of any other form
   */
  private String getRelativeDestination(String baseURI, String repoName, String destinationHeader) {
    String serverURI = baseURI + "/jcr/" + repoName;
    String destination = TextUtil.unescape(destinationHeader, '%');
    return destination.startsWith(serverURI) ? destination.substring(serverURI.length() + 1) : null;
  }

  /**
   * @return the destination {@link #getRelativeDestination} reads, null for a
   *         Destination it cannot parse (an escape it cannot read, nothing
   *         after the repository), which the COPY then reads as sent, as any
   *         other Destination, its checks included; only a Destination it
   *         reads is rewritten
   */
  private String readRelativeDestination(String baseURI, String repoName, String destinationHeader) {
    try {
      return getRelativeDestination(baseURI, repoName, destinationHeader);
    } catch (RuntimeException e) {
      LOG.debug("Destination {} read as sent", destinationHeader, e);
      return null;
    }
  }

  /**
   * @param destinationRepoPath the destination as requested, in either form
   *          of the Destination header, no link on it followed
   * @return the path where a COPY adds its node, read as
   *         {@link #getDestination} reads it: the destination, or, for a COPY
   *         of depth 0, which creates its folder inside the destination, a
   *         name under it named after the source; the destination itself for
   *         a Depth jcr refuses
   */
  private String getCopyLandingRepoPath(String repoPath, String destinationRepoPath, String depthHeader) {
    if (destinationRepoPath == null) {
      return null;
    }
    try {
      Depth depth = new Depth(depthHeader);
      if (!depth.getStringValue().equalsIgnoreCase(INFINITY_DEPTH) && depth.getIntValue() == 0) {
        return destinationRepoPath + "/" + getSourceName(repoPath);
      }
    } catch (PreconditionException e) {
      LOG.debug("Depth {} left to the repository", depthHeader, e);
    }
    return destinationRepoPath;
  }

  private String getSourceName(String repoPath) {
    return StringUtils.substringBefore(StringUtils.substringAfterLast(path(normalizePath(repoPath)), "/"), "[");
  }

  private String getDestinationRepoPath(String repoName, String destinationHeader) {
    if (StringUtils.isBlank(destinationHeader)) {
      return null;
    }
    try {
      URI destinationUri = buildURI(destinationHeader);
      String destinationPath = destinationUri.getPath();
      int repoIndex = destinationPath.indexOf(repoName);
      return normalizePath(repoIndex == -1 ? destinationPath : destinationPath.substring(repoIndex + repoName.length() + 1));
    } catch (Exception e) {
      if (LOG.isWarnEnabled()) {
        LOG.warn("Cannot check legacy WebDAV destination path " + destinationHeader, e);
      }
      return null;
    }
  }

  private String convertRepoPath(String repoPath, boolean giveTarget) throws Exception{
    try {
      Item item = nodeFinder.getItem(workspaceName(repoPath), path(normalizePath(repoPath)), giveTarget);
      return item.getSession().getWorkspace().getName() + item.getPath();
    } catch (PathNotFoundException e) {
      Item item = nodeFinder.getItem(workspaceName(repoPath), path(Text.escapeIllegalJcrChars(repoPath)), giveTarget);
      return item.getSession().getWorkspace().getName() + item.getPath();
    }
  }

  /**
   * hidden temporary files/folders
   * @param repoPath
   */
  private boolean markTempFilesToHidden(String repoPath){
    if(StringUtils.isBlank(repoPath)) return false;
    String tempNodeFolder      = ".TemporaryItems";
    String tempNodeFileChild = "._folders.501";
    String tempNodeFile        = "._.TemporaryItems";
    String txtTempRegex        = "/._";
    try {
      String txtTemp = repoPath.substring(repoPath.lastIndexOf("/"), repoPath.length());
      boolean isTxtTemp = txtTemp.startsWith(txtTempRegex)?true:false;
      if(repoPath.contains(tempNodeFile) || isTxtTemp){
        Node _tempNodeFile = (Node)nodeFinder.getItem(workspaceName(repoPath), path(repoPath), true);
        _tempNodeFile.remove();
        _tempNodeFile.getSession().save();
        return false;
      }else if(repoPath.contains(tempNodeFolder)) {
        String currentNodePath = repoPath.substring(0, repoPath.indexOf(tempNodeFolder));
        Node currentNode = (Node)nodeFinder.getItem(workspaceName(repoPath), path(currentNodePath), true);
        //make tmp folder to hidden
        if(currentNode.hasNode(tempNodeFolder)){
          Node _tmpFolderNode = currentNode.getNode(tempNodeFolder);
          if(_tmpFolderNode.canAddMixin(NodetypeConstant.EXO_HIDDENABLE)) _tmpFolderNode.addMixin(NodetypeConstant.EXO_HIDDENABLE);
          if (_tmpFolderNode.hasNode(tempNodeFileChild)){
            Node _tempNodeFileChild = _tmpFolderNode.getNode(tempNodeFileChild);
            _tempNodeFileChild.remove();
          }
          _tmpFolderNode.save();
        }
        return false;
      }
    }catch(RepositoryException ex){
      if (LOG.isWarnEnabled()) {
        LOG.warn("The hidden temp files has been ignored " + ex.getMessage());
      }
    }
    return true;
  }

  private void validateUploadedFile(InputStream inputStream,
                                    String fileName,
                                    String mimeType) throws FileUploadException {
    for (UploadFileValidator uploadFileValidator : getUploadFileValidators()) {
      if (uploadFileValidator.supports(fileName, mimeType)) {
        uploadFileValidator.validate(fileName, mimeType, inputStream);
      }
    }
  }

  private List<UploadFileValidator> getUploadFileValidators() {
    if (uploadFileValidators == null) {
      List<UploadFileValidator> services = portalContainer.getComponentInstancesOfType(UploadFileValidator.class);
      if (services == null) {
        uploadFileValidators = new ArrayList<>();
      } else {
        uploadFileValidators = new ArrayList<>(services);
      }
    }
    return uploadFileValidators;
  }

}
