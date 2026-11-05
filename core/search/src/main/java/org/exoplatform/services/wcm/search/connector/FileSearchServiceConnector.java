/*
 * Copyright (C) 2003-2013 eXo Platform SAS.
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
 */
package org.exoplatform.services.wcm.search.connector;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import javax.jcr.Node;
import javax.jcr.RepositoryException;

import org.apache.commons.lang3.LocaleUtils;
import org.apache.commons.lang3.StringUtils;
import org.codehaus.groovy.util.ListHashMap;
import org.json.simple.JSONObject;

import org.exoplatform.commons.search.es.client.ElasticSearchingClient;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.PropertiesParam;
import org.exoplatform.ecms.legacy.search.data.SearchContext;
import org.exoplatform.ecms.legacy.search.data.SearchResult;
import org.exoplatform.ecms.legacy.search.es.ElasticSearchServiceConnector;
import org.exoplatform.services.cms.documents.DocumentService;
import org.exoplatform.services.cms.drives.DriveData;
import org.exoplatform.services.cms.impl.Utils;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.core.ExtendedSession;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.wcm.core.NodeLocation;
import org.exoplatform.services.wcm.search.base.EcmsSearchResult;
import org.exoplatform.services.wcm.search.model.FileSearchMatchRequest;
import org.exoplatform.services.wcm.search.model.FileSearchMatches;
import org.exoplatform.services.wcm.search.model.SearchFieldMatches;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;
import org.exoplatform.social.metadata.MetadataService;
import org.exoplatform.social.metadata.model.MetadataItem;
import org.exoplatform.social.metadata.model.MetadataObject;

/**
 * Search connector for files
 */
public class FileSearchServiceConnector extends ElasticSearchServiceConnector {

  /** The property of {@code constructor.params} holding the contributed ids' boost. */
  public static final String  CONTRIBUTED_BOOST_PROPERTY = "contributedBoost";

  /** The score a contributed file gets when the property is unset or invalid. */
  public static final double  DEFAULT_CONTRIBUTED_BOOST  = 5.0d;

  /** The smallest boost accepted for contributed files. */
  public static final double  MIN_CONTRIBUTED_BOOST      = 0.1d;

  /** The largest boost accepted for contributed files. */
  public static final double  MAX_CONTRIBUTED_BOOST      = 100d;

  /**
   * The most files all contributors together add to one keyword search: the
   * ids are written into the search request.
   */
  public static final int     MAX_CONTRIBUTED_FILES      = 1000;

  private static final String CHARSET_UTF_8 = "UTF-8";
  private static final String DECODE_REGEX = "%(?![0-9a-fA-F]{2})";
  private static final String FILE_METADATA_OBJECT_TYPE = "file";

  private static final Log LOG = ExoLogger.getLogger(FileSearchServiceConnector.class.getName());

  private RepositoryService repositoryService;

  private DocumentService documentService;

  private double          contributedBoost;

  public FileSearchServiceConnector(InitParams initParams, ElasticSearchingClient client, RepositoryService repositoryService, DocumentService documentService) {
    super(initParams, client);
    this.repositoryService = repositoryService;
    this.documentService = documentService;
    this.setEnabledForAnonymous(true);
    PropertiesParam params = initParams == null ? null : initParams.getPropertiesParam("constructor.params");
    this.contributedBoost = parseContributedBoost(params == null ? null : params.getProperty(CONTRIBUTED_BOOST_PROPERTY));
  }

  /**
   * The score a contributed file gets in a keyword search.
   *
   * @return the boost in use
   */
  public double getContributedBoost() {
    return contributedBoost;
  }

  /**
   * Asks every file search contributor once for the files matching a
   * keyword, and merges their answers in the contributors' order: each id
   * once, only ids a search request may carry
   * ({@value ElasticSearchServiceConnector#CONTRIBUTED_ID_PATTERN}), at most
   * {@value #MAX_CONTRIBUTED_FILES} in all, its first contributor's match line
   * kept. A contributor that throws is logged and skipped.
   *
   * @param request what the contributors are asked
   * @return the merged answer, empty when no contributor found anything
   */
  public FileSearchMatches collectContributions(FileSearchMatchRequest request) {
    return collectContributions(getSearchMatchPlugins(), request);
  }

