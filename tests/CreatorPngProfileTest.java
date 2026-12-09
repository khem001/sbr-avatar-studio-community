package com.sbr.avatar;
import java.io.*;
import java.util.*;
import java.util.zip.*;
public final class CreatorPngProfileTest {
 static int checks;
 interface Action{void run()throws Exception;}
 static void ok(boolean b){if(!b)throw new AssertionError();checks++;}
 static void reject(Action a)throws Exception{try{a.run();}catch(IOException expected){checks++;return;}throw new AssertionError();}
 // Real RGBA PNG, compressed scanlines streamed without allocating a decoded bitmap.
 static byte[] png(int w,int h,int padding)throws Exception{
  ByteArrayOutputStream file=new ByteArrayOutputStream();DataOutputStream d=new DataOutputStream(file);
  d.write(new byte[]{(byte)137,80,78,71,13,10,26,10});
  ByteArrayOutputStream head=new ByteArrayOutputStream();DataOutputStream hdr=new DataOutputStream(head);
  hdr.writeInt(w);hdr.writeInt(h);hdr.write(new byte[]{8,6,0,0,0});chunk(d,"IHDR",head.toByteArray());
  if(padding>0)chunk(d,"vpAg",new byte[padding]);
  ByteArrayOutputStream compressed=new ByteArrayOutputStream();try(DeflaterOutputStream z=new DeflaterOutputStream(compressed)){byte[] row=new byte[1+w*4];for(int y=0;y<h;y++)z.write(row);}
  chunk(d,"IDAT",compressed.toByteArray());chunk(d,"IEND",new byte[0]);return file.toByteArray();
 }
 static void chunk(DataOutputStream d,String kind,byte[] b)throws Exception{
  byte[] tag=kind.getBytes("US-ASCII");CRC32 crc=new CRC32();crc.update(tag);crc.update(b);d.writeInt(b.length);d.write(tag);d.write(b);d.writeInt((int)crc.getValue());
 }
 public static void main(String[] args)throws Exception{
  byte[] small=png(32,32,0);ok(PngLayer.inspect(small)==1024&&PngLayer.inspectCreator(small)==1024);
  byte[] hd=png(4096,4096,0);ok(PngLayer.inspectCreator(hd)==16777216L);reject(()->PngLayer.inspect(hd));
  byte[] tooWide=png(4097,1,0);reject(()->PngLayer.inspectCreator(tooWide));
  byte[] big=png(8,8,5*1024*1024);ok(PngLayer.inspectCreator(big)==64);reject(()->PngLayer.inspect(big));
  ok(MeshRevision.validHash(MeshRevision.hashCreatorTexture(new ByteArrayInputStream(big))));
  reject(()->MeshRevision.hash(new ByteArrayInputStream(big)));
  byte[] bad=hd.clone();bad[bad.length-1]^=1;reject(()->PngLayer.inspectCreator(bad));
  reject(()->PngLayer.inspectCreator(new byte[PngLayer.CREATOR_MAX_BYTES+1]));
  reject(()->PngLayer.inspectCreator(null));
  System.out.println("CreatorPngProfileTest: "+checks+" checks passed");
 }
}
