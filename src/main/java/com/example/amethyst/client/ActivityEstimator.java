package com.example.amethyst.client;

import com.mojang.blaze3d.platform.InputConstants.Type;
import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * ULTIMATE DonutSMP Player Bypass v6.0
 *
 * Combines:
 * 1. Activity Estimator — sheep eating, grass growing, crops = 100% player detection
 * 2. Deep Underground Scanner — finds non-natural blocks below deepslate (y < -5)
 * 3. Triangulation — voting system to pinpoint exact player location
 * 4. Colored HUD + in-world gizmos
 * 5. Anti-fake chunk filtering + teleport auto-reset
 *
 * Optimized for DonutSMP where players are hidden below y=0 with ~3 block render.
 */
public final class ActivityEstimator implements ClientModInitializer {

    // === DETECTION STATE ===
    private static boolean enabled;
    private final Map<Long, ChunkInfo> chunks = new HashMap<>();
    private final Map<Long, Long> activeSources = new HashMap<>(); // key → last evidence time
    private final Set<Integer> eatingIds = new HashSet<>();
    private final Map<Long, DeepResult> deepResults = new HashMap<>(); // key → underground scan

    // === GIZMO RENDERING ===
    private static final GizmoStyle CYAN_BOX = GizmoStyle.strokeAndFill(0xFF00FFFF, 3.0F, 0x3000FFFF);
    private static final GizmoStyle MAGENTA_BOX = GizmoStyle.strokeAndFill(0xFFFF55FF, 3.0F, 0x30FF55FF);
    private static final GizmoStyle GREEN_BOX = GizmoStyle.strokeAndFill(0xFF00FF00, 3.0F, 0x3000FF00);
    private static final GizmoStyle YELLOW_BOX = GizmoStyle.strokeAndFill(0xFFFFFF00, 3.0F, 0x30FFFF00);
    private AABB triangulationArea;
    private String guessText;

    // === TELEPORT DETECTION ===
    private double lastX = Double.NaN, lastZ = Double.NaN;
    private long cooldownUntil = 0;

    // === NOTIFICATION ===
    private final Set<Long> notifiedChunks = new HashSet<>();
    private long lastNotifyTick = 0;

    // === CONFIG ===
    private static final int SELF_IGNORE_RADIUS = 3;
    private static final int MAX_RANGE = 12;
    private static final double TELEPORT_THRESHOLD = 100.0;
    private static final int TELEPORT_COOLDOWN = 200;

    private ClientLevel level;
    private int ticks;

