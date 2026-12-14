package com.sbr.avatar;
import android.content.Context;
import android.graphics.Bitmap;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker;
import java.io.*;
import java.util.function.BooleanSupplier;
/** Uses the existing bundled pose model, sequentially after face inference. */
final class BodyHintInference {
 static float[][] run(Context context,Bitmap source,BooleanSupplier cancel)throws Exception{
  synchronized(PinnedSamModels.LOCK){
   if(HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy)throw new IOException("หยุด Studio ก่อน");
   ImageMaskEngine.check(cancel);
   int w=source.getWidth(),h=source.getHeight();ImageMaskEngine.count(w,h);
   PoseLandmarker.PoseLandmarkerOptions options=PoseLandmarker.PoseLandmarkerOptions.builder().setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_lite.task").build()).setRunningMode(RunningMode.IMAGE).setNumPoses(2).build();
   MPImage image=new BitmapImageBuilder(source).build();PoseLandmarker detector=null;
   try{
    detector=PoseLandmarker.createFromOptions(context,options);
    var result=detector.detect(image);ImageMaskEngine.check(cancel);
    if(result.landmarks().size()!=1)return null;
    var points=result.landmarks().get(0);if(points.size()<25)return null;
    float[][] xy=new float[BodyHintMath.IDS.length][];
    for(int i=0;i<xy.length;i++){
     var point=points.get(BodyHintMath.IDS[i]);float[] p={point.x()*w,point.y()*h};
     if(point.visibility().orElse(0f)>=.65f&&BodyHintMath.valid(p,w,h))xy[i]=p;
    }
    return xy;
   }finally{try{if(detector!=null)detector.close();}finally{image.close();}}
  }
 }
}
