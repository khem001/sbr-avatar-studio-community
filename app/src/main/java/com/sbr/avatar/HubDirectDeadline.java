package com.sbr.avatar;

import java.io.*;
import java.net.SocketTimeoutException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Bound the queue's wait even if a platform HTTPS implementation ignores socket timeouts.
 * Only one Direct network worker, no backlog, no idle polling. Work must not commit local state.
 * An abandoned worker retains its slot until it actually exits. Late results are discarded.
 */
final class HubDirectDeadline {
 private static final AtomicBoolean BUSY=new AtomicBoolean();
 interface Work<T>{T run(BooleanSupplier active)throws Exception;}
 static <T> T run(long millis,BooleanSupplier permitted,Work<T> work)throws Exception{
  if(millis<=0||permitted==null||work==null)throw new IOException("Direct deadline input");
  if(!permitted.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Direct cancelled");
  if(!BUSY.compareAndSet(false,true))throw new IOException("Direct network worker busy");
  final long end=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(millis);
  final AtomicBoolean abandoned=new AtomicBoolean();
  BooleanSupplier active=()->!abandoned.get()&&System.nanoTime()-end<0&&permitted.getAsBoolean()&&!Thread.currentThread().isInterrupted();
  final HubDiagnosticTrace.Context diagnostic=HubDiagnosticTrace.capture();
  final AtomicBoolean released=new AtomicBoolean();
  Runnable release=()->{if(released.compareAndSet(false,true))BUSY.set(false);};
  FutureTask<T> task=new FutureTask<>(()->{HubDiagnosticTrace.attach(diagnostic);try{if(!active.getAsBoolean())throw new InterruptedIOException("Direct cancelled");return work.run(active);}finally{HubDiagnosticTrace.detach();release.run();}});
  try{
   Thread thread=new Thread(()->{try{task.run();}finally{release.run();}},"sbr-direct-network");
   thread.setDaemon(true);thread.start();
  }catch(RuntimeException|Error e){release.run();throw e;}
  try{
   for(;;){
    if(!permitted.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Direct cancelled");
    long left=end-System.nanoTime();if(left<=0)throw new SocketTimeoutException("Direct absolute deadline");
    try{T result=task.get(Math.min(left,TimeUnit.MILLISECONDS.toNanos(250)),TimeUnit.NANOSECONDS);
     if(!permitted.getAsBoolean())throw new InterruptedIOException("Direct cancelled");
     if(System.nanoTime()-end>=0)throw new SocketTimeoutException("Direct absolute deadline");
     return result;
    }catch(TimeoutException ignored){}
    catch(ExecutionException e){Throwable c=e.getCause();if(c instanceof Exception)throw (Exception)c;if(c instanceof Error)throw (Error)c;throw new IOException("Direct network failed");}
    catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException("Direct cancelled");}
   }
  }finally{abandoned.set(true);if(!task.isDone())task.cancel(true);}
 }
}
