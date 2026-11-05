/**
 * 
 */
package org.exoplatform.services.wcm.search;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import javax.annotation.security.RolesAllowed;
import javax.jcr.Node;
import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

import org.exoplatform.container.PortalContainer;
import org.exoplatform.ecms.legacy.search.data.SearchResult;
import org.exoplatform.ecms.legacy.search.es.ElasticSearchFilter;
import org.exoplatform.ecms.legacy.search.es.ElasticSearchFilterType;
import org.exoplatform.portal.application.localization.LocalizationFilter;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.services.cms.BasePath;
import org.exoplatform.services.cms.impl.Utils;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.jcr.ext.hierarchy.NodeHierarchyCreator;
import org.exoplatform.services.rest.resource.ResourceContainer;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.wcm.search.base.EcmsSearchResult;
import org.exoplatform.services.wcm.search.connector.FileSearchServiceConnector;
import org.exoplatform.services.wcm.search.model.FileSearchMatchRequest;
import org.exoplatform.services.wcm.search.model.FileSearchMatches;
import org.exoplatform.services.wcm.search.model.SearchFieldMatches;
import org.exoplatform.social.metadata.favorite.FavoriteService;
import org.exoplatform.social.metadata.tag.TagService;
import org.exoplatform.social.rest.api.RestUtils;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * @author Ayoub Zayati
 */
@Path("search/documents")
@Tag(name = "search/documents", description = "Managing search documents")
public class FileSearchRestService implements ResourceContainer {

  private FileSearchServiceConnector fileSearchServiceConnector;
  
  private NodeHierarchyCreator nodeHierarchyCreator;

  private static final int DEFAULT_LIMIT = 20;

  public FileSearchRestService(FileSearchServiceConnector fileSearchServiceConnector, NodeHierarchyCreator nodeHierarchyCreator) {
    this.fileSearchServiceConnector = fileSearchServiceConnector;
    this.nodeHierarchyCreator = nodeHierarchyCreator;
  }

