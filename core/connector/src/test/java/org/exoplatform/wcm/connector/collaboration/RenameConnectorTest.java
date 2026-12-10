/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <gnu.org/licenses>.
 */
package org.exoplatform.wcm.connector.collaboration;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.HashMap;

import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.Session;
import javax.ws.rs.core.MultivaluedMap;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.services.cms.CmsService;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.rest.impl.ApplicationContextImpl;
import org.exoplatform.services.rest.impl.ContainerRequest;
import org.exoplatform.services.rest.impl.ContainerResponse;
import org.exoplatform.services.rest.impl.EnvironmentContext;
import org.exoplatform.services.rest.impl.InputHeadersMap;
import org.exoplatform.services.rest.impl.MultivaluedMapImpl;
import org.exoplatform.services.rest.impl.ProviderBinder;
import org.exoplatform.services.rest.impl.ProvidersRegistry;
import org.exoplatform.services.rest.impl.RequestDispatcher;
import org.exoplatform.services.rest.impl.RequestHandlerImpl;
import org.exoplatform.services.rest.impl.ResourceBinder;
import org.exoplatform.services.rest.tools.DummyContainerResponseWriter;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;

public class RenameConnectorTest {

  private static final String      RENAME_URI = "/contents/rename/rename?oldPath=collaboration:/docs&newTitle=docs";

  private MockedStatic<WCMCoreUtils> wcmCoreUtils;

  private Session                  session;

  private Node                     node;

  @Before
  public void setUp() throws Exception {
    wcmCoreUtils = mockStatic(WCMCoreUtils.class);
    session = mock(Session.class);
    SessionProvider sessionProvider = mock(SessionProvider.class);
    ManageableRepository repository = mock(ManageableRepository.class);
    wcmCoreUtils.when(WCMCoreUtils::getUserSessionProvider).thenReturn(sessionProvider);
    wcmCoreUtils.when(WCMCoreUtils::getRepository).thenReturn(repository);
    when(sessionProvider.getSession("collaboration", repository)).thenReturn(session);
    CmsService cmsService = mock(CmsService.class);
    when(cmsService.getPreProperties()).thenReturn(new HashMap<>());
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(CmsService.class)).thenReturn(cmsService);
    // a folder named "docs" whose title is another one: only its title is renamed
    Property title = mock(Property.class);
    when(title.getString()).thenReturn("Documents");
    node = mock(Node.class);
    when(node.getName()).thenReturn("docs");
    when(node.hasProperty("exo:title")).thenReturn(true);
    when(node.getProperty("exo:title")).thenReturn(title);
    when(node.isNodeType("mix:referenceable")).thenReturn(true);
    when(node.getUUID()).thenReturn("uuid-1");
    when(node.getSession()).thenReturn(session);
    NodeFinder nodeFinder = mock(NodeFinder.class);
    when(nodeFinder.getItem(session, "/docs", false)).thenReturn(node);
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(NodeFinder.class)).thenReturn(nodeFinder);
  }

  @After
  public void tearDown() {
    wcmCoreUtils.close();
  }

  /**
   * The write is served by a POST that declares a JSON body only, through the
   * REST engine that routes the request: a GET is a 405 and renames nothing.
   */
  @Test
  public void renameRefusesAGetAndRenamesNothing() throws Exception {
    ContainerResponse response = dispatch("GET", null);

    assertEquals(405, response.getStatus());
    verify(node, never()).setProperty(anyString(), anyString());
    verify(session, never()).save();
  }

  /**
   * A POST whose Content-Type is not JSON answers 415 and renames nothing.
   */
  @Test
  public void renameRefusesAPostThatIsNotJsonAndRenamesNothing() throws Exception {
    for (String contentType : new String[] { "application/x-www-form-urlencoded", "multipart/form-data; boundary=x",
        "text/plain" }) {
      ContainerResponse response = dispatch("POST", contentType);

      assertEquals(contentType, 415, response.getStatus());
    }
    verify(node, never()).setProperty(anyString(), anyString());
    verify(session, never()).save();
  }

  /**
   * The REST engine routes a request that declares no content type to the
   * method whatever it consumes, so the method refuses it itself.
   */
  @Test
  public void renameRefusesAPostWithNoContentTypeAndRenamesNothing() throws Exception {
    ContainerResponse response = dispatch("POST", null);

    assertEquals(415, response.getStatus());
    verify(node, never()).setProperty(anyString(), anyString());
    verify(session, never()).save();
  }

  @Test
  public void renameRenamesTheFolderForAJsonPost() throws Exception {
    ContainerResponse response = dispatch("POST", "application/json");

    assertEquals(200, response.getStatus());
    assertEquals("uuid-1", response.getEntity());
    verify(node).setProperty("exo:title", "docs");
    verify(session).save();
  }

  /**
   * Routes the request to the resource the way the REST engine does for a
   * deployed one.
   */
  private ContainerResponse dispatch(String method, String contentType) throws Exception {
    ProviderBinder previousProviders = ProviderBinder.getInstance();
    ProviderBinder.setInstance(new ProviderBinder());
    try {
      ResourceBinder binder = new ResourceBinder(mock(ExoContainerContext.class));
      binder.addResource(new RenameConnector(), null);
      RequestHandlerImpl requestHandler = new RequestHandlerImpl(new RequestDispatcher(binder, new ProvidersRegistry()), null);
      MultivaluedMap<String, String> headers = new MultivaluedMapImpl();
      if (contentType != null) {
        headers.add("Content-Type", contentType);
      }
      ContainerRequest request = new ContainerRequest(method, new URI(RENAME_URI), new URI(""), null, new InputHeadersMap(headers));
      ContainerResponse response = new ContainerResponse(new DummyContainerResponseWriter());
      EnvironmentContext.setCurrent(new EnvironmentContext());
      requestHandler.handleRequest(request, response);
      return response;
    } finally {
      EnvironmentContext.setCurrent(null);
      ApplicationContextImpl.setCurrent(null);
      ProviderBinder.setInstance(previousProviders);
    }
  }

}
