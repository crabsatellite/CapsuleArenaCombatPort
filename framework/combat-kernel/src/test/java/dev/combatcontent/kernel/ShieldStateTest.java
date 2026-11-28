package dev.combatcontent.kernel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShieldStateTest {
    @Test void previewIsTransactionalUntilTheHostCommits() {
        var shield=new ShieldState(new ShieldState.Profile(40,50,2));
        var preview=shield.preview(10);
        assertEquals(40,shield.remaining());
        assertEquals(5,preview.requestedShieldDamage());
        shield.commit(preview);
        assertEquals(35,shield.remaining());
        shield.recoverOneStep();
        assertEquals(37,shield.remaining());
    }

    @Test void recoveryIsCappedAndZeroCapacityCannotRegenerate() {
        var full=new ShieldState(new ShieldState.Profile(3,100,2));
        full.recoverOneStep();assertEquals(3,full.remaining());
        var empty=new ShieldState(new ShieldState.Profile(0,100,0));
        empty.commit(empty.preview(4));empty.recoverOneStep();assertEquals(0,empty.remaining());
    }

    @Test void foreignRateOrInvalidInputFailsClosed() {
        var shield=new ShieldState(new ShieldState.Profile(10,50,0));
        assertThrows(IllegalArgumentException.class,()->shield.preview(-1));
        var foreign=IntegerShieldSplit.resolve(1,1,1,0,25);
        assertThrows(IllegalArgumentException.class,()->shield.commit(foreign));
    }
}
