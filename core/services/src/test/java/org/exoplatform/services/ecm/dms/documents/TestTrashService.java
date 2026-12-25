package org.exoplatform.services.ecm.dms.documents;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.Map;

import javax.jcr.Node;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.Value;

import org.mockito.InOrder;

import org.exoplatform.container.configuration.ConfigurationManager;
import org.exoplatform.container.xml.ComponentPlugin;
import org.exoplatform.container.xml.ExternalComponentPlugins;
import org.exoplatform.container.xml.PropertiesParam;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.RecycleBinDriveMark;
import org.exoplatform.services.cms.link.LinkManager;
import org.exoplatform.services.cms.relations.RelationsService;
import org.exoplatform.services.jcr.access.PermissionType;
import org.exoplatform.services.jcr.core.ExtendedNode;
import org.exoplatform.services.scheduler.JobSchedulerService;
import org.exoplatform.services.wcm.BaseWCMTestCase;
import org.exoplatform.wcm.ext.component.document.service.IShareDocumentService;

public class TestTrashService extends BaseWCMTestCase {

  public static final String TRASH_CLEANER           = "TrashCleaner";

  public static final String TRASH_CLEANER_JOB_CLASS = "org.exoplatform.services.cms.documents.job.TrashCleanerJob";

  public static final String EXO_RESTORE_LOCATION = "exo:restoreLocation";

  public static final String RESTORE_PATH         = "exo:restorePath";

  public static final String RESTORE_WORKSPACE    = "exo:restoreWorkspace";

  public static final String MIX_REFERENCEABLE    = "mix:referenceable";

  private TrashService trashService;

  public void setUp() throws Exception {
    super.setUp();
    sessionProvider = sessionProviderService_.getSystemSessionProvider(null);
    trashService = container.getComponentInstanceOfType(TrashService.class);
    applySystemSession();
  }
  
  public void tearDown() throws Exception {
    session.logout();
    super.tearDown();
  }

  /**
   * test method moveToTrash when node workspace and trash workspace are the same
   * input:     /TestNode/node0
   *         /TestNode/node1
   *         /TestNode/node2
   * tested action: move these 3 nodes to /TrashNode/
   * expectedValue : 0 (number of nodes remain in /TestNode/ )
   *            3 (number of nodes in /TrashNode/)
   *
   * @throws Exception
   */
  public void testMoveToTrashSameWorkspace() throws Exception {
    Node trashNode = addNewNode("Trash");    
    Node testNode = addNewNode("TestNode");
   
    Node node0 = testNode.addNode("node0");
    Node node1 = testNode.addNode("node1");
    Node node2 = testNode.addNode("node2");
    //Add mix:referenceable into node to coverage code for the case relate to the SEO Service
    node0.addMixin(MIX_REFERENCEABLE);
    node1.addMixin(MIX_REFERENCEABLE);
    node2.addMixin(MIX_REFERENCEABLE);    
    session.save();
    trashService.moveToTrash(node0, sessionProvider, 0);
    trashService.moveToTrash(node1, sessionProvider, 0);
    trashService.moveToTrash(node2, sessionProvider, 0);
    session.save();
    
    long testNodeChild = testNode.getNodes().getSize();
    long trashNodeChild = trashService.getTrashHomeNode().getNodes().getSize();
    assertEquals("testMoveToTrashSameWorkspace failed!", 0, testNodeChild);
    assertEquals("testMoveToTrashSameWorkspace failed 2 !", 3, trashNodeChild);

    trashNode.remove();    
    testNode.remove();
    session.save();
  }

  /**
   * test method moveToTrash when node workspace and trash workspace are different
   * input:     /TestNode/node0
   *         /TestNode/node1
   * tested action: move these 2 nodes to /TrashNode/
   * expectedValue : 0 (number of nodes remain in /TestNode/ )
   *            2 (number of nodes in /TrashNode/)
   *
   * @throws Exception
   */
  public void testMoveToTrashDifferentWorkspaces() throws Exception {
    Node rootNode = session.getRootNode();    
    Node tagsNode = rootNode.addNode("tags");
    
    Node trashNode = addNewNode("Trash");
    
    Session session2 = sessionProvider.getSession(DMSSYSTEM_WS, repository);    
    Node rootNode2 = session2.getRootNode();    
    Node testNode = rootNode2.addNode("TestNode");    
    Node node0 = testNode.addNode("node0");    
    Node node1 = testNode.addNode("node1");
    node0.addMixin(MIX_REFERENCEABLE);
    node1.addMixin(MIX_REFERENCEABLE);
    // The clone into the trash's workspace reads the saved nodes.
    session2.save();

    trashService.moveToTrash(node0, sessionProvider, 0);
    trashService.moveToTrash(node1, sessionProvider, 0);

    assertEquals("testMoveToTrashDifferentWorkspace failed!", 0, testNode.getNodes().getSize());
    assertEquals("testMoveToTrashDefferentWorkspace failed 2 !", 2, trashService.getTrashHomeNode().getNodes().getSize());

    trashNode.remove();
    testNode.remove();
    tagsNode.remove();
    session.save();
    session2.save();
  }

  /**
   * test method restoreFromTrash when node workspace and trash workspace are the same
   * input:     /TrashNode/node0
   *         /TrashNode/node1
   *         /TrashNode/node2
   *         /TrashNode/node3
   * tested action: restore these 4 nodes from /TrashNode/ to /TestNode
   * expectedValue : 0 (number of nodes remain in /TrashNode/ )
   *            4 (number of nodes in /TestNode/)
   *
   * @throws Exception
   */
  public void testRestoreFromTrashSameWorkspace() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node testNode = addNewNode("TestNode");

    Node node0 = testNode.addNode("node0");
    Node node1 = testNode.addNode("node1");
    Node node2 = testNode.addNode("node2");
    Node node3 = testNode.addNode("node3");
    session.save();
    trashService.moveToTrash(node0, sessionProvider, 0);
    trashService.moveToTrash(node1, sessionProvider, 0);
    trashService.moveToTrash(node2, sessionProvider, 0);
    trashService.moveToTrash(node3, sessionProvider, 0);
    session.save();
    session.refresh(false);

    assertEquals(0, testNode.getNodes().getSize());
    assertEquals(4, trashNode.getNodes().getSize());

    trashService.restoreFromTrash(trashNode.getNode("node0").getPath(), sessionProvider);
    trashService.restoreFromTrash(trashNode.getNode("node1").getPath(), sessionProvider);
    trashService.restoreFromTrash(trashNode.getNode("node2").getPath(), sessionProvider);
    trashService.restoreFromTrash(trashNode.getNode("node3").getPath(), sessionProvider);

