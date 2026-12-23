package chunkfinder;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.DrawStyle;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.debug.gizmo.GizmoDrawing;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Highlights the crystals of large geodes, colored by the light level at each one.
 * Geodes are found from amethyst blocks in loaded chunks, never inferred from light.
 */
public class LightDebug {
    private static final int CHUNKS_PER_TICK = 6;
    private static final int RESCAN_TICKS = 20 * 60;
    private static final int GROUP_TICKS = 40;
    private static final int MAX_HIGHLIGHTS = 800;
    private static final int BEAM_ABOVE_SURFACE = 24;

    private record Scan(long[] blocks, int tick) {}
    private record Crystal(BlockPos pos, int light, double distance) {}
    private record Beam(int x, int z, int top) {}

    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final Config config;
    private final Long2ObjectOpenHashMap<Scan> scans = new Long2ObjectOpenHashMap<>();
    private final ArrayDeque<ChunkPos> queue = new ArrayDeque<>();
    private List<Crystal> crystals = List.of();
    private List<Beam> beams = List.of();
    private int brightest = 1;
    private ClientWorld lastWorld;
    private int ticks;

    public LightDebug(Config config) {
        this.config = config;
    }

    public int geodeCount() {
        return beams.size();
    }

    private void reset() {
        scans.clear();
        queue.clear();
        crystals = List.of();
        beams = List.of();
    }

    public void tick() {
        if (mc.world != lastWorld) {
            reset();
            lastWorld = mc.world;
        }
        if (!config.lightDebug || mc.world == null || mc.player == null) return;

        ticks++;
        ChunkPos center = mc.player.getChunkPos();
        if (ticks % 20 == 0) refillQueue(center);
        if (ticks % GROUP_TICKS == 0) findGeodes();

        for (int scanned = 0; scanned < CHUNKS_PER_TICK && !queue.isEmpty(); ) {
            ChunkPos pos = queue.poll();
            WorldChunk chunk = mc.world.getChunkManager().getWorldChunk(pos.x, pos.z);
            if (chunk == null) continue;
            scans.put(pos.toLong(), new Scan(scan(chunk), ticks));
            scanned++;
        }
    }

    private void refillQueue(ChunkPos center) {
        int radius = config.lightRadius;
        scans.keySet().removeIf((long key) -> Math.abs(ChunkPos.getPackedX(key) - center.x) > radius
            || Math.abs(ChunkPos.getPackedZ(key) - center.z) > radius);

        List<ChunkPos> pending = new ArrayList<>();
        for (int x = center.x - radius; x <= center.x + radius; x++) {
            for (int z = center.z - radius; z <= center.z + radius; z++) {
                Scan old = scans.get(ChunkPos.toLong(x, z));
                if (old == null || ticks - old.tick() >= RESCAN_TICKS) pending.add(new ChunkPos(x, z));
            }
        }
        pending.sort(Comparator.comparingInt(p -> {
            int dx = p.x - center.x;
            int dz = p.z - center.z;
            return dx * dx + dz * dz;
        }));
        queue.clear();
        queue.addAll(pending);
    }

    private static boolean isCrystal(Block block) {
        return block == Blocks.SMALL_AMETHYST_BUD
            || block == Blocks.MEDIUM_AMETHYST_BUD
            || block == Blocks.LARGE_AMETHYST_BUD
            || block == Blocks.AMETHYST_CLUSTER;
    }

    private static boolean isGeodeBlock(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.AMETHYST_BLOCK || block == Blocks.BUDDING_AMETHYST || isCrystal(block);
    }

