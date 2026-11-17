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
package org.exoplatform.services.attachments.listener;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.jcr.Node;

import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.storage.AttachmentStorage;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentGrantOperation;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.listener.Event;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityRegistry;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.BaseWCMTestCase;
import org.exoplatform.social.core.space.model.Space;

/**
 * A change of an article's permissions gives its attachments the read right of
 * its spaces and of all users without taking away any other right those
 * identities hold on them. The space's right is given on the nodes the user who
 * changes the permissions can read, and the right of all users is given or
 * taken away only on the nodes whose permissions that user can change, on real
 * JCR nodes.
 */
public class TestUpdateContentPermissionsListenerAccessList extends BaseWCMTestCase {

  private static final String   SPACE_GROUP = "/spaces/test";

  private static final String   SPACE_ENTRY = "*:" + SPACE_GROUP;

  private static final String   ENTITY_TYPE = "WIKI_DRAFT_PAGES";

  /** The user who changes the permissions: a plain member of the platform, who reads and edits the fixture's files */
  private static final String   USER        = "articlePublisher";

  private static final String[] READ_ONLY   = { PermissionType.READ };

  private static final String[] EDIT        = { PermissionType.READ, PermissionType.ADD_NODE,
      PermissionType.SET_PROPERTY, PermissionType.REMOVE };

  private static final Set<String> EDIT_SET = Set.of(EDIT);

  private Node                  folder;

  private Node                  inherited;

  private Node                  own;

  private Node                  partial;

  private Node                  restricted;

  private AttachmentStorage     attachmentStorage;

  private UpdateContentPermissionsListener listener;

  @Override
  public void setUp() throws Exception {
    super.setUp();
    applySystemSession();
    folder = session.getRootNode().addNode("permissionsListenerFolder", "nt:unstructured");
    folder.addMixin("exo:privilegeable");
    container.getComponentInstanceOfType(IdentityRegistry.class)
             .register(new Identity(USER, Set.of(new MembershipEntry("/platform/users", "member"))));
    ((ExtendedNode) folder).setPermissions(Map.of(SPACE_ENTRY, EDIT, USER, EDIT));
    // a file that reads its folder's access list, and one that holds its own
    inherited = addFile(folder, "inherited.txt");
    own = addFile(folder, "own.txt");
    own.addMixin("exo:privilegeable");
    ((ExtendedNode) own).setPermissions(Map.of(SPACE_ENTRY, EDIT, USER, EDIT));
    // a file whose own list gives the space every right but the read one
    partial = addFile(folder, "partial.txt");
    partial.addMixin("exo:privilegeable");
    ((ExtendedNode) partial).setPermissions(Map.of(SPACE_ENTRY,
                                                   new String[] { PermissionType.ADD_NODE, PermissionType.SET_PROPERTY,
                                                       PermissionType.REMOVE },
                                                   USER,
                                                   EDIT));
    // a file the user has no right on
    restricted = addFile(folder, "restricted.txt");
    restricted.addMixin("exo:privilegeable");
    ((ExtendedNode) restricted).setPermissions(Map.of(SPACE_ENTRY, EDIT));
    session.save();
    attachmentStorage = mock(AttachmentStorage.class);
    when(attachmentStorage.getAttachmentsByEntity(1L, ENTITY_TYPE)).thenReturn(List.of(attachment(inherited.getPath()),
                                                                                       attachment(own.getPath()),
                                                                                       attachment(partial.getPath())));
    // The space decisions are UpdateContentPermissionsListenerGrantTest's: here
    // every grant is allowed
    DocumentGrantOperation grantOperation = mock(DocumentGrantOperation.class);
    when(grantOperation.canGrant(any(), anyString())).thenReturn(true);
    DocumentSpaceGuard documentSpaceGuard = mock(DocumentSpaceGuard.class);
    when(documentSpaceGuard.newGrantOperation(any(), anyString())).thenReturn(grantOperation);
    listener = new UpdateContentPermissionsListener(repositoryService, attachmentStorage, getService(TrashService.class)) {
      @Override
      protected DocumentSpaceGuard getDocumentSpaceGuard() {
        return documentSpaceGuard;
      }
    };
  }