    session.save();
    session.refresh(false);
    long testNodeChild =  testNode.getNodes().getSize();
    long trashNodeChild =  trashNode.getNodes().getSize();
    assertEquals("testRestoreFromTrashSameWorkspace failed 3!", 4, testNodeChild);
    assertEquals("testRestoreFromTrashSameWorkspace failed 4 !", 0, trashNodeChild);

    trashNode.remove();
    testNode.remove();
    session.save();
  }

  /**
   * A node of the trash workspace goes back through the Recycle Bin's drive
   * mark when one is registered, which tells the move listener whether the
   * node is back in the drive it was deleted from, then loses the mark once
   * it is back; with none, the plain move of
   * {@link #testRestoreFromTrashSameWorkspace()}. Mutants: the plain move with
   * a mark registered; the mark left on.
   */
  public void testARestoreMovesTheNodeBackThroughTheDriveMarkWhenOneIsRegistered() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node testNode = addNewNode("TestNode");
    testNode.addNode("node0");
    session.save();
    trashService.moveToTrash(testNode.getNode("node0"), sessionProvider, 0);
    session.refresh(false);
    String trashedPath = trashNode.getNode("node0").getPath();
    RecycleBinDriveMark driveMark = mock(RecycleBinDriveMark.class);
    doAnswer(invocation -> {
      Session moveSession = invocation.getArgument(0);
      moveSession.getWorkspace().move(invocation.getArgument(1), invocation.getArgument(2));
      return null;
    }).when(driveMark).moveBack(any(Session.class), anyString(), anyString());
    container.registerComponentInstance(RecycleBinDriveMark.class, driveMark);
    try {
      trashService.restoreFromTrash(trashedPath, sessionProvider);
    } finally {
      container.unregisterComponent(RecycleBinDriveMark.class);
    }

    String restoredPath = testNode.getPath() + "/node0";
    InOrder inOrder = inOrder(driveMark);
    inOrder.verify(driveMark).moveBack(any(Session.class), eq(trashedPath), eq(restoredPath));
    inOrder.verify(driveMark).unmark(argThat(node -> pathOf(node).equals(restoredPath)));
    session.refresh(false);
    assertTrue(testNode.hasNode("node0"));
    assertFalse(trashNode.hasNode("node0"));
    trashNode.remove();
    testNode.remove();
    session.save();
  }

  /**
   * A node that is not referenceable, cloned back to another workspace than
   * the trash's, has another id there: the trash's restore still gives it
   * back the access it kept, read on the clone (481664). Mutant: the id read
   * before the clone (nothing given back).
   */
  public void testANodeClonedBackToAnotherWorkspaceIsGivenTheAccessItKept() throws Exception {
    Node trashNode = addNewNode("Trash");
    Session session2 = sessionProvider.getSession(DMSSYSTEM_WS, repository);
    Node testNode = session2.getRootNode().addNode("TestNode");
    Node folder = testNode.addNode("folder");
    folder.addMixin("exo:privilegeable");
    ((ExtendedNode) folder).setPermissions(Map.of("*:/platform/administrators", PermissionType.ALL));
    session2.save();
    trashService.moveToTrash(folder, sessionProvider, 0);
    // The move to a trash of another workspace removes the node in its own session.
    session2.save();
    session.refresh(false);
    Node trashed = trashNode.getNode("folder");
    assertFalse(trashed.isNodeType(MIX_REFERENCEABLE));
    trashService.keepReadAccess(trashed, "any");
    session.save();

    trashService.restoreFromTrash(trashed.getPath(), sessionProvider);

    Session saved = repository.getSystemSession(DMSSYSTEM_WS);
    try {
      Node restored = (Node) saved.getItem("/TestNode/folder");
      assertTrue(reads(restored, "any"));
      assertFalse(restored.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    } finally {
      saved.logout();
    }
    trashNode.remove();
    session.save();
    session2.refresh(false);
    session2.getRootNode().getNode("TestNode").remove();
    session2.save();
  }

  /**
   * A node cloned back to a folder that took a node of its name meanwhile lands
   * beside it as the next same-name sibling: the access it kept is given back to
   * the clone, not to the node already there. Mutant: the id read at the restore
   * path (the node already there; the clone keeps its access withdrawn).
   */
  public void testANodeClonedBackBesideANodeOfItsNameIsGivenTheAccessItKept() throws Exception {
    Node trashNode = addNewNode("Trash");
    Session session2 = sessionProvider.getSession(DMSSYSTEM_WS, repository);
    Node testNode = session2.getRootNode().addNode("SameNameFolder");
    Node folder = testNode.addNode("folder");
    folder.addMixin("exo:privilegeable");
    ((ExtendedNode) folder).setPermissions(Map.of("*:/platform/administrators", PermissionType.ALL));
    session2.save();
    trashService.moveToTrash(folder, sessionProvider, 0);
    session2.save();
    testNode.addNode("folder");
    session2.save();
    session.refresh(false);
    Node trashed = trashNode.getNode("folder");
    trashService.keepReadAccess(trashed, "any");
    session.save();

    trashService.restoreFromTrash(trashed.getPath(), sessionProvider);

    Session saved = repository.getSystemSession(DMSSYSTEM_WS);
    try {
      Node clone = (Node) saved.getItem("/SameNameFolder/folder[2]");
      assertTrue(clone.isNodeType("exo:privilegeable"));
      assertTrue(reads(clone, "any"));
      assertFalse(clone.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    } finally {
      saved.logout();
    }
    trashNode.remove();
    session.save();
    session2.refresh(false);
    session2.getRootNode().getNode("SameNameFolder").remove();
    session2.save();
  }

  /**
   * The trash's own restore gives back the all-users read access the document
   * kept in the trash, as the Recycle Bin's restore does (481664). Mutant: the
   * restore not giving it back (everyone's read stays withdrawn).
   */
  public void testTheTrashsOwnRestoreGivesBackTheAccessTheDocumentKept() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node testNode = addClosedFolder("TestNode");
    Node document = addVersionedFile(testNode, "document");
    trashService.moveToTrash(document, sessionProvider, 0);
    session.refresh(false);
    Node trashed = trashNode.getNode("document");
    trashService.keepReadAccess(trashed, "any");
    session.save();
    assertFalse(reads(trashed, "any"));

    trashService.restoreFromTrash(trashed.getPath(), sessionProvider);

    Session saved = repository.getSystemSession(COLLABORATION_WS);
    try {
      Node restored = (Node) saved.getItem(testNode.getPath() + "/document");
      assertTrue(reads(restored, "any"));
      assertFalse(restored.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    } finally {
      saved.logout();
    }
    trashNode.remove();
    testNode.remove();
    session.save();
  }

  /**
   * test method restoreFromTrash when node workspace and trash workspace are different
   * input:     /TrashNode/node0
   *         /TrashNode/node1
   *         /TrashNode/node2
   *         /TrashNode/node3
   *           /TrashNode/node4
   * tested action: restore these 4 nodes from /TrashNode/ to /TestNode
   * expectedValue : 1 (number of nodes remain in /TrashNode/ )
   *            4 (number of nodes in /TestNode/)
   *
   * @throws Exception
   */
  public void testRestoreFromTrashDifferentWorkspaces() throws Exception {
    Node trashNode = addNewNode("Trash");
    
    Session session2 = sessionProvider.getSession(DMSSYSTEM_WS, repository);
    Node rootNode2 = session2.getRootNode();
    Node testNode = rootNode2.addNode("TestNode");

    Node node0 = testNode.addNode("node0");
    Node node1 = testNode.addNode("node1");
    Node node2 = testNode.addNode("node2");
    Node node3 = testNode.addNode("node3");
    Node node4 = testNode.addNode("node4");
    node0.addMixin(MIX_REFERENCEABLE);
    node1.addMixin(MIX_REFERENCEABLE);
    node2.addMixin(MIX_REFERENCEABLE);
    node3.addMixin(MIX_REFERENCEABLE);
    node4.addMixin(MIX_REFERENCEABLE);

    session.save();
    session2.save();
    trashService.moveToTrash(node0, sessionProvider, 0);
    trashService.moveToTrash(node1, sessionProvider, 0);
    trashService.moveToTrash(node2, sessionProvider, 0);
    trashService.moveToTrash(node3, sessionProvider, 0);
    trashService.moveToTrash(node4, sessionProvider, 0);
    session.save();
    session2.save();
    
    trashService.restoreFromTrash(trashNode.getPath() + "/node0", sessionProvider);
    trashService.restoreFromTrash(trashNode.getPath() + "/node1", sessionProvider);
    trashService.restoreFromTrash(trashNode.getPath() + "/node2", sessionProvider);
    trashService.restoreFromTrash(trashNode.getPath() + "/node3", sessionProvider);

    session.save();
    session2.save();
    long testNodeChild =  testNode.getNodes().getSize();
    long trashNodeChild =  trashNode.getNodes().getSize();
    assertEquals("testRestoreFromTrashDifferentWorkspace failed 3!", 4, testNodeChild);
    assertEquals("testRestoreFromTrashDifferentWorkspace failed 4 !", 1, trashNodeChild);

    trashNode.remove();
    testNode.remove();
    session.save();
    session2.save();
  }

  /**
   * test method getAllNodeInTrash
   * input:     /TrashNode/node0
   *         /TrashNode/node0/node1
   *         /TrashNode/node2
   *         /TrashNode/node2/node5
   *           /TrashNode/node4
   * tested action: restore these nodes from /TrashNode/ to /TestNode
   * expectedValue : 0 (number of nodes remain in /TrashNode/)
   *            3 (number of nodes in /TestNode/, node0, node2 and node4)
   *
   * @throws Exception
   */
  public void testGetAllNodeInTrash() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node testNode = addNewNode("TestNode");

    Node node0 = testNode.addNode("node0");
    node0.addNode("node1");
    Node node2 = testNode.addNode("node2");
    node2.addNode("node5");
    Node node4 = testNode.addNode("node4");

    session.save();
    session.save();

    trashService.moveToTrash(node0, sessionProvider, 0);
    trashService.moveToTrash(node2, sessionProvider, 0);
    trashService.moveToTrash(node4, sessionProvider, 0);

    int count =
      trashService.getAllNodeInTrash(sessionProvider).size();

    session.save();
    session.save();
    assertEquals("testGetAllNodeInTrash failed!", 3, count);
    trashNode.remove();
    testNode.remove();
    session.save();
  }

  /**
   * test method getAllNodeInTrashByUser
   * input:     /TrashNode/node0
   *         /TrashNode/node0/node1
   *         /TrashNode/node2
   *         /TrashNode/node2/node5
   * tested action: restore these nodes from /TrashNode/ to /TestNode
   * expectedValue : 0 (number of nodes remain in /TrashNode/)
   *            2 (number of nodes in /TestNode/, node0 and node2)
   *
   * @throws Exception
   */
  public void testGetAllNodeInTrashByUser() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node testNode = addNewNode("TestNode");

    Node node0 = testNode.addNode("node0");
    node0.addNode("node1");
    Node node2 = testNode.addNode("node2");
    node2.addNode("node5");

    session.save();

    trashService.moveToTrash(node0, sessionProvider, 0);
    trashService.moveToTrash(node2, sessionProvider);

    session.save();

    trashNode.remove();
    testNode.remove();
    session.save();
  }

  /**
   * test method isInTrash()
   * input:     /TestNode/node1
   *        /TestNode/node2
   *        /TestNode/node3
   * test action: move two nodes, node1 and node2, to /Trash/
   * expectedValue: node1 and node2 is in trash, <code>isInTrash()</code> return <code>true</code>.
   * And node3 is NOT in trash, <code>isInTrash()</code> return <code>false</code>
   * @throws Exception
   */
  public void testIsInTrash1() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node testNode = addNewNode("TestNode");
    Node node1 = testNode.addNode("node1");
    Node node2 = testNode.addNode("node2");
    testNode.addNode("node3");

    session.save();

    trashService.moveToTrash(node1, sessionProvider, 0);
    trashService.moveToTrash(node2, sessionProvider, 0);

    session.save();

    assertEquals(true, trashService.isInTrash(trashNode.getNode("node1")));
    assertEquals(true, trashService.isInTrash(trashNode.getNode("node2")));
    assertEquals(false, trashService.isInTrash(testNode.getNode("node3")));

    trashNode.remove();
    testNode.remove();
    session.save();
  }
  /**
   * test method testRemoveRelations()
   * input: /TestNode/node0
   *        Add a relation node to node0
   *        /TestNode/node3
   * test action: remove all relation nodes of node0
   * expectedValue : 0 (number of relation nodes of /testNode/node0 )   
   * @throws Exception
   */
  public void testRemoveRelations() throws Exception {
  	Node rootNode = session.getRootNode();
  	Node testNode = addNewNode("TestNode");
  	Node test0 = rootNode.addNode("test0");
  	testNode.addMixin(MIX_REFERENCEABLE);
  	test0.addMixin(MIX_REFERENCEABLE);
  	session.save();
  	RelationsService relationService = (RelationsService) container.getComponentInstanceOfType(RelationsService.class);
  	relationService.addRelation(testNode, "/test0", session.getWorkspace().getName());
  	session.save();
  	trashService.removeRelations(testNode, sessionProvider);
  	session.save();
  	List<Node> nodesRelation = relationService.getRelations(testNode, sessionProvider);
  	int count = nodesRelation.size();
  	assertEquals("testRemoveRelations failed!", 0, count);
  	testNode.remove();
  	test0.remove();
  	session.save();
  }

  /**
   * test method isInTrash()
   * input:     /TestNode/node0
   *        /TestNode/node0/node1
   *        /TestNode/node0/node2
   * test action: move the node0 to /Trash/
   * expectedValue: node0 is in /Trash/ and all child nodes of node0 (node1 and node2) are also in /Trash/
   * @throws Exception
   */
  public void testIsInTrash2() throws Exception {
    Node rootNode = session.getRootNode();

    Node trashNode = addNewNode("Trash");

    Node testNode = addNewNode("TestNode");
    Node node0 = testNode.addNode("node0");
    node0.addNode("node1");
    node0.addNode("node2");

    session.save();

    trashService.moveToTrash(node0, sessionProvider, 0);

    session.save();

    assertEquals(true, trashService.isInTrash(trashNode.getNode("node0")));
    assertEquals(true, trashService.isInTrash(trashNode.getNode("node0/node1")));
    assertEquals(true, trashService.isInTrash(trashNode.getNode("node0/node2")));

    trashNode.remove();
    testNode.remove();
    session.save();
  } 
  
  /**
   * test method GetNodeByTrashId
   * input:     /TrashNode/node0

   * tested action: move node to Trash and get by returned trashId, get random trashId
   * expectedValue : 1 node
   *            0 node with random trashId
   *
   * @throws Exception
   */
  public void testGetNodeByTrashId() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node testNode = addNewNode("TestNode");

    Node node0 = testNode.addNode("node0");


    session.save();

    String trashId = trashService.moveToTrash(node0, sessionProvider, 0);

    session.save();
    assertNotNull(trashService.getNodeByTrashId(trashId));
    assertNull(trashService.getNodeByTrashId(trashId + "qqqqqqqqqqqqqqq"));
    trashNode.remove();
    testNode.remove();
    session.save();
  }
  
  public void testGetFileByTrashId() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node test = session.getRootNode().addNode("test1", "nt:file");
    if(test.getPrimaryNodeType().getName().equals("nt:file")){
      test.addNode("jcr:content", "nt:base");
    }

    session.save();

    String trashId = trashService.moveToTrash(test, sessionProvider, 0);

    session.save();
    assertNotNull(trashService.getNodeByTrashId(trashId));
    assertNull(trashService.getNodeByTrashId(trashId + "qqqqqqqqqqqqqqq"));
    trashNode.remove();
    session.save();
  }

  public void testMoveSameNameToTrashSameWorkspace() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node testNode = addNewNode("TestNode");

    Node node0 = testNode.addNode("node");
    Node node1 = testNode.addNode("node");
    Node node2 = testNode.addNode("node");
    Node node3 = testNode.addNode("node");
    //Add mix:referenceable into node to coverage code for the case relate to the SEO Service
    node0.addMixin(MIX_REFERENCEABLE);
    node1.addMixin(MIX_REFERENCEABLE);
    node2.addMixin(MIX_REFERENCEABLE);
    node3.addMixin(MIX_REFERENCEABLE);
    session.save();
    trashService.moveToTrash(node0, sessionProvider);
    trashService.moveToTrash(node1, sessionProvider);
    trashService.moveToTrash(node2, sessionProvider);
    session.save();

    long testNodeChild = testNode.getNodes().getSize();
    long trashNodeChild = trashService.getTrashHomeNode().getNodes().getSize();
    assertEquals("testMoveToTrashSameWorkspace failed!", 1, testNodeChild);
    assertEquals("testMoveToTrashSameWorkspace failed 2 !", 3, trashNodeChild);

    trashNode.remove();
    testNode.remove();
    session.save();
  }

  /**
   * The Recycle Bin of the documents add-on purges the trash: no trash cleaner
   * job of ecms is scheduled
   */
  public void testNoTrashCleanerJobIsScheduled() throws Exception {
    // The test container's scheduler is a mock that keeps nothing: the jobs
    // it is given are read from the configuration
    ExternalComponentPlugins schedulerPlugins = container.getComponentInstanceOfType(ConfigurationManager.class)
                                                         .getConfiguration()
                                                         .getExternalComponentPlugins(JobSchedulerService.class.getName());
    List<ComponentPlugin> plugins = schedulerPlugins == null ? List.of() : schedulerPlugins.getComponentPlugins();
    assertTrue(plugins.stream().noneMatch(plugin -> TRASH_CLEANER.equals(plugin.getName()) || isTrashCleanerJob(plugin)));
  }

  /**
   * A versioned document moved to the trash takes the mixin that keeps the
   * access it is to be given once restored, once for each identity or space.
   */
  public void testAVersionedDocumentOfTheTrashKeepsTheAccessForItsRestore() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node testNode = addClosedFolder("TestNode");
    Node document = addVersionedFile(testNode, "document");
    session.move(document.getPath(), trashNode.getPath() + "/document");
    session.save();
    Node trashed = trashNode.getNode("document");

    trashService.keepReadAccess(trashed, "*:/spaces/readers");
    trashService.keepReadAccess(trashed, "mary");
    trashService.keepReadAccess(trashed, "mary");
    trashService.keepSpaceShare(trashed, "/spaces/shared");
    session.save();

    assertTrue(trashed.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    assertEquals(List.of("*:/spaces/readers", "mary"), readValues(trashed, TrashService.RESTORE_READERS));
    assertEquals(List.of("/spaces/shared"), readValues(trashed, TrashService.RESTORE_SPACES));
    assertFalse(reads(trashed, "mary"));

    trashNode.remove();
    testNode.remove();
    session.save();
  }

  /**
   * The read access dropped last forgets the mixin; one dropped among others
   * leaves the rest kept.
   */
  public void testDroppingTheLastKeptAccessForgetsIt() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node trashed = addVersionedFile(trashNode, "document");
    trashService.keepReadAccess(trashed, "mary");
    trashService.keepReadAccess(trashed, "any");
    session.save();

    trashService.dropReadAccess(trashed, "any");
    session.save();
    assertEquals(List.of("mary"), readValues(trashed, TrashService.RESTORE_READERS));

    trashService.dropReadAccess(trashed, "mary");
    session.save();
    assertFalse(trashed.isNodeType(TrashService.EXO_RESTORE_ACCESS));

    trashService.keepSpaceShare(trashed, "/spaces/shared");
    trashService.keepReadAccess(trashed, "mary");
    trashService.dropReadAccess(trashed, "mary");
    session.save();
    assertTrue("a space still to share keeps the mixin", trashed.isNodeType(TrashService.EXO_RESTORE_ACCESS));

    trashNode.remove();
    session.save();
  }

  /**
   * A space share dropped among others leaves the rest kept, and a space the
   * node does not keep changes nothing; the one dropped last forgets the
   * mixin, unless a reader is still kept.
   */
  public void testDroppingTheLastKeptSpaceShareForgetsIt() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node trashed = addVersionedFile(trashNode, "document");
    trashService.keepSpaceShare(trashed, "/spaces/shared");
    trashService.keepSpaceShare(trashed, "/spaces/other");
    session.save();

    trashService.dropSpaceShare(trashed, "/spaces/other");
    trashService.dropSpaceShare(trashed, "/spaces/unknown");
    session.save();
    assertEquals(List.of("/spaces/shared"), readValues(trashed, TrashService.RESTORE_SPACES));
    assertTrue(trashed.isNodeType(TrashService.EXO_RESTORE_ACCESS));

    trashService.dropSpaceShare(trashed, "/spaces/shared");
    session.save();
    assertFalse(trashed.isNodeType(TrashService.EXO_RESTORE_ACCESS));

    trashService.keepReadAccess(trashed, "mary");
    trashService.keepSpaceShare(trashed, "/spaces/shared");
    trashService.dropSpaceShare(trashed, "/spaces/shared");
    session.save();
    assertTrue("a reader still to give the read keeps the mixin", trashed.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    assertEquals(List.of("mary"), readValues(trashed, TrashService.RESTORE_READERS));
    assertFalse(trashed.hasProperty(TrashService.RESTORE_SPACES));

    trashNode.remove();
    session.save();
  }

  /**
   * A reader and a space are dropped each from its own list: a value kept
   * both as a reader and as a space is dropped from the list the call names
   * and stays in the other.
   */
  public void testAKeptReaderAndAKeptSpaceAreDroppedEachFromItsOwnList() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node trashed = addVersionedFile(trashNode, "document");
    trashService.keepReadAccess(trashed, "/spaces/shared");
    trashService.keepSpaceShare(trashed, "/spaces/shared");
    session.save();

    trashService.dropSpaceShare(trashed, "/spaces/shared");
    session.save();
    assertEquals(List.of("/spaces/shared"), readValues(trashed, TrashService.RESTORE_READERS));
    assertFalse(trashed.hasProperty(TrashService.RESTORE_SPACES));

    trashService.keepSpaceShare(trashed, "/spaces/shared");
    trashService.dropReadAccess(trashed, "/spaces/shared");
    session.save();
    assertFalse(trashed.hasProperty(TrashService.RESTORE_READERS));
    assertEquals(List.of("/spaces/shared"), readValues(trashed, TrashService.RESTORE_SPACES));

    trashNode.remove();
    session.save();
  }

  /**
   * A checked-in document drops a space it keeps once checked out, and one
   * that keeps no access is left as it is, checked in.
   */
  public void testACheckedInDocumentDropsAKeptSpaceAndOneThatKeepsNoneIsLeftCheckedIn() throws Exception {
    Node testNode = addClosedFolder("TestNode");
    Node document = addVersionedFile(testNode, "document");
    session.save();
    document.checkin();

    trashService.dropSpaceShare(document, "/spaces/shared");
    assertFalse(document.isCheckedOut());
    assertFalse(session.hasPendingChanges());

    trashService.keepSpaceShare(document, "/spaces/shared");
    session.save();
    document.checkin();
    trashService.dropSpaceShare(document, "/spaces/shared");
    session.save();
    assertTrue(document.isCheckedOut());
    assertFalse(document.isNodeType(TrashService.EXO_RESTORE_ACCESS));

    testNode.remove();
    session.save();
  }

  /**
   * A space share dropped while the document kept it is not made at its
   * restore; the one it still keeps is.
   */
  public void testADroppedSpaceShareIsNotMadeAtTheRestore() throws Exception {
    Node testNode = addClosedFolder("TestNode");
    Node document = addVersionedFile(testNode, "document");
    trashService.keepSpaceShare(document, "/spaces/shared");
    trashService.keepSpaceShare(document, "/spaces/other");
    trashService.dropSpaceShare(document, "/spaces/other");
    session.save();
    IShareDocumentService shareDocumentService = mock(IShareDocumentService.class);
    container.registerComponentInstance(IShareDocumentService.class, shareDocumentService);
    try {
      trashService.giveKeptAccess(COLLABORATION_WS, document.getUUID());
    } finally {
      container.unregisterComponent(IShareDocumentService.class);
    }
    verify(shareDocumentService).publishDocumentToSpace(eq("/spaces/shared"),
                                                        argThat(node -> true),
                                                        eq(""),
                                                        eq(PermissionType.READ),
                                                        eq(false));
    verify(shareDocumentService, never()).publishDocumentToSpace(eq("/spaces/other"),
                                                                 argThat(node -> true),
                                                                 eq(""),
                                                                 eq(PermissionType.READ),
                                                                 eq(false));

    session.refresh(false);
    testNode.remove();
    session.save();
  }

  /**
   * A restored folder, and the document it holds, are given the read access
   * and the space shares they kept, then forget them. The folder is named
   * '%', which the engine reads in the statement's path as any name: the
   * statement also finds the node outside the folder, which keeps its own.
   */
  public void testARestoredFolderAndWhatItHoldsAreGivenTheAccessTheyKept() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node testNode = addClosedFolder("TestNode");
    // A folder that is not referenceable is found by its identifier
    Node folder = testNode.addNode("%", "nt:folder");
    Node document = addVersionedFile(folder, "document");
    Node outside = addVersionedFile(testNode.addNode("folder", "nt:folder"), "outside");
    session.save();
    trashService.keepReadAccess(outside, "mary");
    session.move(folder.getPath(), trashNode.getPath() + "/%");
    session.save();
    Node trashedFolder = trashNode.getNode("%");
    trashService.keepReadAccess(trashedFolder, "*:/spaces/readers");
    trashService.keepSpaceShare(trashedFolder, "/spaces/shared");
    trashService.keepReadAccess(trashedFolder.getNode("document"), "mary");
    session.save();
    session.move(trashedFolder.getPath(), testNode.getPath() + "/%");
    session.save();
    IShareDocumentService shareDocumentService = mock(IShareDocumentService.class);
    container.registerComponentInstance(IShareDocumentService.class, shareDocumentService);
    try {
      trashService.giveKeptAccess(COLLABORATION_WS, ((ExtendedNode) folder).getIdentifier());
    } finally {
      container.unregisterComponent(IShareDocumentService.class);
    }
    String folderPath = testNode.getPath() + "/%";
    Session saved = repository.getSystemSession(COLLABORATION_WS);
    try {
      Node savedFolder = (Node) saved.getItem(folderPath);
      Node savedDocument = savedFolder.getNode("document");
      Node savedOutside = (Node) saved.getItem(outside.getPath());
      assertTrue(reads(savedFolder, "*:/spaces/readers"));
      assertTrue(reads(savedDocument, "mary"));
      assertFalse(reads(savedFolder, "mary"));
      assertFalse(savedFolder.isNodeType(TrashService.EXO_RESTORE_ACCESS));
      assertFalse(savedDocument.isNodeType(TrashService.EXO_RESTORE_ACCESS));
      assertFalse(reads(savedOutside, "mary"));
      assertTrue(savedOutside.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    } finally {
      saved.logout();
    }
    verify(shareDocumentService).publishDocumentToSpace(eq("/spaces/shared"),
                                                        argThat(node -> hasPath(node, folderPath)),
                                                        eq(""),
                                                        eq(PermissionType.READ),
                                                        eq(false));

    trashNode.remove();
    testNode.remove();
    session.save();
  }

  /** The all-users read access a document kept in the trash is given back at its restore. */
  public void testTheAllUsersReadAccessKeptInTheTrashIsGivenBackAtTheRestore() throws Exception {
    Node testNode = addClosedFolder("TestNode");
    Node document = addVersionedFile(testNode, "document");
    trashService.keepReadAccess(document, "any");
    session.save();
    assertFalse(reads(document, "any"));

    trashService.giveKeptAccess(COLLABORATION_WS, document.getUUID());

    Session saved = repository.getSystemSession(COLLABORATION_WS);
    try {
      Node savedDocument = (Node) saved.getItem(document.getPath());
      assertTrue(reads(savedDocument, "any"));
      assertFalse(savedDocument.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    } finally {
      saved.logout();
    }

    testNode.remove();
    session.save();
  }

  /**
   * A checked-in document of the trash keeps, drops and is given back its
   * access: it is checked out first, its all-users read access withdrawn in
   * the same save.
   */
  public void testACheckedInDocumentKeepsDropsAndIsGivenBackItsAccess() throws Exception {
    Node testNode = addClosedFolder("TestNode");
    Node document = addVersionedFile(testNode, "document");
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermission("any", new String[] { PermissionType.READ });
    session.save();
    document.checkin();

    trashService.keepReadAccess(document, "any");
    ((ExtendedNode) document).removePermission("any", PermissionType.READ);
    trashService.keepReadAccess(document, "mary");
    session.save();
    assertTrue(document.isCheckedOut());
    assertFalse(reads(document, "any"));
    assertEquals(List.of("any", "mary"), readValues(document, TrashService.RESTORE_READERS));

    document.checkin();
    trashService.dropReadAccess(document, "mary");
    session.save();
    assertEquals(List.of("any"), readValues(document, TrashService.RESTORE_READERS));

    document.checkin();
    trashService.giveKeptAccess(COLLABORATION_WS, document.getUUID());

    Session saved = repository.getSystemSession(COLLABORATION_WS);
    try {
      Node savedDocument = (Node) saved.getItem(document.getPath());
      assertTrue(reads(savedDocument, "any"));
      assertFalse(savedDocument.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    } finally {
      saved.logout();
    }

    session.refresh(false);
    testNode.remove();
    session.save();
  }

  /** A space that already reads a restored document is not shared with it again. */
  public void testASpaceThatAlreadyReadsTheRestoredDocumentIsNotSharedWithItAgain() throws Exception {
    Node testNode = addClosedFolder("TestNode");
    Node document = addVersionedFile(testNode, "document");
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermission("*:/spaces/shared", new String[] { PermissionType.READ });
    // Its managers read it, not all its members: it is shared.
    ((ExtendedNode) document).setPermission("manager:/spaces/other", new String[] { PermissionType.READ });
    trashService.keepSpaceShare(document, "/spaces/shared");
    trashService.keepSpaceShare(document, "/spaces/other");
    session.save();
    IShareDocumentService shareDocumentService = mock(IShareDocumentService.class);
    container.registerComponentInstance(IShareDocumentService.class, shareDocumentService);
    try {
      trashService.giveKeptAccess(COLLABORATION_WS, document.getUUID());
    } finally {
      container.unregisterComponent(IShareDocumentService.class);
    }
    verify(shareDocumentService, never()).publishDocumentToSpace(eq("/spaces/shared"),
                                                                 argThat(node -> true),
                                                                 eq(""),
                                                                 eq(PermissionType.READ),
                                                                 eq(false));
    verify(shareDocumentService).publishDocumentToSpace(eq("/spaces/other"),
                                                        argThat(node -> true),
                                                        eq(""),
                                                        eq(PermissionType.READ),
                                                        eq(false));

    session.refresh(false);
    testNode.remove();
    session.save();
  }

  /** An identity a restored document already lets read keeps what more it was given. */
  public void testAReaderOfTheRestoredDocumentKeepsItsPermissions() throws Exception {
    Node testNode = addClosedFolder("TestNode");
    Node document = addVersionedFile(testNode, "document");
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermission("mary", new String[] { PermissionType.READ, PermissionType.SET_PROPERTY });
    trashService.keepReadAccess(document, "mary");
    session.save();

    trashService.giveKeptAccess(COLLABORATION_WS, document.getUUID());

    Session saved = repository.getSystemSession(COLLABORATION_WS);
    try {
      Node savedDocument = (Node) saved.getItem(document.getPath());
      // Its permissions are not set again: they stay as they are, once each.
      List<String> permissions = ((ExtendedNode) savedDocument).getACL().getPermissions("mary");
      assertEquals(2, permissions.size());
      assertTrue(permissions.containsAll(List.of(PermissionType.READ, PermissionType.SET_PROPERTY)));
      assertFalse(savedDocument.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    } finally {
      saved.logout();
    }

    testNode.remove();
    session.save();
  }

  /**
   * A shortcut keeps the all-users read access withdrawn from it in the
   * trash, as the Documents Recycle Bin keeps it for a shortcut deleted with
   * its document, and is given it back once restored.
   */
  public void testAShortcutKeepsAndIsGivenBackTheAllUsersReadAccess() throws Exception {
    Node testNode = addClosedFolder("TestNode");
    Node document = addVersionedFile(testNode, "document");
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermission("any", new String[] { PermissionType.READ });
    session.save();
    Node shortcut = container.getComponentInstanceOfType(LinkManager.class).createLink(testNode, null, document, "shortcut");
    assertTrue(shortcut.isNodeType("exo:symlink"));
    assertTrue(reads(shortcut, "any"));

    trashService.keepReadAccess(shortcut, "any");
    ((ExtendedNode) shortcut).removePermission("any", PermissionType.READ);
    session.save();
    assertFalse(reads(shortcut, "any"));

    trashService.giveKeptAccess(COLLABORATION_WS, ((ExtendedNode) shortcut).getIdentifier());

    Session saved = repository.getSystemSession(COLLABORATION_WS);
    try {
      Node savedShortcut = (Node) saved.getItem(shortcut.getPath());
      assertTrue(reads(savedShortcut, "any"));
      assertFalse(savedShortcut.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    } finally {
      saved.logout();
    }

    testNode.remove();
    session.save();
  }

  /** An identity given the read back keeps the other permissions it has on the restored document. */
  public void testAnIdentityGivenTheReadBackKeepsItsOtherPermissions() throws Exception {
    Node testNode = addClosedFolder("TestNode");
    Node document = addVersionedFile(testNode, "document");
    document.addMixin("exo:privilegeable");
    ((ExtendedNode) document).setPermission("mary", new String[] { PermissionType.SET_PROPERTY });
    trashService.keepReadAccess(document, "mary");
    session.save();

    trashService.giveKeptAccess(COLLABORATION_WS, document.getUUID());

    Session saved = repository.getSystemSession(COLLABORATION_WS);
    try {
      Node savedDocument = (Node) saved.getItem(document.getPath());
      List<String> permissions = ((ExtendedNode) savedDocument).getACL().getPermissions("mary");
      assertEquals(2, permissions.size());
      assertTrue(permissions.containsAll(List.of(PermissionType.SET_PROPERTY, PermissionType.READ)));
      assertFalse(savedDocument.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    } finally {
      saved.logout();
    }

    testNode.remove();
    session.save();
  }

  /**
   * A node whose kept access cannot all be given keeps what it kept, and the
   * nodes after it are still given theirs. The restored folder fails as the
   * repository makes it fail: below a versioned folder that is checked in, a
   * node takes no change of its mixins, while the versioned document it holds
   * is checked out on its own.
   */
  public void testANodeThatCannotBeGivenItsAccessKeepsItAndTheOthersAreGivenTheirs() throws Exception {
    Node testNode = addClosedFolder("TestNode");
    testNode.addMixin("mix:versionable");
    Node folder = testNode.addNode("folder", "nt:folder");
    folder.addMixin(MIX_REFERENCEABLE);
    // Privilegeable already: it is given the read, then fails to forget what
    // it kept, and the read it was given is not saved with the others.
    folder.addMixin("exo:privilegeable");
    Node document = addVersionedFile(folder, "document");
    trashService.keepReadAccess(folder, "john");
    trashService.keepReadAccess(document, "mary");
    session.save();
    testNode.checkin();

    trashService.giveKeptAccess(COLLABORATION_WS, folder.getUUID());

    Session saved = repository.getSystemSession(COLLABORATION_WS);
    try {
      Node savedFolder = (Node) saved.getItem(folder.getPath());
      Node savedDocument = savedFolder.getNode("document");
      assertEquals(List.of("john"), readValues(savedFolder, TrashService.RESTORE_READERS));
      assertFalse(reads(savedFolder, "john"));
      assertTrue(reads(savedDocument, "mary"));
      assertFalse(savedDocument.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    } finally {
      saved.logout();
    }

    session.refresh(false);
    testNode.checkout();
    testNode.remove();
    session.save();
  }

  /**
   * A space share the share service cannot make is not kept: the service logs
   * its failure and returns no link, as it does for any failure, and the
   * restored document forgets the space all the same.
   */
  public void testASpaceShareTheShareServiceCannotMakeIsNotKept() throws Exception {
    Node testNode = addClosedFolder("TestNode");
    Node document = addVersionedFile(testNode, "document");
    trashService.keepSpaceShare(document, "/spaces/shared");
    session.save();
    IShareDocumentService shareDocumentService = mock(IShareDocumentService.class);
    doReturn("").when(shareDocumentService)
                .publishDocumentToSpace(eq("/spaces/shared"),
                                        argThat(node -> true),
                                        eq(""),
                                        eq(PermissionType.READ),
                                        eq(false));
    container.registerComponentInstance(IShareDocumentService.class, shareDocumentService);
    try {
      trashService.giveKeptAccess(COLLABORATION_WS, document.getUUID());
    } finally {
      container.unregisterComponent(IShareDocumentService.class);
    }
    verify(shareDocumentService).publishDocumentToSpace(eq("/spaces/shared"),
                                                        argThat(node -> true),
                                                        eq(""),
                                                        eq(PermissionType.READ),
                                                        eq(false));
    Session saved = repository.getSystemSession(COLLABORATION_WS);
    try {
      Node savedDocument = (Node) saved.getItem(document.getPath());
      assertFalse(savedDocument.isNodeType(TrashService.EXO_RESTORE_ACCESS));
      assertFalse(savedDocument.hasProperty(TrashService.RESTORE_SPACES));
    } finally {
      saved.logout();
    }

    session.refresh(false);
    testNode.remove();
    session.save();
  }

  /** A document all users read again once restored is shared with no space it kept. */
  public void testADocumentAllUsersReadAgainIsSharedWithNoSpace() throws Exception {
    Node testNode = addClosedFolder("TestNode");
    Node document = addVersionedFile(testNode, "document");
    trashService.keepReadAccess(document, "any");
    trashService.keepSpaceShare(document, "/spaces/shared");
    session.save();
    IShareDocumentService shareDocumentService = mock(IShareDocumentService.class);
    container.registerComponentInstance(IShareDocumentService.class, shareDocumentService);
    try {
      trashService.giveKeptAccess(COLLABORATION_WS, document.getUUID());
    } finally {
      container.unregisterComponent(IShareDocumentService.class);
    }
    verify(shareDocumentService, never()).publishDocumentToSpace(eq("/spaces/shared"),
                                                                 argThat(node -> true),
                                                                 eq(""),
                                                                 eq(PermissionType.READ),
                                                                 eq(false));
    Session saved = repository.getSystemSession(COLLABORATION_WS);
    try {
      Node savedDocument = (Node) saved.getItem(document.getPath());
      assertTrue(reads(savedDocument, "any"));
      assertFalse(savedDocument.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    } finally {
      saved.logout();
    }

    session.refresh(false);
    testNode.remove();
    session.save();
  }

  /**
   * A node of the restored folder that is deleted for good before its turn
   * is logged, and the other nodes are given their access all the same.
   */
  public void testANodeDeletedBeforeItsTurnLeavesTheOthersGivenTheirs() throws Exception {
    // Whichever of the two the selection returns first
    assertTheOtherIsGivenItsAccess("a-document", "b-document");
    assertTheOtherIsGivenItsAccess("b-document", "a-document");
  }

  private void assertTheOtherIsGivenItsAccess(String deletedName, String keptName) throws Exception {
    Node testNode = addClosedFolder("TestNode");
    Node folder = testNode.addNode("folder", "nt:folder");
    folder.addMixin(MIX_REFERENCEABLE);
    Node deleted = addVersionedFile(folder, deletedName);
    Node kept = addVersionedFile(folder, keptName);
    trashService.keepSpaceShare(folder, "/spaces/shared");
    trashService.keepReadAccess(deleted, "mary");
    trashService.keepReadAccess(kept, "mary");
    session.save();
    String deletedPath = deleted.getPath();
    IShareDocumentService shareDocumentService = mock(IShareDocumentService.class);
    // The folder is given its share first, while another user deletes a document of it for good
    doAnswer(invocation -> {
      Session other = repository.getSystemSession(COLLABORATION_WS);
      try {
        other.getItem(deletedPath).remove();
        other.save();
      } finally {
        other.logout();
      }
      return "";
    }).when(shareDocumentService).publishDocumentToSpace(eq("/spaces/shared"),
                                                         argThat(node -> true),
                                                         eq(""),
                                                         eq(PermissionType.READ),
                                                         eq(false));
    container.registerComponentInstance(IShareDocumentService.class, shareDocumentService);
    try {
      trashService.giveKeptAccess(COLLABORATION_WS, folder.getUUID());
    } finally {
      container.unregisterComponent(IShareDocumentService.class);
    }
    Session saved = repository.getSystemSession(COLLABORATION_WS);
    try {
      assertFalse(saved.itemExists(deletedPath));
      assertFalse(((Node) saved.getItem(folder.getPath())).isNodeType(TrashService.EXO_RESTORE_ACCESS));
      Node savedKept = (Node) saved.getItem(kept.getPath());
      assertTrue(reads(savedKept, "mary"));
      assertFalse(savedKept.isNodeType(TrashService.EXO_RESTORE_ACCESS));
    } finally {
      saved.logout();
    }

    session.refresh(false);
    testNode.remove();
    session.save();
  }

  /**
   * A node of the restored folder that a trash takes back before its turn is
   * given nothing there, and keeps what it kept for its next restore.
   */
  public void testANodeATrashTakesBackBeforeItsTurnKeepsWhatItKept() throws Exception {
    Node trashNode = addNewNode("Trash");
    Node testNode = addClosedFolder("TestNode");
    Node folder = testNode.addNode("folder", "nt:folder");
    folder.addMixin(MIX_REFERENCEABLE);
    Node document = addVersionedFile(folder, "document");
    trashService.keepSpaceShare(folder, "/spaces/shared");
    trashService.keepReadAccess(document, "mary");
    session.save();
    String documentPath = document.getPath();
    String trashedPath = trashNode.getPath() + "/document";
    IShareDocumentService shareDocumentService = mock(IShareDocumentService.class);
    // The folder is given its share first, while another user sends its document to the trash
    doAnswer(invocation -> {
      Session other = repository.getSystemSession(COLLABORATION_WS);
      try {
        other.move(documentPath, trashedPath);
        other.save();
      } finally {
        other.logout();
      }
      return "";
    }).when(shareDocumentService).publishDocumentToSpace(eq("/spaces/shared"),
                                                         argThat(node -> true),
                                                         eq(""),
                                                         eq(PermissionType.READ),
                                                         eq(false));
    container.registerComponentInstance(IShareDocumentService.class, shareDocumentService);
    try {
      trashService.giveKeptAccess(COLLABORATION_WS, folder.getUUID());
    } finally {
      container.unregisterComponent(IShareDocumentService.class);
    }
    Session saved = repository.getSystemSession(COLLABORATION_WS);
    try {
      Node savedDocument = (Node) saved.getItem(trashedPath);
      assertFalse(reads(savedDocument, "mary"));
      assertEquals(List.of("mary"), readValues(savedDocument, TrashService.RESTORE_READERS));
    } finally {
      saved.logout();
    }

    session.refresh(false);
    trashNode.remove();
    testNode.remove();
    session.save();
  }

  private boolean isTrashCleanerJob(ComponentPlugin plugin) {
    PropertiesParam jobInfo = plugin.getInitParams() == null ? null : plugin.getInitParams().getPropertiesParam("cronjob.info");
    return jobInfo != null && TRASH_CLEANER_JOB_CLASS.equals(jobInfo.getProperty("job"));
  }

  private Node getOrAdd(Node rootNode, String ...paths) throws RepositoryException {
    Node taxonomyNode = rootNode;
    for (String path : Arrays.asList(paths)) {
      taxonomyNode = getOrAdd(taxonomyNode, path);
    }
    return taxonomyNode;
  }

  private Node getOrAdd(Node rootNode, String path) throws RepositoryException {
    return rootNode.hasNode(path) ? rootNode.getNode(path) : rootNode.addNode(path);
  }

  /** A folder only administrators may read, so that what it holds inherits no reader. */
  private Node addClosedFolder(String path) throws RepositoryException {
    Node folder = addNewNode(path);
    folder.addMixin("exo:privilegeable");
    ((ExtendedNode) folder).setPermissions(Map.of("*:/platform/administrators", PermissionType.ALL));
    session.save();
    return folder;
  }

  /** A file with a first version, checked out again as the Documents app leaves one. */
  private Node addVersionedFile(Node parent, String name) throws RepositoryException {
    Node file = parent.addNode(name, "nt:file");
    Node content = file.addNode("jcr:content", "nt:resource");
    content.setProperty("jcr:mimeType", "text/plain");
    content.setProperty("jcr:lastModified", Calendar.getInstance());
    content.setProperty("jcr:data", new ByteArrayInputStream("content".getBytes()));
    file.addMixin("mix:versionable");
    session.save();
    file.checkin();
    file.checkout();
    return file;
  }

  private static List<String> readValues(Node node, String property) throws RepositoryException {
    List<String> values = new ArrayList<>();
    if (node.hasProperty(property)) {
      for (Value value : node.getProperty(property).getValues()) {
        values.add(value.getString());
      }
    }
    return values;
  }

  private static boolean reads(Node node, String identity) throws RepositoryException {
    return ((ExtendedNode) node).getACL().getPermissions(identity).contains(PermissionType.READ);
  }

  private static boolean hasPath(Node node, String path) {
    try {
      return node.getPath().equals(path);
    } catch (RepositoryException e) {
      return false;
    }
  }

  private Node addNewNode(String path) throws RepositoryException {
    while (session.getRootNode().hasNode(path)) {
      session.getRootNode().getNode(path).remove();
      session.save();
    }
    Node node = session.getRootNode().addNode(path);
    session.save();
    return node;
  }

  private static String pathOf(Node node) {
    try {
      return node.getPath();
    } catch (RepositoryException e) {
      throw new IllegalStateException(e);
    }
  }

}