    // === NATURAL BLOCKS (anything else underground = player activity) ===
    private static final Set<String> NATURAL_BLOCKS = Set.of(
        "minecraft:stone", "minecraft:deepslate", "minecraft:granite", "minecraft:diorite",
        "minecraft:andesite", "minecraft:tuff", "minecraft:calcite", "minecraft:smooth_basalt",
        "minecraft:dirt", "minecraft:gravel", "minecraft:sand", "minecraft:red_sand",
        "minecraft:clay", "minecraft:coal_ore", "minecraft:deepslate_coal_ore",
        "minecraft:iron_ore", "minecraft:deepslate_iron_ore", "minecraft:copper_ore",
        "minecraft:deepslate_copper_ore", "minecraft:gold_ore", "minecraft:deepslate_gold_ore",
        "minecraft:redstone_ore", "minecraft:deepslate_redstone_ore",
        "minecraft:emerald_ore", "minecraft:deepslate_emerald_ore",
        "minecraft:lapis_ore", "minecraft:deepslate_lapis_ore",
        "minecraft:diamond_ore", "minecraft:deepslate_diamond_ore",
        "minecraft:bedrock", "minecraft:obsidian", "minecraft:lava", "minecraft:water",
        "minecraft:air", "minecraft:cave_air", "minecraft:void_air",
        "minecraft:amethyst_block", "minecraft:budding_amethyst",
        "minecraft:small_amethyst_bud", "minecraft:medium_amethyst_bud",
        "minecraft:large_amethyst_bud", "minecraft:amethyst_cluster",
        "minecraft:pointed_dripstone", "minecraft:dripstone_block",
        "minecraft:moss_block", "minecraft:moss_carpet", "minecraft:glow_lichen",
        "minecraft:sculk", "minecraft:sculk_vein", "minecraft:sculk_catalyst",
        "minecraft:sculk_sensor", "minecraft:sculk_shrieker",
        "minecraft:mud", "minecraft:packed_mud", "minecraft:muddy_mangrove_roots",
        "minecraft:tuff_bricks", "minecraft:polished_tuff", "minecraft:chiseled_tuff",
        "minecraft:chiseled_tuff_bricks", "minecraft:tuff_slab", "minecraft:tuff_stairs",
        "minecraft:tuff_wall", "minecraft:tuff_brick_slab", "minecraft:tuff_brick_stairs",
        "minecraft:tuff_brick_wall", "minecraft:polished_tuff_slab",
        "minecraft:polished_tuff_stairs", "minecraft:polished_tuff_wall",
        "minecraft:raw_iron_block", "minecraft:raw_copper_block", "minecraft:raw_gold_block",
        "minecraft:snow", "minecraft:snow_block", "minecraft:ice", "minecraft:packed_ice",
        "minecraft:blue_ice", "minecraft:magma_block", "minecraft:netherrack",
        "minecraft:soul_sand", "minecraft:soul_soil", "minecraft:basalt",
        "minecraft:polished_basalt", "minecraft:blackstone", "minecraft:end_stone",
        "minecraft:infested_stone", "minecraft:infested_deepslate",
        "minecraft:suspicious_sand", "minecraft:suspicious_gravel"
    );

