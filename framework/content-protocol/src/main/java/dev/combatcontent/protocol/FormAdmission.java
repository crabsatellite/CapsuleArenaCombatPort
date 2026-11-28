package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Declarative, read-only admission predicates; no source opcode, cost or state owner. */
public record FormAdmission(List<Clause> all) {
    private static final FormAdmission UNRESTRICTED=new FormAdmission(List.of());
    public sealed interface Clause permits Disabled,HealthPercentBelow,MagazineFull,MagazineAtLeast {}
    public record Disabled() implements Clause {}
    public record HealthPercentBelow(int percent) implements Clause {
        public HealthPercentBelow{if(percent<0||percent>100)throw bad("health percentage outside [0,100]");}
    }
    public record MagazineRef(String form,String weapon) {
        public MagazineRef{ModelDocument.name(form);ModelDocument.name(weapon);}
    }
    public record MagazineFull(MagazineRef resource) implements Clause {
        public MagazineFull{Objects.requireNonNull(resource);}
    }
    public record MagazineAtLeast(MagazineRef resource,int amount) implements Clause {
        public MagazineAtLeast{Objects.requireNonNull(resource);if(amount<0||amount>1_000_000)throw bad("invalid admission round threshold");}
    }
    public FormAdmission{all=List.copyOf(all);if(all.size()>16)throw bad("admission clause budget");}
    public static FormAdmission unrestricted(){return UNRESTRICTED;}
    public List<MagazineRef> resources(){return all.stream().flatMap(c->c instanceof MagazineFull f?java.util.stream.Stream.of(f.resource()):c instanceof MagazineAtLeast m?java.util.stream.Stream.of(m.resource()):java.util.stream.Stream.empty()).toList();}
    static FormAdmission decode(JsonElement value){
        var root=object(value);fields(root,"all");var clauses=new ArrayList<Clause>();
        for(var item:array(root.get("all"))){var row=object(item);var kind=string(row.get("kind"));
            switch(kind){
                case "disabled"->{fields(row,"kind");clauses.add(new Disabled());}
                case "health_percent_below"->{fields(row,"kind","percent");clauses.add(new HealthPercentBelow(integer(row.get("percent"))));}
                case "magazine_full"->{fields(row,"kind","form","weapon");clauses.add(new MagazineFull(new MagazineRef(string(row.get("form")),string(row.get("weapon")))));}
                case "magazine_at_least"->{fields(row,"kind","form","weapon","amount");clauses.add(new MagazineAtLeast(new MagazineRef(string(row.get("form")),string(row.get("weapon"))),integer(row.get("amount"))));}
                default->throw bad("unsupported form admission predicate");
            }
        }return new FormAdmission(clauses);
    }
    JsonObject encode(){
        var root=new JsonObject();var rows=new JsonArray();
        for(var clause:all){var row=new JsonObject();
            if(clause instanceof Disabled)row.addProperty("kind","disabled");
            else if(clause instanceof HealthPercentBelow h){row.addProperty("kind","health_percent_below");row.addProperty("percent",h.percent());}
            else if(clause instanceof MagazineFull f){row.addProperty("kind","magazine_full");row.addProperty("form",f.resource().form());row.addProperty("weapon",f.resource().weapon());}
            else if(clause instanceof MagazineAtLeast m){row.addProperty("kind","magazine_at_least");row.addProperty("form",m.resource().form());row.addProperty("weapon",m.resource().weapon());row.addProperty("amount",m.amount());}
            rows.add(row);
        }root.add("all",rows);return root;
    }
}
