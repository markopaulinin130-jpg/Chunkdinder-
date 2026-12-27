package com.he.rclientv1;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

public class RclientMod implements ClientModInitializer {
    public static final RadarTracker TRACKER = new RadarTracker();
    public static final DeepslateScanner SCANNER = new DeepslateScanner();

    private static boolean splashShown = false;

    private static final KeyMapping TOGGLE_KEY = new KeyMapping(
        "key.rclientv1.toggle",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_R,
        KeyMapping.Category.register(Identifier.fromNamespaceAndPath("rclientv1", "keys"))
    );

    @Override
    public void onInitializeClient() {
        KeyMappingHelper.registerKeyMapping(TOGGLE_KEY);

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.player == null) return;

            // Show splash screen once on first title screen
            if (!splashShown && mc.screen instanceof TitleScreen) {
                splashShown = true;
                mc.setScreen(new RClientSplashScreen());
                return;
            }

            if (TOGGLE_KEY.consumeClick()) {
                RadarConfig.enabled = !RadarConfig.enabled;
                String msg = RadarConfig.enabled ? "§aRclient.v1 ON" : "§cRclient.v1 OFF";
                mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(msg));
            }

            if (RadarConfig.enabled) {
                TRACKER.tick(mc);
                SCANNER.tick(mc);
            }
        });

        // Init particle-based renderer
        RadarRenderer.init();

        // Register HUD overlay
        HudElementRegistry.attachElementAfter(
            VanillaHudElements.CHAT,
            Identifier.fromNamespaceAndPath("rclientv1", "overlay"),
            RclientMod::renderHud
        );
    }

    private static void renderHud(GuiGraphicsExtractor guiGraphics, DeltaTracker deltaTracker) {
        if (RadarConfig.enabled && RadarConfig.hud) {
            try {
                RadarHud.render(guiGraphics);
            } catch (Exception ignored) {}
        }
    }
}
