package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import java.util.*;

/** Read-only external HUD layout/compositing plan in physical framebuffer pixels. */
public final class HudLayout {
    public record Values(Map<String,Double> numbers,Map<String,String> texts,Map<String,Boolean> flags){
        public Values{numbers=Map.copyOf(numbers);texts=Map.copyOf(texts);flags=Map.copyOf(flags);numbers.forEach((id,v)->{if(!Double.isFinite(v))throw new IllegalArgumentException("finite HUD number required");});texts.forEach((id,v)->{if(v.length()>256||v.indexOf('\n')>=0||v.indexOf('\r')>=0)throw new IllegalArgumentException("bounded single-line HUD input required");});}
    }
    public record Inputs(Values actor,List<Values> weapons){public Inputs{Objects.requireNonNull(actor);weapons=List.copyOf(weapons);if(weapons.size()>64)throw new IllegalArgumentException("HUD repeated scope budget");}}
    public record Box(double x,double y,double width,double height){}
    public record Quad(String panel,String element,int repeat,ContentId texture,double x0,double y0,double x1,double y1,double u0,double v0,double u1,double v1,List<Float> tint){public Quad{tint=List.copyOf(tint);}}
    public record Frame(ContentId hud,int width,int height,double scale,Map<String,Box> panels,List<Quad> quads,Map<String,String> text){public Frame{panels=Collections.unmodifiableMap(new LinkedHashMap<>(panels));quads=List.copyOf(quads);text=Collections.unmodifiableMap(new LinkedHashMap<>(text));}}
    public record WorldFrame(ContentId hud,HudDocument.World world,int width,int height,double scale,List<Quad> quads){public WorldFrame{quads=List.copyOf(quads);}}
    private final HudDocument document;
    private final Map<ContentId,TextureDocument> textures;
    private final Map<String,HudDocument.Font> fonts=new HashMap<>();
    private final Map<String,Map<Integer,HudDocument.Glyph>> glyphs=new HashMap<>();
    private final Map<String,HudDocument.Signal> signals=new HashMap<>();
    public HudDocument document(){return document;}
    public HudLayout(HudDocument document,Map<ContentId,TextureDocument> textures){this.document=Objects.requireNonNull(document);document.bind(textures);this.textures=Map.copyOf(textures);document.signals().forEach(s->signals.put(s.id(),s));for(var font:document.fonts()){fonts.put(font.id(),font);var index=new HashMap<Integer,HudDocument.Glyph>();font.glyphs().forEach(g->index.put(g.codepoint(),g));glyphs.put(font.id(),Map.copyOf(index));}}
    private static void validate(HudDocument.Signal signal,Values input){boolean exists=switch(signal.type()){case NUMBER->input.numbers().containsKey(signal.id());case TEXT->input.texts().containsKey(signal.id());case BOOLEAN->input.flags().containsKey(signal.id());};if(!exists)throw new IllegalArgumentException("missing HUD input: "+signal.id());}
    private Values values(String name,Values actor,Values weapon){return signals.get(name).scope()==HudDocument.Scope.ACTOR?actor:Objects.requireNonNull(weapon,"weapon HUD scope absent");}
    private boolean visible(HudDocument.Visibility v,Values actor,Values weapon){return v==null||values(v.signal(),actor,weapon).flags().get(v.signal())==v.expected();}
    public Frame compose(Inputs inputs,int width,int height){return composeInternal(inputs,width,height,false);}
    private Frame composeInternal(Inputs inputs,int width,int height,boolean includeWorld){
        if(width<64||height<64||width>16384||height>16384)throw new IllegalArgumentException("bounded physical HUD viewport required");
        for(var signal:document.signals()){if(signal.scope()==HudDocument.Scope.ACTOR)validate(signal,inputs.actor());else for(var weapon:inputs.weapons())validate(signal,weapon);}
        var canvas=document.canvas();double scale=Math.clamp(Math.min((double)width/canvas.width(),(double)height/canvas.height()),canvas.minimumScale(),canvas.maximumScale());var output=new ArrayList<Quad>();var boxes=new LinkedHashMap<String,Box>();var texts=new LinkedHashMap<String,String>();
        for(var panel:document.panels()){
            if(!includeWorld&&document.world()!=null&&panel.id().equals(document.world().panel()))continue;
            int count=panel.scope()==HudDocument.Scope.WEAPON?inputs.weapons().size():1;if(count==0)continue;double dx=panel.repeatOffset().get(0),dy=panel.repeatOffset().get(1),groupWidth=panel.rect().width()+Math.abs((count-1)*dx),groupHeight=panel.rect().height()+Math.abs((count-1)*dy);
            double x=width*panel.anchor().get(0)+(panel.rect().x()-panel.pivot().get(0)*groupWidth)*scale,y=height*panel.anchor().get(1)+(panel.rect().y()-panel.pivot().get(1)*groupHeight)*scale;
            if(panel.constrain()){double insetX=width*canvas.safeInset(),insetY=height*canvas.safeInset();if(groupWidth*scale>width-2*insetX||groupHeight*scale>height-2*insetY)throw new IllegalArgumentException("HUD repeated panel cannot fit declared safe area");x=Math.clamp(x,insetX,width-insetX-groupWidth*scale);y=Math.clamp(y,insetY,height-insetY-groupHeight*scale);}
            x-=Math.min(0,(count-1)*dx)*scale;y-=Math.min(0,(count-1)*dy)*scale;
            for(int index=0;index<count;index++){
                Values weapon=panel.scope()==HudDocument.Scope.WEAPON?inputs.weapons().get(index):null;double px=snap(x+index*dx*scale),py=snap(y+index*dy*scale);Box clip=new Box(px,py,snap(px+panel.rect().width()*scale)-px,snap(py+panel.rect().height()*scale)-py);String key=panel.id()+"/"+index;boxes.put(key,clip);
                for(var element:panel.elements()){
                    if(!visible(element.visibility(),inputs.actor(),weapon))continue;var rect=element.rect();Box target=new Box(px+rect.x()*scale,py+rect.y()*scale,rect.width()*scale,rect.height()*scale);
                    if(element instanceof HudDocument.Sprite sprite){double fraction=sprite.fraction()==null?1:Math.clamp(values(sprite.fraction(),inputs.actor(),weapon).numbers().get(sprite.fraction()),0,1);sprite(output,panel.id(),index,sprite,target,clip,scale,fraction);}
                    else{var text=(HudDocument.Text)element;String value=switch(text.format()){case "literal"->text.value();case "text"->values(text.value(),inputs.actor(),weapon).texts().get(text.value());case "integer"->String.format(Locale.ROOT,"%.0f",Math.floor(values(text.value(),inputs.actor(),weapon).numbers().get(text.value())));case "fixed1"->String.format(Locale.ROOT,"%.1f",values(text.value(),inputs.actor(),weapon).numbers().get(text.value()));case "percent"->String.format(Locale.ROOT,"%.0f%%",Math.floor(values(text.value(),inputs.actor(),weapon).numbers().get(text.value())*100));default->throw new IllegalArgumentException("unsupported HUD text format");};if(value.length()>256)throw new IllegalArgumentException("formatted HUD text budget");texts.put(key+"/"+text.id(),value);text(output,panel.id(),index,text,target,clip,value);}
                }
            }
        }
        return new Frame(document.id(),width,height,scale,boxes,output,texts);
    }
    /** Composes the declared world panel in logical HUD pixels; it never advances actor state. */
    public WorldFrame composeWorld(Inputs inputs){
        var world=Objects.requireNonNull(document.world(),"world HUD declaration absent");
        var frame=composeInternal(inputs,document.canvas().width(),document.canvas().height(),true);
        var quads=frame.quads().stream().filter(q->q.panel().equals(world.panel())).toList();
        if(quads.isEmpty())throw new IllegalArgumentException("world HUD panel produced no quads");
        return new WorldFrame(frame.hud(),world,frame.width(),frame.height(),frame.scale(),quads);
    }
    private double snap(double value){return document.canvas().pixelSnap()?Math.round(value):value;}
    private void sprite(List<Quad> output,String panel,int repeat,HudDocument.Sprite sprite,Box box,Box clip,double scale,double fraction){
        var region=sprite.region();double x=box.x(),y=box.y(),w=box.width(),h=box.height(),u=region.x(),v=region.y(),uw=region.width(),vh=region.height();
        if(sprite.mode().equals("crop_left")){w*=fraction;uw*=fraction;}else if(sprite.mode().equals("crop_bottom")){y+=h*(1-fraction);h*=fraction;v+=vh*(1-fraction);vh*=fraction;}
        if(!sprite.mode().equals("nine_slice")){quad(output,panel,sprite.id(),repeat,sprite.texture(),x,y,x+w,y+h,u,v,u+uw,v+vh,sprite.tint(),clip);return;}
        var b=sprite.borders();double[] xs={x,x+b.left()*scale,x+w-b.right()*scale,x+w},ys={y,y+b.top()*scale,y+h-b.bottom()*scale,y+h};double[] us={u,u+b.left(),u+uw-b.right(),u+uw},vs={v,v+b.top(),v+vh-b.bottom(),v+vh};
        for(int row=0;row<3;row++)for(int col=0;col<3;col++)quad(output,panel,sprite.id(),repeat,sprite.texture(),xs[col],ys[row],xs[col+1],ys[row+1],us[col],vs[row],us[col+1],vs[row+1],sprite.tint(),clip);
    }
    private HudDocument.Glyph glyph(HudDocument.Font font,int cp){var found=glyphs.get(font.id()).get(cp);if(found==null&&font.fallback()!=null)found=glyphs.get(font.id()).get(font.fallback());if(found==null)throw new IllegalArgumentException("HUD glyph absent U+"+Integer.toHexString(cp));return found;}
    private void text(List<Quad> output,String panel,int repeat,HudDocument.Text text,Box box,Box parent,String value){
        var font=fonts.get(text.font());double factor=box.height()/font.lineHeight(),advance=0;for(int cp:value.codePoints().toArray())advance+=glyph(font,cp).advance()*factor;
        double x=box.x()+switch(text.align()){case "left"->0;case "center"->(box.width()-advance)/2;case "right"->box.width()-advance;default->throw new IllegalArgumentException("HUD alignment");};var clip=intersection(box,parent);
        for(int cp:value.codePoints().toArray()){var glyph=glyph(font,cp);var r=glyph.region();double px=x+glyph.offsetX()*factor,py=box.y()+glyph.offsetY()*factor;quad(output,panel,text.id(),repeat,font.texture(),px,py,px+r.width()*factor,py+r.height()*factor,r.x(),r.y(),r.x()+r.width(),r.y()+r.height(),text.tint(),clip);x+=glyph.advance()*factor;}
    }
    private static Box intersection(Box a,Box b){double x=Math.max(a.x(),b.x()),y=Math.max(a.y(),b.y());return new Box(x,y,Math.max(0,Math.min(a.x()+a.width(),b.x()+b.width())-x),Math.max(0,Math.min(a.y()+a.height(),b.y()+b.height())-y));}
    private void quad(List<Quad> output,String panel,String element,int repeat,ContentId texture,double x0,double y0,double x1,double y1,double u0,double v0,double u1,double v1,List<Float> tint,Box clip){
        x0=snap(x0);x1=snap(x1);y0=snap(y0);y1=snap(y1);if(x1<=x0||y1<=y0||clip.width()<=0||clip.height()<=0)return;double left=Math.max(x0,clip.x()),right=Math.min(x1,clip.x()+clip.width()),top=Math.max(y0,clip.y()),bottom=Math.min(y1,clip.y()+clip.height());if(right<=left||bottom<=top)return;
        double cu0=u0+(u1-u0)*(left-x0)/(x1-x0),cu1=u0+(u1-u0)*(right-x0)/(x1-x0),cv0=v0+(v1-v0)*(top-y0)/(y1-y0),cv1=v0+(v1-v0)*(bottom-y0)/(y1-y0);var atlas=textures.get(texture);if(output.size()>=65536)throw new IllegalArgumentException("HUD quad budget");
        output.add(new Quad(panel,element,repeat,texture,left,top,right,bottom,cu0/atlas.width(),cv0/atlas.height(),cu1/atlas.width(),cv1/atlas.height(),tint));
    }
}
