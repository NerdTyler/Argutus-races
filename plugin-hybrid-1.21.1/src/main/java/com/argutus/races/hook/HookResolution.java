package com.argutus.races.hook;

/**
 * The hook resolution discipline (1.4.6, audit HIGH-1 — the proven
 * ArgutusNPCs 1.4.2 RetryableHook pattern, applied to Races' hooks).
 *
 * A hook resolution has exactly three states:
 *   PENDING     — not yet resolved; the next call retries.
 *   CONNECTED   — resolved successfully; terminal.
 *   HARD_FAILED — a GENUINE failure against an ENABLED target (a
 *                 reflective signature problem: the method/field the
 *                 hook needs does not exist on the target build);
 *                 cached and terminal, with a distinguishing log line
 *                 at the failure site.
 *
 * TRANSIENT outcomes — target plugin absent, present but not yet
 * enabled, or its manager() still null mid-enable — NEVER move the
 * state out of PENDING. The pre-1.4.6 hooks latched the first outcome
 * of any kind for the life of the JVM (cache-first), so one bad boot
 * ordering silently killed the seam until restart.
 *
 * Pure logic (no Bukkit) so the discipline itself is unit-testable.
 */
public final class HookResolution {

    public enum State { PENDING, CONNECTED, HARD_FAILED }

    private State state = State.PENDING;

    public State state() {
        return state;
    }

    /** True while another resolution attempt is allowed (not latched either way). */
    public boolean shouldAttempt() {
        return state == State.PENDING;
    }

    public boolean connected() {
        return state == State.CONNECTED;
    }

    public boolean hardFailed() {
        return state == State.HARD_FAILED;
    }

    /** Resolution succeeded: cache the success, terminally. */
    public void success() {
        state = State.CONNECTED;
    }

    /**
     * A genuine post-enable signature failure: hard-cache it, terminally.
     * A no-op once CONNECTED (a live hook is never downgraded by a late
     * probe failure).
     */
    public void genuineFailure() {
        if (state == State.PENDING) state = State.HARD_FAILED;
    }

    /**
     * A transient outcome (target absent / not yet enabled / manager
     * still null): deliberately a NO-OP — the state stays PENDING and
     * the next call retries. Exists so call sites state the outcome
     * explicitly instead of silently falling through.
     */
    public void transientFailure() {
        // Never latches, by design.
    }
}
