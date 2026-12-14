package com.sbr.avatar;
import ai.onnxruntime.*;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import java.io.*;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Experimental user-supplied exact ONNX, no bundled model or remote inference. */
final class SemanticInference {
 private static void guard(Context context,long bytes)throws IOException{
  if(HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy)throw new IOException("หยุด Studio และเสียง AI ก่อน");
  ActivityManager am=context.getSystemService(ActivityManager.class);
  if(am==null)throw new IOException("ตรวจ RAM ไม่ได้");
  ActivityManager.MemoryInfo mem=new ActivityManager.MemoryInfo();am.getMemoryInfo(mem);
  if(mem.lowMemory||mem.availMem<mem.threshold||mem.availMem-mem.threshold<Math.max(4L*1024*1024*1024,bytes*6))throw new IOException("RAM ว่างไม่พอสำหรับ AnimeSeg ทดลอง");
 }
 static byte[] run(Context context,Bitmap source,BooleanSupplier cancel,SamMaskInference.Progress progress)throws Exception{
  synchronized(PinnedSamModels.LOCK){
   ImageMaskEngine.count(source.getWidth(),source.getHeight());
   guard(context,0);ImageMaskEngine.check(cancel);progress.update("AnimeSeg ONNX · ตรวจ SHA-256");
   PinnedSamModels models=new PinnedSamModels(new File(context.getFilesDir(),"pinned-sam-v1"));
   File file=models.verify(PinnedSamModels.Kind.SEMANTIC,cancel);
   if(file.length()!=468065838L)throw new IOException("Semantic model size");
   guard(context,file.length());
   int side=SemanticLayerPlan.SIDE;
   float[] input=new float[3*SemanticLayerPlan.N];
   Bitmap resized=Bitmap.createScaledBitmap(source,side,side,true);
   try{
    int[] row=new int[side];
    for(int y=0;y<side;y++){ImageMaskEngine.check(cancel);resized.getPixels(row,0,side,0,y,side,1);for(int x=0;x<side;x++)SemanticLayerPlan.rgb(input,y*side+x,row[x]);}
   }finally{if(resized!=source)resized.recycle();}
   guard(context,file.length());ImageMaskEngine.check(cancel);progress.update("AnimeSeg · กำลังโหลด CPU");
   OrtEnvironment env=OrtEnvironment.getEnvironment();int[] raw;
   long[] inputShape={1,3,side,side},outputShape={1,side,side};
   try(OrtSession.SessionOptions options=new OrtSession.SessionOptions()){
    options.setIntraOpNumThreads(2);options.setInterOpNumThreads(1);options.setCPUArenaAllocator(false);options.setMemoryPatternOptimization(false);
    try(OrtSession session=env.createSession(file.getAbsolutePath(),options)){
     if(!session.getInputNames().equals(Collections.singleton("normalized_rgb"))||!session.getOutputNames().equals(Collections.singleton("labels")))throw new IOException("Semantic tensor names");
     ValueInfo in=session.getInputInfo().get("normalized_rgb").getInfo(),out=session.getOutputInfo().get("labels").getInfo();
     if(!(in instanceof TensorInfo)||!(out instanceof TensorInfo))throw new IOException("Semantic tensor type");
     TensorInfo ti=(TensorInfo)in,to=(TensorInfo)out;
     if(ti.type!=OnnxJavaType.FLOAT||to.type!=OnnxJavaType.INT32||!Arrays.equals(ti.getShape(),inputShape)||!Arrays.equals(to.getShape(),outputShape))throw new IOException("Semantic tensor contract");
     ImageMaskEngine.check(cancel);progress.update("กำลังจำแนก 12 คลาส · ยกเลิกได้หลัง native inference คืนผล");
     try(OnnxTensor tensor=OnnxTensor.createTensor(env,FloatBuffer.wrap(input),inputShape);OrtSession.Result result=session.run(Collections.singletonMap("normalized_rgb",tensor))){
      ImageMaskEngine.check(cancel);
      OnnxValue value=result.get("labels").orElseThrow(()->new IOException("Missing semantic output"));
      if(!(value instanceof OnnxTensor))throw new IOException("Semantic output type");
      OnnxTensor labels=(OnnxTensor)value;
      if(labels.getInfo().type!=OnnxJavaType.INT32||!Arrays.equals(labels.getInfo().getShape(),outputShape))throw new IOException("Semantic output shape");
      IntBuffer buf=labels.getIntBuffer();if(buf==null||buf.remaining()!=SemanticLayerPlan.N)throw new IOException("Semantic output buffer");
      raw=new int[buf.remaining()];buf.get(raw);
     }
    }
   }
   progress.update("กำลังจัดแนวคลาสกลับสู่ภาพต้นฉบับ");
   return SemanticLayerPlan.resizeLabels(raw,source.getWidth(),source.getHeight(),cancel);
  }
 }
}
