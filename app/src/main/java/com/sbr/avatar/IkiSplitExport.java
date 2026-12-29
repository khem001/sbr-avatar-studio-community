package com.sbr.avatar;

import android.os.*;
import android.webkit.WebView;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Worker-side receiver for a revision-bound Creator snapshot. Staging only:
 * does not register a library model or overwrite any user file. */
final class IkiSplitExport {
 private static final int CHUNK=24576;
 private static final Handler MAIN=new Handler(Looper.getMainLooper());
 private final WebView web;
 private final BooleanSupplier permitted;private final boolean high;
 private final long deadline=SystemClock.elapsedRealtime()+20*60_000L;
 private IkiSplitExport(WebView web,BooleanSupplier permit,boolean high){this.web=web;permitted=permit;this.high=high;}
 private boolean allowed(){return permitted.getAsBoolean()&&SystemClock.elapsedRealtime()<deadline&&!Thread.currentThread().isInterrupted();}
 private void check()throws IOException{if(!allowed())throw new InterruptedIOException("Split export cancelled or timed out");}
 private Object eval(String script)throws Exception{
  check();CompletableFuture<String> result=new CompletableFuture<>();
  if(!MAIN.post(()->{
   if(!allowed()){result.completeExceptionally(new IOException("Split editor unavailable"));return;}
   try{web.evaluateJavascript(script,result::complete);}catch(RuntimeException e){result.completeExceptionally(e);}
  }))throw new IOException("Split editor unavailable");
  long until=Math.min(deadline,SystemClock.elapsedRealtime()+30_000);
  while(true){
   check();if(SystemClock.elapsedRealtime()>=until)throw new IOException("Split editor response timeout");
   try{String raw=result.get(100,TimeUnit.MILLISECONDS);check();if(raw==null||raw.length()>65536)throw new IOException("Split response bounds");return new JSONTokener(raw).nextValue();}
   catch(TimeoutException ignored){}
  }
 }
 private JSONObject status(String script)throws Exception{
  while(true){
   Object value=eval(script);if(!(value instanceof JSONObject))throw new IOException("Split response type");
   JSONObject info=(JSONObject)value;String state=info.optString("state");
   if("ready".equals(state))return info;
   if(!"pending".equals(state))throw new IOException("Split refused: "+info.optString("error","snapshot unavailable"));
   Thread.sleep(20);
  }
 }
 private InputStream stream(String token,int index,long size)throws IOException{
  return IkiSplitArchive.chunkStream(size,CHUNK,(offset,length)->{
   try{
    check();
    String command="window.sbrIkiSplitChunk("+JSONObject.quote(token)+","+index+","+offset+","+length+")";
    if(!Boolean.TRUE.equals(eval(command)))throw new IOException("Split chunk refused");
    JSONObject result=status("window.sbrIkiSplitChunkResult()");
    if(!token.equals(result.optString("token"))||result.optInt("index",Integer.MIN_VALUE)!=index||result.optLong("offset",-1)!=offset)throw new IOException("Split chunk identity");
    byte[] bytes=Base64.getDecoder().decode(result.getString("data"));
    if(bytes.length!=length)throw new IOException("Split chunk length");
    return bytes;
   }catch(InterruptedException interrupted){
    Thread.currentThread().interrupt();throw new InterruptedIOException("Split export interrupted");
   }catch(IOException failure){throw failure;}
   catch(Exception failure){throw new IOException("Split chunk receive failed",failure);}
  },()->!allowed());
 }
 static final class Result{final String token,source;final boolean parent,reviewRequired;Result(String t,String s,boolean p,boolean r){token=t;source=s;parent=p;reviewRequired=r;}}
 private Result run(File dest,String mode)throws Exception{
  check();if(!Files.notExists(dest.toPath(),LinkOption.NOFOLLOW_LINKS))throw new IOException("Split destination exists");
  File parent=dest.getAbsoluteFile().getParentFile();
  boolean started=false,success=false,archiveWritten=false;
  try{
   if(!Boolean.TRUE.equals(eval("window.sbrIkiSplitBegin?window.sbrIkiSplitBegin("+JSONObject.quote(mode)+"):false")))throw new IOException("Creator not ready");
   started=true;
   JSONObject info=status("window.sbrIkiSplitStatus()");
   if(!mode.equals(info.optString("mode","normal")))throw new IOException("Split mode mismatch");
   boolean reviewRequired=info.optBoolean("reviewRequired",false);
   if(("normal".equals(mode)&&reviewRequired)||("recovery".equals(mode)&&(!reviewRequired||info.optBoolean("parent")||info.isNull("source"))))throw new IOException("Split recovery identity");
   String token=info.getString("token");
   if(!token.matches("[a-f0-9-]{36}"))throw new IOException("Split token");
   long descriptorBytes=info.getLong("descriptorBytes");
   if(descriptorBytes<1||descriptorBytes>IkiSplitArchive.MAX_DESCRIPTOR)throw new IOException("Split descriptor size");
   JSONArray entries=info.getJSONArray("pages");
   if(entries.length()<1||entries.length()>IkiSplitArchive.MAX_PAGES)throw new IOException("Split count");
   List<IkiSplitArchive.Page> pages=new ArrayList<>();Set<String> hashes=new HashSet<>();long total=descriptorBytes,pixels=0;
   for(int i=0;i<entries.length();i++){
    JSONObject e=entries.getJSONObject(i);IkiSplitArchive.Page p=new IkiSplitArchive.Page(e.getString("sha256"),e.getLong("bytes"),e.getInt("width"),e.getInt("height"));
    if(!hashes.add(p.hash)||(total+=p.bytes)>IkiSplitArchive.MAX_ARCHIVE||(pixels+=(long)p.width*p.height)>IkiSplitArchive.MAX_PIXELS)throw new IOException("Split budget");
    pages.add(p);
   }
   IkiSplitArchive.requireDeviceBudget(pages.size(),pixels,high);
   // One staged archive only; descriptor is already bounded to 32 MiB.
   // Keep the existing archive overhead allowance and disk reserve.
   LibraryStorage.require(parent,total+1024*1024);
   byte[] bytes=new byte[(int)descriptorBytes];
   try(DataInputStream in=new DataInputStream(stream(token,-1,descriptorBytes))){
    in.readFully(bytes);if(in.read()!=-1)throw new IOException("Split descriptor length");
   }
   List<IkiSplitArchive.Page> declared=IkiSplitModel.parse(bytes);
   if(declared.size()!=pages.size())throw new IOException("Split descriptor count");
   for(int i=0;i<pages.size();i++){
    IkiSplitArchive.Page a=pages.get(i),b=declared.get(i);
    if(!a.hash.equals(b.hash)||a.bytes!=b.bytes||a.width!=b.width||a.height!=b.height)throw new IOException("Split descriptor mismatch");
   }
   // Stream the validated ordered pages into the same atomic writer.
   // The PNG validator still checks CRC, SHA-256 and length while writing.
   Map<String,Integer> indices=new HashMap<>();
   for(int i=0;i<declared.size();i++)indices.put(declared.get(i).hash,i);
   try{
    IkiSplitArchive.write(dest,bytes,declared,p->stream(token,indices.get(p.hash),p.bytes),()->!allowed());
    archiveWritten=true;
   }catch(IOException failure){throw new IOException("Split archive write failed",failure);}
   JSONObject last=status("window.sbrIkiSplitStatus()");
   if(!token.equals(last.optString("token")))throw new IOException("Split snapshot changed");
   // Writer validates every byte; re-open with the actual native descriptor reader.
   try(IkiSplitModel verified=IkiSplitModel.open(dest,()->!allowed())){check();}
   catch(IOException failure){throw new IOException("Split archive readback failed",failure);}
   success=true;return new Result(token,info.isNull("source")?null:info.getString("source"),info.getBoolean("parent"),reviewRequired);
  }finally{
   if(started&&!success){MAIN.post(()->{try{if(permitted.getAsBoolean())web.evaluateJavascript("window.sbrIkiSplitEnd&&window.sbrIkiSplitEnd()",null);}catch(RuntimeException ignored){}});}
   if(!success&&archiveWritten)dest.delete();
  }
 }
 static Result receive(WebView web,File dest,BooleanSupplier permit,boolean high)throws Exception{
  if(Looper.myLooper()==Looper.getMainLooper())throw new IOException("Split worker required");
  return new IkiSplitExport(web,permit,high).run(dest,"normal");
 }
 static Result receiveDraft(WebView web,File dest,BooleanSupplier permit,boolean high,boolean recovery)throws Exception{
  if(Looper.myLooper()==Looper.getMainLooper())throw new IOException("Split worker required");
  return new IkiSplitExport(web,permit,high).run(dest,recovery?"recovery":"draft");
 }
}
