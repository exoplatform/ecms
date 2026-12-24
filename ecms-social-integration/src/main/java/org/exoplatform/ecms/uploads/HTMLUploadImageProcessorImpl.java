package org.exoplatform.ecms.uploads;

import java.io.*;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.jcr.AccessDeniedException;
import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;

import org.exoplatform.commons.api.notification.plugin.NotificationPluginUtils;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.ecm.utils.text.Text;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.impl.Utils;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.ext.app.SessionProviderService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.resources.ResourceBundleService;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.services.wcm.core.WCMService;
import org.exoplatform.services.wcm.utils.IdentitySessionProvider;
import org.exoplatform.social.common.service.HTMLUploadImageProcessor;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.upload.UploadResource;
import org.exoplatform.upload.UploadService;

/**
 * Service to parse an HTML content, extract temporary uploaded files, store
 * them in a permanent location and replace URLs in the HTML content with the
 * permanent URLs
 */
public class HTMLUploadImageProcessorImpl implements HTMLUploadImageProcessor {

  public static final String           IP_REGEX                     =
                                                "(((((25[0-5])|(2[0-4][0-9])|([01]?[0-9]?[0-9]))\\.){3}((25[0-4])|(2[0-4][0-9])|((1?[1-9]?[1-9])|([1-9]0))))|(0\\.){3}0)";

  public static final String           URL_OR_URI_REGEX             = "^(((ht|f)tp(s?)://)" + "(\\w+(:\\w+)?@)?" + "(" + IP_REGEX
      + "|([0-9a-z_!~*'()-]+\\.)*([0-9a-z][0-9a-z-]{0,61})?[0-9a-z]\\.[a-z]{2,6}" + "|([a-zA-Z][-a-zA-Z0-9]+))"
      + "(:[0-9]{1,5})?)?" + "((/?)|(/[0-9a-zA-Z_!~*'().;?:@&=+$,%#-]+)+/?)$";

  /**
   * The key, in the SocialIntegration bundle, of the text a notes export gives
   * as alternative text to an image it leaves out because its space keeps its
   * documents inside.
   */
  public static final String           KEPT_INSIDE_IMAGE_KEY        = "SocialIntegration.notesExport.imageKeptInside";

  private static final Log             LOG                          = ExoLogger.getLogger(HTMLUploadImageProcessorImpl.class);

  private static final Pattern         UPLOAD_ID_PATTERN            = Pattern.compile("uploadId=(([0-9]|[a-f]|[A-F])*)");

  private static final Pattern         IMPORT_PATTERN               = Pattern.compile("[//]|.*?|[-//]");

  private static final Pattern         UPLOAD_URL_PATTERN           = Pattern.compile(URL_OR_URI_REGEX);

  private static final String          IMAGE_URL_REPLACEMENT_PREFIX = "//-";

  private static final String          IMAGE_URL_REPLACEMENT_SUFFIX = "-//";

  private static final String          NOTES_EXPORT_CHANNEL         = "notesExport";

  private static final int             MAX_FILE_NAME_BYTES          = 255;

  /** One character of a tag, or one quoted attribute value, which may hold a '>'. */
  private static final String          TAG_ATTRIBUTES               = "(?:\"[^\"]*\"|'[^']*'|[^'\">])";

  /** An {@code <img>} element, its attributes in the group 1. */
  private static final Pattern         IMAGE_ELEMENT                = Pattern.compile("<img\\b(" + TAG_ATTRIBUTES + "*)>",
                                                                                      Pattern.CASE_INSENSITIVE);

  /**
   * One attribute of a tag, its name in the group 1, then its value when it has
   * one: double-quoted in the group 2, single-quoted in the group 3, unquoted in
   * the group 4. Read in turn, from the start of the attributes, each match
   * takes its whole value, so that no name inside a value is read as an
   * attribute.
   */
  private static final Pattern         TAG_ATTRIBUTE                =
                                                     Pattern.compile("([^\\s\"'>/=]+)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'=<>`]+)))?");

  private static final int             MAX_EXTENSION_LENGTH         = 10;

  private final PortalContainer        portalContainer;

  private final UploadService          uploadService;

  private final RepositoryService      repositoryService;

  private final LinkManager            linkManager;

  private final SessionProviderService sessionProviderService;

  private final NodeHierarchyCreator   nodeHierarchyCreator;

  private final WCMService             wcmService;

  private String                       repositoryName;

  public HTMLUploadImageProcessorImpl(PortalContainer portalContainer,
                                      UploadService uploadService,
                                      RepositoryService repositoryService,
                                      LinkManager linkManager,
                                      SessionProviderService sessionProviderService,
                                      NodeHierarchyCreator nodeHierarchyCreator,
                                      WCMService wcmService) {
    this.portalContainer = portalContainer;
    this.uploadService = uploadService;
    this.repositoryService = repositoryService;
    this.linkManager = linkManager;
    this.sessionProviderService = sessionProviderService;
    this.nodeHierarchyCreator = nodeHierarchyCreator;
    this.wcmService = wcmService;
  }

