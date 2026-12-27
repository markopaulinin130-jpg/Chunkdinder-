package com.yourname.detector;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.client.multiplayer.ClientLevel;
import com.yourname.detector.modules.ProbabilityHeatmapModule;
import java.util.LinkedHashMap;
import java.util.Iterator;

public class CroxyMod implements ClientModInitializer {
    private static final int SCAN_RADIUS = 64;
    private static final int CELL_SIZE = 8;
    private static final int MAX_LOOK_LINES = 12;
    private static final int MARK_SCORE_THRESHOLD = 500;
    
    private static final String ARROW_ID = "minecraft:arrow";
    private static final String SPECTRAL_ARROW_ID = "minecraft:spectral_arrow";
    private static final String PHANTOM_ID = "minecraft:phantom";
    
    private static final EquipmentSlot[] ARMOR_SLOTS = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private static final DustParticleOptions PURPLE_DUST = new DustParticleOptions(0xFFFF00FF, 1.0F);
    private static final DustParticleOptions CYAN_DUST = new DustParticleOptions(0xFF00FFFF, 1.0F);
    private static final int MAX_MARKS = 100;
    private static final Map<BlockPos, Integer> markedHotspots = new LinkedHashMap<>();
    private static final Map<BlockPos, Integer> markedSurfaceY = new HashMap<>();

    private static BlockPos scannerCenter = null;
    private static int bestClusterScore = 0;
    private static int bestClusterPeakScore = 0;

    public static final String MOD_ID = "croxy";

    private static final String RTP_COMMAND = "rtp";
    private static final int RTP_INTERVAL_TICKS = 100;
    private static final int SETTLE_TICKS = 30;
    private static final double ARRIVE_DIST_SQR = 64.0 * 64.0;

    private static final int SCAN_INTERVAL = 100;
    private static final int RTP_SCAN_INTERVAL = 20;

    private static final int STASH_MAX_Y = 0;
    private static final int CLUSTER_RADIUS = 48;


    public static volatile boolean liveTrackerActive = false;
    private static volatile boolean scannerActive = false;

    private record Target(int x, int y, int z, String label) {}
    private static volatile Target target = null;

    private static final Set<BlockPos> KNOWN_STORAGE = new HashSet<>();
    private static final Set<UUID> SEEN_PLAYERS = new HashSet<>();
    private static int tickCounter = 0;
    private static String currentDimension = "";

    private static boolean rtpActive = false;
    private static int rtpTimer = 0;
    private static int rtpCount = 0;
    private static boolean awaitingTeleport = false;
    private static int settleTicks = 0;
    private static BlockPos rtpOrigin = BlockPos.ZERO;
    private static String rtpOriginDimension = "";

    private static KeyMapping toggleTrackingKey;
    private static KeyMapping toggleRtpKey;

    public static boolean scannerActive() {
        return scannerActive;
    }

    public static void onBlockUpdate(BlockPos pos, BlockState before, BlockState after) {
        boolean wasStorage = isStorage(before);
        boolean nowStorage = isStorage(after);

        if (wasStorage && !nowStorage) {
            KNOWN_STORAGE.remove(pos);
            return;
        }
        if (!nowStorage || pos.getY() >= STASH_MAX_Y || !isReadyToDetect()) {
            return;
        }

        BlockPos stored = pos.immutable();
        if (!KNOWN_STORAGE.add(stored)) {
            return;
        }

        Minecraft client = Minecraft.getInstance();
        chat(client, "New deepslate stash at: §e" + stored.getX() + ", " + stored.getY() + ", " + stored.getZ());
        onStashFound(client, stored);
    }

    private static boolean isStorage(BlockState state) {
        return state.getBlock() instanceof ChestBlock
            || state.getBlock() instanceof BarrelBlock
            || state.getBlock() instanceof ShulkerBoxBlock;
    }

