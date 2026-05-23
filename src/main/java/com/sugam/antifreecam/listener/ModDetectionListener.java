package com.sugam.antifreecam.listener;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPluginMessage;
import com.sugam.antifreecam.AntiFreeCamPlugin;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ModDetectionListener extends PacketListenerAbstract implements Listener {

    private final AntiFreeCamPlugin plugin;

    private final Set<UUID> autoAlerted = ConcurrentHashMap.newKeySet();

    private final Map<UUID, Set<String>> playerChannels = new ConcurrentHashMap<>();

    private final Map<UUID, String> clientBrands = new ConcurrentHashMap<>();

    private final Map<UUID, Long> webhookLastSent = new ConcurrentHashMap<>();

    public ModDetectionListener(AntiFreeCamPlugin plugin) {
        super(PacketListenerPriority.NORMAL);
        this.plugin = plugin;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.PLUGIN_MESSAGE) return;

        UUID uuid = event.getUser().getUUID();
        if (uuid == null) return;

        try {
            WrapperPlayClientPluginMessage wrapper = new WrapperPlayClientPluginMessage(event);
            String channel = wrapper.getChannelName();
            byte[] data    = wrapper.getData();

            if ("minecraft:brand".equals(channel)) {
                String brand = decodeBrand(data);
                if (brand != null) {
                    clientBrands.put(uuid, brand);
                    plugin.debug("mod-detection", "brand received: \"" + brand + "\" (player=" + uuid + ")");
                }
                return;
            }

            if ("minecraft:register".equals(channel)) {
                String raw = new String(data, StandardCharsets.UTF_8);
                for (String ch : raw.split("\0")) {
                    ch = ch.trim();
                    if (!ch.isEmpty()) {
                        storeChannel(uuid, ch);
                        if (!autoAlerted.contains(uuid) && plugin.getConfig().getBoolean("mod-detection.enabled", true)) {
                            if (checkAndFlag(uuid, ch)) return; // flagged — stop iterating
                        }
                    }
                }
            } else {
                storeChannel(uuid, channel);
                if (!autoAlerted.contains(uuid) && plugin.getConfig().getBoolean("mod-detection.enabled", true)) {
                    checkAndFlag(uuid, channel);
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("ModDetection packet error: " + e.getMessage());
        }
    }

    private boolean checkAndFlag(UUID uuid, String channel) {
        if (isKnownBadChannel(channel)) {
            autoAlerted.add(uuid);
            flagPlayer(uuid, channel);
            return true;
        }
        return false;
    }

    private boolean isKnownBadChannel(String channel) {
        List<?> known = plugin.getConfig().getList("mod-detection.known-channels");
        if (known == null) return false;
        String lower = channel.toLowerCase();
        for (Object k : known)
            if (lower.contains(k.toString().toLowerCase())) return true;
        return false;
    }

    private void storeChannel(UUID uuid, String channel) {
        boolean added = playerChannels.computeIfAbsent(uuid, k -> ConcurrentHashMap.newKeySet()).add(channel);
        if (added) plugin.debug("mod-detection", "channel registered: " + channel + " (player=" + uuid + ")");
    }

    private void flagPlayer(UUID uuid, String detectedChannel) {
        plugin.debug("mod-detection", "FLAGGED uuid=" + uuid + " channel=" + detectedChannel);
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player player = Bukkit.getPlayer(uuid);
            String name   = player != null ? player.getName() : uuid.toString();

            String alert = plugin.getConfig().getString(
                    "mod-detection.alert-format",
                    "&c[AntiFreeCam] &e{player} &7flagged — channel: &f{channel}");
            alert = colorize(alert.replace("{player}", name).replace("{channel}", detectedChannel));
            plugin.notifyStaff(alert);

            if (player != null && plugin.getConfig().getBoolean("mod-detection.auto-kick", false)) {
                String msg = colorize(plugin.getConfig().getString(
                        "mod-detection.kick-message", "&cYou have been kicked for using a restricted client."));
                player.kick(LegacyComponentSerializer.legacySection().deserialize(msg));
            }

            String webhookUrl = plugin.getConfig().getString("mod-detection.discord-webhook", "");
            if (!webhookUrl.isBlank()) {
                long cooldownMs = plugin.getConfig().getLong("mod-detection.webhook-cooldown-seconds", 30) * 1000L;
                long lastSent   = webhookLastSent.getOrDefault(uuid, 0L);
                if (System.currentTimeMillis() - lastSent >= cooldownMs) {
                    webhookLastSent.put(uuid, System.currentTimeMillis());
                    Bukkit.getScheduler().runTaskAsynchronously(plugin,
                            () -> sendDiscordAlert(webhookUrl, name, detectedChannel));
                } else {
                    plugin.debug("mod-detection", "webhook suppressed for " + name
                            + " (cooldown: " + cooldownMs / 1000 + "s)");
                }
            }
        });
    }

    public String getBrand(UUID uuid) { return clientBrands.get(uuid); }

    public Set<String> getChannels(UUID uuid) {
        Set<String> channels = playerChannels.get(uuid);
        return channels != null ? Collections.unmodifiableSet(channels) : Set.of();
    }

    public boolean probePlayer(UUID uuid) {
        if (!plugin.getConfig().getBoolean("mod-detection.enabled", true)) return false;
        Set<String> channels = playerChannels.get(uuid);
        if (channels == null || channels.isEmpty()) return false;
        boolean flagged = false;
        for (String ch : channels) {
            if (isKnownBadChannel(ch)) {
                flagPlayer(uuid, ch);
                flagged = true;
                break; // one alert is enough
            }
        }
        return flagged;
    }

    private void sendDiscordAlert(String webhookUrl, String playerName, String channel) {
        try {
            JsonObject playerField = new JsonObject();
            playerField.addProperty("name", "Player");
            playerField.addProperty("value", playerName);
            playerField.addProperty("inline", true);

            JsonObject channelField = new JsonObject();
            channelField.addProperty("name", "Detected Channel");
            channelField.addProperty("value", channel);
            channelField.addProperty("inline", true);

            JsonArray fields = new JsonArray();
            fields.add(playerField);
            fields.add(channelField);

            JsonObject footer = new JsonObject();
            footer.addProperty("text", "AntiFreeCam by sugam • " + plugin.getServer().getName());

            JsonObject embed = new JsonObject();
            embed.addProperty("title",  "⚠ Suspicious Client Detected");
            embed.addProperty("color",  16711680); // red
            embed.add("fields",  fields);
            embed.add("footer",  footer);
            embed.addProperty("timestamp", Instant.now().toString());

            JsonArray embeds = new JsonArray();
            embeds.add(embed);

            JsonObject payload = new JsonObject();
            payload.addProperty("username", "AntiFreeCam");
            payload.add("embeds", embeds);

            URL url = URI.create(webhookUrl).toURL();
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
            }
            conn.getResponseCode();
            conn.disconnect();
        } catch (Exception e) {
            plugin.getLogger().warning("Discord webhook failed: " + e.getMessage());
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        autoAlerted.remove(uuid);
        playerChannels.remove(uuid);
        clientBrands.remove(uuid);
        webhookLastSent.remove(uuid);
    }

    private static String decodeBrand(byte[] data) {
        if (data == null || data.length == 0) return null;
        try {
            int offset = 0;
            while (offset < data.length && (data[offset] & 0x80) != 0) offset++;
            if (offset < data.length) offset++; // skip last VarInt byte
            if (offset >= data.length) return new String(data, StandardCharsets.UTF_8).trim();
            return new String(data, offset, data.length - offset, StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            return new String(data, StandardCharsets.UTF_8).trim();
        }
    }

    private static String colorize(String s) { return s.replace('&', '§'); }
}
