package org.exoplatform.wcm.ext.component.activity.listener;

import static org.exoplatform.services.jcr.ext.ActivityTypeUtils.EXO_ACTIVITY_INFO;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.*;

import java.util.Arrays;

import javax.jcr.Node;
import javax.jcr.Property;

import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.social.core.activity.model.ExoSocialActivityImpl;
import org.exoplatform.social.core.identity.model.Identity;

import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.space.model.Space;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.services.cms.jcrext.activity.ActivityCommonService;
import org.exoplatform.services.jcr.access.AccessControlEntry;
import org.exoplatform.services.jcr.access.AccessControlList;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.jcr.ext.ActivityTypeUtils;
import org.exoplatform.social.core.activity.model.ExoSocialActivity;
import org.exoplatform.social.core.manager.ActivityManager;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.spi.SpaceService;

import io.meeds.social.space.security.exception.ActivityAttachmentRefusedException;

/**
 * Test class for org.exoplatform.wcm.ext.component.activity.listener.Utils
 */
@RunWith(MockitoJUnitRunner.class)
public class UtilsTest {

  @Mock
  ActivityManager activityManager;

  @Mock
  IdentityManager identityManager;

  @Mock
  ActivityCommonService activityCommonService;

  @Mock
  SpaceService spaceService;

  MockedStatic<CommonsUtils> COMMONS_UTILS;

  MockedStatic<Utils> UTILS;

  @Before
  public void setUp() throws Exception {
    COMMONS_UTILS = mockStatic(CommonsUtils.class);
    UTILS = mockStatic(Utils.class);
    COMMONS_UTILS.when(() -> activityManager.isActivityTypeEnabled(nullable(String.class))).thenReturn(true);
    COMMONS_UTILS.when(() -> CommonsUtils.getService(eq(ActivityManager.class))).thenReturn(activityManager);
    COMMONS_UTILS.when(() -> CommonsUtils.getService(eq(IdentityManager.class))).thenReturn(identityManager);
    COMMONS_UTILS.when(() -> CommonsUtils.getService(eq(ActivityCommonService.class))).thenReturn(activityCommonService);
    COMMONS_UTILS.when(() -> CommonsUtils.getService(eq(SpaceService.class))).thenReturn(spaceService);
    when(spaceService.getSpaceByGroupId(nullable(String.class))).thenReturn(new Space());

    UTILS.when(() -> Utils.postFileActivity(any(), nullable(String.class), anyBoolean(), anyBoolean(), nullable(String.class), nullable(String.class))).thenCallRealMethod();

    UTILS.when(() -> Utils.getActivityOwnerId(any()))
            .thenReturn("john");
    UTILS.when(() -> Utils.isPublic(any())).thenCallRealMethod();
    ExoSocialActivity activity = new ExoSocialActivityImpl();
    activity.setId("123");
    UTILS.when(() -> Utils.createActivity(any(), nullable(String.class), any(), nullable(String.class), nullable(String.class), anyBoolean(), nullable(String.class), nullable(String.class)))
            .thenReturn(activity);
    when(activityManager.getActivity(anyString())).thenReturn(activity);
    when(identityManager.getOrCreateIdentity(eq(OrganizationIdentityProvider.NAME), any())).thenReturn(new Identity());
  }

  @After
  public void tearDown() throws Exception {
    COMMONS_UTILS.close();
    UTILS.close();
  }

  @Test
  public void shouldPostFileActivityWhenFileIsPublic() throws Exception {
    // Given

    ExtendedNode node = mock(ExtendedNode.class);
    when(node.isCheckedOut()).thenReturn(true);
    when(node.isNodeType(EXO_ACTIVITY_INFO)).thenReturn(false);
    when(node.canAddMixin(EXO_ACTIVITY_INFO)).thenReturn(true);
    lenient().when(node.hasProperty(ActivityTypeUtils.EXO_ACTIVITY_ID)).thenReturn(false);
    AccessControlList acl = new AccessControlList("john", Arrays.asList(new AccessControlEntry("any", "read")));
    when(node.getACL()).thenReturn(acl);

    // When
    Utils.postFileActivity(node, null, false, false, "", "");

    // Then
    verify(activityManager, times(1)).saveActivityNoReturn(nullable(Identity.class), any(ExoSocialActivity.class));
  }

  @Test
  public void shouldNotPostFileActivityWhenFileIsNotPublic() throws Exception {
    ExtendedNode node = mock(ExtendedNode.class);
    lenient().when(node.isCheckedOut()).thenReturn(true);
    when(node.isNodeType(EXO_ACTIVITY_INFO)).thenReturn(false);
    lenient().when(node.canAddMixin(EXO_ACTIVITY_INFO)).thenReturn(true);
    lenient().when(node.hasProperty(ActivityTypeUtils.EXO_ACTIVITY_ID)).thenReturn(false);    AccessControlList acl = new AccessControlList("john", Arrays.asList(new AccessControlEntry("*:/spaces/space1", "read")));
    when(node.getACL()).thenReturn(acl);

    // When
    ExoSocialActivity activity = Utils.postFileActivity(node, null, false, false, "", "");

    // Then
    verify(activityManager, never()).saveActivityNoReturn(any(), any(ExoSocialActivity.class));
  }

