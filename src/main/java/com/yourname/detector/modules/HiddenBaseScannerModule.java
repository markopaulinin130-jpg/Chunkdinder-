package com.yourname.detector.modules;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

public class HiddenBaseScannerModule {
    public static void scan(Minecraft client, LevelChunk chunk) {
        if (client.level == null) return;
        int baseX = chunk.getPos().x() * 16;
        int baseZ = chunk.getPos().z() * 16;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = -64; y < 60; y++) {
                    BlockPos pos = new BlockPos(baseX + x, y, baseZ + z);
                    BlockState state = chunk.getBlockState(pos);
                    if (!state.isAir()) {
                        int blockLight = client.level.getBrightness(LightLayer.BLOCK, pos);
                        if (blockLight > 0) {
                            System.out.println("[CroxyMod] Light desync detected! Hidden base at: " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " (Light: " + blockLight + ")");
                        }
                    }
                }
            }
        }
    }
}
