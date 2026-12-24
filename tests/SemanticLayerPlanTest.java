package com.sbr.avatar;
import java.io.*;
import java.util.Arrays;
import org.json.*;
import java.nio.charset.StandardCharsets;
public class SemanticLayerPlanTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static void rect(byte[] a,int w,int x,int y,int ww,int hh,int k){for(int j=y;j<y+hh;j++)for(int i=x;i<x+ww;i++)a[j*w+i]=(byte)k;}
 public static void main(String[] args)throws Exception{
  int w=100,h=140;byte[] map=new byte[w*h];String hash="a".repeat(64);
  rect(map,w,15,5,70,30,3);rect(map,w,20,30,60,55,2);
  rect(map,w,25,40,15,10,4);rect(map,w,60,40,15,10,5);
  rect(map,w,43,65,14,9,9);rect(map,w,35,85,30,20,1);rect(map,w,15,105,70,30,10);
  LayerPromptPlan plan=SemanticLayerPlan.create(map,w,h,hash,null,true,true,()->false);
  ok(plan.layers.size()==7&&plan.layers.get(2).role.equals("eye_R")&&plan.layers.get(5).role.equals("hair_front")&&plan.layers.get(6).role.equals("extra_body_clothes"));
  ok(plan.layers.get(0).xy[1]>85&&plan.sourceHash.equals(hash));
  // Positive support stays inside the original solid semantic component;
  // broad hair and clothes have additional separated prompts.
  for(int index:new int[]{0,5,6}){
   LayerPromptPlan.Layer layer=plan.layers.get(index);int cls=index==0?1:index==5?3:10,positives=0;
   for(int j=0;j<layer.tags.length;j++)if(layer.tags[j]==1){
    int x=(int)layer.xy[j*2],y=(int)layer.xy[j*2+1];positives++;
    for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++)ok(map[(y+dy)*w+x+dx]==cls);
   }
   ok(positives>=1&&positives<=3);if(index!=0)ok(positives>=2);
  }
  ok(SemanticLayerPlan.create(map,w,h,hash,null,false,false,()->false).layers.size()==6);
  for(int i=0;i<SemanticLayerPlan.PALETTE.length;i++)ok(SemanticLayerPlan.label(0xff000000|SemanticLayerPlan.PALETTE[i])==i);
  try{SemanticLayerPlan.label(0xff123456);throw new AssertionError();}catch(IOException expected){}
  try{SemanticLayerPlan.label(0x00ff0000);throw new AssertionError();}catch(IOException expected){}
  // Disconnected fragments must not pull the face or eye prompt off its object.
  byte[] noisy=map.clone();rect(noisy,w,1,1,8,8,4);
  LayerPromptPlan clean=SemanticLayerPlan.create(noisy,w,h,hash,null,true,true,()->false);
  ok(clean.layers.get(2).xy[0]>=25&&clean.layers.get(2).xy[0]<40);
  byte[] ambiguous=map.clone();rect(ambiguous,w,1,1,15,10,4);
  try{SemanticLayerPlan.create(ambiguous,w,h,hash,null,true,true,()->false);throw new AssertionError();}catch(IOException expected){}
  // A detached side island of exposed skin must not replace the torso.
  byte[] lateral=map.clone();rect(lateral,w,0,87,6,50,1);
  LayerPromptPlan centered=SemanticLayerPlan.create(lateral,w,h,hash,null,true,true,()->false);
  ok(centered.layers.get(0).xy[0]>=35&&centered.layers.get(0).xy[0]<65);
  // Head-supported crown wins even against a larger distant class-3
  // island. Narrow lateral islands are proposed separately; never rear.
  byte[] locks=map.clone();
  rect(locks,w,5,25,8,48,3);rect(locks,w,87,25,8,48,3);
  rect(locks,w,0,90,100,48,3); // distant island would win largest-only
  // Preserve an observed torso in the large lower component.
  rect(locks,w,35,85,30,20,1);rect(locks,w,15,105,70,30,10);
  LayerPromptPlan hairPlan=SemanticLayerPlan.create(locks,w,h,hash,null,true,true,()->false);
  LayerPromptPlan.Layer crown=hairPlan.layers.stream().filter(q->q.role.equals("hair_front")).findFirst().orElseThrow();
  LayerPromptPlan.Layer lockR=hairPlan.layers.stream().filter(q->q.role.equals("hair_side_R")).findFirst().orElseThrow();
  LayerPromptPlan.Layer lockL=hairPlan.layers.stream().filter(q->q.role.equals("hair_side_L")).findFirst().orElseThrow();
  ok(crown.xy[1]<35&&lockR.xy[0]<15&&lockL.xy[0]>85);
  ok(hairPlan.layers.stream().noneMatch(q->q.role.equals("hair_back")));
  for(LayerPromptPlan.Layer target:java.util.List.of(crown,lockR,lockL))for(LayerPromptPlan.Layer other:java.util.List.of(crown,lockR,lockL))if(target!=other)
   for(int j=0;j<other.tags.length;j++)if(other.tags[j]==1){
    boolean found=false;for(int k=0;k<target.tags.length;k++)if(target.tags[k]==0&&target.xy[k*2]==other.xy[j*2]&&target.xy[k*2+1]==other.xy[j*2+1])found=true;
    ok(found);
   }
  LayerPromptPlan reversed=SemanticLayerPlan.create(locks,w,h,hash,null,false,true,()->false);
  ok(reversed.layers.stream().filter(q->q.role.equals("hair_side_L")).findFirst().orElseThrow().xy[0]<15);
  // Joining the lock to the crown removes independent component evidence.
  byte[] joined=locks.clone();rect(joined,w,13,25,3,3,3);
  ok(SemanticLayerPlan.create(joined,w,h,hash,null,true,true,()->false).layers.stream().noneMatch(q->q.role.equals("hair_side_R")));
  // A hair class with no upper-head support must not become front hair.
  byte[] distant=map.clone();rect(distant,w,15,5,70,25,0);rect(distant,w,15,30,5,5,0);rect(distant,w,80,30,5,5,0);rect(distant,w,0,90,10,48,3);
  ok(SemanticLayerPlan.create(distant,w,h,hash,null,true,true,()->false).layers.stream().noneMatch(q->q.role.startsWith("hair_")));
  // Imported semantic regions and separately observed arms combine only
  // for the same source, matching face, and two supported arm positives.
  byte[] arms=map.clone();rect(arms,w,5,87,12,46,10);
  JSONObject observed=new JSONObject(plan.boundJson(hash,null,null));
  JSONArray observedLayers=observed.getJSONArray("layers");
  observedLayers.put(new JSONObject().put("role","arm_R").put("points",new JSONArray().put(new JSONArray().put(10).put(95).put(1)).put(new JSONArray().put(10).put(120).put(1))));
  LayerPromptPlan guide=LayerPromptPlan.read(new ByteArrayInputStream(observed.toString().getBytes(StandardCharsets.UTF_8)),w,h);
  LayerPromptPlan hybrid=SemanticLayerPlan.mergeObservedArms(plan,guide,arms,()->false);
  ok(hybrid.layers.size()==8&&hybrid.layers.get(7).role.equals("arm_R"));
  ok(hybrid.layers.get(0).tags.length==plan.layers.get(0).tags.length+2);
  ok(SemanticLayerPlan.mergeObservedArms(plan,guide,map,()->false)==plan);
  JSONObject mismatch=new JSONObject(observed.toString());mismatch.put("source_sha256","b".repeat(64));
  LayerPromptPlan wrong=LayerPromptPlan.read(new ByteArrayInputStream(mismatch.toString().getBytes(StandardCharsets.UTF_8)),w,h);
  try{SemanticLayerPlan.mergeObservedArms(plan,wrong,arms,()->false);throw new AssertionError();}catch(IOException expected){}
  JSONObject swapped=new JSONObject(observed.toString());JSONArray swap=swapped.getJSONArray("layers");
  swap.getJSONObject(2).put("role","eye_L");swap.getJSONObject(3).put("role","eye_R");
  LayerPromptPlan opposite=LayerPromptPlan.read(new ByteArrayInputStream(swapped.toString().getBytes(StandardCharsets.UTF_8)),w,h);
  ok(SemanticLayerPlan.mergeObservedArms(plan,opposite,arms,()->false)==plan);
  try{SemanticLayerPlan.mergeObservedArms(plan,guide,arms,()->true);throw new AssertionError();}catch(InterruptedIOException expected){}
  // Optional facial palette classes: actual connected, interior
  // evidence at plausible positions, without claiming hidden pixels.
  byte[] detailed=map.clone();
  rect(detailed,w,27,34,11,5,6);rect(detailed,w,62,34,11,5,7);rect(detailed,w,47,53,6,8,8);
  LayerPromptPlan features=SemanticLayerPlan.create(detailed,w,h,hash,null,true,true,()->false);
  ok(features.layers.size()==10);
  ok(SemanticLayerPlan.pixelBudget(false)==32_000_000L&&SemanticLayerPlan.pixelBudget(true)==64_000_000L);
  // Same supported semantic classes, larger canvas: the standard envelope
  // admits fewer roles, the explicit high profile keeps the full detail plan.
  int bigW=1800,bigH=2000;byte[] big=new byte[bigW*bigH];
  for(int y=0;y<bigH;y++)for(int x=0;x<bigW;x++)big[y*bigW+x]=detailed[(y*h/bigH)*w+x*w/bigW];
  LayerPromptPlan standard=SemanticLayerPlan.create(big,bigW,bigH,hash,null,true,true,true,false,()->false);
  LayerPromptPlan high=SemanticLayerPlan.create(big,bigW,bigH,hash,null,true,true,true,true,()->false);
  ok(standard.layers.size()==8&&high.layers.size()==10&&high.needsHighResources()&&!standard.needsHighResources());
  java.util.Map<String,LayerPromptPlan.Layer> named=new java.util.HashMap<>();
  for(LayerPromptPlan.Layer l:features.layers)named.put(l.role,l);
  ok(named.get("brow_R").xy[0]<40&&named.get("brow_L").xy[0]>60&&named.get("nose").xy[1]>50);
  for(String role:new String[]{"brow_R","brow_L","nose"}){
   LayerPromptPlan.Layer l=named.get(role);int cls=role.equals("nose")?8:role.equals("brow_R")?6:7,x=(int)l.xy[0],y=(int)l.xy[1];
   for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++)ok(detailed[(y+dy)*w+x+dx]==cls);
  }
  ok(named.get("eye_R").tags.length==plan.layers.get(2).tags.length+3);
  ok(SemanticLayerPlan.create(detailed,w,h,hash,null,true,true,false,()->false).layers.size()==7);
  byte[] flipped=detailed.clone();
  for(int i=0;i<flipped.length;i++){if(flipped[i]==4)flipped[i]=5;else if(flipped[i]==5)flipped[i]=4;else if(flipped[i]==6)flipped[i]=7;else if(flipped[i]==7)flipped[i]=6;}
  LayerPromptPlan flippedPlan=SemanticLayerPlan.create(flipped,w,h,hash,null,true,true,()->false);
  ok(flippedPlan.layers.stream().anyMatch(l->l.role.equals("brow_R")&&l.xy[0]<40));
  byte[] misplaced=map.clone();rect(misplaced,w,25,110,10,6,6);rect(misplaced,w,65,110,10,6,7);rect(misplaced,w,47,110,6,8,8);
  ok(SemanticLayerPlan.create(misplaced,w,h,hash,null,true,true,()->false).layers.size()==7);
  byte[] ambiguousBrow=detailed.clone();rect(ambiguousBrow,w,2,2,11,5,6);
  ok(SemanticLayerPlan.create(ambiguousBrow,w,h,hash,null,true,true,()->false).layers.stream().noneMatch(l->l.role.equals("brow_R")));
  byte[] hybridFeatures=detailed.clone();rect(hybridFeatures,w,5,87,12,46,10);
  ok(SemanticLayerPlan.mergeObservedArms(features,guide,hybridFeatures,()->false).layers.size()==11);
  float[] rgb=new float[3*SemanticLayerPlan.N];
  SemanticLayerPlan.rgb(rgb,0,0xffffffff);SemanticLayerPlan.rgb(rgb,1,0x00000000);
  ok(Math.abs(rgb[0]-(1-.485f)/.229f)<.00001&&rgb[0]==rgb[1]);
  int[] raw=new int[SemanticLayerPlan.N];
  for(int y=0;y<SemanticLayerPlan.SIDE;y++)for(int x=0;x<SemanticLayerPlan.SIDE;x++)raw[y*SemanticLayerPlan.SIDE+x]=(x<384?4:5)+(y<384?0:4);
  ok(java.util.Arrays.equals(SemanticLayerPlan.resizeLabels(raw,2,2,()->false),new byte[]{4,5,8,9}));
  raw[0]=12;try{SemanticLayerPlan.resizeLabels(raw,2,2,()->false);throw new AssertionError();}catch(IOException expected){}
  raw[0]=0;try{SemanticLayerPlan.resizeLabels(raw,2,2,()->true);throw new AssertionError();}catch(InterruptedIOException expected){}
  SemanticLayerPlan.Cache cache=new SemanticLayerPlan.Cache();long ticket=cache.ticket();
  ok(cache.put(ticket,hash,"pin",w,h,detailed));
  byte[] copy=cache.get(ticket,hash,"pin",w,h);ok(copy!=null);copy[0]=99;
  ok(cache.get(ticket,hash,"pin",w,h)[0]!=99);
  ok(cache.get(ticket,hash,"other",w,h)==null&&cache.get(ticket,"other","pin",w,h)==null&&cache.get(ticket,hash,"pin",h,w)==null);
  cache.clear();ok(cache.get(ticket,hash,"pin",w,h)==null&&!cache.put(ticket,hash,"pin",w,h,detailed));
  JSONObject report=new JSONObject().put("format","sbr-layer-review/1").put("source_sha256",hash).put("background_sha256",JSONObject.NULL).put("bundle_sha256","b".repeat(64)).put("paired_overlap",new JSONArray());
  JSONArray rows=new JSONArray();
  for(LayerPromptPlan.Layer l:plan.layers)rows.put(new JSONObject().put("role",l.role).put("sha256",hash).put("positive_missing",l.role.equals("eye_R")?1:0).put("negative_retained",0).put("visible_pixels",100).put("warnings",new JSONArray()));
  report.put("layers",rows);
  LayerPromptPlan repair=SemanticLayerPlan.repairProposal(plan,report,map,"eye_R",()->false);
  ok(repair.parentHash.equals("b".repeat(64))&&repair.layers.get(2).tags.length>plan.layers.get(2).tags.length);
  for(int j=0;j<plan.layers.size();j++)if(j!=2)ok(java.util.Arrays.equals(plan.layers.get(j).xy,repair.layers.get(j).xy));
  JSONObject after=new JSONObject(report.toString()).put("parent_bundle_sha256","b".repeat(64)).put("generated",1);
  SemanticLayerPlan.reviewRow(after,"eye_R").put("positive_missing",0);
  ok(SemanticLayerPlan.repairImproves(report,after,"eye_R"));
  SemanticLayerPlan.reviewRow(after,"body").put("sha256","c".repeat(64));ok(!SemanticLayerPlan.repairImproves(report,after,"eye_R"));
  // The opposite eye is a legitimate negative, not the target class.
  JSONObject oppositeFailure=new JSONObject(report.toString());
  JSONObject failedEye=SemanticLayerPlan.reviewRow(oppositeFailure,"eye_R");
  LayerPromptPlan.Layer originalEye=plan.layers.get(2);
  ok(originalEye.tags[1]==0&&map[(int)originalEye.xy[3]*w+(int)originalEye.xy[2]]==5);
  failedEye.put("positive_missing",0).put("negative_retained",1).put("prompt_count",originalEye.tags.length).put("failed_prompt_indices",new JSONArray().put(1));
  LayerPromptPlan oppositeRepair=SemanticLayerPlan.repairProposal(plan,oppositeFailure,map,"eye_R",()->false);
  LayerPromptPlan.Layer oppositeEye=oppositeRepair.layers.get(2);
  ok(oppositeEye.tags.length==originalEye.tags.length+1&&oppositeEye.tags[originalEye.tags.length]==0);
  ok(map[(int)oppositeEye.xy[originalEye.xy.length+1]*w+(int)oppositeEye.xy[originalEye.xy.length]]==5);
  // Role convention and semantic class numbering can both be reversed.
  LayerPromptPlan flippedSide=SemanticLayerPlan.create(flipped,w,h,hash,null,false,true,()->false);
  LayerPromptPlan.Layer flippedEye=flippedSide.layers.get(2);
  ok(flippedEye.role.equals("eye_L"));
  JSONObject flipReport=new JSONObject(oppositeFailure.toString());
  JSONObject flipRow=SemanticLayerPlan.reviewRow(flipReport,"eye_R");
  flipRow.put("role","eye_L").put("prompt_count",flippedEye.tags.length);
  // Rename the other eye too, to keep the report unique.
  flipReport.getJSONArray("layers").getJSONObject(3).put("role","eye_R");
  LayerPromptPlan flipRepair=SemanticLayerPlan.repairProposal(flippedSide,flipReport,flipped,"eye_L",()->false);
  LayerPromptPlan.Layer newFlip=flipRepair.layers.get(2);
  ok(newFlip.tags[newFlip.tags.length-1]==0&&flipped[(int)newFlip.xy[newFlip.xy.length-1]*w+(int)newFlip.xy[newFlip.xy.length-2]]==4);
  byte[] ambiguousBilateral=map.clone();
  ambiguousBilateral[(int)originalEye.xy[3]*w+(int)originalEye.xy[2]]=4;
  try{SemanticLayerPlan.repairProposal(plan,oppositeFailure,ambiguousBilateral,"eye_R",()->false);throw new AssertionError("Same-class bilateral ambiguity");}catch(IOException expected){}
  // A successful prompt repair must not expose previously contained iris.
  JSONObject clipBefore=new JSONObject(report.toString()).put("structure",new JSONObject().put("clip_coverage",new JSONArray().put(new JSONObject().put("role","iris_R").put("mask","eye_R").put("inside_pixels",100).put("visible_pixels",100))));
  JSONObject clipAfter=new JSONObject(clipBefore.toString()).put("parent_bundle_sha256","b".repeat(64)).put("generated",1);
  SemanticLayerPlan.reviewRow(clipAfter,"eye_R").put("positive_missing",0);
  ok(SemanticLayerPlan.repairImproves(clipBefore,clipAfter,"eye_R"));
  JSONObject clipRow=clipAfter.getJSONObject("structure").getJSONArray("clip_coverage").getJSONObject(0);
  clipRow.put("inside_pixels",99);ok(!SemanticLayerPlan.repairImproves(clipBefore,clipAfter,"eye_R"));
  clipRow.put("inside_pixels",100).put("visible_pixels",101);ok(!SemanticLayerPlan.repairImproves(clipBefore,clipAfter,"eye_R"));
  clipAfter.remove("structure");ok(!SemanticLayerPlan.repairImproves(clipBefore,clipAfter,"eye_R"));
  map[0]=99;try{SemanticLayerPlan.create(map,w,h,hash,null,true,true,()->false);throw new AssertionError();}catch(IOException expected){}map[0]=0;
  rect(map,w,25,40,15,10,2);try{SemanticLayerPlan.create(map,w,h,hash,null,true,true,()->false);throw new AssertionError();}catch(IOException expected){}
  // Same detailed map in a 2400x3360 original canvas. Preserve source
  // class membership of every mapped prompt and the original /2 identity.
  int ow=2400,oh=3360;byte[] original=new byte[ow*oh];
  for(int y=0;y<oh;y++)for(int x=0;x<ow;x++)original[y*ow+x]=detailed[(y/24)*w+x/24];
  LayerPromptPlan full=SemanticLayerPlan.create(original,ow,oh,hash,null,true,true,true,true,()->false);
  ok(full.originalPixels()&&full.width==ow&&full.height==oh&&full.layers.size()==10&&full.sourceHash.equals(hash));
  ok(full.pixels()>LayerPromptPlan.MAX_PIXELS&&full.pixels()<=LayerPromptPlan.ORIGINAL_WORK_PIXELS);
  for(LayerPromptPlan.Layer layer:full.layers){
   LayerPromptPlan.Layer old=features.layers.stream().filter(l->l.role.equals(layer.role)).findFirst().orElseThrow();
   int cls=detailed[(int)old.xy[1]*w+(int)old.xy[0]]&255;
   for(int i=0;i<layer.tags.length;i++)if(layer.tags[i]==1){
    int x=(int)layer.xy[i*2],y=(int)layer.xy[i*2+1];
    ok(x>=0&&x<ow&&y>=0&&y<oh&&(original[y*ow+x]&255)==cls);
   }
  }
  try{SemanticLayerPlan.create(original,ow,oh,hash,null,true,true,true,false,()->false);throw new AssertionError("Missing high-tier gate");}catch(IOException expected){}
  try{SemanticLayerPlan.create(original,ow,oh,hash,null,true,true,true,true,()->true);throw new AssertionError("Cancellation");}catch(InterruptedIOException expected){}
  // Build an independent observed arm proposal at the original canvas.
  // Use the same visible facial anchors and two points within a new
  // solid clothing island; reject it if the source evidence disappears.
  JSONObject highObserved=new JSONObject(full.boundJson(hash,null,null));
  highObserved.getJSONArray("layers").put(new JSONObject().put("role","arm_R").put("points",new JSONArray().put(new JSONArray().put(240).put(2280).put(1)).put(new JSONArray().put(240).put(2880).put(1))));
  LayerPromptPlan highGuide=LayerPromptPlan.read(new ByteArrayInputStream(highObserved.toString().getBytes(StandardCharsets.UTF_8)),ow,oh,true);
  ok(SemanticLayerPlan.mergeObservedArms(full,highGuide,original,true,()->false)==full);
  rect(original,ow,120,2088,288,1104,10);
  LayerPromptPlan fused=SemanticLayerPlan.mergeObservedArms(full,highGuide,original,true,()->false);
  ok(fused.layers.size()==11&&fused.layers.get(10).role.equals("arm_R")&&fused.originalPixels());
  try{SemanticLayerPlan.mergeObservedArms(full,highGuide,original,false,()->false);throw new AssertionError("Missing high gate");}catch(IOException expected){}
  // Warn only the actual failed positive at original resolution.
  JSONObject highReport=new JSONObject(report.toString()).put("width",ow).put("height",oh);
  JSONArray highRows=new JSONArray();
  LayerPromptPlan.Layer eye=null;
  for(LayerPromptPlan.Layer role:full.layers){
   boolean target=role.role.equals("eye_R");if(target)eye=role;
   highRows.put(new JSONObject().put("role",role.role).put("sha256",hash).put("frame",new JSONArray().put(10).put(20).put(100).put(100))
    .put("positive_missing",target?1:0).put("negative_retained",0).put("visible_pixels",1000).put("warnings",new JSONArray())
    .put("prompt_count",role.tags.length).put("failed_prompt_indices",target?new JSONArray().put(0):new JSONArray()));
  }
  highReport.put("layers",highRows);ok(eye!=null&&eye.tags[0]==1);
  LayerPromptPlan fixed=SemanticLayerPlan.repairProposal(full,highReport,original,"eye_R",()->false);
  LayerPromptPlan.Layer fixedEye=fixed.layers.stream().filter(q->q.role.equals("eye_R")).findFirst().orElseThrow();
  ok(fixed.originalPixels()&&fixed.parentHash.equals("b".repeat(64))&&fixedEye.tags.length==eye.tags.length+1);
  int px=(int)fixedEye.xy[eye.xy.length],py=(int)fixedEye.xy[eye.xy.length+1];
  ok(fixedEye.tags[eye.tags.length]==1&&original[py*ow+px]==original[(int)eye.xy[1]*ow+(int)eye.xy[0]]);
  for(int j=0;j<full.layers.size();j++)if(!full.layers.get(j).role.equals("eye_R"))ok(Arrays.equals(full.layers.get(j).xy,fixed.layers.get(j).xy));
  JSONObject better=new JSONObject(highReport.toString()).put("parent_bundle_sha256","b".repeat(64)).put("generated",1);
  JSONObject betterEye=SemanticLayerPlan.reviewRow(better,"eye_R");
  betterEye.put("positive_missing",0).put("prompt_count",fixedEye.tags.length).put("failed_prompt_indices",new JSONArray());
  ok(SemanticLayerPlan.repairImproves(highReport,better,"eye_R"));
  SemanticLayerPlan.reviewRow(better,"body").put("frame",new JSONArray().put(11).put(20).put(100).put(100));
  ok(!SemanticLayerPlan.repairImproves(highReport,better,"eye_R"));
  SemanticLayerPlan.reviewRow(better,"body").put("frame",SemanticLayerPlan.reviewRow(highReport,"body").getJSONArray("frame"));
  betterEye.put("negative_retained",1).put("failed_prompt_indices",new JSONArray().put(1));
  ok(!SemanticLayerPlan.repairImproves(highReport,better,"eye_R"));
  SemanticLayerPlan.reviewRow(highReport,"eye_R").remove("failed_prompt_indices");
  SemanticLayerPlan.reviewRow(highReport,"eye_R").remove("prompt_count");
  try{SemanticLayerPlan.repairProposal(full,highReport,original,"eye_R",()->false);throw new AssertionError("Missing exact evidence");}catch(IOException expected){}
  // The same opposite-eye negative is repairable in original coordinates.
  JSONObject hiNegative=new JSONObject(highReport.toString());
  SemanticLayerPlan.reviewRow(hiNegative,"eye_R").put("positive_missing",0).put("negative_retained",1).put("prompt_count",eye.tags.length).put("failed_prompt_indices",new JSONArray().put(1));
  LayerPromptPlan hiOpposite=SemanticLayerPlan.repairProposal(full,hiNegative,original,"eye_R",()->false);
  LayerPromptPlan.Layer hiEye=hiOpposite.layers.stream().filter(q->q.role.equals("eye_R")).findFirst().orElseThrow();
  ok(hiEye.tags.length==eye.tags.length+1&&hiEye.tags[eye.tags.length]==0);
  ok(original[(int)hiEye.xy[eye.xy.length+1]*ow+(int)hiEye.xy[eye.xy.length]]==original[(int)eye.xy[3]*ow+(int)eye.xy[2]]);
  byte[] projected=SemanticLayerPlan.resizeLabels(raw,4096,8,true,()->false);
  ok(projected.length==4096*8&&projected[0]==4&&projected[4095]==5&&projected[7*4096]==8);
  ok(cache.put(cache.ticket(),hash,"pin",4096,8,projected));
  ok(java.util.Arrays.equals(cache.get(cache.ticket(),hash,"pin",4096,8),projected));
  try{SemanticLayerPlan.resizeLabels(raw,4096,8,()->false);throw new AssertionError("Legacy limit");}catch(IOException expected){}
  System.out.println("Semantic palette, supported points, optional clothing/hair, source binding and refusal passed");
 }
}
