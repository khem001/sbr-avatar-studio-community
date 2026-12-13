package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Explicit semantic hints from a person or GPT. No automatic role recognition. */
final class LayerPromptPlan{
 static final int MAX_BYTES=65536,MAX_LAYERS=12;
 static final class Layer{
  final String role;final float[] xy,tags;
  Layer(String role,float[] xy,float[] tags){this.role=role;this.xy=xy;this.tags=tags;}
 }
 final int width,height;final boolean useBackground;final List<Layer> layers;
 private LayerPromptPlan(int w,int h,boolean bg,List<Layer> layers){width=w;height=h;useBackground=bg;this.layers=Collections.unmodifiableList(layers);}
 static void keys(JSONObject o,String... names)throws IOException{
  // Android's org.json exposes keys(), not the desktop-only keySet().
  Set<String> actual=new HashSet<>();
  Iterator<String> it=o.keys();
  while(it.hasNext())actual.add(it.next());
  if(!actual.equals(new HashSet<>(Arrays.asList(names))))throw new IOException("Unexpected plan fields");
 }
 static int integer(JSONObject o,String k)throws Exception{
  Object v=o.get(k);if(!(v instanceof Number))throw new IOException("Expected integer: "+k);
  double d=((Number)v).doubleValue();if(!Double.isFinite(d)||d!=Math.rint(d)||d<1||d>2048)throw new IOException("Invalid dimension");return (int)d;
 }
 static LayerPromptPlan read(InputStream in,int width,int height)throws Exception{
  if(in==null)throw new IOException("Cannot read plan");
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;
  while((n=in.read(b))!=-1){if(n>MAX_BYTES-bytes.size())throw new IOException("Plan exceeds 64 KiB");bytes.write(b,0,n);}
  JSONTokener tok=new JSONTokener(new String(bytes.toByteArray(),StandardCharsets.UTF_8));Object parsed=tok.nextValue();
  if(!(parsed instanceof JSONObject)||tok.nextClean()!=0)throw new IOException("Expected one JSON object");
  JSONObject o=(JSONObject)parsed;keys(o,"format","width","height","useBackground","layers");
  if(!"sbr-layer-prompts/1".equals(o.get("format"))||integer(o,"width")!=width||integer(o,"height")!=height||!(o.get("useBackground") instanceof Boolean))throw new IOException("Plan must match current image canvas");
  ImageMaskEngine.count(width,height);
  JSONArray list=o.getJSONArray("layers");
  if(list.length()<4||list.length()>MAX_LAYERS||(long)width*height*list.length()>32_000_000L)throw new IOException("Layer or pixel budget");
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
   new SamMaskMath.Prompt(new SamMaskMath.Fit(width,height),xy,tags);
   layers.add(new Layer(role,xy,tags));
  }
  IkiPsdRoles.require(roles);if(!roles.contains("body"))throw new IOException("Body role required for full character batch");
  return new LayerPromptPlan(width,height,o.getBoolean("useBackground"),layers);
 }
}
