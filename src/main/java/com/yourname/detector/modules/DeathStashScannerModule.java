package com.yourname.detector.modules;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class DeathStashScannerModule {
    public static void scan(Minecraft client) {
        if (client.level == null) return;
        for (Entity entity : client.level.entitiesForRendering()) {
            if (entity instanceof Zombie || entity instanceof Skeleton) {
                for (ItemStack item : entity.getHandSlots()) {
                    if (!item.isEmpty() && (item.is(Items.DIAMOND_PICKAXE) || item.is(Items.COOKED_BEEF) || item.is(Items.TORCH))) {
                        entity.setGlowingTag(true);
                        System.out.println("[CroxyMod] Stash/Death detected! Mob holding item at " + entity.blockPosition());
                    }
                }
            }
        }
    }
}
