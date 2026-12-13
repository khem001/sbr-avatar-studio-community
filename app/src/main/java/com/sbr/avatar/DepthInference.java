package com.sbr.avatar;
import ai.onnxruntime.*;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import java.io.*;
import java.nio.FloatBuffer;
import java.util.*;
import java.util.function.BooleanSupplier;
/** One local CPU session at a time, verified model bytes and strict tensor contract. */
final class DepthInference {
 private static void guard(Context context,long bytes)throws IOException{
  if(HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy)throw new IOException("หยุด Studio และเสียง AI ก่อน");
  ActivityManager am=context.getSystemService(ActivityManager.class);if(am==null)throw new IOException("ตรวจ RAM ไม่ได้");
  ActivityManager.MemoryInfo mem=new ActivityManager.MemoryInfo();am.getMemoryInfo(mem);
  if(mem.lowMemory||mem.availMem<mem.threshold||mem.availMem-mem.threshold<Math.max(2048L*1024*1024,bytes*4))throw new IOException("RAM ว่างไม่พอสำหรับ Depth");
 }
 static byte[] run(Context context,Bitmap source,BooleanSupplier cancel,SamMaskInference.Progress progress)throws Exception{
  synchronized(PinnedSamModels.LOCK){
   guard(context,0);ImageMaskEngine.check(cancel);progress.update("Depth Anything V2 · ตรวจ SHA-256");
   PinnedSamModels models=new PinnedSamModels(new File(context.getFilesDir(),"pinned-sam-v1"));
   File file=models.verify(PinnedSamModels.Kind.DEPTH,cancel);guard(context,file.length());
   DepthMath.Fit fit=new DepthMath.Fit(source.getWidth(),source.getHeight());
   float[] input=new float[3*DepthMath.N];Bitmap resized=Bitmap.createScaledBitmap(source,fit.w,fit.h,true);
   try{int[] row=new int[fit.w];for(int y=0;y<fit.h;y++){ImageMaskEngine.check(cancel);resized.getPixels(row,0,row.length,0,y,row.length,1);for(int x=0;x<fit.w;x++)DepthMath.rgb(input,(fit.y+y)*DepthMath.SIDE+fit.x+x,row[x]);}}finally{if(resized!=source)resized.recycle();}
   guard(context,file.length());ImageMaskEngine.check(cancel);progress.update("กำลังโหลด Depth CPU");
   OrtEnvironment env=OrtEnvironment.getEnvironment();float[] raw;
   try(OrtSession.SessionOptions options=new OrtSession.SessionOptions()){
    options.setIntraOpNumThreads(2);options.setInterOpNumThreads(1);options.setCPUArenaAllocator(false);options.setMemoryPatternOptimization(false);
    try(OrtSession session=env.createSession(file.getAbsolutePath(),options)){
     if(!session.getInputNames().equals(Collections.singleton("pixel_values"))||!session.getOutputNames().equals(Collections.singleton("predicted_depth")))throw new IOException("Depth model names");
     ValueInfo in=session.getInputInfo().get("pixel_values").getInfo(),out=session.getOutputInfo().get("predicted_depth").getInfo();
     if(!(in instanceof TensorInfo)||!(out instanceof TensorInfo))throw new IOException("Depth tensor type");
     TensorInfo ti=(TensorInfo)in,to=(TensorInfo)out;
     if(ti.type!=OnnxJavaType.FLOAT||to.type!=OnnxJavaType.FLOAT||!DepthMath.inputShape(ti.getShape())||!DepthMath.outputShape(to.getShape(),true))throw new IOException("Depth tensor contract");
     ImageMaskEngine.check(cancel);progress.update("กำลังประเมินความลึก · ยกเลิกได้หลัง inference คืนผล");
     try(OnnxTensor tensor=OnnxTensor.createTensor(env,FloatBuffer.wrap(input),new long[]{1,3,DepthMath.SIDE,DepthMath.SIDE});OrtSession.Result result=session.run(Collections.singletonMap("pixel_values",tensor))){
      ImageMaskEngine.check(cancel);OnnxValue value=result.get("predicted_depth").orElseThrow(()->new IOException("Missing depth"));
      if(!(value instanceof OnnxTensor))throw new IOException("Depth output type");OnnxTensor t=(OnnxTensor)value;
      if(t.getInfo().type!=OnnxJavaType.FLOAT||!DepthMath.outputShape(t.getInfo().getShape(),false))throw new IOException("Depth output shape");
      FloatBuffer b=t.getFloatBuffer();if(b==null||b.remaining()!=DepthMath.N)throw new IOException("Depth output buffer");raw=new float[b.remaining()];b.get(raw);
     }
    }
   }
   progress.update("กำลังจัดแนว Depth กับภาพเดิม");return DepthMath.resize(raw,fit,source.getWidth(),source.getHeight(),cancel);
  }
 }
}
