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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What an arrival did: how many creator entries it removed, each committed and
 * logged, and the nodes it could not handle, each logged and recorded for the
 * retry.
 */
public class ArrivalOutcome {

  private int                removals;

  private final List<String> failedNodeIds = new ArrayList<>();

  /**
   * @return the number of nodes whose creator entry was removed
   */
  public int getRemovals() {
    return removals;
  }

  /**
   * @return the ids of the nodes the arrival could not handle
   */
  public List<String> getFailedNodeIds() {
    return Collections.unmodifiableList(failedNodeIds);
  }

  /**
   * @return true when every node was handled
   */
  public boolean isComplete() {
    return failedNodeIds.isEmpty();
  }

  void addRemoval() {
    removals++;
  }

  void addFailure(String nodeId) {
    failedNodeIds.add(nodeId);
  }

}
