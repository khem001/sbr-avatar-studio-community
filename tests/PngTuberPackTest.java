package com.sbr.avatar;
import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.util.zip.*;
public class PngTuberPackTest {
 static byte[] image(int w,int h)throws Exception{ByteArrayOutputStream b=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB),"png",b);return b.toByteArray();}
 static void reject(byte[] data)throws Exception{try{PngTuberPack.read(new ByteArrayInputStream(data));throw new AssertionError("expected rejection");}catch(IOException expected){}}
 public static void main(String[] args)throws Exception{
  byte[] png=image(8,8);byte[][] images={png,png,png,png};ByteArrayOutputStream out=new ByteArrayOutputStream();PngTuberPack.write(images,out);
  byte[][] read=PngTuberPack.read(new ByteArrayInputStream(out.toByteArray()));if(read.length!=4||!PngTuberPack.html(read).contains("window.setPose"))throw new AssertionError();
  ByteArrayOutputStream bad=new ByteArrayOutputStream();try(ZipOutputStream z=new ZipOutputStream(bad)){z.putNextEntry(new ZipEntry("../evil.png"));z.write(png);z.closeEntry();}reject(bad.toByteArray());
  out.reset();PngTuberPack.write(new byte[][]{png,png,png,image(9,8)},out);reject(out.toByteArray());reject(new byte[]{1,2,3});
  System.out.println("PNGTuber archive tests passed");
 }
}
