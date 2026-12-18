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
package org.exoplatform.wcm.connector.viewer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.InputStream;
import java.io.Serializable;
import java.util.List;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.ws.rs.core.CacheControl;
import javax.ws.rs.core.HttpHeaders;
import javax.ws.rs.core.Response;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.impl.Utils;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.pdfviewer.PDFViewerService;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.social.core.space.model.Space;

import io.meeds.social.space.security.SpaceSecurityAudit;

@RunWith(MockitoJUnitRunner.Silent.class)
public class PDFViewerRESTServiceTest {

  private static final String         WORKSPACE = "collaboration";

  @Mock
  private RepositoryService           repositoryService;

  @Mock
  private ManageableRepository        repository;

  @Mock
  private ExtendedSession             session;

  @Mock
  private CacheService                cacheService;

  @Mock
  private ExoCache<Serializable, Object> pdfCache;

  @Mock
  private TrashService                trashService;

  private MockedStatic<WCMCoreUtils>  wcmCoreUtils;

  private MockedStatic<DocumentSpaceGuard> documentSpaceGuard;

  private DocumentSpaceGuard          guard;

  private PDFViewerRESTService        pdfViewerRESTService;

  @Before
  public void setUp() throws Exception {
    wcmCoreUtils = mockStatic(WCMCoreUtils.class);
    // No space keeps its documents inside here: the guard deciding it is a mock
    guard = mock(DocumentSpaceGuard.class);
    documentSpaceGuard = mockStatic(DocumentSpaceGuard.class,
                                    invocation -> "getInstance".equals(invocation.getMethod().getName()) ? guard
                                                                                                         : invocation.callRealMethod());
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(PDFViewerService.class)).thenReturn(null);
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(TrashService.class)).thenReturn(trashService);
    when(cacheService.getCacheInstance(anyString())).thenReturn(pdfCache);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    RepositoryEntry repositoryEntry = mock(RepositoryEntry.class);
    when(repositoryEntry.getDefaultWorkspaceName()).thenReturn(WORKSPACE);
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(repository.login(WORKSPACE)).thenReturn(session);
    pdfViewerRESTService = new PDFViewerRESTService(repositoryService, cacheService);
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
    documentSpaceGuard.close();
    wcmCoreUtils.close();
  }

  @Test
  public void testAPageIsNotRenderedForAUserWhoCannotReadTheDocument() throws Exception {
    when(session.getNodeByUUID("uuid")).thenThrow(new AccessDeniedException());
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = pdfViewerRESTService.getCoverImage("repository", WORKSPACE, "uuid", "1", "0", "1.0");

    assertNoStore(response);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    verify(repository, never()).getSystemSession(any());
    verify(session).logout();
  }

  @Test
  public void testAPageOfAMissingDocumentIsNotFound() throws Exception {
    when(session.getNodeByUUID("uuid")).thenThrow(new ItemNotFoundException());
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = pdfViewerRESTService.getCoverImage("repository", WORKSPACE, "uuid", "1", "0", "1.0");

    assertNoStore(response);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
  }

  @Test
  public void testAnAnonymousCallerIsAskedToSignIn() throws Exception {
    when(session.getNodeByUUID("uuid")).thenThrow(new AccessDeniedException());
    ConversationState.setCurrent(new ConversationState(new Identity(IdentityConstants.ANONIM)));

    Response response = pdfViewerRESTService.getCoverImage("repository", WORKSPACE, "uuid", "1", "0", "1.0");

    assertNoStore(response);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    verify(repository, never()).getSystemSession(any());
  }

  @Test
  public void testACallWithoutIdentityIsRefused() throws Exception {
    Response response = pdfViewerRESTService.getCoverImage("repository", WORKSPACE, "uuid", "1", "0", "1.0");

    assertNoStore(response);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    verify(repository, never()).getSystemSession(any());
    verify(repository, never()).login(any(String.class));
  }

  @Test
  public void testAReadablePageIsPrivateButNotNoStore() throws Exception {
    File page = File.createTempFile("pdfviewer-page", ".png");
    page.deleteOnExit();
    when(pdfCache.get(any())).thenReturn(page.getPath());
    when(session.getNodeByUUID("uuid")).thenReturn(mock(Node.class));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = pdfViewerRESTService.getCoverImage("repository", WORKSPACE, "uuid", "1", "0", "1.0");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    CacheControl cacheControl = (CacheControl) response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL);
    assertTrue(cacheControl.isPrivate());
    assertFalse(cacheControl.isNoStore());
    verify(session).logout();
    ((InputStream) response.getEntity()).close();
  }

  @Test
  public void testThePdfFileIsNotFoundForAUserWhoCannotReadTheDocument() throws Exception {
    when(session.getNodeByUUID("uuid")).thenThrow(new AccessDeniedException());
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = pdfViewerRESTService.getPDFFile("repository", WORKSPACE, "uuid");

    assertNoStore(response);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    verify(session).logout();
  }

  @Test
  public void testThePdfFileOfAMissingDocumentIsNotFound() throws Exception {
    when(session.getNodeByUUID("uuid")).thenThrow(new ItemNotFoundException());
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = pdfViewerRESTService.getPDFFile("repository", WORKSPACE, "uuid");

    assertNoStore(response);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertEquals("Document not found", response.getEntity());
    verify(session).logout();
  }

  @Test
  public void testAReadablePdfFileIsPrivateButNotNoStore() throws Exception {
    File pdf = File.createTempFile("pdfviewer-file", ".pdf");
    pdf.deleteOnExit();
    Node node = mock(Node.class);
    when(session.getNodeByUUID("uuid")).thenReturn(node);
    PDFViewerRESTService service = spy(pdfViewerRESTService);
    doReturn(pdf).when(service).getPDFDocumentFile(node, "repository");
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    try (MockedStatic<Utils> utils = mockStatic(Utils.class)) {
      utils.when(() -> Utils.getTitle(node)).thenReturn("document.pdf");
      Response response = service.getPDFFile("repository", WORKSPACE, "uuid");

      assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
      CacheControl cacheControl = (CacheControl) response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL);
      assertTrue(cacheControl.isPrivate());
      assertFalse(cacheControl.isNoStore());
      verify(session).logout();
      ((InputStream) response.getEntity()).close();
    }
  }

  @Test
  public void testThePdfFileAnswersAFixedTextWhenItCannotBeRead() throws Exception {
    Node node = mock(Node.class);
    when(session.getNodeByUUID("uuid")).thenReturn(node);
    PDFViewerRESTService service = spy(pdfViewerRESTService);
    doThrow(new IllegalStateException("/internal/path")).when(service).getPDFDocumentFile(node, "repository");
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = service.getPDFFile("repository", WORKSPACE, "uuid");

    assertEquals(Response.Status.INTERNAL_SERVER_ERROR.getStatusCode(), response.getStatus());
    assertEquals("Cannot read the document", response.getEntity());
    assertNoStore(response);
    verify(session).logout();
  }

  @Test
  public void testThePdfFileIsRefusedWithoutIdentity() throws Exception {
    Response response = pdfViewerRESTService.getPDFFile("repository", WORKSPACE, "uuid");

    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(repository, never()).login(any(String.class));
  }

  @Test
  public void testThePdfFileAsksAnAnonymousCallerToSignIn() throws Exception {
    when(session.getNodeByUUID("uuid")).thenThrow(new AccessDeniedException());
    ConversationState.setCurrent(new ConversationState(new Identity(IdentityConstants.ANONIM)));

    Response response = pdfViewerRESTService.getPDFFile("repository", WORKSPACE, "uuid");

    assertNoStore(response);
    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
  }

  @Test
  public void testAPageAnswersAnEmptyNoStoreAnswerWhenItCannotBeRendered() throws Exception {
    Node node = mock(Node.class);
    when(session.getNodeByUUID("uuid")).thenReturn(node);
    when(pdfCache.get(any())).thenReturn(null);
    PDFViewerRESTService service = spy(pdfViewerRESTService);
    doThrow(new IllegalStateException("/internal/path")).when(service).getPDFDocumentFile(node, "repository");
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = service.getCoverImage("repository", WORKSPACE, "uuid", "1", "0", "1.0");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertNull(response.getEntity());
    assertNoStore(response);
    verify(session).logout();
  }

  @Test
  public void testAPageIsRefusedWhenTheConversationStateHasNoIdentity() throws Exception {
    ConversationState.setCurrent(new ConversationState((Identity) null));

    Response response = pdfViewerRESTService.getCoverImage("repository", WORKSPACE, "uuid", "1", "0", "1.0");

    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(repository, never()).login(any(String.class));
  }

  @Test
  public void testThePdfFileIsRefusedWhenTheConversationStateHasNoIdentity() throws Exception {
    ConversationState.setCurrent(new ConversationState((Identity) null));

    Response response = pdfViewerRESTService.getPDFFile("repository", WORKSPACE, "uuid");

    assertEquals(Response.Status.UNAUTHORIZED.getStatusCode(), response.getStatus());
    assertNoStore(response);
    verify(repository, never()).login(any(String.class));
  }

  @Test
  public void testThePdfFileOfADocumentInTheTrashIsNotFoundForAUser() throws Exception {
    Node node = mock(Node.class);
    when(session.getNodeByUUID("uuid")).thenReturn(node);
    when(trashService.isInTrash(node)).thenReturn(true);
    PDFViewerRESTService service = spy(pdfViewerRESTService);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = service.getPDFFile("repository", WORKSPACE, "uuid");

    assertNoStore(response);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertEquals("Document not found", response.getEntity());
    verify(service, never()).getPDFDocumentFile(any(), anyString());
    verify(session).logout();
  }

  @Test
  public void testThePdfFileOfADocumentInTheTrashIsAnsweredToAnAdministrator() throws Exception {
    File pdf = File.createTempFile("pdfviewer-file", ".pdf");
    pdf.deleteOnExit();
    Node node = mock(Node.class);
    when(session.getNodeByUUID("uuid")).thenReturn(node);
    when(trashService.isInTrash(node)).thenReturn(true);
    PDFViewerRESTService service = spy(pdfViewerRESTService);
    doReturn(pdf).when(service).getPDFDocumentFile(node, "repository");
    ConversationState.setCurrent(new ConversationState(administrator()));

    try (MockedStatic<Utils> utils = mockStatic(Utils.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
      utils.when(() -> Utils.getTitle(node)).thenReturn("document.pdf");
      Response response = service.getPDFFile("repository", WORKSPACE, "uuid");

      assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
      ((InputStream) response.getEntity()).close();
    }
  }

  @Test
  public void testAPageOfADocumentInTheTrashIsNotFoundForAUser() throws Exception {
    Node node = mock(Node.class);
    when(session.getNodeByUUID("uuid")).thenReturn(node);
    when(trashService.isInTrash(node)).thenReturn(true);
    when(pdfCache.get(any())).thenReturn("/internal/path/page.png");
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = pdfViewerRESTService.getCoverImage("repository", WORKSPACE, "uuid", "1", "0", "1.0");

    assertNoStore(response);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertNull(response.getEntity());
    verify(session).logout();
  }

  @Test
  public void testAPageOfADocumentInTheTrashIsAnsweredToAnAdministrator() throws Exception {
    File page = File.createTempFile("pdfviewer-page", ".png");
    page.deleteOnExit();
    Node node = mock(Node.class);
    when(session.getNodeByUUID("uuid")).thenReturn(node);
    when(trashService.isInTrash(node)).thenReturn(true);
    when(pdfCache.get(any())).thenReturn(page.getPath());
    ConversationState.setCurrent(new ConversationState(administrator()));

    Response response = pdfViewerRESTService.getCoverImage("repository", WORKSPACE, "uuid", "1", "0", "1.0");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    ((InputStream) response.getEntity()).close();
  }

  @Test
  public void testThePdfFileOfADocumentThatCannotBeTestedForTheTrashIsNotFound() throws Exception {
    Node node = mock(Node.class);
    when(session.getNodeByUUID("uuid")).thenReturn(node);
    when(trashService.isInTrash(node)).thenThrow(new RepositoryException("down"));
    PDFViewerRESTService service = spy(pdfViewerRESTService);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = service.getPDFFile("repository", WORKSPACE, "uuid");

    assertNoStore(response);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertEquals("Document not found", response.getEntity());
    verify(service, never()).getPDFDocumentFile(any(), anyString());
    verify(session).logout();
  }

  @Test
  public void testAPageOfADocumentThatCannotBeTestedForTheTrashIsNotFound() throws Exception {
    Node node = mock(Node.class);
    when(session.getNodeByUUID("uuid")).thenReturn(node);
    when(trashService.isInTrash(node)).thenThrow(new RepositoryException("down"));
    when(pdfCache.get(any())).thenReturn("/internal/path/page.png");
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = pdfViewerRESTService.getCoverImage("repository", WORKSPACE, "uuid", "1", "0", "1.0");

    assertNoStore(response);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertNull(response.getEntity());
    verify(session).logout();
  }

  @Test
  public void testThePdfFileOfAVersionOfADocumentInTheTrashIsNotFoundForAUser() throws Exception {
    versionOf(documentInTheTrash());
    PDFViewerRESTService service = spy(pdfViewerRESTService);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = service.getPDFFile("repository", WORKSPACE, "uuid");

    assertNoStore(response);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    verify(service, never()).getPDFDocumentFile(any(), anyString());
  }

  @Test
  public void testAPageOfAVersionOfADocumentInTheTrashIsNotFoundForAUser() throws Exception {
    versionOf(documentInTheTrash());
    when(pdfCache.get(any())).thenReturn("/internal/path/page.png");
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = pdfViewerRESTService.getCoverImage("repository", WORKSPACE, "uuid", "1", "0", "1.0");

    assertNoStore(response);
    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    assertNull(response.getEntity());
  }

  @Test
  public void testThePdfFileOfAVersionWhoseDocumentCannotBeFoundIsNotFoundForAUser() throws Exception {
    versionOf(mock(Node.class));
    when(session.getNodeByUUID("versioned-uuid")).thenThrow(new ItemNotFoundException());
    PDFViewerRESTService service = spy(pdfViewerRESTService);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = service.getPDFFile("repository", WORKSPACE, "uuid");

    assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
    verify(service, never()).getPDFDocumentFile(any(), anyString());
  }

  @Test
  public void testThePdfFileOfAVersionOfADocumentInTheTrashIsAnsweredToAnAdministrator() throws Exception {
    File pdf = File.createTempFile("pdfviewer-version", ".pdf");
    pdf.deleteOnExit();
    Node version = versionOf(documentInTheTrash());
    PDFViewerRESTService service = spy(pdfViewerRESTService);
    doReturn(pdf).when(service).getPDFDocumentFile(version, "repository");
    ConversationState.setCurrent(new ConversationState(administrator()));

    try (MockedStatic<Utils> utils = mockStatic(Utils.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
      utils.when(() -> Utils.getTitle(version)).thenReturn("document.pdf");
      Response response = service.getPDFFile("repository", WORKSPACE, "uuid");

      assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
      ((InputStream) response.getEntity()).close();
    }
  }

  /**
   * Under "Keep documents inside the space", the viewer's file route, which
   * answers the whole file as an attachment, refuses a document of such a
   * space before it reads the file, logged with the viewer channel; nobody is
   * exempt. Mutants: the check removed (the file is served), or made after the
   * file is read (getPDFDocumentFile reached).
   */
  @Test
  public void testThePdfFileOfASpaceKeepingItsDocumentsInsideIsRefused() throws Exception {
    Node node = mock(Node.class);
    when(session.getNodeByUUID("uuid")).thenReturn(node);
    DocumentKeptInsideRefusedException refusal = new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD,
                                                                                     5L,
                                                                                     "document-id",
                                                                                     "download");
    doThrow(refusal).when(guard).checkCanDownload(node, DocumentSpaceGuard.DOWNLOAD_ACTION);
    PDFViewerRESTService service = spy(pdfViewerRESTService);
    for (Identity identity : List.of(new Identity("mary"), administrator())) {
      ConversationState.setCurrent(new ConversationState(identity));
      try (MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
        Response response = service.getPDFFile("repository", WORKSPACE, "uuid");

        assertEquals(Response.Status.FORBIDDEN.getStatusCode(), response.getStatus());
        assertEquals(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD, response.getEntity());
        assertNoStore(response);
        audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "document-id", "download", identity.getUserId(), "viewer"));
      }
    }
    verify(service, never()).getPDFDocumentFile(any(), anyString());
  }

  /**
   * The page images stay a reading route under "Keep documents inside the
   * space": a page of a document of such a space is served, never decided as a
   * download, and no cache, shared or not, keeps it (TR-S10); a page of any
   * other document stays private only. Mutants: the page refused, the cache
   * directive left private.
   */
  @Test
  public void testAPageOfADocumentOfASpaceKeepingItsDocumentsInsideIsServedNoStore() throws Exception {
    File page = File.createTempFile("pdfviewer-page", ".png");
    page.deleteOnExit();
    when(pdfCache.get(any())).thenReturn(page.getPath());
    Node node = mock(Node.class);
    when(session.getNodeByUUID("uuid")).thenReturn(node);
    Space space = new Space();
    space.setId(5L);
    when(guard.getKeptInsideSpace(eq(node), any())).thenReturn(space);
    DocumentKeptInsideRefusedException refusal = new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD,
                                                                                     5L,
                                                                                     "document-id",
                                                                                     "download");
    doThrow(refusal).when(guard).checkCanDownload(any(), anyString());
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = pdfViewerRESTService.getCoverImage("repository", WORKSPACE, "uuid", "1", "0", "1.0");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertNoStore(response);
    ((InputStream) response.getEntity()).close();
  }

  /**
   * When whether the space of a document keeps its documents inside cannot be
   * read, its page is served as one of such a space: no-store. Mutant: the
   * failure read as not kept inside (the page left private).
   */
  @Test
  public void testAPageOfADocumentWhoseSpaceCannotBeReadIsServedNoStore() throws Exception {
    File page = File.createTempFile("pdfviewer-page", ".png");
    page.deleteOnExit();
    when(pdfCache.get(any())).thenReturn(page.getPath());
    Node node = mock(Node.class);
    when(session.getNodeByUUID("uuid")).thenReturn(node);
    when(guard.getKeptInsideSpace(eq(node), any())).thenThrow(new RepositoryException("settings"));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    Response response = pdfViewerRESTService.getCoverImage("repository", WORKSPACE, "uuid", "1", "0", "1.0");

    assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
    assertNoStore(response);
    ((InputStream) response.getEntity()).close();
  }

  /** A document in the trash. */
  private Node documentInTheTrash() throws Exception {
    Node document = mock(Node.class);
    when(trashService.isInTrash(document)).thenReturn(true);
    return document;
  }

  /**
   * A version of the given document, as the viewers meet it: a frozen node,
   * which lives under the version storage and holds the identifier of the node
   * it versions.
   */
  private Node versionOf(Node document) throws Exception {
    Property versionedUuid = mock(Property.class);
    when(versionedUuid.getString()).thenReturn("versioned-uuid");
    Node version = mock(Node.class);
    when(version.isNodeType("nt:frozenNode")).thenReturn(true);
    when(version.getProperty("jcr:frozenUuid")).thenReturn(versionedUuid);
    when(version.getSession()).thenReturn(session);
    when(session.getNodeByUUID("versioned-uuid")).thenReturn(document);
    when(session.getNodeByUUID("uuid")).thenReturn(version);
    return version;
  }

  private static Identity administrator() {
    return new Identity("root", List.of(new MembershipEntry("/platform/administrators", "member")));
  }

  private static void assertNoStore(Response response) {
    CacheControl cacheControl = (CacheControl) response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL);
    assertNotNull("the answer carries a Cache-Control header", cacheControl);
    assertTrue(cacheControl.isPrivate());
    assertTrue(cacheControl.isNoStore());
  }
}
