package com.sbr.avatar;
import java.io.IOException;
/** Still-image landmark evidence. Arms are suggested only in a conservative
 * hanging, uncrossed pose compatible with the existing Iki arm generator. */
final class BodyHintMath {
 static final int[] IDS={11,12,13,14,15,16,23,24};
 static final class Hints{
  final float[] torso;
  final float[][] left,right;
  Hints(float[] torso,float[][] left,float[][] right){this.torso=torso;this.left=left;this.right=right;}
 }
 static boolean valid(float[] p,int w,int h){return p!=null&&p.length==2&&Float.isFinite(p[0])&&Float.isFinite(p[1])&&p[0]>=0&&p[0]<w&&p[1]>=0&&p[1]<h;}
 static float[] mix(float[] a,float[] b,float t){return new float[]{a[0]+(b[0]-a[0])*t,a[1]+(b[1]-a[1])*t};}
 static double distance(float[] a,float[] b){return Math.hypot(a[0]-b[0],a[1]-b[1]);}
 static Hints analyze(float[][] pts,float[] nose,float[] chin,int w,int h)throws IOException{return analyze(pts,nose,chin,w,h,false);}
 static Hints analyze(float[][] pts,float[] nose,float[] chin,int w,int h,boolean original)throws IOException{
  double scale=FaceHintMath.minimumScale(w,h,original);
  if(pts==null||pts.length!=IDS.length||!valid(nose,w,h)||!valid(chin,w,h)||!valid(pts[0],w,h)||!valid(pts[1],w,h))return null;
  int l=pts[0][0]<pts[1][0]?0:1,r=1-l;
  float[] a=pts[l],b=pts[r],mid=mix(a,b,.5f);
  float span=b[0]-a[0];
  if(span<16*scale||Math.abs(a[1]-b[1])>span*.35||Math.abs(nose[0]-mid[0])>span*.6||nose[1]>=mid[1]||chin[1]>mid[1]+span*.25||mid[1]-nose[1]>span*2.5)return null;
  float[] torso=null;
  if(valid(pts[6],w,h)&&valid(pts[7],w,h)){
   float[] hips=mix(pts[6],pts[7],.5f);
   if(hips[1]-mid[1]>=span*.45&&Math.abs(hips[0]-mid[0])<span*.5)torso=mix(mid,hips,.45f);
  }
  // Shoulder geometry alone is not a detected torso; retain original face-derived seed if hips are missing.
  float[][] left=arm(pts,l,mid,span,w,h,-1,scale),right=arm(pts,r,mid,span,w,h,1,scale);
  // A missing observation is different from an observed incompatible pose.
  // Keep a supported single arm only when the other side has incomplete
  // evidence, never when both complete observations disagree with the rig.
  if(left==null&&right!=null&&!missingArm(pts,l,w,h))right=null;
  if(right==null&&left!=null&&!missingArm(pts,r,w,h))left=null;
  if(torso==null&&left==null&&right==null)return null;
  return new Hints(torso,left,right);
 }
 private static boolean missingArm(float[][] pts,int i,int w,int h){
  // If an available point is malformed, do not interpret it as occlusion.
  float[] e=pts[i+2],t=pts[i+4];
  return (e==null||t==null)&&(e==null||valid(e,w,h))&&(t==null||valid(t,w,h));
 }
 private static float[][] arm(float[][] pts,int i,float[] mid,float span,int w,int h,int sign,double scale){
  float[] s=pts[i],e=pts[i+2],t=pts[i+4];
  if(!valid(e,w,h)||!valid(t,w,h))return null;
  if(e[1]-s[1]<span*.22||t[1]-e[1]<span*.18||Math.abs(e[0]-s[0])>span*.7||Math.abs(t[0]-e[0])>span*.7)return null;
  // Do not suggest arms crossing the torso or curling up toward the face.
  if(sign*(e[0]-mid[0])<span*.35||sign*(t[0]-mid[0])<span*.35||distance(s,e)<10*scale||distance(e,t)<10*scale)return null;
  return new float[][]{mix(s,e,.55f),mix(e,t,.55f)};
 }
}
