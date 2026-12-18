/*
 * Copyright (C) 2003-2012 eXo Platform SAS.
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
package org.exoplatform.services.wcm;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.runner.RunWith;
import org.junit.runners.Suite;
import org.junit.runners.Suite.SuiteClasses;

import org.exoplatform.commons.testing.BaseExoContainerTestSuite;
import org.exoplatform.commons.testing.ConfigTestCase;
import org.exoplatform.ecm.webui.TestUtils;
import org.exoplatform.services.attachments.listener.AttachmentViewListenerTest;
import org.exoplatform.services.attachments.listener.NoteAttachmentUpdateListenerTest;
import org.exoplatform.services.attachments.listener.TestUpdateContentPermissionsListenerAccessList;
import org.exoplatform.services.attachments.listener.UpdateContentPermissionsListenerGrantTest;
import org.exoplatform.services.attachments.listener.UpdateContentPermissionsListenerTest;
import org.exoplatform.services.attachments.service.ActivityFilesDownloadTest;
import org.exoplatform.services.cms.documents.listener.RestoredDocumentAccessListenerTest;
import org.exoplatform.services.attachments.service.AttachmentServiceTest;
import org.exoplatform.services.attachments.service.AttachmentMoveTest;
import org.exoplatform.services.attachments.service.AttachmentServiceImplTest;
import org.exoplatform.services.attachments.service.AttachmentDownloadLocationsRepositoryTest;
import org.exoplatform.services.attachments.storage.AttachmentStorageImplTest;
import org.exoplatform.services.attachments.utils.EntityBuilderTest;
import org.exoplatform.services.cms.documents.TestAutoVersionService;
import org.exoplatform.services.cms.documents.TestDocumentService;
import org.exoplatform.services.cms.documents.TestDocumentTypeService;
import org.exoplatform.services.cms.documents.impl.DocumentEditorProviderImplTest;
import org.exoplatform.services.cms.documents.impl.DocumentServiceImplTest;
import org.exoplatform.services.cms.impl.UtilsHiddenInTrashTest;
import org.exoplatform.services.cms.impl.UtilsTest;
import org.exoplatform.services.cms.link.TestNodeFinder;
import org.exoplatform.services.cms.lock.impl.LockServiceImplStartTest;
import org.exoplatform.services.cms.lock.impl.TestLockService;
import org.exoplatform.services.cms.webdav.TestWebDavDeleteRemovalSideEffects;
import org.exoplatform.services.cms.webdav.TestWebDavUncheckoutAccessList;
import org.exoplatform.services.document.diff.test.TestSimpleDiff;
import org.exoplatform.services.document.test.TestDocumentReadersIncomVals;
import org.exoplatform.services.document.test.TestHtmlDocumentReader;
import org.exoplatform.services.document.test.TestMSExcelDocumentReader;
import org.exoplatform.services.document.test.TestMSOutlookDocumentReader;
import org.exoplatform.services.document.test.TestMSWordDocumentReader;
import org.exoplatform.services.document.test.TestMSXExcelDocumentReader;
import org.exoplatform.services.document.test.TestMSXPPTDocumentReader;
import org.exoplatform.services.document.test.TestMSXWordDocumentReader;
import org.exoplatform.services.document.test.TestOpenOfficeDocumentReader;
import org.exoplatform.services.document.test.TestPDFDocumentReader;
import org.exoplatform.services.document.test.TestPPTDocumentReader;
import org.exoplatform.services.document.test.TestPropertiesExtracting;
import org.exoplatform.services.document.test.TestTextPlainDocumentReader;
import org.exoplatform.services.document.test.TestXMLDocumentReader;
import org.exoplatform.services.cms.documents.security.ArrivalFailureRecorderTest;
import org.exoplatform.services.cms.documents.security.DocumentArrivalRepositoryTest;
import org.exoplatform.services.cms.documents.security.DocumentArrivalTest;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuardRepositoryTest;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuardTest;
import org.exoplatform.services.cms.webdav.WebDavServiceImplAccessListTest;
import org.exoplatform.services.cms.webdav.WebDavServiceImplArrivalTest;
import org.exoplatform.services.cms.webdav.WebDavServiceImplKeptInsideTest;
import org.exoplatform.services.cms.webdav.TestWebDavKeptInsideRead;
import org.exoplatform.services.ecm.dms.cms.TestCmsService;
import org.exoplatform.services.ecm.dms.configuration.TestDMSConfigurationService;
import org.exoplatform.services.ecm.dms.documents.TestTrashService;
import org.exoplatform.services.ecm.dms.drive.TestDriveService;
import org.exoplatform.services.ecm.dms.link.TestLinkManager;
import org.exoplatform.services.ecm.dms.relation.TestRelationsService;
import org.exoplatform.services.ecm.dms.scripts.TestScriptService;
import org.exoplatform.services.ecm.dms.scripts.TrashFolderScriptTest;
import org.exoplatform.services.ecm.dms.test.LinkUtilsTest;
import org.exoplatform.services.ecm.dms.test.TestSymLink;
import org.exoplatform.services.wcm.utils.TestCanUserRead;
import org.exoplatform.services.ecm.dms.thumbnail.TestThumbnailService;
import org.exoplatform.services.pdfviewer.TestPDFViewerService;
import org.exoplatform.services.rest.AttachmentsRestServiceTest;
import org.exoplatform.services.rest.TestDocumentsAppRedirectService;
import org.exoplatform.services.wcm.core.TestWCMConfigurationService;
import org.exoplatform.services.wcm.core.TestWCMService;
import org.exoplatform.services.wcm.friendly.TestFriendlyService;
import org.exoplatform.services.wcm.utils.IdentitySessionProviderTest;
import org.exoplatform.services.wcm.utils.WCMCoreUtilsTest;

/**
 * Created by The eXo Platform SAS
 * Author : Pham Duy Dong
 *          dongpd@exoplatform.com
 */