  /**
   * Asks the file search contributors for a keyword search when unified
   * search asks for field matches: never for a search without a keyword (a
   * favorites-only or tags-only one), and never when field matches are not
   * asked. The contributors get the keyword as typed.
   *
   * @param fieldMatches whether the search asks for field matches
   * @param viewer the user searching
   * @param keyword the keyword as typed
   * @param spaceIds the spaces the search is limited to, none for all
   * @param limit the most results the search shows
   * @param locale the user's language, English when unknown
   * @return the merged answer, empty when the contributors are not asked
   */
  public FileSearchMatches collectContributions(boolean fieldMatches,
                                                Identity viewer,
                                                String keyword,
                                                List<Long> spaceIds,
                                                int limit,
                                                Locale locale) {
    if (!fieldMatches || StringUtils.isBlank(keyword)) {
      return FileSearchMatches.EMPTY;
    }
    return collectContributions(new FileSearchMatchRequest(viewer,
                                                           keyword,
                                                           spaceIds == null ? List.of() : List.copyOf(spaceIds),
                                                           limit,
                                                           locale == null ? Locale.ENGLISH : locale));
  }

  /**
   * Sets on each result the line its contributor gave for it, and none on a
   * result no contributor found.
   *
   * @param results the search results
   * @param contributions the contributors' merged answer
   */
  public static void attachFieldMatches(Collection<SearchResult> results, FileSearchMatches contributions) {
    Map<String, SearchFieldMatches> matches = contributions == null ? null : contributions.matches();
    if (results == null || matches == null || matches.isEmpty()) {
      return;
    }
    results.forEach(result -> {
      if (result instanceof EcmsSearchResult ecmsResult && ecmsResult.getId() != null) {
        ecmsResult.setFieldMatches(matches.get(ecmsResult.getId()));
      }
    });
  }

  /**
   * Merges the answers of the given contributors, as
   * {@link #collectContributions(FileSearchMatchRequest)} does.
   *
   * @param plugins the contributors
   * @param request what they are asked
   * @return the merged answer
   */
  FileSearchMatches collectContributions(List<FileSearchMatchPlugin> plugins, FileSearchMatchRequest request) {
    if (plugins == null || plugins.isEmpty()) {
      return FileSearchMatches.EMPTY;
    }
    LinkedHashSet<String> fileIds = new LinkedHashSet<>();
    Map<String, SearchFieldMatches> matches = new HashMap<>();
    for (FileSearchMatchPlugin plugin : plugins) {
      FileSearchMatches answer;
      try {
        answer = plugin.search(request);
      } catch (RuntimeException e) {
        LOG.warn("File search contributor {} failed, the search goes on without it: {}",
                 plugin.getClass().getName(),
                 e.getMessage());
        continue;
      }
      if (answer == null || answer.fileIds() == null) {
        continue;
      }
      for (String fileId : answer.fileIds()) {
        if (fileId != null && fileId.matches(CONTRIBUTED_ID_PATTERN) && fileIds.size() < MAX_CONTRIBUTED_FILES
            && fileIds.add(fileId) && answer.matches() != null && answer.matches().get(fileId) != null) {
          matches.putIfAbsent(fileId, answer.matches().get(fileId));
        }
      }
    }
    return new FileSearchMatches(List.copyOf(fileIds), matches);
  }

  /**
   * The file search contributors, looked up by type at each search: an
   * add-on's Spring {@code @Service} is registered in the portal container by
   * the Kernel-Spring bridge, whatever its add-on's boot order.
   *
   * @return the contributors, empty when none
   */
  List<FileSearchMatchPlugin> getSearchMatchPlugins() {
    ExoContainer container = ExoContainerContext.getCurrentContainer();
    List<FileSearchMatchPlugin> plugins = container == null ? null
                                                            : container.getComponentInstancesOfType(FileSearchMatchPlugin.class);
    return plugins == null ? List.of() : plugins;
  }

