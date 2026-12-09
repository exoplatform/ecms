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
package org.exoplatform.services.wcm.utils;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.mockito.MockedStatic;

import javax.jcr.AccessDeniedException;
import javax.jcr.NoSuchWorkspaceException;
import javax.jcr.Node;
import javax.jcr.Session;

import org.exoplatform.services.attachments.utils.Utils;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.jcr.impl.core.SessionImpl;
import org.exoplatform.services.jcr.impl.core.SessionReference;
import org.exoplatform.services.jcr.impl.core.TrackedSession;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.services.wcm.BaseWCMTestCase;
import org.exoplatform.services.wcm.core.WCMService;

public class IdentitySessionProviderTest extends BaseWCMTestCase {

  private static final String NAMED_USER   = "named-user";

  private static final String THREAD_USER  = "thread-user";

  /** The folder the images of the exported-image read tests are created in */
  private static final String IMAGES_ROOT  = "identitySessionProviderImages";

  /** A plain member of the platform, in no administrators group */
  private static final String EXPORTER     = "exporter";

  private ConversationState   initialState;

  @Override
  public void setUp() throws Exception {
    super.setUp();
    initialState = ConversationState.getCurrent();
  }

  @Override
  public void tearDown() throws Exception {
    ConversationState.setCurrent(initialState);
    if (session.getRootNode().hasNode(IMAGES_ROOT)) {
      session.getRootNode().getNode(IMAGES_ROOT).remove();
      session.save();
    }
    super.tearDown();
  }

  public void testSessionOpensAsNamedUserWhenThreadIsAnotherUser() throws Exception {
    ConversationState.setCurrent(new ConversationState(new Identity(THREAD_USER)));
    SessionProvider provider = new IdentitySessionProvider(repositoryService, new Identity(NAMED_USER));
    try {
      Session userSession = provider.getSession(COLLABORATION_WS, repository);
      assertEquals(NAMED_USER, userSession.getUserID());
    } finally {
      provider.close();
    }
  }

  public void testSessionOpensAsNamedUserWhenThreadHasNoState() throws Exception {
    ConversationState.setCurrent(null);
    SessionProvider provider = new IdentitySessionProvider(repositoryService, new Identity(NAMED_USER));
    try {
      assertEquals(NAMED_USER, provider.getSession(COLLABORATION_WS, repository).getUserID());
    } finally {
      provider.close();
    }
  }

  public void testAttachmentsHelperOpensAsGivenIdentity() throws Exception {
    ConversationState.setCurrent(new ConversationState(new Identity(THREAD_USER)));
    SessionProvider provider = Utils.getUserSessionProvider(repositoryService, new Identity(NAMED_USER));
    try {
      assertEquals(NAMED_USER, provider.getSession(COLLABORATION_WS, repository).getUserID());
    } finally {
      provider.close();
    }
  }

  public void testAttachmentsHelperKeepsThreadStateForTheRequestsOwnUser() throws Exception {
    MembershipEntry threadMembership = new MembershipEntry("/platform/thread-only-group", "member");
    ConversationState.setCurrent(new ConversationState(new Identity(NAMED_USER, List.of(threadMembership))));
    SessionProvider provider = Utils.getUserSessionProvider(repositoryService, new Identity(NAMED_USER));
    try {
      SessionImpl userSession = (SessionImpl) provider.getSession(COLLABORATION_WS, repository);
      assertEquals(NAMED_USER, userSession.getUserID());
      assertTrue(userSession.getUserState().getIdentity().getMemberships().contains(threadMembership));
    } finally {
      provider.close();
    }
  }

  /**
   * No current caller reaches this branch: Utils#getSession and processes both
   * need a thread state.
   */
  public void testAttachmentsHelperOpensAsGivenIdentityWhenThreadHasNoState() throws Exception {
    ConversationState.setCurrent(null);
    SessionProvider provider = Utils.getUserSessionProvider(repositoryService, new Identity(NAMED_USER));
    try {
      assertEquals(NAMED_USER, provider.getSession(COLLABORATION_WS, repository).getUserID());
    } finally {
      provider.close();
    }
  }

  public void testRefusesSystemIdentity() {
    try {
      new IdentitySessionProvider(repositoryService, new Identity(IdentityConstants.SYSTEM));
      fail("The system identity must be refused");
    } catch (IllegalArgumentException e) {
      // expected
    }
  }

