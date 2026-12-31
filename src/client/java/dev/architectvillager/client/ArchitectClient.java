package dev.architectvillager.client;

import dev.architectvillager.ModPayloads;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public class ArchitectClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(ModPayloads.OpenS2C.ID, (p, ctx) ->
                ctx.client().setScreen(new ArchitectScreen(p.villager(), p.ai())));
        ClientPlayNetworking.registerGlobalReceiver(ModPayloads.ChatS2C.ID, (p, ctx) ->
                ArchitectScreen.receive(p.text(), p.planId()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ArchitectScreen.reset());
    }
}
