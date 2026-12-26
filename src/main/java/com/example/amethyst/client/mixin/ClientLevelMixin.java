package com.example.amethyst.client.mixin;

import com.example.amethyst.client.AmethystScannerClient;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
   @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
   private void amethyst$blockUpdated(BlockPos pos, BlockState before, BlockState after, int flags, CallbackInfo ci) {
      AmethystScannerClient.blockUpdated((ClientLevel)(Object)this, pos, before, after);
   }
}
