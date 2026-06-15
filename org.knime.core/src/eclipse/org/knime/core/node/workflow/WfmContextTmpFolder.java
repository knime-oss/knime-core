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
 */
package org.knime.core.node.workflow;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.apache.commons.io.FileUtils;
import org.knime.core.node.NodeLogger;
import org.knime.core.node.util.CheckUtils;
import org.knime.core.util.InputStreamSupplier;

/**
 * Workflow-scoped storage backed by the executor's workflow temp directory. Uploads are stored in {@link #BASE_DIR} and
 * cleaned up automatically once the owning workflow is disposed.
 *
 * This implementation is to accommodate the case where a "materialised" path to the resource is required for historical
 * / compatibility reasons -- see usages.
 *
 * @noreference This class is not intended to be referenced by clients.
 * @since 5.12
 */
public final class WfmContextTmpFolder implements TempObjectStoreWorkflowResource {

    private static final String BASE_DIR = "org.knime.core.node.workflow.WfmContextTmpFolder";

    private static final NodeLogger LOGGER = NodeLogger.getLogger(WfmContextTmpFolder.class);

    private final Path m_storageBasePath;

    private final Path m_normalizedBasePath;

    /**
     * Creates a new workflow-scoped object store.
     *
     * @param workflowManager workflow whose temp directory will be used as backing storage
     */
    public WfmContextTmpFolder(final WorkflowManager workflowManager) {
        var executorInfo = workflowManager.getContextV2().getExecutorInfo();
        if (executorInfo == null || executorInfo.getTempFolder() == null) {
            throw new IllegalStateException("Workflow manager does not expose an executor temp folder");
        }
        m_storageBasePath = executorInfo.getTempFolder().resolve(BASE_DIR);
        m_normalizedBasePath = m_storageBasePath.normalize();
    }

    @Override
    public UUID put(final InputStreamSupplier input) throws IOException {
        var reference = UUID.randomUUID();
        var targetPath = m_storageBasePath.resolve(reference.toString());
        Files.createDirectories(m_storageBasePath);
        try (InputStream stream = input.openInputStream()) {
            Files.copy(stream, targetPath);
        }
        return reference;
    }

    /**
     * Resolves the stored object to its backing file system path.
     *
     * @param reference opaque reference previously returned by {@link #put(InputStreamSupplier)}
     * @return normalized absolute path to the stored payload
     * @throws IllegalStateException if the reference is unknown or points outside the allowed directory
     */
    public Path toPath(final UUID reference) {
        var candidate = m_storageBasePath.resolve(reference.toString()).normalize();
        CheckUtils.checkState( //
            candidate.startsWith(m_normalizedBasePath), //
            "Reference resolves outside of workflow temp directory: " + reference //
        );
        CheckUtils.checkState( //
            Files.exists(candidate), //
            "No stored object for reference: " + reference //
        );
        return candidate;
    }

    @Override
    public void dispose() {
        try {
            FileUtils.deleteDirectory(m_storageBasePath.toFile());
        } catch (IOException e) {
            LOGGER.error("Could not delete temp files on dispose", e);
        }
    }
}
