package com.yourname.detector.mixin;

import com.yourname.detector.modules.ChestESPModule;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class ClientPacketListenerMixin {
    @Inject(method = "handleBlockEvent", at = @At("HEAD"), require = 0)
    public void onBlockEvent(ClientboundBlockEventPacket packet, CallbackInfo ci) {
        try {
            ChestESPModule.onChestAnimation(packet.getPos(), packet.getB0());
        } catch (Exception ignored) {}
    }
}
