package dev.capsulearena.combat;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceTransformNotificationStateTest {
    @Test void every992ObservedNativeReceiverAndNormalReplayRowMatches() throws Exception {
        var stream=getClass().getClassLoader().getResourceAsStream("source/transform_notification_native.csv");assertNotNull(stream);
        int rows=0;
        try(var reader=new BufferedReader(new InputStreamReader(stream,StandardCharsets.US_ASCII))){
            for(String line;(line=reader.readLine())!=null;){
                if(!line.startsWith("receive,")&&!line.startsWith("normal,"))continue;
                var r=line.split(",",-1);assertEquals(22,r.length);
                int status=Integer.parseInt(r[2]),messageMode=Integer.parseInt(r[3]);
                boolean automatic=r[4].equals("1"),replay=r[5].equals("1"),pending=r[6].equals("1"),ready=r[7].equals("1"),flight=r[8].equals("1"),alternate=r[9].equals("1");
                var state=new SourceTransformNotificationState();state.restore(r[0].equals("normal")?messageMode:0,pending);
                var intent=r[0].equals("normal")?state.normalTransition(alternate,SourceUnitHurtState.fromSourceRaw(status)):
                    state.receive(new SourceTransformNotificationState.Message(messageMode,messageMode==1,automatic,replay),alternate,SourceUnitHurtState.fromSourceRaw(status));
                String order="";
                if(intent==SourceTransformNotificationState.Intent.DIRECT_SWAP)order="SW";
                if(intent==SourceTransformNotificationState.Intent.REPLAY_REQUEST){
                    order="CF";boolean queue=ready&&!flight;if(queue)order+="T";order+="U";
                    if(queue){state.started();order+="IA";}order+="J";
                }
                if(intent==SourceTransformNotificationState.Intent.AUTOMATIC_MOVE){
                    order="CTU";if(state.mode()==1){state.started();order+="IA";}order+="J";
                }
                assertEquals(Integer.parseInt(r[10]),state.mode(),line);
                assertEquals(r[11].equals("1"),state.deferred(),line);
                assertEquals(r[21],order,line);assertEquals(rows,Integer.parseInt(r[1]));rows++;
            }
        }
        assertEquals(992,rows);
    }
    @Test void mismatchDoesNotImmediatelyToggleOrClearTheDeferredFlag(){
        var state=new SourceTransformNotificationState();
        assertEquals(SourceTransformNotificationState.Intent.NONE,state.receive(SourceTransformNotificationState.Message.network("17018","17018",true),true,SourceUnitHurtState.SPECIAL));
        assertTrue(state.deferred());assertEquals(1,state.mode());
        assertEquals(SourceTransformNotificationState.Intent.NONE,state.receive(SourceTransformNotificationState.Message.network("17018","17017",true),true,SourceUnitHurtState.SPECIAL));
        assertEquals(2,state.mode());assertTrue(state.deferred());
        // Original NORMAL replay overwrites mode2 with1; NOT a guessed latest
        // network target/cancellation policy. Its request gate is separate.
        assertEquals(SourceTransformNotificationState.Intent.REPLAY_REQUEST,state.normalTransition(true,SourceUnitHurtState.SPECIAL));
        assertEquals(1,state.mode());assertFalse(state.deferred());
        assertEquals(SourceTransformNotificationState.Intent.NONE,state.normalTransition(true,SourceUnitHurtState.NORMAL));
    }
    @Test void ordinaryAutomaticHasNoLocalReadyGateButNormalReplayDoesNotSkipIt(){
        var state=new SourceTransformNotificationState();
        var message=SourceTransformNotificationState.Message.network("17018","17018",true);
        assertEquals(SourceTransformNotificationState.Intent.AUTOMATIC_MOVE,state.receive(message,true,SourceUnitHurtState.NORMAL));
        state.started();assertEquals(3,state.mode());state.released();assertEquals(0,state.mode());
        assertEquals(SourceTransformNotificationState.Intent.NONE,state.receive(message,true,SourceUnitHurtState.SPECIAL_HURT));
        assertEquals(SourceTransformNotificationState.Intent.REPLAY_REQUEST,state.normalTransition(true,SourceUnitHurtState.SPECIAL_HURT));
        assertEquals(1,state.mode(),"a blocked gate is not a fabricated completed/started transform");
    }
}
