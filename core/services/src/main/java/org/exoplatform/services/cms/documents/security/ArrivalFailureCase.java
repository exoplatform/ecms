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
 * What failed on a node of a space's drive, which the retry finishes
 */
public enum ArrivalFailureCase {

  /**
   * A node that arrived in a space's drive kept its creator's entry, or did not
   * take its destination folder's entries
   */
  ARRIVAL,

  /**
   * A node a restore from the trash or the quarantine brought back whose
   * handling did not finish: its creator's entry not handled, or, for a node
   * that arrives, the merge of its folder's entries not done
   */
  RESTORE,

  /**
   * A version restore did not put back the access list the document held
   * before it
   */
  VERSION_RESTORE

}
