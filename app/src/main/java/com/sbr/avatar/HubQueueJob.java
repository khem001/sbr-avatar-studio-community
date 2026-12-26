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
  if(HubQueueService.execute(task)){DiagnosticLog.get(this).event(DiagnosticLog.Event.HUB_WAKE_JOB,DiagnosticLog.Outcome.START);return true;}
  current=null;DiagnosticLog.get(this).event(DiagnosticLog.Event.HUB_WAKE_JOB,DiagnosticLog.Outcome.CANCELLED);return false;
 }
 @Override public boolean onStopJob(JobParameters p){
  Task task=current;if(task!=null&&task.params.getJobId()==p.getJobId()){current=null;task.cancel();}
  // System interruption can requeue uncompleted hints, never cached commands.
  // Existing mutation and direct-transfer ledgers reject uncertain re-execution.
  int reason=Build.VERSION.SDK_INT>=31?p.getStopReason():-1;
  DiagnosticLog.get(this).wakeStop(reason);
  return HubQueueService.enabled()&&!(Build.VERSION.SDK_INT>=31&&reason==JobParameters.STOP_REASON_USER);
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
    JobWorkItem next=null;
    while(allowed()){
     JobWorkItem item=next!=null?next:params.dequeueWork();next=null;if(item==null)return;
     android.content.Intent hint=item.getIntent();
     java.util.ArrayList<JobWorkItem> duplicates=new java.util.ArrayList<>();
     if(hint!=null&&HubEventWake.PUSH.equals(hint.getStringExtra("kind"))){
      // Bound temporary references, not queued work; preserve explicit wake order.
      while(allowed()&&duplicates.size()<31){
       JobWorkItem candidate=params.dequeueWork();if(candidate==null)break;
       android.content.Intent other=candidate.getIntent();
       if(other==null||!HubEventWake.coalesce(hint.getStringExtra("generation"),hint.getStringExtra("kind"),other.getStringExtra("generation"),other.getStringExtra("kind"))){next=candidate;break;}
       duplicates.add(candidate);
      }
     }
     if(!allowed())return;
     engine.drain(hint,this::allowed);
     if(!allowed())return;
     params.completeWork(item);
     for(JobWorkItem duplicate:duplicates){if(!allowed())return;params.completeWork(duplicate);}
    }
   }catch(InterruptedException e){Thread.currentThread().interrupt();}
   catch(RuntimeException e){
    // OS may invalidate JobParameters on cancellation. Log the bounded
    // classification only; do not replay a native command or enqueue another hint.
    if(allowed())DiagnosticLog.get(engine).hubError(DiagnosticLog.Event.HUB_WAKE_JOB,e);
   }
   finally{finish();}
  }
 }
}
