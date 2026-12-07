package com.sbr.avatar;
import java.util.*;
import java.io.*;
import org.json.*;
public final class PhysicsGroupEditTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static JSONObject find(JSONObject m,String id)throws Exception{JSONArray a=m.getJSONArray("layers");for(int i=0;i<a.length();i++){JSONObject l=a.getJSONObject(i);if(l.getString("id").equals(id))return l;}throw new AssertionError(id);}
 public static void main(String[] args)throws Exception{
  JSONObject raw=SmartRigPlannerTest.fixture();String original=SmartRigPlanner.plan(raw.toString(),Collections.emptySet(),()->false).model.toString();
  JSONObject old=new JSONObject(original);
  JSONObject next=new JSONObject(PhysicsGroupEdit.prepare(original,"hairFront__a",Collections.emptySet(),140,18,.4));
  JSONObject a=find(next,"hairFront__a").getJSONObject("physics"),b=find(next,"hairFront__b").getJSONObject("physics");
  ok(a.getDouble("stiffness")==140&&b.getDouble("stiffness")==140&&b.getDouble("damping")==18&&a.getDouble("weight")==.4);
  ok(b.getDouble("weight")==find(old,"hairFront__b").getJSONObject("physics").getDouble("weight"));
  ok(find(next,"hairBack").getJSONObject("physics").getDouble("stiffness")==85);
  ok(find(next,"body").getString("png").equals(find(old,"body").getString("png")));
  try{PhysicsGroupEdit.prepare(original,"hairFront__a",Collections.singleton("hairFront__b"),85,9,1);throw new AssertionError();}catch(IOException expected){}
  JSONObject solo=new JSONObject(PhysicsGroupEdit.prepare(raw.toString(),"body",Collections.emptySet(),85,9,0));
  ok(find(solo,"body").getJSONObject("physics").getDouble("weight")==0&&!find(solo,"face").has("physics"));
  System.out.println("Physics group edit: atomic candidate, shared coefficients, per-layer weight, locked member rejection passed");
 }
}
