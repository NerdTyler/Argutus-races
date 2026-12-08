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
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The GUI leg of every player-facing Races surface (Interface Law: same
 * data, same rules as the /race text leg — gates live in RaceManager,
 * this class only renders and dispatches): the race picker, the hub,
 * the turning prompt, and the turn-a-citizen/player pickers.
 */
public class MenuManager implements Listener {

    public static final class PickHolder implements InventoryHolder {
        public enum Mode { NORMAL, VAMPIRE_SUBRACE, WEREWOLF_SUBRACE, BASE_CHOICE }

    /** The subrace a pick mode layers over the chosen base race (null = plain pick). Generic since 1.4.23. */
    static Subrace subraceForMode(PickHolder.Mode mode) {
        return switch (mode) {
            case VAMPIRE_SUBRACE, BASE_CHOICE -> Subrace.VAMPIRE;
            case WEREWOLF_SUBRACE -> Subrace.WEREWOLF;
            case NORMAL -> null;
        };
    }
        private final Mode mode;
        public PickHolder(Mode mode) { this.mode = mode; }
        public Mode mode() { return mode; }
        @Override public Inventory getInventory() { return null; }
    }

    public static final class ConfirmHolder implements InventoryHolder {
        private final Race race;
        private final Subrace subrace;
        private final PickHolder.Mode mode;
        public ConfirmHolder(Race race, Subrace subrace, PickHolder.Mode mode) {
            this.race = race; this.subrace = subrace; this.mode = mode;
        }
        public Race race() { return race; }
        public Subrace subrace() { return subrace; }
        /** The pick-menu mode this confirm was reached from — BACK returns to it (audit V11). */
        public PickHolder.Mode mode() { return mode; }
        @Override public Inventory getInventory() { return null; }
    }

    /**
     * The sire's turning target picker: slot i on page p offers to
     * targets.get(p * TURN_PICK_PAGE_SIZE + i). The page rides in the
     * holder — this plugin's menus keep no per-player page map, and
     * the holder already carries the picker's whole state (the target
     * list), so the page lives with it (full-audit F-2, 1.4.9).
     */
    public static final class TurnPickHolder implements InventoryHolder {
        private final List<UUID> targets;
        private final int page;
        public TurnPickHolder(List<UUID> targets) { this(targets, 0); }
        public TurnPickHolder(List<UUID> targets, int page) {
            this.targets = List.copyOf(targets);
            this.page = page;
        }
        public List<UUID> targets() { return targets; }
        public int page() { return page; }
        @Override public Inventory getInventory() { return null; }
    }

    /** Turn picker paging (full-audit F-2): 45 heads per page; the bottom row is navigation. */
    static final int TURN_PICK_PAGE_SIZE = 45;
    private static final int TURN_PICK_PREV_SLOT = 45;
    private static final int TURN_PICK_NEXT_SLOT = 53;
    private static final int TURN_PICK_PAGE_SLOT = 49;

    // The house pager math, GuiSteps-shaped: pageCount never drops
    // below 1 (an empty picker is one empty page), clamp keeps any
    // requested page inside the real range, and the [start, end)
    // window of a page tiles the list with no gap and no overlap —
    // every candidate is reachable on exactly one page, which is the
    // whole point: /race turn <player> reaches every online player,
    // so the picker must too. Static and Bukkit-free for unit tests.
    static int turnPickerPageCount(int total) {
        return Math.max(1, (Math.max(0, total) + TURN_PICK_PAGE_SIZE - 1) / TURN_PICK_PAGE_SIZE);
    }

    static int turnPickerClampPage(int page, int total) {
        return Math.min(Math.max(0, page), turnPickerPageCount(total) - 1);
    }

    static int turnPickerPageStart(int page) { return Math.max(0, page) * TURN_PICK_PAGE_SIZE; }

    static int turnPickerPageEnd(int page, int total) {
        return Math.min(Math.max(0, total), turnPickerPageStart(page) + TURN_PICK_PAGE_SIZE);
    }

    // ------------------------------------------------- GUI-flow wave (1.4.10)
    //
    // The 2026-11-29 GUI-flow audit found this plugin's GUI graph split
    // in two: the picker component {picker → confirm} and the hub
    // component {hub → ritual, hub → turn picker} never met (L1), and a
    // family of navigation/honesty gaps around them (S1–S6). The fixes
    // below are navigation and disclosure only — no race stats, turning
    // chances, gates or costs moved; every acting click still lands in
    // the same shared RaceCommand paths as before.

    /** Pick menu bottom row: the door to the race hub (every mode). */
    static final int PICK_HUB_SLOT = 40;
    /** Pick menu bottom row: VAMPIRE_SUBRACE's return to the plain list. */
    static final int PICK_MODE_BACK_SLOT = 36;
    /** Turn picker bottom row: BACK to the hub (S2) — a chrome slot, never a target. */
    static final int TURN_PICK_BACK_SLOT = 48;
    /** Turn picker bottom row: the sire's price, printed before any offer (S6). */
    static final int TURN_PICK_PRICE_SLOT = 50;

