package com.yourname.detector.modules;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class DeathStashScannerModule {
    public static void scan(Minecraft client) {
        if (client.level == null) return;
        for (Entity entity : client.level.entitiesForRendering()) {
            String className = entity.getClass().getSimpleName();
            if (className.contains("Zombie") || className.contains("Skeleton")) {
                if (entity instanceof Mob mob) {
                    ItemStack mainHand = mob.getItemBySlot(EquipmentSlot.MAINHAND);
                    ItemStack offHand = mob.getItemBySlot(EquipmentSlot.OFFHAND);
                    if ((!mainHand.isEmpty() && (mainHand.is(Items.DIAMOND_PICKAXE) || mainHand.is(Items.COOKED_BEEF) || mainHand.is(Items.TORCH)))
                        || (!offHand.isEmpty() && (offHand.is(Items.DIAMOND_PICKAXE) || offHand.is(Items.COOKED_BEEF) || offHand.is(Items.TORCH)))) {
                        entity.setGlowingTag(true);
                        System.out.println("[CroxyMod] Stash/Death detected! Mob holding item at " + entity.blockPosition());
                    }
                }
            }
        }
    }
}
