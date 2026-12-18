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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Pins the failure records the retry reads: one setting per failure, under
 * the global context and the recorder's own scope, its key starting with the
 * node's id, written once and tried once more when the first write fails,
 * then logged at ERROR with the node's id; and every record read back as it
 * was written.
 */
public class ArrivalFailureRecorderTest {

  private static final String         NODE_ID = "a1b2c3d4e5f60718293a4b5c6d7e8f90";

  private static final ArrivalOrigin ORIGIN = ArrivalOrigin.recorded("john",
                                                                     "collaboration",
                                                                     "/Users/j___/jo___/joh___/john/Private/doc");

  private static final ArrivalOrigin RESTORER = ArrivalOrigin.recorded("mary", "collaboration", "/Trash/doc");

  private SettingService              settingService;

  private ArrivalFailureRecorder      recorder;

  private Map<String, SettingValue>   stored;

  private Logger                      logger;

  private ListAppender<ILoggingEvent> appender;

  @Before
  public void setUp() {
    settingService = mock(SettingService.class);
    recorder = new ArrivalFailureRecorder(settingService);
    stored = new HashMap<>();
    logger = (Logger) LoggerFactory.getLogger(ArrivalFailureRecorder.class);
    appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
  }

  @After
  public void tearDown() {
    logger.detachAppender(appender);
  }

  @Test
  public void testAFailureIsOneSettingOfItsOwnKeyedByItsNode() {
    storeWrites();

    String first = recorder.record(arrival());
    String second = recorder.record(versionRestore());

    assertTrue(first, first.matches(NODE_ID + ":ARRIVAL:\\d{13}-\\d{12}-[0-9a-f-]{36}"));
    assertTrue(second, second.matches(NODE_ID + ":VERSION_RESTORE:\\d{13}-\\d{12}-[0-9a-f-]{36}"));
    assertNotEquals(first, second);
    assertEquals(NODE_ID, ArrivalFailureRecorder.getNodeId(first));
    verify(settingService).set(eq(Context.GLOBAL), eq(ArrivalFailureRecorder.SCOPE), eq(first), any());
    verify(settingService).set(eq(Context.GLOBAL), eq(ArrivalFailureRecorder.SCOPE), eq(second), any());
    assertEquals("DocumentArrivalFailures", ArrivalFailureRecorder.SCOPE.getId());
  }

  @Test
  public void testTwoFailuresOfOneCaseOnOneNodeKeepTwoRecords() {
    storeWrites();

    String first = recorder.record(arrival());
    String second = recorder.record(arrival());

    assertNotEquals(first, second);
    assertEquals(2, stored.size());
  }

  @Test
  public void testEveryRecordIsReadBackAsItWasWritten() {
    storeWrites();
    String arrivalKey = recorder.record(arrival());
    String restoreKey = recorder.record(versionRestore());
    String unreadArrivalKey = recorder.record(ArrivalFailureRecord.arrival(NODE_ID,
                                                                           "collaboration",
                                                                           "/Groups/spaces/sales",
                                                                           "folder1",
                                                                           null,
                                                                           ORIGIN));
    stored.put("broken", SettingValue.create("not a record"));

    Map<String, ArrivalFailureRecord> records = recorder.getRecords();

    assertEquals(arrival(), records.get(arrivalKey));
    assertEquals(versionRestore(), records.get(restoreKey));
    assertNull(records.get(unreadArrivalKey).accessList());
    assertEquals(List.of(arrivalKey, restoreKey, unreadArrivalKey), List.copyOf(records.keySet()));
    assertEquals(1, errors().size());
  }

  /**
   * A node's records come back in the order of their stamps, a version restore
   * recorded before an arrival first, though the arrival's key sorts first.
   * Mutant: the records in the order of their keys.
   */
  @Test
  public void testANodesRecordsAreReadInTheOrderOfTheirStamps() {
    storeWrites();
    String restoreKey = recorder.record(versionRestore());
    String arrivalKey = recorder.record(arrival());

    assertTrue(ArrivalFailureRecorder.getStamp(restoreKey).compareTo(ArrivalFailureRecorder.getStamp(arrivalKey)) < 0);
    assertTrue(arrivalKey.compareTo(restoreKey) < 0);
    assertEquals(List.of(restoreKey, arrivalKey), List.copyOf(recorder.getRecords().keySet()));
  }

