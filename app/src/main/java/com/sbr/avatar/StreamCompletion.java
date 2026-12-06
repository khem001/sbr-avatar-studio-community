package com.sbr.avatar;
import java.util.concurrent.atomic.AtomicInteger;
/** Single finalization owner, exactly one completion notification. */
final class StreamCompletion {
 static final long START_TIMEOUT_MS=30000;
 private final AtomicInteger state=new AtomicInteger();
 boolean begin(){return state.compareAndSet(0,1);}
 boolean finish(){return state.compareAndSet(1,2);}
 static boolean startExpired(long started,long now){return now>=started&&now-started>=START_TIMEOUT_MS;}
}
