package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Independent single-action timing/signals. No implicit game rate, opcode, event handler or world unit. */
public record ActionDocument(ContentId id,int terminalFrame,Timing timing,List<Control> controls){
    public record Timing(float secondsPerStep,double framesPerSecond,int counterPeriod){
        public Timing{
            double quantum=(double)secondsPerStep*framesPerSecond;
            if(!Float.isFinite(secondsPerStep)||secondsPerStep<=0||!Double.isFinite(framesPerSecond)||framesPerSecond<=0||!Double.isFinite(quantum)||quantum<=0||counterPeriod<2)throw bad("explicit representable positive action timing required");
        }
    }
    public sealed interface Control permits Rate,Gate,Signal {int frame();int ordinal();}
    private static void identity(int frame,int ordinal){if(frame<0||ordinal<0)throw bad("nonnegative control identity required");}
    public record Rate(int frame,int ordinal,float value)implements Control{
        public Rate{identity(frame,ordinal);if(!Float.isFinite(value)||value<=0)throw bad("positive action rate required");}
    }
    public record Gate(int frame,int ordinal,int steps,boolean suspend)implements Control{
        public Gate{identity(frame,ordinal);if(steps<0||suspend&&steps==0)throw bad("invalid resume gate");}
    }
    /** Parameter names/units/handlers are explicitly declared by the caller's event contract.
     * The protocol transports finite numbers; it never runs a script or guesses semantics. */
    public record Signal(int frame,int ordinal,ContentId event,Map<String,Float> parameters)implements Control{
        public Signal{
            identity(frame,ordinal);Objects.requireNonNull(event);
            if(parameters.size()>64)throw bad("signal parameter budget");var copy=new TreeMap<String,Float>();
            parameters.forEach((key,value)->{ModelDocument.name(key);if(value==null||!Float.isFinite(value))throw bad("finite signal parameter required");copy.put(key,value);});
            parameters=Collections.unmodifiableMap(copy);
        }
    }
    public ActionDocument{
        Objects.requireNonNull(id);Objects.requireNonNull(timing);controls=List.copyOf(controls);
        if(terminalFrame<0||controls.size()>65536)throw bad("action domain/control budget");int frame=-1,ordinal=-1;
        for(var c:controls){
            if(c.frame()<frame||c.frame()==frame&&c.ordinal()<=ordinal)throw bad("ordered unique action controls required");
            if(c instanceof Gate g&&g.steps()>=timing.counterPeriod())throw bad("gate outside counter period");
            frame=c.frame();ordinal=c.ordinal();
        }
    }
    public static ActionDocument decode(byte[] bytes){
        var root=parse(bytes);fields(root,"format","version","id","terminalFrame","timing","controls");
        if(!string(root.get("format")).equals("combat-action")||integer(root.get("version"))!=1)throw bad("unsupported action format/version");
        var t=object(root.get("timing"));fields(t,"secondsPerStep","framesPerSecond","counterPeriod");
        var timing=new Timing(number(t.get("secondsPerStep")),number64(t.get("framesPerSecond")),integer(t.get("counterPeriod")));var controls=new ArrayList<Control>();
        for(var item:array(root.get("controls"))){
            var c=object(item);String kind=string(c.get("kind"));int frame=integer(c.get("frame")),ordinal=integer(c.get("ordinal"));
            switch(kind){
                case "rate"->{fields(c,"kind","frame","ordinal","value");controls.add(new Rate(frame,ordinal,number(c.get("value"))));}
                case "gate"->{fields(c,"kind","frame","ordinal","steps","suspend");controls.add(new Gate(frame,ordinal,integer(c.get("steps")),bool(c.get("suspend"))));}
                case "signal"->{fields(c,"kind","frame","ordinal","event","parameters");var parameters=new LinkedHashMap<String,Float>();object(c.get("parameters")).entrySet().forEach(e->parameters.put(e.getKey(),number(e.getValue())));controls.add(new Signal(frame,ordinal,new ContentId(string(c.get("event"))),parameters));}
                default->throw bad("unsupported action control kind");
            }
        }
        return new ActionDocument(new ContentId(string(root.get("id"))),integer(root.get("terminalFrame")),timing,controls);
    }
    public byte[] encode(){
        var root=new JsonObject();root.addProperty("format","combat-action");root.addProperty("version",1);root.addProperty("id",id.value());root.addProperty("terminalFrame",terminalFrame);
        var t=new JsonObject();t.addProperty("secondsPerStep",timing.secondsPerStep());t.addProperty("framesPerSecond",timing.framesPerSecond());t.addProperty("counterPeriod",timing.counterPeriod());root.add("timing",t);var rows=new JsonArray();
        for(var c:controls){
            var row=new JsonObject();row.addProperty("kind",c instanceof Rate?"rate":c instanceof Gate?"gate":"signal");row.addProperty("frame",c.frame());row.addProperty("ordinal",c.ordinal());
            if(c instanceof Rate r)row.addProperty("value",r.value());
            else if(c instanceof Gate g){row.addProperty("steps",g.steps());row.addProperty("suspend",g.suspend());}
            else if(c instanceof Signal s){row.addProperty("event",s.event().value());var params=new JsonObject();s.parameters().forEach(params::addProperty);row.add("parameters",params);}
            rows.add(row);
        }root.add("controls",rows);return ProtocolJson.encode(root);
    }
}