  /**
   * Reads the contributed files' boost: a number from
   * {@link #MIN_CONTRIBUTED_BOOST} to {@link #MAX_CONTRIBUTED_BOOST}; an unset
   * value gives the default, and an invalid one the default and a warning.
   *
   * @param value the property's value
   * @return the boost
   */
  static double parseContributedBoost(String value) {
    if (StringUtils.isBlank(value)) {
      return DEFAULT_CONTRIBUTED_BOOST;
    }
    try {
      double boost = Double.parseDouble(value.trim());
      if (boost >= MIN_CONTRIBUTED_BOOST && boost <= MAX_CONTRIBUTED_BOOST) {
        return boost;
      }
    } catch (NumberFormatException e) {
      // falls through to the warning
    }
    LOG.warn("Property exo.unified-search.connector.file.contributed.boost '{}' is not a number from {} to {}, the default {} is used",
             value,
             MIN_CONTRIBUTED_BOOST,
             MAX_CONTRIBUTED_BOOST,
             DEFAULT_CONTRIBUTED_BOOST);
    return DEFAULT_CONTRIBUTED_BOOST;
  }

  /**
   * Builds the clauses matching a file whose indexed permissions, its ACL
   * owner and every identity of its access entries, name the current user or
   * one of their memberships: a file shared with the user or with one of their
   * groups is one. Unlike the permission filter of every search, it has no
   * clause for "any", which a file visible to any user carries without
   * naming anyone.
   *
   * @return the clauses, separated by commas, for a bool should
   */
  public String getExplicitPermissionFilter() {
    Set<String> memberships = getUserMemberships();
    StringBuilder permissionSB = new StringBuilder().append("{\n")
                                                    .append("  \"term\" : { \"permissions\" : \"")
                                                    .append(ConversationState.getCurrent().getIdentity().getUserId())
                                                    .append("\" }\n")
                                                    .append("}");
    if (!memberships.isEmpty()) {
      permissionSB.append(",\n{\n")
                  .append("  \"regexp\" : { \"permissions\" : \"")
                  .append(StringUtils.join(memberships, "|"))
                  .append("\" }\n")
                  .append("}");
    }
    return permissionSB.toString();
  }

  @Override
  protected String getSourceFields() {
    List<String> fields = Arrays.asList("name",
            "title",
            "tags",
            "workspace",
            "path",
            "author",
            "createdDate",
            "lastUpdatedDate",
            "lastModifier",
            "fileType",
            "fileSize",
            "version",
            "activityId");

    return fields.stream().map(field -> "\"" + field + "\"").collect(Collectors.joining(","));
  }

