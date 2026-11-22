package org.exoplatform.services.cms.documents.impl;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.container.configuration.ConfigurationManager;
import org.exoplatform.container.xml.PortalContainerInfo;
import org.exoplatform.portal.config.UserPortalConfig;
import org.exoplatform.portal.config.UserPortalConfigService;
import org.exoplatform.portal.config.model.PortalConfig;
import org.exoplatform.services.cms.documents.DocumentService;
import org.exoplatform.services.cms.documents.NewDocumentTemplate;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.drives.ManageDriveService;
import org.exoplatform.services.cms.drives.impl.ManageDriveServiceImpl;
import org.exoplatform.services.cms.impl.Utils;
import org.exoplatform.services.cms.jcrext.activity.ActivityCommonService;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.idgenerator.IDGeneratorService;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.jcr.impl.core.NodeImpl;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.social.core.manager.IdentityManager;
import org.gatein.api.Portal;
import org.gatein.api.navigation.Navigation;
import org.gatein.api.site.SiteId;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import javax.jcr.*;

import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@RunWith(MockitoJUnitRunner.class)
public class DocumentServiceImplTest {
  public static final String ROOT_USERNAME = "root";
  public static final String spaceGroupId = "/spaces/spaceOne";
  @Mock
  ManageDriveService manageDriveService;
  @Mock
  ConfigurationManager configurationManager;
  @Mock
  Portal portal;
  @Mock
  SessionProviderService sessionProviderService;
  @Mock
  RepositoryService repoService;
  @Mock
  NodeHierarchyCreator nodeHierarchyCreator;
  @Mock
  LinkManager linkManager;
  @Mock
  PortalContainerInfo portalContainerInfo;
  @Mock
  OrganizationService organizationService;
  @Mock
  SettingService settingService;
  @Mock
  IdentityManager identityManager;
  @Mock
  IDGeneratorService idGenerator;
  DocumentService documentService;
  @Mock
  ManageableRepository repository;
  @Mock
  RepositoryEntry repositoryEntry;
  @Mock
  SessionProvider sessionProvider;

  @Mock
  Node documentNode;

  @Mock
  UserPortalConfig userPortalConfig;

  @Mock
  TrashService trashService;

  MockedStatic<Utils> UTILS = mockStatic(Utils.class);
  MockedStatic<WCMCoreUtils> WCM_CORE_UTILS = mockStatic(WCMCoreUtils.class);

  @Mock
  Session session;
  @Mock
  private UserPortalConfigService userPortalConfigService;
  private DriveData personalDrive;
  private DriveData usersDrive;
  private DriveData spaceGroupDrive;
  private DriveData generalDrive;

