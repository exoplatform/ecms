/*
 * Copyright (C) 2026 eXo Platform SAS.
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
package org.exoplatform.services.wcm.search.connector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;

import javax.jcr.Node;
import javax.jcr.Property;

import org.junit.Test;

/**
 * The order in which the file connector reads a file's indexed dates: the
 * dates the Documents application shows.
 */
public class FileindexingConnectorDatesTest {

  @Test
  public void testCreatedDatePrefersDateCreatedOverJcrCreated() throws Exception {
    Node node = nodeWith(List.of("exo:dateCreated", "jcr:created"));

    assertEquals(String.valueOf(millis("exo:dateCreated")),
                 FileindexingConnector.firstDate(node, FileindexingConnector.CREATED_DATE_PROPERTIES));
  }

  @Test
  public void testCreatedDateFallsBackToJcrCreated() throws Exception {
    Node node = nodeWith(List.of("jcr:created"));

    assertEquals(String.valueOf(millis("jcr:created")),
                 FileindexingConnector.firstDate(node, FileindexingConnector.CREATED_DATE_PROPERTIES));
  }

  /**
   * Each property of the list wins over every one after it: the node holds the
   * property under test and all the later ones, so a swap of two neighbours, or
   * a property dropped from the list, gives another date.
   */
  @Test
  public void testLastUpdatedDateFollowsTheDocumentsApplicationOrder() throws Exception {
    List<String> order = FileindexingConnector.LAST_UPDATED_DATE_PROPERTIES;
    assertEquals(List.of("jcr:content/jcr:lastModified",
                         "jcr:content/exo:dateModified",
                         "jcr:content/exo:lastModifiedDate",
                         "jcr:lastModified",
                         "exo:dateModified",
                         "exo:lastModifiedDate"),
                 order);
    for (int i = 0; i < order.size(); i++) {
      Node node = nodeWith(order.subList(i, order.size()));
      assertEquals(order.get(i),
                   String.valueOf(millis(order.get(i))),
                   FileindexingConnector.firstDate(node, order));
    }
  }

  @Test
  public void testNoDatePropertyGivesNull() throws Exception {
    Node node = nodeWith(List.of());

    assertNull(FileindexingConnector.firstDate(node, FileindexingConnector.LAST_UPDATED_DATE_PROPERTIES));
  }

  /**
   * @param present the property paths the node has, each with its own date
   * @return a node answering only those paths
   */
  private static Node nodeWith(List<String> present) throws Exception {
    Node node = mock(Node.class);
    when(node.hasProperty(anyString())).thenAnswer(invocation -> present.contains(invocation.getArgument(0, String.class)));
    for (String path : present) {
      Property property = mock(Property.class);
      Calendar calendar = new GregorianCalendar();
      calendar.setTimeInMillis(millis(path));
      when(property.getDate()).thenReturn(calendar);
      when(node.getProperty(path)).thenReturn(property);
    }
    return node;
  }

  /**
   * @param path a property path
   * @return a date distinct for each path
   */
  private static long millis(String path) {
    return 1_000_000_000_000L + Math.abs(path.hashCode());
  }
}
