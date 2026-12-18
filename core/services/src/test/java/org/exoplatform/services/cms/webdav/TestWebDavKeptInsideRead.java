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
package org.exoplatform.services.cms.webdav;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import javax.jcr.Node;
import javax.ws.rs.core.HttpHeaders;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriBuilder;
import javax.ws.rs.core.UriInfo;

import org.mockito.MockedStatic;

import org.exoplatform.commons.api.settings.ExoFeatureService;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.ecms.test.DumpThreadLocalSessionProviderService;
import org.exoplatform.services.cms.documents.AutoVersionService;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.wcm.BaseWCMTestCase;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.social.core.space.model.Space;

import io.meeds.social.space.security.SpaceSecurityAudit;

/**
 * Under "Keep documents inside the space", the legacy WebDAV's GET and HEAD
 * serve a file of such a space for reading only when its stored type is an
 * image, a video or an audio file, and every answer they give then, exo-jcr's
 * 304 and 206 included, carries Cache-Control: no-store; anything else of the
 * space is refused (EXO-93225, row #9, D-18, TR-S10). Pinned on the repository,
 * through exo-jcr's own GET and HEAD.
 */
public class TestWebDavKeptInsideRead extends BaseWCMTestCase {

  private static final String         DRIVE     = "/Groups/spaces/keptread";

  private static final String         DOCUMENTS = DRIVE + "/Documents";

  private static final String         NO_STORE  = "private, no-store";

  private static final String         DOCX      = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

  private final boolean[]             keptInside = { true };

  private boolean                     groupsCreated;

  private boolean                     usersCreated;

  private WebDavServiceImpl           service;

  private UriInfo                     uriInfo;

  private Space                       space;

  private MockedStatic<DocumentSpaceGuard> guardInstance;

  private MockedStatic<SpaceSecurityAudit> audit;

  @Override
  public void setUp() throws Exception {
    super.setUp();
    applySystemSession();
    Node root = session.getRootNode();
    groupsCreated = !root.hasNode("Groups");
    Node groups = groupsCreated ? root.addNode("Groups", "nt:unstructured") : root.getNode("Groups");
    Node spaces = groups.hasNode("spaces") ? groups.getNode("spaces") : groups.addNode("spaces", "nt:unstructured");
    spaces.addNode("keptread", "nt:unstructured").addNode("Documents", "nt:folder").addNode("folder", "nt:folder");
    usersCreated = !root.hasNode("Users");
    Node users = usersCreated ? root.addNode("Users", "nt:unstructured") : root.getNode("Users");
    users.addNode("keptreadUser", "nt:unstructured");
    session.save();

    space = new Space();
    space.setId(7L);
    DocumentSpaceGuard guard = spy(DocumentSpaceGuard.getInstance());
    doAnswer(invocation -> {
      String path = invocation.getArgument(0);
      return path != null && (path.equals(DRIVE) || path.startsWith(DRIVE + "/")) ? space : null;
    }).when(guard).getPathSpace(any());
    doAnswer(invocation -> keptInside[0]).when(guard).isDocumentsKeptInside(space);
    guardInstance = mockStatic(DocumentSpaceGuard.class,
                               invocation -> "getInstance".equals(invocation.getMethod().getName()) ? guard
                                                                                                    : invocation.callRealMethod());
    audit = mockStatic(SpaceSecurityAudit.class);

    AutoVersionService autoVersionService = mock(AutoVersionService.class);
    when(autoVersionService.getDriveAutoVersion()).thenReturn(List.of());
    service = new WebDavServiceImpl(new InitParams(),
                                    repositoryService,
                                    mock(ExoFeatureService.class),
                                    (DumpThreadLocalSessionProviderService) sessionProviderService_,
                                    container,
                                    WCMCoreUtils.getService(NodeFinder.class),
                                    autoVersionService,
                                    mock(ManageDriveService.class));
    uriInfo = mock(UriInfo.class);
    when(uriInfo.getBaseUriBuilder()).thenAnswer(invocation -> UriBuilder.fromUri("http://localhost/rest"));
    when(uriInfo.getRequestUri()).thenReturn(URI.create("http://localhost/rest/jcr/repository/collaboration"));
    ConversationState.setCurrent(new ConversationState(new Identity("john")));
  }

