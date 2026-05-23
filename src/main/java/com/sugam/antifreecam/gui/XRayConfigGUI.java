package com.sugam.antifreecam.gui;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.sugam.antifreecam.AntiFreeCamPlugin;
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

import java.util.*;

public class XRayConfigGUI implements Listener {

    private static final String GUI_TITLE  = "§8Anti-X-Ray Settings";
    private static final int    TOGGLE_SLOT = 49; // bottom row centre

    private static final List<Material> TRACKED_BLOCKS = List.of(
            Material.DIAMOND_ORE,         Material.DEEPSLATE_DIAMOND_ORE,
            Material.EMERALD_ORE,         Material.DEEPSLATE_EMERALD_ORE,
            Material.GOLD_ORE,            Material.DEEPSLATE_GOLD_ORE,
            Material.IRON_ORE,            Material.DEEPSLATE_IRON_ORE,
            Material.COAL_ORE,            Material.DEEPSLATE_COAL_ORE,
            Material.COPPER_ORE,          Material.DEEPSLATE_COPPER_ORE,
            Material.LAPIS_ORE,           Material.DEEPSLATE_LAPIS_ORE,
            Material.REDSTONE_ORE,        Material.DEEPSLATE_REDSTONE_ORE,
            Material.NETHER_GOLD_ORE,     Material.NETHER_QUARTZ_ORE,
            Material.ANCIENT_DEBRIS,
            Material.CHEST,               Material.TRAPPED_CHEST,
            Material.BARREL,              Material.ENDER_CHEST,
            Material.SHULKER_BOX
    );

    private static final String[] SHULKER_COLORS = {
            "WHITE", "ORANGE", "MAGENTA", "LIGHT_BLUE", "YELLOW", "LIME",
            "PINK", "GRAY", "LIGHT_GRAY", "CYAN", "PURPLE", "BLUE",
            "BROWN", "GREEN", "RED", "BLACK"
    };

    private final AntiFreeCamPlugin plugin;

    private final InventoryHolder guiMarker = new InventoryHolder() {
        @Override public Inventory getInventory() { return null; }
    };

    private volatile Set<Integer> cachedHiddenIds = null;

    public XRayConfigGUI(AntiFreeCamPlugin plugin) {
        this.plugin = plugin;
    }

    public void openFor(Player player) {
        Inventory inv = Bukkit.createInventory(guiMarker, 54, GUI_TITLE);
        fillInventory(inv);
        player.openInventory(inv);
    }

    public Set<Integer> getHiddenGlobalIds() {
        Set<Integer> ids = cachedHiddenIds;
        return ids != null ? ids : resolveAndCacheIds();
    }

    public Set<String> getHiddenMaterials() {
        return new HashSet<>(getHiddenList());
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        Inventory topInv = event.getView().getTopInventory();
        if (topInv == null || topInv.getHolder() != guiMarker) return;

        event.setCancelled(true);

        if (event.getRawSlot() >= topInv.getSize()) return;

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.GRAY_STAINED_GLASS_PANE) return;

        if (event.getRawSlot() == TOGGLE_SLOT) {
            boolean nowEnabled = !plugin.getConfig().getBoolean("xray.enabled", false);
            plugin.getConfig().set("xray.enabled", nowEnabled);
            plugin.saveConfig();
            cachedHiddenIds = null;
            scheduleFullChunkResend();
            fillInventory(event.getInventory());
            return;
        }

        if (!TRACKED_BLOCKS.contains(clicked.getType())) return;
        toggleHidden(clicked.getType());
        fillInventory(event.getInventory());
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {}

    private void fillInventory(Inventory inv) {
        ItemStack bg = makeItem(Material.GRAY_STAINED_GLASS_PANE, "§8", List.of());
        for (int i = 0; i < 54; i++) inv.setItem(i, bg);

        Set<String> hidden = new HashSet<>(getHiddenList());
        for (int i = 0; i < TRACKED_BLOCKS.size() && i < 45; i++) {
            Material mat = TRACKED_BLOCKS.get(i);
            inv.setItem(i, makeOreItem(mat, hidden.contains(mat.name())));
        }

        boolean enabled = plugin.getConfig().getBoolean("xray.enabled", false);
        inv.setItem(TOGGLE_SLOT, makeItem(
                enabled ? Material.LIME_DYE : Material.GRAY_DYE,
                enabled ? "§a✔ Anti-X-Ray §aENABLED" : "§c✗ Anti-X-Ray §cDISABLED",
                List.of(
                    "§7Click to " + (enabled ? "§cdisable" : "§aenable") + " §7ore obfuscation",
                    "§8Affects all blocks in the hidden list above"
                )
        ));
    }