  @Override
  public void tearDown() throws Exception {
    session.refresh(false);
    session.getRootNode().getNode("permissionsListenerFolder").remove();
    session.save();
    container.getComponentInstanceOfType(IdentityRegistry.class).unregister(USER);
    super.tearDown();
  }

  public void testAnEventWithoutAudienceKeepsTheSpaceMembersEditRight() throws Exception {
    listener.onEvent(event(null));

    session.refresh(false);
    Node inheritedNode = session.getRootNode().getNode("permissionsListenerFolder/inherited.txt");
    Node ownNode = session.getRootNode().getNode("permissionsListenerFolder/own.txt");
    // the space already reads both files: nothing is written, and the first one keeps reading its folder's list
    assertFalse(inheritedNode.isNodeType("exo:privilegeable"));
    assertEquals(EDIT_SET, permissionsOf(inheritedNode, SPACE_ENTRY));
    assertEquals(EDIT_SET, permissionsOf(ownNode, SPACE_ENTRY));
    assertTrue(permissionsOf(ownNode, "any").isEmpty());
    // the read right is added to the rights the space holds, not put in their place
    Node partialNode = session.getRootNode().getNode("permissionsListenerFolder/partial.txt");
    assertEquals(EDIT_SET, permissionsOf(partialNode, SPACE_ENTRY));
  }

  public void testAnAllUsersAudienceAddsTheirReadRightAndKeepsTheSpaceMembersEditRight() throws Exception {
    listener.onEvent(event("all"));

    session.refresh(false);
    for (String name : List.of("inherited.txt", "own.txt", "partial.txt")) {
      Node node = session.getRootNode().getNode("permissionsListenerFolder/" + name);
      assertEquals(name, EDIT_SET, permissionsOf(node, SPACE_ENTRY));
      assertEquals(name, Set.of(PermissionType.READ), permissionsOf(node, "any"));
    }
  }

  public void testASpaceAudienceTakesAwayTheAllUsersReadRightAndKeepsTheSpaceMembersEditRight() throws Exception {
    // a file that reads its folder's list, which gives all users the read right and the user the right to change it
    Node publicFolder = folder.addNode("public", "nt:unstructured");
    publicFolder.addMixin("exo:privilegeable");
    ((ExtendedNode) publicFolder).setPermissions(Map.of(SPACE_ENTRY, EDIT, USER, EDIT, "any", new String[] { PermissionType.READ }));
    Node publicFile = addFile(publicFolder, "public.txt");
    session.save();
    when(attachmentStorage.getAttachmentsByEntity(1L, ENTITY_TYPE)).thenReturn(List.of(attachment(publicFile.getPath()),
                                                                                       attachment(inherited.getPath())));

    listener.onEvent(event("space"));

    session.refresh(false);
    Node publicNode = session.getRootNode().getNode("permissionsListenerFolder/public/public.txt");
    assertTrue(publicNode.isNodeType("exo:privilegeable"));
    assertTrue(permissionsOf(publicNode, "any").isEmpty());
    assertEquals(EDIT_SET, permissionsOf(publicNode, SPACE_ENTRY));
    // a file that gives all users nothing is left reading its folder's list
    Node inheritedNode = session.getRootNode().getNode("permissionsListenerFolder/inherited.txt");
    assertFalse(inheritedNode.isNodeType("exo:privilegeable"));
    assertEquals(EDIT_SET, permissionsOf(inheritedNode, SPACE_ENTRY));
  }

