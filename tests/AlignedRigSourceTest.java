package com.sbr.avatar;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
public class AlignedRigSourceTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static byte[] zip(String... names)throws Exception{
  ByteArrayOutputStream png=new ByteArrayOutputStream(),out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB),"png",png);
  try(ZipOutputStream z=new ZipOutputStream(out)){for(String n:names){z.putNextEntry(new ZipEntry(n));z.write(png.toByteArray());z.closeEntry();}}
  return out.toByteArray();
 }
 static void rejects(String... names)throws Exception{try{AlignedRigSource.read(new ByteArrayInputStream(zip(names)));throw new AssertionError("Accepted invalid ZIP");}catch(IOException expected){}}
 public static void main(String[] args)throws Exception{
  ok(AlignedRigSource.read(new ByteArrayInputStream(zip("body.png","face.png","eyeL.png","eyeR.png","mouth.png"))).size()==5);
  rejects("body.png");rejects("../body.png");rejects("other.png");rejects("body.png","face.png","eyeL.png","eyeR.png","mouth.png","script.js");
  ByteArrayOutputStream mixed=new ByteArrayOutputStream();
  try(ZipOutputStream z=new ZipOutputStream(mixed)){
   for(String name:new String[]{"body","face","eyeL","eyeR","mouth"}){
    ByteArrayOutputStream png=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(name.equals("mouth")?17:16,16,BufferedImage.TYPE_INT_ARGB),"png",png);
    z.putNextEntry(new ZipEntry(name+".png"));z.write(png.toByteArray());z.closeEntry();
   }
  }
  try{AlignedRigSource.read(new ByteArrayInputStream(mixed.toByteArray()));throw new AssertionError("Mixed canvas accepted");}catch(IOException expected){}
  int[] bounds={5,4,0,0};
  AlignedRigSource.includeAlphaRow(bounds,0,new int[]{0,0x00ffffff,0,0,0});ok(Arrays.equals(bounds,new int[]{5,4,0,0}));
  AlignedRigSource.includeAlphaRow(bounds,1,new int[]{0,0x01000000,0,0xff123456,0});ok(Arrays.equals(bounds,new int[]{1,1,4,2}));
  AlignedRigSource.includeAlphaRow(bounds,3,new int[]{0x80000000,0,0,0,0x02000000});ok(Arrays.equals(bounds,new int[]{0,1,5,4}));
  double[] p=AlignedRigSource.place(1000,2000,100,200,900,1800);ok(Math.abs(p[0]-64)<.001&&Math.abs(p[1]-33)<.001&&Math.abs(p[2]-132)<.001&&Math.abs(p[3]-264)<.001);
  p=AlignedRigSource.place(2048,2048,2047,2047,2048,2048);ok(p[0]+p[2]<=260.001&&p[1]+p[3]<=330.001);
  try{AlignedRigSource.place(10,10,0,0,11,10);throw new AssertionError();}catch(IllegalArgumentException expected){}
  ok(AlignedRigSource.grid("face")==8&&AlignedRigSource.grid("body")==4);
  System.out.println("Aligned Rig source checks passed");
 }
}
