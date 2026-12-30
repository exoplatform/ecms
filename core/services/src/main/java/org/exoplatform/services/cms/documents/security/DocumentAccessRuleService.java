/*
 * Copyright (C) 2026 eXo Platform SAS.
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
package org.exoplatform.services.cms.documents.security;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Holds the {@link DocumentAccessRulePlugin rules} the applications add.
 */
public class DocumentAccessRuleService {

  private final List<DocumentAccessRulePlugin> plugins = new CopyOnWriteArrayList<>();

  /**
   * @param plugin the rule to add
   */
  public void addPlugin(DocumentAccessRulePlugin plugin) {
    plugins.add(plugin);
  }

  /**
   * @param workspace the document's workspace
   * @param path the document's stored path
   * @return the code of the first rule that governs the document, or null
   * @throws Exception when a rule can't be decided
   */
  public String getRefusalCode(String workspace, String path) throws Exception { // NOSONAR
    for (DocumentAccessRulePlugin plugin : plugins) {
      String refusalCode = plugin.getRefusalCode(workspace, path);
      if (refusalCode != null) {
        return refusalCode;
      }
    }
    return null;
  }

}
