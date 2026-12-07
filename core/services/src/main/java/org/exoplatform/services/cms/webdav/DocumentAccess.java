/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <gnu.org/licenses>.
 */
package org.exoplatform.services.cms.webdav;

import java.util.Map;

/**
 * The access list of a document: its own permissions by identity, or null
 * when it reads its folder's list, and the own lists of the nodes below it
 * by node id; with the space drive it lies in, which a put-back failure
 * names.
 *
 * @param drive the path of the space drive the document lies in by its stored
 *          path, read before the cancel; null outside every space drive, or
 *          when it cannot be read
 * @param recordsFailure true when a failed put-back is recorded for the
 *          retry: the document lies in a space drive, or its drive cannot be
 *          read
 */
record DocumentAccess(String workspace,
                      String uuid,
                      Map<String, String[]> ownPermissions,
                      Map<String, Map<String, String[]>> descendantsPermissions,
                      String drive,
                      boolean recordsFailure) {
}
