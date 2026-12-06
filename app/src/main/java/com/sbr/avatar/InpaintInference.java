package com.sbr.avatar;

import ai.onnxruntime.*;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.PowerManager;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Exact upstream artifact only. No arbitrary ONNX execution. */
final class InpaintInference {
 interface Progress{void update(String message);}
 private static void guard(Context c)throws IOException{
  if(AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy)throw new IOException("หยุด Studio และเสียง AI ก่อน");
  ActivityManager am=c.getSystemService(ActivityManager.class);if(am==null)throw new IOException("ตรวจ RAM ไม่ได้");
  ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();am.getMemoryInfo(m);
  if(m.lowMemory||m.availMem<m.threshold||m.availMem-m.threshold<2048L*1024*1024)throw new IOException("RAM สำรองไม่พอ (2 GiB เหนือเกณฑ์ระบบ)");
  PowerManager pm=c.getSystemService(PowerManager.class);if(pm!=null&&pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE)throw new IOException("เครื่องร้อนเกินไป");
 }
 private static void require(Map<String,NodeInfo> nodes,String name,long... dims)throws IOException{
  NodeInfo n=nodes.get(name);if(n==null||!(n.getInfo() instanceof TensorInfo))throw new IOException("Missing tensor "+name);
  TensorInfo t=(TensorInfo)n.getInfo();if(t.type!=OnnxJavaType.UINT8||!InpaintMath.shape(t.getShape(),dims))throw new IOException("MI-GAN tensor contract mismatch: "+name);
 }
 static Bitmap run(Context context,Bitmap source,byte[] hole,BooleanSupplier cancel,Progress progress)throws Exception{
  synchronized(ImageAiRuntime.LOCK){ImageMaskEngine.check(cancel);return runLocked(context,source,hole,cancel,progress);}
 }
 private static Bitmap runLocked(Context context,Bitmap source,byte[] hole,BooleanSupplier cancel,Progress progress)throws Exception{
  int w=source.getWidth(),h=source.getHeight(),n=ImageMaskEngine.count(w,h);
  if(hole==null||hole.length!=n)throw new IOException("Mask size mismatch");
  if(Math.min(w,h)<32)throw new IOException("ภาพต้องมีแต่ละด้านอย่างน้อย 32 px");
  AiModelBank bank=new AiModelBank(context);String chosen=bank.selected("inpaint");AiModelBank.Item selected=null;
  for(AiModelBank.Item i:bank.list())if(i.id.equals(chosen)&&InpaintMath.known(i.role,i.sha))selected=i;
  if(selected==null)throw new IOException("นำเข้าและเลือก MI-GAN รุ่นที่รองรับใน Model Center ก่อน");
  guard(context);progress.update("กำลังตรวจ SHA-256 ของ MI-GAN");
  File model=bank.verifiedInpaintModel(selected,new AiModelFiles.Transfer(){public boolean cancelled(){return cancel.getAsBoolean();}public void progress(long n,long t){}});
  ImageMaskEngine.check(cancel);byte[] rgb=new byte[3*n],keep=new byte[n];int[] row=new int[w];
  for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);source.getPixels(row,0,w,0,y,w,1);for(int x=0;x<w;x++){int i=y*w+x;InpaintMath.rgb(rgb,n,i,row[x]);keep[i]=InpaintMath.keep(hole[i]);}}
  guard(context);ImageMaskEngine.check(cancel);progress.update("MI-GAN · กำลังโหลดโมเดล");
  OrtEnvironment env=OrtEnvironment.getEnvironment();byte[] generated;
  try(OrtSession.SessionOptions opts=new OrtSession.SessionOptions()){
   opts.setIntraOpNumThreads(2);opts.setInterOpNumThreads(1);opts.setCPUArenaAllocator(false);opts.setMemoryPatternOptimization(false);
   try(OrtSession session=env.createSession(model.getAbsolutePath(),opts)){
    if(!session.getInputNames().equals(new HashSet<>(Arrays.asList("image","mask")))||!session.getOutputNames().contains("result"))throw new IOException("MI-GAN input/output ไม่ตรง");
    require(session.getInputInfo(),"image",1,3,h,w);require(session.getInputInfo(),"mask",1,1,h,w);require(session.getOutputInfo(),"result",1,3,h,w);
    ImageMaskEngine.check(cancel);progress.update("MI-GAN · กำลังเติมภาพ (ยกเลิกหลัง native inference คืนผล)");
    try(OnnxTensor a=OnnxTensor.createTensor(env,ByteBuffer.wrap(rgb),new long[]{1,3,h,w},OnnxJavaType.UINT8);
        OnnxTensor b=OnnxTensor.createTensor(env,ByteBuffer.wrap(keep),new long[]{1,1,h,w},OnnxJavaType.UINT8);
        OrtSession.Result r=session.run(Map.of("image",a,"mask",b),Collections.singleton("result"))){
     ImageMaskEngine.check(cancel);OnnxValue v=r.get("result").orElseThrow(()->new IOException("Missing MI-GAN result"));
     if(!(v instanceof OnnxTensor))throw new IOException("Result is not tensor");OnnxTensor t=(OnnxTensor)v;
     if(t.getInfo().type!=OnnxJavaType.UINT8||!Arrays.equals(t.getInfo().getShape(),new long[]{1,3,h,w}))throw new IOException("MI-GAN output mismatch");
     ByteBuffer out=t.getByteBuffer();if(out==null||out.remaining()!=3*n)throw new IOException("MI-GAN buffer mismatch");generated=new byte[3*n];out.get(generated);
    }
   }
  }
  progress.update("กำลังผสานเฉพาะพื้นที่เลือก");
  Bitmap result=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);boolean success=false;
  try{for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);source.getPixels(row,0,w,0,y,w,1);for(int x=0;x<w;x++){int i=y*w+x;row[x]=InpaintMath.composite(row[x],hole[i],generated[i],generated[n+i],generated[2*n+i]);}result.setPixels(row,0,w,0,y,w,1);}
   ImageMaskEngine.check(cancel);success=true;return result;
  }finally{if(!success)result.recycle();}
 }
}
