package org.exoplatform.social.ckeditor;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import javax.jcr.AccessDeniedException;
import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.Workspace;

import org.apache.commons.io.IOUtils;
import org.exoplatform.ecms.uploads.HTMLUploadImageProcessorImpl;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.wcm.core.WCMService;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.MockedConstruction;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.container.PortalContainer;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.wcm.utils.IdentitySessionProvider;
import org.exoplatform.upload.UploadResource;
import org.exoplatform.upload.UploadService;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RunWith(MockitoJUnitRunner.class)
public class HTMLUploadImageProcessorTest {

  @Rule
  public TemporaryFolder uploadFolder = new TemporaryFolder();

  @Mock
  private PortalContainer portalContainer;

  @Mock
  private UploadService uploadService;

  @Mock
  private RepositoryService repositoryService;

  @Mock
  private ManageableRepository repository;

  @Mock
  private RepositoryEntry repositoryEntry;

  @Mock
  private Session session;

  @Mock
  private SessionProvider sessionProvider;

  @Mock
  private LinkManager linkManager;

  @Mock
  private SessionProviderService sessionProviderService;

  @Mock
  private NodeHierarchyCreator nodeHierarchyCreator;

  @Mock
  private WCMService wcmService;

  private static final Pattern EXPORT_MARKER = Pattern.compile("//-(.+?)-//");

  private final List<Path> exportedFiles = new ArrayList<>();

  @After
  public void cleanUp() throws Exception {
    ConversationState.setCurrent(null);
    for (Path file : exportedFiles) {
      Files.deleteIfExists(file);
    }
  }

  @Test
  public void shouldReturnSameContentWhenNoEmbeddedImage() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = new HTMLUploadImageProcessorImpl(portalContainer, uploadService, repositoryService, linkManager, sessionProviderService,nodeHierarchyCreator,wcmService);
    String content = "<p>content with no images</p>";
    Node node = mock(Node.class);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(sessionProviderService.getSystemSessionProvider(null)).thenReturn(sessionProvider);
    when(sessionProvider.getSession(null,repository)).thenReturn(session);
    when(session.getNodeByUUID(anyString())).thenReturn(node);
    // When
    String processedContent = imageProcessor.processImages(content, "nodeParent", null);

