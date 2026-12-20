package com.sbr.avatar;

import android.app.Application;
import android.app.Activity;
import android.content.Intent;
import java.io.IOException;

/** Preserve unresolved restore journals, but expose an explicit repair screen. */
public final class SbrApplication extends Application {
 private static volatile boolean recoveryBlocked;
 private static boolean coldCleanupAttempted;
 static boolean recoveryBlocked(){return recoveryBlocked;}
 static void blockRecovery(){recoveryBlocked=true;}
 static boolean redirectIfRecovery(Activity a){
  if(!recoveryBlocked)return false;
  a.startActivity(new Intent(a,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
  a.finish();return true;
 }
 static synchronized boolean retryRecovery(android.content.Context context){
  try{WorkspaceRestore.recover(context);}
  catch(IOException|SecurityException e){recoveryBlocked=true;return false;}
  // A repair-screen retry can occur later in the same process. Never sweep
  // staging files a second time while new Creator or transfer work may exist.
  if(!coldCleanupAttempted){coldCleanupAttempted=true;
   try{IkiStorageCleanup.coldStart(context.getFilesDir(),context.getCacheDir());}catch(IOException|SecurityException ignored){}
  }
  recoveryBlocked=false;HubQueueService.initialize(context);return true;
 }
 @Override public void onCreate(){
  super.onCreate();HubTaskNotice.clear(this);
  try{HubDirectJournal.compactAcknowledged(new java.io.File(getNoBackupFilesDir(),"hub-direct-receipts-v1"),System.currentTimeMillis()/1000);}catch(IOException|SecurityException ignored){}
  retryRecovery(this);
 }
}
