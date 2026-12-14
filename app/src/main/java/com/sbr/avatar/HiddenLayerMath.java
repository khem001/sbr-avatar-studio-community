package com.sbr.avatar;
import java.io.*;
import java.util.function.BooleanSupplier;
/** Conservative, bounded candidate hole: transparent target next to observed target,
 * covered by explicitly selected occluder. Never infer a hidden silhouette. */
final class HiddenLayerMath {
 static byte[] candidate(byte[] target,byte[] occluder,int w,int h,int radius,BooleanSupplier cancel)throws IOException{
  int n=ImageMaskEngine.count(w,h);
  if(target==null||occluder==null||target.length!=n||occluder.length!=n||radius<1||radius>32)throw new IOException("Hidden layer input");
  int visible=0;
  for(int i=0;i<n;i++){if((i&4095)==0)ImageMaskEngine.check(cancel);if((target[i]&255)>32)visible++;}
  if(visible<32)throw new IOException("Too little observed target");
  // Geodesic distance through the selected occluder only. A detached
  // occluder island cannot be reached by jumping over transparent space.
  // Queue contains only newly visited occluded pixels, not all visible art.
  byte[] d=new byte[n];int[] queue=new int[n];int head=0,tail=0;
  for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);for(int x=0;x<w;x++){
   int i=y*w+x;if((target[i]&255)>32||(occluder[i]&255)<=32)continue;
   boolean adjacent=x>0&&(target[i-1]&255)>32||x+1<w&&(target[i+1]&255)>32||y>0&&(target[i-w]&255)>32||y+1<h&&(target[i+w]&255)>32;
   if(adjacent){d[i]=1;queue[tail++]=i;}
  }}
  while(head<tail){
   if((head&4095)==0)ImageMaskEngine.check(cancel);
   int i=queue[head++],distance=d[i]&255;if(distance>=radius)continue;
   int x=i%w,y=i/w;byte next=(byte)(distance+1);
   if(x>0)tail=visit(i-1,next,target,occluder,d,queue,tail);
   if(x+1<w)tail=visit(i+1,next,target,occluder,d,queue,tail);
   if(y>0)tail=visit(i-w,next,target,occluder,d,queue,tail);
   if(y+1<h)tail=visit(i+w,next,target,occluder,d,queue,tail);
  }
  int count=0;for(int i=0;i<n;i++){if((i&4095)==0)ImageMaskEngine.check(cancel);boolean add=(target[i]&255)==0&&d[i]!=0;d[i]=(byte)(add?255:0);if(add)count++;}
  if(count<8||count>visible/2||count>n/2)throw new IOException("Candidate hole empty or too large; use manual mask");
  return d;
 }
 private static int visit(int i,byte next,byte[] target,byte[] occluder,byte[] distance,int[] queue,int tail){
  if(distance[i]==0&&(target[i]&255)<=32&&(occluder[i]&255)>32){distance[i]=next;queue[tail++]=i;}
  return tail;
 }
 static int count(byte[] mask){int n=0;for(byte v:mask)if(v!=0)n++;return n;}
 static void verifyRow(int[] before,int[] after,byte[] hole,int offset)throws IOException{
  if(before.length!=after.length||offset<0||offset>hole.length-before.length)throw new IOException("Reconstruction row");
  for(int x=0;x<before.length;x++)if((hole[offset+x]&255)==0?before[x]!=after[x]:(before[x]>>>24)!=0||(after[x]>>>24)!=255)throw new IOException("Reconstruction modified protected pixels");
 }
}
