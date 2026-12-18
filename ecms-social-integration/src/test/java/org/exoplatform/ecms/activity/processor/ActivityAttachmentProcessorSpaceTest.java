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
package org.exoplatform.ecms.activity.processor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;

import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.Property;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.container.xml.InitParams;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.wcm.core.NodeLocation;
import org.exoplatform.social.core.activity.model.ActivityFile;
import org.exoplatform.social.core.activity.model.ExoSocialActivity;
import org.exoplatform.social.core.activity.model.ExoSocialActivityImpl;
import org.exoplatform.social.core.space.model.Space;

/**
 * The processor that builds an activity's files keeps with each the id of the
 * space whose drive holds its document, as the documents rules read it; the
 * activity's answer marks the file from it at each answer, so the processor,
 * whose files the activity cache holds, marks nothing itself (EXO-93225, note
 * 55892, D-24).
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class ActivityAttachmentProcessorSpaceTest {

  private static final String         PATH = "/Groups/spaces/team/Documents/report.docx";

  @Mock
  private TrashService                trashService;

  @Mock
  private DocumentSpaceGuard          guard;

  @Mock
  private Node                        document;

  private MockedStatic<NodeLocation>  nodeLocation;

  private ActivityAttachmentProcessor processor;

  private Space                       space;

  @Before
  public void setUp() throws Exception {
    processor = spy(new ActivityAttachmentProcessor(trashService, new InitParams()));
    doReturn(guard).when(processor).getDocumentSpaceGuard();
    nodeLocation = mockStatic(NodeLocation.class);
    nodeLocation.when(() -> NodeLocation.getNodeByLocation(any())).thenReturn(document);
    when(document.isNodeType("mix:referenceable")).thenReturn(true);
    when(document.getUUID()).thenReturn("document-id");
    when(document.getName()).thenReturn("report.docx");
    when(document.getPath()).thenReturn(PATH);
    Property dateModified = mock(Property.class);
    when(dateModified.getDate()).thenReturn(Calendar.getInstance());
    when(document.getProperty(ActivityAttachmentProcessor.EXO_DATE_MODIFIED)).thenReturn(dateModified);
    space = new Space();
    space.setId(5L);
  }

  @After
  public void tearDown() {
    nodeLocation.close();
  }

  /**
   * Mutants: the space id not kept, the file marked by the processor.
   */
  @Test
  public void testAFileKeepsTheIdOfTheSpaceHoldingItsDocument() throws Exception {
    when(guard.getDocumentSpace(document)).thenReturn(space);

    ActivityFile file = processedFile();

    assertEquals("5", file.getSpaceId());
    assertFalse(file.isKeptInsideSpace());
  }

  /**
   * A document whose space cannot be read as the documents rules read it, a
   * shortcut whose target is gone, is read by its own path. Mutant: the id left
   * out on that failure.
   */
  @Test
  public void testAFileWhoseSpaceCannotBeResolvedIsReadByItsPath() throws Exception {
    when(guard.getDocumentSpace(document)).thenThrow(new ItemNotFoundException("gone"));
    when(guard.getPathSpace(PATH)).thenReturn(space);

    assertEquals("5", processedFile().getSpaceId());
  }

  @Test
  public void testAFileOfNoSpaceKeepsNoSpaceId() throws Exception {
    when(guard.getDocumentSpace(document)).thenReturn(null);

    ActivityFile file = processedFile();

    assertNull(file.getSpaceId());
    assertFalse(file.isDeleted());
  }

  private ActivityFile processedFile() {
    ExoSocialActivity activity = new ExoSocialActivityImpl();
    Map<String, String> templateParams = new HashMap<>();
    templateParams.put("workspace", "collaboration");
    templateParams.put("repository", "repository");
    templateParams.put("DOCPATH", PATH);
    templateParams.put("id", "document-id");
    activity.setTemplateParams(templateParams);

    processor.processActivity(activity);

    assertEquals(1, activity.getFiles().size());
    return activity.getFiles().get(0);
  }
}
