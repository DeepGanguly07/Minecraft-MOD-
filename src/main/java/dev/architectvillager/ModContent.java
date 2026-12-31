package dev.architectvillager;

import com.google.common.collect.ImmutableSet;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.world.poi.PointOfInterestHelper;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.sound.SoundEvents;
import net.minecraft.village.VillagerProfession;
import net.minecraft.world.poi.PointOfInterestType;
import java.util.function.Predicate;

public final class ModContent {
    public static final Block DRAFTING_TABLE =
            new Block(AbstractBlock.Settings.create().strength(2.5f).sounds(BlockSoundGroup.WOOD));
    private static final RegistryKey<PointOfInterestType> POI_KEY =
            RegistryKey.of(RegistryKeys.POINT_OF_INTEREST_TYPE, ArchitectMod.id("master_builder"));
    public static VillagerProfession MASTER_BUILDER;

    static void register() {
        Registry.register(Registries.BLOCK, ArchitectMod.id("drafting_table"), DRAFTING_TABLE);
        BlockItem item = Registry.register(Registries.ITEM, ArchitectMod.id("drafting_table"),
                new BlockItem(DRAFTING_TABLE, new Item.Settings()));
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FUNCTIONAL).register(entries -> entries.add(item));

        PointOfInterestHelper.register(ArchitectMod.id("master_builder"), 1, 1, DRAFTING_TABLE);
        Predicate<RegistryEntry<PointOfInterestType>> site = entry -> entry.matchesKey(POI_KEY);
        MASTER_BUILDER = Registry.register(Registries.VILLAGER_PROFESSION, ArchitectMod.id("master_builder"),
                new VillagerProfession("master_builder", site, site, ImmutableSet.of(), ImmutableSet.of(),
                        SoundEvents.ENTITY_VILLAGER_WORK_MASON));
    }
}
