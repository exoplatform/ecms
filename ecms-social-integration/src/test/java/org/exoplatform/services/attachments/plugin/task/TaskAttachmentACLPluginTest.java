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
package org.exoplatform.services.attachments.plugin.task;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.task.dto.ProjectDto;
import org.exoplatform.task.dto.StatusDto;
import org.exoplatform.task.dto.TaskDto;
import org.exoplatform.task.service.TaskService;

/**
 * Pins that the files of a task follow the task's own rule for its creator
 * (EXO-97360).
 */
public class TaskAttachmentACLPluginTest {

  private static final long       MAKER_ID        = 5;

  private final TaskService       taskService     = mock(TaskService.class);

  private final IdentityManager   identityManager = mock(IdentityManager.class);

  private TaskAttachmentACLPlugin plugin;

  /**
   * A task created by "maker", in a project of the space alpha.
   *
   * @throws Exception never
   */
  @Before
  public void setUp() throws Exception {
    ProjectDto project = new ProjectDto();
    project.setId(3);
    project.setManager(new HashSet<>(Set.of("manager:/spaces/alpha")));
    project.setParticipator(new HashSet<>(Set.of("member:/spaces/alpha")));
    StatusDto status = new StatusDto();
    status.setProject(project);
    TaskDto task = new TaskDto();
    task.setId(7);
    task.setCreatedBy("maker");
    task.setStatus(status);
    when(taskService.getTask(7)).thenReturn(task);
    when(identityManager.getIdentity("5")).thenReturn(new org.exoplatform.social.core.identity.model.Identity("organization",
                                                                                                              "maker"));
    when(identityManager.getIdentity("6")).thenReturn(new org.exoplatform.social.core.identity.model.Identity("organization",
                                                                                                              "stranger"));
    plugin = new TaskAttachmentACLPlugin(taskService, identityManager);
  }

  /**
   * Signs the user out.
   */
  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
  }

  /**
   * A creator outside the space reaches no file of the task. Mutant: admitting
   * the creator whatever their space.
   */
  @Test
  public void aCreatorOutsideTheSpaceReachesNoFile() {
    signIn(new Identity("maker"));
    assertRights(false, MAKER_ID);
  }

  /**
   * The requester of a process request, whose task keeps its creator's access,
   * reaches its files from outside the space, and nobody else does through
   * that access. Mutants: leaving the kept access out, or not checking that
   * the user is the creator.
   */
  @Test
  public void aCreatorWithKeptAccessReachesTheFiles() {
    when(taskService.isCreatorAccessKept(7)).thenReturn(true);
    signIn(new Identity("maker"));
    assertRights(true, MAKER_ID);
    signIn(new Identity("stranger"));
    assertRights(false, 6);
  }

  /**
   * A creator who is a member of the space reaches the files.
   */
  @Test
  public void aCreatorInTheSpaceReachesTheFiles() {
    signIn(new Identity("maker", List.of(new MembershipEntry("/spaces/alpha", "member"))));
    assertRights(true, MAKER_ID);
  }

  private void signIn(Identity identity) {
    ConversationState.setCurrent(new ConversationState(identity));
  }

  private void assertRights(boolean expected, long userIdentityId) {
    assertEquals("view", expected, plugin.canView(userIdentityId, "task", "7"));
    assertEquals("edit", expected, plugin.canEdit(userIdentityId, "task", "7"));
    assertEquals("detach", expected, plugin.canDetach(userIdentityId, "task", "7"));
  }
}
