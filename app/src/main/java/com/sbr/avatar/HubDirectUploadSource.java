package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.function.BooleanSupplier;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

/** Local content validation adapter, not reachable from queue or UI until API negotiation exists. */
final class HubDirectUploadSource {
 static void validate(File snapshot,HubDirectUploadJob.Binding binding,BooleanSupplier permitted)throws Exception{
  HubDirectUploadJob.check(permitted);
  if(HubDirectUploadJob.PNG.equals(binding.type)){
   if(snapshot.length()!=binding.bytes||snapshot.length()>PngLayer.MAX_BYTES)throw new IOException("PNG bounds");
   HubCreatorPixels.validateDirectPng(Files.readAllBytes(snapshot.toPath()));
  }else if(HubDirectUploadJob.V2.equals(binding.type)){
   LargeRigTexturePack.inspect(snapshot,()->!permitted.getAsBoolean(),(hash,png,w,h)->{
    HubDirectUploadJob.check(permitted);BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
    BitmapFactory.decodeByteArray(png,0,png.length,options);
    if(options.outWidth!=w||options.outHeight!=h||!"image/png".equals(options.outMimeType))throw new IOException("PNG header");
   });
  }else throw new IOException("Unsupported upload content");
  HubDirectUploadJob.check(permitted);
 }
}
