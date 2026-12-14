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
  Seed(int x,int y,int count){this.x=x;this.y=y;this.count=count;}
 }
 // A supported interior point near the centroid. Avoid small isolated pixels
 // and boundaries; no inference or forced fill of missing classes.
 static Seed seed(byte[] labels,int w,int h,int kind,int minY,BooleanSupplier cancel)throws IOException{
  long sx=0,sy=0;int n=0;
  for(int y=Math.max(0,minY);y<h;y++){ImageMaskEngine.check(cancel);for(int x=0;x<w;x++)if((labels[y*w+x]&255)==kind){sx+=x;sy+=y;n++;}}
  if(n<9)return null;
  double cx=sx/(double)n,cy=sy/(double)n,best=Double.POSITIVE_INFINITY;int bx=-1,by=-1;
  for(int y=Math.max(1,minY+1);y<h-1;y++){ImageMaskEngine.check(cancel);for(int x=1;x<w-1;x++){
   boolean interior=true;
   for(int dy=-1;dy<=1&&interior;dy++)for(int dx=-1;dx<=1;dx++)if((labels[(y+dy)*w+x+dx]&255)!=kind){interior=false;break;}
   if(!interior)continue;
   double d=(x-cx)*(x-cx)+(y-cy)*(y-cy);if(d<best){best=d;bx=x;by=y;}
  }}
  return bx<0?null:new Seed(bx,by,n);
 }
 private static JSONArray point(Seed s,int tag)throws JSONException{return new JSONArray().put(s.x).put(s.y).put(tag);}
 private static JSONObject role(String role,Seed yes,Seed... no)throws JSONException{
  JSONArray points=new JSONArray().put(point(yes,1));Set<String> seen=new HashSet<>();seen.add(yes.x+":"+yes.y);
  for(Seed s:no)if(s!=null&&seen.add(s.x+":"+s.y))points.put(point(s,0));
  return new JSONObject().put("role",role).put("points",points);
 }
 static LayerPromptPlan create(byte[] labels,int w,int h,String source,String bg,boolean leftRight,boolean hairFront,BooleanSupplier cancel)throws Exception{
  int n=ImageMaskEngine.count(w,h);
  if(labels==null||labels.length!=n)throw new IOException("Semantic map dimensions");
  for(int i=0;i<n;i++){if((i&65535)==0)ImageMaskEngine.check(cancel);if((labels[i]&255)>=PALETTE.length)throw new IOException("Unknown semantic class");}
  Seed face=seed(labels,w,h,2,0,cancel),a=seed(labels,w,h,4,0,cancel),b=seed(labels,w,h,5,0,cancel),mouth=seed(labels,w,h,9,0,cancel);
  if(face==null||a==null||b==null||mouth==null)throw new IOException("Map needs face, two eyes and mouth with interior pixels");
  if(a.x>b.x){Seed tmp=a;a=b;b=tmp;}
  int span=b.x-a.x;
  if(span<8||Math.abs(a.y-b.y)>span*.5||mouth.y<=Math.max(a.y,b.y)||mouth.y-Math.min(a.y,b.y)>span*1.6||mouth.x<a.x||mouth.x>b.x||face.x<a.x-span*.5||face.x>b.x+span*.5||Math.abs(face.y-mouth.y)>span*1.5)throw new IOException("Ambiguous face geometry; use manual plan");
  int below=mouth.y+Math.max(3,span/5);
  Seed skin=seed(labels,w,h,1,below,cancel),clothes=seed(labels,w,h,10,below,cancel);
  Seed body=skin!=null?skin:clothes;
  if(body==null)throw new IOException("Map needs visible torso below face");
  Seed hair=hairFront?seed(labels,w,h,3,0,cancel):null;
  // Hair is a single user-selected front-role trial; the provider does not
  // distinguish front/back. Unknown accessories are deliberately unassigned.
  JSONArray layers=new JSONArray().put(role("body",body,face,a,b,mouth,hair))
    .put(role("face",face,a,b,mouth,body,hair))
    .put(role(leftRight?"eye_R":"eye_L",a,b,mouth,face,hair))
    .put(role(leftRight?"eye_L":"eye_R",b,a,mouth,face,hair))
    .put(role("mouth",mouth,a,b,face,body,hair));
  if(hair!=null&&(long)n*(layers.length()+1)<=32_000_000L){
   layers.put(role("hair_front",hair,face,a,b,mouth,body,clothes));
  }
  if(skin!=null&&clothes!=null&&(long)n*(layers.length()+1)<=32_000_000L){
   layers.getJSONObject(0).getJSONArray("points").put(point(clothes,0));
   layers.put(role("extra_body_clothes",clothes,skin,face,a,b,mouth,hair));
  }
  JSONObject plan=new JSONObject().put("format","sbr-layer-prompts/2").put("width",w).put("height",h).put("useBackground",bg!=null)
   .put("source_sha256",source).put("background_sha256",bg==null?JSONObject.NULL:bg).put("parent_bundle_sha256",JSONObject.NULL).put("layers",layers);
  return LayerPromptPlan.read(new ByteArrayInputStream(plan.toString().getBytes(StandardCharsets.UTF_8)),w,h);
 }
}
