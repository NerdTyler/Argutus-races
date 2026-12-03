package com.argutus.races;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The NPC morph seam (1.4.17): Argutus NPCs resolves these reads on
 * RaceManager reflectively, exactly as ArgutusFaith resolves
 * hasRace(UUID) / lineageTurningMillis(UUID) — so the exact public
 * signatures are pinned here the way SeamReadsTest pins Faith's.
 * If a signature moves, this test fails before an NPCs build can
 * silently read "not morphed" forever.
 */
class MorphSeamTest {

    private static Method seam(String name, Class<?>... params) {
        try {
            Method m = RaceManager.class.getMethod(name, params);
            assertTrue(Modifier.isPublic(m.getModifiers()), name + " must be public");
            return m;
        } catch (NoSuchMethodException e) {
            fail("NPC morph seam missing: RaceManager#" + name);
            return null; // unreachable
        }
    }

    @Test
    void isMorphedSignature() {
        assertEquals(boolean.class, seam("isMorphed", UUID.class).getReturnType());
    }

    @Test
    void morphFormOfSignature() {
        assertEquals(String.class, seam("morphFormOf", UUID.class).getReturnType());
    }

    @Test
    void morphReadsHostileSignature() {
        assertEquals(boolean.class, seam("morphReadsHostile", UUID.class).getReturnType());
    }
}
