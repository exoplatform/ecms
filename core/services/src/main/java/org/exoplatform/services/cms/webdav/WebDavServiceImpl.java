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
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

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
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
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

  private static final String       EXO_PERMISSIONS_LOCAL_NAME      = "permissions";

  private static final String       EXO_PREFIX                      = "exo";

  private static final String       EXO_NAMESPACE_HOST              = "exoplatform.com";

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

  private String getRealDestinationHeader(String baseURI, String repoName, String destinationHeader) {
    String serverURI = baseURI + "/jcr/" + repoName;

    destinationHeader = TextUtil.unescape(destinationHeader, '%');

    if (!destinationHeader.startsWith(serverURI)) {
      return null;
    }

    String destPath = destinationHeader.substring(serverURI.length() + 1);

    try {
      Item item = nodeFinder.getItem(workspaceName(destPath),
                                     LinkUtils.getParentPath(path(destPath)),
                                     true);
      return item.getSession().getWorkspace().getName()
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
    String realDestinationHeader = getRealDestinationHeader(uriInfo.getPath(), repoName, destinationHeader);
    if (realDestinationHeader != null) {
      destinationHeader = realDestinationHeader;
    }
    return super.copy(repoName,
                      repoPath,
                      destinationHeader,
                      lockTokenHeader,
                      ifHeader,
                      depthHeader,
                      overwriteHeader,
                      uriInfo,
                      body);
  }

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
    Response response = super.get(repoName, repoPath, rangeHeader, ifModifiedSince, ifNoneMatch, version, uriInfo);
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
    return super.head(repoName, repoPath, uriInfo);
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


    try {
      int fileNameIndex = repoPath.lastIndexOf("/") + 1;
      String cleanPath = repoPath.substring(0, fileNameIndex) + Utils.cleanName(repoPath.substring(fileNameIndex));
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
    Response response = super.move(repoName,
                                   repoPath,
                                   destHeader,
                                   lockTokenHeader,
                                   ifHeader,
                                   depthHeader,
                                   overwriteHeader,
                                   uriInfo,
                                   body);

    if (response.getStatus() == HTTPStatus.CREATED) {
      updateProperties(destinationHeader, repoName);
    }
    markTempFilesToHidden(repoPath);
    return response;
  }

  /**
   * update exo:name, exo:title and jcr:mimeType when rename a node
   * 
   * @param destinationHeader
   * @param repoName
   */
  private void updateProperties(String destinationHeader, String repoName) {
    try {
      URI dest = buildURI(destinationHeader);
      String destPath = dest.getPath();
      destPath = destPath.substring(0, destPath.lastIndexOf("/") + 1) + Utils.cleanName(LinkUtils.getItemName(destPath));
      int repoIndex = destPath.indexOf(repoName);
      destPath = normalizePath(repoIndex == -1 ? destPath : destPath.substring(repoIndex + repoName.length() + 1));
      String destNodePath = path(destPath);
      Node destNode = (Node) nodeFinder.getItem(workspaceName(destPath), path(normalizePath(destNodePath)), true);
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
        LOG.warn("Cannot change property of destNode" + destinationHeader, e);
      }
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

  private boolean hasRemoveRight(AccessManager accessManager, Identity identity, Node node) throws RepositoryException {
    return accessManager.hasPermission(((ExtendedNode) node).getACL(), new String[] { PermissionType.REMOVE }, identity);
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
      return new DocumentAccess(workspace,
                                node.getUUID(),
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
   * not put back yet keep the ones the cancel restored.
   */
  private void keepAccess(DocumentAccess access) {
    Session systemSession = null;
    Node node = null;
    boolean checkedOutHere = false;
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
      // After the document's own list: a node that reads its folder's list reads the one just put back
      keepDescendantsAccess(systemSession, access);
      if (mixinChange) {
        node.checkin();
      }
    } catch (RepositoryException | RuntimeException e) {
      if (checkedOutHere) {
        checkInAgain(systemSession, node, e);
      }
      LOG.error("Checkout of document {} cancelled, but its access list could not be kept: check its access", access.uuid(), e);
      throw e instanceof RuntimeException re ? re : new IllegalStateException(e);
    } finally {
      if (systemSession != null) {
        systemSession.logout();
      }
    }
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

  private void keepDescendantsAccess(Session systemSession, DocumentAccess access) throws RepositoryException {
    // The lists are put back first and saved once: a node that reads its
    // folder's list only sees a list changed in this session after a save
    for (Map.Entry<String, Map<String, String[]>> descendant : access.descendantsPermissions().entrySet()) {
      Node child = findNode(systemSession, descendant.getKey());
      if (child == null || descendant.getValue() == null) {
        continue; // the cancel did not bring this node back, or it has no list to put back
      }
      if (!child.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)) {
        child.addMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
      }
      ((ExtendedNode) child).setPermissions(descendant.getValue());
    }
    systemSession.save();
    // Then the lists that are gone are removed, parents first, each removal saved
    for (Map.Entry<String, Map<String, String[]>> descendant : access.descendantsPermissions().entrySet()) {
      Node child = findNode(systemSession, descendant.getKey());
      if (child != null && descendant.getValue() == null && child.isNodeType(NodetypeConstant.EXO_PRIVILEGEABLE)) {
        // Removing the mixin keeps the list in effect: its folder's is set first
        ((ExtendedNode) child).setPermissions(toPermissions(child.getParent()));
        systemSession.save();
        child.removeMixin(NodetypeConstant.EXO_PRIVILEGEABLE);
        systemSession.save();
      }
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
   * Restores the checked-out version, keeping the document's current access
   * list when its space's "Limit Access Management" setting refuses the
   * current user, or when its space keeps its documents inside: the restored
   * version must not give back an access the user may not set, or an entry
   * outside the space.
   */
  private Response uncheckoutKeepingAccessList(String repoName, String repoPath, String lockTokenHeader, String ifHeader) {
    SessionProvider systemSessionProvider = SessionProvider.createSystemProvider();
    try {
      Node storedNode;
      Map<String, List<String>> accessList;
      try {
        Node node = (Node) nodeFinder.getItem(workspaceName(repoPath), path(repoPath), true);
        if (getDocumentSpaceGuard().getAccessListChangeRefusal(node, getCurrentUser(), null) == null) {
          return restoreCheckedOutVersion(repoName, repoPath, lockTokenHeader, ifHeader);
        }
        Session systemSession = systemSessionProvider.getSession(workspaceName(repoPath), repositoryService.getCurrentRepository());
        storedNode = (Node) systemSession.getItem(path(repoPath));
        accessList = getDocumentSpaceGuard().getAccessList(storedNode);
      } catch (PathNotFoundException e) {
        return restoreCheckedOutVersion(repoName, repoPath, lockTokenHeader, ifHeader);
      } catch (Exception e) {
        LOG.warn("Version restore refused on {}: the document's access list could not be read", repoPath, e);
        return Response.status(HTTPStatus.FORBIDDEN).build();
      }
      Response response = restoreCheckedOutVersion(repoName, repoPath, lockTokenHeader, ifHeader);
      try {
        storedNode.refresh(false);
        getDocumentSpaceGuard().restoreAccessList(storedNode, accessList);
      } catch (Exception e) {
        // the version is restored: its access list is not the one the user may set
        LOG.error("Version of {} restored, but its access list could not be put back", repoPath, e);
        return Response.serverError().build();
      }
      return response;
    } finally {
      systemSessionProvider.close();
    }
  }

  /**
   * Restores the checked-out version of a document
   */
  protected Response restoreCheckedOutVersion(String repoName, String repoPath, String lockTokenHeader, String ifHeader) {
    return super.uncheckout(repoName, repoPath, lockTokenHeader, ifHeader);
  }

  private boolean changesAccessList(HierarchicalProperty property) {
    if (property == null) {
      return false;
    }
    for (HierarchicalProperty child : property.getChildren()) {
      QName name = child.getName();
      if (name != null
          && EXO_PERMISSIONS_LOCAL_NAME.equals(name.getLocalPart())
          && (EXO_PREFIX.equals(name.getPrefix()) || StringUtils.contains(name.getNamespaceURI(), EXO_NAMESPACE_HOST))) {
        return true;
      }
      if (changesAccessList(child)) {
        return true;
      }
    }
    return false;
  }

  private String getCurrentUser() {
    ConversationState conversationState = ConversationState.getCurrent();
    return conversationState == null || conversationState.getIdentity() == null ? null
                                                                                : conversationState.getIdentity().getUserId();
  }

  protected DocumentSpaceGuard getDocumentSpaceGuard() {
    return DocumentSpaceGuard.getInstance();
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
