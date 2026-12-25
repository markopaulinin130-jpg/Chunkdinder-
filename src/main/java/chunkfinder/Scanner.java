package chunkfinder;

import net.minecraft.client.MinecraftClient;
import net.minecraft.block.BambooBlock;
import net.minecraft.block.BeehiveBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CocoaBlock;
import net.minecraft.block.KelpBlock;
import net.minecraft.block.VineBlock;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.text.Text;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Scores chunks by how much older, or more tampered with, they look than fresh
 * world generation. Only reads blocks the server has already sent.
 */
public class Scanner {
    /** Scanning stops for the tick after this long, so slow phones scan slower instead of stuttering. */
    private static final long SCAN_BUDGET_NANOS = 2_000_000;
    private static final int OWN_GROWTH_SECONDS = 600;
    private static final int RESCAN_TICKS = 20 * 30;

    public record Hit(int chunkX, int chunkZ, String reasons, int strength) {}
    private record Result(double score, String reasons, int tick) {}

    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final Config config;
    private final Map<Long, Result> results = new HashMap<>();
    private final Set<Long> announced = new HashSet<>();
    private final ArrayDeque<ChunkPos> queue = new ArrayDeque<>();
    private final Map<Long, Integer> secondsNear = new HashMap<>();
    private final Set<Long> ignored = new HashSet<>();
    private List<Hit> hits = List.of();
    private ClientWorld lastWorld;
    private int ticks;

    public Scanner(Config config) {
        this.config = config;
    }

    /** Flagged chunks, nearest first. Refreshed once a second. */
    public List<Hit> hits() {
        return hits;
    }

    public void reset() {
        results.clear();
        announced.clear();
        queue.clear();
        hits = List.of();
    }

    /** Hides the nearest flagged chunk until you change world. Returns it, or null if there is none. */
    public Hit ignoreNearest() {
        if (hits.isEmpty()) return null;
        Hit hit = hits.getFirst();
        ignored.add(ChunkPos.toLong(hit.chunkX(), hit.chunkZ()));
        hits = List.copyOf(hits.subList(1, hits.size()));
        return hit;
    }

    public void clearIgnored() {
        ignored.clear();
    }

    /** Plants also grow because of you. After ten minutes nearby, the first score is kept. */
    private boolean isOwnGrowth(long key) {
        return config.skipOwnGrowth && secondsNear.getOrDefault(key, 0) >= OWN_GROWTH_SECONDS;
    }

    private void countPresence(ChunkPos center) {
        int distance = config.simulationDistance;
        for (int x = center.x - distance; x <= center.x + distance; x++) {
            for (int z = center.z - distance; z <= center.z + distance; z++) {
                secondsNear.merge(ChunkPos.toLong(x, z), 1, Integer::sum);
            }
        }
    }

    public void tick() {
        if (mc.world != lastWorld) {
            reset();
            secondsNear.clear();
            ignored.clear();
            lastWorld = mc.world;
        }
        if (!config.enabled || mc.world == null || mc.player == null) return;

        ticks++;
        ChunkPos center = mc.player.getChunkPos();

        if (ticks % 20 == 0) {
            countPresence(center);
            results.keySet().removeIf(key -> !isOwnGrowth(key)
                && !inRange(ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key), center));
            refillQueue(center);
            updateHits(center);
        }

