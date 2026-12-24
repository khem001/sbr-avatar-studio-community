package com.sbr.avatar;
import java.io.*;
import java.util.*;
public final class PsdRigSourceTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static void block(DataOutputStream d,byte[] bytes)throws IOException{d.writeInt(bytes.length);d.write(bytes);}
 static byte[] fixture(boolean rle,boolean bad)throws IOException{
  return fixture(rle,bad,new String[]{"body","face","eyeL","eyeR","mouth"});
 }
 static byte[] fixture(boolean rle,boolean bad,String[] names)throws IOException{return fixture(rle?1:0,bad,names);}
 static byte[] zipped(int mode,int value,boolean bad)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();try(java.util.zip.DeflaterOutputStream z=new java.util.zip.DeflaterOutputStream(b)){z.write(mode==3?new byte[]{(byte)value,1,(byte)value,1}:new byte[]{(byte)value,(byte)(value+1),(byte)value,(byte)(value+1)});if(bad)z.write(5);}return b.toByteArray();}
 static byte[] fixture(int mode,boolean bad,String[] names)throws IOException{boolean rle=mode==1;ByteArrayOutputStream records=new ByteArrayOutputStream();DataOutputStream r=new DataOutputStream(records);
  r.writeShort(names.length);
  for(String name:names){
   r.writeInt(1);r.writeInt(1);r.writeInt(3);r.writeInt(3);r.writeShort(4);
   int[] ids={0,1,2,-1},vals={0x12,0x34,0x56,0x80};for(int j=0;j<ids.length;j++){r.writeShort(ids[j]);r.writeInt(mode>=2?2+zipped(mode,vals[j],bad).length:rle?10:6);}
   r.writeBytes("8BIMnorm");r.writeByte(255);r.writeByte(0);r.writeByte(0);r.writeByte(0);
   ByteArrayOutputStream ex=new ByteArrayOutputStream();DataOutputStream e=new DataOutputStream(ex);
   e.writeInt(0);e.writeInt(0);e.writeByte(name.length());e.writeBytes(name);for(int j=0;j<(4-(name.length()+1)%4)%4;j++)e.writeByte(0);block(r,ex.toByteArray());
  }
  for(String name:names)for(int value:new int[]{0x12,0x34,0x56,0x80}){
   r.writeShort(mode);
   if(mode>=2)r.write(zipped(mode,value,bad));
   else if(rle){r.writeShort(2);r.writeShort(2);for(int y=0;y<2;y++){r.writeByte(bad?-2:-1);r.writeByte(value);}}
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
  PsdRigSource.Document semantic=PsdRigSource.readSemantic(new ByteArrayInputStream(fixture(false,false,new String[]{"face","eyewhite-l","eyewhite-r","mouth"})));ok(semantic.layers.size()==4);
  byte[] largeCanvas=fixture(false,false,new String[]{"face","eyewhite-l","eyewhite-r","mouth"});
  java.nio.ByteBuffer.wrap(largeCanvas).putInt(14,4096).putInt(18,4096);
  PsdRigSource.Document high=PsdRigSource.readSemantic(new ByteArrayInputStream(largeCanvas),true);
  ok(high.width==4096&&high.height==4096);
  PsdRigSource.Layer highFace=high.layers.get("face");
  ok(Arrays.equals(highFace.outputFrame(high.width,high.height,true),new int[]{1,1,2,2}));
  ok(Arrays.equals(highFace.outputFrame(high.width,high.height,false),new int[]{0,0,4096,4096}));
  for(int pixel:high.pixels(highFace))ok(pixel==0x80123456);
  try{PsdRigSource.readSemantic(new ByteArrayInputStream(largeCanvas));throw new AssertionError("default profile accepted 4096");}catch(IOException expected){}
  java.nio.ByteBuffer.wrap(largeCanvas).putInt(18,4097);
  try{PsdRigSource.readSemantic(new ByteArrayInputStream(largeCanvas),true);throw new AssertionError("oversize canvas accepted");}catch(IOException expected){}
  try{PsdRigSource.read(new ByteArrayInputStream(fixture(false,false,new String[]{"face","eyewhite-l","eyewhite-r","mouth"})));throw new AssertionError("legacy parser changed");}catch(IOException expected){}
  ok(IkiPsdRoles.role("eyewhite-l").equals("eye_L")&&IkiPsdRoles.role("neck").equals("extra_body_neck")&&IkiPsdRoles.role("iris_R").equals("iris_R"));
  ok(IkiPsdRoles.role("eyewear").equals("extra_head_eyewear"));
  ok(IkiPsdRoles.role("Front   Hair").equals("hair_front"));
  IkiPsdRoles.require(Set.of("face","eye_L","eye_R","mouth_inner","lip_lower","lip_upper","mouth_teeth"));
  for(Set<String> bad:Arrays.asList(Set.of("face","eye_L","eye_R","mouth","lip_upper"),Set.of("face","eye_L","eye_R","mouth","mouth_teeth"),Set.of("face","eye_L","eye_R","mouth_inner","lip_upper"))){
   try{IkiPsdRoles.require(bad);throw new AssertionError("Invalid lip set accepted");}catch(IOException expected){}
  }
  ok(IkiPsdRoles.role("topwear").equals("extra_body_topwear"));
  ok(IkiPsdRoles.role("ears-l").equals("extra_ear_ears_L"));
  try{IkiPsdRoles.role("unknown");throw new AssertionError("unsupported layer accepted");}catch(IOException expected){}
  for(int mode:new int[]{2,3}){
   String[] names={"face","eyewhite-l","eyewhite-r","mouth"};
   PsdRigSource.Document zip=PsdRigSource.readSemantic(new ByteArrayInputStream(fixture(mode,false,names)));
   int[] pixels=zip.pixels(zip.layers.get("face"));ok(pixels[0]==0x80123456&&pixels[1]==0x81133557&&pixels[2]==pixels[0]&&pixels[3]==pixels[1]);
   try{PsdRigSource.Document badZip=PsdRigSource.readSemantic(new ByteArrayInputStream(fixture(mode,true,names)));badZip.pixels(badZip.layers.get("face"));throw new AssertionError("ZIP overflow accepted");}catch(IOException expected){}
   try{PsdRigSource.read(new ByteArrayInputStream(fixture(mode,false,new String[]{"body","face","eyeL","eyeR","mouth"})));throw new AssertionError("legacy ZIP gate changed");}catch(IOException expected){}
  }
  // Synthetic PSD using the same pixel-layer writer as See-through.
  for(String path:args)try(InputStream in=new FileInputStream(path)){
   PsdRigSource.Document psd=PsdRigSource.readSemantic(in);ok(psd.width==128&&psd.height==128);
   PsdRigSource.Layer eye=psd.layers.get("eyewhite-l");ok(eye!=null&&eye.left==74&&eye.top==45);
   for(int pixel:psd.pixels(eye))ok(pixel==0xffc8643c);
   for(int pixel:psd.pixels(psd.layers.get("mouth")))ok((pixel>>>24)==64);
  }
  System.out.println("PSD restricted raster checks passed");
 }
}
