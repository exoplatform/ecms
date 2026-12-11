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
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

import javax.jcr.AccessDeniedException;
import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.Workspace;
import javax.ws.rs.core.Response;
import javax.xml.namespace.QName;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;

import org.exoplatform.common.http.HTTPStatus;
import org.exoplatform.common.util.HierarchicalProperty;
import org.exoplatform.commons.api.settings.ExoFeatureService;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.link.NodeFinder;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;

/**
 * The legacy WebDAV never changes a document's access list as a property, and
 * applies its space's "Limit Access Management" setting to the ACL method.
 */
public class WebDavServiceImplAccessListTest {

  private static final String REPO_PATH     = "collaboration/Groups/spaces/team/Documents/report.docx";

  private static final String DOCUMENT_PATH = "/Groups/spaces/team/Documents/report.docx";

  private WebDavServiceImpl   webDavService;

  private DocumentSpaceGuard  guard;

  private Node                document;

  private NodeFinder          nodeFinder;

  @Before
  public void setUp() throws Exception {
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
    repositoryEntry.setName("repository");
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);

    document = mock(Node.class);
    Session userSession = mock(Session.class);
    Workspace workspace = mock(Workspace.class);
    when(workspace.getName()).thenReturn("collaboration");
    when(userSession.getWorkspace()).thenReturn(workspace);
    when(document.getSession()).thenReturn(userSession);
    when(document.getPath()).thenReturn(DOCUMENT_PATH);
    when(nodeFinder.getItem(anyString(), anyString(), any(Boolean.class))).thenReturn(document);

