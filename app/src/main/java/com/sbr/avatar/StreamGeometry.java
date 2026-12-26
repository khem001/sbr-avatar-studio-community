package com.sbr.avatar;
final class StreamGeometry{
 static final int[] SHORT={720,960,1080},BUFFER={432,540,720},BITRATE={4500000,6500000,10000000};
 static int clamp(int n,int a,int b){return Math.max(a,Math.min(b,n));}
 static int profile(int p){return clamp(p,0,2);}
 static int[] fit(int sw,int sh,int w,int h){
  double k=Math.min(w/(double)Math.max(1,sw),h/(double)Math.max(1,sh));
  return new int[]{Math.max(2,((int)(sw*k))&~1),Math.max(2,((int)(sh*k))&~1)};
 }
 static int align(double n,int a){return Math.max(a,(int)Math.round(n/a)*a);}
 static int[] output(int sw,int sh,int p,int aspect,int aw,int ah){
  boolean land=sw>=sh;double ratio=aspect==1?16.0/9:Math.max(1,Math.max(sw,sh)/(double)Math.max(1,Math.min(sw,sh)));
  int shortSide=SHORT[profile(p)];double longSide=Math.min(1920,shortSide*ratio);double shortActual=longSide/ratio;
  return new int[]{align(land?longSide:shortActual,aw),align(land?shortActual:longSide,ah)};
 }
 static int[] buffer(int p,int frame){
  int b=BUFFER[profile(p)];return new int[]{b,align(frame==0?b*1.27:frame==1?b:b*.82,2)};
 }
 // Coordinates: OpenGL bottom-left. Normalized offsets within available movement, not screen absolute.
 static int[] scene(int w,int h,int contentW,int contentH,int pct,int corner,int nx,int ny,int bw,int bh){
  int left=(w-contentW)/2,bottom=(h-contentH)/2;
  int side=Math.max(2,(int)Math.round(contentW*.018)),top=Math.max(2,(int)Math.round(contentH*.025));
  int aw=Math.max(2,Math.min((int)(contentW*clamp(pct,12,35)/100f),Math.min(contentW-2*side,(int)((contentH-top)*bw/(double)bh))));
  int aH=Math.max(2,(int)Math.round(aw*bh/(double)bw));
  int mx=Math.max(0,contentW-2*side-aw),my=Math.max(0,contentH-top-aH);
  int x=nx<0?((corner==1||corner==3)?0:1000):clamp(nx,0,1000);
  int y=ny<0?(corner>=2?1000:0):clamp(ny,0,1000);
  return new int[]{left+side+Math.round(mx*x/1000f),bottom+Math.round(my*y/1000f),aw,aH};
 }
 // One immutable publication for the capture size and both GL viewports.
 // Preserve the original second fit of the capture buffer into output.
 static final class SceneLayout{
  final int captureW,captureH,gameX,gameY,gameW,gameH,avatarX,avatarY,avatarW,avatarH;
  SceneLayout(int sw,int sh,int w,int h,int pct,int corner,int nx,int ny,int bw,int bh){
   int[] capture=fit(sw,sh,w,h);captureW=capture[0];captureH=capture[1];
   int[] content=fit(captureW,captureH,w,h);gameW=content[0];gameH=content[1];gameX=(w-gameW)/2;gameY=(h-gameH)/2;
   int[] av=scene(w,h,gameW,gameH,pct,corner,nx,ny,bw,bh);avatarX=av[0];avatarY=av[1];avatarW=av[2];avatarH=av[3];
  }
  boolean sameCapture(SceneLayout other){return captureW==other.captureW&&captureH==other.captureH;}
 }
 // Presentation uses separate, non-overlapping panels. Zero means full slide.
 static int presentationPercent(int pct){return pct==0?0:clamp(pct,15,40);}
 static int[] presentationPanels(int width,int pct,boolean left){
  int w=Math.max(0,width),part=(int)((long)w*presentationPercent(pct)/100);
  return new int[]{left?part:0,w-part,left?0:w-part,part};
 }
 // Fit the image inside a width-relative box, then position by normalized
 // available travel. No crop, including very tall logos or portrait output.
 static int[] presentationLogo(int w,int h,int iw,int ih,int pct,int nx,int ny){
  if(w<=0||h<=0||iw<=0||ih<=0)return new int[]{0,0,0,0};
  int box=Math.max(1,(int)((long)w*clamp(pct,5,35)/100));
  double scale=Math.min(box/(double)iw,h/(double)ih);
  int dw=Math.min(box,Math.max(1,(int)Math.round(iw*scale))),dh=Math.min(h,Math.max(1,(int)Math.round(ih*scale)));
  return new int[]{(int)((long)(w-dw)*clamp(nx,0,100)/100),(int)((long)(h-dh)*clamp(ny,0,100)/100),dw,dh};
 }
 // Full-output frame keeps its canvas aspect. Old templates default to 100%.
 static int[] presentationFrame(int w,int h,int pct,int nx,int ny){
  if(w<=0||h<=0)return new int[]{0,0,0,0};
  int size=clamp(pct,50,100);
  int dw=Math.max(1,(int)((long)w*size/100)),dh=Math.max(1,(int)((long)h*size/100));
  return new int[]{(int)((long)(w-dw)*clamp(nx,0,100)/100),(int)((long)(h-dh)*clamp(ny,0,100)/100),dw,dh};
 }
 // Convert pixel position into the same normalized travel used by both editors.
 static int presentationTravel(double pixel,int travel,int fallback){
  if(travel<=0||!Double.isFinite(pixel))return clamp(fallback,0,100);
  return (int)Math.round(Math.max(0,Math.min(100,pixel*100/travel)));
 }
 static int presentationResize(int initial,double delta,int width,int lo,int hi){
  if(width<=0||!Double.isFinite(delta))return clamp(initial,lo,hi);
  return (int)Math.round(Math.max(lo,Math.min(hi,initial+delta*100/width)));
 }
 // Native PDF raster: aspect-fit in the measured slide panel, no even-size
 // constraint or crop. Long arithmetic prevents overflow at extreme inputs.
 static int[] presentationPdfSize(int pageW,int pageH,int w,int h){
  if(pageW<=0||pageH<=0||w<=0||h<=0)return new int[]{0,0};
  if((long)pageW*h>=(long)pageH*w)return new int[]{w,Math.max(1,(int)((long)pageH*w/pageW))};
  return new int[]{Math.max(1,(int)((long)pageW*h/pageH)),h};
 }
 static int presentationPageIndex(int current,int delta,int count){
  return count<=0?0:(int)Math.max(0L,Math.min((long)count-1,(long)current+delta));
 }
 // Root content area excludes system/IME insets. Reserve editor controls
 // only in preview; fit before measuring child views, including tiny windows.
 static int[] presentationStage(int w,int h,int selection,int editorHeight){
  w=Math.max(0,w);h=Math.max(0,h-Math.min(Math.max(0,h),Math.max(0,editorHeight)));
  if(w==0||h==0)return new int[]{0,0,0};
  int[] size=selection==2?new int[]{w,h}:presentationPdfSize(selection==1?3:16,selection==1?2:9,w,h);
  // Retain the old even-pixel fit where there is enough room.
  if(selection!=2&&w>=4&&h>=4){int[] old=fit(selection==1?3:16,selection==1?2:9,w,h);size[0]=Math.min(w,old[0]);size[1]=Math.min(h,old[1]);}
  return new int[]{size[0],size[1],editorHeight>0?(h-size[1])/2:0};
 }
 static int[] avatar(int w,int h,int pct,int corner){return scene(w,h,w,h,pct,corner,-1,-1,360,456);}
}
