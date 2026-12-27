package com.yourname.detector.modules;

import net.minecraft.core.BlockPos;

public class ChestESPModule {
    public static void onChestAnimation(BlockPos pos, int actionId) {
        if (actionId == 1) {
            System.out.println("[CroxyMod] Chest animation detected at: " + pos.toShortString());
        }
    }
}
