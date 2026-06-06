/*
 * ------------------------------------------------------------------------
 *
 *  Copyright by KNIME AG, Zurich, Switzerland
 *  Website: http://www.knime.com; Email: contact@knime.com
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License, Version 3, as
 *  published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but
 *  WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program; if not, see <http://www.gnu.org/licenses>.
 * ---------------------------------------------------------------------
 *
 * History
 *   Jun 2026 (leonard.woerteler): created
 */
package org.knime.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.eclipse.core.runtime.IPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.knime.core.node.KNIMEConstants;
import org.knime.core.node.workflow.NodeContainer;
import org.knime.core.node.workflow.NodeContext;
import org.knime.core.node.workflow.NodeID;
import org.knime.core.node.workflow.WorkflowCreationHelper;
import org.knime.core.node.workflow.WorkflowManager;
import org.knime.core.node.workflow.contextv2.WorkflowContextV2;
import org.knime.core.util.pathresolve.URIToFileResolve;
import org.knime.core.workbench.mountpoint.api.knimeurl.MountPointURLService;
import org.knime.core.workbench.mountpoint.api.knimeurl.MountPointURLService.ItemInfo;
import org.knime.testing.util.URIToFileResolveTestUtil;

/**
 * Tests for {@link FileUtil#listFiles} when the URL is a mountpoint-absolute {@code knime://} URL that must be
 * resolved via the mount point URL service (covers the {@code listKnimeUrlDirectory} / {@code toChildKnimeUrl}
 * private helpers).
 *
 * @author Leonard Woerteler, KNIME GmbH, Konstanz, Germany
 */
class FileUtilListFilesKnimeUrlTest {

    private static final String MOUNT_ID = "TESTMOUNT";

    private URIToFileResolve m_originalService;
    private MountPointURLService m_mockMountService;
    private WorkflowManager m_wfm;
    private Set<NodeID> m_staticWfms;

    @BeforeEach
    void setUp() {
        m_staticWfms = WorkflowManager.ROOT.getNodeContainers().stream()
            .map(NodeContainer::getID).collect(Collectors.toSet());

        // create a local AP workflow context — FileUtil.listFiles requires a non-null WorkflowContext
        final var localWfPath = KNIMEConstants.getKNIMETempPath().resolve("root").resolve("workflow");
        final var context = WorkflowContextV2.builder()
            .withAnalyticsPlatformExecutor(exec -> exec
                .withCurrentUserAsUserId()
                .withLocalWorkflowPath(localWfPath)
                .withMountpoint("LOCAL", localWfPath.getParent()))
            .withLocalLocation()
            .build();
        m_wfm = WorkflowManager.ROOT.createAndAddProject(
            "FileUtilListFilesKnimeUrlTest-" + UUID.randomUUID(), new WorkflowCreationHelper(context));
        NodeContext.pushContext(m_wfm);

        // inject a mock URIToFileResolve that routes TESTMOUNT to a mock MountPointURLService
        m_mockMountService = mock(MountPointURLService.class, CALLS_REAL_METHODS);
        final var mockResolveService = mock(URIToFileResolve.class);
        when(mockResolveService.getURLService(any())).thenReturn(Optional.of(m_mockMountService));
        m_originalService = URIToFileResolveTestUtil.replaceURIToFileResolveService(mockResolveService);
    }

    @AfterEach
    void tearDown() {
        URIToFileResolveTestUtil.replaceURIToFileResolveService(m_originalService);
        NodeContext.removeLastContext();
        WorkflowManager.ROOT.getNodeContainers().stream()
            .map(NodeContainer::getID)
            .filter(id -> !m_staticWfms.contains(id))
            .toList() // collect before removal to avoid ConcurrentModificationException on the live TreeMap view
            .forEach(WorkflowManager.ROOT::removeProject);
    }

    @Test
    void testListFiles_knimeUrl_filesReturned() throws Exception {
        final var folderPath = IPath.forPosix("MySpace/MyFolder");
        final var items = List.of(
            new ItemInfo(MOUNT_ID, folderPath.append("report.csv"),
                Optional.empty(), Optional.empty(), OptionalLong.of(2048L), false),
            new ItemInfo(MOUNT_ID, folderPath.append("data.json"),
                Optional.empty(), Optional.empty(), OptionalLong.of(512L), false),
            new ItemInfo(MOUNT_ID, folderPath.append("subdir"),
                Optional.empty(), Optional.empty(), OptionalLong.empty(), true));
        doReturn(items).when(m_mockMountService).listFolderContents(any(IPath.class), any(), any());

        final var result = FileUtil.listFiles(
            new URL("knime://" + MOUNT_ID + "/MySpace/MyFolder"), u -> true, false);

        // non-recursive: only files, not the subdir
        assertEquals(2, result.size(), "Non-recursive listing should return only files");
        final var names = result.stream()
            .map(u -> Path.of(u.getPath()).getFileName().toString())
            .collect(Collectors.toSet());
        assertTrue(names.contains("report.csv"), "report.csv should be listed");
        assertTrue(names.contains("data.json"), "data.json should be listed");
    }

    @Test
    void testListFiles_knimeUrl_filterApplied() throws Exception {
        final var folderPath = IPath.forPosix("MySpace");
        final var items = List.of(
            new ItemInfo(MOUNT_ID, folderPath.append("keep.csv"),
                Optional.empty(), Optional.empty(), OptionalLong.empty(), false),
            new ItemInfo(MOUNT_ID, folderPath.append("skip.txt"),
                Optional.empty(), Optional.empty(), OptionalLong.empty(), false));
        doReturn(items).when(m_mockMountService).listFolderContents(any(IPath.class), any(), any());

        final var result = FileUtil.listFiles(
            new URL("knime://" + MOUNT_ID + "/MySpace"),
            u -> u.toString().endsWith(".csv"),
            false);

        assertEquals(1, result.size(), "Filter should leave only the .csv file");
        assertTrue(result.get(0).toString().endsWith("keep.csv"));
    }

    @Test
    void testListFiles_knimeUrl_recursive() throws Exception {
        final var topItems = List.of(
            new ItemInfo(MOUNT_ID, IPath.forPosix("root/a.csv"),
                Optional.empty(), Optional.empty(), OptionalLong.empty(), false),
            new ItemInfo(MOUNT_ID, IPath.forPosix("root/child"),
                Optional.empty(), Optional.empty(), OptionalLong.empty(), true));
        final var childItems = List.of(
            new ItemInfo(MOUNT_ID, IPath.forPosix("root/child/b.csv"),
                Optional.empty(), Optional.empty(), OptionalLong.empty(), false));

        // first call returns top-level items; second call (for the subdir) returns child items
        doReturn(topItems).doReturn(childItems).when(m_mockMountService)
            .listFolderContents(any(IPath.class), any(), any());

        final var result = FileUtil.listFiles(
            new URL("knime://" + MOUNT_ID + "/root"), u -> true, true);

        assertEquals(2, result.size(), "Recursive listing should return both files");
        final var names = result.stream()
            .map(u -> Path.of(u.getPath()).getFileName().toString())
            .collect(Collectors.toSet());
        assertTrue(names.contains("a.csv"), "top-level file should appear");
        assertTrue(names.contains("b.csv"), "nested file should appear");
    }
}
