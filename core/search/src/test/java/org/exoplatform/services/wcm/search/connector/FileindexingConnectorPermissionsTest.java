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
package org.exoplatform.services.wcm.search.connector;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;

import javax.jcr.Session;

import org.junit.Test;

import org.exoplatform.services.jcr.access.AccessControlEntry;
import org.exoplatform.services.jcr.access.AccessControlList;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.config.WorkspaceEntry;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.impl.core.SessionImpl;
import org.exoplatform.services.jcr.impl.core.access.DefaultAccessManagerImpl;

/**
 * Pins the indexed permissions of a file: its owner is indexed only in their
 * own personal folder, where the repository grants the owner every right, so
 * that search never lists a file to its creator elsewhere.
 */
public class FileindexingConnectorPermissionsTest {

  private static final String OWNER = "john";

  @Test
  public void testOwnerIsIndexedInTheirOwnPersonalFolder() throws Exception {
    Set<String> permissions = FileindexingConnector.computePermissions(file("/Users/j___/jo___/joh___/john/Private/f.txt",
                                                                            sessionWithAccessManager()));

    assertEquals(Set.of(OWNER, "*:/platform/administrators"), permissions);
  }

  @Test
  public void testOwnerIsNotIndexedOutsideTheirOwnPersonalFolder() throws Exception {
    for (String path : List.of("/Groups/spaces/sales/Documents/f.txt",
                               "/Users/m___/ma___/mar___/mary/Private/f.txt",
                               "/Users/j___/jo___/joh___/john___/Private/f.txt",
                               "/sites/intranet/f.txt")) {
      Set<String> permissions = FileindexingConnector.computePermissions(file(path, sessionWithAccessManager()));

      assertEquals(path, Set.of("*:/platform/administrators"), permissions);
    }
  }

  @Test
  public void testOwnerIsNotIndexedThroughASessionWithNoAccessManager() throws Exception {
    Set<String> permissions = FileindexingConnector.computePermissions(file("/Users/j___/jo___/joh___/john/Private/f.txt",
                                                                            mock(Session.class)));

    assertEquals(Set.of("*:/platform/administrators"), permissions);
  }

  private static ExtendedNode file(String path, Session session) throws Exception {
    AccessControlList acl = new AccessControlList(OWNER,
                                                  List.of(new AccessControlEntry("*:/platform/administrators",
                                                                                 PermissionType.READ)));
    ExtendedNode node = mock(ExtendedNode.class);
    when(node.getACL()).thenReturn(acl);
    when(node.getPath()).thenReturn(path);
    when(node.getSession()).thenReturn(session);
    return node;
  }

  private static SessionImpl sessionWithAccessManager() throws Exception {
    WorkspaceEntry workspace = new WorkspaceEntry();
    workspace.setName("collaboration");
    SessionImpl session = mock(SessionImpl.class);
    when(session.getAccessManager()).thenReturn(new DefaultAccessManagerImpl(null, workspace));
    return session;
  }

}
