package com.argutus.races;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiPredicate;

/**
 * ARMOR STOW (1.4.21, Tyler's report 2026-12-07: "i am a bat now and
 * my armor is showing — please hide it"): the pure decisions behind
 * hiding a morphed player's armor.
 *
 * THE PROBLEM: the morph hide (MorphManager) removes the player from
 * every OTHER client's view and the invisibility skin covers the
 * player's own view of their body — but vanilla renders WORN ARMOR
 * through invisibility, so the morphed player's own third-person view
 * showed four armor pieces floating where the bat flies. The armor
 * was never on the proxy; it is the player's own equipment rendering.
 *
 * THE FIX (store-and-swap — this codebase does no packet work, so no
 * packet masking): on morph, the four armor pieces move into the
 * player's persisted races record (RaceStore's morph-stowed-armor)
 * and the slots clear; on unmorph they come back. THIS class decides
 * WHAT moves WHERE; MorphManager is the Bukkit hands. The pieces are
 * generic here so the whole decision table is unit-testable without
 * an ItemStack (the registry-era APIs cannot even construct one off
 * a live server).
 *
 * THE NO-LOSS CONTRACT: every stowed piece is accounted for exactly
 * once at restore — it lands back in its slot (PLACE), it is already
 * back (DISCARD: the crash-window twin, where the platform's own
 * player-data save restored the worn piece while the stow still
 * stood — the stow copy is dropped, never duplicated into the
 * inventory), or its slot is held by a DIFFERENT piece somebody put
 * there meanwhile (DISPLACE: the stowed piece takes its slot home
 * and the interloper is displaced to the inventory, dropping at the
 * player's feet only if the inventory has no room — never voided).
 * A restore consumes the stow whole: nothing lingers, nothing
 * doubles. The stow is written to disk BEFORE the slots clear, and
 * cleared only AFTER the pieces are placed — a crash in either
 * window resolves through the DISCARD rule, never through loss.
 */
public final class ArmorStowLogic {

    /** The four armor slots, in the record's fixed order (index = ordinal). */
    public enum Slot { HELMET, CHESTPLATE, LEGGINGS, BOOTS }

    public static final int SLOT_COUNT = 4;

    private ArmorStowLogic() {
    }

    /** Normalises any slot list to the fixed 4-slot shape: gaps become nulls, extras drop. */
    public static <T> List<T> fixed(List<T> in) {
        List<T> out = new ArrayList<>(SLOT_COUNT);
        for (int i = 0; i < SLOT_COUNT; i++) {
            out.add(in != null && i < in.size() ? in.get(i) : null);
        }
        return out;
    }

    /** True when the slot list holds at least one piece. */
    public static boolean hasAny(List<?> pieces) {
        if (pieces == null) return false;
        for (Object piece : pieces) if (piece != null) return true;
        return false;
    }

    /**
     * Which slot a piece belongs in, judged by its Bukkit type name —
     * the equip-block seam (a morphed player must not put armor back
     * on). Null when the item is not wearable armor: the four armor
     * families by suffix, the elytra (a chestplate), and the wearable
     * heads (skulls, heads, carved pumpkin ride the helmet slot).
     */
    public static Slot slotForTypeName(String typeName) {
        if (typeName == null) return null;
        String n = typeName.toUpperCase(Locale.ROOT);
        if (n.equals("ELYTRA")) return Slot.CHESTPLATE;
        if (n.endsWith("_CHESTPLATE")) return Slot.CHESTPLATE;
        if (n.endsWith("_LEGGINGS")) return Slot.LEGGINGS;
        if (n.endsWith("_BOOTS")) return Slot.BOOTS;
        if (n.endsWith("_HELMET") || n.endsWith("_SKULL") || n.endsWith("_HEAD")
                || n.equals("CARVED_PUMPKIN")) return Slot.HELMET;
        return null;
    }

    /**
     * The stow decision at morph time. {@code worn} is what the player
     * wears now; {@code existingStow} is a stow already standing in the
     * record (a form switch carries its stow across — the slots are
     * empty then, so nothing moves; the merge only matters on the
     * abnormal path where both hold pieces).
     */
    public record StowPlan<T>(List<T> newStow, List<Boolean> clearWorn, List<T> displaced) {
    }

    /**
     * Plans a stow: an existing stow piece always wins its slot (it is
     * the OLDER truth); a worn piece takes any slot the stow leaves
     * free and its slot clears; a worn piece whose slot the stow
     * already holds is DISPLACED (the hands route it to the inventory —
     * it is never voided and never overwrites the standing stow).
     */
    public static <T> StowPlan<T> planStow(List<T> worn, List<T> existingStow) {
        List<T> wornFixed = fixed(worn);
        List<T> stowFixed = fixed(existingStow);
        List<T> newStow = new ArrayList<>(SLOT_COUNT);
        List<Boolean> clearWorn = new ArrayList<>(SLOT_COUNT);
        List<T> displaced = new ArrayList<>();
        for (int i = 0; i < SLOT_COUNT; i++) {
            T standing = stowFixed.get(i);
            T wearing = wornFixed.get(i);
            if (standing != null) {
                newStow.add(standing);
                if (wearing != null) {
                    displaced.add(wearing);
                    clearWorn.add(true);
                } else {
                    clearWorn.add(false);
                }
            } else {
                newStow.add(wearing);
                clearWorn.add(wearing != null);
            }
        }
        return new StowPlan<>(newStow, clearWorn, displaced);
    }

    /** What happens to one stowed piece at restore time. */
    public enum RestoreAction {
        /** The slot is empty: the piece goes home. */
        PLACE,
        /** The slot already holds the SAME piece (the crash-window twin): the stow copy is dropped. */
        DISCARD,
        /** The slot holds a DIFFERENT piece: the stowed piece takes the slot; the worn piece is displaced to the overflow. */
        DISPLACE,
        /** Nothing was stowed in this slot. */
        NONE
    }

    /**
     * The restore decision: one action per slot, plus the overflow —
     * the pieces displaced OUT of their slots by a DISPLACE (the worn
     * interlopers, in slot order), which the hands route to the
     * inventory or the ground. Stowed pieces themselves never appear
     * here: each one is placed or discarded, exactly once.
     */
    public record RestorePlan<T>(List<RestoreAction> actions, List<T> overflow) {
    }

    /**
     * Plans a restore of {@code stowed} against what the player wears
     * NOW ({@code wornNow}); {@code samePiece} judges identity (the
     * hands pass ItemStack similarity + amount). Whatever the plan,
     * the stow is consumed whole — every piece is placed or
     * discarded, exactly once, and anything it displaces is listed
     * in the overflow for the hands to re-home.
     */
    public static <T> RestorePlan<T> planRestore(List<T> stowed, List<T> wornNow,
                                                 BiPredicate<T, T> samePiece) {
        List<T> stowFixed = fixed(stowed);
        List<T> wornFixed = fixed(wornNow);
        List<RestoreAction> actions = new ArrayList<>(SLOT_COUNT);
        List<T> overflow = new ArrayList<>();
        for (int i = 0; i < SLOT_COUNT; i++) {
            T piece = stowFixed.get(i);
            if (piece == null) {
                actions.add(RestoreAction.NONE);
                continue;
            }
            T current = wornFixed.get(i);
            if (current == null) {
                actions.add(RestoreAction.PLACE);
            } else if (samePiece != null && samePiece.test(piece, current)) {
                actions.add(RestoreAction.DISCARD);
            } else {
                actions.add(RestoreAction.DISPLACE);
                overflow.add(current);
            }
        }
        return new RestorePlan<>(actions, overflow);
    }
}
