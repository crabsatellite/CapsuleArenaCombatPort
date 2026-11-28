package dev.capsulearena.client.render;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelAppearanceBankTest {
    private List<SourceModelMaterialState.Material> initial() {
        var c = new SourceModelMaterialState.Colour(1, 1, 1, 1);
        return List.of(new SourceModelMaterialState.Material(c, c, c, c, 3));
    }
    @Test void sameAssetModelsKeepIndependentTablesAndInitializationSurvivesRoundTrip() {
        var bank = new SourceModelAppearanceBank(); var asset = new Object();
        var ms = bank.resolve("11126", asset, this::initial);
        var ma = bank.resolve("11127", asset, this::initial);
        assertNotEquals(ms.id(), ma.id()); assertNotSame(ms.materials(), ma.materials());
        ms.materials().write(0, 2, new SourceModelMaterialState.Colour(.125f, .25f, .375f, 1), 7);
        ms.initialize(()->{},()->fail("successful initialization must not retire resources"));
        var returned = bank.resolve("11126", asset, this::initial);
        assertSame(ms, returned); assertTrue(returned.initialized()); assertFalse(ma.initialized());
        assertEquals(.125f, returned.materials().original(0).emissive().r());
        assertEquals(1, ma.materials().original(0).emissive().r());
    }
    @Test void realAssetReloadAndFullClearReconstructButAnotherFormDoesNot() {
        var bank = new SourceModelAppearanceBank(); var asset = new Object();
        var first = bank.resolve("11126", asset, this::initial); first.initialize(()->{},()->fail("unexpected cleanup"));
        var reloaded = bank.resolve("11126", new Object(), this::initial);
        assertNotEquals(first.id(), reloaded.id()); assertFalse(reloaded.initialized());
        bank.clear(); assertEquals(0, bank.size());
        assertNotEquals(reloaded.id(), bank.resolve("11126", asset, this::initial).id());
    }
    @Test void failedBootstrapIsNotReadyAndCannotReplayOrReplaceItsPartialHistory() {
        var bank=new SourceModelAppearanceBank();var asset=new Object();var entry=bank.resolve("a",asset,this::initial);
        var paired=bank.resolve("b",asset,this::initial);int[] calls={0,0};
        var failure=new IllegalStateException("controlled Global failure");
        assertSame(failure,assertThrows(IllegalStateException.class,()->entry.initialize(()->{
            calls[0]++;assertFalse(entry.initialized());
            assertEquals(SourceModelAppearanceBank.Entry.Initialization.LOADING,entry.initialization());
            assertSame(entry,bank.resolve("a",asset,this::initial));
            entry.nodes().seedLoadedPose(new float[][]{new float[16]},new float[][]{new float[10]});
            throw failure;
        },()->calls[1]++)));
        assertFalse(entry.initialized());assertEquals(0,bank.snapshot(0).stream().filter(s->s.form().equals("a")).findFirst().orElseThrow().globalInitializations());
        assertEquals(SourceModelAppearanceBank.Entry.Initialization.FAILED,entry.initialization());
        assertTrue(entry.initializationFailure().contains("controlled Global failure"));
        assertEquals(1,entry.nodes().revisions(),"partial diagnostic history is retained, not reset");
        assertThrows(IllegalStateException.class,()->entry.initialize(()->calls[0]++,()->calls[1]++));
        assertArrayEquals(new int[]{1,1},calls);assertFalse(paired.initialized());
        assertSame(entry,bank.resolve("a",asset,this::initial));
        assertNotSame(entry,bank.resolve("a",new Object(),this::initial));
    }
    @Test void cleanupFailureKeepsTheFirstCauseAndReentrantLoadNeverCommitsReady() {
        var bank=new SourceModelAppearanceBank();var entry=bank.resolve("a",new Object(),this::initial);
        var failure=new IllegalStateException("required allocation failed");var cleanup=new IllegalStateException("cleanup failed");
        var thrown=assertThrows(IllegalStateException.class,()->entry.initialize(()->{throw failure;},()->{throw cleanup;}));
        assertSame(failure,thrown);assertArrayEquals(new Throwable[]{cleanup},thrown.getSuppressed());assertFalse(entry.initialized());
        var other=bank.resolve("b",new Object(),this::initial);int[] cleanups={0};
        assertThrows(IllegalStateException.class,()->other.initialize(()->other.initialize(()->fail("reentry"),()->fail("nested cleanup")),()->cleanups[0]++));
        assertEquals(1,cleanups[0]);assertEquals(SourceModelAppearanceBank.Entry.Initialization.FAILED,other.initialization());
        assertFalse(other.initialized());
    }
}
