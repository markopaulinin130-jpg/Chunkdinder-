package com.yourname.detector.modules;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.Mob;

import java.util.HashMap;
import java.util.Map;

public class ProbabilityHeatmapModule {
    private static KeyMapping toggleKey;
    private static boolean moduleActive = false;

    private static final int GRID_SIZE = 16;
    private static final Map<BlockPos, Double> heatMapGrid = new HashMap<>();
    private static final Map<BlockPos, Long> lastActivityTimestamp = new HashMap<>();

    public static void register(String modId) {
        KeyMapping.Category category = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath(modId, "player_detector")
        );

        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.croxy.heatmap", InputConstants.Type.KEYBOARD, InputConstants.KEY_V, category));

        ClientTickEvents.END_CLIENT_TICK.register(ProbabilityHeatmapModule::onClientTick);
    }

    public static boolean isActive() {
        return moduleActive;
    }

    private static void onClientTick(Minecraft client) {
        while (toggleKey.consumeClick()) {
            moduleActive = !moduleActive;
            if (client.player != null) {
                client.player.sendSystemMessage(Component.literal("§c[Croxy Heatmap] §fModule: " + (moduleActive ? "§aON" : "§cOFF")));
            }
        }

        if (!moduleActive || client.level == null || client.player == null) return;

        collectAndAnalyzeData(client.level);
    }

    private static void collectAndAnalyzeData(ClientLevel level) {
        heatMapGrid.clear();
        long currentTime = level.getGameTime();

        for (Entity e : level.entitiesForRendering()) {
            BlockPos pos = e.blockPosition();
            BlockPos cellKey = new BlockPos(
                Math.floorDiv(pos.getX(), GRID_SIZE) * GRID_SIZE,
                0,
                Math.floorDiv(pos.getZ(), GRID_SIZE) * GRID_SIZE
            );

            double weight = 1.0;
            if (e instanceof ItemEntity) {
                weight = 2.5;
            } else if (e instanceof Mob) {
                weight = 1.5;
            }

            heatMapGrid.merge(cellKey, weight, Double::sum);
            lastActivityTimestamp.put(cellKey, currentTime);
        }

        BlockPos bestCell = null;
        double maxScore = 0.0;
        for (Map.Entry<BlockPos, Double> entry : heatMapGrid.entrySet()) {
            if (entry.getValue() > maxScore) {
                maxScore = entry.getValue();
                bestCell = entry.getKey();
            }
        }

        if (bestCell != null && maxScore > 10.0) {
            long lastSeenTick = lastActivityTimestamp.getOrDefault(bestCell, currentTime);
            long ticksAgo = currentTime - lastSeenTick;
            double estimatedSecondsAgo = ticksAgo / 20.0;

            System.out.printf("[Croxy Heatmap] Peak Hotspot at X:%d Z:%d | Score: %.1f | Last Activity: ~%.1fs ago%n",
                bestCell.getX(), bestCell.getZ(), maxScore, estimatedSecondsAgo);
        }
    }
}
