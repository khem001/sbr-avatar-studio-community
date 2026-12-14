package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.function.BooleanSupplier;

/** Exact pinned image artifacts; keeps the existing MobileSAM storage path and API. */
final class PinnedSamModels {
 static final long MAX=40L*1024*1024;
 static final Object LOCK=new Object();
 private final File root;
 PinnedSamModels(File root){this.root=root;}
 enum Kind{
  ENCODER("encoder.onnx",SamMaskMath.ENC_SHA,SamMaskMath.ENC_URL,MAX),
  DECODER("decoder.onnx",SamMaskMath.DEC_SHA,SamMaskMath.DEC_URL,MAX),
  BACKGROUND("isnetis.onnx",AnimeMaskMath.SHA,AnimeMaskMath.URL,200L*1024*1024),
  INPAINT("migan_pipeline_v2.onnx",InpaintMath.SHA,InpaintMath.URL,MAX),
  DEPTH("depth-anything-v2-small.onnx",DepthMath.SHA,DepthMath.URL,128L*1024*1024),
  SEMANTIC("body-skin.onnx","069458f6b84ef7a55a11105d39309594059b4013c93efd44ead9719e451b6c5e","https://huggingface.co/VioletXF/manga-character-parts-coreml",468065838L);
  final String name,sha,url;final long limit;
  Kind(String name,String sha,String url,long limit){this.name=name;this.sha=sha;this.url=url;this.limit=limit;}
 }
 private static Kind kind(boolean encoder){return encoder?Kind.ENCODER:Kind.DECODER;}
 File file(Kind k){return new File(root,k.name);}
 File file(boolean encoder){return file(kind(encoder));}
 boolean present(){return file(true).isFile()&&file(false).isFile();}
 static String digest(InputStream in,OutputStream out,long limit,BooleanSupplier cancel)throws Exception{
  MessageDigest md=MessageDigest.getInstance("SHA-256");byte[] b=new byte[65536];long total=0;int n;
  while((n=in.read(b))!=-1){ImageMaskEngine.check(cancel);if(n>limit-total)throw new IOException("Model exceeds size limit");total+=n;md.update(b,0,n);if(out!=null)out.write(b,0,n);}
  ImageMaskEngine.check(cancel);if(total==0)throw new IOException("Empty model");StringBuilder s=new StringBuilder();for(byte v:md.digest())s.append(String.format(java.util.Locale.ROOT,"%02x",v&255));return s.toString();
 }
 void install(boolean encoder,InputStream input,BooleanSupplier cancel)throws Exception{install(kind(encoder),input,cancel);}
 void install(Kind k,InputStream input,BooleanSupplier cancel)throws Exception{
  synchronized(LOCK){
   if(input==null)throw new IOException("Cannot read model");
   if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Model directory");
   if(root.getUsableSpace()<k.limit+128L*1024*1024)throw new IOException("Not enough storage");
   File temp=File.createTempFile("sam-",".tmp",root);
   try{
    String sha;try(FileOutputStream out=new FileOutputStream(temp)){sha=digest(input,out,k.limit,cancel);out.getFD().sync();}
    if(!k.sha.equals(sha))throw new IOException("Wrong pinned model file (SHA-256): "+k.name);
    ImageMaskEngine.check(cancel);Files.move(temp.toPath(),file(k).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
   }finally{temp.delete();}
  }
 }
 File verify(boolean encoder,BooleanSupplier cancel)throws Exception{return verify(kind(encoder),cancel);}
 File verify(Kind k,BooleanSupplier cancel)throws Exception{
  File f=file(k);if(!f.isFile()||f.length()<1||f.length()>k.limit)throw new IOException("Import pinned model: "+k.name);
  try(InputStream in=new FileInputStream(f)){if(!k.sha.equals(digest(in,null,k.limit,cancel)))throw new IOException("Model SHA-256 mismatch: "+k.name);}
  return f;
 }
}