  private static String getURLToReplace(String body, String uploadId, int uploadIdIndex) {
    int srcBeginIndex = body.lastIndexOf("\"", uploadIdIndex);
    int srcEndIndex = -1;
    if (srcBeginIndex < 0) {
      srcBeginIndex = body.lastIndexOf("'", uploadIdIndex);
      if (srcBeginIndex < 0) {
        LOG.warn("Cannot find src start delimiter in URL for uploadId " + uploadId + " ignore URL replacing");
      } else {
        srcEndIndex = body.indexOf("'", srcBeginIndex + 1);
      }
    } else {
      srcEndIndex = body.indexOf("\"", srcBeginIndex + 1);
    }
    String urlToReplace = null;
    if (srcEndIndex < 0) {
      LOG.warn("Cannot find src end delimiter in URL for uploadId " + uploadId + " ignore URL replacing");
    } else {
      urlToReplace = body.substring(srcBeginIndex + 1, srcEndIndex);
    }
    return urlToReplace;
  }

  /**
   * Process the given HTML content, extract temporary uploaded files, store them
   * in a permanent location and replace URLs in the HTML content with the
   * permanent URLs
   * 
   * @param content The HTML content
   * @param parentNodeId The parent node to store the images. This node must
   *          exist.
   * @param imagesSubFolderPath The subpath of the folder under parentNode to
   *          store the images. If the nodes of this path do not exist, they are
   *          automatically created, only if there are images to store.
   * @return The updated HTML content with the permanent images URLs
   * @throws IllegalArgumentException When Content location cannot be found or
   *           File cannot be created
   */
  /**
   * @since 6.3.0
   * @deprecated Deprecated, Since the uploaded images will be stored in the document storage by the Ckeditor
   *
   */
  @Deprecated
  public String processImages(String content, String parentNodeId, String imagesSubFolderPath) throws IllegalArgumentException {
    if (StringUtils.isBlank(content)) {
      return content;
    }
    SessionProvider sessionProvider = null;
    try {
      sessionProvider = sessionProviderService.getSystemSessionProvider(null);
      Session session = sessionProvider.getSession(
                                                   repositoryService.getCurrentRepository()
                                                                    .getConfiguration()
                                                                    .getDefaultWorkspaceName(),
                                                   repositoryService.getCurrentRepository());

      Node parentNode = session.getNodeByUUID(parentNodeId);

      Set<String> processedUploads = new HashSet<>();
      Map<String, String> urlToReplaces = new HashMap<>();
      Matcher matcher = UPLOAD_ID_PATTERN.matcher(content);
      if (!matcher.find()) {
        return content;
      }

      Node imagesFolderNode = parentNode;

      if (StringUtils.isNotEmpty(imagesSubFolderPath)) {
        for (String folder : imagesSubFolderPath.split("/")) {
          if (StringUtils.isBlank(folder)) {
            continue;
          }
          if (imagesFolderNode.hasNode(folder)) {
            imagesFolderNode = imagesFolderNode.getNode(folder);
            if (imagesFolderNode.isNodeType(NodetypeConstant.EXO_SYMLINK)) {
              imagesFolderNode = linkManager.getTarget(imagesFolderNode);
            }
          } else if (imagesFolderNode.isNodeType(NodetypeConstant.EXO_SYMLINK)) {
            imagesFolderNode = linkManager.getTarget(imagesFolderNode).getNode(folder);
          } else {
            imagesFolderNode = imagesFolderNode.addNode(folder, "nt:unstructured");
          }
        }
      }

      String processedContent = content;
      do {
        String uploadId = matcher.group(matcher.groupCount() - 1);
        if (!processedUploads.contains(uploadId)) {

          UploadResource uploadedResource = uploadService.getUploadResource(uploadId);
          if (uploadedResource == null) {
            continue;
          }
          String fileName = uploadedResource.getFileName();

          int i = 1;
          String originalFileName = fileName;
          while (imagesFolderNode.hasNode(fileName)) {
            if (originalFileName.contains(".")) {
              int indexOfPoint = originalFileName.indexOf(".");
              fileName = originalFileName.substring(0, indexOfPoint) + "(" + i + ")" + originalFileName.substring(indexOfPoint);
            } else {
              fileName = originalFileName + "(" + i + ")";
            }
            i++;
          }

          fileName = Text.escapeIllegalJcrChars(fileName);
          fileName = Utils.cleanName(fileName);

          Node imageNode = imagesFolderNode.addNode(fileName, "nt:file");
          Node resourceNode = imageNode.addNode("jcr:content", "nt:resource");
          resourceNode.setProperty("jcr:mimeType", uploadedResource.getMimeType());
          resourceNode.setProperty("jcr:lastModified", Calendar.getInstance());

          String fileDiskLocation = uploadedResource.getStoreLocation();
          try (InputStream inputStream = new FileInputStream(fileDiskLocation)) {
            resourceNode.setProperty("jcr:data", inputStream);
            resourceNode.getSession().save();
            parentNode.getSession().save();
          }

          uploadService.removeUploadResource(uploadId);

          int uploadIdIndex = matcher.start();
          String urlToReplace = getURLToReplace(processedContent, uploadId, uploadIdIndex);
          if (!UPLOAD_URL_PATTERN.matcher(urlToReplace).matches()) {
            LOG.warn("Unrecognized URL to replace in activity body {}", urlToReplace);
            continue;
          }

          String fileURI = getJcrURI(imageNode);
          if (StringUtils.isNotBlank(urlToReplace)) {
            urlToReplaces.put(urlToReplace, fileURI);
            processedUploads.add(uploadId);
          }
        }
      } while (matcher.find());

      processedContent = replaceUrl(content, urlToReplaces);

      return processedContent;
    } catch (RepositoryException e) {
      throw new IllegalArgumentException("Cannot find File location, content will not be changed", e);
    } catch (IOException e) {
      throw new IllegalArgumentException("Cannot create the image, content will not be changed", e);
    }
  }
  /**
   * @since 6.3.0
   * @deprecated Deprecated, Since the uploaded images will be stored in the document storage by the Ckeditor
   *
   */
  @Override
  @Deprecated
  public String processSpaceImages(String content,
                                   String spaceGroupId,
                                   String imagesSubLocationPath) throws IllegalArgumentException {
    if (StringUtils.isBlank(content)) {
      return content;
    }
    boolean uploadMode = false;
    boolean importMode = false;
    SessionProvider sessionProvider = null;
    try {
      sessionProvider = sessionProviderService.getSystemSessionProvider(null);
      Session session = sessionProvider.getSession("collaboration", repositoryService.getCurrentRepository());
      Node groupNode = session.getRootNode().getNode("Groups");
      if (spaceGroupId.startsWith("/")) {
        spaceGroupId = spaceGroupId.substring(1);
      }
      Node parentNode = groupNode.getNode(spaceGroupId);

      Matcher matcher = UPLOAD_ID_PATTERN.matcher(content);
      Matcher matcherImport = IMPORT_PATTERN.matcher(content);
      if (matcher.find()) {
        uploadMode = true;
      } else {
        if (matcherImport.find()) {
          importMode = true;
        }
      }
      if (!uploadMode && !importMode) {
        return content;
      }
      if (parentNode == null) {
        throw new IllegalArgumentException("Container node for uploaded processed images in HTML content must not be null");
      }

      Node imagesFolderNode = parentNode;

      if (StringUtils.isNotEmpty(imagesSubLocationPath)) {
        for (String folder : imagesSubLocationPath.split("/")) {
          if (imagesFolderNode.canAddMixin("exo:privilegeable")) {
            imagesFolderNode.addMixin("exo:privilegeable");
          }
          Map<String, String[]> permissions = new HashMap<>();
          permissions.put("*:" + "/" + spaceGroupId, PermissionType.ALL);
          ((ExtendedNode) imagesFolderNode).setPermissions(permissions);

          if (StringUtils.isBlank(folder)) {
            continue;
          }
          if (imagesFolderNode.hasNode(folder)) {
            imagesFolderNode = imagesFolderNode.getNode(folder);
            if (imagesFolderNode.isNodeType(NodetypeConstant.EXO_SYMLINK)) {
              imagesFolderNode = linkManager.getTarget(imagesFolderNode);
            }
          } else if (imagesFolderNode.isNodeType(NodetypeConstant.EXO_SYMLINK)) {
            imagesFolderNode = linkManager.getTarget(imagesFolderNode).getNode(folder);
          } else {
            imagesFolderNode = imagesFolderNode.addNode(folder, "nt:unstructured");
          }
        }
      }
      if (uploadMode) {
        content = createImagesfromUpload(content, imagesFolderNode, parentNode);
      }
      if (importMode) {
        content = createImagesfromImport(content, imagesFolderNode, parentNode);
      }
      return content;
    } catch (RepositoryException e) {
      throw new IllegalArgumentException("Cannot find File location", e);
    } catch (IOException e) {
      throw new IllegalArgumentException("Cannot create the image", e);
    }
  }

