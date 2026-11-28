package com.argutus.races;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired whenever a subrace is granted, through the ONE grant path
 * (RaceManager#grantSubrace). External systems — the hybrid's Vampirism mod
 * among them — may also REQUEST a grant via
 * RaceManager#grantSubraceFromHook; every grant in the game flows through
 * that single door and out this event. There is no passive spread path:
 * Door 3 accidental grants also flow through the same door, tagged
 * ACCIDENTAL_FEEDING, after their staged onset completes.
 */
public class SubraceGrantedEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID player;
    private final Subrace subrace;
    private final SubraceLogic.GrantSource source;
    private final UUID sire; // nullable

    public SubraceGrantedEvent(UUID player, Subrace subrace, SubraceLogic.GrantSource source, UUID sire) {
        this.player = player;
        this.subrace = subrace;
        this.source = source;
        this.sire = sire;
    }

    public UUID getPlayer() { return player; }
    public Subrace getSubrace() { return subrace; }
    public SubraceLogic.GrantSource getSource() { return source; }
    public UUID getSire() { return sire; }

    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
