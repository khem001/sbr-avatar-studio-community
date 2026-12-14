package com.sbr.avatar;
import ai.onnxruntime.*;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Debug;
import android.os.SystemClock;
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
 static final class Result{
  final byte[] labels;
  final long verifyMs,prepareMs,loadMs,inferenceMs,projectMs,pssBeforeKiB,pssLoadedKiB,pssOutputKiB;
  Result(byte[] labels,long verifyMs,long prepareMs,long loadMs,long inferenceMs,long projectMs,long pssBeforeKiB,long pssLoadedKiB,long pssOutputKiB){
   this.labels=labels;this.verifyMs=verifyMs;this.prepareMs=prepareMs;this.loadMs=loadMs;this.inferenceMs=inferenceMs;this.projectMs=projectMs;this.pssBeforeKiB=pssBeforeKiB;this.pssLoadedKiB=pssLoadedKiB;this.pssOutputKiB=pssOutputKiB;
  }
  String summary(){
   if(pssBeforeKiB<0)return "ใช้ผล Semantic เดิม · ตรวจ SHA "+verifyMs+" ms · ไม่โหลดหรือรันโมเดลซ้ำ";
   return "CPU 2 threads · SHA "+verifyMs+" ms · เตรียมภาพ "+prepareMs+" ms · โหลด "+loadMs+" ms · inference "+inferenceMs+" ms · จัดแนว "+projectMs+" ms · PSS ก่อน/โหลด/ผล "+(pssBeforeKiB/1024)+"/"+(pssLoadedKiB/1024)+"/"+(pssOutputKiB/1024)+" MiB (ตัวอย่างรายช่วง ไม่ใช่ RAM สูงสุด)";
  }
 }
 static final String CACHE_KEY=PinnedSamModels.Kind.SEMANTIC.sha+":rgb-white-768-v1";
 static Result run(Context context,Bitmap source,String sourceHash,SemanticLayerPlan.Cache cache,BooleanSupplier cancel,SamMaskInference.Progress progress)throws Exception{
  synchronized(PinnedSamModels.LOCK){
   ImageMaskEngine.count(source.getWidth(),source.getHeight());
   ImageMaskEngine.check(cancel);progress.update("AnimeSeg ONNX · ตรวจ SHA-256");
   long ticket=cache.ticket();
   long start=SystemClock.elapsedRealtime();
   PinnedSamModels models=new PinnedSamModels(new File(context.getFilesDir(),"pinned-sam-v1"));
   File file=models.verify(PinnedSamModels.Kind.SEMANTIC,cancel);
   if(file.length()!=468065838L)throw new IOException("Semantic model size");
   long verifyMs=SystemClock.elapsedRealtime()-start;
   byte[] cached=cache.get(ticket,sourceHash,CACHE_KEY,source.getWidth(),source.getHeight());
   if(cached!=null){ImageMaskEngine.check(cancel);return new Result(cached,verifyMs,0,0,0,0,-1,-1,-1);}
   guard(context,file.length());start=SystemClock.elapsedRealtime();
   int side=SemanticLayerPlan.SIDE;
   float[] input=new float[3*SemanticLayerPlan.N];
   Bitmap resized=Bitmap.createScaledBitmap(source,side,side,true);
   try{
    int[] row=new int[side];
    for(int y=0;y<side;y++){ImageMaskEngine.check(cancel);resized.getPixels(row,0,side,0,y,side,1);for(int x=0;x<side;x++)SemanticLayerPlan.rgb(input,y*side+x,row[x]);}
   }finally{if(resized!=source)resized.recycle();}
   long prepareMs=SystemClock.elapsedRealtime()-start;
   guard(context,file.length());ImageMaskEngine.check(cancel);progress.update("AnimeSeg · กำลังโหลด CPU");
   long pssBefore=Debug.getPss(),pssLoaded,pssOutput,loadMs,inferenceMs;
   String stage="โหลด Session";
   OrtEnvironment env=OrtEnvironment.getEnvironment();int[] raw;
   long[] inputShape={1,3,side,side},outputShape={1,side,side};
   try(OrtSession.SessionOptions options=new OrtSession.SessionOptions()){
    options.setIntraOpNumThreads(2);options.setInterOpNumThreads(1);options.setCPUArenaAllocator(false);options.setMemoryPatternOptimization(false);
    // One image per session: avoid extra prepacked weights and idle spins.
    // These are supported ORT 1.20 settings; benchmark trade-offs on device.
    options.addConfigEntry("session.disable_prepacking","1");
    options.addConfigEntry("session.intra_op.allow_spinning","0");
    options.addConfigEntry("session.inter_op.allow_spinning","0");
    start=SystemClock.elapsedRealtime();
    try(OrtSession session=env.createSession(file.getAbsolutePath(),options)){
     loadMs=SystemClock.elapsedRealtime()-start;pssLoaded=Debug.getPss();stage="ตรวจ Tensor";
     if(!session.getInputNames().equals(Collections.singleton("normalized_rgb"))||!session.getOutputNames().equals(Collections.singleton("labels")))throw new IOException("Semantic tensor names");
     ValueInfo in=session.getInputInfo().get("normalized_rgb").getInfo(),out=session.getOutputInfo().get("labels").getInfo();
     if(!(in instanceof TensorInfo)||!(out instanceof TensorInfo))throw new IOException("Semantic tensor type");
     TensorInfo ti=(TensorInfo)in,to=(TensorInfo)out;
     if(ti.type!=OnnxJavaType.FLOAT||to.type!=OnnxJavaType.INT32||!Arrays.equals(ti.getShape(),inputShape)||!Arrays.equals(to.getShape(),outputShape))throw new IOException("Semantic tensor contract");
     ImageMaskEngine.check(cancel);progress.update("กำลังจำแนก 12 คลาส · ยกเลิกได้หลัง native inference คืนผล");
     stage="รัน CPU inference";start=SystemClock.elapsedRealtime();
     try(OnnxTensor tensor=OnnxTensor.createTensor(env,FloatBuffer.wrap(input),inputShape);OrtSession.Result result=session.run(Collections.singletonMap("normalized_rgb",tensor))){
      inferenceMs=SystemClock.elapsedRealtime()-start;pssOutput=Debug.getPss();stage="ตรวจผลลัพธ์";
      ImageMaskEngine.check(cancel);
      OnnxValue value=result.get("labels").orElseThrow(()->new IOException("Missing semantic output"));
      if(!(value instanceof OnnxTensor))throw new IOException("Semantic output type");
      OnnxTensor labels=(OnnxTensor)value;
      if(labels.getInfo().type!=OnnxJavaType.INT32||!Arrays.equals(labels.getInfo().getShape(),outputShape))throw new IOException("Semantic output shape");
      IntBuffer buf=labels.getIntBuffer();if(buf==null||buf.remaining()!=SemanticLayerPlan.N)throw new IOException("Semantic output buffer");
      raw=new int[buf.remaining()];buf.get(raw);
     }
    }
   }catch(OrtException e){throw new IOException("AnimeSeg ORT 1.20 · "+stage+": "+e.getMessage(),e);}
   progress.update("กำลังจัดแนวคลาสกลับสู่ภาพต้นฉบับ");
   start=SystemClock.elapsedRealtime();
   byte[] labels=SemanticLayerPlan.resizeLabels(raw,source.getWidth(),source.getHeight(),cancel);
   ImageMaskEngine.check(cancel);cache.put(ticket,sourceHash,CACHE_KEY,source.getWidth(),source.getHeight(),labels);
   return new Result(labels,verifyMs,prepareMs,loadMs,inferenceMs,SystemClock.elapsedRealtime()-start,pssBefore,pssLoaded,pssOutput);
  }
 }
}