  @Before
  public void setUp() throws Exception {
    documentService = new DocumentServiceImpl(manageDriveService,
                                              configurationManager,
                                              portal,
                                              sessionProviderService,
                                              repoService,
                                              nodeHierarchyCreator,
                                              linkManager,
                                              portalContainerInfo,
                                              organizationService,
                                              settingService,
                                              identityManager,
                                              idGenerator,
                                              trashService);
    when(sessionProviderService.getSystemSessionProvider(any())).thenReturn(sessionProvider);
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(repositoryEntry.getDefaultWorkspaceName()).thenReturn("collaboration");
    when(repoService.getCurrentRepository()).thenReturn(repository);
    when(sessionProvider.getSession(any(), any())).thenReturn(session);
    when(documentNode.getPath()).thenReturn("/path/to/documentNode.txt");
    when(session.getNodeByUUID(anyString())).thenReturn(documentNode);
    when(portalContainerInfo.getContainerName()).thenReturn("portal");


    Navigation spaceNavigation = mock(Navigation.class);
    org.gatein.api.navigation.Node rootNode = mock(org.gatein.api.navigation.Node.class);
    Iterator<org.gatein.api.navigation.Node> iterator = mock(Iterator.class);
    when(iterator.hasNext()).thenReturn(true);
    org.gatein.api.navigation.Node navigationNode = mock(org.gatein.api.navigation.Node.class);
    when(navigationNode.getName()).thenReturn("spaceOne");
    when(iterator.next()).thenReturn(navigationNode);
    when(rootNode.iterator()).thenReturn(iterator);
    when(spaceNavigation.getRootNode(any())).thenReturn(rootNode);
    when(portal.getNavigation(new SiteId(org.gatein.api.site.SiteType.SPACE, spaceGroupId))).thenReturn(spaceNavigation);

    List<String> memberships = Arrays.asList("","","");
    UTILS.when(Utils::getMemberships).thenReturn(memberships);

    PortalConfig portalConfig = mock(PortalConfig.class);
    when(portalConfig.getName()).thenReturn("dw");
    when(userPortalConfigService.getMetaPortal()).thenReturn("dw");
    when(userPortalConfig.getPortalConfig()).thenReturn(portalConfig);
    when(userPortalConfigService.getUserPortalConfig(anyString(), anyString())).thenReturn(userPortalConfig);
    WCM_CORE_UTILS.when(() -> WCMCoreUtils.getService(UserPortalConfigService.class)).thenReturn(userPortalConfigService);
    personalDrive = new DriveData();
    personalDrive.setLabel("Personal drive");
    personalDrive.setName("Personal drive");
    personalDrive.setHomePath("/Users/r___/ro___/roo___/root/Private");
    when(manageDriveService.getDriveByName(ManageDriveServiceImpl.PERSONAL_DRIVE_NAME)).thenReturn(personalDrive);
    usersDrive = new DriveData();
    usersDrive.setName("Users drive");
    usersDrive.setLabel("Users drive");
    usersDrive.setHomePath("/Groups/platform/users/Documents");
    when(manageDriveService.getDriveByName(ManageDriveServiceImpl.USER_DRIVE_NAME)).thenReturn(usersDrive);
    spaceGroupDrive = new DriveData();
    spaceGroupDrive.setName(".spaces.spaceOne");
    spaceGroupDrive.setLabel("SpaceOne drive");
    spaceGroupDrive.getParameters().put(ManageDriveServiceImpl.DRIVE_PARAMATER_GROUP_ID, spaceGroupId);
    spaceGroupDrive.setHomePath("/Groups/spaces/spaceOne/Documents");
    when(manageDriveService.getDriveByName(".spaces.spaceOne")).thenReturn(spaceGroupDrive);
    generalDrive = new DriveData();
    generalDrive.setHomePath("/sites/dw");
    generalDrive.setLabel("General drive");
    generalDrive.setName("General drive");
    when(manageDriveService.getDriveByUserRoles(ROOT_USERNAME, memberships)).thenReturn(Arrays.asList(personalDrive, usersDrive, spaceGroupDrive, generalDrive));

  }

  @After
  public void tearDown() throws Exception {
    UTILS.close();
    WCM_CORE_UTILS.close();
  }

  @Test
  public void testGetLinkInDocumentsAppByIdentifier() throws Exception {
    String identifier = "docIdentifier";
    String link = documentService.getLinkInDocumentsAppByIdentifier(identifier);
    assertEquals("/portal/dw/documents?path=doc-not-found",link);
    Identity identity = new Identity(ROOT_USERNAME);
    ConversationState.setCurrent(new ConversationState(identity));

    when(documentNode.getPath()).thenReturn("/Users/r___/ro___/roo___/root");
      link = documentService.getLinkInDocumentsAppByIdentifier(identifier);
    assertNotNull(link);
    assertEquals("/portal/dw/documents?documentPreviewId=docIdentifier", link);

    when(documentNode.getPath()).thenReturn("/Groups/spaces/spaceOne/Documents");
    link = documentService.getLinkInDocumentsAppByIdentifier(identifier);
    assertNotNull(link);
    assertEquals("/portal/g/:spaces:spaceOne/spaceOne/documents?documentPreviewId=docIdentifier", link);

    when(documentNode.getPath()).thenReturn("/path/to/an/undefined/drive");
    link = documentService.getLinkInDocumentsAppByIdentifier(identifier);
    assertNotNull(link);
    assertEquals("/portal/dw/documents?path=doc-not-found", link);
  }

