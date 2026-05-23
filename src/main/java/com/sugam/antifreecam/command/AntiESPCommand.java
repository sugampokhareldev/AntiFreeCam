package com.sugam.antifreecam.command;

import com.sugam.antifreecam.AntiFreeCamPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

public class AntiESPCommand implements CommandExecutor, TabCompleter {

    private final AntiFreeCamPlugin plugin;

    public AntiESPCommand(AntiFreeCamPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length == 0) { sendHelp(sender); return true; }

        switch (args[0].toLowerCase()) {
            case "info"   -> cmdInfo(sender);
            case "reload" -> cmdReload(sender);
            case "bypass" -> cmdBypass(sender, args);
            case "xray"   -> cmdXray(sender);
            case "brand"  -> cmdBrand(sender, args);
            case "probe"  -> cmdProbe(sender, args);
            case "debug"  -> cmdDebug(sender, args);
            case "stats"  -> cmdStats(sender);
            default       -> sendHelp(sender);
        }
        return true;
    }

    private void cmdInfo(CommandSender sender) {
        String version = plugin.getDescription().getVersion();
        sender.sendMessage("§6╔═══ §eAntiFreeCam §7v" + version + " §6═══════════════");
        sender.sendMessage("§6║ §7Author:  §fsugam");
        sender.sendMessage("§6║ §7Paper:   §f1.21 - 26.1.2 (latest)");
        sender.sendMessage("§6║");
        sender.sendMessage("§6║ §7Packet-level anti-freecam, anti-ESP,");
        sender.sendMessage("§6║ §7anti-X-Ray and mod-detection plugin.");
        sender.sendMessage("§6║");
        sender.sendMessage("§6║ §7GitHub:  §bhttps://github.com/sugampokhareldev");
        sender.sendMessage("§6║ §7Repo:    §bhttps://github.com/sugampokhareldev/AntiFreeCam");
        sender.sendMessage("§6║ §7Discord: §bhttps://discord.gg/YJnufqBADF");
        sender.sendMessage("§6║");
        sender.sendMessage("§6║ §8Need help? Join the Discord for support.");
        sender.sendMessage("§6╚════════════════════════════════════════");
    }

    private void cmdReload(CommandSender sender) {
        if (!sender.hasPermission("antiesp.reload")) { noPerms(sender); return; }
        plugin.reload();
        sender.sendMessage("§a[AntiFreeCam] §fConfig reloaded successfully.");
    }

    private void cmdBypass(CommandSender sender, String[] args) {
        if (!sender.hasPermission("antiesp.bypass")) { noPerms(sender); return; }

        Player target;
        if (args.length >= 2) {
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { sender.sendMessage("§c[AntiFreeCam] Player not found: §f" + args[1]); return; }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            sender.sendMessage("§e[AntiFreeCam] Usage: /antiesp bypass <player>");
            return;
        }

        UUID uuid = target.getUniqueId();
        boolean nowBypassed = plugin.toggleCommandBypass(uuid);
        if (nowBypassed) {
            sender.sendMessage("§a[AntiFreeCam] §fBypass §aenabled§f for §e" + target.getName());
            if (!target.equals(sender))
                target.sendMessage("§7[AntiFreeCam] Anti-ESP bypass has been §aenabled§7 for you.");
        } else {
            sender.sendMessage("§a[AntiFreeCam] §fBypass §cremoved§f for §e" + target.getName());
            if (!target.equals(sender))
                target.sendMessage("§7[AntiFreeCam] Anti-ESP bypass has been §cremoved§7.");
        }
    }

    private void cmdXray(CommandSender sender) {
        if (!sender.hasPermission("antiesp.xray")) { noPerms(sender); return; }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§c[AntiFreeCam] This command can only be used in-game.");
            return;
        }
        plugin.getXRayConfigGUI().openFor(player);
    }

    private void cmdBrand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("antiesp.brand")) { noPerms(sender); return; }
        if (args.length < 2) { sender.sendMessage("§e[AntiFreeCam] Usage: /antiesp brand <player>"); return; }

        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) { sender.sendMessage("§c[AntiFreeCam] Player not found: §f" + args[1]); return; }

        UUID uuid = target.getUniqueId();
        String brand    = plugin.getModDetectionListener().getBrand(uuid);
        var    channels = plugin.getModDetectionListener().getChannels(uuid);

        sender.sendMessage("§6╔═══ §e" + target.getName() + " §6═══");
        sender.sendMessage("§6║ §7Brand:    §f" + (brand != null ? brand : "§8unknown"));
        if (channels == null || channels.isEmpty()) {
            sender.sendMessage("§6║ §7Channels: §8none registered");
        } else {
            sender.sendMessage("§6║ §7Channels §8(" + channels.size() + ")§7:");
            for (String ch : channels) {
                boolean flagged = isFlaggedChannel(ch);
                sender.sendMessage("§6║   §8▸ " + (flagged ? "§c" : "§f") + ch);
            }
        }
        sender.sendMessage("§6╚══════════════════════");
    }

    private void cmdProbe(CommandSender sender, String[] args) {
        if (!sender.hasPermission("antiesp.probe")) { noPerms(sender); return; }
        if (args.length < 2) { sender.sendMessage("§e[AntiFreeCam] Usage: /antiesp probe <player>"); return; }

        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) { sender.sendMessage("§c[AntiFreeCam] Player not found: §f" + args[1]); return; }

        if (target.hasPermission("antiesp.probe.bypass")) {
            sender.sendMessage("§e[AntiFreeCam] §f" + target.getName() + " §7has probe bypass — skipped.");
            return;
        }

        sender.sendMessage("§7[AntiFreeCam] Probing §f" + target.getName() + "§7...");
        boolean flagged = plugin.getModDetectionListener().probePlayer(target.getUniqueId());
        if (!flagged) {
            sender.sendMessage("§a[AntiFreeCam] No suspicious channels detected for §f" + target.getName() + "§a.");
        } else {
            sender.sendMessage("§c[AntiFreeCam] Suspicious channels detected — alert sent to staff.");
        }
    }

    private void cmdStats(CommandSender sender) {
        if (!sender.hasPermission("antiesp.reload")) { noPerms(sender); return; }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§c[AntiFreeCam] This command can only be used in-game.");
            return;
        }
        plugin.getStatsGUI().openFor(player);
    }

    private void cmdDebug(CommandSender sender, String[] args) {
        if (!sender.hasPermission("antiesp.reload")) { noPerms(sender); return; }

        if (args.length >= 2 && args[1].equalsIgnoreCase("status")) {
            if (!(sender instanceof Player viewer)) {
                sender.sendMessage("§c[AntiFreeCam] This command can only be used in-game.");
                return;
            }
            if (args.length >= 3) {
                Player target = Bukkit.getPlayerExact(args[2]);
                if (target == null) {
                    sender.sendMessage("§c[AntiFreeCam] Player not found: §f" + args[2]);
                    return;
                }
                plugin.getDebugStatusGUI().openSinglePlayer(viewer, target);
            } else {
                plugin.getDebugStatusGUI().openAllPlayers(viewer);
            }
            return;
        }

        boolean now = plugin.toggleDebug();
        sender.sendMessage("§6[AntiFreeCam] §7Debug logging: " + (now ? "§aENABLED" : "§cDISABLED"));
        if (now) {
            sender.sendMessage("§8  Categories: window-updates, transitions, chunk-masking (spammy!),");
            sender.sendMessage("§8             chunk-reveal, entity-esp, mod-detection, nms");
            sender.sendMessage("§8  Per-category toggles in config.yml debug section.");
            sender.sendMessage("§8  /antiesp debug status [player] — open debug GUI.");
        }
    }

    private boolean isFlaggedChannel(String ch) {
        List<?> known = plugin.getConfig().getList("mod-detection.known-channels");
        if (known == null) return false;
        String lower = ch.toLowerCase();
        for (Object k : known)
            if (lower.contains(k.toString().toLowerCase())) return true;
        return false;
    }

    private static void noPerms(CommandSender sender) {
        sender.sendMessage("§c[AntiFreeCam] You don't have permission to do that.");
    }

    private static void sendHelp(CommandSender sender) {
        sender.sendMessage("§6╔═══ AntiFreeCam Commands ════════════════");
        sender.sendMessage("§6║ §e/antiesp info              §7Plugin info & support links");
        sender.sendMessage("§6║ §e/antiesp reload            §7Reload config");
        sender.sendMessage("§6║ §e/antiesp bypass [player]   §7Toggle ESP bypass");
        sender.sendMessage("§6║ §e/antiesp xray              §7Open X-Ray config GUI");
        sender.sendMessage("§6║ §e/antiesp brand <player>    §7Show client brand & channels");
        sender.sendMessage("§6║ §e/antiesp probe <player>    §7Probe player for cheat mods");
        sender.sendMessage("§6║ §e/antiesp stats             §7Live plugin statistics");
        sender.sendMessage("§6║ §e/antiesp debug [status]    §7Toggle debug / player snapshot");
        sender.sendMessage("§6╚═══════════════════════════════════════════");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("info", "reload", "bypass", "xray", "brand", "probe", "stats", "debug").stream()
                    .filter(s -> s.startsWith(args[0].toLowerCase()))
                    .toList();
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase();
            if (sub.equals("bypass") || sub.equals("brand") || sub.equals("probe")) {
                return Bukkit.getOnlinePlayers().stream()
                        .map(Player::getName)
                        .filter(n -> n.toLowerCase().startsWith(args[1].toLowerCase()))
                        .toList();
            }
            if (sub.equals("debug")) {
                return List.of("status").stream()
                        .filter(s -> s.startsWith(args[1].toLowerCase()))
                        .toList();
            }
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("debug") && args[1].equalsIgnoreCase("status")) {
            return Bukkit.getOnlinePlayers().stream()
                    .map(Player::getName)
                    .filter(n -> n.toLowerCase().startsWith(args[2].toLowerCase()))
                    .toList();
        }
        return List.of();
    }
}
