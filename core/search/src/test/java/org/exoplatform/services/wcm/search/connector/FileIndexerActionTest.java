/*
 * Copyright (C) 2026 eXo Platform SAS.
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
package org.exoplatform.services.wcm.search.connector;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Iterator;
import java.util.List;

import javax.jcr.NodeIterator;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.commons.search.index.IndexingService;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.ext.action.InvocationContext;
import org.exoplatform.services.jcr.impl.core.NodeImpl;
import org.exoplatform.services.jcr.observation.ExtendedEvent;

/**
 * What the file indexing does when a file is moved: a file moved to the trash
 * leaves the file index, as a deleted one does, and a file moved out of the
 * trash is indexed again (EXO-93306).
 */
public class FileIndexerActionTest {

  private static final String         FILE_ID = "file-id";

  private MockedStatic<CommonsUtils>  commonsUtils;

  private IndexingService             indexingService;

  private TrashService                trashService;

  private FileIndexerAction           action;

  @Before
  public void setUp() {
    indexingService = mock(IndexingService.class);
    trashService = mock(TrashService.class);
    commonsUtils = mockStatic(CommonsUtils.class);
    commonsUtils.when(() -> CommonsUtils.getService(IndexingService.class)).thenReturn(indexingService);
    commonsUtils.when(() -> CommonsUtils.getService(TrashService.class)).thenReturn(trashService);
    action = new FileIndexerAction();
  }

  @After
  public void tearDown() {
    commonsUtils.close();
  }

  @Test
  public void aFileMovedToTheTrashLeavesTheIndex() throws Exception {
    NodeImpl file = file(FILE_ID);
    when(trashService.isInTrash(file)).thenReturn(true);

    action.execute(movedContext(file));

    verify(indexingService).unindex(FileindexingConnector.TYPE, FILE_ID);
    verify(indexingService, never()).reindex(anyString(), anyString());
  }

  @Test
  public void theFilesOfAFolderMovedToTheTrashLeaveTheIndex() throws Exception {
    NodeImpl nested = file("nested-id");
    NodeImpl folder = folder(nested);
    when(trashService.isInTrash(folder)).thenReturn(true);

    action.execute(movedContext(folder));

    verify(indexingService).unindex(FileindexingConnector.TYPE, "nested-id");
    verify(indexingService, never()).reindex(anyString(), anyString());
  }

  @Test
  public void aFileMovedOutOfTheTrashIsIndexedAgain() throws Exception {
    NodeImpl file = restoredFile(FILE_ID);

    action.execute(movedContext(file));

    verify(indexingService).index(FileindexingConnector.TYPE, FILE_ID);
    verify(indexingService, never()).reindex(anyString(), anyString());
    verify(indexingService, never()).unindex(anyString(), anyString());
  }

  @Test
  public void theFilesOfAFolderMovedOutOfTheTrashAreIndexedAgain() throws Exception {
    NodeImpl nested = file("nested-id");
    NodeImpl folder = folder(nested);
    when(folder.isNodeType(TrashService.EXO_RESTORE_LOCATION)).thenReturn(true);

    action.execute(movedContext(folder));

    verify(indexingService).index(FileindexingConnector.TYPE, "nested-id");
    verify(indexingService, never()).reindex(anyString(), anyString());
  }

  @Test
  public void aFileMovedElsewhereIsIndexedAgainAtItsNewPlace() throws Exception {
    NodeImpl file = file(FILE_ID);
    when(trashService.isInTrash(file)).thenReturn(false);

    action.execute(movedContext(file));

    verify(indexingService).reindex(FileindexingConnector.TYPE, FILE_ID);
    verify(indexingService, never()).index(anyString(), anyString());
    verify(indexingService, never()).unindex(anyString(), anyString());
  }

  /** A file moved out of the trash, which still holds the mixin that tells where it was. */
  private static NodeImpl restoredFile(String identifier) throws Exception {
    NodeImpl file = file(identifier);
    when(file.isNodeType(TrashService.EXO_RESTORE_LOCATION)).thenReturn(true);
    return file;
  }

  private static InvocationContext movedContext(NodeImpl node) {
    InvocationContext context = new InvocationContext();
    context.put(InvocationContext.EVENT, ExtendedEvent.NODE_MOVED);
    context.put(InvocationContext.CURRENT_ITEM, node);
    return context;
  }

  private static NodeImpl file(String identifier) throws Exception {
    NodeImpl file = mock(NodeImpl.class);
    when(file.getInternalIdentifier()).thenReturn(identifier);
    when(file.isNodeType("nt:file")).thenReturn(true);
    NodeIterator noChild = children();
    when(file.getNodes()).thenReturn(noChild);
    return file;
  }

  private static NodeImpl folder(NodeImpl... nodes) throws Exception {
    NodeImpl folder = mock(NodeImpl.class);
    when(folder.getInternalIdentifier()).thenReturn("folder-id");
    NodeIterator iterator = children(nodes);
    when(folder.getNodes()).thenReturn(iterator);
    return folder;
  }

  private static NodeIterator children(NodeImpl... nodes) {
    Iterator<NodeImpl> remaining = List.of(nodes).iterator();
    NodeIterator iterator = mock(NodeIterator.class);
    when(iterator.hasNext()).thenAnswer(invocation -> remaining.hasNext());
    when(iterator.nextNode()).thenAnswer(invocation -> remaining.next());
    return iterator;
  }
}