  /**
   * @since 6.3.0
   * @deprecated Deprecated, Since the uploaded images will be stored in the document storage by the Ckeditor
   *
   */
  @Override
  @Deprecated
  public String processUserImages(String content, String userId, String imagesSubLocationPath) throws IllegalArgumentException {
    if (StringUtils.isBlank(content)) {
      return content;
    }
    boolean uploadMode = false;
    boolean importMode = false;
    SessionProvider sessionProvider = null;
    try {
      sessionProvider = sessionProviderService.getSystemSessionProvider(null);
      Node parentNode = nodeHierarchyCreator.getUserNode(sessionProvider, userId);

      Node imagesFolderNode = parentNode;
      Matcher matcher = UPLOAD_ID_PATTERN.matcher(content);
      Matcher matcherImport = IMPORT_PATTERN.matcher(content);
      if (matcher.find()) {
        uploadMode = true;
      } else {
        if (matcherImport.find()) {
          importMode = true;
        }
      }
      if (!uploadMode && !importMode) {
        return content;
      }
      if (StringUtils.isNotEmpty(imagesSubLocationPath)) {
        for (String folder : imagesSubLocationPath.split("/")) {
          if (StringUtils.isBlank(folder)) {
            continue;
          }
          if (imagesFolderNode.hasNode(folder)) {
            imagesFolderNode = imagesFolderNode.getNode(folder);
            if (imagesFolderNode.isNodeType(NodetypeConstant.EXO_SYMLINK)) {
              imagesFolderNode = linkManager.getTarget(imagesFolderNode);
            }
          } else if (imagesFolderNode.isNodeType(NodetypeConstant.EXO_SYMLINK)) {
            imagesFolderNode = linkManager.getTarget(imagesFolderNode).getNode(folder);
          } else {
            imagesFolderNode = imagesFolderNode.addNode(folder, "nt:unstructured");
          }
        }
      }
      if (uploadMode) {
        content = createImagesfromUpload(content, imagesFolderNode, parentNode);
      }
      if (importMode) {
        content = createImagesfromImport(content, imagesFolderNode, parentNode);
      }
      return content;
    } catch (IOException e) {
      throw new IllegalArgumentException("Cannot create the image", e);
    } catch (Exception e) {
      throw new IllegalArgumentException("Cannot find user data location", e);
    }
  }
  @Override
  public void uploadSpaceFile(String filePath,
                                   String spaceGroupId,
                                    String fileName,
                                   String imagesSubLocationPath) throws IllegalArgumentException {
    if (StringUtils.isBlank(filePath)) {
      return ;
    }
    SessionProvider sessionProvider = null;
    try {
      sessionProvider = sessionProviderService.getSystemSessionProvider(null);
      Session session = sessionProvider.getSession("collaboration", repositoryService.getCurrentRepository());
      Node groupNode = session.getRootNode().getNode("Groups");
      if (spaceGroupId.startsWith("/")) {
        spaceGroupId = spaceGroupId.substring(1);
      }
      Node folderNode = groupNode.getNode(spaceGroupId);

      if (folderNode == null) {
        throw new IllegalArgumentException("Container node for uploaded processed images in HTML content must not be null");
      }
      if (StringUtils.isNotEmpty(imagesSubLocationPath)) {
        for (String folder : imagesSubLocationPath.split("/")) {
          if (StringUtils.isBlank(folder)) {
            continue;
          }
          if (folderNode.hasNode(folder)) {
            folderNode = folderNode.getNode(folder);
            if (folderNode.isNodeType(NodetypeConstant.EXO_SYMLINK)) {
              folderNode = linkManager.getTarget(folderNode);
            }
          } else if (folderNode.isNodeType(NodetypeConstant.EXO_SYMLINK)) {
            folderNode = linkManager.getTarget(folderNode).getNode(folder);
          } else {
            folderNode = folderNode.addNode(folder, "nt:unstructured");
          }
        }
      }
      File file = new File(filePath);
      if (!file.exists()) {
        return;
      }
      int i = 1;
      String originalFileName = fileName;
      while (folderNode.hasNode(fileName)) {
        if (originalFileName.contains(".")) {
          int indexOfPoint = originalFileName.indexOf(".");
          fileName = originalFileName.substring(0, indexOfPoint) + "(" + i + ")" + originalFileName.substring(indexOfPoint);
        } else {
          fileName = originalFileName + "(" + i + ")";
        }
        i++;
      }

      fileName = Text.escapeIllegalJcrChars(fileName);
      fileName = Utils.cleanName(fileName);

      Node imageNode = folderNode.addNode(fileName, "nt:file");
      Node resourceNode = imageNode.addNode("jcr:content", "nt:resource");
      resourceNode.setProperty("jcr:mimeType", URLConnection.guessContentTypeFromName(file.getName()));
      resourceNode.setProperty("jcr:lastModified", Calendar.getInstance());

      try (InputStream inputStream = new FileInputStream(file)) {
        resourceNode.setProperty("jcr:data", inputStream);
        resourceNode.getSession().save();
        folderNode.getSession().save();
      }
    } catch (IOException e) {
      throw new IllegalArgumentException("Cannot create the image", e);
    } catch (Exception e) {
      throw new IllegalArgumentException("Cannot find user data location", e);
    }
  }

