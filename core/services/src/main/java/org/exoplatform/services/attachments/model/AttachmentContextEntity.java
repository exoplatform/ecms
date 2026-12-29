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
package org.exoplatform.services.attachments.model;

import java.io.Serializable;

import io.meeds.common.persistence.PortableSequence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.NamedQuery;
import jakarta.persistence.Table;

@Entity(name = "AttachmentsContext")
@Table(name = "EXO_ATTACHMENTS_CONTEXT")
@NamedQuery(name = "AttachmentsContext.getAttachmentContextByEntity", query = "SELECT ac FROM AttachmentsContext ac "
    + "WHERE ac.entityId = :entityId AND ac.entityType = :entityType")
@NamedQuery(name = "AttachmentsContext.getAttachmentItemByEntity", query = "SELECT ac FROM AttachmentsContext ac "
    + "WHERE ac.entityId = :entityId AND ac.entityType = :entityType AND ac.attachmentId = :attachmentId")
@NamedQuery(name = "AttachmentsContext.deleteAttachmentItemsByEntity", query = "DELETE FROM AttachmentsContext ac "
    + "WHERE ac.entityId = :entityId AND ac.entityType = :entityType AND ac.attachmentId IN (:attachmentIds)")
public class AttachmentContextEntity implements Serializable {

  private static final long serialVersionUID = -6445215481619188461L;

  @Id
  @PortableSequence(name = "SEQ_ATTACHMENTS_CONTEXT_ID")
  @Column(name = "ATTACHMENTS_CONTEXT_ID")
  private Long              id;

  @Column(name = "ATTACHMENT_ID")
  private String            attachmentId;

  @Column(name = "ENTITY_ID")
  private Long              entityId;

  @Column(name = "ENTITY_TYPE")
  private String            entityType;

  @Column(name = "ATTACHED_DATE")
  private Long              attachedDate;

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public String getAttachmentId() {
    return attachmentId;
  }

  public void setAttachmentId(String attachmentId) {
    this.attachmentId = attachmentId;
  }

  public Long getEntityId() {
    return entityId;
  }

  public void setEntityId(Long entityId) {
    this.entityId = entityId;
  }

  public String getEntityType() {
    return entityType;
  }

  public void setEntityType(String entityType) {
    this.entityType = entityType;
  }

  public Long getAttachedDate() {
    return attachedDate;
  }

  public void setAttachedDate(Long attachedDate) {
    this.attachedDate = attachedDate;
  }
}
