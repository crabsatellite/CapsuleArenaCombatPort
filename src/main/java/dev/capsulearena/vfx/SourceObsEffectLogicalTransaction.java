package dev.capsulearena.vfx;

import java.util.Objects;
import dev.capsulearena.client.animation.SourceWorldLogicalClock;

/** C57A20 type 2/6 over one admitted BFD450 value. This is a transaction body,
 * not a scheduler or resource resolver. The model owner must preflight the whole
 * primary/secondary opportunity, sweep its existing children before rows, and
 * permanently remove these resources from the combined render-delta adapter.
 * It deliberately does not accept a bare float or manufacture an admission. */
public final class SourceObsEffectLogicalTransaction {
    private SourceObsEffectLogicalTransaction() { }

    public interface Driver {
        void detach();
        void forcedRestore();
        boolean logical(float seconds);
        boolean attachLiteralNode();
        void publishTracking();
    }

    public record Result(boolean attached, boolean detachedLogicalCalled,
                         boolean forcedRestoreCalled) { }

    public static Result attach(SourceWorldLogicalClock.Frame frame, int rawType,
                                int detachOption, Driver driver) {
        Objects.requireNonNull(frame, "current admitted world receipt required");
        Objects.requireNonNull(driver, "preflighted exact effect driver required");
        if (rawType != 2 && rawType != 6)
            throw new IllegalArgumentException("only native type 2/6 attach transactions");
        // Validate everything before the first detach. NOT_ADMITTED is not zero
        // and must not reuse the preceding kernel publication.
        float seconds = frame.logicalSeconds();
        if (!Float.isFinite(seconds) || seconds < 0)
            throw new IllegalArgumentException("finite nonnegative logical receipt required");
        driver.detach();
        boolean detachedCall = rawType == 6 && detachOption == 3;
        boolean restore = rawType == 6 && (detachOption != 3 || !driver.logical(seconds));
        if (restore) driver.forcedRestore();
        boolean attached = driver.attachLiteralNode();
        if (attached) {
            driver.logical(seconds);
            // Both type-6 calls use the SAME float bits. An inactive return
            // here does not cancel the native tracking publication.
            driver.publishTracking();
        }
        return new Result(attached, detachedCall, restore);
    }
}
