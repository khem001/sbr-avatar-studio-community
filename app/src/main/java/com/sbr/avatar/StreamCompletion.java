package com.sbr.avatar;
import java.util.concurrent.atomic.AtomicInteger;
/** Single finalization owner, exactly one completion notification. */
final class StreamCompletion {
 static final long START_TIMEOUT_MS=30000;
 private final AtomicInteger state=new AtomicInteger();
 boolean begin(){return state.compareAndSet(0,1);}
 boolean finish(){return state.compareAndSet(1,2);}
 // Handler uses integer uptime milliseconds. Round each absolute slot up
 // rather than accumulating 33ms and drifting from the 30 FPS target.
 static final class FrameSchedule {
  private final int fps;
  private long origin=-1;
  FrameSchedule(int fps){if(fps<=0||fps>1000)throw new IllegalArgumentException("FPS");this.fps=fps;}
  long next(long now){
   if(origin<0)origin=now;
   long elapsed=Math.max(0,now-origin);
   long slot=elapsed*fps/1000+1;
   return origin+(slot*1000+fps-1)/fps;
  }
 }
 // Separate cleanup actions even if a platform release fails. No retries or
 // swallowing VM exhaustion: callers retain ownership of their resources.
 static void release(Runnable action){try{action.run();}catch(RuntimeException|LinkageError ignored){}}
 // The sidecar writer retains ownership until its finally block runs.
 static final class SidecarCleanup{
  private boolean finished,discarded;
  private final Runnable delete;
  SidecarCleanup(Runnable delete){this.delete=delete;}
  synchronized void writerFinished(){if(finished)return;finished=true;if(discarded)release(delete);}
  synchronized void discard(){if(discarded)return;discarded=true;if(finished)release(delete);}
 }
 static boolean startExpired(long started,long now){return now>=started&&now-started>=START_TIMEOUT_MS;}
}
