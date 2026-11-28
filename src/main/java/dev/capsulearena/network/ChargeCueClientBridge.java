package dev.capsulearena.network;

import java.util.function.Consumer;

/** Hands charge cues to the client without loading client classes on a server. */
public final class ChargeCueClientBridge {
    private static Consumer<ChargeCuePayload> receiver = ignored -> { };

    private ChargeCueClientBridge() { }

    public static void install(Consumer<ChargeCuePayload> value) { receiver = value; }

    public static void receive(ChargeCuePayload value) { receiver.accept(value); }
}
