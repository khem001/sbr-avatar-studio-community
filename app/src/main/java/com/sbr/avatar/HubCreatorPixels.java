package com.sbr.avatar;
import android.graphics.*;
import java.io.*;
import java.util.Base64;
import java.util.function.BooleanSupplier;

/** Reuse the local polygon/alpha engine; originals never overwritten. */
final class HubCreatorPixels {
 private static Bitmap decode(byte[] raw)throws Exception{
  BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(raw,0,raw.length,bounds);
  if(!"image/png".equals(bounds.outMimeType))throw new IOException("PNG required");
  ImageMaskEngine.count(bounds.outWidth,bounds.outHeight);
  BitmapFactory.Options o=new BitmapFactory.Options();o.inPreferredConfig=Bitmap.Config.ARGB_8888;o.inScaled=false;
  Bitmap b=BitmapFactory.decodeByteArray(raw,0,raw.length,o);if(b==null)throw new IOException("PNG decode failed");return b;
 }
 private static String encode(Bitmap b)throws Exception{
  ByteArrayOutputStream out=new ByteArrayOutputStream();if(!b.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("PNG encode failed");
  byte[] raw=out.toByteArray();PngLayer.inspect(raw);return PngLayer.PREFIX+Base64.getEncoder().encodeToString(raw);
 }
 static String image(CreatorProjectStore store,String id,long revision,String entry,BooleanSupplier permitted)throws Exception{
  CreatorProjectStore.Revision selected=null;for(CreatorProjectStore.Revision r:store.revisions(id))if(r.number==revision)selected=r;
  if(selected==null||!permitted.getAsBoolean())throw new IOException("Image permission or revision");
  byte[] raw=ImageProjectArchive.creatorImage(selected.file,entry,()->!permitted.getAsBoolean());
  Bitmap b=decode(raw);try{if(!permitted.getAsBoolean())throw new IOException("Cancelled");return encode(b);}finally{b.recycle();}
 }
 /** Native decode for a bounded raw PNG before direct inbox commit. */
 static void validateDirectPng(byte[] raw)throws Exception{PngLayer.inspect(raw);Bitmap b=decode(raw);b.recycle();}
 static String verifiedAsset(String png)throws Exception{Bitmap b=decode(Base64.getDecoder().decode(png.substring(PngLayer.PREFIX.length())));try{return png;}finally{b.recycle();}}
 static String brush(String png,String original,float[] xy,int radius,BooleanSupplier permitted)throws Exception{
  Bitmap src=decode(Base64.getDecoder().decode(png.substring(PngLayer.PREFIX.length()))),backup=null,out=null;
  try{int w=src.getWidth(),h=src.getHeight();if(original!=null){backup=decode(Base64.getDecoder().decode(original.substring(PngLayer.PREFIX.length())));if(backup.getWidth()!=w||backup.getHeight()!=h)throw new IOException("Restore dimensions");}
   byte[] mask=HubBrushMath.stroke(w,h,xy,radius,()->!permitted.getAsBoolean());out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);int[] row=new int[w],old=new int[w];boolean nonempty=false;
   for(int y=0;y<h;y++){ImageMaskEngine.check(()->!permitted.getAsBoolean());src.getPixels(row,0,w,0,y,w,1);if(backup!=null)backup.getPixels(old,0,w,0,y,w,1);for(int x=0;x<w;x++){row[x]=HubBrushMath.pixel(row[x],old[x],mask[y*w+x],backup!=null);nonempty|=(row[x]>>>24)!=0;}out.setPixels(row,0,w,0,y,w,1);}if(!nonempty)throw new IOException("Empty layer");return encode(out);
  }finally{src.recycle();if(backup!=null)backup.recycle();if(out!=null)out.recycle();}
 }
 static String composite(String png,String replacement,float[] xy,int feather,BooleanSupplier permitted)throws Exception{
  HubCompositeMath.requireSameSize(png,replacement);
  Bitmap src=decode(Base64.getDecoder().decode(png.substring(PngLayer.PREFIX.length()))),edit=null,out=null;
  try{
   edit=decode(Base64.getDecoder().decode(replacement.substring(PngLayer.PREFIX.length())));
   int w=src.getWidth(),h=src.getHeight();byte[] mask=ImageMaskEngine.polygon(w,h,xy,false,feather,()->!permitted.getAsBoolean());
   out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);int[] row=new int[w],newRow=new int[w];boolean nonempty=false;
   for(int y=0;y<h;y++){ImageMaskEngine.check(()->!permitted.getAsBoolean());src.getPixels(row,0,w,0,y,w,1);edit.getPixels(newRow,0,w,0,y,w,1);
    for(int x=0;x<w;x++){row[x]=HubCompositeMath.mix(row[x],newRow[x],mask[y*w+x]&255);nonempty|=(row[x]>>>24)!=0;}out.setPixels(row,0,w,0,y,w,1);}
   if(!nonempty)throw new IOException("Empty layer");ImageMaskEngine.check(()->!permitted.getAsBoolean());return encode(out);
  }finally{src.recycle();if(edit!=null)edit.recycle();if(out!=null)out.recycle();}
 }
 static IndexedMesh adaptive(String png,int cap,BooleanSupplier permitted)throws Exception{
  if(!permitted.getAsBoolean()||!png.startsWith(PngLayer.PREFIX))throw new IOException("Adaptive permission or PNG");
  byte[] raw=Base64.getDecoder().decode(png.substring(PngLayer.PREFIX.length()));PngLayer.inspect(raw);Bitmap src=decode(raw);
  try{int w=src.getWidth(),h=src.getHeight();return AdaptiveAlphaMesh.build(w,h,cap,12,(y,row)->src.getPixels(row,0,w,0,y,w,1),()->!permitted.getAsBoolean()).mesh;}finally{src.recycle();}
 }
 static String polygon(String png,float[] xy,boolean invert,int feather,BooleanSupplier permitted)throws Exception{
  if(!png.startsWith(PngLayer.PREFIX))throw new IOException("PNG required");byte[] raw=Base64.getDecoder().decode(png.substring(PngLayer.PREFIX.length()));PngLayer.inspect(raw);
  Bitmap src=decode(raw),out=null;
  try{
   int w=src.getWidth(),h=src.getHeight();byte[] mask=ImageMaskEngine.polygon(w,h,xy,invert,feather,()->!permitted.getAsBoolean());
   out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);int[] row=new int[w];boolean nonempty=false;
   for(int y=0;y<h;y++){ImageMaskEngine.check(()->!permitted.getAsBoolean());src.getPixels(row,0,w,0,y,w,1);ImageMaskEngine.applyRow(row,mask,y*w,w);for(int px:row)nonempty|=(px>>>24)>0;out.setPixels(row,0,w,0,y,w,1);}
   if(!nonempty)throw new IOException("Empty extracted layer");return encode(out);
  }finally{src.recycle();if(out!=null)out.recycle();}
 }
}
