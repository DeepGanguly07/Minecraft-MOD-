package dev.architectvillager.server;

import dev.architectvillager.ArchitectMod;
import dev.architectvillager.ModContent;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.village.VillagerProfession;
import net.minecraft.world.poi.PointOfInterestStorage;
import java.util.List;

/**
 * Every 30 s, promotes one unemployed villager near a village bell if no Master Builder is around.
 * Level 2 stops vanilla from removing a profession that has no job site.
 */
public final class VillageSpawner {
    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!ArchitectMod.config.spawnInVillages || server.getTicks() % 600 != 0) return;
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) check(player);
        });
    }

    private static void check(ServerPlayerEntity player) {
        ServerWorld world = player.getServerWorld();
        long bells = world.getPointOfInterestStorage().count(
                type -> type.matchesId(Identifier.ofVanilla("meeting")),
                player.getBlockPos(), 64, PointOfInterestStorage.OccupationStatus.ANY);
        if (bells == 0) return;
        Box area = new Box(player.getBlockPos()).expand(96, 32, 96);
        List<VillagerEntity> villagers = world.getEntitiesByClass(VillagerEntity.class, area, VillagerEntity::isAlive);
        if (villagers.stream().anyMatch(v -> v.getVillagerData().getProfession() == ModContent.MASTER_BUILDER)) return;
        villagers.stream()
                .filter(v -> !v.isBaby() && v.getVillagerData().getProfession() == VillagerProfession.NONE)
                .findFirst().ifPresent(v -> {
                    v.setVillagerData(v.getVillagerData().withProfession(ModContent.MASTER_BUILDER).withLevel(2));
                    v.reinitializeBrain(world);
                    v.setPersistent();
                    ArchitectMod.LOG.info("A Master Builder settled at {} ({})", v.getBlockPos().toShortString(),
                            Registries.VILLAGER_PROFESSION.getId(ModContent.MASTER_BUILDER));
                });
    }
}
