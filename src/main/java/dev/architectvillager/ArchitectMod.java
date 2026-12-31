package dev.architectvillager;

import dev.architectvillager.core.ModConfig;
import dev.architectvillager.server.BuildManager;
import dev.architectvillager.server.ChatService;
import dev.architectvillager.server.VillageSpawner;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ArchitectMod implements ModInitializer {
    public static final String ID = "architectvillager";
    public static final Logger LOG = LoggerFactory.getLogger(ID);
    public static ModConfig config = new ModConfig();

    public static Identifier id(String path) { return Identifier.of(ID, path); }

    @Override
    public void onInitialize() {
        try {
            config = ModConfig.load(FabricLoader.getInstance().getConfigDir().resolve("architectvillager.json"));
        } catch (Exception e) {
            LOG.error("Could not read architectvillager.json, using defaults", e);
        }
        ModContent.register();
        ModPayloads.register();
        ChatService.register();
        BuildManager.register();
        VillageSpawner.register();
    }
}
