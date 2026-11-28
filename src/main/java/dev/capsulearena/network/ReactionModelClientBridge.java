package dev.capsulearena.network;

import java.util.Objects;
import java.util.function.BiConsumer;
import net.minecraft.network.Connection;

/** Dedicated-server-safe router, not an owner of cursors or event history. */
public final class ReactionModelClientBridge {
    private ReactionModelClientBridge(){}
    private static BiConsumer<Connection,ReactionModelPayload> receiver=(connection,payload)->{};
    public static void install(BiConsumer<Connection,ReactionModelPayload> value){receiver=Objects.requireNonNull(value);}
    public static void receive(Connection connection,ReactionModelPayload payload){receiver.accept(connection,payload);}
}
