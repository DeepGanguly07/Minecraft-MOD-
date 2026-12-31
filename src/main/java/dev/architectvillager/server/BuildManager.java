package dev.architectvillager.server;

import dev.architectvillager.ArchitectMod;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.brain.MemoryModuleType;
import net.minecraft.entity.ai.brain.WalkTarget;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.Heightmap;
import java.util.*;

/**
 * Tick-driven build queue: SEARCH -> WALK -> BUILD -> SETTLE.
 * Used instead of a Goal because villagers are driven by their Brain, which would fight a goal.
 * Jobs are not saved: stopping the server leaves the building partly finished.
 */
public final class BuildManager {
    private enum Phase { SEARCH, WALK, BUILD, SETTLE }

    private record Placement(BlockPos pos, BlockState state) {}

    private static final class Job {
        UUID owner, villager;
        ServerWorld world;
        Plan plan;
        Phase phase = Phase.SEARCH;
        BlockRotation rotation;
        Direction forward;
        BlockPos start, origin;
        int candidate, ticks, stalled, deferred, skipped, placed;
        Box box;
        final Deque<Placement> queue = new ArrayDeque<>();
        final Deque<BlockPos> settle = new ArrayDeque<>();
        boolean warnedInside;
    }

    private static final List<Job> JOBS = new ArrayList<>();
    private static final Map<UUID, Long> COOLDOWN = new HashMap<>();
    private static final int PLACE_FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(BuildManager::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> { JOBS.clear(); COOLDOWN.clear(); });
    }

    static void forget(UUID owner) { JOBS.removeIf(j -> j.owner.equals(owner)); }

    /** Returns null on success, otherwise the reason to show the player. */
    static String start(ServerPlayerEntity player, VillagerEntity villager, Plan plan) {
        if (!player.canModifyBlocks()) return "You are not allowed to build here.";
        for (Job j : JOBS) {
            if (j.owner.equals(player.getUuid())) return "Let me finish your current building first.";
            if (j.villager.equals(villager.getUuid())) return "I'm busy with another building.";
        }
        if (JOBS.size() >= ArchitectMod.config.maxActiveBuilds) return "Too many builds are running. Try shortly.";
        long wait = COOLDOWN.getOrDefault(player.getUuid(), 0L) - System.currentTimeMillis();
        if (wait > 0 && !player.isCreative()) return "I need " + (wait / 1000 + 1) + " more seconds of rest.";

        Job job = new Job();
        job.owner = player.getUuid();
        job.villager = villager.getUuid();
        job.world = player.getServerWorld();
        job.plan = plan;
        job.forward = player.getHorizontalFacing();
        job.start = player.getBlockPos();
        // Plans face north (-z); turn the front toward the player.
        job.rotation = switch (job.forward.getOpposite()) {
            case EAST -> BlockRotation.CLOCKWISE_90;
            case SOUTH -> BlockRotation.CLOCKWISE_180;
            case WEST -> BlockRotation.COUNTERCLOCKWISE_90;
            default -> BlockRotation.NONE;
        };
        JOBS.add(job);
        return null;
    }

    private static void tick(MinecraftServer server) {
        for (Iterator<Job> it = JOBS.iterator(); it.hasNext(); ) {
            Job job = it.next();
            ServerPlayerEntity owner = server.getPlayerManager().getPlayer(job.owner);
            String end;
            try {
                end = owner == null ? "" : step(job, owner);
            } catch (RuntimeException e) {
                ArchitectMod.LOG.error("Build job failed", e);
                end = "Something went wrong and I had to stop.";
            }
            if (end == null) continue;
            it.remove();
            if (owner != null && !end.isEmpty()) {
                owner.sendMessage(net.minecraft.text.Text.literal("[Master Builder] " + end), false);
                ChatService.send(owner, -1, end, 0);
            }
        }
    }

    /** One tick of one job. Returns null to continue, or the closing message. */
    private static String step(Job job, ServerPlayerEntity owner) {
        if (!(job.world.getEntity(job.villager) instanceof VillagerEntity villager)) {
            // Unloaded or gone: give it a minute to come back.
            return ++job.stalled > 1200 ? "I lost my way, so the build is cancelled." : null;
        }
        if (!villager.isAlive()) return "The Master Builder has died. Construction stopped.";
        job.ticks++;

        switch (job.phase) {
            case SEARCH -> {
                // One candidate site every other tick keeps the scan cheap.
                if (job.ticks % 2 != 0) return null;
                if (job.candidate >= 45) return "I found no clear, flat spot ahead. Face an open area and ask again.";
                int i = job.candidate++;
                int[] lateral = {0, -4, 4, -8, 8, -12, 12, -16, 16};
                BlockPos origin = findSite(job, owner, 4 + 4 * (i / 9), lateral[i % 9]);
                if (origin == null) return null;
                prepare(job, origin);
                COOLDOWN.put(job.owner, System.currentTimeMillis() + ArchitectMod.config.buildCooldownSeconds * 1000L);
                job.phase = Phase.WALK;
                job.ticks = 0;
            }
            case WALK -> {
                BlockPos door = BlockPos.ofFloored(job.box.getCenter().x, job.origin.getY(), job.box.getCenter().z)
                        .offset(job.forward.getOpposite(),
                                (int) Math.max(job.box.getLengthX(), job.box.getLengthZ()) / 2 + 2);
                villager.getBrain().remember(MemoryModuleType.WALK_TARGET, new WalkTarget(door, 0.6f, 1));
                if (villager.getBlockPos().isWithinDistance(door, 2.5) || job.ticks > 200) job.phase = Phase.BUILD;
            }
            case BUILD -> {
                return build(job, owner, villager);
            }
            case SETTLE -> {
                // Second pass so fences, panes and stairs connect to their neighbours.
                for (int i = 0; i < ArchitectMod.config.blocksPerTick * 4 && !job.settle.isEmpty(); i++) {
                    BlockPos pos = job.settle.poll();
                    if (!loaded(job.world, pos)) continue;
                    BlockState now = job.world.getBlockState(pos);
                    BlockState fixed = Block.postProcessState(now, job.world, pos);
                    if (fixed != now && !fixed.isAir()) job.world.setBlockState(pos, fixed, PLACE_FLAGS);
                }
                if (job.settle.isEmpty()) {
                    job.world.playSound(null, villager.getBlockPos(), SoundEvents.ENTITY_VILLAGER_CELEBRATE,
                            SoundCategory.NEUTRAL, 1f, 1f);
                    return "Finished " + job.plan.name() + "! " + job.placed + " blocks placed"
                            + (job.skipped > 0 ? ", " + job.skipped + " skipped (occupied)." : ".");
                }
            }
        }
        return null;
    }

    private static String build(Job job, ServerPlayerEntity owner, VillagerEntity villager) {
        for (PlayerEntity p : job.world.getPlayers()) {
            if (!p.isSpectator() && p.getBoundingBox().intersects(job.box)) {
                if (!job.warnedInside) {
                    job.warnedInside = true;
                    p.sendMessage(net.minecraft.text.Text.literal("[Master Builder] Please step outside the building area."), true);
                }
                return null;   // paused, so nobody gets walled in
            }
        }
        job.warnedInside = false;

        for (int i = 0; i < ArchitectMod.config.blocksPerTick && !job.queue.isEmpty(); i++) {
            Placement next = job.queue.peek();
            BlockPos pos = next.pos();
            if (!loaded(job.world, pos))
                return ++job.stalled > 2400 ? "The building site stayed unloaded, so I stopped." : null;
            job.stalled = 0;
            job.queue.poll();
            // Re-check at placement time: someone may have built here since the site was chosen.
            if (!free(job.world, pos) || !job.world.canPlayerModifyAt(owner, pos)) { job.skipped++; continue; }
            if (occupied(job.world, pos, next.state())) {
                if (++job.deferred > 600) job.skipped++;
                else job.queue.add(next);
                continue;
            }
            job.world.setBlockState(pos, next.state(), PLACE_FLAGS);
            job.settle.add(pos);
            job.placed++;
            double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
            villager.getLookControl().lookAt(x, y, z);
            if (job.placed % 3 == 0) {
                var sound = next.state().getSoundGroup();
                job.world.playSound(null, pos, sound.getPlaceSound(), SoundCategory.BLOCKS, 0.6f, sound.getPitch() * 0.9f);
                job.world.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, next.state()),
                        x, y, z, 4, 0.3, 0.3, 0.3, 0.0);
                job.world.spawnParticles(ParticleTypes.HAPPY_VILLAGER, villager.getX(), villager.getY() + 2.2,
                        villager.getZ(), 1, 0.2, 0.1, 0.2, 0.0);
            }
        }
        if (job.queue.isEmpty()) job.phase = Phase.SETTLE;
        return null;
    }

    private static BlockPos findSite(Job job, ServerPlayerEntity owner, int distance, int lateral) {
        boolean turned = job.rotation == BlockRotation.CLOCKWISE_90 || job.rotation == BlockRotation.COUNTERCLOCKWISE_90;
        int sx = turned ? job.plan.sizeZ() : job.plan.sizeX();
        int sz = turned ? job.plan.sizeX() : job.plan.sizeZ();
        int sy = job.plan.sizeY();
        Direction right = job.forward.rotateYClockwise();
        int half = (job.forward.getAxis() == Direction.Axis.X ? sx : sz) / 2;
        BlockPos center = job.start.offset(job.forward, distance + half).offset(right, lateral);
        int x0 = center.getX() - sx / 2, z0 = center.getZ() - sz / 2;
        ServerWorld world = job.world;

        for (int cx = x0 >> 4; cx <= (x0 + sx - 1) >> 4; cx++)
            for (int cz = z0 >> 4; cz <= (z0 + sz - 1) >> 4; cz++)
                if (!world.isChunkLoaded(cx, cz)) return null;

        int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, center.getX(), center.getZ());
        if (y <= world.getBottomY() || y + sy >= world.getTopY() || Math.abs(y - job.start.getY()) > 6) return null;
        Box box = new Box(x0, y, z0, x0 + sx, y + sy, z0 + sz);
        for (Job other : JOBS) if (other != job && other.box != null && other.box.intersects(box)) return null;
        for (PlayerEntity p : world.getPlayers()) if (p.getBoundingBox().intersects(box)) return null;

        int supported = 0;
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int x = x0; x < x0 + sx; x++)
            for (int z = z0; z < z0 + sz; z++) {
                BlockState below = world.getBlockState(m.set(x, y - 1, z));
                if (!below.getFluidState().isEmpty()) return null;
                if (!below.getCollisionShape(world, m).isEmpty()) supported++;
                // The whole volume must be empty, so chests, bedrock and player builds are never touched.
                for (int dy = 0; dy < sy; dy++) {
                    m.set(x, y + dy, z);
                    if (!free(world, m) || !world.getWorldBorder().contains(m) || !world.canPlayerModifyAt(owner, m))
                        return null;
                }
            }
        return supported * 10 >= sx * sz * 8 ? new BlockPos(x0, y, z0) : null;
    }

    private static void prepare(Job job, BlockPos origin) {
        int sx = job.plan.sizeX(), sz = job.plan.sizeZ();
        List<Placement> list = new ArrayList<>();
        job.plan.blocks().forEach((p, state) -> {
            int x = p.getX(), z = p.getZ();
            BlockPos r = switch (job.rotation) {
                case CLOCKWISE_90 -> new BlockPos(sz - 1 - z, p.getY(), x);
                case CLOCKWISE_180 -> new BlockPos(sx - 1 - x, p.getY(), sz - 1 - z);
                case COUNTERCLOCKWISE_90 -> new BlockPos(z, p.getY(), sx - 1 - x);
                default -> p;
            };
            list.add(new Placement(origin.add(r), state.rotate(job.rotation)));
        });
        list.sort(Comparator.comparingInt((Placement pl) -> pl.pos().getY()));
        job.queue.addAll(list);
        job.origin = origin;
        boolean turned = job.rotation == BlockRotation.CLOCKWISE_90 || job.rotation == BlockRotation.COUNTERCLOCKWISE_90;
        job.box = new Box(origin.getX(), origin.getY(), origin.getZ(), origin.getX() + (turned ? sz : sx),
                origin.getY() + job.plan.sizeY(), origin.getZ() + (turned ? sx : sz));
        job.plan = new Plan(job.plan.id(), job.plan.name(), sx, job.plan.sizeY(), sz, Map.of());  // free the buffer
    }

    private static boolean loaded(ServerWorld w, BlockPos p) { return w.isChunkLoaded(p.getX() >> 4, p.getZ() >> 4); }

    /** Only air, flowers and replaceable plants or snow without fluid may be overwritten. */
    private static boolean free(ServerWorld world, BlockPos pos) {
        BlockState s = world.getBlockState(pos);
        return s.isAir() || (!s.hasBlockEntity() && s.getFluidState().isEmpty()
                && (s.isReplaceable() || s.isIn(BlockTags.FLOWERS)));
    }

    private static boolean occupied(ServerWorld world, BlockPos pos, BlockState state) {
        VoxelShape shape = state.getCollisionShape(world, pos);
        if (shape.isEmpty()) return false;
        Box box = shape.getBoundingBox().offset(pos);
        return !world.getEntitiesByClass(LivingEntity.class, box, LivingEntity::isAlive).isEmpty();
    }
}
