package com.sbr.avatar;
import android.app.*;
import android.content.*;
/** One user-visible recovery notice. Never launches a service or performs network work. */
final class HubReconnectNotice {
 private static final int ID=331;
 static void show(Context c){
  if(!new HubCredentials(c).timedOut())return;
  try{
   NotificationManager nm=c.getSystemService(NotificationManager.class);
   if(nm==null||!nm.areNotificationsEnabled())return;
   nm.createNotificationChannel(new NotificationChannel("avatar-connect-recovery","Connect recovery",NotificationManager.IMPORTANCE_DEFAULT));
   PendingIntent open=PendingIntent.getActivity(c,331,new Intent(c,HubConnectActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
   nm.notify(ID,new Notification.Builder(c,"avatar-connect-recovery").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("Connect ต้องเชื่อมต่อใหม่").setContentText("Android หยุดบริการ · แตะเพื่อเปิด Connect ด้วยสิทธิ์เดิม").setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true).build());
  }catch(RuntimeException ignored){}
 }
 static void clear(Context c){try{NotificationManager nm=c.getSystemService(NotificationManager.class);if(nm!=null)nm.cancel(ID);}catch(RuntimeException ignored){}}
}
