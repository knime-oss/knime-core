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
package org.knime.core.monitor;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.knime.core.monitor.ProcessWatchdog.MemoryPressureListener;

/**
 * Tests for the memory-pressure API of the {@link ProcessWatchdog}: threshold system-property parsing, listener
 * registration and notification, and the pressure state.
 * <p>
 * Note that the watchdog polling loop itself is not running in this test environment (it requires a Linux system with
 * PSS support and a configured memory limit), so the pressure transitions are driven directly via
 * {@link ProcessWatchdog#updateMemoryPressure(long)}.
 *
 * @author Marc Lehner, KNIME GmbH, Konstanz, Germany
 */
final class ProcessWatchdogTest {

    private static final String TEST_PROPERTY = "knime.processwatchdog.test.fraction";

    /** A value that is above the pressure-enter threshold for every possible configuration. */
    private static final long ABOVE_ENTER_THRESHOLD = Long.MAX_VALUE;

    /** A value that is below the pressure-exit threshold for every possible configuration. */
    private static final long BELOW_EXIT_THRESHOLD = Long.MIN_VALUE;

    @AfterEach
    void cleanUp() {
        System.clearProperty(TEST_PROPERTY);
        // make sure no test leaves the watchdog singleton in a memory-pressure state
        ProcessWatchdog.getInstance().updateMemoryPressure(BELOW_EXIT_THRESHOLD);
    }

    //#region getFractionProperty

    @Test
    void testFractionPropertyUnsetUsesDefault() {
        assertEquals(0.42, ProcessWatchdog.getFractionProperty(TEST_PROPERTY, 0.42),
            "unset property should fall back to the default");
    }

    @Test
    void testFractionPropertyValidValues() {
        System.setProperty(TEST_PROPERTY, "0.5");
        assertEquals(0.5, ProcessWatchdog.getFractionProperty(TEST_PROPERTY, 0.75),
            "valid fraction should be parsed");
        System.setProperty(TEST_PROPERTY, "1");
        assertEquals(1.0, ProcessWatchdog.getFractionProperty(TEST_PROPERTY, 0.75),
            "1 is inside the valid range (0, 1]");
    }

    @Test
    void testFractionPropertyOutOfRangeUsesDefault() {
        System.setProperty(TEST_PROPERTY, "0");
        assertEquals(0.75, ProcessWatchdog.getFractionProperty(TEST_PROPERTY, 0.75),
            "0 is outside the valid range (0, 1]");
        System.setProperty(TEST_PROPERTY, "-0.5");
        assertEquals(0.75, ProcessWatchdog.getFractionProperty(TEST_PROPERTY, 0.75),
            "negative fractions are invalid");
        System.setProperty(TEST_PROPERTY, "1.5");
        assertEquals(0.75, ProcessWatchdog.getFractionProperty(TEST_PROPERTY, 0.75),
            "fractions above 1 are invalid");
    }

    @Test
    void testFractionPropertyNotANumberUsesDefault() {
        System.setProperty(TEST_PROPERTY, "not-a-number");
        assertEquals(0.65, ProcessWatchdog.getFractionProperty(TEST_PROPERTY, 0.65),
            "unparseable value should fall back to the default");
    }

    //#endregion

    //#region memory-pressure listeners

    @Test
    void testMemoryPressureTransitionsNotifyListeners() {
        final var watchdog = ProcessWatchdog.getInstance();
        watchdog.updateMemoryPressure(BELOW_EXIT_THRESHOLD); // known initial state
        final var listener = new CountingListener();
        try (var unregister = watchdog.registerMemoryPressureListener(listener)) {
            assertEquals(0, listener.m_enterCalls.get(), "not notified on registration without pressure");
            assertFalse(watchdog.isUnderMemoryPressure(), "no memory pressure initially");

            watchdog.updateMemoryPressure(ABOVE_ENTER_THRESHOLD);
            assertTrue(watchdog.isUnderMemoryPressure(), "under pressure after exceeding the enter threshold");
            assertEquals(1, listener.m_enterCalls.get(), "listener notified about entering pressure");
            assertEquals(0, listener.m_exitCalls.get(), "no exit notification yet");

            watchdog.updateMemoryPressure(ABOVE_ENTER_THRESHOLD);
            assertEquals(1, listener.m_enterCalls.get(), "not notified again while staying under pressure");

            watchdog.updateMemoryPressure(BELOW_EXIT_THRESHOLD);
            assertFalse(watchdog.isUnderMemoryPressure(), "pressure resolved below the exit threshold");
            assertEquals(1, listener.m_exitCalls.get(), "listener notified about exiting pressure");

            watchdog.updateMemoryPressure(BELOW_EXIT_THRESHOLD);
            assertEquals(1, listener.m_exitCalls.get(), "not notified again while staying without pressure");
        }
    }

    @Test
    void testListenerRegisteredUnderPressureIsNotifiedImmediately() {
        final var watchdog = ProcessWatchdog.getInstance();
        watchdog.updateMemoryPressure(ABOVE_ENTER_THRESHOLD);
        final var listener = new CountingListener();
        try (var unregister = watchdog.registerMemoryPressureListener(listener)) {
            assertEquals(1, listener.m_enterCalls.get(),
                "listener registered while under pressure should be notified immediately");
        }
    }

    @Test
    void testUnregisteredListenerIsNotNotified() {
        final var watchdog = ProcessWatchdog.getInstance();
        watchdog.updateMemoryPressure(BELOW_EXIT_THRESHOLD); // known initial state
        final var listener = new CountingListener();
        watchdog.registerMemoryPressureListener(listener).close();
        watchdog.updateMemoryPressure(ABOVE_ENTER_THRESHOLD);
        assertEquals(0, listener.m_enterCalls.get(), "unregistered listener should not be notified");
    }

    @Test
    void testThrowingListenerDoesNotAffectOtherListeners() {
        final var watchdog = ProcessWatchdog.getInstance();
        watchdog.updateMemoryPressure(BELOW_EXIT_THRESHOLD); // known initial state
        final var throwingListener = new MemoryPressureListener() {

            @Override
            public void onPressureEnter() {
                throw new IllegalStateException("enter");
            }

            @Override
            public void onPressureExit() {
                throw new IllegalStateException("exit");
            }
        };
        final var listener = new CountingListener();
        try (var unregisterThrowing = watchdog.registerMemoryPressureListener(throwingListener);
                var unregisterCounting = watchdog.registerMemoryPressureListener(listener)) {
            assertDoesNotThrow(() -> watchdog.updateMemoryPressure(ABOVE_ENTER_THRESHOLD),
                "listener exceptions must not escape to the watchdog");
            assertEquals(1, listener.m_enterCalls.get(), "other listeners are still notified about entering");
            assertDoesNotThrow(() -> watchdog.updateMemoryPressure(BELOW_EXIT_THRESHOLD),
                "listener exceptions must not escape to the watchdog");
            assertEquals(1, listener.m_exitCalls.get(), "other listeners are still notified about exiting");
        }
    }

    private static final class CountingListener implements MemoryPressureListener {

        private final AtomicInteger m_enterCalls = new AtomicInteger();

        private final AtomicInteger m_exitCalls = new AtomicInteger();

        @Override
        public void onPressureEnter() {
            m_enterCalls.incrementAndGet();
        }

        @Override
        public void onPressureExit() {
            m_exitCalls.incrementAndGet();
        }
    }

    //#endregion
}
