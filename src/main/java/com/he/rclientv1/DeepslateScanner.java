package com.he.rclientv1;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunkSection;
import java.util.*;

public class DeepslateScanner {
    public static class Candidate {
        public ChunkPos pos;
        public int score;
        public BlockPos samplePos;
        public long lastScanMs;
    }

    private static final Set<String> INTERESTING_NAMES = new HashSet<>(Arrays.asList(
            "chest", "trapped_chest", "barrel",
            "shulker_box", "white_shulker_box", "red_shulker_box", "black_shulker_box",
            "orange_shulker_box", "yellow_shulker_box", "lime_shulker_box",
            "green_shulker_box", "cyan_shulker_box", "blue_shulker_box",
            "purple_shulker_box", "magenta_shulker_box", "pink_shulker_box",
            "light_blue_shulker_box", "light_gray_shulker_box", "gray_shulker_box", "brown_shulker_box",
            "hopper", "furnace", "blast_furnace", "smoker",
            "crafting_table", "enchanting_table", "anvil",
            "spawner", "nether_portal",
            "torch", "wall_torch", "redstone_torch", "redstone_wall_torch",
            "repeater", "comparator", "observer",
            "piston", "sticky_piston", "lever",
            "white_bed", "red_bed", "black_bed",
            "oak_door", "iron_door"
    ));

    private final Map<Long, Candidate> candidates = new HashMap<>();
    private final Deque<ChunkPos> queue = new ArrayDeque<>();

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    private static boolean isInteresting(Block block) {
        try {
            String name = BuiltInRegistries.BLOCK.getKey(block).getPath();
            return INTERESTING_NAMES.contains(name);
        } catch (Exception e) {
            return false;
        }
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
        LevelChunkSection[] sections = chunk.getSections();

        // Scan from y=-64 to y=0 (sections 0 to 3 for overworld, min section = -4)
        for (int sectionIdx = 0; sectionIdx < sections.length; sectionIdx++) {
            int sectionY = sectionIdx + (-4); // overworld min section = -4
            int baseY = sectionY * 16;
            if (baseY >= 0) break; // only scan below y=0

            LevelChunkSection section = sections[sectionIdx];
            if (section == null || section.hasOnlyAir()) continue;

            for (int ly = 0; ly < 16; ly++) {
                int worldY = baseY + ly;
                if (worldY >= 0) break;
                for (int lx = 0; lx < 16; lx++) {
                    for (int lz = 0; lz < 16; lz++) {
                        Block b = section.getBlockState(lx, ly, lz).getBlock();
                        if (isInteresting(b)) {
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
