package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;
/** Imported AnimeSeg Mask2Former palette evidence. Not on-device model inference,
 * not a proof of semantic correctness or hidden geometry. */
final class SemanticLayerPlan {
 static final int[] PALETTE={0x000000,0xffdcb4,0x6496ff,0xff0000,0x00ffff,0xffff00,0x96ff00,0x00ff64,0xff8c00,0xff0096,0xb400ff,0x808000};
 static int label(int argb)throws IOException{
  if((argb>>>24)!=255)throw new IOException("Semantic map must be opaque");
  int rgb=argb&0xffffff;for(int i=0;i<PALETTE.length;i++)if(PALETTE[i]==rgb)return i;
  throw new IOException("Unknown semantic palette color; use exact 12-class PNG without resizing/filtering");
 }
 static final class Seed{
  final int x,y,count;
  final int[] support;
  Seed(int x,int y,int count,int[] support){this.x=x;this.y=y;this.count=count;this.support=support;}
 }
 // Connected evidence: ignore disconnected specks, reject competing large
 // instances rather than seeding a centroid between two different objects.
 // The queue and visited bitset are shared across classes, bounded by canvas.
 private static final class Components{
  final int[] queue;final BitSet visited=new BitSet();
  Components(int n){queue=new int[n];}
  Seed seed(byte[] labels,int w,int h,int kind,int minY,BooleanSupplier cancel)throws IOException{
   return seed(labels,w,h,kind,minY,0,w,cancel);
  }
  Seed seed(byte[] labels,int w,int h,int kind,int minY,int minX,int maxX,BooleanSupplier cancel)throws IOException{
   visited.clear();int top=Math.max(0,minY),largest=0,runner=0;Seed chosen=null;
   for(int y=top;y<h;y++){ImageMaskEngine.check(cancel);for(int x=0;x<w;x++){
    int first=y*w+x;if(visited.get(first)||(labels[first]&255)!=kind)continue;
    int head=0,tail=1;queue[0]=first;visited.set(first);long sx=0,sy=0;
    while(head<tail){
     if((head&4095)==0)ImageMaskEngine.check(cancel);
     int at=queue[head++],px=at%w,py=at/w;sx+=px;sy+=py;
     if(px>0)tail=add(labels,kind,at-1,tail);
     if(px+1<w)tail=add(labels,kind,at+1,tail);
     if(py>top)tail=add(labels,kind,at-w,tail);
     if(py+1<h)tail=add(labels,kind,at+w,tail);
    }
    if(tail<9)continue;
    double cx=sx/(double)tail,cy=sy/(double)tail,best=Double.POSITIVE_INFINITY;int bx=-1,by=-1;
    // Candidate interior extremes of this same connected component.
    // Fixed-size scratch only; never allocate another full-size mask.
    int[] edges={-1,-1,-1,-1};
    for(int i=0;i<tail;i++){
     if((i&4095)==0)ImageMaskEngine.check(cancel);
     int at=queue[i],px=at%w,py=at/w;
     if(px==0||px==w-1||px<minX||px>=maxX||py<=top||py>=h-1)continue;
     boolean interior=true;
     for(int dy=-1;dy<=1&&interior;dy++)for(int dx=-1;dx<=1;dx++)if((labels[at+dy*w+dx]&255)!=kind){interior=false;break;}
     if(!interior)continue;
     double d=(px-cx)*(px-cx)+(py-cy)*(py-cy);
     if(d<best){best=d;bx=px;by=py;}
     if(edges[0]<0||px<edges[0]%w)edges[0]=at;
     if(edges[1]<0||px>edges[1]%w)edges[1]=at;
     if(edges[2]<0||py<edges[2]/w)edges[2]=at;
     if(edges[3]<0||py>edges[3]/w)edges[3]=at;
    }
    if(bx<0)continue;
    if(tail>largest){
     runner=largest;largest=tail;
     int[] support=new int[8];int size=0;
     for(int at:edges)if(at>=0){support[size++]=at%w;support[size++]=at/w;}
     chosen=new Seed(bx,by,tail,Arrays.copyOf(support,size));
    }
    else runner=Math.max(runner,tail);
   }}
   return runner*4L>=largest*3L?null:chosen;
  }
  private int add(byte[] labels,int kind,int at,int tail){
   if(!visited.get(at)&&(labels[at]&255)==kind){visited.set(at);queue[tail++]=at;}
   return tail;
  }
 }
 private static JSONArray point(Seed s,int tag)throws JSONException{return new JSONArray().put(s.x).put(s.y).put(tag);}
 private static JSONObject role(String role,Seed yes,Seed... no)throws JSONException{
  JSONArray points=new JSONArray().put(point(yes,1));Set<String> seen=new HashSet<>();seen.add(yes.x+":"+yes.y);
  for(Seed s:no)if(s!=null&&seen.add(s.x+":"+s.y))points.put(point(s,0));
  return new JSONObject().put("role",role).put("points",points);
 }
 // Broad classes benefit from separated interior positives. Small facial
 // parts retain their original single prompt. Keep negatives and the same
 // connected-component identity; avoid a positive close to any negative.
 private static JSONObject broadRole(String role,Seed yes,int span,Seed... no)throws JSONException{
  JSONObject out=role(role,yes,no);JSONArray points=out.getJSONArray("points");
  double spacing=Math.max(8,span*.5),spacing2=spacing*spacing;
  int[] selected={yes.x,yes.y,0,0,0,0};int count=1;
  for(int turn=0;turn<2;turn++){
   int bx=0,by=0;double best=spacing2;boolean found=false;
   for(int i=0;i<yes.support.length;i+=2){
    int x=yes.support[i],y=yes.support[i+1];double distance=Double.POSITIVE_INFINITY;
    for(int j=0;j<count;j++){double dx=x-selected[2*j],dy=y-selected[2*j+1];distance=Math.min(distance,dx*dx+dy*dy);}
    for(Seed n:no)if(n!=null){double dx=x-n.x,dy=y-n.y;if(dx*dx+dy*dy<16){distance=0;break;}}
    if(distance>=spacing2&&distance>=best){best=distance;bx=x;by=y;found=true;}
   }
   if(!found)break;
   selected[2*count]=bx;selected[2*count+1]=by;count++;
   points.put(new JSONArray().put(bx).put(by).put(1));
  }
  return out;
 }
 static LayerPromptPlan create(byte[] labels,int w,int h,String source,String bg,boolean leftRight,boolean hairFront,BooleanSupplier cancel)throws Exception{
  int n=ImageMaskEngine.count(w,h);
  if(labels==null||labels.length!=n)throw new IOException("Semantic map dimensions");
  for(int i=0;i<n;i++){if((i&65535)==0)ImageMaskEngine.check(cancel);if((labels[i]&255)>=PALETTE.length)throw new IOException("Unknown semantic class");}
  Components components=new Components(n);
  Seed face=components.seed(labels,w,h,2,0,cancel),a=components.seed(labels,w,h,4,0,cancel),b=components.seed(labels,w,h,5,0,cancel),mouth=components.seed(labels,w,h,9,0,cancel);
  if(face==null||a==null||b==null||mouth==null)throw new IOException("Map needs face, two eyes and mouth with interior pixels");
  if(a.x>b.x){Seed tmp=a;a=b;b=tmp;}
  int span=b.x-a.x;
  if(span<8||Math.abs(a.y-b.y)>span*.5||mouth.y<=Math.max(a.y,b.y)||mouth.y-Math.min(a.y,b.y)>span*1.6||mouth.x<a.x||mouth.x>b.x||face.x<a.x-span*.5||face.x>b.x+span*.5||Math.abs(face.y-mouth.y)>span*1.5)throw new IOException("Ambiguous face geometry; use manual plan");
  int below=mouth.y+Math.max(3,span/5);
  // Skin also labels hands and exposed legs. Require an interior seed
  // inside the face-centered torso corridor; do not select distant islands
  // solely because their connected component is larger.
  int minX=Math.max(0,a.x-span/2),maxX=Math.min(w,b.x+span/2+1);
  Seed skin=components.seed(labels,w,h,1,below,minX,maxX,cancel),clothes=components.seed(labels,w,h,10,below,minX,maxX,cancel);
  Seed body=skin!=null?skin:clothes;
  if(body==null)throw new IOException("Map needs visible torso below face");
  Seed hair=hairFront?components.seed(labels,w,h,3,0,cancel):null;
  // Hair is a single user-selected front-role trial; the provider does not
  // distinguish front/back. Unknown accessories are deliberately unassigned.
  boolean separateClothes=skin!=null&&clothes!=null&&(long)n*(hair!=null&&(long)n*6<=32_000_000L?7:6)<=32_000_000L;
  JSONArray layers=new JSONArray().put(broadRole("body",body,span,face,a,b,mouth,hair,separateClothes?clothes:null))
    .put(role("face",face,a,b,mouth,body,hair))
    .put(role(leftRight?"eye_R":"eye_L",a,b,mouth,face,hair))
    .put(role(leftRight?"eye_L":"eye_R",b,a,mouth,face,hair))
    .put(role("mouth",mouth,a,b,face,body,hair));
  if(hair!=null&&(long)n*(layers.length()+1)<=32_000_000L){
   layers.put(broadRole("hair_front",hair,span,face,a,b,mouth,body,clothes));
  }
  if(separateClothes){
   layers.put(broadRole("extra_body_clothes",clothes,span,skin,face,a,b,mouth,hair));
  }
  JSONObject plan=new JSONObject().put("format","sbr-layer-prompts/2").put("width",w).put("height",h).put("useBackground",bg!=null)
   .put("source_sha256",source).put("background_sha256",bg==null?JSONObject.NULL:bg).put("parent_bundle_sha256",JSONObject.NULL).put("layers",layers);
  return LayerPromptPlan.read(new ByteArrayInputStream(plan.toString().getBytes(StandardCharsets.UTF_8)),w,h);
 }
}