    /**
     * The pick menu's chrome resolution (L1/S3): what a bottom-row click
     * means, before any race-slot mapping is consulted. "HUB" — the door
     * to the race hub, present in every mode, so the picker and the hub
     * are one graph now; "BACK_TO_NORMAL" — the Vampire-subrace picker's
     * in-GUI return to the plain race list, present only in that mode.
     * Null: not chrome — the click falls through to the race buttons.
     * Static and Bukkit-free so the screen graph itself is unit-testable.
     */
    static String pickChromeAction(int slot, PickHolder.Mode mode) {
        if (slot == PICK_HUB_SLOT) return "HUB";
        if (slot == PICK_MODE_BACK_SLOT && (mode == PickHolder.Mode.VAMPIRE_SUBRACE
                || mode == PickHolder.Mode.WEREWOLF_SUBRACE)) {
            return "BACK_TO_NORMAL";
        }
        return null;
    }

    /**
     * The hub's picker door (L1, other direction): a player with no base
     * race sees "Choose Your Race" in the Perks slot, and its click opens
     * the picker — an unraced or migration player who opens the hub first
     * is one click from the choice instead of reading a command name in
     * lore. Static so the graph edge is unit-testable.
     */
    static boolean hubPickDoorShown(boolean hasRace) {
        return !hasRace;
    }

    /**
     * The footer every hub READOUT item carries (S5): Identity, Onset,
     * Exposure, Blessing, Perks, Cure and Lineage display state and open
     * nothing; the acting items (Cast, Offer, Rite, Turn Citizen) say
     * what their click does. Readouts and buttons sat in one grid with
     * one styling and clicks on readouts did literally nothing — the
     * mark makes the distinction visible before the click, not after.
     */
    static final String READOUT_MARK = "Readout — your state at a glance; not a button.";

    static List<String> readout(List<String> lore) {
        List<String> out = new ArrayList<>(lore);
        out.add(READOUT_MARK);
        return out;
    }

    /** The sire's price, stated BEFORE an offer is made (S6) — one wording, hub and picker. */
    static String sirePriceLine(int hungerCost) {
        return "Costs you " + hungerCost + " hunger, paid when they accept.";
    }

    /**
     * The hub Cast item's lore for a player with no base race (NEW-2,
     * 1.4.11): it names the Choose Your Race door ON THIS SCREEN (the
     * L1 hallway's hub-side door, slot 18 — rendered in exactly the
     * state this lore shows in), not a command. The pre-L1 wording
     * ("Pick a race first — /race menu") survived the hallway on this
     * one item, so the screen gave two different directions for the
     * same next step.
     */
    static List<String> castNoRaceLore() {
        return List.of("Pick a race first — the Choose Your Race",
                "door on this screen opens the picker.");
    }

    /**
     * NEW-B (1.4.13): which hub doors refuse IN PLACE. Offer the
     * Turning (slot 23) always refused in place — openTurnPicker
     * judges the sire gate first and the hub stays open — while Cast
     * (slot 20) and Turn a Citizen (slot 25) closed the hub BEFORE
     * their shared paths refused, ejecting the player into the world
     * with the refusal. One behaviour for all three doors now
     * (NAMED CHOICE: refuse in place with the hub open — the
     * stricter, less destructive reading): a click whose shared path
     * can only refuse at its gate fires the refusal with the hub
     * left open; an eligible click still closes first, as it always
     * has. The Cast predicate is tryCast's own refusal condition —
     * the same state castNoRaceLore above renders in — and the
     * citizen-turn predicate is the sire gate slot 23's picker
     * stands behind, so a click on cooldown refuses in place too,
     * not only a non-vampire's. Static and Bukkit-free so the rule
     * is unit-testable.
     */
    static boolean hubCastRefusesInPlace(boolean hasBaseRace, boolean vampire) {
        return !hasBaseRace && !vampire;
    }

    static boolean hubCitizenTurnRefusesInPlace(boolean sireGateOpen) {
        return !sireGateOpen;
    }

    /**
     * The turning prompt's lore (S4): the numbers a deciding player
     * wants are stated on the prompt itself — the offer's expiry in
     * seconds and the turning period in minutes (both config values,
     * read at open time) — and the Esc rule is written down: closing
     * this prompt refuses the offer (see onClose). Static and
     * Bukkit-free so the disclosure is unit-testable.
     */
    static List<String> turningPromptLore(String sireName, long expireSeconds, long periodMinutes) {
        return List.of(
                (sireName == null ? "A vampire" : sireName) + " offers to turn you.",
                "",
                "If you accept:",
                "- After one turning period (" + periodMinutes + " minutes) you carry the Vampire subrace.",
                "- Summon Thrall REPLACES your signature active while carried.",
                "- Sun burns you; beds refuse you; blood feeds you.",
                "- It lifts ONLY by a faith rite at a church — and that",
                "- cure stays provisional until a confirmation pilgrimage seals it.",
                "- Your sire is recorded in your lineage forever.",
                "",
                "This offer stands for " + expireSeconds + " seconds.",
                "Closing this prompt (Esc) REFUSES it — your sire is told.",
                "Refusing costs nothing and is never punished.");
    }

