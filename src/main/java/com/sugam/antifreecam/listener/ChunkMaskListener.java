package com.sugam.antifreecam.listener;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.scheduler.BukkitTask;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.entity.type.EntityType;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes;
import com.github.retrooper.packetevents.protocol.world.chunk.BaseChunk;
import com.github.retrooper.packetevents.protocol.world.chunk.Column;
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity;
import com.github.retrooper.packetevents.protocol.world.chunk.impl.v_1_18.Chunk_v1_18;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.DataPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.Palette;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMoveAndRotation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMultiBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;

import com.sugam.antifreecam.AntiFreeCamPlugin;
import com.sugam.antifreecam.util.FakeCaveGenerator;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.model.user.User;

/**
 * Core packet-level chunk masking for AntiFreeCam.
 * Limit priority: world override → LuckPerms group → global default.
 */
public class ChunkMaskListener extends PacketListenerAbstract implements Listener {

    private static final int  SECTION_HEIGHT        = 16;
    private static final int  MAX_REFRESH_RADIUS    = 3;
    private static final int  FULL_REFRESH_RADIUS   = 8;
    private static final long RESPAWN_REFRESH_DELAY = 4L;
    private static final long REVEAL_INTERVAL_TICKS = 2L;

    private final AntiFreeCamPlugin plugin;

    // cachedLimits: [absMinY, absMaxY, xRange, zRange, proxSections, flags, maskDisabled]
    // flags: bit0=light-masking  bit1=entity-esp  bit2=player-esp  bit3=underground
    private final Map<UUID, int[]>               cachedLimits       = new ConcurrentHashMap<>();
    private final Map<UUID, int[]>               cachedPos          = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean>             cachedUnderground  = new ConcurrentHashMap<>();
    private final Map<UUID, int[]>               windowSections     = new ConcurrentHashMap<>();
    private final Map<UUID, Set<Integer>>        suppressedEntities = new ConcurrentHashMap<>();
    private final Map<UUID, Map<Integer,Double>> suppressedEntityY  = new ConcurrentHashMap<>();
    private final Map<UUID, Set<Long>>           revealedChunks     = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask>          revealTask         = new ConcurrentHashMap<>();
    private final Map<UUID, int[]>               pendingShiftSecs   = new ConcurrentHashMap<>();
    private final Map<UUID, Long>                pendingShiftTime   = new ConcurrentHashMap<>();
    private final Map<UUID, TransitionState>     transitions        = new ConcurrentHashMap<>();
    private final Map<UUID, Integer>             lowestUndergroundY = new ConcurrentHashMap<>();

    private volatile Field   tileEntitiesField  = null;
    private volatile Method  sendChunkMethod    = null;
    private volatile boolean sendChunkChecked   = false;
    private volatile boolean sendChunkUseCoords = false;
    private volatile boolean nmsResolved  = false;
    private volatile boolean nmsAvailable = false;
    private Method      nmsGetPlayerHandle, nmsGetWorldHandle, nmsGetChunk;
    private Method      nmsGetChunkSource, nmsGetLightEngine, nmsSendPacket;
    private Constructor<?> nmsChunkPacketCtor;
    private Field       nmsConnectionField;

    private record TransitionState(long startMs, long durationMs,
                                   int fromMinY, int fromMaxY, boolean toUnderground) {}

