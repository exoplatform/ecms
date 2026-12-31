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
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.exoplatform.services.cms.documents.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class DocumentAccessRuleServiceTest {

  private final DocumentAccessRuleService service = new DocumentAccessRuleService();

  /**
   * Each application's rule is asked until one governs the document. Mutation:
   * answer with the first rule's and this test fails.
   */
  @Test
  public void eachRuleIsAsked() throws Exception {
    assertNull(service.getRefusalCode("collaboration", "/a/file"));

    service.addPlugin(rule("/a/", "a.code"));
    service.addPlugin(rule("/b/", "b.code"));

    assertEquals("a.code", service.getRefusalCode("collaboration", "/a/file"));
    assertEquals("b.code", service.getRefusalCode("collaboration", "/b/file"));
    assertNull(service.getRefusalCode("collaboration", "/c/file"));
  }

  /** Mutation: skip a rule that fails and this test fails. */
  @Test
  public void aRuleThatFailsIsNotSkipped() {
    service.addPlugin(new DocumentAccessRulePlugin() {
      @Override
      public String getRefusalCode(String workspace, String path) {
        throw new IllegalStateException("unreadable");
      }
    });
    service.addPlugin(rule("/a/", "a.code"));

    assertThrows(IllegalStateException.class, () -> service.getRefusalCode("collaboration", "/a/file"));
  }

  private static DocumentAccessRulePlugin rule(String root, String code) {
    return new DocumentAccessRulePlugin() {
      @Override
      public String getRefusalCode(String workspace, String path) {
        return path.startsWith(root) ? code : null;
      }
    };
  }

}