@RunWith(Suite.class)
@SuiteClasses({ 
  TestWCMService.class,
  TestWCMConfigurationService.class,
  TestFriendlyService.class,
  TestDocumentTypeService.class,
  TestLockService.class,
  LockServiceImplStartTest.class,
  TestTrashService.class,
  TestRelationsService.class,
  // TestAutoVersionService goes before TestDriveService, whose tearDown deletes the drives it reads
  TestAutoVersionService.class,
  // TestNodeFinder reads no drive: it must follow TestAutoVersionService, it fails in setUp otherwise
  // (state left by an earlier class, not isolated yet)
  TestNodeFinder.class,
  TestDriveService.class,
  TestScriptService.class,
  TrashFolderScriptTest.class,
  TestCmsService.class,
  TestLinkManager.class,
  LinkUtilsTest.class,
  TestSymLink.class,
  TestWebDavUncheckoutAccessList.class,
  TestWebDavDeleteRemovalSideEffects.class,
  TestCanUserRead.class,
  TestDMSConfigurationService.class,
  TestThumbnailService.class,
  TestPDFViewerService.class,
  AttachmentsRestServiceTest.class,
  TestDocumentsAppRedirectService.class,
  TestDocumentService.class,
  DocumentEditorProviderImplTest.class,
  AttachmentServiceTest.class,
  AttachmentServiceImplTest.class,
  AttachmentDownloadLocationsRepositoryTest.class,
  AttachmentMoveTest.class,
  EntityBuilderTest.class,
  AttachmentStorageImplTest.class,
  NoteAttachmentUpdateListenerTest.class,
  UpdateContentPermissionsListenerTest.class,
  TestUpdateContentPermissionsListenerAccessList.class,
  RestoredDocumentAccessListenerTest.class,
  DocumentServiceImplTest.class,
  IdentitySessionProviderTest.class,
  WCMCoreUtilsTest.class,
  AttachmentViewListenerTest.class,
  ActivityFilesDownloadTest.class,
  TestUtils.class,
  TestSimpleDiff.class,
  TestDocumentReadersIncomVals.class,
  TestHtmlDocumentReader.class,
  TestMSExcelDocumentReader.class,
  TestMSOutlookDocumentReader.class,
  TestMSWordDocumentReader.class,
  TestMSXExcelDocumentReader.class,
  TestMSXPPTDocumentReader.class,
  TestMSXWordDocumentReader.class,
  TestOpenOfficeDocumentReader.class,
  TestPDFDocumentReader.class,
  TestPPTDocumentReader.class,
  TestPropertiesExtracting.class,
  TestTextPlainDocumentReader.class,
  TestXMLDocumentReader.class,
  UtilsTest.class,
  UtilsHiddenInTrashTest.class,
  DocumentSpaceGuardTest.class,
  DocumentSpaceGuardRepositoryTest.class,
  ArrivalFailureRecorderTest.class,
  DocumentArrivalTest.class,
  DocumentArrivalRepositoryTest.class,
  UpdateContentPermissionsListenerGrantTest.class,
  WebDavServiceImplAccessListTest.class,
  WebDavServiceImplArrivalTest.class,
  WebDavServiceImplKeptInsideTest.class,
  TestWebDavKeptInsideRead.class
})
@ConfigTestCase(BaseWCMTestCase.class)
public class BaseWCMTestSuite extends BaseExoContainerTestSuite {

  @BeforeClass
  public static void setUp() throws Exception {
    initConfiguration(BaseWCMTestSuite.class);
    beforeSetup();
  }

  @AfterClass
  public static void tearDown() {
    afterTearDown();
  }
}
