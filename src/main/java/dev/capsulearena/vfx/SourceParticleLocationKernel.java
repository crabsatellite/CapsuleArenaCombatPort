package dev.capsulearena.vfx;
import dev.capsulearena.vfx.SourceParticleVelocityDirection.Vector;
/** MC-independent current-EXE location-shape kernel. */
public final class SourceParticleLocationKernel {
 private SourceParticleLocationKernel(){}
 public static Vector sample(int shape,Vector offset,float[] box,float[] polar,float radiusMin,float radiusMax,SourceCrtRandom random){
  return switch(shape){case 0->offset.add(random.vector(box));case 1->offset.add(direction3(random).scale(random.range(radiusMin,radiusMax)));
   case 2->{Vector p=random.vector(polar);float theta=(float)((double)p.x()*3.1415/180),phi=(float)((double)p.y()*3.1415/180),s=SourceSpriteGeometry.sourceSinRadians(phi),radius=p.z();yield offset.add(new Vector(SourceSpriteGeometry.sourceCosRadians(theta)*radius*s,SourceSpriteGeometry.sourceSinRadians(theta)*radius*s,SourceSpriteGeometry.sourceCosRadians(phi)*radius));}
   case 3->offset.add(direction2(random,1).scale(random.range(radiusMin,radiusMax)));case 4->offset.add(direction2(random,0).scale(random.range(radiusMin,radiusMax)));case 5->offset.add(direction2(random,2).scale(random.range(radiusMin,radiusMax)));default->throw new IllegalArgumentException("source location shape");};
 }
 private static Vector direction3(SourceCrtRandom r){for(;;){float z=c(r),y=c(r),x=c(r),length=(float)Math.sqrt((float)((double)x*x+(double)y*y+(double)z*z));if(length<=1&&length>=.1f){float q=1f/length;return new Vector(q*x,q*y,q*z);}}}
 private static Vector direction2(SourceCrtRandom r,int zero){for(;;){float first=c(r),second=c(r),length=(float)Math.sqrt((float)((double)first*first+(double)second*second));if(length<=1&&length>=.1f){float q=1f/length;return switch(zero){case 0->new Vector(0,q*second,q*first);case 1->new Vector(q*second,0,q*first);default->new Vector(q*second,q*first,0);};}}}
 private static float c(SourceCrtRandom r){float u=r.unit();return (float)(1-(double)u*2);}
}
