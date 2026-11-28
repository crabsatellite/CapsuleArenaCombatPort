package dev.capsulearena.client.audio;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class SourceAudioBufferWarmupTest {
    @Test void partialExternalPackPreservesOrdinaryWarmupsAndReplacesWithoutDuplicatingWeights(){
        var base=JsonParser.parseString("{\"keep\":{\"sounds\":[{\"name\":\"author:old\"}]},\"replace\":{\"sounds\":[{\"name\":\"author:before\"}]},\"append\":{\"sounds\":[{\"name\":\"author:before\"}]}}").getAsJsonObject();
        var overlay=JsonParser.parseString("{\"replace\":{\"replace\":true,\"sounds\":[{\"name\":\"author:after\"}]},\"append\":{\"sounds\":[{\"name\":\"author:after\"}]}}").getAsJsonObject();
        var merged=SourceAudioBufferWarmup.mergeDefinitions(java.util.List.of(base,overlay));
        assertEquals("author:sounds/old.ogg",SourceAudioBufferWarmup.singleBufferFile(merged,"keep"));
        assertEquals("author:sounds/after.ogg",SourceAudioBufferWarmup.singleBufferFile(merged,"replace"));
        assertEquals("",SourceAudioBufferWarmup.singleBufferFile(merged,"append"));assertEquals(1,base.getAsJsonObject("append").getAsJsonArray("sounds").size());
    }
    @Test void literalRegisteredFilenameNotGuessedFromNativeFilename(){
        var root=JsonParser.parseString(("{\"event\":{\"sounds\":[{\"name\":\""+ContentIdentity.namespace()+":"+ContentIdentity.root()+"/sfx/0126\"}]}}")).getAsJsonObject();
        assertEquals((ContentIdentity.namespace()+":sounds/"+ContentIdentity.root()+"/sfx/0126.ogg"),SourceAudioBufferWarmup.singleBufferFile(root,"event"));
        assertEquals("",SourceAudioBufferWarmup.singleBufferFile(root,"missing"));
    }
    @Test void weightedAliasesAndStreamingNeverConsumeRandomOrGuessAStaticBuffer(){
        for(String sound:java.util.List.of("[{\"name\":\"one\",\"stream\":true}]","[{\"name\":\"one\",\"type\":\"event\"}]","[\"one\"]","[{\"name\":\"one\"},{\"name\":\"two\"}]")){
            var root=JsonParser.parseString("{\"event\":{\"sounds\":"+sound+"}}").getAsJsonObject();assertEquals("",SourceAudioBufferWarmup.singleBufferFile(root,"event"));}
    }
    @Test void warmingLoadsBuffersWithoutChangingVoiceAdmissionOrWaitingOnInput() throws Exception {
        var source=Files.readString(Path.of("src/main/java/dev/capsulearena/client/audio/SourceAudioBufferWarmup.java"));
        assertTrue(source.contains("getCompleteBuffer(path)"));assertTrue(source.contains("ENTRIES.containsKey(path)"));
        assertFalse(source.contains(".join()"));assertFalse(source.contains(".getSoundManager().play("));assertFalse(source.contains(".select("));
    }
}
