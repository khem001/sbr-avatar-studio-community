package com.sbr.avatar;
import android.graphics.*;
import java.io.IOException;
/** Small in-memory preview of validated source PNG; never creates a renderer per card. */
final class LibraryThumbnail {
 private LibraryThumbnail(){}
 static Bitmap decode(byte[] bytes,int max)throws IOException{
  PngLayer.inspect(bytes);BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);
  o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>max*2)o.inSampleSize*=2;o.inJustDecodeBounds=false;o.inPreferredConfig=Bitmap.Config.ARGB_8888;
  Bitmap b=BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);if(b==null)throw new IOException("Preview decode");
  float s=Math.min(1f,(float)max/Math.max(b.getWidth(),b.getHeight()));Bitmap result=Bitmap.createScaledBitmap(b,Math.max(1,Math.round(b.getWidth()*s)),Math.max(1,Math.round(b.getHeight()*s)),true);if(result!=b)b.recycle();return result;
 }
}
