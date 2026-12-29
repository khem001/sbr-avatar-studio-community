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
  final File file;final String hash,source,parent,parentHash;final boolean reviewRequired;
  Draft(File file,String hash,String source,String parent,String parentHash,boolean reviewRequired){this.file=file;this.hash=hash;this.source=source;this.parent=parent;this.parentHash=parentHash;this.reviewRequired=reviewRequired;}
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
   String format=in.readUTF();boolean reviewRequired="sbr-iki-draft/2".equals(format);
   if(!reviewRequired&&!"sbr-iki-draft/1".equals(format))throw new IOException("Draft format");
   String name=in.readUTF(),hash=in.readUTF(),source=optional(in.readUTF()),parent=optional(in.readUTF()),parentHash=optional(in.readUTF());
   if(reviewRequired&&source==null)throw new IOException("Recovery draft source required");
   if(!name.matches("draft-[a-f0-9-]{36}\\.zip")||!MeshRevision.validHash(hash)||in.read()!=-1)throw new IOException("Draft identity");
   validate(source,parent,parentHash);File file=new File(root,name);
   if(!file.getCanonicalFile().getParentFile().equals(root.getCanonicalFile())||!file.isFile()||file.length()<1||file.length()>MAX)throw new IOException("Draft archive unavailable");
   return new Draft(file,hash,source,parent,parentHash,reviewRequired);
  }
 }
 Draft open()throws Exception{synchronized(LOCK){
  Draft d=metadata();if(!d.hash.equals(MeshRevision.hashIkiArchive(new FileInputStream(d.file))))throw new IOException("Draft archive hash mismatch");return d;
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
 Draft commitRecovery(File staged,String source,BooleanSupplier allowed)throws Exception{synchronized(LOCK){
  check(allowed);
  File[] files=root.listFiles();
  if(Files.isSymbolicLink(root.toPath())||files==null||files.length!=1||!files[0].equals(staged)||Files.isSymbolicLink(staged.toPath()))throw new IOException("Recovery draft slot occupied");
  return commit(staged,source,null,null,true,allowed);
 }}
 private static void check(BooleanSupplier allowed)throws IOException{if(!allowed.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Draft cancelled");}
 Draft commit(File staged,String source,String parent,String parentHash,BooleanSupplier allowed)throws Exception{
  return commit(staged,source,parent,parentHash,false,allowed);
 }
 Draft commit(File staged,String source,String parent,String parentHash,boolean reviewRequired,BooleanSupplier allowed)throws Exception{synchronized(LOCK){
  validate(source,parent,parentHash);if(reviewRequired&&source==null)throw new IOException("Recovery draft source required");check(allowed);
  if(!staged.getCanonicalFile().getParentFile().equals(root.getCanonicalFile())||!staged.getName().matches("receive-[a-f0-9-]{36}\\.tmp")||!staged.isFile()||staged.length()<1||staged.length()>MAX||root.getUsableSpace()<RESERVE)throw new IOException("Draft storage");
  String hash=MeshRevision.hashIkiArchive(new FileInputStream(staged));
  File dest=new File(root,"draft-"+UUID.randomUUID()+".zip"),marker=File.createTempFile("pointer-",".tmp",root);
  boolean committed=false;
  try{
   try(RandomAccessFile sync=new RandomAccessFile(staged,"rw")){sync.getFD().sync();}
   check(allowed);Files.move(staged.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);
   try(FileOutputStream raw=new FileOutputStream(marker);DataOutputStream out=new DataOutputStream(raw)){
    out.writeUTF(reviewRequired?"sbr-iki-draft/2":"sbr-iki-draft/1");out.writeUTF(dest.getName());out.writeUTF(hash);out.writeUTF(source==null?"":source);out.writeUTF(parent==null?"":parent);out.writeUTF(parentHash==null?"":parentHash);out.flush();raw.getFD().sync();
   }
   check(allowed);Files.move(marker.toPath(),pointer().toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);committed=true;
   prune(dest);return new Draft(dest,hash,source,parent,parentHash,reviewRequired);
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
