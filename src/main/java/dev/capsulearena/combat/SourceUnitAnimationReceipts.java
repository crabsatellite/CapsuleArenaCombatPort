package dev.capsulearena.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

/** CUnit::UpdateProc (0x006899B0) normal-path receipt assembly, separate
 * from C59700's event pass.
 * Controllers see this update's normal +304 receipts followed by the previous
 * update's saved +310 receipts. Only AFTER controller dispatch is the current
 * +310 list copied for the next update. Neither list is deduplicated or drained
 * from its model by this class. A carrier copier must preserve its full payload
 * (including independent message lists), not just handle/status.
 *
 * This collection primitive establishes no original constructor/model history.
 * Both supplied initial lists must be explicit; its caller owns the actual
 * source-update schedule and the immutable/deep-copy semantics of T. */
public final class SourceUnitAnimationReceipts<T> {
    private final UnaryOperator<T> copyReceipt;
    private List<T> current, deferred;
    private boolean open, copying;
    private long updates;

    public SourceUnitAnimationReceipts(List<T> current, List<T> deferred, UnaryOperator<T> copyReceipt) {
        this.copyReceipt=Objects.requireNonNull(copyReceipt);
        this.current=copy(current);this.deferred=copy(deferred);
    }

    /** Called after model/OBS update, before Move/Attack/Ship/Jump dispatch.
     * Copy, rather than consume, the model's normal queue. A caller must still
     * supply a retained nonempty queue when BF28F0 skipped raw advancement. */
    public List<T> begin(List<T> normal) {
        if(open||copying)throw new IllegalStateException("unit receipt assembly already open");
        var assembled=new ArrayList<>(copy(normal));assembled.addAll(copy(deferred));
        current=List.copyOf(assembled);deferred=List.of();open=true;updates++;
        return current;
    }

    /** Snapshot the complete model +310 list, including replacements produced
     * by this update's controllers. They are not visible in current(). */
    public void afterControllers(List<T> replacementEnded) {
        if(!open||copying)throw new IllegalStateException("replacement snapshot lacks an open unit update");
        deferred=copy(replacementEnded);open=false;
    }

    public List<T> current() { return current; }
    public List<T> deferred() { return deferred; }
    public boolean open() { return open; }
    public long updates() { return updates; }

    private List<T> copy(List<T> source) {
        Objects.requireNonNull(source);
        if(copying)throw new IllegalStateException("recursive receipt copy");
        copying=true;
        try {
            var result=new ArrayList<T>(source.size());
            for(T receipt:source)result.add(Objects.requireNonNull(copyReceipt.apply(Objects.requireNonNull(receipt))));
            return List.copyOf(result);
        } finally {copying=false;}
    }
}
