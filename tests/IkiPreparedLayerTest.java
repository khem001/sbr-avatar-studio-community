package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Arrays;
public final class IkiPreparedLayerTest{
 static void check(boolean b){if(!b)throw new AssertionError();}
 static BufferedInputStream stream(byte[] b){return new BufferedInputStream(new ByteArrayInputStream(b));}
 interface Run{void go()throws Exception;}
 static void rejects(Run r)throws Exception{try{r.go();throw new AssertionError("Accepted invalid input");}catch(IOException expected){}}
 public static void main(String[] args)throws Exception{
  File dest=Files.createTempFile("sbr-prepared-test",".tmp").toFile();
  try{
   byte[] psd={'8','B','P','S',0,1};
   try(BufferedInputStream in=stream(psd)){check(IkiLayerBundle.isPsd(in));check(Arrays.equals(psd,in.readAllBytes()));}
   // Short files and wrong magic must not consume any bytes.
   for(byte[] invalid:new byte[][]{ {},{'8'},{'8','B'},{'8','B','P'},{'8','B','P','X'},{'X','B','P','S'} }){
    try(BufferedInputStream in=stream(invalid)){check(!IkiLayerBundle.isPsd(in));check(Arrays.equals(invalid,in.readAllBytes()));}
   }
   // Staging only; the browser validates the actual aligned layer contents.
   byte[] json=" \n{\"format\":\"sbrlayers/1\",\"layers\":[]}".getBytes(StandardCharsets.UTF_8);
   try(BufferedInputStream in=stream(json)){check(!IkiLayerBundle.isPsd(in));IkiLayerBundle.stagePrepared(in,dest,()->true);}
   check(Arrays.equals(json,Files.readAllBytes(dest.toPath())));
   rejects(()->{try(BufferedInputStream in=stream(psd)){IkiLayerBundle.stagePrepared(in,dest,()->true);}});check(!dest.exists());
   rejects(()->{try(BufferedInputStream in=stream(json)){IkiLayerBundle.stagePrepared(in,dest,()->false);}});check(!dest.exists());
   // Generate over-limit bytes on demand; do not allocate a 44 MiB test array.
   InputStream large=new InputStream(){long n=IkiLayerBundle.MAX+1;boolean first=true;
    @Override public int read(){if(n--<=0)return -1;if(first){first=false;return '{';}return ' ';}
    @Override public int read(byte[] b,int off,int len){if(n<=0)return -1;int count=(int)Math.min(n,len);Arrays.fill(b,off,off+count,(byte)' ');if(first){b[off]='{';first=false;}n-=count;return count;}
   };
   rejects(()->{try(BufferedInputStream in=new BufferedInputStream(large)){IkiLayerBundle.stagePrepared(in,dest,()->true);}});check(!dest.exists());
   System.out.println("Prepared layer staging: PSD detection, exact bytes, cancellation, unsupported input and size bound passed");
  }finally{dest.delete();}
 }
}