  @Test
  public void checkPostActivityIfActivityTypeIsEnabled() throws Exception {
    ExtendedNode node = mock(ExtendedNode.class);
    when(node.isCheckedOut()).thenReturn(true);
    when(node.isNodeType(EXO_ACTIVITY_INFO)).thenReturn(false);
    when(node.canAddMixin(EXO_ACTIVITY_INFO)).thenReturn(true);
    lenient().when(node.hasProperty(ActivityTypeUtils.EXO_ACTIVITY_ID)).thenReturn(false);
    AccessControlList acl = new AccessControlList("john", Arrays.asList(new AccessControlEntry("any", "read")));
    when(node.getACL()).thenReturn(acl);

    //Enable activity type
    ActivityManager activityManager = mock(ActivityManager.class);
    when(activityManager.isActivityTypeEnabled(nullable(String.class))).thenReturn(true);
    COMMONS_UTILS.when(() -> CommonsUtils.getService(eq(ActivityManager.class))).thenReturn(activityManager);

    // Check File activity when it is disabled
    // When
    Utils.postFileActivity(node, null, false, false, "", "");

    // Then
    verify(activityManager, times(1)).saveActivityNoReturn(nullable(Identity.class), any(ExoSocialActivity.class));

    // Check Content activity when it is disabled
    // When
    lenient().when(activityManager.isActivityTypeEnabled(nullable(String.class))).thenReturn(true);
    Utils.postActivity(node, null, false, false, "", "");

    // Then
    verify(activityManager, times(1)).saveActivityNoReturn(nullable(Identity.class), any(ExoSocialActivity.class));
  }
  @Test
  public void checkPostActivityIfActivityTypeIsDisabled() throws Exception {
    ExtendedNode node = mock(ExtendedNode.class);
    lenient().when(node.isCheckedOut()).thenReturn(true);
    lenient().when(node.isNodeType(EXO_ACTIVITY_INFO)).thenReturn(false);
    lenient().when(node.canAddMixin(EXO_ACTIVITY_INFO)).thenReturn(true);
    lenient().when(node.hasProperty(ActivityTypeUtils.EXO_ACTIVITY_ID)).thenReturn(false);

    AccessControlList acl = new AccessControlList("john", Arrays.asList(new AccessControlEntry("any", "read")));
    lenient().when(node.getACL()).thenReturn(acl);

    //Disable activity type
    ActivityManager activityManager = mock(ActivityManager.class);
    when(activityManager.isActivityTypeEnabled(nullable(String.class))).thenReturn(false);
    COMMONS_UTILS.when(() -> CommonsUtils.getService(eq(ActivityManager.class))).thenReturn(activityManager);

    // Check File activity when it is disabled
    // When

    Utils.postFileActivity(node, null, false, false, "", "");

    // Then
    verify(activityManager, never()).saveActivityNoReturn(any(), any(ExoSocialActivity.class));


    // Check Content activity when it is disabled
    // When
    Utils.postActivity(node, null, false, false, "", "");

    // Then
    verify(activityManager, never()).saveActivityNoReturn(any(), any(ExoSocialActivity.class));
  }

  @Test
  public void testAddVersionComment() {
    UTILS.when(() -> Utils.addVersionComment(any(Node.class), anyString(), anyString())).thenCallRealMethod();
    UTILS.when(() -> Utils.getSpaceName(any())).thenReturn("/spaces/spaceOne");
    ConversationState conversionState = ConversationState.getCurrent();
    if(conversionState == null) {
      conversionState = new ConversationState(new org.exoplatform.services.security.Identity("root"));
      ConversationState.setCurrent(conversionState);
    }

    Node node = mock(Node.class);
    String commentText = "this is a comment";
    String userName = "root";
    try {
      when(node.isCheckedOut()).thenReturn(true);
      when(node.isNodeType(EXO_ACTIVITY_INFO)).thenReturn(false);
      when(node.canAddMixin(EXO_ACTIVITY_INFO)).thenReturn(true);
      lenient().when(node.hasProperty(ActivityTypeUtils.EXO_ACTIVITY_ID)).thenReturn(false);
      Utils.addVersionComment(node, commentText, userName);
      verify(activityManager,times(1)).saveComment(any(), any());
    } catch (Exception e) {
      fail();
    }
    try {
      when(node.isNodeType(EXO_ACTIVITY_INFO)).thenReturn(true);
      Property property = mock(Property.class);
      when(property.getString()).thenReturn("444");
      when(node.getProperty(ActivityTypeUtils.EXO_ACTIVITY_ID)).thenReturn(property);
      when(activityManager.getActivity(eq("444"))).thenReturn(null);
      lenient().when(node.hasProperty(ActivityTypeUtils.EXO_ACTIVITY_ID)).thenReturn(true);
      Utils.addVersionComment(node, commentText, userName);
      verify(activityManager,times(2)).saveComment(any(), any());
    } catch (Exception e) {
      fail();
    }
  }

