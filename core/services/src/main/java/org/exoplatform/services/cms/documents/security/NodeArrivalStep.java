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
 *
*/
package org.exoplatform.services.cms.documents.security;

/**
 * One rule applied to a node's access list.
 *
 * @param rule the rule
 * @param folderId for {@link NodeArrivalRule#ARRIVAL}, the folder whose
 *          entries are merged, its own or, for a folder with none, its
 *          nearest ancestor's, while it lies in the space's drive by its own
 *          path; null for the folder the node is stored in
 *          ({@link DocumentSpaceGuard#getStoredParentPath})
 */
public record NodeArrivalStep(NodeArrivalRule rule, String folderId) {

  /**
   * @param folderId the folder whose entries are merged, null for the folder
   *          the node is stored in
   * @return an arrival step
   */
  public static NodeArrivalStep arrival(String folderId) {
    return new NodeArrivalStep(NodeArrivalRule.ARRIVAL, folderId);
  }

  /**
   * @return a step removing the owner's entry, merging nothing
   */
  public static NodeArrivalStep removal() {
    return new NodeArrivalStep(NodeArrivalRule.REMOVAL, null);
  }

  /**
   * @return a step keeping the entry of an owner still a member whom the rest
   *         of the list leaves no access, removing it otherwise
   */
  public static NodeArrivalStep memberKeep() {
    return new NodeArrivalStep(NodeArrivalRule.MEMBER_KEEP, null);
  }

}
