package com.sbr.avatar;
import java.util.*;
import org.json.*;
public final class MeshSelectionTest{
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  float[] p={0,0,5,0,10,0,15,0};float[] w=MeshSelection.weights(p,new int[]{0},10);check(w[0]==1&&w[1]==.5f&&w[2]==0&&w[3]==0);
  float[] multi=MeshSelection.weights(p,new int[]{0,2},0);check(Arrays.equals(multi,new float[]{1,0,1,0}));
  float[] old={39,0,0,0,0,0,0,0};float[] next=MeshSelection.translate(old,w,4,-4);check(next[0]==40&&next[1]==-4&&next[2]==2&&next[3]==-2&&next[4]==0&&old[0]==39);
  boolean rejected=false;try{MeshSelection.weights(p,new int[]{1,1},10);}catch(Exception e){rejected=true;}check(rejected);
  JSONObject model=new JSONObject(MeshPack.validate(BenchmarkFixture.model(24))).put("version",14);
  JSONObject l=model.getJSONArray("layers").getJSONObject(0);String neutral=MeshPack.validateDraft(model.toString());
  JSONArray ops=new JSONArray().put(new JSONObject().put("type","keyform.translate").put("layer_id",l.getString("id")).put("param","yaw").put("at",1).put("indices",new JSONArray().put(0).put(1)).put("radius",0).put("dx",2).put("dy",-3));
  JSONObject edited=new JSONObject(HistoricalDraftExecutor.patch(neutral,new JSONObject(),ops)).getJSONArray("layers").getJSONObject(0);
  float[] offsets=RigKeyforms.readOffsets(edited,"yaw",1);check(offsets[0]==2&&offsets[1]==-3&&offsets[2]==2&&offsets[3]==-3&&offsets[4]==0);
  check(RigKeyforms.readOffsets(edited,"yaw",0)[0]==0);check(RigKeyforms.vertexCount(l)==RigKeyforms.vertexCount(edited));
  System.out.println("Mesh selection: hard multi-select, smooth falloff, clamping, immutable input, shared Connect edit");
 }
}
