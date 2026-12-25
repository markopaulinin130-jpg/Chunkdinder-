package chunkfinder;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Settings, saved to config/chunkfinder.json. */
public class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("chunkfinder.json");

    public boolean enabled = true;
    public int simulationDistance = 11;
    public int sensitivity = 4;
    public boolean smartAdjustment = true;
    public boolean notify = true;
    public boolean skipOwnGrowth = true;
    public int alpha = 80;
    public int renderY = 64;

    public boolean kelp = true;
    public boolean caveVines = true;
    public boolean vines = true;
    public boolean amethyst = true;
    public boolean bamboo = true;
    public boolean cocoa = true;
    public boolean beeNest = true;
    public boolean rotatedDeepslate = true;

    public boolean lightDebug = false;
    public boolean denoise = true;
    public int lightRadius = 8;
    public int minLight = 1;
    public int lightHue = 285;
    public int geodeSize = 250;

    public static Config load() {
        try {
            if (Files.exists(FILE)) {
                Config config = GSON.fromJson(Files.readString(FILE), Config.class);
                if (config != null) {
                    config.simulationDistance = Math.clamp(config.simulationDistance, 1, 12);
                    config.sensitivity = Math.clamp(config.sensitivity, 1, 10);
                    config.alpha = Math.clamp(config.alpha, 0, 255);
                    config.renderY = Math.clamp(config.renderY, -64, 320);
                    config.lightRadius = Math.clamp(config.lightRadius, 1, 16);
                    config.minLight = Math.clamp(config.minLight, 1, 15);
                    config.lightHue = Math.clamp(config.lightHue, 0, 359);
                    config.geodeSize = Math.clamp(config.geodeSize, 50, 600);
                    return config;
                }
            }
        } catch (IOException | JsonParseException e) {
            System.err.println("[ChunkFinder] Could not read settings, using defaults: " + e);
        }
        return new Config();
    }

    public void save() {
        try {
            Files.writeString(FILE, GSON.toJson(this));
        } catch (IOException e) {
            System.err.println("[ChunkFinder] Could not save settings: " + e);
        }
    }
}
