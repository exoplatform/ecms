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

import io.meeds.social.space.security.SpaceSecurityAudit;
import io.meeds.social.space.security.exception.SpaceSecurityRefusedException;

/**
 * Refuses an operation on a document that its space's "Keep documents inside
 * the space" setting refuses. The message is the refusal's code; the entry
 * point that answers the caller logs the refusal with its own channel.
 */
public class DocumentKeptInsideRefusedException extends SpaceSecurityRefusedException {

  private static final long serialVersionUID = -2783140975526433052L;

  private final long        spaceId;

  private final String      documentId;

  private final String      action;

  /**
   * @param messageCode the code of the rule refusing the operation
   * @param spaceId the space whose setting refuses it
   * @param documentId the document it was asked on
   * @param action the operation refused
   */
  public DocumentKeptInsideRefusedException(String messageCode, long spaceId, String documentId, String action) {
    super(messageCode);
    this.spaceId = spaceId;
    this.documentId = documentId;
    this.action = action;
  }

  public long getSpaceId() {
    return spaceId;
  }

  public String getDocumentId() {
    return documentId;
  }

  public String getAction() {
    return action;
  }

  /**
   * Logs the refusal, naming the document by its identifier only
   *
   * @param actor the user refused
   * @param channel the channel the operation came through
   */
  public void audit(String actor, String channel) {
    SpaceSecurityAudit.actionRefused(spaceId, documentId, action, actor, channel);
  }

}
