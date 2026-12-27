package com.he.rclientv1;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import java.util.*;

public class DeepslateScanner {
    public static class Candidate {
        public ChunkPos pos;
        public int score;
        public BlockPos samplePos;
        public long lastScanMs;
    }

    private static final Set<Block> INTERESTING = new HashSet<>(Arrays.asList(
            Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.BARREL,
            Blocks.SHULKER_BOX, Blocks.WHITE_SHULKER_BOX, Blocks.RED_SHULKER_BOX, Blocks.BLACK_SHULKER_BOX,
            Blocks.HOPPER, Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER,
            Blocks.CRAFTING_TABLE, Blocks.ENCHANTING_TABLE, Blocks.ANVIL,
            Blocks.SPAWNER, Blocks.NETHER_PORTAL,
            Blocks.TORCH, Blocks.WALL_TORCH, Blocks.REDSTONE_TORCH, Blocks.REDSTONE_WALL_TORCH,
            Blocks.REPEATER, Blocks.COMPARATOR, Blocks.OBSERVER,
            Blocks.PISTON, Blocks.STICKY_PISTON, Blocks.LEVER,
            Blocks.WHITE_BED, Blocks.RED_BED, Blocks.BLACK_BED,
            Blocks.OAK_DOOR, Blocks.IRON_DOOR
    ));

    private final Map<Long, Candidate> candidates = new HashMap<>();
    private final Deque<ChunkPos> queue = new ArrayDeque<>();

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    public void tick(Minecraft mc) {
        if (!RadarConfig.enabled || !RadarConfig.scanDeepslate) return;
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return;

        if (queue.isEmpty()) enqueueAround(mc);

        int budget = RadarConfig.scanChunksPerTick;
        while (budget-- > 0 && !queue.isEmpty()) {
            scanChunk(level, queue.poll());
        }
    }

    private void enqueueAround(Minecraft mc) {
        ChunkPos center = mc.player.chunkPosition();
        int r = RadarConfig.scanRadiusChunks;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                ChunkPos cp = new ChunkPos(center.x() + dx, center.z() + dz);
                long key = chunkKey(cp.x(), cp.z());
                if (!candidates.containsKey(key)) queue.add(cp);
            }
        }
    }

    private void scanChunk(ClientLevel level, ChunkPos cp) {
        var chunk = level.getChunk(cp.x(), cp.z());
        if (chunk == null) return;

        int score = 0;
        BlockPos sample = null;
        // Scan from y=-64 to y=0 (sections -4 to -1 in overworld)
        for (int sectionIdx = 0; sectionIdx < chunk.getSections().length; sectionIdx++) {
            int sectionY = sectionIdx + (-4); // overworld min section = -4
            int baseY = sectionY * 16;
            if (baseY >= 0) break; // only scan below y=0

            LevelChunkSection section = chunk.getSections()[sectionIdx];
            if (section == null || section.hasOnlyAir()) continue;

            for (int ly = 0; ly < 16; ly++) {
                int worldY = baseY + ly;
                if (worldY >= 0) break;
                for (int lx = 0; lx < 16; lx++) {
                    for (int lz = 0; lz < 16; lz++) {
                        Block b = section.getBlockState(lx, ly, lz).getBlock();
                        if (INTERESTING.contains(b)) {
                            score++;
                            if (sample == null) {
                                sample = new BlockPos(cp.getMinBlockX() + lx, worldY, cp.getMinBlockZ() + lz);
                            }
                        }
                    }
                }
            }
        }

        long key = chunkKey(cp.x(), cp.z());
        if (score >= RadarConfig.activityThreshold && sample != null) {
            Candidate c = new Candidate();
            c.pos = cp; c.score = score; c.samplePos = sample; c.lastScanMs = System.currentTimeMillis();
            candidates.put(key, c);
        } else {
            candidates.remove(key);
        }
    }

    public List<Candidate> topCandidates() {
        List<Candidate> list = new ArrayList<>(candidates.values());
        list.sort((a, b) -> Integer.compare(b.score, a.score));
        return list;
    }
}
