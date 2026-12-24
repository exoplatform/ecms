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
import org.mockito.MockedStatic;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.mockito.stubbing.Answer;

import io.meeds.social.space.security.SpaceSecurityAudit;

import org.exoplatform.container.PortalContainer;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.resources.ResourceBundleService;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.wcm.utils.IdentitySessionProvider;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.upload.UploadResource;
import org.exoplatform.upload.UploadService;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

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

  @Mock
  private DocumentSpaceGuard guard;

  @Mock
  private ResourceBundleService resourceBundleService;

  private String exporterLanguage = "en";

  private RuntimeException languageFailure;

  private static final Pattern EXPORT_MARKER = Pattern.compile("//-(.+?)-//");

  private static final String  KEPT_INSIDE_TEXT = "Image not included: its space keeps its documents inside.";

  private static final String  DRAWN_NAME    = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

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
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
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
    assertTrue(processedContent, processedContent.matches("<p>content with image: <img src=\"//-" + DRAWN_NAME + "_image\\.png-//\" /></p>"));
    assertEquals("test data", Files.readString(exportedFile(processedContent, 0)));
  }

  @Test
  public void shouldReadExportedImagesAsAnonymousWhenTheThreadHasNoIdentity() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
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
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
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
    assertTrue(processedContent,
               processedContent.matches("<p><img src=\"" + refusedAddress + "\" /> and <img src=\"//-" + DRAWN_NAME + "_image\\.png-//\" /></p>"));
    // the text is for an image its space keeps inside, never for one the exporter cannot read
    verifyNoInteractions(resourceBundleService);
    assertEquals(1, exportedFileNames(processedContent).size());
    assertEquals("readable data", Files.readString(exportedFile(processedContent, 0)));
  }

  @Test
  public void shouldKeepTheContentWhenTheExporterCannotReadAnyExportedImage() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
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
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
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

  @Test
  public void shouldLeaveOutAndLogAnExportedImageOfASpaceKeepingItsDocumentsInside() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String protectedAddress = "/portal/rest/images/repository/collaboration/aaa111";
    String content = "<p><img src=\"" + protectedAddress + "\" /> and <img src=\"/portal/rest/images/repository/collaboration/bbb222\" /></p>";
    stubExportContext();
    Node protectedImage = unreadImageNode("protected.png", "protected data");
    Node freeImage = imageNode("free.png", "free data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("aaa111"))).thenReturn(protectedImage);
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("bbb222"))).thenReturn(freeImage);
    Space space = new Space();
    space.setId(7L);
    when(guard.getKeptInsideSpace(same(protectedImage), anyMap())).thenReturn(space);
    when(guard.newDownloadRefusal(space, protectedImage, DocumentSpaceGuard.DOWNLOAD_ACTION))
        .thenReturn(new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD,
                                                           7L,
                                                           "protected-id",
                                                           DocumentSpaceGuard.DOWNLOAD_ACTION));
    when(resourceBundleService.getSharedString(HTMLUploadImageProcessorImpl.KEPT_INSIDE_IMAGE_KEY, Locale.ENGLISH)).thenReturn(KEPT_INSIDE_TEXT);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class);
         MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      processedContent = imageProcessor.processImagesForExport(content);

      // Then
      audit.verify(() -> SpaceSecurityAudit.actionRefused(7L, "protected-id", "download", "mary", "notesExport"));
      audit.verifyNoMoreInteractions();
    }
    assertTrue(processedContent,
               processedContent.matches(Pattern.quote("<p><img alt=\"" + KEPT_INSIDE_TEXT + "\" src=\"" + protectedAddress + "\" /> and <img src=\"//-")
                   + DRAWN_NAME + "_free\\.png-//\" /></p>"));
    assertEquals(1, exportedFileNames(processedContent).size());
    assertEquals("free data", Files.readString(exportedFile(processedContent, 0)));
    verify(protectedImage, never()).getNode("jcr:content");
  }

  /**
   * The alternative text of an image its space keeps inside is read in the
   * exporter's language, HTML-escaped, and given to each element naming the
   * image, an address with a host, with a query or without, or in single
   * quotes included, and an attribute holding a '>' before or after it, each
   * element keeping its address. Mutants: the language ignored (English read);
   * the escaping removed; the query left out of the element's address; the
   * address matched only as the whole source; the element ended at any '>'.
   */
  @Test
  public void shouldGiveTheKeptInsideTextInTheExportersLanguageToEachElementOfTheImage() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    exporterLanguage = "fr";
    String content = "<p><img alt=\"a > b\" src=\"https://host/portal/rest/images/repository/collaboration/aaa111?version=2\"></p>"
        + "<p><img src='/portal/rest/images/repository/collaboration/aaa111' title='c > d' /></p>"
        + "<p><img src=\"https://host/portal/rest/images/repository/collaboration/aaa111\"></p>";
    stubExportContext();
    stubKeptInsideImage("aaa111");
    when(resourceBundleService.getSharedString(HTMLUploadImageProcessorImpl.KEPT_INSIDE_IMAGE_KEY, Locale.forLanguageTag("fr")))
        .thenReturn("Image non incluse : <son espace> & \"elle\"");
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class);
         MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    String text = "Image non incluse : &lt;son espace&gt; &amp; &quot;elle&quot;";
    assertEquals("<p><img alt=\"" + text + " a > b\" src=\"https://host/portal/rest/images/repository/collaboration/aaa111?version=2\"></p>"
        + "<p><img alt=\"" + text + "\" src='/portal/rest/images/repository/collaboration/aaa111' title='c > d' /></p>"
        + "<p><img alt=\"" + text + "\" src=\"https://host/portal/rest/images/repository/collaboration/aaa111\"></p>", processedContent);
    verify(resourceBundleService, never()).getSharedString(anyString(), eq(Locale.ENGLISH));
  }

  /**
   * The exporter's language as the platform's locale policy gives it, a
   * country part included ({@code pt_BR}), is read as that locale. Mutant: the
   * '_' kept, which reads the root locale.
   */
  @Test
  public void shouldWriteTheKeptInsideTextInTheExportersLanguageWithItsCountry() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    exporterLanguage = "pt_BR";
    String content = "<p><img src=\"/portal/rest/images/repository/collaboration/aaa111\" /></p>";
    stubExportContext();
    stubKeptInsideImage("aaa111");
    when(resourceBundleService.getSharedString(HTMLUploadImageProcessorImpl.KEPT_INSIDE_IMAGE_KEY, Locale.forLanguageTag("pt-BR")))
        .thenReturn("Imagem nao incluida");
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class);
         MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertEquals("<p><img alt=\"Imagem nao incluida\" src=\"/portal/rest/images/repository/collaboration/aaa111\" /></p>", processedContent);
  }

  /**
   * No text, a translation included, forms an export marker the notes export
   * would read as the name of a file to ship: its '/' is escaped. Mutant: the
   * '/' left as it is.
   */
  @Test
  public void shouldWriteNoExportMarkerWhateverTheKeptInsideText() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String content = "<p><img src=\"/portal/rest/images/repository/collaboration/aaa111\" /></p>";
    stubExportContext();
    stubKeptInsideImage("aaa111");
    when(resourceBundleService.getSharedString(HTMLUploadImageProcessorImpl.KEPT_INSIDE_IMAGE_KEY, Locale.ENGLISH)).thenReturn("See //-notes.txt-// instead");
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class);
         MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertEquals("<p><img alt=\"See &#47;&#47;-notes.txt-&#47;&#47; instead\" src=\"/portal/rest/images/repository/collaboration/aaa111\" /></p>",
                 processedContent);
    assertTrue(exportedFileNames(processedContent).isEmpty());
  }

  /**
   * Each image its space keeps inside gets the text, two of them included, and
   * an exported image beside them keeps its marker. Mutant: the text given to
   * the first image only.
   */
  @Test
  public void shouldGiveTheKeptInsideTextToEachKeptInsideImage() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String content = "<p><img src=\"/portal/rest/images/repository/collaboration/aaa111\" /></p>"
        + "<p><img src=\"/portal/rest/images/repository/collaboration/bbb222\" /></p>"
        + "<p><img src=\"/portal/rest/images/repository/collaboration/ccc333\" /></p>";
    stubExportContext();
    stubKeptInsideImage("aaa111");
    stubKeptInsideImage("ccc333");
    Node freeImage = imageNode("free.png", "free data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("bbb222"))).thenReturn(freeImage);
    when(resourceBundleService.getSharedString(HTMLUploadImageProcessorImpl.KEPT_INSIDE_IMAGE_KEY, Locale.ENGLISH)).thenReturn(KEPT_INSIDE_TEXT);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class);
         MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertTrue(processedContent,
               processedContent.matches(Pattern.quote("<p><img alt=\"" + KEPT_INSIDE_TEXT + "\" src=\"/portal/rest/images/repository/collaboration/aaa111\" /></p>")
                   + "<p><img src=\"//-" + DRAWN_NAME + "_free\\.png-//\" /></p>"
                   + Pattern.quote("<p><img alt=\"" + KEPT_INSIDE_TEXT + "\" src=\"/portal/rest/images/repository/collaboration/ccc333\" /></p>")));
    assertEquals("free data", Files.readString(exportedFile(processedContent, 0)));
  }

  /**
   * The image's own alternative text follows the text, after a space, with its
   * edges stripped, in its own double or single quotes, an unquoted one in
   * double quotes; a blank one gives the text alone, and one that already
   * starts with the text, an earlier export imported back, gets it again, as
   * the rule says; an upper-case {@code ALT} is the alternative text. Mutants:
   * the image's own text dropped; put before the text; a blank one kept; its
   * edges kept; its single quotes rewritten as double ones; the text left out
   * before an own text that starts with it; the {@code alt} name compared with
   * its case.
   */
  @Test
  public void shouldKeepTheImagesOwnAlternativeTextAfterTheKeptInsideText() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String address = "/portal/rest/images/repository/collaboration/aaa111";
    String content = "<p><img alt=\"A diagram\" src=\"" + address + "\" /></p>"
        + "<p><img src='" + address + "' alt='Say \"cheese\"'></p>"
        + "<p><img alt=Chart src=\"" + address + "\"></p>"
        + "<p><img alt=\"  \" src=\"" + address + "\"/></p>"
        + "<p><img ALT = \" Spaced \" src=\"" + address + "\"></p>"
        + "<p><img alt=\"" + KEPT_INSIDE_TEXT + " A diagram\" src=\"" + address + "\"></p>";
    stubExportContext();
    stubKeptInsideImage("aaa111");
    when(resourceBundleService.getSharedString(HTMLUploadImageProcessorImpl.KEPT_INSIDE_IMAGE_KEY, Locale.ENGLISH)).thenReturn(KEPT_INSIDE_TEXT);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class);
         MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertEquals("<p><img alt=\"" + KEPT_INSIDE_TEXT + " A diagram\" src=\"" + address + "\" /></p>"
        + "<p><img src='" + address + "' alt='" + KEPT_INSIDE_TEXT + " Say \"cheese\"'></p>"
        + "<p><img alt=\"" + KEPT_INSIDE_TEXT + " Chart\" src=\"" + address + "\"></p>"
        + "<p><img alt=\"" + KEPT_INSIDE_TEXT + "\" src=\"" + address + "\"/></p>"
        + "<p><img alt=\"" + KEPT_INSIDE_TEXT + " Spaced\" src=\"" + address + "\"></p>"
        + "<p><img alt=\"" + KEPT_INSIDE_TEXT + " " + KEPT_INSIDE_TEXT + " A diagram\" src=\"" + address + "\"></p>", processedContent);
    assertTrue(exportedFileNames(processedContent).isEmpty());
  }

  /**
   * Only an image element's own {@code src} and {@code alt} attributes are read:
   * a {@code data-src} naming the address does not make an image kept inside, a
   * {@code data-alt} and an {@code alt=} inside another attribute's value are
   * not its alternative text, an upper-case element and its upper-case
   * {@code SRC} are read, only an element's first {@code src} and first
   * {@code alt} count, an element with no {@code src} stays as it is, and a link
   * to the address stays as it is. Mutants: the source or the alternative text
   * found by a word-boundary search in the element; the alternative text found
   * by a search of the element's text; the element matched, or the {@code src}
   * name compared, with its case; an element with no source compared with the
   * addresses; the last {@code src}, or the last {@code alt}, read instead of
   * the first.
   */
  @Test
  public void shouldReadOnlyTheImagesOwnSourceAndAlternativeText() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String address = "/portal/rest/images/repository/collaboration/aaa111";
    String content = "<p><img data-src=\"" + address + "\" src=\"/portal/rest/images/repository/collaboration/bbb222\" /></p>"
        + "<p><img data-alt=\"x\" title=\"alt=y\" src=\"" + address + "\"></p>"
        + "<p><IMG SRC=\"" + address + "\"/></p>"
        + "<p><a href=\"" + address + "\">link</a></p>"
        + "<p><img alt=\"x\" data-src=\"" + address + "\"></p>"
        + "<p><img src=\"" + address + "\" src=\"https://elsewhere/x.png\"></p>"
        + "<p><img alt=\"first\" alt=\"second\" src=\"" + address + "\"></p>";
    stubExportContext();
    stubKeptInsideImage("aaa111");
    Node freeImage = imageNode("free.png", "free data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("bbb222"))).thenReturn(freeImage);
    when(resourceBundleService.getSharedString(HTMLUploadImageProcessorImpl.KEPT_INSIDE_IMAGE_KEY, Locale.ENGLISH)).thenReturn(KEPT_INSIDE_TEXT);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class);
         MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertTrue(processedContent,
               processedContent.matches(Pattern.quote("<p><img data-src=\"" + address + "\" src=\"//-") + DRAWN_NAME + "_free\\.png-//\" /></p>"
                   + Pattern.quote("<p><img alt=\"" + KEPT_INSIDE_TEXT + "\" data-alt=\"x\" title=\"alt=y\" src=\"" + address + "\"></p>"
                       + "<p><IMG alt=\"" + KEPT_INSIDE_TEXT + "\" SRC=\"" + address + "\"/></p>"
                       + "<p><a href=\"" + address + "\">link</a></p>"
                       + "<p><img alt=\"x\" data-src=\"" + address + "\"></p>"
                       + "<p><img alt=\"" + KEPT_INSIDE_TEXT + "\" src=\"" + address + "\" src=\"https://elsewhere/x.png\"></p>"
                       + "<p><img alt=\"" + KEPT_INSIDE_TEXT + " first\" alt=\"second\" src=\"" + address + "\"></p>")));
    assertEquals("free data", Files.readString(exportedFile(processedContent, 0)));
  }

  /**
   * The bundle the platform ships holds the text under the key the processor
   * reads, in the PO's words. Mutant: either spelling of the key changed.
   */
  @Test
  public void shouldShipTheKeptInsideTextUnderTheKeyTheProcessorReads() throws Exception {
    Properties bundle = new Properties();
    try (InputStream file = getClass().getResourceAsStream("/locale/extension/SocialIntegration_en.properties")) {
      assertNotNull(file);
      bundle.load(file);
    }
    assertEquals(KEPT_INSIDE_TEXT, bundle.getProperty(HTMLUploadImageProcessorImpl.KEPT_INSIDE_IMAGE_KEY));
  }

  /**
   * A language whose text cannot be read, its read throwing, gives the English
   * text, and so does a language read that throws. A language that lacks the
   * text gets the English one from the portal's shared bundles, in the same
   * read. Mutants: no second read in English (the address kept); a failed
   * language read giving no text.
   */
  @Test
  public void shouldWriteTheKeptInsideTextInEnglishWhenTheExportersLanguageCannotBeRead() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    exporterLanguage = "it";
    String content = "<p><img src=\"/portal/rest/images/repository/collaboration/aaa111\" /></p>";
    stubExportContext();
    stubKeptInsideImage("aaa111");
    when(resourceBundleService.getSharedString(HTMLUploadImageProcessorImpl.KEPT_INSIDE_IMAGE_KEY, Locale.forLanguageTag("it")))
        .thenThrow(new IllegalStateException("the bundle cannot be read"));
    when(resourceBundleService.getSharedString(HTMLUploadImageProcessorImpl.KEPT_INSIDE_IMAGE_KEY, Locale.ENGLISH)).thenReturn(KEPT_INSIDE_TEXT);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class);
         MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertEquals("<p><img alt=\"" + KEPT_INSIDE_TEXT + "\" src=\"/portal/rest/images/repository/collaboration/aaa111\" /></p>", processedContent);

    // When the language read throws
    languageFailure = new IllegalStateException("the user's settings cannot be read");
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class);
         MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertEquals("<p><img alt=\"" + KEPT_INSIDE_TEXT + "\" src=\"/portal/rest/images/repository/collaboration/aaa111\" /></p>", processedContent);
  }

  /**
   * With no text to read, its English read failing too, an image its space
   * keeps inside stays as it is, its address and its own alternative text
   * included, and the export goes on, a failed language read that throws
   * included. Mutants: the failure of the language's read, or of the English
   * one, let out of the export; an alternative text written with no text.
   */
  @Test
  public void shouldKeepTheAddressOfAKeptInsideImageWhenNoTextCanBeRead() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String address = "/portal/rest/images/repository/collaboration/aaa111";
    String content = "<p><img alt=\"A diagram\" src=\"" + address + "\" /></p>";
    stubExportContext();
    stubKeptInsideImage("aaa111");
    exporterLanguage = "it";
    when(resourceBundleService.getSharedString(eq(HTMLUploadImageProcessorImpl.KEPT_INSIDE_IMAGE_KEY), any(Locale.class)))
        .thenThrow(new IllegalStateException("the bundle cannot be read"));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class);
         MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertEquals(content, processedContent);
    verify(resourceBundleService).getSharedString(HTMLUploadImageProcessorImpl.KEPT_INSIDE_IMAGE_KEY, Locale.ENGLISH);

    // When the language read throws
    languageFailure = new IllegalStateException("the user's settings cannot be read");
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class);
         MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertEquals(content, processedContent);
  }

  @Test
  public void shouldExportAnImageOnceItsSpaceNoLongerKeepsItsDocumentsInside() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String address = "/portal/rest/images/repository/collaboration/aaa111";
    String content = "<p><img src=\"" + address + "\" /></p>";
    stubExportContext();
    Node image = imageNode("image.png", "image data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("aaa111"))).thenReturn(image);
    Space space = new Space();
    space.setId(7L);
    AtomicBoolean keptInside = new AtomicBoolean(true);
    when(guard.getKeptInsideSpace(same(image), anyMap())).thenAnswer(decideThroughTheMap(space, keptInside, new AtomicInteger()));
    when(guard.newDownloadRefusal(space, image, DocumentSpaceGuard.DOWNLOAD_ACTION))
        .thenReturn(new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD,
                                                           7L,
                                                           "image-id",
                                                           DocumentSpaceGuard.DOWNLOAD_ACTION));
    when(resourceBundleService.getSharedString(HTMLUploadImageProcessorImpl.KEPT_INSIDE_IMAGE_KEY, Locale.ENGLISH)).thenReturn(KEPT_INSIDE_TEXT);
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String whileKeptInside;
    String onceTurnedOff;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class);
         MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      whileKeptInside = imageProcessor.processImagesForExport(content);
      keptInside.set(false);
      onceTurnedOff = imageProcessor.processImagesForExport(content);

      // Then
      audit.verify(() -> SpaceSecurityAudit.actionRefused(7L, "image-id", "download", "mary", "notesExport"), times(1));
    }
    assertEquals("<p><img alt=\"" + KEPT_INSIDE_TEXT + "\" src=\"" + address + "\" /></p>", whileKeptInside);
    assertTrue(onceTurnedOff, onceTurnedOff.matches("<p><img src=\"//-" + DRAWN_NAME + "_image\\.png-//\" /></p>"));
    assertEquals("image data", Files.readString(exportedFile(onceTurnedOff, 0)));
  }

  /**
   * The images of one space are decided by one read of its setting per call,
   * and no call reuses the decision of an earlier one. Mutants: a decision map
   * per image (two reads in one call), a map kept by the processor across calls
   * (no read in the second call).
   */
  @Test
  public void shouldDecideASpaceOncePerCallForAllItsImages() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String content = "<p><img src=\"/portal/rest/images/repository/collaboration/aaa111\" /> and <img src=\"/portal/rest/images/repository/collaboration/bbb222\" /></p>";
    stubExportContext();
    Node first = imageNode("first.png", "first data");
    Node second = imageNode("second.png", "second data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("aaa111"))).thenReturn(first);
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("bbb222"))).thenReturn(second);
    Space space = new Space();
    space.setId(7L);
    AtomicInteger settingReads = new AtomicInteger();
    when(guard.getKeptInsideSpace(any(Node.class), anyMap())).thenAnswer(decideThroughTheMap(space, new AtomicBoolean(false), settingReads));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String firstExport;
    String secondExport;
    int readsByTheFirstCall;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class)) {
      firstExport = imageProcessor.processImagesForExport(content);
      readsByTheFirstCall = settingReads.get();
      secondExport = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertEquals(1, readsByTheFirstCall);
    assertEquals(2, settingReads.get());
    assertEquals(2, exportedFileNames(firstExport).size());
    assertEquals(2, exportedFileNames(secondExport).size());
  }

  @Test
  public void shouldLeaveOutAnExportedImageWhoseSpaceCannotBeRead() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String unreadAddress = "/portal/rest/images/repository/collaboration/aaa111";
    String content = "<p><img src=\"" + unreadAddress + "\" /> and <img src=\"/portal/rest/images/repository/collaboration/bbb222\" /></p>";
    stubExportContext();
    Node unreadImage = unreadImageNode("unread.png", "unread data");
    Node freeImage = imageNode("free.png", "free data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("aaa111"))).thenReturn(unreadImage);
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("bbb222"))).thenReturn(freeImage);
    when(guard.getKeptInsideSpace(same(unreadImage), anyMap())).thenThrow(new RepositoryException("the space cannot be read"));
    ConversationState.setCurrent(new ConversationState(new Identity("mary")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class);
         MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      processedContent = imageProcessor.processImagesForExport(content);

      // Then
      audit.verifyNoInteractions();
    }
    assertTrue(processedContent,
               processedContent.matches("<p><img src=\"" + unreadAddress + "\" /> and <img src=\"//-" + DRAWN_NAME + "_free\\.png-//\" /></p>"));
    // the text is for an image its space keeps inside, never for one whose space cannot be read
    verifyNoInteractions(resourceBundleService);
    assertEquals("free data", Files.readString(exportedFile(processedContent, 0)));
    verify(unreadImage, never()).getNode("jcr:content");
  }

  @Test
  public void shouldWriteEachExportedImageUnderANameOfItsOwn() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String content = "<p><img src=\"/portal/rest/images/repository/collaboration/aaa111\" /> and "
        + "<img src=\"/portal/rest/images/repository/collaboration/bbb222\" /></p>";
    stubExportContext();
    Node firstImage = imageNode("image.png", "first data");
    Node secondImage = imageNode("image.png", "second data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("aaa111"))).thenReturn(firstImage);
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("bbb222"))).thenReturn(secondImage);
    ConversationState.setCurrent(new ConversationState(new Identity("john")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    List<String> names = exportedFileNames(processedContent);
    assertEquals(2, names.size());
    assertNotEquals(names.get(0), names.get(1));
    for (String name : names) {
      assertTrue(name, name.matches(DRAWN_NAME + "_image\\.png"));
    }
    assertEquals("first data", Files.readString(exportedFile(processedContent, 0)));
    assertEquals("second data", Files.readString(exportedFile(processedContent, 1)));
  }

  @Test
  public void shouldDeleteTheExportedImagesItWroteWhenTheExportFails() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String firstName = "first-" + UUID.randomUUID() + ".png";
    String content = "<p><img src=\"/portal/rest/images/repository/collaboration/aaa111\" /> and "
        + "<img src=\"/portal/rest/images/repository/collaboration/bbb222\" /></p>";
    stubExportContext();
    Node firstImage = imageNode(firstName, "first data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("aaa111"))).thenReturn(firstImage);
    List<Path> writtenFiles = new ArrayList<>();
    Map<Path, String> writtenData = new HashMap<>();
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("bbb222"))).thenAnswer(invocation -> {
      for (Path file : tempFilesNamed(firstName)) {
        writtenFiles.add(file);
        writtenData.put(file, Files.readString(file));
      }
      throw new RepositoryException("failure");
    });
    ConversationState.setCurrent(new ConversationState(new Identity("john")));

    // When
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class)) {
      assertThrows(IllegalArgumentException.class, () -> imageProcessor.processImagesForExport(content));
    }

    // Then
    assertEquals("the first image was written before the failure", 1, writtenFiles.size());
    assertEquals("first data", writtenData.get(writtenFiles.get(0)));
    assertEquals(List.of(), tempFilesNamed(firstName));
  }

  @Test
  public void shouldDeleteTheExportedImagesItWroteWhenTheExportEndsOnAnError() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String firstName = "first-" + UUID.randomUUID() + ".png";
    String content = "<p><img src=\"/portal/rest/images/repository/collaboration/aaa111\" /> and "
        + "<img src=\"/portal/rest/images/repository/collaboration/bbb222\" /></p>";
    stubExportContext();
    Node firstImage = imageNode(firstName, "first data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("aaa111"))).thenReturn(firstImage);
    List<Path> writtenFiles = new ArrayList<>();
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("bbb222"))).thenAnswer(invocation -> {
      writtenFiles.addAll(tempFilesNamed(firstName));
      throw new LinkageError("the export ends on an error");
    });
    ConversationState.setCurrent(new ConversationState(new Identity("john")));

    // When
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class)) {
      assertThrows(LinkageError.class, () -> imageProcessor.processImagesForExport(content));

      // Then
      verify(providers.constructed().get(0)).close();
    }
    assertEquals("the first image was written before the error", 1, writtenFiles.size());
    assertEquals(List.of(), tempFilesNamed(firstName));
  }

  @Test
  public void shouldKeepOnlyTheExtensionOfANodeNameTooLongForAFileName() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String content = "<p><img src=\"/portal/rest/images/repository/collaboration/aaa111\" /></p>";
    stubExportContext();
    Node image = imageNode("a".repeat(216) + ".png", "image data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("aaa111"))).thenReturn(image);
    ConversationState.setCurrent(new ConversationState(new Identity("john")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    assertTrue(processedContent, processedContent.matches("<p><img src=\"//-" + DRAWN_NAME + "\\.png-//\" /></p>"));
    assertEquals("image data", Files.readString(exportedFile(processedContent, 0)));
  }

  @Test
  public void shouldKeepTheNodeNameOfANameThatFitsAFileName() throws Exception {
    // Given
    HTMLUploadImageProcessorImpl imageProcessor = exportProcessor();
    String content = "<p><img src=\"/portal/rest/images/repository/collaboration/aaa111\" /></p>";
    stubExportContext();
    String nodeName = "a".repeat(214) + ".png";
    Node image = imageNode(nodeName, "image data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq("aaa111"))).thenReturn(image);
    ConversationState.setCurrent(new ConversationState(new Identity("john")));

    // When
    String processedContent;
    try (MockedConstruction<IdentitySessionProvider> providers = mockConstruction(IdentitySessionProvider.class)) {
      processedContent = imageProcessor.processImagesForExport(content);
    }

    // Then
    String name = exportedFileNames(processedContent).get(0);
    assertEquals(255, name.length());
    assertTrue(name, name.matches(DRAWN_NAME + "_" + nodeName.replace(".", "\\.")));
  }

  /**
   * The node of an image whose space keeps its documents inside, and the
   * refusal the guard returns for it.
   */
  private Node stubKeptInsideImage(String identifier) throws Exception {
    Node image = unreadImageNode(identifier + ".png", "kept data");
    when(wcmService.getReferencedContent(any(), eq("collaboration"), eq(identifier))).thenReturn(image);
    Space space = new Space();
    space.setId(7L);
    when(guard.getKeptInsideSpace(same(image), anyMap())).thenReturn(space);
    when(guard.newDownloadRefusal(space, image, DocumentSpaceGuard.DOWNLOAD_ACTION))
        .thenReturn(new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD,
                                                           7L,
                                                           identifier,
                                                           DocumentSpaceGuard.DOWNLOAD_ACTION));
    return image;
  }

  private HTMLUploadImageProcessorImpl exportProcessor() {
    return new HTMLUploadImageProcessorImpl(portalContainer,
                                            uploadService,
                                            repositoryService,
                                            linkManager,
                                            sessionProviderService,
                                            nodeHierarchyCreator,
                                            wcmService) {
      @Override
      protected DocumentSpaceGuard getDocumentSpaceGuard() {
        return guard;
      }

      @Override
      protected ResourceBundleService getResourceBundleService() {
        return resourceBundleService;
      }

      @Override
      protected String getUserLanguage(String userId) {
        if (languageFailure != null) {
          throw languageFailure;
        }
        return exporterLanguage;
      }
    };
  }

  private List<Path> tempFilesNamed(String nodeName) throws IOException {
    try (Stream<Path> files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
      return files.filter(file -> file.getFileName().toString().endsWith("_" + nodeName)).toList();
    }
  }

  /**
   * Decides a node's space through the map the processor passes, as the guard
   * does: a space already in the map is not read again.
   *
   * @param space the space of every node
   * @param keptInside whether the space keeps its documents inside when read
   * @param settingReads counts the reads of the space's setting
   */
  private static Answer<Space> decideThroughTheMap(Space space, AtomicBoolean keptInside, AtomicInteger settingReads) {
    return invocation -> {
      Map<Long, Boolean> decided = invocation.getArgument(1);
      boolean kept = decided.computeIfAbsent(space.getSpaceId(), spaceId -> {
        settingReads.incrementAndGet();
        return keptInside.get();
      });
      return kept ? space : null;
    };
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

  /**
   * An image whose data the export must not read: stubbed all the same, so
   * that an export reading it fails on what it exports, not on a missing stub.
   */
  private Node unreadImageNode(String name, String data) throws Exception {
    Node node = mock(Node.class);
    Node contentNode = mock(Node.class);
    Property property = mock(Property.class);
    lenient().when(node.getName()).thenReturn(name);
    lenient().when(node.getNode("jcr:content")).thenReturn(contentNode);
    lenient().when(contentNode.getProperty("jcr:data")).thenReturn(property);
    lenient().when(property.getStream()).thenAnswer(invocation -> new ByteArrayInputStream(data.getBytes()));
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
