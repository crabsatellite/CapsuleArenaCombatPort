package dev.capsulearena.network;
import java.util.function.Consumer;
/** No client classes on dedicated server. */
public final class GridClientBridge {
    private static Consumer<GridSnapshotPayload> receiver=ignored->{};
    public static void install(Consumer<GridSnapshotPayload> value){receiver=java.util.Objects.requireNonNull(value);}
    public static void receive(GridSnapshotPayload value){receiver.accept(value);}
    private GridClientBridge(){}
}