  public void testANodeTheUserCannotReadIsLeftAsItIsWhateverTheAudience() throws Exception {
    // a file that reads the list of a folder the user has no right on
    Node restrictedFolder = folder.addNode("restrictedFolder", "nt:unstructured");
    restrictedFolder.addMixin("exo:privilegeable");
    ((ExtendedNode) restrictedFolder).setPermissions(Map.of(SPACE_ENTRY, EDIT));
    Node inheritedRestricted = addFile(restrictedFolder, "inheritedRestricted.txt");
    session.save();
    when(attachmentStorage.getAttachmentsByEntity(1L, ENTITY_TYPE)).thenReturn(List.of(attachment(restricted.getPath()),
                                                                                       attachment(inheritedRestricted.getPath()),
                                                                                       attachment(inherited.getPath())));
    String restrictedBefore = accessListOf(restricted);
    String inheritedRestrictedBefore = accessListOf(inheritedRestricted);

    for (String audience : new String[] { "all", "space" }) {
      listener.onEvent(event(audience));

      session.refresh(false);
      assertEquals(audience, restrictedBefore, accessListOf(nodeAt("restricted.txt")));
      assertEquals(audience, inheritedRestrictedBefore, accessListOf(nodeAt("restrictedFolder/inheritedRestricted.txt")));
      // the user reads the file and can change its permissions: it follows the audience
      assertEquals(audience, "all".equals(audience) ? Set.of(PermissionType.READ) : Set.of(), permissionsOf(nodeAt("inherited.txt"), "any"));
    }
  }

  public void testAUserWhoOnlyReadsAFileLeavesItsAllUsersReadRightInPlace() throws Exception {
    Node publicFolder = folder.addNode("public", "nt:unstructured");
    publicFolder.addMixin("exo:privilegeable");
    ((ExtendedNode) publicFolder).setPermissions(Map.of(SPACE_ENTRY, EDIT, "any", READ_ONLY));
    // a file that reads that list, and one that holds its own, both read by all users
    Node publicInherited = addFile(publicFolder, "publicInherited.txt");
    Node publicOwn = addFile(publicFolder, "publicOwn.txt");
    publicOwn.addMixin("exo:privilegeable");
    ((ExtendedNode) publicOwn).setPermissions(Map.of(SPACE_ENTRY, EDIT, "any", READ_ONLY));
    session.save();
    when(attachmentStorage.getAttachmentsByEntity(1L, ENTITY_TYPE)).thenReturn(List.of(attachment(publicInherited.getPath()),
                                                                                       attachment(publicOwn.getPath())));
    String inheritedBefore = accessListOf(publicInherited);
    String ownBefore = accessListOf(publicOwn);

    listener.onEvent(event("space"));

    session.refresh(false);
    assertEquals(inheritedBefore, accessListOf(nodeAt("public/publicInherited.txt")));
    assertEquals(ownBefore, accessListOf(nodeAt("public/publicOwn.txt")));
    assertEquals(Set.of(PermissionType.READ), permissionsOf(nodeAt("public/publicInherited.txt"), "any"));
    assertEquals(Set.of(PermissionType.READ), permissionsOf(nodeAt("public/publicOwn.txt"), "any"));
  }

  public void testASpaceAudienceTakesAwayTheAllUsersReadRightOnlyWhereTheUserCanChangeThePermissions() throws Exception {
    Node publicFolder = folder.addNode("public", "nt:unstructured");
    publicFolder.addMixin("exo:privilegeable");
    ((ExtendedNode) publicFolder).setPermissions(Map.of(SPACE_ENTRY, EDIT, "any", READ_ONLY));
    Node readOnly = addFile(publicFolder, "readOnly.txt");
    Node changeable = addFile(publicFolder, "changeable.txt");
    changeable.addMixin("exo:privilegeable");
    ((ExtendedNode) changeable).setPermissions(Map.of(SPACE_ENTRY, EDIT, USER, EDIT, "any", READ_ONLY));
    session.save();
    when(attachmentStorage.getAttachmentsByEntity(1L, ENTITY_TYPE)).thenReturn(List.of(attachment(restricted.getPath()),
                                                                                       attachment(readOnly.getPath()),
                                                                                       attachment(changeable.getPath())));
    String restrictedBefore = accessListOf(restricted);
    String readOnlyBefore = accessListOf(readOnly);

    listener.onEvent(event("space"));

    session.refresh(false);
    assertEquals(restrictedBefore, accessListOf(nodeAt("restricted.txt")));
    assertEquals(readOnlyBefore, accessListOf(nodeAt("public/readOnly.txt")));
    assertTrue(permissionsOf(nodeAt("public/changeable.txt"), "any").isEmpty());
    assertEquals(EDIT_SET, permissionsOf(nodeAt("public/changeable.txt"), SPACE_ENTRY));
  }

