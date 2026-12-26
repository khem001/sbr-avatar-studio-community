package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
import org.json.*;
/** Read-only neutral-space pivot graph from a validated committed manifest. */
final class LiveRigGraph{
 static final class Node{
  final String id,parent,param;final float x,y;
  Node(String i,String p,String a,float x,float y){id=i;parent=p;param=a;this.x=x;this.y=y;}
 }
 final List<Node> nodes;
 private LiveRigGraph(List<Node> n){nodes=Collections.unmodifiableList(n);}
 static LiveRigGraph read(JSONObject model)throws Exception{
  JSONArray list=model.optJSONArray("deformers");ArrayList<Node> out=new ArrayList<>();Set<String> ids=new HashSet<>();
  if(list==null)return new LiveRigGraph(out);
  if(list.length()>64)throw new IOException("Rig graph budget");
  for(int i=0;i<list.length();i++){
   JSONObject j=list.getJSONObject(i);String id=j.getString("id"),parent=j.getString("parent"),param=j.getString("param");double x=j.getDouble("x"),y=j.getDouble("y");
   if(!id.matches("[A-Za-z][A-Za-z0-9_-]{0,39}")||ids.contains(id)||(!parent.isEmpty()&&!ids.contains(parent))||!Double.isFinite(x)||!Double.isFinite(y)||x<0||x>260||y<0||y>330)throw new IOException("Rig graph invalid");
   ids.add(id);out.add(new Node(id,parent,param,(float)x,(float)y));
  }return new LiveRigGraph(out);
 }
}
