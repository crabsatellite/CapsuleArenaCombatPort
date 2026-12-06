package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.function.BooleanSupplier;

/** Native CSkill +3C latches, CUnit's 10000/20000/30000 SP slots. */
public final class SourceUnitSkillActivation {
    public record Profile(int skillId, int type, int threshold, boolean known,
                          boolean battleAdmissionKnown, boolean recheckActiveHp) {
        public Profile {
            if (recheckActiveHp && (!known || type != 2 || threshold < 1 || threshold > 100)) {
                throw new IllegalArgumentException("HP recheck requires a known HP-gated skill");
            }
        }

        public Profile(int skillId, int type, int threshold, boolean known, boolean battleAdmissionKnown) {
            this(skillId, type, threshold, known, battleAdmissionKnown, false);
        }

        boolean retains(float hp, float maximum, boolean battleActive) {
            if (battleAdmissionKnown) return battleActive;
            return !recheckActiveHp || admits(hp, maximum);
        }

        public boolean admits(float hp,float maximum) {
            if(!known || !Float.isFinite(hp) || !Float.isFinite(maximum) || hp<=0 || maximum<=0)return false;
            return type==0 || type==6 || (int)(hp*100/maximum)<=threshold;
        }
    }
    private static final Map<Integer,Profile> PROFILES=load();
    private String identity="";
    private List<Integer> slots=List.of(0,0,0);
    private final ArrayList<Integer> activeSlots=new ArrayList<>();
    private List<Integer> cachedActiveIds=List.of();
    private boolean activeIdsDirty;
    public record Admission(int slot,int skillId) { }
    private final ArrayList<Admission> notifications=new ArrayList<>();
    public List<Admission> drainAdmissions(){
        if(notifications.isEmpty())return List.of();
        var result=List.copyOf(notifications);notifications.clear();return result;
    }

    public static Profile profile(int skillId) { return PROFILES.get(skillId); }
    public void clear() { identity="";slots=List.of(0,0,0);activeSlots.clear();cachedActiveIds=List.of();activeIdsDirty=false;notifications.clear(); }
    private void bind(String form,List<Integer> refs,boolean special) {
        int s0=refs.isEmpty()?0:refs.getFirst();
        int s1=refs.size()<2?0:refs.get(1);
        int s2=refs.size()>2?refs.get(2):(special?70072:0);
        boolean sameForm=identity.equals(form);
        boolean sameSlots=slots.get(0)==s0&&slots.get(1)==s1&&slots.get(2)==s2;
        if(sameForm&&sameSlots)return;
        var next=List.of(s0,s1,s2);
        var previous=SourceWeaponBank.definition(identity);var current=SourceWeaponBank.definition(form);
        boolean paired=previous!=null&&previous.alternateFormId().equals(form)||current!=null&&current.alternateFormId().equals(identity);
        // 6798F0 swaps existing models and676C70 refreshes unit stats, not the
        // CSkill+3C latches. Unrelated form/new slot bindings still rebuild.
        if(!sameForm&&!paired||!sameSlots){activeSlots.clear();cachedActiveIds=List.of();activeIdsDirty=false;notifications.clear();}identity=form;slots=next;
    }
    public List<Integer> update(String form,List<Integer> refs,boolean special,int sp,float hp,float maximum) {
        return update(form, refs, special, sp, hp, maximum, () -> false);
    }

