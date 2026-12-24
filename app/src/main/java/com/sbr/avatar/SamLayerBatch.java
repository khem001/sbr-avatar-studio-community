package com.sbr.avatar;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Local batch and selective revision. Prior snapshot is immutable until the caller adopts a complete replacement. */
final class SamLayerBatch{
 static final class Snapshot{
  final File bundle;final LayerPromptPlan plan;final Bitmap source;final byte[] background;
  final Map<String,File> files;final Map<String,String> hashes;
  final Map<String,int[]> frames;
  final String report,reportJson,bundleHash;
  Snapshot(File bundle,LayerPromptPlan plan,Bitmap source,byte[] bg,Map<String,File> files,Map<String,String> hashes,Map<String,int[]> frames,String report,String json,String bundleHash){
   this.bundle=bundle;this.plan=plan;this.source=source;this.background=bg;this.files=Collections.unmodifiableMap(new LinkedHashMap<>(files));this.hashes=Collections.unmodifiableMap(new LinkedHashMap<>(hashes));this.frames=Collections.unmodifiableMap(new LinkedHashMap<>(frames));this.report=report;reportJson=json;this.bundleHash=bundleHash;
  }
  void discard(){bundle.delete();for(File f:files.values())f.delete();}
 }
 private static final class EyeEdit{
  final String eye,iris,backing;final int[] frame;final int count;
  final Map<String,int[]> art=new LinkedHashMap<>();final Map<String,Integer> points=new LinkedHashMap<>();final int basePoint;
  EyeEdit(String eye,int[] frame,LayerAlphaReview.EyeSplit split){
   this.eye=eye;iris="iris_"+eye.substring(4);this.frame=frame.clone();count=split.pixels;basePoint=split.whitePoint;backing="inferred_flat_observed_color";
   art.put(eye,split.plate);art.put(iris,split.iris);points.put(iris,split.irisPoint);
  }
  EyeEdit(String iris,int[] frame,LayerAlphaReview.IrisDetail detail){
   this.iris=iris;String side=iris.substring(5);eye="eye_"+side;this.frame=frame.clone();count=detail.pixels;basePoint=detail.basePoint;backing="inferred_flat_observed_color";
   art.put(iris,detail.plate);
   if(detail.pupil!=null){art.put("pupil_"+side,detail.pupil);points.put("pupil_"+side,detail.pupilPoint);}
   if(detail.highlight!=null){art.put("highlight_"+side,detail.highlight);points.put("highlight_"+side,detail.highlightPoint);}
  }
  EyeEdit(String eye,int[] frame,LayerAlphaReview.LidSplit split){
   this.eye=eye;String side=eye.substring(4);iris="iris_"+side;this.frame=frame.clone();count=split.pixels;basePoint=split.basePoint;backing="source_partition";
   art.put(eye,split.plate);
   if(split.upper!=null){art.put("lash_"+side,split.upper);points.put("lash_"+side,split.upperPoint);}
   if(split.lower!=null){art.put("lash_lower_"+side,split.lower);points.put("lash_lower_"+side,split.lowerPoint);}
  }
  boolean owns(String role){return art.containsKey(role);}
  int[] pixels(String role){return art.get(role);}
 }
 static Snapshot splitEye(Context context,Snapshot prior,String role,SamEmbeddingCache cache,File work,BooleanSupplier cancel,SamMaskInference.Progress progress)throws Exception{
  return splitEye(context,prior,role,cache,work,cancel,progress,false);
 }
 static Snapshot splitEye(Context context,Snapshot prior,String role,SamEmbeddingCache cache,File work,BooleanSupplier cancel,SamMaskInference.Progress progress,boolean lids)throws Exception{
  synchronized(LayerBatchCheckpoint.LOCK){
   if(!role.matches("eye_[LR]"))throw new IOException("Eye role required");
   String side=role.substring(4);
   for(String name:new String[]{"iris","pupil","highlight"})if(prior.files.containsKey(name+"_"+side))throw new IOException("Eye already has separate gaze art");
   JSONObject report=new JSONObject(prior.reportJson),row=SemanticLayerPlan.reviewRow(report,role);
   if(lids&&(prior.files.containsKey("lash_"+side)||prior.files.containsKey("lash_lower_"+side)))throw new IOException("Eye already has separate lid art");
   JSONObject previous=row.optJSONObject("eye_split");
   boolean partition=!lids&&previous!=null&&"source_partition".equals(previous.optString("backing"))&&previous.optBoolean("neutral_exact",false)&&role.equals(previous.optString("eye"))&&!row.has("reconstruction")&&!row.optBoolean("recovered",true);
   File input=prior.files.get(role);
   if(input==null||!input.isFile()||input.length()>prior.plan.pngBytes()||(!sourceRepairEligible(row)&&!partition)||!prior.hashes.get(role).equals(row.getString("sha256"))||
     !prior.hashes.get(role).equals(MeshRevision.hash(new FileInputStream(input))))throw new IOException("Eye source evidence unavailable");
   int[] frame=LayerAlphaReview.checkedFrame(prior.plan.width,prior.plan.height,prior.frames.get(role));
   int fw=frame[2],fh=frame[3];
   if(fw>1024||fh>1024)throw new IOException("Eye split requires a compact source frame (use framed layers)");
   prior.plan.inspectPng(Files.readAllBytes(input.toPath()));
   Bitmap bitmap=BitmapFactory.decodeFile(input.getPath());
   int[] pixels=new int[fw*fh];
   try{
    if(bitmap==null||bitmap.getWidth()!=fw||bitmap.getHeight()!=fh)throw new IOException("Eye frame mismatch");
    bitmap.getPixels(pixels,0,fw,0,0,fw,fh);
    int[] sourceRow=new int[fw];
    for(int y=0;y<fh;y++){
     ImageMaskEngine.check(cancel);prior.source.getPixels(sourceRow,0,fw,frame[0],frame[1]+y,fw,1);
     for(int x=0;x<fw;x++)if((pixels[y*fw+x]>>>24)==255&&pixels[y*fw+x]!=sourceRow[x])throw new IOException("Opaque eye pixels differ from source");
    }
   }finally{if(bitmap!=null)bitmap.recycle();}
   EyeEdit edit=lids?new EyeEdit(role,frame,LayerAlphaReview.splitLidInk(pixels,fw,fh,cancel)):new EyeEdit(role,frame,LayerAlphaReview.splitFlatEye(pixels,fw,fh,cancel));
   return commitEyeEdit(context,prior,report,edit,cache,work,cancel,progress);
  }
 }
 static Snapshot splitIris(Context context,Snapshot prior,String role,SamEmbeddingCache cache,File work,BooleanSupplier cancel,SamMaskInference.Progress progress)throws Exception{
  synchronized(LayerBatchCheckpoint.LOCK){
   if(!role.matches("iris_[LR]"))throw new IOException("Iris role required");
   String side=role.substring(5);
   if(!prior.files.containsKey("eye_"+side)||prior.files.containsKey("pupil_"+side)||prior.files.containsKey("highlight_"+side))throw new IOException("Iris detail requires an eye and no existing detail roles");
   JSONObject report=new JSONObject(prior.reportJson),row=SemanticLayerPlan.reviewRow(report,role);
   JSONObject split=row.optJSONObject("eye_split");
   // An already derived iris is eligible only if its original-pixel
   // provenance is intact; the opaque source comparison below is decisive.
   boolean previousSplit=split!=null&&split.optBoolean("neutral_exact",false)&&role.equals(split.optString("iris"))&&!row.has("reconstruction")&&!row.optBoolean("recovered",true);
   File input=prior.files.get(role);
   if(input==null||!input.isFile()||input.length()>prior.plan.pngBytes()||(!sourceRepairEligible(row)&&!previousSplit)||!prior.hashes.get(role).equals(row.getString("sha256"))||
     !prior.hashes.get(role).equals(MeshRevision.hash(new FileInputStream(input))))throw new IOException("Iris source evidence unavailable");
   int[] frame=LayerAlphaReview.checkedFrame(prior.plan.width,prior.plan.height,prior.frames.get(role));
   int fw=frame[2],fh=frame[3];
   if(fw>1024||fh>1024)throw new IOException("Iris split requires compact source frame");
   prior.plan.inspectPng(Files.readAllBytes(input.toPath()));
   Bitmap bitmap=BitmapFactory.decodeFile(input.getPath());int[] pixels=new int[fw*fh];
   try{
    if(bitmap==null||bitmap.getWidth()!=fw||bitmap.getHeight()!=fh)throw new IOException("Iris frame mismatch");
    bitmap.getPixels(pixels,0,fw,0,0,fw,fh);
    int[] sourceRow=new int[fw];
    for(int y=0;y<fh;y++){
     ImageMaskEngine.check(cancel);prior.source.getPixels(sourceRow,0,fw,frame[0],frame[1]+y,fw,1);
     for(int x=0;x<fw;x++)if((pixels[y*fw+x]>>>24)==255&&pixels[y*fw+x]!=sourceRow[x])throw new IOException("Iris pixels differ from source");
    }
   }finally{if(bitmap!=null)bitmap.recycle();}
   EyeEdit edit=new EyeEdit(role,frame,LayerAlphaReview.splitFlatIris(pixels,fw,fh,cancel));
   return commitEyeEdit(context,prior,report,edit,cache,work,cancel,progress);
  }
 }
 private static Snapshot commitEyeEdit(Context context,Snapshot prior,JSONObject report,EyeEdit edit,SamEmbeddingCache cache,File work,BooleanSupplier cancel,SamMaskInference.Progress progress)throws Exception{
   String image=report.getString("source_sha256"),bg=report.isNull("background_sha256")?null:report.getString("background_sha256");
   JSONObject json=new JSONObject(prior.plan.boundJson(image,bg,prior.plan.parentHash)).put("parent_bundle_sha256",prior.bundleHash);
   int[] frame=edit.frame;int fw=frame[2];
   for(Map.Entry<String,Integer> entry:edit.points.entrySet()){
    JSONArray points=new JSONArray();
    for(int index:new int[]{entry.getValue(),edit.basePoint})points.put(new JSONArray().put(frame[0]+index%fw).put(frame[1]+index/fw).put(index==entry.getValue()?1:0));
    json.getJSONArray("layers").put(new JSONObject().put("role",entry.getKey()).put("points",points));
   }
   LayerPromptPlan plan=LayerPromptPlan.read(new ByteArrayInputStream(json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),prior.plan.width,prior.plan.height,prior.plan.originalPixels());
   return runLocked(context,prior.source,prior.background,plan,cache,work,prior,null,null,false,cancel,progress,edit);
 }
 private static boolean samePrompt(LayerPromptPlan.Layer a,LayerPromptPlan.Layer b){return Arrays.equals(a.xy,b.xy)&&Arrays.equals(a.tags,b.tags);}
 static Snapshot run(Context context,Bitmap source,byte[] background,LayerPromptPlan plan,SamEmbeddingCache cache,File work,Snapshot prior,BooleanSupplier cancel,SamMaskInference.Progress progress)throws Exception{
  synchronized(LayerBatchCheckpoint.LOCK){return runLocked(context,source,background,plan,cache,work,prior,null,null,false,cancel,progress);}
 }
 static Snapshot acceptHidden(Context context,Snapshot prior,HiddenLayerRepair.Candidate replacement,SamEmbeddingCache cache,File work,BooleanSupplier cancel,SamMaskInference.Progress progress)throws Exception{
  if(!prior.bundleHash.equals(replacement.parent)||!prior.files.containsKey(replacement.role)||!prior.files.containsKey(replacement.occluder))throw new IOException("Stale reconstruction");
  JSONObject old=new JSONObject(prior.reportJson);String image=old.getString("source_sha256"),bg=old.isNull("background_sha256")?null:old.getString("background_sha256");
  JSONObject json=new JSONObject(prior.plan.boundJson(image,bg,prior.plan.parentHash)).put("parent_bundle_sha256",prior.bundleHash);
  LayerPromptPlan plan=LayerPromptPlan.read(new ByteArrayInputStream(json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),prior.plan.width,prior.plan.height,prior.plan.originalPixels());
  synchronized(LayerBatchCheckpoint.LOCK){return runLocked(context,prior.source,prior.background,plan,cache,work,prior,replacement,null,false,cancel,progress);}
 }
 // The report is bound to the current layer hash. Older reports lacking
 // provenance, recovered art and reconstructed art are not eligible.
 private static boolean sourceRepairEligible(JSONObject row){
  JSONObject color=row.optJSONObject("source_color");
  return color!=null&&color.has("inferred_or_recovered")&&!color.optBoolean("inferred_or_recovered",true)&&!row.has("reconstruction")&&!row.optBoolean("recovered",true);
 }
 static boolean edgeRepairEligible(JSONObject row){return sourceRepairEligible(row)&&row.optInt("soft_alpha_pixels",0)>0;}
 static boolean colorRepairEligible(JSONObject row){
  JSONArray warnings=row.optJSONArray("warnings");
  if(!sourceRepairEligible(row)||warnings==null)return false;
  for(int j=0;j<warnings.length();j++)if("source_color_changed:review".equals(warnings.optString(j)))return true;
  return false;
 }
 static Snapshot restoreColor(Context context,Snapshot prior,String role,boolean edge,SamEmbeddingCache cache,File work,BooleanSupplier cancel,SamMaskInference.Progress progress)throws Exception{
  if(edge&&prior.background==null)throw new IOException("Edge repair requires bound foreground mask");
  JSONObject old=new JSONObject(prior.reportJson);JSONArray rows=old.getJSONArray("layers");
  boolean eligible=false;
  for(int j=0;j<rows.length();j++){
   JSONObject row=rows.getJSONObject(j);
   if(role.equals(row.getString("role"))&&row.getString("sha256").equals(prior.hashes.get(role)))eligible=edge?edgeRepairEligible(row):colorRepairEligible(row);
  }
  if(!eligible)throw new IOException("No eligible source-color repair");
  String image=old.getString("source_sha256"),bg=old.isNull("background_sha256")?null:old.getString("background_sha256");
  JSONObject json=new JSONObject(prior.plan.boundJson(image,bg,prior.plan.parentHash)).put("parent_bundle_sha256",prior.bundleHash);
  LayerPromptPlan plan=LayerPromptPlan.read(new ByteArrayInputStream(json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),prior.plan.width,prior.plan.height,prior.plan.originalPixels());
  synchronized(LayerBatchCheckpoint.LOCK){return runLocked(context,prior.source,prior.background,plan,cache,work,prior,null,role,edge,cancel,progress);}
 }
 private static int restoreColorPng(Bitmap source,File original,File out,int[] frame,int maxBytes,BooleanSupplier cancel)throws Exception{
  Bitmap old=BitmapFactory.decodeFile(original.getPath()),candidate=null,decoded=null;
  try{
   LayerAlphaReview.checkedFrame(source.getWidth(),source.getHeight(),frame);
   int w=frame[2],h=frame[3];
   if(old==null||old.getWidth()!=w||old.getHeight()!=h)throw new IOException("Color repair frame");
   candidate=old.copy(Bitmap.Config.ARGB_8888,true);
   if(candidate==null)throw new IOException("Color repair bitmap");
   int[] src=new int[w],row=new int[w];int changed=0;
   for(int y=0;y<h;y++){
    ImageMaskEngine.check(cancel);source.getPixels(src,0,w,frame[0],frame[1]+y,w,1);old.getPixels(row,0,w,0,y,w,1);
    changed+=LayerAlphaReview.restoreSourceRow(src,row);candidate.setPixels(row,0,w,0,y,w,1);
   }
   if(changed==0)throw new IOException("No fully opaque source-color changes");
   try(FileOutputStream stream=new FileOutputStream(out)){if(!candidate.compress(Bitmap.CompressFormat.PNG,100,stream))throw new IOException("Color PNG encoding");stream.getFD().sync();}
   candidate.recycle();candidate=null;
   if(out.length()>maxBytes)throw new IOException("Color PNG budget");
   decoded=BitmapFactory.decodeFile(out.getPath());
   if(decoded==null||decoded.getWidth()!=w||decoded.getHeight()!=h)throw new IOException("Color PNG decode");
   int[] actual=new int[w];
   for(int y=0;y<h;y++){
    ImageMaskEngine.check(cancel);source.getPixels(src,0,w,frame[0],frame[1]+y,w,1);old.getPixels(row,0,w,0,y,w,1);
    LayerAlphaReview.restoreSourceRow(src,row);decoded.getPixels(actual,0,w,0,y,w,1);
    if(!Arrays.equals(row,actual))throw new IOException("Color repair changed protected pixels");
   }
   return changed;
  }finally{if(old!=null)old.recycle();if(candidate!=null)candidate.recycle();if(decoded!=null)decoded.recycle();}
 }
 // Use the same bounded window calculation for candidate and verification.
 private static int repairEdgeRows(Bitmap source,Bitmap old,Bitmap output,byte[] mask,int[] frame,boolean verify,BooleanSupplier cancel)throws Exception{
  int sw=source.getWidth(),sh=source.getHeight(),w=frame[2],h=frame[3],changed=0;
  int startX=Math.max(0,frame[0]-2),endX=Math.min(sw,frame[0]+w+2),ww=endX-startX,offset=frame[0]-startX;
  int[] actual=new int[w],result=new int[w];
  int[][] sr=new int[5][ww],lr=new int[5][ww];
  for(int y=0;y<h;y++){
   ImageMaskEngine.check(cancel);
   int sy=frame[1]+y,lo=Math.max(0,sy-2),hi=Math.min(sh-1,sy+2),n=hi-lo+1;
   int[][] ss=n==5?sr:Arrays.copyOf(sr,n),ll=n==5?lr:Arrays.copyOf(lr,n);
   for(int j=0;j<n;j++){
    source.getPixels(ss[j],0,ww,startX,lo+j,ww,1);
    Arrays.fill(ll[j],0);
    if(lo+j>=frame[1]&&lo+j<frame[1]+h)old.getPixels(ll[j],offset,ww,0,lo+j-frame[1],w,1);
   }
   if(verify)output.getPixels(actual,0,w,0,y,w,1);
   for(int x=0;x<w;x++){
    int before=ll[sy-lo][x+offset],after=LayerAlphaReview.dematteWindowPixel(ss,ll,mask,sw,startX,lo,sy,x+offset);
    result[x]=after;if(after!=before)changed++;
    if(verify&&(after==before?actual[x]!=before:!LayerAlphaReview.closePremultiplied(actual[x],after)))throw new IOException("Edge repair changed protected pixels or alpha");
   }
   if(!verify)output.setPixels(result,0,w,0,y,w,1);
  }
  return changed;
 }
 private static int repairEdgePng(Bitmap source,byte[] mask,File original,File out,int[] frame,int maxBytes,BooleanSupplier cancel)throws Exception{
  LayerAlphaReview.checkedFrame(source.getWidth(),source.getHeight(),frame);
  int w=frame[2],h=frame[3];
  if(mask==null||mask.length!=ImageMaskEngine.editorCount(source.getWidth(),source.getHeight()))throw new IOException("Edge repair mask");
  Bitmap old=BitmapFactory.decodeFile(original.getPath()),candidate=null,decoded=null;
  try{
   if(old==null||old.getWidth()!=w||old.getHeight()!=h)throw new IOException("Edge repair canvas");
   candidate=old.copy(Bitmap.Config.ARGB_8888,true);
   if(candidate==null)throw new IOException("Edge repair bitmap");
   int changed=repairEdgeRows(source,old,candidate,mask,frame,false,cancel);
   if(changed==0)throw new IOException("No supported matte-edge changes");
   try(FileOutputStream stream=new FileOutputStream(out)){if(!candidate.compress(Bitmap.CompressFormat.PNG,100,stream))throw new IOException("Edge PNG encoding");stream.getFD().sync();}
   candidate.recycle();candidate=null;
   if(out.length()>maxBytes)throw new IOException("Edge PNG budget");
   decoded=BitmapFactory.decodeFile(out.getPath());
   if(decoded==null||decoded.getWidth()!=w||decoded.getHeight()!=h)throw new IOException("Edge PNG decode");
   if(repairEdgeRows(source,old,decoded,mask,frame,true,cancel)!=changed)throw new IOException("Edge repair evidence changed");
   return changed;
  }finally{if(old!=null)old.recycle();if(candidate!=null)candidate.recycle();if(decoded!=null)decoded.recycle();}
 }
 private static Snapshot runLocked(Context context,Bitmap source,byte[] background,LayerPromptPlan plan,SamEmbeddingCache cache,File work,Snapshot prior,HiddenLayerRepair.Candidate replacement,String colorRole,boolean edgeRepair,BooleanSupplier cancel,SamMaskInference.Progress progress)throws Exception{
  return runLocked(context,source,background,plan,cache,work,prior,replacement,colorRole,edgeRepair,cancel,progress,null);
 }
 private static Snapshot runLocked(Context context,Bitmap source,byte[] background,LayerPromptPlan plan,SamEmbeddingCache cache,File work,Snapshot prior,HiddenLayerRepair.Candidate replacement,String colorRole,boolean edgeRepair,BooleanSupplier cancel,SamMaskInference.Progress progress,EyeEdit eyeEdit)throws Exception{
  int w=source.getWidth(),h=source.getHeight();
  boolean high=plan.originalPixels();
  int n=high?ImageMaskEngine.editorCount(w,h):ImageMaskEngine.count(w,h);
   if(high){
   if(plan.sourceHash==null)throw new IOException("Source-bound high-resolution plan required");
   android.app.ActivityManager.MemoryInfo mem=ImageInferenceResources.memory(context);
   if(!CreatorMemoryBudget.permitEditor(mem.availMem,mem.threshold,mem.lowMemory,n,false))throw new IOException("High-resolution bitmap memory budget");
  }
  if(plan.needsHighResources()&&!IkiCreatorActivity.highResources(context))throw new IOException("ชุด Layer ใหญ่ต้องใช้ RAM tier สูงของ Creator · ลดขนาดภาพหรือจำนวน Layer");
  if(w!=plan.width||h!=plan.height||plan.useBackground&&(background==null||background.length!=n))throw new IOException("Source or background mask changed");
  byte[] usedBackground=plan.useBackground?background:null;
  String imageHash=LayerSourceIdentity.pixels(w,h,(y,row)->source.getPixels(row,0,w,0,y,w,1),cancel),backgroundHash=LayerSourceIdentity.mask(w,h,usedBackground,cancel);
  plan.bind(imageHash,backgroundHash,prior==null?null:prior.bundleHash);
  Map<String,LayerPromptPlan.Layer> old=new HashMap<>();
  boolean extension=false;
  if(prior!=null){
   if(prior.source!=source||prior.background!=usedBackground||prior.plan.useBackground!=plan.useBackground)throw new IOException("Source/background changed; generate a new batch");
   for(LayerPromptPlan.Layer l:prior.plan.layers)old.put(l.role,l);
   extension=plan.extensionOf(prior.plan,prior.bundleHash);
   if(extension&&(replacement!=null||colorRole!=null))throw new IOException("Hidden repair cannot extend roles");
   JSONObject previousReport=new JSONObject(prior.reportJson);
   for(LayerPromptPlan.Layer layer:plan.layers)if(old.containsKey(layer.role)){
    JSONObject oldRow=SemanticLayerPlan.reviewRow(previousReport,layer.role);
    if(oldRow.has("eye_split")&&(!samePrompt(layer,old.get(layer.role))||layer.role.equals(colorRole)||(replacement!=null&&layer.role.equals(replacement.role))))throw new IOException("Separated eye pair requires a new source batch for repaint");
   }
   if(!prior.bundleHash.equals(MeshRevision.hashIkiSource(new FileInputStream(prior.bundle))))throw new IOException("Previous bundle changed");
  }
  if(work.getUsableSpace()<CreatorProjectStore.RESERVE+80L*1024*1024)throw new IOException("Batch storage budget");
  File extensionRoot=new File(context.getFilesDir(),"layer-extension-recovery-v1");
  LayerBatchCheckpoint checkpoint=prior==null?LayerBatchCheckpoint.open(new File(context.getFilesDir(),"layer-batch-recovery-v1"),plan,imageHash,backgroundHash,cancel):
   extension&&eyeEdit==null?LayerBatchCheckpoint.openExtension(extensionRoot,plan,prior.plan,prior.bundleHash,imageHash,backgroundHash,cancel):null;
  String prefix="ai-"+UUID.randomUUID()+"-";
  File dest=new File(work,prefix+"layers.sbrlayers");
  Map<String,File> files=new LinkedHashMap<>();Map<String,String> hashes=new LinkedHashMap<>();
  boolean success=false;
  try{
   Map<String,String> manifest=new LinkedHashMap<>();Map<String,File> pngs=new HashMap<>();
   Map<String,int[]> frames=new LinkedHashMap<>(),bundleFrames=new LinkedHashMap<>();
   Set<String> uniquePlacements=new HashSet<>();long cropPixels=0;
   List<LayerAlphaReview.Stats> stats=new ArrayList<>();
   JSONArray rows=new JSONArray(),pairs=new JSONArray();StringBuilder report=new StringBuilder();
   long ticket=cache.ticket(),total=0;int reused=0,generated=0,warned=0,recovered=0;
   BitSet foreground=new BitSet(n);
   boolean foregroundKnown=usedBackground!=null;int[] srcRow=new int[w];
   for(int y=0;y<h;y++){
    ImageMaskEngine.check(cancel);source.getPixels(srcRow,0,w,0,y,w,1);
    for(int x=0;x<w;x++){int a=srcRow[x]>>>24;if(a<255)foregroundKnown=true;if(usedBackground!=null)a=(a*(usedBackground[y*w+x]&255)+127)/255;if(a>LayerAlphaReview.THRESHOLD)foreground.set(y*w+x);}
   }
   for(int i=0;i<plan.layers.size();i++){
    ImageMaskEngine.check(cancel);
    LayerPromptPlan.Layer layer=plan.layers.get(i);String step=(i+1)+"/"+plan.layers.size()+" · "+layer.role;
    File f=new File(work,prefix+layer.role+".png");files.put(layer.role,f);
    LayerBatchCheckpoint.Entry restored=checkpoint==null||!checkpoint.tracks(layer.role)?null:checkpoint.loadEntry(layer.role,cancel);
    boolean fromCheckpoint=restored!=null;
    int[] frame=new int[]{0,0,w,h};
    boolean reconstructed=replacement!=null&&replacement.role.equals(layer.role);
    boolean eyeDerived=eyeEdit!=null&&eyeEdit.owns(layer.role);
    boolean reuse=!eyeDerived&&!layer.role.equals(colorRole)&&!reconstructed&&(fromCheckpoint||prior!=null&&old.containsKey(layer.role)&&samePrompt(layer,old.get(layer.role)));
    int restoredColor=0;
    boolean recolor=layer.role.equals(colorRole);
    if(eyeDerived){
     frame=eyeEdit.frame;
     progress.update(step+" · verified flat eye split");
     Bitmap out=Bitmap.createBitmap(frame[2],frame[3],Bitmap.Config.ARGB_8888);
     try{
      out.setPixels(eyeEdit.pixels(layer.role),0,frame[2],0,0,frame[2],frame[3]);
      try(FileOutputStream stream=new FileOutputStream(f)){if(!out.compress(Bitmap.CompressFormat.PNG,100,stream))throw new IOException("Eye PNG encode");stream.getFD().sync();}
     }finally{out.recycle();}
     generated++;
    }else if(recolor){
     progress.update(step+(edgeRepair?" · remove matte edge":" · restore source color"));File prev=prior.files.get(layer.role);
     frame=prior.frames.get(layer.role);
     LayerAlphaReview.checkedFrame(w,h,frame);
     if(prev==null||!prev.isFile()||prev.length()>plan.pngBytes()||!prior.hashes.get(layer.role).equals(MeshRevision.hash(new FileInputStream(prev))))throw new IOException("Previous layer changed");
     restoredColor=edgeRepair?repairEdgePng(source,usedBackground,prev,f,frame,plan.pngBytes(),cancel):restoreColorPng(source,prev,f,frame,plan.pngBytes(),cancel);generated++;
    }else if(reconstructed){
     progress.update(step+" · reconstructed candidate");File input=replacement.file;
     frame=replacement.frame.clone();
     if(!input.isFile()||input.length()>plan.pngBytes()||!replacement.sha.equals(MeshRevision.hash(new FileInputStream(input))))throw new IOException("Reconstruction candidate changed");
     try(FileOutputStream out=new FileOutputStream(f)){out.write(Files.readAllBytes(input.toPath()));out.getFD().sync();}generated++;
    }else if(fromCheckpoint){
     progress.update(step+" · recovered");frame=restored.frame;try(FileOutputStream out=new FileOutputStream(f)){out.write(restored.png);out.getFD().sync();}recovered++;reused++;
    }else if(reuse){
     progress.update(step+" · reuse");
     frame=prior.frames.get(layer.role);
     if(frame==null)throw new IOException("Previous frame unavailable");
     File prev=prior.files.get(layer.role);if(prev==null||!prev.isFile()||prev.length()>plan.pngBytes())throw new IOException("Previous layer unavailable");
     byte[] bytes=Files.readAllBytes(prev.toPath());plan.inspectPng(bytes);
     if(!prior.hashes.get(layer.role).equals(MeshRevision.hash(new ByteArrayInputStream(bytes))))throw new IOException("Previous layer hash changed");
     try(FileOutputStream out=new FileOutputStream(f)){out.write(bytes);out.getFD().sync();}reused++;
    }else{
     progress.update(step);byte[] mask=SamMaskInference.run(context,source,layer.xy,layer.tags,cache,ticket,cancel,msg->progress.update(step+" · "+msg),high);
     if(plan.useBackground)ImageMaskEngine.intersect(mask,background,cancel);
     if(high){
      int[] bounds={w,h,0,0},row=new int[w];
      for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);source.getPixels(row,0,w,0,y,w,1);ImageMaskEngine.applyRow(row,mask,y*w,w);LayerAlphaReview.includeAlphaRow(bounds,y,row);}
      frame=LayerAlphaReview.checkedFrame(w,h,new int[]{bounds[0],bounds[1],bounds[2]-bounds[0],bounds[3]-bounds[1]});
      if(cropPixels+(long)frame[2]*frame[3]>LayerPromptPlan.MAX_PIXELS)throw new IOException("Cropped layer pixel budget: "+layer.role);
     }
     int fw=frame[2],fh=frame[3];
     Bitmap out=Bitmap.createBitmap(fw,fh,Bitmap.Config.ARGB_8888);
     try{
      int[] row=new int[fw];
      for(int y=0;y<fh;y++){ImageMaskEngine.check(cancel);source.getPixels(row,0,fw,frame[0],frame[1]+y,fw,1);ImageMaskEngine.applyRow(row,mask,(frame[1]+y)*w+frame[0],fw);out.setPixels(row,0,fw,0,y,fw,1);}
      try(FileOutputStream stream=new FileOutputStream(f)){if(!out.compress(Bitmap.CompressFormat.PNG,100,stream))throw new IOException("PNG encoding");stream.getFD().sync();}
     }finally{out.recycle();}generated++;
    }
    if(f.length()>plan.pngBytes()||(total+=f.length())>LayerBatchCheckpoint.MAX_TOTAL)throw new IOException("Layer PNG budget: "+layer.role);
    LayerAlphaReview.checkedFrame(w,h,frame);
    byte[] png=Files.readAllBytes(f.toPath());plan.inspectPng(png);String sha=MeshRevision.hash(new ByteArrayInputStream(png));
    if(!uniquePlacements.add(sha+Arrays.toString(frame)))throw new IOException("Identical layer output and placement: "+layer.role);
    pngs.put(sha,f);
    if((cropPixels+=(long)frame[2]*frame[3])>LayerPromptPlan.MAX_PIXELS)throw new IOException("Cropped layer pixel budget: "+layer.role);
    hashes.put(layer.role,sha);manifest.put(layer.role+".png",sha);frames.put(layer.role,frame);bundleFrames.put(layer.role+".png",frame);
    Bitmap decoded=BitmapFactory.decodeByteArray(png,0,png.length);
    LayerAlphaReview.Stats s=new LayerAlphaReview.Stats(layer.role,w,h);
    LayerAlphaReview.ColorComparison color=new LayerAlphaReview.ColorComparison();
    if(decoded==null)throw new IOException("Cannot decode layer");
    try{
     int fw=frame[2],fh=frame[3];
     if(decoded.getWidth()!=fw||decoded.getHeight()!=fh)throw new IOException("Layer frame changed");
     int[] row=new int[fw],original=new int[fw];
     for(int y=0;y<fh;y++){ImageMaskEngine.check(cancel);decoded.getPixels(row,0,fw,0,y,fw,1);
      if(eyeDerived)for(int x=0;x<fw;x++)if(row[x]!=eyeEdit.pixels(layer.role)[y*fw+x])throw new IOException("Eye PNG changed neutral pixels");
      s.row(frame[1]+y,frame[0],row);source.getPixels(original,0,fw,frame[0],frame[1]+y,fw,1);color.row(original,row);}
    }finally{decoded.recycle();}
    if(s.count()==0||s.nonzero==n&&s.soft==0)throw new IOException("Empty or opaque layer: "+layer.role);
    if(checkpoint!=null&&checkpoint.tracks(layer.role)&&!fromCheckpoint)checkpoint.save(layer.role,png,frame,cancel);
    int missed=s.missed(layer.xy,layer.tags,true),negative=s.missed(layer.xy,layer.tags,false);
    List<String> warnings=LayerAlphaReview.warnings(s,missed,negative);
    JSONObject row=new JSONObject().put("role",layer.role).put("sha256",sha).put("reused",reuse).put("recovered",fromCheckpoint).put("visible_pixels",s.count()).put("soft_alpha_pixels",s.soft).put("bounds",new JSONArray(Arrays.asList(s.left,s.top,s.right,s.bottom))).put("positive_missing",missed).put("negative_retained",negative).put("warnings",new JSONArray(warnings));
    JSONArray failed=new JSONArray();
    for(int k=0;k<layer.tags.length;k++)if(s.promptFailed(layer.xy,layer.tags,k))failed.put(k);
    row.put("prompt_count",layer.tags.length).put("failed_prompt_indices",failed);
    if(high)row.put("frame",new JSONArray(Arrays.asList(frame[0],frame[1],frame[2],frame[3])));
    if(reconstructed)row.put("reconstruction",new JSONObject().put("model_sha256",InpaintMath.SHA).put("occluder",replacement.occluder).put("pixels",replacement.pixels).put("radius",replacement.radius).put("parent_bundle_sha256",replacement.parent).put("inferred_art",true));
    else if(reuse&&prior!=null){JSONArray prevRows=new JSONObject(prior.reportJson).getJSONArray("layers");for(int j=0;j<prevRows.length();j++){JSONObject prev=prevRows.getJSONObject(j);if(layer.role.equals(prev.getString("role"))&&sha.equals(prev.getString("sha256"))&&prev.has("reconstruction"))row.put("reconstruction",prev.getJSONObject("reconstruction"));}}
    if(eyeDerived)row.put("eye_split",new JSONObject().put("eye",eyeEdit.eye).put("iris",eyeEdit.iris).put("backing",eyeEdit.backing).put("neutral_exact",true).put("pixels",eyeEdit.count).put("derived_roles",new JSONArray(eyeEdit.art.keySet())));
    else if(reuse&&prior!=null){
     JSONObject oldRow=SemanticLayerPlan.reviewRow(new JSONObject(prior.reportJson),layer.role);
     if(oldRow.has("eye_split"))row.put("eye_split",oldRow.getJSONObject("eye_split"));
    }
    boolean inferred=row.has("eye_split")||row.has("reconstruction")||reconstructed||fromCheckpoint;
    if(reuse&&prior!=null){JSONArray prevRows=new JSONObject(prior.reportJson).getJSONArray("layers");for(int j=0;j<prevRows.length();j++){JSONObject prev=prevRows.getJSONObject(j);if(layer.role.equals(prev.getString("role"))&&sha.equals(prev.getString("sha256"))){JSONObject oldColor=prev.optJSONObject("source_color");inferred|=prev.optBoolean("recovered",true)||oldColor==null||oldColor.optBoolean("inferred_or_recovered",true);}}}
    if(recolor){
     if(!edgeRepair&&color.review())throw new IOException("Source-color warning remains; preserve original");
     row.put(edgeRepair?"matte_edge_repair_pixels":"source_color_repair_pixels",restoredColor);
    }
    row.put("source_color",new JSONObject().put("compared_pixels",color.compared).put("changed_pixels",color.changed).put("mean_max_channel_delta",color.mean()).put("max_channel_delta",color.maxDelta).put("basis","aligned_alpha_ge_240").put("inferred_or_recovered",inferred));
    // Recovered data may include inferred art; preserve evidence without
    // treating a change from the source as an error in that case.
    if(!inferred&&color.review())warnings.add("source_color_changed:review");
    row.put("warnings",new JSONArray(warnings));if(!warnings.isEmpty())warned++;
    rows.put(row);
    report.append(layer.role).append(": ").append(s.count()).append(" px").append(reuse?" · reused":"").append(warnings.isEmpty()?"":" · "+String.join(", ",warnings)).append('\n');
    stats.add(s);
   }
   BitSet overlapScratch=new BitSet(n);
   for(int i=0;i<stats.size();i++)for(int j=i+1;j<stats.size();j++){
    ImageMaskEngine.check(cancel);LayerAlphaReview.Stats a=stats.get(i),b=stats.get(j);
    if(!LayerAlphaReview.paired(a.role,b.role))continue;
    int overlap=LayerAlphaReview.overlap(a,b,overlapScratch),small=Math.min(a.count(),b.count());
    if(overlap>0){boolean review=(long)overlap*100>10L*small;
     pairs.put(new JSONObject().put("a",a.role).put("b",b.role).put("overlap_pixels",overlap).put("smaller_fraction",overlap/(double)small).put("review",review));
     if(review)report.append("Overlap: ").append(a.role).append(" / ").append(b.role).append(" ").append(overlap).append(" px\n");
    }
   }
   String changedRole=replacement!=null?replacement.role:colorRole;
   if(changedRole!=null)for(String role:prior.hashes.keySet())if(!role.equals(changedRole)&&(!Objects.equals(prior.hashes.get(role),hashes.get(role))||!Arrays.equals(prior.frames.get(role),frames.get(role))))throw new IOException("Unrelated layer changed");
   if(eyeEdit!=null){
    for(String role:prior.hashes.keySet())if(!eyeEdit.owns(role)&&(!Objects.equals(prior.hashes.get(role),hashes.get(role))||!Arrays.equals(prior.frames.get(role),frames.get(role))))throw new IOException("Unrelated eye split layer changed");
    for(int k=0;k<rows.length();k++){
     JSONObject row=rows.getJSONObject(k);
     if(eyeEdit.owns(row.getString("role"))&&(row.getInt("positive_missing")>0||row.getInt("negative_retained")>0))throw new IOException("Eye split prompt verification");
    }
   }
   int uncovered=foregroundKnown?LayerAlphaReview.uncovered(foreground,stats):-1;
   if(foregroundKnown)report.append("Uncovered foreground: ").append(uncovered).append(" / ").append(foreground.cardinality()).append(" px\n");
   else report.append("Foreground coverage unavailable (opaque image without background mask)\n");
   JSONObject structure=LayerStructureReview.analyze(stats,null,true,cancel,high);
   report.append("Structure: ").append(structure.getJSONArray("candidate_attachments").length()).append(" candidate attachments · ").append(structure.getJSONArray("overlaps").length()).append(" overlapping pairs\n");
   progress.update("ตรวจ PNG และจัดทำไฟล์ Creator");
   IkiLayerBundle.Reader read=sha->{File f=pngs.get(sha);if(f==null)throw new IOException("Missing layer");return Files.readAllBytes(f.toPath());};
   if(high)IkiLayerBundle.writeOriginalBatch(dest,w,h,manifest,bundleFrames,read,()->!cancel.getAsBoolean());
   else IkiLayerBundle.write(dest,manifest,read,()->!cancel.getAsBoolean(),plan.needsHighResources());
   String hash=MeshRevision.hashIkiSource(new FileInputStream(dest));
   ImageMaskEngine.check(cancel);
   String json=new JSONObject().put("format","sbr-layer-review/1").put("bundle_sha256",hash).put("source_sha256",imageHash).put("background_sha256",backgroundHash==null?JSONObject.NULL:backgroundHash).put("parent_bundle_sha256",prior==null?JSONObject.NULL:prior.bundleHash).put("width",w).put("height",h).put("generated",generated).put("reused",reused).put("recovered",recovered).put("warned_layers",warned).put("layers",rows).put("paired_overlap",pairs).put("foreground_pixels",foregroundKnown?foreground.cardinality():JSONObject.NULL).put("uncovered_foreground",foregroundKnown?uncovered:JSONObject.NULL).put("structure",structure).put("stored_layer_pixels",cropPixels).put("visual_review","required").toString();
   Snapshot snapshot=new Snapshot(dest,plan,source,usedBackground,files,hashes,frames,"Generated: "+generated+" · Reused: "+reused+" · Recovered: "+recovered+" · Warned layers: "+warned+"\n"+report,json,hash);
   if(extension&&eyeEdit==null)LayerBatchCheckpoint.discard(extensionRoot);
   success=true;return snapshot;
  }finally{cache.clear();if(!success){dest.delete();for(File f:files.values())f.delete();}}
 }
}
