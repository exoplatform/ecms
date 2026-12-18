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
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;

import javax.jcr.Node;
import javax.jcr.Property;
import javax.ws.rs.core.HttpHeaders;
import javax.ws.rs.core.Response;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.services.wcm.core.WCMService;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;

/**
 * An image is read in the caller's session, so every answer of the endpoint
 * that serves it, a not-modified one included, tells a shared cache not to keep
 * it (EXO-95755).
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class RESTImagesRendererServiceCacheControlTest {

  private static final String        WORKSPACE      = "collaboration";

  private static final String        IDENTIFIER     = "image";

  private static final String        DATE_FORMAT    = "EEE, dd MMM yyyy HH:mm:ss z";

  private static final String        IMAGE_PROPERTY = "exo:image";

  @Mock
  private RepositoryService          repositoryService;

  @Mock
  private SessionProviderService     sessionProviderService;

  @Mock
  private SessionProvider            sessionProvider;

  @Mock
  private WCMService                 wcmService;

  @Mock
  private TrashService               trashService;

  private MockedStatic<WCMCoreUtils> wcmCoreUtils;

  private MockedStatic<DocumentSpaceGuard> documentSpaceGuard;

  private RESTImagesRendererService  service;

  @Before
  public void setUp() {
    wcmCoreUtils = mockStatic(WCMCoreUtils.class);
    // No space keeps its documents inside here: the guard deciding it is a mock
    DocumentSpaceGuard guard = mock(DocumentSpaceGuard.class);
    documentSpaceGuard = mockStatic(DocumentSpaceGuard.class,
                                    invocation -> "getInstance".equals(invocation.getMethod().getName()) ? guard
                                                                                                         : invocation.callRealMethod());
    // no node of these tests is in the trash, whatever trash rule the connector applies
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(TrashService.class)).thenReturn(trashService);
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(WCMService.class)).thenReturn(wcmService);
    wcmCoreUtils.when(() -> WCMCoreUtils.isNodeTypeOrFrozenType(any(Node.class), eq(NodetypeConstant.NT_FILE)))
                .thenReturn(true);
    when(sessionProviderService.getSessionProvider(null)).thenReturn(sessionProvider);
    service = new RESTImagesRendererService(repositoryService, sessionProviderService);
  }

  @After
  public void tearDown() {
    documentSpaceGuard.close();
    wcmCoreUtils.close();
  }

  @Test
  public void testTheImageOfAFileAskedForTheFirstTimeIsPrivate() throws Exception {
    Node node = imageFile();
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, IDENTIFIER)).thenReturn(node);

    Response response = service.serveImage("repository", WORKSPACE, IDENTIFIER, "file", null);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertPrivate(response);
    assertNotNull("Last-Modified is kept", response.getMetadata().getFirst("Last-Modified"));
  }

  @Test
  public void testTheImageOfAFileNotModifiedSinceItWasKeptIsPrivate() throws Exception {
    Node node = imageFile();
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, IDENTIFIER)).thenReturn(node);

    Response response = service.serveImage("repository", WORKSPACE, IDENTIFIER, "file", now());

    assertEquals(Response.Status.NOT_MODIFIED.getStatusCode(), response.getStatus());
    assertPrivate(response);
  }

  @Test
  public void testAnImagePropertyAskedForTheFirstTimeIsPrivate() throws Exception {
    Node node = imageProperty();
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, IDENTIFIER)).thenReturn(node);

    Response response = service.serveImage("repository", WORKSPACE, IDENTIFIER, IMAGE_PROPERTY, null);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertPrivate(response);
    assertNotNull("Last-Modified is kept", response.getMetadata().getFirst("Last-Modified"));
  }

  @Test
  public void testAnImagePropertyNotModifiedSinceItWasKeptIsPrivate() throws Exception {
    Node node = imageProperty();
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, IDENTIFIER)).thenReturn(node);

    Response response = service.serveImage("repository", WORKSPACE, IDENTIFIER, IMAGE_PROPERTY, now());

    assertEquals(Response.Status.NOT_MODIFIED.getStatusCode(), response.getStatus());
    assertPrivate(response);
  }

  /**
   * A file node, modified long before the tests run, whose content holds image bytes.
   */
  private Node imageFile() throws Exception {
    Node file = mock(Node.class);
    Node content = mock(Node.class);
    when(file.hasNode("jcr:content")).thenReturn(true);
    when(file.getNode("jcr:content")).thenReturn(content);
    Property lastModified = dateProperty();
    Property mimeType = mock(Property.class);
    when(mimeType.getString()).thenReturn("image/png");
    Property data = streamProperty();
    when(content.hasProperty("jcr:lastModified")).thenReturn(true);
    when(content.getProperty("jcr:lastModified")).thenReturn(lastModified);
    when(content.hasProperty("jcr:mimeType")).thenReturn(true);
    when(content.getProperty("jcr:mimeType")).thenReturn(mimeType);
    when(content.getProperty("jcr:data")).thenReturn(data);
    return file;
  }

  /**
   * A node modified long before the tests run, whose image is stored in a property.
   */
  private Node imageProperty() throws Exception {
    Node node = mock(Node.class);
    Property dateModified = dateProperty();
    Property image = streamProperty();
    when(node.hasNode("jcr:content")).thenReturn(false);
    when(node.hasProperty("exo:dateModified")).thenReturn(true);
    when(node.getProperty("exo:dateModified")).thenReturn(dateModified);
    when(node.getProperty(IMAGE_PROPERTY)).thenReturn(image);
    return node;
  }

  private static Property dateProperty() throws Exception {
    Property property = mock(Property.class);
    Calendar longAgo = new GregorianCalendar(2020, Calendar.JANUARY, 1);
    when(property.getDate()).thenReturn(longAgo);
    return property;
  }

  private static Property streamProperty() throws Exception {
    Property property = mock(Property.class);
    when(property.getStream()).thenReturn(new ByteArrayInputStream(new byte[] { 1, 2, 3 }));
    return property;
  }

  private static String now() {
    return new SimpleDateFormat(DATE_FORMAT).format(new Date());
  }

  private static void assertPrivate(Response response) {
    assertEquals("private", response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL));
  }
}
