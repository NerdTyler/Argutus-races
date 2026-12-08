package com.argutus.races;

import com.argutus.races.hook.FaithHook;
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
        sender.sendMessage(Component.text("/race select <race> [vampire|werewolf]", NamedTextColor.YELLOW)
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
        sender.sendMessage(Component.text("/morph", NamedTextColor.YELLOW)
                .append(Component.text(" - your other shape has its OWN command: /morph [status|rite|consecrate|beacon|beacons on|off]", NamedTextColor.GRAY)));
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
            sender.sendMessage(Component.text("/morph grant <player>", NamedTextColor.YELLOW)
                    .append(Component.text(" - admin: grant a player the morph unlock outright", NamedTextColor.GRAY)));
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
            player.sendMessage(Component.text("Usage: /race select <race> [vampire|werewolf]", NamedTextColor.YELLOW));
            return true;
        }
        if (args[1].equalsIgnoreCase("vampire") || args[1].equalsIgnoreCase("werewolf")) {
            Subrace named = Subrace.fromName(args[1]);
            player.sendMessage(Component.text(
                    named.getDisplayName() + " is a SUBRACE, not a race. Pick the race underneath it: "
                            + "/race select <race> " + args[1].toLowerCase(java.util.Locale.ROOT)
                            + " — or open /race menu and choose the " + named.getDisplayName() + " entry.",
                    named.getColor()));
            return true;
        }
        Race race = Race.fromName(args[1]);
        if (race == null || race == Race.VAMPIRE || race == Race.WEREWOLF) {
            player.sendMessage(Component.text("Unknown race. Try /race menu to see them all.", NamedTextColor.RED));
            return true;
        }
        Subrace subrace = null;
        if (args.length >= 3 && (args[2].equalsIgnoreCase("vampire") || args[2].equalsIgnoreCase("werewolf"))) {
            subrace = Subrace.fromName(args[2]);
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
            player.sendMessage(Component.text(subrace == Subrace.WEREWOLF
                    ? "Carrying the Werewolf subrace means Pack Howl REPLACES " + race.getSpellName()
                            + " in your signature slot, the moon strengthens you at night, meat is your "
                            + "true diet, and on full-moon nights the wolf takes you until dawn. Only a "
                            + "faith rite at a church can lift it."
                    : "Carrying the Vampire subrace means Summon Thrall REPLACES " + race.getSpellName()
                            + " in your signature slot, the sun burns you, beds refuse you, and only a "
                            + "faith rite at a church can lift it.", subrace.getColor()));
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
        // 1.4.23: the gate is the CARRIER gate — a vampire OR a werewolf
        // sire, of their own curse (RaceManager.carrierSireGateOpen is
        // this same decision; the wording names both doors).
        boolean carrier = manager().isVampire(sire) || manager().isWerewolf(sire);
        boolean onCooldown = manager().sireOnCooldown(sire.getUniqueId());
        if (RaceManager.sireGateOpen(carrier, onCooldown)) return true;
        if (!carrier) {
            sire.sendMessage(Component.text("Only vampires and werewolves can turn others.", NamedTextColor.RED));
        } else {
            sire.sendMessage(Component.text("Your blood is spent — you can offer a turning again in "
                    + manager().sireCooldownRemainingSeconds(sire.getUniqueId()) + "s.", NamedTextColor.GRAY));
        }
        return false;
    }

    /** The turning config root for a sire's curse (1.4.23): werewolf sires read the werewolf namespace. */
    private String turningRoot(Player sire) {
        return manager().isWerewolf(sire) ? "werewolf.turning" : "subrace.turning";
    }

    private String turningRoot(Subrace subrace) {
        return subrace == Subrace.WEREWOLF ? "werewolf.turning" : "subrace.turning";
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
        int cost = plugin.getConfig().getInt(turningRoot(sire) + ".sire-hunger-cost", 4);
        return SubraceLogic.sireCanPay(sire.getFoodLevel(), cost);
    }

    private boolean sireCanPayNow(Player sire, Subrace subrace) {
        int cost = plugin.getConfig().getInt(turningRoot(subrace) + ".sire-hunger-cost", 4);
        return SubraceLogic.sireCanPay(sire.getFoodLevel(), cost);
    }

    private boolean offerTurningToPlayer(Player sire, Player target) {
        var cfg = plugin.getConfig();
        Subrace curse = manager().turningSubraceOf(sire.getUniqueId());
        if (curse == null) curse = Subrace.VAMPIRE;
        String root = turningRoot(curse);
        if (target.getUniqueId().equals(sire.getUniqueId())) {
            sire.sendMessage(Component.text("You cannot turn yourself.", NamedTextColor.RED));
            return true;
        }
        // MUTUAL EXCLUSION (1.4.23): a carrier of the OTHER curse cannot
        // be turned until cured — stated plainly, never silently refused.
        Subrace targetCurse = manager().getSubrace(target.getUniqueId());
        if (targetCurse == curse) {
            sire.sendMessage(Component.text(target.getName() + " already carries the "
                    + curse.getDisplayName() + " subrace.", NamedTextColor.GRAY));
            return true;
        }
        if (targetCurse != null) {
            sire.sendMessage(Component.text(target.getName() + " already carries the "
                    + targetCurse.getDisplayName() + " curse — one curse at a time. "
                    + "It must be cured before the " + curse.getDisplayName() + " turning can take hold.",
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
        double range = cfg.getDouble(root + ".range", 6.0);
        if (!sire.getWorld().equals(target.getWorld())
                || sire.getLocation().distance(target.getLocation()) > range) {
            sire.sendMessage(Component.text("You must be close to " + target.getName() + " to offer the turning.",
                    NamedTextColor.GRAY));
            return true;
        }
        if (!sireCanPayNow(sire)) {
            sire.sendMessage(Component.text("You are too hungry to sire — feed first. The turning costs "
                    + cfg.getInt(root + ".sire-hunger-cost", 4) + " hunger, paid on acceptance.",
                    NamedTextColor.GRAY));
            return true;
        }
        long expiry = System.currentTimeMillis()
                + cfg.getLong(root + ".offer-expire-seconds", 60L) * 1000L;
        // 1.4.11 (NEW-1): the prompt is opened on the offer INSTANCE
        // createOffer installed, so its close-decline is bound to this
        // offer — a re-offer supersedes cleanly instead of being
        // declined by the stale prompt it replaces. 1.4.23: the offer
        // carries the sire's curse, so acceptance turns to THAT subrace.
        RaceManager.TurningOffer offer = manager().createOffer(target.getUniqueId(), sire.getUniqueId(), expiry, curse);
        plugin.getMenuManager().openTurningPrompt(target, offer);
        target.sendMessage(Component.text(sire.getName() + " offers you the turning. The prompt states what "
                + "it costs you — /race accept or /race decline.", curse.getColor()));
        sire.sendMessage(Component.text("You offer " + target.getName() + " the turning. It is theirs to "
                + "refuse — refusal is never punished.", curse.getColor()));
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
        double range = cfg.getDouble(turningRoot(sire) + ".range", 6.0);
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
        Subrace curse = manager().turningSubraceOf(sire.getUniqueId());
        if (curse == null) curse = Subrace.VAMPIRE;
        if (citizen.alreadyCarries(curse.name())) {
            sire.sendMessage(Component.text(citizen.name() + " already carries the "
                    + curse.getDisplayName() + " subrace.", NamedTextColor.GRAY));
            return true;
        }
        if (citizen.subrace() != null && !citizen.subrace().isBlank()) {
            sire.sendMessage(Component.text(citizen.name() + " already carries another curse — "
                    + "one curse at a time; it must be cured first.", NamedTextColor.GRAY));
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
        int cost = cfg.getInt(turningRoot(curse) + ".sire-hunger-cost", 4);
        final Subrace citizenCurse = curse;
        switch (disposition) {
            case ACCEPT -> {
                // 1.4.6 (audit HIGH-1/HIGH-3 shape): the NPCs write is
                // attempted FIRST. If the hook cannot write right now,
                // NOTHING one-shot is consumed — no hunger cost, no sire
                // cooldown — and the turning can simply be tried again
                // once the hook is back, instead of dying silently.
                if (!npcs.setCitizenSubrace(citizenId, citizenCurse.name())) {
                    sire.sendMessage(Component.text("The turning cannot take hold right now — "
                            + "the citizen's record is unreachable. Nothing was spent; try again shortly.",
                            NamedTextColor.GRAY));
                    return true;
                }
                sire.setFoodLevel(SubraceLogic.foodAfterTurningCost(sire.getFoodLevel(), cost));
                manager().stampSireCooldown(sire.getUniqueId());
                sire.sendMessage(Component.text(citizen.name() + " accepts the gift. The turning is done — "
                        + "they carry the " + citizenCurse.getDisplayName() + " subrace now.", citizenCurse.getColor()));
                plugin.getAnnalsHook().record("TURNING",
                        sire.getName() + " turned the citizen " + citizen.name() + " (" + citizen.race()
                                + "), who now carries the " + citizenCurse.getDisplayName() + " subrace.");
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
        Subrace curse = offer.subraceOrVampire();
        if (sire == null || manager().getSubrace(sire.getUniqueId()) != curse) {
            manager().clearOffer(target.getUniqueId());
            target.sendMessage(Component.text("The offer has lapsed.", NamedTextColor.GRAY));
            return true;
        }
        // MUTUAL EXCLUSION at acceptance (1.4.23): a target who took the
        // other curse since the offer cannot be turned until cured.
        Subrace targetCurse = manager().getSubrace(target.getUniqueId());
        if (targetCurse != null) {
            manager().clearOffer(target.getUniqueId());
            target.sendMessage(Component.text("You already carry the " + targetCurse.getDisplayName()
                    + " curse — one curse at a time. The offer lapses.", NamedTextColor.GRAY));
            return true;
        }
        if (!sireCanPayNow(sire, curse)) {
            manager().clearOffer(target.getUniqueId());
            target.sendMessage(Component.text("Your sire is too hungry to complete the turning — the offer lapses.",
                    NamedTextColor.GRAY));
            sire.sendMessage(Component.text("Too hungry to sire — " + target.getName()
                    + "'s acceptance lapses. Feed first.", NamedTextColor.GRAY));
            return true;
        }
        int cost = plugin.getConfig().getInt(turningRoot(curse) + ".sire-hunger-cost", 4);
        sire.setFoodLevel(SubraceLogic.foodAfterTurningCost(sire.getFoodLevel(), cost));
        manager().stampSireCooldown(sire.getUniqueId());
        long completesAt = SubraceLogic.turningCompletesAt(System.currentTimeMillis(),
                plugin.getConfig().getLong(turningRoot(curse) + ".period-minutes", 20L) * 60_000L);
        manager().beginTurning(target.getUniqueId(), sire.getUniqueId(), completesAt, curse);
        manager().clearOffer(target.getUniqueId());
        target.sendMessage(Component.text(curse == Subrace.WEREWOLF
                ? "The turning begins. It takes hold when the period runs out — "
                        + "then the moon is yours, and on full-moon nights the wolf takes you."
                : "The turning begins. It takes hold when the period runs out — "
                        + "then the night is yours and the sun is not.", curse.getColor()));
        sire.sendMessage(Component.text(target.getName() + " accepts. The turning is underway; "
                + "your progeny rises when it completes.", curse.getColor()));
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

    // ------------------------------------------------- morph (1.4.17)

    /**
     * THE MORPH family (1.4.17, Tyler's rulings 2026-12-03): /morph —
     * a STANDALONE command (Tyler's command-change ruling), executed
     * by MorphCommand and delegated here. /morph toggles the shape;
     * the rite at a church wakes it; a founder's
     * consecration sets what their church teaches; beacons are lit by
     * founders and seen per-player. Every decision routes through
     * MorphLogic / RaceManager — this leg only parses and reports.
     * There is NO listing of churches, traits, or holders anywhere in
     * this family (discovery rule): the rite reads only the church the
     * seeker is standing at.
     */
    public boolean handleMorphFamily(CommandSender sender, String[] args) {
        // The admin grant is the one morph verb the console (RCON — the
        // op surface) may run; everything else needs a body in the world.
        if (args.length >= 1 && args[0].equalsIgnoreCase("grant")) {
            return handleMorphGrant(sender, args);
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can morph.", NamedTextColor.RED));
            return true;
        }
        if (args.length < 1) {
            plugin.getMorphManager().toggleMorph(player);
            return true;
        }
        return switch (args[0].toLowerCase(Locale.ROOT)) {
            case "status", "list" -> handleMorphStatus(player);
            case "rite" -> handleMorphRite(player);
            case "consecrate" -> handleMorphConsecrate(player, args);
            case "beacon" -> handleMorphBeacon(player);
            case "beacons" -> handleMorphBeacons(player, args);
            case "teach" -> handleMorphTeach(player, args);
            case "petition" -> handleMorphPetition(player);
            case "wild" -> handleMorphSite(player, "wild-sites", "WILD", true);
            case "pilgrimage" -> handleMorphSite(player, "pilgrimage", "PILGRIMAGE", false);
            case "honor" -> handleMorphHonor(player, args);
            case "grant" -> handleMorphGrant(sender, args);
            default -> {
                // /morph <form>: a form name is a shift into that form.
                MorphForm named = MorphForm.fromName(args[0]);
                if (named != null) {
                    plugin.getMorphManager().toggleMorph(player, named);
                    yield true;
                }
                player.sendMessage(Component.text(
                        "Usage: /morph [status|list|rite|consecrate [form]|beacon|beacons on|off|teach <player>|petition|wild|pilgrimage|honor <player>|<form>]",
                        NamedTextColor.YELLOW));
                yield true;
            }
        };
    }

    private boolean handleMorphStatus(Player player) {
        UUID uuid = player.getUniqueId();
        player.sendMessage(Component.text("=== Your shapes ===", NamedTextColor.GOLD));
        MorphForm base = manager().baseFormOf(uuid);
        if (base == null && !manager().isVampire(uuid)) {
            player.sendMessage(Component.text("You have no shape — you have no race yet.", NamedTextColor.GRAY));
            return true;
        }
        // /morph list: the player's OWN earned forms — the one list
        // the discovery rules allow, because it is a list of oneself.
        java.util.Set<MorphForm> held = manager().formsHeld(uuid);
        MorphForm worn = plugin.getMorphManager().activeForm(uuid);
        for (MorphForm form : MorphForm.values()) {
            boolean nativeForm = form == base || (form == MorphForm.BAT && manager().isVampire(uuid));
            if (held.contains(form)) {
                String source = String.valueOf(manager().morphSourceOf(uuid, form));
                String flavor = switch (source) {
                    case "MANIFESTATION" -> "born in your blood";
                    case "RITE" -> "earned at a church's rite";
                    case "GRANT" -> "granted outright — the founder's privilege";
                    case "ADMIN" -> "granted by an admin's hand";
                    case "MENTOR" -> "taught by a mentor's hand";
                    case "MENTOR_NPC" -> "taught by a citizen mentor";
                    case "WILD" -> "woken at a wild sacred place";
                    case "PILGRIMAGE" -> "earned by pilgrimage";
                    case "FEAT" -> "earned by living its nature";
                    case "TOURNAMENT" -> "a champion's boon";
                    case "HONOR" -> "bestowed as a faction honor";
                    case "RELIC" -> "woken from a relic";
                    case "DEEP_DRINK" -> "taken by the Deep Drink";
                    default -> "yours";
                };
                player.sendMessage(Component.text(form.displayName() + " — " + flavor
                        + (form == worn ? " (worn now)" : "")
                        + (nativeForm ? " (native)" : ""), NamedTextColor.GREEN));
            } else if (nativeForm) {
                player.sendMessage(Component.text(form.displayName()
                        + " — native to your blood, but it has not woken.", NamedTextColor.GRAY));
            }
        }
        if (manager().isVampire(uuid) && !held.contains(MorphForm.BAT)
                && manager().formAccessible(uuid, MorphForm.BAT)) {
            player.sendMessage(Component.text("Bat — your sire's blood carries it; it answers through them.",
                    NamedTextColor.DARK_RED));
        }
        if (held.isEmpty() && !manager().formAccessible(uuid, MorphForm.BAT)) {
            player.sendMessage(Component.text("No shape has woken in you yet. They are born in the blood, "
                    + "or bestowed — by rite, relic, teacher, feat, and pilgrimage.", NamedTextColor.GRAY));
        }
        player.sendMessage(Component.text("Church beacons: "
                + (manager().beaconToggleOn(uuid) ? "shown to you" : "hidden from you")
                + " (/morph beacons on|off)", NamedTextColor.GRAY));
        return true;
    }

    /** The temple the player stands at (Faith's nearest, inside the rite radius), or null. */
    private FaithHook.TempleInfo templeNear(Player player) {
        FaithHook.TempleInfo temple = plugin.getFaithHook().nearestTemple(player.getLocation());
        if (temple == null) return null;
        org.bukkit.Location loc = MorphManager.parseLocRef(temple.locRef());
        if (loc != null) {
            double radius = plugin.getConfig().getDouble("morph.rite.radius", 12.0);
            if (loc.getWorld() != player.getWorld()
                    || loc.distanceSquared(player.getLocation()) > radius * radius) {
                return null;
            }
        }
        return temple;
    }

    private static UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The morph rite's offering table (config morph.rite.offerings; modest cited defaults). */
    public Map<String, Integer> morphRequiredOfferings() {
        Map<String, Integer> required = new LinkedHashMap<>();
        ConfigurationSection sec = plugin.getConfig().getConfigurationSection("morph.rite.offerings");
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                int n = sec.getInt(key, 0);
                if (n > 0) required.put(key.trim().toUpperCase(Locale.ROOT), n);
            }
        }
        if (required.isEmpty()) {
            required.put("HONEYCOMB", 2);
            required.put("GLOW_BERRIES", 8);
        }
        return required;
    }

    private boolean handleMorphRite(Player player) {
        UUID uuid = player.getUniqueId();
        FaithHook.TempleInfo temple = templeNear(player);
        String religionId = temple == null ? null : temple.religionId();
        MorphForm trait = religionId == null ? null : manager().churchStore().traitOf(religionId);
        FaithHook.ReligionInfo info = religionId == null ? null
                : plugin.getFaithHook().religionInfo(religionId);
        UUID founder = info == null ? null : parseUuid(info.founderId());
        // THE FOUNDER GATE: a church teaches only while its founder may
        // teach — player founders always; NPC-citizen founders only in
        // NPC factions (Tyler's narrowing). An unverifiable founder
        // teaches nothing.
        boolean teachPermitted = founder != null && manager().founderMayTeach(founder);
        // Channel 4: a vampire church (founder-stamped) whose founder
        // HOLDS the bat bestows the bat on vampires at its rite,
        // designated trait or no. The founder may be an NPC citizen —
        // the reads are founder-agnostic, the gate above still binds.
        boolean vampireBestows = religionId != null && manager().isVampire(uuid) && teachPermitted
                && info.founderVampire() && manager().hasFormStored(founder, MorphForm.BAT);
        // A gated church reads as teaching nothing at all.
        MorphForm visibleTrait = teachPermitted ? trait : null;
        Map<String, Integer> required = morphRequiredOfferings();
        boolean offerings = SubraceLogic.offeringsPresent(ritualCarried(player), required);
        MorphLogic.RiteDecision decision = MorphLogic.riteDecision(temple != null,
                visibleTrait != null,
                visibleTrait != null && manager().hasFormStored(uuid, visibleTrait),
                vampireBestows, manager().hasFormStored(uuid, MorphForm.BAT), offerings);
        switch (decision) {
            case ALREADY_UNLOCKED -> player.sendMessage(Component.text(
                    "That shape is already yours.", NamedTextColor.GRAY));
            case NO_CHURCH -> player.sendMessage(Component.text(
                    "No church is near. The rite is performed standing at a temple.", NamedTextColor.RED));
            case TRAIT_MISMATCH -> player.sendMessage(Component.text(
                    "This church teaches no shape you can take. Its founder has set no trait here, "
                            + "or its teaching is not for you.", NamedTextColor.RED));
            case MISSING_OFFERINGS -> {
                player.sendMessage(Component.text("The rite asks an offering. Still needed:",
                        NamedTextColor.RED));
                for (var e : SubraceLogic.offeringsMissing(ritualCarried(player), required).entrySet()) {
                    player.sendMessage(Component.text("  " + e.getKey() + " x" + e.getValue(),
                            NamedTextColor.GRAY));
                }
            }
            case GRANT, VAMPIRE_BESTOWS -> {
                MorphForm granted = decision == MorphLogic.RiteDecision.GRANT
                        ? visibleTrait : MorphForm.BAT;
                for (var e : required.entrySet()) {
                    Material mat = Material.matchMaterial(e.getKey());
                    if (mat != null) player.getInventory().removeItem(new ItemStack(mat, e.getValue()));
                }
                if (!manager().grantForm(uuid, granted, "RITE")) {
                    // Unreachable in practice (eligibility was just decided) —
                    // a rite that did not take never keeps the offering.
                    for (var e : required.entrySet()) {
                        Material mat = Material.matchMaterial(e.getKey());
                        if (mat != null) player.getInventory().addItem(new ItemStack(mat, e.getValue()));
                    }
                    player.sendMessage(Component.text("The rite falters — the offering is returned.",
                            NamedTextColor.RED));
                    return true;
                }
                World world = player.getWorld();
                world.spawnParticle(Particle.PORTAL, player.getLocation().add(0, 1, 0), 40, 0.5, 1.0, 0.5, 0.3);
                player.showTitle(Title.title(
                        Component.text("THE SHAPE WAKES", NamedTextColor.GOLD),
                        Component.text("You are more than you were.", NamedTextColor.GRAY)));
                player.sendMessage(Component.text("The rite is done. The shape of the "
                        + granted.displayName() + " is yours now — /morph "
                        + granted.name().toLowerCase(java.util.Locale.ROOT) + " to take it.",
                        NamedTextColor.GOLD));
                plugin.getAnnalsHook().record("MORPH_RITE",
                        player.getName() + " woke the shape of the " + granted.displayName()
                                + " at a church rite (church: " + religionId + ").");
            }
        }
        return true;
    }

    private boolean handleMorphConsecrate(Player player, String[] args) {
        UUID uuid = player.getUniqueId();
        FaithHook.TempleInfo temple = templeNear(player);
        if (temple == null) {
            player.sendMessage(Component.text(
                    "Stand at your church's temple to set its trait.", NamedTextColor.RED));
            return true;
        }
        // Per-form: the founder designates ONE of the forms they HOLD
        // (named, or their native form by default; a vampire founder
        // naming none defaults to the bat when they hold it).
        MorphForm form = args.length >= 2 ? MorphForm.fromName(args[1]) : null;
        if (form == null) {
            java.util.Set<MorphForm> held = manager().formsHeld(uuid);
            MorphForm base = manager().baseFormOf(uuid);
            if (base != null && held.contains(base)) form = base;
            else if (held.contains(MorphForm.BAT)) form = MorphForm.BAT;
            else if (held.size() == 1) form = held.iterator().next();
        }
        // The one gated designation path (RaceManager.designateChurchTrait)
        // — the same seam the NPCs plugin will drive for citizen founders.
        switch (manager().designateChurchTrait(temple.religionId(), uuid, form)) {
            case NOT_FOUNDER -> player.sendMessage(Component.text(
                    "Only this church's founder may set its trait.", NamedTextColor.RED));
            case NO_FORM -> player.sendMessage(Component.text(
                    "You have no shape to teach — you have no race yet.", NamedTextColor.RED));
            case NOT_UNLOCKED -> player.sendMessage(Component.text(
                    "A church teaches only what its founder HOLDS. That shape is not among yours — "
                            + "name one you hold: /morph consecrate <form>.",
                    NamedTextColor.RED));
            case FOUNDER_GATED -> player.sendMessage(Component.text(
                    "This church may not carry a trait.", NamedTextColor.RED));
            case OK -> {
                player.sendMessage(Component.text("This church now carries the shape of the "
                        + form.displayName() + ". Those of that shape may wake it here.",
                        NamedTextColor.GOLD));
                plugin.getAnnalsHook().record("MORPH_TRAIT",
                        player.getName() + " set their church's morph trait to " + form.displayName()
                                + " (church: " + temple.religionId() + ").");
            }
        }
        return true;
    }

    private boolean handleMorphBeacon(Player player) {
        UUID uuid = player.getUniqueId();
        FaithHook.TempleInfo temple = templeNear(player);
        if (temple == null) {
            player.sendMessage(Component.text(
                    "Stand at your church's temple to tend its beacon.", NamedTextColor.RED));
            return true;
        }
        FaithHook.ReligionInfo info = plugin.getFaithHook().religionInfo(temple.religionId());
        UUID founder = info == null ? null : parseUuid(info.founderId());
        if (founder == null || !founder.equals(uuid)) {
            player.sendMessage(Component.text(
                    "Only this church's founder may tend its beacon.", NamedTextColor.RED));
            return true;
        }
        boolean now = !manager().churchStore().beaconOn(temple.religionId());
        manager().churchStore().setBeacon(temple.religionId(), uuid, now);
        player.sendMessage(Component.text(now
                ? "The beacon is lit. Travelers who keep their beacon-sight on will see its light."
                : "The beacon is doused.", NamedTextColor.GOLD));
        return true;
    }

    private boolean handleMorphBeacons(Player player, String[] args) {
        UUID uuid = player.getUniqueId();
        if (args.length >= 2 && (args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("off"))) {
            boolean on = args[1].equalsIgnoreCase("on");
            manager().setBeaconToggle(uuid, on);
            player.sendMessage(Component.text("Church beacons are now "
                    + (on ? "SHOWN to you." : "HIDDEN from you."), NamedTextColor.GOLD));
            return true;
        }
        player.sendMessage(Component.text("Church beacons: "
                + (manager().beaconToggleOn(uuid) ? "shown" : "hidden")
                + ". Usage: /morph beacons <on|off>", NamedTextColor.YELLOW));
        return true;
    }

    private boolean handleMorphGrant(CommandSender sender, String[] args) {
        if (!sender.hasPermission("argutusraces.admin")) {
            sender.sendMessage(Component.text("Granting the morph unlock needs the "
                    + "argutusraces.admin permission.", NamedTextColor.RED));
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage(Component.text("Usage: /morph grant <player>", NamedTextColor.YELLOW));
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(Component.text("Player not found: " + args[1], NamedTextColor.RED));
            return true;
        }
        // /morph grant <player> [form]: a named form is THE tournament
        // boon's shape; unnamed grants the character's default form.
        MorphForm grantForm = args.length >= 3 ? MorphForm.fromName(args[2]) : null;
        boolean granted = grantForm != null
                ? manager().grantForm(target.getUniqueId(), grantForm, "ADMIN")
                : manager().grantMorphUnlock(target.getUniqueId(), "ADMIN");
        if (granted) {
            sender.sendMessage(Component.text("Granted the morph unlock to " + target.getName() + ".",
                    NamedTextColor.GOLD));
            target.sendMessage(Component.text("The shape wakes in you, by an admin's hand. "
                    + "(/morph)", NamedTextColor.GOLD));
        } else {
            sender.sendMessage(Component.text(target.getName() + " already holds that shape.",
                    NamedTextColor.GRAY));
        }
        return true;
    }

    /** MENTORSHIP: a holder initiates another player — the cost (a long cooldown) lands on the TEACHER. */
    private boolean handleMorphTeach(Player player, String[] args) {
        if (args.length < 2) {
            player.sendMessage(Component.text("Usage: /morph teach <player>", NamedTextColor.YELLOW));
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            player.sendMessage(Component.text("Player not found: " + args[1], NamedTextColor.RED));
            return true;
        }
        switch (manager().teachDecisionFor(player.getUniqueId(), target.getUniqueId())) {
            case DISABLED -> player.sendMessage(Component.text(
                    "Mentorship is not practiced here.", NamedTextColor.GRAY));
            case SELF -> player.sendMessage(Component.text(
                    "You cannot teach yourself what you already are.", NamedTextColor.GRAY));
            case TEACHER_LACKS_FORM -> player.sendMessage(Component.text(
                    "You hold no shape to teach. A mentor gives only what is theirs.", NamedTextColor.RED));
            case TARGET_HAS_FORM -> player.sendMessage(Component.text(
                    target.getName() + " already holds that shape.", NamedTextColor.GRAY));
            case ON_COOLDOWN -> player.sendMessage(Component.text(
                    "Teaching takes something out of the teacher. Your strength for it has not returned yet.",
                    NamedTextColor.RED));
            case OK -> {
                MorphForm form = manager().applyTeach(player.getUniqueId(), target.getUniqueId());
                player.sendMessage(Component.text("You initiate " + target.getName()
                        + " into the shape of the " + form.displayName()
                        + ". The teaching spends you — it will be some days before you can teach again.",
                        NamedTextColor.GOLD));
                target.sendMessage(Component.text(player.getName() + " has initiated you: the shape of the "
                        + form.displayName() + " is yours now. (/morph "
                        + form.name().toLowerCase(java.util.Locale.ROOT) + ")", NamedTextColor.GOLD));
                plugin.getAnnalsHook().record("MORPH_MENTOR",
                        player.getName() + " taught " + target.getName()
                                + " the shape of the " + form.displayName() + ".");
            }
        }
        return true;
    }

    /** NPC MENTORS: record a standing petition — a citizen carrier who chooses to initiate reads it (NPCs-side). */
    private boolean handleMorphPetition(Player player) {
        if (!plugin.getConfig().getBoolean("morph.avenues.npc-mentors.enabled", true)) {
            player.sendMessage(Component.text("No citizen mentors are known here.", NamedTextColor.GRAY));
            return true;
        }
        manager().openPetition(player.getUniqueId());
        player.sendMessage(Component.text("Your petition is spoken. If a citizen who carries a shape "
                + "chooses to initiate you, the shape will come — citizens decide for themselves, "
                + "in their own time.", NamedTextColor.GRAY));
        return true;
    }

    /**
     * WILD SITES + PILGRIMAGE: the site mechanism. Standing at a
     * config-defined sacred place for a form performs its ritual —
     * wild sites ask an offering (the church rite's table); the
     * pilgrimage asks only the journey (its offering is config-off
     * by default). Coordinates are server-ops config, never code.
     */
    private boolean handleMorphSite(Player player, String root, String source, boolean offeringRequired) {
        UUID uuid = player.getUniqueId();
        if (!plugin.getConfig().getBoolean("morph.avenues." + root + ".enabled", true)) {
            player.sendMessage(Component.text("That road is closed.", NamedTextColor.GRAY));
            return true;
        }
        org.bukkit.Location loc = player.getLocation();
        MorphForm form = AvenueLogic.siteAt(manager().avenueSites(root),
                loc.getWorld() == null ? "" : loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ());
        if (form == null) {
            player.sendMessage(Component.text("No sacred place is here. These places are where the world "
                    + "remembers a shape — you will know one when you stand in it.", NamedTextColor.GRAY));
            return true;
        }
        if (manager().hasFormStored(uuid, form)) {
            player.sendMessage(Component.text("The shape of the " + form.displayName()
                    + " is already yours.", NamedTextColor.GRAY));
            return true;
        }
        boolean needsOffering = offeringRequired
                || plugin.getConfig().getBoolean("morph.avenues.pilgrimage.require-offering", false);
        Map<String, Integer> required = needsOffering ? morphRequiredOfferings() : Map.of();
        if (!SubraceLogic.offeringsPresent(ritualCarried(player), required)) {
            player.sendMessage(Component.text("The place asks an offering. Still needed:",
                    NamedTextColor.RED));
            for (var e : SubraceLogic.offeringsMissing(ritualCarried(player), required).entrySet()) {
                player.sendMessage(Component.text("  " + e.getKey() + " x" + e.getValue(), NamedTextColor.GRAY));
            }
            return true;
        }
        for (var e : required.entrySet()) {
            Material mat = Material.matchMaterial(e.getKey());
            if (mat != null) player.getInventory().removeItem(new ItemStack(mat, e.getValue()));
        }
        manager().grantForm(uuid, form, source);
        player.showTitle(Title.title(
                Component.text("THE PLACE REMEMBERS", NamedTextColor.GOLD),
                Component.text("And now, so do you.", NamedTextColor.GRAY)));
        player.sendMessage(Component.text("The shape of the " + form.displayName()
                + " is yours now. (/morph " + form.name().toLowerCase(java.util.Locale.ROOT) + ")",
                NamedTextColor.GOLD));
        plugin.getAnnalsHook().record("MORPH_" + source,
                player.getName() + " woke the shape of the " + form.displayName()
                        + " at a " + root.replace('-', ' ') + ".");
        return true;
    }

    /** FACTION HONOR: a faction leader bestows a form they hold on a member of their own faction. */
    private boolean handleMorphHonor(Player player, String[] args) {
        if (args.length < 2) {
            player.sendMessage(Component.text("Usage: /morph honor <player>", NamedTextColor.YELLOW));
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            player.sendMessage(Component.text("Player not found: " + args[1], NamedTextColor.RED));
            return true;
        }
        switch (manager().honorDecisionFor(player.getUniqueId(), target.getUniqueId())) {
            case DISABLED -> player.sendMessage(Component.text(
                    "Faction honors are not given here.", NamedTextColor.GRAY));
            case NOT_LEADER -> player.sendMessage(Component.text(
                    "Only the leader of " + target.getName() + "'s faction may honor them so.",
                    NamedTextColor.RED));
            case LEADER_LACKS_FORM -> player.sendMessage(Component.text(
                    "You hold no shape to bestow. An honor must be something of yours.", NamedTextColor.RED));
            case TARGET_HAS_FORM -> player.sendMessage(Component.text(
                    target.getName() + " already holds that shape.", NamedTextColor.GRAY));
            case OK -> {
                MorphForm form = manager().applyHonor(player.getUniqueId(), target.getUniqueId());
                player.sendMessage(Component.text("You bestow the shape of the " + form.displayName()
                        + " on " + target.getName() + ", as an honor of your faction.", NamedTextColor.GOLD));
                target.sendMessage(Component.text("Your faction's leader honors you: the shape of the "
                        + form.displayName() + " is yours now. (/morph "
                        + form.name().toLowerCase(java.util.Locale.ROOT) + ")", NamedTextColor.GOLD));
                plugin.getAnnalsHook().record("MORPH_HONOR",
                        player.getName() + " bestowed the shape of the " + form.displayName()
                                + " on " + target.getName() + " as a faction honor.");
            }
        }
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
            Subrace carried = manager().getSubrace(target.getUniqueId());
            if (manager().cureSubrace(target.getUniqueId())) {
                sender.sendMessage(Component.text("Admin cure: " + target.getName()
                        + "'s " + (carried == null ? "" : carried.getDisplayName() + " ")
                        + "subrace is lifted. Their base signature active returns.", NamedTextColor.GREEN));
                target.sendMessage(Component.text("An admin has lifted your curse. Your base race's "
                        + "signature active returns to the slot.", NamedTextColor.GOLD));
            } else {
                sender.sendMessage(Component.text(target.getName() + " does not carry a subrace.",
                        NamedTextColor.GRAY));
            }
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Usage: /race cure <player> (admin)", NamedTextColor.YELLOW));
            return true;
        }
        if (!manager().carriesSubrace(player.getUniqueId())) {
            player.sendMessage(Component.text("You do not carry a subrace — there is nothing to cure.",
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
