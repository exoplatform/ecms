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

import org.exoplatform.container.component.BaseComponentPlugin;

/**
 * A rule of an application that alone gives access to some documents, such as
 * the files of a request: nobody, administrators included, gives access to one
 * of them another way, neither a user nor the platform on a user's behalf.
 */
public abstract class DocumentAccessRulePlugin extends BaseComponentPlugin {

  /**
   * Asked on every access decision and for every document listed: a document
   * the rule can't govern is told from its path alone.
   *
   * @param workspace the document's workspace
   * @param path the document's stored path: a shortcut's target's, the
   *          versionable node's of a version, and for a document in the trash
   *          or in quarantine, the path it was removed from
   * @return the code of the refusal, which is the key of its label, or null
   *         when the rule doesn't govern the document
   * @throws Exception when it can't be decided: the change is refused
   */
  public abstract String getRefusalCode(String workspace, String path) throws Exception; // NOSONAR

}
