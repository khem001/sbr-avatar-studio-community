package com.sbr.avatar;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.*;
import java.util.function.BooleanSupplier;
/** Reuses MI-GAN; stages an isolated candidate, never mutates the reviewed batch. */
final class HiddenLayerRepair {
 static final class Candidate{
  final String parent,role,occluder,sha;final File file;final int pixels,radius;
  Candidate(String parent,String role,String occluder,String sha,File file,int pixels,int radius){this.parent=parent;this.role=role;this.occluder=occluder;this.sha=sha;this.file=file;this.pixels=pixels;this.radius=radius;}
 }
 private static Bitmap load(SamLayerBatch.Snapshot s,String role)throws Exception{
  File f=s.files.get(role);if(f==null||!f.isFile()||f.length()>PngLayer.MAX_BYTES||!s.hashes.get(role).equals(MeshRevision.hash(new FileInputStream(f))))throw new IOException("Layer changed");
  Bitmap b=BitmapFactory.decodeFile(f.getPath());if(b==null)throw new IOException("Layer decode");
  if(b.getWidth()!=s.plan.width||b.getHeight()!=s.plan.height){b.recycle();throw new IOException("Layer canvas");}return b;
 }
 private static byte[] alpha(Bitmap b,BooleanSupplier cancel)throws IOException{
  int w=b.getWidth(),h=b.getHeight();byte[] a=new byte[ImageMaskEngine.count(w,h)];int[] row=new int[w];
  for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);b.getPixels(row,0,w,0,y,w,1);for(int x=0;x<w;x++)a[y*w+x]=(byte)(row[x]>>>24);}return a;
 }
 static Candidate run(Context context,SamLayerBatch.Snapshot s,String role,String occluder,int radius,File work,BooleanSupplier cancel,InpaintInference.Progress progress)throws Exception{
  if(role.equals(occluder)||!s.bundleHash.equals(MeshRevision.hashIkiSource(new FileInputStream(s.bundle))))throw new IOException("Layer parent mismatch");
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
   success=true;return new Candidate(s.bundleHash,role,occluder,sha,f,HiddenLayerMath.count(hole),radius);
  }finally{if(target!=null)target.recycle();if(cover!=null)cover.recycle();if(result!=null)result.recycle();if(!success&&f!=null)f.delete();}
 }
}
