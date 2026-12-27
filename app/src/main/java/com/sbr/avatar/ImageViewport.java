package com.sbr.avatar;

/** Fit-relative zoom and pan in view coordinates. No change to source pixel geometry. */
final class ImageViewport {
 static final float MAX_ZOOM=8f;
 float zoom=1,panX=0,panY=0;
 float left,top,width,height,scale;
 private int viewW,viewH,imageW,imageH;
 private static float clamp(float v,float min,float max){return Math.max(min,Math.min(max,v));}
 void reset(){zoom=1;panX=panY=0;layout(viewW,viewH,imageW,imageH);}
 void layout(int vw,int vh,int iw,int ih){
  viewW=vw;viewH=vh;imageW=iw;imageH=ih;
  if(vw<=0||vh<=0||iw<=0||ih<=0){scale=width=height=left=top=0;return;}
  float fit=Math.min(vw/(float)iw,vh/(float)ih);
  zoom=clamp(zoom,1,Math.max(MAX_ZOOM,2f/fit));
  scale=fit*zoom;width=iw*scale;height=ih*scale;
  float x=Math.max(0,(width-vw)/2),y=Math.max(0,(height-vh)/2);
  panX=clamp(panX,-x,x);panY=clamp(panY,-y,y);
  left=(vw-width)/2+panX;top=(vh-height)/2+panY;
 }
 void pan(float dx,float dy){if(!Float.isFinite(dx)||!Float.isFinite(dy))return;panX+=dx;panY+=dy;layout(viewW,viewH,imageW,imageH);}
 void zoomAt(float factor,float x,float y){
  if(scale<=0||!Float.isFinite(factor)||factor<=0||!Float.isFinite(x)||!Float.isFinite(y))return;
  float sx=(x-left)/scale,sy=(y-top)/scale;
  float fit=Math.min(viewW/(float)imageW,viewH/(float)imageH);
  zoom=clamp(zoom*factor,1,Math.max(MAX_ZOOM,2f/fit));
  float next=Math.min(viewW/(float)imageW,viewH/(float)imageH)*zoom;
  panX=x-sx*next-(viewW-imageW*next)/2;panY=y-sy*next-(viewH-imageH*next)/2;
  layout(viewW,viewH,imageW,imageH);
 }
 /** Set screen pixels per source pixel, centered on the current view.
  * Fit remains the minimum zoom; inspection never resamples the source. */
 void pixelScale(float target){
  if(scale<=0||!Float.isFinite(target)||target<=0)return;
  zoomAt(target/scale,viewW/2f,viewH/2f);
 }
 boolean contains(float x,float y){return scale>0&&x>=left&&y>=top&&x<left+width&&y<top+height;}
 float imageX(float x){return clamp((x-left)/scale,0,imageW-.001f);}
 float imageY(float y){return clamp((y-top)/scale,0,imageH-.001f);}
}
