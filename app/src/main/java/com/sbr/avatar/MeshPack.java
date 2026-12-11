package com.sbr.avatar;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.Arrays;
import org.json.*;
/** Data-only mesh v1/v2/v3/v4/v5/v6/v7/v8/v9/v10/v11/v12/v13/v14. Rebuild allowlisted fields; no executable model content. */
final class MeshPack {
 static final int MAX=4*1024*1024;
 private static final Set<String> KINDS=new HashSet<>(Arrays.asList("body","hairBack","neck","face","eyeL","eyeR","irisL","irisR","browL","browR","mouth","hairFront","accessory"));
 private static final Set<String> PARAMS=new HashSet<>(Arrays.asList("yaw","pitch","roll","blinkL","blinkR","jaw","smile","gazeX","gazeY","browL","browR","pucker","funnel"));
 static String validate(String input)throws Exception{return validate(input,false);}
 /** Local draft only: identical constraints except mandatory final layer kinds. */
 static String validateDraft(String input)throws Exception{return validate(input,true);}
 interface TextureReference {void accept(String hash)throws Exception;}
 /** Archive-only validation: identical geometry semantics, texture bytes checked separately. */
 static String validateSplitDraft(String input,TextureReference references)throws Exception{
  if(references==null)throw new IOException("Missing texture resolver");
  return validate(input,true,references);
 }
 static String validateSplitPlayable(String input,TextureReference references)throws Exception{
  if(references==null)throw new IOException("Missing texture resolver");
  if(new JSONObject(input).getInt("version")<2)throw new IOException("V2+ required");
  return validate(input,false,references);
 }
 private static String validate(String input,boolean draft)throws Exception{return validate(input,draft,null);}
 private static String validate(String input,boolean draft,TextureReference references)throws Exception{
  JSONObject raw=new JSONObject(input);int version=raw.getInt("version");if(version<1||version>15||(draft&&version==1))throw new IOException("รองรับ SBR Mesh V1–V15 เท่านั้น");
  JSONArray custom=cleanParameters(raw.has("parameters")?raw.getJSONArray("parameters"):new JSONArray());if(version<8&&custom.length()>0)throw new IOException("Custom parameters require V8");Set<String> allowed=parameterNames(custom);
  JSONArray nodes=raw.has("deformers")?raw.getJSONArray("deformers"):new JSONArray();if(version<6&&nodes.length()>0)throw new IOException("Deformers require V6");JSONArray graph=cleanDeformers(nodes,allowed);if(version<7)for(int i=0;i<graph.length();i++)if(graph.getJSONObject(i).has("warp"))throw new IOException("Warp requires V7");if(version<14)for(int i=0;i<graph.length();i++){JSONObject cage=graph.getJSONObject(i).optJSONObject("warp");if(cage!=null&&cage.optInt("size",3)!=3)throw new IOException("Advanced Warp requires V14");}Set<String> nodeIds=new HashSet<>();for(int i=0;i<graph.length();i++)nodeIds.add(graph.getJSONObject(i).getString("id"));
  JSONArray list=raw.getJSONArray("layers");MeshLimits.count(version,list.length(),draft);
  PngLayer.Budget budget=new PngLayer.Budget(MeshLimits.layers(version));JSONArray result=new JSONArray();Set<String> seen=new HashSet<>(),ids=new HashSet<>(),masked=new HashSet<>();int values=0,vertices=0,multiplyCount=0;PhysicsGroups groups=new PhysicsGroups();
  for(int n=0;n<list.length();n++){
   JSONObject a=list.getJSONObject(n);String kind=a.getString("kind");if(!KINDS.contains(kind))throw new IOException("ชนิดชิ้นส่วนไม่รองรับ");
   double x=num(a,"x",0,260),y=num(a,"y",0,330),w=num(a,"w",1,260),h=num(a,"h",1,330);if(x+w>260.001||y+h>330.001)throw new IOException("ชิ้นส่วนอยู่นอกกรอบ 260×330");
   JSONObject clean=new JSONObject();clean.put("kind",kind);clean.put("x",x);clean.put("y",y);clean.put("w",w);clean.put("h",h);if(references==null)clean.put("png",budget.accept(a.getString("png")));else{
    if(a.has("png"))throw new IOException("Embedded PNG in split geometry");
    String hash=a.getString("texture_sha256");if(!MeshRevision.validHash(hash))throw new IOException("Invalid texture reference");
    references.accept(hash);clean.put("texture_sha256",hash);
   }
   if(a.has("authoredMotion")){if(version<15||!Boolean.TRUE.equals(a.get("authoredMotion")))throw new IOException("Authored motion requires V15 and true");clean.put("authoredMotion",true);}
   if(a.has("reverseMask")||a.has("blend")){if(version<9)throw new IOException("Advanced mask/blend requires V9");if(a.has("reverseMask")){Object v=a.get("reverseMask");if(!(v instanceof Boolean)||!a.has("mask"))throw new IOException("Reverse mask requires a mask source");if((Boolean)v)clean.put("reverseMask",true);}if(a.has("blend")){Object v=a.get("blend");if("multiply".equals(v)){if(version<11||++multiplyCount>4)throw new IOException("Multiply requires V11 and max 4 layers");clean.put("blend","multiply");}else if("add".equals(v))clean.put("blend","add");else if(!"normal".equals(v))throw new IOException("Unsupported blend mode");}}
   if(version>=2){
    String id=a.getString("id");if(!id.matches("[A-Za-z][A-Za-z0-9_-]{0,39}")||ids.contains(id))throw new IOException("ID ชิ้นส่วนซ้ำหรือไม่ถูกต้อง");clean.put("id",id);
    int count;
    if(a.has("mesh")){
     if(version<4||a.has("grid"))throw new IOException("Indexed mesh requires V4+ and no grid");
     IndexedMesh m=readIndexed(a.getJSONObject("mesh"));clean.put("mesh",indexedJson(m));count=m.uv.length;
     vertices=MeshLimits.addVertexCount(version,vertices,count/2);
    }else{
     int grid=(int)num(a,"grid",2,12);if(grid!=a.getDouble("grid"))throw new IOException("grid ต้องเป็นจำนวนเต็ม");clean.put("grid",grid);vertices=MeshLimits.addVertices(version,vertices,grid);count=(grid+1)*(grid+1)*2;
    }
    if(a.has("deformer")){String node=a.getString("deformer");if(version<6||!nodeIds.contains(node))throw new IOException("Invalid deformer reference");clean.put("deformer",node);}
    if(a.has("opacity"))clean.put("opacity",num(a,"opacity",0,1));
    if(a.has("mask")){String mask=a.getString("mask");if(!ids.contains(mask)||masked.contains(mask))throw new IOException("Mask ต้องอ้างชิ้นก่อนหน้าและไม่ซ้อน Mask");clean.put("mask",mask);masked.add(id);}
    if(a.has("physics")){JSONObject ph=a.getJSONObject("physics"),c=new JSONObject();c.put("weight",num(ph,"weight",0,2));c.put("stiffness",num(ph,"stiffness",20,180));c.put("damping",num(ph,"damping",4,25));if(ph.has("group")){Object group=ph.get("group");if(version<10||!(group instanceof String))throw new IOException("Physics group requires V10");groups.accept((String)group,c.getDouble("stiffness"),c.getDouble("damping"));c.put("group",group);}clean.put("physics",c);}
    if(a.has("keyforms")){
     JSONArray ch=a.getJSONArray("keyforms"),out=new JSONArray();if(ch.length()>4)throw new IOException("สูงสุด 4 พารามิเตอร์ต่อชิ้น");Set<String> used=new HashSet<>();
     for(int q=0;q<ch.length();q++){JSONObject channel=ch.getJSONObject(q);String param=channel.getString("param");if(!allowed.contains(param)||!used.add(param))throw new IOException("พารามิเตอร์ซ้ำหรือไม่รองรับ");JSONArray keys=channel.getJSONArray("keys"),frames=new JSONArray();if(keys.length()<2||keys.length()>5)throw new IOException("Keyform 2–5 ค่า");double previous=-2;boolean neutral=false;
      for(int z=0;z<keys.length();z++){JSONObject key=keys.getJSONObject(z);double at=num(key,"at",-1,1);if(at<=previous)throw new IOException("Keyform ต้องเรียงจากน้อยไปมาก");previous=at;JSONArray offsets=key.getJSONArray("offsets"),d=new JSONArray();if(offsets.length()!=count||(values+=count)>MeshLimits.offsets(version))throw new IOException("ขนาด Keyform ไม่ถูกต้องหรือเกินงบ");for(int k=0;k<count;k++){Object o=offsets.get(k);if(!(o instanceof Number))throw new IOException("offset ต้องเป็นตัวเลข");double v=((Number)o).doubleValue();if(!Double.isFinite(v)||Math.abs(v)>40||(at==0&&v!=0))throw new IOException("offset เกิน ±40 หรือ neutral ไม่เป็นศูนย์");d.put(v);}if(at==0)neutral=true;JSONObject f=new JSONObject();f.put("at",at);f.put("offsets",d);frames.put(f);}
      if(!neutral)throw new IOException("Keyform ต้องมี neutral 0");JSONObject c=new JSONObject();c.put("param",param);c.put("keys",frames);out.put(c);
     }clean.put("keyforms",out);
    }
    if(a.has("pairKeyform")){if(version<15)throw new IOException("Two-axis keyform requires V15");JSONObject pair=PairKeyform.clean(a.getJSONObject("pairKeyform"),allowed,count);if((values+=count*pair.getJSONArray("corners").length())>MeshLimits.offsets(version))throw new IOException("Combined keyform budget");clean.put("pairKeyform",pair);}
    ids.add(id);
   }
   result.put(clean);seen.add(kind);
  }
  if(!draft&&!seen.containsAll(Arrays.asList("body","face","eyeL","eyeR","mouth")))throw new IOException("ต้องมี body, face, eyeL, eyeR, mouth");
  JSONObject clean=new JSONObject();clean.put("version",version);clean.put("layers",result);if(version>=6)clean.put("deformers",graph);if(version>=8)clean.put("parameters",custom);String out=clean.toString();if(out.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>MAX)throw new IOException("แพ็กใหญ่เกิน 4 MB");return out;
 }
 static JSONArray cleanParameters(JSONArray input)throws Exception{
  if(input.length()>CustomParameters.MAX)throw new IOException("Too many custom parameters");
  java.util.ArrayList<CustomParameters.Definition> defs=new java.util.ArrayList<>();JSONArray out=new JSONArray();
  for(int i=0;i<input.length();i++){JSONObject a=input.getJSONObject(i);CustomParameters.Definition d=new CustomParameters.Definition(a.getString("id"),a.getString("source"),num(a,"gain",-1,1));defs.add(d);out.put(new JSONObject().put("id",d.id).put("source",d.source).put("gain",d.gain));}
  CustomParameters.validate(defs);return out;
 }
 static Set<String> parameterNames(JSONArray clean)throws Exception{
  Set<String> names=new HashSet<>(CustomParameters.BUILTIN);for(int i=0;i<clean.length();i++)names.add(clean.getJSONObject(i).getString("id"));return names;
 }
 static JSONArray cleanDeformers(JSONArray input)throws Exception{return cleanDeformers(input,CustomParameters.BUILTIN);}
 static JSONArray cleanDeformers(JSONArray input,Set<String> allowed)throws Exception{
  if(input.length()>DeformerGraph.MAX)throw new IOException("Too many deformers");
  java.util.ArrayList<DeformerGraph.Node> nodes=new java.util.ArrayList<>();JSONArray out=new JSONArray();
  for(int i=0;i<input.length();i++){JSONObject a=input.getJSONObject(i);if(!allowed.contains(a.getString("param")))throw new IOException("Unknown deformer parameter");DeformerGraph.Node n=new DeformerGraph.Node(a.getString("id"),a.optString("parent",""),a.getString("param"),num(a,"x",0,260),num(a,"y",0,330),num(a,"tx",-40,40),num(a,"ty",-40,40),num(a,"angle",-45,45),num(a,"sx",-.25,.25),num(a,"sy",-.25,.25));nodes.add(n);
   JSONObject clean=new JSONObject().put("id",n.id).put("parent",n.parent).put("param",n.param).put("x",n.x).put("y",n.y).put("tx",n.tx).put("ty",n.ty).put("angle",n.angle).put("sx",n.sx).put("sy",n.sy);
   if(a.has("warp"))clean.put("warp",warpJson(readWarp(a.getJSONObject("warp"))));out.put(clean);
  }DeformerGraph.validate(nodes);return out;
 }
 static WarpCage readWarp(JSONObject a)throws Exception{
  int size=3;if(a.has("size")){Object n=a.get("size");if(!(n instanceof Number)||!WarpCage.supported(((Number)n).intValue())||((Number)n).doubleValue()!=((Number)n).intValue())throw new IOException("Warp grid size");size=((Number)n).intValue();}
  JSONArray offsets=a.getJSONArray("offsets");if(offsets.length()!=2*size*size)throw new IOException("Warp control count");
  double[] v=new double[offsets.length()];for(int i=0;i<v.length;i++){Object o=offsets.get(i);if(!(o instanceof Number))throw new IOException("Warp offset must be numeric");v[i]=((Number)o).doubleValue();}
  return new WarpCage(num(a,"x",0,260),num(a,"y",0,330),num(a,"w",20,260),num(a,"h",20,330),size,v);
 }
 static JSONObject warpJson(WarpCage w)throws Exception{
  JSONArray a=new JSONArray();for(double v:w.offsets)a.put(v);JSONObject out=new JSONObject().put("x",w.x).put("y",w.y).put("w",w.w).put("h",w.h).put("offsets",a);if(w.size!=3)out.put("size",w.size);return out;
 }
 static IndexedMesh readIndexed(JSONObject mesh)throws Exception{
  JSONArray u=mesh.getJSONArray("uv"),idx=mesh.getJSONArray("triangles");
  if(u.length()>338||idx.length()>864)throw new IOException("Indexed mesh budget");
  float[] uv=new float[u.length()];short[] tri=new short[idx.length()];
  for(int i=0;i<uv.length;i++){Object o=u.get(i);if(!(o instanceof Number))throw new IOException("Invalid UV");double v=((Number)o).doubleValue();if(!Double.isFinite(v)||v<0||v>1)throw new IOException("Invalid UV");uv[i]=(float)v;}
  for(int i=0;i<tri.length;i++){Object o=idx.get(i);if(!(o instanceof Number))throw new IOException("Invalid index");double v=((Number)o).doubleValue();if(!Double.isFinite(v)||v<0||v>=169||v!=(int)v)throw new IOException("Invalid index");tri[i]=(short)v;}
  return new IndexedMesh(uv,tri);
 }
 static JSONObject indexedJson(IndexedMesh m)throws Exception{
  JSONArray uv=new JSONArray(),tri=new JSONArray();for(float v:m.uv)uv.put((double)v);for(short v:m.triangles)tri.put((int)v);
  return new JSONObject().put("uv",uv).put("triangles",tri);
 }
 private static double num(JSONObject a,String k,double min,double max)throws Exception{Object o=a.get(k);if(!(o instanceof Number))throw new IOException("ค่าต้องเป็นตัวเลข");double v=((Number)o).doubleValue();if(!Double.isFinite(v)||v<min||v>max)throw new IOException("ค่าตัวเลขไม่ถูกต้อง");return v;}
}
