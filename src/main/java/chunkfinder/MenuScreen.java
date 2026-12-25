package chunkfinder;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

public class MenuScreen extends Screen {
    private static final int WIDTH = 230;
    private static final int HEIGHT = 208;
    private static final int PAD = 10;
    private static final int GAP = 10;
    private static final int SLIDER_ROW = 20;
    private static final int TOGGLE_ROW = 14;

    private static final int BACKGROUND = 0xF01A1026;
    private static final int HEADER = 0xFF100A18;
    private static final int ACCENT = 0xFFD600FF;
    private static final int TRACK = 0xFF3A2C48;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int MUTED = 0xFFA99BB8;

    private record Slider(String label, int x, int y, int width, int min, int max, IntSupplier get, IntConsumer set) {}
    private record Toggle(String label, int x, int y, int width, BooleanSupplier get, Consumer<Boolean> set) {}

    private final Config config;
    private final Scanner scanner;
    private final List<Slider> sliders = new ArrayList<>();
    private final List<Toggle> toggles = new ArrayList<>();
    private Slider dragging;
    private boolean lightTab;
    private int left;
    private int top;

    public MenuScreen(Config config, Scanner scanner) {
        super(Text.literal("ChunkFinder"));
        this.config = config;
        this.scanner = scanner;
    }

    @Override
    protected void init() {
        sliders.clear();
        toggles.clear();
        dragging = null;
        left = (width - WIDTH) / 2;
        top = Math.max(0, (height - HEIGHT) / 2);

        int x = left + PAD;
        int full = WIDTH - PAD * 2;
        int column = (full - GAP) / 2;
        int right = x + column + GAP;

        int y = top + 26;
        if (lightTab) {
            slider("Render Radius", x, y, full, 1, 16, () -> config.lightRadius, v -> config.lightRadius = v);
            slider("Minimum Light", x, y + SLIDER_ROW, full, 1, 15, () -> config.minLight, v -> config.minLight = v);
            slider("Color", x, y + SLIDER_ROW * 2, full, 0, 359, () -> config.lightHue, v -> config.lightHue = v);
            slider("Min Geode Size", x, y + SLIDER_ROW * 3, full, 50, 600, () -> config.geodeSize, v -> config.geodeSize = v);
            y += SLIDER_ROW * 4 + 2;
            toggle("Enabled", x, y, column, () -> config.lightDebug, v -> config.lightDebug = v);
            toggle("Denoise", right, y, column, () -> config.denoise, v -> config.denoise = v);
            return;
        }

        slider("Simulation Distance", x, y, full, 1, 12, () -> config.simulationDistance, v -> config.simulationDistance = v);
        slider("Sensitivity", x, y + SLIDER_ROW, full, 1, 10, () -> config.sensitivity, v -> config.sensitivity = v);
        slider("Alpha", x, y + SLIDER_ROW * 2, full, 0, 255, () -> config.alpha, v -> config.alpha = v);
        slider("Render Height", x, y + SLIDER_ROW * 3, full, -64, 320, () -> config.renderY, v -> config.renderY = v);

        y += SLIDER_ROW * 4 + 2;
        toggle("Enabled", x, y, column, () -> config.enabled, v -> config.enabled = v);
        toggle("Chat Notify", right, y, column, () -> config.notify, v -> config.notify = v);
        toggle("Smart Adjust", x, y + TOGGLE_ROW, column, () -> config.smartAdjustment, v -> config.smartAdjustment = v);
        toggle("Skip My Growth", right, y + TOGGLE_ROW, column, () -> config.skipOwnGrowth, v -> config.skipOwnGrowth = v);

        y += TOGGLE_ROW * 2 + 14;
        signal("Kelp", x, y, column, () -> config.kelp, v -> config.kelp = v);
        signal("Cave Vines", x, y + TOGGLE_ROW, column, () -> config.caveVines, v -> config.caveVines = v);
        signal("Vines", x, y + TOGGLE_ROW * 2, column, () -> config.vines, v -> config.vines = v);
        signal("Amethyst", x, y + TOGGLE_ROW * 3, column, () -> config.amethyst, v -> config.amethyst = v);
        signal("Bamboo", right, y, column, () -> config.bamboo, v -> config.bamboo = v);
        signal("Cocoa", right, y + TOGGLE_ROW, column, () -> config.cocoa, v -> config.cocoa = v);
        signal("Bee Nest", right, y + TOGGLE_ROW * 2, column, () -> config.beeNest, v -> config.beeNest = v);
        signal("Rot. Deepslate", right, y + TOGGLE_ROW * 3, column, () -> config.rotatedDeepslate, v -> config.rotatedDeepslate = v);
    }

