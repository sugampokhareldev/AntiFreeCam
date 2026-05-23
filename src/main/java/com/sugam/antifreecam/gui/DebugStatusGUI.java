package com.sugam.antifreecam.gui;

import com.sugam.antifreecam.AntiFreeCamPlugin;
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
import org.bukkit.inventory.meta.SkullMeta;

import java.util.*;

public class DebugStatusGUI implements Listener {

    private static final String GUI_TITLE_ALL    = "§8Debug Status — All Players";
    private static final String GUI_TITLE_SINGLE = "§8Debug Status — ";

    private final AntiFreeCamPlugin plugin;

    private final InventoryHolder allPlayersMarker = new InventoryHolder() {
        @Override public Inventory getInventory() { return null; }
    };
    private final InventoryHolder singlePlayerMarker = new InventoryHolder() {
        @Override public Inventory getInventory() { return null; }
    };

    public DebugStatusGUI(AntiFreeCamPlugin plugin) {
        this.plugin = plugin;
    }

    public void openAllPlayers(Player viewer) {
        Collection<? extends Player> online = Bukkit.getOnlinePlayers();
        int size = Math.min(54, ceilToRows(online.size()));
        Inventory inv = Bukkit.createInventory(allPlayersMarker, size, GUI_TITLE_ALL);
        fillAllPlayers(inv, online);
        viewer.openInventory(inv);
    }

    public void openSinglePlayer(Player viewer, Player target) {
        Inventory inv = Bukkit.createInventory(singlePlayerMarker, 27,
                GUI_TITLE_SINGLE + target.getName());
        fillSinglePlayer(inv, target);
        viewer.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Inventory topInv = event.getView().getTopInventory();
        if (topInv == null) return;
        if (topInv.getHolder() != allPlayersMarker && topInv.getHolder() != singlePlayerMarker) return;
        event.setCancelled(true);
    }

    private void fillAllPlayers(Inventory inv, Collection<? extends Player> online) {
        ItemStack bg = makeBg();
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, bg);

        int slot = 0;
        for (Player p : online) {
            if (slot >= inv.getSize()) break;
            inv.setItem(slot++, buildPlayerHead(p));
        }
    }

    private void fillSinglePlayer(Inventory inv, Player target) {
        ItemStack bg = makeBg();
        for (int i = 0; i < 27; i++) inv.setItem(i, bg);
        inv.setItem(13, buildPlayerHead(target));
    }

    private ItemStack buildPlayerHead(Player target) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        if (meta == null) return head;

        meta.setOwningPlayer(target);
        meta.setDisplayName("§e" + target.getName());

        List<String> lore = new ArrayList<>();
        UUID uuid = target.getUniqueId();

        var cml = plugin.getChunkMaskListener();
        if (cml != null) {
            String raw = cml.getDebugInfo(uuid);
            for (String line : raw.split("\n")) {
                if (line.contains("=== AntiFreeCam debug:")) continue;
                lore.add(line);
            }
        }

        String brand = plugin.getModDetectionListener() != null
                ? plugin.getModDetectionListener().getBrand(uuid) : null;
        Set<String> channels = plugin.getModDetectionListener() != null
                ? plugin.getModDetectionListener().getChannels(uuid) : Set.of();

        lore.add("§7Brand:         §f" + (brand != null ? brand : "§8unknown"));
        lore.add("§7Channels:      §f" + channels.size());
        if (!channels.isEmpty()) {
            int shown = 0;
            for (String ch : channels) {
                if (shown >= 5) { lore.add("§8  ... +" + (channels.size() - 5) + " more"); break; }
                lore.add("§8  ▸ §7" + ch);
                shown++;
            }
        }

        meta.setLore(lore);
        head.setItemMeta(meta);
        return head;
    }

    private static ItemStack makeBg() {
        ItemStack item = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) { meta.setDisplayName("§8"); item.setItemMeta(meta); }
        return item;
    }

    private static int ceilToRows(int players) {
        int needed = Math.max(9, ((players + 8) / 9) * 9);
        return Math.min(54, needed);
    }
}
