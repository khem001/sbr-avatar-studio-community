package com.sbr.avatar;
/** Conservative 2D geometry and bounded wrist association. No invented limb pose. */
final class UpperTrackingMath {
 static final int DIGITS_PER_HAND=15,DIGIT_OFFSET=20,WRIST_OFFSET=DIGIT_OFFSET+2*DIGITS_PER_HAND,POSE_SIZE=WRIST_OFFSET+2;
 // Measured direction relative to the body, rather than adding the same
 // shoulder-line roll a second time through the body lattice.
 static float shoulderRelative(float arm,float roll){return delta(arm,roll);}
 // Require fresh forearm direction and close, independently observed
 // wrist positions. A grip value alone is not evidence of wrist bend.
 static float wristBend(float forearm,float wx,float wy,float[] x,float[] y,float aspect){
  if(x.length<21||y.length<21||!Float.isFinite(forearm))return Float.NaN;
  float gap=distance(wx,wy,x[0],y[0],aspect);
  if(!Float.isFinite(gap)||gap>.08f)return Float.NaN;
  float palm=distance(x[0],y[0],x[9],y[9],aspect);
  if(!Float.isFinite(palm)||palm<.025f)return Float.NaN;
  float bend=delta(angle(x[0],y[0],x[9],y[9],aspect),forearm);
  // A reversed palm is ambiguous in projected 2D; do not guess rotation.
  return Float.isFinite(bend)&&Math.abs(bend)<=90?clamp(bend,-25,25):Float.NaN;
 }
 // Projected 2D bend of consecutive landmark segments, not 3D curl.
 // Reject collapsed or implausibly small segments instead of guessing.
 static float jointBend(float[] x,float[] y,int a,int b,int c,float aspect,float minimum){
  float ab=distance(x[a],y[a],x[b],y[b],aspect),bc=distance(x[b],y[b],x[c],y[c],aspect);
  if(!Float.isFinite(ab)||!Float.isFinite(bc)||ab<minimum||bc<minimum)return Float.NaN;
  double dot=((x[b]-x[a])*aspect)*((x[c]-x[b])*aspect)+(y[b]-y[a])*(y[c]-y[b]);
  double cosine=Math.max(-1,Math.min(1,dot/(ab*(double)bc)));
  float degrees=(float)Math.toDegrees(Math.acos(cosine));
  return clamp((degrees-15)/85,0,1);
 }
 static float[] fingerBends(float[] x,float[] y,float aspect){return fingerBends(x,y,aspect,new float[DIGITS_PER_HAND]);}
 static float[] fingerBends(float[] x,float[] y,float aspect,float[] values){
  if(values.length!=DIGITS_PER_HAND||values==x||values==y)throw new IllegalArgumentException("Finger workspace");
  java.util.Arrays.fill(values,Float.NaN);
  if(x.length<21||y.length<21||!aspect(aspect))return values;
  float palm=distance(x[0],y[0],x[9],y[9],aspect);
  if(!Float.isFinite(palm)||palm<.025f)return values;
  float minimum=Math.max(.004f,palm*.08f);
  for(int digit=0;digit<5;digit++){
   int base=1+digit*4;
   for(int j=0;j<3;j++){
    int b=base+j,a=j==0?0:b-1;
    values[digit*3+j]=jointBend(x,y,a,b,b+1,aspect,minimum);
   }
  }
  return values;
 }
 static float clamp(float v,float lo,float hi){return Math.max(lo,Math.min(hi,v));}
 static boolean point(float x,float y){return Float.isFinite(x)&&Float.isFinite(y)&&x>=-.25f&&x<=1.25f&&y>=-.25f&&y<=1.25f;}
 static boolean aspect(float a){return Float.isFinite(a)&&a>=.25f&&a<=4f;}
 static float distance(float ax,float ay,float bx,float by,float aspect){
  if(!point(ax,ay)||!point(bx,by)||!aspect(aspect))return Float.NaN;
  return (float)Math.hypot((ax-bx)*aspect,ay-by);
 }
 static float angle(float ax,float ay,float bx,float by,float aspect){
  float span=distance(ax,ay,bx,by,aspect);if(!Float.isFinite(span)||span<.015f)return Float.NaN;
  return (float)Math.toDegrees(Math.atan2(-(bx-ax)*aspect,by-ay));
 }
 static float delta(float a,float b){if(!Float.isFinite(a)||!Float.isFinite(b))return Float.NaN;float d=a-b;while(d>180)d-=360;while(d< -180)d+=360;return d;}
 // Assign both hands jointly; never force a duplicate wrist to the opposite arm.
 // Missing body wrist permits a screen-side fallback only if no body wrists are fresh.
 static int[] assign(float[][] hands,float[][] wrists,float aspect){return assign(hands,wrists,aspect,true);}
 // If a body tracker is active, an absent wrist is not evidence of
 // screen-side ownership. Hand-only mode can use a fresh accepted wrist.
 static int[] assign(float[][] hands,float[][] wrists,float aspect,boolean screenFallback){
  return new Association().assign(hands,hands.length,wrists,aspect,screenFallback);
 }
 // One worker owns this workspace; returned assignments are borrowed
 // until the next call. Explicit count excludes stale detections.
 static final class Association{
  private final float[][] cost=new float[2][2],scores=new float[3][3];
  private final int[] best=new int[2],agreed=new int[2];
  int[] assign(float[][] hands,int handCount,float[][] wrists,float aspect,boolean screenFallback){
  if(handCount<0||handCount>2||handCount>hands.length||wrists.length!=2||!aspect(aspect))throw new IllegalArgumentException("Hand association");
  boolean left=point(wrists[0][0],wrists[0][1]),right=point(wrists[1][0],wrists[1][1]);
  for(int h=0;h<handCount;h++)for(int s=0;s<2;s++){
   float x=hands[h][0],y=hands[h][1],v=Float.POSITIVE_INFINITY;
   if(point(x,y)){
    boolean own=s==0?left:right,other=s==0?right:left;
    if(own){float d=distance(x,y,wrists[s][0],wrists[s][1],aspect);if(Float.isFinite(d)&&d<=.18f)v=d;}
    else if(screenFallback&&((x<.46f&&s==0)||(x>.54f&&s==1))){
     // An untracked second hand can re-enter without waiting for the
     // first to disappear, but only clearly away from its fresh anchor.
     float separation=other?distance(x,y,wrists[1-s][0],wrists[1-s][1],aspect):Float.POSITIVE_INFINITY;
     if(separation>.22f)v=.12f;
    }
   }cost[h][s]=v;
  }
  best[0]=best[1]=-1;float bestCost=Float.POSITIVE_INFINITY;
  for(float[] row:scores)java.util.Arrays.fill(row,Float.POSITIVE_INFINITY);
  for(int a=-1;a<2;a++)for(int b=-1;b<2;b++){
   if(handCount==0&&a!=-1||handCount<2&&b!=-1||a>=0&&a==b)continue;
   float v=(a<0?.20f:cost[0][a])+(b<0?.20f:cost[1][b]);
   scores[a+1][b+1]=v;
   if(v<bestCost){bestCost=v;best[0]=a;best[1]=b;}
  }
  // A near-tied alternative that changes a hand's owner is insufficient
  // evidence. Keep independent unambiguous assignments, hold the others.
  // Distinguish ownership ambiguity from simply dropping an observation:
  // compare only alternatives assigning the same number of hands.
  int count=(best[0]>=0?1:0)+(best[1]>=0?1:0);
  agreed[0]=best[0];agreed[1]=best[1];
  for(int a=-1;a<2;a++)for(int b=-1;b<2;b++){
   if((a>=0?1:0)+(b>=0?1:0)!=count||scores[a+1][b+1]>bestCost+.025f)continue;
   // Two detections competing for the same slot are not evidence of a
   // side swap. Retain the nearest one unless an opposite owner is viable.
   if(best[0]>=0&&a>=0&&a!=best[0]||best[0]>=0&&a<0&&b>=0&&b!=best[0])agreed[0]=-1;
   if(best[1]>=0&&b>=0&&b!=best[1]||best[1]>=0&&b<0&&a>=0&&a!=best[1])agreed[1]=-1;
  }
  return agreed;
  }
 }
 private static final int[] GRIP_TIPS={8,12,16,20};
 static float grip(float[] x,float[] y,float aspect){
  if(x.length<21||y.length<21||!aspect(aspect))return Float.NaN;
  float open=0;int valid=0;
  for(int tip:GRIP_TIPS){
   float base=distance(x[0],y[0],x[tip-2],y[tip-2],aspect),end=distance(x[0],y[0],x[tip],y[tip],aspect);
   if(!Float.isFinite(base)||base<.01f||!Float.isFinite(end))continue;
   open+=clamp((end/base-.8f)/.65f,0,1);valid++;
  }
  return valid>=3?1-open/valid:Float.NaN;
 }
}
