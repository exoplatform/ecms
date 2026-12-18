/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 *
*/
package org.exoplatform.services.cms.webdav;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;
import javax.jcr.Workspace;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriBuilder;
import javax.ws.rs.core.UriInfo;
import javax.xml.namespace.QName;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.common.http.HTTPStatus;
import org.exoplatform.common.util.HierarchicalProperty;
import org.exoplatform.commons.api.settings.ExoFeatureService;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.impl.Utils;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.core.NamespaceAccessor;
import org.exoplatform.services.jcr.impl.core.LocationFactory;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.social.core.space.model.Space;

import io.meeds.social.space.security.SpaceSecurityAudit;

/**
 * Under "Keep documents inside the space", the legacy WebDAV refuses every
 * method but GET and HEAD on a path of a space that keeps its documents
 * inside, and a COPY or a MOVE whose destination lies in one.
 */
public class WebDavServiceImplKeptInsideTest {

  private static final String              REPO           = "repository";

  private static final String              PROTECTED      = "collaboration/Groups/spaces/team/Documents/report.docx";

  private static final String              PROTECTED_PATH = "/Groups/spaces/team/Documents/report.docx";

  private static final String              TEAM_DOCUMENTS = "/Groups/spaces/team/Documents";

  private static final String              PERSONAL       = "collaboration/Users/m___/ma___/mar___/mary/Private/report.docx";

  private static final String              PERSONAL_PATH  = "/Users/m___/ma___/mar___/mary/Private/report.docx";

  private static final String              CODE           = DocumentSpaceGuard.KEPT_INSIDE_COPY_MOVE_SHORTCUT;

  private WebDavServiceImpl                webDavService;

  private DocumentSpaceGuard               guard;

  private NodeFinder                       nodeFinder;

  private ExtendedNode                     document;

  private ExtendedNode                     protectedDocument;

  private Space                            space;

  private MockedStatic<SpaceSecurityAudit> audit;

  private UriInfo                          uriInfo;

