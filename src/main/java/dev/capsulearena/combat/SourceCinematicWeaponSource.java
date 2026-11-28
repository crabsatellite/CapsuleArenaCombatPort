package dev.capsulearena.combat;

/** ChangeWeapon6B9600 updates +240 AND +248. Cinematic ANI/action ownership
 * remains slot3, but each contact consumes the callback's selected data. */
public final class SourceCinematicWeaponSource {
    private SourceCinematicWeaponSource(){}
    public static int selectedAt(String form,int cinematicWeapon,SourceCinematicTimeline timeline,int update){
        int selected=3;var profile=SourceWeaponNodeScripts.profile(form,3,cinematicWeapon);if(profile==null)return selected;
        for(var call:timeline.nodeCalls()){
            if(call.sourceUpdate()>update)break;
            var event=profile.events().stream().filter(e->e.callPc()==call.callPc()).findFirst().orElse(null);
            //6B9600's explicit destination must be below grid+247, or the
            // special slot3. Lua's request is not proof of a successful change.
            // In the packaged registry every admitted positive slot has data;
            // out-of-count requests retain the current +240/+248 pair.
            if(event!=null&&event.operation().equals("ChangeWeapon"))
                selected=selectExplicit(selected,event.targetSlot(),profile.groupCount(),true);
        }
        return selected;
    }

    public static int selectExplicit(int current,int requested,int normalCount,boolean lookupSucceeded) {
        if(current<0||current>3||requested<0||requested>3||normalCount<0||normalCount>4)
            throw new IllegalArgumentException("invalid cinematic explicit selection");
        return current==requested?current:(requested<normalCount||requested==3)&&lookupSucceeded?requested:current;
    }
}
