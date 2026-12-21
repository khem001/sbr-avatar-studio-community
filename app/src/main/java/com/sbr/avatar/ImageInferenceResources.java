package com.sbr.avatar;

import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import android.app.ActivityManager;
import android.content.Context;
import android.os.PowerManager;
import java.io.IOException;

/** Shared synchronous helpers for the existing image inference lock.
 * No service, cache, polling, runtime profile or additional admission gate. */
final class ImageInferenceResources {
 static void requireIdle()throws IOException{
  if(HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy)
   throw new IOException("หยุด Studio และเสียง AI ก่อน");
 }
 static ActivityManager.MemoryInfo memory(Context context)throws IOException{
  ActivityManager am=context.getSystemService(ActivityManager.class);
  if(am==null)throw new IOException("ตรวจ RAM ไม่ได้");
  ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();am.getMemoryInfo(m);return m;
 }
 static void require(Context context,long bytes,boolean thermal)throws IOException{
  requireIdle();
  ActivityManager.MemoryInfo m=memory(context);
  if(!CreatorMemoryBudget.permitImageInference(m.availMem,m.threshold,m.lowMemory,bytes))
   throw new IOException("RAM เหนือเกณฑ์ Android "+Math.max(0,m.availMem-m.threshold)/CreatorMemoryBudget.MIB+" / "+CreatorMemoryBudget.imageInferenceReserve(bytes)/CreatorMemoryBudget.MIB+" MiB");
  if(thermal){
   PowerManager pm=context.getSystemService(PowerManager.class);
   if(pm!=null&&pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE)throw new IOException("เครื่องร้อนเกินไป");
  }
 }
 static void configure(OrtSession.SessionOptions options,int threads)throws OrtException{
  options.setIntraOpNumThreads(threads);options.setInterOpNumThreads(1);
  options.setCPUArenaAllocator(false);options.setMemoryPatternOptimization(false);
  // The same supported ORT options already used by AnimeSeg. No change
  // to tensors, model weights, precision or inference thread count.
  options.addConfigEntry("session.intra_op.allow_spinning","0");
  options.addConfigEntry("session.inter_op.allow_spinning","0");
 }
}