    // Then
    assertEquals(content, processedContent);
  }

  @Test
  public void shouldReturnUpdatedContentWhenEmbeddedImage() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = new HTMLUploadImageProcessorImpl(portalContainer, uploadService, repositoryService, linkManager, sessionProviderService,nodeHierarchyCreator,wcmService);
    String content = "<p>content with image: <img src=\"/portal/image?uploadId=123456\" /></p>";
    Node node = mock(Node.class);
    File imageFile = uploadFolder.newFile("image.png");
    UploadResource uploadImage = new UploadResource("123456", "image.png");
    uploadImage.setStoreLocation(imageFile.getPath());
    when(uploadService.getUploadResource(eq("123456"))).thenReturn(uploadImage);
    when(node.hasNode(eq("image.png"))).thenReturn(false);
    when(node.addNode(anyString(), anyString())).thenReturn(node);
    when(portalContainer.getName()).thenReturn("portal");
    when(portalContainer.getRestContextName()).thenReturn("rest");
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(sessionProviderService.getSystemSessionProvider(null)).thenReturn(sessionProvider);
    when(repositoryEntry.getName()).thenReturn("repository");
    when(sessionProvider.getSession(null,repository)).thenReturn(session);
    when(node.getSession()).thenReturn(session);
    Workspace workspace = mock(Workspace.class);
    when(session.getWorkspace()).thenReturn(workspace);
    when(session.getNodeByUUID(anyString())).thenReturn(node);
    when(workspace.getName()).thenReturn("collaboration");
    lenient().when(node.getPath()).thenReturn("/path/to/image.png");

    // When
    String processedContent = imageProcessor.processImages(content, "nodeParent", null);

    // Then
    assertTrue(processedContent.matches("<p>content with image: <img src=\"/portal/rest/images/repository/collaboration/[a-z0-9]+\" /></p>"));
  }
  @Test
  public void shouldReturnUpdatedContentWhenEmbeddedImageForSpace() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = new HTMLUploadImageProcessorImpl(portalContainer, uploadService, repositoryService, linkManager, sessionProviderService,nodeHierarchyCreator,wcmService);
    String content = "<p>content with image: <img src=\"/portal/image?uploadId=123456\" /></p>";
    Node node = mock(Node.class);
    File imageFile = uploadFolder.newFile("image.png");
    UploadResource uploadImage = new UploadResource("123456", "image.png");
    uploadImage.setStoreLocation(imageFile.getPath());
    when(uploadService.getUploadResource(eq("123456"))).thenReturn(uploadImage);
    when(node.hasNode(eq("image.png"))).thenReturn(false);
    when(node.addNode(anyString(), anyString())).thenReturn(node);
    when(portalContainer.getName()).thenReturn("portal");
    when(portalContainer.getRestContextName()).thenReturn("rest");
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(sessionProviderService.getSystemSessionProvider(null)).thenReturn(sessionProvider);
    when(repositoryEntry.getName()).thenReturn("repository");
    when(sessionProvider.getSession("collaboration",repository)).thenReturn(session);
    when(node.getSession()).thenReturn(session);
    Workspace workspace = mock(Workspace.class);
    when(session.getWorkspace()).thenReturn(workspace);
    when(session.getRootNode()).thenReturn(node);
    when(node.getNode(anyString())).thenReturn(node);
    when(workspace.getName()).thenReturn("collaboration");
    lenient().when(node.getPath()).thenReturn("/path/to/image.png");

    // When
    String processedContent = imageProcessor.processSpaceImages(content, "nodeParent", null);

    // Then
    assertTrue(processedContent.matches("<p>content with image: <img src=\"/portal/rest/images/repository/collaboration/[a-z0-9]+\" /></p>"));
  }

  @Test
  public void shouldReturnUpdatedContentWhenEmbeddedImportedImageForSpace() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = new HTMLUploadImageProcessorImpl(portalContainer, uploadService, repositoryService, linkManager, sessionProviderService,nodeHierarchyCreator,wcmService);
    String content = "<p>content with image: <img src=\"//-image.png-//\" /></p>";
    Node node = mock(Node.class);
    when(node.hasNode(eq("image.png"))).thenReturn(false);
    when(node.addNode(anyString(), anyString())).thenReturn(node);
    when(portalContainer.getName()).thenReturn("portal");
    when(portalContainer.getRestContextName()).thenReturn("rest");
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(sessionProviderService.getSystemSessionProvider(null)).thenReturn(sessionProvider);
    when(repositoryEntry.getName()).thenReturn("repository");
    when(sessionProvider.getSession("collaboration",repository)).thenReturn(session);
    when(node.getSession()).thenReturn(session);
    when(node.getUUID()).thenReturn("123524");
    Workspace workspace = mock(Workspace.class);
    when(session.getWorkspace()).thenReturn(workspace);
    when(session.getRootNode()).thenReturn(node);
    when(node.getNode(anyString())).thenReturn(node);
    when(workspace.getName()).thenReturn("collaboration");


    lenient().when(node.getPath()).thenReturn("/path/to/image.png");
    File file = new File(System.getProperty("java.io.tmpdir") + File.separator +"image.png");
    try (OutputStream outputStream = new FileOutputStream(file)) {
      IOUtils.copy(new ByteArrayInputStream("test data".getBytes()), outputStream);
    } catch (Exception e) {
      throw new IllegalArgumentException("Cannot create the file", e);
    }

    // When
    String processedContent = imageProcessor.processSpaceImages(content, "nodeParent", null);

    // Then
    assertTrue(processedContent.matches("<p>content with image: <img src=\"/portal/rest/images/repository/collaboration/[a-z0-9]+\" /></p>"));
  }

  @Test
  public void shouldReturnUpdatedContentWhenEmbeddedImageForUser() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = new HTMLUploadImageProcessorImpl(portalContainer, uploadService, repositoryService, linkManager, sessionProviderService,nodeHierarchyCreator,wcmService);
    String content = "<p>content with image: <img src=\"/portal/image?uploadId=123456\" /></p>";
    Node node = mock(Node.class);
    File imageFile = uploadFolder.newFile("image.png");
    UploadResource uploadImage = new UploadResource("123456", "image.png");
    uploadImage.setStoreLocation(imageFile.getPath());
    when(uploadService.getUploadResource(eq("123456"))).thenReturn(uploadImage);
    when(node.hasNode(eq("image.png"))).thenReturn(false);
    when(node.addNode(anyString(), anyString())).thenReturn(node);
    when(portalContainer.getName()).thenReturn("portal");
    when(portalContainer.getRestContextName()).thenReturn("rest");
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(sessionProviderService.getSystemSessionProvider(null)).thenReturn(sessionProvider);
    when(repositoryEntry.getName()).thenReturn("repository");
    when(nodeHierarchyCreator.getUserNode(sessionProvider, "userId")).thenReturn(node);
    when(node.getSession()).thenReturn(session);
    Workspace workspace = mock(Workspace.class);
    when(session.getWorkspace()).thenReturn(workspace);
    when(workspace.getName()).thenReturn("collaboration");
    lenient().when(node.getPath()).thenReturn("/path/to/image.png");

    // When
    String processedContent = imageProcessor.processUserImages(content, "userId", null);

    // Then
    assertTrue(processedContent.matches("<p>content with image: <img src=\"/portal/rest/images/repository/collaboration/[a-z0-9]+\" /></p>"));
  }


  @Test
  public void shouldReturnUpdatedContentForExport() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = new HTMLUploadImageProcessorImpl(portalContainer, uploadService, repositoryService, linkManager, sessionProviderService,nodeHierarchyCreator,wcmService);
    String content = "<p>content with image: <img src=\"/portal/rest/images/repository/collaboration/123456\" /></p>";
    stubExportContext();
    Node node123456 = imageNode("image.png", "test data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("123456"))).thenReturn(node123456);
    ConversationState.setCurrent(new ConversationState(new Identity("john")));
    List<List<?>> constructorArguments = new ArrayList<>();

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class,
                                                                                  (provider, context) -> constructorArguments.add(context.arguments()))) {
      processedContent = imageProcessor.processImagesForExport(content);

      // Then
      assertEquals(1, providers.constructed().size());
      IdentitySessionProvider provider = providers.constructed().get(0);
      verify(wcmService).getReferencedContent(same(provider), eq("collaboration"), eq("123456"));
      verify(provider).close();
    }
    assertEquals(1, constructorArguments.size());
    assertSame(repositoryService, constructorArguments.get(0).get(0));
    Identity exporter = (Identity) constructorArguments.get(0).get(1);
    assertNotNull(exporter);
    assertEquals("john", exporter.getUserId());
    verify(sessionProviderService, never()).getSystemSessionProvider(any());
    assertEquals("<p>content with image: <img src=\"//-image.png-//\" /></p>", processedContent);
    assertEquals("test data", Files.readString(exportedFile(processedContent, 0)));
  }

  @Test
  public void shouldReadExportedImagesAsAnonymousWhenTheThreadHasNoIdentity() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = new HTMLUploadImageProcessorImpl(portalContainer, uploadService, repositoryService, linkManager, sessionProviderService,nodeHierarchyCreator,wcmService);
    String content = "<p><img src=\"/portal/rest/images/repository/collaboration/123456\" /></p>";
    stubExportContext();
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("123456"))).thenReturn(null);
    ConversationState.setCurrent(null);
    List<List<?>> constructorArguments = new ArrayList<>();

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class,
                                                                                  (provider, context) -> constructorArguments.add(context.arguments()))) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertEquals(1, constructorArguments.size());
    Identity exporter = (Identity) constructorArguments.get(0).get(1);
    assertNotNull(exporter);
    assertEquals(IdentityConstants.ANONIM, exporter.getUserId());
    assertEquals(content, processedContent);
  }

  @Test
  public void shouldLeaveOutExportedImageTheExporterCannotRead() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = new HTMLUploadImageProcessorImpl(portalContainer, uploadService, repositoryService, linkManager, sessionProviderService,nodeHierarchyCreator,wcmService);
    String refusedAddress = "/portal/rest/images/repository/collaboration/aaa111";
    String content = "<p><img src=\"" + refusedAddress + "\" /> and <img src=\"/portal/rest/images/repository/collaboration/bbb222\" /></p>";
    stubExportContext();
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("aaa111"))).thenThrow(new AccessDeniedException("Access denied"));
    Node nodeBbb222 = imageNode("image.png", "readable data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("bbb222"))).thenReturn(nodeBbb222);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertEquals("<p><img src=\"" + refusedAddress + "\" /> and <img src=\"//-image.png-//\" /></p>", processedContent);
    assertEquals(1, exportedFileNames(processedContent).size());
    assertEquals("readable data", Files.readString(exportedFile(processedContent, 0)));
  }

  @Test
  public void shouldKeepTheContentWhenTheExporterCannotReadAnyExportedImage() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = new HTMLUploadImageProcessorImpl(portalContainer, uploadService, repositoryService, linkManager, sessionProviderService,nodeHierarchyCreator,wcmService);
    String content = "<p><img src=\"/portal/rest/images/repository/collaboration/aaa111\" /></p>";
    stubExportContext();
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("aaa111"))).thenThrow(new AccessDeniedException("Access denied"));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertEquals(content, processedContent);
  }

  @Test
  public void shouldCloseTheExporterSessionProviderWhenTheExportFails() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = new HTMLUploadImageProcessorImpl(portalContainer, uploadService, repositoryService, linkManager, sessionProviderService,nodeHierarchyCreator,wcmService);
    String content = "<p><img src=\"/portal/rest/images/repository/collaboration/aaa111\" /></p>";
    stubExportContext();
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("aaa111"))).thenThrow(new RepositoryException("failure"));
    ConversationState.setCurrent(new ConversationState(new Identity("john")));

    // When
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class)) {
      assertThrows(IllegalArgumentException.class, () -> imageProcessor.processImagesForExport(content));

      // Then
      verify(providers.constructed().get(0)).close();
    }
  }

  private void stubExportContext() throws Exception {
    when(portalContainer.getName()).thenReturn("portal");
    when(portalContainer.getRestContextName()).thenReturn("rest");
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    when(repository.getConfiguration()).thenReturn(repositoryEntry);
    when(repositoryEntry.getName()).thenReturn("repository");
  }

  private Node imageNode(String name, String data) throws Exception {
    Node node = mock(Node.class);
    Node contentNode = mock(Node.class);
    Property property = mock(Property.class);
    when(node.getName()).thenReturn(name);
    when(node.getNode("jcr:content")).thenReturn(contentNode);
    when(contentNode.getProperty("jcr:data")).thenReturn(property);
    when(property.getStream()).thenAnswer(invocation -> new ByteArrayInputStream(data.getBytes()));
    return node;
  }

  private List<String> exportedFileNames(String exportedContent) {
    List<String> names = new ArrayList<>();
    Matcher matcher = EXPORT_MARKER.matcher(exportedContent);
    while (matcher.find()) {
      names.add(matcher.group(1));
      exportedFiles.add(Path.of(System.getProperty("java.io.tmpdir"), matcher.group(1)));
    }
    return names;
  }

  private Path exportedFile(String exportedContent, int index) {
    return Path.of(System.getProperty("java.io.tmpdir"), exportedFileNames(exportedContent).get(index));
  }
}
