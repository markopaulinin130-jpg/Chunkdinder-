package com.example.amethyst.client;

import com.mojang.blaze3d.platform.InputConstants.Type;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.Load;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.Unload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.EndTick;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.BeforeGizmos;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping.Category;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class AmethystScannerClient implements ClientModInitializer {
   private static final int RED = -53200;
   private static final int SURFACE_LIMIT = 24;
   private static final int REQUIRED_BUDS = 4;
   private static final int LINK_DISTANCE = 16;
   private static final GizmoStyle RED_BOX = GizmoStyle.strokeAndFill(-53200, 3.0F, 1090465840);
   private static final Category CATEGORY = Category.register(Identifier.fromNamespaceAndPath("amethyst_scanner", "scanner"));
   private static AmethystScannerClient instance;
   private final Map<Long, LevelChunk> loaded = new HashMap<>();
   private final Map<Long, AmethystScannerClient.CachedChunk> cache = new HashMap<>();
   private final Map<Long, LevelChunk> queued = new HashMap<>();
   private final ArrayDeque<LevelChunk> queue = new ArrayDeque<>();
   private ClientLevel level;
   private List<BlockPos> deposits = List.of();
   private List<AABB> red = List.of();
   private Vec3 lastFocus;
   private boolean enabled;
   private boolean dirty;
   private int radius = -1;
   private int centerX;
   private int centerZ;
   private int ticks;
   private int foundCount;

   public void onInitializeClient() {
      instance = this;
      KeyMapping toggle = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.amethyst_scanner.toggle", Type.KEYBOARD, 14, CATEGORY));
      ClientChunkEvents.CHUNK_LOAD.register((Load)(world, chunk) -> {
         if (this.level != world) {
            this.switchWorld(world);
         }

         ChunkPos cp = chunk.getPos();
         long key = key(cp.x(), cp.z());
         this.loaded.put(key, chunk);
         if (this.cache.remove(key) != null) {
            this.dirty = true;
         }

         if (this.enabled && this.inRange(cp.x(), cp.z())) {
            this.enqueue(chunk);
         }
      });
      ClientChunkEvents.CHUNK_UNLOAD.register((Unload)(world, chunk) -> {
         if (this.level == world) {
            ChunkPos cp = chunk.getPos();
            long key = key(cp.x(), cp.z());
            if (this.loaded.remove(key, chunk)) {
               this.cache.remove(key);
               this.queued.remove(key, chunk);
               this.dirty = true;
            }
         }
      });
      ClientTickEvents.END_CLIENT_TICK.register((EndTick)client -> {
         while (toggle.consumeClick()) {
            if (client.player != null && client.level != null && client.gui.screen() == null) {
               this.enabled = !this.enabled;
               this.clearScan();
               if (this.enabled) {
                  this.seed(client);
               }

               client.player.sendOverlayMessage(Component.literal("Amethyst Scanner: " + (this.enabled ? "ON" : "OFF")));
            }
         }

         this.update(client);
      });
      LevelRenderEvents.BEFORE_GIZMOS.register((BeforeGizmos)context -> this.render(Minecraft.getInstance()));
      HudElementRegistry.addLast(
         Identifier.fromNamespaceAndPath("amethyst_scanner", "status"),
         (graphics, delta) -> {
            Minecraft client = Minecraft.getInstance();
            if (this.enabled && client.level != null && client.level == this.level && client.gui.screen() == null) {
               graphics.text(
                  client.font,
                  "Large buds: " + this.foundCount + " | groups of 4+: " + this.deposits.size() + " | scanning: " + this.queued.size(),
                  8,
                  8,
                  -53200,
                  true
               );
            }
         }
      );
   }

   static boolean isOn() {
      return instance != null && instance.enabled;
   }

   static void toggleFromMenu(Minecraft client) {
      if (instance == null || client.player == null || client.level == null) return;
      instance.enabled = !instance.enabled;
      instance.clearScan();
      if (instance.enabled) instance.seed(client);
   }

   private void switchWorld(ClientLevel world) {
      this.level = world;
      this.loaded.clear();
      this.clearScan();
      this.radius = -1;
   }

   private void clearScan() {
      this.cache.clear();
      this.queue.clear();
      this.queued.clear();
      this.deposits = List.of();
      this.red = List.of();
      this.foundCount = 0;
      this.lastFocus = null;
      this.radius = -1;
      this.dirty = true;
   }

   private void seed(Minecraft client) {
      if (client.level != this.level) {
         this.switchWorld(client.level);
      }

      int cx = client.player.blockPosition().getX() >> 4;
      int cz = client.player.blockPosition().getZ() >> 4;
      int distance = Math.max(2, client.options.getEffectiveRenderDistance());

      for (int x = cx - distance; x <= cx + distance; x++) {
         for (int z = cz - distance; z <= cz + distance; z++) {
            LevelChunk chunk = this.level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
            if (chunk != null) {
               this.loaded.put(key(x, z), chunk);
            }
         }
      }
   }

   private void update(Minecraft client) {
      if (client.level != this.level) {
         this.switchWorld(client.level);
         if (this.enabled && client.level != null && client.player != null) {
            this.seed(client);
         }
      }

      if (this.enabled && this.level != null && client.player != null) {
         this.ticks++;
         int cx = client.player.blockPosition().getX() >> 4;
         int cz = client.player.blockPosition().getZ() >> 4;
         int distance = Math.max(2, client.options.getEffectiveRenderDistance());
         if (this.radius != distance || this.centerX != cx || this.centerZ != cz) {
            this.radius = distance;
            this.centerX = cx;
            this.centerZ = cz;
            this.rebuildQueue();
            this.dirty = true;
         }

         long deadline = System.nanoTime() + 1500000L;
         int scanned = 0;

         while (!this.queue.isEmpty() && scanned < 12 && (scanned == 0 || System.nanoTime() < deadline)) {
            LevelChunk chunk = this.queue.removeFirst();
            ChunkPos cp = chunk.getPos();
            long key = key(cp.x(), cp.z());
            if (this.queued.get(key) == chunk) {
               this.queued.remove(key);
               if (this.loaded.get(key) == chunk && this.inRange(cp.x(), cp.z())) {
                  Set<BlockPos> buds = findLargeBuds(chunk, cp.x(), cp.z());
                  this.cache.put(key, new AmethystScannerClient.CachedChunk(chunk, buds));
                  if (!buds.isEmpty()) {
                     this.dirty = true;
                  }

                  scanned++;
               }
            }
         }

         Vec3 focus = client.player.position();
         if (this.ticks % 10 == 0
            && (
               !this.dirty && (this.lastFocus == null || this.lastFocus.distanceToSqr(focus) >= 64.0)
                  || this.dirty && (this.queue.isEmpty() || this.ticks % 40 == 0)
            )) {
            this.rebuildMarkers(focus);
         }
      }
   }

   private boolean inRange(int x, int z) {
      return this.radius >= 0 && Math.abs(x - this.centerX) <= this.radius && Math.abs(z - this.centerZ) <= this.radius;
   }

   private void enqueue(LevelChunk chunk) {
      ChunkPos cp = chunk.getPos();
      long key = key(cp.x(), cp.z());
      if (this.queued.get(key) != chunk && (!this.cache.containsKey(key) || this.cache.get(key).chunk != chunk)) {
         this.queued.put(key, chunk);
         this.queue.addLast(chunk);
      }
   }

   private void rebuildQueue() {
      this.queue.clear();
      this.queued.clear();
      List<LevelChunk> candidates = new ArrayList<>();

      for (LevelChunk chunk : this.loaded.values()) {
         ChunkPos cp = chunk.getPos();
         if (this.inRange(cp.x(), cp.z())) {
            candidates.add(chunk);
         }
      }

      candidates.sort(Comparator.comparingInt(chunkx -> {
         ChunkPos cpx = chunkx.getPos();
         int dx = cpx.x() - this.centerX;
         int dz = cpx.z() - this.centerZ;
         return dx * dx + dz * dz;
      }));

      for (LevelChunk chunkx : candidates) {
         this.enqueue(chunkx);
      }
   }

   private static Set<BlockPos> findLargeBuds(LevelChunk chunk, int cx, int cz) {
      Set<BlockPos> found = new HashSet<>();
      LevelChunkSection[] sections = chunk.getSections();

      for (int s = 0; s < sections.length; s++) {
         LevelChunkSection section = sections[s];
         if (section.maybeHas(state -> state.is(Blocks.LARGE_AMETHYST_BUD))) {
            int baseY = chunk.getMinY() + (s << 4);

            for (int y = 0; y < 16; y++) {
               for (int x = 0; x < 16; x++) {
                  for (int z = 0; z < 16; z++) {
                     if (section.getBlockState(x, y, z).is(Blocks.LARGE_AMETHYST_BUD)) {
                        found.add(new BlockPos((cx << 4) + x, baseY + y, (cz << 4) + z));
                     }
                  }
               }
            }
         }
      }

      return found;
   }

   public static void blockUpdated(ClientLevel world, BlockPos pos, BlockState before, BlockState after) {
      boolean wasBud = before.is(Blocks.LARGE_AMETHYST_BUD);
      boolean isBud = after.is(Blocks.LARGE_AMETHYST_BUD);
      if (instance != null && instance.enabled && instance.level == world && wasBud != isBud) {
         AmethystScannerClient.CachedChunk cached = instance.cache.get(key(pos.getX() >> 4, pos.getZ() >> 4));
         if (cached != null) {
            if (isBud) {
               cached.buds.add(pos.immutable());
            } else {
               cached.buds.remove(pos);
            }

            instance.dirty = true;
         }
      }
   }

   private void rebuildMarkers(Vec3 focus) {
      if (this.dirty) {
         this.rebuildDeposits();
      }

      List<BlockPos> surfaces = new ArrayList<>(this.deposits);
      surfaces.sort(Comparator.comparingDouble(posx -> Vec3.atCenterOf(posx).distanceToSqr(focus)));
      List<AABB> boxes = new ArrayList<>();

      for (int i = 0; i < Math.min(24, surfaces.size()); i++) {
         BlockPos pos = surfaces.get(i);
         LevelChunk chunk = this.loaded.get(key(pos.getX() >> 4, pos.getZ() >> 4));
         if (chunk != null) {
            int top = surfaceY(chunk, pos.getX() & 15, pos.getZ() & 15);
            if (top >= chunk.getMinY()) {
               double x = pos.getX() + 0.5;
               double z = pos.getZ() + 0.5;
               double y = top + 1.02;
               boxes.add(new AABB(x - 1.5, y, z - 1.5, x + 1.5, y + 0.8, z + 1.5));
            }
         }
      }

      this.red = List.copyOf(boxes);
      this.lastFocus = focus;
      this.dirty = false;
   }

   private void rebuildDeposits() {
      Map<AmethystScannerClient.Cell, Integer> indices = new HashMap<>();
      List<List<BlockPos>> buckets = new ArrayList<>();
      this.foundCount = 0;

      for (AmethystScannerClient.CachedChunk cached : this.cache.values()) {
         ChunkPos cp = cached.chunk.getPos();
         if (this.inRange(cp.x(), cp.z()) && this.loaded.get(key(cp.x(), cp.z())) == cached.chunk) {
            for (BlockPos pos : cached.buds) {
               if (cached.chunk.getBlockState(pos).is(Blocks.LARGE_AMETHYST_BUD)) {
                  AmethystScannerClient.Cell cell = new AmethystScannerClient.Cell(
                     Math.floorDiv(pos.getX(), 8), Math.floorDiv(pos.getY(), 8), Math.floorDiv(pos.getZ(), 8)
                  );
                  Integer index = indices.get(cell);
                  if (index == null) {
                     index = buckets.size();
                     indices.put(cell, index);
                     buckets.add(new ArrayList<>());
                  }

                  buckets.get(index).add(pos);
                  this.foundCount++;
               }
            }
         }
      }

      int[] parent = new int[buckets.size()];
      Arrays.fill(parent, -1);

      for (Entry<AmethystScannerClient.Cell, Integer> entry : indices.entrySet()) {
         AmethystScannerClient.Cell cell = entry.getKey();
         int a = entry.getValue();

         for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
               for (int dz = -2; dz <= 2; dz++) {
                  Integer b = indices.get(new AmethystScannerClient.Cell(cell.x + dx, cell.y + dy, cell.z + dz));
                  if (b != null && b > a && root(parent, a) != root(parent, b) && near(buckets.get(a), buckets.get(b))) {
                     union(parent, a, b);
                  }
               }
            }
         }
      }

      Map<Integer, AmethystScannerClient.Group> groups = new HashMap<>();

      for (int i = 0; i < buckets.size(); i++) {
         AmethystScannerClient.Group group = groups.computeIfAbsent(root(parent, i), ignored -> new AmethystScannerClient.Group());

         for (BlockPos posx : buckets.get(i)) {
            group.add(posx);
         }
      }

      for (int i = 0; i < buckets.size(); i++) {
         AmethystScannerClient.Group group = groups.get(root(parent, i));
         if (group.count >= 4) {
            for (BlockPos posx : buckets.get(i)) {
               group.consider(posx);
            }
         }
      }

      List<BlockPos> result = new ArrayList<>();

      for (AmethystScannerClient.Group group : groups.values()) {
         if (group.count >= 4) {
            result.add(group.representative);
         }
      }

      this.deposits = List.copyOf(result);
   }

   private static boolean near(List<BlockPos> a, List<BlockPos> b) {
      for (BlockPos p : a) {
         for (BlockPos q : b) {
            int dx = p.getX() - q.getX();
            int dy = p.getY() - q.getY();
            int dz = p.getZ() - q.getZ();
            if (dx * dx + dy * dy + dz * dz <= 256) {
               return true;
            }
         }
      }

      return false;
   }

   private static int root(int[] parent, int i) {
      while (parent[i] >= 0) {
         if (parent[parent[i]] >= 0) {
            parent[i] = parent[parent[i]];
         }

         i = parent[i];
      }

      return i;
   }

   private static void union(int[] parent, int a, int b) {
      a = root(parent, a);
      b = root(parent, b);
      if (a != b) {
         if (parent[a] > parent[b]) {
            int tmp = a;
            a = b;
            b = tmp;
         }

         parent[a] += parent[b];
         parent[b] = a;
      }
   }

   private static int surfaceY(LevelChunk chunk, int x, int z) {
      if (chunk.hasPrimedHeightmap(Types.WORLD_SURFACE)) {
         return chunk.getHeight(Types.WORLD_SURFACE, x, z);
      } else {
         LevelChunkSection[] sections = chunk.getSections();

         for (int s = sections.length - 1; s >= 0; s--) {
            LevelChunkSection section = sections[s];
            if (!section.hasOnlyAir()) {
               for (int y = 15; y >= 0; y--) {
                  if (!section.getBlockState(x, y, z).isAir()) {
                     return chunk.getMinY() + (s << 4) + y;
                  }
               }
            }
         }

         return chunk.getMinY() - 1;
      }
   }

   private void render(Minecraft client) {
      if (this.enabled && client.level != null && client.level == this.level && client.player != null) {
         // Purple: a guess from activity alone. No buds need to be visible.
         for (long chunk : ActivityEstimator.longActiveChunks()) {
            double x = (int)(chunk >> 32) * 16.0, z = (int)chunk * 16.0, y = client.player.getY();
            Gizmos.cuboid(new AABB(x, y - 2, z, x + 16, y + 6, z + 16),
               GizmoStyle.strokeAndFill(0xFFB050FF, 3.0F, 0x30B050FF)).setAlwaysOnTop();
         }

         for (AABB box : this.red) {
            Gizmos.cuboid(box, RED_BOX).setAlwaysOnTop();
         }
      }
   }

   private static long key(int x, int z) {
      return (long)x << 32 | z & 4294967295L;
   }

   private record CachedChunk(LevelChunk chunk, Set<BlockPos> buds) {
   }

   private record Cell(int x, int y, int z) {
   }

   private static final class Group {
      int count;
      double x;
      double y;
      double z;
      double best = Double.POSITIVE_INFINITY;
      BlockPos representative;

      void add(BlockPos pos) {
         this.count++;
         this.x = this.x + pos.getX();
         this.y = this.y + pos.getY();
         this.z = this.z + pos.getZ();
      }

      void consider(BlockPos pos) {
         double dx = pos.getX() - this.x / this.count;
         double dy = pos.getY() - this.y / this.count;
         double dz = pos.getZ() - this.z / this.count;
         double distance = dx * dx + dy * dy + dz * dz;
         if (distance < this.best) {
            this.best = distance;
            this.representative = pos;
         }
      }
   }
}
