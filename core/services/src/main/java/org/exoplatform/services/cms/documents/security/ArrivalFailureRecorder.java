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

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

import org.apache.commons.lang3.StringUtils;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Records the failures the retry finishes, in the global settings, under a
 * scope of their own. Each failure is a setting of its own, written once and
 * never updated, so that no write reads, changes and saves another's record,
 * on one server or several: its key starts with the node's id, then the case,
 * then a time-ordered unique stamp: the time in milliseconds, a sequence of
 * this server that orders the records written in one millisecond, and a
 * random unique part.
 */
public class ArrivalFailureRecorder {

  public static final String     SCOPE_NAME = "DocumentArrivalFailures";

  public static final Scope      SCOPE      = Scope.APPLICATION.id(SCOPE_NAME);

  private static final String    SEPARATOR  = ":";

  private static final Log       LOG        = ExoLogger.getLogger(ArrivalFailureRecorder.class);

  private static final JsonMapper JSON      = JsonMapper.builder().build();

  private static final AtomicLong SEQUENCE  = new AtomicLong();

  private final SettingService   settingService;

  public ArrivalFailureRecorder(SettingService settingService) {
    this.settingService = settingService;
  }

  /**
   * @return a recorder over the platform's settings
   */
  public static ArrivalFailureRecorder getInstance() {
    return new ArrivalFailureRecorder(CommonsUtils.getService(SettingService.class));
  }

  /**
   * Writes a failure as a setting of its own. The scope's row is created by
   * its first record, and two first records may race on it: a write that
   * fails is tried once more, then logged at ERROR with the node's id.
   *
   * @param failure the failure
   * @return the record's key, or null when it could not be written
   */
  public String record(ArrivalFailureRecord failure) {
    String key = newKey(failure.nodeId(), failure.failureCase());
    SettingValue<String> value = SettingValue.create(JSON.writeValueAsString(failure));
    try {
      settingService.set(Context.GLOBAL, SCOPE, key, value);
      return key;
    } catch (RuntimeException e) {
      LOG.debug("Failure of node {} not recorded at the first attempt, trying again", failure.nodeId(), e);
    }
    try {
      settingService.set(Context.GLOBAL, SCOPE, key, value);
      return key;
    } catch (RuntimeException e) {
      LOG.error("Failure of node {} ({}) could not be recorded for the retry", failure.nodeId(), failure.failureCase(), e);
      return null;
    }
  }

  /**
   * Reads every recorded failure. A value that is not a record is logged and
   * left out, never removed.
   *
   * @return the records by key, each node's records in the order of their
   *         stamps, whatever their cases
   */
  public Map<String, ArrivalFailureRecord> getRecords() {
    return read(key -> true);
  }

  /**
   * Reads, from the settings store at each call, the records of one node.
   * Only that node's values are parsed: another node's value that is not a
   * record is neither parsed nor logged.
   *
   * @param nodeId the node's id
   * @return the node's records by key, in the order of their stamps,
   *         whatever their cases
   */
  public Map<String, ArrivalFailureRecord> getRecords(String nodeId) {
    return read(key -> getNodeId(key).equals(nodeId));
  }

  /**
   * Removes one record, once the failure it holds is handled.
   *
   * @param key the record's key
   */
  public void remove(String key) {
    settingService.remove(Context.GLOBAL, SCOPE, key);
  }

  /**
   * @param key a record's key
   * @return the id of the node the record is about
   */
  public static String getNodeId(String key) {
    return StringUtils.substringBefore(key, SEPARATOR);
  }

  /**
   * @param key a record's key
   * @return the record's stamp, which orders the failures of a node in time;
   *         the key's own order does not, the case coming before the stamp
   */
  public static String getStamp(String key) {
    return StringUtils.substringAfter(StringUtils.substringAfter(key, SEPARATOR), SEPARATOR);
  }

  private Map<String, ArrivalFailureRecord> read(Predicate<String> selected) {
    @SuppressWarnings("rawtypes")
    Map<String, SettingValue> settings = settingService.getSettingsByContextAndScope(Context.GLOBAL.getName(),
                                                                                      Context.GLOBAL.getId(),
                                                                                      SCOPE.getName(),
                                                                                      SCOPE.getId());
    Map<String, ArrivalFailureRecord> records = new LinkedHashMap<>();
    if (settings == null) {
      return records;
    }
    settings.keySet()
            .stream()
            .filter(selected)
            .sorted(Comparator.comparing(ArrivalFailureRecorder::getNodeId).thenComparing(ArrivalFailureRecorder::getStamp))
            .forEach(key -> {
      Object value = settings.get(key) == null ? null : settings.get(key).getValue();
      try {
        records.put(key, JSON.readValue(String.valueOf(value), ArrivalFailureRecord.class));
      } catch (JacksonException e) {
        LOG.error("Recorded failure {} is not readable and is left as it is", key, e);
      }
    });
    return records;
  }

  private static String newKey(String nodeId, ArrivalFailureCase failureCase) {
    return nodeId + SEPARATOR + failureCase.name() + SEPARATOR
        + String.format("%013d-%012d-%s", System.currentTimeMillis(), SEQUENCE.incrementAndGet(), UUID.randomUUID());
  }

}
