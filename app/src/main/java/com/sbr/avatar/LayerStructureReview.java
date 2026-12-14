package com.sbr.avatar;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;
/** Observed alpha structure and optional relative-depth evidence, not semantic inference. */
final class LayerStructureReview {
 private static String parent(String r){
  // Explicit digits/limb layers must not be reported as attached directly
  // to the torso; match the existing Creator hierarchy conventions.
  java.util.regex.Matcher finger=java.util.regex.Pattern.compile("^extra_body_finger_(thumb|index|middle|ring|little)(?:_([123]))?_([LR])$").matcher(r);
  if(finger.matches()){
   String segment=finger.group(2),side=finger.group(3);
   if(segment==null||segment.equals("1"))return "extra_body_hand_"+side;
   return "extra_body_finger_"+finger.group(1)+"_"+(Integer.parseInt(segment)-1)+"_"+side;
  }
  if(r.matches("extra_body_hand_[LR]"))return "arm_"+r.substring(r.length()-1);
  if(r.matches("extra_body_shin_[LR]"))return "extra_body_thigh_"+r.substring(r.length()-1);
  if(r.matches("extra_body_foot_[LR]"))return "extra_body_shin_"+r.substring(r.length()-1);
  if(r.equals("face")||r.startsWith("arm_")||r.startsWith("extra_body_"))return "body";
  if(r.startsWith("forearm_pose_"))return "arm_"+r.substring(r.length()-1);
  if(r.startsWith("iris_")||r.startsWith("lash_")||r.startsWith("lash_lower_"))return "eye_"+r.substring(r.length()-1);
  if(r.startsWith("pupil_")||r.startsWith("highlight_"))return "iris_"+r.substring(r.length()-1);
  if(r.equals("mouth_teeth")||r.equals("mouth_tongue")||r.equals("lip_lower")||r.equals("lip_upper"))return "mouth_inner";
  if(r.startsWith("hair_")||r.startsWith("eye_")||r.startsWith("brow_")||r.startsWith("blush_")||r.startsWith("mouth")||r.equals("nose")||r.startsWith("extra_ear_")||r.startsWith("extra_head_")||r.startsWith("extra_face_"))return "face";
  return null;
 }
 static int quantile(int[] hist,int n,double q){int rank=(int)Math.floor((n-1)*q),sum=0;for(int i=0;i<hist.length;i++){sum+=hist[i];if(sum>rank)return i;}throw new IllegalArgumentException("Depth histogram");}
 static JSONObject analyze(List<LayerAlphaReview.Stats> layers,byte[] depth,boolean brightNear,BooleanSupplier cancel)throws Exception{
  if(layers.size()<1||layers.size()>12)throw new IOException("Structure layer budget");
  int w=layers.get(0).w,h=layers.get(0).h,n=ImageMaskEngine.count(w,h);
  if((long)n*layers.size()>32_000_000L||depth!=null&&depth.length!=n)throw new IOException("Structure pixel budget");
  Map<String,LayerAlphaReview.Stats> map=new LinkedHashMap<>();byte[] owners=depth==null?null:new byte[n];
  for(LayerAlphaReview.Stats s:layers){
   ImageMaskEngine.check(cancel);if(s.w!=w||s.h!=h||s.count()==0||map.put(s.role,s)!=null)throw new IOException("Invalid structure layer");
   if(owners!=null){int seen=0;for(int k=s.visible.nextSetBit(0);k>=0;k=s.visible.nextSetBit(k+1)){if((seen++&4095)==0)ImageMaskEngine.check(cancel);owners[k]++;}}
  }
  JSONArray nodes=new JSONArray(),edges=new JSONArray(),orders=new JSONArray(),warnings=new JSONArray(),overlaps=new JSONArray();
  Map<String,int[]> ranges=new LinkedHashMap<>();int globalLo=255,globalHi=0;
  for(LayerAlphaReview.Stats s:layers){
   ImageMaskEngine.check(cancel);long sx=0,sy=0;int count=0,exclusive=0;int[] hist=new int[256];
   for(int k=s.visible.nextSetBit(0);k>=0;k=s.visible.nextSetBit(k+1)){
    if((count&4095)==0)ImageMaskEngine.check(cancel);sx+=k%w;sy+=k/w;count++;
    if(depth!=null&&owners[k]==1){int d=depth[k]&255;if(!brightNear)d=255-d;hist[d]++;exclusive++;globalLo=Math.min(globalLo,d);globalHi=Math.max(globalHi,d);}
   }
   double x=sx/(double)count,y=sy/(double)count,best=Double.POSITIVE_INFINITY;int anchor=-1,seen=0;
   for(int k=s.visible.nextSetBit(0);k>=0;k=s.visible.nextSetBit(k+1)){
    if((seen++&4095)==0)ImageMaskEngine.check(cancel);double dx=k%w-x,dy=k/w-y,d=dx*dx+dy*dy;if(d<best){best=d;anchor=k;}
   }
   JSONObject row=new JSONObject().put("role",s.role).put("centroid",new JSONArray().put(x).put(y)).put("visible_anchor",new JSONArray().put(anchor%w).put(anchor/w)).put("visible_pixels",count).put("bounds",new JSONArray(Arrays.asList(s.left,s.top,s.right,s.bottom)));
   if(depth!=null){
    row.put("exclusive_pixels",exclusive);
    if(exclusive>=32&&exclusive*4L>=count){int[] range={quantile(hist,exclusive,.1),quantile(hist,exclusive,.5),quantile(hist,exclusive,.9)};ranges.put(s.role,range);row.put("near_score_p10_p50_p90",new JSONArray(Arrays.asList(range[0],range[1],range[2])));}
    else row.put("near_score_p10_p50_p90",JSONObject.NULL);
   }
   nodes.put(row);String parent=parent(s.role);
   if(parent!=null&&!map.containsKey(parent)&&(s.role.startsWith("extra_body_finger_")||s.role.matches("extra_body_(hand|shin|foot)_[LR]")))warnings.put("missing_attachment_parent:"+s.role+":"+parent);
   if(parent!=null&&map.containsKey(parent)){
    LayerAlphaReview.Stats a=map.get(parent);int overlap=LayerAlphaReview.overlap(a,s);
    double dx=Math.max(0,Math.max(a.left-s.right,s.left-a.right)),dy=Math.max(0,Math.max(a.top-s.bottom,s.top-a.bottom)),gap=Math.hypot(dx,dy);
    edges.put(new JSONObject().put("child",s.role).put("candidate_parent",parent).put("overlap_pixels",overlap).put("bounds_gap_px",gap).put("basis","role_convention_not_rig"));
    if(gap>Math.max(w,h)*.08)warnings.put("separated_attachment:"+s.role+":"+parent);
   }
  }
  for(int i=0;i<layers.size();i++)for(int j=i+1;j<layers.size();j++){
   ImageMaskEngine.check(cancel);LayerAlphaReview.Stats a=layers.get(i),b=layers.get(j);int k=LayerAlphaReview.overlap(a,b);
   if(k>0)overlaps.put(new JSONObject().put("a",a.role).put("b",b.role).put("overlap_pixels",k).put("smaller_fraction",k/(double)Math.min(a.count(),b.count())).put("occluded_art","unknown"));
   if(depth==null||globalHi-globalLo<8||k==0)continue;
   int[] ar=ranges.get(a.role),br=ranges.get(b.role);if(ar==null||br==null)continue;
   String front=null,back=null;if(ar[0]-br[2]>=8){front=a.role;back=b.role;}else if(br[0]-ar[2]>=8){front=b.role;back=a.role;}
   if(front!=null)orders.put(new JSONObject().put("front_candidate",front).put("back_candidate",back).put("basis","exclusive_visible_depth_only").put("review_required",true));
  }
  if(depth!=null&&globalHi-globalLo<8)warnings.put("relative_depth_has_insufficient_spread");
  return new JSONObject().put("format","sbr-layer-structure/1").put("width",w).put("height",h).put("nodes",nodes).put("candidate_attachments",edges).put("overlaps",overlaps).put("depth_order_candidates",orders).put("depth",depth==null?"not_supplied":brightNear?"imported_bright_near":"imported_dark_near").put("warnings",warnings).put("visual_review","required").put("rig_applied",false);
 }
}
