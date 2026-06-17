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

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URLConnection;

import org.knime.core.internal.MessageAwareException;
import org.knime.core.node.message.Message;
import org.knime.core.util.ExecutorWriteSovereignty;
import org.knime.core.util.HttpURLConnectionDecorator;
import org.knime.core.util.KnimeUrlType;

/**
 * {@link HttpURLConnectionDecorator} that blocks {@link #getOutputStream()} when the executor forbids implicit writes
 * to a KNIME Hub space (see {@link ExecutorWriteSovereignty}). Only relative-type ({@link KnimeUrlType#isRelative()})
 * HTTP(S) connections are wrapped; reads and everything else are forwarded to the delegate unchanged.
 *
 * @author Leonard Wörteler, KNIME GmbH, Konstanz, Germany
 */
final class SovereigntyAwareURLConnection extends HttpURLConnectionDecorator {

    private final boolean m_writeBlocked;

    private SovereigntyAwareURLConnection(final HttpURLConnection delegate, final boolean writeBlocked) {
        super(delegate);
        m_writeBlocked = writeBlocked;
    }

    /**
     * Wraps {@code delegate} iff the input URL was relative-type and the delegate is an {@link HttpURLConnection}.
     */
    static URLConnection maybeWrap(final URLConnection delegate, final KnimeUrlType inputUrlType) {
        return maybeWrap(delegate, inputUrlType, ExecutorWriteSovereignty.isHubSpaceWriteBlocked());
    }

    /** Overload taking the block decision explicitly, for unit testing without the executor environment. */
    static URLConnection maybeWrap(final URLConnection delegate, final KnimeUrlType inputUrlType,
        final boolean writeBlocked) {
        if (delegate instanceof HttpURLConnection http && inputUrlType != null && inputUrlType.isRelative()) {
            return new SovereigntyAwareURLConnection(http, writeBlocked);
        }
        return delegate;
    }

    @Override
    public OutputStream getOutputStream() throws IOException {
        if (m_writeBlocked) {
            throw new HubSpaceWriteBlockedException(Message.fromSummaryWithResolution(
                "Writing to \"" + getURL() + "\" is disabled on this executor: it resolves into a KNIME Hub space "
                    + "via a \"relative to\" location, and an administrator policy disables such implicit writes to "
                    + "Hub spaces.",
                "To write to a Hub space intentionally, use an explicit connection such as the Space Connector node."));
        }
        return super.getOutputStream();
    }

    /** {@link IOException} carrying a KNIME {@link Message} so the failing node shows a useful error. */
    private static final class HubSpaceWriteBlockedException extends IOException implements MessageAwareException {

        private final transient Message m_message;

        HubSpaceWriteBlockedException(final Message message) {
            super(Message.getSummaryFrom(message));
            m_message = message;
        }

        @Override
        public Message getKNIMEMessage() {
            return m_message;
        }
    }
}
