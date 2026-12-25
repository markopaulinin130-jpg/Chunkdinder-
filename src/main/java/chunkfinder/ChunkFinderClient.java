package chunkfinder;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.DrawStyle;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.world.debug.gizmo.GizmoDrawing;
import org.lwjgl.glfw.GLFW;

import java.util.List;

public class ChunkFinderClient implements ClientModInitializer {
    private static final int RGB = 0xD600FF;

    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final Config config = Config.load();
    private final Scanner scanner = new Scanner(config);
    private final LightDebug lightDebug = new LightDebug(config);

    @Override
    public void onInitializeClient() {
        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("chunkfinder", "main"));
        KeyBinding menuKey = KeyBindingHelper.registerKeyBinding(
            new KeyBinding("key.chunkfinder.menu", GLFW.GLFW_KEY_RIGHT_SHIFT, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (menuKey.wasPressed()) openMenu();
            scanner.tick();
            lightDebug.tick();
        });

        // Chat closes itself after a command runs, so the menu opens a moment later.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            dispatcher.register(ClientCommandManager.literal("chunkfinder").executes(context -> {
                mc.send(this::openMenu);
                return 1;
            }).then(ClientCommandManager.literal("ignore").executes(context -> {
                Scanner.Hit hit = scanner.ignoreNearest();
                context.getSource().sendFeedback(Text.literal(hit == null ? "No flagged chunk to ignore."
                    : "Ignoring chunk near X " + (hit.chunkX() * 16 + 8) + ", Z " + (hit.chunkZ() * 16 + 8) + "."));
                return 1;
            })).then(ClientCommandManager.literal("unignore").executes(context -> {
                scanner.clearIgnored();
                context.getSource().sendFeedback(Text.literal("Ignored chunks are shown again."));
                return 1;
            }))));

        WorldRenderEvents.BEFORE_DEBUG_RENDER.register(context -> {
            renderChunks();
            lightDebug.render();
        });
        HudElementRegistry.addLast(Identifier.of("chunkfinder", "list"), (context, tickCounter) -> renderHud(context));
    }

    private void openMenu() {
        mc.setScreen(new MenuScreen(config, scanner));
    }

    private void renderChunks() {
        if (!config.enabled || mc.world == null) return;

        double y = config.renderY;
        for (Scanner.Hit hit : scanner.hits()) {
            // Chunk origin to origin + 16 lands exactly on the F3+G chunk borders.
            double x = hit.chunkX() * 16.0;
            double z = hit.chunkZ() * 16.0;
            // Weak matches are fainter than strong ones.
            int fill = config.alpha * hit.strength() / 100;
            DrawStyle style = DrawStyle.filledAndStroked(0xFF000000 | RGB, 2f, (fill << 24) | RGB);
            GizmoDrawing.box(new Box(x, y, z, x + 16, y + 0.15, z + 16), style).ignoreOcclusion();
        }
    }

    /** In Minecraft, north is negative Z and east is positive X. */
    private static String direction(double dx, double dz) {
        String[] names = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return names[Math.floorMod(Math.round(Math.toDegrees(Math.atan2(dx, -dz)) / 45), 8)];
    }

    /** Lists the nearest flagged chunks in the top-left corner. */
    private void renderHud(DrawContext context) {
        if (mc.world == null || mc.player == null || mc.currentScreen instanceof MenuScreen) return;

        int y = 4;
        if (config.lightDebug) {
            context.drawTextWithShadow(mc.textRenderer, "Large geodes: " + lightDebug.geodeCount(), 4, y, 0xFFFFFFFF);
            y += 12;
        }
        if (!config.enabled) return;

        List<Scanner.Hit> hits = scanner.hits();
        context.drawTextWithShadow(mc.textRenderer, "ChunkFinder: " + hits.size(), 4, y, 0xFF000000 | RGB);
        for (Scanner.Hit hit : hits.subList(0, Math.min(5, hits.size()))) {
            y += 10;
            int x = hit.chunkX() * 16 + 8;
            int z = hit.chunkZ() * 16 + 8;
            int distance = (int) Math.hypot(x - mc.player.getX(), z - mc.player.getZ());
            context.drawTextWithShadow(mc.textRenderer, x + ", " + z + "  " + distance + "m " + direction(x - mc.player.getX(), z - mc.player.getZ())
                + "  " + hit.strength() + "%", 4, y, 0xFFFFFFFF);
        }
    }
}
