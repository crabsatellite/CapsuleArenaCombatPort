package dev.capsulearena.combat;

import dev.combatcontent.protocol.FormAdmission;
import java.util.List;

/** Private source condition-code projection. Public documents contain only explicit
 * predicates; no original number, slot index or paired-bank lookup is inferred there. */
public final class SourceFormAdmissionAdapter {
    public static final FormAdmission.MagazineRef ACTIVE=new FormAdmission.MagazineRef("active","auxiliary");
    public static final FormAdmission.MagazineRef PAIRED=new FormAdmission.MagazineRef("paired","auxiliary");
    private static final FormAdmission HEALTH=new FormAdmission(List.of(new FormAdmission.HealthPercentBelow(40)));
    private static final FormAdmission ACTIVE_FULL=new FormAdmission(List.of(new FormAdmission.MagazineFull(ACTIVE)));
    private static final FormAdmission ACTIVE_FOUR=new FormAdmission(List.of(new FormAdmission.MagazineAtLeast(ACTIVE,4)));
    private static final FormAdmission PAIRED_FULL=new FormAdmission(List.of(new FormAdmission.MagazineFull(PAIRED)));
    private static final FormAdmission UNRESOLVED=new FormAdmission(List.of(new FormAdmission.Disabled()));
    private SourceFormAdmissionAdapter(){}
    public static FormAdmission declaration(int raw){
        return switch(raw){
            case 1->HEALTH;
            case 2->ACTIVE_FULL;
            case 3->FormAdmission.unrestricted();
            case 4->ACTIVE_FOUR;
            case 5->PAIRED_FULL;
            // Existing adapter refusal: mode6 has no recovered controller producer.
            case 6->UNRESOLVED;
            default->FormAdmission.unrestricted();
        };
    }
}
