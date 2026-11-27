package com.argutus.races;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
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

public class MenuManager implements Listener {

    private final ArgutusRaces plugin;

    public MenuManager(ArgutusRaces plugin) {
        this.plugin = plugin;
    }

    public static final class PickHolder implements InventoryHolder {
        @Override public Inventory getInventory() { return null; }
    }

    public static final class ConfirmHolder implements InventoryHolder {
        private final Race race;
        public ConfirmHolder(Race race) { this.race = race; }
        public Race getRace() { return race; }
        @Override public Inventory getInventory() { return null; }
    }

    private ItemStack raceIcon(Race race) {
        ItemStack item = new ItemStack(race.getIcon());
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(race.getDisplayName(), race.getColor())
                    .decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            for (String pro : race.getPros()) {
                lore.add(Component.text("+ " + pro, NamedTextColor.GREEN)
                        .decoration(TextDecoration.ITALIC, false));
            }
            for (String con : race.getCons()) {
                lore.add(Component.text("- " + con, NamedTextColor.RED)
                        .decoration(TextDecoration.ITALIC, false));
            }
            lore.add(Component.text(""));
            lore.add(Component.text("Spell: " + race.getSpellName(), NamedTextColor.LIGHT_PURPLE)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text(race.getSpellDesc(), NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text(""));
            lore.add(Component.text("Click to choose - you will confirm next.", NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack filler() {
        ItemStack item = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(" "));
            item.setItemMeta(meta);
        }
        return item;
    }

    public void openPickMenu(Player player) {
        Inventory inv = Bukkit.createInventory(new PickHolder(), 27,
                Component.text("Choose Your Race", NamedTextColor.DARK_PURPLE));
        ItemStack filler = filler();
        for (int i = 0; i < 27; i++) inv.setItem(i, filler);
        Race[] races = Race.values();
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 20, 21, 22, 23};
        for (int i = 0; i < races.length && i < slots.length; i++) {
            inv.setItem(slots[i], raceIcon(races[i]));
        }
        player.openInventory(inv);
    }

    public void openConfirmMenu(Player player, Race race) {
        Inventory inv = Bukkit.createInventory(new ConfirmHolder(race), 27,
                Component.text("Become a " + race.getDisplayName() + "?", race.getColor()));
        ItemStack filler = filler();
        for (int i = 0; i < 27; i++) inv.setItem(i, filler);
        inv.setItem(13, raceIcon(race));

        ItemStack confirm = new ItemStack(Material.EMERALD_BLOCK);
        ItemMeta cm = confirm.getItemMeta();
        if (cm != null) {
            cm.displayName(Component.text("CONFIRM - this is permanent", NamedTextColor.GREEN)
                    .decoration(TextDecoration.ITALIC, false));
            cm.lore(List.of(
                    Component.text("Only an admin can change your race later.", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("You also receive your one-time starter kit.", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false)));
            confirm.setItemMeta(cm);
        }
        inv.setItem(11, confirm);

        ItemStack back = new ItemStack(Material.REDSTONE_BLOCK);
        ItemMeta bm = back.getItemMeta();
        if (bm != null) {
            bm.displayName(Component.text("Go back", NamedTextColor.RED)
                    .decoration(TextDecoration.ITALIC, false));
            back.setItemMeta(bm);
        }
        inv.setItem(15, back);

        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        InventoryHolder holder = event.getInventory().getHolder();

        if (holder instanceof PickHolder) {
            event.setCancelled(true);
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.GRAY_STAINED_GLASS_PANE) return;
            for (Race race : Race.values()) {
                if (race.getIcon() == clicked.getType()) {
                    if (plugin.getRaceManager().hasRace(player)) {
                        player.sendMessage(Component.text(
                                "You already have a race. Only an admin can change it.", NamedTextColor.RED));
                        player.closeInventory();
                        return;
                    }
                    openConfirmMenu(player, race);
                    return;
                }
            }
        } else if (holder instanceof ConfirmHolder confirmHolder) {
            event.setCancelled(true);
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null) return;
            if (clicked.getType() == Material.EMERALD_BLOCK) {
                Race race = confirmHolder.getRace();
                plugin.getRaceManager().setRace(player, race, true);
                player.closeInventory();
                player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);
                player.sendMessage(Component.text("You are now a ", NamedTextColor.GOLD)
                        .append(Component.text(race.getDisplayName(), race.getColor()))
                        .append(Component.text("! Your starter kit is in your inventory. "
                                + "Cast " + race.getSpellName() + " with sneak + right-click (empty hand).",
                                NamedTextColor.GOLD)));
            } else if (clicked.getType() == Material.REDSTONE_BLOCK) {
                openPickMenu(player);
            }
        }
    }
}
