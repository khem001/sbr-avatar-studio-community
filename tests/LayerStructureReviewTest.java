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
  System.out.println("Layer structure anchors, overlaps, depth, polarity, ambiguity and cancellation passed");
 }
}
