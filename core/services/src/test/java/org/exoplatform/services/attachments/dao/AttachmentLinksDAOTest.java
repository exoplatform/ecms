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
package org.exoplatform.services.attachments.dao;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.hibernate.jpa.HibernatePersistenceConfiguration;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.commons.persistence.impl.EntityManagerHolder;
import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.services.attachments.model.AttachmentContextEntity;
import org.exoplatform.services.attachments.model.AttachmentLink;
import org.exoplatform.services.attachments.storage.AttachmentStorage;
import org.exoplatform.services.attachments.storage.AttachmentStorageImpl;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceException;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

/**
 * Runs the link writes that commit apart from their caller through Hibernate,
 * over the schema the changelog creates, on HSQLDB.
 */
public class AttachmentLinksDAOTest {

  private static final String  CHANGELOG = "changelog/attachments-context-rdbms.db.changelog.xml";

  private static final String  USER      = "SA";

  private static final String  PASSWORD  = "";

  private static final long    TASK_ID   = 5L;

  private static final String  TASK      = "task";

  private Connection           connection;

  private EntityManagerFactory entityManagerFactory;

  private AttachmentStorage    attachmentStorage;

  @Before
  public void openDatabase() throws Exception {
    String url = "jdbc:hsqldb:mem:attachment-links-" + System.nanoTime() + ";hsqldb.tx=mvcc";
    connection = DriverManager.getConnection(url, USER, PASSWORD);
    new Liquibase(CHANGELOG,
                  new ClassLoaderResourceAccessor(),
                  DatabaseFactory.getInstance()
                                 .findCorrectDatabaseImplementation(new JdbcConnection(connection))).update(new Contexts(),
                                                                                                            new LabelExpression());
    entityManagerFactory = new HibernatePersistenceConfiguration("attachment-links-test").managedClass(AttachmentContextEntity.class)
                                                                                         .property("jakarta.persistence.jdbc.url", url)
                                                                                         .property("jakarta.persistence.jdbc.user", USER)
                                                                                         .property("jakarta.persistence.jdbc.password",
                                                                                                   PASSWORD)
                                                                                         .property("hibernate.hbm2ddl.auto", "none")
                                                                                         .createEntityManagerFactory();
    EntityManagerService entityManagerService = mock(EntityManagerService.class);
    when(entityManagerService.getEntityManagerFactory()).thenReturn(entityManagerFactory);
    attachmentStorage = new AttachmentStorageImpl(new AttachmentDAO(entityManagerService), null, null, null, null);
  }

  @After
  public void closeDatabase() throws Exception {
    entityManagerFactory.close();
    connection.close();
  }

  /**
   * A link gets its date and the type's stored case, a second one of the same
   * file changes nothing, and removing a link leaves the entity's others and
   * the other entities' alone; a removed one may be removed again. Mutation:
   * drop the date, the check of an existing link, or a condition of the
   * deletion, and this test fails.
   */
  @Test
  public void aLinkIsWrittenOnceAndRemovedAlone() {
    long before = System.currentTimeMillis();
    attachmentStorage.addEntityLink(TASK_ID, TASK, "file");
    long date = date("file");
    assertTrue(date >= before && date <= System.currentTimeMillis());
    setDate("file", 1);
    attachmentStorage.addEntityLink(TASK_ID, "TASK", "file");
    assertEquals("the link already there keeps its date", 1, date("file"));

    attachmentStorage.addEntityLink(TASK_ID, TASK, "newest");
    attachmentStorage.addEntityLink(TASK_ID, "workdraft", "file");
    attachmentStorage.addEntityLink(6, TASK, "file");
    assertEquals("the newest first", List.of("newest", "file"), files(TASK_ID, TASK));
    assertEquals("TASK", attachmentStorage.getEntityLinks(TASK_ID, TASK).get(0).entityType());

    attachmentStorage.removeEntityLink(TASK_ID, "Task", "file");
    attachmentStorage.removeEntityLink(TASK_ID, "Task", "file");
    assertEquals(List.of("newest"), files(TASK_ID, TASK));
    assertEquals(List.of("file"), files(TASK_ID, "workdraft"));
    assertEquals(List.of("file"), files(6, TASK));
  }

