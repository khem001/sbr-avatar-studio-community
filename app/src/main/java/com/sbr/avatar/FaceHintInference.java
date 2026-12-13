package com.sbr.avatar;
import android.content.Context;
import android.graphics.Bitmap;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker;
import java.io.*;
import java.util.function.BooleanSupplier;
import org.json.*;
/** Reuse the bundled face model in still-image mode, not a second tracking session. */
final class FaceHintInference {
 static JSONObject run(Context context,Bitmap source,BooleanSupplier cancel)throws Exception{
  synchronized(PinnedSamModels.LOCK){
   if(HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy)throw new IOException("หยุด Studio ก่อน");
   ImageMaskEngine.check(cancel);
   int w=source.getWidth(),h=source.getHeight();ImageMaskEngine.count(w,h);
   float[] xy=new float[FaceHintMath.IDS.length*2];
   FaceLandmarker.FaceLandmarkerOptions options=FaceLandmarker.FaceLandmarkerOptions.builder().setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build()).setRunningMode(RunningMode.IMAGE).setNumFaces(2).build();
   MPImage image=new BitmapImageBuilder(source).build();FaceLandmarker detector=null;
   try{
    detector=FaceLandmarker.createFromOptions(context,options);
    var result=detector.detect(image);ImageMaskEngine.check(cancel);
    if(result.faceLandmarks().size()!=1)throw new IOException("ต้องตรวจพบใบหน้าเดียว · ภาพอนิเมะบางภาพอาจตรวจไม่พบ");
    var landmarks=result.faceLandmarks().get(0);
    if(landmarks.size()<=454)throw new IOException("Face landmark output");
    for(int i=0;i<FaceHintMath.IDS.length;i++){var point=landmarks.get(FaceHintMath.IDS[i]);xy[2*i]=point.x()*w;xy[2*i+1]=point.y()*h;}
   }finally{try{if(detector!=null)detector.close();}finally{image.close();}}
   FaceHintMath.validate(xy,w,h);JSONArray landmarks=new JSONArray();
   for(int i=0;i<FaceHintMath.IDS.length;i++)landmarks.put(new JSONObject().put("id",FaceHintMath.IDS[i]).put("name",FaceHintMath.NAMES[i]).put("xy",new JSONArray().put(xy[i*2]).put(xy[i*2+1])));
   JSONArray candidates=new JSONArray();
   for(int i=0;i<3;i++){int a=i==0?0:i==1?4:8,b=a+1;float[] center=FaceHintMath.center(xy,a,b);candidates.put(new JSONObject().put("region",i==0?"eye33":i==1?"eye263":"mouth").put("xy",new JSONArray().put(center[0]).put(center[1])));}
   return new JSONObject().put("format","sbr-face-hints/1").put("width",w).put("height",h).put("model","bundled_mediapipe_face_landmarker").put("landmarks",landmarks).put("candidate_centers",candidates).put("visual_review","required").put("semantic_segmentation",false).put("rig_applied",false);
  }
 }
}
