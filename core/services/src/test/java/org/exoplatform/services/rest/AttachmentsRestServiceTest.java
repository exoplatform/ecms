package org.exoplatform.services.rest;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.download.DownloadService;
import org.exoplatform.services.attachments.model.ActivityFileAttachment;
import org.exoplatform.services.attachments.model.ActivityFilesDownloadResource;
import org.exoplatform.services.attachments.model.Attachment;
import org.exoplatform.services.attachments.service.AttachmentService;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.wcm.core.NodeLocation;
import org.exoplatform.social.core.manager.IdentityManager;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.List;

import javax.ws.rs.core.Response;

import io.meeds.social.space.security.SpaceSecurityAudit;
import io.meeds.social.space.security.exception.ActivityAttachmentRefusedException;
import io.meeds.social.space.security.exception.SpaceSecurityRefusedException;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class AttachmentsRestServiceTest {

  @Mock
  private AttachmentService attachmentService;

  private AttachmentsRestService attachmentsRestService;

  @Mock
  private IdentityManager identityManager;
  @Mock
  private DownloadService downloadService;

  @Mock
  private Attachment attachment;

  @Before
  public void setUp() throws Exception {
    when(attachmentService.getAttachmentById(anyString())).thenReturn(attachment);
    attachmentsRestService = new AttachmentsRestService(attachmentService, identityManager, downloadService);
  }

  @Test
  public void getAttachmentById() throws Exception {
    String attachmentId = "1";
    Response response = attachmentsRestService.getAttachmentById(null);
    assertEquals(400, response.getStatus());

    response = attachmentsRestService.getAttachmentById(attachmentId);
    assertEquals(200, response.getStatus());

    when(attachmentService.getAttachmentById(anyString())).thenReturn(null);
    response = attachmentsRestService.getAttachmentById(attachmentId);
    assertEquals(404, response.getStatus());

    when(attachmentService.getAttachmentById(anyString())).thenThrow(new ObjectNotFoundException("attachment is missing"));
    response = attachmentsRestService.getAttachmentById(attachmentId);
    assertEquals(404, response.getStatus());
  }

  @Test
  public void updateAttachmentsLinkedToContextRefusals() throws Exception {
    AttachmentsRestService service = spy(attachmentsRestService);
    doReturn(5L).when(service).getCurrentUserIdentityId();

    doThrow(new IllegalAccessException("refused")).when(attachmentService)
                                                  .updateEntityAttachments(5L, 1L, "task", List.of("1"));
    assertEquals(403, service.updateAttachmentsLinkedToContext(1L, "task", List.of("1")).getStatus());

    doThrow(new ObjectNotFoundException("missing")).when(attachmentService)
                                                   .updateEntityAttachments(5L, 1L, "task", List.of("1"));
    assertEquals(404, service.updateAttachmentsLinkedToContext(1L, "task", List.of("1")).getStatus());
  }

  /**
   * A move "Keep documents inside the space" refuses answers 403 with the
   * rule's code, and is logged once on the REST channel
   */
  @Test
  public void moveAttachmentRefusedByTheSpaceSettingsAnswersItsCode() throws Exception {
    AttachmentsRestService service = spy(attachmentsRestService);
    doReturn(5L).when(service).getCurrentUserIdentityId();
    org.exoplatform.services.security.Identity user = new org.exoplatform.services.security.Identity("mary");
    doReturn(user).when(service).getCurrentUserIdentity();
    DocumentKeptInsideRefusedException refusal = new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_COPY_MOVE_SHORTCUT,
                                                                                         7L,
                                                                                         "doc1",
                                                                                         DocumentSpaceGuard.MOVE_ATTACHMENT_ACTION);
    doThrow(refusal).when(attachmentService).moveAttachmentToNewPath(5L, "doc1", "sales", "folder", "task", 1L);

    try (MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      Response response = service.moveAttachmentToNewPath("folder", "sales", "task", 1L, "doc1");

      assertEquals(403, response.getStatus());
      assertEquals(DocumentSpaceGuard.KEPT_INSIDE_COPY_MOVE_SHORTCUT, response.getEntity());
      audit.verify(() -> SpaceSecurityAudit.actionRefused(7L, "doc1", "moveAttachment", "mary", "REST"));
    }
  }

  /**
   * Under "Keep documents inside the space", an activity's download that names
   * a document of such a space is refused whole, before any download resource
   * is created, with the download code, logged with the REST channel; one
   * whose files are all left out (unread, or hidden by the trash) is not
   * found; otherwise the archive is
   * built from the locations the Service resolved (EXO-93225, row #24). Nobody
   * is exempt, a platform administrator included.
   * Mutants: the check skipped, the resource built from the entries sent.
   */
  @Test
  public void downloadActivityAttachmentsOfASpaceKeepingItsDocumentsInsideIsRefused() throws Exception {
    AttachmentsRestService service = spy(attachmentsRestService);
    List<ActivityFileAttachment> files = List.of(new ActivityFileAttachment());
    // a download the check let through would be redirected to its archive
    lenient().when(downloadService.getDownloadLink(any())).thenReturn("/portal/download?resourceId=archive");
    doThrow(new DocumentKeptInsideRefusedException(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD,
                                                   7L,
                                                   "doc1",
                                                   DocumentSpaceGuard.DOWNLOAD_ACTION)).when(attachmentService)
                                                                                       .getDownloadLocations(files);

    org.exoplatform.services.security.Identity administrator =
                                                             new org.exoplatform.services.security.Identity("root",
                                                                                                            List.of(new org.exoplatform.services.security.MembershipEntry("/platform/administrators",
                                                                                                                                                                          "*")));
    for (org.exoplatform.services.security.Identity user : List.of(new org.exoplatform.services.security.Identity("mary"),
                                                                    administrator)) {
      doReturn(user).when(service).getCurrentUserIdentity();
      try (MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
        Response response = service.downloadActivityAttachments("files.zip", files);

        assertEquals(403, response.getStatus());
        assertEquals(DocumentSpaceGuard.KEPT_INSIDE_DOWNLOAD, response.getEntity());
        audit.verify(() -> SpaceSecurityAudit.actionRefused(7L, "doc1", "download", user.getUserId(), "REST"));
      }
    }
    Mockito.verifyNoInteractions(downloadService);

    doThrow(new ObjectNotFoundException("none")).when(attachmentService).getDownloadLocations(files);
    assertEquals(404, service.downloadActivityAttachments("files.zip", files).getStatus());
    Mockito.verifyNoInteractions(downloadService);
  }

  @Test
  public void downloadActivityAttachmentsArchivesTheLocationsResolved() throws Exception {
    List<ActivityFileAttachment> files = List.of(new ActivityFileAttachment());
    // two files make an archive, whose resource reads no node until it is fetched
    NodeLocation[] locations = { new NodeLocation("repository", "collaboration", "/Users/a.docx", null, false),
        new NodeLocation("repository", "collaboration", "/Users/b.docx", null, false) };
    doReturn(locations).when(attachmentService).getDownloadLocations(files);
    org.mockito.ArgumentCaptor<ActivityFilesDownloadResource> resource = org.mockito.ArgumentCaptor.forClass(ActivityFilesDownloadResource.class);
    when(downloadService.addDownloadResource(resource.capture())).thenReturn("resource-id");
    when(downloadService.getDownloadLink("resource-id")).thenReturn("/portal/download?resourceId=resource-id");

    Response response = attachmentsRestService.downloadActivityAttachments("files.zip", files);

    assertEquals(303, response.getStatus());
    assertEquals("files.zip", resource.getValue().getDownloadName());
    java.lang.reflect.Field field = ActivityFilesDownloadResource.class.getDeclaredField("nodeLocations");
    field.setAccessible(true);
    assertSame(locations, field.get(resource.getValue()));
  }

  /**
   * Any refusal of a space's security settings answers 403 with its code; only
   * a refusal carrying its audit fields is logged. Today no rule but "Keep
   * documents inside the space" refuses inside the move: this pin holds the
   * endpoint's mapping (note 55892 §4.2, the social refusal type) for the next
   * one.
   */
  @Test
  public void moveAttachmentRefusedByAnotherSpaceRuleAnswersItsCode() throws Exception {
    AttachmentsRestService service = spy(attachmentsRestService);
    doReturn(5L).when(service).getCurrentUserIdentityId();
    doThrow(new SpaceSecurityRefusedException("documents.space.keptInside.attach")).when(attachmentService)
                                                                                    .moveAttachmentToNewPath(5L, "doc1", "sales", "folder", "task", 1L);

    try (MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      Response response = service.moveAttachmentToNewPath("folder", "sales", "task", 1L, "doc1");

      assertEquals(403, response.getStatus());
      assertEquals("documents.space.keptInside.attach", response.getEntity());
      audit.verifyNoInteractions();
    }
  }

  @Test
  public void linkAttachmentToEntityRefusals() throws Exception {
    AttachmentsRestService service = spy(attachmentsRestService);
    doReturn(5L).when(service).getCurrentUserIdentityId();

    when(attachmentService.linkAttachmentToEntity(5L, 1L, "task", "1")).thenThrow(new IllegalAccessException("refused"));
    assertEquals(403, service.linkAttachmentToEntity(1L, "task", "1").getStatus());

    doThrow(new ObjectNotFoundException("missing")).when(attachmentService).linkAttachmentToEntity(5L, 1L, "task", "1");
    assertEquals(404, service.linkAttachmentToEntity(1L, "task", "1").getStatus());
  }

  /**
   * A link or an update refused by "Keep documents inside the space" (eXip
   * 7.3.0.51, D-19) answers 403 with its code, ahead of the catch-all, and is
   * logged with the REST channel. Mutants: either catch removed (500), the
   * audit dropped.
   */
  @Test
  public void attachmentRefusedByTheSpaceSettingsAnswersItsCode() throws Exception {
    AttachmentsRestService service = spy(attachmentsRestService);
    doReturn(5L).when(service).getCurrentUserIdentityId();
    org.exoplatform.services.security.Identity user = new org.exoplatform.services.security.Identity("mary");
    doReturn(user).when(service).getCurrentUserIdentity();
    ActivityAttachmentRefusedException refusal =
                                               new ActivityAttachmentRefusedException(ActivityAttachmentRefusedException.KEPT_INSIDE_ATTACH,
                                                                                      7L,
                                                                                      "doc1",
                                                                                      ActivityAttachmentRefusedException.ATTACH_ACTION);
    doThrow(refusal).when(attachmentService).linkAttachmentToEntity(5L, 1L, "task", "doc1");
    doThrow(refusal).when(attachmentService).updateEntityAttachments(5L, 1L, "task", List.of("doc1"));

    try (MockedStatic<SpaceSecurityAudit> audit = mockStatic(SpaceSecurityAudit.class)) {
      Response linkResponse = service.linkAttachmentToEntity(1L, "task", "doc1");
      Response updateResponse = service.updateAttachmentsLinkedToContext(1L, "task", List.of("doc1"));

      assertEquals(403, linkResponse.getStatus());
      assertEquals(ActivityAttachmentRefusedException.KEPT_INSIDE_ATTACH, linkResponse.getEntity());
      assertEquals(403, updateResponse.getStatus());
      assertEquals(ActivityAttachmentRefusedException.KEPT_INSIDE_ATTACH, updateResponse.getEntity());
      audit.verify(() -> SpaceSecurityAudit.actionRefused(7L, "doc1", "attach", "mary", "REST"), times(2));
    }
  }
}
