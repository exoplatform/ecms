/*
 * Copyright (C) 2003-2017 eXo Platform SAS.
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, see<http://www.gnu.org/licenses/>.
 */
package org.exoplatform.services.attachments.model;

import java.io.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.jcr.Node;
import javax.jcr.RepositoryException;

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream.UnicodeExtraFieldPolicy;
import org.apache.pdfbox.io.IOUtils;

import org.exoplatform.download.DownloadResource;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.wcm.core.NodeLocation;
import org.exoplatform.services.wcm.core.NodetypeConstant;
import org.exoplatform.social.core.space.model.Space;

/**
 * This class is used to generate a ZIP file containing multiple selected
 * JCR files.
 * The generated file is managed and exposed to end user via
 * the service org.exoplatform.web.handler.DownloadHandler
 */
public class ActivityFilesDownloadResource extends DownloadResource {
  private static final Log LOG = ExoLogger.getLogger(ActivityFilesDownloadResource.class);

  private static final String REST_CHANNEL = "REST";

  private NodeLocation[] nodeLocations;

  public ActivityFilesDownloadResource(NodeLocation[] nodelocations) {
    super(getMimetype(nodelocations));
    this.nodeLocations = nodelocations;
  }

  /**
   * Reads the files when the download is fetched, each decided again by
   * {@link DocumentSpaceGuard#getKeptInsideSpace} as
   * AttachmentService#getDownloadLocations decided it when the download was
   * asked for, since a space may keep its documents inside by then: one file
   * of such a space refuses the whole download before any file is read,
   * logged ACTION_REFUSED with the REST channel. A file the user no longer
   * reads is left out, as the POST leaves it out; a download built for one
   * file, or for an archive, keeps that form. The archive then reads the
   * nodes decided: a space that keeps its documents inside after this
   * decision, while the archive is built or the file is copied to the
   * answer, does not stop it. Portal's DownloadHandler writes the answer: a
   * served fetch carries its Cache-Control, private max-age=600,
   * s-maxage=120; an exception thrown here passes through it, so a refused
   * or failed fetch answers a 500 that the servlet container logs at ERROR,
   * besides the ACTION_REFUSED line.
   *
   * @throws IOException when a file lies in a space keeping its documents
   *           inside, the refusal being its cause, when a file's space
   *           cannot be read, or when the user reads none of the files any
   *           more
   */
  @Override
  public InputStream getInputStream() throws IOException {
    if (nodeLocations == null || nodeLocations.length == 0) {
      return null;
    }

    Node[] nodes = getDownloadedNodes();
    if (nodeLocations.length == 1) {
      Node node = nodes[0];
      try {
        if (node.isNodeType(NodetypeConstant.NT_FILE) && node.hasNode(NodetypeConstant.JCR_CONTENT)) {
          Node contentNode = node.getNode(NodetypeConstant.JCR_CONTENT);
          if (contentNode.hasProperty(NodetypeConstant.JCR_DATA)) {
            return contentNode.getProperty(NodetypeConstant.JCR_DATA).getStream();
          }
        }
      } catch (Exception e) {
        throw new IllegalStateException("Error getting inputstream of file content", e);
      }
      return null;
    } else {
      File resultFile = File.createTempFile("activity_files", ".zip");
      ZipArchiveOutputStream zipOutputStream = new ZipArchiveOutputStream(resultFile);
      try {
        zipOutputStream.setCreateUnicodeExtraFields(UnicodeExtraFieldPolicy.ALWAYS);
        zipOutputStream.setEncoding("UTF-8");
        for (Node node : nodes) {
          if (node.isNodeType(NodetypeConstant.NT_FILE) && node.hasNode(NodetypeConstant.JCR_CONTENT)) {
            Node contentNode = node.getNode(NodetypeConstant.JCR_CONTENT);
            if (contentNode.hasProperty(NodetypeConstant.JCR_DATA)) {
              String fileName = node.hasProperty(NodetypeConstant.EXO_NAME) ? node.getProperty(NodetypeConstant.EXO_NAME).getString() : node.getName();
              ZipArchiveEntry entry = new ZipArchiveEntry(fileName);
              zipOutputStream.putArchiveEntry(entry);
              InputStream inputStream = null;
              try {
                inputStream = contentNode.getProperty(NodetypeConstant.JCR_DATA).getStream();
                IOUtils.copy(inputStream, zipOutputStream);
              } finally {
                if (inputStream != null) {
                  inputStream.close();
                }
              }
              zipOutputStream.closeArchiveEntry();
            }
          }
        }
      } catch (Exception exp) {
        IOUtils.closeQuietly(zipOutputStream);
        resultFile.delete();
        LOG.error("An error occurred when generating the ZIP file", exp);
        throw new RuntimeException("An error occurred when generating the ZIP file", exp);
      } finally {
        IOUtils.closeQuietly(zipOutputStream);
      }
      return new FileInputStream(resultFile);
    }
  }