  /**
   * A file takes another's place with the links of its shortcuts, and nothing
   * is written once the former link is gone. Mutation: ignore the count of the
   * former link's deletion, or keep the shortcuts' links, and this test fails.
   */
  @Test
  public void aFileTakesAnothersPlace() {
    link("former", "shortcut", "other");

    assertTrue(attachmentStorage.replaceEntityLink(TASK_ID, TASK, "former", "copy", List.of("shortcut")));
    assertEquals(List.of("copy", "other"), files(TASK_ID, TASK).stream().sorted().toList());

    assertFalse(attachmentStorage.replaceEntityLink(TASK_ID, TASK, "former", "second", List.of("other")));
    assertEquals(List.of("copy", "other"), files(TASK_ID, TASK).stream().sorted().toList());

    assertTrue("a file already linked keeps its link", attachmentStorage.replaceEntityLink(TASK_ID, TASK, "copy", "other", List.of()));
    assertEquals(List.of("other"), files(TASK_ID, TASK));
  }

  /**
   * A replacement whose last write fails leaves every former link. Mutation:
   * commit the deletions apart from the new link and this test fails.
   */
  @Test
  public void aReplacementThatFailsWritesNothing() {
    link("former", "shortcut");
    String tooLong = "x".repeat(201);
    List<String> shortcuts = List.of("shortcut");

    assertThrows(PersistenceException.class,
                 () -> attachmentStorage.replaceEntityLink(TASK_ID, TASK, "former", tooLong, shortcuts));

    assertEquals(List.of("former", "shortcut"), files(TASK_ID, TASK).stream().sorted().toList());
  }

  /**
   * Two writers that link the same file at once both succeed, and leave one
   * link. Mutation: let the duplicate key escape and this test fails.
   */
  @Test
  public void twoWritersOfOneLinkBothSucceed() throws Exception {
    EntityManager other = entityManagerFactory.createEntityManager();
    try {
      other.getTransaction().begin();
      AttachmentContextEntity uncommitted = new AttachmentContextEntity();
      uncommitted.setEntityId(TASK_ID);
      uncommitted.setEntityType("TASK");
      uncommitted.setAttachmentId("file");
      other.persist(uncommitted);
      other.flush();
      CompletableFuture<Void> second = CompletableFuture.runAsync(() -> attachmentStorage.addEntityLink(TASK_ID, TASK, "file"));
      assertThrows(java.util.concurrent.TimeoutException.class, () -> second.get(500, TimeUnit.MILLISECONDS));
      other.getTransaction().commit();
      second.get(10, TimeUnit.SECONDS);
    } finally {
      other.close();
    }
    assertEquals(List.of("file"), files(TASK_ID, TASK));
  }

  /**
   * A link written while the caller has a transaction open stays when that
   * transaction rolls back, and a read sees what others committed since the
   * caller's own read. Mutation: join the caller's entity manager and this test
   * fails.
   */
  @Test
  public void theLinksDontFollowTheCallersTransaction() {
    EntityManager caller = entityManagerFactory.createEntityManager();
    try (MockedStatic<EntityManagerHolder> holder = mockStatic(EntityManagerHolder.class)) {
      holder.when(EntityManagerHolder::get).thenReturn(caller);
      caller.getTransaction().begin();
      attachmentStorage.addEntityLink(TASK_ID, TASK, "file");
      caller.getTransaction().rollback();
      assertEquals(List.of("file"), files(TASK_ID, TASK));
    } finally {
      caller.close();
    }
  }

  private void link(String... attachmentIds) {
    for (String attachmentId : attachmentIds) {
      attachmentStorage.addEntityLink(TASK_ID, TASK, attachmentId);
    }
  }

  private List<String> files(long entityId, String entityType) {
    return attachmentStorage.getEntityLinks(entityId, entityType).stream().map(AttachmentLink::attachmentId).toList();
  }

  private long date(String attachmentId) {
    try (Statement statement = connection.createStatement();
        var rows = statement.executeQuery("SELECT ATTACHED_DATE FROM EXO_ATTACHMENTS_CONTEXT WHERE ENTITY_ID = 5"
            + " AND ENTITY_TYPE = 'TASK' AND ATTACHMENT_ID = '" + attachmentId + "'")) {
      rows.next();
      long date = rows.getLong(1);
      connection.commit();
      return date;
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  private void setDate(String attachmentId, long date) {
    try (Statement statement = connection.createStatement()) {
      statement.executeUpdate("UPDATE EXO_ATTACHMENTS_CONTEXT SET ATTACHED_DATE = " + date + " WHERE ATTACHMENT_ID = '" + attachmentId
          + "'");
      connection.commit();
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

}