  @Override
  public void uploadUserFile(String filePath,
                             String userId,
                             String fileName,
                             String imagesSubLocationPath) throws IllegalArgumentException {
    if (StringUtils.isBlank(filePath)) {
      return ;
    }
    SessionProvider sessionProvider = null;
    try {
      sessionProvider = sessionProviderService.getSystemSessionProvider(null);
      Node parentNode = nodeHierarchyCreator.getUserNode(sessionProvider, userId);

      Node folderNode = parentNode;

      if (StringUtils.isNotEmpty(imagesSubLocationPath)) {
        for (String folder : imagesSubLocationPath.split("/")) {
          if (StringUtils.isBlank(folder)) {
            continue;
          }
          if (folderNode.hasNode(folder)) {
            folderNode = folderNode.getNode(folder);
            if (folderNode.isNodeType(NodetypeConstant.EXO_SYMLINK)) {
              folderNode = linkManager.getTarget(folderNode);
            }
          } else if (folderNode.isNodeType(NodetypeConstant.EXO_SYMLINK)) {
            folderNode = linkManager.getTarget(folderNode).getNode(folder);
          } else {
            folderNode = folderNode.addNode(folder, "nt:unstructured");
          }
        }
      }
      File file = new File(filePath);
      if (!file.exists()) {
        return;
      }
      int i = 1;
      String originalFileName = fileName;
      while (folderNode.hasNode(fileName)) {
        if (originalFileName.contains(".")) {
          int indexOfPoint = originalFileName.indexOf(".");
          fileName = originalFileName.substring(0, indexOfPoint) + "(" + i + ")" + originalFileName.substring(indexOfPoint);
        } else {
          fileName = originalFileName + "(" + i + ")";
        }
        i++;
      }

      fileName = Text.escapeIllegalJcrChars(fileName);
      fileName = Utils.cleanName(fileName);

      Node imageNode = folderNode.addNode(fileName, "nt:file");
      Node resourceNode = imageNode.addNode("jcr:content", "nt:resource");
      resourceNode.setProperty("jcr:mimeType", URLConnection.guessContentTypeFromName(file.getName()));
      resourceNode.setProperty("jcr:lastModified", Calendar.getInstance());

      try (InputStream inputStream = new FileInputStream(file)) {
        resourceNode.setProperty("jcr:data", inputStream);
        resourceNode.getSession().save();
        parentNode.getSession().save();
      }
    } catch (IOException e) {
      throw new IllegalArgumentException("Cannot create the image", e);
    } catch (Exception e) {
      throw new IllegalArgumentException("Cannot find user data location", e);
    }
  }

