package com.sbr.avatar;
import java.io.*;
import java.util.*;
import org.json.*;
public final class ModelQualityInspectorTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static boolean has(ModelQualityInspector.Report r,String code){for(int i=0;i<r.issues.length();i++)if(code.equals(r.issues.optJSONObject(i).optString("code")))return true;return false;}
 static ModelQualityInspector.Report inspect(JSONObject m)throws Exception{return ModelQualityInspector.inspect(m.toString(),()->true);}
 public static void main(String[] args)throws Exception{
  JSONObject raw=SmartRigPlannerTest.fixture();String before=raw.toString();
  ModelQualityInspector.Report base=inspect(raw);ok(before.equals(raw.toString())&&base.layers==10&&base.vertices==250&&base.triangles==320&&base.pixels==2560&&base.blockers==0&&base.warnings==0);
  ModelQualityInspector.Report rig=inspect(SmartRigPlanner.plan(before,Collections.emptySet(),()->false).model);ok(rig.deformers==1&&rig.physicsGroups==2&&rig.rigged==8&&rig.blockers==0);
  JSONObject incomplete=SmartRigPlannerTest.fixture();incomplete.getJSONArray("layers").remove(7);ok(has(inspect(incomplete),"MISSING_KIND"));
  JSONObject warnings=SmartRigPlannerTest.fixture();JSONArray a=warnings.getJSONArray("layers");
  a.getJSONObject(3).put("opacity",0);a.getJSONObject(5).put("mask","body");a.getJSONObject(5).put("x",0).put("y",0);
  ModelQualityInspector.Report w=inspect(warnings);ok(has(w,"ZERO_OPACITY")&&has(w,"INVISIBLE_REQUIRED_KIND")&&has(w,"MASK_MOTION_GROUP")&&has(w,"IRIS_MASK_KIND")&&has(w,"MASK_NO_NEUTRAL_OVERLAP"));
  JSONObject fold=SmartRigPlannerTest.fixture();JSONObject l=fold.getJSONArray("layers").getJSONObject(7);l.remove("grid");
  l.put("mesh",MeshPack.indexedJson(new IndexedMesh(new float[]{0,0,1,0,0,1},new short[]{0,1,2})));
  RigKeyforms.channel(l,"yaw",1,true).put(2,-12);RigKeyforms.channel(l,"pitch",1,true).put(2,-12);
  ModelQualityInspector.Report combined=inspect(fold);ok(combined.poseLayers==1&&combined.samples==9&&combined.folds>0&&has(combined,"COMBINED_POSE_GEOMETRY"));
  RigKeyforms.channel(l,"yaw",1,true).put(2,-30);
  ok(has(inspect(fold),"AUTHORED_KEY_FOLD"));
  RigKeyforms.channel(l,"roll",1,true);RigKeyforms.channel(l,"jaw",-1,true);fold.put("version",15);
  PairKeyform.setVertex(l,"smile","gazeX",1,1,0,1,1);
  ModelQualityInspector.Report fallback=inspect(fold);ok(fallback.fallbackLayers==1&&has(fallback,"POSE_SAMPLE_LIMIT")&&has(fallback,"UNREACHABLE_KEY"));
  boolean cancelled=false;try{ModelQualityInspector.inspect(before,()->false);}catch(InterruptedIOException e){cancelled=true;}ok(cancelled);
  System.out.println("Model quality report: budgets, complete/incomplete, masks, opacity, authored and combined poses, cancellation passed");
 }
}
