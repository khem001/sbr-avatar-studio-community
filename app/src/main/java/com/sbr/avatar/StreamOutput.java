package com.sbr.avatar;

import android.app.Presentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.opengl.*;
import android.os.*;
import android.view.Surface;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Experimental local-only GPU composition. No network or second overlay. Optional mic sidecar; AAC remux after recording. */
final class StreamOutput {
 interface Listener { void prepared(Presentation presentation); void failed(String message); void finished(File file,String audioStatus);void processing(String status); }
 static final int FPS=30;
 private final Context context; private final Listener listener; private final Handler main=new Handler(Looper.getMainLooper());
 private final HandlerThread thread=new HandlerThread("SBR-Stream-GL"); private Handler gl;
 private final int width,height,dpi,corner,avatarPercent,avW,avH,bitrate,key,nx,ny;private final String encoderName; private final File file,videoTemp;private final boolean micEnabled,micSuppress;private final int micGain;private volatile StreamMic mic;private final File raw,aac,combined,aiPcm,voicePack;private final int voicePitch,voiceProfile;
 private MediaProjection projection;private VirtualDisplay gameDisplay,avatarDisplay;private Presentation presentation;
 private EGLDisplay display=EGL14.EGL_NO_DISPLAY;private EGLContext egl=EGL14.EGL_NO_CONTEXT;private EGLSurface target=EGL14.EGL_NO_SURFACE;
 private MediaCodec codec;private MediaMuxer mux;private Surface encoder,gameSurface,avatarSurface;
 private SurfaceTexture game,avatar;private int gameTex,avatarTex,program,track=-1;private int attrPosition,attrUv,uniformTransform,uniformKey,uniformImage;private boolean muxStarted=false,codecStarted=false;
 private volatile boolean closing=false,enabled=false;private final StreamCompletion completion=new StreamCompletion();private long startedMs;private boolean gameNew=false,avatarNew=false,gameSeen=false,avatarSeen=false;
 private volatile StreamGeometry.SceneLayout sceneLayout;private final StreamCompletion.FrameSchedule frameSchedule=new StreamCompletion.FrameSchedule(FPS);private long startNs=0,frames=0,lastStorageCheck=0;private volatile float outputFps=0;private long metricStart=0,metricFrames=0;private final float[] gameMatrix=new float[16],avatarMatrix=new float[16];
 private final FloatBuffer quad=ByteBuffer.allocateDirect(16*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
 {quad.put(new float[]{-1,-1,0,0,1,-1,1,0,-1,1,0,1,1,1,1,1});quad.position(0);}
 private final MediaCodec.BufferInfo info=new MediaCodec.BufferInfo(); private volatile boolean validOutput=false;
 private final MediaProjection.Callback callback=new MediaProjection.Callback(){
  @Override public void onStop(){if(!closing)listener.failed("Android หยุดการแชร์ภาพ");}
  @Override public void onCapturedContentResize(int w,int h){if(!closing&&w>0&&h>0&&gameDisplay!=null){
   StreamGeometry.SceneLayout next=layout(w,h);
   if(sceneLayout.sameCapture(next))return;
   try{game.setDefaultBufferSize(next.captureW,next.captureH);gameDisplay.resize(next.captureW,next.captureH,dpi);sceneLayout=next;}catch(Exception e){listener.failed("ปรับขนาดภาพเกมไม่ได้");}
  }}
 };
 static final class Config{
  final int w,h,profile;final String codec;
  Config(int w,int h,int p,String n){this.w=w;this.h=h;profile=p;codec=n;}
 }
 static Config choose(int sw,int sh,int requested,int aspect){
  for(int p=StreamGeometry.profile(requested);p>=0;p--){
   for(MediaCodecInfo ci:new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()){
    if(!ci.isEncoder()||!ci.isHardwareAccelerated())continue;
    try{MediaCodecInfo.CodecCapabilities cap=ci.getCapabilitiesForType("video/avc");boolean surface=false;for(int f:cap.colorFormats)if(f==MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)surface=true;if(!surface)continue;
     MediaCodecInfo.VideoCapabilities v=cap.getVideoCapabilities();int[] d=StreamGeometry.output(sw,sh,p,aspect,Math.max(2,v.getWidthAlignment()),Math.max(2,v.getHeightAlignment()));
     if(v.areSizeAndRateSupported(d[0],d[1],FPS))return new Config(d[0],d[1],p,ci.getName());
    }catch(Exception ignored){}
   }
  }throw new IllegalStateException("ไม่พบ H.264 hardware encoder ที่รองรับขนาด Output");
 }
 static int keyColor(int k){return k==1?Color.MAGENTA:k==2?Color.BLUE:Color.GREEN;}
 String description(){return width+" × "+height+" · "+FPS+" FPS เป้าหมาย · "+(bitrate/1000000f)+" Mbps"+(micEnabled?" · "+(mic==null?"เตรียมไมค์":mic.status()):" · ไม่มีเสียง");}
 float measuredFps(){return outputFps;}
 StreamOutput(Context c,Config config,int sw,int sh,int density,int corner,int avatarPercent,int frame,int key,int nx,int ny,boolean micEnabled,int micGain,boolean micSuppress,File voicePack,int voicePitch,File out,Listener l){
  context=c;listener=l;width=config.w;height=config.h;encoderName=config.codec;bitrate=StreamGeometry.BITRATE[config.profile];dpi=density;this.corner=corner;this.avatarPercent=avatarPercent;this.key=StreamGeometry.clamp(key,0,2);this.nx=nx;this.ny=ny;file=out;videoTemp=new File(out.getParentFile(),out.getName()+".video.tmp");this.micEnabled=micEnabled;this.micGain=micGain;this.micSuppress=micSuppress;this.voicePack=voicePack;this.voicePitch=voicePitch;voiceProfile=VoiceMath.profile(c.getSharedPreferences("avatar",Context.MODE_PRIVATE).getInt("voiceComputeProfile",1));aiPcm=new File(out.getParentFile(),out.getName()+".ai.tmp");raw=new File(out.getParentFile(),out.getName()+".pcm.tmp");aac=new File(out.getParentFile(),out.getName()+".aac.tmp");combined=new File(out.getParentFile(),out.getName()+".mix.tmp");
  int[] b=StreamGeometry.buffer(config.profile,frame);avW=b[0];avH=b[1];sceneLayout=layout(sw,sh);
 }
 private StreamGeometry.SceneLayout layout(int sw,int sh){return new StreamGeometry.SceneLayout(sw,sh,width,height,avatarPercent,corner,nx,ny,avW,avH);}
 void start(int result,Intent data){
  if(file.exists()||videoTemp.exists())throw new IllegalStateException("ชื่อไฟล์บันทึกซ้ำ");startedMs=SystemClock.uptimeMillis();
  if(file.getParentFile().getUsableSpace()<StreamVoiceMath.remainingBytes(bitrate,0,0,micEnabled,voicePack!=null))throw new IllegalStateException("พื้นที่ว่างไม่พอสำหรับบันทึก");
  MediaProjectionManager pm=context.getSystemService(MediaProjectionManager.class);projection=pm.getMediaProjection(result,data);
  if(projection==null)throw new IllegalStateException("ไม่ได้รับสิทธิ์จับภาพ");
  projection.registerCallback(callback,main);
  thread.start();gl=new Handler(thread.getLooper());gl.post(()->{try{if(closing)return;init();main.post(()->{if(!closing)attach();});}catch(OutOfMemoryError e){error("RAM ไม่พอสำหรับ GPU/Encoder");}catch(Exception|LinkageError e){error("เริ่ม GPU/Encoder ไม่สำเร็จ: "+e.getMessage());}});
 }
 void enable(){enabled=true;}
 private void attach(){
  try{
   if(closing)return;
   DisplayManager dm=context.getSystemService(DisplayManager.class);
   StreamGeometry.SceneLayout scene=sceneLayout;
   gameDisplay=projection.createVirtualDisplay("SBR Game Capture",scene.captureW,scene.captureH,dpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,gameSurface,null,main);
   // Private, own-content display: not a window on the physical game screen.
   avatarDisplay=dm.createVirtualDisplay("SBR Private Avatar",avW,avH,160,avatarSurface,DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY|DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION);
   if(gameDisplay==null||avatarDisplay==null||avatarDisplay.getDisplay()==null)throw new IllegalStateException("สร้างจอเสมือนไม่ได้");
   presentation=new Presentation(context,avatarDisplay.getDisplay());presentation.setCancelable(false);
   listener.prepared(presentation);
   if(!closing)gl.post(tick);
  }catch(Exception e){listener.failed("จอเสมือน: "+e.getMessage());}
 }
 private void error(String message){main.post(()->{if(!closing)listener.failed(message);});}
 private void init()throws Exception{
  MediaFormat f=MediaFormat.createVideoFormat("video/avc",width,height);
  f.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
  f.setInteger(MediaFormat.KEY_BIT_RATE,bitrate);f.setInteger(MediaFormat.KEY_FRAME_RATE,FPS);f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,2);
  codec=MediaCodec.createByCodecName(encoderName);codec.configure(f,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
  encoder=codec.createInputSurface();codec.start();codecStarted=true;mux=new MediaMuxer(videoTemp.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
  display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);int[] ver=new int[2];
  if(!EGL14.eglInitialize(display,ver,0,ver,1))throw new IllegalStateException("EGL init");
  int[] attrs={EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,EGL14.EGL_SURFACE_TYPE,EGL14.EGL_WINDOW_BIT,0x3142,1,EGL14.EGL_NONE};
  EGLConfig[] cfg=new EGLConfig[1];int[] count=new int[1];if(!EGL14.eglChooseConfig(display,attrs,0,cfg,0,1,count,0)||count[0]==0)throw new IllegalStateException("recordable EGL config");
  egl=EGL14.eglCreateContext(display,cfg[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);
  target=EGL14.eglCreateWindowSurface(display,cfg[0],encoder,new int[]{EGL14.EGL_NONE},0);
  if(egl==EGL14.EGL_NO_CONTEXT||target==EGL14.EGL_NO_SURFACE||!EGL14.eglMakeCurrent(display,target,target,egl))throw new IllegalStateException("EGL Surface");
  program=link();attrPosition=GLES20.glGetAttribLocation(program,"p");attrUv=GLES20.glGetAttribLocation(program,"uv");uniformTransform=GLES20.glGetUniformLocation(program,"tx");uniformKey=GLES20.glGetUniformLocation(program,"keyOn");uniformImage=GLES20.glGetUniformLocation(program,"image");
  if(attrPosition<0||attrUv<0||uniformTransform<0||uniformKey<0||uniformImage<0)throw new IllegalStateException("shader bindings");
  gameTex=texture();avatarTex=texture();game=new SurfaceTexture(gameTex);avatar=new SurfaceTexture(avatarTex);
  StreamGeometry.SceneLayout scene=sceneLayout;
  game.setDefaultBufferSize(scene.captureW,scene.captureH);avatar.setDefaultBufferSize(avW,avH);
  gameSurface=new Surface(game);avatarSurface=new Surface(avatar);
  game.setOnFrameAvailableListener(t->gameNew=true,gl);avatar.setOnFrameAvailableListener(t->avatarNew=true,gl);
 }
 private static int texture(){int[] a=new int[1];GLES20.glGenTextures(1,a,0);GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,a[0]);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);return a[0];}
 private static int shader(int type,String source){int s=GLES20.glCreateShader(type);GLES20.glShaderSource(s,source);GLES20.glCompileShader(s);int[] ok=new int[1];GLES20.glGetShaderiv(s,GLES20.GL_COMPILE_STATUS,ok,0);if(ok[0]==0)throw new IllegalStateException(GLES20.glGetShaderInfoLog(s));return s;}
 private static int link(){
  int vs=shader(GLES20.GL_VERTEX_SHADER,"attribute vec2 p;attribute vec2 uv;uniform mat4 tx;varying vec2 v;void main(){gl_Position=vec4(p,0.,1.);v=(tx*vec4(uv,0.,1.)).xy;}");
  int fs=shader(GLES20.GL_FRAGMENT_SHADER,"#extension GL_OES_EGL_image_external : require\nprecision mediump float;uniform samplerExternalOES image;uniform float keyOn;varying vec2 v;void main(){vec4 c=texture2D(image,v);if(keyOn>0.5){vec3 bg=keyOn<1.5?vec3(0.,1.,0.):keyOn<2.5?vec3(1.,0.,1.):vec3(0.,0.,1.);float d=keyOn<1.5?c.g-max(c.r,c.b):keyOn<2.5?min(c.r,c.b)-c.g:c.b-max(c.r,c.g);float a=1.0-smoothstep(.20,.78,d);c.rgb=clamp((c.rgb-bg*(1.0-a))/max(.03,a),0.,1.);c.a=a;}else{c.a=1.0;}gl_FragColor=c;}");
  int p=GLES20.glCreateProgram();GLES20.glAttachShader(p,vs);GLES20.glAttachShader(p,fs);GLES20.glLinkProgram(p);GLES20.glDeleteShader(vs);GLES20.glDeleteShader(fs);int[] ok=new int[1];GLES20.glGetProgramiv(p,GLES20.GL_LINK_STATUS,ok,0);if(ok[0]==0)throw new IllegalStateException(GLES20.glGetProgramInfoLog(p));return p;
 }
 private void layer(int tex,float[] matrix,int x,int y,int w,int h,boolean key){
  GLES20.glViewport(x,y,w,h);GLES20.glUseProgram(program);
  quad.position(0);
  int pos=attrPosition,uv=attrUv;
  GLES20.glEnableVertexAttribArray(pos);GLES20.glVertexAttribPointer(pos,2,GLES20.GL_FLOAT,false,16,quad);quad.position(2);
  GLES20.glEnableVertexAttribArray(uv);GLES20.glVertexAttribPointer(uv,2,GLES20.GL_FLOAT,false,16,quad);
  GLES20.glUniformMatrix4fv(uniformTransform,1,false,matrix,0);GLES20.glUniform1f(uniformKey,key?this.key+1:0);GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,tex);GLES20.glUniform1i(uniformImage,0);GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);
  GLES20.glDisableVertexAttribArray(pos);GLES20.glDisableVertexAttribArray(uv);
 }
 private final Runnable tick=new Runnable(){public void run(){
  if(closing)return;
  try{
   if(gameNew){gameNew=false;game.updateTexImage();game.getTransformMatrix(gameMatrix);gameSeen=true;}
   if(avatarNew){avatarNew=false;avatar.updateTexImage();avatar.getTransformMatrix(avatarMatrix);avatarSeen=true;}
   if(startNs==0&&StreamCompletion.startExpired(startedMs,SystemClock.uptimeMillis())){error("ไม่ได้รับภาพเกมและตัวละครภายในเวลาที่กำหนด");return;}
   if(enabled&&gameSeen&&avatarSeen){
    long now=System.nanoTime();if(startNs==0){startNs=now;if(micEnabled&&!closing){mic=new StreamMic(raw,micGain,micSuppress,startNs);mic.start();if(closing)mic.requestStop();}}
    if(now-startNs>=StreamVoiceMath.MAX_SECONDS*1_000_000_000L){error("ถึงขีดจำกัดตำแหน่งตัวอย่างเสียงของระบบ · บันทึกไฟล์");return;}
    if(lastStorageCheck==0||now-lastStorageCheck>=1_000_000_000L){
     lastStorageCheck=now;
     long pcm=Math.max(raw.length(),micEnabled?2L*StreamVoiceMath.RATE*((now-startNs)/1_000_000_000L+1):0);
     if(!StreamVoiceMath.canContinue(file.getParentFile().getUsableSpace(),bitrate,videoTemp.length(),pcm,micEnabled,voicePack!=null)){
      error("พื้นที่เหลือน้อย · หยุดและบันทึกไฟล์เพื่อกันพื้นที่รวมเสียง");return;
     }
    }
    GLES20.glViewport(0,0,width,height);GLES20.glClearColor(0,0,0,1);GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);GLES20.glDisable(GLES20.GL_BLEND);
    StreamGeometry.SceneLayout scene=sceneLayout;
    layer(gameTex,gameMatrix,scene.gameX,scene.gameY,scene.gameW,scene.gameH,false);
    GLES20.glEnable(GLES20.GL_BLEND);GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA,GLES20.GL_ONE_MINUS_SRC_ALPHA);
    layer(avatarTex,avatarMatrix,scene.avatarX,scene.avatarY,scene.avatarW,scene.avatarH,true);
    if(!EGLExt.eglPresentationTimeANDROID(display,target,now-startNs))throw new IllegalStateException("presentation timestamp failed");if(!EGL14.eglSwapBuffers(display,target))throw new IllegalStateException("swap failed");
    frames++;if(metricStart==0){metricStart=now;metricFrames=frames;}else if(now-metricStart>=2_000_000_000L){outputFps=(frames-metricFrames)*1_000_000_000f/(now-metricStart);metricStart=now;metricFrames=frames;}drain(false);
   }
   // Skip missed slots without drifting from the configured output rate.
   gl.postAtTime(this,frameSchedule.next(SystemClock.uptimeMillis()));
  }catch(OutOfMemoryError e){error("RAM ไม่พอสำหรับการรวมภาพ");}catch(Exception|LinkageError e){error("รวมภาพไม่สำเร็จ: "+e.getMessage());}
 }};
 private void drain(boolean eos)throws Exception{
  long end=SystemClock.uptimeMillis()+(eos?2500:0);
  for(;;){
   if(eos&&SystemClock.uptimeMillis()>=end)throw new IOException("Video encoder EOS timeout");
   int n=codec.dequeueOutputBuffer(info,eos?10000:0);
   if(n==MediaCodec.INFO_TRY_AGAIN_LATER){if(!eos)return;if(SystemClock.uptimeMillis()>=end)throw new IOException("Video encoder EOS timeout");continue;}
   if(n==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){if(muxStarted)throw new IllegalStateException("format changed twice");track=mux.addTrack(codec.getOutputFormat());mux.start();muxStarted=true;continue;}
   if(n<0)continue;
   try{ByteBuffer b=codec.getOutputBuffer(n);if(b!=null&&info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0&&muxStarted){b.position(info.offset);b.limit(info.offset+info.size);mux.writeSampleData(track,b,info);validOutput=true;}}finally{codec.releaseOutputBuffer(n,false);}
   if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)return;
  }
 }
 private static void quiet(Runnable action){StreamCompletion.release(action);}
 // GL-thread only, after encoder drain. Drop Java references even when an
 // individual platform release fails; the EGL context owns remaining GL names.
 private void releaseGpu(){
  if(codec!=null){if(codecStarted)quiet(codec::stop);quiet(codec::release);codec=null;}codecStarted=false;
  if(mux!=null){quiet(mux::release);mux=null;}muxStarted=false;
  if(game!=null)quiet(()->game.setOnFrameAvailableListener(null));
  if(avatar!=null)quiet(()->avatar.setOnFrameAvailableListener(null));
  if(gameSurface!=null){quiet(gameSurface::release);gameSurface=null;}
  if(avatarSurface!=null){quiet(avatarSurface::release);avatarSurface=null;}
  if(game!=null){quiet(game::release);game=null;}
  if(avatar!=null){quiet(avatar::release);avatar=null;}
  if(display!=EGL14.EGL_NO_DISPLAY){
   quiet(()->{if(egl!=EGL14.EGL_NO_CONTEXT&&egl.equals(EGL14.eglGetCurrentContext())){
    if(program!=0)GLES20.glDeleteProgram(program);
    if(gameTex!=0||avatarTex!=0)GLES20.glDeleteTextures(2,new int[]{gameTex,avatarTex},0);
   }});
   quiet(()->EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT));
   if(target!=EGL14.EGL_NO_SURFACE)quiet(()->EGL14.eglDestroySurface(display,target));
   if(egl!=EGL14.EGL_NO_CONTEXT)quiet(()->EGL14.eglDestroyContext(display,egl));
   quiet(()->EGL14.eglTerminate(display));
  }
  quiet(()->EGL14.eglReleaseThread());
  target=EGL14.EGL_NO_SURFACE;egl=EGL14.EGL_NO_CONTEXT;display=EGL14.EGL_NO_DISPLAY;program=gameTex=avatarTex=0;
  if(encoder!=null){quiet(encoder::release);encoder=null;}
 }
 private void complete(File saved,String audio){if(completion.finish())main.post(()->listener.finished(saved,audio));}
 void close(){
  if(!completion.begin())return;closing=true;enabled=false;if(mic!=null)mic.requestStop();
  if(presentation!=null){try{presentation.dismiss();}catch(Exception ignored){}presentation=null;}
  if(avatarDisplay!=null){quiet(avatarDisplay::release);avatarDisplay=null;}if(gameDisplay!=null){quiet(gameDisplay::release);gameDisplay=null;}
  if(projection!=null){quiet(()->projection.unregisterCallback(callback));quiet(projection::stop);projection=null;}
  if(gl==null){if(thread.isAlive())thread.quitSafely();videoTemp.delete();complete(null,"");return;}
  gl.removeCallbacks(tick);gl.post(()->{
   boolean ok=false;try{if(codecStarted&&frames>0){codec.signalEndOfInputStream();drain(true);}if(muxStarted){mux.stop();muxStarted=false;ok=validOutput;}}catch(Exception|LinkageError|OutOfMemoryError ignored){}
   finally{releaseGpu();}
   File result=null;if(ok)try{if(StreamAudioMux.validVideo(videoTemp,false)){java.nio.file.Files.move(videoTemp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE);result=file;}}catch(Exception ignored){}
   videoTemp.delete();String audioStatus=micEnabled?(voicePack!=null?"เสียง AI ไม่สำเร็จ · เก็บวิดีโอไม่มีเสียง":"ไมค์/การรวมเสียงไม่สำเร็จ · เก็บวิดีโอไม่มีเสียง"):"ไม่มีเสียง (ตามที่เลือก)";
   try{
    boolean captured=mic!=null&&mic.finish();
    main.post(()->listener.processing("กำลังเตรียมไฟล์วิดีโอ"));
    if(result!=null&&micEnabled&&captured){
     if(file.getParentFile().getUsableSpace()<StreamVoiceMath.finalizationBytes(file.length(),raw.length(),voicePack!=null))throw new IOException("พื้นที่ไม่พอรวมเสียง");
     File source=raw;
     if(voicePack!=null){StreamVoice.convert(context,raw,aiPcm,voicePack,voicePitch,voiceProfile,stage->main.post(()->listener.processing(stage)));source=aiPcm;}
     main.post(()->listener.processing("กำลังรวมเสียงกับวิดีโอ"));
     StreamAudioMath.Alignment aligned=StreamAudioMux.combine(file,source,mic.offsetSamples(),aac,combined);
     // Atomic replacement on same filesystem. If replacement fails retain video.
     java.nio.file.Files.move(combined.toPath(),file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);
     audioStatus=(voicePack==null?"พร้อมเสียงไมโครโฟน":"พร้อมเสียง AI")+(mic.hardwareClock()?"":" · เวลาไมค์ประมาณจากการอ่าน")+(aligned.padded()?" · เติมช่วงเงียบ "+aligned.padMillis()+" ms":"");
    }else if(micEnabled&&mic!=null&&mic.failure()!=null&&mic.failure().startsWith("เวลาไมค์")){
     audioStatus=mic.failure()+" · เก็บวิดีโอไม่มีเสียง";
    }
   }catch(OutOfMemoryError exhausted){audioStatus="RAM ไม่พอ · เก็บวิดีโอไม่มีเสียง";}catch(Exception|LinkageError e){if(e.getMessage()!=null&&(e.getMessage().startsWith("RAM ว่าง")||e.getMessage().startsWith("เครื่องร้อน")||e.getMessage().startsWith("พื้นที่")||e.getMessage().startsWith("ช่วงเสียง")||e.getMessage().startsWith("MP4 รวมเสียง")))audioStatus=e.getMessage()+" · เก็บวิดีโอไม่มีเสียง";}finally{
    StreamMic capturedMic=mic;mic=null;
    if(capturedMic!=null)capturedMic.discard();else quiet(()->raw.delete());
    quiet(()->aiPcm.delete());quiet(()->aac.delete());quiet(()->combined.delete());
   }
   complete(result,audioStatus);thread.quitSafely();
  });
 }
}
