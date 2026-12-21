package com.sbr.avatar;
import android.graphics.*;
import java.io.*;
/** Derived local cache only; never edits a model, draft or source image. */
final class ThumbnailCache {
 private final File root;
 ThumbnailCache(File cache){root=new File(cache,"catalog-neutral-v1");}
 private File file(String key)throws IOException{if(!ThumbnailKey.valid(key))throw new IOException("Invalid thumbnail key");return new File(root,key+".png");}
 Bitmap read(String key)throws Exception{
  synchronized(ThumbnailCache.class){
   File f=file(key);if(!java.nio.file.Files.isRegularFile(f.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)||f.length()<24||f.length()>ThumbnailKey.MAX_BYTES)return null;
   try(InputStream in=new FileInputStream(f)){
    byte[] bytes=PngTuberPack.bounded(in,ThumbnailKey.MAX_BYTES);Bitmap decoded=LibraryThumbnail.decode(bytes,ThumbnailKey.SIDE);
    f.setLastModified(System.currentTimeMillis());return decoded;
   }catch(Exception e){f.delete();return null;}
  }
 }
 void write(String key,Bitmap image)throws Exception{
  synchronized(ThumbnailCache.class){
  if(image==null||image.getWidth()>ThumbnailKey.SIDE||image.getHeight()>ThumbnailKey.SIDE)throw new IOException("Thumbnail size");
  if(!root.isDirectory()&&!root.mkdir())throw new IOException("Thumbnail cache unavailable");
  File target=file(key),tmp=File.createTempFile("thumb-",".tmp",root);
  try{
   try(FileOutputStream out=new FileOutputStream(tmp)){if(!image.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("Thumbnail encode");}
   if(tmp.length()>ThumbnailKey.MAX_BYTES)throw new IOException("Thumbnail size");
   java.nio.file.Files.move(tmp.toPath(),target.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
   ThumbnailKey.trim(root,target);
  }finally{tmp.delete();}
  }
 }
}