  public void testAttachmentsHelperKeepsSystemThreadOnTheStockProvider() {
    Identity system = new Identity(IdentityConstants.SYSTEM);
    ConversationState.setCurrent(new ConversationState(system));
    SessionProvider provider = Utils.getUserSessionProvider(repositoryService, system);
    assertFalse(provider instanceof IdentitySessionProvider);
  }

  /**
   * The jcr module has no way to stop its tracking once started, so the test
   * switches it on for its own duration: the started flag is stubbed and the
   * registry the tracked sessions register in is set, then restored.
   */
  public void testSessionIsTrackedWhenSessionTrackingIsActive() throws Exception {
    Field objects = SessionReference.class.getDeclaredField("objects");
    objects.setAccessible(true);
    Object registryBefore = objects.get(null);
    SessionProvider provider = new IdentitySessionProvider(repositoryService, new Identity(NAMED_USER));
    try (MockedStatic<SessionReference> tracking = mockStatic(SessionReference.class)) {
      tracking.when(SessionReference::isStarted).thenReturn(true);
      objects.set(null, new ConcurrentHashMap<>());
      Session userSession = provider.getSession(COLLABORATION_WS, repository);
      assertTrue(userSession instanceof TrackedSession);
      assertEquals(NAMED_USER, userSession.getUserID());
    } finally {
      provider.close();
      objects.set(null, registryBefore);
    }
  }

  public void testSessionIsNotTrackedWhenSessionTrackingIsInactive() throws Exception {
    SessionProvider provider = new IdentitySessionProvider(repositoryService, new Identity(NAMED_USER));
    try (MockedStatic<SessionReference> tracking = mockStatic(SessionReference.class)) {
      tracking.when(SessionReference::isStarted).thenReturn(false);
      Session userSession = provider.getSession(COLLABORATION_WS, repository);
      assertFalse(userSession instanceof TrackedSession);
    } finally {
      provider.close();
    }
  }

  public void testRefusesUnknownWorkspace() {
    SessionProvider provider = new IdentitySessionProvider(repositoryService, new Identity(NAMED_USER));
    try {
      provider.getSession("no-such-workspace", repository);
      fail("An unknown workspace must be refused");
    } catch (NoSuchWorkspaceException e) {
      // expected
    } catch (Exception e) {
      fail("Expected NoSuchWorkspaceException but got " + e);
    } finally {
      provider.close();
    }
  }

  public void testRefusesUninitializedWorkspace() throws Exception {
    ManageableRepository uninitializedRepository = spy(repository);
    doReturn(false).when(uninitializedRepository).isWorkspaceInitialized(COLLABORATION_WS);
    SessionProvider provider = new IdentitySessionProvider(repositoryService, new Identity(NAMED_USER));
    try {
      provider.getSession(COLLABORATION_WS, uninitializedRepository);
      fail("An uninitialized workspace must be refused");
    } catch (NoSuchWorkspaceException e) {
      // expected
    } finally {
      provider.close();
    }
  }

  public void testCloseLogsOutSessionsAndRefusesFurtherOnes() throws Exception {
    SessionProvider provider = new IdentitySessionProvider(repositoryService, new Identity(NAMED_USER));
    Session userSession = provider.getSession(COLLABORATION_WS, repository);
    assertTrue(userSession.isLive());
    assertSame(userSession, provider.getSession(COLLABORATION_WS, repository));
    provider.close();
    assertFalse(userSession.isLive());
    try {
      provider.getSession(COLLABORATION_WS, repository);
      fail("A closed provider must not open a session");
    } catch (IllegalStateException e) {
      // expected
    }
  }

  public void testRefusesMissingIdentity() {
    try {
      new IdentitySessionProvider(repositoryService, null);
      fail("A missing identity must be refused");
    } catch (IllegalArgumentException e) {
      // expected
    }
  }

