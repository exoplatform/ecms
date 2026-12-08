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
package org.exoplatform.wcm.connector;

import javax.ws.rs.core.MediaType;

import org.apache.commons.lang3.StringUtils;

/**
 * Reads the content type a REST write declares. The REST engine routes a
 * request that declares no content type to a method whatever the method
 * consumes, so a write that must be sent as JSON checks the header itself.
 */
public final class RequestContentType {

  private RequestContentType() {
    // Utility class
  }

  /**
   * @param contentType the value of the <code>Content-Type</code> header, or
   *          <code>null</code> when the request declares none
   * @return <code>true</code> when the media type, parameters apart, is
   *         <code>application/json</code>; <code>false</code> for any other
   *         value, a missing or an empty one included
   */
  public static boolean isJson(String contentType) {
    return StringUtils.equalsIgnoreCase(StringUtils.trim(StringUtils.substringBefore(contentType, ";")),
                                        MediaType.APPLICATION_JSON);
  }

}
