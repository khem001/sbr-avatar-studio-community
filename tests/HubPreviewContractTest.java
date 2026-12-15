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
  cache.clear();String[] hashes=new String[4];for(int i=0;i<4;i++)hashes[i]=cache.put("qa",4,BenchmarkFixture.png(i+1),100+i).getString("sha256");
  for(int i=1;i<4;i++)check(cache.read("qa",4,hashes[i],0,104).getString("sha256").equals(hashes[i]));
  denied=false;try{cache.read("qa",4,hashes[0],0,104);}catch(Exception e){denied=true;}check(denied);
  cache.put("qa",5,png,105);denied=false;try{cache.read("qa",4,hashes[3],0,105);}catch(Exception e){denied=true;}check(denied);
  // Existing legacy expiry stays fixed. Iki retries cannot extend without progress.
  HubPreviewContract.Cache iki=new HubPreviewContract.Cache(true);
  JSONObject q=iki.put("qa",4,png,100);String h=q.getString("sha256");
  iki.read("qa",4,h,0,399);
  denied=false;try{iki.read("qa",4,h,0,400);}catch(Exception e){denied=true;}check(denied);
  iki.clear();
  cache.clear();System.out.println("Pose validation, actual renderer units, revision-bound PNG chunks and expiry");
 }
}
