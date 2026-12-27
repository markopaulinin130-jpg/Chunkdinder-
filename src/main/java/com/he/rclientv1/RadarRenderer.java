package com.he.rclientv1;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;

/**
 * Renders particle tracers and boxes around tracked players.
 * Uses particle-based rendering since MC 26.3 removed the old rendering API.
 */
public class RadarRenderer {
    private static long lastRenderTick = 0;

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!RadarConfig.enabled || mc.player == null || mc.level == null) return;

            long now = System.currentTimeMillis();
            if (now - lastRenderTick < 500) return; // render every 500ms
            lastRenderTick = now;

            Collection<RadarTracker.Entry> targets = RclientMod.TRACKER.targets();
            if (targets.isEmpty()) return;

            double px = mc.player.getX();
            double py = mc.player.getY();
            double pz = mc.player.getZ();

            for (RadarTracker.Entry e : targets) {
                if (!RadarConfig.boxes) continue;
                double dist = e.distanceTo(px, py, pz);
                if (dist > RadarConfig.maxDistance) continue;

                // Spawn colored particles at target position
                // Red particles for players
                DustParticleOptions dust = new DustParticleOptions(0xFFFF3333, 1.5f);
                for (int i = 0; i < 3; i++) {
                    double oy = i * 0.7;
                    mc.level.addParticle(dust, e.x, e.y + oy, e.z, 0, 0, 0);
                }

                // Tracer particles along the line from player to target
                if (RadarConfig.tracers && dist < 128) {
                    DustParticleOptions tracerDust = new DustParticleOptions(0xFF55FFFF, 0.8f);
                    int steps = Math.min((int)(dist / 4), 20);
                    for (int s = 1; s <= steps; s++) {
                        double t = (double) s / (steps + 1);
                        double tx = px + (e.x - px) * t;
                        double ty = py + (e.y - py) * t;
                        double tz = pz + (e.z - pz) * t;
                        mc.level.addParticle(tracerDust, tx, ty, tz, 0, 0, 0);
                    }
                }
            }
        });
    }
}
