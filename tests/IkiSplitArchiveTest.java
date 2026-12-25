package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

public final class IkiSplitArchiveTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Action{void run()throws Exception;}
 static void reject(Action a)throws Exception{try{a.run();throw new AssertionError("expected rejection");}catch(IOException expected){}}
 static byte[] png(int rgb)throws Exception{
  BufferedImage img=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);for(int y=0;y<16;y++)for(int x=0;x<16;x++)img.setRGB(x,y,rgb);
  ByteArrayOutputStream out=new ByteArrayOutputStream();ImageIO.write(img,"PNG",out);return out.toByteArray();
 }
 static IkiSplitArchive.Page page(byte[] png)throws Exception{
  StringBuilder h=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(png))h.append(String.format(Locale.ROOT,"%02x",b&255));
  return new IkiSplitArchive.Page(h.toString(),png.length,16,16);
 }
 public static void main(String[] args)throws Exception{
  IkiSplitArchive.requireDeviceBudget(8,32_000_000,false);
  IkiSplitArchive.requireDeviceBudget(16,64_000_000,true);
  reject(()->IkiSplitArchive.requireDeviceBudget(9,1,false));
  reject(()->IkiSplitArchive.requireDeviceBudget(1,32_000_001,false));
  reject(()->IkiSplitArchive.requireDeviceBudget(17,1,true));
  reject(()->IkiSplitArchive.requireDeviceBudget(1,64_000_001,true));
  File root=Files.createTempDirectory("split-proof").toFile();
  try{
   byte[] a=png(0xff9944aa),b=png(0xff117733),descriptor="{\"format\":\"sbr-texture-model/1\",\"model\":{},\"textures\":[]}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
   IkiSplitArchive.Page pa=page(a),pb=page(b);List<IkiSplitArchive.Page> pages=List.of(pa,pb);
   IkiSplitArchive.Source source=p->new ByteArrayInputStream(p==pa?a:b);
   File file=new File(root,"proof.zip");IkiSplitArchive.write(file,descriptor,pages,source,()->false);
   IkiSplitArchive.verify(file,descriptor,pages,()->false);
   try(ZipFile zip=new ZipFile(file)){ok(Arrays.equals(a,zip.getInputStream(zip.getEntry(pa.path())).readAllBytes()));ok(Arrays.equals(b,zip.getInputStream(zip.getEntry(pb.path())).readAllBytes()));}
   reject(()->IkiSplitArchive.write(file,descriptor,pages,source,()->false));
   // The actual archive writer consumes the same adapter used by the
   // Android bridge: exact sequential chunks, no staging PNG files.
   File streamed=new File(root,"streamed.zip");
   Map<String,Long> received=new HashMap<>();
   IkiSplitArchive.Source chunks=p->{
    byte[] data=p==pa?a:b;
    received.put(p.hash,0L);
    return IkiSplitArchive.chunkStream(p.bytes,7,(offset,length)->{
     ok(offset==received.get(p.hash));ok(length<=7&&length>0);
     received.put(p.hash,offset+length);
     return Arrays.copyOfRange(data,(int)offset,(int)offset+length);
    },()->false);
   };
   IkiSplitArchive.write(streamed,descriptor,pages,chunks,()->false);
   IkiSplitArchive.verify(streamed,descriptor,pages,()->false);
   ok(received.get(pa.hash)==pa.bytes&&received.get(pb.hash)==pb.bytes);
   try(ZipFile zip=new ZipFile(streamed)){
    ok(Arrays.equals(a,zip.getInputStream(zip.getEntry(pa.path())).readAllBytes()));
    ok(Arrays.equals(b,zip.getInputStream(zip.getEntry(pb.path())).readAllBytes()));
   }
   try(InputStream stream=IkiSplitArchive.chunkStream(5,2,(offset,n)->Arrays.copyOfRange(new byte[]{1,2,3,4,5},(int)offset,(int)offset+n),()->false)){
    byte[] rest=new byte[4];
    try{stream.read(rest,1,Integer.MAX_VALUE);throw new AssertionError("expected bounds rejection");}catch(IndexOutOfBoundsException expected){}
    ok(stream.read(rest,4,0)==0);
    ok(stream.read()==1);new DataInputStream(stream).readFully(rest);
    ok(Arrays.equals(rest,new byte[]{2,3,4,5}));ok(stream.read()==-1);
   }
   reject(()->IkiSplitArchive.chunkStream(1,24577,(offset,n)->new byte[n],()->false));
   try(InputStream stream=IkiSplitArchive.chunkStream(5,2,(offset,n)->new byte[n-1],()->false)){reject(()->stream.read());}
   File interrupted=new File(root,"interrupted.zip");
   reject(()->IkiSplitArchive.write(interrupted,descriptor,pages,p->IkiSplitArchive.chunkStream(p.bytes,7,(offset,n)->{
    if(offset>=7)throw new InterruptedIOException("simulated bridge cancellation");
    return Arrays.copyOfRange(p==pa?a:b,(int)offset,(int)offset+n);
   },()->false),()->false));
   ok(!interrupted.exists());
   File shortChunk=new File(root,"short-chunk.zip");
   reject(()->IkiSplitArchive.write(shortChunk,descriptor,pages,p->IkiSplitArchive.chunkStream(p.bytes,7,(offset,n)->new byte[n-1],()->false),()->false));
   ok(!shortChunk.exists());
   File corruptStream=new File(root,"corrupt-stream.zip");byte[] damaged=a.clone();damaged[damaged.length-1]^=1;
   reject(()->IkiSplitArchive.write(corruptStream,descriptor,pages,p->IkiSplitArchive.chunkStream(p.bytes,7,(offset,n)->Arrays.copyOfRange(p==pa?damaged:b,(int)offset,(int)offset+n),()->false),()->false));
   ok(!corruptStream.exists());
   IkiSplitArchive.write(interrupted,descriptor,pages,chunks,()->false);
   IkiSplitArchive.verify(interrupted,descriptor,pages,()->false);
   // The destination may be occupied after initial admission, while pages
   // are being verified. Exclusive reservation must preserve that file.
   File race=new File(root,"race.zip");byte[] sentinel={11,22,33};
   reject(()->IkiSplitArchive.write(race,descriptor,pages,p->{
    if(!race.exists())Files.write(race.toPath(),sentinel,StandardOpenOption.CREATE_NEW);
    return source.open(p);
   },()->false));
   ok(Arrays.equals(sentinel,Files.readAllBytes(race.toPath())));
   // Cancellation after the writer reserves its own target must release it.
   File cancelled=new File(root,"cancelled.zip");
   reject(()->IkiSplitArchive.write(cancelled,descriptor,pages,source,cancelled::exists));
   ok(!cancelled.exists());
   IkiSplitArchive.write(cancelled,descriptor,pages,source,()->false);
   IkiSplitArchive.verify(cancelled,descriptor,pages,()->false);
   File link=new File(root,"link.zip");Files.createSymbolicLink(link.toPath(),new File(root,"missing.zip").toPath());
   reject(()->IkiSplitArchive.write(link,descriptor,pages,source,()->false));
   ok(Files.isSymbolicLink(link.toPath())&&!new File(root,"missing.zip").exists());
   reject(()->IkiSplitArchive.verify(file,new byte[]{1},pages,()->false));
   reject(()->IkiSplitArchive.verify(file,descriptor,List.of(pa),()->false));
   File bad=new File(root,"bad.zip");byte[] corrupt=a.clone();corrupt[corrupt.length-1]^=1;
   reject(()->IkiSplitArchive.write(bad,descriptor,pages,p->new ByteArrayInputStream(p==pa?corrupt:b),()->false));ok(!bad.exists());
   reject(()->IkiSplitArchive.write(bad,descriptor,List.of(pa,pa),source,()->false));ok(!bad.exists());
   reject(()->IkiSplitArchive.write(bad,descriptor,pages,source,()->true));ok(!bad.exists());
   try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(bad))){
    for(String name:List.of(IkiSplitArchive.DESCRIPTOR,pa.path(),"../escape.png")){zip.putNextEntry(new ZipEntry(name));zip.write(name.equals(IkiSplitArchive.DESCRIPTOR)?descriptor:a);zip.closeEntry();}
   }
   reject(()->IkiSplitArchive.verify(bad,descriptor,pages,()->false));
   ok(Arrays.stream(root.listFiles()).noneMatch(f->f.getName().endsWith(".tmp")));
   System.out.println("Split archive: exact PNG roundtrip, CRC/hash, path, cancellation and no-overwrite passed");
  }finally{for(File f:root.listFiles())f.delete();root.delete();}
 }
}