  /**
   * @return the guard deciding each file when the download is fetched
   */
  protected DocumentSpaceGuard getDocumentSpaceGuard() {
    return DocumentSpaceGuard.getInstance();
  }

  /**
   * @return the files the user still reads, through the current thread's user
   *         session, each decided by the guard, every space once
   * @throws IOException when a file lies in a space keeping its documents
   *           inside, when a file's space cannot be read, or when the user
   *           reads none of the files any more
   */
  private Node[] getDownloadedNodes() throws IOException {
    DocumentSpaceGuard guard = getDocumentSpaceGuard();
    Map<Long, Boolean> decided = new HashMap<>();
    List<Node> nodes = new ArrayList<>();
    for (NodeLocation nodeLocation : nodeLocations) {
      Node node = NodeLocation.getNodeByLocation(nodeLocation);
      if (node != null) {
        checkCanDownload(guard, node, decided);
        nodes.add(node);
      }
    }
    if (nodes.isEmpty()) {
      throw new IOException("None of the downloaded files is read any more");
    }
    return nodes.toArray(new Node[0]);
  }

  private void checkCanDownload(DocumentSpaceGuard guard, Node node, Map<Long, Boolean> decided) throws IOException {
    try {
      Space space = guard.getKeptInsideSpace(node, decided);
      if (space != null) {
        DocumentKeptInsideRefusedException refusal = guard.newDownloadRefusal(space, node, DocumentSpaceGuard.DOWNLOAD_ACTION);
        refusal.audit(getCurrentUserId(), REST_CHANNEL);
        throw new IOException("The download is refused: a file lies in a space keeping its documents inside", refusal);
      }
    } catch (RepositoryException e) {
      throw new IOException("Whether a downloaded file's space keeps its documents inside could not be read", e);
    }
  }

  private static String getCurrentUserId() {
    ConversationState state = ConversationState.getCurrent();
    return state == null ? null : state.getIdentity().getUserId();
  }

  private static String getMimetype(NodeLocation[] nodeLocations) {
    if (nodeLocations == null || nodeLocations.length == 0) {
      return null;
    }

    if (nodeLocations.length == 1) {
      NodeLocation nodeLocation = nodeLocations[0];
      Node node = NodeLocation.getNodeByLocation(nodeLocation);
      try {
        if (node.isNodeType(NodetypeConstant.NT_FILE) && node.hasNode(NodetypeConstant.JCR_CONTENT)) {
          Node contentNode = node.getNode(NodetypeConstant.JCR_CONTENT);
          if (contentNode.hasProperty(NodetypeConstant.JCR_MIMETYPE)) {
            return contentNode.getProperty(NodetypeConstant.JCR_MIMETYPE).getString();
          }
        }
      } catch (Exception e) {
        throw new IllegalStateException("Error getting mimetype of file", e);
      }
      return "application/octet-stream";
    } else {
      return "application/zip";
    }
  }
}
