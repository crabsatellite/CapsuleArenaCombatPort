package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import dev.capsulearena.combat.*;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.UUID;
import static dev.capsulearena.combat.SourceReactionModelJournal.*;
import static dev.capsulearena.combat.SourceReactionWireEnvelope.*;

/** Strict, bounded host codec. All checks precede externally sized allocation;
 * decoding creates immutable data only, never client/world/model operations. */
public final class SourceReactionWireCodec {
    private SourceReactionWireCodec(){}
    public static final StreamCodec<RegistryFriendlyByteBuf,SourceReactionWireEnvelope> CODEC=StreamCodec.of(
            SourceReactionWireCodec::write,SourceReactionWireCodec::read);
    public static void write(RegistryFriendlyByteBuf b,SourceReactionWireEnvelope e){
        int begin=b.writerIndex();b.writeByte(WIRE_FORMAT);
        b.writeByte(e instanceof Baseline?0:e instanceof Live?1:2);var h=e.header();
        b.writeVarLong(h.worldRoute());b.writeVarInt(h.actorId());b.writeUUID(h.actorUuid());b.writeUUID(h.streamId());b.writeVarLong(h.trackingEpoch());
        if(e instanceof Baseline x){
            b.writeVarLong(x.highWaterSerial());b.writeByte(switch(x.health()){case HEALTHY->0;case GENERATION_SUPPRESSED->1;case STREAM_FAULTED->2;});
            if(x.health()==Health.GENERATION_SUPPRESSED)b.writeVarLong(x.suppressedThroughGeneration());writeFinal(b,x.current());
        }else if(e instanceof Live x){
            var v=x.batch();b.writeVarLong(v.publicationSerial());b.writeLong(v.gameTick());b.writeVarInt(v.entityTick());
            bool(b,v.complete());b.writeByte(faultId(v.fault()));b.writeByte(v.windows().size());
            for(var w:v.windows())writeWindow(b,w);
            b.writeByte(v.commands().size());for(var command:v.commands()){
                b.writeByte(command instanceof EntryIntent?0:1);
                if(command instanceof EntryIntent entry)writeEntry(b,entry);else writeClear(b,(ClearIntent)command);
            }
            writeFinal(b,v.finalState());
        }else if(e instanceof StreamFault x){
            b.writeVarLong(x.lastGoodSerial());b.writeLong(x.failureGameTick());b.writeVarInt(x.failureEntityTick());
            b.writeByte(switch(x.failure()){case UNPUBLISHABLE_MODEL->0;case HANDOFF_DISCONTIGUOUS->1;});
        }
        if(b.writerIndex()-begin>MAX_BYTES)throw bad("encoded reaction payload exceeds bound");
    }
    public static SourceReactionWireEnvelope read(RegistryFriendlyByteBuf b){
        if(b.readableBytes()>MAX_BYTES)throw bad("reaction payload exceeds bound");
        try{
            if(b.readUnsignedByte()!=WIRE_FORMAT)throw bad("reaction wire format differs");
            int kind=b.readUnsignedByte();if(kind>2)throw bad("unknown reaction envelope kind");
            var h=new Header(positiveLong(b),nonnegativeInt(b),b.readUUID(),b.readUUID(),positiveLong(b));
            SourceReactionWireEnvelope out;
            if(kind==0){
                long high=nonnegativeLong(b);Health health=switch(b.readUnsignedByte()){case 0->Health.HEALTHY;case 1->Health.GENERATION_SUPPRESSED;case 2->Health.STREAM_FAULTED;default->throw bad("unknown baseline health");};
                long suppressed=health==Health.GENERATION_SUPPRESSED?positiveLong(b):0;out=new Baseline(h,high,health,suppressed,readFinal(b));
            }else if(kind==1){
                long serial=positiveLong(b),tick=b.readLong();int entityTick=nonnegativeInt(b);boolean complete=bool(b);var fault=readFault(b.readUnsignedByte());
                int count=b.readUnsignedByte();if(count>MAX_WINDOWS||complete!=(fault==Fault.NONE)||!complete&&count!=0)throw bad("invalid/partial window count");
                var windows=new ArrayList<Window>(count);for(int i=0;i<count;i++)windows.add(readWindow(b,h.actorUuid()));
                int commandCount=b.readUnsignedByte();if(commandCount>MAX_COMMANDS||!complete&&commandCount!=0)throw bad("invalid/partial command count");
                var commands=new ArrayList<Command>(commandCount);for(int i=0;i<commandCount;i++)commands.add(switch(b.readUnsignedByte()){
                    case 0->readEntry(b,h.actorUuid());case 1->readClear(b,h.actorUuid());default->throw bad("unknown reaction command tag");});
                out=new Live(h,new Batch(h.actorUuid(),h.streamId(),serial,tick,entityTick,complete,fault,windows,commands,readFinal(b)));
            }else{
                long serial=nonnegativeLong(b),tick=b.readLong();int entityTick=nonnegativeInt(b);
                StreamFailure failure=switch(b.readUnsignedByte()){case 0->StreamFailure.UNPUBLISHABLE_MODEL;case 1->StreamFailure.HANDOFF_DISCONTIGUOUS;default->throw bad("unknown stream failure");};
                out=new StreamFault(h,serial,tick,entityTick,failure);
            }
            if(b.isReadable())throw bad("trailing reaction payload bytes");return out;
        }catch(IndexOutOfBoundsException|IllegalArgumentException invalid){throw bad("invalid reaction payload",invalid);}
    }
    private static void writeWindow(RegistryFriendlyByteBuf b,Window w){
        b.writeVarLong(w.generation());b.writeVarInt(w.modelUpdate());b.writeByte(w.sourceStep());text(b,w.unitAtAdmission());profile(b,w.profile());
        b.writeVarInt(w.presentationSequence());contact(b,w.contact());
        b.writeInt(w.previousFrameBits());b.writeInt(w.frameBits());b.writeInt(w.terminalBits());b.writeInt(w.rateBits());bool(b,w.finished());b.writeByte(w.crossedControls().size());
        for(var c:w.crossedControls()){b.writeVarInt(c.frame());b.writeVarInt(c.ordinal());b.writeVarInt(c.type());b.writeInt(c.valueBits());}
        anchor(b,w.hostAnchor());
    }
    private static Window readWindow(RegistryFriendlyByteBuf b,UUID actor){
        long generation=positiveLong(b);int update=positiveInt(b),step=b.readUnsignedByte();String unit=text(b);var p=profile(b);int sequence=positiveInt(b);
        var contact=contact(b,actor);
        int previous=b.readInt(),frame=b.readInt(),terminal=b.readInt(),rate=b.readInt();boolean finished=bool(b);
        int count=b.readUnsignedByte();if(count>MAX_CONTROLS)throw bad("reaction controls exceed bound");
        var controls=new ArrayList<ControlBits>(count);for(int i=0;i<count;i++)controls.add(new ControlBits(nonnegativeInt(b),nonnegativeInt(b),nonnegativeInt(b),b.readInt()));
        return new Window(generation,update,step,unit,p,sequence,contact,previous,frame,terminal,rate,finished,controls,anchor(b));
    }
    private static void writeEntry(RegistryFriendlyByteBuf b,EntryIntent entry){
        b.writeByte(entry.afterWindows());b.writeByte(entry.sourceStep());b.writeVarLong(entry.generation());
        text(b,entry.unitAtAdmission());text(b,entry.requestedAction());profile(b,entry.profile());b.writeVarInt(entry.presentationSequence());
        contact(b,entry.contact());bool(b,entry.knockdown());anchor(b,entry.hostAnchor());
    }
    private static EntryIntent readEntry(RegistryFriendlyByteBuf b,UUID actor){
        int after=b.readUnsignedByte(),step=b.readUnsignedByte();long generation=positiveLong(b);
        String unit=text(b),requested=text(b);var profile=profile(b);int sequence=positiveInt(b);var contact=contact(b,actor);
        boolean knockdown=bool(b);return new EntryIntent(after,step,generation,unit,requested,profile,sequence,contact,knockdown,anchor(b));
    }
    private static void writeClear(RegistryFriendlyByteBuf b,ClearIntent clear){
        b.writeByte(clear.afterWindows());b.writeByte(clear.sourceStep());b.writeVarLong(clear.generation());
        text(b,clear.unitAtAdmission());profile(b,clear.profile());b.writeVarInt(clear.presentationSequence());contact(b,clear.contact());
        b.writeByte(switch(clear.reason()){case MC_RESPAWN->0;case MC_CINEMATIC_REPLACEMENT->1;});anchor(b,clear.hostAnchor());
    }
    private static ClearIntent readClear(RegistryFriendlyByteBuf b,UUID actor){
        int after=b.readUnsignedByte(),step=b.readUnsignedByte();long generation=positiveLong(b);String unit=text(b);
        var profile=profile(b);int sequence=positiveInt(b);var contact=contact(b,actor);
        ClearReason reason=switch(b.readUnsignedByte()){case 0->ClearReason.MC_RESPAWN;case 1->ClearReason.MC_CINEMATIC_REPLACEMENT;default->throw bad("unknown host clear reason");};
        return new ClearIntent(after,step,generation,unit,profile,sequence,contact,reason,anchor(b));
    }
    private static void anchor(RegistryFriendlyByteBuf b,HostAnchor a){
        b.writeLong(a.xBits());b.writeLong(a.yBits());b.writeLong(a.zBits());b.writeInt(a.yawBits());b.writeInt(a.pitchBits());b.writeInt(a.scaleBits());
    }
    private static HostAnchor anchor(RegistryFriendlyByteBuf b){return new HostAnchor(b.readLong(),b.readLong(),b.readLong(),b.readInt(),b.readInt(),b.readInt());}
    private static void contact(RegistryFriendlyByteBuf b,OrdinaryContactKey c){
        b.writeByte(c==null?0:1);
        if(c!=null){var s=c.shot();b.writeUUID(s.ownerUuid());b.writeUUID(s.releaseUuid());b.writeVarLong(s.actionSequence());b.writeVarInt(s.weaponId());b.writeVarInt(s.memberIndex());
            b.writeByte(switch(s.origin()){case DELIVERY->0;case MELEE->1;case MULTI->2;case CONTACT_ONLY->3;});b.writeVarLong(c.ordinal());b.writeUUID(c.targetUuid());}
    }
    private static OrdinaryContactKey contact(RegistryFriendlyByteBuf b,UUID actor){
        int tag=b.readUnsignedByte();if(tag>1)throw bad("unknown reaction contact tag");OrdinaryContactKey contact=null;
        if(tag==1){var owner=b.readUUID();var release=b.readUUID();long action=nonnegativeLong(b);int weapon=positiveInt(b),member=varInt(b);if(member< -1)throw bad("invalid member index");
            var origin=switch(b.readUnsignedByte()){case 0->OrdinaryShotKey.Origin.DELIVERY;case 1->OrdinaryShotKey.Origin.MELEE;case 2->OrdinaryShotKey.Origin.MULTI;case 3->OrdinaryShotKey.Origin.CONTACT_ONLY;default->throw bad("unknown contact origin");};
            long ordinal=positiveLong(b);var target=b.readUUID();if(!target.equals(actor))throw bad("reaction contact actor differs");
            contact=new OrdinaryContactKey(new OrdinaryShotKey(owner,release,action,weapon,member,origin),ordinal,target);
        }
        return contact;
    }
    private static void profile(RegistryFriendlyByteBuf b,ProfileId p){text(b,p.model());text(b,p.action());text(b,p.animation());b.writeVarInt(p.frames());}
    private static ProfileId profile(RegistryFriendlyByteBuf b){return new ProfileId(text(b),text(b),text(b),positiveInt(b));}
    private static void writeFinal(RegistryFriendlyByteBuf b,FinalState f){
        SourceReactionWireEnvelope.validateFinal(f);bool(b,f.clockPresent());b.writeVarLong(f.generation());text(b,f.unit());
        if(f.clockPresent()){
            profile(b,f.profile());var s=f.sample();b.writeByte(stageId(s.stage()));b.writeVarInt(s.updates());b.writeInt(Float.floatToRawIntBits(s.frame()));b.writeInt(Float.floatToRawIntBits(s.rate()));
            b.writeVarInt(s.holdUpdates());b.writeVarInt(s.resumeUpdate());b.writeVarInt(s.tailUpdates());b.writeVarInt(s.opacityCounter());
        }
        bool(b,f.unitStatusRaw()!=null);if(f.unitStatusRaw()!=null)b.writeVarInt(f.unitStatusRaw());b.writeVarInt(f.movementStateRaw());
    }
    private static FinalState readFinal(RegistryFriendlyByteBuf b){
        boolean present=bool(b);long generation=nonnegativeLong(b);String unit=text(b);ProfileId p=null;SourceReactionTimeline.Sample sample=null;
        if(present){p=profile(b);var stage=readStage(b.readUnsignedByte());int updates=nonnegativeInt(b);float frame=Float.intBitsToFloat(b.readInt()),rate=Float.intBitsToFloat(b.readInt());
            sample=new SourceReactionTimeline.Sample(stage,updates,frame,rate,varInt(b),varInt(b),varInt(b),varInt(b));}
        Integer status=bool(b)?varInt(b):null;var out=new FinalState(present,generation,unit,p,sample,status,varInt(b));SourceReactionWireEnvelope.validateFinal(out);return out;
    }
    private static void text(RegistryFriendlyByteBuf b,String text){
        int len = text.length();
        boolean asciiNonBlank = false;
        if (len > 0 && len <= MAX_TEXT_BYTES) {
            boolean allAscii = true;
            for (int i = 0; i < len; i++) {
                char c = text.charAt(i);
                if (c >= 0x80) { allAscii = false; break; }
                if (c > ' ') asciiNonBlank = true;
            }
            if (allAscii && asciiNonBlank) {
                b.writeVarInt(len);
                for (int i = 0; i < len; i++) b.writeByte(text.charAt(i));
                return;
            }
        }
        if(!StandardCharsets.UTF_8.newEncoder().canEncode(text))throw bad("malformed source identity");
        var bytes=text.getBytes(StandardCharsets.UTF_8);if(bytes.length<1||bytes.length>MAX_TEXT_BYTES||text.isBlank())throw bad("source identity exceeds bound");
        b.writeVarInt(bytes.length);b.writeBytes(bytes);
    }
    private static String text(RegistryFriendlyByteBuf b){
        int n=nonnegativeInt(b);if(n<1||n>MAX_TEXT_BYTES||n>b.readableBytes())throw bad("invalid source identity byte length");
        var bytes=new byte[n];b.readBytes(bytes);
        boolean allAscii = true;
        boolean nonBlank = false;
        for (int i = 0; i < n; i++) {
            byte ch = bytes[i];
            if (ch < 0) { allAscii = false; break; }
            if (ch > ' ') nonBlank = true;
        }
        if (allAscii) {
            if (!nonBlank) throw bad("blank source identity");
            return new String(bytes, StandardCharsets.US_ASCII);
        }
        try{var out=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            if(out.isBlank())throw bad("blank source identity");return out;
        }catch(java.nio.charset.CharacterCodingException invalid){throw bad("invalid UTF-8 source identity",invalid);}
    }
    private static void bool(RegistryFriendlyByteBuf b,boolean value){b.writeByte(value?1:0);}
    private static boolean bool(RegistryFriendlyByteBuf b){int v=b.readUnsignedByte();if(v>1)throw bad("noncanonical boolean");return v==1;}
    /** Canonical Minecraft two's-complement VarInts, including signed sentinels. */
    private static int varInt(RegistryFriendlyByteBuf b){
        int out=0,count=0,next;
        do{if(count==5)throw bad("VarInt overflow");next=b.readUnsignedByte();if(count==4&&(next&0xf0)!=0)throw bad("VarInt high bits overflow");out|=(next&127)<<(count++*7);}while((next&128)!=0);
        int n=1,remaining=out;while((remaining&~127)!=0){remaining>>>=7;n++;}if(n!=count)throw bad("noncanonical VarInt");return out;
    }
    private static long varLong(RegistryFriendlyByteBuf b){
        long out=0;int count=0,next;
        do{if(count==10)throw bad("VarLong overflow");next=b.readUnsignedByte();if(count==9&&(next&0xfe)!=0)throw bad("VarLong high bits overflow");out|=(long)(next&127)<<(count++*7);}while((next&128)!=0);
        int n=1;long remaining=out;while((remaining&~127L)!=0){remaining>>>=7;n++;}if(n!=count)throw bad("noncanonical VarLong");return out;
    }
    private static int nonnegativeInt(RegistryFriendlyByteBuf b){int n=varInt(b);if(n<0)throw bad("negative unsigned domain");return n;}
    private static int positiveInt(RegistryFriendlyByteBuf b){int n=nonnegativeInt(b);if(n==0)throw bad("zero positive domain");return n;}
    private static long nonnegativeLong(RegistryFriendlyByteBuf b){long n=varLong(b);if(n<0)throw bad("negative unsigned domain");return n;}
    private static long positiveLong(RegistryFriendlyByteBuf b){long n=nonnegativeLong(b);if(n==0)throw bad("zero positive domain");return n;}
    private static int faultId(Fault f){return switch(f){case NONE->0;case OWNER_MISMATCH->1;case OUT_OF_ORDER->2;case MISSING_MODEL_UPDATE->3;case WINDOW_OVERFLOW->4;case INVALID_WINDOW->5;case INVALID_FINAL_STATE->6;case INCOMPLETE_TICK->7;case ENTRY_OVERFLOW->8;case INVALID_ENTRY->9;case COMMAND_OVERFLOW->10;case INVALID_COMMAND->11;};}
    private static Fault readFault(int n){return switch(n){case 0->Fault.NONE;case 1->Fault.OWNER_MISMATCH;case 2->Fault.OUT_OF_ORDER;case 3->Fault.MISSING_MODEL_UPDATE;case 4->Fault.WINDOW_OVERFLOW;case 5->Fault.INVALID_WINDOW;case 6->Fault.INVALID_FINAL_STATE;case 7->Fault.INCOMPLETE_TICK;case 8->Fault.ENTRY_OVERFLOW;case 9->Fault.INVALID_ENTRY;case 10->Fault.COMMAND_OVERFLOW;case 11->Fault.INVALID_COMMAND;default->throw bad("unknown MODEL fault");};}
    private static int stageId(SourceReactionTimeline.Stage s){return switch(s){case HURT->0;case FALLING->1;case HELD->2;case GETUP->3;case TAIL->4;case DETACHED->5;case DONE->6;};}
    private static SourceReactionTimeline.Stage readStage(int n){return switch(n){case 0->SourceReactionTimeline.Stage.HURT;case 1->SourceReactionTimeline.Stage.FALLING;case 2->SourceReactionTimeline.Stage.HELD;case 3->SourceReactionTimeline.Stage.GETUP;case 4->SourceReactionTimeline.Stage.TAIL;case 5->SourceReactionTimeline.Stage.DETACHED;case 6->SourceReactionTimeline.Stage.DONE;default->throw bad("unknown MODEL stage");};}
    private static io.netty.handler.codec.DecoderException bad(String message){return new io.netty.handler.codec.DecoderException(message);}
    private static io.netty.handler.codec.DecoderException bad(String message,Throwable cause){return new io.netty.handler.codec.DecoderException(message,cause);}
}
