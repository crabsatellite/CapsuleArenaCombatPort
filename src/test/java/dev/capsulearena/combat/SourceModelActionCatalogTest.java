package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;

import dev.capsulearena.animation.obs.AnimEventDef;
import dev.capsulearena.animation.obs.ObsDataStore;
import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelActionCatalogTest {
    @Test void historicalCommonScopesItsRealAniReferencesWithoutPromotingSuppliedProvenance()throws Exception {
        for(String model:List.of("2824","3173","3174","3177")) {
            byte[] bytes=dev.capsulearena.testdata.HistoricalAssetFixtures.read("mdrs/"+model+".mod");
            var geometry=dev.capsulearena.format.ZoaModParser.parse(bytes,model+".mod");
            var store=ObsDataStore.parse(bytes,geometry.getKudizOffset());
            var catalog=SourceModelActionCatalog.loadUnfiltered("tw20120113_"+model,store,
                    dev.capsulearena.testdata.HistoricalAssetFixtures::read);
            assertFalse(catalog.hasPackagedSourceProvenance());
            assertFalse(catalog.bindings().isEmpty());
            for(var binding:catalog.bindings()) {
                assertTrue(binding.animation().startsWith("tw20120113_"));
                assertTrue(binding.sourceFilename().toLowerCase(java.util.Locale.ROOT).startsWith("anrs"));
                assertFalse(binding.belongsTo(catalog),"actual supplied bytes do not become packaged canonical provenance");
            }
            if(model.equals("3173")) {
                var third=catalog.action("atk03_stay");assertNotNull(third);
                assertEquals("tw20120113_18159",third.animation());
                assertEquals("ddd6da69aaed3d18a7a73b646094cec55a9b05f2c1235d8b8c69643773021b44",third.animationSha256());
            }
        }
    }
    private record Control(int frame,int type,float value) { }
    private record Entry(String action,String filename,List<Control> controls) { }
    private static Entry entry(String action,String filename,Control...controls) {return new Entry(action,filename,List.of(controls));}
    private static void text(ByteBuffer buffer,String value) {
        byte[] bytes=value.getBytes(StandardCharsets.UTF_16LE);assertTrue(bytes.length<128);
        int at=buffer.position();buffer.put(bytes);buffer.position(at+128);
    }
    private static byte[] common(Entry... entries) {
        var buffer=ByteBuffer.allocate(32768).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(0xc6e9);buffer.position(8);buffer.putInt(0);buffer.putInt(entries.length);
        for(var entry:entries){
            int end=buffer.position();buffer.putInt(0);text(buffer,entry.action());
            if(!entry.action().equals("Global_Script"))text(buffer,entry.filename());
            buffer.put((byte)(entry.controls().isEmpty()?0:1));
            if(!entry.controls().isEmpty()){
                buffer.putInt(0);buffer.putInt(entry.controls().size());
                for(var control:entry.controls()){
                    buffer.putInt(control.frame());buffer.putInt(1);int at=buffer.position();
                    buffer.putInt(-1);buffer.putInt(control.type());buffer.putFloat(control.value());
                    buffer.position(at+AnimEventDef.STRUCT_SIZE);
                }
            }
            buffer.putInt(end,buffer.position());
        }
        return Arrays.copyOf(buffer.array(),buffer.position());
    }
    private static byte[] ani()throws Exception {return Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/2925.ani")));}

    @Test void physicalOrderNotFilenameOrSortedMapOwnsIndicesAndCanonicalControls()throws Exception {
        var bytes=common(entry("Global_Script",""),entry("z_action","anrs/2925.ani",new Control(0,18,3)),
                entry("empty",""),entry("a_action","anrs/2925.ani",new Control(1,12,1)));
        var store=ObsDataStore.parse(bytes,8);assertTrue(store.hasCompleteCommonActionTable());
        assertEquals(List.of("Global_Script","z_action","empty","a_action"),store.getCommonActions().stream().map(ObsDataStore.CommonAction::action).toList());
        var loaded=new ArrayList<String>();byte[] ani=ani();
        var catalog=SourceModelActionCatalog.loadUnfiltered("raw-fixture",store,filename->{loaded.add(filename);return ani;});
        assertEquals(List.of("anrs/2925.ani","anrs/2925.ani"),loaded);
        var first=catalog.action("z_action");var second=catalog.action("a_action");
        assertEquals(0,first.rawIndex());assertEquals(1,second.rawIndex());assertEquals("2925",first.animation());
        assertEquals(first.animationSha256(),second.animationSha256());assertNotSame(first,second);
        assertEquals(18,first.profile().controls().getFirst().type());
        assertTrue(first.hasStopDelays());
        assertEquals(12,second.profile().controls().getFirst().type());
        assertEquals(SourceModelActionCatalog.Provenance.SUPPLIED_COMMON,catalog.provenance());
        assertFalse(catalog.hasPackagedSourceProvenance());
        assertFalse(first.belongsTo(catalog));assertFalse(first.ownsProfile(first.profile()),"supplied fixture bytes cannot sign canonical ownership");
        assertFalse(first.ownsProfile(new SourceActionTiming.Profile(first.model(),first.action(),first.animation(),List.of())));
        assertFalse(first.ownsProfile(second.profile()));assertNull(catalog.action("empty"));
        assertThrows(UnsupportedOperationException.class,()->catalog.bindings().clear());
    }
    @Test void duplicateNamesLoadBeforeAdmissionButCannotIssueAnAmbiguousControlBinding()throws Exception {
        var store=ObsDataStore.parse(common(entry("dup","anrs/2925.ani"),entry("dup","anrs/2930.ani"),entry("next","anrs/2925.ani")),8);
        var loaded=new ArrayList<String>();byte[] ani=ani();
        var catalog=SourceModelActionCatalog.loadUnfiltered("raw-fixture",store,name->{loaded.add(name);return ani;});
        assertEquals(List.of("anrs/2925.ani","anrs/2930.ani","anrs/2925.ani"),loaded);
        assertEquals(2,catalog.bindings().size());assertEquals(0,catalog.action("dup").rawIndex());
        assertEquals("2925",catalog.action("dup").animation());assertNull(catalog.action("dup").profile());
        assertFalse(catalog.action("dup").hasStopDelays());
        assertEquals(1,catalog.action("next").rawIndex());assertTrue(catalog.loads().get(1).duplicate());
        assertEquals(0,catalog.loads().get(1).admittedRawIndex());
    }
    @Test void evenADuplicateLoadFailureAbortsBeforeAnyLaterActionCanBeAdmitted()throws Exception {
        var store=ObsDataStore.parse(common(entry("dup","anrs/2925.ani"),entry("dup","anrs/missing.ani"),entry("later","anrs/2925.ani")),8);
        var loaded=new ArrayList<String>();byte[] ani=ani();
        assertThrows(IllegalStateException.class,()->SourceModelActionCatalog.loadUnfiltered("raw-fixture",store,name->{
            loaded.add(name);if(name.contains("missing"))throw new IllegalStateException("actual missing asset");return ani;
        }));
        assertEquals(List.of("anrs/2925.ani","anrs/missing.ani"),loaded);
    }
    @Test void partialCommonCannotMasqueradeAsSuccessfulModelAdmission()throws Exception {
        var bytes=common(entry("first","anrs/2925.ani"),entry("second","anrs/2925.ani"));
        var partial=ObsDataStore.parse(Arrays.copyOf(bytes,bytes.length-20),8);
        assertFalse(partial.hasCompleteCommonActionTable());
        assertThrows(IllegalArgumentException.class,()->SourceModelActionCatalog.loadUnfiltered("raw-fixture",partial,name->{throw new AssertionError("loader must not run");}));
    }
    @Test void ordinaryUnfilteredRecordsIgnoreUnusedEndMarkersWithoutChangingPhysicalOrder()throws Exception{
        for(int hint:List.of(0,20,Integer.MAX_VALUE)){
            byte[] bytes=common(entry("first","anrs/2925.ani"),entry("second","anrs/2925.ani"));
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(16,hint);
            var store=ObsDataStore.parse(bytes,8);assertTrue(store.hasCompleteCommonActionTable(),"unused ordinary marker "+hint);
            assertEquals(List.of("first","second"),store.getCommonActions().stream().map(ObsDataStore.CommonAction::action).toList());
            assertEquals(hint,store.getCommonEntryBoundaries().getFirst().declaredEnd());
            assertFalse(store.getCommonEntryBoundaries().getFirst().globalSeek());
            byte[] ani=ani();var catalog=SourceModelActionCatalog.loadUnfiltered("raw-fixture",store,name->ani);
            assertEquals(2,catalog.bindings().size());assertFalse(catalog.hasPackagedSourceProvenance());
        }
    }
    @Test void globalSpecialBranchReallySeeksItsEndMarkerOverPadding(){
        byte[] original=common(entry("Global_Script",""),entry("after_global","anrs/2925.ani"));
        int globalEnd=ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN).getInt(16);
        byte[] padded=new byte[original.length+2];System.arraycopy(original,0,padded,0,globalEnd);
        System.arraycopy(original,globalEnd,padded,globalEnd+2,original.length-globalEnd);
        var buffer=ByteBuffer.wrap(padded).order(ByteOrder.LITTLE_ENDIAN);buffer.putInt(16,globalEnd+2);
        buffer.putInt(globalEnd+2,padded.length);
        var store=ObsDataStore.parse(padded,8);assertTrue(store.hasCompleteCommonActionTable());
        assertEquals(List.of("Global_Script","after_global"),store.getCommonActions().stream().map(ObsDataStore.CommonAction::action).toList());
        var boundary=store.getCommonEntryBoundaries().getFirst();assertTrue(boundary.globalSeek());
        assertEquals(2,boundary.declaredEnd()-boundary.decodedEnd());
        buffer.putInt(16,padded.length+1);assertFalse(ObsDataStore.parse(padded,8).hasCompleteCommonActionTable(),"out-of-carrier Global seek must remain rejected");
    }
    @Test void ignoringOrdinarySkipHintsDoesNotAuthorizeTruncatedEventPayloads()throws Exception{
        byte[] bytes=common(entry("first","anrs/2925.ani",new Control(0,12,1)));
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(16,Integer.MAX_VALUE);
        var partial=ObsDataStore.parse(Arrays.copyOf(bytes,bytes.length-20),8);
        assertFalse(partial.hasCompleteCommonActionTable());
        assertThrows(IllegalArgumentException.class,()->SourceModelActionCatalog.loadUnfiltered("raw-fixture",partial,name->{throw new AssertionError("truncated source may not load ANI");}));
    }
    @Test void literalCurrentUnit11126ModelCommonLoadsAllActionsDespiteItsUnusedFinalHint()throws Exception{
        byte[] bytes=Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/"+OriginalNames.modelId(11126)+".mod")));
        var geometry=dev.capsulearena.format.ZoaModParser.parse(bytes,OriginalNames.modelId(11126)+".mod");
        var store=ObsDataStore.parse(bytes,geometry.getKudizOffset());
        assertEquals(94,store.getCommonActions().size());assertTrue(store.hasCompleteCommonActionTable());
        var last=store.getCommonEntryBoundaries().getLast();assertEquals("atksp_stay",last.action());
        assertEquals(2,last.declaredEnd()-last.decodedEnd());assertFalse(last.globalSeek());
        var catalog=SourceModelActionCatalog.loadPackagedUnitModel(OriginalNames.modelId(11126));
        assertEquals("a1f525a6d1bbadb87d6d92dd52c9556616819aaaa6982cedecbbfcb1b96ed42d",catalog.modelSha256());
        assertTrue(catalog.hasPackagedSourceProvenance());assertTrue(catalog.hasSourceNodeExact("Bip03A"));
        assertEquals("27434",catalog.action("wait_01").animation());assertTrue(catalog.bindings().size()>80);
    }
    @Test void everyPackagedUnitModelHasAnActuallyDecodedUnfilteredCommonTable()throws Exception{
        var models=new java.util.TreeSet<String>();int units=0;
        try(var files=Files.list(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")))){
            for(var file:files.filter(p->p.toString().endsWith(".json")).toList()){
                var unit=com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                models.add(unit.get("model").getAsString());units++;
            }
        }
        var failures=new ArrayList<String>();int markerDifferences=0;
        for(String model:models){
            try{
                byte[] bytes=Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/")+model+".mod"));
                var geometry=dev.capsulearena.format.ZoaModParser.parse(bytes,model+".mod");
                var store=ObsDataStore.parse(bytes,geometry.getKudizOffset());
                if(!store.hasCompleteCommonActionTable())failures.add(model+": unfiltered Common incomplete");
                markerDifferences+=(int)store.getCommonEntryBoundaries().stream().filter(b->b.declaredEnd()!=b.decodedEnd()).count();
            }catch(Exception error){failures.add(model+": "+error);}
        }
        System.out.println("PACKAGED_COMMON_CENSUS units="+units+" distinctModels="+models.size()+" markerDifferences="+markerDifferences+" failures="+failures);
        assertEquals(1111,units);assertTrue(failures.isEmpty(),failures.toString());
        // This is decoder/Common admission coverage, not all ANI loading,
        // actual Minecraft driving/rendering or original-client parity.
    }
    @Test void nativeTrimPreservesLeadingAndNonSpaceWhitespaceAndOneAllSpaceCharacter() {
        var store=ObsDataStore.parse(common(entry(" leading   ","anrs/2925.ani"),entry("tabs\t ","anrs/2925.ani"),
                entry("   ","anrs/2925.ani"),entry("","anrs/2925.ani")),8);
        assertTrue(store.hasCompleteCommonActionTable());
        assertEquals(List.of(" leading","tabs\t"," ",""),store.getCommonActions().stream().map(ObsDataStore.CommonAction::action).toList());
    }
    @Test void canonicalControlOrdinalsRetainSerializedOrderEvenWhenFramesAreSorted()throws Exception {
        var store=ObsDataStore.parse(common(entry("ordered","anrs/2925.ani",new Control(4,17,2),
                new Control(-1,12,9),new Control(1,18,3))),8);byte[] ani=ani();
        var profile=SourceModelActionCatalog.loadUnfiltered("raw-fixture",store,name->ani).action("ordered").profile();
        assertEquals(List.of(1,4),profile.controls().stream().map(SourceActionTiming.Control::frame).toList());
        assertEquals(List.of(2,0),profile.controls().stream().map(SourceActionTiming.Control::ordinal).toList());
    }
    @Test void actual17026ModelLoadsItsLiteralDelayedActionWithoutInventingAClockOrLiveSlots() {
        var catalog=SourceModelActionCatalog.loadPackagedUnitModel("2218");
        var attack=catalog.action("atk01_stay03");assertNotNull(attack);assertEquals("11709",attack.animation());
        assertEquals(6,attack.rawIndex(),"independent physical Common decode, not a filename integer or sorted-map position");
        assertEquals(59,catalog.bindings().size());assertEquals(56,catalog.action("swap01").rawIndex());
        assertEquals(57,catalog.action("wait_01").rawIndex());
        assertNotNull(attack.profile());assertTrue(attack.profile().hasStopDelays());
        assertEquals(SourceActionControlRegistry.get("2218","atk01_stay03","11709"),attack.profile());
        assertEquals(SourceActionControlRegistry.inclusiveAnimationFrames("11709"),attack.inclusiveFrames());
        assertTrue(catalog.hasPackagedSourceProvenance());assertTrue(attack.belongsTo(catalog));assertTrue(attack.ownsProfile(attack.profile()));
        assertEquals(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/2218.mod"),catalog.modelResourcePath());
        assertEquals(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/11709.ani"),attack.animationResourcePath());
        assertEquals(64,catalog.modelSha256().length());assertEquals(64,attack.animationSha256().length());
    }
    @Test void wrongLabelledSuppliedBytesAndModelCannotAcquirePackagedCanonicalProvenance()throws Exception {
        var common=ObsDataStore.parse(common(entry("atk01_stay03","anrs/11709.ani",new Control(0,18,3))),8);
        byte[] otherAni=ani();var fake=SourceModelActionCatalog.loadUnfiltered("wrong-model",common,name->otherAni);
        var binding=fake.action("atk01_stay03");assertEquals("11709",binding.animation());
        assertFalse(fake.hasPackagedSourceProvenance());assertFalse(binding.belongsTo(fake));assertFalse(binding.ownsProfile(binding.profile()));
        assertEquals("",fake.modelSha256());assertEquals("",binding.animationResourcePath());
    }
    @Test void allNineSharedFileMeleeBindingsOwnFortyFiveDistinctActionPrograms()throws Exception {
        var slots=java.util.Map.of("10020","1","10051","2","10118","1","10233","1","10241","1",
                "11007","0","11037","2","11044","0","15022","2");
        var catalogs=new java.util.HashMap<String,SourceModelActionCatalog>();
        int programs=0,sharedFileEdges=0;
        for(var fixture:slots.entrySet()) {
            var unit=com.google.gson.JsonParser.parseString(Files.readString(Path.of(
                    ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/")+fixture.getKey()+".json"))).getAsJsonObject();
            String model=unit.get("model").getAsString();
            var catalog=catalogs.computeIfAbsent(model,SourceModelActionCatalog::loadPackagedUnitModel);
            var slot=unit.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject(fixture.getValue());
            assertEquals("melee",slot.get("sourceDeliveryKind").getAsString());
            assertEquals(5,slot.get("comboMax").getAsInt());
            var indices=new java.util.HashSet<Integer>();
            SourceModelActionCatalog.Binding previous=null;
            for(int combo=1;combo<=5;combo++) {
                String token="stay"+combo;
                String action=slot.getAsJsonObject("sourceActionTimeline").getAsJsonObject(token).get("bindingObsAction").getAsString();
                var binding=catalog.action(action);assertNotNull(binding,fixture.getKey()+"/"+token);
                assertSame(binding,catalog.rawIndex(binding.rawIndex()));
                assertTrue(indices.add(binding.rawIndex()),"different combo actions must not alias a raw index");
                assertEquals(slot.getAsJsonObject("animations").get(token).getAsString(),binding.animation());
                assertEquals(slot.getAsJsonObject("sourceAnimationFrames").get(token).getAsInt(),binding.inclusiveFrames());
                assertEquals(SourceActionControlRegistry.get(model,action,binding.animation()),binding.profile());
                assertTrue(binding.belongsTo(catalog));assertTrue(binding.ownsProfile(binding.profile()));
                assertTrue(binding.profile().controls().stream().anyMatch(c->c.type()==12&&c.message()==1));
                if(previous!=null&&previous.animation().equals(binding.animation())) {
                    sharedFileEdges++;assertNotEquals(previous.rawIndex(),binding.rawIndex());
                    assertNotEquals(previous.action(),binding.action());
                    assertEquals(previous.animationSha256(),binding.animationSha256());
                }
                previous=binding;programs++;
            }
        }
        assertEquals(7,catalogs.size());assertEquals(45,programs);assertEquals(20,sharedFileEdges);
    }
}