  /**
   * The retry and the upgrade step read one node's records at its turn: only
   * that node's, in the order of their stamps. Mutants: every node's records;
   * the order of their keys.
   */
  @Test
  public void testOneNodesRecordsAreReadInTheOrderOfTheirStamps() {
    storeWrites();
    String restoreKey = recorder.record(versionRestore());
    recorder.record(ArrivalFailureRecord.arrival("other", "collaboration", "/Groups/spaces/sales", "folder1", null, ORIGIN));
    String arrivalKey = recorder.record(arrival());

    Map<String, ArrivalFailureRecord> records = recorder.getRecords(NODE_ID);

    assertEquals(List.of(restoreKey, arrivalKey), List.copyOf(records.keySet()));
    assertEquals(versionRestore(), records.get(restoreKey));
  }

  /**
   * The per-node read parses only that node's values: another node's value
   * that is not a record is neither parsed nor logged at each node's turn.
   * Mutant: every value parsed, then filtered.
   */
  @Test
  public void testOneNodesReadLeavesTheOtherNodesValuesUnread() {
    storeWrites();
    String arrivalKey = recorder.record(arrival());
    stored.put("other:ARRIVAL:0000000000001-000000000001-u", SettingValue.create("not a record"));

    Map<String, ArrivalFailureRecord> records = recorder.getRecords(NODE_ID);

    assertEquals(List.of(arrivalKey), List.copyOf(records.keySet()));
    assertTrue(errors().isEmpty());
  }

  @Test
  public void testARecordIsRemovedByItsKey() {
    String key = recorder.record(arrival());

    recorder.remove(key);

    verify(settingService).remove(Context.GLOBAL, ArrivalFailureRecorder.SCOPE, key);
  }

  /**
   * A restore's record keeps the folder the restore landed in, the nearest
   * kept ancestor and who restored the node from where in the trash, which
   * the retry reads; a record written before those fields existed reads them
   * as none. Mutants: the kept ancestor not written; the restorer not
   * written.
   */
  @Test
  public void testARestoreRecordIsReadBackWithItsLandingFolderAndKeptAncestor() {
    storeWrites();
    Map<String, List<String>> cameBack = new LinkedHashMap<>();
    cameBack.put("john", List.of("read", "add_node", "set_property", "remove"));
    ArrivalFailureRecord restore = ArrivalFailureRecord.restore(NODE_ID,
                                                                "collaboration",
                                                                "/Groups/spaces/sales",
                                                                cameBack,
                                                                "landing1",
                                                                "ancestor1",
                                                                RESTORER);
    String key = recorder.record(restore);
    stored.put("older:ARRIVAL:0000000000001-000000000001-u",
               SettingValue.create("{\"failureCase\":\"ARRIVAL\",\"nodeId\":\"older\",\"workspace\":\"collaboration\","
                   + "\"drive\":\"/Groups/spaces/sales\",\"destinationFolderId\":\"folder1\",\"accessList\":null,"
                   + "\"before\":null,\"broughtBack\":null}"));

    Map<String, ArrivalFailureRecord> records = recorder.getRecords();

    assertEquals(restore, records.get(key));
    assertEquals(ArrivalFailureCase.RESTORE, records.get(key).failureCase());
    assertEquals("landing1", records.get(key).destinationFolderId());
    assertEquals("ancestor1", records.get(key).keptAncestorId());
    assertEquals(RESTORER, records.get(key).toOrigin());
    assertNull(records.get("older:ARRIVAL:0000000000001-000000000001-u").keptAncestorId());
    assertTrue(errors().isEmpty());
  }

