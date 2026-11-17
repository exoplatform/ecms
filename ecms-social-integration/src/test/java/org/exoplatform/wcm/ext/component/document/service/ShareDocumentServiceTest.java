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
package org.exoplatform.wcm.ext.component.document.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.Workspace;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.services.cms.BasePath;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.AccessControlEntry;
import org.exoplatform.services.jcr.access.AccessControlList;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.social.core.activity.model.ActivityStream;
import org.exoplatform.social.core.activity.model.ActivityStreamImpl;
import org.exoplatform.social.core.activity.model.ExoSocialActivity;
import org.exoplatform.social.core.activity.model.ExoSocialActivityImpl;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.manager.ActivityManager;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.wcm.ext.component.activity.listener.Utils;

@RunWith(MockitoJUnitRunner.Silent.class)
public class ShareDocumentServiceTest {

  private static final String                                          SHARER        = "mary";

  private static final String                                          WORKSPACE     = "collaboration";

  private static final String                                          READABLE_ID   = "readable";

  private static final String                                          UNREADABLE_ID = "unreadable";

  private static final String                                          SPACE_GROUP   = "/spaces/test";

  @Mock
  private RepositoryService                                            repositoryService;

  @Mock
  private LinkManager                                                  linkManager;

  @Mock
  private IdentityManager                                              identityManager;

  @Mock
  private ActivityManager                                              activityManager;

  @Mock
  private SpaceService                                                 spaceService;

  @Mock
  private SessionProviderService                                       sessionProviderService;

  private MockedStatic<WCMCoreUtils>                                   wcmCoreUtils;

  private MockedStatic<Utils>                                          activityUtils;

  private MockedStatic<org.exoplatform.services.wcm.utils.Utils>       wcmUtils;

  private ShareDocumentService                                         shareDocumentService;

  private TrashService                                                 trashService;

  private ManageableRepository                                         repository;

  private org.exoplatform.services.cms.documents.security.DocumentGrantOperation grantOperation;

  /** The service as it runs, with no method stubbed, for the trash guards */
  private ShareDocumentService                                         plainShareDocumentService;

  private Node                                                         readableNode;

  private Node                                                         unreadableNode;