    /** The werewolf turning prompt's lore (1.4.23): the vampire prompt's shape, the moon's terms. */
    static List<String> turningPromptLoreWerewolf(String sireName, long expireSeconds, long periodMinutes) {
        return List.of(
                (sireName == null ? "A werewolf" : sireName) + " offers to turn you.",
                "",
                "If you accept:",
                "- After one turning period (" + periodMinutes + " minutes) you carry the Werewolf subrace.",
                "- Pack Howl REPLACES your signature active while carried.",
                "- The night strengthens you; meat feeds you fully, other food half.",
                "- On FULL-MOON nights the wolf takes you until dawn — no shedding it, no sleep.",
                "- It lifts ONLY by a faith rite at a church — and that",
                "- cure stays provisional until a confirmation pilgrimage seals it.",
                "- Your sire is recorded in your lineage forever.",
                "",
                "This offer stands for " + expireSeconds + " seconds.",
                "Closing this prompt (Esc) REFUSES it — your sire is told.",
                "Refusing costs nothing and is never punished.");
    }

    /**
     * The Esc-close rule for the turning prompt (S4, NAMED CHOICE:
     * decline on close). A dismissed prompt used to leave the offer
     * standing in silence until expiry — no refusal reached the sire,
     * and the target could still /race accept afterwards. Now closing
     * the prompt IS the refusal, through the shared declineTurning path,
     * but only when the offer that stands for the target is the very
     * offer this prompt presented. Since 1.4.11 (NEW-1) "the very
     * offer" is judged by the offer's instance id, not the sire alone:
     * when a sire re-offers inside the window, the fresh offer
     * supersedes the presented one, and the stale prompt's close event
     * (fired as the new prompt opens over it) must not decline the
     * fresh offer — same sire is not same offer. The ACCEPT/REFUSE
     * clicks clear the offer through their shared paths BEFORE the
     * inventory closes, so this predicate is false by the time their
     * close event arrives — a click is never double-counted as a
     * refusal. (offerId is -1 when no offer stands.)
     */
    static boolean turningCloseDeclines(UUID offerSire, long offerId, UUID holderSire, long holderId) {
        return offerSire != null && offerId == holderId && offerSire.equals(holderSire);
    }

    public static final class TurningHolder implements InventoryHolder {
        private final UUID sire;
        private final long offerId;
        public TurningHolder(UUID sire, long offerId) { this.sire = sire; this.offerId = offerId; }
        public UUID sire() { return sire; }
        public long offerId() { return offerId; }
        @Override public Inventory getInventory() { return null; }
    }

