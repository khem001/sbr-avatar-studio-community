package com.sbr.avatar;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Separate V2 workspace; existing immutable revision store and conflict checks. */
final class LargeWorkspace {
 static final String ROOT="rig-texture-projects-v2";
 static final long MAX_TOTAL=792L*1048576;
 private final CreatorProjectStore store;
 LargeWorkspace(File files){store=new CreatorProjectStore(new File(files,ROOT),LargeTextureBudget.MAX_ARCHIVE,MAX_TOTAL);}
 List<CreatorProjectStore.Revision> projects()throws IOException{return store.projects();}
 List<CreatorProjectStore.Revision> history(String id)throws IOException{return store.revisions(id);}
 CreatorProjectStore.Revision save(String id,long expected,File source,String geometry,BooleanSupplier stop)throws Exception{
  if(id==null){id=CreatorProjectStore.newId();expected=0;}
  return store.saveExpected(id,expected,out->{LargeRigTexturePack.rewrite(source,out,geometry,stop);check(stop);});
 }
 CreatorProjectStore.Revision recovery(String id)throws IOException{return store.recovery(id);}
 void checkpoint(String id,long expected,File source,String geometry,BooleanSupplier stop)throws Exception{
  if(id==null||expected<1)throw new IOException("Save project first");
  store.saveRecovery(id,expected,out->{LargeRigTexturePack.rewrite(source,out,geometry,stop);check(stop);});
 }
 static void check(BooleanSupplier stop)throws IOException{if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");}
 void copyRevision(String id,long expected,long number,File destination,BooleanSupplier stop)throws Exception{
  store.withLatest(id,expected,latest->{
   CreatorProjectStore.Revision selected=number==0?store.recovery(id):null;for(CreatorProjectStore.Revision r:store.revisions(id))if(r.number==number)selected=r;
   if(selected==null||selected.file.length()<1||selected.file.length()>LargeTextureBudget.MAX_ARCHIVE)throw new IOException("Missing revision");
   try(InputStream in=new FileInputStream(selected.file);OutputStream out=new FileOutputStream(destination)){
    byte[] buffer=new byte[65536];long total=0;int n;while((n=in.read(buffer))!=-1){check(stop);if(n<=0||n>LargeTextureBudget.MAX_ARCHIVE-total)throw new IOException("Archive size");out.write(buffer,0,n);total+=n;}
   }
   check(stop);return null;
  });
 }
}
