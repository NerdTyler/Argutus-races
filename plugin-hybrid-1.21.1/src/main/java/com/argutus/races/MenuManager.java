package com.argutus.races;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class MenuManager implements Listener {

    public static final class PickHolder implements InventoryHolder {
        public enum Mode { NORMAL, VAMPIRE_SUBRACE, BASE_CHOICE }
        private final Mode mode;
        public PickHolder(Mode mode) { this.mode = mode; }
        public Mode mode() { return mode; }
        @Override public Inventory getInventory() { return null; }
    }

    public static final class ConfirmHolder implements InventoryHolder {
        private final Race race;
        private final Subrace subrace;
        public ConfirmHolder(Race race, Subrace subrace) { this.race = race; this.subrace = subrace; }
        public Race race() { return race; }
        public Subrace subrace() { return subrace; }
        @Override public Inventory getInventory() { return null; }
    }

    public static final class TurningHolder implements InventoryHolder {
        private final UUID sire;
        public TurningHolder(UUID sire) { this.sire = sire; }
        public UUID sire() { return sire; }
        @Override public Inventory getInventory() { return null; }
    }

    /** The Door 4 ritual confirm menu (GUI surface of /race ritual). */
    public static final class RitualHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }

    // Fixed grid slots for the race buttons (rows 2 and 3 of a 45-slot GUI).
    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 20, 21, 22, 23};
    private static final int VAMPIRE_SLOT = 23;
    private static final Map<Race, Material> ICONS = Map.ofEntries(
            Map.entry(Race.HUMAN, Material.BREAD),
            Map.entry(Race.ELF, Material.BOW),
            Map.entry(Race.DWARF, Material.IRON_PICKAXE),
            Map.entry(Race.ORC, Material.STONE_AXE),
            Map.entry(Race.HALFLING, Material.WHEAT),
            Map.entry(Race.VAMPIRE, Material.REDSTONE),
            Map.entry(Race.TIEFLING, Material.FLINT_AND_STEEL),
            Map.entry(Race.MERFOLK, Material.TRIDENT),
            Map.entry(Race.DEMON, Material.GOLDEN_SWORD),
            Map.entry(Race.AARAKOCRA, Material.FEATHER),
            Map.entry(Race.TREANT, Material.OAK_SAPLING)
    );

    private final ArgutusRaces plugin;

    public MenuManager(ArgutusRaces plugin) {
        this.plugin = plugin;
    }

    private ItemStack makeItem(Material material, Component name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(name.decoration(TextDecoration.ITALIC, false));
            List<Component> loreComponents = new ArrayList<>();
            for (String line : lore) {
                loreComponents.add(Component.text(line, NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(loreComponents);
            item.setItemMeta(meta);
        }
        return item;
    }

    // --------------------------------------------------------------- pick GUI

    public void openPickMenu(Player player) {
        RaceManager manager = plugin.getRaceManager();
        PickHolder.Mode mode = manager.hasPendingBaseChoice(player.getUniqueId())
                ? PickHolder.Mode.BASE_CHOICE : PickHolder.Mode.NORMAL;
        openPickMenu(player, mode);
    }

    private void openPickMenu(Player player, PickHolder.Mode mode) {
        String title = switch (mode) {
            case NORMAL -> "Choose Your Race";
            case VAMPIRE_SUBRACE -> "Choose the Race Under the Vampire";
            case BASE_CHOICE -> "Choose Your Base Race (Vampire Carried)";
        };
        Inventory inv = Bukkit.createInventory(new PickHolder(mode), 45,
                Component.text(title, NamedTextColor.DARK_PURPLE));

        ItemStack glass = makeItem(Material.GRAY_STAINED_GLASS_PANE, Component.text(""), List.of());
        for (int i = 0; i < 45; i++) inv.setItem(i, glass);

        List<Race> bases = Race.selectableBases();
        for (int i = 0; i < bases.size(); i++) {
            Race race = bases.get(i);
            List<String> lore = new ArrayList<>(List.of(
                    race.getTagline(),
                    "Ability: " + race.getSpellName(),
                    race.getSpellDesc(),
                    ""));
            if (mode == PickHolder.Mode.VAMPIRE_SUBRACE || mode == PickHolder.Mode.BASE_CHOICE) {
                lore.add("With the Vampire subrace: " + SubraceLogic.displayName(
                        race.getDisplayName(), Subrace.VAMPIRE.getDisplayName(),
                        SubraceLogic.bespokeVariant(race.name(), Subrace.VAMPIRE.name())));
                lore.add("Signature becomes Summon Thrall while carried.");
            }
            lore.add("Click to preview");
            inv.setItem(SLOTS[i], makeItem(ICONS.get(race),
                    Component.text(race.getDisplayName(), race.getColor()), lore));
        }
        if (mode == PickHolder.Mode.NORMAL) {
            inv.setItem(VAMPIRE_SLOT, makeItem(Material.REDSTONE,
                    Component.text("Vampire (Subrace)", NamedTextColor.DARK_RED), List.of(
                            "Vampirism is a SUBRACE now — it rides over",
                            "any base race. Pick the race first; the",
                            "vampire package layers on top.",
                            "Summon Thrall takes the signature slot.",
                            "Click to choose the race underneath")));
        }
        player.openInventory(inv);
    }

    // ------------------------------------------------------------ confirm GUI

    public void openConfirmMenu(Player player, Race race, Subrace subrace) {
        Inventory inv = Bukkit.createInventory(new ConfirmHolder(race, subrace), 27,
                Component.text("Confirm Your Choice", NamedTextColor.DARK_RED));

        List<String> lore = new ArrayList<>();
        lore.add("");
        lore.add("This choice is permanent.");
        if (subrace != null) {
            lore.add("");
            lore.add("You will ALSO carry the " + subrace.getDisplayName() + " subrace:");
            lore.add("- Summon Thrall REPLACES " + race.getSpellName());
            lore.add("  in your signature slot while it is carried.");
            lore.add("- Sun burns you; beds refuse you; blood feeds you.");
            lore.add("- It lifts ONLY by a faith rite at a church");
            lore.add("  (requires ArgutusFaith) — there is no other cure.");
            lore.add("- A cure is PROVISIONAL until a confirmation");
            lore.add("  pilgrimage seals it (R49) — unconfirmed, it relapses.");
            String variant = SubraceLogic.bespokeVariant(race.name(), subrace.name());
            if (variant != null) {
                lore.add("- This pairing is a bespoke variant: "
                        + SubraceLogic.variantDisplayName(variant) + ".");
            }
        }
        lore.add("");
        lore.add("Pros:");
        for (String pro : race.getPros()) lore.add("  + " + pro);
        lore.add("Cons:");
        for (String con : race.getCons()) lore.add("  - " + con);

        inv.setItem(13, makeItem(ICONS.get(race),
                Component.text(SubraceLogic.displayName(race.getDisplayName(),
                        subrace == null ? null : subrace.getDisplayName(),
                        SubraceLogic.bespokeVariant(race.name(), subrace == null ? null : subrace.name())),
                        subrace != null ? subrace.getColor() : race.getColor()), lore));
        inv.setItem(11, makeItem(Material.EMERALD_BLOCK,
                Component.text("CONFIRM", NamedTextColor.GREEN), List.of("Lock in your choice")));
        inv.setItem(15, makeItem(Material.REDSTONE_BLOCK,
                Component.text("BACK", NamedTextColor.RED), List.of("Choose again")));
        player.openInventory(inv);
    }

    // ------------------------------------------------------- turning prompt

    /** The consent prompt a would-be sire's offer opens for the target. */
    public void openTurningPrompt(Player player, UUID sire) {
        String sireName = Bukkit.getOfflinePlayer(sire).getName();
        Inventory inv = Bukkit.createInventory(new TurningHolder(sire), 27,
                Component.text("An Offer of Turning", NamedTextColor.DARK_RED));
        List<String> lore = List.of(
                (sireName == null ? "A vampire" : sireName) + " offers to turn you.",
                "",
                "If you accept:",
                "- After one turning period you carry the Vampire subrace.",
                "- Summon Thrall REPLACES your signature active while carried.",
                "- Sun burns you; beds refuse you; blood feeds you.",
                "- It lifts ONLY by a faith rite at a church — and that",
                "- cure stays provisional until a confirmation pilgrimage seals it.",
                "- Your sire is recorded in your lineage forever.",
                "",
                "Refusing costs nothing and is never punished.");
        inv.setItem(13, makeItem(Material.REDSTONE,
                Component.text("The Turning", NamedTextColor.DARK_RED), lore));
        inv.setItem(11, makeItem(Material.EMERALD_BLOCK,
                Component.text("ACCEPT", NamedTextColor.GREEN), List.of("Begin the turning")));
        inv.setItem(15, makeItem(Material.REDSTONE_BLOCK,
                Component.text("REFUSE", NamedTextColor.RED), List.of("Walk away, unchanged")));
        player.openInventory(inv);
    }

    // ------------------------------------------------------------ race hub

    public static final class HubHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }

    /**
     * The race HUB (Interface Law GUI surface): the same identity / onset /
     * exposure / blessing / lineage data as /race status, controller-
     * navigable as a chest inventory. Display only — no state changes here.
     */
    public void openHub(Player player) {
        RaceManager manager = plugin.getRaceManager();
        UUID uuid = player.getUniqueId();
        Inventory inv = Bukkit.createInventory(new HubHolder(), 27,
                Component.text("Race Hub — " + manager.displayNameOf(uuid), NamedTextColor.DARK_PURPLE));
        ItemStack glass = makeItem(Material.GRAY_STAINED_GLASS_PANE, Component.text(""), List.of());
        for (int i = 0; i < 27; i++) inv.setItem(i, glass);

        inv.setItem(10, makeItem(Material.NAME_TAG,
                Component.text("Identity: " + manager.displayNameOf(uuid), manager.colorOf(uuid)),
                List.of("Base race: " + (manager.getRace(player) == null ? "none"
                                : manager.getRace(player).getDisplayName()),
                        "Effective race (Subrace Unity): " + (manager.getEffectiveRace(uuid) == null ? "—"
                                : manager.getEffectiveRace(uuid).getDisplayName()),
                        "Signature active: " + manager.spellNameOf(uuid))));

        RaceManager.OnsetState onset = manager.onsetOf(uuid);
        List<String> onsetLore = new java.util.ArrayList<>();
        if (onset != null) {
            onsetLore.add("Stage " + (manager.onsetStageOf(uuid) + 1) + " of " + manager.onsetStagesCfg());
            onsetLore.add("Fresh infection — a shrine cure still reaches it.");
            onsetLore.add("Completion flips your effective race to Vampire.");
        } else if (manager.isVampire(player)) {
            onsetLore.add("Complete — the subrace is carried.");
        } else {
            onsetLore.add("No onset. Feedings still expose you (below).");
        }
        inv.setItem(12, makeItem(Material.FERMENTED_SPIDER_EYE,
                Component.text("Accidental Onset", NamedTextColor.DARK_RED), onsetLore));

        int window = plugin.getConfig().getInt("subrace.accidental-window-days", 7);
        inv.setItem(14, makeItem(Material.REDSTONE,
                Component.text("Feeding Exposure", NamedTextColor.RED),
                List.of(manager.exposureCount(uuid) + " feeding(s) suffered in the last " + window + " day(s)",
                        "Risk accumulates: each prior feeding raises the next roll.",
                        "Players are exposed exactly as citizens are.")));

        boolean blessed = plugin.getFaithHook().isBlessed(uuid);
        long expiry = plugin.getFaithHook().blessingExpiryMillis(uuid);
        inv.setItem(16, makeItem(Material.GOLDEN_APPLE,
                Component.text("Faith Blessing", blessed ? NamedTextColor.AQUA : NamedTextColor.GRAY),
                blessed ? List.of("ACTIVE — accidental vampirism cannot take root",
                        expiry > 0 ? "Held by ArgutusFaith until " + new java.util.Date(expiry) : "Held by ArgutusFaith")
                        : List.of("None — feedings roll at full risk.",
                                "The defense: a blessing rite at a temple (ArgutusFaith).")));

        UUID sire = manager.sireOf(uuid);
        List<String> lineageLore = new java.util.ArrayList<>();
        if (sire != null) {
            var lineage = manager.lineageOf(uuid);
            String sireName = Bukkit.getOfflinePlayer(sire).getName();
            lineageLore.add("Sire: " + (sireName == null ? sire.toString() : sireName));
            if (lineage != null && lineage.accidental) {
                lineageLore.add("ACCIDENTAL — turned at a feeding;");
                lineageLore.add("the sire may never have known.");
            }
            if (lineage != null && lineage.ritual) {
                lineageLore.add("RITUAL — self-turned by the Rite");
                lineageLore.add("of the First Night; the sire is the self.");
            }
            if (lineage != null && lineage.cured) {
                lineageLore.add("Cured once — provisional until pilgrimage-confirmed (R49).");
            }
            lineageLore.add("Progeny turned: " + manager.progenyCount(uuid));
        } else {
            lineageLore.add("No sire recorded.");
            lineageLore.add("Progeny turned: " + manager.progenyCount(uuid));
        }
        inv.setItem(22, makeItem(Material.BOOK,
                Component.text("Lineage", NamedTextColor.DARK_RED), lineageLore));

        boolean vampire = manager.isVampire(player);
        inv.setItem(24, makeItem(Material.WITHER_SKELETON_SKULL,
                Component.text("Rite of the First Night", NamedTextColor.DARK_RED),
                vampire
                        ? List.of("You already carry the Vampire subrace —",
                                "the rite has nothing to give you.")
                        : List.of("Door 4: turn YOURSELF — no sire, no bite.",
                                "Night, unblessed, offerings in hand,",
                                "and a blood price. Click to view the rite.")));
        player.openInventory(inv);
    }

    // ------------------------------------------------------- ritual menu

    /**
     * The ritual menu (GUI surface of /race ritual): the same disclosure,
     * requirements and live status as the text surface, with an explicit
     * CONFIRM step — the click runs RaceCommand.performRitual, which
     * re-checks every condition and consumes nothing on failure.
     */
    public void openRitualMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new RitualHolder(), 27,
                Component.text("Rite of the First Night", NamedTextColor.DARK_RED));
        inv.setItem(13, makeItem(Material.WITHER_SKELETON_SKULL,
                Component.text("The Rite", NamedTextColor.DARK_RED),
                plugin.getRaceCommand().ritualInfoLines(player)));
        inv.setItem(11, makeItem(Material.EMERALD_BLOCK,
                Component.text("PERFORM THE RITE", NamedTextColor.GREEN),
                List.of("Turn yourself — this is the confirm step")));
        inv.setItem(15, makeItem(Material.REDSTONE_BLOCK,
                Component.text("BACK", NamedTextColor.RED), List.of("Return to the race hub")));
        player.openInventory(inv);
    }

    // ---------------------------------------------------------------- clicks

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getInventory().getHolder() instanceof PickHolder holder) {
            event.setCancelled(true);
            handlePickClick(player, event.getRawSlot(), holder.mode());
        } else if (event.getInventory().getHolder() instanceof ConfirmHolder holder) {
            event.setCancelled(true);
            handleConfirmClick(player, event.getRawSlot(), holder);
        } else if (event.getInventory().getHolder() instanceof HubHolder) {
            event.setCancelled(true);
            if (event.getRawSlot() == 24) openRitualMenu(player);
        } else if (event.getInventory().getHolder() instanceof RitualHolder) {
            event.setCancelled(true);
            handleRitualClick(player, event.getRawSlot());
        } else if (event.getInventory().getHolder() instanceof TurningHolder holder) {
            event.setCancelled(true);
            handleTurningClick(player, event.getRawSlot(), holder);
        }
    }

    private void handlePickClick(Player player, int slot, PickHolder.Mode mode) {
        if (mode == PickHolder.Mode.NORMAL && slot == VAMPIRE_SLOT) {
            openPickMenu(player, PickHolder.Mode.VAMPIRE_SUBRACE);
            return;
        }
        List<Race> bases = Race.selectableBases();
        for (int i = 0; i < bases.size(); i++) {
            if (SLOTS[i] == slot) {
                Race race = bases.get(i);
                Subrace subrace = switch (mode) {
                    case NORMAL -> null;
                    case VAMPIRE_SUBRACE, BASE_CHOICE -> Subrace.VAMPIRE;
                };
                openConfirmMenu(player, race, subrace);
                return;
            }
        }
    }

    private void handleConfirmClick(Player player, int slot, ConfirmHolder holder) {
        if (slot == 11) {
            player.closeInventory();
            plugin.getRaceManager().setRace(player, holder.race(), holder.subrace(), true);
            player.sendMessage(Component.text(
                    "You are now a " + plugin.getRaceManager().displayNameOf(player.getUniqueId()) + "!",
                    plugin.getRaceManager().colorOf(player.getUniqueId())));
            if (holder.subrace() != null) {
                player.sendMessage(Component.text(
                        "The Vampire subrace rides with you. Summon Thrall holds your signature slot; "
                                + "a faith rite at a church is the only cure, provisional until pilgrimage-confirmed.",
                        NamedTextColor.DARK_RED));
            }
        } else if (slot == 15) {
            openPickMenu(player);
        }
    }

    private void handleRitualClick(Player player, int slot) {
        if (slot == 11) {
            player.closeInventory();
            plugin.getRaceCommand().performRitual(player);
        } else if (slot == 15) {
            openHub(player);
        }
    }

    private void handleTurningClick(Player player, int slot, TurningHolder holder) {
        if (slot == 11) {
            player.closeInventory();
            plugin.getRaceCommand().acceptTurning(player);
        } else if (slot == 15) {
            player.closeInventory();
            plugin.getRaceCommand().declineTurning(player);
        }
    }
}
