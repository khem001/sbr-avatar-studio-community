package com.sbr.avatar;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Private immutable revision archives. Publishing a revision is a single same-directory atomic move. */
final class CreatorProjectStore {
 static final long MIB=1048576L, MAX_REVISION=96*MIB, MAX_TOTAL=1024*MIB, RESERVE=128*MIB;
 static final int MAX_PROJECTS=8, KEEP=3,VISUAL_KEEP=24,VISUAL_MAX=256*1024;
 private static final Object LOCK=new Object();
 /** Local commit notification only. Listeners must not perform I/O or call the store synchronously. */
 interface CommitListener {void committed(File root,String project,long revision);}
 private static final java.util.concurrent.CopyOnWriteArrayList<CommitListener> listeners=new java.util.concurrent.CopyOnWriteArrayList<>();
 static void observeCommits(CommitListener listener){listeners.addIfAbsent(Objects.requireNonNull(listener));}
 static void unobserveCommits(CommitListener listener){listeners.remove(listener);}
 private void notifyCommit(String project,long revision){for(CommitListener l:listeners)try{l.committed(root,project,revision);}catch(RuntimeException ignored){}}
 <T> T withRevision(String id,long number,LatestAction<T> action)throws Exception{synchronized(LOCK){
  for(Revision row:revisionsUnlocked(id))if(row.number==number)return action.apply(row);
  throw new IOException("Revision unavailable");
 }}

