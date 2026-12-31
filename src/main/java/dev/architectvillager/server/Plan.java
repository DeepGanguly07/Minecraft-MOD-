package dev.architectvillager.server;

import dev.architectvillager.core.Blueprint;
import dev.architectvillager.core.Substitutions;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.command.argument.BlockArgumentParser;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import java.util.*;

/** A blueprint turned into real block states. Created on the server thread. */
public record Plan(int id, String name, int sizeX, int sizeY, int sizeZ, Map<BlockPos, BlockState> blocks) {

    static Plan resolve(int id, Blueprint bp, Substitutions subs) {
        Map<String, BlockState> cache = new HashMap<>();
        Map<BlockPos, BlockState> out = new LinkedHashMap<>();
        for (Blueprint.Voxel v : bp.voxels()) {
            BlockState state = cache.computeIfAbsent(v.block(), spec -> parse(subs.apply(spec)));
            BlockPos pos = new BlockPos(v.x(), v.y(), v.z());
            // Partner halves are regenerated below, so ignore any that were supplied.
            if (state.contains(Properties.DOUBLE_BLOCK_HALF)
                    && state.get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) continue;
            if (state.getBlock() instanceof BedBlock && state.get(BedBlock.PART) == BedPart.HEAD) continue;
            out.put(pos, state);
        }
        Map<BlockPos, BlockState> partners = new LinkedHashMap<>();
        out.forEach((pos, state) -> {
            if (state.contains(Properties.DOUBLE_BLOCK_HALF))
                partners.put(pos.up(), state.with(Properties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
            if (state.getBlock() instanceof BedBlock)
                partners.put(pos.offset(state.get(Properties.HORIZONTAL_FACING)), state.with(BedBlock.PART, BedPart.HEAD));
        });
        out.putAll(partners);
        int sx = 0, sy = 0, sz = 0;
        for (BlockPos p : out.keySet()) {
            // A bed head may stick out at the low edge; drop it rather than build outside the box.
            sx = Math.max(sx, p.getX() + 1); sy = Math.max(sy, p.getY() + 1); sz = Math.max(sz, p.getZ() + 1);
        }
        out.keySet().removeIf(p -> p.getX() < 0 || p.getZ() < 0);
        return new Plan(id, bp.name(), sx, sy, sz, out);
    }

    private static BlockState parse(String spec) {
        BlockState state;
        try {
            state = BlockArgumentParser.block(Registries.BLOCK.getReadOnlyWrapper(), spec, false).blockState();
        } catch (CommandSyntaxException e) {
            try {   // bad property: keep the block; unknown block: planks
                String bare = spec.contains("[") ? spec.substring(0, spec.indexOf('[')) : spec;
                state = BlockArgumentParser.block(Registries.BLOCK.getReadOnlyWrapper(), bare, false).blockState();
            } catch (CommandSyntaxException e2) {
                return net.minecraft.block.Blocks.OAK_PLANKS.getDefaultState();
            }
        }
        if (state.contains(Properties.WATERLOGGED)) state = state.with(Properties.WATERLOGGED, false);
        if (state.getBlock() instanceof LeavesBlock) state = state.with(LeavesBlock.PERSISTENT, true);
        return state;
    }

    String summary() {
        Map<String, Integer> counts = new HashMap<>();
        for (BlockState s : blocks.values()) counts.merge(s.getBlock().getName().getString(), 1, Integer::sum);
        String materials = counts.entrySet().stream()
                .sorted((a, b) -> b.getValue() - a.getValue()).limit(6)
                .map(e -> e.getValue() + " " + e.getKey()).reduce((a, b) -> a + ", " + b).orElse("");
        return name + " (" + sizeX + "x" + sizeY + "x" + sizeZ + ", " + blocks.size() + " blocks): " + materials;
    }
}
