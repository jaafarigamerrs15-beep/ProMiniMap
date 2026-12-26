package com.prominimap;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class WaypointManager {

    public record Waypoint(String name, String world, double x, double y, double z, boolean global) {}

    private final ProMiniMapPlugin plugin;
    private final File file;
    private final Map<UUID, Map<String, Waypoint>> personalWaypoints = new ConcurrentHashMap<>();
    private final Map<String, Waypoint> globalWaypoints = new ConcurrentHashMap<>();

    public WaypointManager(ProMiniMapPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "waypoints.yml");
    }

    public void addWaypoint(UUID playerId, String name, Location loc, boolean global) {
        Waypoint wp = new Waypoint(name, loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(), global);
        if (global) {
            globalWaypoints.put(name.toLowerCase(), wp);
        } else {
            personalWaypoints
                    .computeIfAbsent(playerId, k -> new ConcurrentHashMap<>())
                    .put(name.toLowerCase(), wp);
        }
        save();
    }

    public boolean removeWaypoint(UUID playerId, String name, boolean isOp) {
        String key = name.toLowerCase();
        var personal = personalWaypoints.get(playerId);
        if (personal != null && personal.remove(key) != null) {
            save();
            return true;
        }
        if (isOp && globalWaypoints.remove(key) != null) {
            save();
            return true;
        }
        return false;
    }

    public List<Waypoint> getWaypointsForWorld(UUID playerId, String worldName) {
        List<Waypoint> result = new ArrayList<>();
        for (Waypoint wp : globalWaypoints.values()) {
            if (wp.world().equals(worldName)) result.add(wp);
        }
        var personal = personalWaypoints.get(playerId);
        if (personal != null) {
            for (Waypoint wp : personal.values()) {
                if (wp.world().equals(worldName)) result.add(wp);
            }
        }
        return result;
    }

    public void save() {
        YamlConfiguration cfg = new YamlConfiguration();
        for (Waypoint wp : globalWaypoints.values()) {
            String path = "global." + wp.name().toLowerCase();
            writeWaypoint(cfg, path, wp);
        }
        for (var entry : personalWaypoints.entrySet()) {
            String uuid = entry.getKey().toString();
            for (Waypoint wp : entry.getValue().values()) {
                String path = "players." + uuid + "." + wp.name().toLowerCase();
                writeWaypoint(cfg, path, wp);
            }
        }
        try {
            cfg.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save waypoints.yml: " + e.getMessage());
        }
    }

    private void writeWaypoint(YamlConfiguration cfg, String path, Waypoint wp) {
        cfg.set(path + ".name", wp.name());
        cfg.set(path + ".world", wp.world());
        cfg.set(path + ".x", wp.x());
        cfg.set(path + ".y", wp.y());
        cfg.set(path + ".z", wp.z());
    }

    public void load() {
        if (!file.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);

        ConfigurationSection globalSec = cfg.getConfigurationSection("global");
        if (globalSec != null) {
            for (String key : globalSec.getKeys(false)) {
                Waypoint wp = readWaypoint(globalSec.getConfigurationSection(key), true);
                if (wp != null) globalWaypoints.put(key.toLowerCase(), wp);
            }
        }

        ConfigurationSection playersSec = cfg.getConfigurationSection("players");
        if (playersSec != null) {
            for (String uuidStr : playersSec.getKeys(false)) {
                UUID uuid = UUID.fromString(uuidStr);
                ConfigurationSection pSec = playersSec.getConfigurationSection(uuidStr);
                if (pSec == null) continue;
                var map = new ConcurrentHashMap<String, Waypoint>();
                for (String key : pSec.getKeys(false)) {
                    Waypoint wp = readWaypoint(pSec.getConfigurationSection(key), false);
                    if (wp != null) map.put(key.toLowerCase(), wp);
                }
                personalWaypoints.put(uuid, map);
            }
        }
    }

    private Waypoint readWaypoint(ConfigurationSection sec, boolean global) {
        if (sec == null) return null;
        return new Waypoint(
                sec.getString("name", "WP"),
                sec.getString("world", "world"),
                sec.getDouble("x"),
                sec.getDouble("y"),
                sec.getDouble("z"),
                global
        );
    }
}
