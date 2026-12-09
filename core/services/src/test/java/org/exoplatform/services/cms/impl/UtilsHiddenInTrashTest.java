/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, see<http://www.gnu.org/licenses/>.
 */
package org.exoplatform.services.cms.impl;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.util.List;

import javax.jcr.Node;
import javax.jcr.RepositoryException;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;

/**
 * {@link Utils#isHiddenInTrash(Node)} tells a connector, for the identity of
 * the current request, whether a node in the trash is out of its reach, and
 * fails closed when the node can't be tested (EXO-93306).
 */
public class UtilsHiddenInTrashTest {

  private MockedStatic<WCMCoreUtils> wcmCoreUtils;

  private TrashService               trashService;

  private Node                       node;

  @Before
  public void setUp() {
    trashService = mock(TrashService.class);
    node = mock(Node.class);
    wcmCoreUtils = mockStatic(WCMCoreUtils.class);
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(TrashService.class)).thenReturn(trashService);
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
    wcmCoreUtils.close();
  }

  @Test
  public void testANodeOutOfTheTrashIsNotHidden() throws Exception {
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertFalse(Utils.isHiddenInTrash(node));
  }

  @Test
  public void testANodeInTheTrashIsHiddenFromAUser() throws Exception {
    when(trashService.isInTrash(node)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertTrue(Utils.isHiddenInTrash(node));
  }

  @Test
  public void testANodeInTheTrashIsHiddenWithoutConversationState() throws Exception {
    when(trashService.isInTrash(node)).thenReturn(true);

    assertTrue(Utils.isHiddenInTrash(node));
  }

  @Test
  public void testANodeInTheTrashIsNotHiddenFromAnAdministrator() throws Exception {
    when(trashService.isInTrash(node)).thenReturn(true);
    ConversationState.setCurrent(new ConversationState(administrator()));

    assertFalse(Utils.isHiddenInTrash(node));
  }

  @Test
  public void testANodeThatCannotBeTestedIsHiddenFromAUser() throws Exception {
    when(trashService.isInTrash(node)).thenThrow(new RepositoryException("down"));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    assertTrue(Utils.isHiddenInTrash(node));
  }

  @Test
  public void testANodeThatCannotBeTestedIsHiddenFromAnAdministrator() throws Exception {
    when(trashService.isInTrash(node)).thenThrow(new RepositoryException("down"));
    ConversationState.setCurrent(new ConversationState(administrator()));

    assertTrue(Utils.isHiddenInTrash(node));
  }

  private static Identity administrator() {
    return new Identity("root", List.of(new MembershipEntry("/platform/administrators", "member")));
  }
}