  public void testAnAllUsersAudienceGivesNoReadRightToAFileTheUserCannotChangeThePermissionsOf() throws Exception {
    // files the user reads, through their folder's list or their own, without the right to change either
    Node readOnlyFolder = folder.addNode("readOnlyFolder", "nt:unstructured");
    readOnlyFolder.addMixin("exo:privilegeable");
    ((ExtendedNode) readOnlyFolder).setPermissions(Map.of(SPACE_ENTRY, EDIT, USER, READ_ONLY));
    Node readOnlyInherited = addFile(readOnlyFolder, "readOnlyInherited.txt");
    Node readOnlyOwn = addFile(readOnlyFolder, "readOnlyOwn.txt");
    readOnlyOwn.addMixin("exo:privilegeable");
    ((ExtendedNode) readOnlyOwn).setPermissions(Map.of(SPACE_ENTRY, EDIT, USER, READ_ONLY));
    session.save();
    // the file the user can change the permissions of comes after them, in the same event
    when(attachmentStorage.getAttachmentsByEntity(1L, ENTITY_TYPE)).thenReturn(List.of(attachment(readOnlyInherited.getPath()),
                                                                                       attachment(readOnlyOwn.getPath()),
                                                                                       attachment(own.getPath())));
    String inheritedBefore = accessListOf(readOnlyInherited);
    String ownBefore = accessListOf(readOnlyOwn);

    listener.onEvent(event("all"));

    session.refresh(false);
    assertEquals(inheritedBefore, accessListOf(nodeAt("readOnlyFolder/readOnlyInherited.txt")));
    assertEquals(ownBefore, accessListOf(nodeAt("readOnlyFolder/readOnlyOwn.txt")));
    assertTrue(permissionsOf(nodeAt("readOnlyFolder/readOnlyInherited.txt"), "any").isEmpty());
    assertTrue(permissionsOf(nodeAt("readOnlyFolder/readOnlyOwn.txt"), "any").isEmpty());
    assertEquals(Set.of(PermissionType.READ), permissionsOf(nodeAt("own.txt"), "any"));
  }

  /**
   * The file gives the event's space no read right, and the user none: the
   * space is not given one, whatever the audience and whichever space the
   * event carries.
   */
  public void testANodeTheUserCannotReadIsNotGivenToTheEventsSpace() throws Exception {
    Node elsewhere = addFile(folder, "elsewhere.txt");
    elsewhere.addMixin("exo:privilegeable");
    ((ExtendedNode) elsewhere).setPermissions(Map.of("*:/spaces/elsewhere", EDIT));
    session.save();
    when(attachmentStorage.getAttachmentsByEntity(1L, ENTITY_TYPE)).thenReturn(List.of(attachment(elsewhere.getPath())));
    String elsewhereBefore = accessListOf(elsewhere);

    for (String spaceGroup : new String[] { SPACE_GROUP, "/spaces/third" }) {
      for (String audience : new String[] { null, "space", "all" }) {
        listener.onEvent(event(audience, USER, null, spaceGroup));

        session.refresh(false);
        assertEquals(spaceGroup + " " + audience, elsewhereBefore, accessListOf(nodeAt("elsewhere.txt")));
      }
    }
  }