  @Override
  protected SearchResult buildHit(JSONObject jsonHit, SearchContext searchContext) {
    SearchResult searchResult = super.buildHit(jsonHit, searchContext);

    JSONObject hitSource = (JSONObject) jsonHit.get("_source");
    String id = (String) jsonHit.get("_id");
    String workspace = (String) hitSource.get("workspace");
    String nodePath = (String) hitSource.get("path");
    String fileType = (String) hitSource.get("fileType");
    String fileSize = (String) hitSource.get("fileSize");
    String lastEditor = (String) hitSource.get("lastModifier");
    String version = (String) hitSource.get("version");
    List<String> tags = (List<String>) hitSource.get("tags");
    LinkedHashMap<String, String> previewBreadcrumb = new LinkedHashMap<>();
    String drive = "";
    ExtendedSession session = null;
    boolean isCloudDrive = false;
    try {
      session = (ExtendedSession) WCMCoreUtils.getSystemSessionProvider().getSession("collaboration", repositoryService.getCurrentRepository());
      Node node = session.getNodeByIdentifier(id);
      previewBreadcrumb = documentService.getFilePreviewBreadCrumb(node);
      drive = Utils.getSearchDocumentDrive(node);
      isCloudDrive = node.hasProperty("ecd:driveUUID");
    } catch (Exception e ) {
      LOG.error("Error while getting file node " + id, e);
    } finally {
      if (session != null) {
        session.logout();
      }
    }
    String driveName = "";
    try {
      DriveData driveOfNode = documentService.getDriveOfNode(nodePath);
      if(driveOfNode != null) {
        driveName = driveOfNode.getName() + " - ";
      }
    } catch (Exception e) {
      LOG.warn("Cannot get drive of node " + nodePath, e);
    }

    String lang = Locale.getDefault().getLanguage();
    if (searchContext != null) {
      String language = searchContext.getParamValue(SearchContext.RouterParams.LANG.create());
      if (StringUtils.isNotBlank(language)) {
        lang = language;
      }
    }

    String downloadUrl = getDownloadUrl(workspace, nodePath);

    String formattedFileSize = getFormattedFileSize(fileSize);
    EcmsSearchResult ecmsSearchResult = new EcmsSearchResult(getUrl(nodePath),
            decode(searchResult.getTitle()),
            searchResult.getDate(),
            searchResult.getRelevancy(),
            fileType,
            nodePath,
            previewBreadcrumb,
            id,
            downloadUrl,
            version,
            formattedFileSize,
            drive,
            lastEditor);

    ecmsSearchResult.setTags(tags);
    ecmsSearchResult.setImageUrl(getImageUrl(workspace, nodePath));
    ecmsSearchResult.setExcerpt(searchResult.getExcerpt());
    ecmsSearchResult.setExcerpts(searchResult.getExcerpts());
    String formattedDate = getFormattedDate(searchResult.getDate(), lang);
    ecmsSearchResult.setDetail(driveName + formattedFileSize + " - " + formattedDate);

    String userId = ConversationState.getCurrent() != null ? ConversationState.getCurrent().getIdentity().getUserId() : null;
    boolean isAnonymous = userId == null || userId.isEmpty() || userId.equals(IdentityConstants.ANONIM);
    ecmsSearchResult.setBreadcrumb(isAnonymous ? null : getBreadcrumb(nodePath));
    if (isAnonymous) {
      ecmsSearchResult.setPreviewUrl(downloadUrl.toString());
      ecmsSearchResult.setUrl(downloadUrl.toString());
    }
    ecmsSearchResult.setMetadatas(retrieveMetadataItems(id) );
    ecmsSearchResult.setCloudDrive(isCloudDrive);

    return ecmsSearchResult;
  }

  private String decode(String message) {
    try {
      return URLDecoder.decode(message.replaceAll(DECODE_REGEX, "%25"), CHARSET_UTF_8);
    } catch (Exception e) {
      LOG.warn("Error decoding message: {}. return it as it is.", message, e);
      return message;
    }
  }

  private String getDownloadUrl(String workspace, String nodePath) {
    String restContextName =  WCMCoreUtils.getRestContextName();

    String repositoryName = getRepositoryName();

    StringBuffer downloadUrl = new StringBuffer();
    downloadUrl.append('/').append(restContextName).append("/jcr/").
            append(repositoryName).append('/').
            append(workspace).append(nodePath);
    return downloadUrl.toString();
  }

  private Map<String, List<MetadataItem>> retrieveMetadataItems(String nodeId) {
    MetadataService metadataService = CommonsUtils.getService(MetadataService.class);
    MetadataObject metadataObject = new MetadataObject(FILE_METADATA_OBJECT_TYPE, nodeId);
    List<MetadataItem> metadataItems = metadataService.getMetadataItemsByObject(metadataObject);
    Map<String, List<MetadataItem>> metadata = new HashMap<>();
    metadataItems.forEach(metadataItem -> {
      String type = metadataItem.getMetadata().getType().getName();
      metadata.computeIfAbsent(type, k -> new ArrayList<>());
      metadata.get(type).add(metadataItem);
    });
    return metadata;
  }

  protected String getUrl(String nodePath) {
    String url = "";
    try {
      url = documentService.getLinkInDocumentsApp(nodePath);
    } catch (Exception e) {
      LOG.error("Cannot get url of document " + nodePath, e);
    }
    return url;
  }

