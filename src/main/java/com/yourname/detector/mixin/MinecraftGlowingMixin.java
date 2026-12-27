package com.yourname.detector.mixin;

import com.yourname.detector.CroxyMod;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public class MinecraftGlowingMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true, require = 0)
    private void croxy$glowPlayers(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (CroxyMod.liveTrackerActive && entity instanceof Player) {
            Minecraft client = (Minecraft) (Object) this;
            if (client.player != null && !entity.getUUID().equals(client.player.getUUID())) {
                cir.setReturnValue(true);
            }
        }
    }
}
