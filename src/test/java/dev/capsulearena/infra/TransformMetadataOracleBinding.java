package dev.capsulearena.infra;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import dev.capsulearena.combat.SourceTransformActionTimeline;
import static org.junit.jupiter.api.Assertions.*;

/** Reuses an unchanged historical oracle only when its entire old unit byte
 * representation is recoverable by removing the declared transform-report
 * fields, restoring the two audited, report-only VFX provenance blocks and
 * removing a charging slot's appended stage-weapon block.
 * No oracle hash/CSV is rewritten, and no combat,
 * camera, model, rate, animation or existing transform field may change. */
public final class TransformMetadataOracleBinding {
    private static final Set<String> NEW_FIELDS=Set.of("runtimeAnimationSelector","runtimeAnimationSelectorPolicy",
            "sourceTransformIndexRole","liveBankBranches","legacyStaticProjection");
    private TransformMetadataOracleBinding(){}
    private static String sha(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
    public static void assertMatches(Path path,String originalHash,String context)throws Exception {
        byte[] current=Files.readAllBytes(path);if(sha(current).equals(originalHash))return;
        current=removeChargeStageWeaponSlots(restoreVfxReportBytes(current,context),context);
        if(sha(current).equals(originalHash))return;
        var unit=JsonParser.parseString(new String(current,StandardCharsets.UTF_8)).getAsJsonObject();
        var transformation=unit.getAsJsonObject("transformation");assertNotNull(transformation,context);
        assertTrue(transformation.keySet().containsAll(NEW_FIELDS),context+" missing declared metadata");
        assertEquals("live-CUnit+0xE34",transformation.get("runtimeAnimationSelector").getAsString(),context);
        assertEquals("constructor-0; toggled-only-by-CUnit-Transform-0x006798F0",transformation.get("runtimeAnimationSelectorPolicy").getAsString(),context);
        assertEquals("0011.gdt+0x131-movement-and-dive-input; not-transform-direction",transformation.get("sourceTransformIndexRole").getAsString(),context);
        assertEquals("historical-GridData+0x131 projection retained for report compatibility; production does not consume it",transformation.get("legacyStaticProjection").getAsString(),context);
        var branches=transformation.getAsJsonObject("liveBankBranches");assertEquals(Set.of("bank0","bank1"),branches.keySet(),context);
        String source=path.getFileName().toString().replace(".json","");
        for(int bank=0;bank<2;bank++){
            var branch=branches.getAsJsonObject("bank"+bank);var profile=SourceTransformActionTimeline.get(source,bank==1);
            assertEquals(bank,branch.get("bank").getAsInt(),context);
            assertEquals(bank==0?"change_ma":"change_ms",branch.get("action").getAsString(),context);
            assertEquals(bank==0?transformation.get("targetUnitId").getAsString():source,branch.get("animationCarrierUnitId").getAsString(),context);
            assertEquals(bank==0?"immediate-before-animation":"animation-complete-event",branch.get("commitMode").getAsString(),context);
            if(profile==null){
                assertEquals("",branch.get("animationId").getAsString(),context);assertEquals(0,branch.get("sourceAnimationFrames").getAsInt(),context);
                assertEquals("native-null-animation-handle",branch.get("animationResolutionStatus").getAsString(),context);
                assertEquals("source-null-handle-no-opposite-form-borrow",branch.get("runtimePolicy").getAsString(),context);
            }else{
                assertEquals(profile.animation(),branch.get("animationId").getAsString(),context);
                assertEquals(profile.model(),branch.get("animationCarrierModelId").getAsString(),context);
                assertEquals(profile.frames(),branch.get("sourceAnimationFrames").getAsInt(),context);
                assertEquals("source-action-resolved",branch.get("animationResolutionStatus").getAsString(),context);
                assertEquals("source-animation-only",branch.get("runtimePolicy").getAsString(),context);
            }
        }
        // Do not serialize the legacy object: Gson and Python have different
        // float/escaping spellings. Remove only the literal contiguous block
        // emitted by the generator and retain EVERY other byte unchanged.
        String text=new String(current,StandardCharsets.UTF_8);
        int begin=text.indexOf("    \"runtimeAnimationSelector\": ");
        int last=text.indexOf("    \"legacyStaticProjection\": ",begin);
        int end=last<0?-1:text.indexOf('\n',last)+1;
        assertTrue(begin>=0&&last>begin&&end>last,context+" missing exact generated block");
        String block=text.substring(begin,end).stripTrailing();assertTrue(block.endsWith(","),context);
        var removed=JsonParser.parseString("{"+block.substring(0,block.length()-1)+"}").getAsJsonObject();
        assertEquals(NEW_FIELDS,removed.keySet(),context+" attempted to exclude unrelated bytes");
        for(String field:NEW_FIELDS)assertEquals(transformation.get(field),removed.get(field),context);
        byte[] legacy=(text.substring(0,begin)+text.substring(end)).getBytes(StandardCharsets.UTF_8);
        assertEquals(originalHash,sha(legacy),context+" changed bytes beyond the audited report-only fields");
    }

    /** A charging weapon slot's stage weapons were appended as the slot's last
     * member ({@code ,"chargeStageWeaponSlots": {...}}). Remove exactly that
     * literal block, whose members are stage weapon slots keyed by weapon id. */
    private static byte[] removeChargeStageWeaponSlots(byte[] bytes,String context){
        String marker=",\n        \"chargeStageWeaponSlots\": {";
        String text=new String(bytes,StandardCharsets.UTF_8);
        for(int start=text.indexOf(marker);start>=0;start=text.indexOf(marker)){
            int open=start+marker.length()-1,depth=0,close=-1;
            for(int index=open;index<text.length()&&close<0;index++){
                char c=text.charAt(index);
                if(c=='{')depth++;
                else if(c=='}'&&--depth==0)close=index;
            }
            assertTrue(close>open&&text.startsWith("\n      }",close+1),context+" malformed stage-weapon block");
            var block=JsonParser.parseString(text.substring(open,close+1)).getAsJsonObject();
            assertFalse(block.isEmpty(),context);
            for(var entry:block.entrySet()){
                assertTrue(entry.getKey().matches("[1-9][0-9]*")&&entry.getValue().isJsonObject(),context);
                assertTrue(entry.getValue().getAsJsonObject().has("type"),context+" stage weapon lacks its slot type");
            }
            text=text.substring(0,start)+text.substring(close+1);
        }
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** EZ changed only these report fields. Keep every other original byte,
     * including Global entries, physical parameters, actions and camera data. */
    private static byte[] restoreVfxReportBytes(byte[] bytes,String context){
        String text=new String(bytes,StandardCharsets.UTF_8);
        for(String name:List.of("swordLightController","globalWeaponLightResources")){
            var root=JsonParser.parseString(text).getAsJsonObject();
            var block=root.getAsJsonObject("vfxRuntime").getAsJsonObject(name);
            if(!block.has("nativeLifecycle"))continue;
            assertTrue(block.has("minecraftAdapters")&&block.has("openBoundaries"),context);
            int start=text.indexOf("    \""+name+"\": {");
            int suffix=text.indexOf(",\n      \"nativeLifecycle\": ",start);
            int end=text.indexOf("\n    }",start);
            assertTrue(start>=0&&suffix>start&&end>suffix,context+" malformed provenance block");
            var removed=JsonParser.parseString("{"+text.substring(suffix+1,end)+"}").getAsJsonObject();
            assertEquals(Set.of("nativeLifecycle","minecraftAdapters","openBoundaries"),removed.keySet(),context);
            String prefix=text.substring(start,suffix);
            if(name.equals("swordLightController")){
                assertEquals("successful-visited-ordinal-starts-stopped",block.getAsJsonObject("nativeLifecycle").get("construction").getAsString(),context);
                assertEquals("one-persistent-cunit-ten-ordinal-bank-not-per-form",block.getAsJsonObject("nativeLifecycle").get("ownership").getAsString(),context);
                prefix=restoreLiteral(prefix,block,"runtimePolicy","source-stopped-construction-persistent-cunit-ordinal-bank-explicit-controls-only","native-construction-playing-attributed-scp-controls-exact-unscripted-melee-state-adapter",context);
                prefix=restoreLiteral(prefix,block,"claimStatus","native-object-lifecycle-direct-controls-and-complete-attributed-scp-timing-consumed-dynamic-indirect-and-original-pixels-open","native-object-controls-and-complete-attributed-scp-timing-consumed-independent-obs-controller-open",context);
            }else{
                prefix=restoreLiteral(prefix,block,"runtimePolicy","source-global-forced-attach-persistent-logical-update-independent-parent-mediated-push","source-global-script-forced-attach-persistent-recursive-node-visibility-only",context);
                prefix=restoreLiteral(prefix,block,"sourceBoundary","entries is the primary-weapon-node metadata subset, not the all-Global runtime admission list; CSwordLight controls are independent; authenticated Global recurrent simulation/submission requires same-frame exact live model and visible attached-node Push while logical Update and ForcedRestore remain independent","CUnit CSwordLight Play/Stop does not control these CEffect resources; Global_Script ForcedRestore and recursive model-node visibility are independent",context);
            }
            text=text.substring(0,start)+prefix+text.substring(end);
        }
        return text.getBytes(StandardCharsets.UTF_8);
    }
    private static String restoreLiteral(String text,JsonObject block,String field,String current,String historical,String context){
        assertEquals(current,block.get(field).getAsString(),context+":"+field);
        String from="\""+field+"\": \""+current+"\"";
        assertTrue(text.contains(from),context+":"+field);
        return text.replace(from,"\""+field+"\": \""+historical+"\"");
    }
}
