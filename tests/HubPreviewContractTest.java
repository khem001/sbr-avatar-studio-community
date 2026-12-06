package com.sbr.avatar;
import org.json.*;
import java.util.*;
public final class HubPreviewContractTest {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  String model=MeshPack.validate(BenchmarkFixture.model(24));
  JSONObject pose=new JSONObject().put("yaw",.5).put("pitch",-.4).put("jaw",.8);
  String code=HubPreviewContract.command(pose,model);check(code.startsWith("window.sbrCapturePose([15")&&code.contains("-10")&&code.contains("0.8"));
  boolean denied=false;try{HubPreviewContract.validate(new JSONObject().put("jaw",-1));}catch(Exception e){denied=true;}check(denied);
  denied=false;try{HubPreviewContract.command(new JSONObject().put("cp_missing",.5),model);}catch(Exception e){denied=true;}check(denied);
  HubPreviewContract.Cache cache=new HubPreviewContract.Cache();byte[] png=BenchmarkFixture.png(1);JSONObject result=cache.put("qa",4,png,100);
  check(Arrays.equals(png,Base64.getDecoder().decode(result.getString("base64"))));check(result.getInt("width")==BenchmarkFixture.SIZE&&result.getInt("height")==BenchmarkFixture.SIZE);
  denied=false;try{cache.read("qa",5,result.getString("sha256"),0,101);}catch(Exception e){denied=true;}check(denied);
  denied=false;try{cache.read("qa",4,result.getString("sha256"),0,400);}catch(Exception e){denied=true;}check(denied);
  cache.clear();System.out.println("Pose validation, actual renderer units, revision-bound PNG chunks and expiry");
 }
}
