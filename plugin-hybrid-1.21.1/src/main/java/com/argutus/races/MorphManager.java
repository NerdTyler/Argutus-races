package com.argutus.races;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Bat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDispenseArmorEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityCombustByBlockEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The morph runtime (1.4.17): who is in form, the proxy creatures, the
 * slow hunger burn, the manifestation omens, and the church beacons.
 * All DECISIONS live in MorphLogic/MorphForm (unit-tested); this class
 * is the Bukkit hands.
 *
 * THE SHAPE: while morphed the player is invisible (hidden from every
 * other player + an invisibility effect) and a REAL entity of the
 * form's type is glued to their position every tick. The proxy is a
 * genuine creature to the world — not invulnerable, not a display:
 * vanilla AI reacts to it by its real type (zombies hunt the iron
 * golem, an iron golem reads a blaze as hostile), and damage dealt to
 * it ROUTES to the player, which knocks them out of form like any
 * damage. The proxy has no AI of its own (it never wanders, burrows,
 * or fights — the no-attack trade-off applies to the shape itself),
 * is non-persistent, and drops nothing because it never dies: its
 * damage is intercepted and routed before it can fall.
 *
 * The PLAYER is never a target: mob targeting of a morphed player is
 * suppressed (MorphLogic.suppressMobTarget), and morphing clears the
 * targets of every mob already hunting them.
 *
 * Trade-offs in form (Tyler's rulings): no attacking, no block/entity
 * interaction; damage drains the form-health pool and knocks the shape
 * off when the pool empties. The plugin's own environmental burns
 * drain the pool in form like any other damage (demon water-acid) —
 * with one exception carved out by Tyler's ruling of 2026-12-05: a
 * VAMPIRE in an active morph form is sun-resistant, so the engine's
 * sun burn never reaches a morphed vampire at all (no hearts damage,
 * no pool drain). That ruling supersedes the original 1.4.17 line
 * that bat form was no sun shelter. The hunger burn is SLOW
 * (MorphLogic.foodPointsBurned at the configured minutes-per-point);
 * starving (food 0) drops the form.
 * There is NO shift cooldown — flickering is allowed.
 *
 * ARMOR (1.4.21): the hide above removes the player from other
 * clients entirely, but the morphed player's OWN third-person view
 * still rendered their worn armor — vanilla draws armor through the
 * invisibility skin, four pieces floating where the creature flies.
 * So a morph STOWS the armor: the four pieces move into the
 * persisted record (ArmorStowLogic decides, RaceManager/RaceStore
 * persist) and the slots clear for the shape's whole life; unmorph
 * restores them, and a stow that outlives its session (relog,
 * restart, death) restores at the next join/respawn instead. While
 * morphed, putting armor back on is refused at every door (click,
 * drag, dispenser; the right-click door was already shut with all
 * interaction in form), so a restore can never collide.
 */
public class MorphManager implements Listener, Runnable {

    /** One live morph: the form, its proxy creature, the hunger ledger, and the form-health pool. */
    private static final class Active {
        final MorphForm form;
        Entity proxy;
        final long sinceMillis;
        long burnedPoints;
        /** The form-health pool (Tyler's combat ruling): the creature's vanilla HP, drained before the player's. */
        double pool;
        Active(MorphForm form, Entity proxy, long sinceMillis) {
            this.form = form;
            this.proxy = proxy;
            this.sinceMillis = sinceMillis;
            this.pool = form.formHealth();
        }
    }

    /** A remembered pool: re-morphing inside the refill window restores the drained pool (no flicker-refill). */
    private record PoolMemory(double remaining, long atMillis) {
    }

    private final ArgutusRaces plugin;
    private final Map<UUID, Active> active = new HashMap<>();
    private final Map<UUID, UUID> proxyOwners = new HashMap<>(); // proxy entity id -> player id
    private final Map<String, PoolMemory> poolMemory = new HashMap<>();
    private final Map<UUID, String> priorTeams = new HashMap<>();
    private final Map<UUID, Long> volleyReadyAt = new HashMap<>();
    private final Set<UUID> profileStrikes = new HashSet<>();
    private final NamespacedKey keyRelicForm;
    private final Set<UUID> omenServedThisSession = new HashSet<>();
    private final NamespacedKey keyMorphSpeed;

    private long tickCount = 0;
    private List<com.argutus.races.hook.FaithHook.TempleInfo> templeSnapshot = List.of();
    private Map<String, MorphChurchStore.ChurchEntry> churchSnapshot = Map.of();

    public MorphManager(ArgutusRaces plugin) {
        this.plugin = plugin;
        this.keyMorphSpeed = new NamespacedKey(plugin, "morph_speed");
        this.keyRelicForm = new NamespacedKey(plugin, "relic_form");
    }

    private RaceManager manager() {
        return plugin.getRaceManager();
    }

    // ------------------------------------------------------------- queries

    public boolean isMorphed(UUID uuid) {
        return uuid != null && active.containsKey(uuid);
    }

    /** The live form of a morphed player (the NPC seam's read), or null. */
    public MorphForm activeForm(UUID uuid) {
        Active a = uuid == null ? null : active.get(uuid);
        return a == null ? null : a.form;
    }


    // ------------------------------------------------------------ morph in

    /**
     * /morph — the toggle. Returns a player-facing refusal line,
     * or null when the toggle happened (the caller stays silent; this
     * class messages the player directly for both directions).
     */
    public void toggleMorph(Player player) {
        UUID uuid = player.getUniqueId();
        if (isMorphed(uuid)) {
            if (forcedWolfRefuses(player)) return;
            unmorph(player, true);
            return;
        }
        if (manager().formOf(uuid) == null && !manager().isVampire(uuid)) {
            player.sendMessage(Component.text(
                    MorphLogic.denialLine(MorphLogic.DenialKind.NO_SHAPE), NamedTextColor.GRAY));
            return;
        }
        MorphForm form = manager().defaultForm(uuid);
        if (form == null) {
            // A locked player is always TOLD (never a silent no-op):
            // the denial kind is pure logic — born-with-it for the
            // giftless, the sire-line named for a blocked vampire.
            MorphLogic.DenialKind denial = MorphLogic.denialFor(true,
                    manager().isVampire(uuid), manager().hasLineageSire(uuid));
            player.sendMessage(Component.text(
                    MorphLogic.denialLine(denial), NamedTextColor.GRAY));
            return;
        }
        morph(player, form);
    }

    /**
     * THE FULL-MOON REFUSAL (1.4.23): while the moon holds a werewolf
     * in wolf form, a voluntary shed/switch is refused until dawn.
     * Internal unmorphs (death, cure, form-pool break) do NOT pass
     * through here — they call unmorph directly, and the engine
     * re-forces the shape on its next tick while the moon still holds.
     */
    private boolean forcedWolfRefuses(Player player) {
        UUID uuid = player.getUniqueId();
        if (activeForm(uuid) == MorphForm.WOLF && manager().isWolfForced(uuid)) {
            player.sendMessage(Component.text(
                    "The full moon holds you in the wolf's shape — you cannot shed it until dawn.",
                    NamedTextColor.GOLD));
            return true;
        }
        return false;
    }

    /**
     * The engine's forced entry (1.4.23): puts the WOLF shape on a
     * werewolf the moon has claimed, switching out of any other shape.
     * The curse itself is the unlock, so no accessibility check stands
     * here — WerewolfLogic.forced is the gate, already decided.
     */
    public void forceWolfForm(Player player) {
        UUID uuid = player.getUniqueId();
        if (activeForm(uuid) == MorphForm.WOLF) return;
        if (isMorphed(uuid)) unmorph(player, false, false);
        morph(player, MorphForm.WOLF);
    }

    /** /morph <form>: take a SPECIFIC earned form — or be told, per-form, why it is not yours. */
    public void toggleMorph(Player player, MorphForm form) {
        UUID uuid = player.getUniqueId();
        if (isMorphed(uuid)) {
            if (forcedWolfRefuses(player)) return;
            if (activeForm(uuid) == form) {
                unmorph(player, true);
            } else if (manager().canMorphForm(uuid, form)) {
                // A form switch keeps the armor stowed throughout:
                // the stow carries across, the new morph's own stow
                // pass finds the slots already empty.
                unmorph(player, false, false);
                morph(player, form);
            } else {
                player.sendMessage(Component.text(MorphLogic.formDenialLine(form,
                        manager().isVampire(uuid), manager().hasLineageSire(uuid)), NamedTextColor.GRAY));
            }
            return;
        }
        if (!manager().canMorphForm(uuid, form)) {
            player.sendMessage(Component.text(MorphLogic.formDenialLine(form,
                    manager().isVampire(uuid), manager().hasLineageSire(uuid)), NamedTextColor.GRAY));
            return;
        }
        morph(player, form);
    }

    private void morph(Player player, MorphForm form) {
        UUID uuid = player.getUniqueId();
        Entity proxy = spawnProxy(player, form);
        Active created = new Active(form, proxy, System.currentTimeMillis());
        // The pool remembers a recent draining (no flicker-refill):
        // re-morph inside the refill window resumes the old pool.
        PoolMemory memory = poolMemory.get(uuid + ":" + form.name());
        long refillMillis = plugin.getConfig().getLong("morph.combat.pool-refill-seconds", 60L) * 1000L;
        if (memory != null && System.currentTimeMillis() - memory.atMillis() < refillMillis) {
            created.pool = Math.min(form.formHealth(), memory.remaining());
        }
        active.put(uuid, created);
        if (proxy != null) proxyOwners.put(proxy.getUniqueId(), uuid);
        // The shape wears no armor (1.4.21): stow the four pieces
        // into the persisted record and clear the slots.
        stowArmor(player);
        hideNameTag(player);

        // Invisible: hidden from every other player's client outright
        // (armor and held items included — a potion alone would leave
        // those floating), plus the effect as a second skin. The hide
        // is not a one-time write: slowTick and the tracker-invalidating
        // events re-assert it for the shape's whole life (1.4.20).
        hideFromOthers(player);
        player.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY,
                20 * 60 * 60, 0, false, false, false));

        // The shape's own size (1.4.16 mechanism): the SCALE base value.
        AttributeInstance scale = player.getAttribute(Attribute.GENERIC_SCALE);
        if (scale != null) {
            scale.setBaseValue(MorphLogic.morphScale(form, morphScaleConfig(form)));
        }
        // The shape's gait.
        if (form.flies()) {
            if (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE) {
                player.setAllowFlight(true);
            }
            player.setFlySpeed(form.flySpeed());
        } else if (form.walkSpeedMultiplier() != 1.0) {
            AttributeInstance speed = player.getAttribute(Attribute.GENERIC_MOVEMENT_SPEED);
            if (speed != null) {
                removeMorphSpeed(speed);
                speed.addModifier(new AttributeModifier(keyMorphSpeed,
                        form.walkSpeedMultiplier() - 1.0,
                        AttributeModifier.Operation.MULTIPLY_SCALAR_1, EquipmentSlotGroup.ANY));
            }
        }
        // Nothing hunts the person any more — the shape is what the world sees now.
        for (Entity near : player.getNearbyEntities(48, 32, 48)) {
            if (near instanceof Mob mob && mob.getTarget() == player) mob.setTarget(null);
        }
        manager().markMorphUsed(uuid, form);
        omenServedThisSession.remove(uuid);
        player.sendMessage(Component.text("You take the shape of the " + form.displayName() + ".",
                manager().colorOf(uuid)));
    }

    private double morphScaleConfig(MorphForm form) {
        return plugin.getConfig().getDouble(
                "morph.scale." + form.name().toLowerCase(java.util.Locale.ROOT), Double.NaN);
    }

    private Entity spawnProxy(Player player, MorphForm form) {
        EntityType type;
        try {
            type = EntityType.valueOf(form.entityTypeName());
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Morph: unknown entity type " + form.entityTypeName());
            return null;
        }
        Entity entity = player.getWorld().spawnEntity(player.getLocation(), type);
        entity.setPersistent(false);
        entity.setSilent(true);
        entity.setGravity(false); // glued by teleport every tick; gravity would only jitter
        entity.setInvulnerable(false); // a genuine creature — damage routes to the player instead
        if (entity instanceof Mob mob) {
            mob.setAI(false); // never wanders, burrows, or fights: the shape is not a weapon
            mob.setAware(false);
            mob.setTarget(null);
        }
        if (entity instanceof LivingEntity living) {
            living.setCollidable(false);
            living.setRemoveWhenFarAway(false);
        }
        // A bat spawns roosting (resting flag set) and, its AI being
        // off, would hang upside down forever — mid-flight included
        // (1.4.19). Start it in the player's own state; the tick
        // keeps it synced from there.
        if (entity instanceof Bat bat) {
            bat.setAwake(MorphLogic.batAwake(player.isOnGround()));
        }
        return entity;
    }

    // ----------------------------------------------------------- morph out

    /** Sheds the shape: proxy removed, visibility/size/gait restored through the normal attribute write. */
    public void unmorph(Player player, boolean announce) {
        unmorph(player, announce, true);
    }

    /**
     * The unmorph body. {@code restoreArmor} is false only where the
     * armor must NOT come back yet: a form switch (the new shape
     * keeps it stowed) and death (the stow stands in the record and
     * the respawn restores it — the armor never enters the death
     * drops, so it can neither scatter nor double).
     */
    private void unmorph(Player player, boolean announce, boolean restoreArmor) {
        UUID uuid = player.getUniqueId();
        Active a = active.remove(uuid);
        if (a == null) return;
        poolMemory.put(uuid + ":" + a.form.name(), new PoolMemory(a.pool, System.currentTimeMillis()));
        restoreNameTag(player);
        if (a.proxy != null) {
            proxyOwners.remove(a.proxy.getUniqueId());
            a.proxy.remove();
        }
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!viewer.equals(player)) viewer.showPlayer(plugin, player);
        }
        player.removePotionEffect(PotionEffectType.INVISIBILITY);
        AttributeInstance speed = player.getAttribute(Attribute.GENERIC_MOVEMENT_SPEED);
        if (speed != null) removeMorphSpeed(speed);
        if (a.form.flies()) player.setFlySpeed(0.1f);
        // Race height + race flight permission, exactly as any join writes them.
        manager().applyAttributes(player);
        // The armor comes home (1.4.21) — after the shape is fully
        // off, so nothing about the form can refuse it.
        if (restoreArmor) restoreArmor(player);
        if (announce) {
            player.sendMessage(Component.text("You shed the shape of the " + a.form.displayName() + ".",
                    NamedTextColor.GRAY));
        }
    }

    // ------------------------------------------------------------ armor stow

    /** The four worn pieces in ArmorStowLogic.Slot order (helmet first); nulls for bare slots. */
    private static List<ItemStack> wornArmor(Player player) {
        PlayerInventory inv = player.getInventory();
        return Arrays.asList(inv.getHelmet(), inv.getChestplate(), inv.getLeggings(), inv.getBoots());
    }

    private static void setArmorSlot(Player player, ArmorStowLogic.Slot slot, ItemStack piece) {
        PlayerInventory inv = player.getInventory();
        switch (slot) {
            case HELMET -> inv.setHelmet(piece);
            case CHESTPLATE -> inv.setChestplate(piece);
            case LEGGINGS -> inv.setLeggings(piece);
            case BOOTS -> inv.setBoots(piece);
        }
    }

    /**
     * Morph-in: the armor goes into the persisted record and the
     * slots clear. The record write lands FIRST (setStowedArmor +
     * save) — only then do the slots empty — so no crash window can
     * lose a piece: the worst case is a piece in both places, which
     * the restore's DISCARD rule resolves without duplicating.
     */
    private void stowArmor(Player player) {
        UUID uuid = player.getUniqueId();
        List<ItemStack> worn = wornArmor(player);
        ItemStack[] standing = manager().stowedArmorOf(uuid);
        ArmorStowLogic.StowPlan<ItemStack> plan = ArmorStowLogic.planStow(worn,
                standing == null ? null : Arrays.asList(standing));
        if (!ArmorStowLogic.hasAny(plan.newStow()) && plan.displaced().isEmpty()) return;
        manager().setStowedArmor(uuid, plan.newStow().toArray(new ItemStack[0]));
        manager().save();
        for (ArmorStowLogic.Slot slot : ArmorStowLogic.Slot.values()) {
            if (plan.clearWorn().get(slot.ordinal())) setArmorSlot(player, slot, null);
        }
        for (ItemStack displaced : plan.displaced()) giveOrDrop(player, displaced);
    }

    /**
     * The armor comes back: every stowed piece takes its slot home
     * (PLACE into an empty slot; DISPLACE — a piece somebody put
     * there meanwhile is pushed out to the inventory, dropping at
     * the player's feet only if the inventory is full), or is
     * recognised as already home (DISCARD) — exactly once each — and
     * only then is the record's stow cleared, so a crash mid-restore
     * replays into the DISCARD rule rather than a duplicate. A no-op
     * when no stow stands.
     */
    private void restoreArmor(Player player) {
        UUID uuid = player.getUniqueId();
        ItemStack[] stowed = manager().stowedArmorOf(uuid);
        if (stowed == null) return;
        ArmorStowLogic.RestorePlan<ItemStack> plan = ArmorStowLogic.planRestore(
                Arrays.asList(stowed), wornArmor(player),
                (a, b) -> a.isSimilar(b) && a.getAmount() == b.getAmount());
        for (ArmorStowLogic.Slot slot : ArmorStowLogic.Slot.values()) {
            ArmorStowLogic.RestoreAction action = plan.actions().get(slot.ordinal());
            if (action == ArmorStowLogic.RestoreAction.PLACE
                    || action == ArmorStowLogic.RestoreAction.DISPLACE) {
                setArmorSlot(player, slot, stowed[slot.ordinal()]);
            }
        }
        for (ItemStack overflow : plan.overflow()) giveOrDrop(player, overflow);
        manager().setStowedArmor(uuid, null);
        manager().save();
    }

    /** Inventory first; whatever does not fit drops at the player's feet. Nothing is voided. */
    private static void giveOrDrop(Player player, ItemStack piece) {
        if (piece == null) return;
        for (ItemStack leftover : player.getInventory().addItem(piece).values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), leftover);
        }
    }

    private void removeMorphSpeed(AttributeInstance speed) {
        Iterator<AttributeModifier> it = speed.getModifiers().iterator();
        while (it.hasNext()) {
            if (it.next().getKey().equals(keyMorphSpeed)) it.remove();
        }
    }

    /** Silent teardown of one morph whose player is gone (quit/disable): no attribute writes to a departing player. */
    private void teardown(UUID uuid) {
        Active a = active.remove(uuid);
        if (a != null) {
            poolMemory.put(uuid + ":" + a.form.name(), new PoolMemory(a.pool, System.currentTimeMillis()));
            Player gone = Bukkit.getPlayer(uuid);
            if (gone != null) restoreNameTag(gone);
            if (a.proxy != null) {
                proxyOwners.remove(a.proxy.getUniqueId());
                a.proxy.remove();
            }
        }
        omenServedThisSession.remove(uuid);
    }

    // ---------------------------------------------------------- visibility

    /**
     * Hides one morphed player from every other online player — the
     * whole player (model, armor, held items; the nametag has its own
     * suppression below). The morphed player's own view is untouched:
     * a player is never hidden from themselves.
     */
    private void hideFromOthers(Player player) {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!viewer.equals(player)) viewer.hidePlayer(plugin, player);
        }
    }

    /** Hides every currently-morphed player from one viewer (a joiner, a respawned witness). */
    private void hideMorphedFrom(Player viewer) {
        for (UUID uuid : active.keySet()) {
            Player morphed = Bukkit.getPlayer(uuid);
            if (morphed != null && !morphed.equals(viewer)) viewer.hidePlayer(plugin, morphed);
        }
    }

    /**
     * THE RE-ASSERT (1.4.20): recomputes the full hide bookkeeping
     * (MorphLogic.hidePairs) from the live sets and writes every pair
     * again. hidePlayer on a pair that already holds is a cheap no-op
     * on a well-behaved platform; on one whose entity tracker silently
     * rebuilt the pair's view (range re-entry, world change, respawn),
     * this is the write that closes the gap. Called on every
     * tracker-invalidating event; slowTick additionally re-asserts
     * each shape's own hide once a second as the backstop, so no
     * single missed event can leave a body standing beside its proxy.
     */
    private void reassertHides() {
        Map<UUID, Player> byId = new HashMap<>();
        for (Player p : Bukkit.getOnlinePlayers()) byId.put(p.getUniqueId(), p);
        for (MorphLogic.HidePair pair : MorphLogic.hidePairs(byId.keySet(), active.keySet())) {
            Player viewer = byId.get(pair.viewer());
            Player morphed = byId.get(pair.morphed());
            if (viewer != null && morphed != null) viewer.hidePlayer(plugin, morphed);
        }
    }

    // ------------------------------------------------------------- nametags

    private static final String MORPH_TEAM = "argutus_morph";

    /**
     * NAMETAG SUPPRESSION (Tyler's ruling): while morphed, the
     * player's nametag is FULLY hidden — a scoreboard team with
     * NameTagVisibility NEVER on the main scoreboard (the races
     * codebase runs no team system of its own, so nothing fights it;
     * a prior team membership is captured and restored on unmorph).
     * The proxy creature NEVER carries a custom name (spawnProxy sets
     * none): to every look-at tool it is an ordinary creature.
     */
    private void hideNameTag(Player player) {
        try {
            Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
            Team team = board.getTeam(MORPH_TEAM);
            if (team == null) team = board.registerNewTeam(MORPH_TEAM);
            team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
            Team prior = board.getPlayerTeam(player);
            if (prior != null && !prior.getName().equals(MORPH_TEAM)) {
                priorTeams.put(player.getUniqueId(), prior.getName());
            }
            team.addEntry(player.getName());
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Morph: nametag suppression failed for " + player.getName() + ": " + e.getMessage());
        }
    }

    private void restoreNameTag(Player player) {
        try {
            Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
            Team team = board.getTeam(MORPH_TEAM);
            if (team != null) team.removeEntry(player.getName());
            String priorName = priorTeams.remove(player.getUniqueId());
            if (priorName != null) {
                Team prior = board.getTeam(priorName);
                if (prior != null) prior.addEntry(player.getName());
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Morph: nametag restore failed for " + player.getName() + ": " + e.getMessage());
        }
    }

    /** Plugin disable: every shape comes off, every proxy goes home. */
    public void shutdown() {
        for (UUID uuid : new ArrayList<>(active.keySet())) teardown(uuid);
    }

    // ---------------------------------------------------------------- tick

    @Override
    public void run() {
        tickCount++;
        boolean slow = tickCount % 20L == 0L; // ~1 second
        for (UUID uuid : new ArrayList<>(active.keySet())) {
            Player player = Bukkit.getPlayer(uuid);
            Active a = active.get(uuid);
            if (player == null || a == null) {
                teardown(uuid);
                continue;
            }
            // The proxy follows the person across worlds (respawn it there).
            if (a.proxy == null || !a.proxy.isValid() || a.proxy.getWorld() != player.getWorld()) {
                if (a.proxy != null) {
                    proxyOwners.remove(a.proxy.getUniqueId());
                    a.proxy.remove();
                }
                a.proxy = spawnProxy(player, a.form);
                if (a.proxy != null) proxyOwners.put(a.proxy.getUniqueId(), uuid);
            }
            if (a.proxy != null) a.proxy.teleport(player.getLocation());
            // The bat's pose is a flag, not a physics result: sync it
            // from the player's ground contact every tick, or a flying
            // bat keeps its roosting hang (1.4.19).
            if (a.proxy instanceof Bat bat) {
                boolean awake = MorphLogic.batAwake(player.isOnGround());
                if (bat.isAwake() != awake) bat.setAwake(awake);
            }
            if (slow) slowTick(player, a);
        }
        if (slow) {
            for (Player online : Bukkit.getOnlinePlayers()) deliverOmenIfPending(online);
            featTickAll();
        }
        if (tickCount % 40L == 0L) beaconTick();
    }

    private void slowTick(Player player, Active a) {
        UUID uuid = player.getUniqueId();
        // Re-assert the HIDE and the invisibility skin on the same
        // discipline as size/flight below (1.4.20): the hide was
        // written once at morph time and any tracker rebuild since —
        // the shape flying out of and back into a witness's tracking
        // range above all — silently unmade it, leaving the player
        // visible beside their own proxy. Re-writing it every second
        // bounds any such leak to a blink; the skin is refreshed
        // before its fixed hour can run out under a long-held shape.
        hideFromOthers(player);
        PotionEffect invis = player.getPotionEffect(PotionEffectType.INVISIBILITY);
        if (MorphLogic.invisibilityNeedsRefresh(invis == null, invis == null ? 0L : invis.getDuration())) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY,
                    20 * 60 * 60, 0, false, false, false));
        }
        // Re-assert the shape's size/flight against outside writes (respawn etc.).
        AttributeInstance scale = player.getAttribute(Attribute.GENERIC_SCALE);
        double want = MorphLogic.morphScale(a.form, morphScaleConfig(a.form));
        if (scale != null && Math.abs(scale.getBaseValue() - want) > 1e-9) scale.setBaseValue(want);
        if (a.form.flies()
                && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE)
                && !player.getAllowFlight()) {
            player.setAllowFlight(true);
        }
        // The Dolphin's gift, only while it swims.
        if (a.form.swimmer() && player.isInWater()) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.DOLPHINS_GRACE, 60, 0, false, false, false));
        }
        // THE SLOW BURN: food points at the configured minutes-per-point.
        // Starving drops the shape (checked first — a body at food 0
        // cannot hold another shape, however the hunger got there).
        if (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE) {
            if (player.getFoodLevel() <= 0) {
                unmorph(player, false);
                player.sendMessage(Component.text("Hunger tears the shape from you.", NamedTextColor.RED));
                return;
            }
            long perPoint = Math.max(1L,
                    plugin.getConfig().getLong("morph.hunger-minutes-per-point", 12L)) * 60_000L;
            long due = MorphLogic.foodPointsBurned(System.currentTimeMillis() - a.sinceMillis, perPoint);
            while (a.burnedPoints < due) {
                if (player.getFoodLevel() <= 0) {
                    unmorph(player, false);
                    player.sendMessage(Component.text("Hunger tears the shape from you.", NamedTextColor.RED));
                    return;
                }
                player.setFoodLevel(player.getFoodLevel() - 1);
                a.burnedPoints++;
            }
        }
    }

    // ---------------------------------------------------------------- omens

    /**
     * The manifestation omen: a carrier gets NO badge and NO menu entry —
     * they dream it. Delivered once per session (join, after sleep, or
     * when the roll lands mid-session) until their first morph.
     */
    public void deliverOmenIfPending(Player player) {
        UUID uuid = player.getUniqueId();
        if (omenServedThisSession.contains(uuid)) return;
        if (manager().morphUsed(uuid)) return;
        // The omen dreams whichever form was BORN in them (per-form
        // manifestation): the base shape first, then a vampire's bat.
        MorphForm form = null;
        MorphForm base = manager().baseFormOf(uuid);
        if (base != null && "MANIFESTATION".equals(manager().morphSourceOf(uuid, base))) {
            form = base;
        } else if (manager().isVampire(uuid)
                && "MANIFESTATION".equals(manager().morphSourceOf(uuid, MorphForm.BAT))) {
            form = MorphForm.BAT;
        }
        if (form == null) return;
        omenServedThisSession.add(uuid);
        player.sendMessage(Component.text(form.omenLine(), NamedTextColor.DARK_PURPLE)
                .append(Component.text(" " + MorphLogic.OMEN_FRAMING, NamedTextColor.DARK_PURPLE))
                .append(Component.text("  (/morph)", NamedTextColor.GRAY)));
    }

    // -------------------------------------------------------------- feats

    // THEMATIC FEATS (avenue 5): quiet counters, lived in TRUE shape
    // (feats are the body's own education — morph time doesn't count).
    // Fractional progress gathers here and flushes to the persisted
    // record in whole units; completion grants the form (FEAT).
    private final Map<UUID, org.bukkit.Location> featLastLoc = new HashMap<>();
    private final Map<UUID, Map<String, Double>> featMemory = new HashMap<>();
    private final Map<UUID, Integer> nightExposedSeconds = new HashMap<>();
    private final Map<UUID, Integer> vigilSeconds = new HashMap<>();
    private final Map<UUID, Integer> allaySeconds = new HashMap<>();

    private boolean featsEnabled() {
        return plugin.getConfig().getBoolean("morph.avenues.feats.enabled", true);
    }

    private long featThreshold(AvenueLogic.FeatDef def) {
        return plugin.getConfig().getLong("morph.avenues.feats.thresholds." + def.key(), def.defaultThreshold());
    }

    /** Adds feat progress (fractional ok); flushes whole units to the record and grants on completion. */
    private void featAdd(Player player, AvenueLogic.FeatDef def, double delta) {
        if (def == null || delta <= 0) return;
        UUID uuid = player.getUniqueId();
        if (manager().hasFormStored(uuid, def.form())) return;
        Map<String, Double> memory = featMemory.computeIfAbsent(uuid, k -> new HashMap<>());
        double gathered = memory.getOrDefault(def.key(), 0.0) + delta;
        long whole = (long) Math.floor(gathered);
        if (whole < 1) {
            memory.put(def.key(), gathered);
            return;
        }
        memory.put(def.key(), gathered - whole);
        long total = manager().addFeatProgress(uuid, def.key(), whole);
        if (AvenueLogic.featComplete(total, featThreshold(def))) {
            manager().grantForm(uuid, def.form(), "FEAT");
            player.sendMessage(Component.text(def.name() + " — something in you answers. The shape of the "
                    + def.form().displayName() + " is yours now. (/morph "
                    + def.form().name().toLowerCase(java.util.Locale.ROOT) + ")", NamedTextColor.GOLD));
            plugin.getAnnalsHook().record("MORPH_FEAT",
                    player.getName() + " earned the shape of the " + def.form().displayName()
                            + " by the feat: " + def.name() + ".");
        }
    }

    /** Altitude feats keep a high-water mark instead of a sum. */
    private void featHighWater(Player player, AvenueLogic.FeatDef def, double value) {
        UUID uuid = player.getUniqueId();
        if (manager().hasFormStored(uuid, def.form())) return;
        long stored = manager().featProgress(uuid, def.key());
        if (value > stored) featAdd(player, def, value - stored);
    }

    private void featTickAll() {
        if (!featsEnabled()) return;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isMorphed(player.getUniqueId()) || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) continue;
            try {
                featTick(player);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Morph feats: tick failed for " + player.getName() + ": " + e.getMessage());
            }
        }
    }

    private void featTick(Player player) {
        UUID uuid = player.getUniqueId();
        org.bukkit.Location loc = player.getLocation();
        org.bukkit.Location last = featLastLoc.put(uuid, loc.clone());
        double moved = 0;
        if (last != null && last.getWorld() == loc.getWorld()) {
            moved = Math.sqrt(Math.pow(loc.getX() - last.getX(), 2) + Math.pow(loc.getZ() - last.getZ(), 2));
            if (moved > 64) moved = 0; // a teleport is not a journey
        }
        boolean inWater = player.isInWater();
        if (inWater && moved > 0) {
            featAdd(player, AvenueLogic.featFor(MorphForm.DOLPHIN), moved);
        }
        if (player.isOnGround() && moved > 0) {
            featAdd(player, AvenueLogic.featFor(MorphForm.HORSE), moved);
            if (player.isSprinting()) featAdd(player, AvenueLogic.featFor(MorphForm.RABBIT), moved);
        }
        // Baptism of Fire: seconds standing in lava.
        if (loc.getBlock().getType() == org.bukkit.Material.LAVA) {
            featAdd(player, AvenueLogic.featFor(MorphForm.BLAZE), 1.0);
        }
        // High Roost: airborne altitude. The Summit: grounded altitude.
        if (!player.isOnGround() && !inWater) featHighWater(player, AvenueLogic.featFor(MorphForm.PARROT), loc.getY());
        if (player.isOnGround()) featHighWater(player, AvenueLogic.featFor(MorphForm.GOAT), loc.getY());
        // The Long Vigil: minutes near villagers.
        boolean nearVillager = false;
        boolean nearAllay = false;
        for (Entity near : player.getNearbyEntities(16, 8, 16)) {
            if (near instanceof org.bukkit.entity.Villager) nearVillager = true;
            if (near.getType() == EntityType.ALLAY) nearAllay = true;
        }
        if (nearVillager) {
            int seconds = vigilSeconds.merge(uuid, 1, Integer::sum);
            if (seconds >= 60) {
                vigilSeconds.put(uuid, 0);
                featAdd(player, AvenueLogic.featFor(MorphForm.IRON_GOLEM), 1.0);
            }
        }
        if (nearAllay) {
            int seconds = allaySeconds.merge(uuid, 1, Integer::sum);
            if (seconds >= 5) {
                allaySeconds.put(uuid, 0);
                featAdd(player, AvenueLogic.featFor(MorphForm.ALLAY), 5.0);
            }
        }
        // The Night Vigil: exposed seconds across one night, judged at dawn.
        long time = player.getWorld().getTime();
        boolean night = time >= 13000 && time <= 23500;
        if (night) {
            int sky = loc.getBlock().getLightFromSky();
            if (sky >= 15) nightExposedSeconds.merge(uuid, 1, Integer::sum);
        } else {
            Integer exposed = nightExposedSeconds.remove(uuid);
            if (exposed != null && exposed >= 400) {
                featAdd(player, AvenueLogic.featFor(MorphForm.BAT), 1.0);
            }
        }
    }

    /** Hundred Harvests: mature crops broken in true shape. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFeatCrop(org.bukkit.event.block.BlockBreakEvent event) {
        if (!featsEnabled() || isMorphed(event.getPlayer().getUniqueId())) return;
        org.bukkit.block.data.BlockData data = event.getBlock().getBlockData();
        if (data instanceof org.bukkit.block.data.Ageable ageable && ageable.getAge() >= ageable.getMaximumAge()) {
            featAdd(event.getPlayer(), AvenueLogic.featFor(MorphForm.BEE), 1.0);
        }
    }

    /** Thick Hide: hearts of damage survived in true shape. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFeatDamage(EntityDamageEvent event) {
        if (!featsEnabled()) return;
        if (event.getEntity() instanceof Player player && !isMorphed(player.getUniqueId())) {
            featAdd(player, AvenueLogic.featFor(MorphForm.HOGLIN), event.getFinalDamage() / 2.0);
        }
    }

    /** The Hundred Bones: skeletons felled in true shape, the kill credited to a player (1.4.22). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFeatKill(org.bukkit.event.entity.EntityDeathEvent event) {
        if (!featsEnabled()) return;
        Player killer = event.getEntity().getKiller();
        if (killer == null || isMorphed(killer.getUniqueId())) return;
        if (AvenueLogic.hundredBonesKill(event.getEntityType().name())) {
            featAdd(killer, AvenueLogic.featFor(MorphForm.SKELETON), 1.0);
        }
        // THE LONG HUNT (1.4.23): prey felled in true shape earns the wolf.
        if (AvenueLogic.longHuntKill(event.getEntityType().name())) {
            featAdd(killer, AvenueLogic.featFor(MorphForm.WOLF), 1.0);
        }
    }

    // -------------------------------------------------------------- beacons

    /**
     * Church beacons: a founder-lit beacon renders as a column of light
     * at the temple — PER PLAYER, via particles addressed to that
     * player alone, and only for players whose own beacon toggle is
     * on (MorphLogic.beaconVisible). Nothing is placed in the world.
     */
    private void beaconTick() {
        if (tickCount % 200L == 0L || (templeSnapshot.isEmpty() && churchSnapshot.isEmpty())) {
            templeSnapshot = plugin.getFaithHook().temples();
            churchSnapshot = manager().churchStore().readAll();
        }
        double render = plugin.getConfig().getDouble("morph.beacons.render-distance", 64.0);
        for (Player player : Bukkit.getOnlinePlayers()) {
            boolean toggle = manager().beaconToggleOn(player.getUniqueId());
            for (com.argutus.races.hook.FaithHook.TempleInfo temple : templeSnapshot) {
                MorphChurchStore.ChurchEntry entry = churchSnapshot.get(temple.religionId());
                if (entry == null || !MorphLogic.beaconVisible(entry.beacon(), toggle)) continue;
                Location loc = parseLocRef(temple.locRef());
                if (loc == null || loc.getWorld() != player.getWorld()) continue;
                if (loc.distanceSquared(player.getLocation()) > render * render) continue;
                for (int h = 2; h <= 22; h += 4) {
                    player.spawnParticle(Particle.END_ROD, loc.getX(), loc.getY() + h, loc.getZ(),
                            1, 0.0, 0.0, 0.0, 0.0);
                }
            }
        }
    }

    /** Faith's temple location ref: "world;x;y;z". Null when unparseable. */
    public static Location parseLocRef(String locRef) {
        if (locRef == null) return null;
        String[] parts = locRef.split(";");
        if (parts.length != 4) return null;
        World world = Bukkit.getWorld(parts[0]);
        if (world == null) return null;
        try {
            return new Location(world, Double.parseDouble(parts[1]),
                    Double.parseDouble(parts[2]), Double.parseDouble(parts[3]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // -------------------------------------------------------------- events

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player joiner = event.getPlayer();
        // A new arrival must not see the people inside their shapes.
        hideMorphedFrom(joiner);
        // A stow that outlived its session (the player quit, or the
        // server restarted, mid-morph) restores here: the joiner is
        // in true shape, so the armor simply comes home (1.4.21).
        if (!isMorphed(joiner.getUniqueId())) restoreArmor(joiner);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (joiner.isOnline()) deliverOmenIfPending(joiner);
        }, 40L);
    }

    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        // A world change rebuilds entity trackers on BOTH sides of the
        // move — the traveller's view of everyone, and everyone's view
        // of the traveller — and a rebuilt tracker can quietly forget
        // a hide (1.4.20). Re-assert the whole bookkeeping; the proxy
        // itself needs no handler (the tick respawns it at the
        // player's side, as it always has).
        reassertHides();
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        // A respawned witness's entity view is rebuilt from scratch:
        // re-hide every shape from them. (A morphed player never
        // respawns in form — death sheds the shape — so only the
        // viewer side needs the write.)
        hideMorphedFrom(event.getPlayer());
        // Death shed the shape but kept the stow: the armor that was
        // set aside at morph time comes home now (1.4.21).
        if (!isMorphed(event.getPlayer().getUniqueId())) restoreArmor(event.getPlayer());
    }

    @EventHandler
    public void onBedLeave(PlayerBedLeaveEvent event) {
        // The dream comes again after sleep, until the first morph.
        omenServedThisSession.remove(event.getPlayer().getUniqueId());
        deliverOmenIfPending(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        teardown(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        // Death sheds the shape but does NOT restore the armor: the
        // slots are already empty (stowed at morph time), so nothing
        // enters the death drops — the stow stands in the record and
        // the respawn restores it (1.4.21).
        unmorph(event.getEntity(), false, false);
    }

    // World changes need no PROXY handler: the tick sees the proxy in
    // the wrong world and respawns it at the player's side. The HIDE
    // does need one — see onChangedWorld above (1.4.20).

    /**
     * THE SELF-EXCLUSION, hands side (1.4.22): is this entity the
     * given player's OWN morph proxy? The decision is MorphLogic's
     * (ownProxyStrike); this is only the registry read. Every attack
     * path consults it — the melee re-deal and its signature riders,
     * the signature projectiles, and the pool-routing chokepoint in
     * onDamage — so no attack of a player's, by any form present or
     * future, can land on their own shape.
     */
    private boolean isOwnProxy(Player player, Entity entity) {
        if (player == null || entity == null) return false;
        return MorphLogic.ownProxyStrike(player.getUniqueId(), proxyOwners.get(entity.getUniqueId()));
    }

    /** The player behind a damage event: the damager themselves, or a projectile's shooter. */
    private static Player damageSourcePlayer(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player p) return p;
        if (event.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player p) return p;
        return null;
    }

    /**
     * Damage (Tyler's combat ruling): (a) damage TO a proxy creature
     * is cancelled on the creature and routed into its owner's form
     * pool — the world hit the animal; the shape bleeds. (b) Damage
     * TO a morphed player drains the form-health pool FIRST (the
     * creature's vanilla HP): the player's own HP is untouched while
     * the pool lasts; when the pool empties the form BREAKS and only
     * the excess spills onto the player. Every source that reaches
     * this handler drains the pool uniformly — with three carve-outs:
     * sunlight never reaches it for a vampire (the engine exempts
     * morphed vampires from the sun burn outright, Tyler's ruling,
     * 2026-12-05), a PROXY's positioning artifacts (SUFFOCATION,
     * CONTACT) never reach the pool at all (1.4.20,
     * MorphLogic.proxyDamageRoutes), and damage whose source is the
     * proxy's OWN player never routes (1.4.22, the self-exclusion —
     * MorphLogic.ownProxyStrike).
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        UUID ownerId = proxyOwners.get(event.getEntity().getUniqueId());
        if (ownerId != null) {
            event.setCancelled(true);
            // Positioning artifacts never reach the pool (1.4.20,
            // MorphLogic.proxyDamageRoutes): the proxy is glued to the
            // player's exact position with its AI off, so SUFFOCATION
            // and CONTACT are the glue's doing, not the world's hit —
            // the event stays cancelled (the creature takes nothing)
            // but the pool does not bleed for geometry.
            if (!MorphLogic.proxyDamageRoutes(event.getCause().name())) return;
            // THE SELF-EXCLUSION at the chokepoint (1.4.22): every
            // route into a pool passes this branch, so damage sourced
            // from the proxy's own player is refused here whatever
            // path the attack took — a pool cannot bleed for its own
            // player's blow. (The attack gate in onAttack refuses the
            // hit itself, riders included; this is the guarantee
            // standing behind it.)
            if (event instanceof EntityDamageByEntityEvent byEntity) {
                Player source = damageSourcePlayer(byEntity);
                if (source != null && MorphLogic.ownProxyStrike(source.getUniqueId(), ownerId)) return;
            }
            Player owner = Bukkit.getPlayer(ownerId);
            Active a = active.get(ownerId);
            if (owner != null && a != null) absorbIntoPool(owner, a, event.getDamage());
            return;
        }
        if (event.getEntity() instanceof Player player && isMorphed(player.getUniqueId())) {
            Active a = active.get(player.getUniqueId());
            event.setCancelled(true);
            if (a != null) absorbIntoPool(player, a, event.getDamage());
        }
    }

    /** Drains the pool; on empty, breaks the form and spills only the excess onto the player. */
    private void absorbIntoPool(Player player, Active a, double amount) {
        double[] result = MorphLogic.poolAbsorb(a.pool, amount);
        a.pool = result[0];
        if (a.pool > 0) {
            player.sendActionBar(Component.text("The " + a.form.displayName() + " shape holds ("
                    + (int) Math.ceil(a.pool) + "/" + (int) a.form.formHealth() + ")",
                    NamedTextColor.GRAY));
            return;
        }
        MorphForm form = a.form;
        unmorph(player, false);
        player.sendMessage(Component.text("The blow breaks the shape of the " + form.displayName() + "!",
                NamedTextColor.RED));
        if (result[1] > 0) {
            // The form is off; this lands as an ordinary hit.
            player.damage(result[1]);
        }
    }

    /**
     * NO BURN (1.4.22, Tyler's ruling): daylight combustion — which
     * arrives as the PLAIN combust event — never takes on a
     * daylight-exempt shape (the Skeleton, MorphLogic.
     * daylightBurnExempt), neither on its proxy creature nor on the
     * morphed player. Combustion by a BLOCK (standing fire, lava) or
     * by another ENTITY (a flaming blow) rides the event's
     * subclasses and is NOT daylight: it burns exactly as it should.
     * The vampire sun law lives in EffectsEngine and is untouched.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCombust(EntityCombustEvent event) {
        if (event instanceof EntityCombustByBlockEvent || event instanceof EntityCombustByEntityEvent) return;
        Entity entity = event.getEntity();
        UUID ownerId = proxyOwners.get(entity.getUniqueId());
        if (ownerId != null) {
            Active a = active.get(ownerId);
            if (a != null && MorphLogic.daylightBurnExempt(a.form)) event.setCancelled(true);
            return;
        }
        if (entity instanceof Player player) {
            Active a = active.get(player.getUniqueId());
            if (a != null && MorphLogic.daylightBurnExempt(a.form)) event.setCancelled(true);
        }
    }

    /**
     * COMBAT IN FORM (Tyler's ruling, revising the old no-attack
     * trade-off): PvP and PvE are allowed — but the morph fights as
     * the CREATURE. The player's gear does not apply: the vanilla
     * event is cancelled and the blow is re-dealt at the form's own
     * attack damage with its signature rider (Hoglin/Goat knockback,
     * Golem launch, Bee sting poison, Dolphin ram in water). A
     * morphed player's PROJECTILES are simply cancelled (creatures
     * do not shoot bows) — except the forms' own signature shots: the
     * Blaze's fireballs, which land at the vanilla fireball's damage,
     * and the Skeleton's loosed arrows (1.4.22), which land at the
     * form's attack damage. And no blow of any kind — melee, rider,
     * or signature shot — ever lands on the attacker's OWN proxy
     * (1.4.22, the self-exclusion, MorphLogic.ownProxyStrike).
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof org.bukkit.entity.SmallFireball fireball
                && fireball.getShooter() instanceof Player shooter && isMorphed(shooter.getUniqueId())) {
            // THE SELF-EXCLUSION (1.4.22): not even the form's own
            // fireball may land on the shooter's own shape.
            if (isOwnProxy(shooter, event.getEntity())) {
                event.setCancelled(true);
                return;
            }
            event.setDamage(5.0); // the vanilla blaze fireball's own damage
            return;
        }
        // The Skeleton's own arrows (BOWSHOT, 1.4.22) land at the
        // form's attack damage; every other projectile of a morphed
        // player's dies at the generic gate below (creatures do not
        // shoot bows — the skeleton IS the bowman).
        if (event.getDamager() instanceof org.bukkit.entity.Arrow arrow
                && arrow.getShooter() instanceof Player shooter && isMorphed(shooter.getUniqueId())) {
            Active sa = active.get(shooter.getUniqueId());
            if (sa != null && MorphLogic.signatureShot(sa.form, arrow.getType().name())) {
                if (isOwnProxy(shooter, event.getEntity())) {
                    event.setCancelled(true);
                    return;
                }
                event.setDamage(sa.form.attackDamage());
                return;
            }
        }
        Player attacker = null;
        boolean projectile = false;
        if (event.getDamager() instanceof Player p) attacker = p;
        else if (event.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player p) {
            attacker = p;
            projectile = true;
        }
        if (attacker == null || !isMorphed(attacker.getUniqueId())) return;
        if (profileStrikes.contains(attacker.getUniqueId())) return; // our own re-dealt blow: let it land
        if (projectile) {
            event.setCancelled(true);
            return;
        }
        Active a = active.get(attacker.getUniqueId());
        if (a == null || !(event.getEntity() instanceof LivingEntity victim)) {
            event.setCancelled(true);
            return;
        }
        event.setCancelled(true);
        // THE SELF-EXCLUSION (1.4.22): the vanilla blow is already
        // cancelled; when the nearest living thing to the swing is the
        // attacker's OWN shape it is simply never re-dealt — no pool
        // drain, and applySignature never runs, so no knockback,
        // launch, or sting can reach the proxy either.
        if (isOwnProxy(attacker, victim)) return;
        double damage = a.form.attackDamage();
        boolean inWater = attacker.isInWater();
        if (a.form.signature() == MorphForm.MorphSignature.RAM && inWater) damage += 2.0;
        profileStrikes.add(attacker.getUniqueId());
        try {
            victim.damage(damage, attacker);
        } finally {
            profileStrikes.remove(attacker.getUniqueId());
        }
        applySignature(attacker, victim, a.form);
    }

    /** The signature rider of a landed morph blow. */
    private void applySignature(Player attacker, LivingEntity victim, MorphForm form) {
        org.bukkit.util.Vector away = victim.getLocation().toVector()
                .subtract(attacker.getLocation().toVector());
        away.setY(0);
        if (away.lengthSquared() < 0.001) away = attacker.getLocation().getDirection().setY(0);
        away.normalize();
        switch (form.signature()) {
            case KNOCKBACK -> victim.setVelocity(away.multiply(1.1).setY(0.38));
            case LAUNCH -> victim.setVelocity(away.multiply(0.35).setY(1.05));
            case STING -> victim.addPotionEffect(new PotionEffect(
                    PotionEffectType.POISON, 100, 0, false, true));
            case RAM -> {
                if (attacker.isInWater()) victim.setVelocity(away.multiply(1.0).setY(0.3));
            }
            default -> {
            }
        }
    }

    /**
     * Hands in form: none for the world — with TWO exceptions, the
     * ranged signatures, which ride the attack input (left click)
     * exactly as Tyler's combat ruling prescribes: the Blaze's
     * fireball volley and the Skeleton's loosed arrow (1.4.22). Out
     * of form, a right-click with a form relic wakes the relic's
     * shape.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (isMorphed(player.getUniqueId())) {
            Active a = active.get(player.getUniqueId());
            if (a != null && (event.getAction() == org.bukkit.event.block.Action.LEFT_CLICK_AIR
                    || event.getAction() == org.bukkit.event.block.Action.LEFT_CLICK_BLOCK)) {
                if (a.form.signature() == MorphForm.MorphSignature.FIREBALL) {
                    fireVolley(player);
                } else if (a.form.signature() == MorphForm.MorphSignature.BOWSHOT) {
                    looseArrow(player);
                }
            }
            event.setCancelled(true);
            return;
        }
        if (event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_AIR
                || event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            if (tryConsumeRelic(player, event.getItem())) event.setCancelled(true);
        }
    }

    /** The Blaze volley: three small fireballs on the attack input, incendiary off (no griefing). */
    private void fireVolley(Player player) {
        long now = System.currentTimeMillis();
        long cooldown = plugin.getConfig().getLong("morph.combat.blaze-volley-cooldown-ms", 1500L);
        if (now < volleyReadyAt.getOrDefault(player.getUniqueId(), 0L)) return;
        volleyReadyAt.put(player.getUniqueId(), now + Math.max(0L, cooldown));
        org.bukkit.Location eye = player.getEyeLocation();
        org.bukkit.util.Vector dir = eye.getDirection();
        for (double yaw : new double[]{-0.10, 0.0, 0.10}) {
            org.bukkit.util.Vector shot = dir.clone();
            double cos = Math.cos(yaw), sin = Math.sin(yaw);
            double x = shot.getX() * cos - shot.getZ() * sin;
            double z = shot.getX() * sin + shot.getZ() * cos;
            shot.setX(x).setZ(z);
            org.bukkit.entity.SmallFireball ball = player.getWorld().spawn(eye, org.bukkit.entity.SmallFireball.class);
            ball.setShooter(player);
            ball.setIsIncendiary(false);
            ball.setDirection(shot);
            ball.setVelocity(shot.multiply(1.6));
        }
        player.getWorld().playSound(player.getLocation(), org.bukkit.Sound.ENTITY_BLAZE_SHOOT, 0.7f, 1.0f);
    }

    /**
     * The Skeleton's shot (1.4.22): ONE true arrow on the attack
     * input, loosed at full-draw speed; when it lands, onAttack pins
     * its damage to the form's own attack damage (MorphLogic.
     * signatureShot). The arrow is the shape's, not the player's
     * gear: like a wild skeleton's, it cannot be picked up and reused.
     */
    private void looseArrow(Player player) {
        long now = System.currentTimeMillis();
        long cooldown = plugin.getConfig().getLong("morph.combat.bowshot-cooldown-ms", 1000L);
        if (now < volleyReadyAt.getOrDefault(player.getUniqueId(), 0L)) return;
        volleyReadyAt.put(player.getUniqueId(), now + Math.max(0L, cooldown));
        org.bukkit.Location eye = player.getEyeLocation();
        org.bukkit.entity.Arrow arrow = player.getWorld().spawn(eye, org.bukkit.entity.Arrow.class);
        arrow.setShooter(player);
        arrow.setVelocity(eye.getDirection().multiply(3.0));
        arrow.setPickupStatus(org.bukkit.entity.AbstractArrow.PickupStatus.DISALLOWED);
        player.getWorld().playSound(player.getLocation(), org.bukkit.Sound.ENTITY_SKELETON_SHOOT, 0.7f, 1.0f);
    }

    // ------------------------------------------------------------- relics

    private static final java.util.Map<MorphForm, org.bukkit.Material> RELIC_MATERIALS = Map.ofEntries(
            Map.entry(MorphForm.BAT, org.bukkit.Material.PHANTOM_MEMBRANE),
            Map.entry(MorphForm.PARROT, org.bukkit.Material.FEATHER),
            Map.entry(MorphForm.GOAT, org.bukkit.Material.GOAT_HORN),
            Map.entry(MorphForm.BLAZE, org.bukkit.Material.BLAZE_ROD),
            Map.entry(MorphForm.DOLPHIN, org.bukkit.Material.NAUTILUS_SHELL),
            Map.entry(MorphForm.BEE, org.bukkit.Material.HONEYCOMB),
            Map.entry(MorphForm.RABBIT, org.bukkit.Material.RABBIT_FOOT),
            Map.entry(MorphForm.HOGLIN, org.bukkit.Material.LEATHER),
            Map.entry(MorphForm.IRON_GOLEM, org.bukkit.Material.IRON_INGOT),
            Map.entry(MorphForm.ALLAY, org.bukkit.Material.AMETHYST_SHARD),
            Map.entry(MorphForm.HORSE, org.bukkit.Material.GOLDEN_CARROT));

    /** Builds a form relic (config material override; name + lore + a PDC form tag; freely tradeable). */
    public org.bukkit.inventory.ItemStack buildRelic(MorphForm form) {
        String configured = plugin.getConfig().getString(
                "morph.avenues.relics.items." + form.name().toLowerCase(java.util.Locale.ROOT), null);
        org.bukkit.Material material = configured == null ? null : org.bukkit.Material.matchMaterial(configured);
        if (material == null) material = RELIC_MATERIALS.getOrDefault(form, org.bukkit.Material.AMETHYST_SHARD);
        org.bukkit.inventory.ItemStack item = new org.bukkit.inventory.ItemStack(material);
        org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Relic of the " + form.displayName(), NamedTextColor.GOLD)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    Component.text("The shape of the " + form.displayName() + " sleeps in this relic.",
                            NamedTextColor.GRAY).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false),
                    Component.text("Right-click to wake it in yourself.", NamedTextColor.DARK_GRAY)
                            .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false)));
            meta.getPersistentDataContainer().set(keyRelicForm,
                    org.bukkit.persistence.PersistentDataType.STRING, form.name());
            item.setItemMeta(meta);
        }
        return item;
    }

    /** The form a held item is a relic of, or null when it is no relic. */
    public MorphForm relicFormOf(org.bukkit.inventory.ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String name = item.getItemMeta().getPersistentDataContainer().get(keyRelicForm,
                org.bukkit.persistence.PersistentDataType.STRING);
        return MorphForm.fromName(name);
    }

    private boolean tryConsumeRelic(Player player, org.bukkit.inventory.ItemStack item) {
        if (!plugin.getConfig().getBoolean("morph.avenues.relics.enabled", true)) return false;
        MorphForm form = relicFormOf(item);
        if (form == null) return false;
        UUID uuid = player.getUniqueId();
        if (manager().hasFormStored(uuid, form)) {
            player.sendMessage(Component.text("The shape of the " + form.displayName()
                    + " is already yours — the relic keeps its sleep.", NamedTextColor.GRAY));
            return true;
        }
        item.setAmount(item.getAmount() - 1);
        manager().grantForm(uuid, form, "RELIC");
        player.sendMessage(Component.text("The relic crumbles — and the shape of the "
                + form.displayName() + " wakes in you. (/morph " + form.name().toLowerCase(java.util.Locale.ROOT) + ")",
                NamedTextColor.GOLD));
        plugin.getAnnalsHook().record("MORPH_RELIC",
                player.getName() + " woke the shape of the " + form.displayName() + " from a relic.");
        return true;
    }

    /** Relic drops: the creature carries its own relic, rarely (config overrides the default table). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRelicDrop(org.bukkit.event.entity.EntityDeathEvent event) {
        if (!plugin.getConfig().getBoolean("morph.avenues.relics.enabled", true)) return;
        if (event.getEntity() instanceof Player) return;
        java.util.List<AvenueLogic.RelicDrop> table = relicDropTable();
        AvenueLogic.RelicDrop drop = AvenueLogic.relicDropFor(event.getEntityType().name(), table);
        if (drop == null) return;
        if (AvenueLogic.relicDrops(java.util.concurrent.ThreadLocalRandom.current().nextDouble(), drop.chance())) {
            event.getDrops().add(buildRelic(drop.form()));
        }
    }

    private java.util.List<AvenueLogic.RelicDrop> relicDropTable() {
        org.bukkit.configuration.ConfigurationSection sec =
                plugin.getConfig().getConfigurationSection("morph.avenues.relics.drops");
        if (sec == null) return AvenueLogic.DEFAULT_DROPS;
        java.util.List<AvenueLogic.RelicDrop> out = new java.util.ArrayList<>();
        for (String mob : sec.getKeys(false)) {
            org.bukkit.configuration.ConfigurationSection row = sec.getConfigurationSection(mob);
            if (row == null) continue;
            MorphForm form = MorphForm.fromName(row.getString("form", mob));
            if (form == null) continue;
            out.add(new AvenueLogic.RelicDrop(mob.toUpperCase(java.util.Locale.ROOT), form,
                    row.getDouble("chance", 0.0)));
        }
        return out.isEmpty() ? AvenueLogic.DEFAULT_DROPS : out;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (isMorphed(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (isMorphed(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (isMorphed(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    /**
     * NO ARMOR IN FORM (1.4.21): the stow only stays truthful if the
     * slots stay empty for the shape's whole life, so every equip
     * door is shut while morphed — inventory clicks that would place
     * armor (a click in an armor slot, a shift-click of an armor
     * piece in the player's own inventory), drags across the armor
     * slots, and dispenser equips. The fourth door, right-click
     * equip, needs no handler here: onInteract already cancels every
     * interaction in form. A refused click is told, once per click,
     * in the world's voice.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !isMorphed(player.getUniqueId())) return;
        boolean armorSlot = event.getSlotType() == InventoryType.SlotType.ARMOR;
        boolean shiftEquip = event.isShiftClick()
                && event.getClickedInventory() != null
                && event.getClickedInventory().getType() == InventoryType.PLAYER
                && event.getCurrentItem() != null
                && ArmorStowLogic.slotForTypeName(event.getCurrentItem().getType().name()) != null;
        if (armorSlot || shiftEquip) {
            event.setCancelled(true);
            player.sendActionBar(Component.text("The shape wears no armor.", NamedTextColor.GRAY));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !isMorphed(player.getUniqueId())) return;
        // Armor slots exist as raw slots 5–8 only in the player's own
        // inventory view; with a container open they are not on screen
        // at all, so the raw range is only judged in that view.
        if (event.getView().getTopInventory().getType() != InventoryType.CRAFTING) return;
        for (int raw : event.getRawSlots()) {
            if (raw >= 5 && raw <= 8) {
                event.setCancelled(true);
                player.sendActionBar(Component.text("The shape wears no armor.", NamedTextColor.GRAY));
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDispenseArmor(BlockDispenseArmorEvent event) {
        if (event.getTargetEntity() instanceof Player player && isMorphed(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /**
     * Mobs do not target the person inside the shape (Tyler's ruling):
     * natural targeting of a morphed player is suppressed outright.
     * What the mobs make of the proxy creature is vanilla's business.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (event.getTarget() instanceof Player target
                && MorphLogic.suppressMobTarget(isMorphed(target.getUniqueId()),
                        event.getReason() == EntityTargetLivingEntityEvent.TargetReason.CUSTOM)) {
            event.setTarget(null);
        }
    }

    /** The set of currently-morphed players (defensive copy; seam support). */
    public Set<UUID> morphedPlayers() {
        return new HashSet<>(active.keySet());
    }
}
