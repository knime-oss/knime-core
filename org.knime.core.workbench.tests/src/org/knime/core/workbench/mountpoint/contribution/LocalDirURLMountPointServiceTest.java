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
 *   Jun 4, 2026 (leonard.woerteler): created
 */
package org.knime.core.workbench.mountpoint.contribution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileNotFoundException;
import java.nio.file.Files;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.util.stream.Collectors;

import org.eclipse.core.runtime.IPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.knime.core.workbench.mountpoint.api.knimeurl.MountPointURLService.ItemInfo;

/**
 * Tests for {@link LocalDirURLMountPointService#listFolderContents}.
 *
 * @author Leonard Wörteler, KNIME GmbH, Konstanz, Germany
 */
final class LocalDirURLMountPointServiceTest {

    /** Minimal concrete service rooted at a given directory. */
    private static final class TestService extends LocalDirURLMountPointService {
        private final Path m_root;

        TestService(final Path root) {
            super("TEST");
            m_root = root;
        }

        @Override
        protected Path getRootDirectory() {
            return m_root;
        }
    }

    @Test
    void listsImmediateChildrenWithFolderFlagAndSize(@TempDir final Path root) throws Exception {
        final var data = Files.createDirectory(root.resolve("data"));
        Files.writeString(data.resolve("a.txt"), "ab");
        Files.writeString(data.resolve("b.csv"), "");
        Files.createDirectory(data.resolve("sub"));

        final var service = new TestService(root);
        final var children = service.listFolderContents(IPath.forPosix("data"), null, null);

        final var byName =
            children.stream().collect(Collectors.toMap(i -> i.path().lastSegment(), i -> i));
        assertEquals(3, byName.size(), "expected three children");

        assertFalse(byName.get("a.txt").isFolder(), "a.txt is a file");
        assertEquals(2L, byName.get("a.txt").size().orElseThrow(), "a.txt size");
        assertEquals("TEST", byName.get("a.txt").mountId(), "mount ID propagated");
        assertEquals("data/a.txt", byName.get("a.txt").path().makeRelative().toString(), "child path");

        assertTrue(byName.get("sub").isFolder(), "sub is a folder");
        assertTrue(byName.get("sub").size().isEmpty(), "folders have no size");
    }

    @Test
    void emptyFolderYieldsEmptyList(@TempDir final Path root) throws Exception {
        Files.createDirectory(root.resolve("empty"));
        final var service = new TestService(root);
        assertTrue(service.listFolderContents(IPath.forPosix("empty"), null, null).isEmpty());
    }

    @Test
    void fileTargetThrowsNotDirectory(@TempDir final Path root) throws Exception {
        Files.writeString(root.resolve("file.txt"), "x");
        final var service = new TestService(root);
        assertThrows(NotDirectoryException.class,
            () -> service.listFolderContents(IPath.forPosix("file.txt"), null, null));
    }

    @Test
    void missingTargetThrowsFileNotFound(@TempDir final Path root) {
        final var service = new TestService(root);
        assertThrows(FileNotFoundException.class,
            () -> service.listFolderContents(IPath.forPosix("missing"), null, null));
    }

    @Test
    void uriOverloadDecodesSpacesInPath(@TempDir final Path root) throws Exception {
        final var withSpace = Files.createDirectory(root.resolve("my folder"));
        Files.writeString(withSpace.resolve("file.txt"), "x");

        final var service = new TestService(root);
        final var children = service.listFolderContents(java.net.URI.create("knime://TEST/my%20folder"), null);
        assertEquals(1, children.size());
        final ItemInfo only = children.get(0);
        assertEquals("file.txt", only.path().lastSegment());
    }
}