    private static final Map<BlockPos, Integer> hotspotScores = new HashMap<>();
    private static final Map<BlockPos, Integer> hotspotSurfaceY = new HashMap<>();
    private static final Map<Integer, Vec3> lastMobPositions = new HashMap<>();
    private static BlockPos currentBestHotspot = null;
    private static final int AUTO_RTP_MIN_SCORE = 450;
    private static int currentBestScore = 0;

    @Override
    public void onInitializeClient() {
        System.out.println("Initializing Croxy Player Detector...");
        ProbabilityHeatmapModule.register(MOD_ID);

        KeyMapping.Category category = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath(MOD_ID, "player_detector")
        );

        toggleTrackingKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.croxy.toggle", InputConstants.Type.KEYBOARD, InputConstants.KEY_K, category));
        toggleRtpKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.croxy.rtp", InputConstants.Type.KEYBOARD, InputConstants.KEY_L, category));

        ClientTickEvents.END_CLIENT_TICK.register(CroxyMod::onClientTick);
    }

    private static void onClientTick(Minecraft client) {
        handleKeys(client);
        scanActiveEntitiesAndMobs(client);

        if (client.player == null || client.level == null) {
            KNOWN_STORAGE.clear();
            SEEN_PLAYERS.clear();
            hotspotScores.clear();
            lastMobPositions.clear();
            currentBestScore = 0;
            target = null;
            rtpActive = false;
            awaitingTeleport = false;
            settleTicks = 0;
            currentDimension = "";
            tickCounter = 0;
            return;
        }

        String dim = client.level.dimension().identifier().toString();
        if (!dim.equals(currentDimension)) {
            KNOWN_STORAGE.clear();
            SEEN_PLAYERS.clear();
            hotspotScores.clear();
            lastMobPositions.clear();
            currentBestScore = 0;
            target = null;
            currentDimension = dim;
        }

        if (rtpActive) {
            tickRtp(client);
        }

        if (!isReadyToDetect()) {
            return;
        }

        if (liveTrackerActive) {
            scanForPlayers(client);
        }

        if (scannerActive) {
            tickCounter++;
            int interval = rtpActive ? RTP_SCAN_INTERVAL : SCAN_INTERVAL;
            if (tickCounter >= interval) {
                tickCounter = 0;
                scanForHiddenStorage(client);
            }
        }

        // Render target particles every tick
        if (liveTrackerActive || scannerActive) {
            renderTargetParticles(client);
        }
    }

    private static boolean isReadyToDetect() {
        return !rtpActive || (!awaitingTeleport && settleTicks <= 0);
    }

    private static void handleKeys(Minecraft client) {
        while (toggleTrackingKey.consumeClick()) {
            setTracking(client, !(liveTrackerActive && scannerActive));
        }
        while (toggleRtpKey.consumeClick()) {
            if (rtpActive) {
                stopRtp(client, "stopped by you");
            } else {
                startRtp(client);
            }
        }
    }

    private static void setTracking(Minecraft client, boolean on) {
        liveTrackerActive = on;
        scannerActive = on;
        tickCounter = on ? SCAN_INTERVAL : 0;
        if (!on) {
            if (rtpActive) {
                stopRtp(client, "tracking turned off");
            }
            target = null;
            SEEN_PLAYERS.clear();
        }
        chat(client, "Live Tracker + Scanner: " + (on ? "§aON" : "§cOFF"));
    }

    private static void startRtp(Minecraft client) {
        hotspotScores.clear();
        lastMobPositions.clear();
        currentBestScore = 0;
        if (client.player == null) return;

        if (!liveTrackerActive || !scannerActive) {
            setTracking(client, true);
        }

        target = null;
        SEEN_PLAYERS.clear();
        rtpActive = true;
        rtpCount = 0;
        awaitingTeleport = false;
        settleTicks = 0;
        rtpTimer = RTP_INTERVAL_TICKS;
        chat(client, "Auto-RTP: §aON §f(/" + RTP_COMMAND + " every " + (RTP_INTERVAL_TICKS / 20) + "s until something is found)");
    }

    private static void stopRtp(Minecraft client, String reason) {
        if (!rtpActive) return;
        rtpActive = false;
        awaitingTeleport = false;
        settleTicks = 0;
        chat(client, "Auto-RTP: §cOFF §f(" + reason + ")");
    }

    private static void tickRtp(Minecraft client) {
        if (client.player == null) return;

        if (awaitingTeleport) {
            boolean dimensionChanged = !currentDimension.equals(rtpOriginDimension);
            if (dimensionChanged || client.player.blockPosition().distSqr(rtpOrigin) > ARRIVE_DIST_SQR) {
                awaitingTeleport = false;
                settleTicks = SETTLE_TICKS;
                tickCounter = 0;
            }
        } else if (settleTicks > 0) {
            settleTicks--;
        } else if (currentBestScore >= AUTO_RTP_MIN_SCORE) {
            client.player.sendSystemMessage(Component.literal("§a[Croxy] §fHigh score hotspot found (§e" + currentBestScore + "§f)! Stopping Auto-RTP."));
            stopRtp(client, "high score found");
            return;
        }

        rtpTimer++;
        if (rtpTimer >= RTP_INTERVAL_TICKS) {
            sendRtp(client);
        }
    }

    private static void sendRtp(Minecraft client) {
        if (client.player == null || client.getConnection() == null) return;

        rtpTimer = 0;
        rtpOrigin = client.player.blockPosition();
        rtpOriginDimension = currentDimension;
        awaitingTeleport = true;
        rtpCount++;

        client.getConnection().sendCommand(RTP_COMMAND);
        chat(client, "Auto-RTP #" + rtpCount + " sent");
    }

    private static void onStashFound(Minecraft client, BlockPos anchor) {
        long sumX = 0;
        long sumZ = 0;
        int count = 0;
        long radiusSqr = (long) CLUSTER_RADIUS * CLUSTER_RADIUS;
        for (BlockPos p : KNOWN_STORAGE) {
            long dx = p.getX() - anchor.getX();
            long dz = p.getZ() - anchor.getZ();
            if (dx * dx + dz * dz <= radiusSqr) {
                sumX += p.getX();
                sumZ += p.getZ();
                count++;
            }
        }
        if (count == 0) {
            sumX = anchor.getX();
            sumZ = anchor.getZ();
            count = 1;
        }

        int cx = (int) Math.round((double) sumX / count);
        int cz = (int) Math.round((double) sumZ / count);
        int y = surfaceY(client, cx, cz, anchor.getY());

        target = new Target(cx, y, cz, count + " stash container(s)");
        chat(client, "Likely player spot (surface above " + count + " stash container(s)): §e" + cx + ", " + y + ", " + cz);
        stopRtp(client, "stash found");
    }

    private static void scanForPlayers(Minecraft client) {
        if (client.player == null || client.level == null) return;

        Player nearest = null;
        double nearestDist = Double.MAX_VALUE;
        for (Player p : client.level.players()) {
            if (p == client.player || p.getUUID().equals(client.player.getUUID())) continue;
            double d = p.blockPosition().distSqr(client.player.blockPosition());
            if (d < nearestDist) {
                nearestDist = d;
                nearest = p;
            }
        }
        if (nearest == null) return;

        BlockPos pos = nearest.blockPosition();
        int y = surfaceY(client, pos.getX(), pos.getZ(), pos.getY());
        String name = nearest.getName().getString();
        target = new Target(pos.getX(), y, pos.getZ(), "player " + name);

        if (SEEN_PLAYERS.add(nearest.getUUID())) {
            chat(client, "Player §e" + name + " §fdetected at: §e" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ());
            stopRtp(client, "player found");
        }
    }

    private static int surfaceY(Minecraft client, int x, int z, int fallbackY) {
        if (client.level == null || !"minecraft:overworld".equals(currentDimension)) {
            return fallbackY;
        }
        if (client.level.getChunkSource().getChunk(x >> 4, z >> 4, false) == null) {
            return fallbackY;
        }
        return client.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
    }

    private static void scanForHiddenStorage(Minecraft client) {
        if (client.player == null || client.level == null) return;

        ChunkPos playerChunk = client.player.chunkPosition();
        int renderDist = client.options.renderDistance().get();
        int scanRadius = Math.min(renderDist, 12);

        int newlyFound = 0;
        BlockPos closestNewPos = null;
        double closestDistance = Double.MAX_VALUE;

        for (int x = -scanRadius; x <= scanRadius; x++) {
            for (int z = -scanRadius; z <= scanRadius; z++) {
                int targetChunkX = playerChunk.x() + x;
                int targetChunkZ = playerChunk.z() + z;

                LevelChunk chunk = client.level.getChunkSource().getChunk(targetChunkX, targetChunkZ, false);
                if (chunk != null) {
                    try {
                        for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                            BlockEntity entity = entry.getValue();
                            if (entity instanceof ChestBlockEntity || entity instanceof BarrelBlockEntity || entity instanceof ShulkerBoxBlockEntity) {
                                BlockPos pos = entry.getKey();
                                if (pos.getY() < STASH_MAX_Y && !KNOWN_STORAGE.contains(pos)) {
                                    KNOWN_STORAGE.add(pos.immutable());
                                    newlyFound++;

                                    double dist = pos.distSqr(client.player.blockPosition());
                                    if (dist < closestDistance) {
                                        closestDistance = dist;
                                        closestNewPos = pos.immutable();
                                    }
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                }
            }
        }

        if (newlyFound > 0 && closestNewPos != null) {
            chat(client, "Found §e" + newlyFound + " §fnew deepslate stashes!");
            chat(client, "Closest stash at: §e" + closestNewPos.getX() + ", " + closestNewPos.getY() + ", " + closestNewPos.getZ());
            onStashFound(client, closestNewPos);
        }
    }

    private static void renderTargetParticles(Minecraft client) {
        Target t = target;
        if (t == null || client.level == null) return;

        // Spawn red particles at target location as a marker
        double cx = t.x() + 0.5;
        double cz = t.z() + 0.5;
        DustParticleOptions redDust = new DustParticleOptions(0xFFFF0000, 2.0F);
        for (int i = 0; i < 4; i++) {
            double py = t.y() + i * 1.5;
            client.level.addAlwaysVisibleParticle(redDust, cx, py, cz, 0, 0.05, 0);
        }
    }

    private static void chat(Minecraft client, String message) {
        if (client.player != null) {
            client.player.sendSystemMessage(Component.literal("§c[Croxy] §f" + message));
        }
    }

    private static void scanActiveEntitiesAndMobs(Minecraft client) {
        ClientLevel level = client.level;
        Player clientPlayer = client.player;
        if (level == null || clientPlayer == null) return;
        Map<BlockPos, Integer> liveCellScores = new HashMap<>();
        Set<Integer> seenMobIds = new HashSet<>();
        int drawnLookLines = 0;

        BlockPos center = scannerCenter != null ? scannerCenter : clientPlayer.blockPosition();
        int centerX = center.getX();
        int centerZ = center.getZ();

        for (Entity e : level.entitiesForRendering()) {
            if (e == clientPlayer) continue;

            int ex = e.getBlockX();
            int ez = e.getBlockZ();
            if (Math.abs(ex - centerX) > SCAN_RADIUS || Math.abs(ez - centerZ) > SCAN_RADIUS) continue;

            int cellX = Math.floorDiv(ex, CELL_SIZE) * CELL_SIZE;
            int cellZ = Math.floorDiv(ez, CELL_SIZE) * CELL_SIZE;
            BlockPos cell = new BlockPos(cellX, 0, cellZ);
            int entityScore = 0;

            String entityName = e.getClass().getSimpleName();
            if (entityName.contains("Villager") || entityName.contains("Minecart") || entityName.contains("Boat") || entityName.contains("ArmorStand")) {
                entityScore += 100;
            }

            if (e instanceof ItemEntity) {
                entityScore += 50;
            } else if (e instanceof ExperienceOrb) {
                entityScore += 70;
            } else if (isEntityType(e, ARROW_ID) || isEntityType(e, SPECTRAL_ARROW_ID)) {
                entityScore += 30;
            }

            if (e instanceof LivingEntity living) {
                if (living.hasCustomName()) {
                    entityScore += 80;
                }
                if (living instanceof TamableAnimal pet && pet.isTame()) {
                    entityScore += 80;
                }

                if (living instanceof Mob mob) {
                    entityScore += scoreMobEquipment(mob);
                    int id = mob.getId();
                    seenMobIds.add(id);
                    Vec3 currentPos = mob.position();
                    Vec3 prevPos = lastMobPositions.put(id, currentPos);
                    if (prevPos != null) {
                        double movedSqr = currentPos.distanceToSqr(prevPos);
                        double distToMe = mob.distanceTo(clientPlayer);
                        double awakeThreshold = (mob instanceof Enemy) ? 32.0 : 24.0;
                        if (distToMe > awakeThreshold && movedSqr > 0.04 && movedSqr < 100.0) {
                            entityScore += 15;
                        }
                    }

                    if (mob instanceof Enemy && !isEntityType(mob, PHANTOM_ID)) {
                        double distToMe = mob.distanceTo(clientPlayer);
                        boolean likelyLookingDownAtMe = clientPlayer.getY() < mob.getY() - 3.0 && distToMe < 20.0;

                        if (mob.getXRot() > 45.0F && !likelyLookingDownAtMe) {
                            entityScore += 20;
                            if (drawnLookLines < MAX_LOOK_LINES) {
                                drawLookLine(level, mob, PURPLE_DUST);
                                drawnLookLines++;
                            }
                        } else if (mob.isAggressive() && distToMe > 16.0) {
                            Vec3 toMeRaw = clientPlayer.position().subtract(mob.position());
                            if (toMeRaw.lengthSqr() > 1.0E-6) {
                                Vec3 look = Vec3.directionFromRotation(mob.getXRot(), mob.getYHeadRot());
                                Vec3 toMe = toMeRaw.normalize();
                                if (look.dot(toMe) < 0.25) {
                                    entityScore += 25;
                                    if (drawnLookLines < MAX_LOOK_LINES) {
                                        drawLookLine(level, mob, CYAN_DUST);
                                        drawnLookLines++;
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (entityScore > 0) {
                liveCellScores.merge(cell, entityScore, Integer::sum);
                if (!hotspotSurfaceY.containsKey(cell)) {
                    int midX = cellX + (CELL_SIZE / 2);
                    int midZ = cellZ + (CELL_SIZE / 2);
                    if (level.getChunkSource().hasChunk(midX >> 4, midZ >> 4)) {
                        int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, midX, midZ);
                        if (sy > level.getMinY()) {
                            hotspotSurfaceY.put(cell, sy);
                        }
                    } else {
                        hotspotSurfaceY.put(cell, e.getBlockY());
                    }
                }
            }
        }

        lastMobPositions.keySet().retainAll(seenMobIds);

        boolean scoresUpdated = false;
        for (Map.Entry<BlockPos, Integer> entry : liveCellScores.entrySet()) {
            BlockPos cell = entry.getKey();
            int score = entry.getValue();
            int prevBest = hotspotScores.getOrDefault(cell, 0);
            if (score > prevBest) {
                hotspotScores.put(cell, score);
                scoresUpdated = true;
            }
            if (score > currentBestScore) {
                currentBestScore = score;
                currentBestHotspot = cell;
            }
            if (score >= MARK_SCORE_THRESHOLD) {
                recordMark(level, clientPlayer, cell, score);
            }
        }
    }

    private static int scoreMobEquipment(Mob mob) {
        int score = 0;
        boolean hasArmor = false;
        boolean hasEnchanted = false;

        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack stack = mob.getItemBySlot(slot);
            if (!stack.isEmpty()) {
                hasArmor = true;
                if (stack.isEnchanted()) hasEnchanted = true;
            }
        }

        ItemStack mainHand = mob.getItemBySlot(EquipmentSlot.MAINHAND);
        boolean hasUnusualMainHand = !mainHand.isEmpty() && !isCommonNaturalMobItem(mainHand);
        if (!mainHand.isEmpty() && mainHand.isEnchanted()) hasEnchanted = true;

        ItemStack offHand = mob.getItemBySlot(EquipmentSlot.OFFHAND);
        boolean hasOffHand = !offHand.isEmpty() && !offHand.is(Items.NAUTILUS_SHELL);
        if (!offHand.isEmpty() && offHand.isEnchanted()) hasEnchanted = true;

        if (hasArmor || hasUnusualMainHand || hasOffHand) score += 40;
        if (hasEnchanted) score += 20;
        return score;
    }

    private static boolean isEntityType(Entity entity, String id) {
        return id.equals(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
    }

    private static boolean isCommonNaturalMobItem(ItemStack stack) {
        return stack.is(Items.BOW) || stack.is(Items.CROSSBOW) || stack.is(Items.TRIDENT)
            || stack.is(Items.GOLDEN_SWORD) || stack.is(Items.STONE_SWORD) || stack.is(Items.IRON_AXE)
            || stack.is(Items.IRON_SHOVEL) || stack.is(Items.FISHING_ROD) || stack.is(Items.NAUTILUS_SHELL);
    }

    private static void recordMark(ClientLevel level, Player self, BlockPos cell, int score) {
        int mx = cell.getX() + (CELL_SIZE / 2);
        int mz = cell.getZ() + (CELL_SIZE / 2);
        Integer existing = markedHotspots.get(cell);

        int fallbackY = hotspotSurfaceY.getOrDefault(cell, level.getSeaLevel());
        int sy = getCachedSurfaceY(level, markedSurfaceY, cell, mx, mz, fallbackY);

        if (existing == null) {
            if (markedHotspots.size() >= MAX_MARKS) {
                Iterator<Map.Entry<BlockPos, Integer>> it = markedHotspots.entrySet().iterator();
                if (it.hasNext()) {
                    BlockPos oldest = it.next().getKey();
                    it.remove();
                    markedSurfaceY.remove(oldest);
                }
            }
            markedHotspots.put(cell, score);
            self.sendSystemMessage(Component.literal("§6[Croxy MARK] Score " + score + " at X:" + mx + " Y:" + sy + " Z:" + mz));
        } else if (score > existing) {
            markedHotspots.put(cell, score);
        }
    }

    private static void drawLookLine(ClientLevel level, Mob mob, DustParticleOptions dust) {
        Vec3 start = mob.getEyePosition();
        Vec3 dir = Vec3.directionFromRotation(mob.getXRot(), mob.getYHeadRot());

        for (double d = 1.0; d <= 8.0; d += 1.0) {
            Vec3 pos = start.add(dir.scale(d));
            level.addAlwaysVisibleParticle(dust, pos.x, pos.y, pos.z, 0.0, 0.0, 0.0);
        }
    }

    private static int getCachedSurfaceY(ClientLevel level, Map<BlockPos, Integer> cache, BlockPos cell, int bx, int bz, int fallbackY) {
        if (level.getChunkSource().hasChunk(bx >> 4, bz >> 4)) {
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            if (sy > level.getMinY()) {
                cache.put(cell, sy);
                return sy;
            }
        }
        return cache.getOrDefault(cell, fallbackY);
    }
}
