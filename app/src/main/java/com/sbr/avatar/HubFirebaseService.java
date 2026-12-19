package com.sbr.avatar;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
/** FCM schedules a one-shot OS job, never executes a command or starts a foreground service. */
public final class HubFirebaseService extends FirebaseMessagingService {
 @Override public void onMessageReceived(RemoteMessage message){
  if(!BuildConfig.FIREBASE_ENABLED||!HubBootstrap.enabled())return;
  DiagnosticLog log=DiagnosticLog.get(this);
  if(!HubWakePolicy.wake(message.getData())){log.event(DiagnosticLog.Event.HUB_FCM_REJECTED,DiagnosticLog.Outcome.ERROR);return;}
  log.event(DiagnosticLog.Event.HUB_FCM_HINT,DiagnosticLog.Outcome.OK);
  if(!HubQueueService.pushSignal()){
    boolean timedOut=new HubCredentials(this).timedOut();
    boolean recovery=HubQueueService.enabled()||timedOut;
    log.event(DiagnosticLog.Event.HUB_FCM_NO_SESSION,recovery?DiagnosticLog.Outcome.ERROR:DiagnosticLog.Outcome.SAMPLE);
    if(timedOut)HubReconnectNotice.show(this);
   }
 }
 @Override public void onNewToken(String token){if(BuildConfig.FIREBASE_ENABLED&&HubBootstrap.enabled()){DiagnosticLog.get(this).event(DiagnosticLog.Event.HUB_FCM_TOKEN_CHANGED,DiagnosticLog.Outcome.SAMPLE);HubQueueService.refreshConnection();}}
 @Override public void onDeletedMessages(){if(BuildConfig.FIREBASE_ENABLED&&HubBootstrap.enabled()){DiagnosticLog.get(this).event(DiagnosticLog.Event.HUB_FCM_DELETED,DiagnosticLog.Outcome.SAMPLE);HubQueueService.signal();}}
}
