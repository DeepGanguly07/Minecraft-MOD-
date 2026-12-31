package dev.architectvillager;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import java.util.UUID;

/** All packets. The client never sends block data, so it cannot smuggle blocks past the blacklist. */
public final class ModPayloads {
    public static final int CHUNK = 30_000;          // C2S payloads must stay under 32767 bytes
    public static final int MAX_CHUNKS = 40;
    public static final int MAX_TEXT = 500;
    public static final int BUILD = 0, CANCEL = 1;

    private static <T extends CustomPayload> CustomPayload.Id<T> payloadId(String path) {
        return new CustomPayload.Id<>(ArchitectMod.id(path));
    }

    public record ChatC2S(int villager, String text) implements CustomPayload {
        public static final Id<ChatC2S> ID = payloadId("chat_c2s");
        public static final PacketCodec<RegistryByteBuf, ChatC2S> CODEC = PacketCodec.of(
                (p, b) -> { b.writeVarInt(p.villager); b.writeString(p.text, MAX_TEXT); },
                b -> new ChatC2S(b.readVarInt(), b.readString(MAX_TEXT)));
        public Id<ChatC2S> getId() { return ID; }
    }

    public record ImageC2S(int villager, UUID upload, int index, int total, String caption, byte[] data)
            implements CustomPayload {
        public static final Id<ImageC2S> ID = payloadId("image_c2s");
        public static final PacketCodec<RegistryByteBuf, ImageC2S> CODEC = PacketCodec.of(
                (p, b) -> {
                    b.writeVarInt(p.villager); b.writeUuid(p.upload); b.writeVarInt(p.index); b.writeVarInt(p.total);
                    b.writeString(p.caption, MAX_TEXT); b.writeByteArray(p.data);
                },
                b -> new ImageC2S(b.readVarInt(), b.readUuid(), b.readVarInt(), b.readVarInt(),
                        b.readString(MAX_TEXT), b.readByteArray(CHUNK)));
        public Id<ImageC2S> getId() { return ID; }
    }

    public record ActionC2S(int villager, int planId, int action) implements CustomPayload {
        public static final Id<ActionC2S> ID = payloadId("action_c2s");
        public static final PacketCodec<RegistryByteBuf, ActionC2S> CODEC = PacketCodec.of(
                (p, b) -> { b.writeVarInt(p.villager); b.writeVarInt(p.planId); b.writeVarInt(p.action); },
                b -> new ActionC2S(b.readVarInt(), b.readVarInt(), b.readVarInt()));
        public Id<ActionC2S> getId() { return ID; }
    }

    public record OpenS2C(int villager, boolean ai) implements CustomPayload {
        public static final Id<OpenS2C> ID = payloadId("open_s2c");
        public static final PacketCodec<RegistryByteBuf, OpenS2C> CODEC = PacketCodec.of(
                (p, b) -> { b.writeVarInt(p.villager); b.writeBoolean(p.ai); },
                b -> new OpenS2C(b.readVarInt(), b.readBoolean()));
        public Id<OpenS2C> getId() { return ID; }
    }

    /** planId > 0 means this message offers a plan that can be built. */
    public record ChatS2C(int villager, String text, int planId) implements CustomPayload {
        public static final Id<ChatS2C> ID = payloadId("chat_s2c");
        public static final PacketCodec<RegistryByteBuf, ChatS2C> CODEC = PacketCodec.of(
                (p, b) -> { b.writeVarInt(p.villager); b.writeString(p.text, 4000); b.writeVarInt(p.planId); },
                b -> new ChatS2C(b.readVarInt(), b.readString(4000), b.readVarInt()));
        public Id<ChatS2C> getId() { return ID; }
    }

    static void register() {
        PayloadTypeRegistry.playC2S().register(ChatC2S.ID, ChatC2S.CODEC);
        PayloadTypeRegistry.playC2S().register(ImageC2S.ID, ImageC2S.CODEC);
        PayloadTypeRegistry.playC2S().register(ActionC2S.ID, ActionC2S.CODEC);
        PayloadTypeRegistry.playS2C().register(OpenS2C.ID, OpenS2C.CODEC);
        PayloadTypeRegistry.playS2C().register(ChatS2C.ID, ChatS2C.CODEC);
    }
}
