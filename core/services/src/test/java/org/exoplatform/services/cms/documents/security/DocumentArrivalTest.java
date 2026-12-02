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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.jcr.Node;

import org.junit.Before;
import org.junit.Test;

import org.exoplatform.social.core.space.model.Space;

/**
 * Pins when a node arrives in a space's drive, and the list an arriving node
 * keeps: its owner's entries go but for what its parent's own list grants
 * them, the parent being someone else's, and the destination folder's entries
 * are merged identity by identity. The list depends only on the node's own
 * list and its parent's, so the order in which an arrival reaches a folder and
 * the nodes below it does not change it.
 */
public class DocumentArrivalTest {

  private static final List<String> ALL    = List.of("read", "add_node", "set_property", "remove");

  private static final String       SALES  = "/Groups/spaces/sales";

  private DocumentSpaceGuard        guard;

  private Space                     space;

  private Node                      destination;

  private DocumentArrival           arrival;

  @Before
  public void setUp() throws Exception {
    guard = mock(DocumentSpaceGuard.class);
    space = mock(Space.class);
    destination = mock(Node.class);
    when(guard.getDocumentSpace(destination)).thenReturn(space);
    when(guard.getDriveRoot(space)).thenReturn(SALES);
    arrival = new DocumentArrival(guard, mock(ArrivalFailureRecorder.class), null);
  }

  @Test
  public void testANodeFromOutsideTheDestinationDriveArrives() throws Exception {
    assertSame(space, arrival.getArrivalSpace("/Users/j___/jo___/joh___/john/Private/a.docx", destination));
    assertSame(space, arrival.getArrivalSpace("/Groups/spaces/marketing/Documents/a.docx", destination));
    assertSame(space, arrival.getArrivalSpace("/Groups/spaces/sales2/Documents/a.docx", destination));
    assertSame(space, arrival.getArrivalSpace("/Trash/a.docx", destination));
    assertSame(space, arrival.getArrivalSpace("/Quarantine/a.docx", destination));
  }

  @Test
  public void testANodeMovedOrRenamedInsideItsDriveDoesNotArrive() throws Exception {
    assertNull(arrival.getArrivalSpace("/Groups/spaces/sales/Documents/folder/a.docx", destination));
    assertNull(arrival.getArrivalSpace(SALES, destination));
  }

  @Test
  public void testANodeLandingOutsideASpaceDoesNotArrive() throws Exception {
    Node personalFolder = mock(Node.class);

    assertNull(arrival.getArrivalSpace("/Groups/spaces/sales/Documents/a.docx", personalFolder));
  }

  @Test
  public void testTheOwnerLosesEveryEntryAndTheFolderEntriesAreMerged() {
    Map<String, List<String>> node = list("john", ALL, "james", List.of("read"));
    Map<String, List<String>> folder = list("manager:/spaces/sales", ALL, "*:/spaces/sales", List.of("read"), "james", ALL);

    Map<String, List<String>> kept = DocumentArrival.arrivingList(node, "john", null, "__system", folder);

    assertEquals(list("james", ALL, "manager:/spaces/sales", ALL, "*:/spaces/sales", List.of("read")), kept);
  }

  @Test
  public void testAnOwnerWhoIsTheOnlyIdentityLeavesTheFolderEntries() {
    Map<String, List<String>> folder = list("*:/spaces/sales", List.of("read"));

    assertEquals(folder, DocumentArrival.arrivingList(list("john", ALL), "john", null, "__system", folder));
  }

  @Test
  public void testTheFolderGivesBackWhatItGrantsTheOwnerByName() {
    Map<String, List<String>> folder = list("john", List.of("read"), "*:/spaces/sales", List.of("read"));

    assertEquals(folder, DocumentArrival.arrivingList(list("john", ALL), "john", null, "__system", folder));
  }

  @Test
  public void testTheParentsOwnEntryForTheOwnerIsKeptWhenTheParentIsSomeoneElses() {
    Map<String, List<String>> parent = list("marry", ALL, "john", List.of("read", "add_node"));

    Map<String, List<String>> kept = DocumentArrival.arrivingList(list("john", ALL),
                                                                  "john",
                                                                  parent,
                                                                  "marry",
                                                                  list("*:/spaces/sales", List.of("read")));

    assertEquals(list("john", List.of("read", "add_node"), "*:/spaces/sales", List.of("read")), kept);
  }

  /**
   * A folder and its file both naming their creator: whether the folder was
   * already handled or not when the file's turn comes, the file loses the
   * creator's entry, the folder being the creator's own.
   */
  @Test
  public void testAFolderOfTheSameOwnerGivesNothingBackWhateverTheOrder() {
    Map<String, List<String>> folder = list("*:/spaces/sales", List.of("read"));
    Map<String, List<String>> parentNotHandled = list("john", ALL, "james", List.of("read"));
    Map<String, List<String>> parentHandled = list("james", List.of("read"), "*:/spaces/sales", List.of("read"));

    Map<String, List<String>> fileFirst = DocumentArrival.arrivingList(list("john", ALL), "john", parentNotHandled, "john", folder);
    Map<String, List<String>> folderFirst = DocumentArrival.arrivingList(list("john", ALL), "john", parentHandled, "john", folder);

    assertEquals(folder, fileFirst);
    assertEquals(folder, folderFirst);
  }

  @Test
  public void testAListThatNoLongerNamesItsOwnerOnlyTakesTheFolderEntries() {
    Map<String, List<String>> kept = DocumentArrival.arrivingList(list("james", List.of("read")),
                                                                  "john",
                                                                  null,
                                                                  "__system",
                                                                  list("james", List.of("add_node"),
                                                                       "*:/spaces/sales",
                                                                       List.of("read")));

    assertEquals(list("james", List.of("read", "add_node"), "*:/spaces/sales", List.of("read")), kept);
  }

  private static Map<String, List<String>> list(Object... identitiesAndPermissions) {
    Map<String, List<String>> list = new LinkedHashMap<>();
    for (int i = 0; i < identitiesAndPermissions.length; i += 2) {
      @SuppressWarnings("unchecked")
      List<String> permissions = (List<String>) identitiesAndPermissions[i + 1];
      list.put((String) identitiesAndPermissions[i], permissions);
    }
    return list;
  }

}
