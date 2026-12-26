package com.prominimap;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

public class ProMiniMapPlugin extends JavaPlugin implements TabCompleter {

    private ChunkCacheManager chunkCache;
    private WaypointManager waypointManager;
    private MapPlayerManager playerManager;

    @Override
    public void onEnable() {
        if (!getDataFolder().exists()) {
            getDataFolder().mkdirs();
        }

        this.chunkCache = new ChunkCacheManager(this);
        this.waypointManager = new WaypointManager(this);
        this.playerManager = new MapPlayerManager(this, chunkCache, waypointManager);

        Bukkit.getPluginManager().registerEvents(chunkCache, this);
        Bukkit.getPluginManager().registerEvents(playerManager, this);

        var mapCmd = getCommand("map");
        if (mapCmd != null) {
            mapCmd.setExecutor(this);
            mapCmd.setTabCompleter(this);
        }

        var wpCmd = getCommand("wp");
        if (wpCmd != null) {
            wpCmd.setExecutor(this);
            wpCmd.setTabCompleter(this);
        }

        chunkCache.loadCache();
        waypointManager.load();

        Bukkit.getWorlds().forEach(world -> {
            for (var chunk : world.getLoadedChunks()) {
                chunkCache.scanChunk(chunk);
            }
        });

        Bukkit.getScheduler().runTaskTimer(this, playerManager::updateActionBars, 10L, 10L);

        getLogger().info("ProMiniMap enabled!");
    }

    @Override
    public void onDisable() {
        if (playerManager != null) {
            playerManager.cleanupAll();
        }
        if (waypointManager != null) {
            waypointManager.save();
        }
        if (chunkCache != null) {
            chunkCache.saveCache();
        }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can use this command.");
            return true;
        }

        if (command.getName().equalsIgnoreCase("map")) {
            return handleMapCommand(player, args);
        } else if (command.getName().equalsIgnoreCase("wp")) {
            return handleWaypointCommand(player, args);
        }
        return false;
    }

    private boolean handleMapCommand(Player player, String[] args) {
        if (args.length == 0) {
            playerManager.toggleMiniMap(player);
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "big" -> playerManager.toggleBigMap(player);
            case "mini" -> playerManager.switchToMiniMap(player);
            case "off" -> playerManager.disableMap(player);
            case "zoom" -> {
                if (args.length < 2) {
                    player.sendMessage(Component.text("استفاده: /map zoom <1|2|4|8>", NamedTextColor.YELLOW));
                    return true;
                }
                try {
                    int scale = Integer.parseInt(args[1]);
                    if (scale != 1 && scale != 2 && scale != 4 && scale != 8) {
                        player.sendMessage(Component.text("مقدار زوم باید 1، 2، 4 یا 8 باشد.", NamedTextColor.RED));
                        return true;
                    }
                    playerManager.setScale(player, scale);
                    player.sendMessage(Component.text("زوم نقشه روی " + scale + "x تنظیم شد (پوشش " + (128 * scale) + " بلاک).", NamedTextColor.GREEN));
                } catch (NumberFormatException e) {
                    player.sendMessage(Component.text("عدد معتبر وارد کن: 1، 2، 4 یا 8", NamedTextColor.RED));
                }
            }
            default -> player.sendMessage(Component.text("دستورها: /map | /map big | /map mini | /map zoom <1|2|4|8> | /map off", NamedTextColor.YELLOW));
        }
        return true;
    }

    private boolean handleWaypointCommand(Player player, String[] args) {
        if (args.length == 0) {
            player.sendMessage(Component.text("دستورها: /wp add <name> [global] | /wp remove <name> | /wp list", NamedTextColor.YELLOW));
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "add" -> {
                if (args.length < 2) {
                    player.sendMessage(Component.text("اسم Waypoint را بنویس: /wp add <name> [global]", NamedTextColor.RED));
                    return true;
                }
                String name = args[1];
                boolean isGlobal = args.length >= 3 && args[2].equalsIgnoreCase("global");
                if (isGlobal && !player.hasPermission("prominimap.globalwp") && !player.isOp()) {
                    player.sendMessage(Component.text("برای ساخت Waypoint عمومی نیاز به OP داری.", NamedTextColor.RED));
                    return true;
                }
                Location loc = player.getLocation();
                waypointManager.addWaypoint(player.getUniqueId(), name, loc, isGlobal);
                String type = isGlobal ? "عمومی" : "شخصی";
                player.sendMessage(Component.text("Waypoint " + type + " «" + name + "» در ("
                        + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ() + ") ثبت شد.", NamedTextColor.GREEN));
            }
            case "remove", "del", "delete" -> {
                if (args.length < 2) {
                    player.sendMessage(Component.text("استفاده: /wp remove <name>", NamedTextColor.RED));
                    return true;
                }
                boolean removed = waypointManager.removeWaypoint(player.getUniqueId(), args[1], player.isOp());
                if (removed) {
                    player.sendMessage(Component.text("Waypoint «" + args[1] + "» حذف شد.", NamedTextColor.GREEN));
                } else {
                    player.sendMessage(Component.text("Waypoint با این اسم پیدا نشد.", NamedTextColor.RED));
                }
            }
            case "list" -> {
                var list = waypointManager.getWaypointsForWorld(player.getUniqueId(), player.getWorld().getName());
                if (list.isEmpty()) {
                    player.sendMessage(Component.text("هیچ Waypointی در این دنیا نداری.", NamedTextColor.GRAY));
                    return true;
                }
                player.sendMessage(Component.text("--- Waypoints (" + player.getWorld().getName() + ") ---", NamedTextColor.AQUA));
                Location pLoc = player.getLocation();
                for (var wp : list) {
                    int dist = (int) Math.hypot(wp.x() - pLoc.getX(), wp.z() - pLoc.getZ());
                    String tag = wp.global() ? "[عمومی] " : "";
                    NamedTextColor color = wp.global() ? NamedTextColor.BLUE : NamedTextColor.RED;
                    player.sendMessage(Component.text("• " + tag + wp.name(), color)
                            .append(Component.text(" (" + (int) wp.x() + ", " + (int) wp.y() + ", " + (int) wp.z() + ") - فاصله: " + dist + "m", NamedTextColor.WHITE)));
                }
            }
            default -> player.sendMessage(Component.text("دستورها: /wp add <name> [global] | /wp remove <name> | /wp list", NamedTextColor.YELLOW));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        List<String> out = new ArrayList<>();
        if (command.getName().equalsIgnoreCase("map")) {
            if (args.length == 1) {
                out.addAll(List.of("big", "mini", "zoom", "off"));
            } else if (args.length == 2 && args[0].equalsIgnoreCase("zoom")) {
                out.addAll(List.of("1", "2", "4", "8"));
            }
        } else if (command.getName().equalsIgnoreCase("wp")) {
            if (args.length == 1) {
                out.addAll(List.of("add", "remove", "list"));
            } else if (args.length == 2 && args[0].equalsIgnoreCase("remove") && sender instanceof Player p) {
                waypointManager.getWaypointsForWorld(p.getUniqueId(), p.getWorld().getName())
                        .forEach(wp -> out.add(wp.name()));
            } else if (args.length == 3 && args[0].equalsIgnoreCase("add")) {
                out.add("global");
            }
        }
        return out;
    }
}