  @Override
  public void tearDown() throws Exception {
    ConversationState.setCurrent(null);
    audit.close();
    guardInstance.close();
    applySystemSession();
    session.refresh(false);
    session.getRootNode().getNode("Groups/spaces/keptread").remove();
    session.getRootNode().getNode("Users/keptreadUser").remove();
    if (groupsCreated) {
      session.getRootNode().getNode("Groups").remove();
    }
    if (usersCreated) {
      session.getRootNode().getNode("Users").remove();
    }
    session.save();
    super.tearDown();
  }

  /**
   * An image, a video and an audio file of the space are served for reading,
   * with Cache-Control: no-store in place of whatever exo-jcr sends (what
   * webdav.cache-control maps the type to, no-cache under this test's empty
   * init params); HEAD, which sends none, gets it too. Mutant: the answer left
   * with exo-jcr's Cache-Control.
   */
  public void testAnImageAVideoAndAnAudioFileOfTheSpaceAreServedNoStore() throws Exception {
    addFile(DOCUMENTS, "photo.png", "image/png");
    addFile(DOCUMENTS, "clip.mp4", "video/mp4");
    addFile(DOCUMENTS, "song.mp3", "audio/mpeg");

    for (String name : new String[] { "photo.png", "clip.mp4", "song.mp3" }) {
      Response get = get(name, null, null, null);
      assertEquals(name, 200, get.getStatus());
      assertEquals(name, NO_STORE, cacheControl(get));
      closeEntity(get);
      Response head = head(name);
      assertEquals(name, 200, head.getStatus());
      assertEquals(name, NO_STORE, cacheControl(head));
    }
    audit.verify(() -> SpaceSecurityAudit.actionRefused(anyLong(), any(), any(), any(), any()), never());
  }

  /**
   * exo-jcr answers a conditional GET with a 304 and a ranged one with a 206,
   * neither with a Cache-Control of its own: on a file of the space both carry
   * no-store. Mutant: no-store set on the 200 only.
   */
  public void testANotModifiedAndAPartialAnswerOfAnImageOfTheSpaceAreNoStore() throws Exception {
    addFile(DOCUMENTS, "photo.png", "image/png");

    Response notModified = get("photo.png", null, inTheFuture(), null);
    assertEquals(304, notModified.getStatus());
    assertEquals(NO_STORE, cacheControl(notModified));

    Response partial = get("photo.png", "bytes=0-1", null, null);
    assertEquals(206, partial.getStatus());
    assertEquals(NO_STORE, cacheControl(partial));
    closeEntity(partial);
  }

  /**
   * A document that is not an image, a video or an audio file is refused, a
   * conditional request included (403, not 304), and so is a folder, whose GET
   * lists its children; once the space no longer keeps its documents inside,
   * they are served as before, with exo-jcr's own Cache-Control. Mutants: the
   * filter after exo-jcr's conditional answer, a folder served.
   */
  public void testADocumentAndAFolderOfTheSpaceAreRefused() throws Exception {
    addFile(DOCUMENTS, "report.docx", DOCX);

    assertRefused(get("report.docx", null, null, null));
    assertRefused(get("report.docx", null, null, "*"));
    assertRefused(get("report.docx", null, inTheFuture(), null));
    assertRefused(head("report.docx"));
    assertRefused(get("folder", null, null, null));
    assertRefused(head("folder"));
    audit.verify(() -> SpaceSecurityAudit.actionRefused(7L, documentId("report.docx"), "get", "john", "legacyWebDAV"),
                 times(3));
    audit.verify(() -> SpaceSecurityAudit.actionRefused(7L, documentId("folder"), "head", "john", "legacyWebDAV"));

    keptInside[0] = false;
    Response served = get("report.docx", null, null, null);
    assertEquals(200, served.getStatus());
    assertFalse(String.valueOf(cacheControl(served)).contains("no-store"));
    closeEntity(served);
    assertEquals(200, get("folder", null, null, null).getStatus());
  }

  /**
   * A version is served by the type its own content stores: an image whose
   * first version was a document is refused that version, and a document whose
   * first version was an image is served it. Mutant: the current file's type
   * read for a version.
   */
  public void testAVersionIsServedByItsOwnType() throws Exception {
    addVersionedFile("now-image.png", DOCX, "image/png");
    addVersionedFile("now-document.docx", "image/png", DOCX);

    Response currentImage = get("now-image.png", null, null, null);
    assertEquals(200, currentImage.getStatus());
    closeEntity(currentImage);
    assertRefused(get("now-image.png", null, null, null, "1"));

    assertRefused(get("now-document.docx", null, null, null));
    Response imageVersion = get("now-document.docx", null, null, null, "1");
    assertEquals(200, imageVersion.getStatus());
    assertEquals(NO_STORE, cacheControl(imageVersion));
    closeEntity(imageVersion);
  }