 final File root;private final long revisionLimit,totalLimit;private final boolean diskCapacity;
 CreatorProjectStore(File root){this(root,MAX_REVISION);}
 CreatorProjectStore(File root,long revisionLimit){this(root,revisionLimit,Long.MAX_VALUE,true);}
 CreatorProjectStore(File root,long revisionLimit,long totalLimit){this(root,revisionLimit,totalLimit,false);}
 private CreatorProjectStore(File root,long revisionLimit,long totalLimit,boolean diskCapacity){if(revisionLimit<1||revisionLimit>MAX_REVISION||totalLimit<revisionLimit||!diskCapacity&&totalLimit>MAX_TOTAL)throw new IllegalArgumentException("Invalid project limits");this.root=root;this.revisionLimit=revisionLimit;this.totalLimit=totalLimit;this.diskCapacity=diskCapacity;}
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
   long replaced=dest.isFile()?dest.length():0;
   long retained=diskCapacity?0:used()-replaced;
   if(root.getUsableSpace()<revisionLimit+RESERVE||retained>=totalLimit)throw new IOException("Recovery storage budget");
   try{
    writer.write(stage);if(!stage.isFile()||stage.length()<1||stage.length()>revisionLimit||stage.length()>totalLimit-retained||root.getUsableSpace()<RESERVE)throw new IOException("Recovery archive size or space");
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
  File d=dir(id);List<Revision> before=revisionsUnlocked(id);if(expected>=0&&expected!=(before.isEmpty()?0:before.get(0).number))throw new IOException("Revision conflict");if(!diskCapacity&&before.isEmpty()&&projects().size()>=MAX_PROJECTS)throw new IOException("คลังเต็ม 8 โปรเจกต์");
  long retained=diskCapacity?0:used();
  // A successful revision replaces this project's recovery and retires
  // only revisions beyond the existing KEEP policy. Until then all survive.
  File[] recovery=d.listFiles((parent,name)->name.matches("recovery-[0-9]{1,18}\\.zip"));
  if(!diskCapacity){if(!before.isEmpty()&&recovery!=null)for(File f:recovery)if(f.isFile())retained-=f.length();
   for(int i=KEEP-1;i<before.size();i++)retained-=before.get(i).file.length();}
  if(root.getUsableSpace()<revisionLimit+RESERVE||retained>=totalLimit)throw new IOException("พื้นที่โปรเจกต์ไม่พอ · ลบโปรเจกต์ที่ไม่ใช้ก่อน");
  if(!d.isDirectory()&&!d.mkdir())throw new IOException("สร้างโปรเจกต์ไม่ได้");
  long next=before.isEmpty()?1:Math.addExact(before.get(0).number,1);File stage=new File(d,".stage-"+newId()),dest=new File(d,"r-"+next+".zip");
  boolean committed=false;
  try{
   writer.write(stage);
   if(!stage.isFile()||stage.length()<1||stage.length()>revisionLimit||stage.length()>totalLimit-retained)throw new IOException("ขนาดโปรเจกต์เกินขอบเขต");
   if(root.getUsableSpace()<RESERVE)throw new IOException("พื้นที่สำรองต่ำกว่า 128 MiB");
   try(RandomAccessFile f=new RandomAccessFile(stage,"rw")){f.getFD().sync();}
   Files.move(stage.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);committed=true;pruneRecovery(d,-1);
   // Never delete a previous revision before the new one is committed.
   if(!diskCapacity){List<Revision> after=revisionsUnlocked(id);for(int i=KEEP;i<after.size();i++)try{Files.deleteIfExists(after.get(i).file.toPath());}catch(IOException ignored){}}
   notifyCommit(id,next);return new Revision(id,next,dest);
  }finally{if(!committed){stage.delete();if(before.isEmpty())d.delete();}}
 }}
 /** Owner-selected removal of one historical editable revision. Never remove
  * the current head or recovery. Revalidate the head after the UI confirmation.
  * Derived visual history remains independently managed; no automatic deletion.
  */
 void deleteHistorical(String id,long expectedLatest,long revision)throws IOException{synchronized(LOCK){
  List<Revision> rows=revisionsUnlocked(id);
  if(rows.isEmpty()||rows.get(0).number!=expectedLatest||revision<1||revision>=expectedLatest)throw new IOException("Revision conflict");
  for(Revision row:rows)if(row.number==revision){
   if(!Files.isRegularFile(row.file.toPath(),LinkOption.NOFOLLOW_LINKS))throw new IOException("Revision unavailable");
   Files.delete(row.file.toPath());return;
  }
  throw new IOException("Revision unavailable");
 }}
 /** Derived preview PNGs, separate from immutable editable archives. */
 private static File[] visualFiles(File d){File[] files=d.listFiles((parent,name)->name.matches("visual-[0-9]{1,18}\\.png"));return files==null?new File[0]:files;}
 private static long visualNumber(File f){return Long.parseLong(f.getName().substring(7,f.getName().length()-4));}
 List<Long> visualRevisions(String id)throws IOException{synchronized(LOCK){
  if(revisionsUnlocked(id).isEmpty())return Collections.emptyList();
  ArrayList<Long> out=new ArrayList<>();for(File f:visualFiles(dir(id)))if(f.isFile()&&f.length()>0&&f.length()<=VISUAL_MAX)out.add(visualNumber(f));out.sort(Collections.reverseOrder());return out;
 }}
 long visualModified(String id,long revision)throws IOException{synchronized(LOCK){if(revision<1||revisionsUnlocked(id).isEmpty())return 0;return new File(dir(id),"visual-"+revision+".png").lastModified();}}
 byte[] readVisual(String id,long revision)throws IOException{synchronized(LOCK){
  if(revision<1||revisionsUnlocked(id).isEmpty())return null;
  File f=new File(dir(id),"visual-"+revision+".png");if(!f.isFile()||f.length()<1||f.length()>VISUAL_MAX)return null;return Files.readAllBytes(f.toPath());
 }}
 boolean saveVisual(String id,long revision,byte[] png,java.util.function.BooleanSupplier allowed)throws Exception{synchronized(LOCK){
  if(revision<1||png==null||png.length<1||png.length>VISUAL_MAX||!allowed.getAsBoolean())return false;
  List<Revision> rows=revisionsUnlocked(id);if(rows.isEmpty()||rows.get(0).number!=revision||root.getUsableSpace()<RESERVE+VISUAL_MAX)return false;
  File d=dir(id),dest=new File(d,"visual-"+revision+".png");if(dest.isFile()&&dest.length()>0&&dest.length()<=VISUAL_MAX)return true;
  File stage=new File(d,".stage-"+newId());try{
   try(FileOutputStream out=new FileOutputStream(stage)){out.write(png);out.getFD().sync();}
   if(!allowed.getAsBoolean())return false;
   File[] existing=visualFiles(d);Arrays.sort(existing,Comparator.comparingLong(CreatorProjectStore::visualNumber));int count=0;for(File file:existing)if(!file.equals(dest))count++;
   // Commit new data before pruning old derived history, like editable revisions.
   Files.move(stage.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
   for(File old:existing)if(count>=VISUAL_KEEP&&!old.equals(dest)){Files.deleteIfExists(old.toPath());count--;}
   return true;
  }finally{stage.delete();}
 }}
 void clearVisual(String id)throws IOException{synchronized(LOCK){for(File f:visualFiles(dir(id)))Files.deleteIfExists(f.toPath());}}
 void delete(String id)throws IOException{synchronized(LOCK){File d=dir(id);clearVisual(id);for(Revision r:revisionsUnlocked(id))Files.deleteIfExists(r.file.toPath());File[] fs=d.listFiles();if(fs!=null)for(File f:fs)if(f.getName().matches("\\.stage-[0-9a-f-]{36}")||f.getName().matches("recovery-[0-9]{1,18}\\.zip"))Files.deleteIfExists(f.toPath());if(d.exists()&&!d.delete())throw new IOException("ลบโปรเจกต์ไม่ครบ");}}
}
