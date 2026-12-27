package com.he.rclientv1.mixin;

import com.he.rclientv1.RclientMod;
import com.he.rclientv1.RadarConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
public class EntityRenderDispatcherMixin {
    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void rclientv1_disableDepth(Entity entity, double x, double y, double z,
                                        float tickDelta, CallbackInfo ci) {
        if (!RadarConfig.enabled) return;
        if (entity instanceof Player pe && RclientMod.TRACKER.isTarget(pe)) {
            RenderSystem.disableDepthTest();
        }
    }

    @Inject(method = "render", at = @At("TAIL"), require = 0)
    private void rclientv1_restoreDepth(Entity entity, double x, double y, double z,
                                        float tickDelta, CallbackInfo ci) {
        if (RadarConfig.enabled && entity instanceof Player pe && RclientMod.TRACKER.isTarget(pe)) {
            RenderSystem.enableDepthTest();
        }
    }
}
