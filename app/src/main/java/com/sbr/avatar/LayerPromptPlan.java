package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Explicit semantic hints from a person or GPT. No automatic role recognition. */
final class LayerPromptPlan{
 static final int MAX_BYTES=65536,MAX_LAYERS=32;
 static final long STANDARD_PIXELS=32_000_000L,MAX_PIXELS=64_000_000L,ORIGINAL_WORK_PIXELS=256_000_000L;
 long pixels(){return (long)width*height*layers.size();}
 boolean originalPixels(){return ImageMaskEngine.highResolution(width,height);}
 boolean needsHighResources(){return originalPixels()||pixels()>STANDARD_PIXELS;}
 int pngBytes(){return originalPixels()?PngLayer.CREATOR_MAX_BYTES:PngLayer.MAX_BYTES;}
 long inspectPng(byte[] png)throws IOException{return originalPixels()?PngLayer.inspectCreator(png):PngLayer.inspect(png);}
 // Additive extensions must be bound to the actual prior bundle and preserve
 // every existing prompt. Same-role repair retains its existing behavior.
 boolean extensionOf(LayerPromptPlan prior,String bundle)throws IOException{
  Map<String,Layer> previous=new HashMap<>();for(Layer l:prior.layers)previous.put(l.role,l);
  Set<String> next=new HashSet<>();for(Layer l:layers)next.add(l.role);
  if(next.equals(previous.keySet()))return false;
  if(!next.containsAll(previous.keySet())||sourceHash==null||bundle==null||!bundle.equals(parentHash))throw new IOException("Extension requires all previous roles and exact parent identity");
  for(Layer l:layers){Layer old=previous.get(l.role);if(old!=null&&(!Arrays.equals(l.xy,old.xy)||!Arrays.equals(l.tags,old.tags)))throw new IOException("Extension must preserve existing prompts; repair separately");}
  return true;
 }
 static final class Layer{
  final String role;final float[] xy,tags;
  Layer(String role,float[] xy,float[] tags){this.role=role;this.xy=xy;this.tags=tags;}
 }
 final int width,height;final boolean useBackground;final List<Layer> layers;
 final String sourceHash,backgroundHash,parentHash;
 private LayerPromptPlan(int w,int h,boolean bg,List<Layer> layers,String sourceHash,String backgroundHash,String parentHash){width=w;height=h;useBackground=bg;this.layers=Collections.unmodifiableList(layers);this.sourceHash=sourceHash;this.backgroundHash=backgroundHash;this.parentHash=parentHash;}
 private static String hash(JSONObject o,String key,boolean optional)throws Exception{
  Object v=o.get(key);if(optional&&v==JSONObject.NULL)return null;
  if(!(v instanceof String)||!((String)v).matches("[a-f0-9]{64}"))throw new IOException("Invalid hash: "+key);return (String)v;
 }
 void bind(String source,String background,String parent)throws IOException{
  if(sourceHash==null)return; // legacy local plans still require explicit user confirmation
  if(!sourceHash.equals(source)||!Objects.equals(backgroundHash,background)||!Objects.equals(parentHash,parent))throw new IOException("Plan source, background or parent identity conflict");
 }
 // Canonical JSON: fixed field/point ordering; hash strings and roles are already validated.
 String boundJson(String image,String background,String parent)throws IOException{
  if(image==null||!image.matches("[a-f0-9]{64}")||background!=null&&!background.matches("[a-f0-9]{64}")||parent!=null&&!parent.matches("[a-f0-9]{64}")||useBackground!=(background!=null))throw new IOException("Plan identity");
  bind(image,background,parent);
  StringBuilder b=new StringBuilder("{\"format\":\"sbr-layer-prompts/2\",\"width\":").append(width).append(",\"height\":").append(height).append(",\"useBackground\":").append(useBackground)
   .append(",\"source_sha256\":").append(JSONObject.quote(image)).append(",\"background_sha256\":").append(background==null?"null":JSONObject.quote(background)).append(",\"parent_bundle_sha256\":").append(parent==null?"null":JSONObject.quote(parent)).append(",\"layers\":[");
  for(int i=0;i<layers.size();i++){Layer l=layers.get(i);if(i>0)b.append(',');b.append("{\"role\":").append(JSONObject.quote(l.role)).append(",\"points\":[");
   for(int j=0;j<l.tags.length;j++){if(j>0)b.append(',');b.append('[').append(Float.toString(l.xy[2*j])).append(',').append(Float.toString(l.xy[2*j+1])).append(',').append((int)l.tags[j]).append(']');}b.append("]}");
  }
  return b.append("]}").toString();
 }
 static void keys(JSONObject o,String... names)throws IOException{
  // Android's org.json exposes keys(), not the desktop-only keySet().
  Set<String> actual=new HashSet<>();
  Iterator<String> it=o.keys();
  while(it.hasNext())actual.add(it.next());
  if(!actual.equals(new HashSet<>(Arrays.asList(names))))throw new IOException("Unexpected plan fields");
 }
 static int integer(JSONObject o,String k,boolean originalPixels)throws Exception{
  Object v=o.get(k);if(!(v instanceof Number))throw new IOException("Expected integer: "+k);
  double d=((Number)v).doubleValue();if(!Double.isFinite(d)||d!=Math.rint(d)||d<1||d>(originalPixels?ImageMaskEngine.EDITOR_SIDE:ImageMaskEngine.MAX_SIDE))throw new IOException("Invalid dimension");return (int)d;
 }
 static LayerPromptPlan read(InputStream in,int width,int height)throws Exception{return read(in,width,height,false);}
 static LayerPromptPlan read(InputStream in,int width,int height,boolean originalPixels)throws Exception{
  if(in==null)throw new IOException("Cannot read plan");
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;
  while((n=in.read(b))!=-1){if(n>MAX_BYTES-bytes.size())throw new IOException("Plan exceeds 64 KiB");bytes.write(b,0,n);}
  JSONTokener tok=new JSONTokener(new String(bytes.toByteArray(),StandardCharsets.UTF_8));Object parsed=tok.nextValue();
  if(!(parsed instanceof JSONObject)||tok.nextClean()!=0)throw new IOException("Expected one JSON object");
  JSONObject o=(JSONObject)parsed;boolean bound="sbr-layer-prompts/2".equals(o.get("format"));
  if(bound)keys(o,"format","width","height","useBackground","layers","source_sha256","background_sha256","parent_bundle_sha256");
  else keys(o,"format","width","height","useBackground","layers");
  if((!bound&&!"sbr-layer-prompts/1".equals(o.get("format")))||integer(o,"width",originalPixels)!=width||integer(o,"height",originalPixels)!=height||!(o.get("useBackground") instanceof Boolean))throw new IOException("Plan must match current image canvas");
  String sourceHash=bound?hash(o,"source_sha256",false):null,backgroundHash=bound?hash(o,"background_sha256",true):null,parentHash=bound?hash(o,"parent_bundle_sha256",true):null;
  if(bound&&(backgroundHash!=null)!=o.getBoolean("useBackground"))throw new IOException("Background hash required only when used");
  boolean high=ImageMaskEngine.highResolution(width,height);
  if(high&&(!originalPixels||!bound))throw new IOException("High-resolution batch requires an exact source-bound /2 plan");
  if(high)ImageMaskEngine.editorCount(width,height);else ImageMaskEngine.count(width,height);
  JSONArray list=o.getJSONArray("layers");
  if(list.length()<4||list.length()>MAX_LAYERS||(long)width*height*list.length()>(high?ORIGINAL_WORK_PIXELS:MAX_PIXELS))throw new IOException("Layer count or measurement work budget");
  List<Layer> layers=new ArrayList<>();Set<String> roles=new HashSet<>();
  for(int i=0;i<list.length();i++){
   JSONObject l=list.getJSONObject(i);keys(l,"role","points");
   Object raw=l.get("role");if(!(raw instanceof String)||!((String)raw).matches("[A-Za-z0-9_]{1,64}"))throw new IOException("Invalid role");
   String role=IkiPsdRoles.role((String)raw);
   if(role==null||!role.equals(raw)||!roles.add(role))throw new IOException("Use unique canonical Creator roles: "+raw);
   JSONArray points=l.getJSONArray("points");if(points.length()<1||points.length()>SamMaskMath.MAX_POINTS)throw new IOException("Point budget");
   float[] xy=new float[points.length()*2],tags=new float[points.length()];
   for(int j=0;j<points.length();j++){
    JSONArray pt=points.getJSONArray(j);if(pt.length()!=3)throw new IOException("Expected [x,y,label]");
    for(int k=0;k<3;k++)if(!(pt.get(k) instanceof Number))throw new IOException("Numeric point required");
    double x=pt.getDouble(0),y=pt.getDouble(1),tag=pt.getDouble(2);
    if(!Double.isFinite(x)||!Double.isFinite(y)||x<0||y<0||x>=width||y>=height||(tag!=0&&tag!=1))throw new IOException("Point outside canvas or invalid label");
    xy[j*2]=(float)x;xy[j*2+1]=(float)y;tags[j]=(float)tag;
   }
   new SamMaskMath.Prompt(new SamMaskMath.Fit(width,height,high),xy,tags);
   layers.add(new Layer(role,xy,tags));
  }
  IkiPsdRoles.require(roles);if(!roles.contains("body"))throw new IOException("Body role required for full character batch");
  // Existing downstream Iki parser prerequisites, checked before SAM.
  for(String side:new String[]{"L","R"}){
   if(roles.contains("hair_side_"+side)&&!roles.contains("hair_front"))throw new IOException("hair_side_"+side+" requires hair_front");
   if(roles.contains("forearm_pose_"+side)&&!roles.contains("arm_"+side))throw new IOException("forearm_pose_"+side+" requires arm_"+side);
  }
  return new LayerPromptPlan(width,height,o.getBoolean("useBackground"),layers,sourceHash,backgroundHash,parentHash);
 }
}
