package com.sbr.avatar;
import java.util.*;
import org.json.*;
public final class LayerStructureReviewTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static LayerAlphaReview.Stats box(String r,int x0,int y0,int x1,int y1)throws Exception{
  var s=new LayerAlphaReview.Stats(r,32,32);for(int y=0;y<32;y++){int[] row=new int[32];if(y>=y0&&y<y1)Arrays.fill(row,x0,x1,0xff112233);s.row(y,row);}return s;
 }
 public static void main(String[] args)throws Exception{
  var face=box("face",4,4,20,20);var hair=box("hair_front",12,4,28,20);var layers=List.of(face,hair);byte[] depth=new byte[1024];
  for(int y=0;y<32;y++)for(int x=0;x<32;x++)depth[y*32+x]=(byte)(x<12?30:x>=20?220:120);
  JSONObject no=LayerStructureReview.analyze(layers,null,true,()->false);
  ok(no.getJSONArray("depth_order_candidates").length()==0&&no.getJSONArray("overlaps").getJSONObject(0).getInt("overlap_pixels")==128);
  JSONObject yes=LayerStructureReview.analyze(layers,depth,true,()->false);
  ok(yes.getJSONArray("depth_order_candidates").getJSONObject(0).getString("front_candidate").equals("hair_front"));
  ok(yes.getJSONArray("nodes").getJSONObject(0).getInt("exclusive_pixels")==128);
  ok(yes.getJSONArray("candidate_attachments").getJSONObject(0).getString("candidate_parent").equals("face"));
  ok(LayerStructureReview.analyze(layers,depth,false,()->false).getJSONArray("depth_order_candidates").getJSONObject(0).getString("front_candidate").equals("face"));
  Arrays.fill(depth,(byte)100);ok(LayerStructureReview.analyze(layers,depth,true,()->false).getJSONArray("depth_order_candidates").length()==0);
  ok(LayerStructureReview.analyze(List.of(face,box("hair_front",4,4,20,20)),depth,true,()->false).getJSONArray("nodes").getJSONObject(0).isNull("near_score_p10_p50_p90"));
  try{LayerStructureReview.analyze(layers,new byte[1],true,()->false);throw new AssertionError();}catch(java.io.IOException expected){}
  try{LayerStructureReview.analyze(layers,depth,true,()->true);throw new AssertionError();}catch(java.io.InterruptedIOException expected){}
  var rig=List.of(box("body",4,4,20,20),box("arm_L",20,10,25,22),box("extra_body_hand_L",20,20,25,25),box("extra_body_finger_index_1_L",20,24,23,28),box("extra_body_finger_index_2_L",20,27,23,31),box("extra_body_finger_middle_2_L",24,26,27,31));
  JSONObject chain=LayerStructureReview.analyze(rig,null,true,()->false);
  Map<String,String> parents=new LinkedHashMap<>();JSONArray edges=chain.getJSONArray("candidate_attachments");
  for(int i=0;i<edges.length();i++){JSONObject edge=edges.getJSONObject(i);parents.put(edge.getString("child"),edge.getString("candidate_parent"));}
  ok("arm_L".equals(parents.get("extra_body_hand_L"))&&"extra_body_hand_L".equals(parents.get("extra_body_finger_index_1_L"))&&"extra_body_finger_index_1_L".equals(parents.get("extra_body_finger_index_2_L")));
  ok(chain.getJSONArray("warnings").toString().contains("missing_attachment_parent:extra_body_finger_middle_2_L"));
  var clipLayers=List.of(box("eye_L",4,4,12,12),box("eye_R",4,4,12,12),
   box("iris_L",10,10,18,18),box("highlight_L",20,20,24,24),box("pupil_R",6,6,8,8),
   box("hair_side_L",4,1,10,4),box("forearm_pose_R",20,8,24,12));
  JSONObject clip=LayerStructureReview.analyze(clipLayers,null,true,()->false);
  String warnings=clip.getJSONArray("warnings").toString();
  ok(warnings.contains("clip_majority_outside:iris_L:eye_L")&&warnings.contains("clip_no_overlap:highlight_L:eye_L"));
  ok(warnings.contains("paired_identical_alpha:eye_L:eye_R")&&warnings.contains("missing_attachment_parent:hair_side_L:hair_front")&&warnings.contains("missing_attachment_parent:forearm_pose_R:arm_R"));
  JSONArray clips=clip.getJSONArray("clip_coverage");ok(clips.length()==3&&clips.getJSONObject(0).getInt("inside_pixels")==4&&clips.getJSONObject(2).getDouble("coverage")==1);
  JSONObject quality=LayerStructureReview.analyze(List.of(box("face",4,4,20,20),box("body",4,4,20,20),
   box("hair_front",4,4,20,20),box("hair_back",4,4,20,20),
   box("eye_L",4,4,12,12),box("iris_L",6,6,13,12)),null,true,()->false);
  String q=quality.getJSONArray("warnings").toString();
  ok(q.contains("body_no_pixels_below_face")&&q.contains("hair_near_duplicate_alpha")&&q.contains("clip_partial_outside:iris_L:eye_L"));
  ok(quality.getJSONObject("body_evidence").getInt("body_pixels_below_face")==0);
  JSONObject torso=LayerStructureReview.analyze(List.of(face,box("body",4,16,20,32)),null,true,()->false);
  ok(torso.getJSONObject("body_evidence").getInt("body_pixels_below_face")==192&&!torso.getJSONArray("warnings").toString().contains("body_no_pixels_below_face"));
  ok(no.getJSONArray("warnings").toString().contains("body_absent_face_only_or_incomplete"));
  List<LayerAlphaReview.Stats> detailed=new ArrayList<>();for(int n=0;n<32;n++)detailed.add(box("extra_body_piece_"+n,1,1,4,4));
  ok(LayerStructureReview.analyze(detailed,null,true,()->false).getJSONArray("nodes").length()==32);
  detailed.add(box("extra_body_over",1,1,4,4));
  try{LayerStructureReview.analyze(detailed,null,true,()->false);throw new AssertionError();}catch(java.io.IOException expected){}
  // Exact original-space overlap at a nonzero offset on a large canvas.
  int ow=4096,oh=4096;byte[] highDepth=new byte[ow*oh];
  List<LayerAlphaReview.Stats> high=new ArrayList<>();int[] solid=new int[20];Arrays.fill(solid,0xff112233);
  for(int k=0;k<5;k++){
   LayerAlphaReview.Stats item=new LayerAlphaReview.Stats(k==0?"face":k==1?"hair_front":"extra_body_piece_"+k,ow,oh);
   int x=k==0?3000:k==1?3010:3100+k*30;
   for(int y=3000;y<3020;y++){item.row(y,x,solid);for(int xx=x;xx<x+20;xx++)highDepth[y*ow+xx]=(byte)(k==1?220:30);}
   high.add(item);
  }
  JSONObject highReview=LayerStructureReview.analyze(high,highDepth,true,()->false,true);
  ok(highReview.getJSONArray("nodes").length()==5&&highReview.getJSONArray("depth_order_candidates").length()==1);
  ok(highReview.getJSONArray("depth_order_candidates").getJSONObject(0).getString("front_candidate").equals("hair_front"));
  try{LayerStructureReview.analyze(high,highDepth,true,()->false);throw new AssertionError();}catch(java.io.IOException expected){}
  // Real alpha measurements distinguish explicit gaze art from a flat
  // composite eye, and report potential nested-mask containment.
  JSONObject facial=LayerStructureReview.analyze(List.of(
   box("eye_L",4,4,16,16),box("iris_L",6,6,14,14),box("pupil_L",8,8,12,12),box("highlight_L",13,13,15,15),
   box("lash_L",4,4,16,6),box("eye_R",18,4,30,16)),null,true,()->false);
  JSONArray eyeDetails=facial.getJSONArray("eye_detail_evidence");
  JSONObject left=eyeDetails.getJSONObject(0),right=eyeDetails.getJSONObject(1);
  ok(left.getString("side").equals("L")&&left.getBoolean("independent_gaze_evidence")&&left.getBoolean("separate_iris"));
  ok(left.getJSONArray("gaze_layers").length()==3&&left.getJSONArray("lid_layers").length()==1&&!left.getBoolean("matching_eye_iris_alpha"));
  ok(left.getJSONArray("iris_containment").getJSONObject(0).getInt("outside_pixels")==0);
  ok(left.getJSONArray("iris_containment").getJSONObject(1).getInt("outside_pixels")==3);
  ok(!right.getBoolean("independent_gaze_evidence")&&!right.getBoolean("separate_iris"));
  JSONObject sameEye=LayerStructureReview.analyze(List.of(box("eye_L",4,4,16,16),box("iris_L",4,4,16,16)),null,true,()->false);
  ok(sameEye.getJSONArray("eye_detail_evidence").getJSONObject(0).getBoolean("matching_eye_iris_alpha"));
  System.out.println("Layer structure anchors, overlaps, expanded layer budget, depth, limb hierarchy and cancellation passed");
 }
}
