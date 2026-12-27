package com.he.rclientv1;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.Util;
import net.minecraft.util.Mth;
import com.mojang.blaze3d.systems.RenderSystem;

public class RClientSplashScreen extends Screen {
    private static final Identifier LOGO = Identifier.fromNamespaceAndPath("rclientv1", "textures/gui/rclient_logo.png");
    private static final long DURATION_MS = 3400L;
    private static final long FADE_IN_MS = 900L;
    private static final long FADE_OUT_MS = 600L;
    private static final long SHEEN_START = 700L;
    private static final long SHEEN_LEN = 1100L;

    private long startMs;
    private boolean closing = false;

    public RClientSplashScreen() { super(Component.literal("Rclient.v1")); }

    @Override protected void init() { this.startMs = Util.getMillis(); }

    @Override
    public void render(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
        long now = Util.getMillis();
        long t = now - startMs;

        // Dark background
        ctx.fill(0, 0, width, height, 0xFF0A0A0C);

        float fadeIn = easeOutCubic(Mth.clamp((float) t / FADE_IN_MS, 0f, 1f));
        float fadeOut = 1f;
        if (t > DURATION_MS - FADE_OUT_MS) {
            fadeOut = 1f - easeInCubic(Mth.clamp((float) (t - (DURATION_MS - FADE_OUT_MS)) / FADE_OUT_MS, 0f, 1f));
        }
        float alpha = fadeIn * fadeOut;

        // Progress bar
        int barW = 220, barH = 4;
        int bx = (width - barW) / 2, by = height - 60;
        float prog = Mth.clamp((float) t / (DURATION_MS - FADE_OUT_MS), 0f, 1f);

        int alphaInt = (int)(alpha * 255) & 0xFF;
        ctx.fill(bx, by, bx + barW, by + barH, (alphaInt / 3) << 24 | 0xFFFFFF);
        ctx.fill(bx, by, bx + (int) (barW * prog), by + barH, (alphaInt << 24) | 0xFFFFFF);

        // Label
        String label = "initializing rclient.v1";
        int lw = this.font.width(label);
        int labelColor = (alphaInt << 24) | 0xAAAAAA;
        ctx.text(this.font, label, (width - lw) / 2, by - 14, labelColor);

        // Title text instead of texture (in case texture is missing)
        String title = "RCLIENT.V1";
        int titleW = this.font.width(title);
        int titleColor = (alphaInt << 24) | 0xFFFFFF;
        ctx.text(this.font, title, (width - titleW) / 2, height / 2 - 4, titleColor);

        if (!closing && t >= DURATION_MS) {
            closing = true;
            if (minecraft != null) minecraft.setScreen(new TitleScreen());
        }
        super.render(ctx, mouseX, mouseY, delta);
    }

    @Override public boolean shouldPause() { return false; }
    @Override public void close() {
        if (Util.getMillis() - startMs > 300 && minecraft != null) minecraft.setScreen(new TitleScreen());
    }
    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) { close(); return true; }
    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) { close(); return true; }

    private static float easeOutCubic(float x) { return 1f - (float) Math.pow(1f - x, 3); }
    private static float easeInCubic(float x) { return x * x * x; }
}
