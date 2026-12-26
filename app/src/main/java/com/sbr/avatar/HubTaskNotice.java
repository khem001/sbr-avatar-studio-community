package com.sbr.avatar;

import android.app.*;
import android.content.*;
import android.os.SystemClock;
import org.json.JSONObject;

/** One notification and one shared latest snapshot per active Connect session. */
final class HubTaskNotice {
 private static final int ID=332;
 private static final String CHANNEL="avatar-connect-progress";
 private static HubTaskNotice current;
 private final Context context;
 private final HubTaskProgress progress=new HubTaskProgress();
 private long lastRender;
 private boolean posted;
 private HubTaskNotice(Context c){context=c.getApplicationContext();}
 static synchronized HubTaskNotice activate(Context c){clear(c);current=new HubTaskNotice(c);return current;}
 static synchronized void clear(Context c){current=null;cancel(c);}
 private static void cancel(Context c){try{NotificationManager nm=c.getSystemService(NotificationManager.class);if(nm!=null)nm.cancel(ID);}catch(RuntimeException ignored){}}
 static boolean enabled(Context c){return c.getSharedPreferences("avatar_task_display",Context.MODE_PRIVATE).getBoolean("notifications",true);}
 static synchronized void setEnabled(Context c,boolean enabled){c.getSharedPreferences("avatar_task_display",Context.MODE_PRIVATE).edit().putBoolean("notifications",enabled).apply();if(current!=null)current.render(true);else cancel(c);}
 static synchronized HubTaskProgress.View snapshot(){return current==null?new HubTaskProgress.View("","",false,false,0,0,0):current.progress.view(now());}
 private static long now(){return System.currentTimeMillis()/1000;}
 long begin(String op){synchronized(HubTaskNotice.class){if(current!=this)return 0;long t=progress.begin(op,now());render(true);return t;}}
 void phase(long t,String phase){synchronized(HubTaskNotice.class){if(current==this&&progress.phase(t,phase,now()))render(true);}}
 void bytes(long t,long done,long total){measure(t,done,total,"bytes");}
 void measure(long t,long done,long total,String unit){synchronized(HubTaskNotice.class){if(current==this&&progress.progress(t,done,total,unit,now()))render(done==total);}}
 void finish(long t,String message){synchronized(HubTaskNotice.class){if(current==this&&progress.finish(t,message,now()))render(true);}}
 void finishFailed(long t,String message){synchronized(HubTaskNotice.class){if(current==this&&progress.finishFailed(t,message,now()))render(true);}}
 void interrupt(){synchronized(HubTaskNotice.class){if(current==this&&progress.interrupt(now()))render(true);}}
 void resetRemote(){synchronized(HubTaskNotice.class){if(current==this){progress.clearRemote();render(true);}}}
 void site(JSONObject reply,JSONObject health,String installation,String scope){
  synchronized(HubTaskNotice.class){if(current!=this)return;
   if(health==null||!HubTaskProgress.PROTOCOL.equals(health.optString("avatar_task_progress_protocol"))){progress.clearRemote();render(true);return;}
   if(reply.has("task_progress")&&reply.isNull("task_progress")&&"sbr-avatar-queue/1".equals(reply.optString("protocol"))&&installation.equals(reply.optString("installation_id"))&&scope.equals(reply.optString("scope"))){progress.clearRemote();render(true);return;}
   HubTaskProgress.Remote r=HubTaskProgress.parse(reply,health,installation,scope,now());
   if(progress.remote(r))render(true);
  }
 }
 private void render(boolean force){
  try{
   NotificationManager nm=context.getSystemService(NotificationManager.class);
   HubTaskProgress.View v=progress.view(now());
   if(nm==null)return;
   if(!enabled(context)||!nm.areNotificationsEnabled()||!v.visible){if(posted){nm.cancel(ID);posted=false;}return;}
   long elapsed=SystemClock.elapsedRealtime();if(!force&&elapsed-lastRender<500)return;lastRender=elapsed;
   nm.createNotificationChannel(new NotificationChannel(CHANNEL,"ความคืบหน้า Connect",NotificationManager.IMPORTANCE_LOW));
   PendingIntent open=PendingIntent.getActivity(context,ID,new Intent(context,HubConnectActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
   PendingIntent manage=PendingIntent.getActivity(context,ID+1,new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(HubBootstrap.ORIGIN)),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
   String clock=new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.getDefault()).format(new java.util.Date(v.updated*1000));
   Notification.Builder n=new Notification.Builder(context,CHANNEL).setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle(v.title).setContentText(v.detail.replace('\n',' ')).setStyle(new Notification.BigTextStyle().bigText(v.detail+"\nอัปเดต "+clock)).setContentIntent(open).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE).setShowWhen(true).setWhen(v.updated*1000).setOngoing(v.active).setAutoCancel(!v.active).setTimeoutAfter(v.active?600000:60000);
   n.addAction(new Notification.Action.Builder(null,"ดูรายละเอียด",open).build());
   n.addAction(new Notification.Action.Builder(null,"จัดการบน Hub",manage).build());
   if(v.active)n.setProgress(100,v.percent(),!v.determinate());
   nm.notify(ID,n.build());posted=true;
  }catch(RuntimeException ignored){/* Display must not alter any execution or receipt. */}
 }
}
