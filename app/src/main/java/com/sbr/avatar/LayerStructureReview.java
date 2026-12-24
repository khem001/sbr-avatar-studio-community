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
 // Actual clip target in the current Iki layer pipeline, not a guessed joint.
 private static String clipParent(String role){
  if(role.matches("(iris|pupil|highlight)_[LR]"))return "eye_"+role.substring(role.length()-1);
  if(role.equals("mouth_teeth")||role.equals("mouth_tongue"))return "mouth_inner";
  return null;
 }
 private static String requiredParent(String role){
  if(role.startsWith("hair_side_"))return "hair_front";
  if(role.startsWith("forearm_pose_")||role.startsWith("extra_body_finger_")||role.matches("extra_body_(hand|shin|foot)_[LR]"))return parent(role);
  return clipParent(role);
 }
 static int quantile(int[] hist,int n,double q){int rank=(int)Math.floor((n-1)*q),sum=0;for(int i=0;i<hist.length;i++){sum+=hist[i];if(sum>rank)return i;}throw new IllegalArgumentException("Depth histogram");}
 static JSONObject analyze(List<LayerAlphaReview.Stats> layers,byte[] depth,boolean brightNear,BooleanSupplier cancel)throws Exception{
  return analyze(layers,depth,brightNear,cancel,false);
 }
 static JSONObject analyze(List<LayerAlphaReview.Stats> layers,byte[] depth,boolean brightNear,BooleanSupplier cancel,boolean original)throws Exception{
  if(layers.size()<1||layers.size()>32)throw new IOException("Structure layer budget");
  int w=layers.get(0).w,h=layers.get(0).h,n=ImageMaskEngine.editorCount(w,h);
  if((long)n*layers.size()>(original?LayerPromptPlan.ORIGINAL_WORK_PIXELS:64_000_000L)||depth!=null&&depth.length!=n)throw new IOException("Structure pixel budget");
  Map<String,LayerAlphaReview.Stats> map=new LinkedHashMap<>();byte[] owners=depth==null?null:new byte[n];
  for(LayerAlphaReview.Stats s:layers){
   ImageMaskEngine.check(cancel);if(s.w!=w||s.h!=h||s.count()==0||map.put(s.role,s)!=null)throw new IOException("Invalid structure layer");
   if(owners!=null){int seen=0;for(int k=s.visible.nextSetBit(0);k>=0;k=s.visible.nextSetBit(k+1)){if((seen++&4095)==0)ImageMaskEngine.check(cancel);owners[k]++;}}
  }
  JSONArray nodes=new JSONArray(),edges=new JSONArray(),orders=new JSONArray(),warnings=new JSONArray(),overlaps=new JSONArray(),clips=new JSONArray();
  BitSet scratch=new BitSet(n);Map<String,Integer> counts=new HashMap<>();
  for(LayerAlphaReview.Stats layer:layers)counts.put(layer.role,layer.count());
  // Presence of the body role alone is not evidence of a visible torso.
  // Face-only and stylized artwork are valid; these are review hints.
  JSONObject bodyEvidence=new JSONObject().put("body_present",map.containsKey("body")).put("face_present",map.containsKey("face"));
  LayerAlphaReview.Stats face=map.get("face"),body=map.get("body");
  if(face!=null&&body==null)warnings.put("body_absent_face_only_or_incomplete");
  if(face!=null&&body!=null){
   int below=0,seen=0;
   for(int k=body.visible.nextSetBit(Math.min(n,face.bottom*w));k>=0;k=body.visible.nextSetBit(k+1)){
    if((seen++&4095)==0)ImageMaskEngine.check(cancel);below++;
   }
   bodyEvidence.put("body_pixels_below_face",below).put("body_visible_pixels",counts.get("body")).put("face_visible_pixels",counts.get("face"));
   if(below==0)warnings.put("body_no_pixels_below_face:review_framing");
  }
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
   nodes.put(row);String parent=parent(s.role),required=requiredParent(s.role);
   if(required!=null&&!map.containsKey(required))warnings.put("missing_attachment_parent:"+s.role+":"+required);
   String clip=clipParent(s.role);
   if(clip!=null&&map.containsKey(clip)){
    int inside=LayerAlphaReview.overlap(s,map.get(clip),scratch);
    double coverage=inside/(double)count;
    clips.put(new JSONObject().put("role",s.role).put("mask",clip).put("inside_pixels",inside).put("visible_pixels",count).put("coverage",coverage).put("basis","observed_alpha_gt_32"));
    if(inside==0)warnings.put("clip_no_overlap:"+s.role+":"+clip);
    else if(coverage<.5)warnings.put("clip_majority_outside:"+s.role+":"+clip);
    else if(coverage<.9)warnings.put("clip_partial_outside:"+s.role+":"+clip);
   }
   if(parent!=null&&map.containsKey(parent)){
    LayerAlphaReview.Stats a=map.get(parent);int overlap=LayerAlphaReview.overlap(a,s,scratch);
    double dx=Math.max(0,Math.max(a.left-s.right,s.left-a.right)),dy=Math.max(0,Math.max(a.top-s.bottom,s.top-a.bottom)),gap=Math.hypot(dx,dy);
    edges.put(new JSONObject().put("child",s.role).put("candidate_parent",parent).put("overlap_pixels",overlap).put("bounds_gap_px",gap).put("basis","role_convention_not_rig"));
    if(gap>Math.max(w,h)*.08)warnings.put("separated_attachment:"+s.role+":"+parent);
   }
  }
  for(int i=0;i<layers.size();i++)for(int j=i+1;j<layers.size();j++){
   ImageMaskEngine.check(cancel);LayerAlphaReview.Stats a=layers.get(i),b=layers.get(j);int k=LayerAlphaReview.overlap(a,b,scratch);
   if(k>0){
    int ac=counts.get(a.role),bc=counts.get(b.role);
    overlaps.put(new JSONObject().put("a",a.role).put("b",b.role).put("overlap_pixels",k).put("smaller_fraction",k/(double)Math.min(ac,bc)).put("occluded_art","unknown"));
    if(LayerAlphaReview.paired(a.role,b.role)&&k==ac&&k==bc)warnings.put("paired_identical_alpha:"+a.role+":"+b.role);
    if(LayerAlphaReview.hair(a.role)&&LayerAlphaReview.hair(b.role)&&LayerAlphaReview.nearDuplicate(a,b,k))warnings.put("hair_near_duplicate_alpha:"+a.role+":"+b.role);
   }
   if(depth==null||globalHi-globalLo<8||k==0)continue;
   int[] ar=ranges.get(a.role),br=ranges.get(b.role);if(ar==null||br==null)continue;
   String front=null,back=null;if(ar[0]-br[2]>=8){front=a.role;back=b.role;}else if(br[0]-ar[2]>=8){front=b.role;back=a.role;}
   if(front!=null)orders.put(new JSONObject().put("front_candidate",front).put("back_candidate",back).put("basis","exclusive_visible_depth_only").put("review_required",true));
  }
  if(depth!=null&&globalHi-globalLo<8)warnings.put("relative_depth_has_insufficient_spread");
  // Explicit eye roles already supported by the Iki rig. Report which
  // channels have independent source layers, and alpha evidence for
  // detail-to-iris containment. A flat eye without iris is valid but
  // independent gaze cannot be inferred from its composite pixels.
  JSONArray eyeDetails=new JSONArray();
  for(String side:new String[]{"L","R"}){
   ImageMaskEngine.check(cancel);
   LayerAlphaReview.Stats eye=map.get("eye_"+side),iris=map.get("iris_"+side);
   if(eye==null&&iris==null&&!map.containsKey("pupil_"+side)&&!map.containsKey("highlight_"+side)&&!map.containsKey("lash_"+side)&&!map.containsKey("lash_lower_"+side))continue;
   JSONArray gaze=new JSONArray(),lids=new JSONArray(),containment=new JSONArray();
   for(String name:new String[]{"iris","pupil","highlight"}){
    LayerAlphaReview.Stats part=map.get(name+"_"+side);
    if(part==null)continue;
    gaze.put(part.role);
    if(iris!=null&&part!=iris){
     int total=counts.get(part.role),inside=LayerAlphaReview.overlap(part,iris,scratch);
     containment.put(new JSONObject().put("role",part.role).put("iris",iris.role).put("visible_pixels",total).put("inside_pixels",inside).put("outside_pixels",total-inside).put("basis","observed_alpha_gt_32"));
    }
   }
   for(String name:new String[]{"lash","lash_lower"})if(map.containsKey(name+"_"+side))lids.put(name+"_"+side);
   JSONObject detail=new JSONObject().put("side",side).put("eye_plate",eye!=null).put("gaze_layers",gaze).put("lid_layers",lids).put("iris_containment",containment)
     .put("independent_gaze_evidence",eye!=null&&gaze.length()>0).put("separate_iris",iris!=null).put("visual_review","required");
   if(eye!=null&&iris!=null){
    int shared=LayerAlphaReview.overlap(eye,iris,scratch);
    detail.put("matching_eye_iris_alpha",shared==counts.get(eye.role)&&shared==counts.get(iris.role));
   }
   eyeDetails.put(detail);
  }
  return new JSONObject().put("eye_detail_evidence",eyeDetails).put("format","sbr-layer-structure/1").put("width",w).put("height",h).put("nodes",nodes).put("candidate_attachments",edges).put("overlaps",overlaps).put("clip_coverage",clips).put("body_evidence",bodyEvidence).put("depth_order_candidates",orders).put("depth",depth==null?"not_supplied":brightNear?"imported_bright_near":"imported_dark_near").put("warnings",warnings).put("visual_review","required").put("rig_applied",false);
 }
}
