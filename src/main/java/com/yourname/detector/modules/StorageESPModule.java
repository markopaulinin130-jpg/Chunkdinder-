package com.yourname.detector.modules;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;

public class StorageESPModule {
    public static void scan(Minecraft client) {
        if (client.level == null) return;
        for (Entity entity : client.level.entitiesForRendering()) {
            if (entity instanceof ItemFrame || entity instanceof ArmorStand) {
                entity.setGlowingTag(true);
            }
            // Also check by class name for GlowItemFrame which may not exist in MC 26.3
            String className = entity.getClass().getSimpleName();
            if (className.contains("GlowItemFrame")) {
                entity.setGlowingTag(true);
            }
        }
    }
}
