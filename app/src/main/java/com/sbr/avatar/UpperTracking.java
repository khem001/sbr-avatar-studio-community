package com.sbr.avatar;
import android.content.Context;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import java.util.List;
import java.util.Arrays;

/** Owned by the camera worker; optional models share the same rotated frame. */
final class UpperTracking implements AutoCloseable {
    private PoseLandmarker pose;
    private HandLandmarker hands;
    private long lastPose=-1000,lastHands=-1000;
    private final float[] body=new float[5],grip=new float[2];
    private final float[] wristX={Float.NaN,Float.NaN},wristY={Float.NaN,Float.NaN};
    private boolean bodyFailed=false,handFailed=false;
    UpperTracking(Context c,boolean bodyOn,boolean handOn){
        try {
            if(bodyOn)pose=PoseLandmarker.createFromOptions(c,PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_lite.task").build())
                .setRunningMode(RunningMode.VIDEO).setNumPoses(1).build());
        } catch(Exception e){bodyFailed=true;}
        try {
            if(handOn)hands=HandLandmarker.createFromOptions(c,HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
                .setRunningMode(RunningMode.VIDEO).setNumHands(2).build());
        } catch(Exception e){handFailed=true;}
    }
    String warning(){return (bodyFailed?" · ไหล่/แขนขัดข้อง":"")+(handFailed?" · มือขัดข้อง":"");}
    private static float clamp(float n,float a,float b){return Math.max(a,Math.min(b,n));}
    private static boolean visible(NormalizedLandmark p){return p.visibility().orElse(1f)>=.55f&&Float.isFinite(p.x())&&Float.isFinite(p.y());}
    private static float angle(NormalizedLandmark a,NormalizedLandmark b,float aspect){
        return (float)Math.toDegrees(Math.atan2(-(b.x()-a.x())*aspect,b.y()-a.y()));
    }
    private static float delta(float a,float b){float d=a-b;while(d>180)d-=360;while(d< -180)d+=360;return d;}
    private static float dist(NormalizedLandmark a,NormalizedLandmark b,float aspect){return (float)Math.hypot((a.x()-b.x())*aspect,a.y()-b.y());}
    private void arm(List<NormalizedLandmark> p,int slot,int shoulder,int elbow,int wrist,float aspect){
        NormalizedLandmark s=p.get(shoulder),e=p.get(elbow),w=p.get(wrist);
        if(!visible(s)||!visible(e))return;
        float a=angle(s,e,aspect);body[1+slot*2]=clamp(a,-155,155);
        if(visible(w)){body[2+slot*2]=clamp(delta(angle(e,w,aspect),a),-130,130);wristX[slot]=w.x();wristY[slot]=w.y();}
    }
    void update(MPImage image,long now,float aspect,float[] out){
        if(pose!=null&&now-lastPose>=140){
            lastPose=now;Arrays.fill(body,0);Arrays.fill(wristX,Float.NaN);Arrays.fill(wristY,Float.NaN);
            try{var result=pose.detectForVideo(image,now);if(!result.landmarks().isEmpty()){
                var p=result.landmarks().get(0);if(p.size()>=17){
                    var l=p.get(12);var rr=p.get(11);
                    if(visible(l)&&visible(rr)){
                        // Assign screen-left/right, independent of camera mirroring.
                        int left=l.x()<rr.x()?12:11,right=left==12?11:12;
                        var a=p.get(left);var b=p.get(right);
                        body[0]=clamp((float)Math.toDegrees(Math.atan2(b.y()-a.y(),(b.x()-a.x())*aspect)),-18,18);
                        arm(p,0,left,left+2,left+4,aspect);arm(p,1,right,right+2,right+4,aspect);
                    }
                }
            }}catch(Exception e){bodyFailed=true;try{pose.close();}catch(Exception ignored){}pose=null;}
        }
        if(hands!=null&&now-lastHands>=170){
            lastHands=now;Arrays.fill(grip,0);
            try{var result=hands.detectForVideo(image,now);boolean[] assigned=new boolean[2];for(var p:result.landmarks()){
                if(p.size()<21)continue;
                var wrist=p.get(0);int side=wrist.x()<.5f?0:1;
                if(Float.isFinite(wristX[0])&&Float.isFinite(wristX[1])){
                    double d0=Math.hypot((wrist.x()-wristX[0])*aspect,wrist.y()-wristY[0]);
                    double d1=Math.hypot((wrist.x()-wristX[1])*aspect,wrist.y()-wristY[1]);side=d0<d1?0:1;
                }
                if(assigned[side]){if(assigned[1-side])continue;side=1-side;}assigned[side]=true;
                float open=0;for(int tip:new int[]{8,12,16,20}){
                    float base=dist(wrist,p.get(tip-2),aspect);
                    open+=clamp((dist(wrist,p.get(tip),aspect)/Math.max(.001f,base)-.8f)/.65f,0,1)*.25f;
                }grip[side]=1-open;
                if(pose==null){body[1+side*2]=side==0?65:-65;body[2+side*2]=side==0?70:-70;}
            }
            if(pose==null)for(int i=0;i<2;i++)if(!assigned[i]){body[1+i*2]=0;body[2+i*2]=0;}
            }catch(Exception e){handFailed=true;try{hands.close();}catch(Exception ignored){}hands=null;Arrays.fill(grip,0);if(pose==null)Arrays.fill(body,0);}
        }
        System.arraycopy(body,0,out,13,5);System.arraycopy(grip,0,out,18,2);
    }
    public void close(){if(pose!=null){try{pose.close();}catch(Exception ignored){}pose=null;}if(hands!=null){try{hands.close();}catch(Exception ignored){}hands=null;}}
}
