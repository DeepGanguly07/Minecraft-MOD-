package dev.architectvillager.server;

import dev.architectvillager.ArchitectMod;
import dev.architectvillager.ModContent;
import dev.architectvillager.ModPayloads;
import dev.architectvillager.core.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import java.util.*;
import java.util.concurrent.*;

/** Per-player conversation state. All maps are touched on the server thread only. */
public final class ChatService {
    private static final class Session {
        final Deque<AiClient.Turn> history = new ArrayDeque<>();
        Plan plan;
        String lastBlueprint = "";
        boolean busy;
        long nextRequest;
        UUID upload;
        byte[][] chunks;
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static ExecutorService executor;
    private static AiClient ai;
    private static int nextPlanId = 1;

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            executor = Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "architect-ai");
                t.setDaemon(true);
                return t;
            });
            ai = new AiClient(ArchitectMod.config, executor);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            SESSIONS.clear();
            executor.shutdownNow();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            SESSIONS.remove(handler.player.getUuid());
            BuildManager.forget(handler.player.getUuid());
        });

        UseEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (hand != Hand.MAIN_HAND || player.isSpectator() || !player.isSneaking()) return ActionResult.PASS;
            if (!isBuilder(entity)) return ActionResult.PASS;
            if (player instanceof ServerPlayerEntity sp)
                ServerPlayNetworking.send(sp, new ModPayloads.OpenS2C(entity.getId(), ArchitectMod.config.aiEnabled()));
            return ActionResult.SUCCESS;
        });

        ServerPlayNetworking.registerGlobalReceiver(ModPayloads.ChatC2S.ID, (p, ctx) -> {
            String text = p.text().strip();
            if (!text.isEmpty()) request(ctx.player(), p.villager(), text, null);
        });
        ServerPlayNetworking.registerGlobalReceiver(ModPayloads.ImageC2S.ID, (p, ctx) -> image(ctx.player(), p));
        ServerPlayNetworking.registerGlobalReceiver(ModPayloads.ActionC2S.ID, (p, ctx) -> {
            VillagerEntity v = validate(ctx.player(), p.villager());
            Session s = SESSIONS.get(ctx.player().getUuid());
            if (p.action() == ModPayloads.CANCEL) {
                if (s != null) s.plan = null;
                BuildManager.forget(ctx.player().getUuid());
                send(ctx.player(), p.villager(), "Very well, I have put the tools down.", 0);
            } else if (v != null && s != null && s.plan != null && s.plan.id() == p.planId()) {
                String error = BuildManager.start(ctx.player(), v, s.plan);
                if (error == null) s.plan = null;
                send(ctx.player(), p.villager(), error == null ? "Looking for a clear spot..." : error,
                        error == null ? 0 : p.planId());
            } else if (v != null) {
                send(ctx.player(), p.villager(), "I have no new plan to build. Describe one first.", 0);
            }
        });
    }

    static boolean isBuilder(Entity e) {
        return e instanceof VillagerEntity v && !v.isBaby()
                && v.getVillagerData().getProfession() == ModContent.MASTER_BUILDER;
    }

    /** Never trust the client: entity must exist, be a builder, be alive and be close. */
    private static VillagerEntity validate(ServerPlayerEntity player, int entityId) {
        Entity e = player.getServerWorld().getEntityById(entityId);
        if (!isBuilder(e) || !e.isAlive() || e.squaredDistanceTo(player) > 64) {
            send(player, entityId, "Come a little closer, I can't hear you.", 0);
            return null;
        }
        return (VillagerEntity) e;
    }

    static void send(ServerPlayerEntity player, int villager, String text, int planId) {
        if (text.length() > 3900) text = text.substring(0, 3900);
        ServerPlayNetworking.send(player, new ModPayloads.ChatS2C(villager, text, planId));
    }

    private static void image(ServerPlayerEntity player, ModPayloads.ImageC2S p) {
        Session s = SESSIONS.computeIfAbsent(player.getUuid(), k -> new Session());
        if (p.total() < 1 || p.total() > ModPayloads.MAX_CHUNKS || p.index() < 0 || p.index() >= p.total()) return;
        if (p.index() == 0) {
            s.upload = p.upload();
            s.chunks = new byte[p.total()][];
        }
        if (s.chunks == null || !p.upload().equals(s.upload) || p.total() != s.chunks.length) return;
        s.chunks[p.index()] = p.data();
        for (byte[] c : s.chunks) if (c == null) return;

        int length = Arrays.stream(s.chunks).mapToInt(c -> c.length).sum();
        byte[] jpeg = new byte[length];
        int at = 0;
        for (byte[] c : s.chunks) { System.arraycopy(c, 0, jpeg, at, c.length); at += c.length; }
        s.chunks = null;
        s.upload = null;
        if (length < 4 || (jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8) {
            send(player, p.villager(), "That picture is damaged.", 0);
            return;
        }
        String caption = p.caption().isBlank() ? "Design a building that looks like this picture." : p.caption();
        request(player, p.villager(), caption, jpeg);
    }

    private static void request(ServerPlayerEntity player, int villager, String text, byte[] image) {
        if (validate(player, villager) == null) return;
        Session s = SESSIONS.computeIfAbsent(player.getUuid(), k -> new Session());
        long now = System.currentTimeMillis();
        boolean useAi = ArchitectMod.config.aiEnabled();
        if (s.busy) { send(player, villager, "One moment, I'm still sketching.", 0); return; }
        if (useAi && now < s.nextRequest) { send(player, villager, "Give me a breath, then ask again.", 0); return; }
        s.nextRequest = now + ArchitectMod.config.requestCooldownSeconds * 1000L;

        if (!useAi && image != null) {
            send(player, villager, "Reading pictures needs a vision AI. Set \"provider\" and \"apiKey\" in the config, or describe it in words.", 0);
            return;
        }
        s.history.add(new AiClient.Turn(true, text));
        while (s.history.size() > 9) s.history.removeFirst();
        if (!s.history.peekFirst().fromPlayer()) s.history.removeFirst();

        List<AiClient.Turn> turns = new ArrayList<>(s.history);
        if (!s.lastBlueprint.isEmpty())   // lets "make the roof red" revise the previous design
            turns.set(turns.size() - 1, new AiClient.Turn(true, text + "\n(Previous plan: " + s.lastBlueprint + ")"));

        s.busy = true;
        CompletableFuture<Designed> future = (useAi ? ai.ask(turns, image)
                : CompletableFuture.supplyAsync(() -> LocalDesigner.respond(text), executor))
                .thenApplyAsync(ChatService::interpret, executor);
        MinecraftServer server = player.server;
        future.whenComplete((result, error) -> server.execute(() -> {
            s.busy = false;
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(player.getUuid());
            if (p == null || SESSIONS.get(p.getUuid()) != s) return;
            if (error != null) {
                ArchitectMod.LOG.warn("AI request failed: {}", error.getMessage());
                send(p, villager, "I couldn't reach my drawing office. Check the server log and config.", 0);
                return;
            }
            deliver(p, villager, s, result);
        }));
    }

    private record Designed(String reply, Blueprint blueprint, String raw) {}

    /** Background thread: expanding the plan can touch hundreds of thousands of cells. */
    private static Designed interpret(AiReply r) {
        if (r.blueprint() == null) return new Designed(r.reply(), null, "");
        try {
            Blueprint bp = Blueprint.parse(r.blueprint(), ArchitectMod.config.maxDimension, ArchitectMod.config.maxBlocks);
            String raw = r.blueprint().toString();
            return new Designed(r.reply(), bp, raw.length() <= 6000 ? raw : "");
        } catch (RuntimeException e) {
            return new Designed("My sketch didn't work (" + e.getMessage() + "). Try something smaller or simpler.", null, "");
        }
    }

    private static void deliver(ServerPlayerEntity player, int villager, Session s, Designed d) {
        s.history.add(new AiClient.Turn(false, d.reply()));
        if (d.blueprint() == null) { send(player, villager, d.reply(), 0); return; }
        try {
            Substitutions subs = new Substitutions(ArchitectMod.config.restrictRareBlocks, ArchitectMod.config.extraBlacklist);
            s.plan = Plan.resolve(nextPlanId++, d.blueprint(), subs);
            s.lastBlueprint = d.raw();
            StringBuilder msg = new StringBuilder(d.reply()).append('\n').append(s.plan.summary());
            if (!subs.report().isEmpty()) {
                msg.append("\nI swapped some restricted materials: ");
                subs.report().forEach((from, to) -> msg.append(from.replace("minecraft:", "")).append(" -> ")
                        .append(to.replace("minecraft:", "")).append("; "));
            }
            send(player, villager, msg.toString(), s.plan.id());
        } catch (RuntimeException e) {
            ArchitectMod.LOG.warn("Could not resolve plan", e);
            send(player, villager, "I couldn't turn that sketch into blocks.", 0);
        }
    }
}
