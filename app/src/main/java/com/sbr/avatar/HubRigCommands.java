package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
import org.json.*;
/** Explicit ChatGPT-authored rig changes using shared editor math and schema. */
final class HubRigCommands {
 static boolean allowed(String type){return Arrays.asList("mesh.indexed","mesh.refine","keyform.vertices","keyform.affine","keyform.translate","keyform.clear","mesh.uv","mesh.insert","mesh.remove_interior","keyform.lasso_translate","keyform.pair_set","keyform.pair_clear","keyform.insert").contains(type);}
 private static double num(JSONObject a,String key,double min,double max)throws Exception{Object o=a.get(key);if(!(o instanceof Number))throw new IOException("Numeric field");double x=((Number)o).doubleValue();if(!Double.isFinite(x)||x<min||x>max)throw new IOException("Numeric range");return x;}
 private static String parameter(JSONObject o)throws Exception{return HubLocalCommands.string(o,"param",40);}
 private static double endpoint(JSONObject o)throws Exception{double at=num(o,"at",-1,1);if(at==0)throw new IOException("Neutral stays zero");return at;}
 static void apply(JSONObject layer,JSONObject o,String type)throws Exception{
  switch(type){
   case "keyform.insert":{HubLocalCommands.keys(o,"type","layer_id","param","at");KeyformSheet.insert(layer,parameter(o),endpoint(o));break;}
   case "keyform.pair_clear":HubLocalCommands.keys(o,"type","layer_id");layer.remove("pairKeyform");break;
   case "keyform.pair_set":{HubLocalCommands.keys(o,"type","layer_id","a","b","x","y","vertices");String a=HubLocalCommands.string(o,"a",40),b=HubLocalCommands.string(o,"b",40);int x=PairKeyform.sign(o.get("x")),y=PairKeyform.sign(o.get("y"));JSONArray vertices=o.getJSONArray("vertices");int count=RigKeyforms.vertexCount(layer);if(vertices.length()<1||vertices.length()>count)throw new IOException("Pair vertex count");Set<Integer> seen=new HashSet<>();for(int z=0;z<vertices.length();z++){JSONObject v=vertices.getJSONObject(z);HubLocalCommands.keys(v,"index","dx","dy");int index=(int)HubDraftCommands.integer(v,"index",0,count-1);if(!seen.add(index))throw new IOException("Duplicate vertex");PairKeyform.setVertex(layer,a,b,x,y,index,num(v,"dx",-40,40),num(v,"dy",-40,40));}break;}
   case "mesh.indexed":HubLocalCommands.keys(o,"type","layer_id");RigKeyforms.indexed(layer);break;
   case "mesh.refine":{HubLocalCommands.keys(o,"type","layer_id","triangle");RigKeyforms.indexed(layer);IndexedMesh m=MeshPack.readIndexed(layer.getJSONObject("mesh"));RigKeyforms.refine(layer,MeshRefinement.split(m,(int)HubDraftCommands.integer(o,"triangle",0,m.triangles.length/3-1)));break;}
   case "mesh.insert":{HubLocalCommands.keys(o,"type","layer_id","triangle","u","v");IndexedMesh m=MeshPrecision.mesh(layer);RigKeyforms.refine(layer,MeshRefinement.insert(m,(int)HubDraftCommands.integer(o,"triangle",0,m.triangles.length/3-1),num(o,"u",0,1),num(o,"v",0,1)));break;}
   case "mesh.remove_interior":{HubLocalCommands.keys(o,"type","layer_id","index");MeshTopology.removeInterior(layer,(int)HubDraftCommands.integer(o,"index",0,RigKeyforms.vertexCount(layer)-1));break;}
   case "keyform.lasso_translate":{
    HubLocalCommands.keys(o,"type","layer_id","param","at","polygon","radius","dx","dy");String param=parameter(o);double at=endpoint(o);JSONArray polygon=o.getJSONArray("polygon");if(polygon.length()<6||polygon.length()>512||(polygon.length()&1)!=0)throw new IOException("Lasso polygon");float[] xy=new float[polygon.length()];for(int i=0;i<xy.length;i++){Object x=polygon.get(i);if(!(x instanceof Number))throw new IOException("Coordinate");double v=((Number)x).doubleValue();if(!Double.isFinite(v)||Math.abs(v)>2048)throw new IOException("Coordinate");xy[i]=(float)v;}
    float[] old=RigKeyforms.readOffsets(layer,param,at),pos=RigKeyforms.positions(layer,old);int[] seeds=MeshSelection.lasso(pos,xy);if(seeds.length==0)throw new IOException("Empty lasso selection");float[] weights=MeshSelection.weights(pos,seeds,(float)num(o,"radius",0,150));RigKeyforms.writeOffsets(layer,param,at,MeshSelection.translate(old,weights,(float)num(o,"dx",-80,80),(float)num(o,"dy",-80,80)));break;
   }
   case "mesh.uv":{HubLocalCommands.keys(o,"type","layer_id","vertices");MeshPrecision.uv(layer,o.getJSONArray("vertices"));break;}
   case "keyform.vertices":{
    HubLocalCommands.keys(o,"type","layer_id","param","at","vertices");
    String param=parameter(o);double at=endpoint(o);int count=RigKeyforms.vertexCount(layer);
    JSONArray entries=o.getJSONArray("vertices");if(entries.length()<1||entries.length()>169)throw new IOException("Vertex count");
    JSONArray offsets=RigKeyforms.channel(layer,param,at,true);Set<Integer> seen=new HashSet<>();
    for(int i=0;i<entries.length();i++){JSONObject v=entries.getJSONObject(i);HubLocalCommands.keys(v,"index","dx","dy");int index=(int)HubDraftCommands.integer(v,"index",0,count-1);if(!seen.add(index))throw new IOException("Duplicate vertex");offsets.put(2*index,num(v,"dx",-40,40));offsets.put(2*index+1,num(v,"dy",-40,40));}
    break;
   }
   case "keyform.translate":{
    HubLocalCommands.keys(o,"type","layer_id","param","at","indices","radius","dx","dy");String param=parameter(o);double at=endpoint(o);JSONArray indices=o.getJSONArray("indices");int count=RigKeyforms.vertexCount(layer);if(indices.length()<1||indices.length()>count)throw new IOException("Selection count");int[] seeds=new int[indices.length()];for(int i=0;i<seeds.length;i++){Object value=indices.get(i);if(!(value instanceof Integer)&&!(value instanceof Long))throw new IOException("Vertex index");long v=((Number)value).longValue();if(v<0||v>=count)throw new IOException("Vertex index");seeds[i]=(int)v;}
    float[] old=RigKeyforms.readOffsets(layer,param,at);float[] weights=MeshSelection.weights(RigKeyforms.positions(layer,old),seeds,(float)num(o,"radius",0,150));RigKeyforms.writeOffsets(layer,param,at,MeshSelection.translate(old,weights,(float)num(o,"dx",-80,80),(float)num(o,"dy",-80,80)));break;
   }
   case "keyform.affine":{
    HubLocalCommands.keys(o,"type","layer_id","param","at","pivot_x","pivot_y","tx","ty","angle","sx","sy");
    String param=parameter(o);double at=endpoint(o);
    double px=num(o,"pivot_x",0,260),py=num(o,"pivot_y",0,330),tx=num(o,"tx",-40,40),ty=num(o,"ty",-40,40),angle=Math.toRadians(num(o,"angle",-45,45)),sx=1+num(o,"sx",-.25,.25),sy=1+num(o,"sy",-.25,.25);
    IndexedMesh m=layer.has("mesh")?MeshPack.readIndexed(layer.getJSONObject("mesh")):IndexedMesh.regular(layer.getInt("grid"));
    float[] vertices=m.positions((float)layer.getDouble("x"),(float)layer.getDouble("y"),(float)layer.getDouble("w"),(float)layer.getDouble("h"),new float[m.uv.length]);
    double cos=Math.cos(angle),sin=Math.sin(angle);JSONArray offsets=RigKeyforms.channel(layer,param,at,true);
    for(int i=0;i<vertices.length;i+=2){double x=vertices[i],y=vertices[i+1],dx=(x-px)*sx,dy=(y-py)*sy;double a=px+dx*cos-dy*sin+tx-x,b=py+dx*sin+dy*cos+ty-y;if(!Double.isFinite(a)||!Double.isFinite(b)||Math.abs(a)>40||Math.abs(b)>40)throw new IOException("Affine exceeds keyform budget");offsets.put(i,a);offsets.put(i+1,b);}
    break;
   }
   case "keyform.clear":{
    HubLocalCommands.keys(o,"type","layer_id","param");String param=parameter(o);JSONArray channels=layer.optJSONArray("keyforms");if(channels!=null)for(int i=channels.length()-1;i>=0;i--)if(param.equals(channels.getJSONObject(i).getString("param")))channels.remove(i);break;
   }
   default:throw new IOException("Unknown rig operation");
  }
 }
}
