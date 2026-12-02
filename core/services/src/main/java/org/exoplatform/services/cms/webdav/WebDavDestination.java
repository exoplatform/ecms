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
package org.exoplatform.services.cms.webdav;

/**
 * Where a WebDAV COPY or MOVE adds a node, as jcr's WebDAV reads its
 * Destination and Depth headers.
 *
 * @param workspace the destination's workspace
 * @param nodePath the path of the node the command creates: the copy or the
 *          moved node, or, for a COPY of depth 0, the folder named after the
 *          source that it creates under the destination
 * @param folderPath the path of the folder the node is added to
 * @param copiesTheSubtree true when the command carries the source's nodes,
 *          their access lists included, false for a COPY of depth 0, which
 *          creates an empty folder
 */
record WebDavDestination(String workspace, String nodePath, String folderPath, boolean copiesTheSubtree) {
}
