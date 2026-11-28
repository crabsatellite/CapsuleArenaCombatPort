package dev.capsulearena.network;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.content.CollectiblePacks;
import dev.capsulearena.content.ContentPacks;
import io.netty.util.AttributeKey;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.network.ConfigurationTask;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.util.function.Consumer;

/** Checks the loaded protocol content before the client enters the world. */
public final class ContentPackConnectionCheck {
    private static final ConfigurationTask.Type TASK = new ConfigurationTask.Type(id("check_content_packs"));
    private static final AttributeKey<String> EXPECTED = AttributeKey.valueOf("capsulearena.expected_content_packs");

    private ContentPackConnectionCheck() { }

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        // Negotiate separately from gameplay payloads so an older server can
        // still accept a newer client, and this server can explain why it needs an update.
        event.registrar("1").optional()
                .configurationToClient(Request.TYPE, Request.CODEC, (ignored, context) -> {
                    context.reply(new Response(fingerprint()));
                })
                .configurationToServer(Response.TYPE, Response.CODEC, ContentPackConnectionCheck::verify);
    }

    public static void registerTask(RegisterConfigurationTasksEvent event) {
        String expected = fingerprint();
        if (!expected.isEmpty()) {
            event.register(new CheckTask(event.getListener(), expected));
        }
    }

    private static String fingerprint() {
        var content = ContentPacks.get();
        String combat = content == null ? "" : content.manifestFingerprint();
        String collectibles = CollectiblePacks.fingerprint();
        if (collectibles.isEmpty()) return combat;
        return com.google.common.hash.Hashing.sha256()
                .hashUnencodedChars(combat + ":" + collectibles).toString();
    }

    private static void verify(Response payload, IPayloadContext context) {
        String expected = context.connection().channel().attr(EXPECTED).getAndSet(null);
        if (expected == null) {
            context.disconnect(Component.translatableWithFallback("disconnect.capsulearena.unexpected_content_check",
                    "Unexpected CapsuleArena content check response."));
        } else if (!expected.equals(payload.fingerprint())) {
            context.disconnect(Component.translatableWithFallback("disconnect.capsulearena.content_pack_mismatch",
                    "CapsuleArena content packs differ. Install the server's content packs and restart Minecraft."));
        } else {
            context.finishCurrentTask(TASK);
        }
    }

    private record CheckTask(ServerConfigurationPacketListener listener,
                             String expected) implements ICustomConfigurationTask {
        @Override public ConfigurationTask.Type type() { return TASK; }

        @Override public void run(Consumer<CustomPacketPayload> sender) {
            if (!NetworkRegistry.hasChannel(listener, Request.TYPE.id()) ||
                    !NetworkRegistry.hasChannel(listener, Response.TYPE.id())) {
                listener.disconnect(Component.translatableWithFallback("disconnect.capsulearena.content_check_update",
                        "Update CapsuleArena to join this server."));
                return;
            }
            listener.getConnection().channel().attr(EXPECTED).set(expected);
            sender.accept(Request.INSTANCE);
        }
    }

    private record Request() implements CustomPacketPayload {
        private static final Request INSTANCE = new Request();
        private static final Type<Request> TYPE = new Type<>(id("content_pack_check"));
        private static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.unit(INSTANCE);
        @Override public Type<Request> type() { return TYPE; }
    }

    private record Response(String fingerprint) implements CustomPacketPayload {
        private static final Type<Response> TYPE = new Type<>(id("content_pack_fingerprint"));
        private static final StreamCodec<FriendlyByteBuf, Response> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), Response::fingerprint, Response::new);
        @Override public Type<Response> type() { return TYPE; }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, path);
    }
}
