package com.sbr.avatar;
import android.graphics.Bitmap;
import java.io.*;
/** Derived visual history. Only validated actual renderer output can reach disk. */
final class RevisionVisualHistory {
 private RevisionVisualHistory(){}
 static byte[] reduce(byte[] png)throws Exception{
  Bitmap bitmap=LibraryThumbnail.decode(png,384);
  try{ByteArrayOutputStream out=new ByteArrayOutputStream();if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("PNG encode");byte[] bytes=out.toByteArray();
   if(bytes.length>CreatorProjectStore.VISUAL_MAX)throw new IOException("Visual history size");PngLayer.inspect(bytes);return bytes;
  }finally{bitmap.recycle();}
 }
}