  /**
   * Process the given HTML content, export Files and replace URLs in the HTML
   * content with files name. Each file is read in a session of the exporter,
   * the identity of the current thread, or the anonymous one when the thread
   * has none: an image the exporter cannot read is left out, and its address
   * stays as it is in the returned content, as does that of an image whose
   * space cannot be read. An image of a space that keeps its documents inside
   * is left out too, its refusal logged with the channel
   * {@value #NOTES_EXPORT_CHANNEL}, and each {@code <img>} element naming it
   * keeps its address and gets as its alternative text a text saying so, in
   * the exporter's language ({@value #KEPT_INSIDE_IMAGE_KEY}), followed by the
   * image's own alternative text when it has one; when that text cannot be
   * read, the element stays as it is.
   * Each image is written to the temporary folder, shared by every export,
   * under a name of its own, {@code <random UUID>_<node name>}, created for
   * this call only; when the call fails, the files it wrote are deleted.
   *
   * @param content_ The HTML content
   * @return The updated HTML content with the images names
   */

  @Override
  public String processImagesForExport(String content_) throws IllegalArgumentException {
    SessionProvider sessionProvider = null;
    List<Path> writtenFiles = new ArrayList<>();
    boolean completed = false;
    try {
      Map<String, String> urlToReplaces = new HashMap<>();
      String content = content_;
      Identity exporter = getExporterIdentity();
      sessionProvider = new IdentitySessionProvider(repositoryService, exporter);
      DocumentSpaceGuard guard = getDocumentSpaceGuard();
      Map<Long, Boolean> decidedSpaces = new HashMap<>();
      Set<String> keptInsideUrls = new HashSet<>();
      String restUploadUrl = "/" + portalContainer.getName() + "/" + portalContainer.getRestContextName() + "/images/"
          + getRepositoryName() + "/";
      while (content.contains(restUploadUrl)) {
        String check_content = content;
        String workspace = content.split(restUploadUrl)[1].split("\"")[0];
        String nodeIdentifier = workspace.split("/")[1].split("\\?")[0];
        workspace = workspace.split("/")[0];
        String urlToReplace = restUploadUrl + workspace + "/" + nodeIdentifier;
        try {
          Node dataNode = wcmService.getReferencedContent(sessionProvider, workspace, nodeIdentifier);
          if (dataNode != null && canExport(guard, dataNode, decidedSpaces, exporter.getUserId(), keptInsideUrls, urlToReplace)) {
            Path tempFile = writeTempFile(dataNode, writtenFiles);
            urlToReplaces.put(urlToReplace,
                              IMAGE_URL_REPLACEMENT_PREFIX + tempFile.getFileName() + IMAGE_URL_REPLACEMENT_SUFFIX);
          }
        } catch (AccessDeniedException e) {
          LOG.debug("The exporter cannot read the node {} of workspace {}: its address is left as it is", nodeIdentifier, workspace);
        } catch (Exception e) {
          throw new IllegalArgumentException("Cannot create the image from workspace: "+workspace+" node id "+nodeIdentifier,e);
        }
        content = content.replace(urlToReplace, "");
        if(check_content.equals(content)){
          break;
        }
      }
      if (!urlToReplaces.isEmpty()) {
        content_ = replaceUrl(content_, urlToReplaces);
      }
      if (!keptInsideUrls.isEmpty()) {
        content_ = writeKeptInsideTexts(content_, keptInsideUrls, exporter.getUserId());
      }
      completed = true;
    } catch (Exception e) {
      throw new IllegalArgumentException("Cannot process the content", e);
    } finally {
      // however the call fails, an error included, the files it wrote are its caller's only once it returns
      if (!completed) {
        deleteFiles(writtenFiles);
      }
      if (sessionProvider != null) {
        sessionProvider.close();
      }
    }
    return content_;
  }