  protected String getFormattedDate(long createdDateTime, String lang) {
    try {
      Locale locale = LocaleUtils.toLocale(lang);
      DateTimeFormatter df = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.FULL, FormatStyle.SHORT).withLocale(locale).withZone(ZoneId.systemDefault());
      return df.format(Instant.ofEpochMilli(createdDateTime));
    } catch (Exception e) {
      LOG.error("Cannot format date for timestamp " + createdDateTime, e);
      return "";
    }
  }

  protected String getFormattedFileSize(String fileSize) {
    try {
      Long size = Long.parseLong(fileSize);
      return Utils.formatSize(size);
    } catch (Exception e) {
      LOG.error("Cannot format file size " + fileSize, e);
      return "";
    }
  }

  protected String getImageUrl(String workspace, String nodePath) {
    try {
      String path = nodePath.replaceAll("'", "\\\\'");
      String encodedPath = URLEncoder.encode(path, "utf-8");
      encodedPath = encodedPath.replaceAll ("%2F", "/");    //we won't encode the slash characters in the path
      String restContextName = WCMCoreUtils.getRestContextName();
      String repositoryName = null;
      try {
        repositoryName = repositoryService.getCurrentRepository().getConfiguration().getName();
      } catch (RepositoryException e) {
        LOG.error("Cannot get repository name", e);
      }
      String thumbnailImage = "/" + restContextName + "/thumbnailImage/medium/" +
                              repositoryName + "/" + workspace + encodedPath;
      return thumbnailImage;
    } catch (UnsupportedEncodingException e) {
      LOG.error("Cannot encode path " + nodePath, e);
      return "";
    }
  }

  /**
   * Build the breadcrumb of the file.
   * The map keys contains the node path and the map value contains the node title and the node link.
   * @param nodePath Path of the node to build the breadcrumb
   * @return The breadcrumb
   */
  protected Map<String, List<String>> getBreadcrumb(String nodePath) {
    Map<String, List<String>> uris = new ListHashMap<>();

    try {
      if (nodePath.endsWith("/")) {
        nodePath = nodePath.substring(0, nodePath.length() - 1);
      }

      DriveData drive = documentService.getDriveOfNode(nodePath);
      if (drive == null) {
        LOG.warn("Can't find associated drive of node with path '{}'. No breadcrumb will be returned", nodePath);
        return uris;
      }

      String nodePathFromDrive = nodePath;

      String driveHomePath = drive.getResolvedHomePath();
      if(nodePath.startsWith(driveHomePath)) {
        nodePathFromDrive = nodePath.substring(driveHomePath.length());
      }

      if (nodePathFromDrive.startsWith("/")) {
        nodePathFromDrive = nodePathFromDrive.substring(1);
      }

      String path = driveHomePath;
      for (String nodeName : nodePathFromDrive.split("/")) {
        path += "/" + nodeName;
        try {
          Node docNode = NodeLocation.getNodeByExpression(
                  WCMCoreUtils.getRepository().getConfiguration().getName() + ":" +
                          drive.getWorkspace() + ":" + path);
          if(docNode != null) {
            String nodeTitle = Utils.getTitle(docNode);

            String docLink = documentService.getLinkInDocumentsApp(path, drive);

            List<String> titleAndLink = new ArrayList<>();
            titleAndLink.add(nodeTitle);
            titleAndLink.add(docLink);

            uris.put(path, titleAndLink);
          }
        } catch (Exception e) {
          LOG.error("Cannot get title and link of node " + nodeName, e);
        }
      }

    } catch (Exception e){
      LOG.error("Error while building breadcrumb of file " + nodePath, e);
    }

    return uris;
  }

  protected String getRepositoryName() {
    try {
      return repositoryService.getCurrentRepository().getConfiguration().getName();
    } catch (RepositoryException e) {
      LOG.debug("Cannot get repository name", e);
      return "repository";
    }
  }

}
