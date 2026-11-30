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
package org.exoplatform.services.wcm.search.connector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.wcm.search.model.FileSearchMatchRequest;
import org.exoplatform.services.wcm.search.model.FileSearchMatches;

import io.meeds.social.search.model.SearchFieldMatch;
import io.meeds.social.search.model.SearchFieldMatches;
import io.meeds.social.search.model.SearchMatchRequest;
import io.meeds.social.search.model.SearchMatches;
import io.meeds.social.search.plugin.SearchMatchPlugin;

/**
 * A deprecated file search contributor seen as a social
 * {@link SearchMatchPlugin} of the {@value #DOCUMENT_CONTENT_TYPE} content
 * type, so that social's search-match service merges it after the new
 * contributors while the deprecation window lasts. It is never registered in a
 * container: the file search connector builds one per deprecated contributor
 * at each search.
 */
@SuppressWarnings({ "deprecation", "removal" })
class FileSearchMatchPluginAdapter implements SearchMatchPlugin {

  /** The search-match content type of files. */
  static final String                 DOCUMENT_CONTENT_TYPE = "document";

  private static final Log            LOG                   = ExoLogger.getLogger(FileSearchMatchPluginAdapter.class.getName());

  private final FileSearchMatchPlugin plugin;

  /**
   * Wraps a deprecated contributor.
   *
   * @param plugin the deprecated contributor
   */
  FileSearchMatchPluginAdapter(FileSearchMatchPlugin plugin) {
    this.plugin = Objects.requireNonNull(plugin);
  }

  /**
   * The wrapped contributor.
   *
   * @return the deprecated contributor
   */
  FileSearchMatchPlugin getPlugin() {
    return plugin;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public String getContentType() {
    return DOCUMENT_CONTENT_TYPE;
  }

  /**
   * Asks the deprecated contributor with the same request, and converts its
   * match lines to the social shape; a null answer is empty. The ids pass
   * unchanged: social's search-match service applies the id grammar. A
   * contributor that fails is logged under its own class name, which the
   * search-match service cannot see behind this adapter, and answers empty.
   *
   * @param request the viewer, the keyword, the spaces, the limit and the locale
   * @return the answer, never null
   */
  @Override
  public SearchMatches search(SearchMatchRequest request) {
    FileSearchMatches answer;
    try {
      answer = plugin.search(new FileSearchMatchRequest(request.viewer(),
                                                        request.term(),
                                                        request.spaceIds(),
                                                        request.limit(),
                                                        request.locale()));
    } catch (RuntimeException e) {
      LOG.warn("File search contributor {} failed, skipped: {}", plugin.getClass().getName(), e.getMessage());
      return SearchMatches.EMPTY;
    }
    if (answer == null || answer.fileIds() == null) {
      return SearchMatches.EMPTY;
    }
    Map<String, SearchFieldMatches> matches = new HashMap<>();
    if (answer.matches() != null) {
      answer.matches().forEach((fileId, line) -> {
        if (fileId != null && line != null) {
          matches.put(fileId, toSocial(line));
        }
      });
    }
    return new SearchMatches(answer.fileIds().stream().filter(Objects::nonNull).toList(), matches);
  }

  /**
   * A deprecated match line in the social shape, item by item.
   *
   * @param line the deprecated line
   * @return the social line
   */
  static SearchFieldMatches toSocial(org.exoplatform.services.wcm.search.model.SearchFieldMatches line) {
    List<SearchFieldMatch> items = line.getItems() == null ? List.of()
                                                           : line.getItems()
                                                                 .stream()
                                                                 .filter(Objects::nonNull)
                                                                 .map(item -> new SearchFieldMatch(item.getLabel(),
                                                                                                   item.getValueHtml()))
                                                                 .toList();
    return new SearchFieldMatches(line.getIcon(), line.getTooltip(), items, line.getMore(), line.getMoreLabel());
  }

}