    @Override
    public void onInitializeClient() {
        KeyMapping toggle = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.amethyst_scanner.toggle", Type.KEYBOARD, 344, // Right Shift
            KeyMapping.Category.MISC));

        KeyMapping clearKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.amethyst_scanner.clear", Type.KEYBOARD, 75, // K
            KeyMapping.Category.MISC));

        // Chunk load/unload
        ClientChunkEvents.CHUNK_LOAD.register((world, chunk) -> {
            resetWorld(world);
            long key = key(chunk.getPos().x(), chunk.getPos().z());
            chunks.put(key, new ChunkInfo(chunk));
            // Scan for underground blocks immediately
            scanDeep(chunk, key);
        });
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> {
            long key = key(chunk.getPos().x(), chunk.getPos().z());
            chunks.remove(key);
        });

        // Main tick
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggle.consumeClick()) {
                enabled = !enabled;
                if (!enabled) clearAll();
                if (client.player != null) {
                    client.player.sendSystemMessage(Component.literal(
                        "\u00a7e[DonutBypass] " + (enabled ? "\u00a7aON" : "\u00a7cOFF")));
                }
            }
            while (clearKey.consumeClick()) {
                clearAll();
                if (client.player != null) {
                    client.player.sendSystemMessage(Component.literal(
                        "\u00a7e[DonutBypass] \u00a7fCleared"));
                }
            }

            if (!enabled || client.level == null || client.player == null) return;
            resetWorld(client.level);

            // Teleport detection
            double px = client.player.getX(), pz = client.player.getZ();
            if (!Double.isNaN(lastX)) {
                double moved = Math.sqrt((px - lastX) * (px - lastX) + (pz - lastZ) * (pz - lastZ));
                if (moved > TELEPORT_THRESHOLD) {
                    clearAll();
                    cooldownUntil = ticks + TELEPORT_COOLDOWN;
                }
            }
            lastX = px; lastZ = pz;
            if (ticks < cooldownUntil) { ticks++; return; }

            if (++ticks % 20 == 0) everySecond(client);
            watchSheep(client);
        });

        // In-world gizmo rendering
        LevelRenderEvents.BEFORE_GIZMOS.register(context -> {
            Minecraft mc = Minecraft.getInstance();
            if (!enabled || mc.player == null || mc.level == null || mc.level != level) return;
            double py = mc.player.getY();

            // Show triangulation area
            if (triangulationArea != null) {
                Gizmos.cuboid(triangulationArea, CYAN_BOX).setAlwaysOnTop();
            }

            // Show active chunks with activity (colored by evidence)
            int selfCX = mc.player.chunkPosition().x();
            int selfCZ = mc.player.chunkPosition().z();

            for (Map.Entry<Long, ChunkInfo> e : chunks.entrySet()) {
                ChunkInfo info = e.getValue();
                if (info.events < 2) continue;
                int cx = info.chunk.getPos().x(), cz = info.chunk.getPos().z();
                int dist = Math.max(Math.abs(cx - selfCX), Math.abs(cz - selfCZ));
                if (dist < SELF_IGNORE_RADIUS || dist > MAX_RANGE) continue;

                double x = cx * 16.0, z = cz * 16.0;
                GizmoStyle style = info.events >= 5 ? CYAN_BOX : GREEN_BOX;
                Gizmos.cuboid(new AABB(x, py - 5, z, x + 16, py + 10, z + 16), style).setAlwaysOnTop();
            }

            // Show deep scan results
            for (Map.Entry<Long, DeepResult> e : deepResults.entrySet()) {
                DeepResult dr = e.getValue();
                if (dr.count < 1) continue;
                int cx = (int)(e.getKey() >> 32), cz = e.getKey().intValue();
                int dist = Math.max(Math.abs(cx - selfCX), Math.abs(cz - selfCZ));
                if (dist < SELF_IGNORE_RADIUS || dist > MAX_RANGE) continue;

                double x = cx * 16.0, z = cz * 16.0;
                GizmoStyle style = dr.count >= 5 ? MAGENTA_BOX : YELLOW_BOX;
                Gizmos.cuboid(new AABB(x, -64, z, x + 16, -5, z + 16), style).setAlwaysOnTop();
            }
        });

        // HUD
        HudElementRegistry.addLast(
            Identifier.fromNamespaceAndPath("amethyst_scanner", "bypass_hud"),
            (gfx, delta) -> renderHud(gfx));
    }

    // ==================== ACTIVITY DETECTION ====================

    private void everySecond(Minecraft client) {
        int selfCX = client.player.chunkPosition().x();
        int selfCZ = client.player.chunkPosition().z();
        long tick = ticks;

        for (Map.Entry<Long, ChunkInfo> entry : chunks.entrySet()) {
            ChunkInfo info = entry.getValue();
            int cx = info.chunk.getPos().x(), cz = info.chunk.getPos().z();
            boolean outside = outsideMyRange(client, cx, cz);
            info.age++;
            info.outside = outside ? info.outside + 1 : 0;

            // Take surface snapshot 3 seconds after load
            if (info.age == 3 && !info.snapped) {
                info.surface = captureSurface(info.chunk);
                info.snapped = true;
            }

            // Compare surface every 5 seconds if outside our range for 10+ seconds
            if (outside && info.outside >= 10 && info.outside % 5 == 0 && info.snapped) {
                compareSurface(info);
            }
        }

        // Triangulate
        activeSources.values().removeIf(time -> System.currentTimeMillis() - time > 600_000);
        guessText = triangulate(client);

        // Notify for chunks with strong activity
        for (Map.Entry<Long, ChunkInfo> entry : chunks.entrySet()) {
            ChunkInfo info = entry.getValue();
            if (info.events < 2) continue;
            int cx = info.chunk.getPos().x(), cz = info.chunk.getPos().z();
            int dist = Math.max(Math.abs(cx - selfCX), Math.abs(cz - selfCZ));
            if (dist < SELF_IGNORE_RADIUS || dist > MAX_RANGE) continue;

            long key = entry.getKey();
            if (!notifiedChunks.contains(key) && tick - lastNotifyTick > 200) {
                notifiedChunks.add(key);
                lastNotifyTick = tick;
                client.player.sendSystemMessage(Component.literal(
                    "\u00a7e[DonutBypass] \u00a7b\u2605 PLAYER ACTIVITY \u00a77" +
                    (cx * 16) + ", " + (cz * 16) + " \u00a7f(" + info.events + " events)"));
                try { client.player.playSound(SoundEvents.NOTE_BLOCK_PLING.value(), 1f, 2.0f); }
                catch (Exception ignored) {}
            }
        }

        // Notify for deep scan results
        for (Map.Entry<Long, DeepResult> entry : deepResults.entrySet()) {
            DeepResult dr = entry.getValue();
            if (dr.count < 1) continue;
            int cx = (int)(entry.getKey() >> 32), cz = entry.getKey().intValue();
            int dist = Math.max(Math.abs(cx - selfCX), Math.abs(cz - selfCZ));
            if (dist < SELF_IGNORE_RADIUS || dist > MAX_RANGE) continue;

            long key = entry.getKey();
            if (!notifiedChunks.contains(key + Long.MAX_VALUE / 2) && tick - lastNotifyTick > 200) {
                notifiedChunks.add(key + Long.MAX_VALUE / 2);
                lastNotifyTick = tick;
                client.player.sendSystemMessage(Component.literal(
                    "\u00a7e[DonutBypass] \u00a7d\u2605 UNDERGROUND BASE \u00a77" +
                    (cx * 16) + ", " + (cz * 16) + " \u00a7f(" + dr.count + " blocks: " + dr.summary + ")"));
                try { client.player.playSound(SoundEvents.NOTE_BLOCK_PLING.value(), 1f, 1.5f); }
                catch (Exception ignored) {}
            }
        }
    }

    private boolean outsideMyRange(Minecraft client, int cx, int cz) {
        int dx = Math.abs(cx - client.player.chunkPosition().x());
        int dz = Math.abs(cz - client.player.chunkPosition().z());
        return Math.max(dx, dz) > level.getServerSimulationDistance() + 1;
    }

    private Map<BlockPos, BlockState> captureSurface(LevelChunk chunk) {
        Map<BlockPos, BlockState> found = new HashMap<>();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                BlockPos pos = new BlockPos(chunk.getPos().x() * 16 + x, y, chunk.getPos().z() * 16 + z);
                BlockState state = chunk.getBlockState(pos);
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

    private void compareSurface(ChunkInfo info) {
        Map<BlockPos, BlockState> now = captureSurface(info.chunk);
        for (Map.Entry<BlockPos, BlockState> entry : now.entrySet()) {
            BlockState before = info.surface.get(entry.getKey());
            if (before == null) continue;
            BlockState after = entry.getValue();
            boolean regrew = before.is(Blocks.DIRT) && after.is(Blocks.GRASS_BLOCK);
            boolean grew = after.getBlock() instanceof CropBlock crop && before.is(after.getBlock())
                    && crop.getAge(after) > crop.getAge(before);
            if (regrew || grew) addEvidence(info);
        }
        info.surface = now;
    }

    private void watchSheep(Minecraft client) {
        for (Entity e : level.entitiesForRendering()) {
            if (!(e instanceof Sheep sheep)) continue;
            if (sheep.getHeadEatPositionScale(1.0F) <= 0) {
                eatingIds.remove(e.getId());
            } else if (eatingIds.add(e.getId())) {
                ChunkInfo info = chunks.get(key(e.chunkPosition().x(), e.chunkPosition().z()));
                if (info != null && info.outside >= 10) addEvidence(info);
            }
        }
    }

    private void addEvidence(ChunkInfo info) {
        long now = System.currentTimeMillis();
        if (info.events++ == 0) info.firstEvidence = now;
        info.lastEvidence = now;
        if (info.events >= 2) {
            activeSources.put(key(info.chunk.getPos().x(), info.chunk.getPos().z()), now);
        }
    }

    // ==================== DEEP UNDERGROUND SCANNER ====================

    private void scanDeep(LevelChunk chunk, long key) {
        int cx = chunk.getPos().x(), cz = chunk.getPos().z();
        int nonNatural = 0;
        Set<String> blockTypes = new HashSet<>();

        LevelChunkSection[] sections = chunk.getSections();
        for (int s = 0; s < sections.length; s++) {
            int baseY = chunk.getMinY() + (s << 4);
            if (baseY > -5) break; // Only scan below y=-5 (deepslate area)

            LevelChunkSection section = sections[s];
            if (section.hasOnlyAir()) continue;

            for (int y = 0; y < 16; y++) {
                int worldY = baseY + y;
                if (worldY > -5) break;
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        BlockState state = section.getBlockState(x, y, z);
                        Block block = state.getBlock();
                        String id = BuiltInRegistries.BLOCK.getKey(block).toString();

                        if (!NATURAL_BLOCKS.contains(id) && !state.isAir()) {
                            nonNatural++;
                            // Categorize
                            if (id.contains("torch") || id.contains("lantern") || id.contains("lamp"))
                                blockTypes.add("LIGHT");
                            else if (id.contains("chest") || id.contains("barrel") || id.contains("shulker"))
                                blockTypes.add("STORAGE");
                            else if (id.contains("furnace") || id.contains("smoker") || id.contains("blast"))
                                blockTypes.add("SMELT");
                            else if (id.contains("bed") || id.contains("carpet"))
                                blockTypes.add("LIVING");
                            else if (id.contains("brewing") || id.contains("cauldron"))
                                blockTypes.add("BREW");
                            else if (id.contains("enchant") || id.contains("bookshelf") || id.contains("anvil"))
                                blockTypes.add("ENCHANT");
                            else if (id.contains("crafting") || id.contains("loom") || id.contains("stonecutter"))
                                blockTypes.add("CRAFT");
                            else if (id.contains("farm") || id.contains("wheat") || id.contains("potato") ||
                                     id.contains("carrot") || id.contains("melon") || id.contains("pumpkin"))
                                blockTypes.add("FARM");
                            else
                                blockTypes.add("BUILD");
                        }
                    }
                }
            }
        }

        if (nonNatural > 0) {
            deepResults.put(key, new DeepResult(nonNatural, String.join("+", blockTypes)));
        }
    }

    // ==================== TRIANGULATION ====================

    private String triangulate(Minecraft client) {
        triangulationArea = null;
        if (activeSources.isEmpty()) return null;

        int range = level.getServerSimulationDistance();
        Map<Long, Integer> votes = new HashMap<>();

        for (long source : activeSources.keySet()) {
            int sx = (int)(source >> 32), sz = (int) source;
            for (int dx = -range; dx <= range; dx++) {
                for (int dz = -range; dz <= range; dz++) {
                    votes.merge(key(sx + dx, sz + dz), 1, Integer::sum);
                }
            }
        }

        int best = Collections.max(votes.values());
        long sumX = 0, sumZ = 0, count = 0;
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;

        for (Map.Entry<Long, Integer> v : votes.entrySet()) {
            if (v.getValue() != best) continue;
            int x = (int)(v.getKey() >> 32), z = v.getKey().intValue();
            sumX += x; sumZ += z; count++;
            minX = Math.min(minX, x); minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x); maxZ = Math.max(maxZ, z);
        }

        double py = client.player.getY();
        triangulationArea = new AABB(minX * 16.0, py - 10, minZ * 16.0,
                                      maxX * 16.0 + 16, py + 40, maxZ * 16.0 + 16);

        return String.format("\u00a7bGuess: x%d z%d \u00a77(%d/%d chunks, %d possible)",
            sumX * 16 / count + 8, sumZ * 16 / count + 8, best, activeSources.size(), count);
    }

    // ==================== HUD RENDERING ====================

    private void renderHud(GuiGraphicsExtractor gfx) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.player == null || mc.level == null || mc.gui.screen() != null) return;

        Font font = mc.font;
        int selfCX = mc.player.chunkPosition().x();
        int selfCZ = mc.player.chunkPosition().z();

        // Count detections
        int activityCount = 0;
        int deepCount = 0;
        ChunkInfo bestActivity = null;
        DeepResult bestDeep = null;
        long bestDeepKey = 0;
        long bestActivityKey = 0;

        for (Map.Entry<Long, ChunkInfo> e : chunks.entrySet()) {
            ChunkInfo info = e.getValue();
            if (info.events < 2) continue;
            int cx = info.chunk.getPos().x(), cz = info.chunk.getPos().z();
            int dist = Math.max(Math.abs(cx - selfCX), Math.abs(cz - selfCZ));
            if (dist < SELF_IGNORE_RADIUS || dist > MAX_RANGE) continue;
            activityCount++;
            if (bestActivity == null || info.events > bestActivity.events) {
                bestActivity = info;
                bestActivityKey = e.getKey();
            }
        }

        for (Map.Entry<Long, DeepResult> e : deepResults.entrySet()) {
            DeepResult dr = e.getValue();
            if (dr.count < 1) continue;
            int cx = (int)(e.getKey() >> 32), cz = e.getKey().intValue();
            int dist = Math.max(Math.abs(cx - selfCX), Math.abs(cz - selfCZ));
            if (dist < SELF_IGNORE_RADIUS || dist > MAX_RANGE) continue;
            deepCount++;
            if (bestDeep == null || dr.count > bestDeep.count) {
                bestDeep = dr;
                bestDeepKey = e.getKey();
            }
        }

        // === DRAW HUD ===
        int x = 3, y = 3, w = 165;
        int lines = 3;
        if (bestActivity != null) lines++;
        if (bestDeep != null) lines++;
        if (guessText != null) lines++;
        int totalH = lines * 11 + 6;

        // Colored top border based on detection priority
        int topCol = bestActivity != null ? 0xFF00FFFF : bestDeep != null ? 0xFFFF55FF : 0xFFFF6600;
        gfx.fill(x, y, x + w, y + 2, topCol);
        gfx.fill(x, y + 2, x + w, y + totalH, 0xCC000000);

        int ty = y + 4;

        // Title
        gfx.text(font, "DonutBypass", x + 3, ty, 0xFFFF6600, false);
        String status;
        int sCol;
        if (bestActivity != null) {
            status = "\u2605 PLAYER HERE";
            sCol = 0xFF00FFFF;
        } else if (bestDeep != null) {
            status = "\u2605 BASE FOUND";
            sCol = 0xFFFF55FF;
        } else {
            status = "scanning...";
            sCol = 0xFF999999;
        }
        gfx.text(font, status, x + w - font.width(status) - 3, ty, sCol, false);
        ty += 11;

        // Counters — colored
        gfx.text(font, "Live:", x + 3, ty, 0xFF999999, false);
        gfx.text(font, String.valueOf(activityCount), x + 3 + font.width("Live:"), ty,
            activityCount > 0 ? 0xFF00FFFF : 0xFF999999, false);

        int ox = x + 3 + font.width("Live:" + activityCount) + 6;
        gfx.text(font, "Deep:", ox, ty, 0xFF999999, false);
        gfx.text(font, String.valueOf(deepCount), ox + font.width("Deep:"), ty,
            deepCount > 0 ? 0xFFFF55FF : 0xFF999999, false);

        int ox2 = ox + font.width("Deep:" + deepCount) + 6;
        gfx.text(font, "Chk:", ox2, ty, 0xFF999999, false);
        gfx.text(font, String.valueOf(chunks.size()), ox2 + font.width("Chk:"), ty, 0xFF999999, false);
        ty += 11;

        // Scanned count
        gfx.text(font, "DeepScanned:" + deepResults.size(), x + 3, ty, 0xFF666666, false);
        ty += 11;

        // Best activity
        if (bestActivity != null) {
            int cx = bestActivity.chunk.getPos().x(), cz = bestActivity.chunk.getPos().z();
            int dist = Math.max(Math.abs(cx - selfCX), Math.abs(cz - selfCZ));
            int distCol = distColor(dist);
            gfx.text(font, "\u2605 LIVE " + dist + "c", x + 3, ty, 0xFF00FFFF, false);
            String coords = " @ " + (cx * 16) + ", " + (cz * 16);
            gfx.text(font, coords, x + 3 + font.width("\u2605 LIVE " + dist + "c"), ty, distCol, false);
            ty += 11;
        }

        // Best deep scan
        if (bestDeep != null) {
            int cx = (int)(bestDeepKey >> 32), cz = (int) bestDeepKey;
            int dist = Math.max(Math.abs(cx - selfCX), Math.abs(cz - selfCZ));
            int distCol = distColor(dist);
            gfx.text(font, "\u2605 DIG " + dist + "c", x + 3, ty, 0xFFFF55FF, false);
            String coords = " @ " + (cx * 16) + ", " + (cz * 16);
            gfx.text(font, coords, x + 3 + font.width("\u2605 DIG " + dist + "c"), ty, distCol, false);
            ty += 11;
        }

        // Triangulation guess
        if (guessText != null) {
            gfx.text(font, guessText, x + 3, ty, 0xFFFFFFFF, false);
        }

        // === SCREEN ARROW to best target ===
        Vec3 targetPos = null;
        int arrowCol = 0xFF00FFFF;
        String arrowLabel = "";

        if (bestActivity != null) {
            int cx = bestActivity.chunk.getPos().x(), cz = bestActivity.chunk.getPos().z();
            targetPos = new Vec3(cx * 16 + 8, 0, cz * 16 + 8);
            int dist = Math.max(Math.abs(cx - selfCX), Math.abs(cz - selfCZ));
            arrowCol = 0xFF00FFFF;
            arrowLabel = "PLAYER " + dist + "c";
        } else if (bestDeep != null) {
            int cx = (int)(bestDeepKey >> 32), cz = (int) bestDeepKey;
            targetPos = new Vec3(cx * 16 + 8, 0, cz * 16 + 8);
            int dist = Math.max(Math.abs(cx - selfCX), Math.abs(cz - selfCZ));
            arrowCol = 0xFFFF55FF;
            arrowLabel = "DIG " + dist + "c";
        }

        if (targetPos != null) {
            renderArrow(gfx, font, mc, targetPos, mc.player.position(),
                mc.player.getYRot(), arrowCol, arrowLabel, ticks);
        }
    }

    // ==================== SCREEN ARROW ====================

    private void renderArrow(GuiGraphicsExtractor gfx, Font font, Minecraft mc,
                              Vec3 target, Vec3 player, float yaw,
                              int col, String label, long tick) {
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int cx = sw / 2, cy = sh / 2;

        double dx = target.x - player.x, dz = target.z - player.z;
        double worldAngle = Math.toDegrees(Math.atan2(-dx, dz));
        double relAngle = worldAngle - yaw;
        while (relAngle > 180) relAngle -= 360;
        while (relAngle < -180) relAngle += 360;

        double rad = Math.toRadians(relAngle);
        double sdx = Math.sin(rad), sdy = -Math.cos(rad);
        int margin = 40;
        double halfW = cx - margin, halfH = cy - margin;
        if (Math.abs(sdx) < 0.001 && Math.abs(sdy) < 0.001) return;

        double t = Math.abs(sdx) * halfH > Math.abs(sdy) * halfW ?
            halfW / Math.abs(sdx) : halfH / Math.abs(sdy);

        int ax = cx + (int)(sdx * t), ay = cy + (int)(sdy * t);
        int pw = 68, ph = 28;
        int px = Math.max(2, Math.min(sw - pw - 2, ax - pw / 2));
        int py = Math.max(2, Math.min(sh - ph - 2, ay - ph / 2));

        // Pulsing bg
        double pulse = 0.7 + 0.3 * Math.sin(tick * 0.15);
        int alpha = (int)(0xDD * pulse);
        gfx.fill(px, py, px + pw, py + ph, (alpha << 24));
        // Colored border
        gfx.fill(px, py, px + pw, py + 2, col);
        gfx.fill(px, py + ph - 2, px + pw, py + ph, col);
        gfx.fill(px, py, px + 2, py + ph, col);
        gfx.fill(px + pw - 2, py, px + pw, py + ph, col);

        // Arrow + label
        String arrow = dirArrow(relAngle);
        int acx = px + pw / 2;
        gfx.text(font, arrow, acx - font.width(arrow) / 2, py + 4, col, true);
        gfx.text(font, label, acx - font.width(label) / 2, py + 15, 0xFFFFFFFF, true);

        // Triangle pointer
        int s = 7;
        if (Math.abs(sdx) > Math.abs(sdy)) {
            if (sdx > 0) { for (int i = 0; i < s; i++) { int h = s-i; gfx.fill(px+pw+i, py+ph/2-h, px+pw+i+1, py+ph/2+h, col); } }
            else { for (int i = 0; i < s; i++) { int h = s-i; gfx.fill(px-i-1, py+ph/2-h, px-i, py+ph/2+h, col); } }
        } else {
            if (sdy > 0) { for (int i = 0; i < s; i++) { int w2 = s-i; gfx.fill(px+pw/2-w2, py+ph+i, px+pw/2+w2, py+ph+i+1, col); } }
            else { for (int i = 0; i < s; i++) { int w2 = s-i; gfx.fill(px+pw/2-w2, py-i-1, px+pw/2+w2, py-i, col); } }
        }
    }

    private String dirArrow(double a) {
        if (a >= -22.5 && a < 22.5) return "\u2191";
        if (a >= 22.5 && a < 67.5) return "\u2197";
        if (a >= 67.5 && a < 112.5) return "\u2192";
        if (a >= 112.5 && a < 157.5) return "\u2198";
        if (a >= 157.5 || a < -157.5) return "\u2193";
        if (a >= -157.5 && a < -112.5) return "\u2199";
        if (a >= -112.5 && a < -67.5) return "\u2190";
        if (a >= -67.5 && a < -22.5) return "\u2196";
        return "?";
    }

    private int distColor(int d) {
        if (d <= 3) return 0xFF00FF00;  // Green
        if (d <= 6) return 0xFFFFFF00;  // Yellow
        if (d <= 9) return 0xFFFF8800;  // Orange
        return 0xFFFF3333;              // Red
    }

    // ==================== UTILITIES ====================

    private void resetWorld(ClientLevel world) {
        if (level != world) {
            level = world;
            clearAll();
        }
    }

    private void clearAll() {
        chunks.clear();
        activeSources.clear();
        eatingIds.clear();
        deepResults.clear();
        notifiedChunks.clear();
        triangulationArea = null;
        guessText = null;
        lastX = Double.NaN;
        lastZ = Double.NaN;
    }

    static boolean isOn() { return enabled; }
    static void toggle() { enabled = !enabled; }

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    // === INNER CLASSES ===

    private static class ChunkInfo {
        final LevelChunk chunk;
        int age;
        int outside; // seconds outside our sim range
        int events;
        long firstEvidence, lastEvidence;
        Map<BlockPos, BlockState> surface = new HashMap<>();
        boolean snapped;

        ChunkInfo(LevelChunk chunk) { this.chunk = chunk; }
    }

    private static class DeepResult {
        final int count;
        final String summary;
        DeepResult(int count, String summary) {
            this.count = count;
            this.summary = summary;
        }
    }
}
