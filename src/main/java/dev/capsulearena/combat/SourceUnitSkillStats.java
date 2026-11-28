package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Literal Type13 payloads; activation is owned by SourceUnitSkillActivation. */
public final class SourceUnitSkillStats {
    public record Modifier(int skillId,int move,int dash,int quick,int motive,float regen,int boost,int attack,
                           int defense,int radar,int feature,int recipient,int linkedSkillId,
                           SourceAttackSkillModifier attackModifier, MeleeCritical meleeCritical,
                           Integer fatalAttackPowerRaw, ProjectileCritical projectileCritical) {
        public Modifier(int skillId,int move,int dash,int quick,int motive,float regen,int boost,int attack,
                        int defense,int radar,int feature,int recipient,int linkedSkillId,
                        SourceAttackSkillModifier attackModifier, MeleeCritical meleeCritical,
                        Integer fatalAttackPowerRaw) {
            this(skillId,move,dash,quick,motive,regen,boost,attack,defense,radar,feature,recipient,linkedSkillId,
                    attackModifier,meleeCritical,fatalAttackPowerRaw,null);
        }
    }
    public record MeleeCritical(int chance, int bonusPercent) {
        /** 6CB2B0 clamps the shared CC8/CCC accumulators after each active effect. */
        public MeleeCritical accumulate(MeleeCritical effect) {
            return new MeleeCritical(Math.clamp((long) chance + effect.chance, 0, 100),
                    Math.clamp((long) bonusPercent + effect.bonusPercent, 0, 35));
        }
    }
    public record ProjectileCritical(int chance, int bonusPercent) {
        public static final ProjectileCritical ZERO = new ProjectileCritical(0, 0);

