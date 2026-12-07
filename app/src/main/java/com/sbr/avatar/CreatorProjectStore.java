package com.sbr.avatar;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Private immutable revision archives. Publishing a revision is a single same-directory atomic move. */
final class CreatorProjectStore {
 static final long MIB=1048576L, MAX_REVISION=96*MIB, MAX_TOTAL=1024*MIB, RESERVE=128*MIB;
 static final int MAX_PROJECTS=8, KEEP=3;
 private static final Object LOCK=new Object();
 final File root;private final long revisionLimit,totalLimit;
 CreatorProjectStore(File root){this(root,MAX_REVISION,MAX_TOTAL);}
 CreatorProjectStore(File root,long revisionLimit,long totalLimit){if(revisionLimit<1||revisionLimit>MAX_REVISION||totalLimit<revisionLimit||totalLimit>MAX_TOTAL)throw new IllegalArgumentException("Invalid project limits");this.root=root;this.revisionLimit=revisionLimit;this.totalLimit=totalLimit;}
 interface Writer{void write(File file)throws Exception;}
 interface LatestAction<T>{T apply(Revision revision)throws Exception;}
 <T> T withLatest(String id,long expected,LatestAction<T> action)throws Exception{synchronized(LOCK){List<Revision> rows=revisionsUnlocked(id);if(rows.isEmpty()||rows.get(0).number!=expected)throw new IOException("Revision conflict");return action.apply(rows.get(0));}}
 static String newId(){return UUID.randomUUID().toString();}
 private File dir(String id)throws IOException{
  if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new IOException("Invalid project ID");
  File d=new File(root,id);if(!d.getCanonicalFile().getParentFile().equals(root.getCanonicalFile()))throw new IOException("Invalid project path");return d;
 }
 static final class Revision{
  final String id;final long number;final File file;
  Revision(String i,long n,File f){id=i;number=n;file=f;}
 }
 private List<Revision> revisionsUnlocked(String id)throws IOException{
  File d=dir(id);ArrayList<Revision> out=new ArrayList<>();File[] fs=d.listFiles((parent,name)->name.matches("r-[0-9]{1,18}\\.zip"));
  if(fs!=null)for(File f:fs)if(f.isFile())out.add(new Revision(id,Long.parseLong(f.getName().substring(2,f.getName().length()-4)),f));
  out.sort((a,b)->Long.compare(b.number,a.number));return out;
 }
 List<Revision> revisions(String id)throws IOException{synchronized(LOCK){return revisionsUnlocked(id);}}
 List<Revision> projects()throws IOException{synchronized(LOCK){
  ArrayList<Revision> out=new ArrayList<>();File[] dirs=root.listFiles();if(dirs!=null)for(File d:dirs)if(d.isDirectory()&&d.getName().matches("[0-9a-f-]{36}"))try{List<Revision> r=revisionsUnlocked(d.getName());if(!r.isEmpty())out.add(r.get(0));}catch(IOException ignored){}
  out.sort((a,b)->Long.compare(b.file.lastModified(),a.file.lastModified()));return out;
 }}
 long used()throws IOException{synchronized(LOCK){long n=0;for(Revision latest:projects()){for(Revision r:revisionsUnlocked(latest.id))n+=r.file.length();File[] recovery=dir(latest.id).listFiles((p,name)->name.matches("recovery-[0-9]{1,18}\\.zip"));if(recovery!=null)for(File f:recovery)n+=f.length();}return n;}}
 void cleanup()throws IOException{synchronized(LOCK){
  File[] dirs=root.listFiles();if(dirs==null)return;for(File d:dirs)if(d.isDirectory()&&d.getName().matches("[0-9a-f-]{36}")){
   File[] tmp=d.listFiles((parent,name)->name.matches("\\.stage-[0-9a-f-]{36}"));if(tmp!=null)for(File f:tmp)Files.deleteIfExists(f.toPath());
   if(revisionsUnlocked(d.getName()).isEmpty()){File[] left=d.listFiles();if(left!=null&&left.length==0)d.delete();}
  }
 }}
 private File recoveryFile(String id,long base)throws IOException{return new File(dir(id),"recovery-"+base+".zip");}
 Revision recovery(String id)throws IOException{synchronized(LOCK){
  List<Revision> rows=revisionsUnlocked(id);if(rows.isEmpty())return null;
  long base=rows.get(0).number;File f=recoveryFile(id,base);
  return f.isFile()&&f.length()>0&&f.length()<=revisionLimit?new Revision(id,base,f):null;
 }}
 void saveRecovery(String id,long base,Writer writer)throws Exception{synchronized(LOCK){
  withLatest(id,base,latest->{
   File d=dir(id),dest=recoveryFile(id,base),stage=new File(d,".stage-"+newId());
   if(root.getUsableSpace()<revisionLimit+RESERVE||used()>totalLimit-revisionLimit)throw new IOException("Recovery storage budget");
   try{
    writer.write(stage);if(!stage.isFile()||stage.length()<1||stage.length()>revisionLimit||root.getUsableSpace()<RESERVE)throw new IOException("Recovery archive size or space");
    try(RandomAccessFile f=new RandomAccessFile(stage,"rw")){f.getFD().sync();}
    Files.move(stage.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    pruneRecovery(d,base);
   }finally{stage.delete();}
   return null;
  });
 }}
 private static void pruneRecovery(File d,long keep){
  File[] fs=d.listFiles((p,n)->n.matches("recovery-[0-9]{1,18}\\.zip"));
  if(fs!=null)for(File f:fs)if(!f.getName().equals("recovery-"+keep+".zip"))try{Files.deleteIfExists(f.toPath());}catch(IOException ignored){}
 }
 Revision save(String id,Writer writer)throws Exception{return saveExpected(id,-1,writer);}
 Revision saveExpected(String id,long expected,Writer writer)throws Exception{synchronized(LOCK){
  if(!root.isDirectory()&&!root.mkdirs())throw new IOException("สร้างคลังโปรเจกต์ไม่ได้");
  File d=dir(id);List<Revision> before=revisionsUnlocked(id);if(expected>=0&&expected!=(before.isEmpty()?0:before.get(0).number))throw new IOException("Revision conflict");if(before.isEmpty()&&projects().size()>=MAX_PROJECTS)throw new IOException("คลังเต็ม 8 โปรเจกต์");
  if(root.getUsableSpace()<revisionLimit+RESERVE||used()>totalLimit-revisionLimit)throw new IOException("พื้นที่โปรเจกต์ไม่พอ · ลบโปรเจกต์ที่ไม่ใช้ก่อน");
  if(!d.isDirectory()&&!d.mkdir())throw new IOException("สร้างโปรเจกต์ไม่ได้");
  long next=before.isEmpty()?1:Math.addExact(before.get(0).number,1);File stage=new File(d,".stage-"+newId()),dest=new File(d,"r-"+next+".zip");
  boolean committed=false;
  try{
   writer.write(stage);
   if(!stage.isFile()||stage.length()<1||stage.length()>revisionLimit)throw new IOException("ขนาดโปรเจกต์เกินขอบเขต");
   if(root.getUsableSpace()<RESERVE)throw new IOException("พื้นที่สำรองต่ำกว่า 128 MiB");
   try(RandomAccessFile f=new RandomAccessFile(stage,"rw")){f.getFD().sync();}
   Files.move(stage.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);committed=true;pruneRecovery(d,-1);
   // Never delete a previous revision before the new one is committed.
   List<Revision> after=revisionsUnlocked(id);for(int i=KEEP;i<after.size();i++)try{Files.deleteIfExists(after.get(i).file.toPath());}catch(IOException ignored){}
   return new Revision(id,next,dest);
  }finally{if(!committed){stage.delete();if(before.isEmpty())d.delete();}}
 }}
 void delete(String id)throws IOException{synchronized(LOCK){File d=dir(id);for(Revision r:revisionsUnlocked(id))Files.deleteIfExists(r.file.toPath());File[] fs=d.listFiles();if(fs!=null)for(File f:fs)if(f.getName().matches("\\.stage-[0-9a-f-]{36}")||f.getName().matches("recovery-[0-9]{1,18}\\.zip"))Files.deleteIfExists(f.toPath());if(d.exists()&&!d.delete())throw new IOException("ลบโปรเจกต์ไม่ครบ");}}
}
