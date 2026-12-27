package com.he.rclientv1.mixin;

import com.he.rclientv1.RadarConfig;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
public class BrandSpoofMixin {
    @Shadow @Final protected Connection connection;

    @Inject(method = "send", at = @At("HEAD"), cancellable = true, require = 0)
    private void rclientv1_stealth(Packet<?> packet, CallbackInfo ci) {
        if (!RadarConfig.spoofBrand) return;
        try {
            // Block non-minecraft custom payload packets to hide mod presence
            String className = packet.getClass().getSimpleName();
            if (className.contains("CustomPayload") || className.contains("Brand")) {
                // Check if it's a brand packet and replace with vanilla
                String packetStr = packet.toString();
                if (packetStr.contains("brand") || packetStr.contains("Brand")) {
                    // Try to send vanilla brand via reflection
                    try {
                        Class<?> brandClass = Class.forName("net.minecraft.network.protocol.common.custom.BrandPayload");
                        Object vanillaBrand = brandClass.getConstructor(String.class).newInstance("vanilla");
                        Class<?> packetClass = Class.forName("net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket");
                        Object vanillaPacket = packetClass.getConstructors()[0].newInstance(vanillaBrand);
                        connection.send((Packet<?>) vanillaPacket);
                        ci.cancel();
                    } catch (Exception e) {
                        // If reflection fails, just block the packet
                        ci.cancel();
                    }
                    return;
                }
                // Block non-minecraft channel packets
                if (!packetStr.contains("minecraft:")) {
                    ci.cancel();
                }
            }
        } catch (Exception ignored) {}
    }
}
