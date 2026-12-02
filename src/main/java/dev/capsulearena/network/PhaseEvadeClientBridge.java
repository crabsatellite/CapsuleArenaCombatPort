package dev.capsulearena.network;

import java.util.Objects;
import java.util.function.Consumer;

/** Dedicated-server-safe receiver installed during client initialization. */
public final class PhaseEvadeClientBridge {
    private static Consumer<PhaseEvadeStatePayload> receiver = ignored -> {};

    private PhaseEvadeClientBridge() {}

    public static void install(Consumer<PhaseEvadeStatePayload> handler) {
        receiver = Objects.requireNonNull(handler);
    }

    public static void receive(PhaseEvadeStatePayload payload) {
        receiver.accept(payload);
    }
}
