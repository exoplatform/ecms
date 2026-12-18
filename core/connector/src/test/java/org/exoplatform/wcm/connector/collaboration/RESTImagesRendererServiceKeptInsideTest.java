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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.List;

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
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.services.wcm.core.WCMService;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.social.core.space.model.Space;

import io.meeds.social.space.security.SpaceSecurityAudit;

/**
 * Under "Keep documents inside the space", the image route serves a node of
 * such a space only when its stored type is an image, whatever the param, and
 * decides it before any conditional answer; every answer on such a node carries
 * Cache-Control: no-store (EXO-93225, row #22, D-18, TR-S10).
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class RESTImagesRendererServiceKeptInsideTest {

  private static final String               WORKSPACE   = "collaboration";

  private static final String               IDENTIFIER  = "document";

  private static final String               DATE_FORMAT = "EEE, dd MMM yyyy HH:mm:ss z";

  private static final String               NO_STORE    = "private, no-store";

  private static final Identity             ADMINISTRATOR = new Identity("root",
                                                                         List.of(new MembershipEntry("/platform/administrators",
                                                                                                     "*")));

  @Mock
  private RepositoryService                 repositoryService;

  @Mock
  private SessionProviderService            sessionProviderService;

  @Mock
  private SessionProvider                   sessionProvider;

  @Mock
  private WCMService                        wcmService;

  @Mock
  private TrashService                      trashService;

  @Mock
  private DocumentSpaceGuard                guard;

  private MockedStatic<WCMCoreUtils>        wcmCoreUtils;

  private MockedStatic<DocumentSpaceGuard>  documentSpaceGuard;

  private MockedStatic<SpaceSecurityAudit>  audit;

  private RESTImagesRendererService         service;

  private Space                             space;

  @Before
  public void setUp() {
    wcmCoreUtils = mockStatic(WCMCoreUtils.class);
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(TrashService.class)).thenReturn(trashService);
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(WCMService.class)).thenReturn(wcmService);
    wcmCoreUtils.when(() -> WCMCoreUtils.isNodeTypeOrFrozenType(any(Node.class), eq(NodetypeConstant.NT_FILE)))
                .thenAnswer(invocation -> ((Node) invocation.getArgument(0)).isNodeType(NodetypeConstant.NT_FILE));
    documentSpaceGuard = mockStatic(DocumentSpaceGuard.class,
                                    invocation -> "getInstance".equals(invocation.getMethod().getName()) ? guard
                                                                                                         : invocation.callRealMethod());
    audit = mockStatic(SpaceSecurityAudit.class);
    when(sessionProviderService.getSessionProvider(null)).thenReturn(sessionProvider);
    space = new Space();
    space.setId(5L);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));
    service = new RESTImagesRendererService(repositoryService, sessionProviderService);
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
    audit.close();
    documentSpaceGuard.close();
    wcmCoreUtils.close();
  }

  @Test
  public void testAnImageOfASpaceKeepingItsDocumentsInsideIsServedNoStore() throws Exception {
    keptInside(file("image/png"));

    Response response = service.serveImage("repository", WORKSPACE, IDENTIFIER, "file", null);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertEquals(NO_STORE, response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL));
    assertEquals("image/png", response.getMetadata().getFirst(HttpHeaders.CONTENT_TYPE).toString());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(anyLong(), any(), any(), any(), any()), never());
  }

  @Test
  public void testANotModifiedImageOfASpaceKeepingItsDocumentsInsideIsNoStore() throws Exception {
    keptInside(file("image/png"));

    Response response = service.serveImage("repository", WORKSPACE, IDENTIFIER, "file", now());

    assertEquals(Response.Status.NOT_MODIFIED.getStatusCode(), response.getStatus());
    assertEquals(NO_STORE, response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL));
  }

  /**
   * A document that is not an image is refused, whatever the param asks of it,
   * a conditional request included, before any read of its content; nobody
   * is exempt, a platform administrator included. Mutants:
   * the filter removed, run on the file branch only, or after the conditional
   * answer (a 304 then).
   */
  @Test
  public void testADocumentOfASpaceKeepingItsDocumentsInsideIsRefusedWhateverTheParam() throws Exception {
    Node document = keptInside(file("application/vnd.openxmlformats-officedocument.wordprocessingml.document"));

    for (Identity identity : List.of(new Identity("mary"), ADMINISTRATOR)) {
      ConversationState.setCurrent(new ConversationState(identity));
      for (String param : new String[] { "file", "jcr:content/jcr:data", "exo:title" }) {
        for (String ifModifiedSince : new String[] { null, now() }) {
          Response response = service.serveImage("repository", WORKSPACE, IDENTIFIER, param, ifModifiedSince);

          assertEquals(param, Response.Status.FORBIDDEN.getStatusCode(), response.getStatus());
          assertEquals(param, DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD, response.getEntity());
          assertEquals(param, NO_STORE, response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL));
        }
      }
      audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "document-id", "download", identity.getUserId(), "viewer"),
                   times(6));
    }
    verify(document.getNode("jcr:content"), never()).getProperty("jcr:data");
  }

  /**
   * A node of such a space that stores no type, an image in a property of a
   * non-file node, is refused too
   */
  @Test
  public void testANodeOfASpaceKeepingItsDocumentsInsideThatStoresNoTypeIsRefused() throws Exception {
    Node node = mock(Node.class);
    Property image = streamProperty();
    when(node.getProperty("exo:image")).thenReturn(image);
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, IDENTIFIER)).thenReturn(node);
    keptInside(node);

    Response response = service.serveImage("repository", WORKSPACE, IDENTIFIER, "exo:image", null);

    assertEquals(Response.Status.FORBIDDEN.getStatusCode(), response.getStatus());
  }

  @Test
  public void testADocumentOfASpaceThatDoesNotKeepItsDocumentsInsideIsServedAsBefore() throws Exception {
    file("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(guard.getKeptInsideSpace(any(), anyMap())).thenReturn(null);

    Response response = service.serveImage("repository", WORKSPACE, IDENTIFIER, "file", null);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertEquals("private", response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL));
  }

  /**
   * Marks the node as a document of a space keeping its documents inside, as
   * the guard decides it, with the refusal the guard builds for it
   */
  private Node keptInside(Node node) throws Exception {
    when(guard.getKeptInsideSpace(eq(node), anyMap())).thenReturn(space);
    when(guard.newDownloadRefusal(space, node, DocumentSpaceGuard.DOWNLOAD_ACTION))
                                                                                .thenAnswer(invocation -> new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD,
                                                                                                                                             5L,
                                                                                                                                             "document-id",
                                                                                                                                             DocumentSpaceGuard.DOWNLOAD_ACTION));
    return node;
  }

  /**
   * An nt:file the route is asked for, modified long before the tests run,
   * whose content stores the given type
   */
  private Node file(String mimeType) throws Exception {
    Node file = mock(Node.class);
    Node content = mock(Node.class);
    when(file.isNodeType(NodetypeConstant.NT_FILE)).thenReturn(true);
    when(file.hasNode("jcr:content")).thenReturn(true);
    when(file.getNode("jcr:content")).thenReturn(content);
    Property type = mock(Property.class);
    when(type.getString()).thenReturn(mimeType);
    when(content.hasProperty("jcr:mimeType")).thenReturn(true);
    when(content.getProperty("jcr:mimeType")).thenReturn(type);
    Property lastModified = mock(Property.class);
    when(lastModified.getDate()).thenReturn(new GregorianCalendar(2020, Calendar.JANUARY, 1));
    when(content.hasProperty("jcr:lastModified")).thenReturn(true);
    when(content.getProperty("jcr:lastModified")).thenReturn(lastModified);
    Property data = streamProperty();
    when(content.getProperty("jcr:data")).thenReturn(data);
    when(wcmService.getReferencedContent(sessionProvider, WORKSPACE, IDENTIFIER)).thenReturn(file);
    return file;
  }

  private static Property streamProperty() throws Exception {
    Property property = mock(Property.class);
    when(property.getStream()).thenReturn(new ByteArrayInputStream(new byte[] { 1, 2, 3 }));
    return property;
  }

  private static String now() {
    return new SimpleDateFormat(DATE_FORMAT).format(new Date());
  }
}