    public ChunkMaskListener(AntiFreeCamPlugin plugin) {
        super(PacketListenerPriority.HIGH);
        this.plugin = plugin;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (plugin.isBypassed(p)) continue;
            Location l = p.getLocation();
            boolean ug = isUnderground(p, l.getBlockX(), l.getBlockY(), l.getBlockZ());
            cachedUnderground.put(p.getUniqueId(), ug);
            cachedPos.put(p.getUniqueId(), new int[]{ l.getBlockX(), l.getBlockY(), l.getBlockZ() });
            rebuildCachedLimits(p, l.getBlockY(), ug);
        }
    }

    private int[] resolveAbsoluteWindow(Player player, int playerY, boolean underground) {
        String world = player.getWorld().getName();
        String group = null;
        LuckPerms lp = plugin.getLuckPerms();
        if (lp != null) {
            User user = lp.getUserManager().getUser(player.getUniqueId());
            if (user != null) {
                String g = user.getPrimaryGroup();
                if (plugin.getConfig().contains("view-limit.groups." + g)) group = g;
            }
        }

        if (underground) {
            int ratchetY = lowestUndergroundY.getOrDefault(player.getUniqueId(), playerY);
            int anchorY  = Math.min(playerY, ratchetY);

            int wb = plugin.getConfig().getInt("view-limit.worlds." + world + ".y-below", Integer.MIN_VALUE);
            int wa = plugin.getConfig().getInt("view-limit.worlds." + world + ".y-above-underground", Integer.MIN_VALUE);
            if (wb != Integer.MIN_VALUE && wa != Integer.MIN_VALUE) return new int[]{ anchorY - wb, playerY + wa };
            if (group != null) {
                int gb = plugin.getConfig().getInt("view-limit.groups." + group + ".y-below",
                             plugin.getConfig().getInt("view-limit.y-below", 16));
                int ga = plugin.getConfig().getInt("view-limit.groups." + group + ".y-above-underground",
                             plugin.getConfig().getInt("view-limit.y-above-underground", 14));
                return new int[]{ anchorY - gb, playerY + ga };
            }
            int yb = plugin.getConfig().getInt("view-limit.y-below", 16);
            int ya = plugin.getConfig().getInt("view-limit.y-above-underground", 14);
            return new int[]{ anchorY - yb, playerY + ya };
        } else {
            int wMin = plugin.getConfig().getInt("view-limit.worlds." + world + ".min-visible-y", Integer.MIN_VALUE);
            int wMax = plugin.getConfig().getInt("view-limit.worlds." + world + ".max-visible-y", Integer.MIN_VALUE);
            if (wMin != Integer.MIN_VALUE && wMax != Integer.MIN_VALUE) return new int[]{ wMin, wMax };
            if (group != null) {
                int gMin = plugin.getConfig().getInt("view-limit.groups." + group + ".min-visible-y",
                               plugin.getConfig().getInt("view-limit.min-visible-y", -32));
                int gMax = plugin.getConfig().getInt("view-limit.groups." + group + ".max-visible-y",
                               plugin.getConfig().getInt("view-limit.max-visible-y", 256));
                return new int[]{ gMin, gMax };
            }
            return new int[]{
                plugin.getConfig().getInt("view-limit.min-visible-y", -32),
                plugin.getConfig().getInt("view-limit.max-visible-y", 256)
            };
        }
    }

    private void rebuildCachedLimits(Player player, int playerY) {
        boolean ug = cachedUnderground.getOrDefault(
                player.getUniqueId(),
                isUnderground(player, player.getLocation().getBlockX(), playerY,
                              player.getLocation().getBlockZ()));
        rebuildCachedLimits(player, playerY, ug);
    }

    private void rebuildCachedLimits(Player player, int playerY, boolean underground) {
        UUID uuid = player.getUniqueId();
        if (underground) lowestUndergroundY.merge(uuid, playerY, Math::min);
        else             lowestUndergroundY.remove(uuid);

        World.Environment env = player.getWorld().getEnvironment();
        boolean maskDisabled = env != World.Environment.NORMAL
                || isWorldDisabled(player.getWorld().getName())
                || (plugin.getConfig().getBoolean("view-limit.auto-bypass-spectators", true)
                    && player.getGameMode() == GameMode.SPECTATOR);

        int[] window = resolveAbsoluteWindow(player, playerY, underground);
        String world = player.getWorld().getName();
        int xRange = getXRange(world, underground);
        int zRange = getZRange(world, underground);
        int prox   = plugin.getConfig().getInt("view-limit.proximity-sections", 1);
        int flags  = (plugin.getConfig().getBoolean("view-limit.light-masking", true) ? 1 : 0)
                   | (plugin.getConfig().getBoolean("view-limit.entity-esp",    true) ? 2 : 0)
                   | (plugin.getConfig().getBoolean("view-limit.player-esp",    true) ? 4 : 0)
                   | (underground ? 8 : 0);
        cachedLimits.put(uuid, new int[]{ window[0], window[1], xRange, zRange, prox, flags,
                                          maskDisabled ? 1 : 0 });

        plugin.debug("window-updates",
                player.getName() + " | mode=" + (underground ? "UNDERGROUND" : "SURFACE")
                + " | playerY=" + playerY
                + " | window=[" + window[0] + ", " + window[1] + "]"
                + " | world=" + world
                + " | env=" + env
                + " | maskDisabled=" + maskDisabled
                + " | prox=" + prox
                + " | flags=" + Integer.toBinaryString(flags));
    }

    private boolean isWorldDisabled(String worldName) {
        List<?> disabled = plugin.getConfig().getList("disabled-worlds", List.of());
        if (disabled == null) return false;
        for (Object w : disabled)
            if (w.toString().equalsIgnoreCase(worldName)) return true;
        return false;
    }

    private int getXRange(String world, boolean underground) {
        int surface = plugin.getConfig().getInt("view-limit.worlds." + world + ".x-range",
                          plugin.getConfig().getInt("view-limit.x-range", 128));
        if (!underground) return surface;
        int ug = plugin.getConfig().getInt("view-limit.worlds." + world + ".underground-x-range",
                     plugin.getConfig().getInt("view-limit.underground-x-range", -1));
        return ug > 0 ? ug : surface;
    }

    private int getZRange(String world, boolean underground) {
        int surface = plugin.getConfig().getInt("view-limit.worlds." + world + ".z-range",
                          plugin.getConfig().getInt("view-limit.z-range", 128));
        if (!underground) return surface;
        int ug = plugin.getConfig().getInt("view-limit.worlds." + world + ".underground-z-range",
                     plugin.getConfig().getInt("view-limit.underground-z-range", -1));
        return ug > 0 ? ug : surface;
    }

    private boolean isUnderground(Player player, int blockX, int blockY, int blockZ) {
        World.Environment env = player.getWorld().getEnvironment();
        if (env != World.Environment.NORMAL) return false;
        int threshold = plugin.getConfig().getInt("view-limit.underground-y-threshold", 60);
        if (blockY >= threshold) return false;
        int skyLightMargin = plugin.getConfig().getInt("view-limit.sky-light-margin", 20);
        if (blockY < threshold - skyLightMargin) return true;
        if (!plugin.getConfig().getBoolean("view-limit.use-sky-light-detection", true)) return true;
        return player.getWorld().getBlockAt(blockX, blockY + 1, blockZ).getLightFromSky() < 4;
    }

    private boolean isUnderground(Player player, int blockY) {
        Location loc = player.getLocation();
        return isUnderground(player, loc.getBlockX(), blockY, loc.getBlockZ());
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        PacketTypeCommon type = event.getPacketType();
        if      (type == PacketType.Play.Server.CHUNK_DATA)                         handleChunkData(event);
        else if (type == PacketType.Play.Server.SPAWN_ENTITY)                       handleSpawnEntity(event);
        else if (type == PacketType.Play.Server.BLOCK_CHANGE)                       handleBlockChange(event);
        else if (type == PacketType.Play.Server.MULTI_BLOCK_CHANGE)                 handleMultiBlockChange(event);
        else if (type == PacketType.Play.Server.BLOCK_ENTITY_DATA)                  handleBlockEntityData(event);
        else if (type == PacketType.Play.Server.ENTITY_RELATIVE_MOVE)               handleEntityRelativeMove(event);
        else if (type == PacketType.Play.Server.ENTITY_RELATIVE_MOVE_AND_ROTATION)  handleEntityRelativeMoveAndRotation(event);
        else if (type == PacketType.Play.Server.ENTITY_TELEPORT)                    handleEntityTeleportMove(event);
    }

    private void handleChunkData(PacketSendEvent event) {
        UUID uuid = event.getUser().getUUID();
        if (uuid == null) return;

        int[] lim = cachedLimits.get(uuid);
        if (lim == null || lim[6] == 1) return;

        Player player = Bukkit.getPlayer(uuid);
        if (player == null || plugin.isBypassed(player)) return;

        int[] pos = getPos(uuid, player);
        int px = pos[0], py = pos[1], pz = pos[2];
        int worldMinY = player.getWorld().getMinHeight();
        int xRange = lim[2], zRange = lim[3], prox = lim[4];
        int minY = lim[0], maxY = lim[1];

        try {
            WrapperPlayServerChunkData wrapper = new WrapperPlayServerChunkData(event);
            Column column = wrapper.getColumn();
            if (column == null) return;

            BaseChunk[] sections = column.getChunks();
            if (sections == null) return;
            boolean modified = false;

            boolean ugXZ = (lim[5] & 8) != 0;
            if (ugXZ && isOutsideXZ(column, px, pz, xRange, zRange)) {
                for (int i = 0; i < sections.length; i++) {
                    int bot = worldMinY + (i * SECTION_HEIGHT);
                    if (bot > maxY) {
                        if (fillSection(sections[i], 0)) modified = true;
                    } else {
                        if (fillStone(sections[i], column, bot, plugin.getFillId(bot))) modified = true;
                    }
                }
                if (setColumnTileEntities(column, new TileEntity[0])) modified = true;
                if (modified) { wrapper.setColumn(column); event.markForReEncode(true); }
                return;
            }

            boolean doLightMask   = (lim[5] & 1) != 0;
            boolean isUnderground = ugXZ;
            boolean xrayEnabled   = plugin.getConfig().getBoolean("xray.enabled", false);
            Set<Integer> hiddenIds = xrayEnabled ? plugin.getXRayConfigGUI().getHiddenGlobalIds() : Set.of();

            int[] maskedSections = doLightMask ? new int[sections.length] : null;
            int   maskedCount    = 0;
            int   debugBelow = 0, debugAbove = 0, debugProx = 0, debugVisible = 0;

            for (int i = 0; i < sections.length; i++) {
                int bot = worldMinY + (i * SECTION_HEIGHT);
                int top = bot + SECTION_HEIGHT - 1;

                if (isSectionWithinProximity(column.getX(), i, column.getZ(), px, py, pz, worldMinY, prox)) {
                    debugProx++;
                    continue;
                }

                if (top < minY) {
                    if (fillStone(sections[i], column, bot, plugin.getFillId(bot))) modified = true;
                    if (doLightMask) maskedSections[maskedCount++] = i;
                    debugBelow++;
                } else if (bot > maxY) {
                    if (isUnderground) {
                        if (fillStone(sections[i], column, bot, plugin.getFillId(bot))) modified = true;
                    } else {
                        if (fillSection(sections[i], 0)) modified = true;
                    }
                    if (doLightMask) maskedSections[maskedCount++] = i;
                    debugAbove++;
                } else {
                    if (xrayEnabled && !hiddenIds.isEmpty()) {
                        if (obfuscateSection(sections[i], hiddenIds, plugin.getFillId(bot))) modified = true;
                    }
                    debugVisible++;
                }
            }

            TileEntity[] tileEntities = column.getTileEntities();
            if (tileEntities != null && tileEntities.length > 0) {
                List<TileEntity> kept = new ArrayList<>(tileEntities.length);
                for (TileEntity te : tileEntities) {
                    int teY = te.getY();
                    int secIdx = (teY - worldMinY) / SECTION_HEIGHT;
                    if (secIdx < 0 || secIdx >= sections.length) { kept.add(te); continue; }
                    int localY = teY - (worldMinY + secIdx * SECTION_HEIGHT);
                    int localX = te.getX() & 0xF;
                    int localZ = te.getZ() & 0xF;
                    int blockId = (sections[secIdx] instanceof Chunk_v1_18 cv18)
                            ? cv18.getBlockId(localX, localY, localZ)
                            : sections[secIdx].get(localX, localY, localZ).getGlobalId();
                    if (xrayEnabled && !hiddenIds.isEmpty() && hiddenIds.contains(blockId)) continue;
                    int fillId = plugin.getFillId(worldMinY + secIdx * SECTION_HEIGHT);
                    if (blockId == 0 || blockId == fillId || blockId == 1) continue;
                    kept.add(te);
                }
                if (kept.size() != tileEntities.length) {
                    if (setColumnTileEntities(column, kept.toArray(new TileEntity[0])))
                        modified = true;
                }
            }

            if (doLightMask && maskedCount > 0) {
                try {
                    var lightData = wrapper.getLightData();
                    if (lightData != null) {
                        for (int m = 0; m < maskedCount; m++) {
                            zeroSectionLight(lightData.getSkyLightMask(),   lightData.getSkyLightArray(),   maskedSections[m]);
                            zeroSectionLight(lightData.getBlockLightMask(), lightData.getBlockLightArray(), maskedSections[m]);
                        }
                        modified = true;
                    }
                } catch (Exception ignored) {}
            }

            plugin.debug("chunk-masking",
                    player.getName()
                    + " chunk[" + column.getX() + "," + column.getZ() + "]"
                    + " window=[" + minY + "," + maxY + "]"
                    + " masked_below=" + debugBelow
                    + " masked_above=" + debugAbove
                    + " prox_exempt=" + debugProx
                    + " visible=" + debugVisible
                    + " modified=" + modified);

            if (modified) { wrapper.setColumn(column); event.markForReEncode(true); }

        } catch (Exception e) {
            plugin.getLogger().warning("ChunkMask CHUNK_DATA: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private void handleBlockChange(PacketSendEvent event) {
        UUID uuid = event.getUser().getUUID();
        if (uuid == null) return;
        int[] lim = cachedLimits.get(uuid);
        if (lim == null) return;
        if (lim[6] == 1) return;
        Player player = Bukkit.getPlayer(uuid);
        if (player == null || plugin.isBypassed(player)) return;
        try {
            WrapperPlayServerBlockChange wrapper = new WrapperPlayServerBlockChange(event);
            Vector3i bp  = wrapper.getBlockPosition();
            int[]    pos = getPos(uuid, player);

            if (isBlockNearPlayer(bp, pos)) return;

            if (bp.getY() < lim[0] || bp.getY() > lim[1]) { event.setCancelled(true); return; }
            if ((lim[2] > 0 && Math.abs(bp.getX() - pos[0]) > lim[2]) ||
                (lim[3] > 0 && Math.abs(bp.getZ() - pos[2]) > lim[3]))
                event.setCancelled(true);
        } catch (Exception e) {
            plugin.getLogger().warning("ChunkMask BLOCK_CHANGE: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private void handleMultiBlockChange(PacketSendEvent event) {
        UUID uuid = event.getUser().getUUID();
        if (uuid == null) return;
        int[] lim = cachedLimits.get(uuid);
        if (lim == null) return;
        if (lim[6] == 1) return;
        Player player = Bukkit.getPlayer(uuid);
        if (player == null || plugin.isBypassed(player)) return;
        try {
            WrapperPlayServerMultiBlockChange wrapper = new WrapperPlayServerMultiBlockChange(event);
            Vector3i cp   = wrapper.getChunkPosition();
            int secBot = cp.getY() * SECTION_HEIGHT;
            int secTop = secBot + SECTION_HEIGHT - 1;
            int[] pos  = getPos(uuid, player);

            int playerSecY = Math.floorDiv(pos[1], SECTION_HEIGHT);
            if (Math.abs(cp.getX() - (pos[0] >> 4)) <= 2
                    && Math.abs(cp.getY() - playerSecY)  <= 2
                    && Math.abs(cp.getZ() - (pos[2] >> 4)) <= 2) return;

            if (secTop < lim[0] || secBot > lim[1]) { event.setCancelled(true); return; }
            if (lim[2] > 0 || lim[3] > 0) {
                int cx = (cp.getX() << 4) + 8, cz = (cp.getZ() << 4) + 8;
                if ((lim[2] > 0 && Math.abs(cx - pos[0]) > lim[2]) ||
                    (lim[3] > 0 && Math.abs(cz - pos[2]) > lim[3]))
                    event.setCancelled(true);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("ChunkMask MULTI_BLOCK_CHANGE: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private void handleBlockEntityData(PacketSendEvent event) {
        UUID uuid = event.getUser().getUUID();
        if (uuid == null) return;
        int[] lim = cachedLimits.get(uuid);
        if (lim == null || lim[6] == 1) return;
        Player player = Bukkit.getPlayer(uuid);
        if (player == null || plugin.isBypassed(player)) return;

        if (!plugin.getConfig().getBoolean("xray.enabled", false)) return;

        try {
            WrapperPlayServerBlockEntityData wrapper = new WrapperPlayServerBlockEntityData(event);
            String matName = resolveContainerMaterial(wrapper);
            if (matName == null) return;

            Set<String> hiddenMats = plugin.getXRayConfigGUI().getHiddenMaterials();
            if (!hiddenMats.contains(matName)) return;

            Vector3i pos = wrapper.getPosition();
            if (isBlockNearPlayer(pos, getPos(uuid, player))) return;

            event.setCancelled(true);
        } catch (Exception e) {
            plugin.getLogger().warning("ChunkMask BLOCK_ENTITY_DATA: "
                    + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private static String resolveContainerMaterial(WrapperPlayServerBlockEntityData wrapper) {
        try {
            var type = wrapper.getBlockEntityType();
            if (type == null) return null;
            if (type == BlockEntityTypes.CHEST)         return "CHEST";
            if (type == BlockEntityTypes.TRAPPED_CHEST)  return "TRAPPED_CHEST";
            if (type == BlockEntityTypes.BARREL)          return "BARREL";
            if (type == BlockEntityTypes.ENDER_CHEST)     return "ENDER_CHEST";
            if (type == BlockEntityTypes.SHULKER_BOX)     return "SHULKER_BOX";
        } catch (Exception ignored) {}
        return null;
    }

    private static final Set<EntityType> ESP_WHITELIST = Set.of(
            EntityTypes.ARMOR_STAND, EntityTypes.ITEM_FRAME, EntityTypes.GLOW_ITEM_FRAME,
            EntityTypes.PAINTING, EntityTypes.FALLING_BLOCK, EntityTypes.TNT,
            EntityTypes.FIREWORK_ROCKET, EntityTypes.EXPERIENCE_ORB, EntityTypes.ITEM,
            EntityTypes.BOAT, EntityTypes.CHEST_BOAT, EntityTypes.MINECART,
            EntityTypes.CHEST_MINECART, EntityTypes.HOPPER_MINECART, EntityTypes.TNT_MINECART,
            EntityTypes.LEASH_KNOT, EntityTypes.ARROW, EntityTypes.SPECTRAL_ARROW,
            EntityTypes.TRIDENT, EntityTypes.EGG, EntityTypes.SNOWBALL,
            EntityTypes.ENDER_PEARL, EntityTypes.FISHING_BOBBER, EntityTypes.POTION,
            EntityTypes.EXPERIENCE_BOTTLE, EntityTypes.LLAMA_SPIT, EntityTypes.SHULKER_BULLET,
            EntityTypes.DRAGON_FIREBALL, EntityTypes.FIREBALL, EntityTypes.SMALL_FIREBALL,
            EntityTypes.WITHER_SKULL, EntityTypes.AREA_EFFECT_CLOUD, EntityTypes.END_CRYSTAL,
            EntityTypes.EVOKER_FANGS
    );

    private void handleSpawnEntity(PacketSendEvent event) {
        UUID uuid = event.getUser().getUUID();
        if (uuid == null) return;
        int[] lim = cachedLimits.get(uuid);
        if (lim == null) return;
        if (lim[6] == 1) return;
        Player player = Bukkit.getPlayer(uuid);
        if (player == null || plugin.isBypassed(player)) return;

        boolean entityEspOn = (lim[5] & 2) != 0;
        boolean playerEspOn = (lim[5] & 4) != 0;
        if (!entityEspOn && !playerEspOn) return;

        try {
            WrapperPlayServerSpawnEntity wrapper = new WrapperPlayServerSpawnEntity(event);
            EntityType type     = wrapper.getEntityType();

            if (plugin.getConfig().getBoolean("view-limit.entity-esp-whitelist-decorative", true)) {
                if (ESP_WHITELIST.contains(type)) return;
            }

            boolean    isPlayer = EntityTypes.PLAYER.equals(type);
            if ( isPlayer && !playerEspOn) return;
            if (!isPlayer && !entityEspOn) return;

            int minY = lim[0], maxY = lim[1];
            double entityY = wrapper.getPosition().getY();
            int buffer = isPlayer ? 0 : 3;

            boolean outsideY = entityY < minY - buffer || entityY > maxY;
            boolean outsideXZ = false;

            int espRadius = plugin.getConfig().getInt("view-limit.entity-esp-radius", 48);
            if (espRadius > 0) {
                int[] pos = getPos(uuid, player);
                double dx = wrapper.getPosition().getX() - pos[0];
                double dz = wrapper.getPosition().getZ() - pos[2];
                if (dx * dx + dz * dz > (long) espRadius * espRadius) {
                    outsideXZ = true;
                }
            }

            if (outsideY || outsideXZ) {
                event.setCancelled(true);
                int eid = wrapper.getEntityId();
                suppressedEntities.computeIfAbsent(uuid, k -> ConcurrentHashMap.newKeySet()).add(eid);
                suppressedEntityY.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(eid, entityY);
                plugin.debug("entity-esp",
                        player.getName()
                        + " suppressed entity #" + eid
                        + " type=" + type.getName().getKey()
                        + " reason=" + (outsideY ? "Y_WINDOW" : "XZ_DISTANCE"));
            }
        } catch (Exception e) {
            plugin.getLogger().warning("ChunkMask SPAWN_ENTITY: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private void handleEntityRelativeMove(PacketSendEvent event) {
        UUID uuid = event.getUser().getUUID();
        if (uuid == null) return;
        Map<Integer,Double> yMap = suppressedEntityY.get(uuid);
        if (yMap == null || yMap.isEmpty()) return;
        try {
            WrapperPlayServerEntityRelativeMove wrapper = new WrapperPlayServerEntityRelativeMove(event);
            int eid = wrapper.getEntityId();
            Double curY = yMap.get(eid);
            if (curY == null) return;
            double newY = curY + wrapper.getDeltaY() / 4096.0;
            yMap.put(eid, newY);
            checkEntityReintroduce(uuid, eid, newY);
        } catch (Exception ignored) {}
    }

    private void handleEntityRelativeMoveAndRotation(PacketSendEvent event) {
        UUID uuid = event.getUser().getUUID();
        if (uuid == null) return;
        Map<Integer,Double> yMap = suppressedEntityY.get(uuid);
        if (yMap == null || yMap.isEmpty()) return;
        try {
            WrapperPlayServerEntityRelativeMoveAndRotation wrapper = new WrapperPlayServerEntityRelativeMoveAndRotation(event);
            int eid = wrapper.getEntityId();
            Double curY = yMap.get(eid);
            if (curY == null) return;
            double newY = curY + wrapper.getDeltaY() / 4096.0;
            yMap.put(eid, newY);
            checkEntityReintroduce(uuid, eid, newY);
        } catch (Exception ignored) {}
    }

    private void handleEntityTeleportMove(PacketSendEvent event) {
        UUID uuid = event.getUser().getUUID();
        if (uuid == null) return;
        Map<Integer,Double> yMap = suppressedEntityY.get(uuid);
        if (yMap == null || yMap.isEmpty()) return;
        try {
            WrapperPlayServerEntityTeleport wrapper = new WrapperPlayServerEntityTeleport(event);
            int eid = wrapper.getEntityId();
            if (!yMap.containsKey(eid)) return;
            double newY = wrapper.getPosition().getY();
            yMap.put(eid, newY);
            checkEntityReintroduce(uuid, eid, newY);
        } catch (Exception ignored) {}
    }

    private void refreshEntityEsp(Player player) {
        UUID uuid = player.getUniqueId();
        int[] lim = cachedLimits.get(uuid);
        if (lim == null || lim[6] == 1) return;
        boolean entityEsp = (lim[5] & 2) != 0;
        boolean playerEsp = (lim[5] & 4) != 0;
        if (!entityEsp && !playerEsp) return;

        int minY = lim[0], maxY = lim[1];
        Set<Integer>        suppressed = suppressedEntities.computeIfAbsent(uuid, k -> ConcurrentHashMap.newKeySet());
        Map<Integer,Double> yMap       = suppressedEntityY.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());

        int[] pos = getPos(uuid, player);
        int viewDist = Math.min(player.getClientViewDistance(), player.getWorld().getViewDistance()) * 16;
        long viewDistSq = (long) viewDist * viewDist;

        for (org.bukkit.entity.Entity entity : player.getWorld().getNearbyEntities(
                player.getLocation(), viewDist, 320, viewDist)) {
            if (entity.equals(player) || !entity.isValid()) continue;
            boolean isPlayer = entity instanceof Player;
            if (isPlayer && !playerEsp) continue;
            if (!isPlayer && !entityEsp) continue;

            Location eLoc = entity.getLocation();
            double  ey  = eLoc.getY();
            int     eid = entity.getEntityId();
            boolean outside = ey < minY || ey > maxY;
            boolean hidden  = suppressed.contains(eid);

            if (outside && !hidden) {
                player.hideEntity(plugin, entity);
                suppressed.add(eid);
                yMap.put(eid, ey);
                plugin.debug("entity-esp",
                        player.getName() + " post-transition: hiding eid=" + eid
                        + " type=" + entity.getType().name()
                        + " y=" + String.format("%.1f", ey)
                        + " window=[" + minY + "," + maxY + "]");
            } else if (!outside && hidden) {
                suppressed.remove(eid);
                yMap.remove(eid);
                player.hideEntity(plugin, entity);
                player.showEntity(plugin, entity);
            } else if (!outside && !hidden) {
                double dx = eLoc.getX() - pos[0];
                double dz = eLoc.getZ() - pos[2];
                if (dx * dx + dz * dz <= viewDistSq) {
                    player.hideEntity(plugin, entity);
                    player.showEntity(plugin, entity);
                }
            }
        }
    }

    private void checkEntityReintroduce(UUID playerUuid, int eid, double entityY) {
        int[] lim = cachedLimits.get(playerUuid);
        if (lim == null) return;
        
        if (entityY < lim[0] || entityY > lim[1]) return;

        Set<Integer> suppressed = suppressedEntities.get(playerUuid);
        if (suppressed == null || !suppressed.remove(eid)) return;
        Map<Integer,Double> yMap = suppressedEntityY.get(playerUuid);
        if (yMap != null) yMap.remove(eid);
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player player = Bukkit.getPlayer(playerUuid);
            if (player == null) return;
            int viewDist = Math.min(player.getClientViewDistance(), player.getWorld().getViewDistance()) * 16;
            for (org.bukkit.entity.Entity entity : player.getWorld().getNearbyEntities(
                    player.getLocation(), viewDist, 320, viewDist)) {
                if (entity.getEntityId() == eid && entity.isValid()) {
                    player.hideEntity(plugin, entity);
                    player.showEntity(plugin, entity);
                    return;
                }
            }
        });
    }

    private void zeroSectionLight(BitSet mask, byte[][] arrays, int sectionIdx) {
        if (mask == null || arrays == null || arrays.length == 0) return;
        int bit = sectionIdx + 1;
        if (!mask.get(bit)) return;
        int arrayPos = 0;
        for (int b = mask.nextSetBit(0); b >= 0 && b < bit; b = mask.nextSetBit(b + 1)) arrayPos++;
        if (arrayPos < arrays.length) Arrays.fill(arrays[arrayPos], (byte) 0);
    }

    private int[] getPos(UUID uuid, Player player) {
        int[] pos = cachedPos.get(uuid);
        if (pos != null) return pos;
        Location loc = player.getLocation();
        int[] fresh = { loc.getBlockX(), loc.getBlockY(), loc.getBlockZ() };
        cachedPos.put(uuid, fresh);
        return fresh;
    }

    private boolean isOutsideXZ(Column col, int px, int pz, int xRange, int zRange) {
        if (xRange > 0 && Math.abs((col.getX() << 4) + 8 - px) > xRange) return true;
        if (zRange > 0 && Math.abs((col.getZ() << 4) + 8 - pz) > zRange) return true;
        return false;
    }

    private static boolean isBlockNearPlayer(Vector3i bp, int[] pos) {
        return Math.abs(bp.getX() - pos[0]) <= 8
            && Math.abs(bp.getY() - pos[1]) <= 12
            && Math.abs(bp.getZ() - pos[2]) <= 8;
    }

    private static boolean isSectionWithinProximity(int cx, int secIdx, int cz,
                                                     int px, int py, int pz,
                                                     int worldMinY, int prox) {
        if (prox <= 0) return false;
        if (Math.abs(cx - (px >> 4)) > prox) return false;
        if (Math.abs(cz - (pz >> 4)) > prox) return false;
        int playerSec = (py - worldMinY) >> 4;
        return Math.abs(secIdx - playerSec) <= prox;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (plugin.isBypassed(p)) return;
        Location l = p.getLocation();
        boolean ug = isUnderground(p, l.getBlockX(), l.getBlockY(), l.getBlockZ());
        cachedUnderground.put(p.getUniqueId(), ug);
        cachedPos.put(p.getUniqueId(), new int[]{ l.getBlockX(), l.getBlockY(), l.getBlockZ() });
        rebuildCachedLimits(p, l.getBlockY(), ug);
        startProgressiveReveal(p, true, RESPAWN_REFRESH_DELAY);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) refreshEntityEsp(p);
        }, RESPAWN_REFRESH_DELAY + 2L);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        Location from = event.getFrom(), to = event.getTo();
        if (to == null) return;
        int toX = to.getBlockX(), toY = to.getBlockY(), toZ = to.getBlockZ();
        if (from.getBlockX() == toX && from.getBlockY() == toY && from.getBlockZ() == toZ) return;

        Player player = event.getPlayer();
        if (plugin.isBypassed(player)) return;

        UUID uuid = player.getUniqueId();

        int maxYDelta = plugin.getConfig().getInt("view-limit.max-y-per-move-event", 8);
        if (Math.abs(toY - from.getBlockY()) > maxYDelta) {
            plugin.debug("transitions",
                    player.getName() + " suspicious Y delta=" + (toY - from.getBlockY())
                    + " — event ignored (freecam guard)");
            return;
        }

        boolean wasUnderground   = cachedUnderground.getOrDefault(uuid,
                isUnderground(player, from.getBlockX(), from.getBlockY(), from.getBlockZ()));
        boolean isNowUnderground = isUnderground(player, toX, toY, toZ);
        cachedUnderground.put(uuid, isNowUnderground);

        if (wasUnderground != isNowUnderground) {
            if (plugin.getConfig().getBoolean("transitions.blend-enabled", true)) {
                int[] snap = resolveAbsoluteWindow(player, from.getBlockY(), wasUnderground);
                long  dur  = plugin.getConfig().getLong("transitions.blend-duration-ms", 2000L);
                transitions.put(uuid, new TransitionState(
                        System.currentTimeMillis(), dur, snap[0], snap[1], isNowUnderground));
            }
            plugin.debug("transitions",
                    player.getName()
                    + " crossed threshold: " + (wasUnderground ? "UNDERGROUND" : "SURFACE")
                    + " → " + (isNowUnderground ? "UNDERGROUND" : "SURFACE")
                    + " at Y=" + toY);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) refreshEntityEsp(player);
            }, 2L);
        }

        cachedPos.put(uuid, new int[]{ toX, toY, toZ });
        rebuildCachedLimits(player, toY, isNowUnderground);

        int    lookaheadTicks = plugin.getConfig().getInt("transitions.lookahead-ticks", 10);
        double vy             = Math.max(-3.92, Math.min(3.92, player.getVelocity().getY()));
        int    predictedY     = toY + (int)(vy * lookaheadTicks);
        int[]  targetWindow   = resolveAbsoluteWindow(player, toY, isNowUnderground);
        int    windowMinY     = targetWindow[0];
        int    windowMaxY     = targetWindow[1];

        if (isNowUnderground && lookaheadTicks > 0) {
            int yBelow = plugin.getConfig().getInt("view-limit.y-below", 16);
            int yAbove = plugin.getConfig().getInt("view-limit.y-above-underground", 14);
            windowMinY = Math.min(windowMinY, predictedY - yBelow);
            windowMaxY = Math.max(windowMaxY, predictedY + yAbove);
        }

        int newLowerSec = windowMinY >> 4;
        int newUpperSec = windowMaxY >> 4;
        int[] wnd = windowSections.get(uuid);
        boolean windowCrossedSection = wnd == null || wnd[0] != newLowerSec || wnd[1] != newUpperSec;

        if (windowCrossedSection) {
            int  deadZoneMs = plugin.getConfig().getInt("transitions.dead-zone-ms", 100);
            long now        = System.currentTimeMillis();
            int[] pendingSecs = pendingShiftSecs.get(uuid);
            Long  pendingTime = pendingShiftTime.get(uuid);
            if (pendingSecs == null || pendingSecs[0] != newLowerSec || pendingSecs[1] != newUpperSec) {
                pendingShiftSecs.put(uuid, new int[]{ newLowerSec, newUpperSec });
                pendingShiftTime.put(uuid, now);
            } else if (now - pendingTime >= deadZoneMs) {
                pendingShiftSecs.remove(uuid);
                pendingShiftTime.remove(uuid);
                windowSections.put(uuid, new int[]{ newLowerSec, newUpperSec });
                suppressedEntities.remove(uuid);
                suppressedEntityY.remove(uuid);
                startProgressiveReveal(player, true, 1L);
            }
        } else {
            pendingShiftSecs.remove(uuid);
            pendingShiftTime.remove(uuid);
            if (chunkChanged(from, to)) startProgressiveReveal(player, false, 1L);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        Location to   = event.getTo();
        if (to == null || plugin.isBypassed(player)) return;
        UUID uuid = player.getUniqueId();
        int ty = to.getBlockY();
        boolean ug = isUnderground(player, to.getBlockX(), ty, to.getBlockZ());
        cachedUnderground.put(uuid, ug);
        cachedPos.put(uuid, new int[]{ to.getBlockX(), ty, to.getBlockZ() });
        lowestUndergroundY.remove(uuid);
        rebuildCachedLimits(player, ty, ug);
        suppressedEntities.remove(uuid);
        suppressedEntityY.remove(uuid);
        pendingShiftSecs.remove(uuid);
        pendingShiftTime.remove(uuid);
        transitions.remove(uuid);
        startProgressiveReveal(player, true, 3L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) refreshEntityEsp(player);
        }, 5L);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        Player   player  = event.getPlayer();
        if (plugin.isBypassed(player)) return;
        Location respawn = event.getRespawnLocation();
        UUID     uuid    = player.getUniqueId();
        int ry = respawn.getBlockY();
        boolean ug = isUnderground(player, respawn.getBlockX(), ry, respawn.getBlockZ());
        cachedUnderground.put(uuid, ug);
        cachedPos.put(uuid, new int[]{ respawn.getBlockX(), ry, respawn.getBlockZ() });
        lowestUndergroundY.remove(uuid);
        rebuildCachedLimits(player, ry, ug);
        suppressedEntities.remove(uuid);
        suppressedEntityY.remove(uuid);
        pendingShiftSecs.remove(uuid);
        pendingShiftTime.remove(uuid);
        transitions.remove(uuid);
        startProgressiveReveal(player, true, RESPAWN_REFRESH_DELAY);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) refreshEntityEsp(player);
        }, RESPAWN_REFRESH_DELAY + 2L);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) { cleanupPlayer(event.getPlayer().getUniqueId()); }

    @EventHandler
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        Player player = event.getPlayer();
        if (plugin.isBypassed(player)) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            Location loc = player.getLocation();
            boolean ug = isUnderground(player, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
            cachedUnderground.put(player.getUniqueId(), ug);
            rebuildCachedLimits(player, loc.getBlockY(), ug);
        }, 1L);
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        long  packed = packChunk(chunk.getX(), chunk.getZ());

        for (Player player : chunk.getWorld().getPlayers()) {
            if (plugin.isBypassed(player)) continue;
            UUID uuid = player.getUniqueId();

            int[] pos = cachedPos.get(uuid);
            if (pos == null) continue;
            int playerCX = pos[0] >> 4, playerCZ = pos[2] >> 4;
            int maxRadius = Math.min(
                    Math.min(player.getClientViewDistance(), player.getWorld().getViewDistance()),
                    FULL_REFRESH_RADIUS);

            if (Math.abs(chunk.getX() - playerCX) > maxRadius
             || Math.abs(chunk.getZ() - playerCZ) > maxRadius) continue;

            Set<Long> revealed = revealedChunks.computeIfAbsent(uuid, k -> ConcurrentHashMap.newKeySet());
            if (revealed.add(packed)) {
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (player.isOnline() && chunk.isLoaded())
                        sendChunkToPlayer(player, chunk);
                }, 1L);
            }
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        UUID   uuid   = player.getUniqueId();
        cleanupPlayer(uuid);
        if (plugin.isBypassed(player)) return;
        Location loc = player.getLocation();
        int wy = loc.getBlockY();
        boolean ug = isUnderground(player, loc.getBlockX(), wy, loc.getBlockZ());
        cachedUnderground.put(uuid, ug);
        cachedPos.put(uuid, new int[]{ loc.getBlockX(), wy, loc.getBlockZ() });
        rebuildCachedLimits(player, wy, ug);
        startProgressiveReveal(player, true, RESPAWN_REFRESH_DELAY);
    }

    private void cleanupPlayer(UUID uuid) {
        cachedLimits.remove(uuid);
        cachedPos.remove(uuid);
        cachedUnderground.remove(uuid);
        windowSections.remove(uuid);
        suppressedEntities.remove(uuid);
        suppressedEntityY.remove(uuid);
        revealedChunks.remove(uuid);
        pendingShiftSecs.remove(uuid);
        pendingShiftTime.remove(uuid);
        transitions.remove(uuid);
        lowestUndergroundY.remove(uuid);
        BukkitTask r = revealTask.remove(uuid);
        if (r != null) r.cancel();
    }

    private boolean chunkChanged(Location from, Location to) {
        return (from.getBlockX() >> 4) != (to.getBlockX() >> 4)
            || (from.getBlockZ() >> 4) != (to.getBlockZ() >> 4);
    }

    private int getAdaptiveChunkBudget() {
        int configured = plugin.getConfig().getInt("resend.max-chunks-per-tick", 8);
        try {
            double tps = Bukkit.getServer().getTPS()[0]; // 1-minute average
            if (tps >= 19.0) return configured;
            if (tps >= 17.0) return Math.max(2, configured / 2);
            return Math.max(1, configured / 4);
        } catch (Exception e) {
            return configured;
        }
    }

    private void startProgressiveReveal(Player player, boolean clearRevealed, long initialDelay) {
        UUID uuid = player.getUniqueId();
        BukkitTask old = revealTask.remove(uuid);
        if (old != null) old.cancel();
        if (clearRevealed) revealedChunks.remove(uuid);
        Set<Long> revealed = revealedChunks.computeIfAbsent(uuid, k -> ConcurrentHashMap.newKeySet());
        plugin.debug("chunk-reveal",
                player.getName() + " progressive reveal started"
                + " clearRevealed=" + clearRevealed + " delay=" + initialDelay + "t");

        if (clearRevealed) {
            int prox = plugin.getConfig().getInt("view-limit.proximity-sections", 1);
            if (prox > 0) {
                Location now = player.getLocation();
                int ipx = now.getBlockX() >> 4, ipz = now.getBlockZ() >> 4;
                World iw = player.getWorld();
                for (int dx = -prox; dx <= prox; dx++)
                    for (int dz = -prox; dz <= prox; dz++)
                        revealChunk(iw, player, revealed, ipx + dx, ipz + dz);
            }
        }

        int[] radState = {0};

        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!player.isOnline()) { BukkitTask t = revealTask.remove(uuid); if (t != null) t.cancel(); return; }

            int maxRadius = Math.min(player.getWorld().getViewDistance(),
                    clearRevealed ? FULL_REFRESH_RADIUS : MAX_REFRESH_RADIUS);
            int radius = radState[0];
            if (radius > maxRadius) {
                BukkitTask t = revealTask.remove(uuid);
                if (t != null) t.cancel();
                refreshEntityEsp(player);
                return;
            }

            Location loc = player.getLocation();
            int pcx = loc.getBlockX() >> 4, pcz = loc.getBlockZ() >> 4;
            World w = player.getWorld();
            int budget = getAdaptiveChunkBudget();
            int sent = 0;

            if (radius == 0) {
                revealChunk(w, player, revealed, pcx, pcz);
                sent++;
            } else {
                for (int dx = -radius; dx <= radius && sent < budget; dx++) {
                    for (int dz = -radius; dz <= radius && sent < budget; dz++) {
                        if (Math.abs(dx) != radius && Math.abs(dz) != radius) continue;
                        long packed = packChunk(pcx + dx, pcz + dz);
                        if (!revealed.contains(packed)) {
                            revealChunk(w, player, revealed, pcx + dx, pcz + dz);
                            sent++;
                        }
                    }
                }
            }
            if (sent < budget || radius == 0) radState[0]++;

            if (player.isGliding() && sent < budget) {
                var vel = player.getVelocity();
                double hSpeed = Math.sqrt(vel.getX() * vel.getX() + vel.getZ() * vel.getZ());
                if (hSpeed > 0.1) {
                    int dirX = (int) Math.signum(vel.getX());
                    int dirZ = (int) Math.signum(vel.getZ());
                    int lookahead = Math.min(Math.max(radius * 2, 3), maxRadius * 2);
                    outer:
                    for (int d = radius + 1; d <= lookahead; d++) {
                        for (int perp = -1; perp <= 1; perp++) {
                            if (sent >= budget) break outer;
                            int ax = pcx + dirX * d + (dirZ != 0 ? perp : 0);
                            int az = pcz + dirZ * d + (dirX != 0 ? perp : 0);
                            if (!revealed.contains(packChunk(ax, az))) {
                                revealChunk(w, player, revealed, ax, az);
                                sent++;
                            }
                        }
                    }
                }
            }
        }, initialDelay, REVEAL_INTERVAL_TICKS);

        revealTask.put(uuid, task);
    }

    private void revealChunk(World w, Player player, Set<Long> revealed, int cx, int cz) {
        long packed = packChunk(cx, cz);
        if (revealed.contains(packed)) return;

        int viewDist = Math.min(player.getClientViewDistance(), w.getViewDistance());
        int cap = (2 * viewDist + 1) * (2 * viewDist + 1) + 128;
        if (revealed.size() > cap) revealed.clear();

        if (!w.isChunkLoaded(cx, cz)) {
            w.getChunkAtAsync(cx, cz, false).thenAccept(loaded -> {
                if (loaded == null || !player.isOnline()) return;
                if (revealed.add(packed)) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (player.isOnline() && w.isChunkLoaded(cx, cz)) {
                            sendChunkToPlayer(player, loaded);
                            resyncEntitiesInChunk(player, loaded);
                        }
                    });
                }
            });
            return;
        }
        Chunk chunk = w.getChunkAt(cx, cz);
        sendChunkToPlayer(player, chunk);
        revealed.add(packed);
        resyncEntitiesInChunk(player, chunk);
    }

    private void resyncEntitiesInChunk(Player player, Chunk chunk) {
        UUID uuid = player.getUniqueId();
        int[] lim = cachedLimits.get(uuid);
        if (lim == null || lim[6] == 1) return;

        boolean entityEsp = (lim[5] & 2) != 0;
        boolean playerEsp = (lim[5] & 4) != 0;
        if (!entityEsp && !playerEsp) return;

        Set<Integer>        suppressed = suppressedEntities.get(uuid);
        Map<Integer,Double> yMap       = suppressedEntityY.get(uuid);
        int[] pos = getPos(uuid, player);
        int espRadius = plugin.getConfig().getInt("view-limit.entity-esp-radius", 48);
        long espRadiusSq = espRadius > 0 ? (long) espRadius * espRadius : -1L;

        for (org.bukkit.entity.Entity entity : chunk.getEntities()) {
            if (!entity.isValid() || entity.equals(player)) continue;
            boolean isPlayer = entity instanceof Player;
            if (isPlayer && !playerEsp) continue;
            if (!isPlayer && !entityEsp) continue;

            int eid = entity.getEntityId();
            Location eLoc = entity.getLocation();
            double ey = eLoc.getY();

            if (ey < lim[0] || ey > lim[1]) continue;
            if (espRadiusSq > 0) {
                double dx = eLoc.getX() - pos[0];
                double dz = eLoc.getZ() - pos[2];
                if (dx * dx + dz * dz > espRadiusSq) continue;
            }

            if (suppressed != null && suppressed.remove(eid)) {
                if (yMap != null) yMap.remove(eid);
            }
            player.hideEntity(plugin, entity);
            player.showEntity(plugin, entity);
        }
    }

    private static long packChunk(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    private void sendChunkToPlayer(Player player, Chunk chunk) {
        if (!sendChunkChecked) { sendChunkChecked = true; resolveSendChunkMethod(player); }
        if (sendChunkMethod != null) {
            try {
                if (sendChunkUseCoords) sendChunkMethod.invoke(player, chunk.getX(), chunk.getZ());
                else                   sendChunkMethod.invoke(player, chunk);
                return;
            } catch (Exception e) {
                plugin.getLogger().warning("CraftPlayer.sendChunk failed: " + (e.getCause() != null ? e.getCause() : e));
                sendChunkMethod = null;
            }
        }
        trySendChunkNMS(player, chunk);
    }

    private void resolveSendChunkMethod(Player player) {
        Class<?> clazz = player.getClass();
        try {
            sendChunkMethod = clazz.getMethod("sendChunk", int.class, int.class);
            sendChunkMethod.setAccessible(true);
            sendChunkUseCoords = true;
            plugin.getLogger().info("Chunk resend: CraftPlayer.sendChunk(int,int).");
            return;
        } catch (NoSuchMethodException ignored) {}
        try {
            sendChunkMethod = clazz.getMethod("sendChunk", Chunk.class);
            sendChunkMethod.setAccessible(true);
            sendChunkUseCoords = false;
            plugin.getLogger().info("Chunk resend: CraftPlayer.sendChunk(Chunk).");
        } catch (NoSuchMethodException ignored) {
            plugin.getLogger().info("CraftPlayer.sendChunk not found — trying NMS fallback.");
        }
    }

    private boolean trySendChunkNMS(Player player, Chunk chunk) {
        if (!nmsResolved) {
            nmsResolved = true;
            try { resolveNMS(player, chunk); nmsAvailable = true; plugin.getLogger().info("NMS chunk resend resolved."); }
            catch (Exception e) { plugin.getLogger().warning("NMS chunk send unavailable: " + e.getMessage()); }
        }
        if (!nmsAvailable) return false;
        try {
            Object serverPlayer = nmsGetPlayerHandle.invoke(player);
            Object serverLevel  = nmsGetWorldHandle.invoke(chunk.getWorld());
            Object levelChunk   = nmsGetChunk.invoke(serverLevel, chunk.getX(), chunk.getZ());
            Object chunkSource  = nmsGetChunkSource.invoke(serverLevel);
            Object lightEngine  = nmsGetLightEngine.invoke(chunkSource);
            Class<?>[] pt = nmsChunkPacketCtor.getParameterTypes();
            Object[] args = new Object[pt.length];
            args[0] = levelChunk; args[1] = lightEngine;
            for (int i = 2; i < pt.length; i++) {
                if (pt[i] == boolean.class) args[i] = false;
                else if (pt[i] == int.class) args[i] = 0;
                else args[i] = null;
            }
            Object packet    = nmsChunkPacketCtor.newInstance(args);
            Object connection = nmsConnectionField.get(serverPlayer);
            nmsSendPacket.invoke(connection, packet);
            return true;
        } catch (Exception e) {
            plugin.getLogger().warning("NMS chunk send failed: " + e.getMessage());
            return false;
        }
    }

    private void resolveNMS(Player player, Chunk chunk) throws Exception {
        nmsGetPlayerHandle = player.getClass().getMethod("getHandle");
        Object serverPlayer = nmsGetPlayerHandle.invoke(player);
        nmsConnectionField  = resolveField(serverPlayer.getClass(), "connection", "b", "c");
        nmsConnectionField.setAccessible(true);
        Object connection   = nmsConnectionField.get(serverPlayer);
        nmsSendPacket       = resolveSend(connection.getClass());
        nmsGetWorldHandle   = chunk.getWorld().getClass().getMethod("getHandle");
        Object serverLevel  = nmsGetWorldHandle.invoke(chunk.getWorld());
        nmsGetChunkSource   = resolveMethod(serverLevel.getClass(), 0, "getChunkSource", "getChunkProvider", "e");
        Object chunkSource  = nmsGetChunkSource.invoke(serverLevel);
        nmsGetLightEngine   = resolveMethod(chunkSource.getClass(), 0, "getLightEngine", "getLightingProvider", "g");
        Object lightEngine  = nmsGetLightEngine.invoke(chunkSource);
        nmsGetChunk         = resolveGetChunk(serverLevel.getClass());
        Object levelChunk   = nmsGetChunk.invoke(serverLevel, chunk.getX(), chunk.getZ());
        nmsChunkPacketCtor  = resolveChunkPacketCtor(levelChunk.getClass(), lightEngine.getClass());
    }

    private static Field resolveField(Class<?> clazz, String... names) throws Exception {
        for (String n : names) {
            try { return clazz.getField(n); }    catch (NoSuchFieldException ignored) {}
            try { return clazz.getDeclaredField(n); } catch (NoSuchFieldException ignored) {}
        }
        for (Field f : clazz.getFields())
            if (f.getType().getSimpleName().contains("Connection") || f.getType().getSimpleName().contains("Listener"))
                return f;
        throw new RuntimeException("connection field not found on " + clazz.getSimpleName());
    }

    private static Method resolveSend(Class<?> conn) throws Exception {
        for (String n : new String[]{"send","sendPacket","a"})
            for (Method m : conn.getMethods())
                if (m.getName().equals(n) && m.getParameterCount() == 1) return m;
        for (Method m : conn.getMethods())
            if (m.getParameterCount() == 1 && m.getReturnType() == void.class && m.getParameterTypes()[0].isInterface())
                return m;
        throw new RuntimeException("send(Packet) not found on " + conn.getSimpleName());
    }

    private static Method resolveMethod(Class<?> clazz, int paramCount, String... names) throws Exception {
        for (String n : names)
            try { Method m = clazz.getMethod(n); if (m.getParameterCount() == paramCount) return m; }
            catch (NoSuchMethodException ignored) {}
        throw new RuntimeException("method not found on " + clazz.getSimpleName());
    }

    private static Method resolveGetChunk(Class<?> levelClass) throws Exception {
        for (Method m : levelClass.getMethods())
            if (m.getName().equals("getChunk") && m.getParameterCount() == 2
                    && m.getParameterTypes()[0] == int.class && m.getParameterTypes()[1] == int.class
                    && !m.getReturnType().isInterface()) return m;
        throw new RuntimeException("getChunk(int,int) not found on " + levelClass.getSimpleName());
    }

    private static final String[] CHUNK_PACKET_CLASSES = {
        "net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket",
        "net.minecraft.network.protocol.game.ClientboundChunkDataPacket",
        "net.minecraft.network.protocol.game.ClientboundLevelChunkPacket"
    };

    private static Constructor<?> resolveChunkPacketCtor(Class<?> chunkClass, Class<?> lightClass) throws Exception {
        for (String cn : CHUNK_PACKET_CLASSES) {
            try {
                Class<?> pkt = Class.forName(cn);
                for (Constructor<?> c : pkt.getConstructors())
                    if (c.getParameterCount() >= 2 && c.getParameterTypes()[0].isAssignableFrom(chunkClass)) return c;
            } catch (ClassNotFoundException ignored) {}
        }
        throw new RuntimeException("chunk packet constructor not found");
    }

    private boolean setColumnTileEntities(Column column, TileEntity[] replacement) {
        try {
            Field f = tileEntitiesField;
            if (f == null) {
                f = Column.class.getDeclaredField("tileEntities");
                f.setAccessible(true);
                tileEntitiesField = f;
            }
            f.set(column, replacement);
            return true;
        } catch (Exception e) {
            plugin.debug("chunk-masking", "tileEntities reflection failed: " + e.getMessage());
            return false;
        }
    }

    private boolean fillSection(BaseChunk section, int fillId) {
        if (section.isEmpty()) return false;

        if (section instanceof Chunk_v1_18 c) {
            DataPalette dp = c.getChunkData();

            if (fillId == 0) {
                for (int x = 0; x < 16; x++)
                    for (int y = 0; y < 16; y++)
                        for (int z = 0; z < 16; z++)
                            dp.set(x, y, z, 0);
                c.setBlockCount(0);
                return true;
            }

            Palette pal = dp.palette;
            int palSize = pal.size();
            boolean needsWork = false;
            for (int i = 0; i < palSize; i++) {
                int id = pal.stateToId(i);
                if (id != 0 && id != fillId) { needsWork = true; break; }
            }
            if (!needsWork) return false;

            short nonAir = 0;
            for (int x = 0; x < 16; x++)
                for (int y = 0; y < 16; y++)
                    for (int z = 0; z < 16; z++) {
                        if (c.getBlockId(x, y, z) != 0) {
                            dp.set(x, y, z, fillId);
                            nonAir++;
                        }
                    }
            if (nonAir == 0) return false;
            c.setBlockCount(nonAir);
            return true;
        }
        if (fillId == 0) {
            for (int x = 0; x < 16; x++)
                for (int y = 0; y < 16; y++)
                    for (int z = 0; z < 16; z++)
                        section.set(x, y, z, 0);
            return true;
        }
        short nonAir = 0;
        for (int x = 0; x < 16; x++)
            for (int y = 0; y < 16; y++)
                for (int z = 0; z < 16; z++) {
                    if (section.get(x, y, z).getGlobalId() != 0) {
                        section.set(x, y, z, fillId);
                        nonAir++;
                    }
                }
        if (nonAir == 0) return false;
        return true;
    }

    private boolean fillSectionCaved(BaseChunk section, int wcx, int wcz, int sectionBotY, int stoneId) {
        if (section.isEmpty()) return false;
        if (stoneId == 0) return fillSection(section, 0);

        if (section instanceof Chunk_v1_18 c) {
            DataPalette dp = c.getChunkData();
            short nonAir = 0;
            for (int x = 0; x < 16; x++) {
                int wx = wcx + x;
                for (int z = 0; z < 16; z++) {
                    int wz = wcz + z;
                    for (int y = 0; y < 16; y++) {
                        int wy = sectionBotY + y;
                        if (FakeCaveGenerator.isCave(wx, wy, wz)) {
                            dp.set(x, y, z, 0);
                        } else {
                            dp.set(x, y, z, stoneId);
                            nonAir++;
                        }
                    }
                }
            }
            if (nonAir == 0) {
                c.setBlockCount(0);
                return true;
            }
            c.setBlockCount(nonAir);
            return true;
        }

        short nonAir = 0;
        for (int x = 0; x < 16; x++) {
            int wx = wcx + x;
            for (int z = 0; z < 16; z++) {
                int wz = wcz + z;
                for (int y = 0; y < 16; y++) {
                    int wy = sectionBotY + y;
                    if (FakeCaveGenerator.isCave(wx, wy, wz)) {
                        section.set(x, y, z, 0);
                    } else {
                        section.set(x, y, z, stoneId);
                        nonAir++;
                    }
                }
            }
        }
        return nonAir > 0;
    }

    private boolean fillStone(BaseChunk section, Column column, int sectionBotY, int stoneId) {
        if (stoneId == 0) return fillSection(section, 0);
        if (plugin.isFakeCaveEnabled()) {
            return fillSectionCaved(section, column.getX() << 4, column.getZ() << 4, sectionBotY, stoneId);
        }
        return fillSection(section, stoneId);
    }

    private boolean obfuscateSection(BaseChunk section, Set<Integer> hiddenIds, int fillId) {
        if (section.isEmpty() || hiddenIds.isEmpty()) return false;

        if (section instanceof Chunk_v1_18 c) {
            DataPalette dp = c.getChunkData();

            Palette pal = dp.palette;
            int palSize = pal.size();
            boolean hasHidden = false;
            for (int i = 0; i < palSize; i++) {
                if (hiddenIds.contains(pal.stateToId(i))) { hasHidden = true; break; }
            }
            if (!hasHidden) return false;

            int replacement = fillId == 0 ? 1 : fillId;
            boolean modified = false;
            for (int x = 0; x < 16; x++)
                for (int y = 0; y < 16; y++)
                    for (int z = 0; z < 16; z++) {
                        int id = c.getBlockId(x, y, z);
                        if (id != 0 && hiddenIds.contains(id)) {
                            dp.set(x, y, z, replacement);
                            modified = true;
                        }
                    }
            return modified;
        }

        // Legacy fallback
        boolean modified = false;
        for (int x = 0; x < 16; x++)
            for (int y = 0; y < 16; y++)
                for (int z = 0; z < 16; z++) {
                    int id = section.get(x, y, z).getGlobalId();
                    if (id != 0 && hiddenIds.contains(id)) {
                        section.set(x, y, z, fillId == 0 ? 1 : fillId);
                        modified = true;
                    }
                }
        return modified;
    }

    public void triggerFullRefresh(Player player) {
        startProgressiveReveal(player, true, 1L);
    }

    public Map<String, Object> getStats() {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("tracked_players",    cachedLimits.size());
        long ugCount = cachedUnderground.values().stream().filter(Boolean.TRUE::equals).count();
        stats.put("underground_players", ugCount);
        stats.put("surface_players",     cachedLimits.size() - ugCount);
        stats.put("active_reveal_tasks", revealTask.size());
        int totalSuppressed = suppressedEntities.values().stream().mapToInt(Set::size).sum();
        stats.put("suppressed_entities", totalSuppressed);
        double tps = -1;
        try { tps = Math.round(Bukkit.getServer().getTPS()[0] * 100.0) / 100.0; } catch (Exception ignored) {}
        stats.put("tps_1min", tps);
        stats.put("chunk_budget", getAdaptiveChunkBudget());
        return stats;
    }

    public String getDebugInfo(UUID uuid) {
        StringBuilder sb = new StringBuilder();
        Player p = Bukkit.getPlayer(uuid);
        String name = p != null ? p.getName() : uuid.toString();

        sb.append("§6=== AntiFreeCam debug: §e").append(name).append(" §6===\n");

        boolean bypassed = p != null && plugin.isBypassed(p);
        sb.append("§7Bypassed:      §").append(bypassed ? "c" : "a").append(bypassed).append("\n");

        int[] pos = cachedPos.get(uuid);
        if (pos != null)
            sb.append("§7Cached pos:    §fx=").append(pos[0]).append(" y=").append(pos[1]).append(" z=").append(pos[2]).append("\n");
        else
            sb.append("§7Cached pos:    §8not tracked\n");

        Boolean ug = cachedUnderground.get(uuid);
        sb.append("§7Mode (cached): §f").append(ug == null ? "§8unknown" : (ug ? "§eUNDERGROUND" : "§aSURFACE")).append("\n");

        int[] lim = cachedLimits.get(uuid);
        if (lim != null) {
            sb.append("§7Y window:      §f[").append(lim[0]).append(", ").append(lim[1]).append("]\n");
            sb.append("§7X/Z range:     §f").append(lim[2] < 0 ? "disabled" : lim[2])
              .append(" / ").append(lim[3] < 0 ? "disabled" : lim[3]).append("\n");
            sb.append("§7Prox exempt:   §f").append(lim[4]).append(" sections\n");
            sb.append("§7Flags:         §f")
              .append("light=").append((lim[5] & 1) != 0)
              .append(" entityESP=").append((lim[5] & 2) != 0)
              .append(" playerESP=").append((lim[5] & 4) != 0).append("\n");
            sb.append("§7Mask disabled: §f").append(lim[6] == 1 ? "§cYES (Nether/End/spectator/disabled-world)" : "§ano").append("\n");
        } else {
            sb.append("§7Y window:      §8not cached\n");
        }

        int[] wnd = windowSections.get(uuid);
        sb.append("§7Section range: §f")
          .append(wnd != null ? "[" + wnd[0] + ", " + wnd[1] + "]" : "§8not set").append("\n");

        Integer lowY = lowestUndergroundY.get(uuid);
        sb.append("§7UG ratchet Y:  §f").append(lowY != null ? lowY : "§8n/a").append("\n");

        Set<Integer> se = suppressedEntities.get(uuid);
        sb.append("§7Suppressed entities: §f").append(se != null ? se.size() : 0).append("\n");

        Set<Long> rc = revealedChunks.get(uuid);
        sb.append("§7Revealed chunks: §f").append(rc != null ? rc.size() : 0).append("\n");

        int[] ps = pendingShiftSecs.get(uuid);
        Long  pt = pendingShiftTime.get(uuid);
        if (ps != null && pt != null) {
            long age = System.currentTimeMillis() - pt;
            sb.append("§7Pending shift:  §e[").append(ps[0]).append(",").append(ps[1]).append("] §7age=").append(age).append("ms\n");
        }

        TransitionState ts = transitions.get(uuid);
        if (ts != null) {
            long elapsed = System.currentTimeMillis() - ts.startMs();
            sb.append("§7Blend:         §e").append(ts.toUnderground() ? "→UNDERGROUND" : "→SURFACE")
              .append(" §7").append(elapsed).append("/").append(ts.durationMs()).append("ms\n");
        }

        sb.append("§7Reveal task:   §f").append(revealTask.containsKey(uuid) ? "§arunning" : "§7idle");
        return sb.toString();
    }
}
