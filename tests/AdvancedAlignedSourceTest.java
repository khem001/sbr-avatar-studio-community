package com.sbr.avatar;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
public final class AdvancedAlignedSourceTest {
 static void ok(boolean x){if(!x)throw new AssertionError();}
 static byte[] png(int w,int h)throws Exception{ByteArrayOutputStream b=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB),"png",b);return b.toByteArray();}
 static byte[] zip(String... names)throws Exception{
  ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] p=png(16,16);
  try(ZipOutputStream z=new ZipOutputStream(b)){for(String n:names){z.putNextEntry(new ZipEntry(n));z.write(n.equals("body__different.png")?png(8,8):p);z.closeEntry();}}
  return b.toByteArray();
 }
 static AdvancedAlignedSource.Plan read(String... n)throws Exception{return AdvancedAlignedSource.read(new ByteArrayInputStream(zip(n)));}
 static void reject(String... n)throws Exception{try{read(n);throw new AssertionError("accepted invalid bundle");}catch(IOException expected){}}
 static AdvancedAlignedSource.Part part(AdvancedAlignedSource.Plan p,String id){for(AdvancedAlignedSource.Part a:p.parts)if(a.id.equals(id))return a;throw new AssertionError(id);}
 public static void main(String[] args)throws Exception{
  AdvancedAlignedSource.Plan p=read("irisL__top.png","hairFront__bangs.png","face.png","body.png","eyeL__top.png","eyeR.png","mouth.png","hairFront__side.png");
  ok(p.parts.size()==8&&p.missing.isEmpty()&&p.width==16&&p.height==16);
  ok(part(p,"irisL__top").mask.equals("eyeL__top"));ok(p.parts.indexOf(part(p,"eyeL__top"))<p.parts.indexOf(part(p,"irisL__top")));
  ok(read("body.png").missing.size()==4);
  ok(part(read("eyeL__one.png","irisL__other.png"),"irisL__other").mask.equals("eyeL__one"));
  reject("eyeL__a.png","eyeL__b.png","irisL__c.png");reject("irisL.png");reject("body.png","body__different.png");
  reject("body.png","body__A.png","body__a.png");reject("../body.png");reject("body__.png");reject("unknown.png");reject("face.jpg");reject();
  String[] many=new String[320];for(int i=0;i<many.length;i++)many[i]="hairFront__"+i+".png";
  p=read(many);ok(p.parts.size()==320&&p.vertices<=8192&&p.reduced>0);
  int sum=0;for(AdvancedAlignedSource.Part a:p.parts){ok(a.grid>=2&&a.grid<=8);sum+=(a.grid+1)*(a.grid+1);}ok(sum==p.vertices);
  String[] over=Arrays.copyOf(many,321);over[320]="body.png";reject(over);
  System.out.println("Advanced aligned ZIP: IDs, masks, missing kinds, canvas, ordering and budget checks passed");
 }
}
