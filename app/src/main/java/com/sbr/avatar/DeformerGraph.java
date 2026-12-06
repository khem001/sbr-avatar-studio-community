package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
/** Ordered acyclic affine nodes, bounded depth. Values are additive to builtin motion. */
final class DeformerGraph {
 static final int MAX=64,DEPTH=4;
 static final Set<String> PARAMS=new HashSet<>(Arrays.asList("yaw","pitch","roll","blinkL","blinkR","jaw","smile","gazeX","gazeY","browL","browR","pucker","funnel"));
 static final class Node {
  final String id,parent,param;final double x,y,tx,ty,angle,sx,sy;
  Node(String id,String parent,String param,double x,double y,double tx,double ty,double angle,double sx,double sy)throws IOException{
   if(id==null||!id.matches("[A-Za-z][A-Za-z0-9_-]{0,39}")||parent==null||(!PARAMS.contains(param)&&!CustomParameters.validId(param)))throw new IOException("Invalid deformer ID or parameter");
   this.id=id;this.parent=parent;this.param=param;this.x=range(x,0,260);this.y=range(y,0,330);this.tx=range(tx,-40,40);this.ty=range(ty,-40,40);this.angle=range(angle,-45,45);this.sx=range(sx,-.25,.25);this.sy=range(sy,-.25,.25);
  }
  double[] matrix(double v){
   v=Math.max(-1,Math.min(1,v));double r=Math.toRadians(angle*v),c=Math.cos(r),s=Math.sin(r),a=c*(1+sx*v),b=s*(1+sx*v),d=c*(1+sy*v),e=-s*(1+sy*v);
   return new double[]{a,b,e,d,x+tx*v-a*x-e*y,y+ty*v-b*x-d*y};
  }
 }
 private static double range(double v,double lo,double hi)throws IOException{if(!Double.isFinite(v)||v<lo||v>hi)throw new IOException("Deformer value out of range");return v;}
 static Set<String> validate(List<Node> nodes)throws IOException{
  if(nodes.size()>MAX)throw new IOException("Too many deformers");
  LinkedHashMap<String,Integer> depths=new LinkedHashMap<>();
  for(Node n:nodes){if(depths.containsKey(n.id)||(!n.parent.isEmpty()&&!depths.containsKey(n.parent)))throw new IOException("Duplicate, forward or missing parent");int d=n.parent.isEmpty()?1:depths.get(n.parent)+1;if(d>DEPTH)throw new IOException("Deformer depth exceeds 4");depths.put(n.id,d);}
  return depths.keySet();
 }
 /** Stable topological order for editor reparenting. Reject cycles/missing parents before publication. */
 static List<String> order(Map<String,String> parents)throws IOException{
  if(parents.size()>MAX)throw new IOException("Too many deformers");
  LinkedHashMap<String,Integer> depth=new LinkedHashMap<>();List<String> sorted=new ArrayList<>();
  while(sorted.size()<parents.size()){
   int before=sorted.size();for(Map.Entry<String,String> e:parents.entrySet()){
    String id=e.getKey(),parent=e.getValue();if(depth.containsKey(id))continue;
    if(parent==null||(!parent.isEmpty()&&!parents.containsKey(parent)))throw new IOException("Missing parent");
    if(!parent.isEmpty()&&!depth.containsKey(parent))continue;
    int d=parent.isEmpty()?1:depth.get(parent)+1;if(d>DEPTH)throw new IOException("Deformer depth exceeds 4");
    depth.put(id,d);sorted.add(id);
   }if(sorted.size()==before)throw new IOException("Deformer cycle");
  }return sorted;
 }
 static double[] compose(double[] a,double[] b){return new double[]{a[0]*b[0]+a[2]*b[1],a[1]*b[0]+a[3]*b[1],a[0]*b[2]+a[2]*b[3],a[1]*b[2]+a[3]*b[3],a[0]*b[4]+a[2]*b[5]+a[4],a[1]*b[4]+a[3]*b[5]+a[5]};}
}
