package com.sbr.avatar;
import org.json.*;
public final class LargeRigEditingTest {
 static void ok(boolean value){if(!value)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  JSONObject layer=new JSONObject().put("id","part").put("kind","accessory").put("x",0).put("y",0).put("w",20).put("h",20).put("grid",2).put("texture_sha256","a".repeat(64));
  LargeRigEditing.offset(layer,"yaw",1,0,4,-3);
  ok(RigKeyforms.readOffsets(layer,"yaw",1)[0]==4);
  LargeRigEditing.indexed(layer,14);ok(layer.has("mesh")&&!layer.has("grid"));
  LargeRigEditing.split(layer,14,0);ok(RigKeyforms.vertexCount(layer)==10&&RigKeyforms.readOffsets(layer,"yaw",1).length==20);
  LargeRigEditing.remove(layer,14,9);ok(RigKeyforms.vertexCount(layer)==9&&RigKeyforms.readOffsets(layer,"yaw",1)[0]==4);
  LargeRigEditing.uv(layer,14,4,0.51,0.49);ok(Math.abs(MeshPrecision.mesh(layer).uv[8]-.51)<.0001);
  ok(layer.getString("texture_sha256").equals("a".repeat(64)));
  boolean rejected=false;try{LargeRigEditing.offset(layer,"yaw",0,0,1,1);}catch(Exception e){rejected=true;}ok(rejected);
  LargeMeshDrag uv=new LargeMeshDrag(MeshPrecision.mesh(layer),20,20,null);ok(uv.move(4,10.2f,10.4f));LargeRigEditing.applyCanvas(layer,14,uv,null,0);ok(Math.abs(MeshPrecision.mesh(layer).uv[9]-.52)<.0001);
  LargeMeshDrag invalid=new LargeMeshDrag(IndexedMesh.regular(2),20,20,null);ok(!invalid.move(4,0,0)&&!invalid.changed());
  LargeMeshDrag rig=new LargeMeshDrag(MeshPrecision.mesh(layer),20,20,RigKeyforms.readOffsets(layer,"yaw",1));ok(rig.move(0,200,-200));LargeRigEditing.applyCanvas(layer,14,rig,"yaw",1);ok(RigKeyforms.readOffsets(layer,"yaw",1)[0]==40&&RigKeyforms.readOffsets(layer,"yaw",1)[1]==-40);
  System.out.println("LargeRigEditingTest passed");
 }
}
