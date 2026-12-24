package com.sbr.avatar;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.*;
import java.util.function.BooleanSupplier;
/** Reuses MI-GAN; stages an isolated candidate, never mutates the reviewed batch. */
final class HiddenLayerRepair {
 static final class Candidate{
  final String parent,role,occluder,sha;final File file;final int pixels,radius;final int[] frame;
  Candidate(String parent,String role,String occluder,String sha,File file,int pixels,int radius,int[] frame){this.parent=parent;this.role=role;this.occluder=occluder;this.sha=sha;this.file=file;this.pixels=pixels;this.radius=radius;this.frame=frame.clone();}
 }
 private static Bitmap load(SamLayerBatch.Snapshot s,String role)throws Exception{
  File f=s.files.get(role);if(f==null||!f.isFile()||f.length()>s.plan.pngBytes()||!s.hashes.get(role).equals(MeshRevision.hash(new FileInputStream(f))))throw new IOException("Layer changed");
  Bitmap b=BitmapFactory.decodeFile(f.getPath());if(b==null)throw new IOException("Layer decode");
  int[] frame=s.frames.get(role);
  if(frame==null||b.getWidth()!=frame[2]||b.getHeight()!=frame[3]){b.recycle();throw new IOException("Layer frame");}return b;
 }
 private static byte[] alpha(Bitmap b,BooleanSupplier cancel)throws IOException{
  int w=b.getWidth(),h=b.getHeight();byte[] a=new byte[ImageMaskEngine.count(w,h)];int[] row=new int[w];
  for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);b.getPixels(row,0,w,0,y,w,1);for(int x=0;x<w;x++)a[y*w+x]=(byte)(row[x]>>>24);}return a;
 }
 static Candidate run(Context context,SamLayerBatch.Snapshot s,String role,String occluder,int radius,File work,BooleanSupplier cancel,InpaintInference.Progress progress)throws Exception{
  if(role.equals(occluder)||!s.bundleHash.equals(MeshRevision.hashIkiSource(new FileInputStream(s.bundle))))throw new IOException("Layer parent mismatch");
  if(s.plan.originalPixels())return runFramed(context,s,role,occluder,radius,work,cancel,progress);
  Bitmap target=null,cover=null,result=null;File f=null;boolean success=false;
  try{
   target=load(s,role);cover=load(s,occluder);byte[] hole=HiddenLayerMath.candidate(alpha(target,cancel),alpha(cover,cancel),target.getWidth(),target.getHeight(),radius,cancel);
   cover.recycle();cover=null;progress.update("พื้นที่เสนอเติม "+HiddenLayerMath.count(hole)+" px · ไม่ใช่ภาพต้นฉบับที่ซ่อนอยู่");
   int w=target.getWidth(),h=target.getHeight();
   int[] box=HiddenLayerMath.inferenceRegion(hole,w,h,cancel);
   int rw=box[2]-box[0],rh=box[3]-box[1];
   if(rw==w&&rh==h)result=InpaintInference.run(context,target,hole,cancel,progress);
   else{
    Bitmap crop=null,filled=null;
    try{
     crop=Bitmap.createBitmap(target,box[0],box[1],rw,rh);
     byte[] mask=HiddenLayerMath.regionMask(hole,w,h,box,cancel);
     progress.update("MI-GAN · พื้นที่ซ่อมพร้อมบริบท "+rw+" × "+rh);
     filled=InpaintInference.run(context,crop,mask,cancel,progress);
     result=target.copy(Bitmap.Config.ARGB_8888,true);
     if(result==null)throw new IOException("Reconstruction bitmap");
     int[] row=new int[rw];
     // Copy only contiguous generated runs, never re-encode protected pixels.
     for(int y=0;y<rh;y++){
      ImageMaskEngine.check(cancel);filled.getPixels(row,0,rw,0,y,rw,1);
      for(int x=0;x<rw;){
       if((mask[y*rw+x]&255)==0){x++;continue;}
       int start=x++;
       while(x<rw&&(mask[y*rw+x]&255)!=0)x++;
       result.setPixels(row,start,rw,box[0]+start,box[1]+y,x-start,1);
      }
     }
    }finally{if(crop!=null&&crop!=target)crop.recycle();if(filled!=null)filled.recycle();}
   }
   int[] a=new int[w],b=new int[w];
   for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);target.getPixels(a,0,w,0,y,w,1);result.getPixels(b,0,w,0,y,w,1);HiddenLayerMath.verifyRow(a,b,hole,y*w);}
   f=File.createTempFile("hidden-candidate-",".png",work);try(FileOutputStream out=new FileOutputStream(f)){if(!result.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("PNG encode");out.getFD().sync();}
   if(f.length()>PngLayer.MAX_BYTES)throw new IOException("Reconstructed PNG budget");
   PngLayer.inspect(java.nio.file.Files.readAllBytes(f.toPath()));String sha=MeshRevision.hash(new FileInputStream(f));ImageMaskEngine.check(cancel);
   success=true;return new Candidate(s.bundleHash,role,occluder,sha,f,HiddenLayerMath.count(hole),radius,new int[]{0,0,w,h});
  }finally{if(target!=null)target.recycle();if(cover!=null)cover.recycle();if(result!=null)result.recycle();if(!success&&f!=null)f.delete();}
 }

 // Read only the intersection with the original layer; outside its frame
 // the pixel is transparent. No full-canvas alignment bitmap.
 private static void readRow(Bitmap bitmap,int[] frame,int x,int y,int[] row){
  java.util.Arrays.fill(row,0);
  int[] hit=HiddenLayerMath.rowIntersection(x,y,row.length,frame);
  if(hit!=null)bitmap.getPixels(row,hit[0],row.length,hit[1],hit[2],hit[3],1);
 }
 private static byte[] regionAlpha(Bitmap bitmap,int[] frame,int[] region,BooleanSupplier cancel)throws IOException{
  int rw=region[2],rh=region[3];byte[] out=new byte[ImageMaskEngine.count(rw,rh)];int[] row=new int[rw];
  for(int y=0;y<rh;y++){ImageMaskEngine.check(cancel);readRow(bitmap,frame,region[0],region[1]+y,row);for(int x=0;x<rw;x++)out[y*rw+x]=(byte)(row[x]>>>24);}
  return out;
 }
 private static void composeRow(Bitmap target,int[] original,Bitmap filled,int[] region,byte[] hole,int x,int y,int[] row,int[] generated,byte[] selection)throws IOException{
  readRow(target,original,x,y,row);java.util.Arrays.fill(selection,(byte)0);
  int[] hit=HiddenLayerMath.rowIntersection(x,y,row.length,region);
  if(hit==null)return;
  filled.getPixels(generated,0,region[2],0,hit[2],region[2],1);
  for(int j=0;j<hit[3];j++){
   int dst=hit[0]+j,src=hit[1]+j;
   if(hole[hit[2]*region[2]+src]==0)continue;
   if((row[dst]>>>24)!=0||(generated[src]>>>24)!=255)throw new IOException("Protected hidden pixels");
   row[dst]=generated[src];selection[dst]=(byte)255;
  }
 }
 private static Candidate runFramed(Context context,SamLayerBatch.Snapshot s,String role,String occluder,int radius,File work,BooleanSupplier cancel,InpaintInference.Progress progress)throws Exception{
  int w=s.plan.width,h=s.plan.height,n=ImageMaskEngine.editorCount(w,h);
  android.app.ActivityManager.MemoryInfo mem=ImageInferenceResources.memory(context);
  if(!IkiCreatorActivity.highResources(context)||!CreatorMemoryBudget.permitEditor(mem.availMem,mem.threshold,mem.lowMemory,n,true))throw new IOException("High-resolution repair memory budget");
  int[] original=s.frames.get(role),coverFrame=s.frames.get(occluder);
  int[] region=HiddenLayerMath.contactRegion(w,h,original,coverFrame,radius);
  Bitmap target=null,cover=null,crop=null,filled=null,result=null,decoded=null;File f=null;boolean success=false;
  try{
   target=load(s,role);cover=load(s,occluder);
   byte[] hole=HiddenLayerMath.candidate(regionAlpha(target,original,region,cancel),regionAlpha(cover,coverFrame,region,cancel),region[2],region[3],radius,cancel);
   cover.recycle();cover=null;
   int[] frame=HiddenLayerMath.filledFrame(w,h,original,region,hole,cancel);
   long area=0;for(String key:s.frames.keySet()){int[] q=key.equals(role)?frame:s.frames.get(key);area+=(long)q[2]*q[3];}
   if(area>LayerPromptPlan.MAX_PIXELS)throw new IOException("Reconstructed layer pixel budget");
   int rw=region[2],rh=region[3],fw=frame[2],fh=frame[3];
   crop=Bitmap.createBitmap(rw,rh,Bitmap.Config.ARGB_8888);
   int[] scratch=new int[rw];
   for(int y=0;y<rh;y++){ImageMaskEngine.check(cancel);readRow(target,original,region[0],region[1]+y,scratch);crop.setPixels(scratch,0,rw,0,y,rw,1);}
   progress.update("MI-GAN · พื้นที่ซ่อมต้นฉบับ "+rw+" × "+rh+" · "+HiddenLayerMath.count(hole)+" px");
   filled=InpaintInference.run(context,crop,hole,cancel,progress);
   crop.recycle();crop=null;
   result=Bitmap.createBitmap(fw,fh,Bitmap.Config.ARGB_8888);
   int[] row=new int[fw],before=new int[fw],actual=new int[fw];byte[] selection=new byte[fw];
   for(int y=0;y<fh;y++){
    ImageMaskEngine.check(cancel);
    composeRow(target,original,filled,region,hole,frame[0],frame[1]+y,row,scratch,selection);
    readRow(target,original,frame[0],frame[1]+y,before);
    HiddenLayerMath.verifyRow(before,row,selection,0);
    result.setPixels(row,0,fw,0,y,fw,1);
   }
   f=File.createTempFile("hidden-framed-",".png",work);
   try(FileOutputStream out=new FileOutputStream(f)){if(!result.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("PNG encode");out.getFD().sync();}
   result.recycle();result=null;
   if(f.length()>s.plan.pngBytes())throw new IOException("Reconstructed PNG budget");
   s.plan.inspectPng(java.nio.file.Files.readAllBytes(f.toPath()));
   decoded=BitmapFactory.decodeFile(f.getPath());
   if(decoded==null||decoded.getWidth()!=fw||decoded.getHeight()!=fh)throw new IOException("Reconstructed PNG dimensions");
   for(int y=0;y<fh;y++){
    ImageMaskEngine.check(cancel);
    composeRow(target,original,filled,region,hole,frame[0],frame[1]+y,row,scratch,selection);
    decoded.getPixels(actual,0,fw,0,y,fw,1);
    if(!java.util.Arrays.equals(row,actual))throw new IOException("Reconstruction PNG changed pixels");
   }
   String sha=MeshRevision.hash(new FileInputStream(f));ImageMaskEngine.check(cancel);
   success=true;return new Candidate(s.bundleHash,role,occluder,sha,f,HiddenLayerMath.count(hole),radius,frame);
  }finally{if(target!=null)target.recycle();if(cover!=null)cover.recycle();if(crop!=null)crop.recycle();if(filled!=null)filled.recycle();if(result!=null)result.recycle();if(decoded!=null)decoded.recycle();if(!success&&f!=null)f.delete();}
 }
}
