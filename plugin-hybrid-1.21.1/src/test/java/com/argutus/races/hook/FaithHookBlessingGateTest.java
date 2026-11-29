package com.argutus.races.hook;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audit HIGH-1 (1.4.6): the blessing seam's failure direction. The
 * turning gates (Door 3 accidental turning, Door 4 rite) may proceed
 * only on a KNOWN unblessed subject — an unreadable seam (UNKNOWN)
 * fails CLOSED, exactly as a live blessing blocks. The pre-1.4.6 seam
 * failed OPEN: a dead seam read every blessed subject as unblessed.
 */
class FaithHookBlessingGateTest {

    @Test
    void knownBlessedBlocks() {
        assertTrue(FaithHook.blocksTurning(FaithHook.BlessingStatus.BLESSED));
    }

    @Test
    void unknownBlocksFailClosed() {
        assertTrue(FaithHook.blocksTurning(FaithHook.BlessingStatus.UNKNOWN));
    }

    @Test
    void onlyKnownUnblessedAllows() {
        assertFalse(FaithHook.blocksTurning(FaithHook.BlessingStatus.UNBLESSED));
    }
}
