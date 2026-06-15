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
 *
 *  Additional permission under GNU GPL version 3 section 7:
 *
 *  KNIME interoperates with ECLIPSE solely via ECLIPSE's plug-in APIs.
 *  Hence, KNIME and ECLIPSE are both independent programs and are not
 *  derived from each other. Should, however, the interpretation of the
 *  GNU GPL Version 3 ("License") under any applicable laws result in
 *  KNIME and ECLIPSE being a combined program, KNIME AG herewith grants
 *  you the additional permission to use and propagate KNIME together with
 *  ECLIPSE with only the license terms in place for ECLIPSE applying to
 *  ECLIPSE and the GNU GPL Version 3 applying for KNIME, provided the
 *  license terms of ECLIPSE themselves allow for the respective use and
 *  propagation of ECLIPSE together with KNIME.
 *
 *  Additional permission relating to nodes for KNIME that extend the Node
 *  Extension (and in particular that are based on subclasses of NodeModel,
 *  NodeDialog, and NodeView) and that only interoperate with KNIME through
 *  standard APIs ("Nodes"):
 *  Nodes are deemed to be separate and independent programs and to not be
 *  covered works.  Notwithstanding anything to the contrary in the
 *  License, the License does not apply to Nodes, you are not required to
 *  license Nodes under the License, and you are granted a license to
 *  prepare and propagate Nodes, in each case even if such Nodes are
 *  propagated with or for interoperation with KNIME.  The owner of a Node
 *  may freely choose the license terms applicable to such Node, including
 *  when such Node is propagated with or for interoperation with KNIME.
 * ---------------------------------------------------------------------
 *
 * History
 *   5 Nov 2024 (jasper): created
 */
package org.knime.core.node.workflow;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.knime.core.node.workflow.WorkflowResourceCache.WorkflowResource;
import org.knime.core.node.workflow.contextv2.WorkflowContextV2;

/**
 * Tests for {@link WorkflowResourceCache} behaviour.
 */
final class WorkflowResourceCacheTest {

    @Test
    void testProjectWorkflowHasCacheAndPutBehaviour(@TempDir final Path tempDir) {
        var wfm = createProjectWorkflow(tempDir, "putBehaviour");
        try {
            var cache = wfm.getWorkflowResourceCache();
            assertNotNull(cache, "Cache should not be null for project workflow");

            var first = new MyResource(new AtomicBoolean());
            var previous = cache.put(MyResource.class, first);
            assertNull(previous, "First put should return null");

            var replacement = new MyResource(new AtomicBoolean());
            var removed = cache.put(MyResource.class, replacement);
            assertSame(first, removed, "Second put should return previous value");
            assertSame(replacement, cache.getInternalMap().get(MyResource.class));
        } finally {
            WorkflowManager.ROOT.removeProject(wfm.getID());
        }
    }

    @Test
    void testComputeIfAbsentOnInstance(@TempDir final Path tempDir) {
        var wfm = createProjectWorkflow(tempDir, "computeIfAbsentInstance");
        try {
            var cache = wfm.getWorkflowResourceCache();
            var reuseFlag = new AtomicBoolean();
            var existing = cache.computeIfAbsentOnInstance(MyResource.class, () -> new MyResource(reuseFlag));
            var replacement = new AtomicBoolean();
            var again = cache.computeIfAbsentOnInstance(MyResource.class, () -> new MyResource(replacement));
            assertSame(existing, again, "Existing resource should be reused");

            var createdFlag = new AtomicBoolean(false);
            var created =
                cache.computeIfAbsentOnInstance(MyOtherResource.class, () -> new MyOtherResource(createdFlag));
            assertSame(created, cache.getInternalMap().get(MyOtherResource.class),
                "New resource should be stored in cache");
        } finally {
            WorkflowManager.ROOT.removeProject(wfm.getID());
        }
    }

    @Test
    void testNestedContainerWorkflowsHaveNoCache(@TempDir final Path tempDir) {
        var wfm = createProjectWorkflow(tempDir, "nestedContainers");
        try {
            var collapseResult = wfm.collapseIntoMetaNode(new NodeID[0], new WorkflowAnnotationID[0], "MetaNode");
            var metanode = wfm.getNodeContainer(collapseResult.getCollapsedMetanodeID(), WorkflowManager.class, true);
            assertNull(metanode.getWorkflowResourceCache(), "Metanodes should not expose a cache");

            var convertResult = wfm.convertMetaNodeToSubNode(metanode.getID());
            var subnode = wfm.getNodeContainer(convertResult.getConvertedNodeID(), SubNodeContainer.class, true);
            assertNull(subnode.getWorkflowManager().getWorkflowResourceCache(),
                "Subnode workflow should not expose a cache");
        } finally {
            WorkflowManager.ROOT.removeProject(wfm.getID());
        }
    }

    @Test
    void testStaticComputeIfAbsentRequiresContext() {
        assertThrows(IllegalStateException.class,
            () -> WorkflowResourceCache.computeIfAbsent(MyResource.class, () -> new MyResource(new AtomicBoolean())));
    }

    @Test
    void testStaticComputeIfAbsentStoresAndCleansUp(@TempDir final Path tempDir) {
        var wfm = createProjectWorkflow(tempDir, "staticCompute");
        var cache = wfm.getWorkflowResourceCache();
        var disposeFlag = new AtomicBoolean(false);
        try {
            NodeContext.pushContext(wfm);
            try {
                assertTrue(WorkflowResourceCache.get(MyResource.class).isEmpty(),
                    "No resource expected before registration");
                var resource =
                    WorkflowResourceCache.computeIfAbsent(MyResource.class, () -> new MyResource(disposeFlag));
                assertNotNull(resource, "Resource should be stored");
                assertTrue(WorkflowResourceCache.get(MyResource.class).isPresent(),
                    "Resource should be retrievable while context active");
            } finally {
                NodeContext.removeLastContext();
            }
        } finally {
            WorkflowManager.ROOT.removeProject(wfm.getID());
        }

        assertTrue(disposeFlag.get(), "Resource should be disposed once workflow is removed");
        assertTrue(cache.getInternalMap().isEmpty(), "Cache should be empty after disposal");
        assertThrows(IllegalStateException.class,
            () -> WorkflowResourceCache.computeIfAbsent(MyResource.class, () -> new MyResource(new AtomicBoolean())),
            "No context should be available after removal");
    }

    private static WorkflowManager createProjectWorkflow(final Path tempDir, final String suffix) {
        var contextV2 = WorkflowContextV2.forTemporaryWorkflow(tempDir, null);
        return WorkflowManager.ROOT.createAndAddProject(WorkflowResourceCacheTest.class.getSimpleName() + "-" + suffix,
            new WorkflowCreationHelper(contextV2));
    }

    private static final class MyOtherResource implements WorkflowResource {

        private final AtomicBoolean m_disposeCalledFlag;

        MyOtherResource(final AtomicBoolean disposeCalledFlag) {
            m_disposeCalledFlag = disposeCalledFlag;
        }

        @Override
        public void dispose() {
            m_disposeCalledFlag.set(true);
        }
    }

    private static final class MyResource implements WorkflowResource {

        private final AtomicBoolean m_disposeCalledFlag;

        MyResource(final AtomicBoolean disposeCalledFlag) {
            m_disposeCalledFlag = disposeCalledFlag;
        }

        @Override
        public void dispose() {
            m_disposeCalledFlag.set(true);
        }
    }
}