  /**
   * A shortcut outside the space to one of its documents is decided as its
   * target, which GET serves: an image is served no-store, a document refused.
   */
  public void testAShortcutToADocumentOfTheSpaceIsDecidedAsItsTarget() throws Exception {
    Node image = addFile(DOCUMENTS, "photo.png", "image/png");
    Node document = addFile(DOCUMENTS, "report.docx", DOCX);
    LinkManager linkManager = container.getComponentInstanceOfType(LinkManager.class);
    Node personal = session.getRootNode().getNode("Users/keptreadUser");
    linkManager.createLink(personal, "exo:symlink", image, "photo.png");
    linkManager.createLink(personal, "exo:symlink", document, "report.docx");
    session.save();

    Response served = getPath("collaboration/Users/keptreadUser/photo.png", null);
    assertEquals(200, served.getStatus());
    assertEquals(NO_STORE, cacheControl(served));
    closeEntity(served);
    assertRefused(getPath("collaboration/Users/keptreadUser/report.docx", null));
  }

  /**
   * A path naming a version the way exo-jcr's GET splits it from the path is
   * not served under the setting
   */
  public void testAVersionNamedInThePathIsRefused() throws Exception {
    addFile(DOCUMENTS, "photo.png?version=1", "image/png");

    assertRefused(get("photo.png?version=1", null, null, null));
  }

  private Response get(String name, String range, String ifModifiedSince, String ifNoneMatch) throws Exception {
    return get(name, range, ifModifiedSince, ifNoneMatch, null);
  }

  private Response get(String name, String range, String ifModifiedSince, String ifNoneMatch, String version) throws Exception {
    applyUserSession("john", "gtn", COLLABORATION_WS);
    try {
      return service.get(REPO_NAME, "collaboration" + DOCUMENTS + "/" + name, range, ifModifiedSince, ifNoneMatch, version, uriInfo);
    } finally {
      applySystemSession();
    }
  }

  private Response getPath(String repoPath, String version) throws Exception {
    applyUserSession("john", "gtn", COLLABORATION_WS);
    try {
      return service.get(REPO_NAME, repoPath, null, null, null, version, uriInfo);
    } finally {
      applySystemSession();
    }
  }

  private Response head(String name) throws Exception {
    applyUserSession("john", "gtn", COLLABORATION_WS);
    try {
      return service.head(REPO_NAME, "collaboration" + DOCUMENTS + "/" + name, uriInfo);
    } finally {
      applySystemSession();
    }
  }

  private Node addFile(String folderPath, String name, String mimeType) throws Exception {
    Node file = ((Node) session.getItem(folderPath)).addNode(name, "nt:file");
    Node resource = file.addNode("jcr:content", "nt:resource");
    resource.setProperty("jcr:mimeType", mimeType);
    resource.setProperty("jcr:lastModified", Calendar.getInstance());
    resource.setProperty("jcr:data", new ByteArrayInputStream(name.getBytes(StandardCharsets.UTF_8)));
    session.save();
    return file;
  }

  /**
   * A file whose first version stores one type and whose current content
   * stores another
   */
  private void addVersionedFile(String name, String firstType, String currentType) throws Exception {
    Node file = addFile(DOCUMENTS, name, firstType);
    file.addMixin("mix:versionable");
    session.save();
    file.checkin();
    file.checkout();
    Node resource = file.getNode("jcr:content");
    resource.setProperty("jcr:mimeType", currentType);
    resource.setProperty("jcr:data", new ByteArrayInputStream((name + " now").getBytes(StandardCharsets.UTF_8)));
    session.save();
  }

  private String documentId(String name) throws Exception {
    return ((ExtendedNode) session.getItem(DOCUMENTS + "/" + name)).getIdentifier();
  }

  private void assertRefused(Response response) {
    assertEquals(403, response.getStatus());
    assertEquals(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD, response.getEntity());
  }

  private static String cacheControl(Response response) {
    Object value = response.getMetadata().getFirst(HttpHeaders.CACHE_CONTROL);
    return value == null ? null : value.toString();
  }

  private static void closeEntity(Response response) throws Exception {
    if (response.getEntity() instanceof InputStream stream) {
      stream.close();
    }
  }

  private static String inTheFuture() {
    SimpleDateFormat format = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.US);
    format.setTimeZone(TimeZone.getTimeZone("GMT"));
    return format.format(new Date(System.currentTimeMillis() + 3_600_000L));
  }
}