    private static long[] scan(WorldChunk chunk) {
        LongArrayList found = new LongArrayList();
        ChunkSection[] sections = chunk.getSectionArray();
        int startX = chunk.getPos().getStartX();
        int startZ = chunk.getPos().getStartZ();

        for (int i = 0; i < sections.length; i++) {
            ChunkSection section = sections[i];
            if (section == null || section.isEmpty() || !section.hasAny(LightDebug::isGeodeBlock)) continue;
            int baseY = chunk.getBottomY() + i * 16;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (isGeodeBlock(section.getBlockState(x, y, z))) {
                            found.add(BlockPos.asLong(startX + x, baseY + y, startZ + z));
                        }
                    }
                }
            }
        }
        return found.toLongArray();
    }

    /** Joins touching amethyst into geodes, across chunk borders, and keeps the large ones. */
    private void findGeodes() {
        LongOpenHashSet remaining = new LongOpenHashSet();
        for (Scan scan : scans.values()) {
            for (long pos : scan.blocks()) remaining.add(pos);
        }

        List<Crystal> foundCrystals = new ArrayList<>();
        List<Beam> foundBeams = new ArrayList<>();
        LongArrayList geode = new LongArrayList();

        while (!remaining.isEmpty()) {
            geode.clear();
            long first = remaining.iterator().nextLong();
            remaining.remove(first);
            geode.add(first);
            long sumX = 0;
            long sumZ = 0;

            // The list doubles as the flood-fill queue.
            for (int i = 0; i < geode.size(); i++) {
                long current = geode.getLong(i);
                int x = BlockPos.unpackLongX(current);
                int y = BlockPos.unpackLongY(current);
                int z = BlockPos.unpackLongZ(current);
                sumX += x;
                sumZ += z;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            long next = BlockPos.asLong(x + dx, y + dy, z + dz);
                            if (remaining.remove(next)) geode.add(next);
                        }
                    }
                }
            }
            if (geode.size() < config.geodeSize) continue;

            int lit = collectCrystals(geode, foundCrystals);
            if (lit == 0) continue;
            int beamX = (int) Math.floorDiv(sumX, (long) geode.size());
            int beamZ = (int) Math.floorDiv(sumZ, (long) geode.size());
            int surface = mc.world.getTopY(Heightmap.Type.WORLD_SURFACE, beamX, beamZ);
            foundBeams.add(new Beam(beamX, beamZ, Math.max(0, surface) + BEAM_ABOVE_SURFACE));
        }

        foundCrystals.sort(Comparator.comparingDouble(Crystal::distance));
        crystals = foundCrystals.size() > MAX_HIGHLIGHTS
            ? new ArrayList<>(foundCrystals.subList(0, MAX_HIGHLIGHTS)) : foundCrystals;
        beams = foundBeams;
        brightest = crystals.stream().mapToInt(Crystal::light).max().orElse(1);
    }

    private int collectCrystals(LongArrayList geode, List<Crystal> out) {
        LongOpenHashSet lit = new LongOpenHashSet();
        for (int i = 0; i < geode.size(); i++) {
            BlockPos pos = BlockPos.fromLong(geode.getLong(i));
            if (isCrystal(mc.world.getBlockState(pos).getBlock())
                && mc.world.getLightLevel(LightType.BLOCK, pos) >= config.minLight) lit.add(pos.asLong());
        }

        int added = 0;
        for (long packed : lit) {
            if (config.denoise && !hasNeighbor(lit, packed)) continue;
            BlockPos pos = BlockPos.fromLong(packed);
            double distance = pos.getSquaredDistance(mc.player.getX(), mc.player.getY(), mc.player.getZ());
            out.add(new Crystal(pos, mc.world.getLightLevel(LightType.BLOCK, pos), distance));
            added++;
        }
        return added;
    }

    /** Denoise: a crystal needs another one within two blocks. */
    private static boolean hasNeighbor(LongOpenHashSet lit, long packed) {
        int x = BlockPos.unpackLongX(packed);
        int y = BlockPos.unpackLongY(packed);
        int z = BlockPos.unpackLongZ(packed);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if ((dx | dy | dz) != 0 && lit.contains(BlockPos.asLong(x + dx, y + dy, z + dz))) return true;
                }
            }
        }
        return false;
    }

    /** Dim crystals are dark, the brightest one in range gets the full color. */
    private int grade(int light) {
        float amount = MathHelper.clamp((float) light / Math.max(1, brightest), 0f, 1f);
        return MathHelper.hsvToRgb((config.lightHue % 360) / 360f, 1f - 0.35f * amount, 0.3f + 0.7f * amount) & 0xFFFFFF;
    }

    public void render() {
        if (!config.lightDebug || mc.world == null) return;

        for (Crystal crystal : crystals) {
            int rgb = grade(crystal.light());
            GizmoDrawing.box(new Box(crystal.pos()),
                DrawStyle.filledAndStroked(0xFF000000 | rgb, 1.5f, 0x50000000 | rgb)).ignoreOcclusion();
        }
        int rgb = grade(brightest);
        for (Beam beam : beams) {
            GizmoDrawing.box(new Box(beam.x() + 0.25, 0, beam.z() + 0.25, beam.x() + 0.75, beam.top(), beam.z() + 0.75),
                DrawStyle.filled(0x70000000 | rgb)).ignoreOcclusion();
        }
    }
}
