package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.client.animation.AnimationClip;
import dev.capsulearena.client.animation.AnimationState;
import dev.capsulearena.format.ZoaAniFile;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelPlaybackStateTest {
    @Test void originalSingleSlotWritesMatchRawFloatBitsIncludingSignedZeroAndNanPayload() throws Exception {
        var audit = JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"model-playrate.json"))))
                .getAsJsonObject().getAsJsonObject("native");
        byte[] bytes = Files.readAllBytes(Path.of(audit.get("stdoutPath").getAsString()));
        assertEquals(audit.get("stdoutSha256").getAsString(), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        int rows = 0;
        for (String line : new String(bytes, java.nio.charset.StandardCharsets.UTF_8).split("\\R")) {
            if (!line.startsWith("playrate,0,")) continue;
            String[] cells = line.split(",");
            var state = new SourceModelPlaybackState();
            state.enterOrUpdateExternal(1, 1.7f);
            state.program(Float.intBitsToFloat((int) Long.parseUnsignedLong(cells[4], 16)));
            assertEquals((int) Long.parseUnsignedLong(cells[5], 16), Float.floatToRawIntBits(state.rate()), line);
            assertTrue(state.snapshot().obsOverride());
            assertEquals(1, state.snapshot().commands());
            rows++;
        }
        assertEquals(32, rows);
    }
    @Test void anUnchangedExternalWriterDoesNotEraseAnAbsoluteObsOverrideEveryRender() {
        var state = new SourceModelPlaybackState();
        state.enterOrUpdateExternal(7, 1.7f);
        state.program(.2f);
        for (int i = 0; i < 240; i++) state.enterOrUpdateExternal(7, 1.7f);
        assertEquals(.2f, state.rate());
        assertNotEquals(1.7f * .2f, state.rate());
        assertTrue(state.snapshot().obsOverride());
        state.enterOrUpdateExternal(8, 1.7f);
        assertEquals(1.7f, state.rate());
        assertFalse(state.snapshot().obsOverride());
        state.program(.7f);
        state.enterOrUpdateExternal(8, 2f);
        assertEquals(2f, state.rate());
        assertEquals(2, state.snapshot().commands());
    }
    @Test void eventsChangeTheNextAdvanceNotTheAlreadyCrossedInterval() {
        var rate = new SourceModelPlaybackState();
        var animation = new AnimationState();
        animation.play(new AnimationClip(new ZoaAniFile(3, 100, List.of(), "scalar")), false, 2f);
        rate.enterOrUpdateExternal(1, 2f);
        animation.setSpeed(rate.rate());
        animation.update(1f);
        assertEquals(3f, animation.getCurrentFrame());
        rate.program(.2f); // event at frame 1 was crossed AFTER the whole update
        assertEquals(3f, animation.getCurrentFrame());
        rate.enterOrUpdateExternal(1, 2f);
        animation.setSpeed(rate.rate());
        animation.update(1f);
        assertEquals(3.3f, animation.getCurrentFrame());
    }
    @Test void sameAssetModelsKeepIndependentRatesAndOnlyAnActualActionWriterResetsThem() {
        var bank = new SourceModelAppearanceBank();
        var asset = new Object();
        var normal = bank.resolve("normal", asset, List::of).playback();
        var alternate = bank.resolve("alternate", asset, List::of).playback();
        normal.enterOrUpdateExternal(1, 1f);normal.program(.1f);
        alternate.enterOrUpdateExternal(2, 1f);alternate.program(2f);
        assertEquals(.1f, bank.resolve("normal", asset, List::of).playback().rate());
        assertEquals(2f, alternate.rate());
        normal.program(.5f);assertEquals(2f, alternate.rate());
        normal.enterOrUpdateExternal(3, 1f);assertEquals(1f, normal.rate());
    }
    @Test void initializationWritesPersistUntilTheNextRealAnimationEntryNotAnInventedLoadTick() {
        var state = new SourceModelPlaybackState();state.program(.5f);
        assertEquals(.5f, state.rate());
        assertEquals(Long.MIN_VALUE, state.snapshot().actionEpoch());
        state.enterOrUpdateExternal(1, 1f);
        assertEquals(1f, state.rate());assertFalse(state.snapshot().obsOverride());
        state.program(.7f);state.program(1.5f);assertEquals(1.5f, state.rate());
    }
    @Test void realClientBridgeUsesOwnerStoreAndRestartEpochRatherThanAnInertRateCallback() throws Exception {
        String renderer = Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        String setup = Files.readString(Path.of("src/main/java/dev/capsulearena/client/ClientSetup.java"));
        assertTrue(setup.contains("UnitMeshRenderer.applyObsModelPlayRate"));
        assertTrue(renderer.contains("asset.getObsDataStore()!=store"));
        assertTrue(renderer.contains("animState.playbackEpoch != animState.obsPlaybackEpoch"));
        assertTrue(renderer.contains("long selectedPlaybackEpoch=animState.playbackEpoch"));
        assertTrue(renderer.contains("animState.obsPlaybackEpoch = selectedPlaybackEpoch"));
        int advance=renderer.indexOf("animState.mixer.update(deltaTicks)");
        int dispatch=renderer.indexOf("dispatchObsAnimationEvents(entity, def, model, modelLoc, animState)");
        assertTrue(advance>=0&&dispatch>advance,"OBS dispatch must follow the real source-frame advance");
        assertTrue(renderer.contains("if (!logicalModel && binding != null && advancePresentation)"),
                "non-world preview cannot consume the retained world form command's OBS events");
        assertTrue(renderer.contains("consumedPlaybackRate"));
    }
}
