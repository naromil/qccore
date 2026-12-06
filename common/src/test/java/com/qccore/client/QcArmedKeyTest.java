package com.qccore.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The anchor key's second press: a held key (whose key-repeat events vanilla turns into clicks) never confirms. */
class QcArmedKeyTest {

    /** One press as the tick loop sees it: true if it was fresh and confirmed the armed action. */
    private static boolean press(QcArmedKey key) {
        return key.fresh() && key.confirm();
    }

    @Test
    void holdingTheKeyArmsButNeverConfirms() {
        QcArmedKey key = new QcArmedKey(60);
        assertFalse(press(key), "the first press only arms");
        key.endTick(true);
        // key-repeat clicks while it is held, well inside the window
        for (int tick = 0; tick < 20; tick++) {
            assertFalse(key.fresh(), "a key-repeat click counted as a second press");
            key.endTick(true);
        }
    }

    @Test
    void aReleaseThenASecondPressConfirms() {
        QcArmedKey key = new QcArmedKey(60);
        assertFalse(press(key));
        key.endTick(true);
        key.endTick(false);
        assertTrue(press(key));
        key.endTick(false);
        assertFalse(press(key), "a confirm disarms: the next press arms again");
    }

    @Test
    void aQuickTapBetweenTicksCountsAsAFreshPress() {
        QcArmedKey key = new QcArmedKey(60);
        // pressed and released before each tick: the click arrives, the key is no longer down
        assertFalse(press(key));
        key.endTick(false);
        assertTrue(press(key));
    }

    @Test
    void theArmRunsOutWithTheWindow() {
        QcArmedKey key = new QcArmedKey(3);
        assertFalse(press(key));
        key.endTick(false);
        key.endTick(false);
        key.endTick(false);
        assertFalse(press(key), "a press after the window armed again instead of confirming");
    }

    @Test
    void twoClicksInOneTickAreOnePress() {
        QcArmedKey key = new QcArmedKey(60);
        assertFalse(press(key));
        assertFalse(key.fresh(), "a second click in the same tick counted");
    }
}
