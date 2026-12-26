package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
public final class TextureArchiveTest {
 static int checks;
 interface Action{void run()throws Exception;}
 static void ok(boolean b){if(!b)throw new AssertionError();checks++;}
 static void reject(Action a)throws Exception{try{a.run();}catch(IOException expected){checks++;return;}throw new AssertionError("Invalid archive accepted");}
 static byte[] png(int color)throws Exception{BufferedImage image=new BufferedImage(2,2,BufferedImage.TYPE_INT_ARGB);image.setRGB(0,0,color);ByteArrayOutputStream out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);return out.toByteArray();}
 static void entry(ZipOutputStream z,String name,byte[] data)throws Exception{z.putNextEntry(new ZipEntry(name));z.write(data);z.closeEntry();}
 public static void main(String[] args)throws Exception{
  Path dir=Files.createTempDirectory("sbr-texture");File f=dir.resolve("pack.zip").toFile();
  try{
   byte[] a=png(0xff112233),b=png(0xff334455);String h=MeshRevision.hash(new ByteArrayInputStream(a)),j=MeshRevision.hash(new ByteArrayInputStream(b));
   Map<String,byte[]> map=new HashMap<>();map.put(h,a);map.put(j,b);
   TextureArchive.write(f,"{\"name\":\"ทดสอบ\"}","{\"mesh\":1}",map,()->false);
   TextureArchive.Data d=TextureArchive.load(f,()->false);
   ok(d.meta.equals("{\"name\":\"ทดสอบ\"}")&&d.geometry.equals("{\"mesh\":1}"));
   ok(d.textures.size()==2&&Arrays.equals(d.textures.get(h),a)&&Arrays.equals(d.textures.get(j),b));
   reject(()->TextureArchive.load(f,()->true));
   Map<String,byte[]> wrong=new HashMap<>();wrong.put(h,b);reject(()->TextureArchive.write(f,"{}","{}",wrong,()->false));
   ok(TextureArchive.load(f,()->false).textures.size()==2);
   try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(f))){entry(z,"draft.json","{}".getBytes());entry(z,"geometry.json","{}".getBytes());entry(z,"../"+h+".png",a);}
   reject(()->TextureArchive.load(f,()->false));
   try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(f))){entry(z,"draft.json","{}".getBytes());entry(z,"geometry.json","{}".getBytes());entry(z,"textures/"+h+".png",b);}
   reject(()->TextureArchive.load(f,()->false));
   try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(f))){entry(z,"draft.json","{}".getBytes());entry(z,"geometry.json","{}".getBytes());entry(z,"textures/"+h+".png",new byte[PngLayer.MAX_BYTES+1]);}
   reject(()->TextureArchive.load(f,()->false));
   byte[] descriptor=new byte[3*65536+17];new Random(17).nextBytes(descriptor);
   try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(f))){entry(z,"model.json",descriptor);}
   try(ZipFile zip=new ZipFile(f)){
    ZipEntry modelEntry=zip.getEntry("model.json");
    TextureArchive.verifyEntry(zip,modelEntry,descriptor,descriptor.length,()->false);ok(true);
    for(int offset:new int[]{0,65535,65536,descriptor.length-1}){
     byte[] altered=descriptor.clone();altered[offset]^=1;
     reject(()->TextureArchive.verifyEntry(zip,modelEntry,altered,descriptor.length,()->false));
    }
    reject(()->TextureArchive.verifyEntry(zip,modelEntry,Arrays.copyOf(descriptor,descriptor.length-1),descriptor.length,()->false));
    reject(()->TextureArchive.verifyEntry(zip,modelEntry,descriptor,descriptor.length-1,()->false));
    int[] steps={0};reject(()->TextureArchive.verifyEntry(zip,modelEntry,descriptor,descriptor.length,()->++steps[0]>=4));
    ZipEntry badCrc=new ZipEntry(modelEntry);badCrc.setCrc((modelEntry.getCrc()+1)&0xffffffffL);
    reject(()->TextureArchive.verifyEntry(zip,badCrc,descriptor,descriptor.length,()->false));
   }
   System.out.println("TextureArchiveTest: "+checks+" checks passed");
  }finally{Files.deleteIfExists(f.toPath());Files.deleteIfExists(dir);}
 }
}
