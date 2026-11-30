package com.argutus.races;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MenuHolderTest {

    // --------------------------------------------------- audit V11 (1.4.7)
    //
    // BACK from a confirm menu used to reopen the plain pick menu,
    // silently dropping the Vampire-subrace mode the flow started in.
    // The mode now rides in the ConfirmHolder and BACK reopens with it.

    @Test
    void confirmHolderCarriesPickMode() {
        var vampire = new MenuManager.ConfirmHolder(Race.DWARF, Subrace.VAMPIRE,
                MenuManager.PickHolder.Mode.VAMPIRE_SUBRACE);
        assertEquals(MenuManager.PickHolder.Mode.VAMPIRE_SUBRACE, vampire.mode());
        assertEquals(Subrace.VAMPIRE, vampire.subrace());
        assertEquals(Race.DWARF, vampire.race());

        var normal = new MenuManager.ConfirmHolder(Race.ELF, null,
                MenuManager.PickHolder.Mode.NORMAL);
        assertEquals(MenuManager.PickHolder.Mode.NORMAL, normal.mode());
        assertNull(normal.subrace());

        var owed = new MenuManager.ConfirmHolder(Race.HUMAN, Subrace.VAMPIRE,
                MenuManager.PickHolder.Mode.BASE_CHOICE);
        assertEquals(MenuManager.PickHolder.Mode.BASE_CHOICE, owed.mode());
    }

    // ---------------------------------------------------- audit V7 (1.4.7)
    //
    // The turning target picker: slot i offers to targets.get(i). That
    // mapping is the holder's whole contract with the click handler.

    @Test
    void turnPickHolderMapsSlotsToTargets() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        var holder = new MenuManager.TurnPickHolder(List.of(a, b));
        assertEquals(List.of(a, b), holder.targets());
        assertEquals(a, holder.targets().get(0));
        assertEquals(b, holder.targets().get(1));
    }
}