  @GET
  @Path("/recent")
  @RolesAllowed("users")
  @Produces(MediaType.APPLICATION_JSON)
  @Operation(
          summary = "Gets recent documents",
          method = "GET",
          description = "This returns recent documents")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "200", description = "Request fulfilled") })
  public Response searchRecentDocuments(@Parameter(description = "Query string") @QueryParam("q") String query,
                                        @Parameter(description = "My work") @Schema(defaultValue = "false") @QueryParam("myWork") boolean myWork,
                                        @Parameter(description = "Sort field") @QueryParam("sortField") String sortField,
                                        @Parameter(description = "Sort direction") @QueryParam("sortDirection") String sortDirection,
                                        @Parameter(description = "Limit") @Schema(defaultValue = "20") @QueryParam("limit") int limit,
                                        @Parameter(description = "favorites") @Schema(defaultValue = "false") @QueryParam("favorites") boolean favorites,
                                        @Parameter(description = "Tag names list") @Schema(defaultValue = "false") @QueryParam("tags") List<String> tagNames,
                                        @Parameter(description = "Space id") @QueryParam("spaceId") List<Long> spaceIds,
                                        @Parameter(description = "With a query, whether other add-ons' matches (form values) are searched too and described per file, as unified search asks") @Schema(defaultValue = "false") @QueryParam("fieldMatches") boolean fieldMatches
                                        ) throws Exception {

    if (limit <= 0) {
      limit = DEFAULT_LIMIT;
    }
    List<ElasticSearchFilter> recentFilters = new ArrayList<>();
    String userid = String.valueOf(RestUtils.getCurrentUserIdentityId());
    if (myWork) {
      recentFilters.add(filterMyWorkingDocuments());
    }
    Map<String, List<String>> metadataFilters = new HashMap<>();
    if (favorites) {
      StringBuilder recentFilter = new StringBuilder();
      metadataFilters.put(FavoriteService.METADATA_TYPE.getName(), Collections.singletonList(userid));
      String favoriteQuery = buildFavoriteQueryStatement(metadataFilters.get(FavoriteService.METADATA_TYPE.getName()));
      recentFilter.append(favoriteQuery);
      recentFilters.add(new ElasticSearchFilter(ElasticSearchFilterType.FILTER_MATADATAS, "", recentFilter.toString()));
    }
    if (CollectionUtils.isNotEmpty(spaceIds)) {
     List<String> spaceIdsString = spaceIds.stream().map(String::valueOf).toList();
     recentFilters.add(new ElasticSearchFilter(ElasticSearchFilterType.FILTER_BY_SPACE, "",StringUtils.join(spaceIdsString, ",")));
    }
    if (!CollectionUtils.isEmpty(tagNames)) {
      StringBuilder recentFilter = new StringBuilder();
      metadataFilters.put(TagService.METADATA_TYPE.getName(), tagNames);
      String tagsQuery = buildTagsQueryStatement(metadataFilters.get(TagService.METADATA_TYPE.getName()));
      recentFilter.append(tagsQuery);
      recentFilters.add(new ElasticSearchFilter(ElasticSearchFilterType.FILTER_MATADATAS, "", recentFilter.toString()));
    }
    recentFilters.add(getFileTypesFilter(myWork));
    UserACL userACL = PortalContainer.getInstance().getComponentInstanceOfType(UserACL.class);
    if (!userACL.isSuperUser(ConversationState.getCurrent().getIdentity()) && !userACL.isUserInGroup(ConversationState.getCurrent().getIdentity(), userACL.getAdminGroups())) {
      recentFilters.add(getNonAdminScopeFilter());
    }
    FileSearchMatches contributions = FileSearchMatches.EMPTY;
    if (fieldMatches && StringUtils.isNotBlank(query)) {
      Locale locale = LocalizationFilter.getCurrentLocale();
      contributions = fileSearchServiceConnector.collectContributions(new FileSearchMatchRequest(ConversationState.getCurrent()
                                                                                                                  .getIdentity(),
                                                                                                 query,
                                                                                                 spaceIds == null ? List.of()
                                                                                                                  : List.copyOf(spaceIds),
                                                                                                 limit,
                                                                                                 locale == null ? Locale.ENGLISH
                                                                                                                : locale));
    }
    if (StringUtils.isNotBlank(query)) {
      query = query.replace("#", " ")
                   .replace("$", " ")
                   .replace("_", " ")
                   .replace(".", " ");
    }
    Collection<SearchResult> recentDocuments = fileSearchServiceConnector.filteredSearch(null,
                                                                                         query,
                                                                                         recentFilters,
                                                                                         null,
                                                                                         0,
                                                                                         limit,
                                                                                         sortField,
                                                                                         sortDirection,
                                                                                         contributions.fileIds(),
                                                                                         fileSearchServiceConnector.getContributedBoost());
    Map<String, SearchFieldMatches> matches = contributions.matches();
    if (!matches.isEmpty()) {
      recentDocuments.forEach(result -> {
        if (result instanceof EcmsSearchResult ecmsResult && ecmsResult.getId() != null) {
          ecmsResult.setFieldMatches(matches.get(ecmsResult.getId()));
        }
      });
    }
    return Response.ok(recentDocuments).build();
  }

  @GET
  @Path("/recentSpaces")
  @RolesAllowed("users")
  @Produces(MediaType.APPLICATION_JSON)
  @Operation(
          summary = "Gets recent spaces documents",
          method = "GET",
          description = "This returns recent spaces documents")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "200", description = "Request fulfilled") })
  public Response searchRecentSpacesDocuments(@Parameter(description = "Limit") @Schema(defaultValue = "20") @QueryParam("limit") int limit) throws Exception {
    if (limit <= 0) {
      limit = DEFAULT_LIMIT;
    }
    List<ElasticSearchFilter> recentSpacesFilters = new ArrayList<ElasticSearchFilter>();
    recentSpacesFilters.add(getFileTypesFilter());
    recentSpacesFilters.add(getPathsFilter(Arrays.asList(Utils.SPACES_NODE_PATH)));
    Collection<SearchResult> recentSpacesDocuments = fileSearchServiceConnector.filteredSearch(null, null, recentSpacesFilters, null, 0, limit, "date", "desc");
    return Response.ok(recentSpacesDocuments).build();
  }

  private ElasticSearchFilter getFileTypesFilter(boolean myWork) {
    StringBuilder fileTypesFilter = new StringBuilder();
    fileTypesFilter.append("{\n \"term\" : { \"fileType\" : \"application/pdf\" }\n }");
    fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet\" }\n }");
    fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"application/vnd.ms-excel\" }\n }");
    fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"text/plain\" }\n }");
    fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"application/rtf\" }\n }");
    fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"application/vnd.openxmlformats-officedocument.presentationml.presentation\" }\n }");
    fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"application/vnd.ms-powerpoint\" }\n }");
    fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"application/vnd.oasis.opendocument.text\" }\n }");
    fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"application/msword\" }\n }");
    fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"application/vnd.openxmlformats-officedocument.wordprocessingml.document\" }\n }");
    fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"application/vnd.openxmlformats-officedocument.wordprocessingml.document.form\" }\n }");
    if (!myWork) {
      // Images
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"image/jpeg\" }\n }");
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"image/png\" }\n }");
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"image/gif\" }\n }");
      // Videos
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"video/mpeg\" }\n }");
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"video/mp4\" }\n }");
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"video/webm\" }\n }");
      // Audio
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"audio/m4a\" }\n }");
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"audio/mpeg\" }\n }");
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"audio/mp4\" }\n }");
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"audio/mp3\" }\n }");
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"audio/webm\" }\n }");
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"audio/flac\" }\n }");
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"audio/ogg\" }\n }");
      fileTypesFilter.append(",{\n \"term\" : { \"fileType\" : \"audio/wav\" }\n }");
    }
    return new ElasticSearchFilter(ElasticSearchFilterType.FILTER_CUSTOM, "fileType", fileTypesFilter.toString());
  }

  private ElasticSearchFilter getFileTypesFilter() {
    return getFileTypesFilter(false);
  }
  
  /**
   * A non-admin searches the space drives and their own drive, plus the
   * documents of the other users' personal drives whose indexed permissions
   * (the ACL owner and every identity of the access entries) name them or one
   * of their memberships: a document shared with them, or with one of their
   * spaces, stays in its owner's drive. A document that "any" alone lets them
   * read, in another user's drive, stays out of their search, and so do the
   * documents of a group drive outside the spaces.
   */
  private ElasticSearchFilter getNonAdminScopeFilter() throws Exception {
    String drivesFilter = getPathsFilter(Arrays.asList(Utils.SPACES_NODE_PATH, getUserPrivateNode().getPath())).getValue();
    String personalDrivesPath = nodeHierarchyCreator.getJcrPath(BasePath.CMS_USERS_PATH) + "/.*";
    String sharedFromPersonalDrivesFilter = "{\n \"bool\" : { \"must\" : [\n" +
        "{\n \"regexp\" : { \"path\" : \"" + personalDrivesPath + "\" }\n },\n" +
        "{\n \"bool\" : { \"should\" : [\n" + fileSearchServiceConnector.getExplicitPermissionFilter() + "\n] }\n }\n" +
        "] }\n }";
    return new ElasticSearchFilter(ElasticSearchFilterType.FILTER_CUSTOM,
                                   "path",
                                   drivesFilter + "," + sharedFromPersonalDrivesFilter);
  }

  private ElasticSearchFilter getPathsFilter(List<String> paths) {
    StringBuilder pathsFilter = new StringBuilder();
    int count = 0;
    for (String path : paths) {
      pathsFilter.append("{\n \"regexp\" : { \"path\" : \"" + path + ".*\" }\n }");
      count ++;
      if (count < paths.size()) {
        pathsFilter.append(",");
      }
    }
    return new ElasticSearchFilter(ElasticSearchFilterType.FILTER_CUSTOM, "path", pathsFilter.toString());
  }

  private ElasticSearchFilter filterMyWorkingDocuments() {
    String userId = ConversationState.getCurrent().getIdentity().getUserId();
    StringBuilder recentFilter = new StringBuilder();
    recentFilter.append("\"should\" :[\n{\n \"term\" : { \"author\" : \"" + userId + "\" }\n },{\n \"term\" : { \"lastModifier\" : \"" + userId + "\" }\n }\n]");
    return new ElasticSearchFilter(ElasticSearchFilterType.FILTER_MY_WORK_DOCS, "", recentFilter.toString());
  }

  private Node getUserPrivateNode() throws Exception {
    String userId = ConversationState.getCurrent().getIdentity().getUserId();
    SessionProvider sessionProvider = SessionProvider.createSystemProvider();
    try {
      Node userNode = nodeHierarchyCreator.getUserNode(sessionProvider, userId);
      return (Node) userNode.getNode(Utils.PRIVATE);
    } finally {
      sessionProvider.close();
    }
  }

  private String buildFavoriteQueryStatement(List<String> values) {
    if (CollectionUtils.isEmpty(values)) {
      return "";
    }
    return new StringBuilder().append("{\"terms\":{")
            .append("\"metadatas.favorites.metadataName.keyword\": [\"")
            .append(StringUtils.join(values, "\",\""))
            .append("\"]}},")
            .toString();
  }
  private String buildTagsQueryStatement(List<String> values) {
    if (CollectionUtils.isEmpty(values)) {
      return "";
    }
    List<String> tagsQueryParts = values.stream()
            .map(value -> new StringBuilder().append("{\"term\": {\n")
                    .append("            \"metadatas.tags.metadataName.keyword\": {\n")
                    .append("              \"value\": \"")
                    .append(value)
                    .append("\",\n")
                    .append("              \"case_insensitive\":true\n")
                    .append("            }\n")
                    .append("          }}")
                    .toString())
            .collect(Collectors.toList());
    return new StringBuilder()
            .append(StringUtils.join(tagsQueryParts, ","))
            .append("  ,\n")
            .toString();
  }

}
