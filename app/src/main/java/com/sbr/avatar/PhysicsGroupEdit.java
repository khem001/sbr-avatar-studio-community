package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
import org.json.*;
/** Copy-on-write full-draft candidate. Shared coefficients are edited together, weights remain per layer. */
final class PhysicsGroupEdit {
 static String prepare(String raw,String selected,Set<String> locked,double stiff,double damp,double weight)throws Exception{
  PhysicsResponse.bounds(stiff,damp,weight);
  JSONObject model=new JSONObject(MeshPack.validateDraft(raw));JSONArray layers=model.getJSONArray("layers");
  JSONObject target=null;for(int i=0;i<layers.length();i++){JSONObject l=layers.getJSONObject(i);if(selected.equals(l.getString("id")))target=l;}
  if(target==null)throw new IOException("Selected layer missing");
  JSONObject old=target.optJSONObject("physics");String group=old==null?"":old.optString("group","");
  ArrayList<JSONObject> members=new ArrayList<>();
  for(int i=0;i<layers.length();i++){JSONObject l=layers.getJSONObject(i),ph=l.optJSONObject("physics");
   if(l==target||(!group.isEmpty()&&ph!=null&&group.equals(ph.optString("group")))){
    if(locked.contains(l.getString("id")))throw new IOException("Locked physics member: "+l.getString("id"));members.add(l);
   }
  }
  for(JSONObject l:members){
   JSONObject ph=l.optJSONObject("physics");if(ph==null)ph=new JSONObject().put("weight",1);
   ph.put("stiffness",stiff).put("damping",damp);if(l==target)ph.put("weight",weight);l.put("physics",ph);
  }
  return MeshPack.validateDraft(model.toString());
 }
}
