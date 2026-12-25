package com.sbr.avatar;

import android.annotation.SuppressLint;
import android.media.*;
import android.media.audiofx.NoiseSuppressor;
import java.io.*;
/** Captures a bounded PCM sidecar, independent of the GL thread. Mic is never replayed live. */
final class StreamMic {
 private final File raw;private final int gain;private final boolean suppress;private final long videoEpoch;
 private volatile boolean stop=false;private volatile String failure=null;
 private volatile long firstSampleNs=Long.MIN_VALUE,frames=0;
 private volatile boolean hardwareClock=false;
 private Thread worker;
 private final StreamCompletion.SidecarCleanup cleanup;
 StreamMic(File raw,int gain,boolean suppress,long epoch){this.raw=raw;this.gain=gain;this.suppress=suppress;videoEpoch=epoch;cleanup=new StreamCompletion.SidecarCleanup(()->raw.delete());}
 void start(){try{worker=new Thread(this::capture,"SBR-Mic");worker.start();}catch(RuntimeException|Error e){cleanup.writerFinished();throw e;}}
 void discard(){cleanup.discard();}
 void requestStop(){stop=true;}
 boolean finish() throws InterruptedException {requestStop();if(worker==null)return false;worker.join(3500);return !worker.isAlive()&&frames>0&&failure==null&&firstSampleNs!=Long.MIN_VALUE&&raw.length()==frames*2;}
 boolean hardwareClock(){return hardwareClock;}
 String failure(){return failure;}
 long offsetSamples(){return StreamAudioMath.samples(firstSampleNs-videoEpoch);}
 String status(){return failure!=null?"ไมค์ผิดพลาด":frames>0?"ไมค์กำลังบันทึก":"กำลังเปิดไมค์";}
 @SuppressLint("MissingPermission") // Activity requests permission; service independently verifies it before foreground promotion.
 private void capture(){
  AudioRecord ar=null;NoiseSuppressor ns=null;
  try{
   int rate=StreamAudioMath.RATE,min=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
   if(min<=0)throw new IOException("ไมค์ไม่รองรับ 48 kHz");
   ar=new AudioRecord(MediaRecorder.AudioSource.MIC,rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min*2,8192));
   if(ar.getState()!=AudioRecord.STATE_INITIALIZED)throw new IOException("เปิดไมค์ไม่ได้");
   if(suppress&&NoiseSuppressor.isAvailable())try{ns=NoiseSuppressor.create(ar.getAudioSessionId());if(ns!=null)ns.setEnabled(true);}catch(Exception ignored){}
   if(stop)return;
   ar.startRecording();if(ar.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("เริ่มไมค์ไม่ได้");
   short[] pcm=new short[960];byte[] bytes=new byte[1920];
   try(OutputStream out=new BufferedOutputStream(new FileOutputStream(raw))){
    StreamAudioMath.MicClock clock=new StreamAudioMath.MicClock();long lastProbe=Long.MIN_VALUE;
    long lastData=System.nanoTime();while(!stop&&frames<rate*(long)StreamVoiceMath.MAX_SECONDS){
     int count=ar.read(pcm,0,(int)Math.min(pcm.length,rate*(long)StreamVoiceMath.MAX_SECONDS-frames),AudioRecord.READ_NON_BLOCKING);long now=System.nanoTime();
     if(count<0)throw new IOException("อ่านไมค์ไม่ได้");if(count==0){if(now-lastData>2_000_000_000L)throw new IOException("ไมค์ไม่มีข้อมูล");Thread.sleep(5);continue;}lastData=now;
     AudioRecordingConfiguration config=ar.getActiveRecordingConfiguration();if(config!=null&&config.isClientSilenced())throw new IOException("Android ระงับไมค์");
     clock.fallback(now,count);
     if(lastProbe==Long.MIN_VALUE||now-lastProbe>=1_000_000_000L){
      lastProbe=now;AudioTimestamp ts=new AudioTimestamp();
      if(ar.getTimestamp(ts,AudioTimestamp.TIMEBASE_MONOTONIC)==AudioRecord.SUCCESS)clock.observe(ts.framePosition,ts.nanoTime,now);
      if(clock.unstable())throw new IOException("เวลาไมค์คลาดเคลื่อนต่อเนื่อง");
     }
     firstSampleNs=clock.origin();hardwareClock=clock.hardware();
     for(int i=0;i<count;i++){short v=StreamAudioMath.gain(pcm[i],gain);bytes[2*i]=(byte)v;bytes[2*i+1]=(byte)(v>>8);}
     out.write(bytes,0,count*2);frames+=count;
    }
   }
  }catch(Exception e){failure=e.getMessage()==null?"ไมค์ไม่พร้อม":e.getMessage();}
  finally{
   try{if(ns!=null)try{ns.release();}catch(Exception ignored){}if(ar!=null){try{ar.stop();}catch(Exception ignored){}try{ar.release();}catch(Exception ignored){}}}
   finally{cleanup.writerFinished();}
  }
 }
}