    guard = mock(DocumentSpaceGuard.class);
    doReturn(guard).when(webDavService).getDocumentSpaceGuard();
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
  }

  @Test
  public void testProppatchOfTheAccessListIsRefusedToEveryone() {
    when(guard.canManageAccess(any(), anyString(), any())).thenReturn(true);
    for (QName accessList : List.of(new QName("http://www.exoplatform.com/jcr/exo/1.0", "permissions", "exo"),
                                    new QName("http://www.exoplatform.com/jcr/exo/1.0", "permissions", "x"),
                                    new QName("exo:", "permissions", "exo"))) {
      HierarchicalProperty prop = new HierarchicalProperty(new QName("DAV:", "prop"));
      prop.addChild(new HierarchicalProperty(accessList));
      HierarchicalProperty set = new HierarchicalProperty(new QName("DAV:", "set"));
      set.addChild(prop);
      HierarchicalProperty body = new HierarchicalProperty(new QName("DAV:", "propertyupdate"));
      body.addChild(set);

      Response response = webDavService.proppatch("repository", REPO_PATH, null, null, null, body);

      assertEquals(accessList.toString(), HTTPStatus.FORBIDDEN, response.getStatus());
    }
  }

  @Test
  public void testProppatchOfAnotherPropertyIsApplied() {
    Response applied = Response.ok().build();
    doReturn(applied).when(webDavService).proppatchProperties(any(), any(), any(), any(), any(), any());
    HierarchicalProperty prop = new HierarchicalProperty(new QName("DAV:", "prop"));
    prop.addChild(new HierarchicalProperty(new QName("http://www.exoplatform.com/jcr/exo/1.0", "title", "exo")));
    HierarchicalProperty set = new HierarchicalProperty(new QName("DAV:", "set"));
    set.addChild(prop);
    HierarchicalProperty body = new HierarchicalProperty(new QName("DAV:", "propertyupdate"));
    body.addChild(set);

    assertSame(applied, webDavService.proppatch("repository", REPO_PATH, null, null, null, body));
  }

  /**
   * A shortcut's target is set where it is created: setting or removing its
   * exo:uuid, exo:workspace or exo:primaryType, whatever the namespace
   * spelling, answers 409 and writes nothing. The update writes on the node
   * the request's path resolves to, its final shortcut followed one level, so
   * this node is a shortcut when the path's shortcut points at a shortcut.
   * Mutants: without the refusal, or without one of the three names, a
   * repointing update is applied.
   */
  @Test
  public void testProppatchOfAShortcutsTargetIsRefused() throws Exception {
    when(document.isNode()).thenReturn(true);
    when(document.isNodeType("exo:symlink")).thenReturn(true);
    for (String localName : List.of("uuid", "workspace", "primaryType")) {
      for (QName name : List.of(new QName("http://www.exoplatform.com/jcr/exo/1.0", localName, "exo"),
                                new QName("http://www.exoplatform.com/jcr/exo/1.0", localName, "x"),
                                new QName("exo:", localName, "exo"))) {
        for (String update : List.of("set", "remove")) {
          Response response = webDavService.proppatch("repository", REPO_PATH, null, null, null, update(update, name));

          assertEquals(update + " " + name, HTTPStatus.CONFLICT, response.getStatus());
          assertEquals("A shortcut's target cannot be changed", response.getEntity());
        }
      }
    }
    verify(webDavService, never()).proppatchProperties(any(), any(), any(), any(), any(), any());
  }

  /**
   * The same names on a node that is not a shortcut, and another property of
   * a shortcut, are applied. Mutant: refusing by the name alone refuses the
   * document's update.
   */
  @Test
  public void testProppatchOfTheTargetNamesOnADocumentOrOfAShortcutsTitleIsApplied() throws Exception {
    when(document.isNode()).thenReturn(true);
    Response applied = Response.ok().build();
    doReturn(applied).when(webDavService).proppatchProperties(any(), any(), any(), any(), any(), any());
    QName uuid = new QName("http://www.exoplatform.com/jcr/exo/1.0", "uuid", "exo");

    assertSame(applied, webDavService.proppatch("repository", REPO_PATH, null, null, null, update("set", uuid)));

    when(document.isNodeType("exo:symlink")).thenReturn(true);
    QName title = new QName("http://www.exoplatform.com/jcr/exo/1.0", "title", "exo");
    assertSame(applied, webDavService.proppatch("repository", REPO_PATH, null, null, null, update("set", title)));
  }

  /**
   * A node whose type cannot be read is taken for a shortcut. Mutant: the
   * unreadable type read as a document's applies the update.
   */
  @Test
  public void testProppatchOfTheTargetNamesOnANodeOfUnknownTypeIsRefused() throws Exception {
    when(document.isNode()).thenReturn(true);
    when(document.isNodeType("exo:symlink")).thenThrow(new RepositoryException("type"));
    QName uuid = new QName("http://www.exoplatform.com/jcr/exo/1.0", "uuid", "exo");

    Response response = webDavService.proppatch("repository", REPO_PATH, null, null, null, update("set", uuid));

    assertEquals(HTTPStatus.CONFLICT, response.getStatus());
    verify(webDavService, never()).proppatchProperties(any(), any(), any(), any(), any(), any());
  }

  /**
   * A node the user cannot read is left to the update's own answer. No single
   * request reaches this branch: the path's resolution (convertRepoPath) has
   * just read the same node in the same user session, so it is reached only
   * when the node's read changes between the two reads; this test guards it.
   * Mutant: the unreadable node refused instead.
   */
  @Test
  public void testProppatchOfTheTargetNamesOnANodeTheUserCannotReadIsLeftToTheUpdate() throws Exception {
    when(nodeFinder.getItem(anyString(), anyString(), eq(false))).thenThrow(new AccessDeniedException("unreadable"));
    Response answer = Response.status(HTTPStatus.FORBIDDEN).build();
    doReturn(answer).when(webDavService).proppatchProperties(any(), any(), any(), any(), any(), any());
    QName uuid = new QName("http://www.exoplatform.com/jcr/exo/1.0", "uuid", "exo");

    assertSame(answer, webDavService.proppatch("repository", REPO_PATH, null, null, null, update("set", uuid)));
    verify(document, never()).isNodeType(anyString());
  }

  private static HierarchicalProperty update(String kind, QName name) {
    HierarchicalProperty prop = new HierarchicalProperty(new QName("DAV:", "prop"));
    prop.addChild(new HierarchicalProperty(name));
    HierarchicalProperty update = new HierarchicalProperty(new QName("DAV:", kind));
    update.addChild(prop);
    HierarchicalProperty body = new HierarchicalProperty(new QName("DAV:", "propertyupdate"));
    body.addChild(update);
    return body;
  }

  @Test
  public void testAclIsAppliedForAMemberTheSpaceAllows() {
    when(guard.getAccessListChangeRefusal(document, "mary", "legacyWebDAV")).thenReturn(null);
    Response applied = Response.ok().build();
    doReturn(applied).when(webDavService).changeAccessList(any(), any(), any(), any(), any());

    assertSame(applied, webDavService.acl("repository", REPO_PATH, null, null, null));
  }

  @Test
  public void testAclIsRefusedToAMemberTheSpaceRefuses() {
    when(guard.getAccessListChangeRefusal(document, "mary", "legacyWebDAV")).thenReturn(DocumentSpaceGuard.ACCESS_MANAGEMENT_LIMITED);

    Response response = webDavService.acl("repository", REPO_PATH, null, null, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    assertEquals(DocumentSpaceGuard.ACCESS_MANAGEMENT_LIMITED, response.getEntity());
    verify(webDavService, never()).changeAccessList(any(), any(), any(), any(), any());
  }

  @Test
  public void testAclIsRefusedWhenTheSpaceKeepsItsDocumentsInside() {
    when(guard.getAccessListChangeRefusal(document, "mary", "legacyWebDAV")).thenReturn(DocumentSpaceGuard.KEPT_INSIDE_SHARE);

    Response response = webDavService.acl("repository", REPO_PATH, null, null, null);

    assertEquals(HTTPStatus.FORBIDDEN, response.getStatus());
    assertEquals(DocumentSpaceGuard.KEPT_INSIDE_SHARE, response.getEntity());
    verify(webDavService, never()).changeAccessList(any(), any(), any(), any(), any());
  }

  private void setField(String name, Object value) throws Exception {
    Field field = WebDavServiceImpl.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(webDavService, value);
  }
}