    /** The Door 4 ritual confirm menu (GUI surface of /race ritual). */
    public static final class RitualHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }

    // Fixed grid slots for the race buttons (rows 2 and 3 of a 45-slot GUI).
    // NEW-3 (1.4.11): the base grid NEVER contains VAMPIRE_SLOT. The old
    // table's eleventh entry WAS 23 — dormant only because
    // Race.selectableBases() returns 10 today; an eleventh base race
    // would have rendered on slot 23 in every mode and been shadowed
    // there by the Vampire entry in NORMAL mode (handlePickClick tests
    // VAMPIRE_SLOT before the race loop), pickable in the subrace modes
    // and unreachable in the plain picker. The grid now runs
    // 10–16 / 20–22 / 24–25 — twelve seats, 23 left to the Vampire
    // entry alone — and GuiFlowFixTest pins the separation (distinct
    // slots, no Vampire/chrome alias, headroom over selectableBases),
    // so adding a base race past the grid fails a test, not a player.
    static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 20, 21, 22, 24, 25};
    static final int VAMPIRE_SLOT = 23;
    /** The Werewolf entry in NORMAL mode (1.4.23): a free grid seat, distinct from every race/chrome slot. */
    static final int WEREWOLF_SLOT = 29;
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
        if (!manager.raceChoiceOpen(player.getUniqueId())) {
            // S1 (GUI-flow audit): a settled player used to walk the whole
            // pick → confirm path and be refused only at the final click.
            // The walk stops at the door now — the manager's permanence
            // predicate, read at open — and the player lands on the hub,
            // the screen their ongoing life actually uses (L1).
            player.sendMessage(Component.text(
                    "You already have a race — choices are permanent. Your home is the race hub.",
                    NamedTextColor.RED));
            openHub(player);
            return;
        }
        PickHolder.Mode mode = manager.hasPendingBaseChoice(player.getUniqueId())
                ? PickHolder.Mode.BASE_CHOICE : PickHolder.Mode.NORMAL;
        openPickMenu(player, mode);
    }

    private void openPickMenu(Player player, PickHolder.Mode mode) {
        String title = switch (mode) {
            case NORMAL -> "Choose Your Race";
            case VAMPIRE_SUBRACE -> "Choose the Race Under the Vampire";
            case WEREWOLF_SUBRACE -> "Choose the Race Under the Werewolf";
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
            Subrace modeSubrace = PickHolder.subraceForMode(mode);
            if (modeSubrace != null) {
                // Generic overlay display (1.4.23): NO bespoke variants
                // exist for the werewolf — bespokeVariant returns null
                // for it by design, and the plain overlay name renders.
                lore.add("With the " + modeSubrace.getDisplayName() + " subrace: " + SubraceLogic.displayName(
                        race.getDisplayName(), modeSubrace.getDisplayName(),
                        SubraceLogic.bespokeVariant(race.name(), modeSubrace.name())));
                lore.add("Signature becomes " + modeSubrace.getSignatureSpellName() + " while carried.");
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
            inv.setItem(WEREWOLF_SLOT, makeItem(Material.BONE,
                    Component.text("Werewolf (Subrace)", NamedTextColor.GOLD), List.of(
                            "The werewolf curse is a SUBRACE — it rides",
                            "over any base race. Pick the race first;",
                            "the moon package layers on top.",
                            "Pack Howl takes the signature slot.",
                            "Click to choose the race underneath")));
        }
        if (mode == PickHolder.Mode.VAMPIRE_SUBRACE || mode == PickHolder.Mode.WEREWOLF_SUBRACE) {
            // S3: the subrace picker swapped the whole inventory with no
            // way back but Esc + reopen. BACK returns to the plain list.
            inv.setItem(PICK_MODE_BACK_SLOT, makeItem(Material.REDSTONE_BLOCK,
                    Component.text("BACK", NamedTextColor.RED),
                    List.of("Return to the full race list")));
        }
        // L1: the hallway between the two GUI components — the picker
        // carries a door to the hub in every mode, so a player who
        // arrives here (join flow, /race menu, the hub's own door) can
        // always reach the plugin's home screen by clicking.
        inv.setItem(PICK_HUB_SLOT, makeItem(Material.COMPASS,
                Component.text("Race Hub", NamedTextColor.GOLD), List.of(
                        "Your home screen: identity, perks, the cure,",
                        "turning and the rite.",
                        "Click to open it")));
        player.openInventory(inv);
    }

    // ------------------------------------------------------------ confirm GUI

    public void openConfirmMenu(Player player, Race race, Subrace subrace, PickHolder.Mode mode) {
        Inventory inv = Bukkit.createInventory(new ConfirmHolder(race, subrace, mode), 27,
                Component.text("Confirm Your Choice", NamedTextColor.DARK_RED));

        List<String> lore = new ArrayList<>();
        lore.add("");
        lore.add("This choice is permanent.");
        if (!plugin.getRaceManager().raceChoiceOpen(player.getUniqueId())) {
            // S1, belt and braces: the picker door stops settled players
            // before this screen, but if a confirm is ever reached with a
            // settled race (a stale inventory, a future caller), the
            // screen itself says CONFIRM will refuse — it never presents
            // the lock-in as available.
            lore.add("You already have a race — CONFIRM will refuse.");
        }
        if (subrace != null) {
            lore.add("");
            lore.add("You will ALSO carry the " + subrace.getDisplayName() + " subrace:");
            lore.add("- " + subrace.getSignatureSpellName() + " REPLACES " + race.getSpellName());
            lore.add("  in your signature slot while it is carried.");
            lore.add(subrace == Subrace.WEREWOLF
                    ? "- The night strengthens you; meat is your true diet; the full moon takes you."
                    : "- Sun burns you; beds refuse you; blood feeds you.");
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

    /**
     * The consent prompt a would-be sire's offer opens for the target.
     * The holder is stamped with the offer's instance id (1.4.11,
     * NEW-1), so this prompt's close can decline only this offer.
     */
    public void openTurningPrompt(Player player, RaceManager.TurningOffer offer) {
        String sireName = Bukkit.getOfflinePlayer(offer.sire()).getName();
        Inventory inv = Bukkit.createInventory(new TurningHolder(offer.sire(), offer.id()), 27,
                Component.text("An Offer of Turning", NamedTextColor.DARK_RED));
        // S4: the expiry and the turning period are stated on the prompt
        // (config values, read at open), and the lore names the Esc rule
        // the close handler enforces — closing IS refusing.
        boolean wolf = offer.subraceOrVampire() == Subrace.WEREWOLF;
        String root = wolf ? "werewolf.turning" : "subrace.turning";
        List<String> lore = wolf
                ? turningPromptLoreWerewolf(sireName,
                        plugin.getConfig().getLong(root + ".offer-expire-seconds", 60L),
                        plugin.getConfig().getLong(root + ".period-minutes", 20L))
                : turningPromptLore(sireName,
                        plugin.getConfig().getLong(root + ".offer-expire-seconds", 60L),
                        plugin.getConfig().getLong(root + ".period-minutes", 20L));
        inv.setItem(13, makeItem(wolf ? Material.BONE : Material.REDSTONE,
                Component.text("The Turning", wolf ? NamedTextColor.GOLD : NamedTextColor.DARK_RED), lore));
        inv.setItem(11, makeItem(Material.EMERALD_BLOCK,
                Component.text("ACCEPT", NamedTextColor.GREEN), List.of("Begin the turning")));
        inv.setItem(15, makeItem(Material.REDSTONE_BLOCK,
                Component.text("REFUSE", NamedTextColor.RED), List.of("Walk away, unchanged")));
        player.openInventory(inv);
    }

    // ------------------------------------------------------- turning picker

    /**
     * The sire's target picker (GUI surface of /race turn <player>,
     * Interface Law parity, audit V7): one head per other online player,
     * with their live state as lore. The click lands in
     * RaceCommand.guiOfferTurningToPlayer — the shared offer path — so
     * every gate (sire, range, hunger, target state) re-runs at click
     * time; this menu is a view, never a second rulebook.
     *
     * The picker itself stands behind the sire gates (re-audit N1):
     * it is a browse over other players, so it opens only for a sire
     * who could make an offer right now — the refusal is sireMayTurn's
     * own wording, via guiMayOpenTurnPicker. And the state lore rides
     * along only for a viewer the text leg would let read another
     * player's data (V4's mayViewOther rule: self or
     * argutusraces.admin — a candidate is never the viewer, so admin);
     * everyone else sees names and the offer prompt, and a target's
     * state surfaces only in the click-time offer messages, exactly
     * as /race turn reports it.
     *
     * Paging (full-audit F-2, 1.4.9): the picker used to render into
     * all 54 slots and silently stop at the 54th candidate — anyone
     * past that was GUI-unreachable while /race turn <player> (and
     * its completion) reached them. It now renders 45 heads a page
     * with prev/next arrows and a page indicator in the bottom row,
     * so every candidate sits on a page, as the text leg's reach is
     * the standard. The candidate list is re-snapshotted on each
     * page render, the same open-time snapshot semantics the picker
     * always had; a target is still resolved live at click time.
     */
    public void openTurnPicker(Player sire) {
        openTurnPicker(sire, 0);
    }

    private void openTurnPicker(Player sire, int page) {
        if (!plugin.getRaceCommand().guiMayOpenTurnPicker(sire)) return;
        RaceManager manager = plugin.getRaceManager();
        boolean showState = sire.hasPermission("argutusraces.admin");
        List<Player> candidates = new ArrayList<>();
        for (Player candidate : Bukkit.getOnlinePlayers()) {
            if (!candidate.getUniqueId().equals(sire.getUniqueId())) candidates.add(candidate);
        }
        List<UUID> targets = new ArrayList<>();
        for (Player candidate : candidates) targets.add(candidate.getUniqueId());
        int clamped = turnPickerClampPage(page, targets.size());
        Inventory inv = Bukkit.createInventory(new TurnPickHolder(targets, clamped), 54,
                Component.text("Offer the Turning", NamedTextColor.DARK_RED));
        int slot = 0;
        for (int idx = turnPickerPageStart(clamped); idx < turnPickerPageEnd(clamped, candidates.size()); idx++) {
            Player candidate = candidates.get(idx);
            UUID uuid = candidate.getUniqueId();
            Race race = manager.getRace(candidate);
            List<String> lore = turnCandidateLore(
                    race == null ? null : race.getDisplayName(),
                    manager.isVampire(candidate),
                    manager.pendingTurningOf(uuid) != null,
                    showState);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            if (meta != null) {
                meta.setOwningPlayer(candidate);
                meta.displayName(Component.text(candidate.getName(), NamedTextColor.RED)
                        .decoration(TextDecoration.ITALIC, false));
                List<Component> loreComponents = new ArrayList<>();
                for (String line : lore) {
                    loreComponents.add(Component.text(line, NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false));
                }
                meta.lore(loreComponents);
                head.setItemMeta(meta);
            }
            inv.setItem(slot++, head);
        }
        if (targets.isEmpty()) {
            inv.setItem(22, makeItem(Material.BARRIER,
                    Component.text("No one else is online", NamedTextColor.GRAY),
                    List.of("A turning offer needs its target present.")));
        }
        int pages = turnPickerPageCount(targets.size());
        if (pages > 1) {
            if (clamped > 0) {
                inv.setItem(TURN_PICK_PREV_SLOT, makeItem(Material.ARROW,
                        Component.text("Previous page", NamedTextColor.YELLOW),
                        List.of("Page " + clamped + " of " + pages)));
            }
            if (clamped < pages - 1) {
                inv.setItem(TURN_PICK_NEXT_SLOT, makeItem(Material.ARROW,
                        Component.text("Next page", NamedTextColor.YELLOW),
                        List.of("Page " + (clamped + 2) + " of " + pages)));
            }
            inv.setItem(TURN_PICK_PAGE_SLOT, makeItem(Material.PAPER,
                    Component.text("Page " + (clamped + 1) + " of " + pages, NamedTextColor.GRAY),
                    List.of(targets.size() + " candidate(s) — every one on a page,",
                            "as /race turn <player> reaches all of them.")));
        }
        // S2: the turn picker is a hub child like the ritual menu, but
        // it alone offered only Esc — which lands the sire in the world,
        // not back at the hub they came from. BACK sits in the bottom
        // (chrome) row, rendered on every page, single-page included.
        inv.setItem(TURN_PICK_BACK_SLOT, makeItem(Material.REDSTONE_BLOCK,
                Component.text("BACK", NamedTextColor.RED),
                List.of("Return to the race hub")));
        // S6: the sire's price stands on the picker itself, before any
        // offer is clicked — it used to exist only in refusal text
        // after a failed offer.
        inv.setItem(TURN_PICK_PRICE_SLOT, makeItem(Material.REDSTONE,
                Component.text("The Sire's Price", NamedTextColor.DARK_RED),
                List.of(sirePriceLine(plugin.getConfig().getInt(
                        "subrace.turning.sire-hunger-cost", 4)))));
        sire.openInventory(inv);
    }

    /**
     * One candidate's picker lore (re-audit N1): the state lines — base
     * race, Vampire subrace, already turning — are other-player race
     * data, included only when showState says the viewer may read
     * another player's state (the V4 mayViewOther rule: self or
     * argutusraces.admin; a candidate is never the viewer, so admin).
     * The offer prompt always shows. Static and Bukkit-free so the
     * disclosure rule itself is unit-testable.
     */
    static List<String> turnCandidateLore(String raceDisplayName, boolean vampire, boolean turning,
                                          boolean showState) {
        List<String> lore = new ArrayList<>();
        if (showState) {
            lore.add("Base race: " + (raceDisplayName == null
                    ? "none yet — the turning needs a race underneath" : raceDisplayName));
            if (vampire) lore.add("Already carries the Vampire subrace.");
            if (turning) lore.add("Already turning.");
            lore.add("Click to offer the turning.");
        } else {
            // S6 (GUI-flow audit): the N1 privacy rule hides candidate
            // state from non-admin sires — but the old lore then printed
            // a bare "Click to offer the turning" on heads that may
            // already be vampires or already turning, as if the offer
            // could land. The prompt now says the state is private and
            // the refusal, if any, arrives with the offer — honest about
            // what the click can promise without leaking the state.
            lore.add("Click to offer the turning — their state is");
            lore.add("private; the offer will say if it cannot land.");
        }
        return lore;
    }

    private void handleTurnPickClick(Player sire, int slot, TurnPickHolder holder) {
        // Navigation first (full-audit F-2): the bottom row is never a target.
        if (slot == TURN_PICK_BACK_SLOT) {
            openHub(sire);
            return;
        }
        if (slot == TURN_PICK_PREV_SLOT && holder.page() > 0) {
            openTurnPicker(sire, holder.page() - 1);
            return;
        }
        if (slot == TURN_PICK_NEXT_SLOT && holder.page() < turnPickerPageCount(holder.targets().size()) - 1) {
            openTurnPicker(sire, holder.page() + 1);
            return;
        }
        if (slot < 0 || slot >= TURN_PICK_PAGE_SIZE) return;
        int index = turnPickerPageStart(holder.page()) + slot;
        if (index >= holder.targets().size()) return;
        Player target = Bukkit.getPlayer(holder.targets().get(index));
        sire.closeInventory();
        if (target == null) {
            sire.sendMessage(Component.text("That player is no longer online.", NamedTextColor.GRAY));
            return;
        }
        plugin.getRaceCommand().guiOfferTurningToPlayer(sire, target);
    }

    // ------------------------------------------------------------ race hub

    public static final class HubHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }

    /**
     * The race HUB (Interface Law GUI surface): the same identity / onset /
     * exposure / blessing / lineage data as /race status, plus the perks,
     * cure, cast and turning surfaces of /race perks, /race cure,
     * /race spell and /race turn — controller-navigable as a chest
     * inventory. Display items only read; the buttons that act (cast,
     * turning offers, the rite) each route into the exact shared method
     * of their text twin, never a GUI-side rulebook.
     */
    public void openHub(Player player) {
        RaceManager manager = plugin.getRaceManager();
        UUID uuid = player.getUniqueId();
        Inventory inv = Bukkit.createInventory(new HubHolder(), 27,
                Component.text("Race Hub — " + manager.displayNameOf(uuid), NamedTextColor.DARK_PURPLE));
        ItemStack glass = makeItem(Material.GRAY_STAINED_GLASS_PANE, Component.text(""), List.of());
        for (int i = 0; i < 27; i++) inv.setItem(i, glass);

        // Identity — the /race info field set, incl. the vampire fields
        // (age, blood-ward, turning countdown) the hub used to omit (V3).
        List<String> identityLore = new ArrayList<>(List.of(
                "Base race: " + (manager.getRace(player) == null ? "none"
                        : manager.getRace(player).getDisplayName()),
                "Effective race (Subrace Unity): " + (manager.getEffectiveRace(uuid) == null ? "—"
                        : manager.getEffectiveRace(uuid).getDisplayName()),
                "Signature active: " + manager.spellNameOf(uuid)));
        if (manager.isVampire(player)) {
            long since = manager.vampireSinceMillis(uuid);
            if (since > 0) {
                identityLore.add("Vampire for "
                        + (System.currentTimeMillis() - since) / 86_400_000L + " day(s).");
            }
            if (manager.isBloodDemon(uuid)) {
                identityLore.add(manager.isWarded(uuid)
                        ? "Blood-ward: ACTIVE (" + manager.wardRemainingSeconds(uuid) + "s left)"
                        : "Blood-ward: DOWN — water is acid until you drink.");
            }
            RaceManager.PendingTurning turning = manager.pendingTurningOf(uuid);
            if (turning != null) {
                identityLore.add("A turning is in progress ("
                        + Math.max(0, (turning.completesAt() - System.currentTimeMillis()) / 1000)
                        + "s to go).");
            }
        }
        if (manager.hasPendingBaseChoice(uuid)) {
            identityLore.add("Owes a base-race choice (subrace migration).");
        }
        inv.setItem(10, makeItem(Material.NAME_TAG,
                Component.text("Identity: " + manager.displayNameOf(uuid), manager.colorOf(uuid)),
                readout(identityLore)));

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
                Component.text("Accidental Onset", NamedTextColor.DARK_RED), readout(onsetLore)));

        int window = plugin.getConfig().getInt("subrace.accidental-window-days", 7);
        inv.setItem(14, makeItem(Material.REDSTONE,
                Component.text("Feeding Exposure", NamedTextColor.RED),
                readout(List.of(manager.exposureCount(uuid) + " feeding(s) suffered in the last " + window + " day(s)",
                        "Risk accumulates: each prior feeding raises the next roll.",
                        "Players are exposed exactly as citizens are."))));

        boolean blessed = plugin.getFaithHook().isBlessed(uuid);
        long expiry = plugin.getFaithHook().blessingExpiryMillis(uuid);
        inv.setItem(16, makeItem(Material.GOLDEN_APPLE,
                Component.text("Faith Blessing", blessed ? NamedTextColor.AQUA : NamedTextColor.GRAY),
                readout(blessed ? List.of("ACTIVE — accidental vampirism cannot take root",
                        expiry > 0 ? "Held by ArgutusFaith until " + new java.util.Date(expiry) : "Held by ArgutusFaith")
                        : List.of("None — feedings roll at full risk.",
                                "The defense: a blessing rite at a temple (ArgutusFaith)."))));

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
            if (lineage != null && lineage.bestowed) {
                lineageLore.add("BESTOWED — temple rite;");
                lineageLore.add("the officiant stands as sire.");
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
                Component.text("Lineage", NamedTextColor.DARK_RED), readout(lineageLore)));

        boolean vampire = manager.isVampire(player);

        // Perks (V2): the /race perks readout for the CURRENT race — the
        // same shared lines, verbatim. For a player with NO base race
        // this slot is instead the picker DOOR (L1, the hallway's other
        // direction): the hub used to offer them only lore naming a
        // command; now the item acts — it opens the picker, in the mode
        // the owed state dictates (plain choice, or the migration's
        // base choice under the carried Vampire subrace).
        if (hubPickDoorShown(manager.getRace(player) != null)) {
            inv.setItem(18, makeItem(Material.COMPASS,
                    Component.text("Choose Your Race", NamedTextColor.GOLD),
                    List.of("You have no base race yet — the choice is owed",
                            "and permanent. Click to open the race picker,",
                            "the same picker as /race menu.")));
        } else {
            inv.setItem(18, makeItem(Material.ENCHANTED_BOOK,
                    Component.text("Perks & Abilities", NamedTextColor.AQUA),
                    readout(plugin.getRaceCommand().perksLines(player))));
        }

        // Cast (V5): routes into the same tryCast as /race spell and the
        // sneak + right-click gesture.
        inv.setItem(20, makeItem(Material.BLAZE_ROD,
                Component.text("Cast: " + manager.spellNameOf(uuid), NamedTextColor.GOLD),
                manager.getRace(player) == null && !vampire
                        ? castNoRaceLore()
                        : List.of("Click to cast your signature active.",
                                "The same cast as /race spell and the",
                                "sneak + right-click gesture (empty main hand).")));

        // The Cure (V9): the /race cure explanation, verbatim.
        inv.setItem(21, makeItem(Material.MILK_BUCKET,
                Component.text("The Cure", NamedTextColor.GOLD),
                readout(plugin.getRaceCommand().cureInfoLines())));

        // Turning offers (V7/V8): the picker and the faced-citizen offer.
        // Both land in RaceCommand's shared offer paths — gates included.
        // S6: the sire's hunger price is printed on both offer doors,
        // before any offer is made — the same line the picker carries.
        String sirePrice = sirePriceLine(plugin.getConfig().getInt(
                "subrace.turning.sire-hunger-cost", 4));
        inv.setItem(23, makeItem(Material.GHAST_TEAR,
                Component.text("Offer the Turning", NamedTextColor.RED),
                vampire
                        ? List.of("Pick who to offer the gift to.",
                                "Every check of /race turn <player> runs",
                                "on the offer — range, hunger, and their",
                                "right to refuse, which is never punished.",
                                sirePrice)
                        : List.of("Only vampires can turn others.")));
        inv.setItem(25, makeItem(Material.BELL,
                Component.text("Turn a Citizen", NamedTextColor.RED),
                vampire
                        ? List.of("Face a citizen within reach, then click.",
                                "The same offer as /race turn with no target —",
                                "their disposition decides: accept, refuse,",
                                "flee, or report the attempt.",
                                sirePrice)
                        : List.of("Only vampires can turn others.")));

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
            if (event.getRawSlot() == 18
                    && hubPickDoorShown(plugin.getRaceManager().getRace(player) != null)) {
                // The picker door (L1): rendered only for a player with
                // no base race; for everyone else slot 18 is the Perks
                // readout and the click does nothing, as readouts do.
                openPickMenu(player);
            }
            else if (event.getRawSlot() == 24) openRitualMenu(player);
            else if (event.getRawSlot() == 20) {
                // NEW-B (1.4.13): in the state castNoRaceLore names,
                // tryCast can only refuse — the refusal fires with the
                // hub left open, slot 23's behaviour. An eligible cast
                // still closes first, as it always has.
                if (!hubCastRefusesInPlace(plugin.getRaceManager().getRace(player) != null,
                        plugin.getRaceManager().isVampire(player))) {
                    player.closeInventory();
                }
                plugin.getSpellManager().tryCast(player);
            } else if (event.getRawSlot() == 23) {
                openTurnPicker(player);
            } else if (event.getRawSlot() == 25) {
                // NEW-B (1.4.13): behind a closed sire gate the shared
                // path can only refuse — the refusal fires in place
                // (hub stays open, slot 23's behaviour). An open gate
                // still closes first, as it always has.
                if (!hubCitizenTurnRefusesInPlace(
                        plugin.getRaceManager().sireGateOpen(player.getUniqueId()))) {
                    player.closeInventory();
                }
                plugin.getRaceCommand().guiOfferTurningToCitizen(player);
            }
        } else if (event.getInventory().getHolder() instanceof TurnPickHolder holder) {
            event.setCancelled(true);
            handleTurnPickClick(player, event.getRawSlot(), holder);
        } else if (event.getInventory().getHolder() instanceof RitualHolder) {
            event.setCancelled(true);
            handleRitualClick(player, event.getRawSlot());
        } else if (event.getInventory().getHolder() instanceof TurningHolder holder) {
            event.setCancelled(true);
            handleTurningClick(player, event.getRawSlot(), holder);
        }
    }

    private void handlePickClick(Player player, int slot, PickHolder.Mode mode) {
        // Chrome first (L1/S3): the hub door and the subrace picker's
        // return live in the bottom row, judged before any race slot —
        // the turn picker's navigation-first discipline.
        String chrome = pickChromeAction(slot, mode);
        if ("HUB".equals(chrome)) {
            openHub(player);
            return;
        }
        if ("BACK_TO_NORMAL".equals(chrome)) {
            openPickMenu(player, PickHolder.Mode.NORMAL);
            return;
        }
        if (mode == PickHolder.Mode.NORMAL && slot == VAMPIRE_SLOT) {
            openPickMenu(player, PickHolder.Mode.VAMPIRE_SUBRACE);
            return;
        }
        if (mode == PickHolder.Mode.NORMAL && slot == WEREWOLF_SLOT) {
            openPickMenu(player, PickHolder.Mode.WEREWOLF_SUBRACE);
            return;
        }
        List<Race> bases = Race.selectableBases();
        for (int i = 0; i < bases.size(); i++) {
            if (SLOTS[i] == slot) {
                Race race = bases.get(i);
                Subrace subrace = PickHolder.subraceForMode(mode);
                openConfirmMenu(player, race, subrace, mode);
                return;
            }
        }
    }

    private void handleConfirmClick(Player player, int slot, ConfirmHolder holder) {
        if (slot == 11) {
            player.closeInventory();
            if (!plugin.getRaceManager().setRace(player, holder.race(), holder.subrace(), true)) {
                // The manager's permanence backstop refused (audit V1):
                // a settled race cannot be overwritten from this menu —
                // the same refusal the text path gives, now enforced in
                // the one home both legs share.
                player.sendMessage(Component.text(
                        "You already have a race — choices are permanent.", NamedTextColor.RED));
                return;
            }
            player.sendMessage(Component.text(
                    "You are now a " + plugin.getRaceManager().displayNameOf(player.getUniqueId()) + "!",
                    plugin.getRaceManager().colorOf(player.getUniqueId())));
            // L1: the success message names the hub — the screen where
            // everything the player will actually use from here lives
            // (perks, cast, cure, lineage, turning, the rite). A GUI-only
            // player who is never told never finds it.
            player.sendMessage(Component.text(
                    "Your race hub is your home from here: /race hub — perks, the cure, "
                            + "turning and the rite live there.",
                    NamedTextColor.GRAY));
            if (holder.subrace() != null) {
                player.sendMessage(Component.text(
                        "The " + holder.subrace().getDisplayName() + " subrace rides with you. "
                                + holder.subrace().getSignatureSpellName() + " holds your signature slot; "
                                + "a faith rite at a church is the only cure, provisional until pilgrimage-confirmed.",
                        holder.subrace().getColor()));
            }
        } else if (slot == 15) {
            // BACK returns to the mode this flow started in (audit V11):
            // a Vampire-subrace pick backs into the Vampire picker, not
            // the plain one — the subrace intent is never silently dropped.
            openPickMenu(player, holder.mode());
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
            // The shared path runs BEFORE the close (S4): accept clears
            // the offer, so the close event below reads no standing
            // offer and cannot double-count this click as an Esc-refusal.
            plugin.getRaceCommand().acceptTurning(player);
            player.closeInventory();
        } else if (slot == 15) {
            plugin.getRaceCommand().declineTurning(player);
            player.closeInventory();
        }
    }

    /**
     * Esc-close of the turning prompt (S4, NAMED CHOICE: decline on
     * close). Dismissing "An Offer of Turning" used to leave the offer
     * standing in silence until its expiry — no refusal reached the
     * sire, and the target could still /race accept afterwards. The
     * prompt's lore now states the rule and this handler enforces it:
     * closing the prompt refuses the offer through the shared
     * declineTurning path (the sire is told), but only when the offer
     * still standing for the target is the one this prompt presented —
     * a newer offer is never declined by a stale prompt's close, from
     * another sire or (1.4.11, NEW-1) from the same sire re-offering:
     * the close is keyed to the offer instance (turningCloseDeclines).
     * ACCEPT/REFUSE clicks clear the offer before their close fires,
     * so they never land here.
     */
    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        if (event.getInventory().getHolder() instanceof TurningHolder holder) {
            RaceManager.TurningOffer offer = plugin.getRaceManager().offerOf(player.getUniqueId());
            if (turningCloseDeclines(offer == null ? null : offer.sire(),
                    offer == null ? -1L : offer.id(), holder.sire(), holder.offerId())) {
                plugin.getRaceCommand().declineTurning(player);
            }
        }
    }
}
