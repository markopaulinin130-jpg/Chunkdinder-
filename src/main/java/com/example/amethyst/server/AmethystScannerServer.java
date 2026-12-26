package com.example.amethyst.server;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

public final class AmethystScannerServer implements ModInitializer {
    @Override
    public void onInitialize() {
        UseItemCallback.EVENT.register((user, level, hand) -> {
            // Server side, sneaking, operators only.
            if (!(user instanceof ServerPlayer player) || !player.isShiftKeyDown()
                    || !player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
                return InteractionResult.PASS;
            }
            ChunkPos cp = player.chunkPosition();
            LevelChunk chunk = level.getChunk(cp.x(), cp.z());
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            BlockPos block = null;
            int buds = 0;
            // Geode centres stop at Y=30, but their tops can reach a bit higher.
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = -64; y <= 45; y++) {
                        pos.set(cp.x() * 16 + x, y, cp.z() * 16 + z);
                        BlockState state = chunk.getBlockState(pos);
                        if (state.is(Blocks.LARGE_AMETHYST_BUD) || state.is(Blocks.AMETHYST_CLUSTER)) {
                            if (buds++ == 0) {
                                player.sendSystemMessage(text("Grown amethyst at " + pos.toShortString(),
                                        ChatFormatting.LIGHT_PURPLE));
                            }
                        } else if (block == null && state.is(Blocks.AMETHYST_BLOCK)) {
                            block = pos.immutable();
                        }
                    }
                }
            }
            if (buds > 0) {
                player.sendSystemMessage(text("Large buds and clusters in chunk: " + buds, ChatFormatting.LIGHT_PURPLE));
            } else if (block != null) {
                player.sendSystemMessage(text("Geode blocks at " + block.toShortString() + ", no grown buds",
                        ChatFormatting.LIGHT_PURPLE));
            } else {
                player.sendOverlayMessage(text("No amethyst found in this chunk.", ChatFormatting.RED));
            }
            return InteractionResult.PASS;
        });
    }

    private static Component text(String message, ChatFormatting colour) {
        return Component.literal(message).withStyle(colour);
    }
}
