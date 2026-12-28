package com.sbr.avatar;
import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.*;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.media.audiofx.AudioEffect;
import android.os.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
/** Shared bounded RVC pipeline. The owner controls lifetime and explicit audio capture consent. */
final class LiveVoiceEngine {
 private final Context context;
 private final BooleanSupplier allowed;
 private final Consumer<String> status;
 private final Runnable finished;
 private final Consumer<Float> mouth;
 LiveVoiceEngine(Context context,BooleanSupplier allowed,Consumer<String> status,Runnable finished){this(context,allowed,status,finished,null);}
 LiveVoiceEngine(Context context,BooleanSupplier allowed,Consumer<String> status,Runnable finished,Consumer<Float> mouth){this.context=context.getApplicationContext();this.allowed=allowed;this.status=status;this.finished=finished;this.mouth=mouth;}
 private void msg(String value){status.accept(value);}
 // Android chooses the microphone and media output; do not pin a route or force SCO.
 static String outputLabel(AudioDeviceInfo route){
  if(route==null)return "เสียงออกตามระบบ Android";
  switch(route.getType()){
   case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:
   case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE:return "ลำโพง · ลดระดับเสียงหากเสียงย้อนเข้าไมค์";
   case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
   case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
   case AudioDeviceInfo.TYPE_BLE_HEADSET:
   case AudioDeviceInfo.TYPE_BLE_SPEAKER:
   case AudioDeviceInfo.TYPE_HEARING_AID:return "Bluetooth · อาจมีความหน่วงเพิ่ม";
   case AudioDeviceInfo.TYPE_WIRED_HEADSET:
   case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:return "หูฟังสาย";
   case AudioDeviceInfo.TYPE_USB_HEADSET:
   case AudioDeviceInfo.TYPE_USB_DEVICE:
   case AudioDeviceInfo.TYPE_USB_ACCESSORY:return "USB";
   default:return "เสียงออกตามระบบ Android";
  }
 }
 // The app-wide policy may be stricter than the track policy.
 // Never change it automatically or claim that the receiver hears audio.
 static boolean shareCaptureAllowed(Context context){
  AudioManager manager=context.getSystemService(AudioManager.class);
  return manager!=null&&manager.getAllowedCapturePolicy()==AudioAttributes.ALLOW_CAPTURE_BY_ALL;
 }
 static void requireShareCapture(Context context)throws IOException{
  if(!shareCaptureAllowed(context))throw new IOException("นโยบายเสียง Android ของแอปไม่อนุญาตให้แอปอื่นจับเสียง");
 }
 private static final class LiveChunk {
  final long sequence,at;final float[] samples;
  LiveChunk(long sequence,long at,float[] samples){this.sequence=sequence;this.at=at;this.samples=samples;}
 }
 private static final class RenderedChunk{
  final long sequence,at,elapsed;final RvcPreview.Audio audio;
  RenderedChunk(LiveChunk chunk,RvcPreview.Audio audio,long elapsed){sequence=chunk.sequence;at=chunk.at;this.audio=audio;this.elapsed=elapsed;}
 }
 final class LiveSession{
  static final int IN=16000,OUT=48000,OVERLAP=640;
  final int coreMs,coreIn,coreOut;
  final DiagnosticLog.Timeline timing;
  void mark(DiagnosticStore.Milestone stage){if(timing!=null)timing.mark(stage,DiagnosticLog.Outcome.SAMPLE);}
  void requestStop(){cancelled=true;mark(DiagnosticStore.Milestone.VOICE_STOP_REQUESTED);}
  void finishTiming(){mark(DiagnosticStore.Milestone.VOICE_END);}
  final File pack;final int semitones,profile;final boolean shareCapture,stopOnPressure,stopOnHeat,echoCancel,noiseSuppress;
  volatile boolean pressureWarning,heatWarning;
  volatile String outputRoute="เสียงออกตามระบบ Android";
  int lastRouteId=-1;
  void observeRoute(AudioTrack track){
   AudioDeviceInfo route=track.getRoutedDevice();
   int id=route==null?-1:route.getId();
   if(id!=lastRouteId){lastRouteId=id;outputRoute=outputLabel(route);if(routeReady)msg("Live Voice · "+outputRoute);}
  }
  String warningText(){return (pressureWarning?" · AI ตามไม่ทัน/ข้ามเสียงเก่า":"")+(heatWarning?" · เครื่องร้อน":"");}
  final VoiceMath.LiveQueue<LiveChunk> queue;
  final java.util.concurrent.atomic.AtomicInteger dropped=new java.util.concurrent.atomic.AtomicInteger();
  final VoiceMath.LiveQueue<RenderedChunk> rendered=new VoiceMath.LiveQueue<>(1);
  final CountDownLatch playbackReady=new CountDownLatch(1);
  final java.util.concurrent.atomic.AtomicInteger outputDropped=new java.util.concurrent.atomic.AtomicInteger();
  volatile boolean cancelled=false,routeReady=false;
  volatile String captureError="",playbackError="",micEffects="";
  volatile int played=0,discontinuities=0,underruns=0,underrunRecoveries=0;
  volatile long maxPendingMs=0;
  volatile int leadWaits=0,lateBeforePlayback=0;
  long lastShareCheck=0;
  void checkSharePolicy(long now)throws IOException{
   if(shareCapture&&(lastShareCheck==0||now-lastShareCheck>=100)){requireShareCapture(context);lastShareCheck=now;}
  }
  long pendingFrames(AudioTrack track){
   long frames=meter.pendingFrames(Integer.toUnsignedLong(track.getPlaybackHeadPosition()));
   if(frames>=0)maxPendingMs=Math.max(maxPendingMs,VoiceMath.livePendingMillis(frames));
   return frames;
  }
  final java.util.concurrent.atomic.AtomicInteger invalidAudio=new java.util.concurrent.atomic.AtomicInteger();
  final LiveVoiceMeter meter=new LiveVoiceMeter(mouth!=null);
  long lastMeterAt=0;
  void sampleMouth(AudioTrack track){if(mouth==null)return;long now=SystemClock.elapsedRealtime();if(!VoiceMath.liveMeterDue(lastMeterAt,now))return;lastMeterAt=now;mouth.accept(meter.level(Integer.toUnsignedLong(track.getPlaybackHeadPosition()),now));}
  LiveSession(File p,int s,int profile,boolean share){
   pack=p;semitones=s;this.profile=profile;shareCapture=share;timing=DiagnosticLog.get(context).timeline(true);
   android.content.SharedPreferences prefs=context.getSharedPreferences("avatar",Context.MODE_PRIVATE);
   coreMs=VoiceMath.liveChunkMillis(prefs.getInt("liveVoiceChunkMs",1000));
   queue=new VoiceMath.LiveQueue<>(VoiceMath.liveInputCapacity(coreMs));
   echoCancel=prefs.getBoolean(VoiceMath.ECHO_CANCEL,false);
   noiseSuppress=prefs.getBoolean(VoiceMath.NOISE_SUPPRESS,false);
   stopOnPressure=prefs.getBoolean(VoiceMath.STOP_ON_PRESSURE,false);
   stopOnHeat=prefs.getBoolean(VoiceMath.STOP_ON_HEAT,false);
   coreIn=IN*coreMs/1000;coreOut=OUT*coreMs/1000;
  }
  boolean active(){return !cancelled&&allowed.getAsBoolean();}
  private AudioEffect enableEffect(boolean requested,boolean echo,int session){
   if(!requested)return null;
   AudioEffect effect=null;
   try{
    effect=echo?(AcousticEchoCanceler.isAvailable()?AcousticEchoCanceler.create(session):null):(NoiseSuppressor.isAvailable()?NoiseSuppressor.create(session):null);
    if(effect!=null&&effect.setEnabled(true)==AudioEffect.SUCCESS&&effect.getEnabled())return effect;
   }catch(RuntimeException ignored){}
   if(effect!=null)try{effect.release();}catch(RuntimeException ignored){}
   return null;
  }
  // Only the dedicated I/O threads receive audio scheduling priority;
  // inference keeps the explicitly selected CPU profile. OEM restrictions
  // may refuse the hint; that must not stop the audio session.
  private void audioPriority(){try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);}catch(RuntimeException ignored){}}
  void capture(){
   audioPriority();
   AudioRecord ar=null;
   AudioEffect aec=null,ns=null;
   try{
    int minimum=AudioRecord.getMinBufferSize(IN,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
    if(minimum<=0)throw new IOException("ไม่รองรับไมค์ 16 kHz");
    if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)throw new IOException("ไม่ได้รับสิทธิ์ไมค์");
    ar=new AudioRecord(MediaRecorder.AudioSource.MIC,IN,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(minimum*2,IN*2));
    if(ar.getState()!=AudioRecord.STATE_INITIALIZED)throw new IOException("เปิดไมค์ไม่ได้");
    if(!active())return;
    aec=enableEffect(echoCancel,true,ar.getAudioSessionId());
    ns=enableEffect(noiseSuppress,false,ar.getAudioSessionId());
    micEffects=(echoCancel?(aec!=null?" · AEC เปิด":" · AEC ไม่พร้อม"):"")+(noiseSuppress?(ns!=null?" · NS เปิด":" · NS ไม่พร้อม"):"");
    ar.startRecording();
    if(ar.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("ไมค์ไม่เริ่มทำงาน");
    if(!active())return;
    AudioRecordingConfiguration initial=ar.getActiveRecordingConfiguration();
    if(initial!=null&&initial.isClientSilenced())throw new IOException("Android ระงับไมค์ · อาจมีแอปอื่นใช้ไมค์อยู่");
    mark(DiagnosticStore.Milestone.VOICE_MIC_READY);
    msg((shareCapture?"Live Voice · เปิดให้จับเสียง · เริ่มพูดได้":"Live Voice · เริ่มพูดได้")+" · "+outputRoute);
    short[] pcm=new short[coreIn];float[] previous=new float[OVERLAP];long sequence=0;
    long lastRead=SystemClock.elapsedRealtime();
    // User-owned continuous session; no arbitrary duration deadline.
    while(active()){
     int n=0;
     while(n<coreIn&&active()){
      int k=ar.read(pcm,n,Math.min(320,coreIn-n),AudioRecord.READ_NON_BLOCKING);
      if(k<0)throw new IOException("อ่านไมค์ไม่ได้: "+k);
      long now=SystemClock.elapsedRealtime();
      if(k==0){if(VoiceMath.liveMicStalled(lastRead,now))throw new IOException("ไมค์ไม่ส่งข้อมูลต่อเนื่อง");Thread.sleep(5);continue;}
      if(sequence==0&&n==0)mark(DiagnosticStore.Milestone.VOICE_FIRST_INPUT);
      lastRead=now;n+=k;
     }
     if(n<coreIn||!active())break;
     AudioRecordingConfiguration config=ar.getActiveRecordingConfiguration();
     if(config!=null&&config.isClientSilenced())throw new IOException("Android ระงับไมค์ · อาจมีแอปอื่นใช้ไมค์อยู่");
     float[] input=new float[coreIn+OVERLAP];System.arraycopy(previous,0,input,0,OVERLAP);
     for(int j=0;j<coreIn;j++)input[OVERLAP+j]=pcm[j]/32768f;
     System.arraycopy(input,coreIn,previous,0,OVERLAP);
     if(sequence==0)mark(DiagnosticStore.Milestone.VOICE_FIRST_CHUNK);
     LiveChunk chunk=new LiveChunk(sequence++,SystemClock.elapsedRealtime(),input);
     if(queue.offerLatest(chunk))dropped.incrementAndGet();
    }
   }catch(OutOfMemoryError e){captureError="ไมค์: RAM ไม่พอ";}
   catch(Exception|LinkageError e){captureError="ไมค์: "+e.getMessage();}
   finally{
    cancelled=true;
    if(ar!=null)try{ar.stop();}catch(Exception ignored){}
    if(aec!=null)try{aec.release();}catch(RuntimeException ignored){}
    if(ns!=null)try{ns.release();}catch(RuntimeException ignored){}
    if(ar!=null)try{ar.release();}catch(Exception ignored){}
   }
  }
  void checkRoute(AudioTrack track)throws IOException{
    if(track.getPlayState()!=AudioTrack.PLAYSTATE_PLAYING)throw new IOException("Android ยังไม่เปิดการเล่นเสียง · เปิดเสียง AI จากหน้าต่างแอปอีกครั้ง");
    // Android may temporarily report no device during a route change.
    observeRoute(track);
  }
  boolean write(AudioTrack track,short[] pcm,int length,long deadline)throws Exception{
   int n=0;while(n<length&&active()){
    checkRoute(track);
    long now=SystemClock.elapsedRealtime();checkSharePolicy(now);
    if(now>deadline)throw new IOException("เสียงออกติดขัด · หยุดเพื่อไม่ให้เสียงค้าง");
    long pending=pendingFrames(track);
    int allowance=VoiceMath.liveWriteAllowance(meter.started()?pending:-1,Math.min(960,length-n));
    if(allowance==0){leadWaits++;sampleMouth(track);Thread.sleep(5);continue;}
    int k=track.write(pcm,n,allowance,AudioTrack.WRITE_NON_BLOCKING);
    if(k<0)throw new IOException("ส่งเสียงไม่ได้: "+k);
    if(k==0){sampleMouth(track);Thread.sleep(5);continue;}meter.append(pcm,n,k);n+=k;sampleMouth(track);
   }return n==length;
  }
  void playback(){
   audioPriority();
   AudioTrack track=null;
   try{
    StreamVoiceMath.LiveMixer mixer=new StreamVoiceMath.LiveMixer(coreOut);short[] pcm=new short[coreOut];
    if(!active())return;
    if(shareCapture)requireShareCapture(context);
    int min=AudioTrack.getMinBufferSize(OUT,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
    if(min<=0)throw new IOException("ไม่รองรับเสียงออก 48 kHz");
    track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).setAllowedCapturePolicy(shareCapture?AudioAttributes.ALLOW_CAPTURE_BY_ALL:AudioAttributes.ALLOW_CAPTURE_BY_NONE).build()).setAudioFormat(new AudioFormat.Builder().setSampleRate(OUT).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(min,OUT/5*2)).build();
    if(track.getState()!=AudioTrack.STATE_INITIALIZED)throw new IOException("เปิดเสียงออกไม่ได้");
    track.setVolume(.35f);track.play();
    if(track.getPlayState()!=AudioTrack.PLAYSTATE_PLAYING)throw new IOException("Android ไม่เริ่มการเล่นเสียง · เปิดเสียง AI จากหน้าต่างแอปอีกครั้ง");
    short[] prime=new short[960];int primed=track.write(prime,0,prime.length,AudioTrack.WRITE_NON_BLOCKING);if(primed<0)throw new IOException("เปิดเสียงออกไม่ได้");meter.append(prime,0,primed);
    long routeDeadline=SystemClock.elapsedRealtime()+1000;
    while(active()&&track.getRoutedDevice()==null&&SystemClock.elapsedRealtime()<routeDeadline)Thread.sleep(20);
    if(!active())return;
    checkRoute(track);if(track.getRoutedDevice()==null)throw new IOException("Android ยังไม่พร้อมเล่นเสียง");routeReady=true;mark(DiagnosticStore.Milestone.VOICE_ROUTE_READY);playbackReady.countDown();
    VoiceMath.LiveUnderruns continuity=new VoiceMath.LiveUnderruns();
    continuity.sample(track.getUnderrunCount(),false);
    while(active()){
     checkRoute(track);
     checkSharePolicy(SystemClock.elapsedRealtime());
     // The 50ms queue wait used to hide the existing 20ms meter
     // deadline while already-submitted PCM continued to play. Reuse the
     // same blocking queue, without a separate timer or an idle fast poll.
     if(meter.envelopeActive())sampleMouth(track);
     long wait=VoiceMath.livePlaybackWait(meter.envelopeActive(),lastMeterAt,SystemClock.elapsedRealtime());
     RenderedChunk chunk=rendered.poll(wait,TimeUnit.MILLISECONDS);
     if(chunk==null){underruns=continuity.sample(track.getUnderrunCount(),played>0);sampleMouth(track);continue;}
     long now=SystemClock.elapsedRealtime();checkSharePolicy(now);
     long age=now-chunk.at,pending=pendingFrames(track);
     long pendingMs=VoiceMath.livePendingMillis(pending);
     if(!VoiceMath.liveOutputFresh(age,pending)){lateBeforePlayback++;outputDropped.incrementAndGet();sampleMouth(track);continue;}
     RvcPreview.Audio output=chunk.audio;
     boolean gap=played>0&&!mixer.contiguous(chunk.sequence);
     underruns=continuity.sample(track.getUnderrunCount(),played>0);
     boolean resume=continuity.takeRecovery();
     if(gap)discontinuities++;
     if(resume)underrunRecoveries++;
     int n=mixer.render(chunk.sequence,output.samples,output.rate,pcm,resume);
     if(!write(track,pcm,n,SystemClock.elapsedRealtime()+1600))break;
     if(played==0)mark(DiagnosticStore.Milestone.VOICE_FIRST_WRITE);
     played++;underruns=continuity.sample(track.getUnderrunCount(),true);
     msg((shareCapture?"Live Voice · อนุญาตจับเสียง":"Live Voice · ฟังส่วนตัว")+" · "+outputRoute+warningText()+" · AI "+chunk.elapsed+" ms / "+coreMs+" ms · RTF "+String.format(Locale.US,"%.2f",chunk.elapsed/(double)coreMs)+micEffects+"\nContentVec "+output.contentMs+" · "+output.pitchName+" "+output.pitchMs+" · Synth "+output.synthMs+" ms · Align "+String.format(Locale.US,"%.2f",mixer.alignmentFrames()/48.0)+" ms\nหลังรับเสียงครบ "+age+" ms · คิว AudioTrack "+(pendingMs<0?"ไม่ทราบ":pendingMs+" ms")+" (ไม่ใช่ความหน่วงถึง Discord)\nส่งเสียง "+played+" ช่วง · ตัดเสียงเข้า "+dropped.get()+" · ตัดเสียงออก "+outputDropped.get()+" · AI ไม่ครบ "+invalidAudio.get()+"\nข้ามช่วง "+discontinuities+" · AudioTrack underrun "+underruns+" · ฟื้นเสียง "+underrunRecoveries+" · คิวสูงสุด "+maxPendingMs+" ms · รอคิว "+leadWaits+" · เก่าเกิน "+lateBeforePlayback);
    }
   }catch(OutOfMemoryError e){playbackError="เสียงออก: RAM ไม่พอ";}
   catch(Exception|LinkageError e){playbackError="เสียงออก: "+e.getMessage();}
   finally{
    cancelled=true;playbackReady.countDown();
    try{if(mouth!=null)mouth.accept(0f);}finally{if(track!=null){try{track.pause();}catch(Exception ignored){}try{track.flush();}catch(Exception ignored){}try{track.stop();}catch(Exception ignored){}try{track.release();}catch(Exception ignored){}}}
   }
  }
  void run(){
   Thread input=null,outputThread=null;String result="หยุด Live Voice";
   DiagnosticLog diagnostics=DiagnosticLog.get(context);long ticket=diagnostics.ticket(),sessionStart=SystemClock.elapsedRealtime();
   long inferCount=0,inferSum=0,inferMax=0;boolean failed=false,firstValid=true;
   mark(DiagnosticStore.Milestone.VOICE_RUN_BEGIN);
   DiagnosticLog.MemoryTrack memory=diagnostics.trackMemory(DiagnosticLog.MemoryScope.VOICE);
   if(memory!=null)memory.mark(DiagnosticStore.MemoryPhase.BEFORE);
   diagnostics.voice(ticket,DiagnosticLog.Outcome.START,0,coreMs,0,0,0,0,0,0,0,0,0);
   try(RvcPreview.Engine engine=new RvcPreview.Engine(context,new File(pack,"contentvec.onnx"),new File(pack,"rmvpe.onnx"),new File(pack,"voice.onnx"),profile,this::active,true,stopOnHeat)){
    mark(DiagnosticStore.Milestone.VOICE_MODEL_READY);
    if(!active())return;
    // Warm the exact live tensor shape before starting the microphone or playback.
    // First-inference setup must not consume or discard the user's first words.
    msg("Live Voice · กำลังเตรียม AI ก่อนเปิดไมค์");
    RvcPreview.Audio warm=engine.run(new float[coreIn+OVERLAP],semitones,ignored->{});
    StreamVoiceMath.liveAvailable(warm.samples,warm.rate,coreOut);
    mark(DiagnosticStore.Milestone.VOICE_WARM_READY);
    if(memory!=null)memory.mark(DiagnosticStore.MemoryPhase.READY);
    if(!active())return;
    outputThread=new Thread(this::playback,"SBR-LiveOutput");outputThread.start();
    if(!playbackReady.await(3,TimeUnit.SECONDS))throw new IOException("เปิดเสียงออกไม่ทันเวลา");
    if(!routeReady){if(!playbackError.isEmpty())throw new IOException(playbackError);if(!active())return;throw new IOException("เส้นทางเสียงไม่พร้อม");}
    if(!active())return;
    input=new Thread(this::capture,"SBR-LiveMic");input.start();
    VoiceMath.LivePressureState pressure=new VoiceMath.LivePressureState();
    int lastDrops=0,invalidConsecutive=0;
    PowerManager power=context.getSystemService(PowerManager.class);
    while(active()){
     LiveChunk chunk=queue.poll(100,TimeUnit.MILLISECONDS);if(chunk==null)continue;
     int thermal=power==null?-1:power.getCurrentThermalStatus();
     boolean hot=thermal>=PowerManager.THERMAL_STATUS_SEVERE;
     if(hot!=heatWarning){heatWarning=hot;diagnostics.voiceTransition(ticket,hot?DiagnosticLog.VoiceTransition.HEAT_HIGH:DiagnosticLog.VoiceTransition.HEAT_RECOVERED,thermal,pressure.consecutive,stopOnHeat,stopOnPressure);msg("Live Voice"+warningText()+(hot?"":" · ความร้อนลดลง"));}
     if(VoiceMath.stopForHeat(hot,stopOnHeat))throw new IOException("เครื่องร้อน · หยุด Live Voice ตามที่ตั้งไว้");
     long inputAge=SystemClock.elapsedRealtime()-chunk.at;
     if(!VoiceMath.liveInputFresh(inputAge)){
      dropped.incrementAndGet();lastDrops=dropped.get()+outputDropped.get();
      if(pressure.observe(0,inputAge,true,coreMs)){pressureWarning=pressure.warning;diagnostics.voiceTransition(ticket,DiagnosticLog.VoiceTransition.PRESSURE_HIGH,thermal,pressure.consecutive,stopOnHeat,stopOnPressure);msg("Live Voice"+warningText());}
      if(pressure.stop(stopOnPressure))throw new IOException("เสียงเข้าค้างต่อเนื่อง · หยุดตามที่ตั้งไว้");continue;
     }
     long started=SystemClock.elapsedRealtime();
     RvcPreview.Audio output=engine.run(chunk.samples,semitones,ignored->{});
     long elapsed=SystemClock.elapsedRealtime()-started;
     inferCount++;inferSum+=elapsed;inferMax=Math.max(inferMax,elapsed);
     if(inferCount==1)mark(DiagnosticStore.Milestone.VOICE_FIRST_INFERENCE);
     if(!active())break;
     try{StreamVoiceMath.liveAvailable(output.samples,output.rate,coreOut);}
     catch(IOException bad){
      invalidAudio.incrementAndGet();dropped.incrementAndGet();
      if(++invalidConsecutive>=5)throw new IOException("ผลเสียง AI ไม่ครอบคลุมหรือผิดรูปแบบ 5 ช่วงติดกัน",bad);
      continue;
     }
     invalidConsecutive=0;
     if(firstValid){firstValid=false;mark(DiagnosticStore.Milestone.VOICE_FIRST_VALID);}
     // Include queue pressure as well as compute time. Never expand queues.
     long age=SystemClock.elapsedRealtime()-chunk.at;int drops=dropped.get()+outputDropped.get();
     boolean changed=pressure.observe(elapsed,age,drops!=lastDrops,coreMs);lastDrops=drops;
     if(changed){
      pressureWarning=pressure.warning;diagnostics.voiceTransition(ticket,pressureWarning?DiagnosticLog.VoiceTransition.PRESSURE_HIGH:DiagnosticLog.VoiceTransition.PRESSURE_RECOVERED,thermal,pressure.consecutive,stopOnHeat,stopOnPressure);
      msg("Live Voice"+warningText()+(pressureWarning?"":" · ประมวลผลทันแล้ว"));
     }
     if(pressure.stop(stopOnPressure))throw new IOException("เสียง AI ตามไม่ทัน 5 ช่วงติดกัน · หยุดตามที่ตั้งไว้");
     if(!VoiceMath.liveOutputFresh(age)){dropped.incrementAndGet();continue;}
     RenderedChunk converted=new RenderedChunk(chunk,output,elapsed);
     if(rendered.offerLatest(converted))outputDropped.incrementAndGet();
    }
   }catch(OutOfMemoryError e){failed=true;result="หยุด Live Voice · RAM ไม่พอ";}
   catch(Exception|LinkageError e){if(active()){failed=true;result="หยุด Live Voice · "+e.getMessage();}}
   finally{
    cancelled=true;
    // Join both I/O workers before another session may start.
    boolean interrupted=false;
    for(Thread t:new Thread[]{input,outputThread})if(t!=null)while(t.isAlive())try{t.join();}catch(InterruptedException e){interrupted=true;}
    if(interrupted)Thread.currentThread().interrupt();
    queue.clear();rendered.clear();
    if(memory!=null)memory.mark(DiagnosticStore.MemoryPhase.AFTER);
    finishTiming();
    if(!captureError.isEmpty()){failed=true;result=captureError;}
    else if(!playbackError.isEmpty()){failed=true;result=playbackError;}
    diagnostics.voice(ticket,failed?DiagnosticLog.Outcome.ERROR:DiagnosticLog.Outcome.OK,SystemClock.elapsedRealtime()-sessionStart,coreMs,played,dropped.get(),outputDropped.get(),invalidAudio.get(),underruns,maxPendingMs,inferCount,inferSum,inferMax);
    msg(result+" · ส่งเสียง "+played+" ช่วง · ตัดเสียงเข้า "+dropped.get()+" · ตัดเสียงออก "+outputDropped.get()+" · AI ไม่ครบ "+invalidAudio.get()+" · ข้ามช่วง "+discontinuities+" · AudioTrack underrun "+underruns+" · ฟื้นเสียง "+underrunRecoveries+" · คิวสูงสุด "+maxPendingMs+" ms · รอคิว "+leadWaits+" · เก่าเกิน "+lateBeforePlayback);
    finished.run();
   }
  }
 }
}
