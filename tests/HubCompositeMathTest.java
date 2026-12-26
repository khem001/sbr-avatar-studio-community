package com.sbr.avatar;
import java.util.Base64;
import org.json.*;
public final class HubCompositeMathTest{
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  check(HubCompositeMath.mix(0xff123456,0xfffedcba,0)==0xff123456);
  check(HubCompositeMath.mix(0xff123456,0xfffedcba,255)==0xfffedcba);
  check(HubCompositeMath.mix(0xff000000,0xffffffff,128)==0xff808080);
  check(HubCompositeMath.mix(0xffff0000,0x000000ff,128)==0x7fff0000);
  check(HubCompositeMath.mix(0,0,128)==0);
  String png=PngLayer.PREFIX+Base64.getEncoder().encodeToString(BenchmarkFixture.png(1));HubCompositeMath.requireSameSize(png,png);
  boolean denied=false;try{HubCompositeMath.requireSameSize(png,"bad");}catch(Exception e){denied=true;}check(denied);
  String mesh=MeshPack.validate(BenchmarkFixture.model(24));JSONObject data=new JSONObject(mesh);data.put("version",14);mesh=MeshPack.validateDraft(data.toString());
  String old=new JSONObject(mesh).getJSONArray("layers").getJSONObject(0).getString("png");
  HubLocalCommands.Models models=new HubLocalCommands.Models(){
   public java.util.List<String> ids(){return java.util.Collections.emptyList();}
   public MeshImportReview inspect(String id)throws Exception{throw new java.io.IOException();}
   public String asset(String hash,java.util.function.BooleanSupplier p){return old;}
   public String composite(String a,String b,float[] xy,int feather,java.util.function.BooleanSupplier p){return b;}
  };
  JSONObject meta=new JSONObject().put("organization",new JSONObject());
  JSONArray ops=new JSONArray().put(new JSONObject().put("type","layer.replace_asset").put("layer_id","layer0").put("sha256","a".repeat(64)));
  String patched=HistoricalDraftExecutor.patch(mesh,meta,ops,models,()->true);
  check(new JSONObject(patched).getJSONArray("layers").getJSONObject(0).getString("png").equals(old));
  JSONObject layer=new JSONObject(patched).getJSONArray("layers").getJSONObject(0);
  check(layer.getString("id").equals("layer0"));
  JSONArray fill=new JSONArray().put(new JSONObject().put("type","layer.composite_asset").put("layer_id","layer0").put("sha256","a".repeat(64)).put("points",new JSONArray().put(0).put(0).put(1).put(0).put(0).put(1)).put("feather",0));
  check(HistoricalDraftExecutor.patch(mesh,meta,fill,models,()->true).equals(patched));
  JSONArray offline=new JSONArray().put(new JSONObject().put("type","layer.inpaint").put("layer_id","layer0"));
  denied=false;try{HistoricalDraftExecutor.patch(mesh,meta,offline,models,()->true);}catch(Exception e){denied=true;}check(denied);
  long now=System.currentTimeMillis()/1000;
  JSONObject request=new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id","qa-offline").put("operation","draft.patch").put("expires_at",now+120).put("args",new JSONObject().put("project_id","12345678-1234-1234-1234-123456789abc").put("revision",1).put("operations",offline));
  denied=false;try{HubLocalCommands.parse(request.toString(),now);}catch(Exception e){denied=true;}check(denied);
  System.out.println("External texture replacement, composite alpha and offline AI command rejection");
 }
}
