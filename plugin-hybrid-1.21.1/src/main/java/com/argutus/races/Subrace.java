package com.argutus.races;

import net.kyori.adventure.text.format.NamedTextColor;

import java.util.Locale;

/**
 * A subrace: an overlay carried ON TOP of a base race (SPEC "Subraces — the
 * Vampire overlay", Tyler 2026-11-27). The mechanism is general — one slot,
 * any content. VAMPIRISM was its first content (the standalone Vampire
 * race's trait package became this subrace's package); WEREWOLF is its
 * second (Tyler 2026-12-08, Races 1.4.23). The slot holds ONE value, so
 * the two curses are mutually exclusive by construction: a carrier of
 * one cannot be turned to the other until cured.
 */
public enum Subrace {
    VAMPIRE("Vampire", NamedTextColor.DARK_RED, "Summon Thrall",
            "Summon a random hostile mob (never creeper, never enderman) to fight for you for 30s. (90s cooldown)"),
    WEREWOLF("Werewolf", NamedTextColor.GOLD, "Pack Howl",
            "Summon 2 wolves to fight for you for 30s. (90s cooldown)");

    private final String displayName;
    private final NamedTextColor color;
    private final String signatureSpellName;
    private final String signatureSpellDesc;

    Subrace(String displayName, NamedTextColor color, String signatureSpellName, String signatureSpellDesc) {
        this.displayName = displayName;
        this.color = color;
        this.signatureSpellName = signatureSpellName;
        this.signatureSpellDesc = signatureSpellDesc;
    }

    public String getDisplayName() { return displayName; }
    public NamedTextColor getColor() { return color; }
    /** The signature active this subrace puts in the slot, overriding the base race's. */
    public String getSignatureSpellName() { return signatureSpellName; }
    public String getSignatureSpellDesc() { return signatureSpellDesc; }

    public static Subrace fromName(String s) {
        if (s == null) return null;
        try {
            return Subrace.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
