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
package org.knime.core.internal.knimeurl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import org.junit.jupiter.api.Test;
import org.knime.core.util.KnimeUrlType;

/**
 * Tests for {@link SovereigntyAwareURLConnection}.
 *
 * @author Leonard Wörteler, KNIME GmbH, Konstanz, Germany
 */
@SuppressWarnings("javadoc")
final class SovereigntyAwareURLConnectionTest {

    private static final boolean BLOCKED = true;

    private static final boolean NOT_BLOCKED = false;

    @Test
    void doesNotWrapDirectMountpointUrls() throws Exception {
        final var delegate = newFakeConnection();
        // direct mountpoint URLs use KnimeUrlType.MOUNTPOINT_ABSOLUTE — isRelative() is false
        final var result =
            SovereigntyAwareURLConnection.maybeWrap(delegate, KnimeUrlType.MOUNTPOINT_ABSOLUTE, BLOCKED);
        assertSame(delegate, result);
    }

    @Test
    void doesNotWrapWhenInputTypeNull() throws Exception {
        final var delegate = newFakeConnection();
        final var result = SovereigntyAwareURLConnection.maybeWrap(delegate, null, BLOCKED);
        assertSame(delegate, result);
    }

    @Test
    void wrapsForWorkflowRelativeInput() throws Exception {
        final var delegate = newFakeConnection();
        final var result =
            SovereigntyAwareURLConnection.maybeWrap(delegate, KnimeUrlType.WORKFLOW_RELATIVE, NOT_BLOCKED);
        assertNotSame(delegate, result);
    }

    @Test
    void wrapsForMountpointRelativeInput() throws Exception {
        final var delegate = newFakeConnection();
        final var result =
            SovereigntyAwareURLConnection.maybeWrap(delegate, KnimeUrlType.MOUNTPOINT_RELATIVE, NOT_BLOCKED);
        assertNotSame(delegate, result);
    }

    @Test
    void wrapsForHubSpaceRelativeInput() throws Exception {
        final var delegate = newFakeConnection();
        final var result =
            SovereigntyAwareURLConnection.maybeWrap(delegate, KnimeUrlType.HUB_SPACE_RELATIVE, NOT_BLOCKED);
        assertNotSame(delegate, result);
    }

    @Test
    void readsPassThroughWhenBlocked() throws Exception {
        final var delegate = newFakeConnection();
        final var wrapped = SovereigntyAwareURLConnection.maybeWrap(delegate, KnimeUrlType.WORKFLOW_RELATIVE, BLOCKED);
        try (var in = wrapped.getInputStream()) {
            assertEquals(42, in.read());
        }
    }

    @Test
    void getOutputStreamThrowsWhenBlocked() throws Exception {
        final var delegate = newFakeConnection();
        final var wrapped = SovereigntyAwareURLConnection.maybeWrap(delegate, KnimeUrlType.WORKFLOW_RELATIVE, BLOCKED);
        assertThrows(IOException.class, wrapped::getOutputStream);
    }

    @Test
    void getOutputStreamDelegatesWhenNotBlocked() throws Exception {
        final var delegate = newFakeConnection();
        final var wrapped =
            SovereigntyAwareURLConnection.maybeWrap(delegate, KnimeUrlType.WORKFLOW_RELATIVE, NOT_BLOCKED);
        try (var out = wrapped.getOutputStream()) {
            out.write(7);
        }
    }

    private static HttpURLConnection newFakeConnection() throws Exception {
        return new HttpURLConnection(new URL("http://example.com/")) {

            @Override
            public void connect() throws IOException {
                // no-op
            }

            @Override
            public void disconnect() {
                // no-op
            }

            @Override
            public boolean usingProxy() {
                return false;
            }

            @Override
            public int getResponseCode() throws IOException {
                return HTTP_OK;
            }

            @Override
            public InputStream getInputStream() throws IOException {
                return new ByteArrayInputStream(new byte[]{42});
            }

            @Override
            public OutputStream getOutputStream() throws IOException {
                return new ByteArrayOutputStream();
            }
        };
    }
}
