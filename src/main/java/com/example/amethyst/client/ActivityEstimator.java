package com.example.amethyst.client;

import com.mojang.blaze3d.platform.InputConstants.Type;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** Estimates activity from surface clues, ignoring ticks the local player could have caused. */
public final class ActivityEstimator implements ClientModInitializer {
    private static final double MINUTES_PER_STAGE = 3.4; // wheat, ideal farm, random tick speed 3

    private static final class Info {
        final LevelChunk chunk;
        int age;                 // seconds since load
        int mobs, babies, crops;
        double cropStage;        // average, 0..7
        boolean touched;         // inside our own simulation range at some point
        int outside;             // seconds in a row outside our range
        long first, last;        // evidence of someone else, ms
        int events;
        Map<BlockPos, BlockState> surface = new HashMap<>();
        Info(LevelChunk chunk) { this.chunk = chunk; }
    }

    private final Map<Long, Info> chunks = new HashMap<>();
    // Kept after chunks unload, so moving around adds to the picture.
    private final Map<Long, Long> sources = new HashMap<>();
    private final Set<String> visited = new HashSet<>();
    private final Set<Integer> eating = new HashSet<>();
    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("activity_visited.txt");
    private static final GizmoStyle BLUE_BOX = GizmoStyle.strokeAndFill(0xFF2080FF, 3.0F, 0x302080FF);
    private static final GizmoStyle PURPLE_BOX = GizmoStyle.strokeAndFill(0xFFB050FF, 3.0F, 0x30B050FF);
    private final Map<Long, AABB> longActive = new HashMap<>();
    private static final Map<Long, long[]> history = new HashMap<>(); // first and last activity
    private static boolean on;
    private boolean enabled;
    private AABB area;
    private String guess;
    private ClientLevel level;
    private int ticks;