        long start = System.nanoTime();
        while (!queue.isEmpty() && System.nanoTime() - start < SCAN_BUDGET_NANOS) {
            ChunkPos pos = queue.poll();
            WorldChunk chunk = mc.world.getChunkManager().getWorldChunk(pos.x, pos.z);
            if (chunk == null || !inRange(pos.x, pos.z, center)) continue;

            results.put(pos.toLong(), scan(chunk));
        }
    }

    private void updateHits(ChunkPos center) {
        double required = 11 - config.sensitivity;
        if (config.smartAdjustment) {
            required += results.values().stream().mapToDouble(Result::score).average().orElse(0);
        }

        List<Hit> found = new ArrayList<>();
        for (Map.Entry<Long, Result> entry : results.entrySet()) {
            Result result = entry.getValue();
            int chunkX = ChunkPos.getPackedX(entry.getKey());
            int chunkZ = ChunkPos.getPackedZ(entry.getKey());
            if (result.score() < required || ignored.contains(entry.getKey()) || !inRange(chunkX, chunkZ, center)) continue;

            Hit hit = new Hit(chunkX, chunkZ, result.reasons(),
                (int) Math.min(100, Math.round(50 * result.score() / required)));
            found.add(hit);
            if (config.notify && announced.add(entry.getKey())) {
                mc.player.sendMessage(Text.literal("[ChunkFinder] X " + (hit.chunkX() * 16 + 8)
                    + ", Z " + (hit.chunkZ() * 16 + 8) + " (" + hit.strength() + "%): " + hit.reasons()), false);
            }
        }

        found.sort(Comparator.comparingInt(hit -> {
            int dx = hit.chunkX() - center.x;
            int dz = hit.chunkZ() - center.z;
            return dx * dx + dz * dz;
        }));
        hits = found;
    }

    private boolean inRange(int x, int z, ChunkPos center) {
        int distance = config.simulationDistance;
        return Math.abs(x - center.x) <= distance && Math.abs(z - center.z) <= distance;
    }

    /** Queues new or stale chunks, nearest first. */
    private void refillQueue(ChunkPos center) {
        List<ChunkPos> pending = new ArrayList<>();
        int distance = config.simulationDistance;

        for (int x = center.x - distance; x <= center.x + distance; x++) {
            for (int z = center.z - distance; z <= center.z + distance; z++) {
                Result old = results.get(ChunkPos.toLong(x, z));
                if (old == null || (ticks - old.tick() >= RESCAN_TICKS && !isOwnGrowth(ChunkPos.toLong(x, z)))) pending.add(new ChunkPos(x, z));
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

    // Scanning

    private boolean isTarget(BlockState state) {
        Block block = state.getBlock();
        return (config.kelp && block == Blocks.KELP)
            || (config.caveVines && block == Blocks.CAVE_VINES)
            || (config.vines && block == Blocks.VINE)
            || (config.amethyst && isAmethystGrowth(block))
            || (config.bamboo && block == Blocks.BAMBOO)
            || (config.cocoa && block == Blocks.COCOA)
            || (config.beeNest && block == Blocks.BEE_NEST)
            || (config.rotatedDeepslate && isRotatedDeepslate(state));
    }

    private static boolean isAmethystGrowth(Block block) {
        return block == Blocks.SMALL_AMETHYST_BUD
            || block == Blocks.MEDIUM_AMETHYST_BUD
            || block == Blocks.LARGE_AMETHYST_BUD
            || block == Blocks.AMETHYST_CLUSTER;
    }

    private static boolean isRotatedDeepslate(BlockState state) {
        return state.isOf(Blocks.DEEPSLATE) && state.get(Properties.AXIS) != Direction.Axis.Y;
    }

    private Result scan(WorldChunk chunk) {
        int kelpTips = 0, kelpMature = 0, longCaveVines = 0, longVines = 0;
        int buds = 0, clusters = 0, editedBamboo = 0, pods = 0, ripePods = 0;
        int fullNests = 0, rotated = 0;

        ChunkSection[] sections = chunk.getSectionArray();
        int startX = chunk.getPos().getStartX();
        int startZ = chunk.getPos().getStartZ();
        BlockPos.Mutable pos = new BlockPos.Mutable();

        for (int i = 0; i < sections.length; i++) {
            ChunkSection section = sections[i];
            // The palette check skips sections that contain nothing of interest.
            if (section == null || section.isEmpty() || !section.hasAny(this::isTarget)) continue;
            int baseY = chunk.getBottomY() + i * 16;

            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        if (!isTarget(state)) continue;

                        Block block = state.getBlock();
                        pos.set(startX + x, baseY + y, startZ + z);

                        if (block == Blocks.KELP) {
                            // Generated tips start at age 20-23 and only reach 25 by growing.
                            kelpTips++;
                            if (state.get(KelpBlock.AGE) == 25) kelpMature++;
                        } else if (block == Blocks.CAVE_VINES) {
                            if (caveVineLength(chunk, pos) > 20) longCaveVines++;
                        } else if (block == Blocks.VINE) {
                            if (isHangingVineTop(chunk, pos) && hangingLength(chunk, pos) >= 8) longVines++;
                        } else if (isAmethystGrowth(block)) {
                            buds++;
                            if (block == Blocks.AMETHYST_CLUSTER) clusters++;
                        } else if (block == Blocks.BAMBOO) {
                            // Generated stalks end in a stage 1 block; cut or planted ones do not.
                            boolean tip = !chunk.getBlockState(pos.up()).isOf(Blocks.BAMBOO);
                            if (tip && state.get(BambooBlock.STAGE) == 0) editedBamboo++;
                        } else if (block == Blocks.COCOA) {
                            pods++;
                            if (state.get(CocoaBlock.AGE) == 2) ripePods++;
                        } else if (block == Blocks.BEE_NEST) {
                            if (state.get(BeehiveBlock.HONEY_LEVEL) == 5) fullNests++;
                        } else {
                            rotated++;
                        }
                    }
                }
            }
        }

        double score = 0;
        List<String> reasons = new ArrayList<>();

        if (kelpMature >= 4 && ratio(kelpMature, kelpTips) >= 0.25) {
            score += 2 + 8 * ratio(kelpMature, kelpTips);
            reasons.add("grown kelp " + kelpMature + "/" + kelpTips);
        }
        if (longCaveVines > 0) {
            score += Math.min(8, longCaveVines * 3);
            reasons.add("long cave vines x" + longCaveVines);
        }
        if (longVines > 0) {
            score += Math.min(6, longVines);
            reasons.add("long vines x" + longVines);
        }
        // Fresh geodes hold an even mix of growth stages, so clusters are about 25%.
        if (buds >= 8 && ratio(clusters, buds) >= 0.6) {
            score += 3 + 7 * (ratio(clusters, buds) - 0.6) / 0.4;
            reasons.add("grown amethyst " + clusters + "/" + buds);
        }
        if (editedBamboo > 0) {
            score += Math.min(8, editedBamboo * 2);
            reasons.add("cut or planted bamboo x" + editedBamboo);
        }
        if (pods >= 4 && ratio(ripePods, pods) >= 0.9) {
            score += 4;
            reasons.add("ripe cocoa " + ripePods + "/" + pods);
        }
        if (fullNests > 0) {
            score += Math.min(8, fullNests * 5);
            reasons.add("full bee nest x" + fullNests);
        }
        if (rotated > 0) {
            score += Math.min(10, rotated * 3);
            reasons.add("rotated deepslate x" + rotated);
        }

        return new Result(score, String.join(", ", reasons), ticks);
    }

    private static double ratio(int part, int total) {
        return total == 0 ? 0 : (double) part / total;
    }

    private static int caveVineLength(WorldChunk chunk, BlockPos tip) {
        int length = 1;
        while (length < 64 && chunk.getBlockState(tip.up(length)).isOf(Blocks.CAVE_VINES_PLANT)) length++;
        return length;
    }

    private boolean isHangingVineTop(WorldChunk chunk, BlockPos pos) {
        return isHangingVine(chunk, pos) && !isHangingVine(chunk, pos.up());
    }

    private int hangingLength(WorldChunk chunk, BlockPos top) {
        int length = 1;
        while (length < 64 && isHangingVine(chunk, top.down(length))) length++;
        return length;
    }

    /** True when no side of the vine touches a block, which rules out vines on tree trunks. */
    private boolean isHangingVine(WorldChunk chunk, BlockPos pos) {
        BlockState state = chunk.getBlockState(pos);
        if (!state.isOf(Blocks.VINE)) return false;

        for (Direction direction : Direction.Type.HORIZONTAL) {
            if (!state.get(VineBlock.getFacingProperty(direction))) continue;
            BlockState neighbor = mc.world.getBlockState(pos.offset(direction));
            // Void air means the neighboring chunk is not loaded, so assume support.
            if (neighbor.isOf(Blocks.VOID_AIR)) return false;
            if (!neighbor.isAir() && !neighbor.isOf(Blocks.VINE)) return false;
        }
        return true;
    }
}
