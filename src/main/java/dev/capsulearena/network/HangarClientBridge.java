package dev.capsulearena.network;

import java.util.function.Consumer;

/** Avoids loading client UI classes on the dedicated server. */
public final class HangarClientBridge {
    private static Consumer<HangarReplyPayload> receiver = ignored -> {};
    private HangarClientBridge() {}
    public static void install(Consumer<HangarReplyPayload> value) {receiver=java.util.Objects.requireNonNull(value);}
    public static void receive(HangarReplyPayload value) {receiver.accept(value);}
}