    private ItemStack makeOreItem(Material mat, boolean hidden) {
        String name;
        List<String> lore;
        if (hidden) {
            name = "§c✗ " + formatName(mat.name()) + " §8<HIDDEN>";
            lore = List.of("§7Click to §astop hiding", "§8" + mat.name());
        } else {
            name = "§a✔ " + formatName(mat.name());
            lore = List.of("§7Click to §chide§7 from clients", "§8" + mat.name());
        }
        return makeItem(mat, name, lore);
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

    private void toggleHidden(Material mat) {
        List<String> list = getHiddenList();
        String name = mat.name();
        if (list.contains(name)) list.remove(name);
        else                     list.add(name);
        plugin.getConfig().set("xray.hidden-blocks", list);
        plugin.saveConfig();
        cachedHiddenIds = null;
        if (plugin.getConfig().getBoolean("xray.enabled", false)) {
            scheduleFullChunkResend();
        }
    }

    private void scheduleFullChunkResend() {
        var cml = plugin.getChunkMaskListener();
        if (cml == null) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!plugin.isBypassed(p)) {
                    cml.triggerFullRefresh(p);
                }
            }
        }, 1L);
    }

    private List<String> getHiddenList() {
        List<?> raw = plugin.getConfig().getList("xray.hidden-blocks", List.of());
        List<String> result = new ArrayList<>();
        if (raw != null) for (Object o : raw) result.add(o.toString());
        return result;
    }

    private synchronized Set<Integer> resolveAndCacheIds() {
        if (cachedHiddenIds != null) return cachedHiddenIds;

        List<String> hidden = getHiddenList();
        if (hidden.isEmpty()) {
            cachedHiddenIds = Set.of();
            return cachedHiddenIds;
        }

        Set<Integer> ids = new HashSet<>();
        try {
            ClientVersion ver = PacketEvents.getAPI().getServerManager().getVersion().toClientVersion();

            List<String> toResolve = new ArrayList<>(hidden);
            if (hidden.contains("SHULKER_BOX")) {
                for (String color : SHULKER_COLORS) {
                    String colored = color + "_SHULKER_BOX";
                    if (!toResolve.contains(colored)) toResolve.add(colored);
                }
            }

            for (String blockName : toResolve) {
                String key = "minecraft:" + blockName.toLowerCase();
                try {
                    WrappedBlockState defaultState = WrappedBlockState.getByString(ver, key);
                    int    defaultId   = defaultState.getGlobalId();
                    String typeName    = defaultState.getType().getName();
                    int    before      = ids.size();

                    ids.add(defaultId);

                    for (int id = defaultId + 1; id <= defaultId + 64; id++) {
                        try {
                            WrappedBlockState s = WrappedBlockState.getByGlobalId(ver, id);
                            if (s == null || !s.getType().getName().equals(typeName)) break;
                            ids.add(id);
                        } catch (Exception e) { break; }
                    }

                    for (int id = defaultId - 1; id >= Math.max(0, defaultId - 64); id--) {
                        try {
                            WrappedBlockState s = WrappedBlockState.getByGlobalId(ver, id);
                            if (s == null || !s.getType().getName().equals(typeName)) break;
                            ids.add(id);
                        } catch (Exception e) { break; }
                    }

                    plugin.debug("nms", "X-Ray resolved " + (ids.size() - before)
                            + " state IDs for " + blockName
                            + " (default global ID=" + defaultId + ")");

                } catch (Exception e) {
                    plugin.getLogger().warning("Could not resolve state IDs for: " + blockName
                            + " (" + e.getMessage() + ")");
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("X-Ray state-ID resolution error: " + e.getMessage());
        }
        cachedHiddenIds = Collections.unmodifiableSet(ids);
        return cachedHiddenIds;
    }

    private static String formatName(String rawName) {
        return Arrays.stream(rawName.split("_"))
                .map(w -> Character.toUpperCase(w.charAt(0)) + w.substring(1).toLowerCase())
                .reduce((a, b) -> a + " " + b)
                .orElse(rawName);
    }
}
