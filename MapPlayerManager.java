package com.prominimap;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class MapPlayerManager implements Listener {

    private final WaypointManager waypointManager;
    private final NamespacedKey mapKey;
    private final MapView sharedMapView;

    private final Map<UUID, Integer> playerScales = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> bigModeMap = new ConcurrentHashMap<>();

    public MapPlayerManager(ProMiniMapPlugin plugin,
                            ChunkCacheManager chunkCache,
                            WaypointManager waypointManager) {
        this.waypointManager = waypointManager;
        this.mapKey = new NamespacedKey(plugin, "prominimap_item");

        this.sharedMapView = Bukkit.createMap(Bukkit.getWorlds().getFirst());
        this.sharedMapView.setTrackingPosition(false);
        this.sharedMapView.setUnlimitedTracking(false);
        new ArrayList<>(sharedMapView.getRenderers()).forEach(sharedMapView::removeRenderer);
        this.sharedMapView.addRenderer(new LiveMapRenderer(chunkCache, waypointManager, this));
    }

    public int getScale(UUID uuid) {
        return playerScales.getOrDefault(uuid, 1);
    }

    public void setScale(Player player, int scale) {
        playerScales.put(player.getUniqueId(), scale);
    }

    private ItemStack createMapItem() {
        ItemStack item = new ItemStack(Material.FILLED_MAP);
        MapMeta meta = (MapMeta) item.getItemMeta();
        meta.setMapView(sharedMapView);
        meta.displayName(Component.text("Live MiniMap", NamedTextColor.AQUA));
        meta.getPersistentDataContainer().set(mapKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    public boolean isLiveMap(ItemStack item) {
        if (item == null || item.getType() != Material.FILLED_MAP || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(mapKey, PersistentDataType.BYTE);
    }

    private void removeExistingMaps(Player player) {
        PlayerInventory inv = player.getInventory();
        if (isLiveMap(inv.getItemInOffHand())) inv.setItemInOffHand(null);
        for (int i = 0; i < inv.getSize(); i++) {
            if (isLiveMap(inv.getItem(i))) {
                inv.setItem(i, null);
            }
        }
    }

    private boolean hasLiveMap(Player player) {
        PlayerInventory inv = player.getInventory();
        if (isLiveMap(inv.getItemInOffHand())) return true;
        for (ItemStack item : inv.getContents()) {
            if (isLiveMap(item)) return true;
        }
        return false;
    }

    public void toggleMiniMap(Player player) {
        if (hasLiveMap(player)) {
            disableMap(player);
        } else {
            switchToMiniMap(player);
        }
    }

    public void switchToMiniMap(Player player) {
        PlayerInventory inv = player.getInventory();
        removeExistingMaps(player);

        ItemStack offHand = inv.getItemInOffHand();
        if (offHand != null && !offHand.getType().isAir()) {
            var leftover = inv.addItem(offHand);
            if (!leftover.isEmpty()) {
                player.sendMessage(Component.text("دست چپت پره و اینونتوری جا نداره! یه اسلات خالی کن.", NamedTextColor.RED));
                return;
            }
        }

        inv.setItemInOffHand(createMapItem());
        bigModeMap.put(player.getUniqueId(), false);
        playerScales.put(player.getUniqueId(), 1);
        player.sendMessage(Component.text("مینی‌مپ فعال شد. برای حالت بزرگ و دوردست‌ها بزن: /map big", NamedTextColor.GREEN));
    }

    public void toggleBigMap(Player player) {
        UUID uuid = player.getUniqueId();
        boolean isBig = bigModeMap.getOrDefault(uuid, false);

        if (isBig && hasLiveMap(player)) {
            switchToMiniMap(player);
            return;
        }

        PlayerInventory inv = player.getInventory();
        removeExistingMaps(player);

        ItemStack mainHand = inv.getItemInMainHand();
        if (mainHand != null && !mainHand.getType().isAir()) {
            var leftover = inv.addItem(mainHand);
            if (!leftover.isEmpty()) {
                player.sendMessage(Component.text("اینونتوری پره! حداقل ۱ اسلات خالی کن تا حالت بزرگ باز بشه.", NamedTextColor.RED));
                return;
            }
            inv.setItemInMainHand(null);
        }

        ItemStack offHand = inv.getItemInOffHand();
        if (offHand != null && !offHand.getType().isAir()) {
            var leftover = inv.addItem(offHand);
            if (!leftover.isEmpty()) {
                player.sendMessage(Component.text("برای نمایش تمام‌صفحه، دست چپ باید خالی باشه.", NamedTextColor.RED));
                return;
            }
            inv.setItemInOffHand(null);
        }

        inv.setItemInMainHand(createMapItem());
        bigModeMap.put(uuid, true);
        playerScales.put(uuid, 4);
        player.sendMessage(Component.text("حالت بزرگ فعال شد (زوم 4x). برای زوم بیشتر: /map zoom 8 | برگشت: /map big", NamedTextColor.AQUA));
    }

    public void disableMap(Player player) {
        removeExistingMaps(player);
        bigModeMap.remove(player.getUniqueId());
        player.sendMessage(Component.text("مینی‌مپ بسته شد.", NamedTextColor.GRAY));
    }

    public void updateActionBars() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerInventory inv = player.getInventory();
            if (!isLiveMap(inv.getItemInMainHand()) && !isLiveMap(inv.getItemInOffHand())) continue;

            Location loc = player.getLocation();
            StringBuilder msg = new StringBuilder();
            msg.append("X: ").append(loc.getBlockX())
               .append("  Y: ").append(loc.getBlockY())
               .append("  Z: ").append(loc.getBlockZ());

            var wps = waypointManager.getWaypointsForWorld(player.getUniqueId(), player.getWorld().getName());
            WaypointManager.Waypoint nearest = null;
            double bestDist = Double.MAX_VALUE;
            for (var wp : wps) {
                double d = Math.hypot(wp.x() - loc.getX(), wp.z() - loc.getZ());
                if (d < bestDist) {
                    bestDist = d;
                    nearest = wp;
                }
            }

            if (nearest != null) {
                msg.append("  |  ★ ").append(nearest.name()).append(": ").append((int) bestDist).append("m");
            }

            player.sendActionBar(Component.text(msg.toString(), NamedTextColor.AQUA));
        }
    }

    public void cleanupAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            removeExistingMaps(player);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if (isLiveMap(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
            disableMap(event.getPlayer());
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(this::isLiveMap);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        removeExistingMaps(event.getPlayer());
        bigModeMap.remove(event.getPlayer().getUniqueId());
    }
}