  /**
   * A system comment that social refuses on a document's activity lying
   * outside the space keeping the document inside is not posted, and does not
   * fail the document's event; any other comment is posted, and any other
   * failure still fails the event (eXip 7.3.0.51, row #11). Mutants: the
   * refusal rethrown, every failure swallowed.
   */
  @Test
  public void testASystemCommentRefusedOutsideTheDocumentSpaceIsNotPosted() {
    UTILS.when(() -> Utils.saveSystemComment(any(), any(), any())).thenCallRealMethod();
    ExoSocialActivity activity = new ExoSocialActivityImpl();
    activity.setId("1");
    ExoSocialActivity comment = new ExoSocialActivityImpl();

    assertTrue(Utils.saveSystemComment(activityManager, activity, comment));
    verify(activityManager).saveComment(activity, comment);

    doThrow(new ActivityAttachmentRefusedException(ActivityAttachmentRefusedException.KEPT_INSIDE_ATTACH,
                                                   7L,
                                                   "doc",
                                                   ActivityAttachmentRefusedException.ATTACH_ACTION)).when(activityManager)
                                                                                                    .saveComment(activity, comment);
    assertFalse(Utils.saveSystemComment(activityManager, activity, comment));

    doThrow(new IllegalStateException("unreadable")).when(activityManager).saveComment(activity, comment);
    assertThrows(IllegalStateException.class, () -> Utils.saveSystemComment(activityManager, activity, comment));
  }

  /**
   * A system comment on a document's existing activity, posted through
   * postActivity and postFileActivity, goes through saveSystemComment: one
   * posted while the document is not edited is posted, and a refused one
   * leaves the event to end normally, the node not marked with a comment
   * (eXip 7.3.0.51, row #11). canAddMixin is stubbed lenient: only the
   * marking reads it, which a refused comment never reaches and only the
   * mutant answering a refusal as stored does. Mutants: a call site reverted
   * to saveComment, the editing check asked first, a refusal answered as
   * stored.
   */
  @Test
  public void testASystemCommentOnAnExistingActivityGoesThroughTheRefusalCheck() throws Exception {
    UTILS.when(() -> Utils.postActivity(any(), nullable(String.class), anyBoolean(), anyBoolean(), nullable(String.class), nullable(String.class)))
         .thenCallRealMethod();
    UTILS.when(() -> Utils.saveSystemComment(any(), any(), any())).thenCallRealMethod();
    ExoSocialActivity comment = new ExoSocialActivityImpl();
    comment.setTemplateParams(new java.util.HashMap<>());
    UTILS.when(() -> Utils.createActivity(any(), nullable(String.class), any(), nullable(String.class), nullable(String.class), anyBoolean(), nullable(String.class), nullable(String.class)))
         .thenReturn(comment);
    ExoSocialActivity documentActivity = new ExoSocialActivityImpl();
    documentActivity.setId("444");
    when(activityManager.getActivity("444")).thenReturn(documentActivity);
    when(activityManager.isActivityTypeEnabled(nullable(String.class))).thenReturn(true);
    ExtendedNode node = mock(ExtendedNode.class);
    when(node.isNodeType(EXO_ACTIVITY_INFO)).thenReturn(true);
    Property activityId = mock(Property.class);
    when(activityId.getString()).thenReturn("444");
    when(node.getProperty(ActivityTypeUtils.EXO_ACTIVITY_ID)).thenReturn(activityId);

    // not edited: posted, the node not marked
    Utils.postFileActivity(node, "message", false, true, "", "");
    Utils.postActivity(node, "message", false, true, "", "");
    verify(activityManager, times(2)).saveComment(documentActivity, comment);

    // refused while edited: the event ends normally, the node not marked
    when(activityCommonService.isEditing(node)).thenReturn(true);
    lenient().when(node.canAddMixin("exo:activityComment")).thenReturn(true);
    when(node.isNodeType("exo:activityComment")).thenReturn(true);
    doThrow(new ActivityAttachmentRefusedException(ActivityAttachmentRefusedException.KEPT_INSIDE_ATTACH,
                                                   7L,
                                                   "doc",
                                                   ActivityAttachmentRefusedException.ATTACH_ACTION)).when(activityManager)
                                                                                                    .saveComment(documentActivity, comment);
    Utils.postFileActivity(node, "message", false, true, "", "");
    Utils.postActivity(node, "message", false, true, "", "");
    verify(activityManager, times(4)).saveComment(documentActivity, comment);
    // the comment's id is null here: nullable, as anyString() would match no call
    verify(node, never()).setProperty(anyString(), nullable(String.class));
  }

}
