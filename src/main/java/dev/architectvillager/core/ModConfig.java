package dev.architectvillager.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** config/architectvillager.json. Read on the server only; the API key never reaches clients. */
public final class ModConfig {
    public String provider = "none";          // none | gemini | openai | ollama
    public String apiKey = "";                // or environment variable ARCHITECT_API_KEY
    public String model = "";                 // empty = provider default
    public String baseUrl = "";               // empty = provider default
    public int requestTimeoutSeconds = 120;
    public int blocksPerTick = 2;             // 1..3
    public int maxBlocks = 4000;
    public int maxDimension = 32;
    public int maxActiveBuilds = 3;
    public int requestCooldownSeconds = 5;
    public int buildCooldownSeconds = 60;
    public boolean restrictRareBlocks = true;
    public List<String> extraBlacklist = new ArrayList<>();
    public boolean spawnInVillages = true;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** A broken file is left untouched so the owner can fix it; defaults are used meanwhile. */
    public static ModConfig load(Path file) throws IOException {
        if (Files.exists(file)) {
            ModConfig c = GSON.fromJson(Files.readString(file), ModConfig.class);
            return (c == null ? new ModConfig() : c).clamp();
        }
        ModConfig c = new ModConfig();
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(file, GSON.toJson(c));
        return c;
    }

    public ModConfig clamp() {
        blocksPerTick = Math.max(1, Math.min(3, blocksPerTick));
        maxBlocks = Math.max(50, Math.min(20000, maxBlocks));
        maxDimension = Math.max(8, Math.min(48, maxDimension));
        maxActiveBuilds = Math.max(1, Math.min(8, maxActiveBuilds));
        requestTimeoutSeconds = Math.max(10, Math.min(600, requestTimeoutSeconds));
        if (provider == null) provider = "none";
        if (apiKey == null) apiKey = "";
        if (model == null) model = "";
        if (baseUrl == null) baseUrl = "";
        if (extraBlacklist == null) extraBlacklist = new ArrayList<>();
        return this;
    }

    public String resolvedKey() {
        if (!apiKey.isBlank()) return apiKey.trim();
        String env = System.getenv("ARCHITECT_API_KEY");
        return env == null ? "" : env.trim();
    }

    public boolean aiEnabled() {
        return switch (provider.toLowerCase()) {
            case "ollama" -> true;
            case "gemini", "openai" -> !resolvedKey().isEmpty();
            default -> false;
        };
    }
}