  @Before
  public void setUp() throws Exception {
    shareDocumentService = spy(new ShareDocumentService(repositoryService,
                                                        linkManager,
                                                        identityManager,
                                                        activityManager,
                                                        spaceService,
                                                        sessionProviderService));
    // The document's space allows every grant: these tests pin the read check
    org.exoplatform.services.cms.documents.security.DocumentSpaceGuard guard = org.mockito.Mockito.mock(org.exoplatform.services.cms.documents.security.DocumentSpaceGuard.class);
    grantOperation = org.mockito.Mockito.mock(org.exoplatform.services.cms.documents.security.DocumentGrantOperation.class);
    org.mockito.Mockito.lenient()
                         .when(guard.newGrantOperation(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                         .thenReturn(grantOperation);
    org.mockito.Mockito.lenient()
                         .when(grantOperation.canGrant(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                         .thenReturn(true);
    org.mockito.Mockito.doReturn(guard).when(shareDocumentService).getDocumentSpaceGuard();
    doReturn(true).when(shareDocumentService).canRead(SHARER, WORKSPACE, READABLE_ID);
    doReturn(false).when(shareDocumentService).canRead(SHARER, WORKSPACE, UNREADABLE_ID);

    // the documents as the system session reads them, and the space's copy
    readableNode = mock(Node.class, RETURNS_DEEP_STUBS);
    unreadableNode = mock(Node.class, RETURNS_DEEP_STUBS);
    Node copy = mock(Node.class, RETURNS_DEEP_STUBS);
    when(readableNode.getSession().getNodeByUUID("copy")).thenReturn(copy);
    when(unreadableNode.getSession().getNodeByUUID("copy")).thenReturn(copy);
    when(copy.getSession().getRepository()).thenReturn(mock(ManageableRepository.class, RETURNS_DEEP_STUBS));
    doReturn("copy").when(shareDocumentService).publishDocumentToSpace(anyString(), any(), anyString(), any(), anyBoolean());
    ExtendedSession systemSession = mock(ExtendedSession.class);
    when(systemSession.getNodeByIdentifier(READABLE_ID)).thenReturn(readableNode);
    when(systemSession.getNodeByIdentifier(UNREADABLE_ID)).thenReturn(unreadableNode);
    SessionProvider systemProvider = mock(SessionProvider.class);
    when(systemProvider.getSession(any(), any())).thenReturn(systemSession);
    wcmCoreUtils = mockStatic(WCMCoreUtils.class);
    wcmCoreUtils.when(WCMCoreUtils::getSystemSessionProvider).thenReturn(systemProvider);
    activityUtils = mockStatic(Utils.class);
    wcmUtils = mockStatic(org.exoplatform.services.wcm.utils.Utils.class);

    // the trash, and the repository whose default workspace the trash guards read
    trashService = mock(TrashService.class);
    repository = mock(ManageableRepository.class);
    RepositoryEntry repositoryEntry = new RepositoryEntry();
    repositoryEntry.setName("repository");
    repositoryEntry.setDefaultWorkspaceName(WORKSPACE);
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(TrashService.class)).thenReturn(trashService);
    plainShareDocumentService = new ShareDocumentService(repositoryService,
                                                         linkManager,
                                                         identityManager,
                                                         activityManager,
                                                         spaceService,
                                                         sessionProviderService) {
      @Override
      protected org.exoplatform.services.cms.documents.security.DocumentSpaceGuard getDocumentSpaceGuard() {
        return guard;
      }
    };

    Space space = new Space();
    space.setGroupId("/spaces/team");
    when(spaceService.getSpaceByPrettyName("team")).thenReturn(space);
    when(spaceService.canRedactOnSpace(space, SHARER)).thenReturn(true);
    Identity sharer = new Identity("1");
    sharer.setRemoteId(SHARER);
    when(identityManager.getIdentity("1")).thenReturn(sharer);
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
    wcmUtils.close();
    activityUtils.close();
    wcmCoreUtils.close();
  }

  /**
   * Of the documents an activity names, only those its sharer can read are
   * copied to the target space and named by the shared activity.
   */
  @Test
  public void onlyTheDocumentsTheSharerCanReadAreSharedToTheSpace() throws Exception {
    ExoSocialActivity originalActivity = mock(ExoSocialActivity.class);
    when(originalActivity.getTemplateParams()).thenReturn(Map.of(ShareDocumentService.WORKSPACE,
                                                                 WORKSPACE + "|@|" + WORKSPACE,
                                                                 ShareDocumentService.ID,
                                                                 UNREADABLE_ID + "|@|" + READABLE_ID));
    when(activityManager.getActivity("original")).thenReturn(originalActivity);
    ExoSocialActivity sharedActivity = mock(ExoSocialActivity.class);
    ActivityStream stream = mock(ActivityStream.class);
    when(stream.getPrettyId()).thenReturn("team");
    when(sharedActivity.getActivityStream()).thenReturn(stream);
    when(sharedActivity.getPosterId()).thenReturn("1");
    when(sharedActivity.getTemplateParams()).thenReturn(new HashMap<>(Map.of("originalActivityId", "original")));

    shareDocumentService.shareDocumentActivityToSpace(sharedActivity);

    verify(shareDocumentService).publishDocumentToSpace(eq("/spaces/team"), eq(readableNode), anyString(), any(), anyBoolean());
    verify(shareDocumentService, never()).publishDocumentToSpace(anyString(), eq(unreadableNode), anyString(), any(), anyBoolean());
    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, String>> templateParams = ArgumentCaptor.forClass(Map.class);
    verify(sharedActivity).setTemplateParams(templateParams.capture());
    assertEquals("copy", templateParams.getValue().get(ShareDocumentService.SHARED_TEMPLATE_PARAMS_PREFIX + "id"));
    verify(activityManager).updateActivity(sharedActivity);
  }

  @Test
  public void testADocumentOutsideTheTrashIsSharedToTheSpace() throws Exception {
    Node sharedFolder = spaceSharedFolder();
    ExtendedNode document = document("/Users/john/Private/report.docx");
    Node link = mock(Node.class);
    when(linkManager.createLink(sharedFolder, document)).thenReturn(link);
    when(link.canAddMixin(NodetypeConstant.MIX_REFERENCEABLE)).thenReturn(true);
    when(link.getUUID()).thenReturn("link-uuid");

    String sharedId = plainShareDocumentService.publishDocumentToSpace(SPACE_GROUP, document, "", PermissionType.READ, false);

    assertEquals("link-uuid", sharedId);
    verify(document).setPermission("*:" + SPACE_GROUP, new String[] { PermissionType.READ });
  }

  @Test
  public void testADocumentInTheTrashIsSharedToNoSpace() throws Exception {
    ExtendedNode document = document("/Trash/Users/john/report.docx");
    when(trashService.isInTrash(document)).thenReturn(true);

    String sharedId = plainShareDocumentService.publishDocumentToSpace(SPACE_GROUP, document, "", PermissionType.READ, true);

    assertEquals("", sharedId);
    verify(document, never()).setPermission(anyString(), any(String[].class));
    verify(linkManager, never()).createLink(any(Node.class), any(Node.class));
    verifyNoInteractions(sessionProviderService, repositoryService, activityManager);
  }

  @Test
  public void testAShortcutToADocumentInTheTrashIsSharedToNoSpace() throws Exception {
    Node shortcut = mock(Node.class);
    when(shortcut.getPath()).thenReturn("/Users/john/Private/report.docx");
    when(shortcut.isNodeType(NodetypeConstant.EXO_SYMLINK)).thenReturn(true);
    ExtendedNode document = document("/Trash/Users/mary/report.docx");
    when(linkManager.getTarget(shortcut)).thenReturn(document);
    when(trashService.isInTrash(document)).thenReturn(true);

    String sharedId = plainShareDocumentService.publishDocumentToSpace(SPACE_GROUP, shortcut, "", PermissionType.READ, true);

    assertEquals("", sharedId);
    verify(document, never()).setPermission(anyString(), any(String[].class));
    verify(linkManager, never()).createLink(any(Node.class), any(Node.class));
    verifyNoInteractions(sessionProviderService, repositoryService, activityManager);
  }

  /**
   * The activity names the live file only, and the document in the trash,
   * which its poster reads, keeps the space for its restore, which shares it.
   */
  @Test
  public void testAnActivityIsSharedToASpaceWithoutItsDocumentInTheTrash() throws Exception {
    ShareDocumentService service = spy(plainShareDocumentService);
    // john can read both documents: the one in the trash is left out by the trash guard alone
    doReturn(true).when(service).canRead("john", WORKSPACE, "trashed-id");
    doReturn(true).when(service).canRead("john", WORKSPACE, "live-id");
    ExtendedSession systemSession = activityFiles("trashed-id", "live-id");
    ExoSocialActivity sharedActivity = sharedActivity("1");
    ExtendedNode trashedDocument = trashedDocument("/Trash/Users/john/old.docx", "trashed-id");
    when(systemSession.getNodeByIdentifier("trashed-id")).thenReturn(trashedDocument);
    ExtendedNode liveDocument = liveDocumentShared(service, systemSession, "live-id");
    ExtendedSession posterSession = conversationReading("john", "trashed-id");

    service.shareDocumentActivityToSpace(sharedActivity);

    verify(activityManager).updateActivity(sharedActivity);
    Map<String, String> templateParams = sharedActivity.getTemplateParams();
    assertEquals("live-link-uuid", templateParams.get("Shared_id"));
    assertEquals("/Groups/spaces/test/Documents/Shared/new.docx", templateParams.get("Shared_DOCPATH"));
    assertFalse(templateParams.get("Shared_id").contains(ShareDocumentService.TEMPLATE_PARAMS_SEPARATOR));
    verify(trashService).keepSpaceShare(trashedDocument, SPACE_GROUP);
    verify(trashedDocument).save();
    verify(trashService, never()).keepSpaceShare(eq(liveDocument), anyString());
    verify(posterSession).logout();
  }

  /**
   * The restore of a document in the trash shares it with the spaces kept on
   * it as the system: a space the document's space refuses is not kept, though
   * the poster reads the document. Mutant: keeping it without the decision
   * shares the document at its restore for a refused sharer.
   */
  @Test
  public void testADocumentOfTheTrashKeepsNoSpaceItsOwnSpaceRefusesTheSharer() throws Exception {
    ShareDocumentService service = spy(plainShareDocumentService);
    // john reads both files: the space's decision decides alone
    doReturn(true).when(service).canRead("john", WORKSPACE, "trashed-id");
    doReturn(true).when(service).canRead("john", WORKSPACE, "live-id");
    ExtendedSession systemSession = activityFiles("trashed-id", "live-id");
    ExoSocialActivity sharedActivity = sharedActivity("1");
    ExtendedNode trashedDocument = trashedDocument("/Trash/Groups/spaces/source/old.docx", "trashed-id");
    when(systemSession.getNodeByIdentifier("trashed-id")).thenReturn(trashedDocument);
    when(grantOperation.canGrant(trashedDocument, "*:" + SPACE_GROUP)).thenReturn(false);
    liveDocumentShared(service, systemSession, "live-id");
    conversationReading("john", "trashed-id");

    service.shareDocumentActivityToSpace(sharedActivity);

    verify(grantOperation).canGrant(trashedDocument, "*:" + SPACE_GROUP);
    verify(trashService, never()).keepSpaceShare(any(Node.class), anyString());
    assertEquals("live-link-uuid", sharedActivity.getTemplateParams().get("Shared_id"));
  }

  /**
   * A space whose own READ entry the document in the trash holds is due no
   * grant: it is neither decided nor kept, and the restore leaves its entry in
   * place. Mutant: keeping it shares the document again with a space whose
   * entry was removed since.
   */
  @Test
  public void testASpaceTheDocumentOfTheTrashHoldsIsNeitherDecidedNorKept() throws Exception {
    ShareDocumentService service = spy(plainShareDocumentService);
    doReturn(true).when(service).canRead("john", WORKSPACE, "trashed-id");
    doReturn(true).when(service).canRead("john", WORKSPACE, "live-id");
    ExtendedSession systemSession = activityFiles("trashed-id", "live-id");
    ExoSocialActivity sharedActivity = sharedActivity("1");
    ExtendedNode trashedDocument = trashedDocument("/Trash/Groups/spaces/source/old.docx", "trashed-id");
    holdSpaceEntry(trashedDocument);
    when(systemSession.getNodeByIdentifier("trashed-id")).thenReturn(trashedDocument);
    liveDocumentShared(service, systemSession, "live-id");
    conversationReading("john", "trashed-id");

    service.shareDocumentActivityToSpace(sharedActivity);

    verify(grantOperation, never()).canGrant(eq(trashedDocument), anyString());
    verify(trashService, never()).keepSpaceShare(any(Node.class), anyString());
    assertEquals("live-link-uuid", sharedActivity.getTemplateParams().get("Shared_id"));
  }

  /**
   * The shortcut holds the space's entry, its document in the trash does not:
   * the document's space decides, and the space is kept on the document where
   * it allows it. Mutant: what the shortcut holds read as the document's
   * decides nothing and keeps nothing, so the restore never shares it.
   */
  @Test
  public void testASpaceOnlyTheShortcutHoldsIsDecidedAndKeptOnItsDocumentInTheTrash() throws Exception {
    ShareDocumentService service = spy(plainShareDocumentService);
    doReturn(true).when(service).canRead("john", WORKSPACE, "shortcut-id");
    ExtendedSession systemSession = activityFiles("shortcut-id");
    ExoSocialActivity sharedActivity = sharedActivity("1");
    ExtendedNode shortcut = shortcut(systemSession, "shortcut-id", service);
    holdSpaceEntry(shortcut);
    ExtendedNode trashedDocument = trashedDocument("/Trash/Groups/spaces/source/report.docx", "report-id");
    when(linkManager.getTarget(shortcut, true)).thenReturn(trashedDocument);
    conversationReading("john", "report-id");

    service.shareDocumentActivityToSpace(sharedActivity);

    verify(grantOperation).canGrant(trashedDocument, "*:" + SPACE_GROUP);
    verify(trashService).keepSpaceShare(trashedDocument, SPACE_GROUP);
  }

  /**
   * The document in the trash holds the space's entry, its shortcut does not:
   * the space is neither decided nor kept.
   */
  @Test
  public void testASpaceTheTrashedDocumentOfAShortcutHoldsIsNeitherDecidedNorKept() throws Exception {
    ShareDocumentService service = spy(plainShareDocumentService);
    doReturn(true).when(service).canRead("john", WORKSPACE, "shortcut-id");
    ExtendedSession systemSession = activityFiles("shortcut-id");
    ExoSocialActivity sharedActivity = sharedActivity("1");
    ExtendedNode shortcut = shortcut(systemSession, "shortcut-id", service);
    ExtendedNode trashedDocument = trashedDocument("/Trash/Groups/spaces/source/report.docx", "report-id");
    holdSpaceEntry(trashedDocument);
    when(linkManager.getTarget(shortcut, true)).thenReturn(trashedDocument);
    conversationReading("john", "report-id");

    service.shareDocumentActivityToSpace(sharedActivity);

    verify(grantOperation, never()).canGrant(any(), anyString());
    verify(trashService, never()).keepSpaceShare(any(Node.class), anyString());
  }

  /**
   * A shortcut whose document can't be read shares nothing, and the activity's
   * other files are still shared. The sharer's read check, stubbed here, already
   * refuses such a shortcut: this is the document gone between the two reads.
   */
  @Test
  public void testAShortcutWhoseDocumentIsGoneLeavesTheOtherFilesShared() throws Exception {
    ShareDocumentService service = spy(plainShareDocumentService);
    doReturn(true).when(service).canRead("john", WORKSPACE, "shortcut-id");
    doReturn(true).when(service).canRead("john", WORKSPACE, "live-id");
    ExtendedSession systemSession = activityFiles("shortcut-id", "live-id");
    ExoSocialActivity sharedActivity = sharedActivity("1");
    ExtendedNode shortcut = shortcut(systemSession, "shortcut-id", service);
    when(linkManager.getTarget(shortcut, true)).thenThrow(new ItemNotFoundException("gone"));
    liveDocumentShared(service, systemSession, "live-id");

    service.shareDocumentActivityToSpace(sharedActivity);

    verify(service, never()).publishDocumentToSpace(anyString(), eq(shortcut), anyString(), anyString(), anyBoolean());
    verify(activityManager).updateActivity(sharedActivity);
    assertEquals("live-link-uuid", sharedActivity.getTemplateParams().get("Shared_id"));
  }

  /**
   * A shortcut to a document in the trash, which its poster reads, keeps the
   * space on that document.
   */
  @Test
  public void testAShortcutOfASharedActivityKeepsTheSpaceOnItsDocumentInTheTrash() throws Exception {
    ShareDocumentService service = spy(plainShareDocumentService);
    // john can read both files: the trash guard decides alone
    doReturn(true).when(service).canRead("john", WORKSPACE, "shortcut-id");
    doReturn(true).when(service).canRead("john", WORKSPACE, "live-id");
    ExtendedSession systemSession = activityFiles("shortcut-id", "live-id");
    ExoSocialActivity sharedActivity = sharedActivity("1");
    ExtendedNode shortcut = shortcut(systemSession, "shortcut-id", service);
    ExtendedNode trashedDocument = trashedDocument("/Trash/Users/mary/report.docx", "mary-report-id");
    when(linkManager.getTarget(shortcut, true)).thenReturn(trashedDocument);
    liveDocumentShared(service, systemSession, "live-id");
    conversationReading("john", "mary-report-id");

    service.shareDocumentActivityToSpace(sharedActivity);

    verify(trashService).keepSpaceShare(trashedDocument, SPACE_GROUP);
    verify(trashedDocument).save();
    verify(trashService, never()).keepSpaceShare(eq(shortcut), anyString());
  }

  /**
   * A document of the trash that its poster cannot read keeps nothing, and the
   * activity's other files are still shared.
   */
  @Test
  public void testADocumentOfTheTrashItsPosterCannotReadKeepsNothing() throws Exception {
    ShareDocumentService service = spy(plainShareDocumentService);
    // john can read both files as the sharer's read check sees them: the poster's own session decides alone
    doReturn(true).when(service).canRead("john", WORKSPACE, "trashed-id");
    doReturn(true).when(service).canRead("john", WORKSPACE, "live-id");
    ExtendedSession systemSession = activityFiles("trashed-id", "live-id");
    ExoSocialActivity sharedActivity = sharedActivity("1");
    ExtendedNode trashedDocument = trashedDocument("/Trash/Users/mary/report.docx", "trashed-id");
    when(systemSession.getNodeByIdentifier("trashed-id")).thenReturn(trashedDocument);
    liveDocumentShared(service, systemSession, "live-id");
    ExtendedSession posterSession = conversationReading("john");

    service.shareDocumentActivityToSpace(sharedActivity);

    verify(trashService, never()).keepSpaceShare(any(Node.class), anyString());
    verify(trashedDocument, never()).save();
    verify(posterSession).logout();
    verify(activityManager).updateActivity(sharedActivity);
    assertEquals("live-link-uuid", sharedActivity.getTemplateParams().get("Shared_id"));
  }

  /**
   * A shortcut its poster reads, to a document of the trash its poster cannot
   * read, keeps nothing.
   */
  @Test
  public void testAShortcutToADocumentOfTheTrashItsPosterCannotReadKeepsNothing() throws Exception {
    ShareDocumentService service = spy(plainShareDocumentService);
    // john can read both files as the sharer's read check sees them: the poster's own session decides alone
    doReturn(true).when(service).canRead("john", WORKSPACE, "shortcut-id");
    doReturn(true).when(service).canRead("john", WORKSPACE, "live-id");
    ExtendedSession systemSession = activityFiles("shortcut-id", "live-id");
    ExoSocialActivity sharedActivity = sharedActivity("1");
    ExtendedNode shortcut = shortcut(systemSession, "shortcut-id", service);
    ExtendedNode trashedDocument = trashedDocument("/Trash/Users/mary/report.docx", "mary-report-id");
    when(linkManager.getTarget(shortcut, true)).thenReturn(trashedDocument);
    liveDocumentShared(service, systemSession, "live-id");
    conversationReading("john", "shortcut-id");

    service.shareDocumentActivityToSpace(sharedActivity);

    verify(trashService, never()).keepSpaceShare(any(Node.class), anyString());
    verify(trashedDocument, never()).save();
    assertEquals("live-link-uuid", sharedActivity.getTemplateParams().get("Shared_id"));
  }

  /**
   * An activity shared in a conversation other than its poster's keeps nothing,
   * whatever that conversation's user reads.
   */
  @Test
  public void testAnActivitySharedOutsideItsPosterConversationKeepsNothing() throws Exception {
    ShareDocumentService service = spy(plainShareDocumentService);
    // john can read both files as the sharer's read check sees them: the conversation decides alone
    doReturn(true).when(service).canRead("john", WORKSPACE, "trashed-id");
    doReturn(true).when(service).canRead("john", WORKSPACE, "live-id");
    ExtendedSession systemSession = activityFiles("trashed-id", "live-id");
    ExoSocialActivity sharedActivity = sharedActivity("1");
    ExtendedNode trashedDocument = trashedDocument("/Trash/Users/john/old.docx", "trashed-id");
    when(systemSession.getNodeByIdentifier("trashed-id")).thenReturn(trashedDocument);
    liveDocumentShared(service, systemSession, "live-id");
    conversationReading("mary", "trashed-id");

    service.shareDocumentActivityToSpace(sharedActivity);

    verify(trashService, never()).keepSpaceShare(any(Node.class), anyString());
    verify(repository, never()).login(anyString());
    assertEquals("live-link-uuid", sharedActivity.getTemplateParams().get("Shared_id"));
  }

  /**
   * A document outside the trash that the share service could not share keeps
   * nothing, though its poster reads it
   */
  @Test
  public void testADocumentOutsideTheTrashTheShareServiceCouldNotShareKeepsNothing() throws Exception {
    ShareDocumentService service = spy(plainShareDocumentService);
    // john can read both files: the share service's failure decides alone
    doReturn(true).when(service).canRead("john", WORKSPACE, "failed-id");
    doReturn(true).when(service).canRead("john", WORKSPACE, "live-id");
    ExtendedSession systemSession = activityFiles("failed-id", "live-id");
    ExoSocialActivity sharedActivity = sharedActivity("1");
    ExtendedNode failedDocument = document("/Users/john/Private/failed.docx");
    when(failedDocument.getIdentifier()).thenReturn("failed-id");
    when(systemSession.getNodeByIdentifier("failed-id")).thenReturn(failedDocument);
    conversationReading("john", "failed-id");
    doReturn("").when(service).publishDocumentToSpace(SPACE_GROUP, failedDocument, "", PermissionType.READ, false);
    liveDocumentShared(service, systemSession, "live-id");

    service.shareDocumentActivityToSpace(sharedActivity);

    verify(trashService, never()).keepSpaceShare(any(Node.class), anyString());
    verify(failedDocument, never()).save();
    assertEquals("live-link-uuid", sharedActivity.getTemplateParams().get("Shared_id"));
  }

  /**
   * A document of the trash that cannot keep the space is logged, its session
   * refreshed, and the activity's other files are still shared.
   */
  @Test
  public void testADocumentOfTheTrashThatCannotKeepTheSpaceLeavesTheOtherFilesShared() throws Exception {
    ShareDocumentService service = spy(plainShareDocumentService);
    // john can read both files: the trash guard decides alone
    doReturn(true).when(service).canRead("john", WORKSPACE, "trashed-id");
    doReturn(true).when(service).canRead("john", WORKSPACE, "live-id");
    ExtendedSession systemSession = activityFiles("trashed-id", "live-id");
    ExoSocialActivity sharedActivity = sharedActivity("1");
    ExtendedNode trashedDocument = trashedDocument("/Trash/Users/john/old.docx", "trashed-id");
    when(systemSession.getNodeByIdentifier("trashed-id")).thenReturn(trashedDocument);
    doThrow(new RepositoryException("The node is locked")).when(trashService).keepSpaceShare(trashedDocument, SPACE_GROUP);
    liveDocumentShared(service, systemSession, "live-id");
    conversationReading("john", "trashed-id");

    service.shareDocumentActivityToSpace(sharedActivity);

    verify(trashedDocument.getSession()).refresh(false);
    verify(trashedDocument, never()).save();
    verify(activityManager).updateActivity(sharedActivity);
    assertEquals("live-link-uuid", sharedActivity.getTemplateParams().get("Shared_id"));
  }

  /**
   * The activity of id 1, attaching the files of the given ids, read from the
   * system session this returns
   */
  private ExtendedSession activityFiles(String... ids) throws Exception {
    ExoSocialActivity originalActivity = new ExoSocialActivityImpl();
    originalActivity.setTemplateParams(Map.of("WORKSPACE",
                                              String.join(ShareDocumentService.TEMPLATE_PARAMS_SEPARATOR,
                                                          java.util.Collections.nCopies(ids.length, WORKSPACE)),
                                              "id",
                                              String.join(ShareDocumentService.TEMPLATE_PARAMS_SEPARATOR, ids)));
    when(activityManager.getActivity("1")).thenReturn(originalActivity);
    ExtendedSession systemSession = mock(ExtendedSession.class);
    SessionProvider systemSessionProvider = mock(SessionProvider.class);
    when(systemSessionProvider.getSession(WORKSPACE, repository)).thenReturn(systemSession);
    wcmCoreUtils.when(WCMCoreUtils::getSystemSessionProvider).thenReturn(systemSessionProvider);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    return systemSession;
  }

  /** A live document of the given id, shared to the space as its link new.docx */
  private ExtendedNode liveDocumentShared(ShareDocumentService service, ExtendedSession systemSession, String id) throws Exception {
    ExtendedNode liveDocument = document("/Users/john/Private/new.docx");
    when(systemSession.getNodeByIdentifier(id)).thenReturn(liveDocument);
    doReturn("live-link-uuid").when(service).publishDocumentToSpace(SPACE_GROUP, liveDocument, "", PermissionType.READ, false);
    Node liveLink = sharedLink("/Groups/spaces/test/Documents/Shared/new.docx");
    when(liveDocument.getSession().getNodeByUUID("live-link-uuid")).thenReturn(liveLink);
    return liveDocument;
  }

  /**
   * An activity of the space test, sharing the activity of the given id, posted
   * by john, who may post in that space
   */
  private ExoSocialActivity sharedActivity(String originalActivityId) {
    ExoSocialActivityImpl sharedActivity = new ExoSocialActivityImpl();
    sharedActivity.setId("2");
    sharedActivity.setPosterId("3");
    sharedActivity.setTemplateParams(new HashMap<>(Map.of("originalActivityId", originalActivityId)));
    ActivityStreamImpl activityStream = new ActivityStreamImpl();
    activityStream.setPrettyId("test");
    sharedActivity.setActivityStream(activityStream);
    Space space = new Space();
    space.setGroupId(SPACE_GROUP);
    when(spaceService.getSpaceByPrettyName("test")).thenReturn(space);
    Identity poster = new Identity("3");
    poster.setRemoteId("john");
    when(identityManager.getIdentity("3")).thenReturn(poster);
    when(spaceService.canRedactOnSpace(space, "john")).thenReturn(true);
    return sharedActivity;
  }

  /**
   * The conversation of the given user, whose session of the workspace reads
   * the nodes of the given identifiers and is denied the others
   */
  private ExtendedSession conversationReading(String username, String... readIds) throws Exception {
    ConversationState.setCurrent(new ConversationState(new org.exoplatform.services.security.Identity(username)));
    ExtendedSession session = mock(ExtendedSession.class);
    when(session.getNodeByIdentifier(anyString())).thenThrow(new AccessDeniedException("Access denied for " + username));
    for (String readId : readIds) {
      doReturn(mock(Node.class)).when(session).getNodeByIdentifier(readId);
    }
    when(repository.login(WORKSPACE)).thenReturn(session);
    return session;
  }

  /** Gives a node the space's READ entry, on an access list of its own */
  private void holdSpaceEntry(ExtendedNode node) throws Exception {
    when(node.isNodeType("exo:privilegeable")).thenReturn(true);
    when(node.getACL()).thenReturn(new AccessControlList("root",
                                                         List.of(new AccessControlEntry("*:" + SPACE_GROUP,
                                                                                        PermissionType.READ))));
  }

  /** A document of the trash of the given identifier */
  private ExtendedNode trashedDocument(String path, String id) throws Exception {
    ExtendedNode document = document(path);
    when(document.getIdentifier()).thenReturn(id);
    when(trashService.isInTrash(document)).thenReturn(true);
    return document;
  }

  /**
   * A shortcut of the given identifier, read from the system session, that the
   * share service shares to no space
   */
  private ExtendedNode shortcut(ExtendedSession systemSession, String id, ShareDocumentService service) throws Exception {
    ExtendedNode shortcut = document("/Users/john/Private/report.docx");
    when(shortcut.getIdentifier()).thenReturn(id);
    when(shortcut.isNodeType(NodetypeConstant.EXO_SYMLINK)).thenReturn(true);
    when(systemSession.getNodeByIdentifier(id)).thenReturn(shortcut);
    doReturn("").when(service).publishDocumentToSpace(SPACE_GROUP, shortcut, "", PermissionType.READ, false);
    return shortcut;
  }

  private ExtendedNode document(String path) throws Exception {
    ExtendedNode document = mock(ExtendedNode.class);
    when(document.getPath()).thenReturn(path);
    when(document.getACL()).thenReturn(new AccessControlList());
    Session session = mock(Session.class);
    when(document.getSession()).thenReturn(session);
    Workspace workspace = mock(Workspace.class);
    when(workspace.getName()).thenReturn(WORKSPACE);
    when(session.getWorkspace()).thenReturn(workspace);
    return document;
  }

  /**
   * @return the Shared folder of the space test's Documents
   */
  private Node spaceSharedFolder() throws Exception {
    SessionProvider systemSessionProvider = mock(SessionProvider.class);
    when(sessionProviderService.getSystemSessionProvider(null)).thenReturn(systemSessionProvider);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    Session systemSession = mock(Session.class);
    when(systemSessionProvider.getSession(WORKSPACE, repository)).thenReturn(systemSession);
    NodeHierarchyCreator nodeHierarchyCreator = mock(NodeHierarchyCreator.class);
    when(nodeHierarchyCreator.getJcrPath(BasePath.CMS_GROUPS_PATH)).thenReturn("/Groups");
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(NodeHierarchyCreator.class)).thenReturn(nodeHierarchyCreator);
    Node spaceNode = mock(Node.class);
    when(systemSession.getItem("/Groups" + SPACE_GROUP)).thenReturn(spaceNode);
    Node documentsFolder = mock(Node.class);
    when(spaceNode.getNode("Documents")).thenReturn(documentsFolder);
    when(documentsFolder.hasNode("Shared")).thenReturn(true);
    Node sharedFolder = mock(Node.class);
    when(documentsFolder.getNode("Shared")).thenReturn(sharedFolder);
    return sharedFolder;
  }

  private Node sharedLink(String path) throws Exception {
    Node link = mock(Node.class);
    when(link.getPath()).thenReturn(path);
    Session linkSession = mock(Session.class);
    when(link.getSession()).thenReturn(linkSession);
    when(linkSession.getRepository()).thenReturn(repository);
    Workspace workspace = mock(Workspace.class);
    when(workspace.getName()).thenReturn(WORKSPACE);
    when(linkSession.getWorkspace()).thenReturn(workspace);
    return link;
  }

}