  /**
   * @return the guard reading which space a document belongs to
   */
  protected DocumentSpaceGuard getDocumentSpaceGuard() {
    return DocumentSpaceGuard.getInstance();
  }

  /**
   * Decides whether an image the exporter reads may leave in the export's
   * archive: not while its space keeps its documents inside, whoever the
   * exporter is, its address then added to {@code keptInsideUrls}, nor when
   * its space cannot be read.
   */
  private boolean canExport(DocumentSpaceGuard guard,
                            Node node,
                            Map<Long, Boolean> decidedSpaces,
                            String exporter,
                            Set<String> keptInsideUrls,
                            String url) {
    try {
      Space space = guard.getKeptInsideSpace(node, decidedSpaces);
      if (space == null) {
        return true;
      }
      guard.newDownloadRefusal(space, node, DocumentSpaceGuard.DOWNLOAD_ACTION).audit(exporter, NOTES_EXPORT_CHANNEL);
      keptInsideUrls.add(url);
      return false;
    } catch (RepositoryException e) {
      LOG.warn("Whether the space of an exported image keeps its documents inside could not be read: the image is left out");
      LOG.debug("The space of an exported image could not be read", e);
      return false;
    }
  }

  /**
   * Gives each {@code <img>} element whose source is one of the addresses, with
   * or without a host and a query, the text saying that its space keeps its
   * documents inside as its alternative text, followed by a space and the
   * element's own alternative text when that one is not blank. The element's
   * other attributes, its source included, stay as they are. The text is
   * HTML-escaped, its '/' included, so that no text forms an export marker
   * {@code //-<file name>-//} for its caller to read. Leaves the content as it
   * is when that text cannot be read.
   */
  private String writeKeptInsideTexts(String content, Set<String> urls, String exporter) {
    String text = getKeptInsideImageText(exporter);
    if (StringUtils.isBlank(text)) {
      return content;
    }
    String escapedText = StringUtils.replaceEach(text,
                                                 new String[] { "&", "<", ">", "\"", "'", "/" },
                                                 new String[] { "&amp;", "&lt;", "&gt;", "&quot;", "&#39;", "&#47;" });
    Matcher image = IMAGE_ELEMENT.matcher(content);
    StringBuilder result = new StringBuilder();
    while (image.find()) {
      image.appendReplacement(result, Matcher.quoteReplacement(withKeptInsideText(image, urls, escapedText)));
    }
    image.appendTail(result);
    return result.toString();
  }

  /**
   * @return the image element with the text at the start of its alternative
   *         text, in its own double or single quotes, an unquoted one written
   *         in double quotes, when its source, its first {@code src}
   *         attribute, is one of the addresses; else the element as it is
   */
  private String withKeptInsideText(Matcher image, Set<String> urls, String text) {
    String element = image.group();
    int attributesStart = image.start(1) - image.start();
    Matcher attribute = TAG_ATTRIBUTE.matcher(image.group(1));
    String source = null;
    MatchResult alternativeText = null;
    while (attribute.find()) {
      String name = attribute.group(1);
      if (source == null && "src".equalsIgnoreCase(name)) {
        source = StringUtils.defaultString(getAttributeValue(attribute));
      } else if (alternativeText == null && "alt".equalsIgnoreCase(name)) {
        alternativeText = attribute.toMatchResult();
      }
    }
    String imageSource = source;
    if (imageSource == null || urls.stream().noneMatch(url -> isAddress(imageSource, url))) {
      return element;
    }
    if (alternativeText == null) {
      return element.substring(0, attributesStart) + " alt=\"" + text + "\"" + element.substring(attributesStart);
    }
    String ownText = StringUtils.strip(getAttributeValue(alternativeText));
    char quote = alternativeText.group(3) == null ? '"' : '\'';
    String value = StringUtils.isBlank(ownText) ? text : text + " " + ownText;
    return element.substring(0, attributesStart + alternativeText.start()) + "alt=" + quote + value + quote
        + element.substring(attributesStart + alternativeText.end());
  }

  /**
   * @return the value of an attribute read by {@link #TAG_ATTRIBUTE}, without
   *         its quotes; null when it has none
   */
  private static String getAttributeValue(MatchResult attribute) {
    return ObjectUtils.firstNonNull(attribute.group(2), attribute.group(3), attribute.group(4));
  }

  /**
   * @return whether the source is the address, after a host or not, with a
   *         query or not
   */
  private static boolean isAddress(String source, String url) {
    return source.endsWith(url) || source.contains(url + "?");
  }

