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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RequestContentTypeTest {

  @Test
  public void jsonIsAcceptedWhateverItsCaseAndParameters() {
    assertTrue(RequestContentType.isJson("application/json"));
    assertTrue(RequestContentType.isJson("Application/JSON"));
    assertTrue(RequestContentType.isJson("application/json; charset=UTF-8"));
    assertTrue(RequestContentType.isJson(" application/json ;charset=utf-8"));
  }

  @Test
  public void anythingElseIsRefused() {
    assertFalse(RequestContentType.isJson(null));
    assertFalse(RequestContentType.isJson(""));
    assertFalse(RequestContentType.isJson("text/plain"));
    assertFalse(RequestContentType.isJson("application/x-www-form-urlencoded"));
    assertFalse(RequestContentType.isJson("multipart/form-data; boundary=application/json"));
    assertFalse(RequestContentType.isJson("text/plain; x=application/json"));
    assertFalse(RequestContentType.isJson("application/jsonp"));
    assertFalse(RequestContentType.isJson("application/json-seq"));
    assertFalse(RequestContentType.isJson("application/*"));
    assertFalse(RequestContentType.isJson("*/*"));
  }

}
