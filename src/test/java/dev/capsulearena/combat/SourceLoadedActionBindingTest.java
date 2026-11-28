package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.data.SourceAssetIdentity;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static dev.capsulearena.combat.SourceLoadedActionBinding.Disposition.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceLoadedActionBindingTest {
    private static final SourceModelActionCatalog CATALOG = SourceModelActionCatalog.packagedUnitModel("2218");
    private static final SourceModelActionCatalog.Binding ACTION = CATALOG.action("atk01_stay03");
    private static byte[] resource(String path) throws Exception {
        try (InputStream input = SourceLoadedActionBindingTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(input); return input.readAllBytes();
        }
    }
    private static SourceAssetIdentity model() throws Exception {
        return SourceAssetIdentity.parsedBytes((ContentIdentity.namespace()+":"+ContentIdentity.root()+"/models/2218.mod"), resource(CATALOG.modelResourcePath()), 4);
    }
    private static SourceAssetIdentity animation() throws Exception {
        return SourceAssetIdentity.parsedBytes((ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/11709.ani"), resource(ACTION.animationResourcePath()), 9);
    }
    private static SourceLoadedActionBinding.Result verify(SourceAssetIdentity model, SourceAssetIdentity animation, int frames) {
        return SourceLoadedActionBinding.verify(CATALOG, ACTION, model, animation, frames, 4, 9);
    }
    @Test void actualPackagedBytesJoinTheSameCanonicalActionButNotRawPlaybackAuthority() throws Exception {
        var result = verify(model(), animation(), ACTION.inclusiveFrames());
        assertTrue(result.matched()); assertSame(ACTION, result.binding());
        assertEquals(6, result.binding().rawIndex()); assertEquals(43, result.binding().inclusiveFrames());
        assertTrue(result.binding().profile().hasStopDelays(), "resource matching must not remove the independent STOPDELAY gate");
    }
    @Test void sameNameAndFrameCountCannotQualifyChangedAnimationBytes() throws Exception {
        byte[] bytes = resource(ACTION.animationResourcePath()); bytes[bytes.length - 1] ^= 1;
        var changed = SourceAssetIdentity.parsedBytes((ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/11709.ani"), bytes, 9);
        var result = verify(model(), changed, 43);
        assertEquals(ANIMATION_BYTES_DIFFER, result.disposition()); assertNull(result.binding());
    }
    @Test void sameModelNameCannotQualifyChangedCommonOrGeometryBytes() throws Exception {
        byte[] bytes = resource(CATALOG.modelResourcePath()); bytes[bytes.length - 1] ^= 1;
        var changed = SourceAssetIdentity.parsedBytes((ContentIdentity.namespace()+":"+ContentIdentity.root()+"/models/2218.mod"), bytes, 4);
        assertEquals(MODEL_BYTES_DIFFER, verify(changed, animation(), 43).disposition());
    }
    @Test void identicalBytesFromAnEarlierIndependentCacheGenerationRemainStale() throws Exception {
        var model = model(); var animation = animation();
        assertEquals(STALE_MODEL_GENERATION, SourceLoadedActionBinding.verify(CATALOG, ACTION, model, animation, 43, 5, 9).disposition());
        assertEquals(STALE_ANIMATION_GENERATION, SourceLoadedActionBinding.verify(CATALOG, ACTION, model, animation, 43, 4, 10).disposition());
    }
    @Test void matchingDigestsDoNotAuthorizeAnotherResourceNamespaceOrPath() throws Exception {
        var model = model(); var animation = animation();
        assertEquals(WRONG_MODEL_RESOURCE, verify(new SourceAssetIdentity(("other:"+ContentIdentity.root()+"/models/2218.mod"), model.sha256(), 4), animation, 43).disposition());
        assertEquals(WRONG_ANIMATION_RESOURCE, verify(model, new SourceAssetIdentity((ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/11710.ani"), animation.sha256(), 9), 43).disposition());
        assertEquals(FRAME_DOMAIN_DIFFER, verify(model, animation, 42).disposition());
    }
    @Test void unrecordedBytesAndBindingsFromAnotherCatalogCannotBecomeCanonical() throws Exception {
        assertEquals(UNRECORDED_MODEL_BYTES, verify(null, animation(), 43).disposition());
        assertEquals(UNRECORDED_ANIMATION_BYTES, verify(model(), null, 43).disposition());
        var another = SourceModelActionCatalog.loadPackagedUnitModel("2218");
        assertEquals(NONCANONICAL_BINDING, SourceLoadedActionBinding.verify(CATALOG, another.action("atk01_stay03"), model(), animation(), 43, 4, 9).disposition());
    }
    @Test void parsedOnlyModelsAndClipsHaveNoInventedLoadedByteIdentity() throws Exception {
        var bytes = resource(CATALOG.modelResourcePath());
        var parsed = dev.capsulearena.format.ZoaModParser.parse(bytes, "2218.mod");
        assertNull(new dev.capsulearena.client.model.BakedArenaModel(parsed).loadedAssetIdentity());
        var ani = dev.capsulearena.format.ZoaAniParser.parse(resource(ACTION.animationResourcePath()), "11709.ani");
        assertNull(new dev.capsulearena.client.animation.AnimationClip(ani).loadedAssetIdentity());
    }
    @Test void identityIsAnImmutableDigestAndRejectsMalformedMetadata() {
        byte[] bytes = "abc".getBytes(StandardCharsets.UTF_8);
        var identity = SourceAssetIdentity.parsedBytes((ContentIdentity.namespace()+":"+ContentIdentity.root()+"/models/2218.mod"), bytes, 0); bytes[0] = 0;
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", identity.sha256());
        assertThrows(IllegalArgumentException.class, () -> new SourceAssetIdentity("2218", identity.sha256(), 0));
        assertThrows(IllegalArgumentException.class, () -> new SourceAssetIdentity(identity.resource(), "not-a-digest", 0));
        assertThrows(IllegalArgumentException.class, () -> new SourceAssetIdentity(identity.resource(), identity.sha256(), -1));
    }
}
