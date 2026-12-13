package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.function.BooleanSupplier;

/** Two exact artifacts only. No arbitrary model manager, downloader or executable graph import. */
final class PinnedSamModels {
 static final long MAX=40L*1024*1024;
 static final Object LOCK=new Object();
 private final File root;
 PinnedSamModels(File root){this.root=root;}
 private static String expected(boolean encoder){return encoder?SamMaskMath.ENC_SHA:SamMaskMath.DEC_SHA;}
 File file(boolean encoder){return new File(root,encoder?"encoder.onnx":"decoder.onnx");}
 boolean present(){return file(true).isFile()&&file(false).isFile();}
 static String digest(InputStream in,OutputStream out,long limit,BooleanSupplier cancel)throws Exception{
  MessageDigest md=MessageDigest.getInstance("SHA-256");byte[] b=new byte[65536];long total=0;int n;
  while((n=in.read(b))!=-1){ImageMaskEngine.check(cancel);if(n>limit-total)throw new IOException("Model exceeds size limit");total+=n;md.update(b,0,n);if(out!=null)out.write(b,0,n);}
  ImageMaskEngine.check(cancel);if(total==0)throw new IOException("Empty model");StringBuilder s=new StringBuilder();for(byte v:md.digest())s.append(String.format(java.util.Locale.ROOT,"%02x",v&255));return s.toString();
 }
 void install(boolean encoder,InputStream input,BooleanSupplier cancel)throws Exception{
  synchronized(LOCK){
   if(input==null)throw new IOException("Cannot read model");
   if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Model directory");
   if(root.getUsableSpace()<MAX+128L*1024*1024)throw new IOException("Not enough storage");
   File temp=File.createTempFile("sam-",".tmp",root);
   try{
    String sha;try(FileOutputStream out=new FileOutputStream(temp)){sha=digest(input,out,MAX,cancel);out.getFD().sync();}
    if(!expected(encoder).equals(sha))throw new IOException("Wrong pinned MobileSAM file (SHA-256)");
    ImageMaskEngine.check(cancel);Files.move(temp.toPath(),file(encoder).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
   }finally{temp.delete();}
  }
 }
 File verify(boolean encoder,BooleanSupplier cancel)throws Exception{
  File f=file(encoder);if(!f.isFile()||f.length()<1||f.length()>MAX)throw new IOException("Import the pinned MobileSAM encoder and decoder first");
  try(InputStream in=new FileInputStream(f)){if(!expected(encoder).equals(digest(in,null,MAX,cancel)))throw new IOException("Model SHA-256 mismatch");}
  return f;
 }
}