  /**
   * @return the alternative text of an image whose space keeps its documents
   *         inside, in the language the platform's locale policy
   *         gives the exporter, else in English: the portal's shared bundles,
   *         SocialIntegration among them, answer the English text for a
   *         language that lacks it, and a read that throws is made again in
   *         English; null when neither can be read
   */
  private String getKeptInsideImageText(String exporter) {
    ResourceBundleService resourceBundleService = getResourceBundleService();
    if (resourceBundleService == null) {
      LOG.warn("No resource bundle service: an image whose space keeps its documents inside keeps its address in the export");
      return null;
    }
    Locale locale = Locale.ENGLISH;
    try {
      String language = getUserLanguage(exporter);
      if (StringUtils.isNotBlank(language)) {
        locale = Locale.forLanguageTag(language.replace('_', '-'));
      }
    } catch (RuntimeException e) {
      LOG.debug("The language of the exporter {} could not be read: English is used", exporter, e);
    }
    String text;
    try {
      text = resourceBundleService.getSharedString(KEPT_INSIDE_IMAGE_KEY, locale);
    } catch (RuntimeException e) {
      LOG.debug("The text {} could not be read in {}", KEPT_INSIDE_IMAGE_KEY, locale, e);
      text = Locale.ENGLISH.equals(locale) ? null : readEnglishText(resourceBundleService);
    }
    if (text == null) {
      LOG.warn("The text {} could not be read: an image whose space keeps its documents inside keeps its address in the export",
               KEPT_INSIDE_IMAGE_KEY);
    }
    return text;
  }

  /**
   * @return the language the platform's locale policy gives the user
   */
  protected String getUserLanguage(String userId) {
    return NotificationPluginUtils.getLanguage(userId);
  }

  /**
   * @return the service reading the platform's resource bundles
   */
  protected ResourceBundleService getResourceBundleService() {
    return CommonsUtils.getService(ResourceBundleService.class);
  }

  private String readEnglishText(ResourceBundleService resourceBundleService) {
    try {
      return resourceBundleService.getSharedString(KEPT_INSIDE_IMAGE_KEY, Locale.ENGLISH);
    } catch (RuntimeException e) {
      LOG.debug("The text {} could not be read in English", KEPT_INSIDE_IMAGE_KEY, e);
      return null;
    }
  }

  private Path writeTempFile(Node dataNode, List<Path> writtenFiles) throws RepositoryException, IOException {
    try (InputStream data = dataNode.getNode("jcr:content").getProperty("jcr:data").getStream()) {
      Path tempFile = Files.createFile(Path.of(System.getProperty("java.io.tmpdir"), getTempFileName(dataNode.getName())));
      writtenFiles.add(tempFile);
      try (OutputStream outputStream = Files.newOutputStream(tempFile)) {
        IOUtils.copy(data, outputStream);
      }
      return tempFile;
    }
  }

  /**
   * A name drawn for this file, keeping its node name, which an imported note
   * gives its image, when the whole name fits a file name; only its extension
   * otherwise.
   */
  private static String getTempFileName(String nodeName) {
    String fileName = UUID.randomUUID() + "_" + nodeName;
    if (fileName.getBytes(StandardCharsets.UTF_8).length <= MAX_FILE_NAME_BYTES) {
      return fileName;
    }
    String extension = StringUtils.substringAfterLast(nodeName, ".");
    return UUID.randomUUID()
        + (StringUtils.isAlphanumeric(extension) && extension.length() <= MAX_EXTENSION_LENGTH ? "." + extension : "");
  }

  private static void deleteFiles(List<Path> files) {
    for (Path file : files) {
      try {
        Files.deleteIfExists(file);
      } catch (IOException e) {
        LOG.warn("Cannot delete an image file of a failed export", e);
      }
    }
  }

  private Identity getExporterIdentity() {
    ConversationState state = ConversationState.getCurrent();
    return state == null || state.getIdentity() == null ? new Identity(IdentityConstants.ANONIM) : state.getIdentity();
  }

  private String replaceUrl(String body, Map<String, String> urlToReplaces) {
    for (String url : urlToReplaces.keySet()) {
      while (body.contains(url)) {
        String check_content = body;
        body = body.replace(url, urlToReplaces.get(url));
        if(body.equals(check_content)){
          break;
        }
      }
    }
    return body;
  }

  private String getJcrURI(Node imageNode) throws RepositoryException {
    if (!imageNode.isNodeType(NodetypeConstant.MIX_REFERENCEABLE)) {
      imageNode.addMixin(NodetypeConstant.MIX_REFERENCEABLE);
    }
    return "/" + portalContainer.getName() + "/" + portalContainer.getRestContextName() + "/images/" + getRepositoryName() + "/"
        + imageNode.getSession().getWorkspace().getName() + "/" + imageNode.getUUID();
  }

  public String getRepositoryName() {
    if (repositoryName == null) {
      try {
        this.repositoryName = repositoryService.getCurrentRepository().getConfiguration().getName();
      } catch (RepositoryException e) {
        this.repositoryName = repositoryService.getConfig().getDefaultRepositoryName();
      }
    }
    return repositoryName;
  }

