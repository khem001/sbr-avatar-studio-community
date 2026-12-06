package com.sbr.avatar;

import ai.onnxruntime.*;
import android.app.ActivityManager;
import android.content.Context;
import android.os.PowerManager;
import java.io.*;
import java.nio.*;
import java.util.*;
import org.json.JSONObject;

/** Local four-second RVC ONNX preview; FP32 voice-changer export contract.
 * No .pth deserialization, retrieval index, live microphone injection or network. */
final class RvcPreview {
 static final int RATE=16000, MAX_SAMPLES=RATE*5;
 interface Progress { void update(String status); }
 // Advisory system-level guard, not a hard native-memory limit.
 static void guard(Context context,long upcomingBytes)throws IOException{
  ActivityManager manager=context.getSystemService(ActivityManager.class);
  if(manager!=null){
   ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();manager.getMemoryInfo(info);
   if(!VoiceMath.memoryAllowed(info.availMem,info.threshold,info.lowMemory,upcomingBytes))
    throw new IOException("RAM ว่างไม่พอสำหรับ AI · ปิดแอปอื่นแล้วลองใหม่");
  }
  PowerManager power=context.getSystemService(PowerManager.class);
  if(power!=null&&power.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_CRITICAL)
   throw new IOException("เครื่องร้อนมาก · หยุดประมวลผล AI");
 }
 static long modelBytes(File... files)throws IOException{
  long total=0;for(File file:files){long n=file.length();if(!file.isFile()||n<64||n>VoicePack.LIMIT)throw new IOException("ไฟล์โมเดลไม่สมบูรณ์");total+=n;}return total;
 }
 static OrtSession open(OrtEnvironment env,File file)throws Exception{return open(env,file,1);}
 static OrtSession open(OrtEnvironment env,File file,int profile)throws Exception{
  if(!file.isFile()||file.length()<64)throw new IOException("ไฟล์โมเดลไม่สมบูรณ์");
  try(OrtSession.SessionOptions opts=new OrtSession.SessionOptions()){
   opts.setIntraOpNumThreads(VoiceMath.threads(profile,Runtime.getRuntime().availableProcessors()));opts.setInterOpNumThreads(1);
   if(VoiceMath.profile(profile)==0){opts.setCPUArenaAllocator(false);opts.setMemoryPatternOptimization(false);}
   return env.createSession(file.getAbsolutePath(),opts);
  }
 }
 private static OnnxTensor floats(OrtEnvironment env,float[] f,long... shape)throws OrtException{return OnnxTensor.createTensor(env,FloatBuffer.wrap(f),shape);}
 private static OnnxTensor longs(OrtEnvironment env,long[] f,long... shape)throws OrtException{return OnnxTensor.createTensor(env,LongBuffer.wrap(f),shape);}
 private static OnnxTensor output(OrtSession.Result r,String key)throws Exception{
  OnnxValue v=r.get(key).orElseThrow(()->new IOException("ไม่พบ output "+key));
  if(!(v instanceof OnnxTensor))throw new IOException("output ไม่ใช่ tensor");return (OnnxTensor)v;
 }
 private static float[] copy(OnnxTensor t,int max)throws Exception{
  if(t.getInfo().type!=OnnxJavaType.FLOAT)throw new IOException("รุ่นนี้รองรับโมเดล FP32 เท่านั้น");
  FloatBuffer b=t.getFloatBuffer();if(b==null||b.remaining()<1||b.remaining()>max)throw new IOException("output มีขนาดไม่รองรับ");
  float[] f=new float[b.remaining()];b.get(f);return f;
 }
 private static void inputs(OrtSession session,String... keys)throws Exception{
  if(!session.getInputNames().equals(new HashSet<>(Arrays.asList(keys))))throw new IOException("ONNX ไม่ตรงรูปแบบ: "+session.getInputNames());
 }
 static void preflight(Context context,File hubert,File pitch,File synth)throws Exception{
  OrtEnvironment env=OrtEnvironment.getEnvironment();
  guard(context,modelBytes(hubert));try(OrtSession h=open(env,hubert)){inputs(h,"audio");Set<String> out=h.getOutputNames();if(!out.contains("unit12")&&!out.contains("units9")&&!out.contains("unit12s"))throw new IOException("ContentVec output ไม่รองรับ");}
  guard(context,modelBytes(pitch));try(OrtSession p=open(env,pitch)){inputs(p,"waveform","threshold");if(p.getOutputNames().size()!=1)throw new IOException("RMVPE output ไม่รองรับ");}
  guard(context,modelBytes(synth));try(OrtSession v=open(env,synth)){inputs(v,"feats","p_len","pitch","pitchf","sid");if(!v.getOutputNames().contains("audio"))throw new IOException("Synth ไม่มี audio");String raw=v.getMetadata().getCustomMetadata().get("metadata");if(raw==null)throw new IOException("Synth ต้องมี metadata");JSONObject meta=new JSONObject(raw);int rate=meta.getInt("samplingRate"),channels=meta.getInt("embChannels"),layer=meta.getInt("embOutputLayer");boolean proj=meta.optBoolean("useFinalProj",false);if(!meta.optBoolean("f0",false)||!(rate==32000||rate==40000||rate==48000)||!((channels==768&&layer==12&&!proj)||(channels==256&&proj&&(layer==9||layer==12))))throw new IOException("RVC ONNX contract ไม่รองรับ");}
 }
 static void convert(Context context,File hubert,File pitch,File synth,float[] speech,int semitones,int profile,File dest,Progress progress)throws Exception{
  try(Engine engine=new Engine(context,hubert,pitch,synth,profile)){Audio audio=engine.run(speech,semitones,progress);writeWav(dest,audio.samples,0,audio.samples.length,audio.rate);}
 }
 static final class Audio{final float[] samples;final int rate;Audio(float[] s,int r){samples=s;rate=r;}}
 static final class Engine implements AutoCloseable{
  private final OrtEnvironment env=OrtEnvironment.getEnvironment();
  private OrtSession h,p,voice;
  private final Context context;
  Engine(Context context,File hubert,File pitch,File synth,int profile)throws Exception{
   this.context=context.getApplicationContext();
   guard(this.context,modelBytes(hubert,pitch,synth));
   try{voice=open(env,synth,profile);guard(this.context,modelBytes(hubert,pitch));h=open(env,hubert,profile);guard(this.context,modelBytes(pitch));p=open(env,pitch,profile);}catch(Exception|LinkageError|OutOfMemoryError e){close();throw e;}
  }
  @Override public void close(){for(OrtSession session:new OrtSession[]{h,p,voice})if(session!=null)try{session.close();}catch(Exception ignored){}h=null;p=null;voice=null;}
  Audio run(float[] speech,int semitones,Progress progress)throws Exception{
  guard(context,0);
  if(speech.length<RATE/2||speech.length>MAX_SAMPLES)throw new IOException("เสียงต้องยาว 0.5–5 วินาที");
  // Add quiet boundary context; crop the matching time span from synth output.
  int pad=RATE/4;float[] waveform=new float[speech.length+pad*2];System.arraycopy(speech,0,waveform,pad,speech.length);
  int sampleRate,channels;boolean finalProj;int layer;
  progress.update("กำลังตรวจโมเดลเสียง");
  {
   String raw=voice.getMetadata().getCustomMetadata().get("metadata");
   if(raw==null)throw new IOException("ต้องใช้ Synth ONNX ที่ export จาก w-okada พร้อม metadata");
   JSONObject meta=new JSONObject(raw);sampleRate=meta.getInt("samplingRate");channels=meta.getInt("embChannels");finalProj=meta.optBoolean("useFinalProj",false);layer=meta.getInt("embOutputLayer");
   if(!meta.optBoolean("f0",false)||!(sampleRate==32000||sampleRate==40000||sampleRate==48000)||(channels!=256&&channels!=768))throw new IOException("รองรับเฉพาะ RVC f0 32/40/48 kHz, 256/768 channels");
   String unit;if(layer==12&&!finalProj&&channels==768)unit="unit12";else if(layer==9&&finalProj&&channels==256)unit="units9";else if(layer==12&&finalProj&&channels==256)unit="unit12s";else throw new IOException("HuBERT layer / channels ไม่รองรับ");
   inputs(voice,"feats","p_len","pitch","pitchf","sid");
   progress.update("HuBERT · แยกเนื้อหาคำพูด");
   float[] embeddings;int count;
   try(OnnxTensor input=floats(env,waveform,1,waveform.length)){
    inputs(h,"audio");if(!h.getOutputNames().contains(unit))throw new IOException("HuBERT ไม่มี "+unit);
    try(OrtSession.Result result=h.run(Collections.singletonMap("audio",input),Collections.singleton(unit))){
     OnnxTensor t=output(result,unit);long[] shape=t.getInfo().getShape();
     if(shape.length!=3||shape[0]!=1||shape[2]!=channels||shape[1]<1||shape[1]>400)throw new IOException("HuBERT shape ไม่ตรงกับ Synth");
     count=(int)shape[1];embeddings=copy(t,400*768);
    }
   }
   guard(context,0);
   progress.update("RMVPE · วิเคราะห์ระดับเสียง");
   float[] f0;
   try(OnnxTensor wav=floats(env,waveform,1,waveform.length);OnnxTensor threshold=floats(env,new float[]{.3f},1)){
    inputs(p,"waveform","threshold");
    Map<String,OnnxTensor> input=new HashMap<>();input.put("waveform",wav);input.put("threshold",threshold);
    if(p.getOutputNames().size()!=1)throw new IOException("RMVPE ต้องมี output เดียว");
    try(OrtSession.Result result=p.run(input)){f0=copy(output(result,p.getOutputNames().iterator().next()),800);}
   }
   int frames=VoiceMath.frames(waveform.length,count,f0.length);if(frames<25)throw new IOException("จำนวนเฟรมเสียงไม่พอ");
   float[] feats=VoiceMath.upsample(embeddings,count,channels,frames),pitchf=new float[frames];long[] pitchc=new long[frames];
   for(int j=0;j<frames;j++){pitchf[j]=VoiceMath.shift(f0[j],semitones);pitchc[j]=VoiceMath.coarse(pitchf[j]);}
   guard(context,0);
   progress.update("RVC Synth · สร้างเนื้อเสียงใหม่");
   float[] audio;
   try(OnnxTensor a=floats(env,feats,1,frames,channels);OnnxTensor b=longs(env,new long[]{frames},1);OnnxTensor c=longs(env,pitchc,1,frames);OnnxTensor d=floats(env,pitchf,1,frames);OnnxTensor e=longs(env,new long[]{0},1)){
    Map<String,OnnxTensor> in=new HashMap<>();in.put("feats",a);in.put("p_len",b);in.put("pitch",c);in.put("pitchf",d);in.put("sid",e);
    try(OrtSession.Result result=voice.run(in,Collections.singleton("audio"))){audio=copy(output(result,"audio"),48000*8);}
   }
   int start=Math.min(audio.length,sampleRate/4),length=Math.min(audio.length-start,speech.length*sampleRate/RATE);
   if(length<sampleRate/4)throw new IOException("เสียงผลลัพธ์สั้นผิดปกติ");
   if(length<speech.length*sampleRate/RATE-sampleRate/10)throw new IOException("ผลลัพธ์เสียงสั้นเกิน 100 ms");
   return new Audio(Arrays.copyOfRange(audio,start,start+length),sampleRate);
  }
 }
 }
 static void writeWav(File dest,float[] f,int start,int n,int rate)throws IOException{
  File tmp=new File(dest.getParentFile(),dest.getName()+".tmp");
  try(DataOutputStream o=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))){
   o.writeBytes("RIFF");o.writeInt(Integer.reverseBytes(36+n*2));o.writeBytes("WAVEfmt ");o.writeInt(Integer.reverseBytes(16));o.writeShort(Short.reverseBytes((short)1));o.writeShort(Short.reverseBytes((short)1));o.writeInt(Integer.reverseBytes(rate));o.writeInt(Integer.reverseBytes(rate*2));o.writeShort(Short.reverseBytes((short)2));o.writeShort(Short.reverseBytes((short)16));o.writeBytes("data");o.writeInt(Integer.reverseBytes(n*2));
   for(int i=0;i<n;i++)o.writeShort(Short.reverseBytes(VoiceMath.pcm(f[start+i])));
  }catch(IOException ex){tmp.delete();throw ex;}
  if(!tmp.renameTo(dest)){tmp.delete();throw new IOException("บันทึก WAV ไม่ได้");}
 }
}