    public List<Integer> update(String form,List<Integer> refs,boolean special,int sp,float hp,float maximum,
                               BooleanSupplier battleAdmission) {
        bind(form,refs,special);
        boolean alive = Float.isFinite(hp) && Float.isFinite(maximum) && hp > 0 && maximum > 0;
        boolean hasEligibleBattleSlot = false;
        for (int slot = 0; alive && slot < slots.size() && sp >= 10000 * (slot + 1); slot++) {
            Profile p = profile(slots.get(slot));
            if (p != null && p.battleAdmissionKnown()) {
                hasEligibleBattleSlot = true;
                break;
            }
        }
        boolean battleActive = hasEligibleBattleSlot && battleAdmission.getAsBoolean();
        for (int i = activeSlots.size() - 1; i >= 0; i--) {
            int slot = activeSlots.get(i);
            if (!alive || sp < 10000 * (slot + 1)
                    || !profile(slots.get(slot)).retains(hp, maximum, battleActive)) {
                activeSlots.remove(i);
                activeIdsDirty = true;
            }
        }
        // Native 6724F0 enters eligible virtual+28 in descending slot order.
        // Keep insertion order observable in clamped active-effect consumers.
        for(int slot=2;slot>=0;slot--) {
            int id=slots.get(slot);Profile p=profile(id);
            if(sp>=10000*(slot+1) && p!=null && (p.battleAdmissionKnown() ? battleActive : p.admits(hp,maximum))
                    && !activeSlots.contains(slot)){activeSlots.add(slot);activeIdsDirty=true;notifications.add(new Admission(slot,id));}
        }
        return activeIds();
    }
    public List<Integer> restore(String form,List<Integer> refs,boolean special,int sp,float hp,float maximum,List<Integer> saved) {
        clear();bind(form,refs,special);
        for(int id:saved) {
            int slot=slots.indexOf(id);Profile p=profile(id);
            if(slot>=0 && p!=null && p.known() && sp>=10000*(slot+1) && hp>0 && !activeSlots.contains(slot)){activeSlots.add(slot);activeIdsDirty=true;}
        }
        var result=update(form,refs,special,sp,hp,maximum);notifications.clear();return result; // saved/setup state is not a notify1 replay
    }
    /** Dummy70121 is duplicated in27 units; independent slots must not merge. */
    public int mask() {
        int m=0;
        for(int i=0,n=activeSlots.size();i<n;i++)m|=1<<activeSlots.get(i);
        return m;
    }
    public List<Integer> activeIds() {
        if(!activeIdsDirty)return cachedActiveIds;
        int n=activeSlots.size();
        if(n==0){cachedActiveIds=List.of();activeIdsDirty=false;return cachedActiveIds;}
        var out=new ArrayList<Integer>(n);
        for(int i=0;i<n;i++){
            Integer id=slots.get(activeSlots.get(i));
            if(!out.contains(id))out.add(id);
        }
        cachedActiveIds=List.copyOf(out);
        activeIdsDirty=false;
        return cachedActiveIds;
    }
    public int[] snapshotSlotPairs() {
        int n=activeSlots.size();
        int[] pairs=new int[n*2];
        for(int i=0;i<n;i++){int slot=activeSlots.get(i);pairs[i*2]=slot;pairs[i*2+1]=slots.get(slot);}
        return pairs;
    }
    public void restoreSlotPairs(String form,List<Integer> refs,boolean special,int sp,float hp,float maximum,int[] pairs) {
        clear();bind(form,refs,special);
        for(int i=0;i+1<pairs.length;i+=2) {
            int slot=pairs[i],id=pairs[i+1];Profile p=profile(id);
            if(slot>=0 && slot<3 && slots.get(slot)==id && p!=null && p.known()
                    && sp>=10000*(slot+1) && hp>0 && !activeSlots.contains(slot)){activeSlots.add(slot);activeIdsDirty=true;}
        }
        update(form,refs,special,sp,hp,maximum);
        notifications.clear();
    }
    private static Map<Integer,Profile> load() {
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(
                ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/unit_skill_activation.json"))) {
            if(stream==null)throw new IllegalStateException("missing native skill activation carrier");
            var root=JsonParser.parseString(new String(stream.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
            var result=new HashMap<Integer,Profile>();
            for(var e:root.getAsJsonObject("profiles").entrySet()) {
                int id=Integer.parseInt(e.getKey());var p=e.getValue().getAsJsonObject();
                if(id!=p.get("skillId").getAsInt())throw new IllegalStateException("skill activation identity drift");
                int type = p.get("activationTypeRaw").getAsInt();
                boolean battle = (p.has("battleAdmissionKnown") && p.get("battleAdmissionKnown").getAsBoolean())
                        || (type == 4 && SourceSkillVisualTypes.visualTypeRaw(id) == 1);
                if (battle && type != 4) throw new IllegalStateException("battle admission requires a type-4 skill");
                var recheck = p.get("recheckActiveHp");
                if (recheck != null && (!recheck.isJsonPrimitive() || !recheck.getAsJsonPrimitive().isBoolean())) {
                    throw new IllegalStateException("skill HP recheck must be a boolean");
                }
                result.put(id, new Profile(id, type, p.get("activationValueRaw").getAsInt(),
                        p.get("localAdmissionKnown").getAsBoolean(), battle, recheck != null && recheck.getAsBoolean()));
            }
            if(root.get("schemaVersion").getAsInt()!=1)throw new IllegalStateException("skill activation domain drift");
            return Map.copyOf(result);
        }catch(Exception error){throw new IllegalStateException("native skill activation cannot load",error);}
    }
}
