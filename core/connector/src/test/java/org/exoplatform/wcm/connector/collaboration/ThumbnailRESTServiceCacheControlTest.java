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
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.withSettings;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.concurrent.Callable;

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

import org.exoplatform.container.component.ComponentPlugin;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.cms.thumbnail.ThumbnailPlugin;
import org.exoplatform.services.cms.thumbnail.ThumbnailService;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.impl.core.NodeImpl;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.social.core.space.model.Space;

import io.meeds.social.space.security.SpaceSecurityAudit;

/**
 * A thumbnail is read in the caller's session, so every 200 and 304 answer of
 * every thumbnail route tells a shared cache not to keep it (EXO-95755).
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class ThumbnailRESTServiceCacheControlTest {

  private static final String                  WORKSPACE     = "collaboration";

  private static final String                  PATH          = "folder/image.png";

  private static final String                  IDENTIFIER    = "image-id";

  private static final String                  MIME_TYPE     = "image/png";

  private static final String                  DATE_FORMAT   = "EEE, dd MMM yyyy HH:mm:ss z";

  @Mock
  private RepositoryService                    repositoryService;

  @Mock
  private ThumbnailService                     thumbnailService;

  @Mock
  private NodeFinder                           nodeFinder;

  @Mock
  private LinkManager                          linkManager;

  @Mock
  private SessionProvider                      sessionProvider;

  @Mock
  private ManageableRepository                 repository;

  @Mock
  private ExtendedSession                      session;

  @Mock
  private NodeImpl                             image;

  @Mock
  private NodeImpl                             parent;

  @Mock
  private Node                                 thumbnailFolder;

  @Mock
  private Node                                 thumbnailNode;

  @Mock
  private Node                                 content;

  @Mock
  private TrashService                         trashService;

  private MockedStatic<WCMCoreUtils>           wcmCoreUtils;

  private MockedStatic<DocumentSpaceGuard> documentSpaceGuard;

  private DocumentSpaceGuard                   guard;

  private MockedStatic<SessionProviderService> sessionProviderService;

  private ThumbnailRESTService                 service;

  @Before
  public void setUp() throws Exception {
    wcmCoreUtils = mockStatic(WCMCoreUtils.class);
    // No space keeps its documents inside here: the guard deciding it is a mock
    guard = mock(DocumentSpaceGuard.class);
    documentSpaceGuard = mockStatic(DocumentSpaceGuard.class,
                                    invocation -> "getInstance".equals(invocation.getMethod().getName()) ? guard
                                                                                                         : invocation.callRealMethod());
    // no node of these tests is in the trash, whatever trash rule the connector applies
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(TrashService.class)).thenReturn(trashService);
    wcmCoreUtils.when(WCMCoreUtils::getUserSessionProvider).thenReturn(sessionProvider);
    sessionProviderService = mockStatic(SessionProviderService.class);
    sessionProviderService.when(SessionProviderService::getRepository).thenReturn(repository);
    when(sessionProvider.getSession(WORKSPACE, repository)).thenReturn(session);
    when(nodeFinder.getItem(session, "/" + PATH)).thenReturn(image);
    when(session.getNodeByIdentifier(IDENTIFIER)).thenReturn(image);
    when(thumbnailService.isEnableThumbnail()).thenReturn(true);

    // the thumbnail of the image is stored next to it, holding every size
    when(image.getIdentifier()).thenReturn(IDENTIFIER);
    when(image.getParent()).thenReturn(parent);
    when(parent.hasNode(ThumbnailService.EXO_THUMBNAILS_FOLDER)).thenReturn(true);
    when(parent.getNode(ThumbnailService.EXO_THUMBNAILS_FOLDER)).thenReturn(thumbnailFolder);
    when(thumbnailFolder.hasNode(IDENTIFIER)).thenReturn(true);
    when(thumbnailFolder.getNode(IDENTIFIER)).thenReturn(thumbnailNode);
    when(thumbnailNode.hasProperty(anyString())).thenReturn(true);
    when(thumbnailNode.getProperty(anyString())).thenAnswer(invocation -> streamProperty());

    service = new ThumbnailRESTService(repositoryService, thumbnailService, nodeFinder, linkManager);
  }

  @After
  public void tearDown() {
    sessionProviderService.close();
    documentSpaceGuard.close();
    wcmCoreUtils.close();
  }

  @Test
  public void testAThumbnailOfAFileHandledByAPluginIsPrivate() throws Exception {
    imageIsAFileHandledByAPlugin();

    Response response = service.getThumbnailImage("repository", WORKSPACE, PATH, null);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertPrivate(response);
    assertNotNull("Last-Modified is kept", response.getMetadata().getFirst("Last-Modified"));
  }

  @Test
  public void testAThumbnailOfAFileHandledByAPluginNotModifiedSinceItWasKeptIsPrivate() throws Exception {
    imageIsAFileHandledByAPlugin();
    thumbnailNodeWasModifiedLongAgo(ThumbnailService.THUMBNAIL_LAST_MODIFIED);

    Response response = service.getThumbnailImage("repository", WORKSPACE, PATH, now());

    assertEquals(Response.Status.NOT_MODIFIED.getStatusCode(), response.getStatus());
    assertPrivate(response);
  }

  @Test
  public void testAThumbnailOfAnImageNoPluginHandlesIsPrivate() throws Exception {
    Response response = service.getThumbnailImage("repository", WORKSPACE, PATH, null);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertPrivate(response);
    assertNotNull("Last-Modified is kept", response.getMetadata().getFirst("Last-Modified"));
  }

  @Test
  public void testAThumbnailOfAnImageNoPluginHandlesNotModifiedSinceItWasKeptIsPrivate() throws Exception {
    thumbnailNodeWasModifiedLongAgo("exo:dateModified");

    Response response = service.getThumbnailImage("repository", WORKSPACE, PATH, now());

    assertEquals(Response.Status.NOT_MODIFIED.getStatusCode(), response.getStatus());
    assertPrivate(response);
  }

  @Test
  public void testAnImageWithNoThumbnailYetAnswersEmptyAndPrivate() throws Exception {
    when(parent.hasNode(ThumbnailService.EXO_THUMBNAILS_FOLDER)).thenReturn(false);

    Response response = service.getThumbnailImage("repository", WORKSPACE, PATH, null);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertPrivate(response);
  }

  @Test
  public void testTheAnswerWhenThumbnailsAreDisabledIsPrivate() throws Exception {
    when(thumbnailService.isEnableThumbnail()).thenReturn(false);

    Response response = service.getThumbnailImage("repository", WORKSPACE, PATH, null);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertPrivate(response);
  }

  @Test
  public void testEveryThumbnailRouteAnswersPrivate() throws Exception {
    imageIsAFileHandledByAPlugin();
    List<Callable<Response>> routes = List.of(
        () -> service.getThumbnailImage("repository", WORKSPACE, PATH, null),
        () -> service.getCoverImage("repository", WORKSPACE, PATH, null),
        () -> service.getLargeImage("repository", WORKSPACE, PATH, null),
        () -> service.getSmallImage("repository", WORKSPACE, PATH, null),
        () -> service.getCustomImage("128x128", "repository", WORKSPACE, PATH, null),
        () -> service.getCustomImage("128x128", WORKSPACE, IDENTIFIER, null));

    for (int i = 0; i < routes.size(); i++) {
      Response response = routes.get(i).call();

      assertEquals("route " + i, Response.Status.OK.getStatusCode(), response.getStatus());
      assertEquals("route " + i, "private", response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL));
    }
  }

  @Test
  public void testTheOriginalImageIsPrivate() throws Exception {
    imageIsAFileHandledByAPlugin();

    Response response = service.getOriginImage("repository", WORKSPACE, PATH, null);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertPrivate(response);
    assertNotNull("Last-Modified is kept", response.getMetadata().getFirst("Last-Modified"));
  }

  @Test
  public void testTheOriginalImageNotModifiedSinceItWasKeptIsPrivate() throws Exception {
    imageIsAFileHandledByAPlugin();

    Response response = service.getOriginImage("repository", WORKSPACE, PATH, now());

    assertEquals(Response.Status.NOT_MODIFIED.getStatusCode(), response.getStatus());
    assertPrivate(response);
  }

  @Test
  public void testTheOriginalOfANodeThatIsNoImageFileAnswersEmptyAndPrivate() throws Exception {
    Response response = service.getOriginImage("repository", WORKSPACE, PATH, null);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertPrivate(response);
  }

  @Test
  public void testTheOriginalAnswerWhenThumbnailsAreDisabledIsPrivate() throws Exception {
    when(thumbnailService.isEnableThumbnail()).thenReturn(false);

    Response response = service.getOriginImage("repository", WORKSPACE, PATH, null);

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertPrivate(response);
  }

  /**
   * Under "Keep documents inside the space", the original of an image of such a
   * space is served, and every answer, a 304 included, carries no-store
   * (EXO-93225, row #22, TR-S10). Mutant: the cache directive left private.
   */
  @Test
  public void testTheOriginalImageOfASpaceKeepingItsDocumentsInsideIsNoStore() throws Exception {
    imageIsAFileHandledByAPlugin();
    keptInside();

    Response response = service.getOriginImage("repository", WORKSPACE, PATH, null);
    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertEquals("private, no-store", response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL));

    response = service.getOriginImage("repository", WORKSPACE, PATH, now());
    assertEquals(Response.Status.NOT_MODIFIED.getStatusCode(), response.getStatus());
    assertEquals("private, no-store", response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL));
  }

  /**
   * Under "Keep documents inside the space", the original of a PDF of such a
   * space, which a thumbnail plugin handles, is refused, a conditional request
   * included, logged with the viewer channel, nobody exempt, a platform
   * administrator included; it is served once the space no
   * longer keeps its documents inside. Mutants: the filter removed, or run
   * after the conditional answer (a 304 then).
   */
  @Test
  public void testTheOriginalOfAPdfOfASpaceKeepingItsDocumentsInsideIsRefused() throws Exception {
    imageIsAFileHandledByAPlugin("application/pdf");
    keptInside();
    Identity administrator = new Identity("root", List.of(new MembershipEntry("/platform/administrators", "*")));
    try (MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      for (Identity identity : List.of(new Identity("mary"), administrator)) {
        ConversationState.setCurrent(new ConversationState(identity));
        for (String ifModifiedSince : new String[] { null, now() }) {
          Response response = service.getOriginImage("repository", WORKSPACE, PATH, ifModifiedSince);

          assertEquals(Response.Status.FORBIDDEN.getStatusCode(), response.getStatus());
          assertEquals(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD, response.getEntity());
          assertEquals("private, no-store", response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL));
        }
        audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, IDENTIFIER, "download", identity.getUserId(), "viewer"),
                     times(2));
      }
    } finally {
      ConversationState.setCurrent(null);
    }

    when(guard.getKeptInsideSpace(any(), anyMap())).thenReturn(null);
    Response response = service.getOriginImage("repository", WORKSPACE, PATH, null);
    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertPrivate(response);
  }

  /** The image lies in a space that keeps its documents inside, as the guard decides it */
  private void keptInside() throws Exception {
    Space space = new Space();
    space.setId(5L);
    when(guard.getKeptInsideSpace(eq(image), anyMap())).thenReturn(space);
    when(guard.newDownloadRefusal(space, image, DocumentSpaceGuard.DOWNLOAD_ACTION))
        .thenAnswer(invocation -> new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD,
                                                                         5L,
                                                                         IDENTIFIER,
                                                                         DocumentSpaceGuard.DOWNLOAD_ACTION));
  }

  private void imageIsAFileHandledByAPlugin() throws Exception {
    imageIsAFileHandledByAPlugin(MIME_TYPE);
  }

  /**
   * The image is an nt:file, modified long before the tests run, whose mime
   * type a thumbnail plugin handles.
   */
  private void imageIsAFileHandledByAPlugin(String storedType) throws Exception {
    when(image.isNodeType("nt:file")).thenReturn(true);
    when(image.hasNode("jcr:content")).thenReturn(true);
    when(image.getNode("jcr:content")).thenReturn(content);
    Property mimeType = mock(Property.class);
    when(mimeType.getString()).thenReturn(storedType);
    when(content.hasProperty("jcr:mimeType")).thenReturn(true);
    when(content.getProperty("jcr:mimeType")).thenReturn(mimeType);
    when(content.getProperty("jcr:data")).thenAnswer(invocation -> streamProperty());
    Property lastModified = longAgo();
    when(content.getProperty("jcr:lastModified")).thenReturn(lastModified);
    ThumbnailPlugin plugin = mock(ThumbnailPlugin.class, withSettings().extraInterfaces(ComponentPlugin.class));
    when(plugin.getMimeTypes()).thenReturn(List.of(storedType));
    when(thumbnailService.getComponentPlugins()).thenReturn(List.of((ComponentPlugin) plugin));
  }

  private void thumbnailNodeWasModifiedLongAgo(String property) throws Exception {
    Property modifiedLongAgo = longAgo();
    when(thumbnailNode.getProperty(property)).thenReturn(modifiedLongAgo);
  }

  private static Property longAgo() throws Exception {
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
