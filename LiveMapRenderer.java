package com.prominimap;

import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapCursor;
import org.bukkit.map.MapCursorCollection;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.bukkit.map.MinecraftFont;
import org.jetbrains.annotations.NotNull;

import java.awt.Color;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class LiveMapRenderer extends MapRenderer {

    private final ChunkCacheManager chunkCache;
    private final WaypointManager waypointManager;
    private final MapPlayerManager playerManager;

    private final Map<UUID, Long> lastTerrainRender = new HashMap<>();
    private final Map<UUID, Integer> lastScale = new HashMap<>();
    private final Map<Integer, Color> colorPool = new HashMap<>();

    public LiveMapRenderer(ChunkCacheManager chunkCache,
                           WaypointManager waypointManager,
                           MapPlayerManager playerManager) {
        super(true);
        this.chunkCache = chunkCache;
        this.waypointManager = waypointManager;
        this.playerManager = playerManager;
    }

    @Override
    public void render(@NotNull MapView map, @NotNull MapCanvas canvas, @NotNull Player player) {
        UUID uuid = player.getUniqueId();
        int scale = playerManager.getScale(uuid);
        Location center = player.getLocation();
        World world = player.getWorld();

        long now = System.currentTimeMillis();
        long prevTime = lastTerrainRender.getOrDefault(uuid, 0L);
        int prevScale = lastScale.getOrDefault(uuid, -1);

        if (now - prevTime >= 400 || prevScale != scale) {
            lastTerrainRender.put(uuid, now);
            lastScale.put(uuid, scale);

            int baseX = center.getBlockX();
            int baseZ = center.getBlockZ();

            for (int px = 0; px < 128; px++) {
                int wx = baseX + (px - 64) * scale;
                for (int py = 0; py < 128; py++) {
                    int wz = baseZ + (py - 64) * scale;
                    int rgb = chunkCache.getRgb(world, wx, wz);
                    Color awtColor = colorPool.computeIfAbsent(rgb, Color::new);
                    canvas.setPixelColor(px, py, awtColor);
                }
            }

            canvas.drawText(61, 2, MinecraftFont.Font, "N");
            canvas.drawText(2, 2, MinecraftFont.Font, scale + "x");
        }

        MapCursorCollection cursors = new MapCursorCollection();

        cursors.addCursor(new MapCursor(
                (byte) 0,
                (byte) 0,
                yawToDirection(center.getYaw()),
                MapCursor.Type.PLAYER,
                true
        ));

        for (Player other : world.getPlayers()) {
            if (other.getUniqueId().equals(uuid)) continue;
            if (other.getGameMode() == GameMode.SPECTATOR || !player.canSee(other)) continue;

            Location oLoc = other.getLocation();
            int rawX = (int) Math.round(((oLoc.getX() - center.getX()) / scale) * 2.0);
            int rawZ = (int) Math.round(((oLoc.getZ() - center.getZ()) / scale) * 2.0);

            boolean offMap = rawX < -128 || rawX > 127 || rawZ < -128 || rawZ > 127;
            byte cx = clampToByte(rawX);
            byte cz = clampToByte(rawZ);

            MapCursor.Type cursorType = offMap ? MapCursor.Type.PLAYER_OFF_MAP : MapCursor.Type.PLAYER;
            cursors.addCursor(new MapCursor(
                    cx,
                    cz,
                    yawToDirection(oLoc.getYaw()),
                    cursorType,
                    true,
                    Component.text(other.getName())
            ));
        }

        for (var wp : waypointManager.getWaypointsForWorld(uuid, world.getName())) {
            int rawX = (int) Math.round(((wp.x() - center.getX()) / scale) * 2.0);
            int rawZ = (int) Math.round(((wp.z() - center.getZ()) / scale) * 2.0);

            byte cx = clampToByte(rawX);
            byte cz = clampToByte(rawZ);
            MapCursor.Type type = wp.global() ? MapCursor.Type.BANNER_BLUE : MapCursor.Type.BANNER_RED;

            cursors.addCursor(new MapCursor(
                    cx,
                    cz,
                    (byte) 0,
                    type,
                    true,
                    Component.text(wp.name())
            ));
        }

        canvas.setCursors(cursors);
    }

    private byte clampToByte(int value) {
        if (value < -128) return -128;
        if (value > 127) return 127;
        return (byte) value;
    }

    private byte yawToDirection(float yaw) {
        float normalized = (yaw % 360f + 360f) % 360f;
        return (byte) (Math.round(normalized / 22.5f) & 15);
    }
}