  @Test
  public void testGetLinkInDocumentsAppByIdentifierAndDrive() throws Exception {
    String identifier = "docIdentifier";
    String link = documentService.getLinkInDocumentsAppByIdentifier(null, null);
    assertNull(link);

    Identity identity = new Identity(ROOT_USERNAME);
    ConversationState.setCurrent(new ConversationState(identity));

    link = documentService.getLinkInDocumentsAppByIdentifier(identifier, null);
    assertNotNull(link);assertEquals("/portal/dw/documents?path=doc-not-found", link);

    link = documentService.getLinkInDocumentsAppByIdentifier(identifier, personalDrive);
    assertNotNull(link);
    assertEquals("/portal/dw/documents?documentPreviewId=docIdentifier", link);

    link = documentService.getLinkInDocumentsAppByIdentifier(identifier, spaceGroupDrive);
    assertNotNull(link);
    assertEquals("/portal/g/:spaces:spaceOne/spaceOne/documents?documentPreviewId=docIdentifier", link);
  }

  @Test
  public void testGetDriveOfNodeByIdentifier() throws Exception {
    String identifier = "docIdentifier";
    DriveData drive = documentService.getDriveOfNodeByIdentifier(identifier);
    assertNull(drive);
    Identity identity = new Identity(ROOT_USERNAME);
    ConversationState.setCurrent(new ConversationState(identity));

    when(documentNode.getPath()).thenReturn("/Users/r___/ro___/roo___/root");
    drive = documentService.getDriveOfNodeByIdentifier(identifier);
    assertNotNull(drive);
    assertEquals("Personal drive", drive.getLabel());

    when(documentNode.getPath()).thenReturn("/Users/r___/ro___/roo___/anotherUser");
    drive = documentService.getDriveOfNodeByIdentifier(identifier);
    assertNotNull(drive);
    assertEquals("Users drive", drive.getLabel());

    when(documentNode.getPath()).thenReturn("/Groups/spaces/spaceOne/Documents");
    drive = documentService.getDriveOfNodeByIdentifier(identifier);
    assertNotNull(drive);
    assertEquals("SpaceOne drive", drive.getLabel());

    when(documentNode.getPath()).thenReturn("/sites/dw/parentFolder/folder/myDocument.txt");
    drive = documentService.getDriveOfNodeByIdentifier(identifier);
    assertNotNull(drive);
    assertEquals("General drive", drive.getLabel());

  }
  @Test
  public void testGetLinkInDocumentsApp() throws Exception {
    String nodePath = "/Groups/spaces/spaceOne/Documents/FolderA/FolderB";
    when(session.getItem(nodePath)).thenReturn(null);
    String link = documentService.getLinkInDocumentsApp(nodePath, generalDrive);
    assertEquals("", link);
    when(session.getItem(nodePath)).thenThrow(PathNotFoundException.class);
    Node symlinkNode = mock(Node.class);
    Node originNode = mock(Node.class);
    NodeImpl folderB = mock(NodeImpl.class);
    when(session.getItem("/Groups/spaces/spaceOne/Documents/FolderA")).thenReturn(symlinkNode);
    when(symlinkNode.isNodeType(NodetypeConstant.EXO_SYMLINK)).thenReturn(true);
    when(linkManager.getTarget(symlinkNode)).thenReturn(originNode);
    when(originNode.getNode("FolderB")).thenReturn(folderB);
    when(folderB.isNodeType(NodetypeConstant.EXO_SYMLINK)).thenReturn(false);
    when(folderB.isNodeType(NodetypeConstant.NT_FILE)).thenReturn(true);
    String identifier = "docIdentifier";
    when((folderB.getIdentifier())).thenReturn(identifier);
    link = documentService.getLinkInDocumentsApp(nodePath, generalDrive);
    assertTrue(link.contains(identifier));
  }

