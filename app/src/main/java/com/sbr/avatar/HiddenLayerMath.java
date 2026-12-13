package com.sbr.avatar;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
/** Conservative, bounded candidate hole: transparent target next to observed target,
 * covered by explicitly selected occluder. Never infer a hidden silhouette. */
final class HiddenLayerMath {
 static byte[] candidate(byte[] target,byte[] occluder,int w,int h,int radius,BooleanSupplier cancel)throws IOException{
  int n=ImageMaskEngine.count(w,h);
  if(target==null||occluder==null||target.length!=n||occluder.length!=n||radius<1||radius>32)throw new IOException("Hidden layer input");
  byte[] d=new byte[n];Arrays.fill(d,(byte)(radius+1));int visible=0;
  for(int i=0;i<n;i++){if((i&4095)==0)ImageMaskEngine.check(cancel);if((target[i]&255)>32){d[i]=0;visible++;}}
  if(visible<32)throw new IOException("Too little observed target");
  for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);for(int x=0;x<w;x++){int i=y*w+x,v=d[i]&255;if(x>0)v=Math.min(v,(d[i-1]&255)+1);if(y>0)v=Math.min(v,(d[i-w]&255)+1);d[i]=(byte)v;}}
  for(int y=h-1;y>=0;y--){ImageMaskEngine.check(cancel);for(int x=w-1;x>=0;x--){int i=y*w+x,v=d[i]&255;if(x+1<w)v=Math.min(v,(d[i+1]&255)+1);if(y+1<h)v=Math.min(v,(d[i+w]&255)+1);d[i]=(byte)v;}}
  int count=0;for(int i=0;i<n;i++){if((i&4095)==0)ImageMaskEngine.check(cancel);boolean add=(target[i]&255)==0&&(occluder[i]&255)>32&&(d[i]&255)<=radius;d[i]=(byte)(add?255:0);if(add)count++;}
  if(count<8||count>visible/2||count>n/2)throw new IOException("Candidate hole empty or too large; use manual mask");
  return d;
 }
 static int count(byte[] mask){int n=0;for(byte v:mask)if(v!=0)n++;return n;}
 static void verifyRow(int[] before,int[] after,byte[] hole,int offset)throws IOException{
  if(before.length!=after.length||offset<0||offset>hole.length-before.length)throw new IOException("Reconstruction row");
  for(int x=0;x<before.length;x++)if((hole[offset+x]&255)==0?before[x]!=after[x]:(before[x]>>>24)!=0||(after[x]>>>24)!=255)throw new IOException("Reconstruction modified protected pixels");
 }
}
