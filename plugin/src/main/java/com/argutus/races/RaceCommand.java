package com.argutus.races;

import com.argutus.races.hook.NpcsHook;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The /race text leg (Interface Law: same data, same rules as the
 * MenuManager GUI leg — gates live in RaceManager, this class only
 * parses, confirms, and reports). Also carries the shared info-line
 * builders the hub renders (perks, cure, ritual) so both legs print
 * the same words.
 */
public class RaceCommand implements CommandExecutor, TabCompleter {

    private final ArgutusRaces plugin;

    public RaceCommand(ArgutusRaces plugin) {
        this.plugin = plugin;
    }

    private RaceManager manager() {
        return plugin.getRaceManager();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            return handleHelp(sender);
        }
        return switch (args[0].toLowerCase(Locale.ROOT)) {
            case "menu" -> handleMenu(sender);
            case "select" -> handleSelect(sender, args);
            case "confirm" -> handleConfirm(sender);
            case "help" -> handleHelp(sender);
            case "perks" -> handlePerks(sender);
            case "info" -> handleInfo(sender, args);
            case "spell" -> handleSpell(sender);
            case "turn" -> handleTurn(sender, args);
            case "ritual" -> handleRitual(sender, args);
            case "accept" -> handleAccept(sender);
            case "decline" -> handleDecline(sender);
            case "cure" -> handleCure(sender, args);
            case "status" -> handleStatus(sender, args);
            case "hub" -> handleHub(sender);
            case "accident" -> handleAccident(sender, args);
            case "set" -> handleSet(sender, args);
            case "reload" -> handleReload(sender);
            default -> handleHelp(sender);
        };
    }

    // ------------------------------------------------------------------ help

    private boolean handleHelp(CommandSender sender) {
        sender.sendMessage(Component.text("=== Argutus Races ===", NamedTextColor.GOLD));
        sender.sendMessage(Component.text("/race menu", NamedTextColor.YELLOW)
                .append(Component.text(" - open the race picker (GUI; once settled it takes you to the hub instead)", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text("/race hub", NamedTextColor.YELLOW)
                .append(Component.text(" - the race hub GUI: identity, perks, cast, cure, lineage, turning, the rite — your home screen", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text("/race select <race> [vampire]", NamedTextColor.YELLOW)
                .append(Component.text(" - stage a race choice; /race confirm applies it", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text("/race perks", NamedTextColor.YELLOW)
                .append(Component.text(" - your race's traits (incl. subrace)", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text("/race info [player]", NamedTextColor.YELLOW)
                .append(Component.text(" - race, subrace, effective race, lineage (another player's: admin)", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text("/race spell", NamedTextColor.YELLOW)
                .append(Component.text(" - cast your signature ability (or sneak + right-click, empty main hand)", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text("/race turn [player]", NamedTextColor.YELLOW)
                .append(Component.text(" - offer the turning (vampires; no target = the citizen you face)", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text("/race ritual [confirm]", NamedTextColor.YELLOW)
                .append(Component.text(" - the Rite of the First Night: turn YOURSELF (Door 4; night, unblessed, offerings)", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text("/race accept / /race decline", NamedTextColor.YELLOW)
                .append(Component.text(" - answer a turning offer", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text("/race cure", NamedTextColor.YELLOW)
                .append(Component.text(" - how the Vampire subrace is lifted (faith rite)", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text("/race status [player]", NamedTextColor.YELLOW)
                .append(Component.text(" - onset stage, feeding exposure, blessing, lineage (same data as /race hub; another player's: admin)", NamedTextColor.GRAY)));
        if (sender.hasPermission("argutusraces.admin")) {
            sender.sendMessage(Component.text("/race set <player> <race> [vampire]", NamedTextColor.YELLOW)
                    .append(Component.text(" - admin: set a player's race (and subrace)", NamedTextColor.GRAY)));
            sender.sendMessage(Component.text("/race cure <player>", NamedTextColor.YELLOW)
                    .append(Component.text(" - admin: lift a player's Vampire subrace directly", NamedTextColor.GRAY)));
            sender.sendMessage(Component.text("/race accident <player> [sire]", NamedTextColor.YELLOW)
                    .append(Component.text(" - admin: begin a Door 3 accidental onset on a player now", NamedTextColor.GRAY)));
            sender.sendMessage(Component.text("/race reload", NamedTextColor.YELLOW)
                    .append(Component.text(" - admin: reload config and player data", NamedTextColor.GRAY)));
        }
        return true;
    }

    // ------------------------------------------------------------------ menu

    private boolean handleMenu(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can open the menu.", NamedTextColor.RED));
            return true;
        }
        plugin.getMenuManager().openPickMenu(player);
        return true;
    }

    // -------------------------------------------------------- select/confirm

    private boolean handleSelect(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can select a race.", NamedTextColor.RED));
            return true;
        }
        if (manager().hasRace(player) && !manager().hasPendingBaseChoice(player.getUniqueId())) {
            player.sendMessage(Component.text("You already have a race — choices are permanent.", NamedTextColor.RED));
            return true;
        }
        if (args.length < 2) {
            player.sendMessage(Component.text("Usage: /race select <race> [vampire]", NamedTextColor.YELLOW));
            return true;
        }
        if (args[1].equalsIgnoreCase("vampire")) {
            player.sendMessage(Component.text(
                    "Vampirism is a SUBRACE, not a race. Pick the race underneath it: "
                            + "/race select <race> vampire — or open /race menu and choose the Vampire entry.",
                    NamedTextColor.DARK_RED));
            return true;
        }
        Race race = Race.fromName(args[1]);
        if (race == null || race == Race.VAMPIRE) {
            player.sendMessage(Component.text("Unknown race. Try /race menu to see them all.", NamedTextColor.RED));
            return true;
        }
        Subrace subrace = null;
        if (args.length >= 3 && args[2].equalsIgnoreCase("vampire")) {
            subrace = Subrace.VAMPIRE;
        } else if (manager().hasPendingBaseChoice(player.getUniqueId())) {
            subrace = Subrace.VAMPIRE; // the carried subrace stays through the owed choice
        }
        manager().stageSelection(player.getUniqueId(), new RaceManager.StagedSelection(race, subrace));
        player.sendMessage(Component.text("Staged: " + SubraceLogic.displayName(race.getDisplayName(),
                subrace == null ? null : subrace.getDisplayName(),
                SubraceLogic.bespokeVariant(race.name(), subrace == null ? null : subrace.name())),
                NamedTextColor.GOLD));
        if (subrace != null) {
            // The override is stated BEFORE commitment (SPEC slot rule).
            player.sendMessage(Component.text(
                    "Carrying the Vampire subrace means Summon Thrall REPLACES " + race.getSpellName()
                            + " in your signature slot, the sun burns you, beds refuse you, and only a "
                            + "faith rite at a church can lift it.", NamedTextColor.DARK_RED));
        }
        player.sendMessage(Component.text("Type /race confirm to lock it in (permanent).", NamedTextColor.YELLOW));
        return true;
    }

    private boolean handleConfirm(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can confirm a race.", NamedTextColor.RED));
            return true;
        }
        RaceManager.StagedSelection staged = manager().stagedOf(player.getUniqueId());
        if (staged == null) {
            player.sendMessage(Component.text("Nothing staged. Use /race select <race> [vampire] or /race menu.",
                    NamedTextColor.YELLOW));
            return true;
        }
        if (manager().hasRace(player) && !manager().hasPendingBaseChoice(player.getUniqueId())) {
            manager().clearStaged(player.getUniqueId());
            player.sendMessage(Component.text("You already have a race — choices are permanent.", NamedTextColor.RED));
            return true;
        }
        if (!manager().setRace(player, staged.race(), staged.subrace(), true)) {
            // The manager's permanence backstop refused (audit V1) — the
            // pre-check above normally catches this first; both legs now
            // stand behind the same manager rule either way.
            manager().clearStaged(player.getUniqueId());
            player.sendMessage(Component.text("You already have a race — choices are permanent.", NamedTextColor.RED));
            return true;
        }
        player.sendMessage(Component.text(
                "You are now a " + manager().displayNameOf(player.getUniqueId()) + "!",
                manager().colorOf(player.getUniqueId())));
        // GUI-flow L1: the success message names the hub, as the GUI
        // confirm's does — it is the screen/text home for everything
        // the player uses next (perks, cast, cure, lineage, turning).
        player.sendMessage(Component.text(
                "Your race hub is your home from here: /race hub — perks, the cure, "
                        + "turning and the rite live there.",
                NamedTextColor.GRAY));
        if (staged.subrace() != null) {
            player.sendMessage(Component.text(
                    "The Vampire subrace rides with you. Summon Thrall holds your signature slot; "
                            + "a faith rite at a church is the only cure — and it stays provisional until a confirmation pilgrimage seals it.", NamedTextColor.DARK_RED));
        }
        return true;
    }

    // ----------------------------------------------------------------- perks

    private boolean handlePerks(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players have perks.", NamedTextColor.RED));
            return true;
        }
        Race race = manager().getRace(player);
        if (race == null) {
            player.sendMessage(Component.text("You have no race yet. Use /race menu.", NamedTextColor.YELLOW));
            return true;
        }
        player.sendMessage(Component.text("=== " + manager().displayNameOf(player.getUniqueId())
                + " ===", manager().colorOf(player.getUniqueId())));
        for (String line : perksLines(player)) {
            player.sendMessage(Component.text(line, perksLineColor(line)));
        }
        return true;
    }

    /** The text leg's per-line colors for the shared perks lines. */
    private static NamedTextColor perksLineColor(String line) {
        if (line.startsWith("Ability: ")) return NamedTextColor.AQUA;
        if (line.startsWith("+ ")) return NamedTextColor.GREEN;
        if (line.startsWith("- ")) return NamedTextColor.RED;
        if (line.startsWith("--- ")) return NamedTextColor.DARK_RED;
        if (line.startsWith("CURSED TREANT")) return NamedTextColor.DARK_GREEN;
        if (line.startsWith("BLOOD DEMON")) return NamedTextColor.DARK_PURPLE;
        if (line.startsWith("Cure: ")) return NamedTextColor.GOLD;
        return NamedTextColor.GRAY;
    }

    /**
     * The perks readout lines — tagline, ability, pros/cons, the vampire
     * package and variant notes — for the player's CURRENT race. Text
     * surface (/race perks); the hub's Perks item mirrors these verbatim
     * (Interface Law parity, audit V2 — same pattern as ritualInfoLines).
     * Caller guarantees the player has a race.
     */
    public List<String> perksLines(Player player) {
        Race race = manager().getRace(player);
        List<String> lines = new ArrayList<>();
        lines.add(race.getTagline());
        lines.add("Ability: " + manager().spellNameOf(player.getUniqueId())
                + " — " + (manager().isVampire(player)
                        ? Subrace.VAMPIRE.getSignatureSpellDesc() : race.getSpellDesc()));
        for (String pro : race.getPros()) lines.add("+ " + pro);
        for (String con : race.getCons()) lines.add("- " + con);
        if (manager().isVampire(player)) {
            lines.add("--- Vampire subrace (the package rides on top) ---");
            lines.add("Sun burns you in open sky (shade, water, rain or a helmet shelter you)");
            lines.add("You sleep only by day — rest runs to dusk, and Nether beds answer you; phantoms never hunt you");
            lines.add("Night: Strength I, Speed I, Night Vision — always-on in the Nether");
            lines.add("Right-click a living creature to drink: blood feeds, food counts half");
            lines.add("Melee hits steal life; mobs ignore you unless you provoke them");
            lines.add("Signature slot: Summon Thrall replaces your base race's active");
            String variant = manager().variantOf(player.getUniqueId());
            if ("CURSED_TREANT".equals(variant)) {
                lines.add("CURSED TREANT: you feed on moonlight and blood — food is nothing. "
                        + "Grave Bloom replaces Verdant Presence; rain still mends you; the sun axis is lost outright.");
            } else if ("BLOOD_DEMON".equals(variant)) {
                long warnSecs = plugin.getConfig().getLong("blood-demon.ward-warn-seconds", 30L);
                lines.add("BLOOD DEMON: the sun burns you (it is not fire — your immunity "
                        + "does not apply); lava is your free refuge; drinking blood raises the BLOOD-WARD — "
                        + plugin.getConfig().getLong("blood-demon.ward-minutes", 5L)
                        + " minutes of water tolerance, warned " + warnSecs + "s before it fades. "
                        + "In the Nether your night package never sleeps.");
            }
            lines.add("Cure: a faith rite at a church only (/race cure) — provisional until confirmed by pilgrimage (R49).");
        }
        return lines;
    }

    // ------------------------------------------------------------------ info

    /**
     * View gate for another player's data (Interface Law, parity audit
     * V4): the hub GUI renders only the opener's own data, so the text
     * leg matches it — a player reads their OWN info/status freely, and
     * reading someone else's needs argutusraces.admin. Console (RCON) is
     * the op surface and keeps its access. Returns true when allowed.
     */
    private boolean mayViewOther(CommandSender sender, Player target) {
        if (sender instanceof Player sp && !sp.getUniqueId().equals(target.getUniqueId())
                && !sender.hasPermission("argutusraces.admin")) {
            sender.sendMessage(Component.text("Viewing another player's race data needs the "
                    + "argutusraces.admin permission.", NamedTextColor.RED));
            return false;
        }
        return true;
    }

    private boolean handleInfo(CommandSender sender, String[] args) {
        Player target;
        if (args.length >= 2) {
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(Component.text("Player not found: " + args[1], NamedTextColor.RED));
                return true;
            }
            if (!mayViewOther(sender, target)) return true;
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            sender.sendMessage(Component.text("Usage: /race info <player>", NamedTextColor.YELLOW));
            return true;
        }
        UUID uuid = target.getUniqueId();
        Race race = manager().getRace(target);
        if (race == null && manager().getSubrace(uuid) == null) {
            sender.sendMessage(Component.text(target.getName() + " has not chosen a race yet.", NamedTextColor.GRAY));
            return true;
        }
        sender.sendMessage(Component.text("=== " + target.getName() + " ===", NamedTextColor.GOLD));
        sender.sendMessage(Component.text("Identity: " + manager().displayNameOf(uuid), manager().colorOf(uuid)));
        if (race != null) {
            sender.sendMessage(Component.text("Base race: " + race.getDisplayName(), NamedTextColor.GRAY));
        }
        Subrace sub = manager().getSubrace(uuid);
        sender.sendMessage(Component.text("Subrace: " + (sub == null ? "none" : sub.getDisplayName()),
                NamedTextColor.GRAY));
        Race effective = manager().getEffectiveRace(uuid);
        sender.sendMessage(Component.text("Effective race (Subrace Unity): "
                + (effective == null ? "—" : effective.getDisplayName()), NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Signature active: " + manager().spellNameOf(uuid), NamedTextColor.AQUA));
        if (manager().isVampire(target)) {
            long since = manager().vampireSinceMillis(uuid);
            if (since > 0) {
                long days = (System.currentTimeMillis() - since) / 86_400_000L;
                sender.sendMessage(Component.text("Vampire for " + days + " day(s).", NamedTextColor.DARK_RED));
            }
            UUID sire = manager().sireOf(uuid);
            if (sire != null) {
                String sireName = Bukkit.getOfflinePlayer(sire).getName();
                var lineage = manager().lineageOf(uuid);
                sender.sendMessage(Component.text("Sire: " + (sireName == null ? sire.toString() : sireName)
                        + (lineage != null && lineage.accidental
                        ? " (ACCIDENTAL — turned at a feeding; the sire may never have known)" : "")
                        + (lineage != null && lineage.ritual
                        ? " (RITUAL — self-turned by the Rite of the First Night; the sire is the self)" : "")
                        + (lineage != null && lineage.bestowed
                        ? " (BESTOWED — temple rite)" : "")
                        + (lineage != null && lineage.cured
                        ? " (this line was cured once — a cure is provisional until pilgrimage-confirmed, R49)" : ""),
                        NamedTextColor.DARK_RED));
            }
            int progeny = manager().progenyCount(uuid);
            if (progeny > 0) {
                sender.sendMessage(Component.text("Progeny turned: " + progeny, NamedTextColor.DARK_RED));
            }
            if (manager().isBloodDemon(uuid)) {
                sender.sendMessage(Component.text(manager().isWarded(uuid)
                        ? "Blood-ward: ACTIVE (" + manager().wardRemainingSeconds(uuid) + "s left)"
                        : "Blood-ward: DOWN — water is acid until you drink.", NamedTextColor.DARK_PURPLE));
            }
            RaceManager.PendingTurning turning = manager().pendingTurningOf(uuid);
            if (turning != null) {
                long secs = Math.max(0, (turning.completesAt() - System.currentTimeMillis()) / 1000);
                sender.sendMessage(Component.text("A turning is in progress (" + secs + "s to go).",
                        NamedTextColor.DARK_RED));
            }
        }
        if (manager().hasPendingBaseChoice(uuid)) {
            sender.sendMessage(Component.text("Owes a base-race choice (subrace migration) — /race menu.",
                    NamedTextColor.YELLOW));
        }
        return true;
    }

    // ----------------------------------------------------------------- spell

    private boolean handleSpell(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can cast.", NamedTextColor.RED));
            return true;
        }
        plugin.getSpellManager().tryCast(player);
        return true;
    }

    // --------------------------------------------------------------- turning

    private boolean handleTurn(CommandSender sender, String[] args) {
        if (!(sender instanceof Player sire)) {
            sender.sendMessage(Component.text("Only players can turn others.", NamedTextColor.RED));
            return true;
        }
        if (!sireMayTurn(sire)) return true;
        if (args.length >= 2) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sire.sendMessage(Component.text("Player not found: " + args[1], NamedTextColor.RED));
                return true;
            }
            return offerTurningToPlayer(sire, target);
        }
        return offerTurningToCitizen(sire);
    }

    /**
     * The sire-side gates every turning offer stands behind — one home
     * for the text and GUI legs. The decision itself is
     * RaceManager.sireGateOpen; this method adds the refusal wording,
     * in the gate's own order (not a vampire first, then cooldown).
     */
    private boolean sireMayTurn(Player sire) {
        boolean vampire = manager().isVampire(sire);
        boolean onCooldown = manager().sireOnCooldown(sire.getUniqueId());
        if (RaceManager.sireGateOpen(vampire, onCooldown)) return true;
        if (!vampire) {
            sire.sendMessage(Component.text("Only vampires can turn others.", NamedTextColor.RED));
        } else {
            sire.sendMessage(Component.text("Your blood is spent — you can offer a turning again in "
                    + manager().sireCooldownRemainingSeconds(sire.getUniqueId()) + "s.", NamedTextColor.GRAY));
        }
        return false;
    }

    /**
     * GUI surface of /race turn <player> (Interface Law parity, audit
     * V7): the hub's target picker lands here — the same sire gates, then
     * the same offer path the text command runs, with every per-target
     * check (self, already vampire, no base race, already turning,
     * range, hunger) re-run at click time inside offerTurningToPlayer.
     */
    public boolean guiOfferTurningToPlayer(Player sire, Player target) {
        if (!sireMayTurn(sire)) return true;
        return offerTurningToPlayer(sire, target);
    }

    /**
     * GUI surface of no-arg /race turn (Interface Law parity, audit V8):
     * the hub's citizen button lands here — the same sire gates, then the
     * same faced-citizen path, ray-traced at click time (opening the hub
     * never moves the sire's eyes). The audit floated a documented
     * exemption for this surface; Tyler's "fix them all" (2026-11-29)
     * overrode it, so the GUI leg is built.
     */
    public boolean guiOfferTurningToCitizen(Player sire) {
        if (!sireMayTurn(sire)) return true;
        return offerTurningToCitizen(sire);
    }

    /**
     * The turn picker's open gate (Interface Law parity, re-audit N1):
     * the picker browses other players with their race state as lore,
     * so it opens behind the same sire gates as the offer itself — a
     * non-vampire or a sire on cooldown gets sireMayTurn's refusal
     * wording and never sees the candidate list.
     */
    public boolean guiMayOpenTurnPicker(Player sire) {
        return sireMayTurn(sire);
    }

    private boolean sireCanPayNow(Player sire) {
        int cost = plugin.getConfig().getInt("subrace.turning.sire-hunger-cost", 4);
        return SubraceLogic.sireCanPay(sire.getFoodLevel(), cost);
    }

    private boolean offerTurningToPlayer(Player sire, Player target) {
        var cfg = plugin.getConfig();
        if (target.getUniqueId().equals(sire.getUniqueId())) {
            sire.sendMessage(Component.text("You cannot turn yourself.", NamedTextColor.RED));
            return true;
        }
        if (manager().isVampire(target)) {
            sire.sendMessage(Component.text(target.getName() + " already carries the Vampire subrace.",
                    NamedTextColor.GRAY));
            return true;
        }
        if (!manager().hasRace(target)) {
            sire.sendMessage(Component.text(target.getName() + " has no base race yet — the turning needs "
                    + "a race underneath it.", NamedTextColor.GRAY));
            return true;
        }
        if (manager().pendingTurningOf(target.getUniqueId()) != null) {
            sire.sendMessage(Component.text(target.getName() + " is already turning.", NamedTextColor.GRAY));
            return true;
        }
        double range = cfg.getDouble("subrace.turning.range", 6.0);
        if (!sire.getWorld().equals(target.getWorld())
                || sire.getLocation().distance(target.getLocation()) > range) {
            sire.sendMessage(Component.text("You must be close to " + target.getName() + " to offer the turning.",
                    NamedTextColor.GRAY));
            return true;
        }
        if (!sireCanPayNow(sire)) {
            sire.sendMessage(Component.text("You are too hungry to sire — feed first. The turning costs "
                    + cfg.getInt("subrace.turning.sire-hunger-cost", 4) + " hunger, paid on acceptance.",
                    NamedTextColor.GRAY));
            return true;
        }
        long expiry = System.currentTimeMillis()
                + cfg.getLong("subrace.turning.offer-expire-seconds", 60L) * 1000L;
        // 1.4.11 (NEW-1): the prompt is opened on the offer INSTANCE
        // createOffer installed, so its close-decline is bound to this
        // offer — a re-offer supersedes cleanly instead of being
        // declined by the stale prompt it replaces.
        RaceManager.TurningOffer offer = manager().createOffer(target.getUniqueId(), sire.getUniqueId(), expiry);
        plugin.getMenuManager().openTurningPrompt(target, offer);
        target.sendMessage(Component.text(sire.getName() + " offers you the turning. The prompt states what "
                + "it costs you — /race accept or /race decline.", NamedTextColor.DARK_RED));
        sire.sendMessage(Component.text("You offer " + target.getName() + " the turning. It is theirs to "
                + "refuse — refusal is never punished.", NamedTextColor.DARK_RED));
        return true;
    }

    /** No-arg /race turn: the citizen the sire is facing (SPEC Door 2). */
    private boolean offerTurningToCitizen(Player sire) {
        var cfg = plugin.getConfig();
        NpcsHook npcs = plugin.getNpcsHook();
        if (!npcs.available()) {
            sire.sendMessage(Component.text("No citizen in reach (citizen turning needs ArgutusNpcs). "
                    + "Name a player: /race turn <player>", NamedTextColor.GRAY));
            return true;
        }
        double range = cfg.getDouble("subrace.turning.range", 6.0);
        RayTraceResult hit = sire.getWorld().rayTraceEntities(
                sire.getEyeLocation(), sire.getEyeLocation().getDirection(), range,
                e -> npcs.citizenIdOf(e) != null);
        Entity entity = hit == null ? null : hit.getHitEntity();
        UUID citizenId = entity == null ? null : npcs.citizenIdOf(entity);
        if (citizenId == null) {
            sire.sendMessage(Component.text("No citizen in reach. Face a citizen and /race turn, "
                    + "or name a player: /race turn <player>", NamedTextColor.GRAY));
            return true;
        }
        NpcsHook.CitizenInfo citizen = npcs.citizen(citizenId);
        if (citizen == null || !citizen.alive() || !citizen.isCitizen()) {
            sire.sendMessage(Component.text("That is not a living citizen.", NamedTextColor.GRAY));
            return true;
        }
        if (citizen.alreadyVampire()) {
            sire.sendMessage(Component.text(citizen.name() + " already carries the Vampire subrace.",
                    NamedTextColor.GRAY));
            return true;
        }
        if (!sireCanPayNow(sire)) {
            sire.sendMessage(Component.text("You are too hungry to sire — feed first.", NamedTextColor.GRAY));
            return true;
        }
        String faithId = plugin.getFaithHook().faithOfNpc(citizenId);
        if (faithId.isBlank()) faithId = citizen.faith();
        boolean darkFaith = plugin.getFaithHook().isDarkFaith(faithId);
        SubraceLogic.Disposition disposition = SubraceLogic.citizenDisposition(
                darkFaith, citizen.trait(), ThreadLocalRandom.current().nextDouble(),
                cfg.getDouble("subrace.turning.citizen-refuse-cutoff", 0.45),
                cfg.getDouble("subrace.turning.citizen-flee-cutoff", 0.75));
        int cost = cfg.getInt("subrace.turning.sire-hunger-cost", 4);
        switch (disposition) {
            case ACCEPT -> {
                // 1.4.6 (audit HIGH-1/HIGH-3 shape): the NPCs write is
                // attempted FIRST. If the hook cannot write right now,
                // NOTHING one-shot is consumed — no hunger cost, no sire
                // cooldown — and the turning can simply be tried again
                // once the hook is back, instead of dying silently.
                if (!npcs.setCitizenSubrace(citizenId, Subrace.VAMPIRE.name())) {
                    sire.sendMessage(Component.text("The turning cannot take hold right now — "
                            + "the citizen's record is unreachable. Nothing was spent; try again shortly.",
                            NamedTextColor.GRAY));
                    return true;
                }
                sire.setFoodLevel(SubraceLogic.foodAfterTurningCost(sire.getFoodLevel(), cost));
                manager().stampSireCooldown(sire.getUniqueId());
                sire.sendMessage(Component.text(citizen.name() + " accepts the gift. The turning is done — "
                        + "they carry the Vampire subrace now.", NamedTextColor.DARK_RED));
                plugin.getAnnalsHook().record("TURNING",
                        sire.getName() + " turned the citizen " + citizen.name() + " (" + citizen.race()
                                + "), who now carries the Vampire subrace.");
            }
            case REFUSE -> sire.sendMessage(Component.text(citizen.name()
                    + " refuses — flatly, and remembers the asking.", NamedTextColor.GRAY));
            case FLEE -> sire.sendMessage(Component.text(citizen.name()
                    + " backs away in fear. No turning happens.", NamedTextColor.GRAY));
            case REPORT -> {
                sire.sendMessage(Component.text(citizen.name()
                        + " recoils — and will report this. Attempted turning is an assault-class offense.",
                        NamedTextColor.RED));
                plugin.getAnnalsHook().record("TURNING_REPORT",
                        sire.getName() + " attempted to turn the citizen " + citizen.name()
                                + ", who refused and reported it (assault-class).");
            }
        }
        return true;
    }

    /** GUI and text share this exact path (Interface Law parity). */
    public boolean acceptTurning(Player target) {
        RaceManager.TurningOffer offer = manager().offerOf(target.getUniqueId());
        if (offer == null) {
            target.sendMessage(Component.text("No turning offer stands for you.", NamedTextColor.GRAY));
            return true;
        }
        Player sire = Bukkit.getPlayer(offer.sire());
        if (sire == null || !manager().isVampire(sire)) {
            manager().clearOffer(target.getUniqueId());
            target.sendMessage(Component.text("The offer has lapsed.", NamedTextColor.GRAY));
            return true;
        }
        if (!sireCanPayNow(sire)) {
            manager().clearOffer(target.getUniqueId());
            target.sendMessage(Component.text("Your sire is too hungry to complete the turning — the offer lapses.",
                    NamedTextColor.GRAY));
            sire.sendMessage(Component.text("Too hungry to sire — " + target.getName()
                    + "'s acceptance lapses. Feed first.", NamedTextColor.GRAY));
            return true;
        }
        int cost = plugin.getConfig().getInt("subrace.turning.sire-hunger-cost", 4);
        sire.setFoodLevel(SubraceLogic.foodAfterTurningCost(sire.getFoodLevel(), cost));
        manager().stampSireCooldown(sire.getUniqueId());
        long completesAt = SubraceLogic.turningCompletesAt(System.currentTimeMillis(),
                plugin.getConfig().getLong("subrace.turning.period-minutes", 20L) * 60_000L);
        manager().beginTurning(target.getUniqueId(), sire.getUniqueId(), completesAt);
        manager().clearOffer(target.getUniqueId());
        target.sendMessage(Component.text("The turning begins. It takes hold when the period runs out — "
                + "then the night is yours and the sun is not.", NamedTextColor.DARK_RED));
        sire.sendMessage(Component.text(target.getName() + " accepts. The turning is underway; "
                + "your progeny rises when it completes.", NamedTextColor.DARK_RED));
        return true;
    }

    /** GUI and text share this exact path (Interface Law parity). */
    public boolean declineTurning(Player target) {
        RaceManager.TurningOffer offer = manager().offerOf(target.getUniqueId());
        if (offer == null) {
            target.sendMessage(Component.text("No turning offer stands for you.", NamedTextColor.GRAY));
            return true;
        }
        manager().clearOffer(target.getUniqueId());
        target.sendMessage(Component.text("You refuse the turning. Nothing changes, and nothing is held "
                + "against you.", NamedTextColor.GRAY));
        Player sire = Bukkit.getPlayer(offer.sire());
        if (sire != null) {
            sire.sendMessage(Component.text(target.getName() + " refuses the turning.", NamedTextColor.GRAY));
        }
        return true;
    }

    private boolean handleAccept(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can accept a turning.", NamedTextColor.RED));
            return true;
        }
        return acceptTurning(player);
    }

    private boolean handleDecline(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can decline a turning.", NamedTextColor.RED));
            return true;
        }
        return declineTurning(player);
    }

    // ------------------------------------------------- door 4: the rite

    /**
     * DOOR 4 — THE RITE OF THE FIRST NIGHT (Tyler 2026-11-28). The
     * offerings the rite consumes, from config (material name -> count);
     * the cited defaults apply when the config section is absent.
     */
    public Map<String, Integer> ritualRequiredOfferings() {
        Map<String, Integer> required = new LinkedHashMap<>();
        ConfigurationSection sec = plugin.getConfig().getConfigurationSection("subrace.ritual.offerings");
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                int n = sec.getInt(key, 0);
                if (n > 0) required.put(key.trim().toUpperCase(Locale.ROOT), n);
            }
        }
        if (required.isEmpty()) {
            required.put("ROTTEN_FLESH", 16);
            required.put("FERMENTED_SPIDER_EYE", 4);
            required.put("GHAST_TEAR", 1);
        }
        return required;
    }

    private Map<String, Integer> ritualCarried(Player player) {
        Map<String, Integer> carried = new HashMap<>();
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack == null || stack.getType() == Material.AIR) continue;
            carried.merge(stack.getType().name(), stack.getAmount(), Integer::sum);
        }
        return carried;
    }

    /** The one eligibility decision for the rite (SubraceLogic owns the rules). */
    public SubraceLogic.RitualEligibility ritualEligibilityOf(Player player) {
        boolean night = SubraceLogic.ritualNight(player.getWorld().getTime(),
                plugin.getConfig().getLong("subrace.ritual.night-start", 13000L),
                plugin.getConfig().getLong("subrace.ritual.night-end", 23000L));
        boolean offerings = SubraceLogic.offeringsPresent(ritualCarried(player), ritualRequiredOfferings());
        return SubraceLogic.ritualEligibility(
                manager().isVampire(player),
                // FAIL-CLOSED (1.4.6, audit HIGH-1): the rite is a turning
                // gate, so an UNREADABLE blessing seam bars it exactly as
                // a live blessing does. A genuinely absent Faith reads
                // KNOWN-unblessed, so the rite is unaffected there.
                plugin.getFaithHook().blessingBlocksTurning(player.getUniqueId()),
                night, offerings);
    }

    /** Why the rite cannot be performed right now, or null when it can. Shared by text and GUI. */
    public String ritualBlockReason(Player player) {
        return switch (ritualEligibilityOf(player)) {
            case ELIGIBLE -> null;
            case ALREADY_VAMPIRE -> "You already carry the Vampire subrace — the rite has nothing to give you.";
            case BLESSED -> "A Faith blessing holds over you, and while it holds vampirism cannot take root "
                    + "at all. The rite would fail: the blessing must lapse first.";
            case NOT_NIGHT -> "The rite belongs to the night. The sun is up — wait for darkness.";
            case MISSING_OFFERINGS -> "The offerings are incomplete: still needed — "
                    + missingText(player) + ". Nothing was consumed.";
        };
    }

    private String missingText(Player player) {
        List<String> parts = new ArrayList<>();
        for (var e : SubraceLogic.offeringsMissing(ritualCarried(player), ritualRequiredOfferings()).entrySet()) {
            parts.add(e.getValue() + "x " + prettyMaterial(e.getKey()));
        }
        return String.join(", ", parts);
    }

    private static String prettyMaterial(String materialName) {
        return materialName.toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /** The disclosure + requirements + live status lines. Text surface; the GUI lore mirrors these. */
    public List<String> ritualInfoLines(Player player) {
        List<String> lines = new ArrayList<>();
        lines.add("=== Rite of the First Night ===");
        lines.add("A dark rite by which the living turn THEMSELVES — no sire, no bite, no one's permission.");
        lines.add("If you complete it:");
        lines.add("- You carry the Vampire subrace over your base race, which does not change.");
        lines.add("- Summon Thrall REPLACES your signature active while the subrace is carried.");
        lines.add("- Sun burns you; beds refuse you; blood feeds you and ordinary food counts half.");
        lines.add("- It lifts ONLY by a faith rite at a church — provisional until a confirmation pilgrimage seals it.");
        Race base = manager().getRace(player);
        if (base != null) {
            String variant = SubraceLogic.bespokeVariant(base.name(), Subrace.VAMPIRE.name());
            if (variant != null) {
                lines.add("- Your pairing is a bespoke variant: " + SubraceLogic.variantDisplayName(variant) + ".");
            }
        }
        lines.add("The rite demands night, no Faith blessing upon you, and these offerings (consumed on success only):");
        Map<String, Integer> carried = ritualCarried(player);
        for (var e : ritualRequiredOfferings().entrySet()) {
            int have = carried.getOrDefault(e.getKey(), 0);
            lines.add("- " + prettyMaterial(e.getKey()) + " x" + e.getValue()
                    + " — you carry " + have + (have >= e.getValue() ? " (ready)" : ""));
        }
        double price = plugin.getConfig().getDouble("subrace.ritual.health-after", 2.0);
        lines.add("The blood price: your health falls to " + price + " and your hunger empties.");
        String block = ritualBlockReason(player);
        lines.add(block == null
                ? "Every condition holds. Confirm with /race ritual confirm — there is no undo but the Faith cure."
                : block);
        return lines;
    }

    private boolean handleRitual(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can perform the rite.", NamedTextColor.RED));
            return true;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase("confirm")) {
            return performRitual(player);
        }
        for (String line : ritualInfoLines(player)) {
            sender.sendMessage(Component.text(line, NamedTextColor.DARK_RED));
        }
        return true;
    }

    /**
     * The rite itself — GUI and text share this exact path (Interface Law
     * parity). Every condition is re-checked at confirm; a failed rite
     * consumes NOTHING. On success the turning flows through the same one
     * grant door as deliberate turning, source RITUAL, sire = self.
     */
    public boolean performRitual(Player player) {
        String block = ritualBlockReason(player);
        if (block != null) {
            player.sendMessage(Component.text(block, NamedTextColor.RED));
            return true;
        }
        Map<String, Integer> required = ritualRequiredOfferings();
        for (var e : required.entrySet()) {
            Material mat = Material.matchMaterial(e.getKey());
            if (mat != null) player.getInventory().removeItem(new ItemStack(mat, e.getValue()));
        }
        boolean granted = manager().grantSubrace(player.getUniqueId(), Subrace.VAMPIRE,
                SubraceLogic.GrantSource.RITUAL, player.getUniqueId());
        if (!granted) {
            // Unreachable in practice (eligibility was just checked on this
            // tick) — but a rite that did not take never keeps the offerings.
            for (var e : required.entrySet()) {
                Material mat = Material.matchMaterial(e.getKey());
                if (mat != null) player.getInventory().addItem(new ItemStack(mat, e.getValue()));
            }
            player.sendMessage(Component.text("The rite falters — the offerings are returned to you.",
                    NamedTextColor.RED));
            return true;
        }
        // The blood price.
        double price = Math.max(0.5, plugin.getConfig().getDouble("subrace.ritual.health-after", 2.0));
        if (player.getHealth() > price) player.setHealth(price);
        int hunger = Math.max(0, Math.min(20, plugin.getConfig().getInt("subrace.ritual.hunger-after", 0)));
        player.setFoodLevel(hunger);
        player.setSaturation(0.0f);
        // Theater.
        World world = player.getWorld();
        world.strikeLightningEffect(player.getLocation());
        world.spawnParticle(Particle.PORTAL, player.getLocation().add(0, 1, 0), 60, 0.5, 1.0, 0.5, 0.3);
        world.spawnParticle(Particle.ASH, player.getLocation().add(0, 1, 0), 40, 0.5, 1.0, 0.5, 0.05);
        player.showTitle(Title.title(
                Component.text("THE FIRST NIGHT", NamedTextColor.DARK_RED),
                Component.text("You are no longer what you were.", NamedTextColor.GRAY)));
        Bukkit.broadcast(Component.text(player.getName()
                + " has performed the Rite of the First Night — and risen.", NamedTextColor.DARK_RED));
        plugin.getAnnalsHook().record("RITUAL",
                player.getName() + " performed the Rite of the First Night and turned themselves, "
                        + "now carrying the Vampire subrace (Door 4 — self-rite, no sire).");
        player.sendMessage(Component.text("The rite is done. You rise as a "
                + manager().displayNameOf(player.getUniqueId())
                + ". Summon Thrall holds your signature slot; the sun is no longer yours; "
                + "a faith rite at a church is the only cure.", NamedTextColor.DARK_RED));
        return true;
    }

    // ------------------------------------------------- status / hub / accident

    /** Text surface for onset / exposure / blessing / lineage — full parity with the hub GUI. */
    public void sendStatusLines(CommandSender sender, Player target) {
        UUID uuid = target.getUniqueId();
        var manager = manager();
        sender.sendMessage(Component.text("=== Status: " + target.getName() + " ===", NamedTextColor.GOLD));
        sender.sendMessage(Component.text("Identity: " + manager.displayNameOf(uuid), manager.colorOf(uuid)));
        RaceManager.OnsetState onset = manager.onsetOf(uuid);
        if (onset != null) {
            sender.sendMessage(Component.text("Accidental onset: stage " + (manager.onsetStageOf(uuid) + 1)
                    + " of " + manager.onsetStagesCfg() + " — the sickness is taking root (fresh infection: "
                    + "a shrine cure still reaches it). Sire is recorded; they may never know.",
                    NamedTextColor.DARK_RED));
        } else if (manager.isVampire(target)) {
            sender.sendMessage(Component.text("Onset: complete — the subrace is carried.", NamedTextColor.DARK_RED));
        } else {
            sender.sendMessage(Component.text("Onset: none.", NamedTextColor.GRAY));
        }
        int window = plugin.getConfig().getInt("subrace.accidental-window-days", 7);
        sender.sendMessage(Component.text("Feeding exposure: " + manager.exposureCount(uuid)
                + " feeding(s) suffered in the last " + window + " day(s) — risk accumulates per feeding.",
                NamedTextColor.GRAY));
        boolean blessed = plugin.getFaithHook().isBlessed(uuid);
        long blessingExpiry = plugin.getFaithHook().blessingExpiryMillis(uuid);
        sender.sendMessage(Component.text(blessed
                ? "Blessing: ACTIVE — accidental vampirism cannot take root while it holds"
                        + (blessingExpiry > 0 ? " (until " + new java.util.Date(blessingExpiry) + ")" : "")
                : "Blessing: none — feedings roll at full risk. A temple blessing (Faith rite) is the defense.",
                blessed ? NamedTextColor.AQUA : NamedTextColor.GRAY));
        UUID sire = manager.sireOf(uuid);
        String sireDisplay = null;
        boolean accidental = false, ritual = false, bestowed = false, cured = false;
        if (sire != null) {
            var lineage = manager.lineageOf(uuid);
            String sireName = Bukkit.getOfflinePlayer(sire).getName();
            sireDisplay = sireName == null ? sire.toString() : sireName;
            accidental = lineage != null && lineage.accidental;
            ritual = lineage != null && lineage.ritual;
            bestowed = lineage != null && lineage.bestowed;
            cured = lineage != null && lineage.cured;
        }
        for (String line : lineageStatusLines(sireDisplay, accidental, ritual, bestowed, cured,
                manager.progenyCount(uuid))) {
            sender.sendMessage(Component.text(line, NamedTextColor.DARK_RED));
        }
    }

    /**
     * The status lineage lines (full-audit F-1, 1.4.9): the sire line
     * when a sire is recorded, and the progeny count ALWAYS. The hub
     * prints the count in both of its lineage branches and /race info
     * prints it sire-or-not; this text leg used to nest the count
     * inside the sire block, so a Door-1 vampire (race selection
     * writes no lineage entry, so sireOf is null) who sired progeny
     * via Door 2 saw the count in the hub and nothing here — the
     * shared line set is now one rule: progeny is not sire-gated.
     * Pure and Bukkit-free so the rule itself is unit-testable.
     */
    static List<String> lineageStatusLines(String sireDisplay, boolean accidental, boolean ritual,
                                           boolean bestowed, boolean cured, int progeny) {
        List<String> lines = new ArrayList<>();
        if (sireDisplay != null) {
            lines.add("Lineage sire: " + sireDisplay
                    + (accidental ? " (ACCIDENTAL)" : "")
                    + (ritual ? " (RITUAL — self-turned, Door 4)" : "")
                    + (bestowed ? " (BESTOWED — temple rite)" : "")
                    + (cured ? " (cured once — provisional until confirmed, R49)" : ""));
        }
        lines.add("Progeny turned: " + progeny);
        return lines;
    }

    private boolean handleStatus(CommandSender sender, String[] args) {
        Player target;
        if (args.length >= 2) {
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(Component.text("Player not found: " + args[1], NamedTextColor.RED));
                return true;
            }
            if (!mayViewOther(sender, target)) return true;
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            sender.sendMessage(Component.text("Usage: /race status <player>", NamedTextColor.YELLOW));
            return true;
        }
        sendStatusLines(sender, target);
        return true;
    }

    private boolean handleHub(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can open the hub. Console: /race status <player>.",
                    NamedTextColor.RED));
            return true;
        }
        plugin.getMenuManager().openHub(player);
        return true;
    }

    /** Admin/RCON: force a Door 3 onset (testing + story repair). The grant still lands via onset completion. */
    private boolean handleAccident(CommandSender sender, String[] args) {
        if (!sender.hasPermission("argutusraces.admin")) {
            sender.sendMessage(Component.text("You need the argutusraces.admin permission.", NamedTextColor.RED));
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage(Component.text("Usage: /race accident <player> [sire]", NamedTextColor.YELLOW));
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(Component.text("Player not found: " + args[1], NamedTextColor.RED));
            return true;
        }
        UUID sire = target.getUniqueId();
        if (args.length >= 3) {
            Player s = Bukkit.getPlayerExact(args[2]);
            if (s == null) {
                sender.sendMessage(Component.text("Sire not found: " + args[2], NamedTextColor.RED));
                return true;
            }
            sire = s.getUniqueId();
        }
        if (manager().beginOnset(target.getUniqueId(), sire)) {
            sender.sendMessage(Component.text("Accidental onset begun on " + target.getName()
                    + " (staged, " + manager().onsetStagesCfg() + " stage(s)).", NamedTextColor.GREEN));
        } else {
            sender.sendMessage(Component.text(target.getName()
                    + " is already a vampire or already in onset.", NamedTextColor.GRAY));
        }
        return true;
    }

    // ------------------------------------------------------------------ cure

    private boolean handleCure(CommandSender sender, String[] args) {
        if (args.length >= 2 && sender.hasPermission("argutusraces.admin")) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(Component.text("Player not found: " + args[1], NamedTextColor.RED));
                return true;
            }
            if (manager().cureVampire(target.getUniqueId())) {
                sender.sendMessage(Component.text("Admin cure: " + target.getName()
                        + "'s Vampire subrace is lifted. Their base signature active returns.", NamedTextColor.GREEN));
                target.sendMessage(Component.text("An admin has lifted your vampirism. Your base race's "
                        + "signature active returns to the slot.", NamedTextColor.GOLD));
            } else {
                sender.sendMessage(Component.text(target.getName() + " does not carry the Vampire subrace.",
                        NamedTextColor.GRAY));
            }
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Usage: /race cure <player> (admin)", NamedTextColor.YELLOW));
            return true;
        }
        if (!manager().isVampire(player)) {
            player.sendMessage(Component.text("You do not carry the Vampire subrace — there is nothing to cure.",
                    NamedTextColor.GRAY));
            return true;
        }
        // The cure is a FAITH RITE and lives in ArgutusFaith (modularity law:
        // Races without Faith installed has NO cure — stated in config too).
        List<String> lines = cureInfoLines();
        for (int i = 0; i < lines.size(); i++) {
            boolean gold = i == 0 || i == lines.size() - 1;
            player.sendMessage(Component.text(lines.get(i), gold ? NamedTextColor.GOLD : NamedTextColor.GRAY));
        }
        return true;
    }

    /**
     * The cure explanation lines. Text surface (/race cure); the hub's
     * Cure item mirrors these verbatim (Interface Law parity, audit V9 —
     * same pattern as ritualInfoLines), so a GUI-only player can learn
     * how vampirism is lifted without typing the command.
     */
    public List<String> cureInfoLines() {
        return List.of(
                "=== The Cure ===",
                "Vampirism lifts only by a faith rite at a church — there is no "
                        + "crafted cure and no other door.",
                "Stand at a temple of a faith willing to cure (Undeath/Death faiths "
                        + "refuse; Sun faiths cure as mission), with a priest of that faith, and use /faith cure.",
                "Vampire-founded churches do not cure — they bestow: at a vampire's "
                        + "church the rite runs the other way, turning the willing instead of lifting the curse.",
                "A vampire-led faction's churches do not cure while that leadership "
                        + "stands — the journey to a willing church beyond its rule is part of the ordeal.",
                "The rite scales with your vampire age: shrine for the fresh, temple "
                        + "for the established, cathedral for the ancient — and a cathedral rite can fail, leaving "
                        + "the sun softened but the curse intact.",
                "The cure is PROVISIONAL (R49): it seals only when you complete the "
                        + "confirmation pilgrimage to a holy site of the curing faith before the deadline. Miss it and "
                        + "the sickness relapses in stages — fully relapsed, only a fresh cure starts the cycle over.");
    }

    // ------------------------------------------------------------------- set

    private boolean handleSet(CommandSender sender, String[] args) {
        if (!sender.hasPermission("argutusraces.admin")) {
            sender.sendMessage(Component.text("You need the argutusraces.admin permission.", NamedTextColor.RED));
            return true;
        }
        if (args.length < 3) {
            sender.sendMessage(Component.text("Usage: /race set <player> <race> [vampire]", NamedTextColor.YELLOW));
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(Component.text("Player not found: " + args[1], NamedTextColor.RED));
            return true;
        }
        if (args[2].equalsIgnoreCase("vampire")) {
            sender.sendMessage(Component.text("Vampire is a subrace now. Set the base race, then add it: "
                    + "/race set " + args[1] + " <race> vampire", NamedTextColor.YELLOW));
            return true;
        }
        Race race = Race.fromName(args[2]);
        if (race == null || race == Race.VAMPIRE) {
            sender.sendMessage(Component.text("Unknown race: " + args[2], NamedTextColor.RED));
            return true;
        }
        manager().forceSetRace(target, race, null, true);
        if (args.length >= 4 && args[3].equalsIgnoreCase("vampire")) {
            manager().grantSubrace(target.getUniqueId(), Subrace.VAMPIRE,
                    SubraceLogic.GrantSource.ADMIN, null);
        }
        sender.sendMessage(Component.text(target.getName() + " is now a "
                + manager().displayNameOf(target.getUniqueId()) + ".", NamedTextColor.GREEN));
        return true;
    }

    // ---------------------------------------------------------------- reload

    private boolean handleReload(CommandSender sender) {
        if (!sender.hasPermission("argutusraces.admin")) {
            sender.sendMessage(Component.text("You need the argutusraces.admin permission.", NamedTextColor.RED));
            return true;
        }
        plugin.reloadConfig();
        manager().load();
        manager().refreshAllOnline();
        sender.sendMessage(Component.text("ArgutusRaces reloaded.", NamedTextColor.GREEN));
        return true;
    }

    // ---------------------------------------------------------- tab complete

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            List<String> subs = new ArrayList<>(List.of(
                    "menu", "select", "confirm", "help", "perks", "info", "spell",
                    "turn", "ritual", "accept", "decline", "cure", "status", "hub"));
            if (sender.hasPermission("argutusraces.admin")) {
                subs.add("set");
                subs.add("reload");
                subs.add("accident");
            }
            for (String s : subs) {
                if (s.startsWith(args[0].toLowerCase(Locale.ROOT))) out.add(s);
            }
            return out;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            switch (sub) {
                case "select" -> {
                    for (Race r : Race.selectableBases()) addIfMatches(out, r.name().toLowerCase(Locale.ROOT), args[1]);
                    addIfMatches(out, "vampire", args[1]);
                }
                case "ritual" -> addIfMatches(out, "confirm", args[1]);
                case "info", "turn", "set", "status", "accident" -> {
                    for (Player p : Bukkit.getOnlinePlayers()) addIfMatches(out, p.getName(), args[1]);
                }
                case "cure" -> {
                    // Only the admin handler honors the player argument
                    // (handleCure); offering names to everyone else would
                    // complete an argument their command silently ignores
                    // (parity audit V10).
                    if (sender.hasPermission("argutusraces.admin")) {
                        for (Player p : Bukkit.getOnlinePlayers()) addIfMatches(out, p.getName(), args[1]);
                    }
                }
                default -> {
                }
            }
            return out;
        }
        if (args.length == 3 && sub.equals("select")) {
            addIfMatches(out, "vampire", args[2]);
            return out;
        }
        if (args.length == 3 && sub.equals("accident")) {
            for (Player p : Bukkit.getOnlinePlayers()) addIfMatches(out, p.getName(), args[2]);
            return out;
        }
        if (args.length == 3 && sub.equals("set")) {
            for (Race r : Race.selectableBases()) addIfMatches(out, r.name().toLowerCase(Locale.ROOT), args[2]);
            return out;
        }
        if (args.length == 4 && sub.equals("set")) {
            addIfMatches(out, "vampire", args[3]);
            return out;
        }
        return out;
    }

    private void addIfMatches(List<String> out, String candidate, String prefix) {
        if (candidate.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))) {
            out.add(candidate);
        }
    }
}
