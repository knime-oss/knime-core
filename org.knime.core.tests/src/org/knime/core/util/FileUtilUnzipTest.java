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
 *   24 Jul 2026 (manuelhotz): created
 */
package org.knime.core.util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * Tests for {@link FileUtil#unzip}: invalid entry names and path-traversal (zip-slip) protection.
 */
class FileUtilUnzipTest {

    /**
     * A zip entry whose name is invalid on Windows (e.g. containing '?' or '*') must fail with a message that names
     * the offending entry, rather than a cryptic "The system cannot find the file specified". Skipped on other
     * operating systems, where those characters are legal in file names.
     *
     * @throws IOException if creating the test archive fails
     */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void unzipEntryWithInvalidNameReportsEntry() throws IOException {
        final Path zipFile = PathUtils.createTempFile(getClass().getSimpleName(), ".zip");
        try (ZipOutputStream zout = new ZipOutputStream(Files.newOutputStream(zipFile))) {
            zout.putNextEntry(new ZipEntry("dir/?=`#*!.txt"));
            zout.write("Test".getBytes(StandardCharsets.UTF_8));
            zout.closeEntry();
        }
        final Path destDir = PathUtils.createTempDir(getClass().getSimpleName());

        final IOException ex =
            assertThrows(IOException.class, () -> FileUtil.unzip(zipFile.toFile(), destDir.toFile()));
        assertTrue(ex.getMessage().contains("?=`#*!.txt"), () -> "should name the offending entry: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("invalid on this file system"),
            () -> "should state the name is invalid: " + ex.getMessage());
    }

    /**
     * A zip entry escaping into a sibling directory whose name merely shares a character prefix with the
     * destination ("out" vs "out_evil") must be rejected as path traversal.
     *
     * @throws IOException if creating the test archive fails
     */
    @Test
    void unzipRejectsSiblingPrefixTraversal() throws IOException {
        final Path parent = PathUtils.createTempDir(getClass().getSimpleName());
        final Path destDir = Files.createDirectory(parent.resolve("out"));
        final Path zipFile = parent.resolve("evil.zip");
        try (ZipOutputStream zout = new ZipOutputStream(Files.newOutputStream(zipFile))) {
            zout.putNextEntry(new ZipEntry("../out_evil/escaped.txt"));
            zout.write("Test".getBytes(StandardCharsets.UTF_8));
            zout.closeEntry();
        }

        assertThrows(IOException.class, () -> FileUtil.unzip(zipFile.toFile(), destDir.toFile()),
            "sibling-prefix zip slip must be rejected");
        assertFalse(Files.exists(parent.resolve("out_evil").resolve("escaped.txt")),
            "zip entry escaped into a sibling directory");
    }

    /**
     * Unzipping must create the destination directory when it does not exist yet; canonicalizing the destination
     * must not require it to already exist.
     *
     * @throws IOException if creating the test archive fails
     */
    @Test
    void unzipCreatesMissingDestinationDirectory() throws IOException {
        final Path zipFile = PathUtils.createTempFile(getClass().getSimpleName(), ".zip");
        try (ZipOutputStream zout = new ZipOutputStream(Files.newOutputStream(zipFile))) {
            zout.putNextEntry(new ZipEntry("sub/file.txt"));
            zout.write("Test".getBytes(StandardCharsets.UTF_8));
            zout.closeEntry();
        }
        // unzip(File, File) requires an existing destination; the stream overload creates it, and canonicalizing
        // the destination must not require it to already exist.
        final Path destDir = PathUtils.createTempDir(getClass().getSimpleName()).resolve("not-created-yet");
        try (ZipInputStream zin = new ZipInputStream(Files.newInputStream(zipFile))) {
            FileUtil.unzip(zin, destDir.toFile(), 0);
        }

        assertTrue(Files.exists(destDir.resolve("sub/file.txt")),
            "entry should be extracted into the freshly created destination");
    }

    /**
     * An entry writing through a symlink that points outside the destination must be rejected: the destination and
     * target are compared after resolving symlinks, not lexically. Skipped on Windows, where creating symlinks
     * requires elevated privileges.
     *
     * @throws IOException if creating the test archive or symlink fails
     */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void unzipRejectsTraversalThroughSymlink() throws IOException {
        final Path root = PathUtils.createTempDir(getClass().getSimpleName());
        final Path destDir = Files.createDirectory(root.resolve("dest"));
        final Path outside = Files.createDirectory(root.resolve("outside"));
        Files.createSymbolicLink(destDir.resolve("link"), outside);
        final Path zipFile = root.resolve("evil.zip");
        try (ZipOutputStream zout = new ZipOutputStream(Files.newOutputStream(zipFile))) {
            zout.putNextEntry(new ZipEntry("link/escaped.txt"));
            zout.write("Test".getBytes(StandardCharsets.UTF_8));
            zout.closeEntry();
        }

        assertThrows(IOException.class, () -> FileUtil.unzip(zipFile.toFile(), destDir.toFile()),
            "zip slip through a symlink must be rejected");
        assertFalse(Files.exists(outside.resolve("escaped.txt")), "zip entry escaped through a symlink");
    }
}