  /**
   * The call a note export makes for each image it embeds
   * ({@code HTMLUploadImageProcessorImpl#processImagesForExport} of
   * {@code ecms-social-integration}, which this module cannot run): the node
   * is read through {@link WCMService#getReferencedContent}, over a provider
   * opened for the identity of the thread. An image the exporter cannot read
   * is refused with an {@link AccessDeniedException}, which that method turns
   * into an image left out, its address kept. A missing node answers null,
   * which it leaves out the same way.
   */
  public void testExportReadRefusesAnImageTheExporterCannotRead() throws Exception {
    Node images = session.getRootNode().addNode(IMAGES_ROOT);
    ExtendedNode restricted = createImage(images, "restricted.png", "restricted bytes", null);
    ExtendedNode readableByUsers = createImage(images, "users.png", "users bytes", "*:/platform/users");
    session.save();
    WCMService wcmService = container.getComponentInstanceOfType(WCMService.class);
    ConversationState.setCurrent(new ConversationState(new Identity(EXPORTER,
                                                                    Set.of(new MembershipEntry("/platform/users", "member")))));
    SessionProvider provider = new IdentitySessionProvider(repositoryService, ConversationState.getCurrent().getIdentity());
    try {
      try {
        wcmService.getReferencedContent(provider, COLLABORATION_WS, restricted.getIdentifier());
        fail("An image the exporter has no read right on must be refused");
      } catch (AccessDeniedException e) {
        // expected
      }
      Node readable = wcmService.getReferencedContent(provider, COLLABORATION_WS, readableByUsers.getIdentifier());
      assertNotNull(readable);
      assertEquals("users bytes", dataOf(readable));
      assertNull(wcmService.getReferencedContent(provider, COLLABORATION_WS, "no-such-node"));
    } finally {
      provider.close();
    }
    // the node is there: a session with full rights reads it
    assertEquals("restricted bytes", dataOf(wcmService.getReferencedContent(sessionProvider, COLLABORATION_WS, restricted.getIdentifier())));
  }

  public void testExportReadAsAnonymousReadsOnlyWhatAnAnonymousVisitorMayRead() throws Exception {
    Node images = session.getRootNode().addNode(IMAGES_ROOT);
    ExtendedNode restricted = createImage(images, "restricted.png", "restricted bytes", null);
    ExtendedNode readableByUsers = createImage(images, "users.png", "users bytes", "*:/platform/users");
    ExtendedNode readableByAnyone = createImage(images, "anyone.png", "anyone bytes", IdentityConstants.ANY);
    session.save();
    WCMService wcmService = container.getComponentInstanceOfType(WCMService.class);
    ConversationState.setCurrent(null);
    SessionProvider provider = new IdentitySessionProvider(repositoryService, new Identity(IdentityConstants.ANONIM));
    try {
      for (ExtendedNode refused : new ExtendedNode[] { restricted, readableByUsers }) {
        try {
          wcmService.getReferencedContent(provider, COLLABORATION_WS, refused.getIdentifier());
          fail("An anonymous visitor must be refused " + refused.getName());
        } catch (AccessDeniedException e) {
          // expected
        }
      }
      assertEquals("anyone bytes", dataOf(wcmService.getReferencedContent(provider, COLLABORATION_WS, readableByAnyone.getIdentifier())));
    } finally {
      provider.close();
    }
  }

  /**
   * An image file whose read right is the one given, on top of the administrator
   * right, the any-user right being removed whatever is given.
   *
   * @param readIdentity the membership or user allowed to read, null for none
   */
  private ExtendedNode createImage(Node parent, String name, String data, String readIdentity) throws Exception {
    ExtendedNode image = (ExtendedNode) parent.addNode(name, "nt:file");
    image.addMixin("mix:referenceable");
    image.addMixin("exo:privilegeable");
    image.setPermission("root", PermissionType.ALL);
    if (readIdentity != null) {
      image.setPermission(readIdentity, new String[] { PermissionType.READ });
    }
    if (!IdentityConstants.ANY.equals(readIdentity)) {
      image.removePermission(IdentityConstants.ANY);
    }
    // the content node takes the permissions the file has when it is added
    Node content = image.addNode("jcr:content", "nt:resource");
    content.setProperty("jcr:mimeType", "image/png");
    content.setProperty("jcr:lastModified", Calendar.getInstance());
    content.setProperty("jcr:data", new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)));
    return image;
  }

  private String dataOf(Node image) throws Exception {
    return new String(image.getNode("jcr:content").getProperty("jcr:data").getStream().readAllBytes(), StandardCharsets.UTF_8);
  }

  public void testRefusesRepositoryServiceThatCannotOpenForAnIdentity() {
    try {
      new IdentitySessionProvider(mock(RepositoryService.class), new Identity(NAMED_USER));
      fail("A repository service of another kind must be refused");
    } catch (IllegalStateException e) {
      // expected
    }
  }

}
