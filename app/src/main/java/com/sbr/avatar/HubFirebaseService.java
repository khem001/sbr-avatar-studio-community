package com.sbr.avatar;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
/** FCM is a wake hint only. Never executes commands or starts a service from the background. */
public final class HubFirebaseService extends FirebaseMessagingService {
 @Override public void onMessageReceived(RemoteMessage message){
  if(BuildConfig.FIREBASE_ENABLED&&HubBootstrap.enabled()&&HubWakePolicy.wake(message.getData()))HubQueueService.pushSignal();
 }
 @Override public void onNewToken(String token){if(BuildConfig.FIREBASE_ENABLED&&HubBootstrap.enabled())HubQueueService.refreshConnection();}
 @Override public void onDeletedMessages(){if(BuildConfig.FIREBASE_ENABLED&&HubBootstrap.enabled())HubQueueService.signal();}
}