        /** Type 20 aggregates CD0/CD4 in active-effect insertion order. */
        public ProjectileCritical accumulate(ProjectileCritical effect) {
            return new ProjectileCritical(Math.clamp((long) chance + effect.chance, 0, 100),
                    Math.clamp((long) bonusPercent + effect.bonusPercent, 0, 200));
        }
    }
    public record Sum(int move,int dash,int quick,int motive,float regenAdd,int boost,int attack,int defense,int radar) {
        public static final Sum ZERO=new Sum(0,0,0,0,0,0,0,0,0);
    }
    private static final Map<Integer,Modifier> PROFILES=load();
    private SourceUnitSkillStats() {}
    public static Modifier profile(int id) { return PROFILES.get(id); }
    public static boolean isBattleDriven(int id) {
        var admission = SourceUnitSkillActivation.profile(id);
        return admission != null && admission.battleAdmissionKnown();
    }
    public static boolean isMatchDispatched(int id) {
        var effect = profile(id);
        var admission = SourceUnitSkillActivation.profile(id);
        // 66B160 routes the admitted Type-13 effect by +161, independently
        // of the Feature byte and the presence of a specialised consumer.
        return effect != null && effect.recipient() != 0 && admission != null
                && (admission.known() || admission.battleAdmissionKnown());
    }
    public static boolean hasFeature(List<Integer> activeIds,int feature) {
        return activeIds.stream().map(PROFILES::get).filter(java.util.Objects::nonNull)
                .anyMatch(modifier -> modifier.feature()==feature);
    }
    public static Sum resolve(List<Integer> activeIds) {
        return resolveModifiers(activeIds.stream().map(PROFILES::get).filter(java.util.Objects::nonNull).toList());
    }
    public static MeleeCritical resolveMeleeCritical(List<Integer> activeIds) {
        MeleeCritical result = null;
        for (int id : activeIds) {
            Modifier profile = PROFILES.get(id);
            if (profile == null || profile.meleeCritical() == null) continue;
            if (result == null) result = new MeleeCritical(0, 0);
            result = result.accumulate(profile.meleeCritical());
        }
        return result;
    }
    public static ProjectileCritical resolveProjectileCritical(List<Integer> activeIds) {
        ProjectileCritical result = null;
        for (int id : activeIds) {
            var modifier = profile(id);
            if (modifier == null || modifier.projectileCritical() == null) continue;
            if (result == null) result = ProjectileCritical.ZERO;
            result = result.accumulate(modifier.projectileCritical());
        }
        return result;
    }
    public static SourceFatalAttackPower resolveFatalAttackPower(List<Integer> activeIds) {
        var result = SourceFatalAttackPower.NONE;
        for (int id : activeIds) {
            Modifier profile = PROFILES.get(id);
            if (profile != null && profile.fatalAttackPowerRaw() != null) {
                result = result.accumulate(profile.feature() == 13, profile.fatalAttackPowerRaw());
            }
        }
        return result;
    }
    public static Sum resolveModifiers(List<Modifier> modifiers) {
        int move=0,dash=0,quick=0,motive=0,boost=0,attack=0,defense=0,radar=0;float regen=1;
        var seen=new HashSet<Integer>();
        for(var m:modifiers) {
            if(!seen.add(m.skillId()))continue; // Native6CF330 refuses duplicate effect id.
            move=(short)(move+m.move());dash=(short)(dash+m.dash());quick=(short)(quick+m.quick());motive=(short)(motive+m.motive());
            attack=(short)(attack+m.attack());defense=(short)(defense+m.defense());
            regen=Math.clamp(regen+m.regen(),1,2.5f);boost=Math.clamp(boost+m.boost(),0,100);
            radar=Math.clamp(radar+m.radar(),0,6000);
        }
        return new Sum(move,dash,quick,motive,regen-1,boost,attack,defense,radar);
    }
    private static Map<Integer,Modifier> load() {
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/unit_skill_stats.json"))) {
            if(stream==null)throw new IllegalStateException("missing native unit skill stat carrier");
            var root=JsonParser.parseString(new String(stream.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
            var result=new HashMap<Integer,Modifier>();
            for(var e:root.getAsJsonObject("profiles").entrySet()) {
                var p=e.getValue().getAsJsonObject();int id=Integer.parseInt(e.getKey());
                if(id!=p.get("skillId").getAsInt())throw new IllegalStateException("unit skill stats identity");
                int feature=p.has("featureRaw")?p.get("featureRaw").getAsInt():0;
                if(feature<0 || feature>255)throw new IllegalStateException("unit skill feature outside uint8");
                int recipient=p.has("recipientRaw")?p.get("recipientRaw").getAsInt():0;
                if(recipient<0 || recipient>2)throw new IllegalStateException("unit skill recipient outside source domain");
                int linked = p.has("linkedSkillId") ? p.get("linkedSkillId").getAsInt() : 0;
                // The native insertion may attempt a self-link and deduplicates the effect by ID.
                if (linked < 0) throw new IllegalStateException("invalid linked unit skill");
                var attack = p.has("attackModifier")
                        ? dev.capsulearena.data.UnitDefinition.parseSourceAttackSkillModifier(p.getAsJsonObject("attackModifier"))
                        : null;
                if (attack != null && attack.skillId() != id) throw new IllegalStateException("unit attack modifier identity drift");
                MeleeCritical meleeCritical = null;
                ProjectileCritical projectileCritical = null;
                if ((feature == 16 || feature == 20) && (p.has("activeRateRaw") || p.has("activeResultRaw"))) {
                    if (!p.has("activeRateRaw") || !p.has("activeResultRaw"))
                        throw new IllegalStateException("incomplete unit critical payload");
                    int chance = p.get("activeRateRaw").getAsInt();
                    int bonus = p.get("activeResultRaw").getAsInt();
                    if (feature == 16) meleeCritical = new MeleeCritical(chance, bonus);
                    else projectileCritical = new ProjectileCritical(chance, bonus);
                }
                Integer fatalPower = null;
                if (p.has("fatalAttackPowerRaw")) {
                    var value = p.get("fatalAttackPowerRaw");
                    if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
                        throw new IllegalStateException("invalid fatal attack power");
                    fatalPower = value.getAsBigDecimal().intValueExact();
                }
                result.put(id,new Modifier(id,p.get("moveLevelDelta").getAsInt(),p.get("dashLevelDelta").getAsInt(),
                        p.get("quickStepLevelDelta").getAsInt(),p.get("motiveLevelDelta").getAsInt(),p.get("boostIncreaseRateDelta").getAsFloat(),
                        p.get("boostPowerDelta").getAsInt(),p.get("attackDelta").getAsInt(),p.get("defenseDelta").getAsInt(),
                        p.get("radarRadiusDelta").getAsInt(),feature,recipient,linked,attack,meleeCritical,fatalPower,projectileCritical));
            }
            if (result.values().stream().anyMatch(p -> p.linkedSkillId() != 0 && !result.containsKey(p.linkedSkillId())))
                throw new IllegalStateException("linked unit skill is absent");
            if(root.get("schemaVersion").getAsInt()!=1)throw new IllegalStateException("unit skill stat domain drift");
            return Map.copyOf(result);
        }catch(Exception error){throw new IllegalStateException("unit skill stats cannot load",error);}
    }
}
