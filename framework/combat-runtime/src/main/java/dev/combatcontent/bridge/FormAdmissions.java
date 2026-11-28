package dev.combatcontent.bridge;

import dev.combatcontent.protocol.FormAdmission;
import java.util.Objects;

/** The one admission predicate consumer. Facts are authoritative read-only snapshots,
 * never client requests, resource writers or a second transform state machine. */
public final class FormAdmissions {
    public record Vitals(float health,float maximum){
        public Vitals{if(!Float.isFinite(health)||!Float.isFinite(maximum)||maximum<=0)throw new IllegalArgumentException("finite positive health capacity required");}
    }
    public record Magazine(boolean enabled,int ammo,int capacity){
        public Magazine{if(ammo<0||capacity<0||ammo>capacity)throw new IllegalArgumentException("invalid admission magazine facts");}
    }
    public interface Facts {
        Vitals vitals();
        Magazine magazine(FormAdmission.MagazineRef resource);
    }
    private FormAdmissions(){}
    public static boolean allows(FormAdmission declaration,Facts facts){
        Objects.requireNonNull(declaration);
        for(var clause:declaration.all()){
            boolean accepted=switch(clause){
                case FormAdmission.Disabled ignored->false;
                case FormAdmission.HealthPercentBelow h->{
                    var v=facts==null?null:facts.vitals();
                    // Explicit binary32 operations followed by Java int conversion.
                    yield v!=null&&(int)(Math.max(0f,v.health())*100f/v.maximum())<h.percent();
                }
                case FormAdmission.MagazineFull f->{var m=facts==null?null:facts.magazine(f.resource());yield m!=null&&m.enabled()&&m.ammo()==m.capacity();}
                case FormAdmission.MagazineAtLeast minimum->{var m=facts==null?null:facts.magazine(minimum.resource());yield m!=null&&m.enabled()&&m.ammo()>=minimum.amount();}
            };
            if(!accepted)return false;
        }return true;
    }
}
