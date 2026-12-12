package com.sbr.avatar;

import android.app.Application;
import java.io.IOException;

public final class SbrApplication extends Application {
 @Override public void onCreate(){
  super.onCreate();
  try{WorkspaceRestore.recover(this);HubQueueService.initialize(this);}
  catch(IOException e){throw new IllegalStateException("Workspace restore recovery incomplete; retain external backup and app data",e);}
 }
}