  @Before
  public void setUp() throws Exception {
    audit = mockStatic(SpaceSecurityAudit.class);
    webDavService = mock(WebDavServiceImpl.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));
    ExoFeatureService featureService = mock(ExoFeatureService.class);
    when(featureService.isActiveFeature(anyString())).thenReturn(true);
    setField("exoFeatureService", featureService);
    nodeFinder = mock(NodeFinder.class);
    setField("nodeFinder", nodeFinder);
    RepositoryService repositoryService = mock(RepositoryService.class);
    setField("repositoryService", repositoryService);
    ManageableRepository repository = mock(ManageableRepository.class);
    RepositoryEntry repositoryEntry = new RepositoryEntry();
    repositoryEntry.setName(REPO);
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);

    document = node("documentId");
    javax.jcr.Session userSession = mock(javax.jcr.Session.class);
    Workspace workspace = mock(Workspace.class);
    when(workspace.getName()).thenReturn("collaboration");
    when(userSession.getWorkspace()).thenReturn(workspace);
    when(document.getSession()).thenReturn(userSession);
    when(document.getPath()).thenReturn(PERSONAL_PATH);
    when(nodeFinder.getItem(anyString(), anyString(), anyBoolean())).thenReturn(document);
    protectedDocument = node("documentId");
    when(protectedDocument.getSession()).thenReturn(userSession);
    when(protectedDocument.getPath()).thenReturn(PROTECTED_PATH);
    when(nodeFinder.getItem("collaboration", PROTECTED_PATH, false)).thenReturn(protectedDocument);
    ExtendedNode teamDocuments = node("teamDocumentsId");
    when(teamDocuments.getPath()).thenReturn(TEAM_DOCUMENTS);
    when(nodeFinder.getItem("collaboration", TEAM_DOCUMENTS, false)).thenReturn(teamDocuments);

    space = new Space();
    space.setId(5L);
    guard = mock(DocumentSpaceGuard.class);
    doReturn(guard).when(webDavService).getDocumentSpaceGuard();
    when(guard.getDocumentIdentifier(any())).thenAnswer(invocation -> ((ExtendedNode) invocation.getArgument(0)).getIdentifier());
    when(guard.getPathSpace(PROTECTED_PATH)).thenReturn(space);
    when(guard.getPathSpace(TEAM_DOCUMENTS)).thenReturn(space);
    when(guard.isDocumentsKeptInside(space)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));
    uriInfo = mock(UriInfo.class);
    when(uriInfo.getPath()).thenReturn("/jcr/" + REPO + "/" + PERSONAL);
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
    audit.close();
  }

  @Test
  public void testEveryMethodButGetAndHeadIsRefusedOnAPathOfASpaceKeepingItsDocumentsInside() {
    Map<String, Supplier<Response>> methods = new LinkedHashMap<>();
    methods.put("checkin", () -> webDavService.checkin(REPO, PROTECTED, null, null));
    methods.put("checkout", () -> webDavService.checkout(REPO, PROTECTED, null, null));
    methods.put("copy", () -> webDavService.copy(REPO, PROTECTED, null, null, null, null, null, null, null));
    methods.put("lock", () -> webDavService.lock(REPO, PROTECTED, null, null, null, null));
    methods.put("unlock", () -> webDavService.unlock(REPO, PROTECTED, null, null));
    methods.put("options", () -> webDavService.options(PROTECTED));
    methods.put("orderpatch", () -> webDavService.order(REPO, PROTECTED, null, null, null, null));
    methods.put("propfind", () -> webDavService.propfind(REPO, PROTECTED, null, null, null));
    methods.put("proppatch", () -> webDavService.proppatch(REPO, PROTECTED, null, null, null, null));
    methods.put("put", () -> webDavService.put(REPO, PROTECTED, null, null, null, null, null, null, null, null, null));
    methods.put("report", () -> webDavService.report(REPO, PROTECTED, null, null, null));
    methods.put("search", () -> webDavService.search(REPO, PROTECTED, null, null));
    methods.put("uncheckout", () -> webDavService.uncheckout(REPO, PROTECTED, null, null));
    methods.put("version-control", () -> webDavService.versionControl(REPO, PROTECTED, null, null));
    methods.put("acl", () -> webDavService.acl(REPO, PROTECTED, null, null, null));
    methods.put("move", () -> webDavService.move(REPO, PROTECTED, null, null, null, null, null, null, null));
    methods.put("mkcol", () -> webDavService.mkcol(REPO, PROTECTED, null, null, null, null, null));
    methods.put("delete", () -> webDavService.delete(REPO, PROTECTED, null, null));

    methods.forEach((action, method) -> {
      Response response = method.get();

      assertEquals(action, HTTPStatus.FORBIDDEN, response.getStatus());
      assertEquals(action, CODE, response.getEntity());
      audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", action, "mary", "legacyWebDAV"));
    });
  }

  /**
   * A user who reads nothing of a space's drive gets GET's and HEAD's own
   * answer, as for a path that does not exist, whatever the space's setting
   */
  @Test
  public void testGetAndHeadOfAPathTheUserReadsNothingOfGetTheirOwnAnswer() throws Exception {
    when(nodeFinder.getItem(anyString(), anyString(), anyBoolean())).thenThrow(new PathNotFoundException(PROTECTED_PATH));

    assertEquals(HTTPStatus.NOT_FOUND, webDavService.get(REPO, PROTECTED, null, null, null, null, null).getStatus());
    assertEquals(HTTPStatus.NOT_FOUND, webDavService.head(REPO, PROTECTED, null).getStatus());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(anyLong(), any(), any(), any(), any()), never());
  }

  /**
   * Under "Keep documents inside the space", GET and HEAD refuse the download
   * of a document of such a space that is not an image, a video or an audio
   * file, with the download code, logged with their method; nobody is exempt,
   * a platform administrator included. Mutants: GET or HEAD left unchecked,
   * the copy and move code answered.
   */
  @Test
  public void testGetAndHeadOfADocumentOfASpaceKeepingItsDocumentsInsideAreRefused() {
    Identity administrator = new Identity("root", List.of(new MembershipEntry("/platform/administrators", "*")));
    for (Identity identity : List.of(new Identity("mary"), administrator)) {
      ConversationState.setCurrent(new ConversationState(identity));

      Response get = webDavService.get(REPO, PROTECTED, null, null, null, null, uriInfo);
      Response head = webDavService.head(REPO, PROTECTED, uriInfo);

      assertEquals(HTTPStatus.FORBIDDEN, get.getStatus());
      assertEquals(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD, get.getEntity());
      assertEquals(HTTPStatus.FORBIDDEN, head.getStatus());
      assertEquals(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD, head.getEntity());
      audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "get", identity.getUserId(), "legacyWebDAV"));
      audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "head", identity.getUserId(), "legacyWebDAV"));
    }
  }

  /**
   * A path of such a space that names nothing yet, its folder read by the
   * user, is refused like every other method's, not answered 404. Mutant: the
   * not-found branch answering 404 whatever the space.
   */
  @Test
  public void testGetOfAMissingPathOfASpaceKeepingItsDocumentsInsideIsRefused() throws Exception {
    when(nodeFinder.getItem("collaboration", PROTECTED_PATH, false)).thenThrow(new PathNotFoundException(PROTECTED_PATH));
    when(nodeFinder.getItem("collaboration", PROTECTED_PATH, true)).thenThrow(new PathNotFoundException(PROTECTED_PATH));

    Response get = webDavService.get(REPO, PROTECTED, null, null, null, null, uriInfo);
    Response head = webDavService.head(REPO, PROTECTED, uriInfo);

    assertEquals(HTTPStatus.FORBIDDEN, get.getStatus());
    assertEquals(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD, get.getEntity());
    assertEquals(HTTPStatus.FORBIDDEN, head.getStatus());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, null, "get", "mary", "legacyWebDAV"));
  }

  /**
   * When whether a space keeps its documents inside cannot be read, GET and
   * HEAD refuse, as every other method does
   */
  @Test
  public void testGetAndHeadFailClosed() {
    when(guard.isDocumentsKeptInside(space)).thenThrow(new IllegalStateException("settings"));

    assertEquals(HTTPStatus.FORBIDDEN, webDavService.get(REPO, PROTECTED, null, null, null, null, uriInfo).getStatus());
    assertEquals(HTTPStatus.FORBIDDEN, webDavService.head(REPO, PROTECTED, uriInfo).getStatus());
  }

  @Test
  public void testAMethodGoesOnInASpaceThatDoesNotKeepItsDocumentsInside() {
    when(guard.isDocumentsKeptInside(space)).thenReturn(false);
    when(guard.getAccessListChangeRefusal(any(), anyString(), any())).thenReturn(null);
    Response applied = Response.ok().build();
    doReturn(applied).when(webDavService).changeAccessList(any(), any(), any(), any(), any());

    assertSame(applied, webDavService.acl(REPO, PROTECTED, null, null, null));
    audit.verify(() -> SpaceSecurityAudit.actionRefused(anyLong(), any(), any(), any(), any()), never());
  }

  /**
   * A link outside the space's drive to a document of a space that does not
   * keep its documents inside is not refused
   */
  @Test
  public void testALinkToADocumentOfASpaceThatDoesNotKeepItsDocumentsInsideGoesOn() throws Exception {
    Space openSpace = new Space();
    openSpace.setId(6L);
    when(guard.getDocumentSpace(document)).thenReturn(openSpace);
    when(guard.isDocumentsKeptInside(openSpace)).thenReturn(false);
    Response applied = Response.ok().build();
    doReturn(applied).when(webDavService).proppatchProperties(any(), any(), any(), any(), any(), any());

    assertSame(applied, webDavService.proppatch(REPO, PERSONAL, null, null, null, titleUpdate()));
    verify(guard).isDocumentsKeptInside(openSpace);
  }

  /**
   * PROPFIND resolves the request's path with its name cleaned: the cleaned
   * path is the one decided, so a name that does not exist raw cannot reach a
   * link to a document of the space through its cleaned form
   */
  @Test
  public void testPropfindDecidesThePathItResolvesWithItsNameCleaned() throws Exception {
    String folder = "/Users/m___/ma___/mar___/mary/Private/Documents/Shared/";
    String cleanedName = Utils.cleanName("report:1.docx");
    assertNotEquals("report:1.docx", cleanedName);
    ExtendedNode link = node("linkTargetId");
    when(nodeFinder.getItem("collaboration", folder + "report:1.docx", false)).thenThrow(new PathNotFoundException("raw"));
    when(nodeFinder.getItem("collaboration", folder + cleanedName, false)).thenReturn(link);
    when(guard.getDocumentSpace(link)).thenReturn(space);

    Response response = webDavService.propfind(REPO, "collaboration" + folder + "report:1.docx", null, null, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    assertEquals(CODE, response.getEntity());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "linkTargetId", "propfind", "mary", "legacyWebDAV"));
  }

  /**
   * A name the request sends unescaped is read in its escaped form when its
   * own form names nothing, as convertRepoPath reads it: a shortcut stored
   * under the escaped name of a document of the space is decided as that
   * document
   */
  @Test
  public void testANameIsDecidedInItsEscapedFormAsTheMethodsResolveIt() throws Exception {
    String folder = "/Users/m___/ma___/mar___/mary/Private/Documents/Shared/";
    ExtendedNode link = node("linkTargetId");
    when(nodeFinder.getItem("collaboration", folder + "rapport d'activite.docx", false)).thenThrow(new PathNotFoundException("raw"));
    when(nodeFinder.getItem("collaboration", folder + "rapport d%27activite.docx", false)).thenReturn(link);
    when(guard.getDocumentSpace(link)).thenReturn(space);

    Response response = webDavService.move(REPO, "collaboration" + folder + "rapport d'activite.docx", null, null, null, null, null, null, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "linkTargetId", "move", "mary", "legacyWebDAV"));
  }

  /**
   * The nearest folder above a path not written yet is read at each level in
   * its own form, then in its escaped form, as PUT reads its parent
   */
  @Test
  public void testTheNearestFolderIsReadInItsEscapedFormAsPutReadsIt() throws Exception {
    String documents = "/Users/m___/ma___/mar___/mary/Private/Documents/";
    ExtendedNode linkedFolder = node("folderId");
    when(nodeFinder.getItem(anyString(), anyString(), anyBoolean())).thenThrow(new PathNotFoundException("none"));
    doReturn(linkedFolder).when(nodeFinder).getItem("collaboration", documents + "v1.R%26D", false);
    when(guard.getDocumentSpace(linkedFolder)).thenReturn(space);

    Response response = webDavService.put(REPO, "collaboration" + documents + "v1.R&D/new.txt", null, null, null, null, null, null, null, null, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(eq(5L), isNull(), eq("put"), eq("mary"), eq("legacyWebDAV")));
  }

  /**
   * A final link is read as itself and decided as its target by the guard,
   * which reads it through its own session: a COPY of a personal shortcut to
   * a document of the space is refused even when the user cannot read the
   * target any more
   */
  @Test
  public void testACopyOfALinkWhoseTargetTheUserCannotReadIsDecidedAsItsTarget() throws Exception {
    ExtendedNode link = node("linkId");
    when(nodeFinder.getItem("collaboration", PERSONAL_PATH, true)).thenThrow(new AccessDeniedException("target"));
    when(nodeFinder.getItem("collaboration", PERSONAL_PATH, false)).thenReturn(link);
    when(guard.getDocumentSpace(link)).thenReturn(space);
    when(guard.getDocumentIdentifier(link)).thenReturn("targetId");

    Response response = webDavService.copy(REPO, PERSONAL, null, null, null, null, null, null, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "targetId", "copy", "mary", "legacyWebDAV"));
  }

  /**
   * Every method but GET and HEAD is refused on a document of the space, named
   * through a link included: a DELETE of a personal shortcut to it is decided as
   * that document, though it removes the shortcut alone
   */
  @Test
  public void testADeleteOfALinkIsDecidedAsItsTarget() throws Exception {
    ExtendedNode link = node("linkId");
    when(link.getPath()).thenReturn(PERSONAL_PATH);
    when(nodeFinder.getItem("collaboration", PERSONAL_PATH, false)).thenReturn(link);
    when(guard.getDocumentSpace(link)).thenReturn(space);
    when(guard.getDocumentIdentifier(link)).thenReturn("targetId");

    Response response = webDavService.delete(REPO, PERSONAL, null, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "targetId", "delete", "mary", "legacyWebDAV"));
  }

  /**
   * A link whose target is gone is decided by its own path: a dead shortcut
   * outside every protected drive, named by a path outside them, is not
   * refused
   */
  @Test
  public void testALinkWhoseTargetIsGoneIsDecidedByItsOwnPath() throws Exception {
    ExtendedNode link = node("linkId");
    when(link.getPath()).thenReturn(PERSONAL_PATH);
    when(nodeFinder.getItem("collaboration", PERSONAL_PATH, false)).thenReturn(link);
    when(guard.getDocumentSpace(link)).thenThrow(new ItemNotFoundException("target gone"));
    Response applied = Response.ok().build();
    doReturn(applied).when(webDavService).proppatchProperties(any(), any(), any(), any(), any(), any());

    assertSame(applied, webDavService.proppatch(REPO, PERSONAL, null, null, null, titleUpdate()));
  }

  /**
   * A link whose target is gone is decided by its own path: one stored in the
   * drive of a space that keeps its documents inside, reached through a
   * folder shortcut, is refused
   */
  @Test
  public void testALinkWhoseTargetIsGoneStoredInTheSpaceIsRefused() throws Exception {
    ExtendedNode link = node("deadLinkId");
    when(link.getPath()).thenReturn("/Groups/spaces/team/Documents/dead.docx");
    when(nodeFinder.getItem("collaboration", PERSONAL_PATH, false)).thenReturn(link);
    when(guard.getDocumentSpace(link)).thenThrow(new ItemNotFoundException("target gone"));
    when(guard.getPathSpace("/Groups/spaces/team/Documents/dead.docx")).thenReturn(space);

    Response response = webDavService.proppatch(REPO, PERSONAL, null, null, null, titleUpdate());

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
  }

  /**
   * A path refused by its drive names the node at that path, a link itself:
   * its target may lie in another drive, which is no document of the space
   */
  @Test
  public void testARefusalByThePathNamesTheNodeAtThePath() throws Exception {
    ExtendedNode link = node("linkInTheSpaceId");
    when(link.getPath()).thenReturn(PROTECTED_PATH);
    when(nodeFinder.getItem("collaboration", PROTECTED_PATH, false)).thenReturn(link);
    when(guard.getDocumentIdentifier(link)).thenReturn("targetElsewhereId");

    Response response = webDavService.propfind(REPO, PROTECTED, null, null, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "linkInTheSpaceId", "propfind", "mary", "legacyWebDAV"));
  }

  /**
   * TR-P2: a space's settings are read once per check, whatever the number of
   * paths and nodes of the request that lie in it (jcr's DELETE of a COPY's
   * destination is a check of its own)
   */
  @Test
  public void testEachSpaceIsDecidedOncePerCheck() throws Exception {
    when(guard.isDocumentsKeptInside(space)).thenReturn(false);
    when(guard.getDocumentSpace(protectedDocument)).thenReturn(space);
    when(guard.getPathSpace("/Groups/spaces/team/Documents/copy.docx")).thenReturn(space);
    String destination = "http://localhost:8080/rest/private/jcr/repository/collaboration/Groups/spaces/team/Documents/copy.docx";

    try {
      webDavService.copy(REPO, PROTECTED, destination, null, null, null, null, uriInfo, null);
    } catch (NullPointerException e) {
      // the allowed copy goes on past the check, into a request these mocks do not build
    }

    verify(guard, times(1)).isDocumentsKeptInside(space);
  }

  /**
   * A name the repository cannot parse, ending in a bracket that holds no
   * integer, names no node (its escaped form is the same name: brackets are
   * not escaped): the path is decided by its nearest folder, so a folder of that name goes on to the
   * method's own lookup under a folder of no space, and is refused under a
   * shortcut to a folder of the space. The repository's reaction to the name
   * is the one jcr's own path parser gives, at the version this module builds
   * against
   */
  @Test
  public void testANameTheRepositoryCannotParseIsDecidedByItsFolder() throws Exception {
    RuntimeException unparsable = parserReaction("/Archive [old]");
    String privateFolder = "/Users/m___/ma___/mar___/mary/Private";
    String archive = privateFolder + "/Archive [old]";
    when(nodeFinder.getItem("collaboration", archive, false)).thenThrow(unparsable);
    when(nodeFinder.getItem("collaboration", privateFolder, true)).thenThrow(new PathNotFoundException("the method's own lookup"));

    Response response = webDavService.mkcol(REPO, "collaboration" + archive, null, null, null, null, null);

    assertEquals(HTTPStatus.CONFLICT, response.getStatus());
    assertEquals("the method's own lookup", response.getEntity());
    verify(guard).getDocumentSpace(document);
    audit.verify(() -> SpaceSecurityAudit.actionRefused(anyLong(), any(), any(), any(), any()), never());

    String teamFolder = privateFolder + "/Team";
    String teamArchive = teamFolder + "/Archive [old]";
    ExtendedNode shortcut = node("teamFolderId");
    when(nodeFinder.getItem("collaboration", teamArchive, false)).thenThrow(unparsable);
    when(nodeFinder.getItem("collaboration", teamFolder, false)).thenReturn(shortcut);
    when(guard.getDocumentSpace(shortcut)).thenReturn(space);

    response = webDavService.mkcol(REPO, "collaboration" + teamArchive, null, null, null, null, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    assertEquals(CODE, response.getEntity());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, null, "mkcol", "mary", "legacyWebDAV"));
  }

  /**
   * @return what jcr's path parser throws on the path, a name of it holding a
   *         bracket the parser cannot read, the default namespace mapped as a
   *         repository maps it
   */
  private static RuntimeException parserReaction(String path) throws RepositoryException {
    NamespaceAccessor namespaces = mock(NamespaceAccessor.class);
    when(namespaces.getNamespaceURIByPrefix("")).thenReturn("");
    when(namespaces.getNamespacePrefixByURI("")).thenReturn("");
    try {
      new LocationFactory(namespaces).parseAbsPath(path);
    } catch (RuntimeException e) {
      return e;
    }
    throw new AssertionError("jcr parses " + path);
  }


  /**
   * A user who reads nothing of a protected drive, neither the path nor a
   * folder of it, gets the method's own answer, as for a path that does not
   * exist, the destination of a COPY included: the space's settings are not
   * read, so the answer does not depend on them. The repository answers an
   * item its user may not read as one that does not exist (jcr's
   * SessionImpl#itemExists), as these lookups do
   */
  @Test
  public void testAUserWhoReadsNothingOfAProtectedDriveGetsTheMethodsOwnAnswer() throws Exception {
    when(guard.getPathSpace(startsWith("/Groups/spaces/team/"))).thenReturn(space);
    when(nodeFinder.getItem(eq("collaboration"), startsWith("/Groups/spaces/team"), anyBoolean())).thenThrow(new PathNotFoundException("not found"));
    ExtendedNode spacesFolder = node("spacesFolderId");
    when(spacesFolder.getPath()).thenReturn("/Groups/spaces");
    when(nodeFinder.getItem("collaboration", "/Groups/spaces", false)).thenReturn(spacesFolder);

    Response copy = webDavService.copy(REPO, PROTECTED, null, null, null, null, null, null, null);
    Response mkcol = webDavService.mkcol(REPO, "collaboration" + TEAM_DOCUMENTS + "/Archive", null, null, null, null, null);
    String destination = "http://localhost:8080/rest/private/jcr/repository/collaboration/Groups/spaces/team/Documents/copy.docx";
    try {
      webDavService.copy(REPO, PERSONAL, destination, null, null, null, null, uriInfo, null);
    } catch (NullPointerException e) {
      // the copy goes on past the check, into a request these mocks do not build
    }

    assertEquals(HTTPStatus.NOT_FOUND, copy.getStatus());
    assertEquals("not found", copy.getEntity());
    assertEquals(HTTPStatus.CONFLICT, mkcol.getStatus());
    assertEquals("not found", mkcol.getEntity());
    verify(guard, never()).isDocumentsKeptInside(any());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(anyLong(), any(), any(), any(), any()), never());
  }

  /**
   * A user who reads no folder at all on the way to a protected path gets the
   * method's own answer too
   */
  @Test
  public void testAUserWhoReadsNoFolderOfThePathGetsTheMethodsOwnAnswer() throws Exception {
    when(guard.getPathSpace(startsWith("/Groups/spaces/team/"))).thenReturn(space);
    when(nodeFinder.getItem(anyString(), anyString(), anyBoolean())).thenThrow(new PathNotFoundException("not found"));

    Response mkcol = webDavService.mkcol(REPO, "collaboration" + TEAM_DOCUMENTS + "/Archive", null, null, null, null, null);

    assertEquals(HTTPStatus.CONFLICT, mkcol.getStatus());
    assertEquals("not found", mkcol.getEntity());
    verify(guard, never()).isDocumentsKeptInside(any());
  }

  /**
   * A user who reads a protected drive is refused there at any depth under a
   * link of it, wherever the link leads, a personal folder here: a document
   * reached through the link, a name written in the link's folder, a name
   * written in a folder under it, a COPY whose destination lies there, in
   * either form of its Destination header
   */
  @Test
  public void testAReaderOfAProtectedDriveIsRefusedAtAnyDepthUnderALinkOfIt() throws Exception {
    when(guard.getPathSpace(startsWith(TEAM_DOCUMENTS + "/"))).thenReturn(space);
    String link = TEAM_DOCUMENTS + "/Shared";
    ExtendedNode linkNode = node("linkId");
    when(linkNode.getPath()).thenReturn(link);
    ExtendedNode personalDocument = node("personalDocumentId");
    when(personalDocument.getPath()).thenReturn(PERSONAL_PATH);
    ExtendedNode personalSubFolder = node("personalSubFolderId");
    when(personalSubFolder.getPath()).thenReturn("/Users/m___/ma___/mar___/mary/Private/Sub");
    when(nodeFinder.getItem(eq("collaboration"), startsWith(link + "/"), eq(false))).thenThrow(new PathNotFoundException("not written yet"));
    doReturn(linkNode).when(nodeFinder).getItem("collaboration", link, false);
    doReturn(personalDocument).when(nodeFinder).getItem("collaboration", link + "/report.docx", false);
    doReturn(personalSubFolder).when(nodeFinder).getItem("collaboration", link + "/Sub", false);

    Response proppatch = webDavService.proppatch(REPO, "collaboration" + link + "/report.docx", null, null, null, titleUpdate());
    Response mkcolInTheLink = webDavService.mkcol(REPO, "collaboration" + link + "/Archive", null, null, null, null, null);
    Response mkcolUnderTheLink = webDavService.mkcol(REPO, "collaboration" + link + "/Sub/Archive", null, null, null, null, null);
    String destination = "http://localhost:8080/rest/private/jcr/repository/collaboration" + link + "/Sub/copy.docx";
    Response copy = webDavService.copy(REPO, PERSONAL, destination, null, null, null, null, uriInfo, null);
    String relativeDestination = "/jcr/" + REPO + "/" + PERSONAL + "/jcr/" + REPO + "/collaboration" + link + "/Sub/other.docx";
    Response relativeCopy = webDavService.copy(REPO, PERSONAL, relativeDestination, null, null, null, null, uriInfo, null);

    assertEquals(HTTPStatus.FORBIDDEN, proppatch.getStatus());
    assertEquals(CODE, proppatch.getEntity());
    assertEquals(HTTPStatus.FORBIDDEN, mkcolInTheLink.getStatus());
    assertEquals(CODE, mkcolInTheLink.getEntity());
    assertEquals(HTTPStatus.FORBIDDEN, mkcolUnderTheLink.getStatus());
    assertEquals(CODE, mkcolUnderTheLink.getEntity());
    assertEquals(HTTPStatus.FORBIDDEN, copy.getStatus());
    assertEquals(CODE, copy.getEntity());
    assertEquals(HTTPStatus.FORBIDDEN, relativeCopy.getStatus());
    assertEquals(CODE, relativeCopy.getEntity());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "personalDocumentId", "proppatch", "mary", "legacyWebDAV"));
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, null, "mkcol", "mary", "legacyWebDAV"), times(2));
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "copy", "mary", "legacyWebDAV"), times(2));
  }

  /**
   * A COPY of depth 0 creates its folder inside the destination: the
   * destination itself decides it, so a user who reads, through a share, a
   * folder of a protected drive and none of its parents is refused such a COPY
   * into it, while a COPY of depth infinity there is decided by the folder
   * above, which that user does not read, and gets the method's own answer
   */
  @Test
  public void testACopyOfDepthZeroIsDecidedByTheDestinationItLandsIn() throws Exception {
    when(guard.getPathSpace(startsWith(TEAM_DOCUMENTS + "/"))).thenReturn(space);
    String sharedFolder = TEAM_DOCUMENTS + "/Projects/Shared";
    when(nodeFinder.getItem(eq("collaboration"), startsWith("/Groups/spaces/team"), anyBoolean())).thenThrow(new PathNotFoundException("not found"));
    ExtendedNode shared = node("sharedFolderId");
    when(shared.getPath()).thenReturn(sharedFolder);
    doReturn(shared).when(nodeFinder).getItem("collaboration", sharedFolder, false);
    ExtendedNode spacesFolder = node("spacesFolderId");
    when(spacesFolder.getPath()).thenReturn("/Groups/spaces");
    doReturn(spacesFolder).when(nodeFinder).getItem("collaboration", "/Groups/spaces", false);
    String destination = "http://localhost:8080/rest/private/jcr/repository/collaboration" + sharedFolder;

    Response depthZero = webDavService.copy(REPO, PERSONAL, destination, null, null, "0", null, uriInfo, null);
    try {
      webDavService.copy(REPO, PERSONAL, destination, null, null, null, null, uriInfo, null);
    } catch (NullPointerException e) {
      // the copy goes on past the check, into a request these mocks do not build
    }

    assertEquals(HTTPStatus.FORBIDDEN, depthZero.getStatus());
    assertEquals(CODE, depthZero.getEntity());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "copy", "mary", "legacyWebDAV"), times(1));
  }

  /**
   * A COPY is decided by its destination as requested, whatever the form of
   * its Destination header: one naming its target after the request's own
   * path and the repository, which the method rewrites, is decided like the
   * same destination sent as a URL
   */
  @Test
  public void testACopyIsDecidedByItsDestinationAsRequestedWhateverTheHeaderForm() throws Exception {
    when(guard.getPathSpace(startsWith(TEAM_DOCUMENTS + "/"))).thenReturn(space);
    String destination = "/jcr/" + REPO + "/" + PERSONAL + "/jcr/" + REPO + "/collaboration" + TEAM_DOCUMENTS + "/copy.docx";

    Response copy = webDavService.copy(REPO, PERSONAL, destination, null, null, null, null, uriInfo, null);

    assertEquals(HTTPStatus.FORBIDDEN, copy.getStatus());
    assertEquals(CODE, copy.getEntity());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "copy", "mary", "legacyWebDAV"));
  }

  /**
   * A Destination whose escape cannot be read is read as sent: a COPY into a
   * protected drive is still refused with its code and logged
   */
  @Test
  public void testACopyWhoseDestinationEscapeCannotBeReadIsReadAsSent() throws Exception {
    when(guard.getPathSpace(startsWith(TEAM_DOCUMENTS + "/"))).thenReturn(space);
    String destination = "http://localhost:8080/rest/private/jcr/repository/collaboration" + TEAM_DOCUMENTS + "/50%.docx";

    Response copy = webDavService.copy(REPO, PERSONAL, destination, null, null, null, null, uriInfo, null);

    assertEquals(HTTPStatus.FORBIDDEN, copy.getStatus());
    assertEquals(CODE, copy.getEntity());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "copy", "mary", "legacyWebDAV"));
  }

  /**
   * With the legacy WebDAV restricted to the users' and the groups' folders,
   * a COPY whose Destination, in the form the method rewrites, resolves to
   * another folder through a link is refused where the copy would write
   */
  @Test
  public void testARestrictedDestinationIsDecidedWhereTheRewrittenCopyWrites() throws Exception {
    ExoFeatureService featureService = mock(ExoFeatureService.class);
    when(featureService.isActiveFeature(anyString())).thenReturn(false);
    setField("exoFeatureService", featureService);
    javax.jcr.Session userSession = document.getSession();
    ExtendedNode siteFolder = node("siteFolderId");
    when(siteFolder.getPath()).thenReturn("/sites/intranet/documents");
    when(siteFolder.getSession()).thenReturn(userSession);
    String siteLink = "/Users/m___/ma___/mar___/mary/Private/Intranet";
    doReturn(siteFolder).when(nodeFinder).getItem("collaboration", siteLink, true);
    String destination = "/jcr/" + REPO + "/" + PERSONAL + "/jcr/" + REPO + "/collaboration" + siteLink + "/copy.docx";

    Response copy = webDavService.copy(REPO, PERSONAL, destination, null, null, null, null, uriInfo, null);

    assertEquals(HTTPStatus.FORBIDDEN, copy.getStatus());
    assertNull(copy.getEntity());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(anyLong(), any(), any(), any(), any()), never());
  }

  /**
   * "Keep documents inside the space" answers a COPY before the method
   * resolves its rewritable Destination: a reader of a protected drive is
   * refused with the code in either header form, through a link of the drive
   * to a restricted folder, or under a name the repository cannot parse
   */
  @Test
  public void testACopyIntoAProtectedDriveIsRefusedBeforeItsDestinationIsResolved() throws Exception {
    ExoFeatureService featureService = mock(ExoFeatureService.class);
    when(featureService.isActiveFeature(anyString())).thenReturn(false);
    setField("exoFeatureService", featureService);
    when(guard.getPathSpace(startsWith(TEAM_DOCUMENTS + "/"))).thenReturn(space);
    javax.jcr.Session userSession = document.getSession();
    ExtendedNode siteFolder = node("siteFolderId");
    when(siteFolder.getPath()).thenReturn("/sites/intranet/documents");
    when(siteFolder.getSession()).thenReturn(userSession);
    doReturn(siteFolder).when(nodeFinder).getItem("collaboration", TEAM_DOCUMENTS + "/SiteLink", true);
    RuntimeException unparsable = parserReaction("/Archive [old]");
    doThrow(unparsable).when(nodeFinder).getItem(eq("collaboration"), eq(TEAM_DOCUMENTS + "/Archive [old]"), anyBoolean());
    String prefix = "/jcr/" + REPO + "/" + PERSONAL + "/jcr/" + REPO + "/collaboration";

    Response throughALink = webDavService.copy(REPO, PERSONAL, prefix + TEAM_DOCUMENTS + "/SiteLink/x.docx", null, null, null, null, uriInfo, null);
    Response unparsableName = webDavService.copy(REPO, PERSONAL, prefix + TEAM_DOCUMENTS + "/Archive [old]/x.docx", null, null, null, null, uriInfo, null);

    assertEquals(HTTPStatus.FORBIDDEN, throughALink.getStatus());
    assertEquals(CODE, throughALink.getEntity());
    assertEquals(HTTPStatus.FORBIDDEN, unparsableName.getStatus());
    assertEquals(CODE, unparsableName.getEntity());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "copy", "mary", "legacyWebDAV"), times(2));
  }

  /**
   * With the legacy WebDAV restricted to the users' and the groups' folders, a
   * COPY or a MOVE is answered by "Keep documents inside the space" first,
   * then by the restriction: a document of a protected space sent to a site
   * folder is refused with the code and logged by both methods, and a COPY
   * to a site folder whose Destination escape cannot be read reaches the
   * restriction
   */
  @Test
  public void testACopyAndAMoveAreAnsweredInTheSameOrderWhileTheLegacyWebdavIsRestricted() throws Exception {
    ExoFeatureService featureService = mock(ExoFeatureService.class);
    when(featureService.isActiveFeature(anyString())).thenReturn(false);
    setField("exoFeatureService", featureService);
    String sites = "http://localhost:8080/rest/private/jcr/repository/collaboration/sites/intranet/documents/";

    Response copy = webDavService.copy(REPO, PROTECTED, sites + "report.docx", null, null, null, null, uriInfo, null);
    Response move = webDavService.move(REPO, PROTECTED, sites + "report.docx", null, null, null, null, uriInfo, null);
    Response badEscape = webDavService.copy(REPO, PERSONAL, sites + "50%.docx", null, null, null, null, uriInfo, null);

    assertEquals(HTTPStatus.FORBIDDEN, copy.getStatus());
    assertEquals(CODE, copy.getEntity());
    assertEquals(HTTPStatus.FORBIDDEN, move.getStatus());
    assertEquals(CODE, move.getEntity());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "copy", "mary", "legacyWebDAV"));
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "move", "mary", "legacyWebDAV"));
    assertEquals(HTTPStatus.FORBIDDEN, badEscape.getStatus());
    assertNull(badEscape.getEntity());
  }

  /**
   * A COPY to a folder outside every space whose Destination names a file
   * with an escape the rewrite cannot read ("50%.docx") goes on to the
   * repository's copy with its Destination as sent, as any other
   */
  @Test
  public void testACopyWhoseDestinationTheRewriteCannotReadGoesOnAsSent() throws Exception {
    Response applied = Response.ok().build();
    doReturn(applied).when(webDavService).copyThroughJcr(any(), any(), any(), any(), any(), any(), any(), any(), any());
    String destination = "http://localhost:8080/rest/private/jcr/repository/collaboration/Users/m___/ma___/mar___/mary/Private/50%.docx";

    webDavService.copy(REPO, PERSONAL, destination, null, null, null, null, uriInfo, null);

    verify(webDavService).copyThroughJcr(eq(REPO), any(), eq(destination), any(), any(), any(), any(), any(), any());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(anyLong(), any(), any(), any(), any()), never());
  }

  /**
   * A rewritten Destination starts with the repository's name, which every
   * reader of a Destination cuts it at: under a personal folder named after
   * the repository, holding a protected drive's path below it, jcr's own COPY
   * copies to the path the check decided
   */
  @Test
  public void testARewrittenDestinationIsCopiedWhereTheCheckDecidedIt() throws Exception {
    when(guard.getPathSpace(startsWith(TEAM_DOCUMENTS + "/"))).thenReturn(space);
    String mimic = "/Users/m___/ma___/mar___/mary/Private/" + REPO + "/collaboration" + TEAM_DOCUMENTS;
    javax.jcr.Session userSession = document.getSession();
    ExtendedNode mimicFolder = node("mimicFolderId");
    when(mimicFolder.getPath()).thenReturn(mimic);
    when(mimicFolder.getSession()).thenReturn(userSession);
    doReturn(mimicFolder).when(nodeFinder).getItem("collaboration", mimic, true);
    javax.jcr.Session jcrSession = mock(javax.jcr.Session.class);
    Workspace jcrWorkspace = mock(Workspace.class);
    when(jcrWorkspace.getName()).thenReturn("collaboration");
    when(jcrSession.getWorkspace()).thenReturn(jcrWorkspace);
    javax.jcr.Node root = mock(javax.jcr.Node.class);
    when(jcrSession.getRootNode()).thenReturn(root);
    when(jcrSession.getItem(anyString())).thenReturn(mimicFolder);
    doReturn(jcrSession).when(webDavService).getWritingSession(any(), any(), any());
    invokeJcr(doReturn(jcrSession).when(webDavService), "session", new Class<?>[] { String.class, String.class, List.class }, anyString(), anyString(), any());
    invokeJcr(doReturn(REPO).when(webDavService), "getRepositoryName", new Class<?>[] { String.class }, anyString());
    UriBuilder base = mock(UriBuilder.class, RETURNS_SELF);
    when(base.build()).thenReturn(new URI("http://localhost:8080/rest/jcr/" + REPO));
    when(uriInfo.getBaseUriBuilder()).thenReturn(base);
    String destination = "/jcr/" + REPO + "/" + PERSONAL + "/jcr/" + REPO + "/collaboration" + mimic + "/x.docx";

    Response copy = webDavService.copy(REPO, PERSONAL, destination, null, null, null, "F", uriInfo, null);

    verify(jcrWorkspace).copy(PERSONAL_PATH, mimic + "/x.docx");
    assertEquals(HTTPStatus.CREATED, copy.getStatus());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(anyLong(), any(), any(), any(), any()), never());
  }

  /**
   * A rewritable Destination is resolved once: the restriction checks the
   * very destination the copy then writes to
   */
  @Test
  public void testARewritableDestinationIsResolvedOnce() throws Exception {
    String folder = "/Users/m___/ma___/mar___/mary/Private/Folder";
    String destination = "/jcr/" + REPO + "/" + PERSONAL + "/jcr/" + REPO + "/collaboration" + folder + "/copy.docx";

    try {
      webDavService.copy(REPO, PERSONAL, destination, null, null, null, null, uriInfo, null);
    } catch (RuntimeException e) {
      // the copy goes on past the checks, into a request these mocks do not build
    }

    verify(nodeFinder, times(1)).getItem("collaboration", folder, true);
  }

  @Test
  public void testAMethodGoesOnOutsideEverySpace() throws Exception {
    Response applied = Response.ok().build();
    doReturn(applied).when(webDavService).proppatchProperties(any(), any(), any(), any(), any(), any());

    assertSame(applied, webDavService.proppatch(REPO, PERSONAL, null, null, null, titleUpdate()));
    verify(guard).getDocumentSpace(document);
    verify(guard, never()).isDocumentsKeptInside(any());
  }

  /**
   * A link outside the space's drive is decided as its target: the method
   * would act on the space's document
   */
  @Test
  public void testALinkToADocumentOfASpaceKeepingItsDocumentsInsideIsRefused() throws Exception {
    when(guard.getDocumentSpace(document)).thenReturn(space);

    Response response = webDavService.move(REPO, PERSONAL, null, null, null, null, null, null, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    assertEquals(CODE, response.getEntity());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "move", "mary", "legacyWebDAV"));
  }

  /**
   * A MOVE of a shortcut stays refused within its user's own personal drive,
   * where the documents move lets it go (D-13's reach): the legacy MOVE
   * resolves the path's final shortcut to its target (convertRepoPath) and
   * moves that target, the space's document. Mutant: a decision that lets a
   * shortcut move within its user's personal drive answers this MOVE with the
   * method's own answer.
   */
  @Test
  public void testAMoveOfAShortcutWithinItsUsersPersonalDriveIsRefused() throws Exception {
    when(guard.getDocumentSpace(document)).thenReturn(space);
    ExtendedNode archive = node("archiveId");
    when(archive.getPath()).thenReturn("/Users/m___/ma___/mar___/mary/Private/Archive");
    when(nodeFinder.getItem("collaboration", "/Users/m___/ma___/mar___/mary/Private/Archive", false)).thenReturn(archive);
    when(nodeFinder.getItem("collaboration", "/Users/m___/ma___/mar___/mary/Private/Archive/report.docx", false))
                                                                                                              .thenThrow(new PathNotFoundException("not yet"));
    String destination = "http://localhost:8080/rest/private/jcr/repository/collaboration/Users/m___/ma___/mar___/mary"
        + "/Private/Archive/report.docx";

    Response response = webDavService.move(REPO, PERSONAL, destination, null, null, null, null, uriInfo, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    assertEquals(CODE, response.getEntity());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "move", "mary", "legacyWebDAV"));
    verify(webDavService, never()).moveThroughJcr(any(), any(), any(), any(), any(), any(), any(), any(), any());
  }

  /**
   * A path not written yet, one the user cannot read, or one that cannot be
   * resolved is decided by its nearest folder: a new file under a link to a
   * folder of the space is refused
   */
  @Test
  public void testAPathNotWrittenYetIsDecidedByItsNearestFolder() throws Exception {
    ExtendedNode folder = node("folderId");
    when(nodeFinder.getItem("collaboration", PERSONAL_PATH, false)).thenThrow(new PathNotFoundException(PERSONAL_PATH));
    when(nodeFinder.getItem("collaboration", "/Users/m___/ma___/mar___/mary/Private", false)).thenThrow(new AccessDeniedException());
    when(nodeFinder.getItem("collaboration", "/Users/m___/ma___/mar___/mary", false)).thenThrow(new RepositoryException("unresolved"));
    when(nodeFinder.getItem("collaboration", "/Users/m___/ma___/mar___", false)).thenReturn(folder);
    when(guard.getDocumentSpace(folder)).thenReturn(space);

    Response response = webDavService.put(REPO, PERSONAL, null, null, null, null, null, null, null, null, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(eq(5L), isNull(), eq("put"), eq("mary"), eq("legacyWebDAV")));
  }

  /**
   * The destination of a COPY or a MOVE is decided by the folder it lands in,
   * a link followed to its target, never by the destination node itself
   */
  @Test
  public void testACopyIntoALinkToAFolderOfASpaceKeepingItsDocumentsInsideIsRefused() throws Exception {
    String destination = "http://localhost:8080/rest/private/jcr/repository/collaboration/Groups/spaces/sales/Documents/link/copy.docx";
    ExtendedNode linkedFolder = node("folderId");
    when(nodeFinder.getItem("collaboration", "/Groups/spaces/sales/Documents/link", false)).thenReturn(linkedFolder);
    when(guard.getDocumentSpace(linkedFolder)).thenReturn(space);

    Response response = webDavService.copy(REPO, PERSONAL, destination, null, null, null, null, uriInfo, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    verify(nodeFinder, never()).getItem(eq("collaboration"), eq("/Groups/spaces/sales/Documents/link/copy.docx"), anyBoolean());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "copy", "mary", "legacyWebDAV"));
  }

  /**
   * Each space of a check is decided on its own: a COPY from a folder of a
   * space that does not keep its documents inside into the drive of one that
   * does is refused, each space's settings read once
   */
  @Test
  public void testEachSpaceOfACheckIsDecidedOnItsOwn() throws Exception {
    Space openSpace = new Space();
    openSpace.setId(6L);
    String source = "collaboration/Groups/spaces/open/Documents/report.docx";
    when(guard.getPathSpace("/Groups/spaces/open/Documents/report.docx")).thenReturn(openSpace);
    when(guard.getDocumentSpace(document)).thenReturn(openSpace);
    when(guard.isDocumentsKeptInside(openSpace)).thenReturn(false);
    when(guard.getPathSpace("/Groups/spaces/team/Documents/copy.docx")).thenReturn(space);
    String destination = "http://localhost:8080/rest/private/jcr/repository/collaboration/Groups/spaces/team/Documents/copy.docx";

    Response response = webDavService.copy(REPO, source, destination, null, null, null, null, uriInfo, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    assertEquals(CODE, response.getEntity());
    verify(guard, times(1)).isDocumentsKeptInside(openSpace);
    verify(guard, times(1)).isDocumentsKeptInside(space);
  }

  @Test
  public void testACopyOrAMoveIntoASpaceKeepingItsDocumentsInsideIsRefused() {
    String destination = "http://localhost:8080/rest/private/jcr/repository/collaboration/Groups/spaces/team/Documents/copy.docx";
    when(guard.getPathSpace("/Groups/spaces/team/Documents/copy.docx")).thenReturn(space);

    Response copy = webDavService.copy(REPO, PERSONAL, destination, null, null, null, null, uriInfo, null);
    Response move = webDavService.move(REPO, PERSONAL, destination, null, null, null, null, null, null);

    assertEquals(HTTPStatus.FORBIDDEN, copy.getStatus());
    assertEquals(CODE, copy.getEntity());
    assertEquals(HTTPStatus.FORBIDDEN, move.getStatus());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "copy", "mary", "legacyWebDAV"));
    audit.verify(() -> SpaceSecurityAudit.actionRefused(5L, "documentId", "move", "mary", "legacyWebDAV"));
  }

  @Test
  public void testAPathWhoseSpaceCannotBeReadIsRefused() {
    when(guard.getPathSpace(PROTECTED_PATH)).thenThrow(new IllegalStateException("unreadable"));

    Response response = webDavService.propfind(REPO, PROTECTED, null, null, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    assertNull(response.getEntity());
  }

  @Test
  public void testTheGuardIsNotAskedForAnAnonymousRequestRefusedFirst() {
    ConversationState.setCurrent(null);
    ExoFeatureService featureService = mock(ExoFeatureService.class);
    when(featureService.isActiveFeature(anyString())).thenReturn(false);
    setFieldQuietly("exoFeatureService", featureService);

    assertNotEquals(HTTPStatus.OK, webDavService.propfind(REPO, PROTECTED, null, null, null).getStatus());
    verifyNoInteractions(guard);
  }

  private HierarchicalProperty titleUpdate() {
    HierarchicalProperty prop = new HierarchicalProperty(new QName("DAV:", "prop"));
    prop.addChild(new HierarchicalProperty(new QName("http://www.exoplatform.com/jcr/exo/1.0", "title", "exo")));
    HierarchicalProperty set = new HierarchicalProperty(new QName("DAV:", "set"));
    set.addChild(prop);
    HierarchicalProperty body = new HierarchicalProperty(new QName("DAV:", "propertyupdate"));
    body.addChild(set);
    return body;
  }

  /**
   * Calls, on the mock or its stubbing, a protected method of jcr's WebDAV
   * service, which this package cannot name
   */
  private static Object invokeJcr(WebDavServiceImpl target, String name, Class<?>[] types, Object... args) throws Exception {
    Method method = org.exoplatform.services.jcr.webdav.WebDavServiceImpl.class.getDeclaredMethod(name, types);
    method.setAccessible(true);
    return method.invoke(target, args);
  }

  private ExtendedNode node(String identifier) throws Exception {
    ExtendedNode node = mock(ExtendedNode.class);
    when(node.isNode()).thenReturn(true);
    when(node.getIdentifier()).thenReturn(identifier);
    return node;
  }

  private void setField(String name, Object value) throws Exception {
    Field field = WebDavServiceImpl.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(webDavService, value);
  }

  private void setFieldQuietly(String name, Object value) {
    try {
      setField(name, value);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
