package com.sbr.avatar;

import ai.onnxruntime.*;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.PowerManager;
import java.io.*;
import java.nio.FloatBuffer;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Pinned MobileSAM pair; only one native session open at a time. */
final class SamMaskInference {
 interface Progress{void update(String message);}
 private static void guard(Context c)throws IOException{
  if(AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy)throw new IOException("หยุด Studio และเสียง AI ก่อน");
  ActivityManager am=c.getSystemService(ActivityManager.class);if(am==null)throw new IOException("ตรวจ RAM ไม่ได้");
  ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();am.getMemoryInfo(m);
  if(m.lowMemory||m.availMem-m.threshold<2048L*1024*1024)throw new IOException("RAM สำรองไม่พอ (2 GiB เหนือเกณฑ์ระบบ)");
  PowerManager pm=c.getSystemService(PowerManager.class);if(pm!=null&&pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE)throw new IOException("เครื่องร้อนเกินไป");
 }
 private static OrtSession.SessionOptions options()throws OrtException{
  OrtSession.SessionOptions o=new OrtSession.SessionOptions();
  try{o.setIntraOpNumThreads(2);o.setInterOpNumThreads(1);o.setCPUArenaAllocator(false);o.setMemoryPatternOptimization(false);return o;}
  catch(OrtException|RuntimeException e){o.close();throw e;}
 }
 private static TensorInfo info(Map<String,NodeInfo> nodes,String name)throws IOException{
  NodeInfo n=nodes.get(name);if(n==null||!(n.getInfo() instanceof TensorInfo))throw new IOException("Missing tensor "+name);
  TensorInfo t=(TensorInfo)n.getInfo();if(t.type!=OnnxJavaType.FLOAT)throw new IOException("Expected FP32 "+name);return t;
 }
 private static boolean shape(long[] declared,long... expected){
  if(declared.length!=expected.length)return false;for(int i=0;i<declared.length;i++)if(declared[i]!=-1&&declared[i]!=expected[i])return false;return true;
 }
 private static void require(Map<String,NodeInfo> nodes,String name,long... dims)throws IOException{if(!shape(info(nodes,name).getShape(),dims))throw new IOException("Unexpected tensor shape "+name);}
 private static float[] output(OrtSession.Result result,String key,long... dims)throws Exception{
  OnnxValue v=result.get(key).orElseThrow(()->new IOException("Missing output "+key));
  if(!(v instanceof OnnxTensor))throw new IOException("Not a tensor");
  OnnxTensor t=(OnnxTensor)v;TensorInfo i=t.getInfo();
  if(i.type!=OnnxJavaType.FLOAT||!Arrays.equals(i.getShape(),dims))throw new IOException("Unexpected output shape "+key);
  int n=1;for(long d:dims)n=Math.multiplyExact(n,(int)d);FloatBuffer b=t.getFloatBuffer();if(b==null||b.remaining()!=n)throw new IOException("Invalid output buffer");
  float[] out=new float[n];b.get(out);return out;
 }
 private static OnnxTensor tensor(OrtEnvironment env,float[] data,long... shape)throws OrtException{return OnnxTensor.createTensor(env,FloatBuffer.wrap(data),shape);}
 static byte[] run(Context context,Bitmap source,float[] xy,float[] tags,SamEmbeddingCache cache,long ticket,BooleanSupplier cancel,Progress progress)throws Exception{
  synchronized(ImageAiRuntime.LOCK){ImageMaskEngine.check(cancel);return runLocked(context,source,xy,tags,cache,ticket,cancel,progress);}
 }
 private static byte[] runLocked(Context context,Bitmap source,float[] xy,float[] tags,SamEmbeddingCache cache,long ticket,BooleanSupplier cancel,Progress progress)throws Exception{
  SamMaskMath.Fit fit=new SamMaskMath.Fit(source.getWidth(),source.getHeight());SamMaskMath.Prompt prompt=new SamMaskMath.Prompt(fit,xy,tags);
  AiModelBank bank=new AiModelBank(context);AiModelBank.Item enc=null,dec=null;
  for(AiModelBank.Item i:bank.list())if("prompt_mask".equals(i.role)){if(SamMaskMath.ENC_SHA.equals(i.sha))enc=i;if(SamMaskMath.DEC_SHA.equals(i.sha))dec=i;}
  if(enc==null||dec==null)throw new IOException("นำเข้า MobileSAM Encoder และ Decoder ที่รองรับทั้งสองไฟล์ใน Model Center (หน้าที่สร้าง Mask ตามจุด)");
  guard(context);progress.update("กำลังตรวจ SHA-256 ของ MobileSAM ทั้งสองไฟล์");
  AiModelFiles.Transfer transfer=new AiModelFiles.Transfer(){public boolean cancelled(){return cancel.getAsBoolean();}public void progress(long n,long t){}};
  File encoder=bank.verifiedSamModel(enc,transfer),decoder=bank.verifiedSamModel(dec,transfer);
  ImageMaskEngine.check(cancel);OrtEnvironment env=OrtEnvironment.getEnvironment();float[] embedding=cache.get(ticket,source,enc.id);
  if(embedding==null){
  progress.update("MobileSAM · Encoder");
  try(OrtSession.SessionOptions opts=options();OrtSession session=env.createSession(encoder.getAbsolutePath(),opts)){
   if(!session.getInputNames().equals(Collections.singleton("input_image"))||!session.getOutputNames().contains("image_embeddings"))throw new IOException("Encoder contract ไม่ตรง");
   long[] dims=info(session.getInputInfo(),"input_image").getShape();
   boolean hwc=shape(dims,fit.h,fit.w,3);
   if(!hwc&&!shape(dims,1,3,1024,1024))throw new IOException("Encoder shape ไม่รองรับ");
   require(session.getOutputInfo(),"image_embeddings",1,256,64,64);
   float[] pixels=new float[hwc?fit.h*fit.w*3:3*1024*1024];Bitmap resized=Bitmap.createScaledBitmap(source,fit.w,fit.h,true);
   try{int[] row=new int[fit.w];for(int y=0;y<fit.h;y++){ImageMaskEngine.check(cancel);resized.getPixels(row,0,row.length,0,y,row.length,1);for(int x=0;x<fit.w;x++)SamMaskMath.rgb(pixels,x,y,fit,row[x],hwc);}}
   finally{if(resized!=source)resized.recycle();}
   ImageMaskEngine.check(cancel);
   try(OnnxTensor in=tensor(env,pixels,hwc?new long[]{fit.h,fit.w,3}:new long[]{1,3,1024,1024});OrtSession.Result r=session.run(Collections.singletonMap("input_image",in),Collections.singleton("image_embeddings"))){
    ImageMaskEngine.check(cancel);embedding=output(r,"image_embeddings",1,256,64,64);
   }
  }
  ImageMaskEngine.check(cancel);cache.put(ticket,source,enc.id,embedding);
  }else{progress.update("MobileSAM · ใช้ผลวิเคราะห์ภาพเดิม");}
  // Encoder has been closed; retain only the 4 MiB embedding.
  guard(context);ImageMaskEngine.check(cancel);progress.update("MobileSAM · Decoder");
  try(OrtSession.SessionOptions opts=options();OrtSession session=env.createSession(decoder.getAbsolutePath(),opts)){
   Set<String> names=new HashSet<>(Arrays.asList("image_embeddings","point_coords","point_labels","mask_input","has_mask_input","orig_im_size"));
   if(!session.getInputNames().equals(names)||!session.getOutputNames().contains("masks"))throw new IOException("Decoder contract ไม่ตรง");
   int n=prompt.labels.length;Map<String,NodeInfo> input=session.getInputInfo();
   require(input,"image_embeddings",1,256,64,64);require(input,"point_coords",1,n,2);require(input,"point_labels",1,n);require(input,"mask_input",1,1,256,256);require(input,"has_mask_input",1);require(input,"orig_im_size",2);
   require(session.getOutputInfo(),"masks",1,1,fit.originalH,fit.originalW);
   try(OnnxTensor a=tensor(env,embedding,1,256,64,64);OnnxTensor b=tensor(env,prompt.coordinates,1,n,2);OnnxTensor c=tensor(env,prompt.labels,1,n);
       OnnxTensor d=tensor(env,new float[256*256],1,1,256,256);OnnxTensor e=tensor(env,new float[]{0},1);OnnxTensor f=tensor(env,new float[]{fit.originalH,fit.originalW},2)){
    Map<String,OnnxTensor> inputs=new HashMap<>();inputs.put("image_embeddings",a);inputs.put("point_coords",b);inputs.put("point_labels",c);inputs.put("mask_input",d);inputs.put("has_mask_input",e);inputs.put("orig_im_size",f);
    ImageMaskEngine.check(cancel);try(OrtSession.Result r=session.run(inputs,Collections.singleton("masks"))){
     ImageMaskEngine.check(cancel);return SamMaskMath.binary(output(r,"masks",1,1,fit.originalH,fit.originalW),fit.originalW,fit.originalH,cancel);
    }
   }
  }
 }
}
