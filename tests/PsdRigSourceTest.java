package com.sbr.avatar;
import java.io.*;
import java.util.*;
public final class PsdRigSourceTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static void block(DataOutputStream d,byte[] bytes)throws IOException{d.writeInt(bytes.length);d.write(bytes);}
 static byte[] fixture(boolean rle,boolean bad)throws IOException{
  String[] names={"body","face","eyeL","eyeR","mouth"};ByteArrayOutputStream records=new ByteArrayOutputStream();DataOutputStream r=new DataOutputStream(records);
  r.writeShort(names.length);
  for(String name:names){
   r.writeInt(1);r.writeInt(1);r.writeInt(3);r.writeInt(3);r.writeShort(4);
   for(int id:new int[]{0,1,2,-1}){r.writeShort(id);r.writeInt(rle?10:6);}
   r.writeBytes("8BIMnorm");r.writeByte(255);r.writeByte(0);r.writeByte(0);r.writeByte(0);
   ByteArrayOutputStream ex=new ByteArrayOutputStream();DataOutputStream e=new DataOutputStream(ex);
   e.writeInt(0);e.writeInt(0);e.writeByte(name.length());e.writeBytes(name);for(int j=0;j<(4-(name.length()+1)%4)%4;j++)e.writeByte(0);block(r,ex.toByteArray());
  }
  for(String name:names)for(int value:new int[]{0x12,0x34,0x56,0x80}){
   r.writeShort(rle?1:0);
   if(rle){r.writeShort(2);r.writeShort(2);for(int y=0;y<2;y++){r.writeByte(bad?-2:-1);r.writeByte(value);}}
   else for(int x=0;x<4;x++)r.writeByte(value);
  }
  if(records.size()%2!=0)r.writeByte(0);
  ByteArrayOutputStream sec=new ByteArrayOutputStream();DataOutputStream s=new DataOutputStream(sec);block(s,records.toByteArray());s.writeInt(0);
  ByteArrayOutputStream out=new ByteArrayOutputStream();DataOutputStream d=new DataOutputStream(out);
  d.writeBytes("8BPS");d.writeShort(1);d.write(new byte[6]);d.writeShort(4);d.writeInt(4);d.writeInt(4);d.writeShort(8);d.writeShort(3);d.writeInt(0);d.writeInt(0);block(d,sec.toByteArray());return out.toByteArray();
 }
 public static void main(String[] args)throws Exception{
  for(boolean rle:new boolean[]{false,true}){PsdRigSource.Document d=PsdRigSource.read(new ByteArrayInputStream(fixture(rle,false)));ok(d.layers.size()==5&&d.width==4);for(int p:d.pixels(d.layers.get("eyeL")))ok(p==0x80123456);}
  try{PsdRigSource.Document d=PsdRigSource.read(new ByteArrayInputStream(fixture(true,true)));d.pixels(d.layers.get("body"));throw new AssertionError("bad RLE accepted");}catch(IOException expected){}
  byte[] broken=fixture(false,false);try{PsdRigSource.read(new ByteArrayInputStream(Arrays.copyOf(broken,broken.length-3)));throw new AssertionError("truncation accepted");}catch(IOException expected){}
  System.out.println("PSD restricted raster checks passed");
 }
}