  /**
   * An arrival's record keeps who brought the node and the path it came from,
   * which the retry reads; one written before the record named them reads
   * back naming no user, whom the retry reads as reading nothing. Mutant: the
   * origin left out of the stored value.
   */
  @Test
  public void testAnArrivalRecordKeepsItsOriginAndAnOlderOneNamesNoUser() {
    storeWrites();
    String key = recorder.record(arrival());
    stored.put("older:ARRIVAL:0000000000001-000000000001-u",
               SettingValue.create("{\"failureCase\":\"ARRIVAL\",\"nodeId\":\"older\",\"workspace\":\"collaboration\","
                   + "\"drive\":\"/Groups/spaces/sales\",\"destinationFolderId\":\"folder1\",\"accessList\":null,"
                   + "\"before\":null,\"broughtBack\":null,\"keptAncestorId\":null}"));

    Map<String, ArrivalFailureRecord> records = recorder.getRecords();

    assertEquals(ORIGIN, records.get(key).toOrigin());
    assertEquals(ArrivalOrigin.recorded(null, null, null), records.get("older:ARRIVAL:0000000000001-000000000001-u").toOrigin());
    assertTrue(errors().isEmpty());
  }

  /**
   * A copy of a node whose read was checked when it was linked keeps that in
   * its record, which the retry merges from whoever copied it (D-42); any
   * other record, and one written before the field existed, reads it as
   * false. Mutants: the flag not written; the flag read as true when absent.
   */
  @Test
  public void testALinkedCopysRecordKeepsItsCheckedReadAndAnOlderOneReadsItAsNotChecked() {
    storeWrites();
    ArrivalOrigin linked = ArrivalOrigin.linked(null, "collaboration", "/Users/j___/jo___/joh___/john/Private/doc");
    String linkedKey = recorder.record(ArrivalFailureRecord.arrival(NODE_ID, "collaboration", "/Groups/spaces/sales", "folder1", null, linked));
    String plainKey = recorder.record(arrival());
    stored.put("older:ARRIVAL:0000000000001-000000000001-u",
               SettingValue.create("{\"failureCase\":\"ARRIVAL\",\"nodeId\":\"older\",\"workspace\":\"collaboration\","
                   + "\"drive\":\"/Groups/spaces/sales\",\"destinationFolderId\":\"folder1\",\"accessList\":null,"
                   + "\"before\":null,\"broughtBack\":null,\"keptAncestorId\":null,\"actorId\":\"john\","
                   + "\"sourceWorkspace\":\"collaboration\",\"sourcePath\":\"/doc\"}"));

    Map<String, ArrivalFailureRecord> records = recorder.getRecords();

    assertEquals(ArrivalOrigin.recorded(null, "collaboration", "/Users/j___/jo___/joh___/john/Private/doc", true),
                 records.get(linkedKey).toOrigin());
    assertFalse(records.get(plainKey).toOrigin().readChecked());
    assertFalse(records.get("older:ARRIVAL:0000000000001-000000000001-u").toOrigin().readChecked());
    assertTrue(errors().isEmpty());
  }

