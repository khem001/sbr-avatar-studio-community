package com.sbr.avatar;
import android.content.Context;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import java.util.List;

/** Owned by the camera worker; optional models share the same rotated frame. */
final class UpperTracking implements AutoCloseable {
 private PoseLandmarker pose;private HandLandmarker hands;
 private long lastPose=-1000,lastHands=-1000;
 private final TrackingFreshness body=new TrackingFreshness(5),grip=new TrackingFreshness(2),wrists=new TrackingFreshness(4),handWristHistory=new TrackingFreshness(4),digits=new TrackingFreshness(2*UpperTrackingMath.DIGITS_PER_HAND),forearms=new TrackingFreshness(6),wristBends=new TrackingFreshness(2);
 // Fixed camera-worker workspace; only the accepted prefix belongs to
 // the current hand result. Nothing here escapes to the UI or renderer.
 private final float[][] positions=new float[2][2],handX=new float[2][21],handY=new float[2][21],bends=new float[2][UpperTrackingMath.DIGITS_PER_HAND],current=new float[2][2];
 private final float[] grips=new float[2];
 private final UpperTrackingMath.Association association=new UpperTrackingMath.Association();
 private boolean bodyFailed=false,handFailed=false;
 private int screenLeftShoulder=-1;private long shoulderOrderAt=-1;
 UpperTracking(Context c,boolean bodyOn,boolean handOn){
  try{if(bodyOn)pose=PoseLandmarker.createFromOptions(c,PoseLandmarker.PoseLandmarkerOptions.builder().setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_lite.task").build()).setRunningMode(RunningMode.VIDEO).setNumPoses(1).build());}catch(Exception e){bodyFailed=true;}
  try{if(handOn)hands=HandLandmarker.createFromOptions(c,HandLandmarker.HandLandmarkerOptions.builder().setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build()).setRunningMode(RunningMode.VIDEO).setNumHands(2).build());}catch(Exception e){handFailed=true;}
 }
 String warning(){return (bodyFailed?" · ไหล่/แขนขัดข้อง":"")+(handFailed?" · มือขัดข้อง":"");}
 private static boolean visible(NormalizedLandmark p){return p.visibility().orElse(1f)>=.55f&&UpperTrackingMath.point(p.x(),p.y());}
 private static float angle(NormalizedLandmark a,NormalizedLandmark b,float aspect){return UpperTrackingMath.angle(a.x(),a.y(),b.x(),b.y(),aspect);}
 private void arm(List<NormalizedLandmark> p,int slot,int shoulder,int elbow,int wrist,float aspect,float roll,long now){
  NormalizedLandmark s=p.get(shoulder),e=p.get(elbow),w=p.get(wrist);
  if(visible(w)){wrists.observe(slot*2,w.x(),now);wrists.observe(slot*2+1,w.y(),now);}
  if(!visible(s)||!visible(e))return;
  float a=angle(s,e,aspect);if(!Float.isFinite(a))return;
  body.observe(1+slot*2,UpperTrackingMath.clamp(UpperTrackingMath.shoulderRelative(a,roll),-155,155),now);
  if(visible(w)){
   float direction=angle(e,w,aspect),d=UpperTrackingMath.delta(direction,a);
   if(Float.isFinite(d)){
    body.observe(2+slot*2,UpperTrackingMath.clamp(d,-130,130),now);
    forearms.observe(slot*3,direction,now);forearms.observe(slot*3+1,w.x(),now);forearms.observe(slot*3+2,w.y(),now);
   }
  }
 }
 void update(MPImage image,long now,float aspect,boolean infer,float[] out){
  if(infer&&UpperTrackingMath.aspect(aspect)){
   if(pose!=null&&now-lastPose>=140){
    lastPose=now;
    try{
     var result=pose.detectForVideo(image,now);if(!result.landmarks().isEmpty()){
      var p=result.landmarks().get(0);if(p.size()>=17){
       var l=p.get(12);var r=p.get(11);
       if(visible(l)&&visible(r)){
        int left=l.x()<r.x()?12:11,right=left==12?11:12;
        var a=p.get(left);var b=p.get(right);
        float span=UpperTrackingMath.distance(a.x(),a.y(),b.x(),b.y(),aspect);
        if(Float.isFinite(span)&&span>=.035f){
         // A sudden shoulder order reversal while the previous pose is
         // fresh is ambiguous in 2D. Hold rather than swap arm channels.
         if(screenLeftShoulder<0||now-shoulderOrderAt>TrackingFreshness.HOLD_MS||screenLeftShoulder==left){
         screenLeftShoulder=left;shoulderOrderAt=now;
         float roll=(float)Math.toDegrees(Math.atan2(b.y()-a.y(),(b.x()-a.x())*aspect));
         body.observe(0,UpperTrackingMath.clamp(roll,-18,18),now);
         arm(p,0,left,left+2,left+4,aspect,roll,now);arm(p,1,right,right+2,right+4,aspect,roll,now);
         }
        }
       }
      }
     }
    }catch(Exception e){bodyFailed=true;try{pose.close();}catch(Exception ignored){}pose=null;}
   }
   if(hands!=null&&now-lastHands>=170){
    lastHands=now;
    try{
     var result=hands.detectForVideo(image,now);
     int count=0;
     for(var p:result.landmarks()){
      if(p.size()<21||count>=2)continue;
      float[] x=handX[count],y=handY[count];for(int i=0;i<21;i++){x[i]=p.get(i).x();y[i]=p.get(i).y();}
      float g=UpperTrackingMath.grip(x,y,aspect);if(!UpperTrackingMath.point(x[0],y[0]))continue;
      float[] finger=UpperTrackingMath.fingerBends(x,y,aspect,bends[count]);
      boolean valid=Float.isFinite(g);for(float v:finger)if(Float.isFinite(v)){valid=true;break;}
      if(!valid)continue;
      positions[count][0]=x[0];positions[count][1]=y[0];grips[count]=g;count++;
     }
     TrackingFreshness anchors=pose!=null?wrists:handWristHistory;
     for(int s=0;s<2;s++){current[s][0]=anchors.value(s*2,now,Float.NaN);current[s][1]=anchors.value(s*2+1,now,Float.NaN);}
     int[] assigned=association.assign(positions,count,current,aspect,pose==null);
     for(int i=0;i<count;i++)if(assigned[i]>=0){
      int slot=assigned[i];grip.observe(slot,grips[i],now);
      handWristHistory.observe(slot*2,positions[i][0],now);handWristHistory.observe(slot*2+1,positions[i][1],now);
      float[] finger=bends[i];
      for(int j=0;j<finger.length;j++)digits.observe(slot*UpperTrackingMath.DIGITS_PER_HAND+j,finger[j],now);
      // Direction and matching wrist coordinates come from one valid
      // forearm observation; neither grip nor hand location invents it.
      int k=slot*3;
      float bend=UpperTrackingMath.wristBend(forearms.value(k,now,Float.NaN),forearms.value(k+1,now,Float.NaN),forearms.value(k+2,now,Float.NaN),handX[i],handY[i],aspect);
      wristBends.observe(slot,bend,now);
     }
    }catch(Exception e){handFailed=true;try{hands.close();}catch(Exception ignored){}hands=null;}
   }
  }
  // Read retained samples even when inference is throttled; expired channels ease
  // to neutral through the existing time-normalized TrackingContinuity filter.
  for(int i=0;i<5;i++)out[13+i]=body.value(i,now,0);
  for(int i=0;i<2;i++)out[18+i]=grip.value(i,now,0);
  for(int i=0;i<2*UpperTrackingMath.DIGITS_PER_HAND&&UpperTrackingMath.DIGIT_OFFSET+i<out.length;i++)
   out[UpperTrackingMath.DIGIT_OFFSET+i]=digits.value(i,now,0);
  for(int i=0;i<2&&UpperTrackingMath.WRIST_OFFSET+i<out.length;i++)
   out[UpperTrackingMath.WRIST_OFFSET+i]=wristBends.value(i,now,0);
 }
 // Geometry changes invalidate screen-side identities and retained coordinates,
 // but the existing MediaPipe instances and monotonic VIDEO clock stay alive.
 void clearObservations(){body.clear();grip.clear();wrists.clear();handWristHistory.clear();screenLeftShoulder=-1;shoulderOrderAt=-1;digits.clear();forearms.clear();wristBends.clear();}
 public void close(){if(pose!=null){try{pose.close();}catch(Exception ignored){}pose=null;}if(hands!=null){try{hands.close();}catch(Exception ignored){}hands=null;}clearObservations();}
}
