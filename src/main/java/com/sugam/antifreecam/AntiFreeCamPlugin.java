package com.sugam.antifreecam;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.sugam.antifreecam.command.AntiESPCommand;
import com.sugam.antifreecam.gui.DebugStatusGUI;
import com.sugam.antifreecam.gui.StatsGUI;
import com.sugam.antifreecam.gui.XRayConfigGUI;
import com.sugam.antifreecam.listener.ChunkMaskListener;
import com.sugam.antifreecam.listener.ModDetectionListener;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AntiFreeCamPlugin extends JavaPlugin {

    private static AntiFreeCamPlugin instance;

    private ChunkMaskListener    chunkMaskListener;
    private ModDetectionListener modDetectionListener;
    private XRayConfigGUI        xRayConfigGUI;
    private StatsGUI             statsGUI;
    private DebugStatusGUI       debugStatusGUI;
    private AntiESPCommand       antiESPCommand;

    private LuckPerms luckPerms = null;

    private final Set<UUID> commandBypassed = ConcurrentHashMap.newKeySet();

    private volatile Boolean debugOverride = null;

    private int stoneFillId     = 0;
    private int deepslateFillId = 0;

    @Override
    public void onLoad() {
        PacketEvents.setAPI(SpigotPacketEventsBuilder.build(this));
        PacketEvents.getAPI().load();
    }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        hookLuckPerms();
        validateConfig();
        resolveFakeCaveIds();

        xRayConfigGUI  = new XRayConfigGUI(this);
        statsGUI       = new StatsGUI(this);
        debugStatusGUI = new DebugStatusGUI(this);
        antiESPCommand = new AntiESPCommand(this);
        registerListeners();
        PacketEvents.getAPI().init();

        getCommand("antiesp").setExecutor(antiESPCommand);
        getCommand("antiesp").setTabCompleter(antiESPCommand);

        logStartup();
    }

    @Override
    public void onDisable() {
        PacketEvents.getAPI().terminate();
        getLogger().info("AntiFreeCam disabled.");
    }

    public void reload() {
        PacketEvents.getAPI().getEventManager().unregisterListener(chunkMaskListener);
        PacketEvents.getAPI().getEventManager().unregisterListener(modDetectionListener);
        org.bukkit.event.HandlerList.unregisterAll(chunkMaskListener);
        org.bukkit.event.HandlerList.unregisterAll(modDetectionListener);
        org.bukkit.event.HandlerList.unregisterAll(xRayConfigGUI);
        org.bukkit.event.HandlerList.unregisterAll(statsGUI);
        org.bukkit.event.HandlerList.unregisterAll(debugStatusGUI);

        reloadConfig();
        validateConfig();
        resolveFakeCaveIds();
        xRayConfigGUI  = new XRayConfigGUI(this);
        statsGUI       = new StatsGUI(this);
        debugStatusGUI = new DebugStatusGUI(this);
        registerListeners();
        logStartup();
    }

    public boolean isBypassed(Player player) {
        if (player == null) return false;
        if (commandBypassed.contains(player.getUniqueId())) return true;
        if (player.hasPermission("antiesp.bypass")) return true;
        if (getConfig().getBoolean("view-limit.auto-bypass-ops", true) && player.isOp()) return true;
        if (getConfig().getBoolean("view-limit.auto-bypass-spectators", true)
                && player.getGameMode() == GameMode.SPECTATOR) return true;
        return false;
    }

    public boolean toggleCommandBypass(UUID uuid) {
        if (commandBypassed.remove(uuid)) return false;
        commandBypassed.add(uuid);
        return true;
    }


    public int getFillId(int sectionBottomY) {
        if (stoneFillId == 0) return 0;
        return sectionBottomY < 0 ? deepslateFillId : stoneFillId;
    }

    public boolean isFakeCaveEnabled() {
        return stoneFillId != 0;
    }

    private void validateConfig() {
        int minY      = getConfig().getInt("view-limit.min-visible-y", -32);
        int maxY      = getConfig().getInt("view-limit.max-visible-y", 256);
        int threshold = getConfig().getInt("view-limit.underground-y-threshold", 60);
        int yBelow    = getConfig().getInt("view-limit.y-below", 16);
        int yAbove    = getConfig().getInt("view-limit.y-above-underground", 14);
        int prox      = getConfig().getInt("view-limit.proximity-sections", 1);
        int budget    = getConfig().getInt("resend.max-chunks-per-tick", 8);

        boolean ok = true;
        if (minY >= maxY) {
            getLogger().severe("CONFIG ERROR: min-visible-y (" + minY + ") must be less than max-visible-y (" + maxY + ")!");
            ok = false;
        }
        if (threshold > maxY) {
            getLogger().warning("CONFIG WARNING: underground-y-threshold (" + threshold
                    + ") is above max-visible-y (" + maxY + "). Underground mode may never trigger.");
        }
        if (yBelow < 0) {
            getLogger().severe("CONFIG ERROR: y-below must be >= 0, got " + yBelow);
            ok = false;
        }
        if (yAbove < 0) {
            getLogger().severe("CONFIG ERROR: y-above-underground must be >= 0, got " + yAbove);
            ok = false;
        }
        if (prox < 0) {
            getLogger().warning("CONFIG WARNING: proximity-sections is negative, defaulting behaviour to 0.");
        }
        if (budget < 1) {
            getLogger().severe("CONFIG ERROR: resend.max-chunks-per-tick must be >= 1, got " + budget);
            ok = false;
        }
        if (ok) {
            getLogger().info("Config validation passed.");
        } else {
            getLogger().severe("Fix the config errors above — the plugin may behave incorrectly until resolved.");
        }
    }

    private void hookLuckPerms() {
        if (Bukkit.getPluginManager().getPlugin("LuckPerms") != null) {
            try {
                luckPerms = LuckPermsProvider.get();
                getLogger().info("LuckPerms detected — per-group limits active.");
            } catch (Exception e) {
                getLogger().warning("LuckPerms API unavailable: " + e.getMessage());
            }
        } else {
            getLogger().info("LuckPerms not found — using global/world limits only.");
        }
    }

    private void resolveFakeCaveIds() {
        stoneFillId = deepslateFillId = 0;
        if (!getConfig().getBoolean("view-limit.fake-cave", false)) return;
        try {
            var ver = PacketEvents.getAPI().getServerManager().getVersion().toClientVersion();
            stoneFillId     = WrappedBlockState.getByString(ver, "minecraft:stone").getGlobalId();
            deepslateFillId = WrappedBlockState.getByString(ver, "minecraft:deepslate").getGlobalId();
            getLogger().info("Fake-cave enabled. stone=" + stoneFillId + " deepslate=" + deepslateFillId);
        } catch (Exception e) {
            getLogger().warning("Fake-cave ID resolution failed: " + e.getMessage());
        }
    }

    private void registerListeners() {
        chunkMaskListener = new ChunkMaskListener(this);
        PacketEvents.getAPI().getEventManager().registerListener(chunkMaskListener);
        Bukkit.getPluginManager().registerEvents(chunkMaskListener, this);

        modDetectionListener = new ModDetectionListener(this);
        PacketEvents.getAPI().getEventManager().registerListener(modDetectionListener);
        Bukkit.getPluginManager().registerEvents(modDetectionListener, this);

        Bukkit.getPluginManager().registerEvents(xRayConfigGUI, this);
        Bukkit.getPluginManager().registerEvents(statsGUI, this);
        Bukkit.getPluginManager().registerEvents(debugStatusGUI, this);
    }

    public boolean isDebugEnabled() {
        Boolean ov = debugOverride;
        return ov != null ? ov : getConfig().getBoolean("debug.enabled", false);
    }

    public boolean toggleDebug() {
        boolean next = !isDebugEnabled();
        debugOverride = next;
        return next;
    }

    public void debug(String category, String message) {
        if (!isDebugEnabled()) return;
        if (!getConfig().getBoolean("debug.log-" + category, true)) return;
        getLogger().info("[DBG/" + category.toUpperCase() + "] " + message);
    }

    public void notifyStaff(String message) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("antiesp.notify")) p.sendMessage(message);
        }
        getLogger().info(message.replaceAll("§[0-9a-fk-orA-FK-OR]", ""));
    }

    private void logStartup() {
        getLogger().info("═══════════════════════════════════════════════");
        getLogger().info("  AntiFreeCam by sugam  v" + getDescription().getVersion());
        getLogger().info("  Surface Y:         " + getConfig().getInt("view-limit.min-visible-y", -32)
                + " → " + getConfig().getInt("view-limit.max-visible-y", 256));
        getLogger().info("  UG threshold:      Y < " + getConfig().getInt("view-limit.underground-y-threshold", 32));
        getLogger().info("  Entity ESP:        " + getConfig().getBoolean("view-limit.entity-esp", true));
        getLogger().info("  Player ESP:        " + getConfig().getBoolean("view-limit.player-esp", true));
        getLogger().info("  Light mask:        " + getConfig().getBoolean("view-limit.light-masking", true));
        getLogger().info("  Mod detection:     " + getConfig().getBoolean("mod-detection.enabled", true));
        getLogger().info("  X-Ray GUI:         " + getConfig().getBoolean("xray.enabled", false));
        getLogger().info("  Auto-bypass OPs:   " + getConfig().getBoolean("view-limit.auto-bypass-ops", true));
        getLogger().info("  Auto-bypass spec:  " + getConfig().getBoolean("view-limit.auto-bypass-spectators", true));
        List<?> disabledWorlds = getConfig().getList("disabled-worlds", java.util.List.of());
        if (disabledWorlds != null && !disabledWorlds.isEmpty())
            getLogger().info("  Disabled worlds:   " + disabledWorlds);
        getLogger().info("═══════════════════════════════════════════════");
    }

    public LuckPerms getLuckPerms()                       { return luckPerms; }
    public ChunkMaskListener getChunkMaskListener()       { return chunkMaskListener; }
    public ModDetectionListener getModDetectionListener() { return modDetectionListener; }
    public XRayConfigGUI getXRayConfigGUI()               { return xRayConfigGUI; }
    public StatsGUI getStatsGUI()                         { return statsGUI; }
    public DebugStatusGUI getDebugStatusGUI()             { return debugStatusGUI; }
    public static AntiFreeCamPlugin getInstance()         { return instance; }
}
