package com.he.rclientv1;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.player.Player;
import java.util.*;

public class RadarTracker {
    public static class Entry {
        public UUID uuid;
        public String name;
        public double x, y, z;
        public double lastX, lastY, lastZ;
        public long lastMoveMs;
        public long lastSeenMs;
        public boolean afk;

        public double distanceTo(double px, double py, double pz) {
            double dx = x - px, dy = y - py, dz = z - pz;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }

    private final Map<UUID, Entry> tracked = new HashMap<>();

    public void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return;
        long now = System.currentTimeMillis();

        Set<UUID> seen = new HashSet<>();
        for (Player p : level.players()) {
            if (p == mc.player) continue;
            seen.add(p.getUUID());
            Entry e = tracked.computeIfAbsent(p.getUUID(), k -> {
                Entry n = new Entry();
                n.uuid = p.getUUID();
                try {
                    n.name = p.getGameProfile().name();
                } catch (Exception ex) {
                    n.name = p.getName().getString();
                }
                n.lastX = p.getX(); n.lastY = p.getY(); n.lastZ = p.getZ();
                n.lastMoveMs = now;
                n.lastSeenMs = now;
                return n;
            });

            double dx = p.getX() - e.lastX;
            double dy = p.getY() - e.lastY;
            double dz = p.getZ() - e.lastZ;
            if (dx * dx + dy * dy + dz * dz > 0.0009) {
                e.lastMoveMs = now;
                e.lastX = p.getX(); e.lastY = p.getY(); e.lastZ = p.getZ();
            }
            e.x = p.getX(); e.y = p.getY(); e.z = p.getZ();
            e.lastSeenMs = now;
            e.afk = (now - e.lastMoveMs) > RadarConfig.afkMillis;
        }

        long cutoff = now - 600_000L;
        tracked.values().removeIf(e -> e.lastSeenMs < cutoff);
    }

    public Collection<Entry> targets() {
        List<Entry> out = new ArrayList<>();
        for (Entry e : tracked.values()) {
            if (e.y < RadarConfig.maxY) out.add(e);
        }
        out.sort(Comparator.comparingDouble(e -> e.y));
        return out;
    }

    public boolean isTarget(Player p) {
        if (!RadarConfig.enabled) return false;
        Entry e = tracked.get(p.getUUID());
        return e != null && e.y < RadarConfig.maxY;
    }
}
