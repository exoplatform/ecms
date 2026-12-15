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
package org.exoplatform.services.cms.documents.security;

/**
 * Where a node of the trash or the quarantine was taken from: the node
 * trashed or quarantined with it, the outermost carrying exo:restoreLocation
 * ({@link DocumentSpaceGuard#getRestoreLocation}), and the path that node is
 * restored to.
 *
 * @param itemPath the path, in the trash or the quarantine, of the node
 *          trashed or quarantined: the node itself, or the folder it was
 *          trashed or quarantined with
 * @param restorePath the path that node is restored to, null when it carries
 *          none
 */
public record RestoreLocation(String itemPath, String restorePath) {
}
