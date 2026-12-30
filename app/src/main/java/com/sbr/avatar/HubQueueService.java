package com.sbr.avatar;
import android.app.job.*;
import android.content.*;
import android.os.*;
import java.io.*;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.*;
import org.json.JSONObject;
import org.json.JSONArray;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.android.gms.tasks.Tasks;

/** Owner-enabled event session. No resident Android service or idle network poll.
 * A serial JobScheduler worker is the sole executor. Keep the existing local-editor
 * exclusion flag until both authorization and any cancelled worker are gone.
 */
public final class HubQueueService extends ContextWrapper {
 static volatile boolean running=false;
 private static volatile HubQueueService active;
 private static Context application;
 private static int jobs;
 private static final int JOB_ID=7391;
 private static final ExecutorService SERIAL=Executors.newSingleThreadExecutor();
 private static final HubWakePolicy.ResourceWait RESOURCES=new HubWakePolicy.ResourceWait();
 static void resourceChanged(){RESOURCES.changed();}
 static volatile HubWakePolicy.Delivery delivery=HubWakePolicy.Delivery.OFF;
 static volatile boolean receivedFcm=false;
 private final String generation;
 private final HubTaskNotice taskNotice;
 private volatile boolean stopped;
 private volatile java.util.function.BooleanSupplier jobAllowed=()->false;
 private HubQueueService(Context c,String generation){super(c.getApplicationContext());this.generation=generation;credentials=new HubCredentials(this);replay=new HubReplayCache(new File(getNoBackupFilesDir(),"hub-mutation-receipts-v1"));visibleJournal=journal;taskNotice=HubTaskNotice.activate(this);}
 private static void state(){running=active!=null||jobs>0;}
 static synchronized void initialize(Context context){
  application=context.getApplicationContext();
  if(SbrApplication.recoveryBlocked()||!HubBootstrap.enabled()||active!=null)return;
  String token=new HubCredentials(application).connectSession();
  if(!token.isEmpty()){active=new HubQueueService(application,token);delivery=HubWakePolicy.Delivery.CHECKING;status="Connect พร้อม · รอเหตุการณ์";state();}
 }
 static synchronized boolean start(Context context)throws IOException{
  initialize(context);if(SbrApplication.recoveryBlocked()||running||!HubBootstrap.enabled())return false;
  HubCredentials credentials=new HubCredentials(application);String token=credentials.enableConnect();
  active=new HubQueueService(application,token);clearRevision();delivery=HubWakePolicy.Delivery.CHECKING;receivedFcm=false;status="Connect · รอ Android เริ่มงาน";state();
  if(enqueue(HubEventWake.START))return true;
  stop(application);return false;
 }
 static synchronized void stop(Context context){
  Context c=context.getApplicationContext();HubQueueService old=active;
  if(old!=null){old.stopped=true;old.ikiPreviewCache.clear();}
  resourceChanged();
  // Deny all work in this process immediately, even if disk revocation fails.
  active=null;state();delivery=HubWakePolicy.Delivery.OFF;receivedFcm=false;clearRevision();status="Connect ปิดอยู่";
  try{new HubCredentials(c).disableConnect();}finally{
   HubReconnectNotice.clear(c);HubTaskNotice.clear(c);
   JobScheduler js=c.getSystemService(JobScheduler.class);if(js!=null)js.cancel(JOB_ID);
  }
 }
 private static synchronized boolean enqueue(String kind){
  HubQueueService s=active;if(SbrApplication.recoveryBlocked()||s==null||s.stopped||!HubEventWake.allowed(s.credentials.connectSession(),s.generation,kind))return false;
  try{
   JobScheduler js=application.getSystemService(JobScheduler.class);
   JobInfo info=new JobInfo.Builder(JOB_ID,new ComponentName(application,HubQueueJob.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setBackoffCriteria(10000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build();
   Intent hint=new Intent().putExtra("generation",s.generation).putExtra("kind",kind).putExtra(HubEventWake.ENQUEUED_MS,SystemClock.elapsedRealtime());
   if(js!=null&&js.enqueue(info,new JobWorkItem(hint))==JobScheduler.RESULT_SUCCESS){
    s.diag(DiagnosticLog.Event.HUB_WAKE_ENQUEUE,DiagnosticLog.Outcome.OK);return true;
   }
   s.diag(DiagnosticLog.Event.HUB_WAKE_ENQUEUE,DiagnosticLog.Outcome.ERROR);
  }catch(RuntimeException error){DiagnosticLog.get(s).hubError(DiagnosticLog.Event.HUB_WAKE_ENQUEUE,error);}
  status="Connect · Android ยังไม่รับงาน · กดรับคำสั่งใหม่";delivery=HubWakePolicy.Delivery.ERROR;return false;
 }
 static void signal(){enqueue(HubEventWake.MANUAL);}
 static void viewSignal(){enqueue(HubEventWake.VIEW);}
 static void signalReceiptRecovery(){enqueue(HubEventWake.RECOVER);}
 static void refreshConnection(){enqueue(HubEventWake.REFRESH);}
 static boolean pushSignal(){boolean accepted=enqueue(HubEventWake.PUSH);if(accepted)receivedFcm=true;return accepted;}
 static synchronized boolean enabled(){HubQueueService s=active;return !SbrApplication.recoveryBlocked()&&s!=null&&!s.stopped&&s.generation.equals(s.credentials.connectSession());}
 static synchronized boolean execute(HubQueueJob.Task task){
  HubQueueService s=active;if(s==null||!enabled())return false;
  jobs++;state();
  SERIAL.execute(()->{try{task.run(s);}finally{synchronized(HubQueueService.class){jobs--;state();}}});
  return true;
 }
 void drain(Intent hint,java.util.function.BooleanSupplier allowed)throws InterruptedException{
  if(hint==null||!HubEventWake.allowed(generation,hint.getStringExtra("generation"),hint.getStringExtra("kind")))return;
  String kind=hint.getStringExtra("kind");jobAllowed=allowed;
  try{
   if(!permitted())return;
   DiagnosticLog.get(this).wakeDelay(HubEventWake.queueDelay(hint.getLongExtra(HubEventWake.ENQUEUED_MS,-1),SystemClock.elapsedRealtime()));
   // Reclaim only expired previews on an actual event, not an idle timer.
   long previewNow=System.currentTimeMillis()/1000;ikiPreviewCache.expire(previewNow);
   // Finite retry budget belongs to this actual wake, not an earlier failed drain.
   failures=0;
   sourceHandoff.clear();
   cacheWake=HubEventWake.cacheEligible(kind);
   registrationAttempt.clear();
   if(!cacheWake&&HubEventWake.refresh(kind)){emptyWakeCache.clear();refreshHealth.set(true);}
   if(HubEventWake.refreshRegistration(kind))registeredToken="";
   // Immutable for this work item, including retries after HTTP failure.
   final boolean recoveryOnly=HubEventWake.recoveryOnly(kind);
   long delay;
   do{
    if(!permitted())return;
    try{delay=cycle(recoveryOnly);}finally{HubDiagnosticTrace.clear();journal.interrupt(System.currentTimeMillis());taskNotice.interrupt();}
    if(delay==HubWakePolicy.RESOURCE_WAIT){
     if(!RESOURCES.await(this::permitted,this::idle))return;
     // Do not carry stale negotiation across a long Studio session.
     refreshHealth.set(true);emptyWakeCache.clear();
     delay=0;
    }else if(delay>=0&&permitted())Thread.sleep(delay*1000L);
   }while(delay>=0&&permitted());
  }finally{
   sourceHandoff.clear();
   jobAllowed=()->false;
   if(stopped){remoteDiagnostics.clear();ikiPreviewCache.clear();if(!credentials.readGranted())journal.clear();}
  }
 }
 private final java.util.concurrent.atomic.AtomicBoolean refreshHealth=new java.util.concurrent.atomic.AtomicBoolean(false);
  private JSONObject directHealth;
 private final HubWakePolicy.EmptyWakeCache emptyWakeCache=new HubWakePolicy.EmptyWakeCache();
 private final HubWakePolicy.RegistrationAttempt registrationAttempt=new HubWakePolicy.RegistrationAttempt();
 private boolean cacheWake=false;
 private long healthVerifiedMs=-1;
 private String healthScope="";
 private final HubRemoteDiagnostics remoteDiagnostics=new HubRemoteDiagnostics();
 private final HubWakePolicy.SourceHandoff sourceHandoff=new HubWakePolicy.SourceHandoff();
 private final HubDirectRecoveryGate directRecovery=new HubDirectRecoveryGate();
 private final LiveCreatorJournal journal=new LiveCreatorJournal();
 private static volatile LiveCreatorJournal visibleJournal=new LiveCreatorJournal();
 static LiveCreatorJournal.Snapshot monitorSnapshot(){return visibleJournal.snapshot();}
 static void clearMonitor(){visibleJournal.clear();clearRevision();}
 static void clearRevision(){visibleReview=LiveCreatorReview.empty();}
 private static volatile LiveCreatorReview visibleReview=LiveCreatorReview.empty();
 static LiveCreatorReview monitorReview(){return visibleReview;}
 static volatile String status="Connect ปิดอยู่";
 private HubCredentials credentials;
 private final HubPreviewContract.Cache ikiPreviewCache=new HubPreviewContract.Cache(true);
 private HubReplayCache replay;
 private boolean negotiated=false,pushSupported=false,creatorSupported=false;
 private String registeredScope="";
 private String installation="",registeredToken="";
 private int failures=0;
 private void diag(DiagnosticLog.Event event,DiagnosticLog.Outcome outcome){DiagnosticLog.get(this).event(event,outcome);}
 private boolean permitted(){return !SbrApplication.recoveryBlocked()&&!stopped&&active==this&&jobAllowed.getAsBoolean()&&!Thread.currentThread().isInterrupted()&&generation.equals(credentials.connectSession());}
 private boolean idle(){return !AvatarService.studioOccupied()&&!BackgroundVoiceService.busy;}
 private long waitResources(){if(!"พักรับคำสั่งระหว่างใช้ Studio / Voice".equals(status))diag(DiagnosticLog.Event.HUB_QUEUE_BUSY,DiagnosticLog.Outcome.SAMPLE);update("พักรับคำสั่งระหว่างใช้ Studio / Voice");return HubWakePolicy.RESOURCE_WAIT;}
 private boolean receiptAllowed(HubQueueContract.Lease lease,boolean successful){
  return permitted()&&System.currentTimeMillis()/1000<lease.request.expires&&
   (!HubQueueContract.CREATOR.equals(lease.scope)||credentials.creatorGranted())&&
   (!successful||!("draft.publish".equals(lease.request.op)||HubLocalCommands.ikiRequiresPublish(lease.request.op))||credentials.publishGranted());
 }
 private static JSONObject recoveryDraftEvidence(IkiDraftStore.Draft draft)throws Exception{
  return new JSONObject().put("protocol",HubQueueContract.RECOVERY_DRAFT).put("source_sha256",draft.source).put("draft_sha256",draft.hash).put("bytes",draft.file.length()).put("review_required",true);
 }
 private static JSONObject recoveryVisualEvidence(IkiDraftStore.Draft draft,JSONObject image,JSONObject visual)throws Exception{
  JSONObject result=new JSONObject().put("protocol",HubQueueContract.RECOVERY_VISUAL_PREVIEW).put("draft_sha256",draft.hash).put("image",image).put("read_only",true).put("review_required",true).put("physics_simulated",false);
  if(visual.has("pose"))result.put("pose",visual.getJSONObject("pose"));
  if(visual.has("view"))result.put("view",visual.getJSONObject("view")).put("review_view_protocol",HubLocalCommands.REVIEW_VIEW_PROTOCOL);
  return result;
 }
 private boolean completionAllowed(HubQueueContract.Lease lease,JSONObject result){
  if("ok".equals(result.optString("status"))&&"iki.agent_checkpoint".equals(lease.request.op)){
   try{if(HubLocalCommands.ikiRequiresPublish(HubLocalCommands.checkpointOriginal(lease.request.args).op)&&!credentials.publishGranted())return false;}
   catch(Exception invalid){return false;}
  }
  if(receiptAllowed(lease,"ok".equals(result.optString("status"))))return true;
  return permitted()&&credentials.creatorGranted()&&HubQueueContract.latePrepareReceiptAllowed(directHealth,installation,lease,result,System.currentTimeMillis()/1000);
 }
 private void update(String message){if(!stopped&&active==this)status=message;}
 private boolean refreshCapabilities(JSONObject credential,String id,String scope)throws Exception{
    // A fresh Health check does not undo an already acknowledged FCM registration.
    if(!pushSupported||HubWakePolicy.needsRegistration(registeredToken,registeredScope,scope))delivery=HubWakePolicy.Delivery.CHECKING;
    diag(DiagnosticLog.Event.HUB_HEALTH,DiagnosticLog.Outcome.START);
    JSONObject health=HubTransport.health(credential,this::permitted);
    diag(DiagnosticLog.Event.HUB_HEALTH,DiagnosticLog.Outcome.OK);
    if(!permitted())return false;
    if(!HubQueueContract.supported(health,id)){end("Hub ยังไม่รองรับคิว Avatar หรือยังไม่ active");return false;}
    if(!id.equals(installation)){replay.motionReceipt().clear();sourceHandoff.clear();registeredToken="";ikiPreviewCache.clear();journal.clear();clearRevision();directRecovery.clear();remoteDiagnostics.clear();taskNotice.resetRemote();}
    if(!credentials.creatorGranted()||directHealth!=null&&(directHealth.optLong("permission_epoch",-1)!=health.optLong("permission_epoch",-1)||directHealth.optLong("module_epoch",-1)!=health.optLong("module_epoch",-1))){replay.motionReceipt().clear();taskNotice.resetRemote();}
    directHealth=health;
    DiagnosticLog.get(this).directCapability(true,HubDirectSession.enabled(health,id),HubQueueContract.CREATOR.equals(scope),HubDirectSession.directAllowed(health,id,scope));
    installation=id;pushSupported=HubWakePolicy.supported(health);if(!pushSupported)registeredToken="";creatorSupported=HubQueueContract.creatorSupported(health,id);negotiated=true;
  healthVerifiedMs=SystemClock.elapsedRealtime();healthScope=scope;return true;
 }
 private long cycle(boolean reconcile){
  if(!permitted())return HubWakePolicy.WAIT; // OS cancellation is not owner revocation.
  // Lightweight health and FCM registration do not open a renderer or lease work.
  JSONObject credential;
  try{credential=credentials.read();}catch(Exception e){if(permitted())end("ข้อมูลจับคู่หมดอายุหรือไม่ถูกต้อง");return HubWakePolicy.WAIT;}
  DiagnosticLog.Event stage=DiagnosticLog.Event.HUB_HEALTH;
  try{
   String id=credential.getString("installation_id");final boolean wantsCreator=credentials.creatorGranted();
   String preferredScope=HubWakePolicy.availableScope(wantsCreator,true);
   boolean refreshRequested=refreshHealth.getAndSet(false);
   boolean firstCachedWake=cacheWake;cacheWake=false;
   boolean cachedWake=firstCachedWake&&negotiated&&!refreshRequested&&emptyWakeCache.reusable(true,id,preferredScope,SystemClock.elapsedRealtime())&&
      !HubWakePolicy.needsRegistration(registeredToken,registeredScope,preferredScope);
   emptyWakeCache.clear();
   if(cachedWake)diag(DiagnosticLog.Event.HUB_HEALTH_REUSE,DiagnosticLog.Outcome.OK);
   if(refreshRequested||!negotiated||!id.equals(installation)||!preferredScope.equals(healthScope)||firstCachedWake&&!cachedWake){
    if(!refreshCapabilities(credential,id,preferredScope))return HubWakePolicy.WAIT;
   }
   final String scope=HubWakePolicy.availableScope(wantsCreator,creatorSupported);
   // Fall back to the existing authenticated read contract without modifying
   // the owner's Creator grant. Refresh on the next explicit or push wake.
   java.util.function.BooleanSupplier scopePermit=()->permitted()&&credentials.readGranted()&&credentials.creatorGranted()==wantsCreator&&scope.equals(HubWakePolicy.availableScope(wantsCreator,creatorSupported));
   if(!scopePermit.getAsBoolean())return permitted()?2:HubWakePolicy.WAIT;
   boolean pushReady=false;
   delivery=pushSupported?HubWakePolicy.Delivery.CHECKING:HubWakePolicy.Delivery.HUB_NOT_READY;
   if(pushSupported&&BuildConfig.FIREBASE_ENABLED&&!HubWakePolicy.needsRegistration(registeredToken,registeredScope,scope))delivery=HubWakePolicy.Delivery.REGISTERED;
   if(pushSupported&&BuildConfig.FIREBASE_ENABLED){
    try{
     // Registration remains valid across queue events. Token rotation invokes
     // onNewToken -> refreshConnection; manual refresh also invalidates it.
     if(HubWakePolicy.needsRegistration(registeredToken,registeredScope,scope)&&registrationAttempt.take(scope)){
      delivery=HubWakePolicy.Delivery.REGISTERING;
      diag(DiagnosticLog.Event.HUB_FCM_REGISTER,DiagnosticLog.Outcome.START);
      String token=Tasks.await(FirebaseMessaging.getInstance().getToken(),20,TimeUnit.SECONDS);
      if(!scopePermit.getAsBoolean())return permitted()?2:HubWakePolicy.WAIT;
      JSONObject ack=HubTransport.registerPush(credential,token,scope,scopePermit);
      if(!scopePermit.getAsBoolean())return permitted()?2:HubWakePolicy.WAIT;
      if(!HubWakePolicy.registered(ack,id))throw new IOException("Invalid push receipt");
      registeredToken=token;registeredScope=scope;diag(DiagnosticLog.Event.HUB_FCM_REGISTER,DiagnosticLog.Outcome.OK);
     }
     pushReady=!HubWakePolicy.needsRegistration(registeredToken,registeredScope,scope);
     delivery=pushReady?HubWakePolicy.Delivery.REGISTERED:HubWakePolicy.Delivery.ERROR;
    }catch(Exception e){if(!scopePermit.getAsBoolean())return permitted()?2:HubWakePolicy.WAIT;DiagnosticLog.get(this).hubError(DiagnosticLog.Event.HUB_FCM_REGISTER,e);delivery=HubWakePolicy.Delivery.ERROR;registeredToken="";String error=e.getMessage();
     // A push failure must not block an explicit queue wake. Authentication failures remain terminal.
     if("Hub HTTP 401".equals(error)||"Hub HTTP 403".equals(error))throw e;
    }
   }
   // A user-started session may drain on explicit wake even without FCM.
   // Empty normally waits for a new wake. A source ACK may allow one finite handoff check.
   if(!scopePermit.getAsBoolean())return permitted()?2:HubWakePolicy.WAIT;
   stage=HubQueueContract.CREATOR.equals(scope)?DiagnosticLog.Event.HUB_QUEUE_CREATOR_SCOPE:DiagnosticLog.Event.HUB_QUEUE_READ_SCOPE;
   diag(stage,DiagnosticLog.Outcome.START);
   boolean direct=HubDirectSession.directAllowed(directHealth,id,scope);
    if(reconcile&&(!direct||!HubDirectSession.receiptEnabled(directHealth,id))){DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.RECEIPT_UNAVAILABLE,-1);update("Direct Transfer · Hub ยังไม่รองรับการกู้ Receipt");return HubWakePolicy.WAIT;}
   if(!direct)directRecovery.clear();
   // Always ask the authenticated queue for its current lease. Never reuse a cached lease.
   DiagnosticLog diagnostic=DiagnosticLog.get(this);
   String grant=credentials.diagnosticsGrant();
   boolean remote=HubRemoteDiagnostics.supported(directHealth),pollSharing=remote&&diagnostic.enabled()&&!grant.isEmpty();
   if(!pollSharing)remoteDiagnostics.clear();
   // The current Hub poll may grant a renderer/mutation lease, not just diagnostics.
   // Until a selective read-only offer contract exists, do not claim work while occupied.
   if(!idle())return waitResources();
   JSONObject reply;
   try{reply=remote?HubTransport.diagnosticsPoll(credential,scope,direct,reconcile,pollSharing,scopePermit):direct?HubTransport.directPoll(credential,scope,reconcile,scopePermit):HubTransport.poll(credential,scope,scopePermit);}
   catch(Exception e){if(!permitted())return HubWakePolicy.WAIT;if(!scopePermit.getAsBoolean())return 2;if(!idle())return waitResources();throw e;}
   if(!scopePermit.getAsBoolean())return permitted()?2:HubWakePolicy.WAIT;
   // A Studio/Voice start after an authenticated poll must not discard the
   // returned lease and immediately request another. Wait only within its
   // original expiry; the server remains authoritative after that deadline.
   boolean leased="leased".equals(reply.optString("state"));
   boolean refreshLease=cachedWake&&!"empty".equals(reply.optString("state"));
   final long admissionDeadline=leased?HubWakePolicy.offeredDeadline(reply):0;
   final String offeredOperation=leased?reply.getJSONObject("request").optString("operation"):"";
   if(leased){
    if(!HubQueueContract.CAPABILITY.equals(reply.optString("protocol"))||!id.equals(reply.optString("installation_id"))||!scope.equals(reply.optString("scope")))throw new IOException("Wrong queue binding");
    if(!RESOURCES.readyLease(scopePermit,()->HubWakePolicy.resourceReady(offeredOperation,idle()),()->HubWakePolicy.leaseRemaining(admissionDeadline,System.currentTimeMillis()),refreshLease,
      ()->refreshCapabilities(credential,id,preferredScope)&&scopePermit.getAsBoolean(),this::waitResources)){
     if(HubWakePolicy.leaseRemaining(admissionDeadline,System.currentTimeMillis())<=0)diagnostic.recovery(DiagnosticLog.Recovery.LEASE_EXPIRED,-1);
     update("Connect · Lease เดิมหมดอายุหรือสิทธิ์เปลี่ยน · รอ Hub ตรวจผล");return HubWakePolicy.WAIT;
    }
   }else if(refreshLease){
    if(!refreshCapabilities(credential,id,preferredScope)||!scopePermit.getAsBoolean())return HubWakePolicy.WAIT;
   }
   if(leased||refreshLease){
    if(HubQueueContract.CREATOR.equals(scope)&&!creatorSupported)return HubWakePolicy.WAIT;
    direct=HubDirectSession.directAllowed(directHealth,id,scope);
    pushReady=pushSupported&&pushReady;
    delivery=pushReady?HubWakePolicy.Delivery.REGISTERED:pushSupported?HubWakePolicy.Delivery.ERROR:HubWakePolicy.Delivery.HUB_NOT_READY;
   }
   if(leased&&HubWakePolicy.leaseRemaining(admissionDeadline,System.currentTimeMillis())<=0){diagnostic.recovery(DiagnosticLog.Recovery.LEASE_EXPIRED,-1);update("Connect · Lease เดิมหมดอายุ · รอ Hub ตรวจผล");return HubWakePolicy.WAIT;}
   final boolean sharing=pollSharing&&HubRemoteDiagnostics.supported(directHealth);
   if(!sharing)remoteDiagnostics.clear();
   taskNotice.site(reply,directHealth,id,scope);
   if("empty".equals(reply.optString("state"))&&HubDirectSession.recoveryRequired(reply)){
    HubQueueContract.lease(reply,id,System.currentTimeMillis()/1000,scope);
    long delay=reconcile?HubWakePolicy.WAIT:directRecovery.pendingDelay(System.currentTimeMillis()/1000);DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.SERVER_REQUIRED,delay);update("Direct Transfer · ต้องตรวจผลเดิมที่ Hub · ไม่ส่งไฟล์ซ้ำ");return delay;
   }
   if(reconcile&&!HubDirectSession.candidateLease(reply)){
    if(!"empty".equals(reply.optString("state")))throw new IOException("Unexpected recovery lease");
    HubQueueContract.lease(reply,id,System.currentTimeMillis()/1000,scope);
    DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.RECEIPT_MISSING,-1);update("Direct Transfer · ไม่พบ Receipt เดิมที่กู้ได้");return HubWakePolicy.WAIT;
   }
   if(HubDirectSession.candidateLease(reply)){
    sourceHandoff.clear();
    if(!direct){diag(DiagnosticLog.Event.HUB_DIRECT_LEASE,DiagnosticLog.Outcome.ERROR);update("Direct Transfer ยังไม่เปิดสำหรับอุปกรณ์นี้");return HubWakePolicy.WAIT;}
    if(!permitted()||!credentials.creatorGranted())return HubWakePolicy.WAIT;
    if(!idle()){update("Direct Transfer · พัก Lease เดิม · รอ Hub ตรวจผล");return HubWakePolicy.WAIT;}
    diag(DiagnosticLog.Event.HUB_DIRECT_LEASE,DiagnosticLog.Outcome.OK);
    JSONObject directRequest=reply.getJSONObject("request");
    String directId=directRequest.getString("request_id");long directExpiry=directRequest.getLong("expires_at"),now=System.currentTimeMillis()/1000;
    DiagnosticLog.get(this).bindRequest(directId);
    if(directExpiry<=now){DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.LEASE_EXPIRED,-1);update("Direct Transfer · คำสั่งหมดอายุ · ตรวจผลเดิมที่ Hub");return HubWakePolicy.WAIT;}
    boolean ikiUpload=HubDirectSession.IKI_PREVIEW_OP.equals(directRequest.optString("operation"));
    if(HubDirectSession.BATCH_GET_OP.equals(directRequest.optString("operation"))&&!HubDirectSession.batchGetEnabled(directHealth,id))return HubWakePolicy.WAIT;
    if("draft.preview_upload".equals(directRequest.optString("operation"))){
     // Direct ACK is evidence of actual transfer, not a generic failure receipt.
     update("Connect · Draft รุ่นเก่าเลิกใช้งาน · Hub ต้องยกเลิก Lease เดิม");return HubWakePolicy.WAIT;
    }
    if(ikiUpload&&!HubDirectSession.ikiPreviewEnabled(directHealth,id))return HubWakePolicy.WAIT;
    if(reconcile&&!HubDirectSession.uploadOperation(directRequest.optString("operation"))){update("Direct Transfer · ไม่พบ PUT เดิมสำหรับกู้ Receipt");return HubWakePolicy.WAIT;}
    long hold=directRecovery.blockedDelay(directId,now);
    if(!reconcile&&hold>=0){DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.LOCAL_HOLD,hold);update("Direct Transfer · รอตรวจผลเดิม · ไม่ส่งไฟล์ซ้ำ");return hold;}
    long ticket=journal.begin(directRequest.getString("operation"),System.currentTimeMillis());
    long taskTicket=taskNotice.begin(directRequest.getString("operation"));
    journal.running(ticket,false,System.currentTimeMillis());diag(DiagnosticLog.Event.HUB_DIRECT_QA,DiagnosticLog.Outcome.START);
    try{
     HubDirectEntry.run(this,directHealth,credential,reply,ikiPreviewCache,()->permitted()&&credentials.creatorGranted()&&idle(),reconcile,stageName->taskNotice.phase(taskTicket,stageName),(done,total)->taskNotice.bytes(taskTicket,done,total));
     journal.local(ticket,true,System.currentTimeMillis());journal.acknowledged(ticket,System.currentTimeMillis());taskNotice.finish(taskTicket,"Hub ยืนยันรับผลแล้ว");diag(DiagnosticLog.Event.HUB_DIRECT_QA,DiagnosticLog.Outcome.OK);
     directRecovery.clear();failures=0;long next=HubWakePolicy.afterDirect(reconcile,permitted());DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.DIRECT_COMPLETE,next);update("Direct Transfer · ส่งผลยืนยันแล้ว");return next;
    }catch(Exception|OutOfMemoryError e){emptyWakeCache.clear();refreshHealth.set(true);journal.local(ticket,false,System.currentTimeMillis());taskNotice.finishFailed(taskTicket,"รับส่งไม่สำเร็จ · รอตรวจ Receipt เดิม");if(e instanceof Exception)DiagnosticLog.get(this).hubError(DiagnosticLog.Event.HUB_DIRECT_QA,(Exception)e);else diag(DiagnosticLog.Event.HUB_DIRECT_QA,DiagnosticLog.Outcome.OOM);directRecovery.failed(directId,directExpiry,System.currentTimeMillis()/1000);long next=HubWakePolicy.afterDirect(reconcile,permitted());DiagnosticLog.get(this).recovery(DiagnosticLog.Recovery.DIRECT_FAILED,next);DiagnosticLog.get(this).resourceSnapshot(id);update("Direct Transfer · ตรวจ Receipt/Lease เดิม · ไม่ส่งไฟล์ซ้ำ");return next;}
   }
   HubQueueContract.Lease lease=HubQueueContract.lease(reply,id,System.currentTimeMillis()/1000,scope);
   if(!permitted())return HubWakePolicy.WAIT;
   if(lease==null){
    diag(DiagnosticLog.Event.HUB_QUEUE_EMPTY,DiagnosticLog.Outcome.OK);
    failures=0;update(wantsCreator&&!creatorSupported?"Connect โหมดอ่าน · Hub ยังไม่รองรับ Creator":HubWakePolicy.idleStatus(pushReady));
    if(!reconcile&&pushReady&&scope.equals(preferredScope))emptyWakeCache.record(id,scope,healthVerifiedMs);
    long recoveryDelay=directRecovery.pendingDelay(System.currentTimeMillis()/1000);
    long handoffDelay=sourceHandoff.empty(reconcile);
    return recoveryDelay>=0?recoveryDelay:handoffDelay;
   }
   sourceHandoff.clear();
   if(!HubWakePolicy.resourceReady(lease.request.op,idle())){update("Connect · พัก Lease เดิม · รอ Hub ตรวจผล");return HubWakePolicy.WAIT;}
   if(HubQueueContract.CREATOR.equals(scope)&&!credentials.creatorGranted())return 2;
   DiagnosticLog.get(this).bindRequest(lease.request.id);diag(DiagnosticLog.Event.HUB_QUEUE_LEASE,DiagnosticLog.Outcome.OK);
   if(HubRemoteDiagnostics.OP.equals(lease.request.op)){
    long logEpoch=diagnostic.recordingEpoch();
    java.util.function.BooleanSupplier allow=()->permitted()&&sharing&&diagnostic.enabled()&&diagnostic.recordingEpoch()==logEpoch&&grant.equals(credentials.diagnosticsGrant())&&HubWakePolicy.leaseRemaining(admissionDeadline,System.currentTimeMillis())>0;
    if(!allow.getAsBoolean()){remoteDiagnostics.clear();HubTransport.complete(credential,lease,HubQueueContract.failure(lease),()->receiptAllowed(lease,false));diag(DiagnosticLog.Event.HUB_DIAGNOSTICS_READ,DiagnosticLog.Outcome.ERROR);return 2;}
    JSONObject result;
    try{
     JSONObject page=remoteDiagnostics.read(diagnostic.remoteStore(),lease.request.args,id+"\\n"+grant+"\\n"+logEpoch,System.currentTimeMillis(),allow);
     result=new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id",lease.request.id).put("operation",lease.request.op).put("source","android-local").put("status","ok").put("result",page);
    }catch(Exception e){remoteDiagnostics.clear();diag(DiagnosticLog.Event.HUB_DIAGNOSTICS_READ,DiagnosticLog.Outcome.ERROR);if(!permitted())return HubWakePolicy.WAIT;HubTransport.complete(credential,lease,HubQueueContract.failure(lease),()->receiptAllowed(lease,false));return 2;}
    if(!allow.getAsBoolean()){remoteDiagnostics.clear();return 2;}
    stage=DiagnosticLog.Event.HUB_DIAGNOSTICS_READ;
    JSONObject receipt=HubTransport.completeDiagnostics(credential,lease,result,allow);
    if(!HubQueueContract.acknowledged(receipt,id,lease))throw new IOException("Invalid diagnostics receipt");
    diag(DiagnosticLog.Event.HUB_DIAGNOSTICS_READ,DiagnosticLog.Outcome.OK);failures=0;return 2;
   }
   long monitorTicket=journal.begin(lease.request.op,System.currentTimeMillis());
   long taskTicket=taskNotice.begin(lease.request.op);
   boolean freshDurableExecution=false,mutationAdmissionAttempted=false;
   final boolean previewBatch="iki.preview_batch".equals(lease.request.op);
   boolean freshPreviewBatch=false,previewResultPrepared=false;
   final boolean motionRead="iki.motion_review".equals(lease.request.op);
   final long motionPermission=directHealth.optLong("permission_epoch",-1),motionModule=directHealth.optLong("module_epoch",-1);
   long previewPermission=-1,previewModule=-1;
   JSONObject result;
   try{
    try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.QUEUE_EXECUTE)){
    // Gate the specific operation before beginning or replaying a mutation.
     if(!HubQueueContract.operationSupported(directHealth,id,lease.request.op))throw new IOException("Operation capability not negotiated");
     final String modelSlot=HubQueueContract.modelSlot(directHealth,id,lease);
    boolean durable=HubReplayCache.durableOperation(lease.request.op)&&HubQueueContract.mutationBeginSupported(directHealth,id);
    if(previewBatch){
     if(reply.has("mutation_begin_protocol")||!receiptAllowed(lease,true)||!idle())throw new IOException("Preview batch permission");
     previewPermission=HubQueueContract.epoch(directHealth,"permission_epoch");
     previewModule=HubQueueContract.epoch(directHealth,"module_epoch");
     result=replay.beginPreviewBatch(id,lease,previewPermission,previewModule,System.currentTimeMillis()/1000);
     freshPreviewBatch=result==null;
     if(result!=null&&"ok".equals(result.optString("status"))){
      String model=lease.request.args.getString("model_id"),hash=lease.request.args.getString("sha256");
      File input=ModelLibrary.ikiFile(HubQueueService.this,model);
      if(!receiptAllowed(lease,true)||!hash.equals(ModelLibrary.runtimeRightsHash(HubQueueService.this,model))||!hash.equals(MeshRevision.hashIkiFile(input)))throw new IOException("Iki revision conflict");
      HubPreviewContract.requireBatchAvailable(lease.request.args,result.getJSONObject("result"),MeshRevision.hash(model+"\n"+hash),ikiPreviewCache,System.currentTimeMillis()/1000);
      if(!receiptAllowed(lease,true))throw new IOException("Preview batch permission");
     }
    }else if(durable){
     JSONObject binding=HubQueueContract.mutationBinding(reply,directHealth,id,lease);
     java.util.function.BooleanSupplier startAllowed=()->receiptAllowed(lease,true)&&idle()&&HubWakePolicy.leaseRemaining(admissionDeadline,System.currentTimeMillis())>0;
     if(!startAllowed.getAsBoolean())throw new IOException("Mutation permission");
     mutationAdmissionAttempted=true;
     result=replay.offer(id,lease,binding,System.currentTimeMillis()/1000,
       (candidate,marker)->verifyMutationCommit(lease.request,candidate,marker,startAllowed)&&startAllowed.getAsBoolean());
     if(result==null){
      try(HubDiagnosticTrace.Span begin=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_BEGIN)){JSONObject started=HubTransport.beginMutation(credential,lease,binding,startAllowed);
      if(!HubQueueContract.beginAcknowledged(started,id,lease,binding)||!startAllowed.getAsBoolean())throw new IOException("Mutation begin not acknowledged");
      replay.startOffered(id,lease,binding,System.currentTimeMillis()/1000);freshDurableExecution=true;begin.ok();}
     }
    }else{
     if(reply.has("mutation_begin_protocol"))throw new IOException("Unnegotiated mutation begin");
     if(HubWakePolicy.leaseRemaining(admissionDeadline,System.currentTimeMillis())<=0)throw new IOException("Lease expired before execution");
     mutationAdmissionAttempted=true;
     result=replay.begin(id,scope,lease.request,System.currentTimeMillis()/1000);
     if(motionRead&&result==null&&receiptAllowed(lease,true)&&HubLocalCommands.ikiMotionPreviewSupported(directHealth,id)){
      result=replay.motionReceipt().get(id,lease,motionPermission,motionModule,System.currentTimeMillis()/1000);
      if(result!=null){
       String model=lease.request.args.getString("model_id"),hash=lease.request.args.getString("sha256");
       if(!receiptAllowed(lease,true)||!hash.equals(ModelLibrary.runtimeRightsHash(HubQueueService.this,model))||!hash.equals(MeshRevision.hashIkiFile(ModelLibrary.ikiFile(HubQueueService.this,model)))||!receiptAllowed(lease,true))throw new IOException("Motion revision conflict");
      }
     }
    }
    journal.running(monitorTicket,result!=null,System.currentTimeMillis());
    taskNotice.phase(taskTicket,result!=null?"ใช้ผลเดิม":"กำลังประมวลผล");
    if(result==null){
    CreatorProjectStore images=new CreatorProjectStore(new File(getFilesDir(),"creator-projects-v1"));
    CreatorProjectStore rigs=new CreatorProjectStore(new File(getFilesDir(),"rig-drafts-v1"),RigDraftArchive.MAX_ARCHIVE);
    result=HubLocalCommands.execute(lease.request,System.currentTimeMillis()/1000,images,rigs,new HubLocalCommands.Models(){
     public java.util.List<String> ids(){return java.util.Collections.emptyList();}
     public JSONObject iki(String op,JSONObject args,java.util.function.BooleanSupplier allow)throws Exception{
      if(!BuildConfig.IKI_CREATOR_ENABLED||!allow.getAsBoolean())throw new IOException("Iki creator unavailable");
      boolean agent=HubLocalCommands.ikiAgentSupported(directHealth,id);
      boolean agentWrite=HubLocalCommands.ikiAgentWriteSupported(directHealth,id);
      int rigLevel=HubLocalCommands.ikiRigLevel(directHealth,id);
      boolean advanced=rigLevel>=1,detailed=rigLevel>=2,transfer=rigLevel>=3,template=rigLevel>=4,pose=rigLevel>=5,physics=rigLevel>=6,crop=rigLevel>=7,replace=rigLevel>=8,optimize=rigLevel>=9;
      boolean repair=HubLocalCommands.ikiFoldRepairSupported(directHealth,id);
      boolean checkpoint=HubLocalCommands.ikiAgentCheckpointSupported(directHealth,id);
      if(HubLocalCommands.ikiAgentOperation(op)){
       if(!agent)throw new IOException("Iki agent capability not negotiated");
       if("iki.agent_checkpoint".equals(op)){
        if(!checkpoint)throw new IOException("Agent checkpoint capability not negotiated");
        HubLocalCommands.Request original=HubLocalCommands.checkpointOriginal(args);
        if(HubLocalCommands.ikiRequiresPublish(original.op)&&!credentials.publishGranted())throw new IOException("Publication permission required");
        boolean recoveryReview=args.has("recovery_review_sha256");
        if(recoveryReview&&!HubQueueContract.recoveryReviewSupported(directHealth,id))throw new IOException("Recovery review capability not negotiated");
        boolean repairPreview=args.has("recovery_repair_preview"),visualPreview=args.has("recovery_visual_preview");
        if(visualPreview&&!HubQueueContract.recoveryVisualPreviewSupported(directHealth,id))throw new IOException("Recovery visual preview capability not negotiated");
        JSONObject visual=visualPreview?args.getJSONObject("recovery_visual_preview"):null;
        if(visual!=null&&visual.has("view")&&!HubLocalCommands.ikiReviewViewSupported(directHealth,id))throw new IOException("Review view not negotiated");
        if(repairPreview&&!HubQueueContract.recoveryRepairPreviewSupported(directHealth,id))throw new IOException("Recovery repair preview capability not negotiated");
        boolean durableCheckpoint=HubQueueContract.mutationBeginSupported(directHealth,id);
        HubQueueContract.AbortAuthorization abort=HubQueueContract.abortAuthorization(reply,directHealth,id,lease,original,System.currentTimeMillis()/1000);
        JSONObject report=durableCheckpoint?replay.checkpointDurable(id,HubQueueContract.CREATOR,original,System.currentTimeMillis()/1000,HubQueueContract.epoch(directHealth,"permission_epoch"),HubQueueContract.epoch(directHealth,"module_epoch"),(candidate,marker)->verifyMutationCommit(original,candidate,marker,()->allow.getAsBoolean()&&(!HubLocalCommands.ikiRequiresPublish(original.op)||credentials.publishGranted())),abort,abort!=null?slot->{if(!allow.getAsBoolean()||!credentials.publishGranted())return false;try{ModelLibrary.requireUnusedIkiSlot(HubQueueService.this,slot);return allow.getAsBoolean()&&credentials.publishGranted();}catch(Exception unavailable){return false;}}:null):replay.checkpoint(id,HubQueueContract.CREATOR,original,System.currentTimeMillis()/1000);
        if(HubQueueContract.recoveryDraftSupported(directHealth,id)&&"iki.create".equals(original.op)&&report.has("binding")&&!"never_started".equals(report.optString("state"))&&!"completed".equals(report.optString("state"))){
         // Read current disk proof only after the existing journal verified
         // exact request, installation, epochs and retention. Never infer
         // the original model's commit state from a private draft.
         java.util.function.BooleanSupplier draftAllowed=()->allow.getAsBoolean()&&credentials.publishGranted();
         try{
          String source=original.args.getString("source_sha256"),binding=HubQueueContract.recoveryDraftBinding(id,original,report.getJSONObject("binding"));
          IkiDraftStore store=new IkiDraftStore(new File(getFilesDir(),"iki-rig-draft-v1"));
          File sourceRoot=new File(getFilesDir(),"iki-source-v1");
          if(visualPreview&&!visual.has("pose")){
           // Cached chunk requests never open a WebView. Verify the
           // exact immutable archive once under the existing draft lock.
           // A concurrent local replacement cannot interleave this read.
           store.readMatchingRecovery(source,binding,args.getString("recovery_review_sha256"),draftAllowed,draft->{
            IkiLayerBundle.verified(sourceRoot,source);
            if(!draftAllowed.getAsBoolean())throw new IOException("Recovery review permission");
            String key=HubPreviewContract.recoveryKey(binding,draft.hash);
            JSONObject image=ikiPreviewCache.read(key,1,visual.getString("preview_sha256"),visual.getInt("offset"),System.currentTimeMillis()/1000);
            report.put("recovery_visual_preview",recoveryVisualEvidence(draft,image,visual));
            report.put("recovery_draft",recoveryDraftEvidence(draft));
            return image;
           });
          }else{
          IkiDraftStore.Draft draft=store.matchingRecovery(source,binding,recoveryReview?args.getString("recovery_review_sha256"):null,draftAllowed);
          if(draft!=null){
           IkiLayerBundle.verified(sourceRoot,source);
           if(recoveryReview){
            if(!args.getString("recovery_review_sha256").equals(draft.hash)||!draftAllowed.getAsBoolean())throw new IOException("Recovery review revision conflict");
            // The existing read-only split editor has no library writer.
            // Recheck current pointer, exact bytes and source after review.
            JSONObject review=null;
            byte[] png=null;
            String visualKey=visualPreview?HubPreviewContract.recoveryKey(binding,draft.hash):null;
            if(visualPreview){
             png=IkiRemoteEditor.preview(HubQueueService.this,draft.file,visual.getJSONObject("pose"),visual.optJSONObject("view"),true,draftAllowed);
            }else review=repairPreview?IkiRemoteEditor.previewFoldRepair(HubQueueService.this,draft.file,args.getJSONObject("recovery_repair_preview"),draftAllowed):IkiRemoteEditor.agent(HubQueueService.this,draft.file,true,draftAllowed);
            IkiDraftStore.Draft after=store.matchingRecovery(source,binding,draftAllowed);
            IkiLayerBundle.verified(sourceRoot,source);
            if(after==null||!after.file.equals(draft.file)||!after.hash.equals(draft.hash)||!draftAllowed.getAsBoolean())throw new IOException("Recovery draft changed");
            if(visualPreview){
             long now=System.currentTimeMillis()/1000;
             JSONObject image=ikiPreviewCache.put(visualKey,1,png,now);
             report.put("recovery_visual_preview",recoveryVisualEvidence(draft,image,visual));
            }else report.put(repairPreview?"recovery_repair_preview":"recovery_review",new JSONObject().put("protocol",repairPreview?HubQueueContract.RECOVERY_REPAIR_PREVIEW:HubQueueContract.RECOVERY_REVIEW).put("draft_sha256",draft.hash).put("report",review).put("read_only",true).put("review_required",true));
           }
           if(draftAllowed.getAsBoolean())report.put("recovery_draft",recoveryDraftEvidence(draft));
          }
          }
         }catch(Exception unavailable){
          if(recoveryReview)throw new IOException("Recovery review unavailable",unavailable);
          // No positive proof; leave ordinary checkpoint unchanged.
         }
        }
        if(recoveryReview&&!report.has(visualPreview?"recovery_visual_preview":repairPreview?"recovery_repair_preview":"recovery_review"))throw new IOException("Matching recovery draft unavailable");
        if(!allow.getAsBoolean()||(HubLocalCommands.ikiRequiresPublish(original.op)&&!credentials.publishGranted()))throw new IOException("Checkpoint permission revoked");
        return report.put("checkpoint_protocol",durableCheckpoint?HubQueueContract.CHECKPOINT_V2:HubLocalCommands.AGENT_CHECKPOINT_PROTOCOL);
       }
       if("iki.agent_list".equals(op)){
        ArrayList<String> ids=new ArrayList<>();for(String model:ModelLibrary.ids(HubQueueService.this))if(ModelLibrary.iki(model))ids.add(model);
        int offset=args.getInt("offset");JSONArray rows=new JSONArray();
        for(int i=offset;i<Math.min(ids.size(),offset+16);i++){
         if(!allow.getAsBoolean())throw new IOException("Permission");
         String model=ids.get(i);File file=ModelLibrary.ikiFile(HubQueueService.this,model);
         boolean split=IkiSplitModel.isArchive(file);
         rows.put(new JSONObject().put("model_id",model).put("sha256",ModelLibrary.runtimeRightsHash(HubQueueService.this,model)).put("bytes",file.length()).put("storage",split?"split":"embedded").put("hash_verified",false).put("edit_candidate",credentials.publishGranted()&&(!split||agentWrite)));
        }
        JSONObject result=new JSONObject().put("agent_protocol",HubLocalCommands.AGENT_PROTOCOL).put("models",rows).put("total",ids.size()).put("next_offset",offset+16<ids.size()?offset+16:JSONObject.NULL).put("image_inference","not_verified").put("split_edit",agentWrite&&credentials.publishGranted()?"candidate":"not_available").put("device_qa","not_verified");
        if(HubQueueContract.nativeReadinessSupported(directHealth,id))result.put("native_readiness",new JSONObject().put("protocol",HubQueueContract.NATIVE_READINESS).put("package",getPackageName()).put("version",BuildConfig.VERSION_NAME).put("version_code",BuildConfig.VERSION_CODE).put("creator_granted",credentials.creatorGranted()).put("publish_granted",credentials.publishGranted()).put("write_protocol_negotiated",agentWrite).put("rig_level",rigLevel).put("scoped_abort_negotiated",HubQueueContract.scopedAbortSupported(directHealth,id)));
        if(offset==0&&HubLocalCommands.ikiInboxBatchSupported(directHealth,id))result.put("inbox_batch_protocol",HubLocalCommands.INBOX_BATCH_PROTOCOL);
        if(offset==0&&HubDirectSession.batchGetEnabled(directHealth,id))result.put("direct_get_batch_protocol",HubDirectSession.BATCH_GET_PROTOCOL);
        if(offset==0&&HubLocalCommands.ikiIntegratedReviewSupported(directHealth,id))result.put("integrated_review_protocol",HubLocalCommands.INTEGRATED_REVIEW_PROTOCOL);
        if(offset==0&&HubLocalCommands.ikiCapacitySupported(directHealth,id)){
         JSONObject capacity=new JSONObject().put("protocol",HubLocalCommands.CAPACITY_PROTOCOL)
           .put("inbox",new HubAssetInbox(new File(getFilesDir(),"connect-assets-v1"),id,HubQueueContract.diskCapacitySupported(directHealth,id)).inventory(allow))
           .put("source_archive",IkiLayerBundle.inventory(new File(getFilesDir(),"iki-source-v1"),allow,HubQueueContract.diskCapacitySupported(directHealth,id)))
           .put("high_resource_profile",IkiCreatorActivity.highResources(HubQueueService.this))
           .put("request_bytes",HubLocalCommands.MAX_REQUEST).put("max_edits",16)
           .put("crop_pixels",IkiLayerBundle.PIXELS).put("virtual_work_pixels",IkiLayerBundle.FRAMED_WORK_PIXELS);
         if(!allow.getAsBoolean())throw new IOException("Permission");
         result.put("capacity",capacity);
        }
        return result;
       }
       String model=args.getString("model_id"),hash=args.getString("sha256");File file=ModelLibrary.ikiFile(HubQueueService.this,model);
       if(!hash.equals(ModelLibrary.runtimeRightsHash(HubQueueService.this,model))||!hash.equals(MeshRevision.hashIkiFile(file))||!allow.getAsBoolean())throw new IOException("Agent model revision conflict");
       boolean integrated="iki.integrated_review".equals(op);
       if(integrated&&!HubLocalCommands.ikiIntegratedReviewSupported(directHealth,id))throw new IOException("Integrated review capability not negotiated");
       JSONObject combined=integrated?IkiRemoteEditor.integratedReview(HubQueueService.this,file,args,allow,done->taskNotice.measure(taskTicket,done,2,"steps")):null;
       JSONObject report=integrated?combined.getJSONObject("report"):IkiRemoteEditor.agent(HubQueueService.this,file,"iki.agent_review".equals(op),allow);
       if(!allow.getAsBoolean()||!hash.equals(ModelLibrary.runtimeRightsHash(HubQueueService.this,model))||!hash.equals(MeshRevision.hashIkiFile(file))||!allow.getAsBoolean())throw new IOException("Agent model changed or permission revoked");
       boolean split=IkiSplitModel.isArchive(file),canEdit=credentials.publishGranted()&&(!split||agentWrite);
       boolean repairReady=repair&&canEdit&&"sbrIkiLocalFoldRepair".equals(report.optString("localFoldRepair"));
       JSONObject registry=new JSONObject().put("edit_operations",canEdit?HubLocalCommands.ikiEditTypes(advanced,detailed,transfer,template,pose,physics,crop,replace,optimize,repairReady):new JSONArray()).put("fold_repair_negotiated",repairReady).put("hair_optimize_negotiated",optimize&&canEdit).put("hair_replace_negotiated",replace&&canEdit).put("hair_crop_negotiated",crop&&canEdit).put("physics_rig_negotiated",physics&&canEdit).put("pose_rig_negotiated",pose&&canEdit).put("template_rig_negotiated",template&&canEdit).put("transfer_rig_negotiated",transfer&&canEdit).put("detailed_rig_negotiated",detailed&&canEdit).put("advanced_rig_negotiated",advanced&&canEdit).put("split_write_negotiated",agentWrite).put("publish_granted",credentials.publishGranted()).put("image_inference","not_verified").put("preview","static_pose").put("requires_actual_native_receipt",true).put("checkpoint_negotiated",checkpoint);
       if(HubLocalCommands.ikiReviewViewSupported(directHealth,id)&&report.optJSONObject("reviewView")!=null)registry.put("review_view_protocol",HubLocalCommands.REVIEW_VIEW_PROTOCOL);
       if(HubLocalCommands.ikiPreviewBatchSupported(directHealth,id))registry.put("preview_batch_protocol",HubLocalCommands.PREVIEW_BATCH_PROTOCOL);
       if(HubLocalCommands.ikiMotionPreviewSupported(directHealth,id))registry.put("motion_preview_protocol",HubLocalCommands.MOTION_PREVIEW_PROTOCOL);
       if(HubLocalCommands.ikiIntegratedReviewSupported(directHealth,id))registry.put("integrated_review_protocol",HubLocalCommands.INTEGRATED_REVIEW_PROTOCOL);
       if(HubDirectSession.ikiPreviewEnabled(directHealth,id))registry.put("preview_direct_protocol",HubDirectSession.IKI_PREVIEW_PROTOCOL);
       JSONObject agentResult=new JSONObject().put("agent_protocol",HubLocalCommands.AGENT_PROTOCOL).put("model_id",model).put("model_sha256",hash).put("storage",split?"split":"embedded").put("report",report).put("native_registry",registry).put("active_model_changed",false);
       if(integrated)agentResult.put("integrated_review_protocol",HubLocalCommands.INTEGRATED_REVIEW_PROTOCOL).put("motion_protocol",HubLocalCommands.MOTION_PREVIEW_PROTOCOL).put("motion_evidence",combined.getJSONObject("motion_evidence")).put("physics_simulated",true).put("visual_review","required");
       return agentResult;
      }
      if("iki.list".equals(op)){
       ArrayList<String> ids=new ArrayList<>();for(String model:ModelLibrary.ids(HubQueueService.this))if(ModelLibrary.iki(model)&&(agent||!IkiSplitModel.isArchive(ModelLibrary.ikiFile(HubQueueService.this,model))))ids.add(model);
       int offset=args.getInt("offset");JSONArray rows=new JSONArray();for(int i=offset;i<Math.min(ids.size(),offset+16);i++){if(!allow.getAsBoolean())throw new IOException("Permission");String model=ids.get(i);rows.put(new JSONObject().put("model_id",model).put("sha256",ModelLibrary.runtimeRightsHash(HubQueueService.this,model)).put("bytes",ModelLibrary.ikiFile(HubQueueService.this,model).length()));}
       return new JSONObject().put("models",rows).put("total",ids.size()).put("next_offset",offset+16<ids.size()?offset+16:JSONObject.NULL);
      }
      if("iki.inspect".equals(op)){
       String model=args.getString("model_id"),hash=args.getString("sha256");File file=ModelLibrary.ikiFile(HubQueueService.this,model);
       if(!allow.getAsBoolean()||!hash.equals(ModelLibrary.runtimeRightsHash(HubQueueService.this,model))||!hash.equals(MeshRevision.hashIkiFile(file)))throw new IOException("Model revision conflict");
       JSONObject m;
       if(IkiSplitModel.isArchive(file)){
        if(!agent)throw new IOException("Split model requires negotiated agent protocol");
        try(IkiSplitModel archive=IkiSplitModel.open(file,()->!allow.getAsBoolean())){
         archive.requireDeviceBudget(IkiCreatorActivity.highResources(HubQueueService.this));
         m=archive.modelMetadata();
        }
       }else{
        IkiBackupGuard.validate(file);
        byte[] bytes=java.nio.file.Files.readAllBytes(file.toPath());
        if(!hash.equals(MeshRevision.hashIkiModel(new ByteArrayInputStream(bytes))))throw new IOException("Model changed");
        m=new JSONObject(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
       }
       if(!allow.getAsBoolean()||!hash.equals(ModelLibrary.runtimeRightsHash(HubQueueService.this,model))||!hash.equals(MeshRevision.hashIkiFile(file)))throw new IOException("Model changed or permission");
       JSONArray parts=m.getJSONArray("parts"),rows=new JSONArray();
       int offset=args.getInt("offset");for(int i=offset;i<Math.min(parts.length(),offset+16);i++){JSONObject part=parts.getJSONObject(i);rows.put(new JSONObject().put("id",part.getString("id")).put("width",part.getDouble("width")).put("height",part.getDouble("height")).put("order",part.getDouble("order")).put("deformer",part.optString("deformer","")));}
       JSONObject result=new JSONObject().put("model_id",model).put("sha256",hash).put("canvas",m.getJSONObject("canvas")).put("parts",rows).put("part_count",parts.length()).put("parameter_count",m.getJSONArray("parameters").length()).put("next_offset",offset+16<parts.length()?offset+16:JSONObject.NULL);
       String source=ModelLibrary.ikiSourceHash(HubQueueService.this,model);if(source!=null)result.put("source_sha256",source);return result;
      }
      if("iki.inbox_status".equals(op)){
       if(!HubLocalCommands.ikiInboxBatchSupported(directHealth,id))throw new IOException("Iki Hub capability not negotiated");
       JSONArray assets=args.getJSONArray("assets");
       taskNotice.phase(taskTicket,"ตรวจ Layer ใน Inbox เป็นชุด");
       return new HubAssetInbox(new File(getFilesDir(),"connect-assets-v1"),id,HubQueueContract.diskCapacitySupported(directHealth,id)).statusBatch(assets,allow,HubCreatorPixels::validateDirectPng,done->taskNotice.measure(taskTicket,done,assets.length(),"steps"));
      }
      if("iki.prepare_layers".equals(op)){
       boolean framed=args.has("canvas");
       if(framed&&!HubLocalCommands.ikiFramedSupported(directHealth,id))throw new IOException("Framed layers capability not negotiated");
       IkiLayerBundle.Framed frames=framed?IkiLayerBundle.framedManifest(args):null;
       Map<String,String> manifest=new TreeMap<>();JSONArray list=args.getJSONArray("layers");for(int i=0;i<list.length();i++){JSONObject row=list.getJSONObject(i);manifest.put(row.getString("name"),row.getString("sha256"));}
       File temp=File.createTempFile("iki-remote-",".json",getCacheDir());
       try{
        HubAssetInbox inbox=new HubAssetInbox(new File(getFilesDir(),"connect-assets-v1"),id,HubQueueContract.diskCapacitySupported(directHealth,id));
        if(framed)inbox.writeIkiFramedBundle(temp,frames,allow);
        else inbox.writeIkiBundle(temp,manifest,allow);
        if(!allow.getAsBoolean())throw new IOException("Permission");
        String hash=MeshRevision.hashIkiSource(new FileInputStream(temp));
        JSONObject result=new JSONObject().put("source_sha256",hash).put("layers",manifest.size()).put("bytes",temp.length()).put("rig_created",false);
        if(framed)result.put("format","sbrlayers/2").put("canvas",new JSONObject().put("width",frames.width).put("height",frames.height)).put("framed_layers_protocol",HubLocalCommands.FRAMED_PROTOCOL);
        if(durable)replay.stageCommit(id,scope,lease.request,mutationEnvelope(lease.request,result));
        if(!allow.getAsBoolean()||!hash.equals(IkiLayerBundle.retain(new File(getFilesDir(),"iki-source-v1"),temp,HubQueueContract.diskCapacitySupported(directHealth,id)))||!allow.getAsBoolean())throw new IOException("Source commit or permission");
        return result;
       }finally{temp.delete();}
      }
      if("iki.source_verify".equals(op)){
       if(!HubLocalCommands.ikiSourceProofSupported(directHealth,id))throw new IOException("Source proof capability not negotiated");
       File root=new File(getFilesDir(),"iki-source-v1");String sourceHash=args.getString("source_sha256");
       if(HubQueueContract.mutationBeginSupported(directHealth,id))return IkiLayerBundle.proveRetainedDetailed(root,sourceHash,allow);
       return IkiLayerBundle.proveRetained(root,sourceHash,allow);
      }
      if("iki.motion_preview".equals(op)||"iki.motion_review".equals(op)){
       if(!HubLocalCommands.ikiMotionPreviewSupported(directHealth,id))throw new IOException("Motion capability not negotiated");
       String model=args.getString("model_id"),hash=args.getString("sha256");File file=ModelLibrary.ikiFile(HubQueueService.this,model);
       if(!allow.getAsBoolean()||!hash.equals(ModelLibrary.runtimeRightsHash(HubQueueService.this,model))||!hash.equals(MeshRevision.hashIkiFile(file)))throw new IOException("Motion revision conflict");
       boolean preview="iki.motion_preview".equals(op);
       IkiRemoteEditor.MotionFrame frame=preview?IkiRemoteEditor.motionPreview(HubQueueService.this,file,args,allow):null;
       JSONObject report=preview?frame.evidence:IkiRemoteEditor.motionReview(HubQueueService.this,file,args,allow);
       if(!allow.getAsBoolean()||!hash.equals(ModelLibrary.runtimeRightsHash(HubQueueService.this,model))||!hash.equals(MeshRevision.hashIkiFile(file))||!allow.getAsBoolean())throw new IOException("Motion revision or permission");
       JSONObject result=preview?ikiPreviewCache.put(MeshRevision.hash(model+"\\n"+hash),1,frame.png,System.currentTimeMillis()/1000):new JSONObject();
       return result.put("model_id",model).put("model_sha256",hash).put("motion_protocol",HubLocalCommands.MOTION_PREVIEW_PROTOCOL)
         .put("motion_evidence",report).put("physics_simulated",true).put("visual_review","required").put("active_model_changed",false);
      }
      if("iki.preview".equals(op)||"iki.preview_batch".equals(op)||"iki.preview_read".equals(op)){
       String model=args.getString("model_id"),hash=args.getString("sha256");File file;JSONObject view=args.optJSONObject("view");
       try(HubDiagnosticTrace.Span capability=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_PREVIEW_CAPABILITY)){
        if(!"sbr-iki-editor/1".equals(directHealth.optString("avatar_iki_protocol")))throw new IOException("Iki Hub capability not negotiated");
        if("iki.preview_batch".equals(op)&&!HubLocalCommands.ikiPreviewBatchSupported(directHealth,id))throw new IOException("Iki Hub capability not negotiated");
        if(view!=null&&!HubLocalCommands.ikiReviewViewSupported(directHealth,id))throw new IOException("Review view not negotiated");capability.ok();
       }
       try(HubDiagnosticTrace.Span identity=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_PREVIEW_IDENTITY)){
        if(!allow.getAsBoolean())throw new IOException("Iki preview permission");
        file=ModelLibrary.ikiFile(HubQueueService.this,model);
        if(IkiSplitModel.isArchive(file)&&!agent)throw new IOException("Split model requires negotiated agent protocol");
        if(!hash.equals(ModelLibrary.runtimeRightsHash(HubQueueService.this,model))||!hash.equals(MeshRevision.hashIkiFile(file)))throw new IOException("Iki revision conflict");
        if(!allow.getAsBoolean())throw new IOException("Iki preview permission");identity.ok();
       }
       String key=MeshRevision.hash(model+"\n"+hash);long now=System.currentTimeMillis()/1000;
       if("iki.preview_read".equals(op)){
        try(HubDiagnosticTrace.Span cache=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_PREVIEW_CACHE)){
         JSONObject result=ikiPreviewCache.read(key,1,args.getString("preview_sha256"),args.getInt("offset"),now).put("model_id",model).put("model_sha256",hash);cache.ok();return result;
        }
       }
       boolean batch="iki.preview_batch".equals(op);
       JSONObject batchResult=batch?IkiRemoteEditor.previewBatch(HubQueueService.this,file,args.getJSONArray("poses"),view,agent,key,ikiPreviewCache,allow,done->taskNotice.measure(taskTicket,done,args.optJSONArray("poses").length(),"steps")):null;
       byte[] png=batch?null:IkiRemoteEditor.preview(HubQueueService.this,file,args.getJSONObject("pose"),view,agent,allow);
       try(HubDiagnosticTrace.Span identity=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_PREVIEW_RECHECK)){
        if(!allow.getAsBoolean())throw new IOException("Iki preview permission");
        if(!hash.equals(ModelLibrary.runtimeRightsHash(HubQueueService.this,model))||!hash.equals(MeshRevision.hashIkiFile(file)))throw new IOException("Iki revision conflict");
        if(!allow.getAsBoolean())throw new IOException("Iki preview permission");identity.ok();
       }
       if(batch){
        batchResult.put("model_id",model).put("model_sha256",hash);
        if(view!=null)batchResult.put("view",view).put("review_view_protocol",HubLocalCommands.REVIEW_VIEW_PROTOCOL);
        return batchResult;
       }
       try(HubDiagnosticTrace.Span cache=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_PREVIEW_CACHE)){
        JSONObject preview=ikiPreviewCache.put(key,1,png,System.currentTimeMillis()/1000).put("model_id",model).put("model_sha256",hash).put("pose",args.getJSONObject("pose")).put("physics_simulated",false);
        if(view!=null)preview.put("view",view).put("review_view_protocol",HubLocalCommands.REVIEW_VIEW_PROTOCOL);
        cache.bytes(png.length);cache.ok();return preview;
       }
      }
      if(HubLocalCommands.ikiPublishesRecovery(op)){
       if(!durable||modelSlot==null||!HubQueueContract.recoveryPublishSupported(directHealth,id))throw new IOException("Durable recovery publication not negotiated");
       java.util.function.BooleanSupplier publish=()->allow.getAsBoolean()&&credentials.publishGranted()&&receiptAllowed(lease,true);
       if(!publish.getAsBoolean())throw new IOException("Recovery publication permission");
       HubLocalCommands.Request original=HubLocalCommands.recoveryPublishOriginal(args);
       long permission=HubQueueContract.epoch(directHealth,"permission_epoch"),module=HubQueueContract.epoch(directHealth,"module_epoch");
       JSONObject origin=replay.recoveryPublicationOrigin(id,scope,original,System.currentTimeMillis()/1000,permission,module);
       String source=original.args.getString("source_sha256"),binding=HubQueueContract.recoveryDraftBinding(id,original,origin),hash=args.getString("draft_sha256");
       IkiDraftStore store=new IkiDraftStore(new File(getFilesDir(),"iki-rig-draft-v1"));
       IkiDraftStore.Draft expected=store.matchingRecovery(source,binding,publish);
       if(expected==null||!hash.equals(expected.hash))throw new IOException("Recovery publication revision conflict");
       File sourceRoot=new File(getFilesDir(),"iki-source-v1");IkiLayerBundle.verified(sourceRoot,source);
       ModelLibrary.requireUnusedIkiSlot(HubQueueService.this,modelSlot);
       File dir=new File(getFilesDir(),"models");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Model directory");
       File temp=File.createTempFile("iki-remote-",".tmp",dir);
       try{
        // Publish the exact archive that was visually reviewed, not a
        // regenerated rig or a reserialized approximation.
        store.copyRecoveryForPublication(expected,temp,publish);
        if(!IkiSplitModel.isArchive(temp)||!hash.equals(MeshRevision.hashIkiFile(temp)))throw new IOException("Recovery publication archive");
        taskNotice.phase(taskTicket,"ตรวจ Recovery Draft ก่อนบันทึกโมเดล");
        JSONObject quality=IkiRemoteEditor.agent(HubQueueService.this,temp,true,publish);
        if(!"passed".equals(quality.optString("geometry"))||quality.optInt("issueCount",-1)!=0||quality.optInt("testedPoses",0)<1||quality.optBoolean("issueDetailsTruncated",true))throw new IOException("Recovery publication quality not proven");
        int poses=quality.getInt("testedPoses");
        JSONObject body=ikiMutationBody(modelSlot,hash,source,null,null,true).put("recovery_publish_protocol",HubQueueContract.RECOVERY_PUBLISH).put("original_request_id",original.id).put("draft_sha256",hash).put("visual_review_sha256",args.getString("visual_review_sha256")).put("tested_poses",poses).put("draft_retained",true);
        ModelLibrary.IkiCommitIntent intent=(model,actualHash)->{
         if(!modelSlot.equals(model)||!hash.equals(actualHash)||!publish.getAsBoolean())throw new IOException("Recovery publication identity");
         IkiDraftStore.Draft current=store.matchingRecovery(source,binding,publish);
         if(current==null||!current.file.equals(expected.file)||!hash.equals(current.hash))throw new IOException("Recovery draft changed");
         replay.recoveryPublicationOrigin(id,scope,original,System.currentTimeMillis()/1000,permission,module);
         return replay.stageCommit(id,scope,lease.request,mutationEnvelope(lease.request,body));
        };
        taskNotice.phase(taskTicket,"บันทึกโมเดลจาก Recovery Draft");
        String model=ModelLibrary.storeIki(HubQueueService.this,temp,credentials.publishRights(),null,null,source,publish,intent,modelSlot);
        if(!modelSlot.equals(model))throw new IOException("Recovery publication slot");
        return body;
       }finally{temp.delete();}
      }
      if(HubLocalCommands.ikiWritesRecovery(op)){
       if(!durable||!HubQueueContract.recoveryRepairSupported(directHealth,id))throw new IOException("Durable recovery repair not negotiated");
       java.util.function.BooleanSupplier publish=()->allow.getAsBoolean()&&credentials.publishGranted()&&receiptAllowed(lease,true);
       if(!publish.getAsBoolean())throw new IOException("Recovery repair permission");
       HubLocalCommands.Request original=HubLocalCommands.recoveryRepairOriginal(args);
       JSONObject origin=replay.checkpointDurable(id,scope,original,System.currentTimeMillis()/1000,HubQueueContract.epoch(directHealth,"permission_epoch"),HubQueueContract.epoch(directHealth,"module_epoch"));
       if(!"started".equals(origin.optString("state"))||!origin.has("binding"))throw new IOException("Original Create recovery not proven");
       String source=original.args.getString("source_sha256"),binding=HubQueueContract.recoveryDraftBinding(id,original,origin.getJSONObject("binding"));
       IkiDraftStore store=new IkiDraftStore(new File(getFilesDir(),"iki-rig-draft-v1"));
       File sourceRoot=new File(getFilesDir(),"iki-source-v1");
       IkiDraftStore.Draft expected=store.matchingRecovery(source,binding,publish);
       if(expected==null||!expected.hash.equals(args.getString("draft_sha256")))throw new IOException("Recovery repair revision conflict");
       IkiLayerBundle.verified(sourceRoot,source);
       File staged=store.stage();
       try{
        taskNotice.phase(taskTicket,"ซ่อม Recovery Draft / ตรวจ Mesh");
        JSONObject prepared=IkiRemoteEditor.stageRecoveryRepair(HubQueueService.this,expected,staged,args.getJSONObject("edit"),publish);
        String hash=prepared.getString("candidate_sha256");
        if(!expected.hash.equals(prepared.getString("before_sha256"))||!MeshRevision.validHash(hash)||hash.equals(expected.hash)||prepared.getLong("bytes")!=staged.length()||!publish.getAsBoolean())throw new IOException("Recovery repair candidate identity");
        IkiLayerBundle.verified(sourceRoot,source);
        // Keep the receipt small; full local geometry was checked before staging.
        JSONObject body=new JSONObject().put("protocol",HubQueueContract.RECOVERY_REPAIR).put("original_request_id",original.id).put("source_sha256",source).put("recovery_binding",binding).put("before_sha256",expected.hash).put("draft_sha256",hash).put("bytes",staged.length()).put("tested_poses",prepared.getJSONObject("geometry").getInt("testedPoses")).put("review_required",true).put("model_published",false);
        String marker=replay.stageCommit(id,scope,lease.request,mutationEnvelope(lease.request,body));
        IkiDraftStore.Draft committed=store.commitRepairedRecovery(staged,expected,hash,marker,publish);
        if(!hash.equals(committed.hash)||!marker.equals(committed.repairMarker)||!publish.getAsBoolean())throw new IOException("Recovery repair commit proof");
        return body;
       }finally{staged.delete();}
      }
      if(HubLocalCommands.ikiWritesModel(op)){
       if(!"sbr-iki-editor/1".equals(directHealth.optString("avatar_iki_protocol")))throw new IOException("Iki Hub capability not negotiated");
       java.util.function.BooleanSupplier publish=()->allow.getAsBoolean()&&credentials.publishGranted();
       if(!publish.getAsBoolean())throw new IOException("Publication permission required");
       boolean create="iki.create".equals(op);String parent=create?null:args.getString("model_id"),parentHash=create?null:args.getString("sha256");
       JSONArray edits=create?new JSONArray():args.getJSONArray("edits");
       HubLocalCommands.requireAdvancedCapability(edits,advanced,detailed,transfer,template,pose,physics,crop,replace,optimize,repair);
       String source=create?args.getString("source_sha256"):ModelLibrary.ikiSourceHash(HubQueueService.this,parent);
       File input;taskNotice.phase(taskTicket,"ตรวจ Source / Model");
       try(HubDiagnosticTrace.Span inputTrace=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_SOURCE)){input=create?IkiLayerBundle.verified(new File(getFilesDir(),"iki-source-v1"),source):ModelLibrary.ikiFile(HubQueueService.this,parent);inputTrace.ok();}
       if(!create&&IkiSplitModel.isArchive(input)&&!agentWrite)throw new IOException("Split model requires negotiated write protocol");
       if(!create&&(!parentHash.equals(ModelLibrary.runtimeRightsHash(HubQueueService.this,parent))||!parentHash.equals(MeshRevision.hashIkiFile(input))))throw new IOException("Iki revision conflict");
       if(modelSlot!=null)ModelLibrary.requireUnusedIkiSlot(HubQueueService.this,modelSlot);
       File dir=new File(getFilesDir(),"models");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Model directory");
       File temp=File.createTempFile("iki-remote-",".tmp",dir);
       try{
        taskNotice.phase(taskTicket,"นำเข้า Layer / สร้างและส่งออกโมเดล");
        String recoveryBinding=create&&durable&&agentWrite?HubQueueContract.recoveryDraftBinding(id,lease.request,HubQueueContract.mutationBinding(reply,directHealth,id,lease)):null;
        IkiRemoteEditor.render(HubQueueService.this,input,create,edits,temp,agentWrite,advanced,detailed,transfer,template,pose,physics,crop,replace,optimize,repair,replace?new HubAssetInbox(new File(getFilesDir(),"connect-assets-v1"),id,HubQueueContract.diskCapacitySupported(directHealth,id)):null,recoveryBinding!=null?source:null,recoveryBinding,publish);
        if(IkiSplitModel.isArchive(temp)!=agentWrite||!publish.getAsBoolean())throw new IOException("Unexpected output or publication permission");
        String hash=MeshRevision.hashIkiFile(temp);
        ModelLibrary.IkiCommitIntent intent=durable?(model,actualHash)->{
         if(!hash.equals(actualHash)||!publish.getAsBoolean())throw new IOException("Mutation render identity or permission");
         return replay.stageCommit(id,scope,lease.request,mutationEnvelope(lease.request,ikiMutationBody(model,hash,source,parent,parentHash,agentWrite)));
        }:null;
        String model;taskNotice.phase(taskTicket,"ตรวจและบันทึกโมเดล");
        try(HubDiagnosticTrace.Span storeTrace=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.IKI_STORE)){model=ModelLibrary.storeIki(HubQueueService.this,temp,credentials.publishRights(),parent,parentHash,source,publish,intent,modelSlot);storeTrace.ok();}
        return ikiMutationBody(model,hash,source,parent,parentHash,agentWrite);
       }finally{temp.delete();}
      }
      throw new IOException("Iki operation unavailable");
     }
     public MeshImportReview inspect(String id)throws Exception{throw new IOException("Legacy model inspect retired; use iki.inspect");}
     public JSONObject assetTransfer(String op,JSONObject args,java.util.function.BooleanSupplier permit)throws Exception{HubAssetInbox inbox=new HubAssetInbox(new File(getFilesDir(),"connect-assets-v1"),id,HubQueueContract.diskCapacitySupported(directHealth,id));String hash=args.getString("sha256");if(op.equals("asset.release"))return inbox.release(hash,permit);int total=args.getInt("total_bytes");if(!op.equals("asset.append"))return inbox.status(hash,total);try{JSONObject progress=inbox.append(hash,total,args.getInt("offset"),args.getString("base64"),permit);taskNotice.measure(taskTicket,progress.getInt("next_offset"),total,"stored");diag(DiagnosticLog.Event.HUB_LEGACY_ASSET,DiagnosticLog.Outcome.OK);return progress;}catch(Exception ex){DiagnosticLog.get(HubQueueService.this).hubError(DiagnosticLog.Event.HUB_LEGACY_ASSET,ex);throw ex;}}
    },id,HubQueueContract.CREATOR.equals(scope),()->permitted()&&credentials.creatorGranted()&&idle()&&System.currentTimeMillis()/1000<lease.request.expires);
    if(previewBatch){
     previewResultPrepared=true;
     if(!receiptAllowed(lease,true))throw new IOException("Preview batch permission");
     replay.completePreviewBatch(id,lease,previewPermission,previewModule,result);
    }else replay.complete(id,scope,lease.request,result);
    if(motionRead&&receiptAllowed(lease,true))replay.motionReceipt().remember(id,lease,motionPermission,motionModule,System.currentTimeMillis()/1000,result);
    }
    if("ok".equals(result.optString("status")))span.ok();}
   }catch(Exception|OutOfMemoryError e){
    if(e instanceof Exception)DiagnosticLog.get(this).hubError(DiagnosticLog.Event.HUB_COMMAND_EXECUTE,(Exception)e);
    else diag(DiagnosticLog.Event.HUB_COMMAND_EXECUTE,DiagnosticLog.Outcome.OOM);
    JSONObject verifiedFailure=null;
    if(previewBatch){
     // A known failed execution can record its actual error. A missing cache,
     // old lease, uncertain write of the receipt or interrupted prior batch
     // is not a new execution failure and must not replace existing evidence.
     if(freshPreviewBatch&&!previewResultPrepared&&receiptAllowed(lease,false)&&!(e instanceof InterruptedIOException)&&!(e instanceof InterruptedException)){
      try{
       JSONObject failure=HubQueueContract.failure(lease);
       replay.completePreviewBatch(id,lease,previewPermission,previewModule,failure);
       verifiedFailure=failure;
      }catch(Exception|OutOfMemoryError unverified){/* Retain pending evidence. */}
     }
     if(verifiedFailure==null){
      journal.local(monitorTicket,false,System.currentTimeMillis());
      taskNotice.finishFailed(taskTicket,"Preview รอตรวจหลักฐานเดิม · ไม่เรนเดอร์ซ้ำ");
      update("Connect รอตรวจ Receipt / ภาพเดิม · ไม่สร้าง Preview ซ้ำ");return HubWakePolicy.WAIT;
     }
    }
     if(freshDurableExecution&&HubLocalCommands.ikiWritesModel(lease.request.op)&&receiptAllowed(lease,false)){
      try{verifiedFailure=replay.failBeforeCommit(id,lease,slot->{
       if(!receiptAllowed(lease,false)||!idle())return false;
       ModelLibrary.requireUnusedIkiSlot(HubQueueService.this,slot);
       return receiptAllowed(lease,false)&&idle();
      });}catch(Exception|OutOfMemoryError unverified){/* Preserve unresolved write evidence. */}
     }
     boolean beforeAdmission=false;
     if(!mutationAdmissionAttempted&&HubReplayCache.tracked(lease.request.op)){
      try{beforeAdmission=replay.noIntent(id,lease.request);}catch(Exception unavailable){/* Cannot prove absence. */}
     }
     if(HubReplayCache.tracked(lease.request.op)&&verifiedFailure==null&&!beforeAdmission){diag(DiagnosticLog.Event.HUB_MUTATION_UNCERTAIN,DiagnosticLog.Outcome.ERROR);journal.local(monitorTicket,false,System.currentTimeMillis());taskNotice.finish(taskTicket,"คำสั่งผิดพลาด · รอตรวจหลักฐานเดิม");update("Connect รอตรวจสอบคำสั่งแก้ไข · ไม่ทำซ้ำหรือส่งผลยืนยันที่ไม่แน่นอน");return HubWakePolicy.WAIT;}
    String code="local_command_failed";
    if("iki.source_verify".equals(lease.request.op)&&HubQueueContract.mutationBeginSupported(directHealth,id)&&receiptAllowed(lease,false)){
     if(e instanceof IkiLayerBundle.SourceAbsent)code="iki_source_absent";
     else if(e instanceof IkiLayerBundle.SourceUnverifiable)code="iki_source_unverifiable";
    }
    result=verifiedFailure!=null?verifiedFailure:HubQueueContract.failure(lease,code);
   }
   diag(DiagnosticLog.Event.HUB_COMMAND_EXECUTE,"ok".equals(result.optString("status"))?DiagnosticLog.Outcome.OK:DiagnosticLog.Outcome.ERROR);
   journal.local(monitorTicket,"ok".equals(result.optString("status")),System.currentTimeMillis());
   taskNotice.phase(taskTicket,"ok".equals(result.optString("status"))?"ประมวลผลแล้ว · รอ Hub ยืนยัน":"ประมวลผลไม่สำเร็จ · รอ Hub ยืนยัน");
   if(!permitted())return HubWakePolicy.WAIT;
   if(System.currentTimeMillis()/1000>=lease.request.expires&&!completionAllowed(lease,result)){taskNotice.finishFailed(taskTicket,"คำสั่งหมดอายุ · Hub ยังไม่ยืนยันผล");update("คำสั่งหมดอายุ · ไม่ส่งผล");return 2;}
   if(!id.equals(credentials.read().getString("installation_id"))){end("การจับคู่เปลี่ยนแล้ว");return HubWakePolicy.WAIT;}
   if(!permitted())return HubWakePolicy.WAIT;
   if(HubQueueContract.CREATOR.equals(scope)&&!credentials.creatorGranted())return 2;
   if(("draft.publish".equals(lease.request.op)||HubLocalCommands.ikiRequiresPublish(lease.request.op))&&!credentials.publishGranted()&&"ok".equals(result.optString("status")))return 2;
   if(HubQueueContract.CREATOR.equals(scope)){if(permitted()&&credentials.creatorGranted()&&active==this)visibleReview=LiveCreatorReview.acceptIki(visibleReview,lease.request.op,lease.request.args,result);if(!permitted()||!credentials.creatorGranted())clearRevision();}
   stage=DiagnosticLog.Event.HUB_RECEIPT;
   diag(stage,DiagnosticLog.Outcome.START);
   final JSONObject completedResult=result;
   JSONObject receipt;
   try(HubDiagnosticTrace.Span span=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.QUEUE_RECEIPT)){
    receipt=HubTransport.complete(credential,lease,completedResult,()->completionAllowed(lease,completedResult));
    if(!HubQueueContract.acknowledged(receipt,id,lease))throw new IOException("Invalid receipt");span.ok();
   }catch(Exception unconfirmed){
    if("Hub HTTP 400".equals(unconfirmed.getMessage())&&motionRead&&"ok".equals(completedResult.optString("status"))){
     DiagnosticLog.get(this).hubError(stage,unconfirmed);emptyWakeCache.clear();
     taskNotice.finishFailed(taskTicket,"ตรวจการเคลื่อนไหวแล้ว · Hub ปฏิเสธผล (400)");
     update("Hub ปฏิเสธผล Motion (400) · รอตรวจสัญญาข้อมูล");return HubWakePolicy.WAIT;
    }
    taskNotice.finishFailed(taskTicket,"ส่งผลแล้วหรือการส่งหยุด · Hub ยังไม่ยืนยัน");throw unconfirmed;
   }
   if(motionRead)replay.motionReceipt().acknowledged(id,lease,motionPermission,motionModule,System.currentTimeMillis()/1000);
   diag(DiagnosticLog.Event.HUB_RECEIPT,DiagnosticLog.Outcome.OK);
   journal.acknowledged(monitorTicket,System.currentTimeMillis());
   sourceHandoff.acknowledged(lease.request.op,"ok".equals(completedResult.optString("status")));
   if("iki.preview_read".equals(lease.request.op)&&"ok".equals(completedResult.optString("status"))){JSONObject body=completedResult.optJSONObject("result");if(body!=null&&body.optBoolean("done"))ikiPreviewCache.delivered(body.optString("project_id"),body.optLong("revision"),body.optString("sha256"));}
   if("iki.agent_checkpoint".equals(lease.request.op)&&lease.request.args.has("recovery_visual_preview")&&"ok".equals(completedResult.optString("status"))){
    JSONObject body=completedResult.optJSONObject("result"),visualResult=body==null?null:body.optJSONObject("recovery_visual_preview"),image=visualResult==null?null:visualResult.optJSONObject("image");
    if(image!=null&&image.optBoolean("done"))ikiPreviewCache.delivered(image.optString("project_id"),image.optLong("revision"),image.optString("sha256"));
   }
   if("ok".equals(result.optString("status"))){JSONObject body=result.optJSONObject("result");if("iki.preview_batch".equals(lease.request.op)&&body!=null&&!body.optBoolean("complete"))taskNotice.finishFailed(taskTicket,"Preview บางท่าไม่สำเร็จ · Hub รับผลแล้ว");else taskNotice.finish(taskTicket,"Hub ยืนยันรับผลคำสั่งแล้ว");}else taskNotice.finishFailed(taskTicket,"คำสั่งล้มเหลว · Hub รับผลแล้ว");
   failures=0;update("Connect ทำงาน · ส่งผลคำสั่งแล้ว");return 2; // Continue an active drain only until the queue is empty.
  }catch(InterruptedException e){Thread.currentThread().interrupt();return HubWakePolicy.WAIT;}
  catch(Exception e){
   if(!permitted())return HubWakePolicy.WAIT;
   DiagnosticLog.get(this).hubError(stage,e);
   diag(DiagnosticLog.Event.HUB_QUEUE_ERROR,DiagnosticLog.Outcome.ERROR);
   emptyWakeCache.clear();
   String message=e.getMessage();
   if("Hub HTTP 401".equals(message)||"Hub HTTP 403".equals(message)||"Hub HTTP 404".equals(message)){end("Hub ปฏิเสธสิทธิ์หรือยังไม่มี API คิว");return HubWakePolicy.WAIT;}
   delivery=HubWakePolicy.Delivery.ERROR;negotiated=false;failures=Math.min(4,failures+1);
   long retry=HubWakePolicy.retry(failures);
   update(retry<0?"Connect รอ FCM / เปิดหน้า Connect ใหม่เพื่อเชื่อมต่อ":"Connect รอเครือข่าย / ตรวจ API ใหม่");
   return retry;
  }
 }
 private static JSONObject mutationEnvelope(HubLocalCommands.Request r,JSONObject body)throws Exception{
  return new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id",r.id).put("operation",r.op).put("source","android-local").put("status","ok").put("result",body);
 }
 private static JSONObject ikiMutationBody(String model,String hash,String source,String parent,String parentHash,boolean split)throws Exception{
  JSONObject body=new JSONObject().put("model_id",model).put("sha256",hash).put("source_sha256",source==null?JSONObject.NULL:source).put("active_model_changed",false).put("editor","iki").put("render_ready",true);
  if(split)body.put("storage","split").put("parent_model_id",parent==null?JSONObject.NULL:parent).put("parent_sha256",parentHash==null?JSONObject.NULL:parentHash).put("visual_review","required");
  return body;
 }
 private boolean verifyMutationCommit(HubLocalCommands.Request original,JSONObject candidate,String marker,java.util.function.BooleanSupplier allowed)throws Exception{
  if(!allowed.getAsBoolean())return false;
  JSONObject body=candidate.getJSONObject("result");
  try{
   if("iki.prepare_layers".equals(original.op)){
    // Only an intent recorded from the exact native-generated bundle may
    // prove its content-addressed commit; a legacy journal cannot use this.
    String hash=body.getString("source_sha256");
    File file=IkiLayerBundle.verified(new File(getFilesDir(),"iki-source-v1"),hash);
    return java.nio.file.Files.isRegularFile(file.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)&&file.length()==body.getLong("bytes")&&original.args.getJSONArray("layers").length()==body.getInt("layers")&&allowed.getAsBoolean();
   }
   if(HubLocalCommands.ikiPublishesRecovery(original.op)){
    HubLocalCommands.Request create=HubLocalCommands.recoveryPublishOriginal(original.args);
    String slot=HubModelSlot.derive(installation,create.id),source=create.args.getString("source_sha256"),hash=original.args.getString("draft_sha256");
    if(!slot.equals(original.args.getString("model_slot"))||!slot.equals(body.optString("model_id"))||!source.equals(body.optString("source_sha256"))||!hash.equals(body.optString("sha256"))||!hash.equals(body.optString("draft_sha256"))||!hash.equals(body.optString("visual_review_sha256"))||
       !HubQueueContract.RECOVERY_PUBLISH.equals(body.optString("recovery_publish_protocol"))||!create.id.equals(body.optString("original_request_id"))||body.optInt("tested_poses",0)<1||!"split".equals(body.optString("storage")))return false;
    return ModelLibrary.verifiedIkiCommit(this,slot,hash,null,null,source,marker,true,allowed);
   }
   if(HubLocalCommands.ikiWritesRecovery(original.op)){
    HubLocalCommands.Request create=HubLocalCommands.recoveryRepairOriginal(original.args);
    String source=create.args.getString("source_sha256");
    if(!HubQueueContract.RECOVERY_REPAIR.equals(body.optString("protocol"))||!create.id.equals(body.optString("original_request_id"))||!source.equals(body.optString("source_sha256"))||
       !original.args.getString("draft_sha256").equals(body.optString("before_sha256"))||!body.optBoolean("review_required")||body.optBoolean("model_published",true)||body.optInt("tested_poses",0)<1)return false;
    IkiDraftStore store=new IkiDraftStore(new File(getFilesDir(),"iki-rig-draft-v1"));
    String binding=body.getString("recovery_binding"),hash=body.getString("draft_sha256");
    IkiLayerBundle.verified(new File(getFilesDir(),"iki-source-v1"),source);
    return store.verifiedRepairCommit(source,binding,hash,marker,allowed);
   }
   if(!HubLocalCommands.ikiWritesModel(original.op))return false;
   if(original.args.has("model_slot")&&(!HubModelSlot.derive(installation,original.id).equals(original.args.getString("model_slot"))||!original.args.getString("model_slot").equals(body.optString("model_id"))))return false;
   boolean create="iki.create".equals(original.op),split="split".equals(body.optString("storage"));
   String parent=create?null:original.args.getString("model_id"),parentHash=create?null:original.args.getString("sha256");
   String source=body.isNull("source_sha256")?null:body.getString("source_sha256");
   if(create&&!original.args.getString("source_sha256").equals(source))return false;
   if(split&&(!java.util.Objects.equals(parent,body.isNull("parent_model_id")?null:body.getString("parent_model_id"))||!java.util.Objects.equals(parentHash,body.isNull("parent_sha256")?null:body.getString("parent_sha256"))))return false;
   return ModelLibrary.verifiedIkiCommit(this,body.getString("model_id"),body.getString("sha256"),parent,parentHash,source,marker,split,allowed);
  }catch(IOException invalidOrMissing){return false;}
 }
 private void end(String message){synchronized(HubQueueService.class){if(active!=this||!permitted())return;try{stop(this);}finally{status=message;}}}

}
