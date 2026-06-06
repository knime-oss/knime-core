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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URL;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

import org.eclipse.core.runtime.IPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.knime.core.util.pathresolve.ResolverUtil;
import org.knime.core.util.pathresolve.URIToFileResolve;
import org.knime.core.workbench.mountpoint.api.knimeurl.MountPointURLService;
import org.knime.core.workbench.mountpoint.api.knimeurl.MountPointURLService.ItemInfo;
import org.knime.testing.util.URIToFileResolveTestUtil;

/**
 * Tests for {@link ResolverUtil#listFolderContents(URL, org.eclipse.core.runtime.IProgressMonitor)}.
 *
 * @author Leonard Woerteler, KNIME GmbH, Konstanz, Germany
 */
class ResolverUtilListFolderContentsTest {

    private static final String MOUNT_ID = "TESTMOUNT";

    private URIToFileResolve m_originalService;
    private URIToFileResolve m_mockResolveService;
    private MountPointURLService m_mockMountService;

    @BeforeEach
    void setUp() {
        // mock with CALLS_REAL_METHODS so the URI->IPath default delegation runs
        m_mockMountService = mock(MountPointURLService.class, CALLS_REAL_METHODS);
        m_mockResolveService = mock(URIToFileResolve.class);
        when(m_mockResolveService.getURLService(any())).thenReturn(Optional.of(m_mockMountService));
        m_originalService = URIToFileResolveTestUtil.replaceURIToFileResolveService(m_mockResolveService);
    }

    @AfterEach
    void tearDown() {
        URIToFileResolveTestUtil.replaceURIToFileResolveService(m_originalService);
    }

    @Test
    void testListFolderContents_happyPath() throws Exception {
        final var items = List.of(
            new ItemInfo(MOUNT_ID, IPath.forPosix("folder/file.csv"),
                Optional.empty(), Optional.empty(), OptionalLong.of(1024L), false),
            new ItemInfo(MOUNT_ID, IPath.forPosix("folder/subdir"),
                Optional.empty(), Optional.empty(), OptionalLong.empty(), true));
        doReturn(items).when(m_mockMountService).listFolderContents(any(IPath.class), any(), any());

        final var result = ResolverUtil.listFolderContents(new URL("knime://" + MOUNT_ID + "/folder"), null);
        assertEquals(2, result.size(), "Should return all children");
        assertEquals(items, result);
    }

    @Test
    void testListFolderContents_noService_throwsIOException() {
        when(m_mockResolveService.getURLService(any())).thenReturn(Optional.empty());
        assertThrows(IOException.class,
            () -> ResolverUtil.listFolderContents(new URL("knime://" + MOUNT_ID + "/folder"), null));
    }

    @Test
    void testListFolderContents_unsupportedOperation_wrapsAsIOException() throws Exception {
        // default IPath impl throws UnsupportedOperationException; CALLS_REAL_METHODS will invoke it
        final var ex = assertThrows(IOException.class,
            () -> ResolverUtil.listFolderContents(new URL("knime://" + MOUNT_ID + "/folder"), null));
        assertInstanceOf(UnsupportedOperationException.class, ex.getCause(),
            "UnsupportedOperationException should be wrapped as the cause");
    }
}
