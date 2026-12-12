package com.sbr.avatar;
import android.app.job.*;
import android.os.Build;
/** Native one-shot work queue. JobWorkItems are wake hints, not commands.
 * The server supplies a fresh authenticated lease on every actual queue check.
 */
public final class HubQueueJob extends JobService {
 private Task current;
 @Override public boolean onStartJob(JobParameters p){
  Task task=new Task(p);current=task;
  if(HubQueueService.execute(task))return true;current=null;return false;
 }
 @Override public boolean onStopJob(JobParameters p){
  Task task=current;if(task!=null&&task.params.getJobId()==p.getJobId()){current=null;task.cancel();}
  // System interruption can requeue uncompleted hints, never cached commands.
  // Existing mutation and direct-transfer ledgers reject uncertain re-execution.
  return HubQueueService.enabled()&&!(Build.VERSION.SDK_INT>=31&&p.getStopReason()==JobParameters.STOP_REASON_USER);
 }
 @Override public void onDestroy(){Task task=current;current=null;if(task!=null)task.cancel();super.onDestroy();}
 static final class Task {
  final JobParameters params;
  private volatile boolean cancelled;private Thread thread;
  Task(JobParameters p){params=p;}
  synchronized void cancel(){cancelled=true;if(thread!=null)thread.interrupt();}
  synchronized boolean begin(){if(cancelled)return false;thread=Thread.currentThread();return true;}
  synchronized void finish(){thread=null;Thread.interrupted();}
  boolean allowed(){return !cancelled&&!Thread.currentThread().isInterrupted();}
  void run(HubQueueService engine){
   if(!begin())return;
   try{
    while(allowed()){
     JobWorkItem item=params.dequeueWork();if(item==null)return;
     engine.drain(item.getIntent(),this::allowed);
     if(!allowed())return;
     params.completeWork(item);
    }
   }catch(InterruptedException e){Thread.currentThread().interrupt();}
   catch(RuntimeException e){/* OS may invalidate JobParameters on cancellation. No duplicate execution. */}
   finally{finish();}
  }
 }
}
