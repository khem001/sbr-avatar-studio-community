package com.sbr.avatar;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Explicit, bounded direct-transfer coordinator. No scheduler, credentials or network endpoint. */
final class HubDirectTransferJob {
 static final int MAX_FILES=8, MAX_GETS_PER_FILE=4, MAX_GETS_PER_BATCH=32;
 static final long MAX_BATCH_BYTES=16L*1024*1024;
 private static final AtomicBoolean ACTIVE=new AtomicBoolean();
 static boolean acquire(){return ACTIVE.compareAndSet(false,true);}
 static void release(){ACTIVE.set(false);}
 static final class Asset {
  final String transferId,hash;final int bytes;
  Asset(String id,String hash,int bytes)throws IOException{
   if(id==null||!id.matches("[A-Za-z0-9_-]{1,100}")||hash==null||!hash.matches("[a-f0-9]{64}")||bytes<1||bytes>HubDirectPngResponse.MAX_BYTES)throw new IOException("Direct asset identity");
   this.transferId=id;this.hash=hash;this.bytes=bytes;
  }
 }
 static final class State {
  final int offset;final boolean ready;
  State(int offset,boolean ready){this.offset=offset;this.ready=ready;}
 }
 interface Store {State inspect(Asset a,BooleanSupplier permitted)throws Exception;}
 /** Fetch and validate one response, then durably store it. Must not silently retry. */
 interface Fetch {State receive(Asset a,HubDirectPngResponse.Range range,BooleanSupplier permitted)throws Exception;}
 interface Progress {void update(int finished,int total,int gets,long requestedBytes);}
 static final class Result {
  final int files,reused,gets;final long requestedBytes;
  Result(int files,int reused,int gets,long requestedBytes){this.files=files;this.reused=reused;this.gets=gets;this.requestedBytes=requestedBytes;}
 }
 private static void check(BooleanSupplier p)throws InterruptedIOException{
  if(p==null||!p.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Direct job cancelled");
 }
 private static State checked(State s,Asset a)throws IOException{
  if(s==null||s.offset<0||s.offset>a.bytes||s.ready!=(s.offset==a.bytes))throw new IOException("Direct inbox state");
  return s;
 }
 static Result run(List<Asset> assets,int maxResponse,Store store,Fetch fetch,Progress progress,BooleanSupplier permitted)throws Exception{
  if(assets==null||assets.isEmpty()||assets.size()>MAX_FILES||store==null||fetch==null||maxResponse<512*1024||maxResponse>HubDirectPngResponse.MAX_BYTES)throw new IOException("Direct batch bounds");
  List<Asset> list=new ArrayList<>(assets);Map<String,Integer> hashes=new HashMap<>();Set<String> ids=new HashSet<>();long total=0;
  for(Asset a:list){
   if(a==null||!ids.add(a.transferId))throw new IOException("Duplicate transfer identity");
   Integer old=hashes.putIfAbsent(a.hash,a.bytes);if(old!=null&&old!=a.bytes)throw new IOException("Hash size conflict");
   if(old==null){total+=a.bytes;if(total>MAX_BATCH_BYTES)throw new IOException("Direct byte budget");}
  }
  check(permitted);if(!acquire())throw new IOException("Direct transfer busy");
  try{
   int finished=0,reused=0,gets=0;long requested=0;
   for(Asset a:list){
    check(permitted);State current=checked(store.inspect(a,permitted),a);check(permitted);
    if(current.ready)reused++;
    int fileGets=0;
    while(!current.ready){
     check(permitted);
     HubDirectPngResponse.Range range=HubDirectPngResponse.plan(a.bytes,current.offset,maxResponse);
     if(fileGets>=MAX_GETS_PER_FILE||gets>=MAX_GETS_PER_BATCH||requested>MAX_BATCH_BYTES-range.length())throw new IOException("Direct request budget");
     fileGets++;gets++;requested+=range.length();
     State reported=checked(fetch.receive(a,range,permitted),a);check(permitted);
     current=checked(store.inspect(a,permitted),a);check(permitted);
     if(reported.offset!=range.end+1||current.offset!=reported.offset||current.ready!=reported.ready)throw new IOException("Direct progress mismatch");
    }
    finished++;if(progress!=null)progress.update(finished,list.size(),gets,requested);
   }
   check(permitted);return new Result(finished,reused,gets,requested);
  }finally{release();}
 }
}
