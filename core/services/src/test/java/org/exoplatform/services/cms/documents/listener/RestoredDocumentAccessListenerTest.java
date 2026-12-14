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

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.Test;

import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.listener.Event;

public class RestoredDocumentAccessListenerTest {

  @Test
  public void testARestoredDocumentIsGivenTheAccessItKept() {
    TrashService trashService = mock(TrashService.class);

    new RestoredDocumentAccessListener(trashService).onEvent(new Event<>("documents.recycleBin.restored",
                                                                         "collaboration",
                                                                         "document-id"));

    verify(trashService).giveKeptAccess("collaboration", "document-id");
  }
}
