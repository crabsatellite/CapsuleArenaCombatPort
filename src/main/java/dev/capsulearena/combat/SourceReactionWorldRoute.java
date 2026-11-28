package dev.capsulearena.combat;

import java.util.Objects;
import java.util.UUID;

/** Connection-surviving host route fence. Raw packet observation never reads
 * ClientLevel. Actual client main-thread Login/Respawn installs the applied
 * route separately. Both counters count real vanilla world packets, not time,
 * dimension names, actor UUIDs or guessed level transitions. */
public final class SourceReactionWorldRoute {
    public record Proof(UUID localConnection,long inboundRoute,boolean qualified){
        public Proof {Objects.requireNonNull(localConnection);if(inboundRoute<0)throw new IllegalArgumentException("negative ingress route");}
    }
    public enum Admission { ACCEPT, UNOBSERVED, FOREIGN_CONNECTION, WRONG_ROUTE, TRANSITIONING, FAULTED }
    private final UUID localConnection;
    private long outbound,inbound,applied;
    private boolean outboundQualified=true,inboundQualified=true,transitioning,ready;
    public SourceReactionWorldRoute(){this(UUID.randomUUID());}
    public SourceReactionWorldRoute(UUID localConnection){this.localConnection=Objects.requireNonNull(localConnection);}
    public synchronized UUID localConnection(){return localConnection;}
    public synchronized long outboundRoute(){return outboundQualified?outbound:0;}
    public synchronized long appliedRoute(){return ready&&!transitioning&&inboundQualified?applied:0;}
    public synchronized long observedInboundRoute(){return inbound;}
    /** Only vanilla Login/Respawn emission calls this. An unexpected sending
     * thread permanently disqualifies this connection's journal distribution. */
    public synchronized void outboundWorldPacket(boolean serverMainThread){
        if(!serverMainThread)outboundQualified=false;
        try{outbound=Math.incrementExact(outbound);}catch(ArithmeticException overflow){outboundQualified=false;}
    }
    /** Called in actual connection-delivery order, including ordered bundle
     * children. Does not discard outstanding older per-delivery proofs. */
    public synchronized void inboundWorldPacket(){
        try{inbound=Math.incrementExact(inbound);}catch(ArithmeticException overflow){inboundQualified=false;ready=false;}
    }
    public synchronized Proof capture(){return new Proof(localConnection,inbound,inboundQualified&&inbound>0);}
    public synchronized void rejectInboundOrder(){inboundQualified=false;ready=false;}
    public synchronized void beginAppliedTransition(){
        if(transitioning){inboundQualified=false;ready=false;return;}
        transitioning=true;ready=false;
        try{applied=Math.incrementExact(applied);}catch(ArithmeticException overflow){inboundQualified=false;}
        if(applied>inbound)inboundQualified=false;
    }
    public synchronized void finishAppliedTransition(boolean levelAvailable){
        if(!transitioning){inboundQualified=false;ready=false;return;}
        transitioning=false;ready=levelAvailable&&inboundQualified&&applied>0&&applied<=inbound;
    }
    public synchronized Admission admit(long wireRoute,Proof proof){
        if(!inboundQualified)return Admission.FAULTED;
        if(proof==null||!proof.qualified())return Admission.UNOBSERVED;
        if(!localConnection.equals(proof.localConnection()))return Admission.FOREIGN_CONNECTION;
        if(transitioning||!ready)return Admission.TRANSITIONING;
        return wireRoute==applied&&proof.inboundRoute()==applied?Admission.ACCEPT:Admission.WRONG_ROUTE;
    }
}
