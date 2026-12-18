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
package org.exoplatform;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.runner.RunWith;
import org.junit.runners.Suite;
import org.junit.runners.Suite.SuiteClasses;

import org.exoplatform.commons.testing.BaseExoContainerTestSuite;
import org.exoplatform.commons.testing.ConfigTestCase;
import org.exoplatform.wcm.connector.FileUploadHandlerTest;
import org.exoplatform.wcm.connector.RequestContentTypeTest;
import org.exoplatform.wcm.connector.collaboration.DocumentEditorsRESTServiceTest;
import org.exoplatform.wcm.connector.collaboration.RenameConnectorTest;
import org.exoplatform.wcm.connector.collaboration.DownloadConnectorTest;
import org.exoplatform.wcm.connector.collaboration.RESTImagesRendererServiceTest;
import org.exoplatform.wcm.connector.collaboration.ThumbnailRESTServiceTest;
import org.exoplatform.wcm.connector.collaboration.TestOpenInOfficeConnector;
import org.exoplatform.wcm.connector.collaboration.DownloadConnectorCacheControlTest;
import org.exoplatform.wcm.connector.collaboration.RESTImagesRendererServiceCacheControlTest;
import org.exoplatform.wcm.connector.collaboration.RESTImagesRendererServiceKeptInsideTest;
import org.exoplatform.wcm.connector.collaboration.ThumbnailRESTServiceCacheControlTest;
import org.exoplatform.wcm.connector.collaboration.cometd.CometdDocumentsServiceTest;
import org.exoplatform.wcm.connector.viewer.PDFViewerRESTServiceTest;

/**
 * Created by The eXo Platform SAS
 * Author : Pham Duy Dong
 *          dongpd@exoplatform.com
 */
@RunWith(Suite.class)
@SuiteClasses({ 
  DocumentEditorsRESTServiceTest.class,
  TestOpenInOfficeConnector.class,
  DownloadConnectorCacheControlTest.class,
  RESTImagesRendererServiceCacheControlTest.class,
  RESTImagesRendererServiceKeptInsideTest.class,
  ThumbnailRESTServiceCacheControlTest.class,
  CometdDocumentsServiceTest.class,
  PDFViewerRESTServiceTest.class,
  RESTImagesRendererServiceTest.class,
  ThumbnailRESTServiceTest.class,
  DownloadConnectorTest.class,
  FileUploadHandlerTest.class,
  RequestContentTypeTest.class,
  RenameConnectorTest.class,
})
@ConfigTestCase(BaseConnectorTestCase.class)
public class BaseConnectorTestSuite extends BaseExoContainerTestSuite {

  @BeforeClass
  public static void setUp() throws Exception {
    initConfiguration(BaseConnectorTestSuite.class);
    beforeSetup();
  }

  @AfterClass
  public static void tearDown() {
    afterTearDown();
  }
}
