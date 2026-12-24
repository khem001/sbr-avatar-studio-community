package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
/** Pixel diagnostics only: warnings are not semantic or visual approval. */
final class LayerAlphaReview {
 static final int THRESHOLD=32;
 // Tight nonzero-alpha rectangle, not the diagnostic visibility threshold.
 // Retain even alpha=1 edges and measure after the existing mask multiply.
 static void includeAlphaRow(int[] bounds,int y,int[] row){
  for(int x=0;x<row.length;x++)if((row[x]>>>24)!=0){
   bounds[0]=Math.min(bounds[0],x);bounds[1]=Math.min(bounds[1],y);
   bounds[2]=Math.max(bounds[2],x+1);bounds[3]=Math.max(bounds[3],y+1);
  }
 }
 static int[] checkedFrame(int w,int h,int[] frame)throws IOException{
  if(frame==null||frame.length!=4||frame[0]<0||frame[1]<0||frame[2]<1||frame[3]<1||frame[2]>w||frame[3]>h||frame[0]>w-frame[2]||frame[1]>h-frame[3])throw new IOException("Layer frame outside source");
  return frame;
 }
 static final class Stats{
  final String role;final int w,h;final BitSet visible=new BitSet();
  int left,top,right,bottom,soft,nonzero;
  Stats(String role,int w,int h)throws IOException{ImageMaskEngine.editorCount(w,h);this.role=role;this.w=w;this.h=h;left=w;top=h;}
  void row(int y,int[] row){
   if(row.length!=w)throw new IllegalArgumentException("Row shape");
   row(y,0,row);
  }
  void row(int y,int start,int[] row){
   if(y<0||y>=h||start<0||row.length<1||start>w-row.length)throw new IllegalArgumentException("Row shape");
   for(int i=0;i<row.length;i++){
    int a=row[i]>>>24;if(a>0)nonzero++;if(a>0&&a<255)soft++;
    if(a<=THRESHOLD)continue;
    int x=start+i;
    visible.set(y*w+x);left=Math.min(left,x);top=Math.min(top,y);right=Math.max(right,x+1);bottom=Math.max(bottom,y+1);
   }
  }
  int count(){return visible.cardinality();}
  boolean promptFailed(float[] xy,float[] tags,int i){
   int x=(int)xy[2*i],y=(int)xy[2*i+1];
   if(x<0||x>=w||y<0||y>=h)throw new IllegalArgumentException("Point outside image");
   return visible.get(y*w+x)!=(tags[i]==1);
  }
  int missed(float[] xy,float[] tags,boolean positive){
   int missed=0;
   for(int i=0;i<tags.length;i++)if((tags[i]==1)==positive&&promptFailed(xy,tags,i))missed++;
   return missed;
  }
  boolean edge(){return count()>0&&(left==0||top==0||right==w||bottom==h);}
 }
 // A narrowly supported flat-sclera eye split. No anatomical guess from
 // the AnimeSeg eye class: require an enclosed connected nonwhite island
 // and one exactly repeated opaque pale backing color. Refuse shaded,
 // boundary-touching, multiple-island or translucent interior artwork.
 static final class EyeSplit{
  final int[] plate,iris;final int irisPoint,whitePoint,pixels;
  EyeSplit(int[] plate,int[] iris,int irisPoint,int whitePoint,int pixels){this.plate=plate;this.iris=iris;this.irisPoint=irisPoint;this.whitePoint=whitePoint;this.pixels=pixels;}
 }
 static EyeSplit splitFlatEye(int[] original,int w,int h,java.util.function.BooleanSupplier cancel)throws IOException{
  if(w<7||h<7||w>1024||h>1024||original==null||original.length!=w*h)throw new IOException("Bounded eye frame required");
  int color=0,balance=0,opaque=0;
  for(int i=0;i<original.length;i++){
   if((i&4095)==0)ImageMaskEngine.check(cancel);
   int v=original[i];if((v>>>24)!=255)continue;opaque++;
   if(balance==0){color=v;balance=1;}else balance+=v==color?1:-1;
  }
  int r=(color>>>16)&255,g=(color>>>8)&255,b=color&255;
  if(Math.min(r,Math.min(g,b))<160||Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b))>30)throw new IOException("No flat pale sclera evidence");
  int whites=0,count=0,first=-1,white=-1,left=w,right=-1,top=h,bottom=-1;boolean contrast=false;
  BitSet island=new BitSet(original.length);
  for(int y=0;y<h;y++){
   ImageMaskEngine.check(cancel);
   for(int x=0;x<w;x++){
    int k=y*w+x,v=original[k],alpha=v>>>24;
    if(alpha==0)continue;
    if(alpha!=255){if((v&0xffffff)!=(color&0xffffff))throw new IOException("Ambiguous translucent eye ink");continue;}
    if(v==color){whites++;if(white<0)white=k;continue;}
    if(x==0||x==w-1||y==0||y==h-1)throw new IOException("Eye ink reaches frame edge");
    for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++)if((original[(y+dy)*w+x+dx]>>>24)!=255)throw new IOException("Eye ink reaches visible contour");
    island.set(k);if(first<0)first=k;count++;
    left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=Math.max(bottom,y);
    int delta=Math.max(Math.abs(((v>>>16)&255)-r),Math.max(Math.abs(((v>>>8)&255)-g),Math.abs((v&255)-b)));
    contrast|=delta>=32;
   }
  }
  int iw=right-left+1,ih=bottom-top+1;
  if(!contrast||first<0||whites*2L<=opaque||count<9||iw<3||ih<3||iw>2*ih||ih>2*iw||count*2L<(long)iw*ih||count*10L<opaque)
   throw new IOException("Ambiguous iris shape or color");
  // Verify one connected island, without allocating full-size queues.
  int[] queue=new int[count];int head=0,tail=1;queue[0]=first;island.clear(first);
  while(head<tail){
   if((head&4095)==0)ImageMaskEngine.check(cancel);
   int k=queue[head++],x=k%w,y=k/w;
   for(int q:new int[]{x>0?k-1:-1,x<w-1?k+1:-1,y>0?k-w:-1,y<h-1?k+w:-1})
    if(q>=0&&island.get(q)){island.clear(q);queue[tail++]=q;}
  }
  if(tail!=count)throw new IOException("Multiple eye ink islands");
  int[] plate=original.clone(),iris=new int[original.length];int point=first;double best=Double.POSITIVE_INFINITY;
  for(int k:queue){
   ImageMaskEngine.check(cancel);
   plate[k]=color;iris[k]=original[k];
   double dx=k%w-(left+right)*.5,dy=k/w-(top+bottom)*.5,dist=dx*dx+dy*dy;
   if(dist<best){best=dist;point=k;}
  }
  // Source-over at neutral is exact: iris is opaque or fully absent.
  for(int k=0;k<original.length;k++)if((iris[k]!=0?iris[k]:plate[k])!=original[k])throw new IOException("Eye neutral pixel proof");
  return new EyeSplit(plate,iris,point,white,count);
 }
 // Split the interior of an already isolated iris, not the composite
 // eye. Accept only a flat majority backing and independently enclosed
 // dark/bright islands. Never remove uncertain detail or translucent ink.
 static final class IrisDetail{
  final int[] plate,pupil,highlight;final int pupilPoint,highlightPoint,basePoint,pixels;
  IrisDetail(int[] plate,int[] pupil,int[] highlight,int pp,int hp,int bp,int count){this.plate=plate;this.pupil=pupil;this.highlight=highlight;pupilPoint=pp;highlightPoint=hp;basePoint=bp;pixels=count;}
 }
 private static int luminance(int p){return (54*((p>>>16)&255)+183*((p>>>8)&255)+19*(p&255))/256;}
 private static int detailIsland(BitSet set,int count,int w,int h,int il,int it,int ir,int ib,boolean pupil,java.util.function.BooleanSupplier cancel)throws IOException{
  if(count==0)return -1;
  if(count<(pupil?9:4))throw new IOException("Insufficient iris detail");
  int first=set.nextSetBit(0),head=0,tail=1,l=w,t=h,r=-1,b=-1;
  int[] queue=new int[count];queue[0]=first;
  BitSet remaining=(BitSet)set.clone();remaining.clear(first);
  while(head<tail){
   if((head&4095)==0)ImageMaskEngine.check(cancel);
   int k=queue[head++],x=k%w,y=k/w;
   l=Math.min(l,x);r=Math.max(r,x);t=Math.min(t,y);b=Math.max(b,y);
   if(x>0&&remaining.get(k-1)){remaining.clear(k-1);queue[tail++]=k-1;}
   if(x+1<w&&remaining.get(k+1)){remaining.clear(k+1);queue[tail++]=k+1;}
   if(y>0&&remaining.get(k-w)){remaining.clear(k-w);queue[tail++]=k-w;}
   if(y+1<h&&remaining.get(k+w)){remaining.clear(k+w);queue[tail++]=k+w;}
  }
  int dw=r-l+1,dh=b-t+1;
  if(tail!=count||dw>2*dh||dh>2*dw||count*2L<(long)dw*dh)throw new IOException("Ambiguous iris detail shape");
  double cx=(l+r)*.5,cy=(t+b)*.5;
  if(pupil&&(Math.abs(cx-(il+ir)*.5)>(ir-il+1)*.22||Math.abs(cy-(it+ib)*.5)>(ib-it+1)*.22))throw new IOException("Dark island not central");
  int best=first;double distance=Double.POSITIVE_INFINITY;
  for(int k:queue){double dx=k%w-cx,dy=k/w-cy,dd=dx*dx+dy*dy;if(dd<distance){distance=dd;best=k;}}
  return best;
 }
 static IrisDetail splitFlatIris(int[] original,int w,int h,java.util.function.BooleanSupplier cancel)throws IOException{
  if(w<7||h<7||w>1024||h>1024||original==null||original.length!=w*h)throw new IOException("Bounded iris frame required");
  int base=0,balance=0,opaque=0,il=w,it=h,ir=-1,ib=-1;
  for(int y=0;y<h;y++){
   ImageMaskEngine.check(cancel);
   for(int x=0;x<w;x++){
    int v=original[y*w+x],a=v>>>24;if(a==0)continue;
    if(a!=255)throw new IOException("Translucent iris detail");
    opaque++;il=Math.min(il,x);ir=Math.max(ir,x);it=Math.min(it,y);ib=Math.max(ib,y);
    if(balance==0){base=v;balance=1;}else balance+=v==base?1:-1;
   }
  }
  int baseY=luminance(base),bp=-1,whites=0,pc=0,hc=0;
  BitSet dark=new BitSet(original.length),bright=new BitSet(original.length);
  for(int y=0;y<h;y++){
   ImageMaskEngine.check(cancel);
   for(int x=0;x<w;x++){
    int k=y*w+x,v=original[k];if((v>>>24)==0)continue;
    if(v==base){whites++;if(bp<0)bp=k;continue;}
    int yv=luminance(v);
    if(yv<=48&&baseY-yv>=32){dark.set(k);pc++;}
    else if(Math.min((v>>>16)&255,Math.min((v>>>8)&255,v&255))>=220&&yv-baseY>=40){bright.set(k);hc++;}
    else throw new IOException("Iris shading or uncertain detail");
   }
  }
  if(whites*2L<=opaque||pc+hc==0||pc*2L>opaque||hc*5L>opaque)throw new IOException("No dominant flat iris backing");
  // Each detail must be completely enclosed by the iris and separated
  // from the other detail by actual backing pixels (no guessed overlap).
  for(int k=0;k<original.length;k++){
   if((k&4095)==0)ImageMaskEngine.check(cancel);
   if(!dark.get(k)&&!bright.get(k))continue;
   int x=k%w,y=k/w;if(x==0||x==w-1||y==0||y==h-1)throw new IOException("Detail touches iris frame");
   for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
    int q=(y+dy)*w+x+dx;
    if(original[q]!=base&&!(dark.get(k)?dark.get(q):bright.get(q)))throw new IOException("Detail touches contour or another detail");
   }
  }
  int pp=detailIsland(dark,pc,w,h,il,it,ir,ib,true,cancel),hp=detailIsland(bright,hc,w,h,il,it,ir,ib,false,cancel);
  int[] plate=original.clone(),pupil=pc==0?null:new int[original.length],highlight=hc==0?null:new int[original.length];
  for(int k=0;k<original.length;k++){
   if((k&4095)==0)ImageMaskEngine.check(cancel);
   if(dark.get(k)){plate[k]=base;pupil[k]=original[k];}
   if(bright.get(k)){plate[k]=base;highlight[k]=original[k];}
   int combined=highlight!=null&&highlight[k]!=0?highlight[k]:pupil!=null&&pupil[k]!=0?pupil[k]:plate[k];
   if(combined!=original[k])throw new IOException("Iris neutral pixel proof");
  }
  return new IrisDetail(plate,pupil,highlight,pp,hp,bp,pc+hc);
 }
 // Exact partition of dark upper/lower contour ink from an opaque eye.
 // Only a continuous thin band backed by visible pale sclera qualifies.
 // Unlike inferred iris backing this does not synthesize any pixels.
 static final class LidSplit{
  final int[] plate,upper,lower;final int upperPoint,lowerPoint,basePoint,pixels;
  LidSplit(int[] plate,int[] upper,int[] lower,int up,int low,int bp,int count){this.plate=plate;this.upper=upper;this.lower=lower;upperPoint=up;lowerPoint=low;basePoint=bp;pixels=count;}
 }
 private static boolean lidInk(int p){return (p>>>24)==255&&Math.max((p>>>16)&255,Math.max((p>>>8)&255,p&255))<=72;}
 private static boolean paleEye(int p){return (p>>>24)==255&&Math.min((p>>>16)&255,Math.min((p>>>8)&255,p&255))>=160;}
 private static int bandPoint(int[] starts,int[] ends,int left,int right,int w)throws IOException{
  int first=-1,last=-1;
  for(int x=left;x<=right;x++)if(starts[x]>=0){
   if(first<0)first=x;
   if(last>=0&&(x!=last+1||Math.max(starts[x],starts[last])>Math.min(ends[x],ends[last])))throw new IOException("Discontinuous lid ink");
   last=x;
  }
  if(first<0)return -1;
  if(last-first+1<5||(last-first+1)*5L<(right-left+1)*3L)throw new IOException("Insufficient lid contour span");
  int x=(first+last)/2;return ((starts[x]+ends[x])/2)*w+x;
 }
 static LidSplit splitLidInk(int[] original,int w,int h,java.util.function.BooleanSupplier cancel)throws IOException{
  if(w<9||h<7||w>1024||h>1024||original==null||original.length!=w*h)throw new IOException("Bounded lid frame required");
  int[] top=new int[w],topEnd=new int[w],bottom=new int[w],bottomEnd=new int[w];
  Arrays.fill(top,-1);Arrays.fill(bottom,-1);
  int left=w,right=-1,base=-1,count=0,upperColor=0,lowerColor=0;
  for(int x=0;x<w;x++){
   ImageMaskEngine.check(cancel);
   int lo=h,hi=-1;
   for(int y=0;y<h;y++){int alpha=original[y*w+x]>>>24;if(alpha!=0&&alpha!=255)throw new IOException("Translucent lid contour");if(alpha==255){lo=Math.min(lo,y);hi=y;}}
   if(hi<0)continue;
   left=Math.min(left,x);right=x;
   for(int y=lo;y<=hi;y++)if((original[y*w+x]>>>24)!=255)throw new IOException("Open gap in eye column");
   int a=lo,z=hi;
   while(a<=hi&&lidInk(original[a*w+x]))a++;
   while(z>=a&&lidInk(original[z*w+x]))z--;
   if(a>z)throw new IOException("Dark contour closes entire eye column");
   int limit=Math.max(1,(hi-lo+1)/4);
   if(a>lo){
    if(a-lo>limit||!paleEye(original[a*w+x]))throw new IOException("Ambiguous upper lid backing");
    top[x]=lo;topEnd[x]=a-1;
    for(int y=lo;y<a;y++){int v=original[y*w+x];if(upperColor==0)upperColor=v;if(v!=upperColor)throw new IOException("Shaded upper lid");count++;}
   }
   if(z<hi){
    if(hi-z>limit||!paleEye(original[z*w+x]))throw new IOException("Ambiguous lower lid backing");
    bottom[x]=z+1;bottomEnd[x]=hi;
    for(int y=z+1;y<=hi;y++){int v=original[y*w+x];if(lowerColor==0)lowerColor=v;if(v!=lowerColor)throw new IOException("Shaded lower lid");count++;}
   }
   if(z-a+1<3&&(a>lo||z<hi))throw new IOException("Insufficient eye opening");
   for(int y=a;y<=z;y++)if(base<0&&paleEye(original[y*w+x]))base=y*w+x;
  }
  if(count==0||base<0)throw new IOException("No separable lid ink");
  // Require a single connected eye silhouette in x and disallow vertical
  // dark side strips masquerading as a separate upper/lower lash.
  for(int x=left;x<=right;x++){
   boolean any=false;for(int y=0;y<h;y++)any|=(original[y*w+x]>>>24)!=0;
   if(!any)throw new IOException("Disconnected eye silhouette");
  }
  int up=bandPoint(top,topEnd,left,right,w),low=bandPoint(bottom,bottomEnd,left,right,w);
  int[] plate=original.clone(),upper=up<0?null:new int[original.length],lower=low<0?null:new int[original.length];
  for(int x=left;x<=right;x++){
   ImageMaskEngine.check(cancel);
   if(top[x]>=0)for(int y=top[x];y<=topEnd[x];y++){int k=y*w+x;upper[k]=original[k];plate[k]=0;}
   if(bottom[x]>=0)for(int y=bottom[x];y<=bottomEnd[x];y++){int k=y*w+x;lower[k]=original[k];plate[k]=0;}
  }
  for(int k=0;k<original.length;k++){
   if((k&4095)==0)ImageMaskEngine.check(cancel);
   int combined=upper!=null&&upper[k]!=0?upper[k]:lower!=null&&lower[k]!=0?lower[k]:plate[k];
   if(combined!=original[k])throw new IOException("Lid neutral pixel proof");
  }
  return new LidSplit(plate,upper,lower,up,low,base,count);
 }
 // Compare aligned, nearly opaque pixels only; avoid interpreting
 // premultiplication rounding and newly inferred hidden artwork as defects.
 static final class ColorComparison{
  long compared,changed,sumMaxDelta;int maxDelta;
  void row(int[] source,int[] layer){
   if(source.length!=layer.length)throw new IllegalArgumentException("Color row shape");
   for(int x=0;x<source.length;x++){
    int a=source[x],b=layer[x];if((a>>>24)<240||(b>>>24)<240)continue;
    int delta=Math.max(Math.abs(((a>>>16)&255)-((b>>>16)&255)),Math.max(Math.abs(((a>>>8)&255)-((b>>>8)&255)),Math.abs((a&255)-(b&255))));
    compared++;sumMaxDelta+=delta;maxDelta=Math.max(maxDelta,delta);if(delta>12)changed++;
   }
  }
  double mean(){return compared==0?0:sumMaxDelta/(double)compared;}
  boolean review(){return compared>=32&&changed*100>compared*5;}
 }
 // Only fully opaque pixels: preserve the exact alpha and every soft edge.
 // A mask extracted from the same bound source has no independent paint.
 static int restoreSourceRow(int[] source,int[] layer){
  if(source.length!=layer.length)throw new IllegalArgumentException("Color row shape");
  int changed=0;
  for(int x=0;x<layer.length;x++)if((source[x]>>>24)==255&&(layer[x]>>>24)==255&&source[x]!=layer[x]){
   layer[x]=source[x];changed++;
  }
  return changed;
 }
 // Inverse composite only at a confirmed outer matte boundary. The
 // mask is the bound foreground mask; the rows cover a clipped 5x5 window.
 static int demattePixel(int[][] source,int[][] layer,byte[] mask,int w,int firstY,int y,int x){
  return dematteWindowPixel(source,layer,mask,w,0,firstY,y,x);
 }
 // x is local to the padded row, y is in source coordinates.
 // mask remains the original full-canvas mask, with no cropped copy.
 static int dematteWindowPixel(int[][] source,int[][] layer,byte[] mask,int stride,int startX,int firstY,int y,int x){
  int cy=y-firstY,w=source[cy].length,p=layer[cy][x],s=source[cy][x],a=p>>>24,m=mask[y*stride+startX+x]&255;
  if(a<64||a>224||Math.abs(a-m)>1||(s>>>24)!=255||!closePremultiplied(p,(a<<24)|(s&0xffffff)))return p;
  int[] loF={255,255,255},hiF={0,0,0},loB={255,255,255},hiB={0,0,0};
  int nf=0,nb=0;
  for(int j=0;j<source.length;j++)for(int i=Math.max(0,x-2);i<=Math.min(w-1,x+2);i++){
   int v=source[j][i],l=layer[j][i],b=mask[(firstY+j)*stride+startX+i]&255;
   if((v>>>24)!=255)continue;
   boolean fg=b==255&&(l>>>24)==255&&l==v,bg=b==0&&(l>>>24)==0;
   if(!fg&&!bg)continue;
   if(fg)nf++;else nb++;
   int[] lo=fg?loF:loB,hi=fg?hiF:hiB;
   for(int k=0;k<3;k++){int c=(v>>>(16-k*8))&255;lo[k]=Math.min(lo[k],c);hi[k]=Math.max(hi[k],c);}
  }
  if(nf<2||nb<2)return p;
  int rgb=0;
  for(int k=0;k<3;k++){
   if(hiF[k]-loF[k]>16||hiB[k]-loB[k]>16)return p;
   int f=(loF[k]+hiF[k]+1)/2,b=(loB[k]+hiB[k]+1)/2,c=(s>>>(16-k*8))&255;
   int estimated=(int)Math.round((255.0*c-(255-a)*b)/a);
   if(estimated<0||estimated>255||Math.abs(estimated-f)>20)return p;
   rgb=(rgb<<8)|estimated;
  }
  int out=(a<<24)|rgb;
  return closePremultiplied(p,out)?p:out;
 }
 static boolean closePremultiplied(int a,int b){
  int alpha=a>>>24;if(alpha!=(b>>>24))return false;
  for(int k=0;k<3;k++){int shift=16-k*8;
   if(Math.abs((((a>>>shift)&255)*alpha+127)/255-(((b>>>shift)&255)*alpha+127)/255)>1)return false;
  }
  return true;
 }
 static boolean hair(String role){return role.equals("hair_front")||role.equals("hair_back")||role.startsWith("hair_side_")||role.startsWith("extra_head_hair_");}
 static boolean nearDuplicate(Stats a,Stats b,int intersection){
  int ac=a.count(),bc=b.count();return ac>=32&&bc>=32&&intersection*100L>=90L*ac&&intersection*100L>=90L*bc;
 }
 static int overlap(Stats a,Stats b){return overlap(a,b,new BitSet());}
 // Reuse scratch storage during a review; never clone for every pair.
 static int overlap(Stats a,Stats b,BitSet scratch){
  if(a.w!=b.w||a.h!=b.h||scratch==a.visible||scratch==b.visible)throw new IllegalArgumentException("Canvas mismatch or alias");
  if(a.right<=b.left||b.right<=a.left||a.bottom<=b.top||b.bottom<=a.top)return 0;
  scratch.clear();scratch.or(a.visible);scratch.and(b.visible);return scratch.cardinality();
 }
 static int uncovered(BitSet foreground,List<Stats> parts){
  BitSet missing=(BitSet)foreground.clone();for(Stats p:parts)missing.andNot(p.visible);return missing.cardinality();
 }
 static boolean paired(String a,String b){return a.endsWith("_L")&&b.equals(a.substring(0,a.length()-2)+"_R")||b.endsWith("_L")&&a.equals(b.substring(0,b.length()-2)+"_R");}
 static List<String> warnings(Stats s,int positiveMiss,int negativeHit){
  List<String> out=new ArrayList<>();int n=s.count();
  if(n==0)out.add("no_visible_alpha");
  else if(n<16)out.add("very_small");
  if(n>0&&(long)n*100>(long)s.w*s.h*90)out.add("near_full_canvas");
  if(s.edge())out.add("touches_canvas_edge");
  if(positiveMiss>0)out.add("positive_prompt_missing");
  if(negativeHit>0)out.add("negative_prompt_retained");
  return out;
 }
}
