package com.sbr.avatar;

import ai.onnxruntime.*;
import android.app.ActivityManager;
import android.content.Context;
import android.os.PowerManager;
import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Local four-second RVC ONNX preview; FP32 voice-changer export contract.
 * No .pth deserialization, retrieval index, live microphone injection or network. */
final class RvcPreview {
 static final int RATE=16000, MAX_SAMPLES=RATE*5;
 interface Progress { void update(String status); }
 // Advisory system-level guard, not a hard native-memory limit.
 static void guard(Context context,long upcomingBytes)throws IOException{guard(context,upcomingBytes,true);}
 private static void guard(Context context,long upcomingBytes,boolean checkCriticalHeat)throws IOException{
  ActivityManager manager=context.getSystemService(ActivityManager.class);
  if(manager!=null){
   ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();manager.getMemoryInfo(info);
   if(!VoiceMath.memoryAllowed(info.availMem,info.threshold,info.lowMemory,upcomingBytes))
    throw new IOException("RAM ว่างไม่พอสำหรับ AI · ปิดแอปอื่นแล้วลองใหม่");
  }
  if(checkCriticalHeat){
   PowerManager power=context.getSystemService(PowerManager.class);
   if(power!=null&&power.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_CRITICAL)
    throw new IOException("เครื่องร้อนมาก · หยุดประมวลผล AI");
  }
 }
 static long modelBytes(File... files)throws IOException{
  long total=0;for(File file:files){long n=file.length();if(!file.isFile()||n<64||n>VoicePack.LIMIT)throw new IOException("ไฟล์โมเดลไม่สมบูรณ์");total+=n;}return total;
 }
 static OrtSession open(OrtEnvironment env,File file)throws Exception{return open(env,file,1);}
 static OrtSession open(OrtEnvironment env,File file,int profile)throws Exception{return open(env,file,profile,false);}
 static OrtSession open(OrtEnvironment env,File file,int profile,boolean live)throws Exception{
  if(!file.isFile()||file.length()<64)throw new IOException("ไฟล์โมเดลไม่สมบูรณ์");
  try(OrtSession.SessionOptions opts=new OrtSession.SessionOptions()){
   opts.setIntraOpNumThreads(VoiceMath.threads(profile,Runtime.getRuntime().availableProcessors()));opts.setInterOpNumThreads(1);
   // ORT 1.20.0: avoid idle spinning in three concurrently resident CPU sessions.
   // Preserve the selected thread profile and leave offline conversion unchanged.
   if(live){opts.addConfigEntry("session.intra_op.allow_spinning","0");opts.addConfigEntry("session.inter_op.allow_spinning","0");}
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
 private static float[] copy(OnnxTensor t,int max)throws Exception{return copy(t,max,null);}
 private static float[] copy(OnnxTensor t,int max,float[] reuse)throws Exception{
  if(t.getInfo().type!=OnnxJavaType.FLOAT)throw new IOException("รุ่นนี้รองรับโมเดล FP32 เท่านั้น");
  return VoiceMath.copyFinite(t.getFloatBuffer(),max,reuse);
 }
 private static void inputs(OrtSession session,String... keys)throws Exception{
  if(!session.getInputNames().equals(new HashSet<>(Arrays.asList(keys))))throw new IOException("ONNX ไม่ตรงรูปแบบ: "+session.getInputNames());
 }
 private static final class Spec{
  final int rate,channels;final String unit;
  Spec(OrtSession v)throws Exception{
   inputs(v,"feats","p_len","pitch","pitchf","sid");
   if(!v.getOutputNames().contains("audio"))throw new IOException("Synth ไม่มี audio");
   String raw=v.getMetadata().getCustomMetadata().get("metadata");
   if(raw==null)throw new IOException("ต้องใช้ Synth ONNX ที่ export จาก w-okada พร้อม metadata");
   JSONObject m=new JSONObject(raw);rate=m.getInt("samplingRate");channels=m.getInt("embChannels");int layer=m.getInt("embOutputLayer");boolean proj=m.optBoolean("useFinalProj",false);
   if(!m.optBoolean("f0",false)||(rate!=32000&&rate!=40000&&rate!=48000))throw new IOException("RVC ONNX contract ไม่รองรับ");
   if(channels==768&&layer==12&&!proj)unit="unit12";
   else if(channels==256&&layer==9&&proj)unit="units9";
   else if(channels==256&&layer==12&&proj)unit="unit12s";
   else throw new IOException("HuBERT layer / channels ไม่รองรับ");
  }
  void checkEmbedder(OrtSession h)throws Exception{inputs(h,"audio");if(!h.getOutputNames().contains(unit))throw new IOException("ContentVec ไม่มี "+unit+" ที่ Synth ต้องการ");}
  void checkPitch(OrtSession p)throws Exception{inputs(p,"waveform","threshold");if(p.getOutputNames().size()!=1)throw new IOException("RMVPE ต้องมี output เดียว");}
 }
 static void preflight(Context context,File hubert,File pitch,File synth)throws Exception{
  OrtEnvironment env=OrtEnvironment.getEnvironment();Spec spec;
  guard(context,modelBytes(synth));try(OrtSession v=open(env,synth)){spec=new Spec(v);}
  guard(context,modelBytes(hubert));try(OrtSession h=open(env,hubert)){spec.checkEmbedder(h);}
  guard(context,modelBytes(pitch));try(OrtSession p=open(env,pitch)){spec.checkPitch(p);}
 }
 // One-time import validation; do not keep original and variant sessions resident together.
 static void validateContentVariant(Context context,File original,File candidate,File synth,java.util.function.BooleanSupplier active)throws Exception{
  if(candidate.length()>=original.length())throw new IOException("INT8 ต้องเล็กกว่าต้นฉบับ");
  java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");
  try(InputStream in=new FileInputStream(original)){byte[] buf=new byte[65536];for(int n;(n=in.read(buf))!=-1;){if(!active.getAsBoolean())throw new InterruptedIOException("ยกเลิก");md.update(buf,0,n);}}
  String sourceHash=CoolVoiceInstaller.hex(md.digest());
  OrtEnvironment env=OrtEnvironment.getEnvironment();Spec spec;
  guard(context,modelBytes(synth));try(OrtSession v=open(env,synth)){spec=new Spec(v);}
  float[] probe=new float[11840];for(int k=0;k<probe.length;k++)probe[k]=(float)(.08*Math.sin(2*Math.PI*173*k/16000)+.03*Math.sin(2*Math.PI*347*k/16000));
  float[] baseline=null;long[] shape=null;
  for(File f:new File[]{original,candidate}){
   if(!active.getAsBoolean())throw new InterruptedIOException("ยกเลิก");
   guard(context,modelBytes(f));
   try(OrtSession h=open(env,f,1);OnnxTensor input=floats(env,probe,1,probe.length)){
    spec.checkEmbedder(h);
    if(f.equals(candidate)){
     Map<String,String> meta=h.getMetadata().getCustomMetadata();
     if(!sourceHash.equals(meta.get("sbr.contentvec.source_sha256"))||!"dynamic-matmul-qint8-v1".equals(meta.get("sbr.contentvec.quantization")))throw new IOException("INT8 ไม่ตรงกับ ContentVec ต้นฉบับ");
    }
    try(OrtSession.Result out=h.run(Collections.singletonMap("audio",input),Collections.singleton(spec.unit))){
     OnnxTensor t=output(out,spec.unit);long[] actual=t.getInfo().getShape();
     if(actual.length!=3||actual[0]!=1||actual[1]<1||actual[1]>400||actual[2]!=spec.channels)throw new IOException("ContentVec shape ไม่ตรง");
     float[] values=copy(t,400*768);
     if(baseline==null){baseline=values;shape=actual;}else{
      if(!Arrays.equals(shape,actual)||baseline.length!=values.length)throw new IOException("INT8 shape เปลี่ยน");
      double aa=0,bb=0,ab=0,err=0;
      for(int k=0;k<values.length;k++){double a=baseline[k],b=values[k];aa+=a*a;bb+=b*b;ab+=a*b;err+=(a-b)*(a-b);}
      if(aa<1e-16||bb<1e-16||ab/Math.sqrt(aa*bb)<.98||Math.sqrt(err/aa)>.20)throw new IOException("INT8 feature ต่างจากต้นฉบับมากเกินไป");
     }
    }
   }
  }
 }
 static void convert(Context context,File hubert,File pitch,File synth,float[] speech,int semitones,int profile,File dest,Progress progress)throws Exception{
  try(Engine engine=new Engine(context,hubert,pitch,synth,profile)){Audio audio=engine.run(speech,semitones,progress);writeWav(dest,audio.samples,0,audio.samples.length,audio.rate);}
 }
 static final class Audio{
  final float[] samples;final int rate;final long contentMs,pitchMs,synthMs;final String pitchName;
  Audio(float[] s,int r){this(s,r,0,0,0,"RMVPE");}
  Audio(float[] s,int r,long c,long p,long v,String name){samples=s;rate=r;contentMs=c;pitchMs=p;synthMs=v;pitchName=name;}
 }
 static final class Engine implements AutoCloseable{
  private final OrtEnvironment env=OrtEnvironment.getEnvironment();
  private OrtSession h,p,voice;
  private final Context context;
  private final BooleanSupplier allowed;
  private final boolean live,stopOnHeat,swift,int8;
  private final int padSamples;
  private float[] waveformBuffer,featureBuffer,pitchFloatBuffer,embeddingBuffer,f0Buffer;
  private long[] pitchCoarseBuffer;
  private Spec spec;
  private String pitchOutput;
  Engine(Context context,File hubert,File pitch,File synth,int profile)throws Exception{
   this(context,hubert,pitch,synth,profile,()->true,false);
  }
  Engine(Context context,File hubert,File pitch,File synth,int profile,BooleanSupplier allowed,boolean live)throws Exception{
   this(context,hubert,pitch,synth,profile,allowed,live,true);
  }
  Engine(Context context,File hubert,File pitch,File synth,int profile,BooleanSupplier allowed,boolean live,boolean stopOnHeat)throws Exception{
   this.context=context.getApplicationContext();this.allowed=allowed;this.live=live;this.stopOnHeat=stopOnHeat;
   android.content.SharedPreferences prefs=context.getSharedPreferences("avatar",Context.MODE_PRIVATE);
   padSamples=VoiceMath.voicePadSamples(live,prefs.getBoolean(VoiceMath.SHORT_CONTEXT,true));
   swift=live&&prefs.getBoolean(VoiceMath.SWIFT_PITCH,false);
   int8=live&&prefs.getBoolean(VoiceMath.INT8_CONTENT,false);
   File contentFile=int8?new File(hubert.getParentFile(),"contentvec-int8.onnx"):hubert;
   if(int8&&!contentFile.isFile())throw new IOException("นำเข้า ContentVec INT8 ของแพ็กนี้หรือปิด INT8 ก่อน");
   File pitchFile=swift?SwiftPitch.file(context):pitch;
   if(swift&&!SwiftPitch.valid(pitchFile))throw new IOException("ติดตั้ง SwiftF0 หรือเลือก RMVPE ใน Voice Studio ก่อน");
   stage(modelBytes(contentFile,pitchFile,synth));
   try{
    voice=open(env,synth,profile,live);spec=new Spec(voice);
    stage(modelBytes(contentFile,pitchFile));h=open(env,contentFile,profile,live);spec.checkEmbedder(h);
    stage(modelBytes(pitchFile));p=open(env,pitchFile,swift?0:profile,live);if(swift)SwiftPitch.check(p);else {spec.checkPitch(p);pitchOutput=p.getOutputNames().iterator().next();}
    stage(0);
   }catch(Exception|LinkageError|OutOfMemoryError e){close();throw e;}
  }
  private void stage(long upcoming)throws IOException{
   if(!allowed.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("หยุด AI");
   if(live&&stopOnHeat){
    PowerManager power=context.getSystemService(PowerManager.class);
    if(VoiceMath.stopForHeat(power!=null&&power.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_SEVERE,stopOnHeat))throw new IOException("เครื่องร้อน · หยุด Live Voice ตามที่ตั้งไว้");
   }
   // The live session owns the explicit heat policy; memory admission remains
   // independent. Offline/benchmark safety behavior is unchanged.
   guard(context,upcoming,!live);
  }
  @Override public void close(){for(OrtSession session:new OrtSession[]{h,p,voice})if(session!=null)try{session.close();}catch(Exception ignored){}h=null;p=null;voice=null;spec=null;pitchOutput=null;waveformBuffer=null;featureBuffer=null;pitchFloatBuffer=null;pitchCoarseBuffer=null;embeddingBuffer=null;f0Buffer=null;}
  String pitchName(){return swift?"SwiftF0":"RMVPE";}
  String contentName(){return int8?"ContentVec INT8":"ContentVec FP32";}
  Audio run(float[] speech,int semitones,Progress progress)throws Exception{
  stage(0);
  if(spec==null)throw new IOException("AI session closed");
  if(speech.length<(live?VoiceMath.liveMinSamples():RATE/2)||speech.length>MAX_SAMPLES)throw new IOException("ช่วงเสียงไม่อยู่ในขนาดที่รองรับ");
  // Add quiet boundary context; crop the matching time span from synth output.
  int pad=padSamples;float[] waveform=VoiceMath.paddedWaveform(live?waveformBuffer:null,speech,pad);
  if(live)waveformBuffer=waveform;
  {
   int sampleRate=spec.rate,channels=spec.channels;String unit=spec.unit;
   progress.update(contentName()+" · แยกเนื้อหาคำพูด");
   float[] embeddings,f0;int count;
   long started=android.os.SystemClock.elapsedRealtime(),contentMs,pitchMs;
   // The two analysis graphs have the same [1, samples] FP32 input.
   // Both runs are synchronous and read-only. Keep one tensor alive across
   // both, then release it before synthesis; no mutable buffer crosses jobs.
   try(OnnxTensor analysis=floats(env,waveform,1,waveform.length)){
    try(OrtSession.Result result=h.run(Collections.singletonMap("audio",analysis),Collections.singleton(unit))){
     OnnxTensor t=output(result,unit);long[] shape=t.getInfo().getShape();
     if(shape.length!=3||shape[0]!=1||shape[2]!=channels||shape[1]<1||shape[1]>400)throw new IOException("HuBERT shape ไม่ตรงกับ Synth");
     count=(int)shape[1];embeddings=copy(t,400*768,live?embeddingBuffer:null);
     if(live)embeddingBuffer=embeddings;
    }
    contentMs=android.os.SystemClock.elapsedRealtime()-started;
    stage(0);
    progress.update(pitchName()+" · วิเคราะห์ระดับเสียง");
    started=android.os.SystemClock.elapsedRealtime();
    if(swift)f0=SwiftPitch.run(env,p,waveform,analysis);
    else try(OnnxTensor threshold=floats(env,new float[]{.3f},1)){
     // Input names were already validated when the session was opened.
     Map<String,OnnxTensor> input=new HashMap<>();input.put("waveform",analysis);input.put("threshold",threshold);
     try(OrtSession.Result result=p.run(input,Collections.singleton(pitchOutput))){f0=copy(output(result,pitchOutput),800,live?f0Buffer:null);}
     if(live)f0Buffer=f0;
    }
    pitchMs=android.os.SystemClock.elapsedRealtime()-started;
   }
   int frames=VoiceMath.frames(waveform.length,count,f0.length);if(frames<25)throw new IOException("จำนวนเฟรมเสียงไม่พอ");
   // These arrays belong only to the serial engine worker. All tensors
   // using them are closed before another run. Each element is overwritten.
   float[] feats=VoiceMath.upsample(live?featureBuffer:null,embeddings,count,channels,frames);
   float[] pitchf=live&&pitchFloatBuffer!=null&&pitchFloatBuffer.length==frames?pitchFloatBuffer:new float[frames];
   long[] pitchc=live&&pitchCoarseBuffer!=null&&pitchCoarseBuffer.length==frames?pitchCoarseBuffer:new long[frames];
   if(live){featureBuffer=feats;pitchFloatBuffer=pitchf;pitchCoarseBuffer=pitchc;}
   for(int j=0;j<frames;j++){pitchf[j]=VoiceMath.shift(f0[j],semitones);pitchc[j]=VoiceMath.coarse(pitchf[j]);}
   stage(0);
   progress.update("RVC Synth · สร้างเนื้อเสียงใหม่");
   float[] audio;
   started=android.os.SystemClock.elapsedRealtime();
   try(OnnxTensor a=floats(env,feats,1,frames,channels);OnnxTensor b=longs(env,new long[]{frames},1);OnnxTensor c=longs(env,pitchc,1,frames);OnnxTensor d=floats(env,pitchf,1,frames);OnnxTensor e=longs(env,new long[]{0},1)){
    Map<String,OnnxTensor> in=new HashMap<>();in.put("feats",a);in.put("p_len",b);in.put("pitch",c);in.put("pitchf",d);in.put("sid",e);
    try(OrtSession.Result result=voice.run(in,Collections.singleton("audio"))){audio=copy(output(result,"audio"),48000*8);}
   }
   long synthMs=android.os.SystemClock.elapsedRealtime()-started;
   stage(0);
   int expected=VoiceMath.resampledFrames(speech.length,sampleRate,RATE);
   int start=Math.min(audio.length,VoiceMath.outputCropStart(pad,sampleRate)),length=Math.min(audio.length-start,expected);
   if(length<(live?Math.min(expected,sampleRate/5):sampleRate/4))throw new IOException("เสียงผลลัพธ์สั้นผิดปกติ");
   if(length<expected-sampleRate/10)throw new IOException("ผลลัพธ์เสียงสั้นเกิน 100 ms");
   return new Audio(Arrays.copyOfRange(audio,start,start+length),sampleRate,contentMs,pitchMs,synthMs,pitchName());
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
