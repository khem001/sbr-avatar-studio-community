package com.sbr.avatar;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.io.*;
import java.util.concurrent.*;
import org.json.JSONObject;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.android.gms.tasks.Tasks;

/** Explicit user-started scoped foreground data-sync session. No auto restart. */
public final class HubQueueService extends Service {
 static volatile boolean running=false;
 private static volatile HubQueueService active;
 static volatile HubWakePolicy.Delivery delivery=HubWakePolicy.Delivery.OFF;
 static volatile boolean receivedFcm=false;
 static void signal(){HubQueueService service=active;if(service!=null){service.manualWake.compareAndSet(0,1);service.refreshHealth.set(true);service.wake();}}
 static void signalReceiptRecovery(){HubQueueService service=active;if(service!=null){service.manualWake.set(2);service.refreshHealth.set(true);service.wake();}}
 static void refreshConnection(){HubQueueService service=active;if(service!=null){service.refreshHealth.set(true);service.wake();}}
 static boolean pushSignal(){HubQueueService service=active;if(service!=null&&running&&!service.stopped){receivedFcm=true;service.wake();return true;}return false;}
 private final java.util.concurrent.atomic.AtomicBoolean refreshHealth=new java.util.concurrent.atomic.AtomicBoolean(false);
 private final java.util.concurrent.atomic.AtomicInteger manualWake=new java.util.concurrent.atomic.AtomicInteger(0);
 private JSONObject directHealth;
 private final HubRemoteDiagnostics remoteDiagnostics=new HubRemoteDiagnostics();
 private final HubDirectRecoveryGate directRecovery=new HubDirectRecoveryGate();
 private final LiveCreatorJournal journal=new LiveCreatorJournal();
 private static volatile LiveCreatorJournal visibleJournal=new LiveCreatorJournal();
 static LiveCreatorJournal.Snapshot monitorSnapshot(){return visibleJournal.snapshot();}
 static void clearMonitor(){visibleJournal.clear();clearRevision();}
 private static volatile LiveRevisionRef visibleRevision;
 static LiveRevisionRef monitorRevision(){return visibleRevision;}
 static void clearRevision(){visibleRevision=null;visibleReview=LiveCreatorReview.empty();}
 private static volatile LiveCreatorReview visibleReview=LiveCreatorReview.empty();
 static LiveCreatorReview monitorReview(){return visibleReview;}
 private void trackRevision(HubLocalCommands.Request request,JSONObject result){
  if(!LiveRevisionRef.writes(request.op)||!"ok".equals(result.optString("status")))return;
  JSONObject body=result.optJSONObject("result");if(body==null)return;
  java.util.List<String> layers=new java.util.ArrayList<>();org.json.JSONArray ops=request.args.optJSONArray("operations");
  if(ops!=null)for(int i=0;i<Math.min(16,ops.length());i++){JSONObject op=ops.optJSONObject(i);if(op!=null){layers.add(op.optString("layer_id"));layers.add(op.optString("new_id"));}}
  layers.add(request.args.optString("layer_id"));LiveRevisionRef ref=LiveRevisionRef.of(body.optString("project_id"),body.optLong("revision",0),request.op,layers);
  if(ref!=null&&permitted()&&credentials.creatorGranted()&&active==this){if(!visibleReview.matches(ref.project,ref.revision))visibleReview=LiveCreatorReview.empty();visibleRevision=ref;}
 }
 static volatile String status="Connect ปิดอยู่";
 private static final int NOTIFICATION=31;
 private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
 private final Handler main=new Handler(Looper.getMainLooper());
 private final HubWakePolicy.NetworkRecovery networkRecovery=new HubWakePolicy.NetworkRecovery();
 private ConnectivityManager connectivity;
 private ConnectivityManager.NetworkCallback networkCallback;
 private void observeNetwork(){
  try{
   connectivity=getSystemService(ConnectivityManager.class);if(connectivity==null)return;
   networkCallback=new ConnectivityManager.NetworkCallback(){
    @Override public void onCapabilitiesChanged(Network network,NetworkCapabilities capabilities){
     boolean ready=capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
     if(networkRecovery.changed(network,ready)&&active==HubQueueService.this&&running&&!stopped){
      diag(DiagnosticLog.Event.HUB_NETWORK_RECOVERED,DiagnosticLog.Outcome.OK);
      refreshHealth.set(true);wake();
     }
    }
    @Override public void onLost(Network network){networkRecovery.lost(network);}
   };
   connectivity.registerDefaultNetworkCallback(networkCallback);
  }catch(RuntimeException e){networkCallback=null;diag(DiagnosticLog.Event.HUB_NETWORK_MONITOR_ERROR,DiagnosticLog.Outcome.ERROR);}
 }
 private void stopObservingNetwork(){
  ConnectivityManager.NetworkCallback callback=networkCallback;networkCallback=null;
  if(connectivity!=null&&callback!=null)try{connectivity.unregisterNetworkCallback(callback);}catch(RuntimeException ignored){}
  connectivity=null;
 }
 private volatile boolean stopped=false;
 private boolean timedOut=false;
 private HubCredentials credentials;
 private final HubPreviewContract.Cache previewCache=new HubPreviewContract.Cache();
 private HubReplayCache replay;
 private boolean negotiated=false,pushSupported=false,creatorSupported=false;
 private String registeredScope="";
 private String installation="",registeredToken="";
 private int failures=0;
 private ScheduledFuture<?> scheduled;
 private boolean inFlight=false,wakePending=false;
 private long scheduleEpoch=0;
 @Override public IBinder onBind(Intent intent){return null;}
 private Notification notification(){
  NotificationManager nm=getSystemService(NotificationManager.class);
  nm.createNotificationChannel(new NotificationChannel("avatar-connect","SBR Connect",NotificationManager.IMPORTANCE_LOW));
  PendingIntent stop=PendingIntent.getService(this,31,new Intent(this,HubQueueService.class).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE);
  PendingIntent open=PendingIntent.getActivity(this,32,new Intent(this,HubConnectActivity.class),PendingIntent.FLAG_IMMUTABLE);
  return new Notification.Builder(this,"avatar-connect").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("SBR Connect").setContentText(status).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"หยุด Connect",stop).build()).build();
 }
 @Override public int onStartCommand(Intent intent,int flags,int id){
  if(intent==null||"STOP".equals(intent.getAction())){new HubCredentials(this).setTimedOut(false);HubReconnectNotice.clear(this);end("Connect ปิดอยู่");return START_NOT_STICKY;}
  if(!HubBootstrap.enabled()){end("Connect ยังไม่ได้ตั้งค่า");return START_NOT_STICKY;}
  if(running||stopped)return START_NOT_STICKY;
  credentials=new HubCredentials(this);replay=new HubReplayCache(new File(getNoBackupFilesDir(),"hub-mutation-receipts-v1"));status="กำลังตรวจสิทธิ์และ Hub";delivery=HubWakePolicy.Delivery.CHECKING;receivedFcm=false;
  try{startForeground(NOTIFICATION,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);}catch(Exception e){end("เริ่ม Connect ไม่สำเร็จ");return START_NOT_STICKY;}
  if(!credentials.readGranted()){end("ยังไม่ได้อนุญาตสิทธิ์อ่าน");return START_NOT_STICKY;}
  credentials.setTimedOut(false);HubReconnectNotice.clear(this);visibleJournal=journal;clearRevision();running=true;active=this;diag(DiagnosticLog.Event.HUB_SESSION,DiagnosticLog.Outcome.START);observeNetwork();wake();return START_NOT_STICKY;
 }
 private void diag(DiagnosticLog.Event event,DiagnosticLog.Outcome outcome){DiagnosticLog.get(this).event(event,outcome);}
 private boolean permitted(){return !stopped&&credentials!=null&&credentials.readGranted();}
 private boolean idle(){return !AvatarService.running&&!AvatarService.streamFinalizing&&!BackgroundVoiceService.busy;}
 private void update(String message){if(stopped)return;status=message;main.post(()->{if(!stopped)try{getSystemService(NotificationManager.class).notify(NOTIFICATION,notification());}catch(Exception ignored){}});}
 private synchronized void wake(){
  if(stopped||!running)return;
  if(inFlight){wakePending=true;return;}
  schedule(1);
 }
 private synchronized void schedule(long seconds){
  if(stopped||seconds<0)return;
  long epoch=++scheduleEpoch;if(scheduled!=null)scheduled.cancel(false);
  try{scheduled=worker.schedule(()->runCycle(epoch),seconds,TimeUnit.SECONDS);}catch(RejectedExecutionException ignored){}
 }
 private void runCycle(long epoch){
  synchronized(this){if(stopped||epoch!=scheduleEpoch)return;scheduled=null;inFlight=true;}
  long delay=HubWakePolicy.WAIT;
  try{delay=cycle();}finally{HubDiagnosticTrace.clear();journal.interrupt(System.currentTimeMillis());if(stopped&&credentials!=null&&!credentials.readGranted())journal.clear();synchronized(this){inFlight=false;if(wakePending){wakePending=false;delay=delay<0?2:Math.min(delay,2);}schedule(delay);}}
 }
 private long cycle(){
  if(!permitted()){end("Connect ปิด · สิทธิ์ถูกยกเลิก");return HubWakePolicy.WAIT;}
  // Local timer only; no network while Studio is busy.
  if(!idle()){if(!"พักรับคำสั่งระหว่างใช้ Studio".equals(status))diag(DiagnosticLog.Event.HUB_QUEUE_BUSY,DiagnosticLog.Outcome.SAMPLE);update("พักรับคำสั่งระหว่างใช้ Studio");return 15;}
  JSONObject credential;
  try{credential=credentials.read();}catch(Exception e){end("ข้อมูลจับคู่หมดอายุหรือไม่ถูกต้อง");return HubWakePolicy.WAIT;}
  DiagnosticLog.Event stage=DiagnosticLog.Event.HUB_HEALTH;
  try{
   String id=credential.getString("installation_id");String scope=credentials.creatorGranted()?HubQueueContract.CREATOR:HubQueueContract.SCOPE;
   boolean refreshRequested=refreshHealth.getAndSet(false);
   if(refreshRequested||!negotiated||!id.equals(installation)){
    delivery=HubWakePolicy.Delivery.CHECKING;if(refreshRequested)registeredToken="";
    diag(DiagnosticLog.Event.HUB_HEALTH,DiagnosticLog.Outcome.START);
    JSONObject health=HubTransport.health(credential);
    diag(DiagnosticLog.Event.HUB_HEALTH,DiagnosticLog.Outcome.OK);
    if(!permitted())return HubWakePolicy.WAIT;
    if(!HubQueueContract.supported(health,id)){end("Hub ยังไม่รองรับคิว Avatar หรือยังไม่ active");return HubWakePolicy.WAIT;}
    if(!id.equals(installation)){registeredToken="";previewCache.clear();journal.clear();clearRevision();directRecovery.clear();remoteDiagnostics.clear();}
    directHealth=health;
    DiagnosticLog.get(this).directCapability(true,HubDirectSession.enabled(health,id),HubQueueContract.CREATOR.equals(scope),HubDirectSession.directAllowed(health,id,scope));
    installation=id;pushSupported=HubWakePolicy.supported(health);creatorSupported=HubDraftCommands.CAPABILITY.equals(health.optString("avatar_creator_protocol"));negotiated=true;
   }
   if(HubQueueContract.CREATOR.equals(scope)&&!creatorSupported){end("Hub ยังไม่รองรับ Creator scope · ปิดสิทธิ์ Creator เพื่อใช้โหมดอ่าน");return HubWakePolicy.WAIT;}
   boolean pushReady=false;
   delivery=pushSupported?HubWakePolicy.Delivery.REGISTERING:HubWakePolicy.Delivery.HUB_NOT_READY;
   if(pushSupported&&BuildConfig.FIREBASE_ENABLED){
    try{
     String token=Tasks.await(FirebaseMessaging.getInstance().getToken(),20,TimeUnit.SECONDS);
     if(!permitted())return HubWakePolicy.WAIT;
     if(!token.equals(registeredToken)||!scope.equals(registeredScope)){
      diag(DiagnosticLog.Event.HUB_FCM_REGISTER,DiagnosticLog.Outcome.START);
      JSONObject ack=HubTransport.registerPush(credential,token,scope);
      if(!HubWakePolicy.registered(ack,id))throw new IOException("Invalid push receipt");
      registeredToken=token;registeredScope=scope;diag(DiagnosticLog.Event.HUB_FCM_REGISTER,DiagnosticLog.Outcome.OK);
     }
     pushReady=true;delivery=HubWakePolicy.Delivery.REGISTERED;
    }catch(Exception e){DiagnosticLog.get(this).hubError(DiagnosticLog.Event.HUB_FCM_REGISTER,e);delivery=HubWakePolicy.Delivery.ERROR;registeredToken="";String error=e.getMessage();
     // A push failure must not block an explicit queue wake. Authentication failures remain terminal.
     if("Hub HTTP 401".equals(error)||"Hub HTTP 403".equals(error))throw e;
    }
   }
   // A user-started session may drain on explicit wake even without FCM.
   // An empty queue waits for a new wake, not a periodic poll.
   if(!permitted())return HubWakePolicy.WAIT;
   if(!idle())return 15;
   stage=HubQueueContract.CREATOR.equals(scope)?DiagnosticLog.Event.HUB_QUEUE_CREATOR_SCOPE:DiagnosticLog.Event.HUB_QUEUE_READ_SCOPE;
   diag(stage,DiagnosticLog.Outcome.START);
   boolean direct=HubDirectSession.directAllowed(directHealth,id,scope);
   boolean reconcile=manualWake.getAndSet(0)==2;
   if(reconcile&&(!direct||!HubDirectSession.receiptEnabled(directHealth,id))){DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.RECEIPT_UNAVAILABLE,-1);update("Direct Transfer · Hub ยังไม่รองรับการกู้ Receipt");return HubWakePolicy.WAIT;}
   if(!direct)directRecovery.clear();
   // Always ask the authenticated queue for its current lease. Never reuse a cached lease.
   DiagnosticLog diagnostic=DiagnosticLog.get(this);
   String grant=credentials.diagnosticsGrant();
   boolean remote=HubRemoteDiagnostics.supported(directHealth),sharing=remote&&diagnostic.enabled()&&!grant.isEmpty();
   if(!sharing)remoteDiagnostics.clear();
   JSONObject reply=remote?HubTransport.diagnosticsPoll(credential,scope,direct,reconcile,sharing):direct?HubTransport.directPoll(credential,scope,reconcile):HubTransport.poll(credential,scope);
   if("empty".equals(reply.optString("state"))&&HubDirectSession.recoveryRequired(reply)){
    HubQueueContract.lease(reply,id,System.currentTimeMillis()/1000,scope);
    long delay=directRecovery.pendingDelay(System.currentTimeMillis()/1000);DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.SERVER_REQUIRED,delay);update("Direct Transfer · ต้องตรวจผลเดิมที่ Hub · ไม่ส่งไฟล์ซ้ำ");return delay;
   }
   if(reconcile&&!HubDirectSession.candidateLease(reply)){
    if(!"empty".equals(reply.optString("state")))throw new IOException("Unexpected recovery lease");
    HubQueueContract.lease(reply,id,System.currentTimeMillis()/1000,scope);
    DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.RECEIPT_MISSING,-1);update("Direct Transfer · ไม่พบ Receipt เดิมที่กู้ได้");return HubWakePolicy.WAIT;
   }
   if(HubDirectSession.candidateLease(reply)){
    if(!direct){diag(DiagnosticLog.Event.HUB_DIRECT_LEASE,DiagnosticLog.Outcome.ERROR);update("Direct Transfer ยังไม่เปิดสำหรับอุปกรณ์นี้");return HubWakePolicy.WAIT;}
    if(!permitted()||!idle()||!credentials.creatorGranted())return HubWakePolicy.WAIT;
    diag(DiagnosticLog.Event.HUB_DIRECT_LEASE,DiagnosticLog.Outcome.OK);
    JSONObject directRequest=reply.getJSONObject("request");
    String directId=directRequest.getString("request_id");long directExpiry=directRequest.getLong("expires_at"),now=System.currentTimeMillis()/1000;
    DiagnosticLog.get(this).bindRequest(directId);
    if(directExpiry<=now){DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.LEASE_EXPIRED,-1);update("Direct Transfer · คำสั่งหมดอายุ · ตรวจผลเดิมที่ Hub");return HubWakePolicy.WAIT;}
    if(reconcile&&!"draft.preview_upload".equals(directRequest.optString("operation"))){update("Direct Transfer · ไม่พบ PUT เดิมสำหรับกู้ Receipt");return HubWakePolicy.WAIT;}
    long hold=directRecovery.blockedDelay(directId,now);
    if(!reconcile&&hold>=0){DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.LOCAL_HOLD,hold);update("Direct Transfer · รอตรวจผลเดิม · ไม่ส่งไฟล์ซ้ำ");return hold;}
    long ticket=journal.begin(directRequest.getString("operation"),System.currentTimeMillis());
    journal.running(ticket,false,System.currentTimeMillis());diag(DiagnosticLog.Event.HUB_DIRECT_QA,DiagnosticLog.Outcome.START);
    try{
     HubDirectEntry.run(this,directHealth,credential,reply,previewCache,()->permitted()&&credentials.creatorGranted()&&idle(),reconcile);
     journal.local(ticket,true,System.currentTimeMillis());journal.acknowledged(ticket,System.currentTimeMillis());diag(DiagnosticLog.Event.HUB_DIRECT_QA,DiagnosticLog.Outcome.OK);
     directRecovery.clear();failures=0;DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.DIRECT_COMPLETE,2);update("Direct Transfer · ส่งผลยืนยันแล้ว");return 2;
    }catch(Exception|OutOfMemoryError e){journal.local(ticket,false,System.currentTimeMillis());if(e instanceof Exception)DiagnosticLog.get(this).hubError(DiagnosticLog.Event.HUB_DIRECT_QA,(Exception)e);else diag(DiagnosticLog.Event.HUB_DIRECT_QA,DiagnosticLog.Outcome.OOM);directRecovery.failed(directId,directExpiry,System.currentTimeMillis()/1000);DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.DIRECT_FAILED,permitted()?2:-1);DiagnosticLog.get(this).resourceSnapshot(id);update("Direct Transfer · ตรวจ Receipt/Lease เดิม · ไม่ส่งไฟล์ซ้ำ");return permitted()?2:HubWakePolicy.WAIT;}
   }
   HubQueueContract.Lease lease=HubQueueContract.lease(reply,id,System.currentTimeMillis()/1000,scope);
   if(!permitted())return HubWakePolicy.WAIT;
   if(lease==null){
    diag(DiagnosticLog.Event.HUB_QUEUE_EMPTY,DiagnosticLog.Outcome.OK);
    failures=0;update(HubWakePolicy.idleStatus(pushReady));
    return directRecovery.pendingDelay(System.currentTimeMillis()/1000);
   }
   if(!idle())return 15;
   if(HubQueueContract.CREATOR.equals(scope)&&!credentials.creatorGranted())return 2;
   DiagnosticLog.get(this).bindRequest(lease.request.id);diag(DiagnosticLog.Event.HUB_QUEUE_LEASE,DiagnosticLog.Outcome.OK);
   if(HubRemoteDiagnostics.OP.equals(lease.request.op)){
    long logEpoch=diagnostic.recordingEpoch();
    java.util.function.BooleanSupplier allow=()->permitted()&&sharing&&diagnostic.enabled()&&diagnostic.recordingEpoch()==logEpoch&&grant.equals(credentials.diagnosticsGrant())&&System.currentTimeMillis()/1000<lease.request.expires;
    if(!allow.getAsBoolean()){remoteDiagnostics.clear();HubTransport.complete(credential,lease,HubQueueContract.failure(lease));diag(DiagnosticLog.Event.HUB_DIAGNOSTICS_READ,DiagnosticLog.Outcome.ERROR);return 2;}
    JSONObject result;
    try{
     JSONObject page=remoteDiagnostics.read(diagnostic.remoteStore(),lease.request.args,id+"\\n"+grant+"\\n"+logEpoch,System.currentTimeMillis(),allow);
     result=new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id",lease.request.id).put("operation",lease.request.op).put("source","android-local").put("status","ok").put("result",page);
    }catch(Exception e){remoteDiagnostics.clear();diag(DiagnosticLog.Event.HUB_DIAGNOSTICS_READ,DiagnosticLog.Outcome.ERROR);if(!permitted())return HubWakePolicy.WAIT;HubTransport.complete(credential,lease,HubQueueContract.failure(lease));return 2;}
    if(!allow.getAsBoolean()){remoteDiagnostics.clear();return 2;}
    JSONObject receipt=HubTransport.completeDiagnostics(credential,lease,result,allow);
    if(!HubQueueContract.acknowledged(receipt,id,lease))throw new IOException("Invalid diagnostics receipt");
    diag(DiagnosticLog.Event.HUB_DIAGNOSTICS_READ,DiagnosticLog.Outcome.OK);failures=0;return 2;
   }
   long monitorTicket=journal.begin(lease.request.op,System.currentTimeMillis());
   JSONObject result;
   try{
    try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.QUEUE_EXECUTE)){
    result=replay.begin(id,scope,lease.request,System.currentTimeMillis()/1000);
    journal.running(monitorTicket,result!=null,System.currentTimeMillis());
    if(result==null){
    CreatorProjectStore images=new CreatorProjectStore(new File(getFilesDir(),"creator-projects-v1"));
    CreatorProjectStore rigs=new CreatorProjectStore(new File(getFilesDir(),"rig-drafts-v1"),RigDraftArchive.MAX_ARCHIVE,128L*1024*1024);
    result=HubLocalCommands.execute(lease.request,System.currentTimeMillis()/1000,images,rigs,new HubLocalCommands.Models(){
     public void patchStep(String type,String layer,int index,int total,boolean finished){if(permitted()&&credentials.creatorGranted())journal.step(monitorTicket,type,layer,index,total,finished,System.currentTimeMillis());}
     public java.util.List<String> ids(){return ModelLibrary.localMeshIds(HubQueueService.this);}
     public MeshImportReview inspect(String id)throws Exception{return MeshImportReview.prepare(id,ModelLibrary.editableMesh(HubQueueService.this,id));}
     public String image(String project,long revision,String entry,java.util.function.BooleanSupplier permitted)throws Exception{return HubCreatorPixels.image(images,project,revision,entry,permitted);}
     public String mask(String png,float[] xy,boolean invert,int feather,java.util.function.BooleanSupplier permitted)throws Exception{return HubCreatorPixels.polygon(png,xy,invert,feather,permitted);}
     public String asset(String hash,java.util.function.BooleanSupplier permit)throws Exception{return HubCreatorPixels.verifiedAsset(new HubAssetInbox(new File(getFilesDir(),"connect-assets-v1"),id).png(hash,permit));}
     public JSONObject assetTransfer(String op,JSONObject args,java.util.function.BooleanSupplier permit)throws Exception{HubAssetInbox inbox=new HubAssetInbox(new File(getFilesDir(),"connect-assets-v1"),id);String hash=args.getString("sha256");if(op.equals("asset.release"))return inbox.release(hash,permit);int total=args.getInt("total_bytes");if(!op.equals("asset.append"))return inbox.status(hash,total);try{JSONObject progress=inbox.append(hash,total,args.getInt("offset"),args.getString("base64"),permit);diag(DiagnosticLog.Event.HUB_LEGACY_ASSET,DiagnosticLog.Outcome.OK);return progress;}catch(Exception ex){DiagnosticLog.get(HubQueueService.this).hubError(DiagnosticLog.Event.HUB_LEGACY_ASSET,ex);throw ex;}}
     public String brush(String png,String original,float[] points,int radius,java.util.function.BooleanSupplier permit)throws Exception{return HubCreatorPixels.brush(png,original,points,radius,permit);}
     public JSONObject publish(String project,long revision,String mesh,String name,java.util.function.BooleanSupplier permit)throws Exception{
      java.util.function.BooleanSupplier allowed=()->permit.getAsBoolean()&&credentials.publishGranted();if(!allowed.getAsBoolean())throw new IOException("Publication permission required");
      String declaration=credentials.publishRights();MeshImportReview review=MeshImportReview.prepare(name,mesh);String existing;String modelId;boolean reused;
      synchronized(ModelLibrary.class){if(!allowed.getAsBoolean())throw new IOException("Publication permission");existing=ModelLibrary.duplicateMesh(HubQueueService.this,review);reused=existing!=null;modelId=reused?existing:ModelLibrary.storeReviewedMesh(HubQueueService.this,review,declaration,null,allowed);}
      return HubPublishPolicy.inspect(project,revision,mesh).put("model_id",modelId).put("already_in_library",reused).put("active_model_changed",false);
     }
     public JSONObject preview(String project,long revision,String mesh,JSONObject pose,boolean physics,java.util.function.BooleanSupplier permit)throws Exception{if(!permit.getAsBoolean())throw new IOException("Preview permission");String command=HubPreviewContract.command(pose,mesh);byte[] png=HubPosePreview.capture(HubQueueService.this,ModelLibrary.draftMonitorHtml(HubQueueService.this,mesh),command,physics,permit);if(!permit.getAsBoolean())throw new IOException("Preview permission");return previewCache.put(project,revision,png,System.currentTimeMillis()/1000).put("physics",physics).put("pose",pose);}
     public JSONObject previewRead(String project,long revision,String hash,int offset,java.util.function.BooleanSupplier permit)throws Exception{if(!permit.getAsBoolean())throw new IOException("Preview permission");return previewCache.read(project,revision,hash,offset,System.currentTimeMillis()/1000);}
     public IndexedMesh adaptive(String png,int cap,java.util.function.BooleanSupplier permit)throws Exception{return HubCreatorPixels.adaptive(png,cap,permit);}
     public String composite(String png,String replacement,float[] points,int feather,java.util.function.BooleanSupplier permit)throws Exception{return HubCreatorPixels.composite(png,replacement,points,feather,permit);}
    },id,HubQueueContract.CREATOR.equals(scope),()->permitted()&&credentials.creatorGranted()&&idle()&&System.currentTimeMillis()/1000<lease.request.expires);
    replay.complete(id,scope,lease.request,result);
    }
    if("ok".equals(result.optString("status")))span.ok();}
   }catch(Exception|OutOfMemoryError e){
    if(HubReplayCache.tracked(lease.request.op)){diag(DiagnosticLog.Event.HUB_MUTATION_UNCERTAIN,DiagnosticLog.Outcome.ERROR);journal.local(monitorTicket,false,System.currentTimeMillis());update("Connect รอตรวจสอบคำสั่งแก้ไข · ไม่ทำซ้ำหรือส่งผลยืนยันที่ไม่แน่นอน");return HubWakePolicy.WAIT;}
    if("draft.preview".equals(lease.request.op)||"draft.preview_suite".equals(lease.request.op)){
     if(e instanceof Exception)DiagnosticLog.get(this).hubError(DiagnosticLog.Event.HUB_COMMAND_EXECUTE,(Exception)e);
     else diag(DiagnosticLog.Event.HUB_COMMAND_EXECUTE,DiagnosticLog.Outcome.OOM);
    }
    result=HubQueueContract.failure(lease);
   }
   diag(DiagnosticLog.Event.HUB_COMMAND_EXECUTE,"ok".equals(result.optString("status"))?DiagnosticLog.Outcome.OK:DiagnosticLog.Outcome.ERROR);
   journal.local(monitorTicket,"ok".equals(result.optString("status")),System.currentTimeMillis());
   if(!permitted())return HubWakePolicy.WAIT;
   if(System.currentTimeMillis()/1000>=lease.request.expires){update("คำสั่งหมดอายุ · ไม่ส่งผล");return 2;}
   if(!id.equals(credentials.read().getString("installation_id"))){end("การจับคู่เปลี่ยนแล้ว");return HubWakePolicy.WAIT;}
   if(!permitted())return HubWakePolicy.WAIT;
   if(HubQueueContract.CREATOR.equals(scope)&&!credentials.creatorGranted())return 2;
   if("draft.publish".equals(lease.request.op)&&!credentials.publishGranted()&&"ok".equals(result.optString("status")))return 2;
   if(HubQueueContract.CREATOR.equals(scope)){trackRevision(lease.request,result);if(permitted()&&credentials.creatorGranted()&&active==this)visibleReview=LiveCreatorReview.accept(visibleReview,lease.request.op,lease.request.args,result);if(!permitted()||!credentials.creatorGranted())clearRevision();}
   stage=DiagnosticLog.Event.HUB_RECEIPT;
   diag(stage,DiagnosticLog.Outcome.START);
   JSONObject receipt;try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.QUEUE_RECEIPT)){receipt=HubTransport.complete(credential,lease,result);if(!HubQueueContract.acknowledged(receipt,id,lease))throw new IOException("Invalid receipt");span.ok();}
   if(!HubQueueContract.acknowledged(receipt,id,lease))throw new IOException("Invalid receipt");
   diag(DiagnosticLog.Event.HUB_RECEIPT,DiagnosticLog.Outcome.OK);
   journal.acknowledged(monitorTicket,System.currentTimeMillis());
   failures=0;update("Connect ทำงาน · ส่งผลคำสั่งแล้ว");return 2; // Continue an active drain only until the queue is empty.
  }catch(Exception e){
   if(stopped)return HubWakePolicy.WAIT;
   DiagnosticLog.get(this).hubError(stage,e);
   diag(DiagnosticLog.Event.HUB_QUEUE_ERROR,DiagnosticLog.Outcome.ERROR);
   String message=e.getMessage();
   if("Hub HTTP 401".equals(message)||"Hub HTTP 403".equals(message)||"Hub HTTP 404".equals(message)){end("Hub ปฏิเสธสิทธิ์หรือยังไม่มี API คิว");return HubWakePolicy.WAIT;}
   delivery=HubWakePolicy.Delivery.ERROR;negotiated=false;failures=Math.min(4,failures+1);
   long retry=HubWakePolicy.retry(failures);
   update(retry<0?"Connect รอ FCM / เปิดหน้า Connect ใหม่เพื่อเชื่อมต่อ":"Connect รอเครือข่าย / ตรวจ API ใหม่");
   return retry;
  }
 }
 private void end(String message){stopped=true;delivery=HubWakePolicy.Delivery.OFF;receivedFcm=false;clearRevision();journal.interrupt(System.currentTimeMillis());if(credentials!=null&&!credentials.readGranted())journal.clear();status=message;main.post(()->{stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();});}
 @Override public void onTimeout(int startId,int fgsType){timedOut=true;new HubCredentials(this).setTimedOut(true);diag(DiagnosticLog.Event.HUB_FGS_TIMEOUT,DiagnosticLog.Outcome.ERROR);end("Connect ถูกพักโดย Android · เปิดใหม่ด้วยสิทธิ์เดิม");HubReconnectNotice.show(this);}

 @Override public void onDestroy(){if(!timedOut){new HubCredentials(this).setTimedOut(false);HubReconnectNotice.clear(this);}diag(DiagnosticLog.Event.HUB_SESSION,DiagnosticLog.Outcome.CANCELLED);stopped=true;stopObservingNetwork();delivery=HubWakePolicy.Delivery.OFF;receivedFcm=false;if(active==this)clearRevision();journal.interrupt(System.currentTimeMillis());if(credentials!=null&&!credentials.readGranted())journal.clear();previewCache.clear();if(active==this)active=null;worker.shutdownNow();running=false;if(status.startsWith("Connect ·")||status.startsWith("Connect พร้อม")||status.startsWith("Connect ทำงาน")||status.startsWith("พักรับ")||status.startsWith("กำลังตรวจ")||status.startsWith("Connect รอ"))status="Connect ปิดอยู่";stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}
