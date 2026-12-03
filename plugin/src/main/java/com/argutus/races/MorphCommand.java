package com.argutus.races;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /morph — the STANDALONE morph command (1.4.17, Tyler's
 * command-change ruling 2026-12-03: the shift command is /morph, NOT
 * /race morph). A thin shell: execution delegates to
 * RaceCommand.handleMorphFamily (the verbs — toggle, status, rite,
 * consecrate, beacon, beacons, grant — live there with the rest of
 * the command family), and this class owns only the /morph
 * completion surface.
 */
public final class MorphCommand implements CommandExecutor, TabCompleter {

    private final ArgutusRaces plugin;

    public MorphCommand(ArgutusRaces plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return plugin.getRaceCommand().handleMorphFamily(sender, args);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String verb : List.of("status", "list", "rite", "consecrate", "beacon", "beacons",
                    "teach", "petition", "wild", "pilgrimage", "honor")) {
                addIfMatches(out, verb, args[0]);
            }
            for (MorphForm form : MorphForm.values()) {
                addIfMatches(out, form.name().toLowerCase(Locale.ROOT), args[0]);
            }
            if (sender.hasPermission("argutusraces.admin")) addIfMatches(out, "grant", args[0]);
            return out;
        }
        if (args.length == 2) {
            String verb = args[0].toLowerCase(Locale.ROOT);
            if (verb.equals("beacons")) {
                addIfMatches(out, "on", args[1]);
                addIfMatches(out, "off", args[1]);
            } else if (verb.equals("consecrate")) {
                for (MorphForm form : MorphForm.values()) {
                    addIfMatches(out, form.name().toLowerCase(Locale.ROOT), args[1]);
                }
            } else if (verb.equals("teach") || verb.equals("honor")
                    || (verb.equals("grant") && sender.hasPermission("argutusraces.admin"))) {
                for (Player p : Bukkit.getOnlinePlayers()) addIfMatches(out, p.getName(), args[1]);
            }
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("grant")
                && sender.hasPermission("argutusraces.admin")) {
            for (MorphForm form : MorphForm.values()) {
                addIfMatches(out, form.name().toLowerCase(Locale.ROOT), args[2]);
            }
        }
        return out;
    }

    private void addIfMatches(List<String> out, String candidate, String prefix) {
        if (candidate.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))) {
            out.add(candidate);
        }
    }
}