  /**
   * The user who changes the permissions is the one of the request: the thread
   * already holds their state, which the helper keeps for their session.
   */
  public void testTheUserOfTheRequestReadsThroughTheirOwnState() throws Exception {
    ConversationState initialState = ConversationState.getCurrent();
    Identity identity = container.getComponentInstanceOfType(IdentityRegistry.class).getIdentity(USER);
    ConversationState.setCurrent(new ConversationState(identity));
    try {
      when(attachmentStorage.getAttachmentsByEntity(1L, ENTITY_TYPE)).thenReturn(List.of(attachment(restricted.getPath()),
                                                                                         attachment(own.getPath())));
      String restrictedBefore = accessListOf(restricted);

      listener.onEvent(event("all"));

      session.refresh(false);
      assertEquals(restrictedBefore, accessListOf(nodeAt("restricted.txt")));
      assertEquals(Set.of(PermissionType.READ), permissionsOf(nodeAt("own.txt"), "any"));
    } finally {
      ConversationState.setCurrent(initialState);
    }
  }

  public void testAnEventWithoutUserChangesNothing() throws Exception {
    Map<String, String> before = accessListsOfTheFiles();

    for (String user : new String[] { null, "", "  " }) {
      for (String audience : new String[] { null, "all", "space" }) {
        listener.onEvent(event(audience, user));
      }
    }

    session.refresh(false);
    assertEquals(before, accessListsOfTheFiles());
  }

  public void testAUserWhoIsNotConnectedIsKnownByTheAuthenticator() throws Exception {
    container.getComponentInstanceOfType(IdentityRegistry.class).unregister(USER);
    // the organization holds the user root, with no identity registered for it here
    ((ExtendedNode) own).setPermissions(Map.of(SPACE_ENTRY, EDIT, "root", EDIT));
    session.save();
    when(attachmentStorage.getAttachmentsByEntity(1L, ENTITY_TYPE)).thenReturn(List.of(attachment(own.getPath()),
                                                                                       attachment(restricted.getPath())));
    String restrictedBefore = accessListOf(restricted);

    listener.onEvent(event("all", "root"));

    session.refresh(false);
    assertEquals(Set.of(PermissionType.READ), permissionsOf(nodeAt("own.txt"), "any"));
    assertEquals(restrictedBefore, accessListOf(nodeAt("restricted.txt")));
  }

  public void testAnImageThatCannotBeResolvedDoesNotStopTheImagesAfterIt() throws Exception {
    String missingId = UUID.randomUUID().toString();
    ExtendedNode shortcut = shortcutTo(inherited, "shortcut");
    ExtendedNode image = addReferenceableFile(folder, "image.txt");
    session.save();
    when(attachmentStorage.getAttachmentsByEntity(1L, ENTITY_TYPE)).thenReturn(List.of());

    listener.onEvent(event("all", USER, imagesOf(missingId, shortcut.getIdentifier(), "not-an-identifier", image.getIdentifier())));

    session.refresh(false);
    assertEquals(Set.of(PermissionType.READ), permissionsOf(nodeAt("image.txt"), "any"));
    assertTrue(permissionsOf(nodeAt("inherited.txt"), "any").isEmpty());
  }

  public void testAnUnreadableImageDoesNotStopTheImagesAfterIt() throws Exception {
    ExtendedNode hidden = addReferenceableFile(folder, "hidden.txt");
    hidden.addMixin("exo:privilegeable");
    ((ExtendedNode) hidden).setPermissions(Map.of(SPACE_ENTRY, EDIT));
    ExtendedNode image = addReferenceableFile(folder, "image.txt");
    session.save();
    when(attachmentStorage.getAttachmentsByEntity(1L, ENTITY_TYPE)).thenReturn(List.of());
    String hiddenBefore = accessListOf(hidden);

    listener.onEvent(event("all", USER, imagesOf(hidden.getIdentifier(), image.getIdentifier())));

    session.refresh(false);
    assertEquals(hiddenBefore, accessListOf(nodeAt("hidden.txt")));
    assertEquals(Set.of(PermissionType.READ), permissionsOf(nodeAt("image.txt"), "any"));
  }