    private void slider(String label, int x, int y, int width, int min, int max, IntSupplier get, IntConsumer set) {
        sliders.add(new Slider(label, x, y, width, min, max, get, set));
    }

    private void toggle(String label, int x, int y, int width, BooleanSupplier get, Consumer<Boolean> set) {
        toggles.add(new Toggle(label, x, y, width, get, set));
    }

    /** Changing a signal changes every score, so old results are dropped. */
    private void signal(String label, int x, int y, int width, BooleanSupplier get, Consumer<Boolean> set) {
        toggle(label, x, y, width, get, v -> {
            set.accept(v);
            scanner.reset();
        });
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        super.render(context, mouseX, mouseY, deltaTicks);

        context.fill(left, top, left + WIDTH, top + HEIGHT, BACKGROUND);
        context.fill(left, top, left + WIDTH, top + 18, HEADER);
        context.fill(left, top + 18, left + WIDTH, top + 20, ACCENT);
        int half = left + WIDTH / 2;
        context.fill(lightTab ? half : left, top + 16, lightTab ? left + WIDTH : half, top + 18, TEXT);
        context.drawTextWithShadow(textRenderer, "ChunkFinder", left + PAD, top + 5, lightTab ? MUTED : TEXT);
        context.drawTextWithShadow(textRenderer, "Light Debug", half + PAD, top + 5, lightTab ? TEXT : MUTED);

        for (Slider s : sliders) {
            int value = s.get.getAsInt();
            int knob = s.x + Math.round((float) (value - s.min) / (s.max - s.min) * s.width);
            context.drawTextWithShadow(textRenderer, s.label + ": " + value, s.x, s.y, TEXT);
            context.fill(s.x, s.y + 12, s.x + s.width, s.y + 14, TRACK);
            context.fill(s.x, s.y + 12, knob, s.y + 14, ACCENT);
            if (s.label.equals("Color")) {
                int swatch = 0xFF000000 | MathHelper.hsvToRgb(value / 360f, 1f, 1f);
                context.fill(s.x + s.width - 18, s.y, s.x + s.width, s.y + 8, swatch);
            }
            context.fill(knob - 2, s.y + 10, knob + 2, s.y + 16, TEXT);
        }

        if (!lightTab) context.drawTextWithShadow(textRenderer, "Signals", left + PAD, toggles.get(3).y - 12, MUTED);

        for (Toggle t : toggles) {
            boolean on = t.get.getAsBoolean();
            int end = t.x + t.width;
            context.drawTextWithShadow(textRenderer, t.label, t.x, t.y + 1, TEXT);
            context.fill(end - 18, t.y, end, t.y + 10, on ? ACCENT : TRACK);
            int knob = on ? end - 9 : end - 17;
            context.fill(knob, t.y + 1, knob + 8, t.y + 9, TEXT);
        }
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        double mx = click.x();
        double my = click.y();

        if (mx >= left && mx < left + WIDTH && my >= top && my < top + 20) {
            lightTab = mx >= left + WIDTH / 2.0;
            init();
            return true;
        }

        for (Slider s : sliders) {
            if (mx >= s.x - 4 && mx <= s.x + s.width + 4 && my >= s.y && my < s.y + SLIDER_ROW) {
                dragging = s;
                drag(mx);
                return true;
            }
        }
        for (Toggle t : toggles) {
            if (mx >= t.x && mx <= t.x + t.width && my >= t.y - 2 && my < t.y - 2 + TOGGLE_ROW) {
                t.set.accept(!t.get.getAsBoolean());
                return true;
            }
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseDragged(Click click, double offsetX, double offsetY) {
        if (dragging == null) return super.mouseDragged(click, offsetX, offsetY);
        drag(click.x());
        return true;
    }

    @Override
    public boolean mouseReleased(Click click) {
        dragging = null;
        return super.mouseReleased(click);
    }

    private void drag(double mouseX) {
        double amount = Math.clamp((mouseX - dragging.x) / dragging.width, 0.0, 1.0);
        dragging.set.accept((int) Math.round(dragging.min + amount * (dragging.max - dragging.min)));
    }

    @Override
    public void removed() {
        config.save();
        super.removed();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
