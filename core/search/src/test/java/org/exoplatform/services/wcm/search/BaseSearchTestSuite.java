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
package org.exoplatform.services.wcm.search;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.runner.RunWith;
import org.junit.runners.Suite;

import org.exoplatform.commons.testing.BaseExoContainerTestSuite;
import org.exoplatform.commons.testing.ConfigTestCase;
import org.exoplatform.services.wcm.search.base.BaseSearchTest;
import org.exoplatform.services.wcm.search.connector.FileIndexerActionTest;
import org.exoplatform.services.wcm.search.connector.FileindexingConnectorCreateTest;
import org.exoplatform.services.wcm.search.connector.FileindexingConnectorDatesTest;
import org.exoplatform.services.wcm.search.connector.FileindexingConnectorMappingTest;
import org.exoplatform.services.wcm.search.connector.TestFileSearchServiceConnector;
import org.exoplatform.services.wcm.search.upgrade.TranscribedFilesReindexUpgradePluginTest;

/**
 * Created by The eXo Platform SEA
 * Author : eXoPlatform
 * toannh@exoplatform.com
 * On 4/10/15
 * #comments here
 */
@RunWith(Suite.class)
@Suite.SuiteClasses({
        TestFileSearchServiceConnector.class,
        FileIndexerActionTest.class,
        FileindexingConnectorMappingTest.class,
        FileindexingConnectorDatesTest.class,
        FileindexingConnectorCreateTest.class,
        TranscribedFilesReindexUpgradePluginTest.class,
        TestFileSearchRestService.class
})
@ConfigTestCase(BaseSearchTest.class)
public class BaseSearchTestSuite extends BaseExoContainerTestSuite {

  @BeforeClass
  public static void setUp() throws Exception {
    initConfiguration(BaseSearchTestSuite.class);
    beforeSetup();
  }

  @AfterClass
  public static void tearDown() {
    afterTearDown();
  }
}

