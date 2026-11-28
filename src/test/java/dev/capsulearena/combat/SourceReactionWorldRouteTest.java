package dev.capsulearena.combat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.capsulearena.combat.SourceReactionWorldRoute.Admission.*;

class SourceReactionWorldRouteTest {
    private static void login(SourceReactionWorldRoute r){r.inboundWorldPacket();r.beginAppliedTransition();r.finishAppliedTransition(true);}
    @Test void routeZeroIsNeverReadyAndMissingOrForeignProofIsRejected(){
        var r=new SourceReactionWorldRoute();assertEquals(0,r.appliedRoute());assertEquals(UNOBSERVED,r.admit(0,r.capture()));
        login(r);assertEquals(1,r.appliedRoute());assertEquals(UNOBSERVED,r.admit(1,null));
        assertEquals(FOREIGN_CONNECTION,r.admit(1,new SourceReactionWorldRoute.Proof(UUID.randomUUID(),1,true)));assertEquals(ACCEPT,r.admit(1,r.capture()));
    }
    @Test void observedFutureTransitionDoesNotRelabelEarlierDelivery(){
        var r=new SourceReactionWorldRoute();login(r);var old=r.capture();r.inboundWorldPacket();var next=r.capture();
        assertEquals(ACCEPT,r.admit(1,old));assertEquals(WRONG_ROUTE,r.admit(1,next));assertEquals(WRONG_ROUTE,r.admit(2,next));
        r.beginAppliedTransition();assertEquals(TRANSITIONING,r.admit(1,old));assertEquals(0,r.appliedRoute());r.finishAppliedTransition(true);
        assertEquals(2,r.appliedRoute());assertEquals(WRONG_ROUTE,r.admit(1,old));assertEquals(WRONG_ROUTE,r.admit(1,next));assertEquals(ACCEPT,r.admit(2,next));
    }
    @Test void sameDimensionRespawnAndConnectionReplacementAreDistinct(){
        var r=new SourceReactionWorldRoute();login(r);var old=r.capture();r.inboundWorldPacket();r.beginAppliedTransition();r.finishAppliedTransition(true);
        assertEquals(WRONG_ROUTE,r.admit(1,old));var reconnect=new SourceReactionWorldRoute();login(reconnect);assertEquals(FOREIGN_CONNECTION,reconnect.admit(1,old));
    }
    @Test void exceptionalTransitionStaysClosed(){
        var r=new SourceReactionWorldRoute();login(r);r.inboundWorldPacket();r.beginAppliedTransition();assertEquals(TRANSITIONING,r.admit(2,r.capture()));assertEquals(0,r.appliedRoute());
    }
    @Test void absentLevelAndUnexpectedNestedOrUnobservedApplyFailClosed(){
        var r=new SourceReactionWorldRoute();r.inboundWorldPacket();r.beginAppliedTransition();r.finishAppliedTransition(false);assertEquals(TRANSITIONING,r.admit(1,r.capture()));
        r=new SourceReactionWorldRoute();r.inboundWorldPacket();r.beginAppliedTransition();r.beginAppliedTransition();r.finishAppliedTransition(true);assertEquals(FAULTED,r.admit(1,r.capture()));
        r=new SourceReactionWorldRoute();r.beginAppliedTransition();r.finishAppliedTransition(true);assertEquals(FAULTED,r.admit(1,r.capture()));
    }
    @Test void wrongThreadPermanentlyDisqualifiesOutbound(){
        var r=new SourceReactionWorldRoute();r.outboundWorldPacket(true);assertEquals(1,r.outboundRoute());r.outboundWorldPacket(false);assertEquals(0,r.outboundRoute());r.outboundWorldPacket(true);assertEquals(0,r.outboundRoute());
    }
    @Test void repeatedDeliveryProofIsAnImmutableSnapshot(){
        var r=new SourceReactionWorldRoute();login(r);var a=r.capture();var b=r.capture();assertNotSame(a,b);assertEquals(a,b);
        r.inboundWorldPacket();assertEquals(1,a.inboundRoute());assertEquals(2,r.capture().inboundRoute());
    }
}
