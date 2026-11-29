package com.argutus.races.hook;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audit HIGH-1 (1.4.6): the hook resolution discipline — transients
 * NEVER latch, genuine post-enable signature failures hard-cache,
 * success is terminal. This is the contract that replaces the
 * cache-first template in AnnalsHook / FaithHook / NpcsHook.
 */
class HookResolutionTest {

    @Test
    void startsPending() {
        HookResolution r = new HookResolution();
        assertEquals(HookResolution.State.PENDING, r.state());
        assertTrue(r.shouldAttempt());
        assertFalse(r.connected());
        assertFalse(r.hardFailed());
    }

    @Test
    void transientFailuresNeverLatch() {
        HookResolution r = new HookResolution();
        // Absent, not-yet-enabled, manager-null — any number of times.
        for (int i = 0; i < 50; i++) r.transientFailure();
        assertEquals(HookResolution.State.PENDING, r.state());
        assertTrue(r.shouldAttempt());
        // …and a later success still connects (the pre-1.4.6 hooks
        // latched the first transient as a permanent failure).
        r.success();
        assertTrue(r.connected());
    }

    @Test
    void genuineFailureHardCaches() {
        HookResolution r = new HookResolution();
        r.transientFailure();
        r.genuineFailure();
        assertEquals(HookResolution.State.HARD_FAILED, r.state());
        assertTrue(r.hardFailed());
        assertFalse(r.shouldAttempt());
        // Terminal: later transients do not reopen it.
        r.transientFailure();
        assertTrue(r.hardFailed());
    }

    @Test
    void successIsTerminal() {
        HookResolution r = new HookResolution();
        r.success();
        assertTrue(r.connected());
        assertFalse(r.shouldAttempt());
    }

    @Test
    void genuineFailureNeverDowngradesAConnectedHook() {
        HookResolution r = new HookResolution();
        r.success();
        r.genuineFailure();
        assertTrue(r.connected());
        assertFalse(r.hardFailed());
    }
}
