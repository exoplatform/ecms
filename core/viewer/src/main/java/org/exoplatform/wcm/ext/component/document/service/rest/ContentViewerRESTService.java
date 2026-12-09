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
package org.exoplatform.wcm.ext.component.document.service.rest;

import java.io.StringWriter;
import java.io.Writer;
import java.util.Locale;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.core.CacheControl;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.Response;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.groovyscript.text.BindingContext;
import org.exoplatform.portal.application.PortalApplication;
import org.exoplatform.portal.application.PortalRequestContext;
import org.exoplatform.portal.webui.workspace.UIPortalApplication;
import org.exoplatform.resolver.ApplicationResourceResolver;
import org.exoplatform.resolver.ResourceResolver;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.cms.impl.Utils;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.rest.resource.ResourceContainer;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.social.plugin.doc.UIDocViewer;
import org.exoplatform.web.ControllerContext;
import org.exoplatform.web.WebAppController;
import org.exoplatform.webui.application.WebuiRequestContext;
import org.exoplatform.webui.core.UIComponent;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 *
 */
@Path("/contentviewer")
public class ContentViewerRESTService implements ResourceContainer {

  private static final Log LOG = ExoLogger.getLogger(ContentViewerRESTService.class.getName());

  private WebAppController webAppController;

  private RepositoryService repositoryService;

  public ContentViewerRESTService(WebAppController webAppController, RepositoryService repositoryService) throws Exception {
    this.webAppController = webAppController;
    this.repositoryService = repositoryService;
  }

  /**
   * Returns a pdf file for a PDF document.
   *
   * @param repoName The repository name.
   * @param workspaceName   The workspace name.
   * @param uuid     The identifier of the document.
   * @return Response inputstream.
   * @throws Exception The exception
   * @anchor PDFViewerRESTService.getPDFFile
   */
  @GET
  @Path("/{repoName}/{workspaceName}/{uuid}/")
    public Response getContent(@Context HttpServletRequest request,
                               @Context HttpServletResponse response,
                             @PathParam("repoName") String repoName,
                             @PathParam("workspaceName") String workspaceName,
                             @PathParam("uuid") String uuid) throws Exception {
    String content = null;
    ConversationState conversationState = ConversationState.getCurrent();
    if (conversationState == null || conversationState.getIdentity() == null) {
      return Response.status(Response.Status.UNAUTHORIZED).cacheControl(noStore()).build();
    }
    // The node is read as the caller, so a document they cannot read is never rendered
    SessionProvider sessionProvider = new SessionProvider(new ConversationState(conversationState.getIdentity()));
    try {
      ManageableRepository repository = repositoryService.getCurrentRepository();
      ExtendedSession session = (ExtendedSession) sessionProvider.getSession(workspaceName, repository);
      Node contentNode = session.getNodeByIdentifier(uuid);
      refuseNodeInTheTrash(contentNode, conversationState, uuid);

      if(contentNode != null && contentNode.isNodeType(NodetypeConstant.EXO_SYMLINK)) {
        // The target is read through the same session provider, as the caller
        String targetWorkspace = contentNode.getProperty(NodetypeConstant.EXO_WORKSPACE).getString();
        String targetUuid = contentNode.getProperty(NodetypeConstant.EXO_UUID).getString();
        contentNode = sessionProvider.getSession(targetWorkspace, repository).getNodeByUUID(targetUuid);
        refuseNodeInTheTrash(contentNode, conversationState, uuid);
      }

      StringWriter writer = new StringWriter();

      UIDocViewer uiDocViewer = new UIDocViewer();
      uiDocViewer.docPath = contentNode.getPath();
      uiDocViewer.repository = repository.getConfiguration().getName();
      uiDocViewer.workspace = workspaceName;
      uiDocViewer.setOriginalNode(contentNode);
      uiDocViewer.setNode(contentNode);

      ControllerContext controllerContext = new ControllerContext(webAppController, webAppController.getRouter(), request, response, null);
      PortalApplication application = webAppController.getApplication(PortalApplication.PORTAL_APPLICATION_ID);
      PortalRequestContext requestContext = new PortalRequestContext(application, controllerContext, org.exoplatform.portal.mop.SiteType.PORTAL.toString(), "", "", null);
      WebuiRequestContext.setCurrentInstance(requestContext);
      UIPortalApplication uiApplication = new UIPortalApplication();
      requestContext.setUIApplication(uiApplication);
      requestContext.setWriter(writer);

      uiDocViewer.processRender(requestContext);

      content = writer.toString();

    } catch (AccessDeniedException | ItemNotFoundException e) {
      LOG.debug("Document {} not found or not readable by the current user", uuid, e);
      return Response.status(IdentityConstants.ANONIM.equals(conversationState.getIdentity().getUserId()) ? Response.Status.UNAUTHORIZED
                                                                                                         : Response.Status.NOT_FOUND)
                     .cacheControl(noStore())
                     .build();
    } catch (Exception e) {
      LOG.error("Cannot render content of document " + repoName + "/" + workspaceName + "/" + uuid, e);
    } finally {
      sessionProvider.close();
    }

    return Response.ok(content).cacheControl(noStore()).build();
  }

  /**
   * A node in the trash is answered as one the caller cannot read, but to a
   * platform administrator, and so is a node that can't be tested.
   */
  private static void refuseNodeInTheTrash(Node node,
                                           ConversationState conversationState,
                                           String uuid) throws ItemNotFoundException {
    if (node == null) {
      return;
    }
    boolean hidden;
    try {
      hidden = Utils.isHiddenInTrash(node, conversationState.getIdentity());
    } catch (RepositoryException e) {
      throw new ItemNotFoundException(uuid, e);
    }
    if (hidden) {
      throw new ItemNotFoundException(uuid);
    }
  }

  private static CacheControl noStore() {
    CacheControl cacheControl = new CacheControl();
    cacheControl.setPrivate(true);
    cacheControl.setNoStore(true);
    return cacheControl;
  }

  public void processRender(String template, UIComponent uiComponent,  Writer writer) throws Exception {
    if(template == null) {
      throw new IllegalStateException();
    } else {
      ExoContainer container = ExoContainerContext.getCurrentContainer();
      ResourceResolver resolver = new ApplicationResourceResolver();
      BindingContext bcontext = new BindingContext(resolver, writer);
      bcontext.put("_ctx", bcontext);
      bcontext.put("uicomponent", uiComponent);
      bcontext.put(uiComponent.getUIComponentName(), uiComponent);
      bcontext.put("locale", new Locale("en"));
      org.exoplatform.groovyscript.text.TemplateService service = container.getComponentInstanceOfType(org.exoplatform.groovyscript.text.TemplateService.class);
      service.merge(template, bcontext);
    }
  }

}
