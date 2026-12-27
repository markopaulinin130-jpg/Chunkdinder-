package com.he.rclientv1;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.Collection;
import java.util.List;

public class RadarHud {
    private static final int BG = 0x88000000;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREEN = 0xFF55FF55;
    private static final int YELLOW = 0xFFFFFF55;
    private static final int RED = 0xFFFF5555;
    private static final int GRAY = 0xFFAAAAAA;
    private static final int CYAN = 0xFF55FFFF;

    public static void render(GuiGraphicsExtractor gfx) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        Font font = mc.font;

        int screenW = mc.getWindow().getGuiScaledWidth();
        int screenH = mc.getWindow().getGuiScaledHeight();

        // Title
        String title = "§bRclient.v1";
        int tw = font.width(title);
        gfx.fill(screenW - tw - 8, 2, screenW - 2, 14, BG);
        gfx.text(font, title, screenW - tw - 5, 4, WHITE);

        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();

        // Tracked players
        Collection<RadarTracker.Entry> targets = RclientMod.TRACKER.targets();
        int y = 18;
        if (!targets.isEmpty()) {
            String header = "§6Players (" + targets.size() + ")";
            int hw = font.width(header);
            gfx.fill(screenW - hw - 8, y, screenW - 2, y + 12, BG);
            gfx.text(font, header, screenW - hw - 5, y + 2, YELLOW);
            y += 14;

            for (RadarTracker.Entry e : targets) {
                double dist = e.distanceTo(px, py, pz);
                String afkTag = e.afk ? " §7[AFK]" : "";
                String line = String.format("§f%s §7%.0fm%s", e.name, dist, afkTag);
                int lw = font.width(line);
                gfx.fill(screenW - lw - 8, y, screenW - 2, y + 12, BG);
                gfx.text(font, line, screenW - lw - 5, y + 2, WHITE);
                y += 12;
            }
        }

        // Deepslate scanner results
        if (RadarConfig.scanDeepslate) {
            List<DeepslateScanner.Candidate> candidates = RclientMod.SCANNER.topCandidates();
            if (!candidates.isEmpty()) {
                y += 4;
                String scanHeader = "§dScan (" + candidates.size() + ")";
                int shw = font.width(scanHeader);
                gfx.fill(screenW - shw - 8, y, screenW - 2, y + 12, BG);
                gfx.text(font, scanHeader, screenW - shw - 5, y + 2, CYAN);
                y += 14;

                int shown = 0;
                for (DeepslateScanner.Candidate c : candidates) {
                    if (shown >= 5) break;
                    String cLine = String.format("§a[%d] §7(%d, %d) score=%d",
                        shown + 1, c.pos.x * 16, c.pos.z * 16, c.score);
                    int cw = font.width(cLine);
                    gfx.fill(screenW - cw - 8, y, screenW - 2, y + 12, BG);
                    gfx.text(font, cLine, screenW - cw - 5, y + 2, GREEN);
                    y += 12;
                    shown++;
                }
            }
        }
    }
}
