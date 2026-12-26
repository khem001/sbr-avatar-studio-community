package com.sbr.avatar;
import java.io.*;
import java.util.*;
import org.json.*;

/** Legacy wire validation only. Retired Draft operations remain parseable for authenticated refusal; no Draft executor. */
final class HubDraftCommands {
 static final String CAPABILITY="sbr-avatar-creator/1";
 private static final Set<String> OPS=new HashSet<>(Arrays.asList("asset.append","asset.status","asset.release","draft.create_asset","draft.create","draft.create_image","draft.get","draft.layer","draft.mesh_inspect","draft.pose_inspect","draft.quality_inspect","draft.creator_plan","draft.patch_check","draft.preview_suite","draft.texture","draft.graph","draft.preview","draft.preview_read","draft.validate","draft.publish","draft.patch","draft.restore","draft.export"));
 static boolean allowed(String op){return OPS.contains(op);}
 private static String str(JSONObject a,String k,int n)throws Exception{return HubLocalCommands.string(a,k,n);}
 private static void keys(JSONObject a,String... k)throws Exception{HubLocalCommands.keys(a,k);}
 static long integer(JSONObject a,String k,long min,long max)throws Exception{Object o=a.get(k);if(!(o instanceof Integer)&&!(o instanceof Long))throw new IOException("Invalid integer");long n=((Number)o).longValue();if(n<min||n>max)throw new IOException("Integer range");return n;}
 private static String uuid(JSONObject a)throws Exception{String id=str(a,"project_id",36);if(!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new IOException("Project ID");return id;}
 private static String hash(JSONObject a,String k)throws Exception{String h=str(a,k,64);if(!MeshRevision.validHash(h))throw new IOException("Hash");return h;}
 private static String layerId(JSONObject a,String key)throws Exception{String id=str(a,key,40);if(!id.matches("[A-Za-z][A-Za-z0-9_-]{0,39}"))throw new IOException("Layer ID");return id;}
 static final int QUALITY_DETAILS_LIMIT=120;
 static void validateSuite(JSONArray cases)throws Exception{
  if(cases.length()<2||cases.length()>3)throw new IOException("Preview suite requires 2 or 3 poses");
  Set<String> names=new HashSet<>();for(int i=0;i<cases.length();i++){JSONObject c=cases.getJSONObject(i);HubLocalCommands.keys(c,"name","pose");String name=HubLocalCommands.string(c,"name",40);if(!name.matches("[A-Za-z][A-Za-z0-9_-]{0,39}")||!names.add(name))throw new IOException("Pose name");HubPreviewContract.validate(c.getJSONObject("pose"));}
 }
 static void validatePoses(JSONArray poses)throws Exception{
  if(poses.length()<1||poses.length()>32)throw new IOException("Pose count");for(int i=0;i<poses.length();i++)HubPreviewContract.validate(poses.getJSONObject(i));
 }
 static void validateArgs(String op,JSONObject a)throws Exception{
  switch(op){
   case "asset.append":keys(a,"sha256","total_bytes","offset","base64");hash(a,"sha256");integer(a,"total_bytes",1,HubAssetInbox.MAX_BYTES);integer(a,"offset",0,HubAssetInbox.MAX_BYTES-1);str(a,"base64",6000);return;
   case "asset.release":keys(a,"sha256");hash(a,"sha256");return;
   case "asset.status":keys(a,"sha256","total_bytes");hash(a,"sha256");integer(a,"total_bytes",1,HubAssetInbox.MAX_BYTES);return;
   case "draft.create_asset":keys(a,"sha256","name","layer_id","kind");hash(a,"sha256");str(a,"name",80);layerId(a,"layer_id");str(a,"kind",20);return;
   case "draft.create":keys(a,"model_id","base_sha256","name");String id=str(a,"model_id",220);if(!id.endsWith(".sbrmesh")||id.startsWith("builtin:")||id.contains("/")||id.contains("\\")||id.contains(".."))throw new IOException("Model ID");hash(a,"base_sha256");str(a,"name",80);return;
   case "draft.create_image":keys(a,"image_project_id","image_revision","entry","name","layer_id","kind");String image=str(a,"image_project_id",36);if(!image.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new IOException("Image project ID");integer(a,"image_revision",1,Long.MAX_VALUE);String entry=str(a,"entry",30);if(!Arrays.asList("source","original","result").contains(entry))throw new IOException("Image entry");str(a,"name",80);layerId(a,"layer_id");str(a,"kind",20);return;
   case "draft.get":keys(a,"project_id","revision","offset");integer(a,"offset",0,320);break;
   case "draft.pose_inspect":keys(a,"project_id","revision","layer_id","poses");layerId(a,"layer_id");if(a.get("poses")!=JSONObject.NULL)validatePoses(a.getJSONArray("poses"));break;
   case "draft.creator_plan":keys(a,"project_id","revision");break;
   case "draft.preview_suite":keys(a,"project_id","revision","cases","physics");validateSuite(a.getJSONArray("cases"));if(!(a.get("physics") instanceof Boolean))throw new IOException("Physics flag");break;
   case "draft.quality_inspect":keys(a,"project_id","revision","offset");integer(a,"offset",0,QUALITY_DETAILS_LIMIT);break;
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
}
