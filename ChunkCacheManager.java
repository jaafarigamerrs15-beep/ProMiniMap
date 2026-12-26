package com.prominimap;

import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ChunkCacheManager implements Listener {

    public static final int UNEXPLORED_RGB = (32 << 16) | (35 << 8) | 42;

    private final ProMiniMapPlugin plugin;
    private final Map<String, ConcurrentHashMap<Long, int[]>> worldCaches = new ConcurrentHashMap<>();
    private final File cacheFile;

    public ChunkCacheManager(ProMiniMapPlugin plugin) {
        this.plugin = plugin;
        this.cacheFile = new File(plugin.getDataFolder(), "map_cache.bin");
    }

    private long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        scanChunk(event.getChunk());
    }

    public void scanChunk(Chunk chunk) {
        World world = chunk.getWorld();
        int baseX = chunk.getX() << 4;
        int baseZ = chunk.getZ() << 4;
        int[] colors = new int[256];
        int[] heights = new int[256];
        boolean isNether = world.getEnvironment() == World.Environment.NETHER;

        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int wx = baseX + lx;
                int wz = baseZ + lz;
                int y = isNether ? findNetherSurfaceY(world, wx, wz)
                        : world.getHighestBlockYAt(wx, wz, HeightMap.WORLD_SURFACE);

                int idx = (lz << 4) | lx;
                heights[idx] = y;

                Block block = world.getBlockAt(wx, y, wz);
                Color mapColor = block.getBlockData().getMapColor();

                int r = mapColor.getRed();
                int g = mapColor.getGreen();
                int b = mapColor.getBlue();

                if (lz > 0) {
                    int prevY = heights[((lz - 1) << 4) | lx];
                    if (y > prevY) {
                        r = Math.min(255, (int) (r * 1.15));
                        g = Math.min(255, (int) (g * 1.15));
                        b = Math.min(255, (int) (b * 1.15));
                    } else if (y < prevY) {
                        r = (int) (r * 0.85);
                        g = (int) (g * 0.85);
                        b = (int) (b * 0.85);
                    }
                }

                colors[idx] = (r << 16) | (g << 8) | b;
            }
        }

        worldCaches
                .computeIfAbsent(world.getName(), k -> new ConcurrentHashMap<>())
                .put(chunkKey(chunk.getX(), chunk.getZ()), colors);
    }

    private int findNetherSurfaceY(World world, int x, int z) {
        boolean foundAir = false;
        for (int y = 120; y > 0; y--) {
            Material type = world.getBlockAt(x, y, z).getType();
            if (type.isAir()) {
                foundAir = true;
            } else if (foundAir) {
                return y;
            }
        }
        return 64;
    }

    public int getRgb(World world, int wx, int wz) {
        int cx = wx >> 4;
        int cz = wz >> 4;
        var cache = worldCaches.computeIfAbsent(world.getName(), k -> new ConcurrentHashMap<>());
        int[] colors = cache.get(chunkKey(cx, cz));

        if (colors == null) {
            if (world.isChunkLoaded(cx, cz)) {
                scanChunk(world.getChunkAt(cx, cz));
                colors = cache.get(chunkKey(cx, cz));
            }
            if (colors == null) {
                return UNEXPLORED_RGB;
            }
        }

        int lx = wx & 15;
        int lz = wz & 15;
        return colors[(lz << 4) | lx];
    }

    public void saveCache() {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(cacheFile)))) {
            out.writeInt(worldCaches.size());
            for (var entry : worldCaches.entrySet()) {
                out.writeUTF(entry.getKey());
                var chunks = entry.getValue();
                out.writeInt(chunks.size());
                for (var cEntry : chunks.entrySet()) {
                    out.writeLong(cEntry.getKey());
                    int[] arr = cEntry.getValue();
                    for (int rgb : arr) {
                        out.writeInt(rgb);
                    }
                }
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save map cache: " + e.getMessage());
        }
    }

    public void loadCache() {
        if (!cacheFile.exists()) return;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(cacheFile)))) {
            int worlds = in.readInt();
            for (int w = 0; w < worlds; w++) {
                String worldName = in.readUTF();
                int chunkCount = in.readInt();
                var map = new ConcurrentHashMap<Long, int[]>(chunkCount);
                for (int c = 0; c < chunkCount; c++) {
                    long key = in.readLong();
                    int[] arr = new int[256];
                    for (int i = 0; i < 256; i++) {
                        arr[i] = in.readInt();
                    }
                    map.put(key, arr);
                }
                worldCaches.put(worldName, map);
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Could not load map cache: " + e.getMessage());
        }
    }
}
