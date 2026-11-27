package com.argutus.races;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class RaceCommand implements CommandExecutor, TabCompleter {

    private static final String USAGE = "Usage: /race <menu|select|help|perks|info|set|reload>";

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
            if (sender instanceof Player player) {
                if (manager().hasRace(player)) {
                    showHelp(sender);
                } else {
                    plugin.getMenuManager().openPickMenu(player);
                }
            } else {
                sender.sendMessage(USAGE);
            }
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "menu" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Only players can open the race menu.");
                    return true;
                }
                if (manager().hasRace(player)) {
                    sender.sendMessage(Component.text(
                            "You already have a race. Only an admin can change it.", NamedTextColor.RED));
                } else {
                    plugin.getMenuManager().openPickMenu(player);
                }
            }
            case "select" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Only players can use /race select.");
                    return true;
                }
                Race current = manager().getRace(player);
                if (current != null) {
                    sender.sendMessage(Component.text("You are already a ", NamedTextColor.RED)
                            .append(Component.text(current.getDisplayName(), current.getColor()))
                            .append(Component.text(". Race changes are admin-only.", NamedTextColor.RED)));
                    return true;
                }
                if (args.length >= 2) {
                    Race race = Race.fromName(args[1]);
                    if (race == null) {
                        sender.sendMessage(Component.text("Unknown race: " + args[1], NamedTextColor.RED));
                        sender.sendMessage(Component.text("Valid races: " + validRaceList(),
                                NamedTextColor.GRAY));
                        return true;
                    }
                    manager().setRace(player, race, true);
                    sender.sendMessage(Component.text("You are now a ", NamedTextColor.GREEN)
                            .append(Component.text(race.getDisplayName(), race.getColor()))
                            .append(Component.text("!", NamedTextColor.GREEN)));
                    sender.sendMessage(Component.text("  Spell: " + race.getSpellName()
                            + " - sneak + right-click with an empty hand to cast.",
                            NamedTextColor.LIGHT_PURPLE));
                    sender.sendMessage(Component.text("  Headline perk: " + race.getPros()[0],
                            NamedTextColor.GREEN));
                } else {
                    plugin.getMenuManager().openPickMenu(player);
                }
            }
            case "help", "perks" -> {
                if (args.length >= 2) {
                    Race race = Race.fromName(args[1]);
                    if (race == null) {
                        sender.sendMessage(Component.text("Unknown race: " + args[1]
                                + " - try /race help for the list.", NamedTextColor.RED));
                        return true;
                    }
                    showRaceHelp(sender, race);
                } else {
                    showHelp(sender);
                }
            }
            case "info" -> {
                if (args.length >= 2) {
                    if (!sender.hasPermission("argutusraces.admin")) {
                        sender.sendMessage(Component.text(
                                "You can only view your own race info.", NamedTextColor.RED));
                        return true;
                    }
                    Player target = Bukkit.getPlayerExact(args[1]);
                    if (target == null) {
                        sender.sendMessage(Component.text("Player not found (must be online): " + args[1],
                                NamedTextColor.RED));
                        return true;
                    }
                    showInfo(sender, target);
                } else if (sender instanceof Player player) {
                    showInfo(sender, player);
                } else {
                    sender.sendMessage("Usage: /race info <player>");
                }
            }
            case "set" -> {
                if (!sender.hasPermission("argutusraces.admin")) {
                    sender.sendMessage(Component.text("You need the argutusraces.admin permission.",
                            NamedTextColor.RED));
                    return true;
                }
                if (args.length < 3) {
                    sender.sendMessage("Usage: /race set <player> <race>");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    sender.sendMessage(Component.text("Player not found (must be online): " + args[1],
                            NamedTextColor.RED));
                    return true;
                }
                Race race = Race.fromName(args[2]);
                if (race == null) {
                    sender.sendMessage(Component.text("Unknown race: " + args[2], NamedTextColor.RED));
                    return true;
                }
                manager().setRace(target, race, true);
                sender.sendMessage(Component.text(target.getName() + " is now a ", NamedTextColor.GREEN)
                        .append(Component.text(race.getDisplayName(), race.getColor())));
                target.sendMessage(Component.text("An admin has set your race to ", NamedTextColor.GOLD)
                        .append(Component.text(race.getDisplayName(), race.getColor())));
            }
            case "reload" -> {
                if (!sender.hasPermission("argutusraces.admin")) {
                    sender.sendMessage(Component.text("You need the argutusraces.admin permission.",
                            NamedTextColor.RED));
                    return true;
                }
                plugin.reloadConfig();
                manager().refreshAllOnline();
                sender.sendMessage(Component.text("ArgutusRaces config reloaded; attributes reapplied.",
                        NamedTextColor.GREEN));
            }
            default -> sender.sendMessage(USAGE);
        }
        return true;
    }

    private String validRaceList() {
        List<String> names = new ArrayList<>();
        for (Race race : Race.values()) {
            names.add(race.name().toLowerCase(Locale.ROOT));
        }
        return String.join(", ", names);
    }

    private void showHelp(CommandSender sender) {
        sender.sendMessage(Component.text("=== Argutus Races ===", NamedTextColor.GOLD));
        for (Race race : Race.values()) {
            sender.sendMessage(Component.text(race.getDisplayName(), race.getColor())
                    .append(Component.text(" - " + race.getTagline(), NamedTextColor.GRAY)));
        }
        sender.sendMessage(Component.text(
                "/race select - pick your race (first time only; changes are admin-only)",
                NamedTextColor.YELLOW));
        sender.sendMessage(Component.text(
                "/race help <race> - full rundown of a race's perks, weaknesses and spell",
                NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("/race info - your current race", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text(
                "Cast your spell: sneak + right-click with an empty hand.", NamedTextColor.GRAY));
    }

    private void showRaceHelp(CommandSender sender, Race race) {
        sender.sendMessage(Component.text("=== " + race.getDisplayName() + " ===", race.getColor()));
        sender.sendMessage(Component.text(race.getTagline(), NamedTextColor.GRAY));
        for (String pro : race.getPros()) {
            sender.sendMessage(Component.text("  + " + pro, NamedTextColor.GREEN));
        }
        for (String con : race.getCons()) {
            sender.sendMessage(Component.text("  - " + con, NamedTextColor.RED));
        }
        sender.sendMessage(Component.text("  Spell: " + race.getSpellName() + " - " + race.getSpellDesc(),
                NamedTextColor.LIGHT_PURPLE));
        for (String note : race.getNotes()) {
            sender.sendMessage(Component.text("  * " + note, NamedTextColor.GRAY));
        }
    }

    private void showInfo(CommandSender viewer, Player target) {
        Race race = manager().getRace(target);
        if (race == null) {
            viewer.sendMessage(Component.text(target.getName() + " has not picked a race yet.",
                    NamedTextColor.GRAY));
            return;
        }
        viewer.sendMessage(Component.text(target.getName() + " - ", NamedTextColor.WHITE)
                .append(Component.text(race.getDisplayName(), race.getColor())));
        for (String pro : race.getPros()) {
            viewer.sendMessage(Component.text("  + " + pro, NamedTextColor.GREEN));
        }
        for (String con : race.getCons()) {
            viewer.sendMessage(Component.text("  - " + con, NamedTextColor.RED));
        }
        long cd = plugin.getSpellManager().cooldownRemainingSeconds(target);
        viewer.sendMessage(Component.text("  Spell: " + race.getSpellName()
                + (cd > 0 ? " (cooldown " + cd + "s)" : " (ready)"), NamedTextColor.LIGHT_PURPLE));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String sub : List.of("menu", "select", "help", "perks", "info", "set", "reload")) {
                if (sub.startsWith(args[0].toLowerCase(Locale.ROOT))) out.add(sub);
            }
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("help") || args[0].equalsIgnoreCase("perks")
                || args[0].equalsIgnoreCase("select"))) {
            for (Race race : Race.values()) {
                if (race.name().toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) {
                    out.add(race.name().toLowerCase(Locale.ROOT));
                }
            }
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("set") || args[0].equalsIgnoreCase("info"))) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) {
                    out.add(p.getName());
                }
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("set")) {
            for (Race race : Race.values()) {
                if (race.name().toLowerCase(Locale.ROOT).startsWith(args[2].toLowerCase(Locale.ROOT))) {
                    out.add(race.name().toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }
}
