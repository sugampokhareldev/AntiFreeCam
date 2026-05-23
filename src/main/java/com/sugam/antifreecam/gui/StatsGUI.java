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

import java.util.List;
import java.util.Map;

public class StatsGUI implements Listener {

    private static final String GUI_TITLE = "§8AntiFreeCam Statistics";

    private final AntiFreeCamPlugin plugin;
    private final InventoryHolder guiMarker = new InventoryHolder() {
        @Override public Inventory getInventory() { return null; }
    };

    public StatsGUI(AntiFreeCamPlugin plugin) {
        this.plugin = plugin;
    }

    public void openFor(Player player) {
        Inventory inv = Bukkit.createInventory(guiMarker, 27, GUI_TITLE);
        fillInventory(inv);
        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Inventory topInv = event.getView().getTopInventory();
        if (topInv == null || topInv.getHolder() != guiMarker) return;
        event.setCancelled(true);

        if (event.getRawSlot() == 22) fillInventory(event.getInventory());
    }

    private void fillInventory(Inventory inv) {
        ItemStack bg = makeItem(Material.GRAY_STAINED_GLASS_PANE, "§8", List.of());
        for (int i = 0; i < 27; i++) inv.setItem(i, bg);

        var cml = plugin.getChunkMaskListener();
        if (cml == null) return;
        Map<String, Object> stats = cml.getStats();
        int online = Bukkit.getOnlinePlayers().size();

        inv.setItem(1, makeItem(Material.PLAYER_HEAD, "§6Online Players",
                List.of("§f" + online)));

        inv.setItem(2, makeItem(Material.ENDER_EYE, "§6Tracked (Masked)",
                List.of("§f" + stats.get("tracked_players"),
                         "§7Players with active chunk masking")));

        inv.setItem(3, makeItem(Material.GRASS_BLOCK, "§6Surface Players",
                List.of("§f" + stats.get("surface_players"))));

        inv.setItem(4, makeItem(Material.STONE, "§6Underground Players",
                List.of("§f" + stats.get("underground_players"))));

        inv.setItem(5, makeItem(Material.COMPASS, "§6Active Reveal Tasks",
                List.of("§f" + stats.get("active_reveal_tasks"),
                         "§7Chunk reveal spirals in progress")));

        inv.setItem(6, makeItem(Material.BARRIER, "§6Suppressed Entities",
                List.of("§f" + stats.get("suppressed_entities"),
                         "§7Entities hidden from all players")));

        inv.setItem(7, makeItem(Material.CLOCK, "§6TPS (1-min avg)",
                List.of(tpsColor((double) stats.get("tps_1min"))
                         + stats.get("tps_1min"))));

        inv.setItem(19, makeItem(Material.HOPPER, "§6Chunk Budget/Tick",
                List.of("§f" + stats.get("chunk_budget"),
                         "§7Adaptive — reduces under lag")));

        boolean xray = plugin.getConfig().getBoolean("xray.enabled", false);
        inv.setItem(20, makeItem(xray ? Material.DIAMOND_ORE : Material.STONE,
                "§6Anti-X-Ray",
                List.of(xray ? "§aENABLED" : "§cDISABLED")));

        boolean modDet = plugin.getConfig().getBoolean("mod-detection.enabled", true);
        inv.setItem(21, makeItem(Material.TRIPWIRE_HOOK,
                "§6Mod Detection",
                List.of(modDet ? "§aENABLED" : "§cDISABLED")));

        inv.setItem(22, makeItem(Material.LIME_DYE, "§a⟳ Refresh",
                List.of("§7Click to refresh statistics")));
    }

    private static String tpsColor(double tps) {
        if (tps >= 19.0) return "§a";
        if (tps >= 17.0) return "§e";
        return "§c";
    }

    private ItemStack makeItem(Material mat, String name, List<String> lore) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setLore(lore);
            item.setItemMeta(meta);
        }
        return item;
    }
}
