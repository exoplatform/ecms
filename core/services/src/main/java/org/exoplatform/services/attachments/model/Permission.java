/*
 * Copyright (C) 2021 eXo Platform SAS.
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
package org.exoplatform.services.attachments.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class Permission implements Cloneable, Serializable {

  private static final long serialVersionUID = 3495355054244658657L;

  private boolean           canAccess;

  private boolean           canView;

  private boolean           canDetach;

  private boolean           canEdit;

  /**
   * Whether the space of the attachment's document keeps its documents inside:
   * its download controls are then shown disabled (US6). Never set on the
   * stub answered for a document the user cannot read.
   */
  private boolean           keptInsideSpace;

  public Permission(boolean canAccess, boolean canView, boolean canDetach, boolean canEdit) {
    this(canAccess, canView, canDetach, canEdit, false);
  }

  @Override
  public Permission clone() { // NOSONAR
    return new Permission(canAccess, canView, canDetach, canEdit, keptInsideSpace);
  }
}
