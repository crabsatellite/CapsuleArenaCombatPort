package dev.capsulearena.combat;

import java.util.*;
import java.util.function.Consumer;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import dev.capsulearena.network.ReactionModelPayload;
import dev.capsulearena.network.SourceReactionWireCodec;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.capsulearena.combat.SourceReactionModelJournal.*;
import static dev.capsulearena.combat.SourceReactionWireEnvelope.*;

/** Real Minecraft ByteBuf codecs without booting a game/render/audio device. */
class SourceReactionWireCodecTest {
    private static final UUID ACTOR=UUID.randomUUID(),STREAM=UUID.randomUUID();
    private static final Header HEADER=new Header(1,7,ACTOR,STREAM,1);
    private static final ProfileId PROFILE=new ProfileId("高".repeat(42),"hurt_melee","0658",40);
    private static RegistryFriendlyByteBuf buffer(){return new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);}
    private static FinalState state(SourceReactionTimeline.Stage stage){
        return new FinalState(true,2,"10001",PROFILE,new SourceReactionTimeline.Sample(stage,1,-0f,-0f,0,-1,-1,0),null,11);
    }
    private static FinalState absent(){return new FinalState(false,0,"10001",null,null,null,1);}
    private static Window window(OrdinaryShotKey.Origin origin){
        var contact=new OrdinaryContactKey(new OrdinaryShotKey(UUID.randomUUID(),UUID.randomUUID(),Long.MAX_VALUE,Integer.MAX_VALUE,-1,origin),Long.MAX_VALUE,ACTOR);
        return new Window(2,1,3,"10001",PROFILE,Integer.MAX_VALUE,contact,Integer.MIN_VALUE,Integer.MIN_VALUE,Float.floatToRawIntBits(39),Integer.MIN_VALUE,false,
                List.of(new ControlBits(0,0,12,Integer.MIN_VALUE),new ControlBits(0,1,17,Float.floatToRawIntBits(1))),HostAnchor.of(-0d,Double.MAX_VALUE,-Double.MIN_VALUE,-0f,Float.MAX_VALUE,Float.MIN_VALUE));
    }
    private static byte[] bytes(SourceReactionWireEnvelope e){var b=buffer();try{SourceReactionWireCodec.write(b,e);var out=new byte[b.readableBytes()];b.readBytes(out);return out;}finally{b.release();}}
    private static SourceReactionWireEnvelope decode(byte[] bytes){var b=buffer();try{b.writeBytes(bytes);return SourceReactionWireCodec.read(b);}finally{b.release();}}
    private static void invalid(Consumer<RegistryFriendlyByteBuf> write){var b=buffer();try{write.accept(b);assertThrows(DecoderException.class,()->SourceReactionWireCodec.read(b));}finally{b.release();}}
    private static void header(RegistryFriendlyByteBuf b,int kind){b.writeByte(WIRE_FORMAT);b.writeByte(kind);b.writeVarLong(1);b.writeVarInt(7);b.writeUUID(ACTOR);b.writeUUID(STREAM);b.writeVarLong(1);}
    private static void absentBody(RegistryFriendlyByteBuf b){b.writeByte(0);b.writeVarLong(0);b.writeVarInt(5);b.writeBytes(new byte[]{'1','0','0','0','1'});b.writeByte(0);b.writeVarInt(1);}
    @Test void everyEnvelopeRoundTripsEveryFieldAndSignedZero(){
        for(var health:Health.values())for(var stage:SourceReactionTimeline.Stage.values()){
            var e=new Baseline(HEADER,Long.MAX_VALUE,health,health==Health.GENERATION_SUPPRESSED?2:0,state(stage));
            var out=(Baseline)decode(bytes(e));assertEquals(e,out);assertEquals(Integer.MIN_VALUE,Float.floatToRawIntBits(out.current().sample().frame()));assertEquals(Integer.MIN_VALUE,Float.floatToRawIntBits(out.current().sample().rate()));
        }
        assertEquals(new Baseline(HEADER,0,Health.HEALTHY,0,absent()),decode(bytes(new Baseline(HEADER,0,Health.HEALTHY,0,absent()))));
        for(var failure:StreamFailure.values()){var e=new StreamFault(HEADER,Long.MAX_VALUE,Long.MIN_VALUE,Integer.MAX_VALUE,failure);assertEquals(e,decode(bytes(e)));}
    }
    @Test void contactsUseExplicitOriginTagsAndRawWindowBitsRoundTrip(){
        for(var origin:OrdinaryShotKey.Origin.values()){
            var e=new Live(HEADER,new Batch(ACTOR,STREAM,Long.MAX_VALUE,Long.MIN_VALUE,Integer.MAX_VALUE,true,Fault.NONE,List.of(window(origin)),List.of(),state(SourceReactionTimeline.Stage.HURT)));
            var out=(Live)decode(bytes(e));assertEquals(e,out);assertEquals(Long.MIN_VALUE,out.batch().windows().getFirst().hostAnchor().xBits());assertEquals(Integer.MIN_VALUE,out.batch().windows().getFirst().previousFrameBits());
        }
    }
    @Test void entryIntentsRoundTripExactRequestsFallbackContactsAndHostBits(){
        var w=window(OrdinaryShotKey.Origin.MELEE);
        var e=new EntryIntent(0,2,2,"10001","hurt_melee",PROFILE,Integer.MAX_VALUE,w.contact(),false,w.hostAnchor());
        var live=new Live(HEADER,new Batch(ACTOR,STREAM,1,2,3,true,Fault.NONE,List.of(w),List.of(e),state(SourceReactionTimeline.Stage.HURT)));
        assertEquals(live,decode(bytes(live)));assertEquals(List.of(e,w),((Live)decode(bytes(live))).batch().timeline());
        var profile=new ProfileId("0209","knockdown","0658",40);
        var fallback=new EntryIntent(0,3,3,"10001","knockdown_back",profile,3,null,true,w.hostAnchor());
        var finalOnly=new FinalState(true,3,"10001",profile,new SourceReactionTimeline.Sample(SourceReactionTimeline.Stage.FALLING,0,0,1,0,-1,-1,0),2,12);
        var only=new Live(HEADER,new Batch(ACTOR,STREAM,2,3,4,true,Fault.NONE,List.of(),List.of(fallback),finalOnly));
        assertEquals(only,decode(bytes(only)));assertEquals("knockdown_back",((Live)decode(bytes(only))).batch().entries().getFirst().requestedAction());
        byte[] full=bytes(only);for(int i=0;i<full.length;i++){int endIndex=i;assertThrows(DecoderException.class,()->decode(Arrays.copyOf(full,endIndex)),"entry truncation "+i);}
    }
    @Test void entryCountFaultPrefixKindAndStepAreRejectedBeforeAdmission(){
        for(int count:new int[]{MAX_COMMANDS+1,255})invalid(b->{header(b,1);b.writeVarLong(1);b.writeLong(0);b.writeVarInt(0);b.writeByte(1);b.writeByte(0);b.writeByte(0);b.writeByte(count);});
        invalid(b->{header(b,1);b.writeVarLong(1);b.writeLong(0);b.writeVarInt(0);b.writeByte(0);b.writeByte(1);b.writeByte(0);b.writeByte(1);});
        var e=new EntryIntent(0,3,2,"10001","hurt_melee",PROFILE,2,null,false,HostAnchor.of(0,0,0,0,0,1));
        var end=new FinalState(true,2,"10001",PROFILE,new SourceReactionTimeline.Sample(SourceReactionTimeline.Stage.HURT,0,0,1,0,-1,-1,0),null,11);
        var full=bytes(new Live(HEADER,new Batch(ACTOR,STREAM,1,0,0,true,Fault.NONE,List.of(),List.of(e),end)));
        var scan=buffer();try{
            scan.writeBytes(full);scan.skipBytes(37);scan.readVarLong();scan.readLong();scan.readVarInt();scan.skipBytes(4);
            int commandTag=scan.readerIndex();scan.readByte();
            int after=scan.readerIndex();scan.readByte();int step=scan.readerIndex();scan.readByte();scan.readVarLong();
            int n=scan.readVarInt();scan.skipBytes(n);n=scan.readVarInt();int requested=scan.readerIndex();scan.skipBytes(n);
            for(int i=0;i<3;i++){n=scan.readVarInt();scan.skipBytes(n);}scan.readVarInt();scan.readVarInt();scan.readByte();int kind=scan.readerIndex();
            for(int[] mutation:new int[][]{{commandTag,2},{after,1},{step,0},{requested,'x'},{kind,1},{kind,2}}){var bad=full.clone();bad[mutation[0]]=(byte)mutation[1];assertThrows(DecoderException.class,()->decode(bad));}
        }finally{scan.release();}
    }
    @Test void clearCommandsRoundTripInMixedOrderAndStandaloneWithBothHostReasons(){
        var w=window(OrdinaryShotKey.Origin.MELEE);
        var entry=new EntryIntent(0,2,2,"10001","hurt_melee",PROFILE,w.presentationSequence(),w.contact(),false,w.hostAnchor());
        var end=new FinalState(false,2,"10001",null,null,null,1);
        for(var reason:ClearReason.values()){
            var clear=new ClearIntent(1,3,2,"10001",PROFILE,w.presentationSequence(),w.contact(),reason,w.hostAnchor());
            var live=new Live(HEADER,new Batch(ACTOR,STREAM,1,2,3,true,Fault.NONE,List.of(w),List.of(entry,clear),end));
            var decoded=(Live)decode(bytes(live));assertEquals(live,decoded);assertEquals(List.of(entry,w,clear),decoded.batch().timeline());
            var standalone=new Live(HEADER,new Batch(ACTOR,STREAM,2,3,4,true,Fault.NONE,List.of(),
                    List.of(new ClearIntent(0,0,2,"10001",PROFILE,2,null,reason,w.hostAnchor())),end));
            byte[] full=bytes(standalone);assertEquals(standalone,decode(full));
            for(int i=0;i<full.length;i++){int length=i;assertThrows(DecoderException.class,()->decode(Arrays.copyOf(full,length)),"clear truncation "+i);}
        }
    }
    @Test void actualTraceExporterKeepsConcreteEntryAndClearFieldsFromWildcardCommandList(){
        var anchor=HostAnchor.of(-0d,2,3,-0f,0,1);
        var entry=new EntryIntent(0,3,2,"10001","hurt_melee",PROFILE,2,null,false,anchor);
        var clear=new ClearIntent(0,3,2,"10001",PROFILE,2,null,ClearReason.MC_CINEMATIC_REPLACEMENT,anchor);
        var end=new FinalState(false,2,"10001",null,null,null,1);
        var live=new Live(HEADER,new Batch(ACTOR,STREAM,1,2,3,true,Fault.NONE,List.of(),List.of(entry,clear),end));
        var exported=dev.capsulearena.test.ArenaReactionJournalClientTest.evidenceGson().toJsonTree(new ReactionModelPayload(live)).getAsJsonObject()
                .getAsJsonObject("envelope").getAsJsonObject("batch").getAsJsonArray("commands");
        assertEquals(2,exported.size());var e=exported.get(0).getAsJsonObject();var c=exported.get(1).getAsJsonObject();
        assertEquals(3,e.get("sourceStep").getAsInt());assertEquals("hurt_melee",e.get("requestedAction").getAsString());
        assertEquals("MC_CINEMATIC_REPLACEMENT",c.get("reason").getAsString());assertEquals(2,c.get("generation").getAsLong());
        assertEquals(Long.MIN_VALUE,e.getAsJsonObject("hostAnchor").get("xBits").getAsLong());
        assertEquals(Integer.MIN_VALUE,c.getAsJsonObject("hostAnchor").get("yawBits").getAsInt());
        assertEquals(PROFILE.action(),c.getAsJsonObject("profile").get("action").getAsString());
    }
    @Test void unknownClearReasonPhaseAndForeignContactFailClosed(){
        var end=new FinalState(false,2,"10001",null,null,null,1);
        var clear=new ClearIntent(0,0,2,"10001",PROFILE,2,null,ClearReason.MC_RESPAWN,HostAnchor.of(0,0,0,0,0,1));
        var full=bytes(new Live(HEADER,new Batch(ACTOR,STREAM,1,0,0,true,Fault.NONE,List.of(),List.of(clear),end)));
        var scan=buffer();try{
            scan.writeBytes(full);scan.skipBytes(37);scan.readVarLong();scan.readLong();scan.readVarInt();scan.skipBytes(4);
            int tag=scan.readerIndex();scan.readByte();scan.readByte();int step=scan.readerIndex();scan.readByte();scan.readVarLong();
            for(int i=0;i<4;i++){int size=scan.readVarInt();scan.skipBytes(size);}scan.readVarInt();scan.readVarInt();scan.readByte();int reason=scan.readerIndex();
            for(int[] mutation:new int[][]{{tag,2},{step,4},{reason,2},{reason,255}}){var bad=full.clone();bad[mutation[0]]=(byte)mutation[1];assertThrows(DecoderException.class,()->decode(bad));}
        }finally{scan.release();}
        var foreign=new OrdinaryContactKey(new OrdinaryShotKey(UUID.randomUUID(),UUID.randomUUID(),1,1,0,OrdinaryShotKey.Origin.MELEE),1,UUID.randomUUID());
        assertThrows(IllegalArgumentException.class,()->new Live(HEADER,new Batch(ACTOR,STREAM,1,0,0,true,Fault.NONE,List.of(),
                List.of(new ClearIntent(0,0,2,"10001",PROFILE,2,foreign,ClearReason.MC_RESPAWN,clear.hostAnchor())),end)));
    }
    @Test void everyProducerFaultHasStableNonpartialEnvelope(){
        for(var fault:Fault.values()){
            var e=new Live(HEADER,new Batch(ACTOR,STREAM,1,0,0,fault==Fault.NONE,fault,List.of(),List.of(),absent()));assertEquals(e,decode(bytes(e)));
        }
    }
    @Test void decodeDoesNotSerializeLocalDeliveryProofAndCopyIsFresh(){
        var wire=new ReactionModelPayload(new Baseline(HEADER,0,Health.HEALTHY,0,absent()));var proof=new SourceReactionWorldRoute.Proof(UUID.randomUUID(),1,true);
        var a=wire.delivered(proof);var second=wire.delivered(proof);assertNotSame(a,second);assertNotSame(a,wire);assertEquals(a,second);
        var b=buffer();try{ReactionModelPayload.STREAM_CODEC.encode(b,a);var out=ReactionModelPayload.STREAM_CODEC.decode(b);assertEquals(wire.envelope(),out.envelope());assertNull(out.ingress());}finally{b.release();}
    }
    @Test void allTruncationPointsFailClosedAndTrailingAndOversizeReject(){
        var full=bytes(new Live(HEADER,new Batch(ACTOR,STREAM,1,2,3,true,Fault.NONE,List.of(window(OrdinaryShotKey.Origin.MELEE)),List.of(),state(SourceReactionTimeline.Stage.HURT))));
        for(int n=0;n<full.length;n++){byte[] prefix=Arrays.copyOf(full,n);assertThrows(DecoderException.class,()->decode(prefix),"truncation "+n);}
        assertThrows(DecoderException.class,()->decode(Arrays.copyOf(full,full.length+1)));assertThrows(DecoderException.class,()->decode(new byte[MAX_BYTES+1]));
    }
    @Test void unknownEnvelopeAndBaselineTagsReject(){
        invalid(b->{b.writeByte(WIRE_FORMAT+1);});invalid(b->{b.writeByte(WIRE_FORMAT);b.writeByte(3);});
        for(int version:new int[]{1,2}){var prior=bytes(new Baseline(HEADER,0,Health.HEALTHY,0,absent()));prior[0]=(byte)version;
            assertThrows(DecoderException.class,()->decode(prior),"old versions cannot silently drop host clear commands");}
        invalid(b->{header(b,0);b.writeVarLong(0);b.writeByte(3);absentBody(b);});
        invalid(b->{header(b,2);b.writeVarLong(0);b.writeLong(0);b.writeVarInt(0);b.writeByte(2);});
    }
    @Test void canonicalVarIntsRejectOverlongAndOverflowInHeader(){
        invalid(b->{b.writeByte(WIRE_FORMAT);b.writeByte(0);b.writeBytes(new byte[]{(byte)0x81,0});});
        invalid(b->{b.writeByte(WIRE_FORMAT);b.writeByte(0);for(int i=0;i<9;i++)b.writeByte(0x80);b.writeByte(2);});
        invalid(b->{b.writeByte(WIRE_FORMAT);b.writeByte(0);b.writeVarLong(1);b.writeBytes(new byte[]{(byte)0x87,0});});
        invalid(b->{b.writeByte(WIRE_FORMAT);b.writeByte(0);b.writeVarLong(1);for(int i=0;i<4;i++)b.writeByte(0xff);b.writeByte(0x10);});
        invalid(b->{b.writeByte(WIRE_FORMAT);b.writeByte(0);b.writeVarLong(-1);});
    }
    @Test void strictBooleanAndTextLengthsRejectBeforeExternalAllocation(){
        invalid(b->{header(b,0);b.writeVarLong(0);b.writeByte(0);b.writeByte(2);});
        for(int size:new int[]{0,129,Integer.MAX_VALUE,-1})invalid(b->{header(b,0);b.writeVarLong(0);b.writeByte(0);b.writeByte(0);b.writeVarLong(0);b.writeVarInt(size);});
        for(byte[] text:new byte[][]{{(byte)0xc0,(byte)0xaf},{(byte)0xed,(byte)0xa0,(byte)0x80},{' ',' '}})invalid(b->{header(b,0);b.writeVarLong(0);b.writeByte(0);b.writeByte(0);b.writeVarLong(0);b.writeVarInt(text.length);b.writeBytes(text);b.writeByte(0);b.writeVarInt(1);});
    }
    @Test void unknownFaultPartialFaultAndCountOverflowReject(){
        for(int fault:new int[]{0,1,255})invalid(b->{header(b,1);b.writeVarLong(1);b.writeLong(0);b.writeVarInt(0);b.writeByte(fault==0?1:0);b.writeByte(fault);b.writeByte(4);});
        invalid(b->{header(b,1);b.writeVarLong(1);b.writeLong(0);b.writeVarInt(0);b.writeByte(0);b.writeByte(1);b.writeByte(1);});
        invalid(b->{header(b,1);b.writeVarLong(1);b.writeLong(0);b.writeVarInt(0);b.writeByte(1);b.writeByte(1);b.writeByte(0);});
    }
    @Test void binaryWindowControlOriginAndNonfiniteFieldsReject(){
        var valid=bytes(new Live(HEADER,new Batch(ACTOR,STREAM,1,2,3,true,Fault.NONE,List.of(window(OrdinaryShotKey.Origin.MELEE)),List.of(),state(SourceReactionTimeline.Stage.HURT))));
        var inspect=buffer();try{
            inspect.writeBytes(valid);inspect.skipBytes(37);inspect.readVarLong();inspect.readLong();inspect.readVarInt();inspect.skipBytes(3);
            inspect.readVarLong();inspect.readVarInt();int step=inspect.readerIndex();inspect.readByte();for(int i=0;i<4;i++){int n=inspect.readVarInt();inspect.skipBytes(n);}inspect.readVarInt();inspect.readVarInt();int contact=inspect.readerIndex();inspect.readByte();
            inspect.skipBytes(32);inspect.readVarLong();inspect.readVarInt();inspect.readVarInt();int origin=inspect.readerIndex();inspect.readByte();inspect.readVarLong();inspect.skipBytes(16);int previous=inspect.readerIndex();inspect.skipBytes(16);int bool=inspect.readerIndex();inspect.readByte();int count=inspect.readerIndex();
            for(int[] change:new int[][]{{step,0},{contact,2},{origin,4},{bool,2},{count,17}}){var altered=valid.clone();altered[change[0]]=(byte)change[1];assertThrows(DecoderException.class,()->decode(altered));}
            var altered=valid.clone();altered[previous]=0x7f;altered[previous+1]=(byte)0x80;altered[previous+2]=0;altered[previous+3]=0;assertThrows(DecoderException.class,()->decode(altered));
        }finally{inspect.release();}
    }
    @Test void finalDomainAndOwnerMismatchRejectBeforeWireAdmission(){
        assertThrows(IllegalArgumentException.class,()->new Baseline(HEADER,0,Health.HEALTHY,0,new FinalState(false,0,"10001",null,null,999,1)));
        assertThrows(IllegalArgumentException.class,()->new Baseline(HEADER,0,Health.HEALTHY,0,new FinalState(false,0,"10001",null,null,null,999)));
        for(int field=0;field<6;field++){
            int which=field;assertThrows(IllegalArgumentException.class,()->new Baseline(HEADER,0,Health.HEALTHY,0,new FinalState(true,1,"10001",PROFILE,
                    new SourceReactionTimeline.Sample(SourceReactionTimeline.Stage.HURT,which==0?-1:0,which==1?40:0,1,which==2?-1:0,which==3?-2:-1,which==4?-2:-1,which==5?-1:0),1,11)));
        }
        var other=new Header(1,7,UUID.randomUUID(),STREAM,1);assertThrows(IllegalArgumentException.class,()->new Live(other,new Batch(ACTOR,STREAM,1,2,3,true,Fault.NONE,List.of(),List.of(),absent())));
    }
}
