/*
 * Copyright (C) 2021 eXo Platform SAS.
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
package org.exoplatform.services.attachments.dao;

import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.commons.persistence.impl.GenericDAOJPAImpl;
import org.exoplatform.services.attachments.model.AttachmentContextEntity;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.NoResultException;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.TypedQuery;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

public class AttachmentDAO extends GenericDAOJPAImpl<AttachmentContextEntity, Long> {

  private final EntityManagerService entityManagerService;

  /**
   * @param entityManagerService opens the entity managers of the operations
   *          that commit apart from their caller's transaction
   */
  public AttachmentDAO(EntityManagerService entityManagerService) {
    this.entityManagerService = entityManagerService;
  }

  public List<AttachmentContextEntity> getAttachmentContextByEntity(long entityId, String entityType) {
    TypedQuery<AttachmentContextEntity> query =
                             getEntityManager().createNamedQuery("AttachmentsContext.getAttachmentContextByEntity", AttachmentContextEntity.class);
    query.setParameter("entityId", entityId);
    query.setParameter("entityType", entityType);
    List<AttachmentContextEntity> resultList = query.getResultList();
    return resultList == null ? Collections.emptyList() : resultList;
  }

  public AttachmentContextEntity getAttachmentItemByEntity(long entityId, String entityType, String attachmentId) {
    TypedQuery<AttachmentContextEntity> query =
                                               getEntityManager().createNamedQuery("AttachmentsContext.getAttachmentItemByEntity",
                                                                                   AttachmentContextEntity.class);
    query.setParameter("entityId", entityId);
    query.setParameter("entityType", entityType);
    query.setParameter("attachmentId", attachmentId);
    try {
      return query.getSingleResult();
    } catch (NoResultException e) {
      return null;
    }
  }

  /**
   * Reads the links of an entity as they are committed, whatever the caller's
   * thread has already loaded.
   *
   * @param entityId the entity's identifier
   * @param entityType the entity's type, as stored
   * @return the links, detached
   */
  public List<AttachmentContextEntity> findCommittedLinks(long entityId, String entityType) {
    return inOwnTransaction(entityManager -> entityManager.createNamedQuery("AttachmentsContext.getAttachmentContextByEntity",
                                                                            AttachmentContextEntity.class)
                                                          .setParameter("entityId", entityId)
                                                          .setParameter("entityType", entityType)
                                                          .getResultList());
  }

  /**
   * Links a file to an entity in a transaction of its own. A link already
   * there, one another writer commits meanwhile included, is left as it is.
   *
   * @param entityId the entity's identifier
   * @param entityType the entity's type, as stored
   * @param attachmentId the file's identifier
   * @param attachedDate the date of the link, in epoch milliseconds
   */
  public void linkInOwnTransaction(long entityId, String entityType, String attachmentId, long attachedDate) {
    retryOnceLinked(entityId, entityType, attachmentId, entityManager -> {
      insertLink(entityManager, entityId, entityType, attachmentId, attachedDate);
      return true;
    });
  }

  /**
   * Removes the link of a file to an entity in a transaction of its own, if it
   * is there.
   *
   * @param entityId the entity's identifier
   * @param entityType the entity's type, as stored
   * @param attachmentId the file's identifier
   */
  public void unlinkInOwnTransaction(long entityId, String entityType, String attachmentId) {
    inOwnTransaction(entityManager -> deleteLinks(entityManager, entityId, entityType, List.of(attachmentId)));
  }

  /**
   * Puts a file in another's place on an entity, in one transaction of its own:
   * every link is written, or none.
   *
   * @param entityId the entity's identifier
   * @param entityType the entity's type, as stored
   * @param formerAttachmentId the identifier of the file replaced
   * @param attachmentId the identifier of the file that takes its place
   * @param shortcutIds the identifiers of the shortcuts whose links go with the
   *          former file's
   * @param attachedDate the date of the new link, in epoch milliseconds
   * @return false when the former link is gone, nothing being written
   */
  public boolean replaceInOwnTransaction(long entityId,
                                         String entityType,
                                         String formerAttachmentId,
                                         String attachmentId,
                                         Collection<String> shortcutIds,
                                         long attachedDate) {
    return retryOnceLinked(entityId, entityType, attachmentId, entityManager -> {
      if (deleteLinks(entityManager, entityId, entityType, List.of(formerAttachmentId)) == 0) {
        return false;
      }
      if (!shortcutIds.isEmpty()) {
        deleteLinks(entityManager, entityId, entityType, shortcutIds);
      }
      insertLink(entityManager, entityId, entityType, attachmentId, attachedDate);
      return true;
    });
  }

  private void insertLink(EntityManager entityManager,
                          long entityId,
                          String entityType,
                          String attachmentId,
                          long attachedDate) {
    if (isLinked(entityManager, entityId, entityType, attachmentId)) {
      return;
    }
    AttachmentContextEntity link = new AttachmentContextEntity();
    link.setEntityId(entityId);
    link.setEntityType(entityType);
    link.setAttachmentId(attachmentId);
    link.setAttachedDate(attachedDate);
    entityManager.persist(link);
  }

  private int deleteLinks(EntityManager entityManager, long entityId, String entityType, Collection<String> attachmentIds) {
    return entityManager.createNamedQuery("AttachmentsContext.deleteAttachmentItemsByEntity")
                        .setParameter("entityId", entityId)
                        .setParameter("entityType", entityType)
                        .setParameter("attachmentIds", attachmentIds)
                        .executeUpdate();
  }

  private boolean isLinked(EntityManager entityManager, long entityId, String entityType, String attachmentId) {
    return !entityManager.createNamedQuery("AttachmentsContext.getAttachmentItemByEntity", AttachmentContextEntity.class)
                         .setParameter("entityId", entityId)
                         .setParameter("entityType", entityType)
                         .setParameter("attachmentId", attachmentId)
                         .getResultList()
                         .isEmpty();
  }

  /**
   * Runs a write that adds a link and, when it fails while another writer has
   * committed that same link, runs it once more, which finds the link there.
   */
  private boolean retryOnceLinked(long entityId,
                                  String entityType,
                                  String attachmentId,
                                  Function<EntityManager, Boolean> write) {
    try {
      return inOwnTransaction(write);
    } catch (PersistenceException e) {
      if (!inOwnTransaction(entityManager -> isLinked(entityManager, entityId, entityType, attachmentId))) {
        throw e;
      }
      return inOwnTransaction(write);
    }
  }

  private <T> T inOwnTransaction(Function<EntityManager, T> work) {
    EntityManager entityManager = entityManagerService.getEntityManagerFactory().createEntityManager();
    try {
      EntityTransaction transaction = entityManager.getTransaction();
      transaction.begin();
      try {
        T result = work.apply(entityManager);
        transaction.commit();
        return result;
      } finally {
        if (transaction.isActive()) {
          transaction.rollback();
        }
      }
    } finally {
      entityManager.close();
    }
  }
}