  private String createImagesfromUpload(String content, Node imagesFolderNode, Node parentNode) throws RepositoryException,
                                                                                                IOException {
    Set<String> processedUploads = new HashSet<>();
    Map<String, String> urlToReplaces = new HashMap<>();
    String processedContent = content;
    Matcher matcher = UPLOAD_ID_PATTERN.matcher(content);
    matcher.find();
    do {
      String uploadId = matcher.group(matcher.groupCount() - 1);
      if (!processedUploads.contains(uploadId)) {

        UploadResource uploadedResource = uploadService.getUploadResource(uploadId);
        if (uploadedResource == null) {
          continue;
        }
        String fileName = uploadedResource.getFileName();

        int i = 1;
        String originalFileName = fileName;
        while (imagesFolderNode.hasNode(fileName)) {
          if (originalFileName.contains(".")) {
            int indexOfPoint = originalFileName.indexOf(".");
            fileName = originalFileName.substring(0, indexOfPoint) + "(" + i + ")" + originalFileName.substring(indexOfPoint);
          } else {
            fileName = originalFileName + "(" + i + ")";
          }
          i++;
        }

        fileName = Text.escapeIllegalJcrChars(fileName);
        fileName = Utils.cleanName(fileName);

        Node imageNode = imagesFolderNode.addNode(fileName, "nt:file");
        Node resourceNode = imageNode.addNode("jcr:content", "nt:resource");
        resourceNode.setProperty("jcr:mimeType", uploadedResource.getMimeType());
        resourceNode.setProperty("jcr:lastModified", Calendar.getInstance());

        String fileDiskLocation = uploadedResource.getStoreLocation();
        try (InputStream inputStream = new FileInputStream(fileDiskLocation)) {
          resourceNode.setProperty("jcr:data", inputStream);
          resourceNode.getSession().save();
          parentNode.getSession().save();
        }

        uploadService.removeUploadResource(uploadId);

        int uploadIdIndex = matcher.start();
        String urlToReplace = getURLToReplace(processedContent, uploadId, uploadIdIndex);
        if (!UPLOAD_URL_PATTERN.matcher(urlToReplace).matches()) {
          LOG.warn("Unrecognized URL to replace in activity body {}", urlToReplace);
          continue;
        }

        String fileURI = getJcrURI(imageNode);
        if (StringUtils.isNotBlank(urlToReplace)) {
          urlToReplaces.put(urlToReplace, fileURI);
          processedUploads.add(uploadId);
        }
      }

    } while (matcher.find());
    return replaceUrl(content, urlToReplaces);
  }

  private String createImagesfromImport(String content, Node imagesFolderNode, Node parentNode) throws RepositoryException,
                                                                                                IOException {
    Set<String> processedUploads = new HashSet<>();
    String processedContent = content;
    while (processedContent.contains("src=\"" + IMAGE_URL_REPLACEMENT_PREFIX)) {
      String check_content = processedContent;
      String fileName = processedContent.split("src=\"//-")[1].split("-//")[0];

      if (!processedUploads.contains(fileName)) {

        File file = new File(System.getProperty("java.io.tmpdir") + File.separator + fileName);
        if (!file.exists()) {
          String urlToReplace = IMAGE_URL_REPLACEMENT_PREFIX + fileName + IMAGE_URL_REPLACEMENT_SUFFIX;
          processedContent = processedContent.replace(urlToReplace, "");
          continue;
        }
        fileName = file.getName();
        int i = 1;
        String originalFileName = fileName;
        while (imagesFolderNode.hasNode(fileName)) {
          if (originalFileName.contains(".")) {
            int indexOfPoint = originalFileName.indexOf(".");
            fileName = originalFileName.substring(0, indexOfPoint) + "(" + i + ")" + originalFileName.substring(indexOfPoint);
          } else {
            fileName = originalFileName + "(" + i + ")";
          }
          i++;
        }

        fileName = Text.escapeIllegalJcrChars(fileName);
        fileName = Utils.cleanName(fileName);

        Node imageNode = imagesFolderNode.addNode(fileName, "nt:file");
        Node resourceNode = imageNode.addNode("jcr:content", "nt:resource");
        resourceNode.setProperty("jcr:mimeType", URLConnection.guessContentTypeFromName(file.getName()));
        resourceNode.setProperty("jcr:lastModified", Calendar.getInstance());

        try (InputStream inputStream = new FileInputStream(file)) {
          resourceNode.setProperty("jcr:data", inputStream);
          resourceNode.getSession().save();
          parentNode.getSession().save();
        }
        String urlToReplace = IMAGE_URL_REPLACEMENT_PREFIX + file.getName() + IMAGE_URL_REPLACEMENT_SUFFIX;
        String fileURI = getJcrURI(imageNode);
        if (StringUtils.isNotBlank(urlToReplace)) {
          processedContent = processedContent.replace(urlToReplace, fileURI);
        }
        file.delete();
      }
     if(processedContent.equals(check_content)){
       break;
     }
    }
    return processedContent;
  }
}
