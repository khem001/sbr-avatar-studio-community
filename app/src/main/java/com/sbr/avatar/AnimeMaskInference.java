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

/** Only the verified upstream artifact is executable. One CPU session per job. */
final class AnimeMaskInference {
 interface Progress {void update(String s);}
 private static void guard(Context context,long bytes)throws IOException{
  if(AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy)throw new IOException("หยุด Studio และเสียง AI ก่อน");
  ActivityManager am=context.getSystemService(ActivityManager.class);
  if(am==null)throw new IOException("ตรวจ RAM ไม่ได้");
  ActivityManager.MemoryInfo mem=new ActivityManager.MemoryInfo();am.getMemoryInfo(mem);
  // Advisory preflight; actual native peak is hardware/runtime dependent.
  long reserve=Math.max(2048L*1024*1024,bytes*4);
  if(mem.lowMemory||mem.availMem<mem.threshold||mem.availMem-mem.threshold<reserve)throw new IOException("RAM ว่างไม่พอ (ต้องมีสำรอง 2 GiB เหนือเกณฑ์ระบบ)");
  PowerManager pm=context.getSystemService(PowerManager.class);
  if(pm!=null&&pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE)throw new IOException("เครื่องร้อนเกินไป");
 }
 static byte[] run(Context context,Bitmap source,BooleanSupplier cancel,Progress progress)throws Exception{
  synchronized(ImageAiRuntime.LOCK){ImageMaskEngine.check(cancel);return runLocked(context,source,cancel,progress);}
 }
 private static byte[] runLocked(Context context,Bitmap source,BooleanSupplier cancel,Progress progress)throws Exception{
  AiModelBank bank=new AiModelBank(context);
  String chosen=bank.selected("background");AiModelBank.Item selected=null;
  for(AiModelBank.Item i:bank.list())if(i.id.equals(chosen)&&i.role.equals("background"))selected=i;
  if(selected==null||!AnimeMaskMath.SHA.equals(selected.sha))throw new IOException("เลือก Anime Segmentation รุ่นที่รองรับใน Model Center ก่อน");
  guard(context,selected.bytes);
  progress.update("กำลังตรวจ SHA-256 ของโมเดล");
  final File file=bank.verifiedAnimeModel(selected,new AiModelFiles.Transfer(){
   public boolean cancelled(){return cancel.getAsBoolean();}
   public void progress(long n,long total){}
  });
  ImageMaskEngine.check(cancel);
  AnimeMaskMath.Fit fit=new AnimeMaskMath.Fit(source.getWidth(),source.getHeight());
  float[] input=new float[3*AnimeMaskMath.SIDE*AnimeMaskMath.SIDE];
  Bitmap resized=Bitmap.createScaledBitmap(source,fit.w,fit.h,true);
  try{int[] row=new int[fit.w];for(int y=0;y<fit.h;y++){ImageMaskEngine.check(cancel);resized.getPixels(row,0,row.length,0,y,row.length,1);for(int x=0;x<fit.w;x++)AnimeMaskMath.rgb(input,(fit.y+y)*AnimeMaskMath.SIDE+fit.x+x,row[x]);}}
  finally{if(resized!=source)resized.recycle();}
  guard(context,selected.bytes);ImageMaskEngine.check(cancel);
  progress.update("กำลังโหลดโมเดล CPU · อาจใช้ RAM สูง");
  OrtEnvironment env=OrtEnvironment.getEnvironment();float[] probabilities;
  try(OrtSession.SessionOptions options=new OrtSession.SessionOptions()){
   options.setIntraOpNumThreads(2);options.setInterOpNumThreads(1);options.setCPUArenaAllocator(false);options.setMemoryPatternOptimization(false);
   try(OrtSession session=env.createSession(file.getAbsolutePath(),options)){
    if(!session.getInputNames().equals(Collections.singleton("img"))||!session.getOutputNames().equals(Collections.singleton("mask")))throw new IOException("ชื่อ input/output ไม่ตรงกับ ISNet");
    ValueInfo in=session.getInputInfo().get("img").getInfo(),out=session.getOutputInfo().get("mask").getInfo();
    if(!(in instanceof TensorInfo)||!(out instanceof TensorInfo))throw new IOException("ต้องเป็น Tensor");
    TensorInfo ti=(TensorInfo)in,to=(TensorInfo)out;
    if(ti.type!=OnnxJavaType.FLOAT||to.type!=OnnxJavaType.FLOAT||!AnimeMaskMath.shape(ti.getShape(),3,true)||!AnimeMaskMath.shape(to.getShape(),1,true))throw new IOException("Tensor contract ไม่ตรง");
    ImageMaskEngine.check(cancel);
    progress.update("กำลังแยกพื้นหลังด้วย ISNet · ยกเลิกได้หลัง native inference คืนผล");
    try(OnnxTensor tensor=OnnxTensor.createTensor(env,FloatBuffer.wrap(input),new long[]{1,3,1024,1024});
        OrtSession.Result result=session.run(Collections.singletonMap("img",tensor))){
     ImageMaskEngine.check(cancel);
     OnnxValue value=result.get("mask").orElseThrow(()->new IOException("ไม่พบ mask"));
     if(!(value instanceof OnnxTensor))throw new IOException("ผลไม่ใช่ tensor");
     OnnxTensor t=(OnnxTensor)value;
     if(t.getInfo().type!=OnnxJavaType.FLOAT||!AnimeMaskMath.shape(t.getInfo().getShape(),1,false))throw new IOException("ขนาด mask ไม่ตรง");
     FloatBuffer b=t.getFloatBuffer();if(b==null||b.remaining()!=1024*1024)throw new IOException("Mask buffer ไม่ตรง");
     probabilities=new float[b.remaining()];b.get(probabilities);
    }
   }
  }
  // Session, input/output tensors and options are closed before image postprocessing.
  progress.update("กำลังปรับ Mask กลับสู่พิกัดภาพต้นฉบับ");
  return AnimeMaskMath.resize(probabilities,fit,source.getWidth(),source.getHeight(),cancel);
 }
}