  public void testAnAttachmentThatCannotBeResolvedDoesNotStopTheAttachmentsAfterIt() throws Exception {
    ExtendedNode shortcut = shortcutTo(inherited, "shortcut");
    session.save();
    when(attachmentStorage.getAttachmentsByEntity(1L, ENTITY_TYPE)).thenReturn(List.of(attachment(shortcut.getIdentifier()),
                                                                                       attachment(UUID.randomUUID().toString()),
                                                                                       attachment(folder.getPath() + "/%zz/malformed"),
                                                                                       attachment(restricted.getPath()),
                                                                                       attachment(own.getPath())));
    String restrictedBefore = accessListOf(restricted);

    listener.onEvent(event("all"));

    session.refresh(false);
    assertEquals(Set.of(PermissionType.READ), permissionsOf(nodeAt("own.txt"), "any"));
    assertEquals(restrictedBefore, accessListOf(nodeAt("restricted.txt")));
    assertTrue(permissionsOf(nodeAt("inherited.txt"), "any").isEmpty());
  }

  private Event<Object, Map<String, Object>> event(String audience) {
    return event(audience, USER);
  }

  private Event<Object, Map<String, Object>> event(String audience, String user) {
    return event(audience, user, null);
  }

  private Event<Object, Map<String, Object>> event(String audience, String user, String content) {
    return event(audience, user, content, SPACE_GROUP);
  }

  private Event<Object, Map<String, Object>> event(String audience, String user, String content, String spaceGroup) {
    Space space = new Space();
    space.setGroupId(spaceGroup);
    Map<String, Object> data = new HashMap<>();
    data.put("entityId", "1");
    data.put("entityType", ENTITY_TYPE);
    data.put("spaces", List.of(space));
    if (audience != null) {
      data.put("audience", audience);
    }
    if (user != null) {
      data.put("user", user);
    }
    if (content != null) {
      data.put("content", content);
    }
    return new Event<>("content.update.permissions", null, data);
  }

  /** One image per line: the listener reads each line's last image */
  private String imagesOf(String... ids) {
    StringBuilder content = new StringBuilder();
    for (String id : ids) {
      content.append("<p><img src=\"/portal/rest/images/").append(id).append("\"></p>\n");
    }
    return content.toString();
  }

  private Node nodeAt(String path) throws Exception {
    return session.getRootNode().getNode("permissionsListenerFolder/" + path);
  }

  private String accessListOf(Node node) throws Exception {
    return node.isNodeType("exo:privilegeable") + "\n" + ((ExtendedNode) node).getACL().dump();
  }

  private Map<String, String> accessListsOfTheFiles() throws Exception {
    Map<String, String> accessLists = new HashMap<>();
    for (String name : List.of("inherited.txt", "own.txt", "partial.txt", "restricted.txt")) {
      accessLists.put(name, accessListOf(nodeAt(name)));
    }
    return accessLists;
  }

  /** A shortcut is not referenceable: its identifier is refused where a UUID is expected */
  private ExtendedNode shortcutTo(Node target, String name) throws Exception {
    LinkManager linkManager = container.getComponentInstanceOfType(LinkManager.class);
    ExtendedNode shortcut = (ExtendedNode) linkManager.createLink(folder, "exo:symlink", target, name);
    assertFalse(shortcut.isNodeType("mix:referenceable"));
    return shortcut;
  }

  private ExtendedNode addReferenceableFile(Node parent, String name) throws Exception {
    Node file = addFile(parent, name);
    file.addMixin("mix:referenceable");
    return (ExtendedNode) file;
  }

  private Set<String> permissionsOf(Node node, String identity) throws Exception {
    return Set.copyOf(((ExtendedNode) node).getACL().getPermissions(identity));
  }

  private Node addFile(Node parent, String name) throws Exception {
    Node file = parent.addNode(name, "nt:file");
    Node resource = file.addNode("jcr:content", "nt:resource");
    resource.setProperty("jcr:mimeType", "text/plain");
    resource.setProperty("jcr:lastModified", Calendar.getInstance());
    resource.setProperty("jcr:data", new ByteArrayInputStream(name.getBytes(StandardCharsets.UTF_8)));
    return file;
  }

  private Attachment attachment(String id) {
    Attachment attachment = new Attachment();
    attachment.setId(id);
    return attachment;
  }
}
