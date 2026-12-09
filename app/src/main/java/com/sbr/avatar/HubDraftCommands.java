package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Existing RigDraftArchive + MeshPack, not a second renderer. No destructive file operations. */
final class HubDraftCommands {
 static final String CAPABILITY="sbr-avatar-creator/1";
 private static final Set<String> OPS=new HashSet<>(Arrays.asList("asset.append","asset.status","asset.release","draft.create_asset","draft.create","draft.create_image","draft.get","draft.layer","draft.mesh_inspect","draft.pose_inspect","draft.quality_inspect","draft.creator_plan","draft.patch_check","draft.preview_suite","draft.texture","draft.graph","draft.preview","draft.preview_read","draft.validate","draft.publish","draft.patch","draft.restore","draft.export"));
 private static final Set<String> LAYER_FIELDS=new HashSet<>(Arrays.asList("kind","x","y","w","h","opacity","mask","reverseMask","blend","physics","deformer","grid","mesh","keyforms"));
 static boolean allowed(String op){return OPS.contains(op);}
 private static String str(JSONObject a,String k,int n)throws Exception{return HubLocalCommands.string(a,k,n);}
 private static void keys(JSONObject a,String... k)throws Exception{HubLocalCommands.keys(a,k);}
 static long integer(JSONObject a,String k,long min,long max)throws Exception{Object o=a.get(k);if(!(o instanceof Integer)&&!(o instanceof Long))throw new IOException("Invalid integer");long n=((Number)o).longValue();if(n<min||n>max)throw new IOException("Integer range");return n;}
 private static String uuid(JSONObject a)throws Exception{String id=str(a,"project_id",36);if(!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new IOException("Project ID");return id;}
 private static String hash(JSONObject a,String k)throws Exception{String h=str(a,k,64);if(!MeshRevision.validHash(h))throw new IOException("Hash");return h;}
 private static String layerId(JSONObject a,String key)throws Exception{String id=str(a,key,40);if(!id.matches("[A-Za-z][A-Za-z0-9_-]{0,39}"))throw new IOException("Layer ID");return id;}
 static void validateArgs(String op,JSONObject a)throws Exception{
  switch(op){
   case "asset.append":keys(a,"sha256","total_bytes","offset","base64");hash(a,"sha256");integer(a,"total_bytes",1,HubAssetInbox.MAX_BYTES);integer(a,"offset",0,HubAssetInbox.MAX_BYTES-1);str(a,"base64",6000);return;
   case "asset.release":keys(a,"sha256");hash(a,"sha256");return;
   case "asset.status":keys(a,"sha256","total_bytes");hash(a,"sha256");integer(a,"total_bytes",1,HubAssetInbox.MAX_BYTES);return;
   case "draft.create_asset":keys(a,"sha256","name","layer_id","kind");hash(a,"sha256");str(a,"name",80);layerId(a,"layer_id");str(a,"kind",20);return;
   case "draft.create":keys(a,"model_id","base_sha256","name");String id=str(a,"model_id",220);if(!id.endsWith(".sbrmesh")||id.startsWith("builtin:")||id.contains("/")||id.contains("\\")||id.contains(".."))throw new IOException("Model ID");hash(a,"base_sha256");str(a,"name",80);return;
   case "draft.create_image":keys(a,"image_project_id","image_revision","entry","name","layer_id","kind");String image=str(a,"image_project_id",36);if(!image.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new IOException("Image project ID");integer(a,"image_revision",1,Long.MAX_VALUE);String entry=str(a,"entry",30);if(!Arrays.asList("source","original","result").contains(entry))throw new IOException("Image entry");str(a,"name",80);layerId(a,"layer_id");str(a,"kind",20);return;
   case "draft.get":keys(a,"project_id","revision","offset");integer(a,"offset",0,320);break;
   case "draft.pose_inspect":keys(a,"project_id","revision","layer_id","poses");layerId(a,"layer_id");if(a.get("poses")!=JSONObject.NULL)MeshPoseInspector.validatePoses(a.getJSONArray("poses"));break;
   case "draft.creator_plan":keys(a,"project_id","revision");break;
   case "draft.preview_suite":keys(a,"project_id","revision","cases","physics");HubCreatorAssist.validateSuite(a.getJSONArray("cases"));if(!(a.get("physics") instanceof Boolean))throw new IOException("Physics flag");break;
   case "draft.quality_inspect":keys(a,"project_id","revision","offset");integer(a,"offset",0,ModelQualityInspector.MAX_DETAILS);break;
   case "draft.mesh_inspect":keys(a,"project_id","revision","layer_id");layerId(a,"layer_id");break;
   case "draft.layer":keys(a,"project_id","revision","layer_id","offset");layerId(a,"layer_id");integer(a,"offset",0,MeshPack.MAX);break;
   case "draft.texture":keys(a,"project_id","revision","layer_id","offset");layerId(a,"layer_id");integer(a,"offset",0,MeshPack.MAX);break;
   case "draft.validate":keys(a,"project_id","revision");break;
   case "draft.publish":keys(a,"project_id","revision","base_sha256","name");hash(a,"base_sha256");HubPublishPolicy.name(str(a,"name",80));break;
   case "draft.preview":keys(a,"project_id","revision","pose","physics");HubPreviewContract.validate(a.getJSONObject("pose"));if(!(a.get("physics") instanceof Boolean))throw new IOException("Physics flag");break;
   case "draft.preview_read":keys(a,"project_id","revision","sha256","offset");hash(a,"sha256");integer(a,"offset",0,PngLayer.MAX_BYTES);break;
   case "draft.graph":case "draft.export":keys(a,"project_id","revision","offset");integer(a,"offset",0,MeshPack.MAX);break;
   case "draft.patch":case "draft.patch_check":keys(a,"project_id","revision","operations");JSONArray ops=a.getJSONArray("operations");if(ops.length()<1||ops.length()>16)throw new IOException("Operation count");for(int i=0;i<ops.length();i++)if("layer.inpaint".equals(ops.getJSONObject(i).optString("type")))throw new IOException("Local AI is offline-only; use external asset");break;
   case "draft.restore":keys(a,"project_id","revision","from_revision");integer(a,"from_revision",1,Long.MAX_VALUE);break;
   default:throw new IOException("Unsupported command");
  }
  uuid(a);integer(a,"revision",1,Long.MAX_VALUE);
 }
 private static CreatorProjectStore.Revision find(List<CreatorProjectStore.Revision> rows,long revision)throws IOException{for(CreatorProjectStore.Revision r:rows)if(r.number==revision)return r;throw new IOException("Revision missing");}
 private static JSONObject meta(String name)throws Exception{return new JSONObject().put("version",1).put("type","sbr-rig-draft").put("name",name).put("selected",0).put("param","jaw").put("endpoint",1).put("organization",new JSONObject());}
 private static JSONObject loadMeta(RigDraftArchive.Data data)throws Exception{JSONObject m=new JSONObject(data.meta);if(m.getInt("version")!=1||!"sbr-rig-draft".equals(m.getString("type")))throw new IOException("Draft metadata");str(m,"name",80);return m;}
 private static JSONObject receipt(CreatorProjectStore.Revision r,String mesh)throws Exception{return new JSONObject().put("project_id",r.id).put("revision",r.number).put("normalized_sha256",MeshRevision.hash(mesh));}
 private static JSONObject chunk(byte[] data,int offset)throws Exception{
  if(offset>data.length)throw new IOException("Chunk offset");
  int end=Math.min(data.length,offset+24000);
  return new JSONObject().put("offset",offset).put("next_offset",end).put("total_bytes",data.length).put("done",end==data.length).put("sha256",MeshRevision.hash(new ByteArrayInputStream(data))).put("base64",Base64.getEncoder().encodeToString(Arrays.copyOfRange(data,offset,end)));
 }
 private static int index(JSONArray list,String id)throws Exception{for(int i=0;i<list.length();i++)if(id.equals(list.getJSONObject(i).getString("id")))return i;throw new IOException("Unknown layer");}
 private static void unlocked(JSONObject m,String id)throws Exception{JSONObject org=m.optJSONObject("organization");JSONArray entry=org==null?null:org.optJSONArray(id);if(entry!=null&&entry.getBoolean(3))throw new IOException("Layer locked");}
 private static JSONObject copy(JSONObject a)throws Exception{return new JSONObject(a.toString());}
 private static float[] points(JSONObject a,String key,int min)throws Exception{JSONArray points=a.getJSONArray(key);if(points.length()<min||points.length()>256||(points.length()&1)!=0)throw new IOException("Points");float[] xy=new float[points.length()];for(int i=0;i<xy.length;i++){Object v=points.get(i);if(!(v instanceof Number)||!Double.isFinite(((Number)v).doubleValue())||((Number)v).doubleValue()<0||((Number)v).doubleValue()>2048)throw new IOException("Coordinate");xy[i]=((Number)v).floatValue();}return xy;}
 private static JSONObject newLayer(String png,String id,String kind)throws Exception{byte[] bytes=Base64.getDecoder().decode(png.substring(PngLayer.PREFIX.length()));PngLayer.inspect(bytes);long width=((bytes[16]&255L)<<24)|((bytes[17]&255L)<<16)|((bytes[18]&255L)<<8)|(bytes[19]&255L),height=((bytes[20]&255L)<<24)|((bytes[21]&255L)<<16)|((bytes[22]&255L)<<8)|(bytes[23]&255L);double scale=Math.min(260.0/width,330.0/height),ww=Math.max(1,width*scale),hh=Math.max(1,height*scale);return new JSONObject().put("id",id).put("kind",kind).put("x",(260-ww)/2).put("y",(330-hh)/2).put("w",ww).put("h",hh).put("grid",4).put("png",png);}
 private static void setFields(JSONObject layer,JSONObject fields)throws Exception{
  if(fields.length()==0)throw new IOException("Empty fields");Iterator<String> it=fields.keys();while(it.hasNext()){String k=it.next();if(!LAYER_FIELDS.contains(k))throw new IOException("Unsupported layer field");Object v=fields.get(k);if(v==JSONObject.NULL){if(Arrays.asList("kind","x","y","w","h","grid","mesh").contains(k))throw new IOException("Required field");layer.remove(k);if(k.equals("mask"))layer.remove("reverseMask");}else{if((k.equals("grid")||k.equals("mesh"))&&layer.has("pairKeyform"))throw new IOException("Use topology tools or clear pair before replacing geometry");if(k.equals("grid"))layer.remove("mesh");if(k.equals("mesh"))layer.remove("grid");layer.put(k,v);}}
 }
 static String patch(String mesh,JSONObject m,JSONArray ops)throws Exception{return patch(mesh,m,ops,null,()->false);}
 static String patch(String mesh,JSONObject m,JSONArray ops,HubLocalCommands.Models models,BooleanSupplier permitted)throws Exception{
  // Reject offline AI commands before doing any edits in this batch.
  for(int i=0;i<ops.length();i++)if("layer.inpaint".equals(ops.getJSONObject(i).optString("type")))throw new IOException("Local AI is offline-only; use an externally generated replacement asset");
  JSONObject data=new JSONObject(MeshPack.validateDraft(mesh));JSONArray list=data.getJSONArray("layers");
  for(int n=0;n<ops.length();n++){JSONObject o=ops.getJSONObject(n);String type=str(o,"type",40);
   if(models!=null)models.patchStep(type,o.optString("layer_id",""),n+1,ops.length(),false);
   switch(type){
    case "mesh.adaptive":{
     keys(o,"type","layer_id");String id=layerId(o,"layer_id");unlocked(m,id);JSONObject l=list.getJSONObject(index(list,id));
     if(models==null||!permitted.getAsBoolean()||!HubCreatorAssist.adaptiveAllowed(l,HubCreatorAssist.layers(data)))throw new IOException("Adaptive mesh ineligible or unavailable");
     int cap=RigKeyforms.vertexCount(l);IndexedMesh candidate=models.adaptive(l.getString("png"),cap,permitted);
     if(candidate.uv.length/2>cap||!permitted.getAsBoolean())throw new IOException("Adaptive vertex budget or permission");
     l.remove("grid");l.put("mesh",MeshPack.indexedJson(candidate));data.put("version",Math.max(4,data.getInt("version")));break;
    }
    case "warp.control_set":HubCreatorAssist.warp(data,m,o);break;
    case "rig.smart_setup":case "physics.group_set":{
     if(ops.length()!=1)throw new IOException("Whole-draft operation must be standalone");
     // Direct pure patch tests may omit transport; real execution must have an active grant.
     if(models!=null&&!permitted.getAsBoolean())throw new IOException("Creator permission");
     Set<String> locked=new HashSet<>();for(int i=0;i<list.length();i++){String layer=list.getJSONObject(i).getString("id");JSONObject org=m.optJSONObject("organization");JSONArray entry=org==null?null:org.optJSONArray(layer);if(entry!=null&&entry.getBoolean(3))locked.add(layer);}
     if(type.equals("rig.smart_setup")){keys(o,"type");data=SmartRigPlanner.plan(data.toString(),locked,()->models!=null&&!permitted.getAsBoolean()).model;}
     else{keys(o,"type","layer_id","stiffness","damping","weight");data=new JSONObject(PhysicsGroupEdit.prepare(data.toString(),layerId(o,"layer_id"),locked,HubCreatorAssist.number(o,"stiffness",20,180),HubCreatorAssist.number(o,"damping",4,25),HubCreatorAssist.number(o,"weight",0,2)));}
     if(models!=null&&!permitted.getAsBoolean())throw new IOException("Creator permission");list=data.getJSONArray("layers");break;
    }
    case "keyform.mirror":case "keyform.pair_mirror":{
     boolean pair=type.equals("keyform.pair_mirror");if(pair)keys(o,"type","source_layer_id","layer_id","a","b","x","y","target_x","target_y","replace");else keys(o,"type","source_layer_id","layer_id","source_param","source_at","target_param","target_at","replace");String id=layerId(o,"layer_id"),sourceId=layerId(o,"source_layer_id");unlocked(m,id);Object flag=o.get("replace");if(!(flag instanceof Boolean))throw new IOException("Replace flag");JSONObject source=list.getJSONObject(index(list,sourceId)),target=list.getJSONObject(index(list,id));
     if(pair){RigMirror.transferPair(source,target,str(o,"a",40),str(o,"b",40),PairKeyform.sign(o.get("x")),PairKeyform.sign(o.get("y")),PairKeyform.sign(o.get("target_x")),PairKeyform.sign(o.get("target_y")),(Boolean)flag);data.put("version",15);}else RigMirror.transfer(source,target,str(o,"source_param",40),RigMirror.endpoint(o,"source_at"),str(o,"target_param",40),RigMirror.endpoint(o,"target_at"),(Boolean)flag);break;
    }
    case "layer.set":{keys(o,"type","layer_id","fields");String id=layerId(o,"layer_id");unlocked(m,id);setFields(list.getJSONObject(index(list,id)),o.getJSONObject("fields"));break;}
    case "layer.polygon":{keys(o,"type","layer_id","new_id","kind","points","invert","feather");String id=layerId(o,"layer_id"),newId=layerId(o,"new_id");unlocked(m,id);if(models==null||!permitted.getAsBoolean())throw new IOException("Pixel permission");JSONArray points=o.getJSONArray("points");if(points.length()<6||points.length()>256||(points.length()&1)!=0)throw new IOException("Polygon points");float[] xy=new float[points.length()];for(int i=0;i<xy.length;i++){Object v=points.get(i);if(!(v instanceof Number)||!Double.isFinite(((Number)v).doubleValue())||((Number)v).doubleValue()<0||((Number)v).doubleValue()>2048)throw new IOException("Polygon coordinate");xy[i]=((Number)v).floatValue();}Object inv=o.get("invert");if(!(inv instanceof Boolean))throw new IOException("Invert boolean");JSONObject src=list.getJSONObject(index(list,id));String png=models.mask(src.getString("png"),xy,(Boolean)inv,(int)integer(o,"feather",0,16),permitted);JSONObject layer=new JSONObject().put("id",newId).put("kind",str(o,"kind",20)).put("x",src.get("x")).put("y",src.get("y")).put("w",src.get("w")).put("h",src.get("h")).put("grid",4).put("png",png);list.put(layer);break;}
    case "layer.add_asset":{keys(o,"type","sha256","new_id","kind");if(models==null||!permitted.getAsBoolean())throw new IOException("Asset permission");list.put(newLayer(models.asset(hash(o,"sha256"),permitted),layerId(o,"new_id"),str(o,"kind",20)));break;}
    case "layer.brush":{keys(o,"type","layer_id","points","radius","restore_layer_id");String id=layerId(o,"layer_id");unlocked(m,id);if(models==null||!permitted.getAsBoolean())throw new IOException("Brush permission");JSONObject layer=list.getJSONObject(index(list,id));Object restore=o.get("restore_layer_id");String original=null;if(restore!=JSONObject.NULL){String sourceId=layerId(o,"restore_layer_id");if(sourceId.equals(id))throw new IOException("Restore source");original=list.getJSONObject(index(list,sourceId)).getString("png");}layer.put("png",models.brush(layer.getString("png"),original,points(o,"points",2),(int)integer(o,"radius",1,128),permitted));break;}
    case "layer.replace_asset":{
     keys(o,"type","layer_id","sha256");String id=layerId(o,"layer_id");unlocked(m,id);
     if(models==null||!permitted.getAsBoolean())throw new IOException("Asset permission");
     JSONObject layer=list.getJSONObject(index(list,id));String replacement=models.asset(hash(o,"sha256"),permitted);
     HubCompositeMath.requireSameSize(layer.getString("png"),replacement);layer.put("png",replacement);break;
    }
    case "layer.composite_asset":{
     keys(o,"type","layer_id","sha256","points","feather");String id=layerId(o,"layer_id");unlocked(m,id);
     if(models==null||!permitted.getAsBoolean())throw new IOException("Asset permission");
     JSONObject layer=list.getJSONObject(index(list,id));String replacement=models.asset(hash(o,"sha256"),permitted);
     HubCompositeMath.requireSameSize(layer.getString("png"),replacement);
     layer.put("png",models.composite(layer.getString("png"),replacement,points(o,"points",6),(int)integer(o,"feather",0,16),permitted));break;
    }
    case "layer.copy":{keys(o,"type","layer_id","new_id");String id=layerId(o,"layer_id"),newId=layerId(o,"new_id");unlocked(m,id);JSONObject src=copy(list.getJSONObject(index(list,id)));src.put("id",newId);list.put(src);break;}
    case "layer.move":{keys(o,"type","layer_id","index");String id=layerId(o,"layer_id");unlocked(m,id);int old=index(list,id),to=(int)integer(o,"index",0,list.length()-1);JSONObject item=list.getJSONObject(old);ArrayList<JSONObject> items=new ArrayList<>();for(int i=0;i<list.length();i++)if(i!=old)items.add(list.getJSONObject(i));items.add(to,item);list=new JSONArray(items);data.put("layers",list);break;}
    case "layer.remove":{keys(o,"type","layer_id");String id=layerId(o,"layer_id");unlocked(m,id);list.remove(index(list,id));JSONObject org=m.optJSONObject("organization");if(org!=null)org.remove(id);break;}
    case "parameter.set":case "deformer.set":{keys(o,"type","value");String key=type.equals("parameter.set")?"parameters":"deformers";JSONObject value=o.getJSONObject("value");String id=str(value,"id",40);JSONArray all=data.optJSONArray(key);if(all==null)all=new JSONArray();boolean found=false;for(int i=0;i<all.length();i++)if(id.equals(all.getJSONObject(i).getString("id"))){all.put(i,value);found=true;break;}if(!found)all.put(value);data.put(key,all);break;}
    case "parameter.remove":case "deformer.remove":{keys(o,"type","id");String key=type.equals("parameter.remove")?"parameters":"deformers",id=str(o,"id",40);JSONArray all=data.optJSONArray(key);if(all==null)throw new IOException("Missing ID");int i=index(all,id);all.remove(i);break;}
    case "layer.organization":{keys(o,"type","layer_id","name","group","hidden","locked");String id=layerId(o,"layer_id");index(list,id);Object hidden=o.get("hidden"),locked=o.get("locked");if(!(hidden instanceof Boolean)||!(locked instanceof Boolean))throw new IOException("Boolean");LayerOrganization org=new LayerOrganization(o.getString("name"),o.getString("group"),(Boolean)hidden,(Boolean)locked);JSONObject all=m.optJSONObject("organization");if(all==null){all=new JSONObject();m.put("organization",all);}all.put(id,new JSONArray().put(org.name).put(org.group).put(org.hidden).put(org.locked));break;}
    default:if(!HubRigCommands.allowed(type))throw new IOException("Unsupported edit");String layerId=layerId(o,"layer_id");unlocked(m,layerId);HubRigCommands.apply(list.getJSONObject(index(list,layerId)),o,type);if(type.startsWith("mesh."))data.put("version",Math.max(4,data.getInt("version")));if(type.equals("keyform.pair_set"))data.put("version",15);break;
   }
   if(models!=null)models.patchStep(type,o.optString("layer_id",""),n+1,ops.length(),true);
  }
  m.put("selected",0);m.put("param","jaw");m.put("endpoint",1);
  return MeshPack.validateDraft(data.toString());
 }
 private static JSONObject persist(CreatorProjectStore rigs,String id,long expected,JSONObject m,String mesh,HubLocalCommands.Request request,String fingerprint,BooleanSupplier permitted)throws Exception{
  m.put("connect_request",request.id).put("connect_fingerprint",fingerprint);
  if(!permitted.getAsBoolean()||System.currentTimeMillis()/1000>=request.expires)throw new IOException("Permission or expiry");
  CreatorProjectStore.Revision saved=rigs.saveExpected(id,expected,file->{RigDraftArchive.save(file,m.toString(),mesh);if(!permitted.getAsBoolean()||System.currentTimeMillis()/1000>=request.expires)throw new InterruptedIOException("Permission or expiry");});
  return receipt(saved,mesh);
 }
 static JSONObject execute(HubLocalCommands.Request r,CreatorProjectStore rigs,HubLocalCommands.Models models,String installation,BooleanSupplier permitted)throws Exception{
  JSONObject a=r.args;String op=r.op;
  if(!permitted.getAsBoolean()||installation.isEmpty())throw new IOException("Creator permission");
  if(op.equals("asset.append")||op.equals("asset.status")||op.equals("asset.release"))return models.assetTransfer(op,a,permitted);
  String id=(op.equals("draft.create")||op.equals("draft.create_image")||op.equals("draft.create_asset"))?UUID.nameUUIDFromBytes((installation+"\n"+r.id).getBytes(StandardCharsets.UTF_8)).toString():uuid(a);
  List<CreatorProjectStore.Revision> rows=rigs.revisions(id);
  String fp=MeshRevision.hash(installation+"\n"+op+"\n"+a.toString());
  boolean write=op.equals("draft.create")||op.equals("draft.create_image")||op.equals("draft.create_asset")||op.equals("draft.patch")||op.equals("draft.restore");
  if(write&&!rows.isEmpty()){
   RigDraftArchive.Data latest=RigDraftArchive.load(rows.get(0).file);JSONObject lm=loadMeta(latest);
   if(r.id.equals(lm.optString("connect_request"))){if(!fp.equals(lm.optString("connect_fingerprint")))throw new IOException("Request ID reused");return receipt(rows.get(0),latest.mesh);}
  }
  if(op.equals("draft.create_image")||op.equals("draft.create_asset")){
   if(!rows.isEmpty())throw new IOException("Project exists");
   String png=op.equals("draft.create_asset")?models.asset(hash(a,"sha256"),permitted):models.image(str(a,"image_project_id",36),integer(a,"image_revision",1,Long.MAX_VALUE),str(a,"entry",30),permitted);
   JSONObject layer=newLayer(png,layerId(a,"layer_id"),str(a,"kind",20));
   String clean=MeshPack.validateDraft(new JSONObject().put("version",14).put("layers",new JSONArray().put(layer)).toString());
   return persist(rigs,id,0,meta(str(a,"name",80)),clean,r,fp,permitted);
  }
  if(op.equals("draft.create")){
   if(!rows.isEmpty())throw new IOException("Project exists");
   String modelId=str(a,"model_id",220);if(!models.ids().contains(modelId))throw new IOException("Model missing");String raw=models.mesh(modelId);if(!hash(a,"base_sha256").equals(MeshRevision.hash(raw)))throw new IOException("Base hash conflict");
   JSONObject model=new JSONObject(raw);if(model.getInt("version")<2)throw new IOException("V1 requires conversion");model.put("version",Math.max(14,model.getInt("version")));
   return persist(rigs,id,0,meta(str(a,"name",80)),MeshPack.validateDraft(model.toString()),r,fp,permitted);
  }
  long revision=integer(a,"revision",1,Long.MAX_VALUE);CreatorProjectStore.Revision row=find(rows,revision);RigDraftArchive.Data archive=RigDraftArchive.load(row.file);
  JSONObject m=loadMeta(archive);String mesh=MeshPack.validateDraft(archive.mesh);JSONObject model=new JSONObject(mesh);JSONArray list=model.getJSONArray("layers");
  switch(op){
   case "draft.get":{
    int offset=(int)integer(a,"offset",0,320);if(offset>list.length())throw new IOException("Offset");JSONArray out=new JSONArray();int end=Math.min(list.length(),offset+24);JSONObject org=m.optJSONObject("organization");
    for(int i=offset;i<end;i++){JSONObject layer=list.getJSONObject(i),v=new JSONObject().put("id",layer.getString("id")).put("kind",layer.getString("kind")).put("index",i);for(String k:Arrays.asList("x","y","w","h","opacity","mask","blend","grid","deformer","physics"))if(layer.has(k))v.put(k,layer.get(k));if(org!=null&&org.has(layer.getString("id")))v.put("organization",org.get(layer.getString("id")));out.put(v);}
    return receipt(row,mesh).put("name",m.getString("name")).put("mesh_version",model.getInt("version")).put("layer_count",list.length()).put("next_offset",end).put("layers",out);
   }
   case "draft.creator_plan":return HubCreatorAssist.plan(mesh,m,permitted).put("project_id",id).put("revision",revision).put("normalized_sha256",MeshRevision.hash(mesh));
   case "draft.preview_suite":return HubCreatorAssist.suite(models,id,revision,mesh,a.getJSONArray("cases"),a.getBoolean("physics"),permitted);
   case "draft.patch_check":{
    if(rows.get(0).number!=revision)throw new IOException("Revision conflict");String candidate=patch(mesh,new JSONObject(m.toString()),a.getJSONArray("operations"),models,permitted);
    if(!permitted.getAsBoolean())throw new IOException("Creator permission");return HubCreatorAssist.quality(candidate,0,permitted).put("project_id",id).put("revision",revision).put("base_sha256",MeshRevision.hash(mesh)).put("candidate_sha256",MeshRevision.hash(candidate)).put("persisted",false);
   }
   case "draft.quality_inspect":return HubCreatorAssist.quality(mesh,(int)integer(a,"offset",0,ModelQualityInspector.MAX_DETAILS),permitted).put("project_id",id).put("revision",revision).put("normalized_sha256",MeshRevision.hash(mesh));
   case "draft.pose_inspect":return MeshPoseInspector.inspect(list.getJSONObject(index(list,layerId(a,"layer_id"))),model.optJSONArray("parameters"),a.isNull("poses")?null:a.getJSONArray("poses"),permitted).put("project_id",id).put("revision",revision).put("layer_id",layerId(a,"layer_id"));
   case "draft.mesh_inspect":return MeshPrecision.inspect(list.getJSONObject(index(list,layerId(a,"layer_id")))).put("project_id",id).put("revision",revision).put("layer_id",layerId(a,"layer_id"));
   case "draft.layer":case "draft.texture":{
    JSONObject layer=copy(list.getJSONObject(index(list,layerId(a,"layer_id"))));String png=layer.getString("png");layer.remove("png");byte[] bytes=op.equals("draft.texture")?Base64.getDecoder().decode(png.substring(PngLayer.PREFIX.length())):layer.toString().getBytes(StandardCharsets.UTF_8);
    return chunk(bytes,(int)integer(a,"offset",0,MeshPack.MAX)).put("project_id",id).put("revision",revision).put("layer_id",layerId(a,"layer_id"));
   }
   case "draft.validate":return HubPublishPolicy.inspect(id,revision,mesh);
   case "draft.publish":{
    String expected=hash(a,"base_sha256");String title=HubPublishPolicy.name(str(a,"name",80));
    return rigs.withLatest(id,revision,current->{String clean=MeshPack.validate(RigDraftArchive.load(current.file).mesh);if(!expected.equals(MeshRevision.hash(clean)))throw new IOException("Publication hash conflict");if(!permitted.getAsBoolean())throw new IOException("Creator permission");return models.publish(id,revision,clean,title,permitted);});
   }
   case "draft.preview":return models.preview(id,revision,MeshPack.validate(mesh),a.getJSONObject("pose"),a.getBoolean("physics"),permitted);
   case "draft.preview_read":return models.previewRead(id,revision,hash(a,"sha256"),(int)integer(a,"offset",0,PngLayer.MAX_BYTES),permitted);
   case "draft.graph":{JSONObject graph=new JSONObject().put("version",model.getInt("version")).put("parameters",model.has("parameters")?model.getJSONArray("parameters"):new JSONArray()).put("deformers",model.has("deformers")?model.getJSONArray("deformers"):new JSONArray());return chunk(graph.toString().getBytes(StandardCharsets.UTF_8),(int)integer(a,"offset",0,MeshPack.MAX)).put("project_id",id).put("revision",revision);}
   case "draft.export":return chunk(MeshPack.validate(mesh).getBytes(StandardCharsets.UTF_8),(int)integer(a,"offset",0,MeshPack.MAX)).put("project_id",id).put("revision",revision);
   case "draft.patch":
    if(rows.get(0).number!=revision)throw new IOException("Revision conflict");String patched=patch(mesh,m,a.getJSONArray("operations"),models,permitted);return persist(rigs,id,revision,m,patched,r,fp,permitted);
   case "draft.restore":
    if(rows.get(0).number!=revision)throw new IOException("Revision conflict");RigDraftArchive.Data old=RigDraftArchive.load(find(rows,integer(a,"from_revision",1,Long.MAX_VALUE)).file);return persist(rigs,id,revision,loadMeta(old),MeshPack.validateDraft(old.mesh),r,fp,permitted);
   default:throw new IOException("Unsupported command");
  }
 }
}
