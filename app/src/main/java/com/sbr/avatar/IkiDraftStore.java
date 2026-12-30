package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** One explicit private draft slot. A small atomic pointer commits a verified,
 * immutable archive. Never registers a playable model or grants rights. */
final class IkiDraftStore {
 static final long MAX=256L*1024*1024,RESERVE=128L*1024*1024;
 private static final Object LOCK=new Object();
 private final File root;
 IkiDraftStore(File root){this.root=root;}
 static final class Draft{
  final File file;final String hash,source,parent,parentHash,recoveryBinding,repairMarker;final boolean reviewRequired;
  Draft(File file,String hash,String source,String parent,String parentHash,boolean reviewRequired,String recoveryBinding,String repairMarker){this.file=file;this.hash=hash;this.source=source;this.parent=parent;this.parentHash=parentHash;this.reviewRequired=reviewRequired;this.recoveryBinding=recoveryBinding;this.repairMarker=repairMarker;}
 }
 private File pointer(){return new File(root,"current");}
 boolean exists(){synchronized(LOCK){return pointer().isFile();}}
 private static String optional(String s){return s.isEmpty()?null:s;}
 private static void validate(String source,String parent,String parentHash)throws IOException{
  if(source!=null&&!MeshRevision.validHash(source)||(parent==null)!=(parentHash==null)||parentHash!=null&&!MeshRevision.validHash(parentHash)||parent!=null&&(parent.length()>128||!parent.matches("[\\p{L}\\p{M}\\p{N}_ .()-]{1,90}\\.(?:iki|sbrmesh3)")||parent.startsWith(".")))throw new IOException("Draft lineage");
 }
 private Draft metadata()throws Exception{
  File f=pointer();if(!f.isFile()||f.length()<1||f.length()>4096)throw new IOException("Draft pointer unavailable");
  try(DataInputStream in=new DataInputStream(new FileInputStream(f))){
   String format=in.readUTF();boolean repaired="sbr-iki-draft/4".equals(format),bound=repaired||"sbr-iki-draft/3".equals(format),reviewRequired=bound||"sbr-iki-draft/2".equals(format);
   if(!reviewRequired&&!"sbr-iki-draft/1".equals(format))throw new IOException("Draft format");
   String name=in.readUTF(),hash=in.readUTF(),source=optional(in.readUTF()),parent=optional(in.readUTF()),parentHash=optional(in.readUTF());
   String recoveryBinding=bound?in.readUTF():null,repairMarker=repaired?in.readUTF():null;
   if(repaired&&!MeshRevision.validHash(repairMarker))throw new IOException("Recovery repair marker");
   if(reviewRequired&&source==null||bound&&(!MeshRevision.validHash(recoveryBinding)||parent!=null||parentHash!=null))throw new IOException("Recovery draft identity");
   if(!name.matches("draft-[a-f0-9-]{36}\\.zip")||!MeshRevision.validHash(hash)||in.read()!=-1)throw new IOException("Draft identity");
   validate(source,parent,parentHash);File file=new File(root,name);
   if(!file.getCanonicalFile().getParentFile().equals(root.getCanonicalFile())||!file.isFile()||file.length()<1||file.length()>MAX)throw new IOException("Draft archive unavailable");
   return new Draft(file,hash,source,parent,parentHash,reviewRequired,recoveryBinding,repairMarker);
  }
 }
 Draft open()throws Exception{synchronized(LOCK){
  Draft d=metadata();if(!d.hash.equals(MeshRevision.hashIkiArchive(new FileInputStream(d.file))))throw new IOException("Draft archive hash mismatch");return d;
 }}
 /** Return positive proof only. An unrelated, legacy or unreadable
  * slot is not evidence of absence or authorization to retry. */
 Draft matchingRecovery(String source,String binding,BooleanSupplier allowed)throws Exception{
  return matchingRecovery(source,binding,null,allowed);
 }
 Draft matchingRecovery(String source,String binding,String expectedHash,BooleanSupplier allowed)throws Exception{synchronized(LOCK){
  check(allowed);
  if(!MeshRevision.validHash(source)||!MeshRevision.validHash(binding)||expectedHash!=null&&!MeshRevision.validHash(expectedHash))throw new IOException("Recovery identity");
  if(!exists())return null;
  Draft d=metadata();
  if(!d.reviewRequired||!source.equals(d.source)||!binding.equals(d.recoveryBinding)||expectedHash!=null&&!expectedHash.equals(d.hash))return null;
  if(!d.hash.equals(MeshRevision.hashIkiArchive(new FileInputStream(d.file))))throw new IOException("Draft archive hash mismatch");
  check(allowed);return d;
 }}
 @FunctionalInterface interface RecoveryRead<T>{T read(Draft verified)throws Exception;}
 /** Short read-only cache transaction. No renderer or journal callback
  * belongs here: the existing lock covers the exact archive verification
  * and the bounded read so a second full hash sweep is unnecessary. */
 <T> T readMatchingRecovery(String source,String binding,String expectedHash,BooleanSupplier allowed,RecoveryRead<T> read)throws Exception{synchronized(LOCK){
  if(!MeshRevision.validHash(expectedHash)||read==null)throw new IOException("Recovery read identity");
  Draft d=matchingRecovery(source,binding,expectedHash,allowed);
  if(d==null)throw new IOException("Matching recovery draft unavailable");
  T result=read.read(d);
  check(allowed);return result;
 }}
 /** Snapshot the exact reviewed draft without consuming it. */
 void copyRecoveryForPublication(Draft expected,File dest,BooleanSupplier allowed)throws Exception{synchronized(LOCK){
  if(expected==null||expected.recoveryBinding==null||expected.source==null)throw new IOException("Recovery publication identity");
  Draft d=matchingRecovery(expected.source,expected.recoveryBinding,allowed);
  if(d==null||!d.file.equals(expected.file)||!d.hash.equals(expected.hash)||dest.equals(d.file)||Files.isSymbolicLink(dest.toPath()))throw new IOException("Recovery publication revision conflict");
  LibraryStorage.require(dest.getParentFile(),d.file.length());
  check(allowed);
  try(InputStream in=new FileInputStream(d.file);OutputStream out=new FileOutputStream(dest)){
   LibraryStorage.copyBounded(in,out,MAX,()->dest.getParentFile().getUsableSpace());
  }
  if(!d.hash.equals(MeshRevision.hashIkiArchive(new FileInputStream(dest))))throw new IOException("Recovery publication copy mismatch");
  check(allowed);
 }}
 File stage()throws IOException{synchronized(LOCK){
  if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Draft directory unavailable");
  if(root.getUsableSpace()<RESERVE)throw new IOException("Draft storage reserve");
  return new File(root,"receive-"+UUID.randomUUID()+".tmp");
 }}
 /** Remote recovery may claim only the existing vacant slot. */
 File stageRecovery()throws IOException{synchronized(LOCK){
  if(!emptySlot())throw new IOException("Recovery draft slot occupied");
  return stage();
 }}
 Draft commitRecovery(File staged,String source,BooleanSupplier allowed)throws Exception{
  return commitRecovery(staged,source,null,allowed);
 }
 Draft commitRecovery(File staged,String source,String binding,BooleanSupplier allowed)throws Exception{synchronized(LOCK){
  check(allowed);
  File[] files=root.listFiles();
  if(Files.isSymbolicLink(root.toPath())||files==null||files.length!=1||!files[0].equals(staged)||Files.isSymbolicLink(staged.toPath()))throw new IOException("Recovery draft slot occupied");
  return commit(staged,source,null,null,true,binding,allowed);
 }}
 /** Replace only the exact source-bound archive that was reviewed.
  * The caller must provide a fully validated staged repair. Holding the
  * existing lock across comparison and commit prevents manual saves
  * or another repair from being silently overwritten. */
 Draft commitRepairedRecovery(File staged,Draft expected,BooleanSupplier allowed)throws Exception{
  return commitRepairedRecovery(staged,expected,null,null,allowed);
 }
 Draft commitRepairedRecovery(File staged,Draft expected,String candidateHash,String repairMarker,BooleanSupplier allowed)throws Exception{synchronized(LOCK){
  if((candidateHash==null)!=(repairMarker==null)||candidateHash!=null&&(!MeshRevision.validHash(candidateHash)||!MeshRevision.validHash(repairMarker)))throw new IOException("Repair intent identity");
  check(allowed);
  if(expected==null||!expected.reviewRequired||expected.recoveryBinding==null||expected.source==null)throw new IOException("Recovery repair identity");
  Draft current=matchingRecovery(expected.source,expected.recoveryBinding,allowed);
  if(current==null||!current.file.equals(expected.file)||!current.hash.equals(expected.hash))throw new IOException("Recovery repair revision conflict");
  if(Files.isSymbolicLink(root.toPath())||Files.isSymbolicLink(staged.toPath()))throw new IOException("Recovery repair storage");
  return commit(staged,current.source,null,null,true,current.recoveryBinding,candidateHash,repairMarker,allowed);
 }}
 private static void check(BooleanSupplier allowed)throws IOException{if(!allowed.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Draft cancelled");}
 Draft commit(File staged,String source,String parent,String parentHash,BooleanSupplier allowed)throws Exception{
  return commit(staged,source,parent,parentHash,false,allowed);
 }
 Draft commit(File staged,String source,String parent,String parentHash,boolean reviewRequired,BooleanSupplier allowed)throws Exception{
  return commit(staged,source,parent,parentHash,reviewRequired,null,allowed);
 }
 /** Positive proof of the exact journaled repair, never just matching pixels. */
 boolean verifiedRepairCommit(String source,String binding,String hash,String marker,BooleanSupplier allowed)throws Exception{synchronized(LOCK){
  if(!MeshRevision.validHash(hash)||!MeshRevision.validHash(marker))return false;
  Draft d=matchingRecovery(source,binding,allowed);
  return d!=null&&hash.equals(d.hash)&&marker.equals(d.repairMarker)&&allowed.getAsBoolean();
 }}
 private Draft commit(File staged,String source,String parent,String parentHash,boolean reviewRequired,String recoveryBinding,BooleanSupplier allowed)throws Exception{
  return commit(staged,source,parent,parentHash,reviewRequired,recoveryBinding,null,null,allowed);
 }
 private Draft commit(File staged,String source,String parent,String parentHash,boolean reviewRequired,String recoveryBinding,String candidateHash,String repairMarker,BooleanSupplier allowed)throws Exception{synchronized(LOCK){
  validate(source,parent,parentHash);if(reviewRequired&&source==null||recoveryBinding!=null&&(!reviewRequired||parent!=null||!MeshRevision.validHash(recoveryBinding)))throw new IOException("Recovery draft identity");check(allowed);
  if(!staged.getCanonicalFile().getParentFile().equals(root.getCanonicalFile())||!staged.getName().matches("receive-[a-f0-9-]{36}\\.tmp")||!staged.isFile()||staged.length()<1||staged.length()>MAX||root.getUsableSpace()<RESERVE)throw new IOException("Draft storage");
  String hash=MeshRevision.hashIkiArchive(new FileInputStream(staged));
  if(candidateHash!=null&&!candidateHash.equals(hash))throw new IOException("Repair candidate changed");
  File dest=new File(root,"draft-"+UUID.randomUUID()+".zip"),marker=File.createTempFile("pointer-",".tmp",root);
  boolean committed=false;
  try{
   try(RandomAccessFile sync=new RandomAccessFile(staged,"rw")){sync.getFD().sync();}
   check(allowed);Files.move(staged.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);
   try(FileOutputStream raw=new FileOutputStream(marker);DataOutputStream out=new DataOutputStream(raw)){
    out.writeUTF(repairMarker!=null?"sbr-iki-draft/4":recoveryBinding!=null?"sbr-iki-draft/3":reviewRequired?"sbr-iki-draft/2":"sbr-iki-draft/1");out.writeUTF(dest.getName());out.writeUTF(hash);out.writeUTF(source==null?"":source);out.writeUTF(parent==null?"":parent);out.writeUTF(parentHash==null?"":parentHash);if(recoveryBinding!=null)out.writeUTF(recoveryBinding);if(repairMarker!=null)out.writeUTF(repairMarker);out.flush();raw.getFD().sync();
   }
   check(allowed);Files.move(marker.toPath(),pointer().toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);committed=true;
   prune(dest);return new Draft(dest,hash,source,parent,parentHash,reviewRequired,recoveryBinding,repairMarker);
  }finally{marker.delete();if(!committed)dest.delete();}
 }}
 private void prune(File keep){
  File[] old=root.listFiles((d,n)->n.matches("draft-[a-f0-9-]{36}\\.zip")||n.matches("pointer-.*\\.tmp"));
  if(old!=null)for(File f:old)if(!f.equals(keep))try{Files.deleteIfExists(f.toPath());}catch(IOException ignored){}
 }
 // Restore may claim only an empty directory, never an unrecognized or
 // nonempty draft slot. Atomic delete fails if another writer added a file.
 boolean emptySlot()throws IOException{synchronized(LOCK){
  if(Files.isSymbolicLink(root.toPath()))return false;
  if(!root.exists())return true;
  if(!root.isDirectory()||!root.getCanonicalFile().equals(root.getAbsoluteFile()))return false;
  try{return Files.deleteIfExists(root.toPath())||!root.exists();}
  catch(DirectoryNotEmptyException e){return false;}
 }}
 void discard()throws IOException{synchronized(LOCK){Files.deleteIfExists(pointer().toPath());prune(null);emptySlot();}}
}
