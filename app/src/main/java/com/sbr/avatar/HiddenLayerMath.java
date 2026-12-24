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
 /** Inference crop keeps the complete hole plus surrounding source context.
  * Fall back to full canvas if a compact region would contain too little context.
  * Coordinates are [left, top, rightExclusive, bottomExclusive]. */
 static int[] inferenceRegion(byte[] hole,int w,int h,BooleanSupplier cancel)throws IOException{
  int n=ImageMaskEngine.count(w,h);
  if(hole==null||hole.length!=n)throw new IOException("Mask size mismatch");
  int left=w,top=h,right=0,bottom=0,filled=0;
  for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);for(int x=0;x<w;x++){
   if((hole[y*w+x]&255)>=128){left=Math.min(left,x);top=Math.min(top,y);right=Math.max(right,x+1);bottom=Math.max(bottom,y+1);filled++;}
  }}
  if(filled==0)throw new IOException("Empty reconstruction region");
  // Keep at least 96 pixels of context where available; larger holes get
  // proportionally more context. No resampling or coordinate changes.
  int pad=Math.max(96,Math.max(right-left,bottom-top)/2);
  left=Math.max(0,left-pad);top=Math.max(0,top-pad);
  right=Math.min(w,right+pad);bottom=Math.min(h,bottom+pad);
  long area=(long)(right-left)*(bottom-top);
  if(right-left<32||bottom-top<32||filled*2L>area||area*4L>=n*3L)return new int[]{0,0,w,h};
  return new int[]{left,top,right,bottom};
 }
 static byte[] regionMask(byte[] hole,int w,int h,int[] box,BooleanSupplier cancel)throws IOException{
  int n=ImageMaskEngine.count(w,h);
  if(hole==null||hole.length!=n||box==null||box.length!=4||box[0]<0||box[1]<0||box[2]>w||box[3]>h||box[0]>=box[2]||box[1]>=box[3])throw new IOException("Invalid reconstruction region");
  int rw=box[2]-box[0],rh=box[3]-box[1];byte[] mask=new byte[rw*rh];
  for(int y=0;y<rh;y++){ImageMaskEngine.check(cancel);System.arraycopy(hole,(box[1]+y)*w+box[0],mask,y*rw,rw);}
  return mask;
 }
 // Source-space rectangles are [x,y,width,height]. Limit the candidate
 // workspace to the existing inference envelope, never shrink its pixels.
 static void checkFrame(int w,int h,int[] f)throws IOException{
  ImageMaskEngine.editorCount(w,h);
  if(f==null||f.length!=4||f[0]<0||f[1]<0||f[2]<1||f[3]<1||f[2]>w||f[3]>h||f[0]>w-f[2]||f[1]>h-f[3])throw new IOException("Hidden frame outside source");
 }
 static int[] contactRegion(int w,int h,int[] target,int[] cover,int radius)throws IOException{
  checkFrame(w,h,target);checkFrame(w,h,cover);
  if(radius<1||radius>32)throw new IOException("Hidden radius");
  int l=Math.max(target[0]-radius,cover[0]),t=Math.max(target[1]-radius,cover[1]);
  int r=Math.min(target[0]+target[2]+radius,cover[0]+cover[2]),b=Math.min(target[1]+target[3]+radius,cover[1]+cover[3]);
  if(l>=r||t>=b)throw new IOException("No nearby occluder");
  // Retain all possible contact pixels plus surrounding context.
  int pad=Math.max(96,Math.max(r-l,b-t)/2);
  l=Math.max(0,l-pad);t=Math.max(0,t-pad);r=Math.min(w,r+pad);b=Math.min(h,b+pad);
  int rw=r-l,rh=b-t;
  ImageMaskEngine.count(rw,rh);
  if(Math.min(rw,rh)<32)throw new IOException("Insufficient repair context");
  return new int[]{l,t,rw,rh};
 }
 static int[] filledFrame(int w,int h,int[] target,int[] region,byte[] hole,BooleanSupplier cancel)throws IOException{
  checkFrame(w,h,target);checkFrame(w,h,region);
  int rw=region[2],rh=region[3];
  if(hole==null||hole.length!=ImageMaskEngine.count(rw,rh))throw new IOException("Hole dimensions");
  int l=target[0],t=target[1],r=l+target[2],b=t+target[3];boolean filled=false;
  for(int y=0;y<rh;y++){ImageMaskEngine.check(cancel);for(int x=0;x<rw;x++)if(hole[y*rw+x]!=0){
   filled=true;l=Math.min(l,region[0]+x);t=Math.min(t,region[1]+y);
   r=Math.max(r,region[0]+x+1);b=Math.max(b,region[1]+y+1);
  }}
  if(!filled)throw new IOException("Empty repair");
  return new int[]{l,t,r-l,b-t};
 }
 // Intersection of a source-space row and a frame; zero outside.
 static int[] rowIntersection(int x,int y,int length,int[] frame){
  if(y<frame[1]||y>=frame[1]+frame[3])return null;
  int l=Math.max(x,frame[0]),r=Math.min(x+length,frame[0]+frame[2]);
  return l>=r?null:new int[]{l-x,l-frame[0],y-frame[1],r-l};
 }
 static int count(byte[] mask){int n=0;for(byte v:mask)if(v!=0)n++;return n;}
 static void verifyRow(int[] before,int[] after,byte[] hole,int offset)throws IOException{
  if(before.length!=after.length||offset<0||offset>hole.length-before.length)throw new IOException("Reconstruction row");
  for(int x=0;x<before.length;x++)if((hole[offset+x]&255)==0?before[x]!=after[x]:(before[x]>>>24)!=0||(after[x]>>>24)!=255)throw new IOException("Reconstruction modified protected pixels");
 }
}