    @Override
    public void onInitializeClient() {
        try {
            if (Files.exists(file)) visited.addAll(Files.readAllLines(file));
        } catch (IOException e) {
            e.printStackTrace();
        }
        KeyMapping toggle = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.amethyst_scanner.activity", Type.KEYBOARD, 15, // L
                KeyMapping.Category.MISC));
        KeyMapping menu = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.amethyst_scanner.menu", Type.KEYBOARD, 229, // Right Shift
                KeyMapping.Category.MISC));
        ClientChunkEvents.CHUNK_LOAD.register((world, chunk) -> {
            reset(world);
            chunks.put(key(chunk.getPos().x(), chunk.getPos().z()), new Info(chunk));
        });
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) ->
                chunks.remove(key(chunk.getPos().x(), chunk.getPos().z())));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggle.consumeClick()) on = !on;
            while (menu.consumeClick()) {
                if (client.level != null && client.gui.screen() == null) {
                    client.gui.setScreen(new ModMenu());
                }
            }
            if (client.level == null || client.player == null) return;
            reset(client.level);
            // Visits are tracked even while the display is off.
            if (++ticks % 20 == 0) everySecond(client);
            watchSheep(client);
        });
        LevelRenderEvents.BEFORE_GIZMOS.register(context -> {
            if (on && area != null && level == Minecraft.getInstance().level) {
                Gizmos.cuboid(area, BLUE_BOX).setAlwaysOnTop();
            }
            if (enabled && level == Minecraft.getInstance().level) {
                for (AABB box : longActive.values()) {
                    Gizmos.cuboid(box, PURPLE_BOX).setAlwaysOnTop();
                }
            }
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("amethyst_scanner", "activity"),
                (graphics, delta) -> {
                    Minecraft client = Minecraft.getInstance();
                    if (!on || client.player == null || client.gui.screen() != null) return;
                    int y = 22;
                    for (String line : lines(client)) {
                        graphics.text(client.font, line, 8, y, -1, true);
                        y += 11;
                    }
                });
    }

    private void reset(ClientLevel world) {
        if (level != world) {
            level = world;
            chunks.clear();
            eating.clear();
            sources.clear();
            history.clear();
            area = null;
            guess = null;
            longActive.clear();
        }
    }

    private boolean outsideMyRange(Minecraft client, int x, int z) {
        int dx = Math.abs(x - client.player.chunkPosition().x());
        int dz = Math.abs(z - client.player.chunkPosition().z());
        return Math.max(dx, dz) > level.getServerSimulationDistance() + 1;
    }

    private void everySecond(Minecraft client) {
        String server = client.getCurrentServer() == null ? "local" : client.getCurrentServer().ip;
        List<String> added = new ArrayList<>();
        for (Map.Entry<Long, Info> entry : chunks.entrySet()) {
            Info info = entry.getValue();
            int x = info.chunk.getPos().x(), z = info.chunk.getPos().z();
            String id = server + "|" + level.dimension() + "|" + entry.getKey();
            boolean outside = outsideMyRange(client, x, z);
            info.age++;
            info.outside = outside ? info.outside + 1 : 0;
            if (visited.contains(id)) info.touched = true;
            // Arrival snapshot, taken once, 3 s after load so entities have arrived.
            if (info.age == 3) snapshot(client, info);
            if (!outside) {
                info.touched = true;
                info.surface.clear();
                if (info.age >= 3 && visited.add(id)) added.add(id);
            } else if (info.outside >= 10 && info.outside % 5 == 0) {
                compare(info);
            }
        }
        guess = pinpoint(client);
        if (!added.isEmpty()) {
            try {
                Files.write(file, added, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    private Map<BlockPos, BlockState> surface(LevelChunk chunk) {
        Map<BlockPos, BlockState> found = new HashMap<>();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                BlockPos pos = new BlockPos(chunk.getPos().x() * 16 + x, y, chunk.getPos().z() * 16 + z);
                BlockState state = chunk.getBlockState(pos);
                // Plants such as short grass sit on top of the block that matters.
                if (!(state.getBlock() instanceof CropBlock) && !state.is(Blocks.DIRT)
                        && !state.is(Blocks.GRASS_BLOCK)) {
                    pos = pos.below();
                    state = chunk.getBlockState(pos);
                }
                if (state.getBlock() instanceof CropBlock || state.is(Blocks.DIRT)
                        || state.is(Blocks.GRASS_BLOCK)) {
                    found.put(pos, state);
                }
            }
        }
        return found;
    }

    private void snapshot(Minecraft client, Info info) {
        int total = 0;
        for (BlockState state : surface(info.chunk).values()) {
            if (!info.touched && state.getBlock() instanceof CropBlock crop) {
                info.crops++;
                total += crop.getAge(state) * 7 / crop.getMaxAge();
            }
        }
        info.cropStage = info.crops == 0 ? 0 : (double) total / info.crops;
        for (Entity e : level.entitiesForRendering()) {
            if (e instanceof Mob mob && e.chunkPosition().equals(info.chunk.getPos())) {
                info.mobs++;
                if (mob.isBaby()) info.babies++;
            }
        }
    }

    private void compare(Info info) {
        Map<BlockPos, BlockState> now = surface(info.chunk);
        for (Map.Entry<BlockPos, BlockState> entry : now.entrySet()) {
            BlockState before = info.surface.get(entry.getKey());
            BlockState after = entry.getValue();
            if (before == null) continue;
            boolean regrew = before.is(Blocks.DIRT) && after.is(Blocks.GRASS_BLOCK);
            boolean grew = after.getBlock() instanceof CropBlock crop && before.is(after.getBlock())
                    && crop.getAge(after) > crop.getAge(before);
            if (regrew || grew) evidence(info);
        }
        info.surface = now;
    }

    private void watchSheep(Minecraft client) {
        for (Entity e : level.entitiesForRendering()) {
            if (!(e instanceof Sheep sheep)) continue;
            if (sheep.getHeadEatPositionScale(1.0F) <= 0) {
                eating.remove(e.getId());
            } else if (eating.add(e.getId())) {
                Info info = chunks.get(key(e.chunkPosition().x(), e.chunkPosition().z()));
                if (info != null && info.outside >= 10) evidence(info);
            }
        }
    }

    private void evidence(Info info) {
        long now = System.currentTimeMillis();
        if (info.events++ == 0) info.first = now;
        info.last = now;
        history.computeIfAbsent(key(info.chunk.getPos().x(), info.chunk.getPos().z()),
                k -> new long[] {now, now})[1] = now;
        if (now - info.first >= 30 * 60_000L) {
            int x = info.chunk.getPos().x() * 16, z = info.chunk.getPos().z() * 16;
            double y = info.chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8) + 1;
            longActive.put(key(x / 16, z / 16), new AABB(x, y, z, x + 16, y + 0.5, z + 16));
        }
        if (info.events >= 2) sources.put(key(info.chunk.getPos().x(), info.chunk.getPos().z()), now);
    }

    private List<String> lines(Minecraft client) {
        List<String> out = new ArrayList<>();
        Info here = chunks.get(key(client.player.chunkPosition().x(), client.player.chunkPosition().z()));
        if (here != null) {
            out.add("On arrival here: " + here.mobs + " mobs (" + here.babies + " babies)");
            if (here.crops >= 8) {
                out.add(String.format("Crops %.1f/7: roughly %.0f+ min of growth",
                        here.cropStage, here.cropStage * MINUTES_PER_STAGE));
            }
        }
        if (guess != null) out.add(guess);
        out.add("Ticking without you:");
        chunks.values().stream()
                .filter(i -> i.events >= 2)
                .sorted(Comparator.comparingLong((Info i) -> i.last).reversed())
                .limit(5)
                .forEach(i -> out.add(String.format("x %d z %d: %d changes over %d min, last %d s ago",
                        i.chunk.getPos().x() * 16 + 8, i.chunk.getPos().z() * 16 + 8, i.events,
                        (i.last - i.first) / 60000, (System.currentTimeMillis() - i.last) / 1000)));
        return out;
    }

    /** Each active chunk votes for every chunk a loader could be in to reach it. */
    private String pinpoint(Minecraft client) {
        area = null;
        sources.values().removeIf(time -> System.currentTimeMillis() - time > 600_000);
        if (sources.isEmpty()) return null;
        int range = level.getServerSimulationDistance();
        Map<Long, Integer> votes = new HashMap<>();
        for (long source : sources.keySet()) {
            int x = (int) (source >> 32), z = (int) source;
            for (int dx = -range; dx <= range; dx++) {
                for (int dz = -range; dz <= range; dz++) {
                    votes.merge(key(x + dx, z + dz), 1, Integer::sum);
                }
            }
        }
        int best = Collections.max(votes.values());
        long sumX = 0, sumZ = 0, count = 0;
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (Map.Entry<Long, Integer> vote : votes.entrySet()) {
            if (vote.getValue() != best) continue;
            sumX += (int) (vote.getKey() >> 32);
            sumZ += vote.getKey().intValue();
            count++;
            int x = (int) (vote.getKey() >> 32), z = vote.getKey().intValue();
            minX = Math.min(minX, x);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxZ = Math.max(maxZ, z);
        }
        // Blue box around every tied chunk; it shrinks as the clues narrow down.
        double y = client.player.getY();
        area = new AABB(minX * 16.0, y - 10, minZ * 16.0, maxX * 16.0 + 16, y + 40, maxZ * 16.0 + 16);
        // Middle of the tied chunks. More ties means a vaguer answer.
        return String.format("Best guess x %d z %d (%d/%d chunks agree, %d possible)",
                sumX * 16 / count + 8, sumZ * 16 / count + 8, best, sources.size(), count);
    }

    static boolean isOn() {
        return on;
    }

    static void toggle() {
        on = !on;
    }

    static List<Long> longActiveChunks() {
        return history.entrySet().stream()
                .filter(e -> e.getValue()[1] - e.getValue()[0] >= 20 * 60_000)
                .map(Map.Entry::getKey)
                .toList();
    }

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }
}
