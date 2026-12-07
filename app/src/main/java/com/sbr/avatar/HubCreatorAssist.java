package com.sbr.avatar;
import java.io.IOException;
import java.util.function.BooleanSupplier;
import org.json.*;
/** Bounded, structured report for the existing local Creator scope. */
final class HubCreatorAssist {
 static double number(JSONObject o,String key,double lo,double hi)throws Exception{
  Object n=o.get(key);if(!(n instanceof Number))throw new IOException("Numeric field");double v=((Number)n).doubleValue();
  if(!Double.isFinite(v)||v<lo||v>hi)throw new IOException("Numeric range");return v;
 }
 static JSONObject quality(String mesh,int offset,BooleanSupplier permitted)throws Exception{
  ModelQualityInspector.Report r=ModelQualityInspector.inspect(mesh,permitted);
  if(offset<0||offset>r.issues.length())throw new IOException("Report offset");
  int end=Math.min(offset+12,r.issues.length());JSONArray issues=new JSONArray();
  for(int i=offset;i<end;i++){
   JSONObject q=new JSONObject(r.issues.getJSONObject(i).toString());String detail=q.getString("detail");
   if(detail.length()>1000)q.put("detail",detail.substring(0,1000)).put("detail_truncated",true);issues.put(q);
  }
  if(!permitted.getAsBoolean())throw new IOException("Creator permission");
  return new JSONObject().put("assist_contract",1).put("mesh_version",r.version).put("layers",r.layers).put("layer_limit",MeshLimits.layers(r.version))
   .put("vertices",r.vertices).put("triangles",r.triangles).put("texture_pixels",r.pixels).put("png_bytes",r.pngBytes).put("pack_bytes",r.packBytes)
   .put("keyform_scalars",r.offsets).put("masked",r.masked).put("deformers",r.deformers).put("physics_groups",r.physicsGroups).put("parameters",r.parameters)
   .put("rigged_layers",r.rigged).put("pose_layers",r.poseLayers).put("samples",r.samples).put("folded_triangle_samples",r.folds).put("compressed_triangle_samples",r.compressed)
   .put("fallback_layers",r.fallbackLayers).put("blockers",r.blockers).put("warnings",r.warnings).put("offset",offset).put("next_offset",end)
   .put("done",end==r.issues.length()).put("detail_count",r.issues.length()).put("details_omitted",r.blockers+r.warnings>r.issues.length()).put("issues",issues)
   .put("scope","structure_and_sampled_authored_keyforms_only").put("rendered",false);
 }
}
