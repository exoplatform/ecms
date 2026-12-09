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
package org.exoplatform.social.plugin.doc.notification.plugin;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.commons.api.notification.NotificationContext;
import org.exoplatform.commons.api.notification.model.NotificationInfo;
import org.exoplatform.commons.api.notification.plugin.NotificationPluginUtils;
import org.exoplatform.commons.api.notification.service.template.TemplateContext;
import org.exoplatform.commons.notification.template.TemplateUtils;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.social.core.activity.model.ExoSocialActivity;
import org.exoplatform.social.core.manager.ActivityManager;

public class DocActivityChildPluginTest {

  /**
   * The key the content transformer of social reads the recipient from. It is
   * spelled out here on purpose: the test pins the contract between the two
   * modules, not this module's own constant.
   */
  private static final String RECIPIENT_KEY = "RECIPIENT";

  private static final String RECIPIENT = "recipient";

  private static final String SENDER = "sender-user";

  private static final String LANGUAGE = "fr";

  private static final String RENDERED_CONTENT = "rendered-content";

  private final List<TemplateContext> renderedContexts = new ArrayList<>();

  private MockedStatic<CommonsUtils> commonsUtils;

  private MockedStatic<NotificationPluginUtils> notificationPluginUtils;

  private MockedStatic<TemplateUtils> templateUtils;

  private ActivityManager activityManager;

  @Before
  public void setUp() {
    activityManager = mock(ActivityManager.class);
    commonsUtils = mockStatic(CommonsUtils.class);
    commonsUtils.when(() -> CommonsUtils.getService(ActivityManager.class)).thenReturn(activityManager);
    notificationPluginUtils = mockStatic(NotificationPluginUtils.class);
    notificationPluginUtils.when(() -> NotificationPluginUtils.getLanguage(anyString())).thenReturn(LANGUAGE);
    templateUtils = mockStatic(TemplateUtils.class);
    templateUtils.when(() -> TemplateUtils.processGroovy(any(TemplateContext.class))).thenAnswer(invocation -> {
      renderedContexts.add(invocation.getArgument(0));
      return RENDERED_CONTENT;
    });
  }

  @After
  public void tearDown() {
    commonsUtils.close();
    notificationPluginUtils.close();
    templateUtils.close();
  }

  @Test
  public void testTemplateContextNamesTheRecipient() {
    ExoSocialActivity activity = activity("activity", "Shared document", false);
    when(activityManager.getActivity("activity")).thenReturn(activity);

    String content = makeContent();

    assertEquals(RENDERED_CONTENT, content);
    assertRecipientNamed("Shared document");
  }

  @Test
  public void testTemplateContextOfACommentNamesTheRecipient() {
    ExoSocialActivity comment = activity("activity", "A comment", true);
    ExoSocialActivity parentActivity = activity("parent", "Shared document", false);
    when(activityManager.getActivity("activity")).thenReturn(comment);
    when(activityManager.getParentActivity(comment)).thenReturn(parentActivity);

    String content = makeContent();

    assertEquals(RENDERED_CONTENT, content);
    assertRecipientNamed("Shared document");
  }

  /**
   * Checks the context the template is processed with: it names the
   * notification's receiver (never its sender), and still carries the plugin,
   * the receiver's language and the title of the activity.
   */
  private void assertRecipientNamed(String activityTitle) {
    assertEquals(1, renderedContexts.size());
    TemplateContext templateContext = renderedContexts.get(0);
    assertEquals("The template context must name the receiver of the notification", RECIPIENT, templateContext.get(RECIPIENT_KEY));
    assertEquals(DocActivityChildPlugin.ID, templateContext.getPluginId());
    assertEquals(LANGUAGE, templateContext.getLanguage());
    assertEquals(activityTitle, templateContext.get("ACTIVITY"));
  }

  private String makeContent() {
    NotificationInfo notification = NotificationInfo.instance().key(DocActivityChildPlugin.ID).setId("1");
    notification.setFrom(SENDER);
    notification.setTo(RECIPIENT);
    notification.with(DocActivityChildPlugin.ACTIVITY_ID.getKey(), "activity");
    NotificationContext notificationContext = mock(NotificationContext.class);
    when(notificationContext.getNotificationInfo()).thenReturn(notification);
    return new DocActivityChildPlugin(new InitParams()).makeContent(notificationContext);
  }

  private ExoSocialActivity activity(String id, String title, boolean comment) {
    ExoSocialActivity activity = mock(ExoSocialActivity.class);
    when(activity.getId()).thenReturn(id);
    when(activity.getTitle()).thenReturn(title);
    when(activity.isComment()).thenReturn(comment);
    return activity;
  }

}
