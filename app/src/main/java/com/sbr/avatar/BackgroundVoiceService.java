package com.sbr.avatar;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.*;
import java.io.File;
/** Explicit user-started continuous microphone session; never restarts automatically. */
public final class BackgroundVoiceService extends Service{
 static volatile boolean busy=false;
 private static StudioVoiceLink.PendingStart pending;
 private static BackgroundVoiceService activeService;
 private String requestId="";
 // All foreground starts and cancellation are serialized on Android's main thread.
 static boolean start(Context context,Intent intent){
  if(busy||pending!=null||OWNER.occupied()||AvatarService.localEditorOccupied())return false;
  String id=java.util.UUID.randomUUID().toString();StudioVoiceLink.PendingStart request=new StudioVoiceLink.PendingStart(id,intent.getStringExtra("avatar_token"));
  pending=request;busy=true;status="กำลังเตรียมเสียง AI";
  try{context.startForegroundService(intent.putExtra("voice_request",id));return true;}
  catch(Exception e){if(pending==request){pending=null;busy=false;status="เริ่มเสียง AI ไม่ได้";HubQueueService.resourceChanged();}return false;}
 }
 static void stopLinked(String token){
  if(pending!=null)pending.cancelLinked(token);
  BackgroundVoiceService service=activeService;if(service!=null&&linkedTo(token))service.stopSession();
 }
 private static final StudioVoiceLink.Owner OWNER=new StudioVoiceLink.Owner();
 private static final StudioVoiceLink.Playback PLAYBACK=new StudioVoiceLink.Playback();
 // Registration, delivery and release are main-thread only. Audio publishes
 // the meter atomically and coalesces notifications using the existing Handler.
 private static Runnable poseListener;
 static void registerPoseListener(Runnable listener){poseListener=listener;}
 static void unregisterPoseListener(Runnable listener){if(poseListener==listener)poseListener=null;}
 private static void notifyPose(){if(poseListener!=null)poseListener.run();}
 static boolean linked(){return busy&&!PLAYBACK.token().isEmpty();}
 static boolean linkedTo(String token){return busy&&token!=null&&!token.isEmpty()&&token.equals(PLAYBACK.token());}
 static float playedMouth(){float value=PLAYBACK.read(PLAYBACK.token(),SystemClock.elapsedRealtime());return Float.isFinite(value)?value:0;}
 static float playedMouthFor(String token){return busy?PLAYBACK.read(token,SystemClock.elapsedRealtime()):Float.NaN;}
 private static void clearLink(){if(PLAYBACK.clear())notifyPose();}
 private final java.util.concurrent.atomic.AtomicBoolean meterPosted=new java.util.concurrent.atomic.AtomicBoolean();
 private void meter(String token,float value){
  if(!PLAYBACK.update(token,value,SystemClock.elapsedRealtime()))return;
  if(meterPosted.compareAndSet(false,true))main.post(()->{meterPosted.set(false);if(OWNER.owns(this)&&!destroyed)notifyPose();});
 }
 static volatile String status="ยังไม่ได้เริ่มเสียงเบื้องหลัง";
 private static final String CHANNEL="sbr_background_voice";
 private static final int NOTIFICATION=23;
 private final Handler main=new Handler(Looper.getMainLooper());
 private volatile boolean destroyed=false;
 private LiveVoiceEngine.LiveSession session;
 private Thread worker;
 private NotificationManager manager;
 @Override public IBinder onBind(Intent i){return null;}
 private Notification notification(String text){
  PendingIntent stop=PendingIntent.getService(this,23,new Intent(this,BackgroundVoiceService.class).setAction("STOP").setData(android.net.Uri.parse("sbr-voice:"+requestId)).putExtra("voice_request",requestId),PendingIntent.FLAG_IMMUTABLE);
  PendingIntent open=PendingIntent.getActivity(this,24,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
  return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("SBR · เสียง AI").setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"หยุดเสียง AI",stop).build()).build();
 }
 private void report(String text){
  if(!OWNER.owns(this))return;status=text;
  main.post(()->{if(OWNER.owns(this)&&!destroyed&&manager!=null&&session!=null)try{manager.notify(NOTIFICATION,notification(text));}catch(SecurityException ignored){}});
 }
 private void stopSession(){
  if(session!=null){session.requestStop();report("กำลังหยุด · รอ AI คืนทรัพยากร");}
  else{if(pending!=null){pending.cancel();return;}releaseOwner();stopSelf();}
 }
 @Override public int onStartCommand(Intent intent,int flags,int startId){
  if(intent==null||"STOP".equals(intent.getAction())){
   String expected=intent==null?null:intent.getStringExtra("voice_request");
   if(expected==null||expected.equals(requestId)||(pending!=null&&pending.matches(expected)))stopSession();
   else if(session==null&&pending==null&&!OWNER.owns(this))stopSelf();
   return START_NOT_STICKY;
  }
  if(session!=null)return START_NOT_STICKY;
  StudioVoiceLink.PendingStart request=pending;
  if(request==null||!request.matches(intent.getStringExtra("voice_request"))){if(!OWNER.owns(this)&&pending==null)stopSelf();return START_NOT_STICKY;}
  if(!OWNER.acquire(this)){stopSelf();return START_NOT_STICKY;}
  pending=null;requestId=request.id;activeService=this;busy=true;
  try{
   if(!"START".equals(intent.getAction()))throw new IllegalArgumentException("คำสั่งไม่ถูกต้อง");
   if(AvatarService.localEditorOccupied()||AvatarService.streamActive||AvatarService.streamFinalizing)throw new IllegalStateException("หยุด Creator หรือ Recording Studio ก่อน");
   if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)throw new SecurityException("ไม่ได้รับสิทธิ์ไมค์");
   manager=getSystemService(NotificationManager.class);
   if(manager==null||!manager.areNotificationsEnabled())throw new SecurityException("ต้องเปิดการแจ้งเตือน");
   manager.createNotificationChannel(new NotificationChannel(CHANNEL,"เสียง AI เบื้องหลัง",NotificationManager.IMPORTANCE_LOW));
   NotificationChannel channel=manager.getNotificationChannel(CHANNEL);
   if(channel==null||channel.getImportance()==NotificationManager.IMPORTANCE_NONE)throw new SecurityException("เปิดช่องแจ้งเตือนเสียง AI ก่อน");
   startForeground(NOTIFICATION,notification("กำลังเตรียมโมเดล · กดหยุดได้"),ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE|ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
   if(request.cancelled()||SbrApplication.recoveryBlocked()){status="หยุดเสียง AI ก่อนเปิดไมค์";releaseOwner();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return START_NOT_STICKY;}
   File pack=StreamVoice.resolve(getFilesDir(),intent.getStringExtra("pack"));
   String token=intent.getStringExtra("avatar_token");final String link=token==null?"":token;
   if(!link.isEmpty()&&!link.matches("[0-9a-f-]{36}"))throw new IllegalArgumentException("เซสชันตัวละครไม่ถูกต้อง");
   final boolean presentationLink=intent.getBooleanExtra("presentation_link",false);
   if(!StudioVoiceLink.voiceModeAllowed(AvatarService.presentationInUse(),presentationLink,presentationLink&&AvatarService.presentationVoiceLinkValid(link)))throw new IllegalStateException("เซสชันเสียงไม่ตรงกับ Studio ปัจจุบัน");
   clearLink();PLAYBACK.begin(link);if(!link.isEmpty())notifyPose();
   boolean share=intent.getBooleanExtra("share_capture",false);
   if(share)LiveVoiceEngine.requireShareCapture(this);
   LiveVoiceEngine engine=new LiveVoiceEngine(this,()->!destroyed&&!AvatarService.streamActive&&!AvatarService.streamFinalizing&&(link.isEmpty()||StudioVoiceLink.matches(link,AvatarService.overlayVoiceToken,AvatarService.running,AvatarService.faceSession)),this::report,()->{},link.isEmpty()?null:value->{if(OWNER.owns(this)&&!destroyed)meter(link,value);});
   session=engine.new LiveSession(pack,Math.max(-12,Math.min(12,intent.getIntExtra("pitch",0))),VoiceMath.profile(intent.getIntExtra("profile",0)),share);
   LiveVoiceEngine.LiveSession local=session;
   worker=new Thread(()->{
    try{
     if(!link.isEmpty()){
      report("รอกล้องและตัวละครพร้อม · ยังไม่เปิดไมค์");
      long deadline=SystemClock.elapsedRealtime()+30000;
      while(!destroyed&&!local.cancelled&&SystemClock.elapsedRealtime()<deadline){
       if(AvatarService.linkedVoiceReady(link))break;
       // A different overlay token means the requested avatar was retired.
       String active=AvatarService.overlayVoiceToken;if(!StudioVoiceLink.waitForLinkedAvatar(link,active,presentationLink))break;
       Thread.sleep(100);
      }
      if(destroyed||local.cancelled)return;
      if(!AvatarService.linkedVoiceReady(link)){report("ตัวละครหรือกล้องไม่พร้อม · ยังไม่ได้เปิดไมค์");return;}
     }
     report(share?"กำลังโหลดโมเดลเสียง · อนุญาตให้จับเสียง · ให้ผู้รับยืนยันผล":"กำลังโหลดโมเดลเสียง · ฟังส่วนตัว · ใช้ต่อเนื่องจนกดหยุด");
     if(local.active())local.run();
    }catch(InterruptedException e){Thread.currentThread().interrupt();report("หยุดการเตรียมเสียง AI");}
    catch(Exception|LinkageError|OutOfMemoryError e){report("หยุดเสียง AI · เตรียมระบบไม่สำเร็จ");}
    finally{local.finishTiming();main.post(this::complete);}
   },"SBR-BackgroundVoice");
   worker.start();
  }catch(Exception|LinkageError|OutOfMemoryError e){status=e instanceof OutOfMemoryError?"เริ่มเสียงเบื้องหลังไม่ได้ · RAM ไม่พอ":"เริ่มเสียงเบื้องหลังไม่ได้: "+e.getMessage();session=null;worker=null;releaseOwner();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
  return START_NOT_STICKY;
 }
 private void releaseOwner(){
  if(OWNER.release(this)){if(activeService==this)activeService=null;try{clearLink();}finally{busy=pending!=null;HubQueueService.resourceChanged();}}
 }
 private void complete(){
  session=null;worker=null;releaseOwner();
  if(!destroyed){stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
 }
 @Override public void onTaskRemoved(Intent rootIntent){stopSession();super.onTaskRemoved(rootIntent);}
 @Override public void onDestroy(){destroyed=true;if(OWNER.owns(this)){clearLink();if(session!=null)session.requestStop();else releaseOwner();}stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}