  @Test
  public void isDocumentTrashed_shouldReturnTrue_whenNodeIsInTrash() throws RepositoryException {
    Node node = mock(Node.class);
    when(trashService.isInTrash(node)).thenReturn(true, false);

    assertTrue(documentService.isDocumentTrashed(node));
    assertFalse(documentService.isDocumentTrashed(node));
  }

  /**
   * A document created from a template is recorded once it is saved: the
   * creation event is broadcast after the save, with the creator as source,
   * because its analytics listener runs asynchronously and reads the node.
   */
  @Test
  public void testCreateDocumentFromTemplateBroadcastsTheCreationAfterTheSave() throws Exception {
    ConversationState.setCurrent(new ConversationState(new Identity("john")));
    ListenerService listenerService = mock(ListenerService.class);
    WCM_CORE_UTILS.when(() -> WCMCoreUtils.getService(ListenerService.class)).thenReturn(listenerService);
    UTILS.when(() -> Utils.cleanNameWithAccents(anyString())).thenReturn("report");
    UTILS.when(() -> Utils.cleanName(anyString())).thenReturn("report");
    Node currentNode = mock(Node.class);
    Node addedNode = mock(Node.class);
    Node content = mock(Node.class);
    when(currentNode.addNode("report", "nt:file")).thenReturn(addedNode);
    when(addedNode.addNode("jcr:content", "nt:resource")).thenReturn(content);
    NewDocumentTemplate template = mock(NewDocumentTemplate.class);
    when(template.getMimeType()).thenReturn("text/plain");

    documentService.createDocumentFromTemplate(currentNode, "Report", template);

    InOrder order = inOrder(listenerService, currentNode);
    order.verify(listenerService).broadcast(ActivityCommonService.FILE_CREATED_ACTIVITY, null, addedNode);
    order.verify(currentNode).save();
    order.verify(listenerService).broadcast(DocumentServiceImpl.CREATE_DOC_NEW_APP, "john", addedNode);
    assertEquals("exo.create.doc.newApp", DocumentServiceImpl.CREATE_DOC_NEW_APP);
  }

  /**
   * Without a known user, a document created from a template is still saved
   * and posted, and no creation event is recorded: an event with no creator
   * would be stored under no member.
   */
  @Test
  public void testCreateDocumentFromTemplateWithoutUserBroadcastsNoCreation() throws Exception {
    ConversationState previous = ConversationState.getCurrent();
    ConversationState.setCurrent(null);
    ListenerService listenerService = mock(ListenerService.class);
    WCM_CORE_UTILS.when(() -> WCMCoreUtils.getService(ListenerService.class)).thenReturn(listenerService);
    UTILS.when(() -> Utils.cleanNameWithAccents(anyString())).thenReturn("report");
    UTILS.when(() -> Utils.cleanName(anyString())).thenReturn("report");
    Node currentNode = mock(Node.class);
    Node addedNode = mock(Node.class);
    when(currentNode.addNode("report", "nt:file")).thenReturn(addedNode);
    when(addedNode.addNode("jcr:content", "nt:resource")).thenReturn(mock(Node.class));
    NewDocumentTemplate template = mock(NewDocumentTemplate.class);
    when(template.getMimeType()).thenReturn("text/plain");

    try {
      documentService.createDocumentFromTemplate(currentNode, "Report", template);
    } finally {
      ConversationState.setCurrent(previous);
    }

    verify(currentNode).save();
    verify(listenerService).broadcast(ActivityCommonService.FILE_CREATED_ACTIVITY, null, addedNode);
    verify(listenerService, never()).broadcast(eq(DocumentServiceImpl.CREATE_DOC_NEW_APP), any(), any());
  }

  @Test
  public void getDocumentsByQuerySkipsShortcutWithMissingTarget() throws Exception {
    assertQuerySkipsDeadShortcut(new ItemNotFoundException("target is gone"));
  }

  @Test
  public void getDocumentsByQuerySkipsShortcutWithUnreadableTarget() throws Exception {
    assertQuerySkipsDeadShortcut(new AccessDeniedException("target is not readable"));
  }