  /**
   * A restore that brought the node back to the drive it was deleted from
   * keeps that in its record, which the retry handles by 480367's rule alone
   * (EXO-95007); a restore into another drive, one written before the field
   * existed, and a record of another case read it as false. Mutants: the flag
   * not written; the flag read as true when absent; the flag read on a record
   * that is not a restore's.
   */
  @Test
  public void testARestoreToItsOwnDriveKeepsItInItsRecordAndAnOlderOneReadsItAsAnotherDrive() {
    storeWrites();
    String ownDriveKey = recorder.record(ArrivalFailureRecord.restore(NODE_ID,
                                                                      "collaboration",
                                                                      "/Groups/spaces/sales",
                                                                      null,
                                                                      "landing1",
                                                                      null,
                                                                      RESTORER,
                                                                      true));
    String otherDriveKey = recorder.record(ArrivalFailureRecord.restore(NODE_ID,
                                                                        "collaboration",
                                                                        "/Groups/spaces/sales",
                                                                        null,
                                                                        "landing1",
                                                                        null,
                                                                        RESTORER));
    stored.put("older:RESTORE:0000000000001-000000000001-u",
               SettingValue.create("{\"failureCase\":\"RESTORE\",\"nodeId\":\"older\",\"workspace\":\"collaboration\","
                   + "\"drive\":\"/Groups/spaces/sales\",\"destinationFolderId\":\"landing1\",\"accessList\":null,"
                   + "\"before\":null,\"broughtBack\":null,\"keptAncestorId\":null,\"actorId\":\"mary\","
                   + "\"sourceWorkspace\":\"collaboration\",\"sourcePath\":\"/Trash/doc\",\"readChecked\":null}"));
    stored.put("other:ARRIVAL:0000000000001-000000000002-u",
               SettingValue.create("{\"failureCase\":\"ARRIVAL\",\"nodeId\":\"other\",\"workspace\":\"collaboration\","
                   + "\"drive\":\"/Groups/spaces/sales\",\"destinationFolderId\":\"folder1\",\"ownDrive\":true}"));

    Map<String, ArrivalFailureRecord> records = recorder.getRecords();

    assertTrue(records.get(ownDriveKey).returnsToItsDrive());
    assertEquals(RESTORER, records.get(ownDriveKey).toOrigin());
    assertFalse(records.get(otherDriveKey).returnsToItsDrive());
    assertNull(records.get(otherDriveKey).ownDrive());
    assertFalse(records.get("older:RESTORE:0000000000001-000000000001-u").returnsToItsDrive());
    assertFalse(records.get("other:ARRIVAL:0000000000001-000000000002-u").returnsToItsDrive());
    assertTrue(errors().isEmpty());
  }

  @Test
  public void testAFailedWriteIsTriedOnceMoreWithTheSameKey() {
    doThrow(new IllegalStateException("UK_STG_SCOPE_01")).doNothing()
                                                          .when(settingService)
                                                          .set(any(), any(), anyString(), any());

    String key = recorder.record(arrival());

    ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
    verify(settingService, times(2)).set(eq(Context.GLOBAL), eq(ArrivalFailureRecorder.SCOPE), keys.capture(), any());
    assertEquals(List.of(key, key), keys.getAllValues());
    assertTrue(errors().isEmpty());
  }

  @Test
  public void testAWriteFailingTwiceIsLoggedAtErrorWithTheNodeId() {
    doThrow(new IllegalStateException("UK_STG_SCOPE_01")).when(settingService).set(any(), any(), anyString(), any());

    String key = recorder.record(arrival());

    assertNull(key);
    verify(settingService, times(2)).set(any(), any(), anyString(), any());
    assertEquals(1, errors().size());
    assertTrue(errors().get(0).getFormattedMessage().contains(NODE_ID));
  }

  private void storeWrites() {
    doAnswer(invocation -> stored.put(invocation.getArgument(2), invocation.getArgument(3))).when(settingService)
                                                                                         .set(any(), any(), anyString(), any());
    when(settingService.getSettingsByContextAndScope("GLOBAL", "GLOBAL", "APPLICATION", "DocumentArrivalFailures"))
                                                                                                             .thenAnswer(invocation -> new HashMap<>(stored));
  }

  private List<ILoggingEvent> errors() {
    return appender.list.stream().filter(event -> event.getLevel() == Level.ERROR).toList();
  }

  private static ArrivalFailureRecord arrival() {
    Map<String, List<String>> list = new LinkedHashMap<>();
    list.put("john", List.of("read", "add_node", "set_property", "remove"));
    list.put("*:/spaces/sales", List.of("read"));
    return ArrivalFailureRecord.arrival(NODE_ID, "collaboration", "/Groups/spaces/sales", "folder1", list, ORIGIN);
  }

  private static ArrivalFailureRecord versionRestore() {
    Map<String, List<String>> before = new LinkedHashMap<>();
    before.put("*:/spaces/sales", List.of("read", "add_node", "set_property", "remove"));
    Map<String, List<String>> broughtBack = new LinkedHashMap<>();
    broughtBack.put("john", List.of("read", "add_node", "set_property", "remove"));
    return ArrivalFailureRecord.versionRestore(NODE_ID, "collaboration", "/Groups/spaces/sales", before, broughtBack);
  }

}
