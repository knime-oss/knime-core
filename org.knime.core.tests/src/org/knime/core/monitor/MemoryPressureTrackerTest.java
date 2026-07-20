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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.knime.core.monitor.ProcessWatchdog.MemoryPressureTracker;
import org.knime.core.monitor.ProcessWatchdog.MemoryPressureTracker.Transition;

/**
 * Tests for {@link MemoryPressureTracker}.
 *
 * @author Marc Lehner, KNIME GmbH, Konstanz, Germany
 */
final class MemoryPressureTrackerTest {

    private static final long MAX_KBYTES = 1000;

    private static MemoryPressureTracker createTracker() {
        return new MemoryPressureTracker(MAX_KBYTES, 0.75, 0.65);
    }

    @Test
    void testStartsWithoutPressure() {
        var tracker = createTracker();
        assertFalse(tracker.isUnderPressure());
        assertEquals(Transition.NONE, tracker.update(0));
        assertEquals(Transition.NONE, tracker.update(749));
        assertFalse(tracker.isUnderPressure());
    }

    @Test
    void testEntersPressureAtEnterThreshold() {
        var tracker = createTracker();
        assertEquals(Transition.ENTERED, tracker.update(750));
        assertTrue(tracker.isUnderPressure());
    }

    @Test
    void testStaysUnderPressureAboveExitThreshold() {
        var tracker = createTracker();
        tracker.update(800);
        assertEquals(Transition.NONE, tracker.update(700), "between exit and enter threshold");
        assertEquals(Transition.NONE, tracker.update(650), "exactly at exit threshold");
        assertTrue(tracker.isUnderPressure());
    }

    @Test
    void testExitsPressureBelowExitThreshold() {
        var tracker = createTracker();
        tracker.update(800);
        assertEquals(Transition.EXITED, tracker.update(649));
        assertFalse(tracker.isUnderPressure());
    }

    @Test
    void testReportsTransitionsOnlyOnce() {
        var tracker = createTracker();
        assertEquals(Transition.ENTERED, tracker.update(800));
        assertEquals(Transition.NONE, tracker.update(900));
        assertEquals(Transition.EXITED, tracker.update(100));
        assertEquals(Transition.NONE, tracker.update(100));
    }

    @Test
    void testReentersAfterExit() {
        var tracker = createTracker();
        tracker.update(800);
        tracker.update(100);
        assertEquals(Transition.ENTERED, tracker.update(760));
        assertTrue(tracker.isUnderPressure());
    }

    @Test
    void testExitFractionIsCappedByEnterFraction() {
        var tracker = new MemoryPressureTracker(MAX_KBYTES, 0.5, 0.9);
        assertEquals(Transition.ENTERED, tracker.update(500));
        assertEquals(Transition.NONE, tracker.update(600), "would exit if the exit threshold were above enter");
        assertEquals(Transition.EXITED, tracker.update(499));
    }
}
