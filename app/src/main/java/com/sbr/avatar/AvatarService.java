package com.sbr.avatar;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.Toast;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.lifecycle.LifecycleService;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker;
import java.util.Locale;
import java.util.concurrent.*;

public class AvatarService extends LifecycleService {
    // Main-thread-only reservation of an Activity-owned native host. The service
    // owns the single live renderer and camera, not the Activity preview.
    static final class PresentationTarget {
        final String token=java.util.UUID.randomUUID().toString(),model;
        final android.widget.FrameLayout host;
        final java.util.function.Consumer<String> status;
        final Runnable started;
        boolean cancelled,claimed,failed;
        AvatarService owner;
        PresentationTarget(String model,android.widget.FrameLayout host,java.util.function.Consumer<String> status,Runnable started){this.model=model;this.host=host;this.status=status;this.started=started;}
    }
    private static volatile PresentationTarget presentationReservation;
    private PresentationTarget presentation;
    static boolean presentationInUse(){return presentationReservation!=null;}
    // Reservation is published before the service is started; readers on the
    // Hub worker must not treat the unclaimed host as an idle Studio.
    private static final StudioVoiceLink.Owner CAMERA_OWNER=new StudioVoiceLink.Owner();
    static boolean cameraRetiring(){return !running&&CAMERA_OWNER.occupied();}
    private static final StudioVoiceLink.EditorOwners EDITORS=new StudioVoiceLink.EditorOwners();
    static boolean liveOccupied(){return StudioVoiceLink.studioOccupied(presentationInUse(),running,streamFinalizing)||CAMERA_OWNER.occupied();}
    static boolean localEditorOccupied(){return EDITORS.occupied();}
    static boolean studioOccupied(){return liveOccupied()||localEditorOccupied();}
    // Called on the main thread. Preserve the existing offline editor entry
    // rule; an existing editor may hand off to its child while Hub waits.
    static boolean enterEditor(Object editor){
        if(liveOccupied()||BackgroundVoiceService.busy||(!EDITORS.occupied()&&HubQueueService.running))return false;
        boolean first=!EDITORS.occupied();
        if(!EDITORS.enter(editor))return false;
        if(first&&(HubQueueService.running||liveOccupied()||BackgroundVoiceService.busy)){leaveEditor(editor);return false;}
        return true;
    }
    static boolean editorActive(Object editor){return EDITORS.owns(editor);}
    static void leaveEditor(Object editor){if(EDITORS.release(editor)&&!EDITORS.occupied())HubQueueService.resourceChanged();}
    static boolean presentationVoiceLinkValid(String token){return presentationReservation!=null&&presentationReservation.claimed&&!presentationReservation.cancelled&&StudioVoiceLink.matches(token,overlayVoiceToken,running,faceSession)&&presentationReservation.token.equals(token);}
    static boolean requestPresentation(Context context,PresentationTarget target){
        if(target==null||studioOccupied()||BackgroundVoiceService.busy)return false;
        presentationReservation=target;
        try{context.startForegroundService(new Intent(context,AvatarService.class).setAction("START_PRESENTATION").putExtra("presentation_token",target.token));return true;}
        catch(Exception e){presentationReservation=null;HubQueueService.resourceChanged();return false;}
    }
    static void endPresentation(Context context,PresentationTarget target){
        if(target==null||target!=presentationReservation)return;
        target.cancelled=true;
        if(target.token.equals(overlayVoiceToken)){overlayVoiceToken="";faceSession=false;}
        if(target.owner!=null){target.owner.stopPresentationNow();return;}
        presentationReservation=null;
        context.stopService(new Intent(context,AvatarService.class));HubQueueService.resourceChanged();
    }
    private void stopPresentationNow(){
        PresentationTarget target=presentation;
        if(target==null)return;
        overlayVoiceToken="";faceSession=false;
        BackgroundVoiceService.stopLinked(target.token);
        main.removeCallbacks(watchdog);main.removeCallbacks(demoLoop);main.removeCallbacks(monitor);
        stopCamera();removeOverlay();stopSelf();
    }
    private static void rejectPendingPresentation(String token,String message){
        PresentationTarget target=presentationReservation;
        if(target!=null&&!target.claimed&&StudioVoiceLink.presentationStop(token,target.token)){
            presentationReservation=null;target.cancelled=true;HubQueueService.resourceChanged();target.status.accept(message);
        }
    }
    private void presentationStatus(String message){if(presentation!=null&&!presentation.cancelled) presentation.status.accept(message);}
    private StreamOutput stream;private boolean streamMode=false,streamMic=false;static volatile boolean streamActive=false,streamFinalizing=false;static volatile String streamStatus="ยังไม่ได้เริ่ม";
    private WindowManager wm; private WindowManager.LayoutParams params; private WebView web;
    private ProcessCameraProvider provider; private FaceLandmarker tracker; private UpperTracking upper; private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper()); private boolean ready=false; private volatile boolean dead=false; private volatile int generation=0;
    private volatile long lastFrame=0;
    private volatile boolean cameraBound=false;
    private volatile int thermal=0;
    private PowerManager power;
    private PowerManager.OnThermalStatusChangedListener thermalListener;
    private volatile boolean adaptive=false;private boolean adaptiveMesh=false;private final PerformanceBudget meshBudget=new PerformanceBudget();
    private final PerformanceBudget budget=new PerformanceBudget();private volatile int thermalLevel=0;private int lastRenderCap=-1,lastMeshPressure=-1;private long lastTimingTicket=Long.MIN_VALUE;private WebView telemetryWeb;private long lastRenderCount=-1,lastRenderSample=0;private boolean metricsBusy=false;private boolean pageFinished=false;private long rendererStarted=0;private int rendererRetries=0;
    static volatile float renderFps=-1f;static volatile int renderCap=0, appPssMb=0, thermalState=0;
    private boolean demoMode=false;private volatile boolean hidden=false;
    private volatile float headGain=1f,eyeGain=1f;
    private volatile long calibrationRequest=0;
    private volatile int calibrationEpoch=0;
    static volatile String calibrationStatus="";
    static volatile boolean overlayHidden=false,overlayLocked=false;
    static volatile boolean faceSession=false;
    static volatile String overlayVoiceToken="";
    static boolean linkedVoiceReady(String token){return StudioVoiceLink.matches(token,overlayVoiceToken,running,faceSession)&&actualFps>0;}
    private String notificationBody(){if(streamMode&&streamFinalizing)return streamStatus;if(streamMode)return "บันทึกภาพและตัวละครในเครื่อง"+(streamMic?" · เปิดไมโครโฟน":" · ปิดไมโครโฟน");return demoMode?"โหมดจำลอง · ไม่เปิดกล้อง":"จับใบหน้าในเครื่อง"+(hidden?" · ซ่อนตัวละคร (กล้องยังเปิด)":"");}
    private void updateNotification(){getSystemService(NotificationManager.class).notify(11,notification(notificationBody()));}
    private void toggleVisibility(){if(web==null||!ready){Toast.makeText(this,"รอโมเดลพร้อมก่อน",Toast.LENGTH_SHORT).show();return;}hidden=!hidden;overlayHidden=hidden;gestureEpoch++;geometryEpoch++;lastRenderCount=-1;lastRenderSample=0;renderFps=hidden?0:-1;actualFps=0;poseVisibilityEpoch++;sentPose.clear();
        web.evaluateJavascript("if(window.sbrSetPaused)window.sbrSetPaused("+hidden+");else window.sbrPaused="+hidden+";",null);
        if(hidden){params.flags|=WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;updateWindow();web.setVisibility(View.GONE);web.onPause();}else{if(!locked)params.flags&=~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;updateWindow();web.onResume();web.setVisibility(View.VISIBLE);if(lastFacePose!=null)dispatchFacePose();refreshBounds(true);}
        updateNotification();
    }
    private float passThroughAlpha(){
        if(android.os.Build.VERSION.SDK_INT>=31)try{return Math.min(.8f,getSystemService(android.hardware.input.InputManager.class).getMaximumObscuringOpacityForTouch());}catch(Exception ignored){}
        return .8f;
    }
    private void toggleLock(){if(web==null||params==null)return;locked=!locked;overlayLocked=locked;gestureEpoch++;
        if(locked||hidden)params.flags|=WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;else params.flags&=~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        params.alpha=locked?passThroughAlpha():1f;
        try{wm.updateViewLayout(web,params);getSharedPreferences("avatar",MODE_PRIVATE).edit().putBoolean("locked",locked).apply();updateNotification();}catch(Exception e){fail(generation,"เปลี่ยนการล็อกไม่ได้");}
    }

    private boolean jsBusy=false;private int poseVisibilityEpoch=0;private final TrackingContinuity.WirePose sentPose=new TrackingContinuity.WirePose();
    private float[] pendingPose=null;private boolean trackingHeld=false;private volatile boolean stayAtPose=true;
    static volatile float actualFps=0f, inferenceMs=0f;
    static volatile boolean heatLimited=false;
    private final Object deliveryLock=new Object();
    private final TrackingContinuity.PendingPose deliveryPose=new TrackingContinuity.PendingPose(); private String deliveryStatus; private int deliveryGeneration; private boolean deliveryPosted=false,deliveryHeld=false;
    private final Runnable deliver=new Runnable(){public void run(){
        float[] p;String msg;int token;boolean held;
        synchronized(deliveryLock){p=deliveryPose.take();msg=deliveryStatus;token=deliveryGeneration;held=deliveryHeld;deliveryPosted=false;}
        if(!dead&&token==generation&&p!=null){status=msg;trackingHeld=held;poseOwned(p);}
    }};
    private void publish(int token,float[] p,String msg,boolean held){
        synchronized(deliveryLock){if(dead||token!=generation)return;deliveryPose.replace(p);deliveryHeld=held;deliveryStatus=msg;deliveryGeneration=token;if(!deliveryPosted){deliveryPosted=true;main.post(deliver);}}
    }
    private float[] lastFacePose;
    private final Runnable voicePoseListener=()->{
        if(!dead&&running&&ready&&!hidden&&!streamMode&&faceSession&&lastFacePose!=null)dispatchFacePose();
    };
    @Override public void onCreate(){super.onCreate();BackgroundVoiceService.registerPoseListener(voicePoseListener);power=getSystemService(PowerManager.class);if(power!=null){thermalListener=t->thermal=t;try{thermal=power.getCurrentThermalStatus();power.addThermalStatusListener(thermalListener);}catch(Exception ignored){}}}

    private volatile int interval=45; private volatile float lipGain=2f; static volatile float mouthOutput=0f;
    private int percent=30, corner=0; private boolean locked=false;private boolean dockBottom=false;private double visibleBottom=1,smartAspect=0;private int geometryEpoch=0,gestureEpoch=0;private Point overlayViewport;private int overlayRotation=-1;
    private ImageAnalysis analysis;
    static volatile String status="หยุดแล้ว";
    static volatile boolean running=false;
    static volatile String[] liveExpressionIds=new String[0];
    static volatile String liveExpressionSession="";
    private void clearLiveExpressions(){liveExpressionIds=new String[0];liveExpressionSession="";}
    static volatile String activeModel="";
    static volatile float[] latestPose=null;
    private static class TrackingState { DiagnosticLog.Timeline timing;boolean firstInference=true,firstFace=true; final float[] smooth=new float[UpperTrackingMath.POSE_SIZE],sample=new float[UpperTrackingMath.POSE_SIZE]; final Matrix rotationMatrix=new Matrix(); final TrackingContinuity.CameraFrames frames=new TrackingContinuity.CameraFrames(); boolean first=true,wasHeld=false; long last=0,lastResult=0,filterAt=0; float cost=0,fps=0; final float[] neutral=new float[5]; final NeutralCalibration calibration=new NeutralCalibration(); final TrackingFreshness faceChannels=new TrackingFreshness(13); int epoch=-1; long request=0; }
    private void loadLiveExpressions(){
        clearLiveExpressions();final WebView target=web;
        if(target==null||!IkiRuntimeRenderer.attached(target))return;
        final String token=java.util.UUID.randomUUID().toString();
        target.evaluateJavascript("window.sbrListExpressions?window.sbrListExpressions():[]",value->{
            if(dead||!running||!ready||target!=web)return;
            try{
                org.json.JSONArray arr=new org.json.JSONArray(value);
                java.util.ArrayList<String> ids=new java.util.ArrayList<>();
                for(int i=0;i<Math.min(32,arr.length());i++){
                    String id=arr.getString(i);if(!id.isEmpty()&&id.length()<=128&&!ids.contains(id))ids.add(id);
                }
                liveExpressionIds=ids.toArray(new String[0]);liveExpressionSession=token;
            }catch(Exception e){clearLiveExpressions();}
        });
    }
    private void setLiveExpressionMix(Intent intent){
        if(dead||!running||!ready||hidden||web==null||streamFinalizing||liveExpressionSession.isEmpty()||!liveExpressionSession.equals(intent.getStringExtra("expression_session"))){
            Toast.makeText(this,"เซสชันสีหน้าไม่พร้อม · เปิดตัวเลือกใหม่",Toast.LENGTH_SHORT).show();return;
        }
        String[] ids=intent.getStringArrayExtra("expression_ids");int strength=intent.getIntExtra("expression_strength",100);
        if(ids==null||ids.length>4||strength<0||strength>100)return;
        try{
            org.json.JSONArray payload=new org.json.JSONArray();java.util.HashSet<String> seen=new java.util.HashSet<>();
            for(String id:ids){
                if(!java.util.Arrays.asList(liveExpressionIds).contains(id)||!seen.add(id))return;
                org.json.JSONObject item=new org.json.JSONObject();item.put("id",id);item.put("weight",strength/100.0);payload.put(item);
            }
            final WebView target=web;final String session=liveExpressionSession;
            target.evaluateJavascript("window.sbrSetExpressionMix?window.sbrSetExpressionMix("+payload.toString()+"):false",value->{
                if(target==web&&session.equals(liveExpressionSession)&&!dead)Toast.makeText(this,"true".equals(value)?"ปรับสีหน้าแล้ว":"โมเดลไม่รับสีหน้าที่เลือก",Toast.LENGTH_SHORT).show();
            });
        }catch(Exception e){Toast.makeText(this,"ส่งสีหน้าไม่สำเร็จ",Toast.LENGTH_SHORT).show();}
    }
    private void rendererReady(){
        if(dead||!running||ready)return;ready=true;diagSessionStart=SystemClock.uptimeMillis();diagSample=0;diagTicket=-1;diagWindow=new DiagnosticStore.RuntimeWindow();lastPssSample=0;if(streamMode){if(stream!=null)stream.enable();streamStatus=stream==null?"กำลังบันทึก":stream.description();}else if(presentation!=null)presentationStatus(null);else refreshBounds(true);lastRenderCount=-1;lastRenderSample=0;lastRenderCap=-1;loadLiveExpressions();
        if(demoMode){status="โหมดจำลอง";main.removeCallbacks(demoLoop);main.post(demoLoop);}
        else{status="กำลังเปิดกล้อง";lastFrame=SystemClock.uptimeMillis();main.removeCallbacks(watchdog);main.postDelayed(watchdog,2000);startCamera();}
    }
    private void rendererFailure(int code){
        if(dead||!running)return;
        if(streamMode){fail(generation,"Stream Renderer ขัดข้อง · หยุดการบันทึก");return;}
        if(presentation!=null){fail(generation,"Renderer ตัวละครขัดข้อง · เปิดฉากใหม่");return;}
        if(RendererGate.retry(code,rendererRetries)){
            rendererRetries++;status="กู้คืน Renderer · พักกล้อง";
            main.removeCallbacks(watchdog);main.removeCallbacks(demoLoop);stopCamera();lastFrame=0;actualFps=0;renderFps=-1;hidden=false;overlayHidden=false;lastRenderCap=-1;
            try{savePosition();makeOverlay(percent,corner,locked);}catch(Exception e){fail(generation,"กู้คืน Renderer ไม่สำเร็จ");}
        }else fail(generation,code==-3?"WebGL ขัดข้องซ้ำ · หยุดกล้องแล้ว":"Renderer เปิดโมเดลไม่สำเร็จ · หยุดกล้องแล้ว");
    }
    private long diagSample=0,diagSessionStart=0,diagTicket=-1,lastPssSample=0;
    private DiagnosticStore.RuntimeWindow diagWindow=new DiagnosticStore.RuntimeWindow();
    private void finishDiagnostics(){
        DiagnosticLog d=DiagnosticLog.get(this);
        d.runtimeSummary(diagTicket,diagWindow,SystemClock.uptimeMillis(),android.os.Process.getElapsedCpuTime(),streamMode);
        diagWindow=new DiagnosticStore.RuntimeWindow();diagTicket=-1;diagSample=0;
    }
    private final Runnable monitor=new Runnable(){public void run(){
        if(dead||!running)return;long now=SystemClock.uptimeMillis();
        if(!ready&&RendererGate.expired(rendererStarted,now)){fail(generation,"หมดเวลาโหลดโมเดล · ยังไม่เปิดกล้อง");return;}
        if(!streamMode&&web!=null&&params!=null)reconcileOverlayViewport();
        refreshAdaptiveSettings();
        thermalState=thermal;thermalLevel=budget.update(thermal,adaptive&&!streamMode);int meshLevel=meshBudget.update(thermal,adaptiveMesh&&!streamMode);heatLimited=thermalLevel>0||meshLevel>0;
        // Android owns thermal protection. Only opt-in adaptive runtime budgets use thermal status.
        if(streamMode&&stream!=null){if(ready)streamStatus=stream.description()+"\n"+(stream.measuredFps()>0?String.format(Locale.US,"Output %.1f FPS (วัดจากการส่งเฟรม)",stream.measuredFps()):"Output: กำลังวัด FPS")+" · RAM "+appPssMb+" MB (PSS แอปหลัก) · Thermal "+thermal+(heatLimited?" · ลดภาระ Renderer":"");}
        int wanted=streamMode?PerformanceBudget.streamRender(false,30):PerformanceBudget.sharedRender(ModelDisplay.fps(AvatarService.this,activeModel,true),thermalLevel,adaptive,BackgroundVoiceService.busy);renderCap=wanted;
        if(web!=null&&pageFinished&&!hidden){
            WebView target=web;
            DiagnosticLog timingLog=DiagnosticLog.get(AvatarService.this);
            final long timingTicket=ready&&timingLog.performance()?timingLog.ticket():-1;
            if(ready&&lastRenderCap!=wanted){lastRenderCap=wanted;target.evaluateJavascript("window.sbrRenderCap="+wanted+";window.sbrFpsTarget="+wanted+";",null);}
            if(ready){
                if(telemetryWeb!=target){telemetryWeb=target;lastMeshPressure=-1;lastTimingTicket=Long.MIN_VALUE;}
                int pressure=PerformanceBudget.meshPressure(adaptiveMesh&&!streamMode,meshLevel,!streamMode&&BackgroundVoiceService.busy);
                if(lastMeshPressure!=pressure||lastTimingTicket!=timingTicket){lastMeshPressure=pressure;lastTimingTicket=timingTicket;target.evaluateJavascript("if(window.sbrSetMeshPressure)window.sbrSetMeshPressure("+pressure+");if(window.sbrSetTiming)window.sbrSetTiming("+(timingTicket>=0)+","+timingTicket+");",null);}
            }
            if(!metricsBusy){metricsBusy=true;target.evaluateJavascript(timingTicket>=0?RendererGate.TIMING_PROBE:RendererGate.READY_PROBE,value->{
                if(target!=web||dead||!running)return;metricsBusy=false;
                int n;org.json.JSONArray timing=null;
                if(timingTicket>=0){try{org.json.JSONArray result=new org.json.JSONArray(value);n=result.getInt(0);timing=result.optJSONArray(1);}catch(Exception invalid){return;}}
                else n=RendererGate.parse(value);
                long sample=SystemClock.uptimeMillis();
                if(n==-2||n==-3){rendererFailure(n);return;}
                if(!ready&&RendererGate.ready(n)){rendererReady();return;}
                if(!ready)return;
                if(n==0){renderFps=-1;return;}
                if(n<0){rendererFailure(-2);return;}
                renderFps=lastRenderCount<0||n<lastRenderCount||lastRenderSample==0?-1:(n-lastRenderCount)*1000f/Math.max(1,sample-lastRenderSample);
                lastRenderCount=n;lastRenderSample=sample;
                if(timing!=null&&!hidden)timingLog.framePacing(timingTicket,timing,streamMode,presentation!=null);
            });}
        }
        if(ready&&(lastPssSample==0||now-lastPssSample>=6000)){appPssMb=(int)(Debug.getPss()/1024);lastPssSample=now;}
        if(ready){
            DiagnosticLog d=DiagnosticLog.get(AvatarService.this);long ticket=d.performance()?d.ticket():-1;
            if(ticket!=diagTicket){diagTicket=ticket;diagWindow=new DiagnosticStore.RuntimeWindow();}
            if(ticket>=0){
                int state=(streamMode?1:0)|(faceSession?2:0)|(hidden?4:0)|(BackgroundVoiceService.busy?8:0)|(trackingHeld?16:0);
                long cpu=android.os.Process.getElapsedCpuTime();
                String reason=diagWindow.observe(now,cpu,state,renderCap,appPssMb,thermal,hidden?-1:renderFps,hidden||!faceSession?-1:actualFps);
                if(reason!=null){
                    d.runtime(ticket,reason,streamMode,faceSession,hidden,BackgroundVoiceService.busy,renderFps,actualFps,inferenceMs,renderCap,appPssMb,thermal,streamMode&&stream!=null?stream.measuredFps():-1,(float)diagWindow.cpu(now,cpu),trackingHeld,now-diagSessionStart,diagWindow.peakPss,diagWindow.peakThermal);
                }
            }
        }
        main.postDelayed(this,ready?2000:250);
    }};
    private final Runnable watchdog=new Runnable(){public void run(){if(dead)return;if(lastFrame>0 && SystemClock.uptimeMillis()-lastFrame>(cameraBound?10000:30000)){fail(generation,cameraBound?"กล้องไม่ส่งภาพ · เปิดใหม่จาก Studio":"เปิดกล้องไม่สำเร็จ · ลองใหม่");return;}main.postDelayed(this,2000);}};
    private final Runnable demoLoop=new Runnable(){public void run(){if(dead)return;if(hidden){main.postDelayed(this,250);return;}double t=SystemClock.uptimeMillis()/1000.0,b=t%4<.15?1:0;pose(new float[]{(float)Math.sin(t)*18,0,(float)Math.sin(t*.7)*5,(float)b,(float)b,(float)((Math.sin(t*8)+1)*.3),.35f,(float)Math.sin(t*.8)*.6f,(float)Math.sin(t*.4)*.35f,.2f,.2f,(float)((Math.sin(t*3)+1)*.2),.1f,0,(float)Math.sin(t)*35,45,-(float)Math.sin(t)*35,-45,.3f,.3f});main.postDelayed(this,50);}};
    @Override public int onStartCommand(Intent intent,int flags,int id){super.onStartCommand(intent,flags,id);if(SbrApplication.recoveryBlocked()){if(intent!=null)rejectPendingPresentation(intent.getStringExtra("presentation_token"),"ระบบอยู่ในโหมดกู้คืน");if(presentation!=null)stopPresentationNow();else stopSelf();return START_NOT_STICKY;}if(intent==null||"STOP".equals(intent.getAction())){if(presentation!=null){stopPresentationNow();}else if(streamMode&&stream!=null)finishStream();else if(!streamFinalizing){PresentationTarget pending=presentationReservation;if(pending!=null&&!pending.claimed)rejectPendingPresentation(pending.token,"หยุดก่อนเริ่มตัวละคร");BackgroundVoiceService.stopLinked(overlayVoiceToken);overlayVoiceToken="";stopSelf();}return START_NOT_STICKY;}String action=intent.getAction();
        if(localEditorOccupied()&&!running&&!streamFinalizing){rejectPendingPresentation(intent.getStringExtra("presentation_token"),"ปิด Creator ก่อนเริ่มไลฟ์");stopSelf();return START_NOT_STICKY;}
        if(CAMERA_OWNER.occupied()&&(!CAMERA_OWNER.owns(this)||!running)){rejectPendingPresentation(intent.getStringExtra("presentation_token"),"รอคืนกล้องเดิม");if(!streamFinalizing)stopSelf();return START_NOT_STICKY;}
        if("STOP_PRESENTATION".equals(action)){
            PresentationTarget target=presentation;
            if(target!=null&&StudioVoiceLink.presentationStop(intent.getStringExtra("presentation_token"),target.token))stopPresentationNow();
            else if(!running&&!streamFinalizing&&presentationReservation==null)stopSelf();
            return START_NOT_STICKY;
        }
        if("START_PRESENTATION".equals(action)){
            PresentationTarget target=presentationReservation;
            if(target!=null&&StudioVoiceLink.presentationClaim(intent.getStringExtra("presentation_token"),target.token,target.cancelled,running,streamFinalizing))startPresentation(target);
            else if(!running&&!streamFinalizing&&target==null)stopSelf();
            return START_NOT_STICKY;
        }
        // Never let overlay controls/restart reparent a presentation renderer.
        if(presentationReservation!=null){
            if(presentation!=null&&running&&ready&&!presentation.cancelled){
                if("SET_EXPRESSION_MIX".equals(action))setLiveExpressionMix(intent);
                else if("CALIBRATE".equals(action)&&faceSession){calibrationStatus="มองตรง ปิดปากตามธรรมชาติ";calibrationRequest=SystemClock.uptimeMillis();}
                else if("RESET_CALIBRATION".equals(action)){calibrationEpoch++;calibrationRequest=0;calibrationStatus="คืนค่าการปรับเทียบแล้ว";}
            }
            return START_NOT_STICKY;
        }
        if("START_STREAM".equals(action)){if(BackgroundVoiceService.busy){streamStatus="หยุดเสียง AI เบื้องหลังก่อนบันทึก";if(!running&&!streamFinalizing)stopSelf();return START_NOT_STICKY;}if(!running&&!streamFinalizing)startStream(intent);return START_NOT_STICKY;}
        if("SET_EXPRESSION_MIX".equals(action)){if(!running){if(!streamFinalizing)stopSelf();return START_NOT_STICKY;}setLiveExpressionMix(intent);return START_NOT_STICKY;}
        if(streamMode){if("CALIBRATE".equals(action)&&running&&faceSession&&ready){calibrationStatus="มองตรง ปิดปากตามธรรมชาติ และอยู่นิ่งประมาณ 1 วินาที";calibrationRequest=SystemClock.uptimeMillis();}return START_NOT_STICKY;}
        if("TOGGLE_LOCK".equals(action)||"TOGGLE_VISIBILITY".equals(action)||"CALIBRATE".equals(action)||"RESET_CALIBRATION".equals(action)||"UPDATE_VIEW".equals(action)||"DOCK_BOTTOM".equals(action)||"RESET_POSITION".equals(action)||"CENTER_POSITION".equals(action)){
            if(!running||web==null){stopSelf();return START_NOT_STICKY;}
            if("TOGGLE_LOCK".equals(action))toggleLock();
            else if("TOGGLE_VISIBILITY".equals(action))toggleVisibility();
            else if("UPDATE_VIEW".equals(action)){if(ready){ModelDisplay.apply(this,web,activeModel,true);refreshBounds(true);}}
            else if("DOCK_BOTTOM".equals(action)){dockBottom=true;alignBottom();savePosition();refreshBounds(false);}
            else if("RESET_POSITION".equals(action)){resetPosition();}
            else if("CENTER_POSITION".equals(action)){dockBottom=false;reconcileOverlayViewport();Point sc=layoutScreen();params.x=OverlayGeometry.maxX(sc.x,params.width)/2;params.y=Math.max(0,(sc.y-params.height)/2);updateWindow();savePosition();}
            else if("RESET_CALIBRATION".equals(action)){calibrationEpoch++;calibrationRequest=0;calibrationStatus="คืนค่าการปรับเทียบแล้ว";}
            else if(faceSession&&ready){calibrationStatus="มองตรง ปิดปากตามธรรมชาติ และอยู่นิ่งประมาณ 1 วินาที";calibrationRequest=SystemClock.uptimeMillis();}
            return START_NOT_STICKY;
        }
        activeModel=getSharedPreferences("avatar",MODE_PRIVATE).getString("model","");
        if(!ModelLibrary.iki(activeModel)||!ModelLibrary.ids(this).contains(activeModel)){status="เลือกโมเดล SBR Mesh V3 ก่อน";stopSelf();return START_NOT_STICKY;}
        boolean demo=intent.getBooleanExtra("demo",false);demoMode=demo;hidden=false;overlayHidden=false;locked=intent.getBooleanExtra("locked",false);overlayLocked=locked;faceSession=!demo;calibrationRequest=0;calibrationEpoch++;calibrationStatus="";
        try{
            int type=demo?(Build.VERSION.SDK_INT>=34?ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE:0):ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
            startForeground(11,notification(notificationBody()),type);
        }catch(Exception e){status="เริ่มบริการกล้องไม่ได้";stopSelf();return START_NOT_STICKY;}
        String requestedToken=intent.getStringExtra("overlay_voice_token");overlayVoiceToken=demo?"":(requestedToken!=null&&requestedToken.matches("[0-9a-f-]{36}")?requestedToken:java.util.UUID.randomUUID().toString());
        running=true;diagSample=0;DiagnosticLog.get(this).event(DiagnosticLog.Event.OVERLAY_START,DiagnosticLog.Outcome.START);rendererRetries=0;latestPose=null;
        main.removeCallbacks(demoLoop);main.removeCallbacks(watchdog);main.removeCallbacks(monitor);stopCamera();lastFrame=0;lastRenderCap=-1;lastRenderCount=-1;lastRenderSample=0;renderFps=-1;metricsBusy=false;actualFps=0;inferenceMs=0;heatLimited=false;readAdaptiveSettings();
        percent=intent.getIntExtra("size",30);corner=intent.getIntExtra("corner",0);locked=intent.getBooleanExtra("locked",false);
        interval=intent.getIntExtra("interval",45);lipGain=LipTracking.clamp(intent.getFloatExtra("lipGain",2f),.5f,4f);headGain=getSharedPreferences("avatar",MODE_PRIVATE).getInt("head",100)/100f;eyeGain=getSharedPreferences("avatar",MODE_PRIVATE).getInt("eye",100)/100f;status="กำลังโหลดโมเดล";
        try{makeOverlay(percent,corner,locked);}catch(Exception e){status="เปิดหน้าต่างลอยไม่ได้";Toast.makeText(this,"เปิดหน้าต่างลอยไม่ได้: "+e.getMessage(),Toast.LENGTH_LONG).show();stopSelf();return START_NOT_STICKY;}
        main.post(monitor);return START_NOT_STICKY;
    }
    private void startPresentation(PresentationTarget target){
        presentation=target;target.claimed=true;target.owner=this;activeModel=target.model;demoMode=false;hidden=false;overlayHidden=false;locked=true;overlayLocked=true;faceSession=true;
        try{
            if(checkSelfPermission(android.Manifest.permission.CAMERA)!=android.content.pm.PackageManager.PERMISSION_GRANTED)throw new SecurityException("Camera permission");
            if(!ModelLibrary.iki(activeModel)||!ModelLibrary.ids(this).contains(activeModel)||!target.host.isAttachedToWindow()||target.host.getWidth()<2||target.host.getHeight()<2)throw new IllegalStateException("Presentation host unavailable");
            startForeground(11,notification("จับใบหน้าในฉากนำเสนอ · หยุดได้จากการแจ้งเตือน"),ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
            overlayVoiceToken=target.token;running=true;diagSample=0;DiagnosticLog.get(this).event(DiagnosticLog.Event.OVERLAY_START,DiagnosticLog.Outcome.START);
            wm=getSystemService(WindowManager.class);overlayRotation=wm.getDefaultDisplay().getRotation();
            android.content.SharedPreferences p=getSharedPreferences("avatar",MODE_PRIVATE);
            interval=new int[]{100,67,45,33,22,16}[StreamGeometry.clamp(p.getInt("trackingQualityRC9",3),0,5)];lipGain=LipTracking.clamp(p.getInt("lipSensitivity",200)/100f,.5f,4f);
            headGain=p.getInt("head",100)/100f;eyeGain=p.getInt("eye",100)/100f;calibrationRequest=0;calibrationEpoch++;calibrationStatus="";latestPose=null;readAdaptiveSettings();
            status="กำลังโหลดตัวละครนำเสนอ";ready=false;pageFinished=false;rendererStarted=SystemClock.uptimeMillis();
            web=RendererHost.create(target.host.getContext());
            web.setWebViewClient(new RendererResourceGuard.Client(){
                @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){return true;}
                @Override public void onPageFinished(WebView view,String url){if(view==web)pageFinished=true;}
                @Override public boolean onRenderProcessGone(WebView view,RenderProcessGoneDetail detail){if(view==web)fail(generation,"Renderer ตัวละครหยุดทำงาน");return true;}
            });
            target.host.addView(web,0,new android.widget.FrameLayout.LayoutParams(-1,-1));
            ModelLibrary.load(this,web,activeModel,p.getBoolean("physics",true),true);
            main.post(monitor);if(!target.cancelled)target.started.run();
        }catch(Exception|LinkageError|OutOfMemoryError e){fail(generation,"เปิดตัวละครนำเสนอหรือกล้องไม่ได้");}
    }
    private Notification notification(String body){NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel("avatar","Floating Avatar",NotificationManager.IMPORTANCE_LOW));PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,AvatarService.class).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE);PendingIntent lock=PendingIntent.getService(this,2,new Intent(this,AvatarService.class).setAction("TOGGLE_LOCK"),PendingIntent.FLAG_IMMUTABLE);PendingIntent hide=PendingIntent.getService(this,3,new Intent(this,AvatarService.class).setAction("TOGGLE_VISIBILITY"),PendingIntent.FLAG_IMMUTABLE);if(presentation!=null){
        Intent scopedStop=new Intent(this,AvatarService.class).setAction("STOP_PRESENTATION").setData(android.net.Uri.parse("sbr-presentation:"+presentation.token)).putExtra("presentation_token",presentation.token);
        PendingIntent end=PendingIntent.getService(this,4,scopedStop,PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,"avatar").setSmallIcon(android.R.drawable.presence_video_online).setContentTitle("SBR Presentation Live").setContentText(body).setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"หยุดตัวละคร / กล้อง",end).build()).build();
        }if(streamMode)return new Notification.Builder(this,"avatar").setSmallIcon(android.R.drawable.presence_video_online).setContentTitle("SBR Stream Lab").setContentText(body).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"หยุด / บันทึกไฟล์",stop).build()).build();return new Notification.Builder(this,"avatar").setSmallIcon(android.R.drawable.presence_video_online).setContentTitle("SBR Avatar Studio").setContentText(body).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(android.R.drawable.ic_lock_lock,locked?"ปลดล็อก":"ล็อก",lock).build()).addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_view,hidden?"แสดง":"ซ่อน",hide).build()).addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"หยุด / ปิดกล้อง",stop).build()).build();}
    private void startStream(Intent intent){
        streamMode=true;streamActive=true;streamStatus="กำลังเตรียม GPU และโมเดล";demoMode=intent.getBooleanExtra("demo",false);faceSession=!demoMode;hidden=false;overlayHidden=false;overlayLocked=false;
        activeModel=intent.getStringExtra("model");
        try{
            if(!ModelLibrary.iki(activeModel)||!ModelLibrary.ids(this).contains(activeModel))throw new java.io.IOException("เลือกโมเดล SBR Mesh V3 ก่อน");
            final int audioMode=intent.getIntExtra("streamAudioMode",0);if(audioMode<0||audioMode>2)throw new IllegalArgumentException("โหมดเสียงไม่ถูกต้อง");final java.io.File voicePack=audioMode==2?StreamVoice.resolve(getFilesDir(),intent.getStringExtra("streamVoicePack")):null;
            streamMic=audioMode!=0;if(streamMic&&checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED)throw new SecurityException("ไม่ได้รับสิทธิ์ไมค์");
            int type=ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION|(demoMode?0:ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)|(streamMic?ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE:0);
            startForeground(11,notification(notificationBody()),type);running=true;diagSample=0;DiagnosticLog.get(this).event(DiagnosticLog.Event.STREAM_START,DiagnosticLog.Outcome.START);rendererStarted=SystemClock.uptimeMillis();status="กำลังโหลดโมเดล Stream";
            wm=getSystemService(WindowManager.class);Point sc=screenSize();final int profile=intent.getIntExtra("streamQuality",0),frame=StreamGeometry.clamp(intent.getIntExtra("streamFrame",1),0,3),key=StreamGeometry.clamp(intent.getIntExtra("streamKey",0),0,2);
            final StreamOutput.Config cfg=StreamOutput.choose(sc.x,sc.y,profile,intent.getIntExtra("streamAspect",0));
            java.io.File dir=new java.io.File(getFilesDir(),"streams");if(!dir.isDirectory()&&!dir.mkdirs())throw new IllegalStateException("สร้างโฟลเดอร์ไม่ได้");
            java.io.File out=new java.io.File(dir,"SBR-"+System.currentTimeMillis()+".mp4");
            Intent permission=Build.VERSION.SDK_INT>=33?intent.getParcelableExtra("projectionData",Intent.class):intent.getParcelableExtra("projectionData");
            if(permission==null)throw new IllegalStateException("ไม่มีสิทธิ์จับภาพ");
            interval=StreamGeometry.clamp(intent.getIntExtra("interval",45),33,67);lipGain=LipTracking.clamp(intent.getFloatExtra("lipGain",2f),.5f,4f);headGain=getSharedPreferences("avatar",MODE_PRIVATE).getInt("head",100)/100f;eyeGain=getSharedPreferences("avatar",MODE_PRIVATE).getInt("eye",100)/100f;calibrationEpoch++;calibrationRequest=0;calibrationStatus="";readAdaptiveSettings();latestPose=null;
            stream=new StreamOutput(this,cfg,sc.x,sc.y,getResources().getDisplayMetrics().densityDpi,intent.getIntExtra("streamCorner",0),intent.getIntExtra("streamSize",20),frame,key,intent.getIntExtra("streamX",-1),intent.getIntExtra("streamY",-1),streamMic,intent.getIntExtra("streamMicGain",100),intent.getBooleanExtra("streamNoise",true),voicePack,intent.getIntExtra("streamVoicePitch",0),out,new StreamOutput.Listener(){
                @Override public void prepared(Presentation display){
                    if(dead||!running)return;
                    try{
                        web=RendererHost.create(display.getContext());web.setBackgroundColor(StreamOutput.keyColor(key));ready=false;pageFinished=false;rendererStarted=SystemClock.uptimeMillis();
                        web.setWebViewClient(new RendererResourceGuard.Client(){
                            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest req){return true;}
                            @Override public void onPageFinished(WebView v,String url){if(v==web)pageFinished=true;}
                            @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail d){if(v==web)fail(generation,"Stream Renderer หยุดทำงาน");return true;}
                        });
                        android.widget.FrameLayout host=new android.widget.FrameLayout(display.getContext());host.setBackgroundColor(StreamOutput.keyColor(key));host.addView(web,new android.widget.FrameLayout.LayoutParams(-1,-1));display.setContentView(host);display.show();
                        ModelLibrary.loadStream(AvatarService.this,web,activeModel,frame,false);
                    }catch(Exception e){fail(generation,"เปิดโมเดลบนจอเสมือนไม่ได้: "+e.getMessage());}
                }
                @Override public void failed(String reason){if(!dead&&running)fail(generation,reason);}
                @Override public void processing(String stage){if(streamFinalizing){streamStatus=stage;if(!dead){try{startForeground(11,notification(notificationBody()),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);}catch(Exception ignored){updateNotification();}}}}
                @Override public void finished(java.io.File file,String audioStatus){DiagnosticLog.get(AvatarService.this).event(DiagnosticLog.Event.STREAM_FINISH,file==null?DiagnosticLog.Outcome.ERROR:DiagnosticLog.Outcome.OK);stream=null;streamActive=false;streamFinalizing=false;if(file!=null){getSharedPreferences("avatar",MODE_PRIVATE).edit().putString("lastStreamFile",file.getName()).apply();streamStatus="บันทึก MP4 สำเร็จ · "+audioStatus+" · ส่งออกได้";}else if(!streamStatus.startsWith("ผิดพลาด"))streamStatus="ไม่มีไฟล์วิดีโอที่สมบูรณ์";HubQueueService.resourceChanged();if(!dead)stopSelf();}
            });
            stream.start(intent.getIntExtra("projectionResult",0),permission);main.post(monitor);
        }catch(Exception e){streamStatus="ผิดพลาด: "+e.getMessage();status=streamStatus;stopSelf();}
    }
    private void makeOverlay(int percent,int corner,boolean locked){removeOverlay();wm=getSystemService(WindowManager.class);Point screen=screenSize();overlayViewport=new Point(screen);overlayRotation=wm.getDefaultDisplay().getRotation();gestureEpoch++;visibleBottom=1;smartAspect=0;int[] dims=OverlayGeometry.size(screen.x,screen.y,percent,0);int width=dims[0],height=dims[1];
        int fl=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;if(locked)fl|=WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        params=new WindowManager.LayoutParams(width,height,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,fl,PixelFormat.TRANSLUCENT);params.gravity=Gravity.TOP|Gravity.LEFT;if(Build.VERSION.SDK_INT>=30)params.setFitInsetsTypes(0);params.x=(corner==1||corner==3)?0:OverlayGeometry.maxX(screen.x,width);dockBottom=corner<2;params.y=dockBottom?OverlayGeometry.bottomY(screen.y,height,1,dragHandle()):0;params.alpha=locked?passThroughAlpha():1f;
        params.preferredRefreshRate=ModelDisplay.fps(this,activeModel,true);
        restorePosition(screen);
        web=RendererHost.create(this);ready=false;pageFinished=false;rendererStarted=SystemClock.uptimeMillis();web.setWebViewClient(new RendererResourceGuard.Client(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest request){return true;}
            @Override public void onPageFinished(WebView v,String url){if(v==web){pageFinished=true;lastRenderCap=-1;}}
            @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail d){if(v==web){removeOverlay();fail(generation,"ระบบแสดงตัวละครหยุดทำงาน · เปิดใหม่จาก Studio");}return true;}});android.content.SharedPreferences p=getSharedPreferences("avatar",MODE_PRIVATE);
        try{ModelLibrary.load(this,web,activeModel,p.getBoolean("physics",true),true);}catch(Exception e){throw new IllegalStateException("โหลดโมเดลไม่ได้",e);}
        web.setOnTouchListener(new View.OnTouchListener(){
            float x,y;int ox,oy;boolean moved=false,multi=false;float zoom=100;int viewX,viewY,viewFrame,touchEpoch=-1;long lastZoom=0;
            final ScaleGestureDetector pinch=new ScaleGestureDetector(AvatarService.this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                @Override public boolean onScaleBegin(ScaleGestureDetector d){multi=true;return ready&&touchEpoch==gestureEpoch&&!locked&&!hidden;}
                @Override public boolean onScale(ScaleGestureDetector d){if(touchEpoch!=gestureEpoch||locked||hidden)return false;zoom=Math.max(50,Math.min(350,zoom*d.getScaleFactor()));long now=SystemClock.uptimeMillis();if(now-lastZoom>=32){lastZoom=now;applyZoom();}return true;}
            });
            void applyZoom(){if(web!=null&&ready&&touchEpoch==gestureEpoch&&!locked&&!hidden)web.evaluateJavascript("if(window.sbrSetView)window.sbrSetView("+Math.round(zoom)+","+viewX+","+viewY+",'"+ModelDisplay.FRAMES[viewFrame]+"');",null);}
            public boolean onTouch(View v,MotionEvent e){
                int action=e.getActionMasked();if(locked||hidden||v!=web)return true;if(action==MotionEvent.ACTION_DOWN){reconcileOverlayViewport();touchEpoch=gestureEpoch;x=e.getRawX();y=e.getRawY();ox=params.x;oy=params.y;moved=false;multi=false;String k=ModelDisplay.key(activeModel,true);zoom=ModelDisplay.get(AvatarService.this,k+"zoom",100,50,350);viewX=ModelDisplay.get(AvatarService.this,k+"x",0,-100,100);viewY=ModelDisplay.get(AvatarService.this,k+"y",0,-100,100);viewFrame=ModelDisplay.get(AvatarService.this,k+"frame",1,0,3);}
                if(touchEpoch!=gestureEpoch)return true;
                if(e.getPointerCount()>1)multi=true;pinch.onTouchEvent(e);
                if(action==MotionEvent.ACTION_MOVE&&!multi){int dx=Math.round(e.getRawX()-x),dy=Math.round(e.getRawY()-y);if(Math.abs(dx)+Math.abs(dy)>4)moved=true;if(moved){dockBottom=false;Point sc=layoutScreen();params.x=OverlayGeometry.clamp(ox+dx,0,OverlayGeometry.maxX(sc.x,params.width));params.y=OverlayGeometry.clamp(oy+dy,0,OverlayGeometry.maxY(sc.y,params.height,dragHandle()));updateWindow();}}
                if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                    if(multi&&ready){applyZoom();getSharedPreferences("avatar",MODE_PRIVATE).edit().putInt(ModelDisplay.key(activeModel,true)+"zoom",Math.round(zoom)).apply();refreshBounds(false);}
                    else if(moved){Point sc=layoutScreen();int bottom=OverlayGeometry.bottomY(sc.y,params.height,visibleBottom,dragHandle());if(Math.abs(params.y-bottom)<=dragHandle()/4){dockBottom=true;alignBottom();}}
                    savePosition();
                }return true;
            }
        });
        wm.addView(web,params);
    }
    private int dragHandle(){return Math.max(1,Math.round(64*getResources().getDisplayMetrics().density));}
    private Point screenSize(){
        if(Build.VERSION.SDK_INT>=30){Rect r=wm.getMaximumWindowMetrics().getBounds();return new Point(r.width(),r.height());}
        Point p=new Point();wm.getDefaultDisplay().getRealSize(p);return p;
    }
    private Point layoutScreen(){return overlayViewport!=null?overlayViewport:screenSize();}
    private String positionKey(Point sc){return "overlay93:"+activeModel+":"+(sc.x>sc.y?"land:":"port:");}
    private void restorePosition(Point sc){
        android.content.SharedPreferences p=getSharedPreferences("avatar",MODE_PRIVATE);String k=positionKey(sc);
        if(p.contains(k+"x")&&p.contains(k+"y")){
            params.x=OverlayGeometry.restore(p.getFloat(k+"x",0),OverlayGeometry.maxX(sc.x,params.width));dockBottom=p.getBoolean(k+"dock",corner<2);
            params.y=dockBottom?OverlayGeometry.bottomY(sc.y,params.height,visibleBottom,dragHandle()):OverlayGeometry.restore(p.getFloat(k+"y",0),OverlayGeometry.maxY(sc.y,params.height,dragHandle()));
        }else if(p.contains("posX")&&p.contains("posY")){
            params.x=OverlayGeometry.restore(p.getFloat("posX",0),OverlayGeometry.maxX(sc.x,params.width));float legacy=OverlayGeometry.unit(p.getFloat("posY",1));dockBottom=legacy>=.92f;
            params.y=dockBottom?OverlayGeometry.bottomY(sc.y,params.height,visibleBottom,dragHandle()):OverlayGeometry.restore(legacy,Math.max(0,sc.y-params.height));
        }
    }
    private void savePosition(){
        if(params==null||wm==null||streamMode)return;Point sc=layoutScreen();String k=positionKey(sc);
        getSharedPreferences("avatar",MODE_PRIVATE).edit().putFloat(k+"x",OverlayGeometry.fraction(params.x,OverlayGeometry.maxX(sc.x,params.width))).putFloat(k+"y",OverlayGeometry.fraction(params.y,OverlayGeometry.maxY(sc.y,params.height,dragHandle()))).putBoolean(k+"dock",dockBottom).apply();
    }
    private void updateWindow(){if(web!=null&&params!=null)try{wm.updateViewLayout(web,params);}catch(Exception ignored){}}
    private void alignBottom(){if(params==null||wm==null)return;Point sc=layoutScreen();params.y=OverlayGeometry.bottomY(sc.y,params.height,visibleBottom,dragHandle());updateWindow();}
    private void resetPosition(){
        if(params==null)return;reconcileOverlayViewport();Point sc=layoutScreen();params.x=(corner==1||corner==3)?0:OverlayGeometry.maxX(sc.x,params.width);dockBottom=corner<2;params.y=dockBottom?OverlayGeometry.bottomY(sc.y,params.height,visibleBottom,dragHandle()):0;updateWindow();savePosition();
    }
    // Read the already-known neutral model geometry only on load/view change. Never read the framebuffer here.
    private void refreshBounds(boolean resize){
        if(web==null||!ready||hidden)return;final WebView target=web;final int epoch=++geometryEpoch;
        main.postDelayed(()->readBounds(target,epoch,resize,0),120);
    }
    private void readBounds(WebView target,int epoch,boolean resize,int attempt){
        if(dead||target!=web||epoch!=geometryEpoch||!ready||hidden)return;
        target.evaluateJavascript("typeof window.sbrOverlayBounds==='function'?window.sbrOverlayBounds():null",value->{
            if(dead||target!=web||epoch!=geometryEpoch||!ready||hidden)return;
            try{
                if(value==null||value.equals("null")){if(dockBottom){alignBottom();savePosition();}return;}
                org.json.JSONArray data=new org.json.JSONArray(value);double aspect=data.getDouble(0),bottom=data.getDouble(1);if(!Double.isFinite(bottom))return;visibleBottom=Math.max(.45,Math.min(1,bottom));
                if(resize&&getSharedPreferences("avatar",MODE_PRIVATE).getBoolean("smartBounds",true)&&Double.isFinite(aspect)&&aspect>=.45&&aspect<=2.4){
                    Point sc=layoutScreen();int[] dims=OverlayGeometry.size(sc.x,sc.y,percent,aspect);smartAspect=aspect;
                    if(Math.abs(params.width-dims[0])>4||Math.abs(params.height-dims[1])>4){
                        float fx=OverlayGeometry.fraction(params.x,OverlayGeometry.maxX(sc.x,params.width)),fy=OverlayGeometry.fraction(params.y,OverlayGeometry.maxY(sc.y,params.height,dragHandle()));
                        params.width=dims[0];params.height=dims[1];params.x=OverlayGeometry.restore(fx,OverlayGeometry.maxX(sc.x,params.width));params.y=OverlayGeometry.restore(fy,OverlayGeometry.maxY(sc.y,params.height,dragHandle()));
                        if(dockBottom)params.y=OverlayGeometry.bottomY(sc.y,params.height,visibleBottom,dragHandle());updateWindow();
                        main.postDelayed(()->readBounds(target,epoch,false,0),300);return;
                    }
                }
                if(dockBottom)alignBottom();savePosition();
            }catch(Exception ignored){if(dockBottom)alignBottom();}
        });
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration c){
        super.onConfigurationChanged(c);if(dead||web==null||streamMode)return;
        if(presentation!=null){int rotation=wm.getDefaultDisplay().getRotation();if(rotation!=overlayRotation){overlayRotation=rotation;calibrationEpoch++;calibrationRequest=0;if(analysis!=null)analysis.setTargetRotation(rotation);}return;}
        reconcileOverlayViewport();
    }
    private void reconcileOverlayViewport(){
        if(dead||streamMode||web==null||params==null||wm==null)return;
        Point sc=screenSize(),old=layoutScreen();int rotation=wm.getDefaultDisplay().getRotation();
        boolean changed=sc.x!=old.x||sc.y!=old.y,rotated=rotation!=overlayRotation;
        if(!changed&&!rotated)return;
        geometryEpoch++;gestureEpoch++;
        if(rotated){overlayRotation=rotation;calibrationEpoch++;calibrationRequest=0;calibrationStatus="หมุนหน้าจอแล้ว · ปรับเทียบใหม่ได้";if(analysis!=null)analysis.setTargetRotation(rotation);}
        if(changed){
            // Save against the viewport that actually produced these coordinates.
            savePosition();
            float fx=OverlayGeometry.fraction(params.x,OverlayGeometry.maxX(old.x,params.width)),fy=OverlayGeometry.fraction(params.y,OverlayGeometry.maxY(old.y,params.height,dragHandle()));
            int[] dims=OverlayGeometry.size(sc.x,sc.y,percent,smartAspect);
            overlayViewport=new Point(sc);params.width=dims[0];params.height=dims[1];
            int[] xy=OverlayGeometry.reflow(sc.x,sc.y,params.width,params.height,dragHandle(),fx,fy,dockBottom,visibleBottom);
            params.x=xy[0];params.y=xy[1];
            // A saved orientation wins; otherwise carry the relative position forward.
            android.content.SharedPreferences p=getSharedPreferences("avatar",MODE_PRIVATE);String k=positionKey(sc);
            if(!positionKey(old).equals(k)&&p.contains(k+"x")&&p.contains(k+"y"))restorePosition(sc);
            updateWindow();savePosition();
        }
        refreshBounds(false);
    }
    private void pose(float[] p){if(!dead)poseOwned(p.clone());}
    // Camera delivery owns its snapshot exclusively; never mutate it
    // for voice, so a meter event can compose from the same raw face pose.
    private void poseOwned(float[] next){
        if(dead)return;lastFacePose=next;dispatchFacePose();
    }
    private void dispatchFacePose(){
        if(dead||lastFacePose==null)return;
        float level=streamMode?Float.NaN:BackgroundVoiceService.playedMouthFor(overlayVoiceToken);
        float[] next=StudioVoiceLink.composeMouth(lastFacePose,level);
        mouthOutput=next.length>5?next[5]:0;latestPose=next;pendingPose=next;flushPose();
    }
    private void flushPose(){
        if(dead||hidden||!ready||web==null||jsBusy||pendingPose==null)return;
        float[] p=pendingPose;pendingPose=null;WebView target=web;
        if(!sentPose.changed(p,trackingHeld))return;
        final int visibility=poseVisibilityEpoch;
        jsBusy=true;
        try{target.evaluateJavascript(sentPose.script(),result->{
            if(target!=web||dead||!running)return;
            jsBusy=false;
            // An old completion must not certify a packet for a new
            // visibility epoch. Resume already queued the latest pose.
            if(visibility!=poseVisibilityEpoch||hidden){sentPose.clear();flushPose();return;}
            if(!"true".equals(result)){sentPose.clear();rendererFailure("-3".equals(result)?-3:-2);return;}
            flushPose();
        });}catch(Exception e){jsBusy=false;sentPose.clear();fail(generation,"แสดงตัวละครไม่สำเร็จ");}
    }
    private DiagnosticLog.Timeline cameraTiming;
    private DiagnosticLog.MemoryTrack cameraMemory;
    private void startCamera(){
        if(!CAMERA_OWNER.owns(this)&&!CAMERA_OWNER.acquire(this)){fail(generation,"รอคืนระบบจับใบหน้าเดิม");return;}
        final int token=++generation;
        final DiagnosticLog log=DiagnosticLog.get(this);
        final DiagnosticLog.Timeline timing=log.timeline(false);cameraTiming=timing;
        if(cameraMemory==null)cameraMemory=log.trackMemory(DiagnosticLog.MemoryScope.CAMERA);
        final DiagnosticLog.MemoryTrack memory=cameraMemory;
        boolean iki=ModelLibrary.iki(activeModel);
        boolean legacy=ModelLibrary.DEFAULT.equals(activeModel)||ModelLibrary.VIOLET.equals(activeModel)||ModelLibrary.BLUE.equals(activeModel);
        android.content.SharedPreferences tracking=getSharedPreferences("avatar",MODE_PRIVATE);
        boolean arms=legacy&&tracking.getBoolean(ModelDisplay.key(activeModel,true)+"arms",false);
        final boolean handOn=(iki||arms)&&tracking.getBoolean("hands",false);
        // On Iki, existing body inference can support wrist association
        // when explicitly enabled. Do not activate an extra model by default.
        final boolean bodyOn=(iki||arms)&&tracking.getBoolean("body",false);
        executor.execute(()->{
            if(dead||token!=generation)return;
            FaceLandmarker local=null;UpperTracking extra=null;
            if(memory!=null)memory.mark(DiagnosticStore.MemoryPhase.BEFORE);
            try{
                local=FaceLandmarker.createFromOptions(this,FaceLandmarker.FaceLandmarkerOptions.builder().setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build()).setRunningMode(RunningMode.VIDEO).setOutputFaceBlendshapes(true).setNumFaces(1).build());
                extra=new UpperTracking(this,bodyOn,handOn);
                if(timing!=null)timing.mark(DiagnosticStore.Milestone.CAMERA_MODEL_READY,DiagnosticLog.Outcome.SAMPLE);
                if(memory!=null)memory.mark(DiagnosticStore.MemoryPhase.READY);
                if(dead||token!=generation){closeTracking(local,extra);return;}
                final FaceLandmarker f=local;final UpperTracking u=extra;
                main.post(()->{if(dead||token!=generation){closeTracking(f,u);return;}tracker=f;upper=u;bindCamera(token,executor,f,u,timing);});
            }catch(Exception|LinkageError|OutOfMemoryError e){closeTracking(local,extra);main.post(()->fail(token,"โหลดระบบจับใบหน้าไม่ได้"));}
        });
    }
    private void bindCamera(int token,ExecutorService worker,FaceLandmarker local,UpperTracking extra,DiagnosticLog.Timeline timing){var future=ProcessCameraProvider.getInstance(this);future.addListener(()->{if(dead||token!=generation)return;try{provider=future.get();ImageAnalysis a=new ImageAnalysis.Builder().setTargetRotation(wm.getDefaultDisplay().getRotation()).setTargetResolution(getSharedPreferences("avatar",MODE_PRIVATE).getInt("performanceProfile",2)<=1?new android.util.Size(480,360):new android.util.Size(640,480)).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build();TrackingState st=new TrackingState();st.timing=timing;analysis=a;a.setAnalyzer(worker,img->analyze(img,local,token,st,extra));provider.unbindAll();provider.bindToLifecycle(this,CameraSelector.DEFAULT_FRONT_CAMERA,a);if(timing!=null)timing.mark(DiagnosticStore.Milestone.CAMERA_BOUND,DiagnosticLog.Outcome.SAMPLE);cameraBound=true;lastFrame=SystemClock.uptimeMillis();}catch(Exception e){fail(token,"เปิดกล้องหน้าไม่ได้");}},main::post);}
    // Reuse the active runtime monitor; no extra timer or service restart.
    // Preferences are local and cached. Reset recovery only on actual changes.
    private void refreshAdaptiveSettings(){
        android.content.SharedPreferences p=getSharedPreferences("avatar",MODE_PRIVATE);
        boolean fps=p.getBoolean(PerformanceBudget.ADAPTIVE_KEY,false),mesh=p.getBoolean("adaptiveMeshV3",false);
        if(adaptive!=fps){adaptive=fps;thermalLevel=budget.update(0,false);}
        if(adaptiveMesh!=mesh){adaptiveMesh=mesh;meshBudget.update(0,false);}
    }
    private void readAdaptiveSettings(){android.content.SharedPreferences p=getSharedPreferences("avatar",MODE_PRIVATE);adaptive=p.getBoolean(PerformanceBudget.ADAPTIVE_KEY,false);adaptiveMesh=p.getBoolean("adaptiveMeshV3",false);stayAtPose=p.getBoolean(TrackingContinuity.KEY,true);trackingHeld=false;budget.update(0,false);meshBudget.update(0,false);thermalLevel=0;}
    private static float limit(float n,float a,float b){return Math.max(a,Math.min(b,n));}
    private void analyze(ImageProxy img,FaceLandmarker local,int token,TrackingState st,UpperTracking extra){Bitmap raw=null,rot=null;MPImage input=null;boolean frameReleased=false;try{long now=SystemClock.uptimeMillis();if(dead||token!=generation)return;lastFrame=now;if(hidden||!st.frames.accept(img.getImageInfo().getTimestamp()))return;int level=thermalLevel;boolean voice=!streamMode&&BackgroundVoiceService.busy,adaptiveTracking=adaptive&&!streamMode;int effective=PerformanceBudget.sharedInterval(interval,level,st.cost,adaptiveTracking,voice);boolean hot=level>=1;if(now-st.last<effective)return;st.last=now;int rotation=img.getImageInfo().getRotationDegrees();raw=img.toBitmap();int w=raw.getWidth(),h=raw.getHeight();
        // RGBA ImageProxy.toBitmap copies pixels. Release CameraX ownership
        // before synchronous face, body and hand inference on the copied image.
        frameReleased=true;img.close();if(st.frames.geometryChanged(w,h,rotation)){extra.clearObservations();st.faceChannels.clear();st.filterAt=0;st.wasHeld=true;}if(rotation==0)rot=raw;else{st.rotationMatrix.setRotate(rotation);rot=Bitmap.createBitmap(raw,0,0,w,h,st.rotationMatrix,true);if(rot!=raw){raw.recycle();raw=null;}}input=new BitmapImageBuilder(rot).build();var r=local.detectForVideo(input,now);if(st.firstInference){st.firstInference=false;if(st.timing!=null)st.timing.mark(DiagnosticStore.Milestone.CAMERA_FIRST_INFERENCE,DiagnosticLog.Outcome.SAMPLE);}float[] q=st.sample;java.util.Arrays.fill(q,0f);float lipGap=Float.NaN;int faceEvidence=0;boolean found=false;if(!r.faceLandmarks().isEmpty()&&r.faceLandmarks().get(0).size()>308){var landmarks=r.faceLandmarks().get(0);var le=landmarks.get(33);var re=landmarks.get(263);var nose=landmarks.get(1);float iw=rot.getWidth(),ih=rot.getHeight();if(landmarks.size()>308){var u=landmarks.get(13);var d=landmarks.get(14);var ml=landmarks.get(78);var mr=landmarks.get(308);float gap=(float)Math.hypot((u.x()-d.x())*iw,(u.y()-d.y())*ih);float mouth=(float)Math.hypot((ml.x()-mr.x())*iw,(ml.y()-mr.y())*ih);if(Float.isFinite(gap)&&Float.isFinite(mouth)&&mouth>=8)lipGap=LipTracking.clamp(gap/mouth,0f,1f);}found=FacePoseMath.estimate(le.x()*iw,le.y()*ih,re.x()*iw,re.y()*ih,nose.x()*iw,nose.y()*ih,q);if(r.faceBlendshapes().isPresent()&&!r.faceBlendshapes().get().isEmpty()){for(var c:r.faceBlendshapes().get().get(0)){if(!Float.isFinite(c.score())||c.score()<0||c.score()>1)continue;switch(c.categoryName()){case "eyeBlinkLeft":if((faceEvidence&(1<<0))==0){faceEvidence|=1<<0;q[3]=c.score();}break;case "eyeBlinkRight":if((faceEvidence&(1<<1))==0){faceEvidence|=1<<1;q[4]=c.score();}break;case "jawOpen":if((faceEvidence&(1<<2))==0){faceEvidence|=1<<2;q[5]=c.score();}break;case "mouthSmileLeft":if((faceEvidence&(1<<3))==0){faceEvidence|=1<<3;q[6]+=c.score()*.5f;}break;case "mouthSmileRight":if((faceEvidence&(1<<4))==0){faceEvidence|=1<<4;q[6]+=c.score()*.5f;}break;
                    case "eyeLookInLeft":if((faceEvidence&(1<<5))==0){faceEvidence|=1<<5;q[7]+=c.score()*.5f;}break;case "eyeLookOutRight":if((faceEvidence&(1<<6))==0){faceEvidence|=1<<6;q[7]+=c.score()*.5f;}break;
                    case "eyeLookOutLeft":if((faceEvidence&(1<<7))==0){faceEvidence|=1<<7;q[7]-=c.score()*.5f;}break;case "eyeLookInRight":if((faceEvidence&(1<<8))==0){faceEvidence|=1<<8;q[7]-=c.score()*.5f;}break;
                    case "eyeLookDownLeft":if((faceEvidence&(1<<9))==0){faceEvidence|=1<<9;q[8]+=c.score()*.5f;}break;case "eyeLookDownRight":if((faceEvidence&(1<<10))==0){faceEvidence|=1<<10;q[8]+=c.score()*.5f;}break;
                    case "eyeLookUpLeft":if((faceEvidence&(1<<11))==0){faceEvidence|=1<<11;q[8]-=c.score()*.5f;}break;case "eyeLookUpRight":if((faceEvidence&(1<<12))==0){faceEvidence|=1<<12;q[8]-=c.score()*.5f;}break;
                    case "browInnerUp":if((faceEvidence&(1<<13))==0){faceEvidence|=1<<13;q[9]+=c.score()*.55f;q[10]+=c.score()*.55f;}break;
                    case "browOuterUpLeft":if((faceEvidence&(1<<14))==0){faceEvidence|=1<<14;q[9]+=c.score()*.45f;}break;
                    case "browOuterUpRight":if((faceEvidence&(1<<15))==0){faceEvidence|=1<<15;q[10]+=c.score()*.45f;}break;
                    case "browDownLeft":if((faceEvidence&(1<<16))==0){faceEvidence|=1<<16;q[9]-=c.score()*.65f;}break;
                    case "browDownRight":if((faceEvidence&(1<<17))==0){faceEvidence|=1<<17;q[10]-=c.score()*.65f;}break;
                    case "mouthPucker":if((faceEvidence&(1<<18))==0){faceEvidence|=1<<18;q[11]=c.score();}break;
                    case "mouthFunnel":if((faceEvidence&(1<<19))==0){faceEvidence|=1<<19;q[12]=c.score();}break;}}}}if(found)TrackingContinuity.markMissingFaceChannels(q,faceEvidence);if(found&&st.firstFace){st.firstFace=false;if(st.timing!=null)st.timing.mark(DiagnosticStore.Milestone.CAMERA_FIRST_FACE,DiagnosticLog.Outcome.SAMPLE);}boolean hold=TrackingContinuity.hold(stayAtPose,found);if(!hold)extra.update(input,now,rot.getWidth()/(float)rot.getHeight(),PerformanceBudget.allowUpper(adaptiveTracking,hot,voice),q);String warning=extra.warning();
        // Neutral pose is session-local, not stored as face data.
        if(st.epoch!=calibrationEpoch){st.epoch=calibrationEpoch;java.util.Arrays.fill(st.neutral,0);st.calibration.reset();st.request=0;}
        long request=calibrationRequest;
        if(request>0&&request!=st.request){st.request=request;st.calibration.reset();}
        if(request>0&&request==st.request){
            if(now-request>=4500){if(token==generation&&calibrationRequest==request){calibrationRequest=0;calibrationStatus="ปรับเทียบไม่สำเร็จ · มองตรง ปิดปาก และอยู่นิ่ง";}st.calibration.reset();}
            else if(st.calibration.sample(now,found,q,lipGap)){
                if(token==generation&&calibrationRequest==request&&st.epoch==calibrationEpoch){st.calibration.copyMean(st.neutral);calibrationRequest=0;calibrationStatus="ปรับเทียบสำเร็จ";}
            }
        }
        if(!found){java.util.Arrays.fill(q,0,13,0f);if(!hold)st.faceChannels.clear();}
        if(found){
            for(int j=0;j<3;j++)q[j]=limit((q[j]-st.neutral[j])*headGain,j==0?-30:-25,j==0?30:25);
            q[7]=limit(q[7]*eyeGain,-1,1);q[8]=limit(q[8]*eyeGain,-1,1);
            for(int i=3;i<=12;i++)if(Float.isFinite(q[i]))q[i]=FacePoseMath.finiteClamp(q[i],i>=7&&i<=10?-1:0,1);
            // Either a measured jaw or measured lip gap is sufficient for
            // the existing max-based opening map, but neither is not zero.
            q[5]=Float.isFinite(q[5])||Float.isFinite(lipGap)?LipTracking.open(q[5],lipGap,st.neutral[3],st.neutral[4],lipGain):Float.NaN;
            TrackingContinuity.retainFaceChannels(st.faceChannels,q,now);
        }
        long filterElapsed=TrackingContinuity.elapsed(st.filterAt,now,st.wasHeld);
        st.first=TrackingContinuity.update(st.smooth,q,st.first,hold,filterElapsed);
        st.filterAt=now;st.wasHeld=hold;
        long done=SystemClock.uptimeMillis();float cost=Math.max(1,done-now);st.cost=st.cost==0?cost:st.cost*.85f+cost*.15f;
        if(st.lastResult>0){float rate=1000f/Math.max(1,done-st.lastResult);st.fps=st.fps==0?rate:st.fps*.8f+rate*.2f;}st.lastResult=done;
        if(token==generation&&!dead){actualFps=st.fps;inferenceMs=st.cost;}
        publish(token,st.smooth,(found?"กำลังจับใบหน้า":hold?"ไม่พบใบหน้า · ค้างท่าล่าสุด":"ไม่พบใบหน้า · มองกล้องหน้า")+warning+(adaptiveTracking&&voice?" · ลดภาระขณะใช้เสียง AI":adaptiveTracking&&hot?" · ลดภาระเมื่อเครื่องร้อน":""),hold);}catch(Exception e){main.post(()->fail(token,"การจับใบหน้าขัดข้อง"));}finally{try{if(input!=null)input.close();}finally{try{if(rot!=null&&rot!=raw)rot.recycle();if(raw!=null)raw.recycle();}finally{if(!frameReleased)img.close();}}}}
    private void finishStream(){
        if(streamFinalizing)return;
        streamFinalizing=true;streamActive=false;running=false;faceSession=false;if(!streamStatus.startsWith("ผิดพลาด"))streamStatus="กำลังปิดกล้อง ไมค์ และบันทึกไฟล์";
        main.removeCallbacks(watchdog);main.removeCallbacks(demoLoop);main.removeCallbacks(monitor);stopCamera();removeOverlay();updateNotification();
        if(stream!=null)stream.close();else{streamFinalizing=false;HubQueueService.resourceChanged();stopSelf();}
    }
    private void fail(int token,String message){if(dead||token!=generation)return;if(presentation!=null){presentation.failed=true;presentationStatus(message);}BackgroundVoiceService.stopLinked(presentation!=null?presentation.token:overlayVoiceToken);overlayVoiceToken="";DiagnosticLog.get(this).event(DiagnosticLog.Event.SESSION_ERROR,DiagnosticLog.Outcome.ERROR);if(streamMode)streamStatus="ผิดพลาด: "+message;Toast.makeText(this,message,Toast.LENGTH_LONG).show();status=message;if(streamMode&&stream!=null){finishStream();return;}main.removeCallbacks(watchdog);main.removeCallbacks(demoLoop);main.removeCallbacks(monitor);stopCamera();removeOverlay();stopSelf();}
    private void stopCamera(){
        generation++;DiagnosticLog.Timeline timing=cameraTiming;cameraTiming=null;if(timing!=null)timing.mark(DiagnosticStore.Milestone.CAMERA_END,DiagnosticLog.Outcome.SAMPLE);cameraBound=false;trackingHeld=false;lastFacePose=null;main.removeCallbacks(deliver);synchronized(deliveryLock){deliveryPose.clear();deliveryPosted=false;}
        if(analysis!=null){ImageAnalysis oldAnalysis=analysis;analysis=null;try{oldAnalysis.clearAnalyzer();}catch(RuntimeException|LinkageError ignored){}}if(provider!=null){ProcessCameraProvider oldProvider=provider;provider=null;try{oldProvider.unbindAll();}catch(RuntimeException|LinkageError ignored){}}
        FaceLandmarker old=tracker;tracker=null;UpperTracking oldUpper=upper;upper=null;
        if(old!=null||oldUpper!=null)executor.execute(()->closeTracking(old,oldUpper));
    }
    private static void closeTracking(FaceLandmarker face,UpperTracking body){
        try{if(face!=null)face.close();}catch(RuntimeException|LinkageError ignored){}
        finally{try{if(body!=null)body.close();}catch(RuntimeException|LinkageError ignored){}}
    }
    private void retireCameraWorker(){
        // The last worker task follows initialization, analysis and native
        // closes. Its main-thread release follows any queued stale handoff.
        if(CAMERA_OWNER.owns(this)){
            final DiagnosticLog log=DiagnosticLog.get(this);final long ticket=log.performance()?log.ticket():-1,started=SystemClock.elapsedRealtime();
            final DiagnosticLog.MemoryTrack memory=cameraMemory;cameraMemory=null;
            executor.execute(()->{
                if(memory!=null)memory.mark(DiagnosticStore.MemoryPhase.AFTER);
                main.post(()->{if(CAMERA_OWNER.release(this)){try{log.job(ticket,DiagnosticLog.Event.CAMERA_WORKER_RETIRE,DiagnosticLog.Outcome.OK,started,0,0);}finally{HubQueueService.resourceChanged();}}});
            });
        }
        executor.shutdown();
    }
    private void removeOverlay(){finishDiagnostics();clearLiveExpressions();geometryEpoch++;gestureEpoch++;overlayViewport=null;overlayRotation=-1;ready=false;pageFinished=false;jsBusy=false;sentPose.clear();metricsBusy=false;pendingPose=null;if(web!=null){WebView old=web;web=null;if(streamMode||presentation!=null){android.view.ViewParent parent=old.getParent();if(parent instanceof ViewGroup)((ViewGroup)parent).removeView(old);}else{try{wm.removeView(old);}catch(Exception ignored){}}RendererHost.release(old);}}
    @Override public void onTaskRemoved(Intent rootIntent){if(presentation!=null)stopPresentationNow();super.onTaskRemoved(rootIntent);}
    @Override public void onDestroy(){BackgroundVoiceService.unregisterPoseListener(voicePoseListener);finishDiagnostics();telemetryWeb=null;DiagnosticLog.get(this).event(DiagnosticLog.Event.SESSION_STOP,DiagnosticLog.Outcome.OK);dead=true;BackgroundVoiceService.stopLinked(overlayVoiceToken);overlayVoiceToken="";running=false;if(streamMode){streamActive=false;if(stream!=null){streamFinalizing=true;stream.close();stream=null;}}faceSession=false;overlayHidden=false;overlayLocked=false;calibrationStatus="";latestPose=null;activeModel="";if(status.startsWith("กำลังจับใบหน้า")||status.equals("กำลังเปิดกล้อง")||status.startsWith("ไม่พบ")||status.equals("โหมดจำลอง"))status="หยุดแล้ว";main.removeCallbacks(demoLoop);main.removeCallbacks(watchdog);main.removeCallbacks(monitor);stopCamera();retireCameraWorker();if(power!=null&&thermalListener!=null)try{power.removeThermalStatusListener(thermalListener);}catch(Exception ignored){}actualFps=0;mouthOutput=0;inferenceMs=0;renderFps=-1;renderCap=0;heatLimited=false;removeOverlay();if(presentation!=null){PresentationTarget old=presentation;presentation=null;old.owner=null;if(presentationReservation==old)presentationReservation=null;BackgroundVoiceService.stopLinked(old.token);if(!old.cancelled&&!old.failed)old.status.accept("หยุดตัวละครแล้ว · กลับไปเปิดฉากใหม่");}stopForeground(STOP_FOREGROUND_REMOVE);HubQueueService.resourceChanged();super.onDestroy();}
}
