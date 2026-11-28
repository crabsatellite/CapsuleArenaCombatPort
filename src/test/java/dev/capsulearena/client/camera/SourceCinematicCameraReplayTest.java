package dev.capsulearena.client.camera;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Complete native numerical camera sequences, not original scene/pixel parity. */
class SourceCinematicCameraReplayTest {
    private static SourceSpecialCameraStateMachine.Vector vector(JsonArray v) {
        return new SourceSpecialCameraStateMachine.Vector(v.get(0).getAsFloat(),v.get(1).getAsFloat(),v.get(2).getAsFloat());
    }
    private static void apply(SourceSpecialCameraStateMachine state,JsonObject command) {
        var v=command.getAsJsonArray("values");
        switch(command.get("api").getAsString()) {
            case "SetCameraPos" -> state.setCameraPos(vector(v));
            case "SetCameraPosEx" -> state.setCameraPosEx(vector(v),v.get(3).getAsFloat());
            case "SetDestOffsetPos" -> state.setDestOffsetPos(vector(v));
            case "SetCameraRotate" -> state.setCameraRotate(v.get(0).getAsFloat(),v.get(1).getAsFloat());
            case "SetAssailantLookAtRotate" -> state.setAssailantLookAtRotate(0);
            case "SetCameraNormal" -> state.setCameraNormal(v.get(0).getAsFloat());
            default -> fail("unrecorded original camera API");
        }
    }
    private static double error(SourceSpecialCameraViewKernel.Vector actual,JsonArray expected) {
        return Math.max(Math.abs(actual.x()-expected.get(0).getAsFloat()),Math.max(Math.abs(actual.y()-expected.get(1).getAsFloat()),Math.abs(actual.z()-expected.get(2).getAsFloat())));
    }
    @Test void all24NativeSequencesKeepSourceOffsetSmoothingShortestYawDestinationAndTerminal()throws Exception {
        var report=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"cinematic-camera-replay.json")))).getAsJsonObject();
        int cases=0,rows=0;double maxEye=0,maxTarget=0,maxDirection=0,maxInternal=0;
        for(var item:report.getAsJsonArray("cases")) {
            var c=item.getAsJsonObject();var normal=c.getAsJsonArray("normalProfile");
            var state=new SourceSpecialCameraStateMachine(new SourceSpecialCameraStateMachine.NormalProfile(normal.get(0).getAsFloat(),normal.get(1).getAsFloat(),normal.get(2).getAsFloat(),1));
            float yaw=c.get("yaw").getAsFloat(),pitch=c.get("pitch").getAsFloat();
            var kernel=new SourceSpecialCameraViewKernel(yaw,pitch,state.snapshot());var frame=SourceSpecialCameraViewKernel.Frame.fromYaw(yaw);
            kernel.advance(state.snapshot(),frame); // Native bind/ordinary update, before source Init callback.
            var commands=c.getAsJsonArray("commands");int cursor=0;
            for(var row0:c.getAsJsonArray("views")) {
                var row=row0.getAsJsonObject();int update=row.get("update").getAsInt();
                while(cursor<commands.size()&&commands.get(cursor).getAsJsonObject().get("update").getAsInt()==update)apply(state,commands.get(cursor++).getAsJsonObject());
                state.advanceSourceUpdate();var actual=kernel.advance(state.snapshot(),frame);
                double eye=error(actual.eye(),row.getAsJsonArray("eye")),target=error(actual.target(),row.getAsJsonArray("target")),direction=error(actual.direction(),row.getAsJsonArray("direction"));
                double internal=Math.max(Math.abs(actual.yaw()-row.get("yaw").getAsFloat()),Math.max(Math.abs(actual.pitch()-row.get("pitch").getAsFloat()),Math.abs(actual.fov()-row.get("fov").getAsFloat())));
                assertTrue(eye<.0004&&target<.0004&&direction<.000004&&internal<.000004,c.get("label").getAsString()+" update="+update+" eye="+eye+" target="+target+" direction="+direction+" internal="+internal);
                maxEye=Math.max(maxEye,eye);maxTarget=Math.max(maxTarget,target);maxDirection=Math.max(maxDirection,direction);maxInternal=Math.max(maxInternal,internal);rows++;
            }
            assertEquals(commands.size(),cursor);cases++;
        }
        assertEquals(24,cases);assertEquals(12606,rows);
        System.out.printf("CINEMATIC_CAMERA_REPLAY cases=%d rows=%d maxEye=%g maxTarget=%g maxDirection=%g maxInternal=%g originalSceneParity=false%n",cases,rows,maxEye,maxTarget,maxDirection,maxInternal);
    }
}
