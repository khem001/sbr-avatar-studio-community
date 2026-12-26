package com.sbr.avatar;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Deterministic synthetic RGBA test tiles; no user assets or external models. */
final class BenchmarkFixture {
 static final int SIZE=128,GRID=8;
 static final int WARMUP_MS=2000,MEASURE_MS=10000,FPS=30;
 static int count(int value){if(value!=24&&value!=64&&value!=128&&value!=198&&value!=262&&value!=320)throw new IllegalArgumentException("Unsupported benchmark count");return value;}
 static int version(int n){count(n);return n==320?14:n==262?13:n==198?12:n==128?5:3;}
 static int grid(int n){count(n);return n>=262?4:n==198?5:n==128?6:8;}
 static int fixtureVersion(int n){count(n);return n==320?5:n==262?4:n==198?3:n==128?2:1;}
 static int layerGrid(int n,int i){count(n);if(i<0||i>=n)throw new IllegalArgumentException("Layer index");return n==320?(i<12?5:i>=280?0:4):n==262?(i<12?5:i>=232?0:4):grid(n);}
 static int vertices(int n){int sum=0;for(int i=0;i<count(n);i++){int g=layerGrid(n,i);sum+=g==0?4:(g+1)*(g+1);}return sum;}
 static int triangles(int n){int sum=0;for(int i=0;i<count(n);i++){int g=layerGrid(n,i);sum+=g==0?2:2*g*g;}return sum;}
 static int maskSource(int n,int i){return n==320?(i>=32&&i<82?8+(i-32)*20/50:-1):n==262?(i>=32&&i<69?8+(i-32)*16/37:-1):i==5?2:-1;}
 static boolean reverseMask(int n,int i){return i>=32&&(n==320?i<46:n==262&&i<42);}
 static int maskCount(int n){count(n);return n==320?50:n==262?37:1;}
 static void chunk(DataOutputStream out,String kind,byte[] data)throws IOException{
  byte[] type=kind.getBytes(java.nio.charset.StandardCharsets.US_ASCII);CRC32 crc=new CRC32();crc.update(type);crc.update(data);out.writeInt(data.length);out.write(type);out.write(data);out.writeInt((int)crc.getValue());
 }
 static byte[] png(int index)throws IOException{
  ByteArrayOutputStream bytes=new ByteArrayOutputStream(),header=new ByteArrayOutputStream(),compressed=new ByteArrayOutputStream();
  try(DataOutputStream h=new DataOutputStream(header)){h.writeInt(SIZE);h.writeInt(SIZE);h.write(new byte[]{8,6,0,0,0});}
  try(DeflaterOutputStream z=new DeflaterOutputStream(compressed)){
   byte[] row=new byte[1+SIZE*4];for(int y=0;y<SIZE;y++){for(int x=0;x<SIZE;x++){int i=1+x*4;row[i]=(byte)(40+(index*23+x/8)%200);row[i+1]=(byte)(30+(index*41+y/8)%220);row[i+2]=(byte)(80+(index*17+(x+y)/8)%170);row[i+3]=(byte)(x<8||y<8?0:x<12||y<12?112:230);}z.write(row);}
  }
  try(DataOutputStream out=new DataOutputStream(bytes)){out.write(new byte[]{(byte)137,80,78,71,13,10,26,10});chunk(out,"IHDR",header.toByteArray());chunk(out,"IDAT",compressed.toByteArray());chunk(out,"IEND",new byte[0]);}
  return bytes.toByteArray();
 }
 static String model(int n)throws IOException{
  count(n);String[] kinds={"body","face","eyeL","eyeR","mouth","accessory","hairFront","neck"};int version=version(n);StringBuilder b=new StringBuilder("{\"version\":"+version+",\"layers\":[");
  for(int i=0;i<n;i++){if(i>0)b.append(',');String k=i<8?kinds[i]:"accessory";int cols=n>=262?20:n==198?18:n==128?16:8,spacing=n>=262?13:n==198?14:n==128?16:30,width=n>=262?11:n==198?12:n==128?14:25;
   int origin=n>=262?2:n>=128?3:10,rowStep=n==320?19:n==262?22:n==198?28:36,height=n>=262?20:n==198?26:30;
   int mask=maskSource(n,i),slot=mask>=0?mask:i,x=origin+(slot%cols)*spacing,y=10+(slot/cols)*rowStep,grid=layerGrid(n,i);
   b.append("{\"id\":\"layer").append(i).append("\",\"kind\":\"").append(k).append("\",\"x\":").append(x).append(",\"y\":").append(y).append(",\"w\":").append(width).append(",\"h\":").append(height);
   if(grid==0)b.append(",\"mesh\":{\"uv\":[0,0,1,0,0,1,1,1],\"triangles\":[0,1,2,1,3,2]}");else b.append(",\"grid\":").append(grid);
   b.append(",\"png\":\"data:image/png;base64,").append(Base64.getEncoder().encodeToString(png(i))).append('"');
   if(mask>=0)b.append(",\"mask\":\"layer").append(mask).append('"');if(reverseMask(n,i))b.append(",\"reverseMask\":true");b.append('}');
  }return b.append("]}").toString();
 }
}