  private void assertQuerySkipsDeadShortcut(Exception targetFailure) throws Exception {
    WCM_CORE_UTILS.when(WCMCoreUtils::getUserSessionProvider).thenReturn(sessionProvider);
    WCM_CORE_UTILS.when(WCMCoreUtils::getRepository).thenReturn(repository);
    org.exoplatform.services.jcr.impl.core.query.QueryImpl query = mock(org.exoplatform.services.jcr.impl.core.query.QueryImpl.class);
    javax.jcr.query.QueryManager queryManager = mock(javax.jcr.query.QueryManager.class);
    Workspace workspace = mock(Workspace.class);
    lenient().when(workspace.getName()).thenReturn("collaboration");
    when(session.getWorkspace()).thenReturn(workspace);
    when(workspace.getQueryManager()).thenReturn(queryManager);
    when(queryManager.createQuery("select * from nt:base", javax.jcr.query.Query.SQL)).thenReturn(query);
    javax.jcr.query.QueryResult queryResult = mock(javax.jcr.query.QueryResult.class);
    when(query.execute()).thenReturn(queryResult);
    when(repositoryEntry.getName()).thenReturn("repository");

    Node deadShortcut = mock(Node.class);
    when(deadShortcut.isNodeType(NodetypeConstant.EXO_SYMLINK)).thenReturn(true);
    when(linkManager.getTarget(deadShortcut)).thenThrow(targetFailure);
    Node document = mock(Node.class);
    lenient().when(document.getSession()).thenReturn(session);
    lenient().when(document.getPath()).thenReturn("/Documents/doc.txt");
    lenient().when(document.getName()).thenReturn("doc.txt");
    when(document.getUUID()).thenReturn("docUuid");
    UTILS.when(() -> Utils.getDate(any(Node.class))).thenReturn(java.util.Calendar.getInstance());
    NodeIterator nodes = mock(NodeIterator.class);
    when(nodes.hasNext()).thenReturn(true, true, false);
    when(nodes.nextNode()).thenReturn(deadShortcut, document);
    when(queryResult.getNodes()).thenReturn(nodes);

    List<org.exoplatform.services.cms.documents.model.Document> documents =
                                                                            documentService.getDocumentsByQuery("select * from nt:base",
                                                                                                                10);

    assertEquals(1, documents.size());
    assertEquals("docUuid", documents.get(0).getId());
  }

  /**
   * A node the caller cannot read is reported as not found, so that its
   * existence is not disclosed, and nothing is written.
   */
  @Test
  public void testSavePreferredEditorOfUnreadableNodeIsNotFound() throws Exception {
    ExtendedSession extendedSession = mock(ExtendedSession.class);
    when(sessionProviderService.getSessionProvider(null)).thenReturn(sessionProvider);
    when(sessionProvider.getSession(any(), any())).thenReturn(extendedSession);
    when(extendedSession.getNodeByIdentifier("uuid1")).thenThrow(new AccessDeniedException("internal repository detail"));

    assertThrows(ItemNotFoundException.class,
                 () -> documentService.savePreferredEditor("john", "onlyoffice", "uuid1", "collaboration"));
  }

  /**
   * A refused write on a node the caller can read stays an access denial.
   */
  @Test
  public void testSavePreferredEditorRefusedWriteStaysAccessDenied() throws Exception {
    ExtendedSession extendedSession = mock(ExtendedSession.class);
    Node node = mock(Node.class);
    when(sessionProviderService.getSessionProvider(null)).thenReturn(sessionProvider);
    when(sessionProvider.getSession(any(), any())).thenReturn(extendedSession);
    when(extendedSession.getNodeByIdentifier("uuid1")).thenReturn(node);
    when(node.canAddMixin(anyString())).thenThrow(new AccessDeniedException("write refused"));

    assertThrows(AccessDeniedException.class,
                 () -> documentService.savePreferredEditor("john", "onlyoffice", "uuid1", "collaboration"));
  }
}
