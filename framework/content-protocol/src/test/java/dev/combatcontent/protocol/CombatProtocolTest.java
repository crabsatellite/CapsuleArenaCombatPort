package dev.combatcontent.protocol;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CombatProtocolTest {
    @Test void impactKeepsLegacyBytesAndAllowsExplicitDamageScaling(){
        var legacy= new Impact("",0);assertEquals(legacy,Impact.decode(legacy.encode()));
        var scaled=new Impact("flinch",2,1.5f,.25f,true);assertEquals(scaled,Impact.decode(scaled.encode()));
        assertEquals(18f,scaled.scaleDamage(12f));assertThrows(IllegalArgumentException.class,()->scaled.scaleDamage(-1f));
    }
    @Test void v3BindsExplicitImpactAndReactionPoliciesWhileLegacyBytesRemainExact()throws Exception{
        var pack=FolderPack.load(Path.of("examples/workshop"));var reactive=pack.assemblies().get(new ContentId("example:workshop_reactive"));
        assertArrayEquals(Files.readAllBytes(Path.of("examples/workshop/reactive.cassembly.json")),reactive.encode());assertEquals(reactive,AssemblyDocument.decode(reactive.encode()));assertEquals(3,reactive.combat().pressureThreshold());assertEquals(new Impact("",0),reactive.weapons().getFirst().impact());assertEquals(new Impact("flinch",1),reactive.weapons().get(1).impact());
        for(String name:new String[]{"scout","guided"})assertArrayEquals(Files.readAllBytes(Path.of("examples/workshop/"+name+".cassembly.json")),pack.assemblies().get(new ContentId("example:workshop_"+name)).encode());
        var text=new String(reactive.encode(),StandardCharsets.UTF_8);assertThrows(IllegalArgumentException.class,()->AssemblyDocument.decode(text.replace("per_contact","unknown_cooldown").getBytes(StandardCharsets.UTF_8)));
        var missing=AssemblyDocument.decode(text.replace("example:workshop_tumble_reaction","example:absent").getBytes(StandardCharsets.UTF_8));assertThrows(IllegalArgumentException.class,()->missing.bind(pack));
    }
    @Test void v8CarriesAnExplicitAttributedAttackGuardWithoutChangingLegacyAssemblies()throws Exception{
        var pack=FolderPack.load(Path.of("examples/workshop"));var external=pack.assemblies().get(new ContentId("example:workshop_guarded"));assertNotNull(external.combat().guard());assertTrue(external.combat().guard().rejectsAttributedAttacks());assertEquals(10f,external.combat().guard().capacity());assertEquals("front",external.combat().guard().direction());var lateral=pack.assemblies().get(new ContentId("example:workshop_guarded_left"));assertEquals("left",lateral.combat().guard().direction());var combo=pack.assemblies().get(new ContentId("example:workshop_guarded_combo"));assertTrue(combo.combat().guard().hasCompositeDirections());assertEquals(9,com.google.gson.JsonParser.parseString(new String(combo.encode(),StandardCharsets.UTF_8)).getAsJsonObject().get("version").getAsInt());var shielded=pack.assemblies().get(new ContentId("example:workshop_shielded"));assertEquals(40f,shielded.combat().shield().capacity());assertEquals(10,com.google.gson.JsonParser.parseString(new String(shielded.encode(),StandardCharsets.UTF_8)).getAsJsonObject().get("version").getAsInt());assertEquals(8,com.google.gson.JsonParser.parseString(new String(external.encode(),StandardCharsets.UTF_8)).getAsJsonObject().get("version").getAsJsonPrimitive().getAsInt());var source=pack.assemblies().get(new ContentId("example:workshop_reactive"));
        var guarded=new CombatProfile(source.combat().pressureThreshold(),source.combat().thresholdReaction(),source.combat().immunityScope(),source.combat().hurtCooldown(),source.combat().reactions(),new CombatProfile.Guard(true));
        var changed=new AssemblyDocument(source.id(),source.actor(),source.presentation(),source.locomotion(),source.idle(),source.moving(),source.boost(),source.defaultWeapon(),source.weapons(),guarded,source.modelEvaluation());
        var bytes=changed.encode();assertEquals(8,com.google.gson.JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject().get("version").getAsInt());assertEquals(changed,AssemblyDocument.decode(bytes));
        assertEquals(3,com.google.gson.JsonParser.parseString(new String(source.encode(),StandardCharsets.UTF_8)).getAsJsonObject().get("version").getAsInt());
    }
    @Test void targetIncomingDamageScaleIsOptionalAndRoundTrips()throws Exception{
        var source=FolderPack.load(Path.of("examples/workshop")).assemblies().get(new ContentId("example:workshop_reactive"));
        var profile=new CombatProfile(source.combat().pressureThreshold(),source.combat().thresholdReaction(),source.combat().immunityScope(),source.combat().hurtCooldown(),source.combat().reactions(),new CombatProfile.Guard(false),.5f);
        assertEquals(6f,profile.scaleIncomingDamage(12f));assertEquals(profile,CombatProfile.decode(profile.encode(8),8));
    }
    @Test void guardDirectionIsAnExplicitOptionalPolicy()throws Exception{var guard=new CombatProfile.Guard(true,10f,1f,2f,.5f,"front");assertEquals("front",guard.direction());var composite=new CombatProfile.Guard(true,10f,1f,2f,.5f,"any",Set.of("front","left"));assertTrue(composite.hasCompositeDirections());var reactions=FolderPack.load(Path.of("examples/workshop")).assemblies().get(new ContentId("example:workshop_reactive")).combat().reactions();var profile=new CombatProfile(3,"tumble","attacks","per_contact",reactions,composite);var encoded=profile.encode(9);assertEquals(profile,CombatProfile.decode(encoded,9));var shielded=new CombatProfile(3,"tumble","attacks","per_contact",reactions,composite,new CombatProfile.Shield(40f,.5f,2f));var shieldBytes=shielded.encode(10);assertEquals(shielded,CombatProfile.decode(shieldBytes,10));}
}
