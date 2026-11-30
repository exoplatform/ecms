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
package org.exoplatform.services.cms.documents.listener;

import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.listener.Event;
import org.exoplatform.services.listener.Listener;

/**
 * Gives a document restored from a Recycle Bin the access kept for it while it
 * was there. The event's source is the workspace the document is restored to,
 * its data the document's id.
 */
public class RestoredDocumentAccessListener extends Listener<String, String> {

  private final TrashService trashService;

  public RestoredDocumentAccessListener(TrashService trashService) {
    this.trashService = trashService;
  }

  @Override
  public void onEvent(Event<String, String> event) {
    trashService.giveKeptAccess(event.getSource(), event.getData());
  }
}
