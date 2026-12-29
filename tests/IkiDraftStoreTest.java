package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
final class IkiDraftStoreTest {
 interface Task{void run()throws Exception;}
 static void reject(Task t)throws Exception{try{t.run();}catch(IOException expected){return;}throw new AssertionError("Expected refusal");}
 static void ok(boolean value){if(!value)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("iki-draft-test").toFile();
  IkiDraftStore s=new IkiDraftStore(root);String hash="a".repeat(64),parent="Model.sbrmesh3";
  try{
   File first=s.stage();Files.write(first.toPath(),new byte[]{1,2,3});IkiDraftStore.Draft one=s.commit(first,hash,parent,hash,()->true);
   IkiDraftStore.Draft opened=new IkiDraftStore(root).open();ok(opened.file.equals(one.file)&&opened.source.equals(hash)&&opened.parent.equals(parent)&&opened.parentHash.equals(hash)&&!opened.reviewRequired);
   File cancelled=s.stage();Files.write(cancelled.toPath(),new byte[]{4});reject(()->s.commit(cancelled,null,null,null,()->false));cancelled.delete();ok(s.open().file.equals(one.file));
   File second=s.stage();Files.write(second.toPath(),new byte[]{5});reject(()->s.commit(second,hash,"../bad.iki",hash,()->true));IkiDraftStore.Draft two=s.commit(second,null,null,null,()->true);
   ok(!one.file.exists()&&s.open().file.equals(two.file)&&s.open().source==null);
   ok(!s.emptySlot());
   File rejected=s.stage();Files.write(rejected.toPath(),new byte[]{7});reject(()->s.commit(rejected,null,null,null,true,()->true));ok(s.open().file.equals(two.file));
   reject(()->s.commit(rejected,hash,null,null,true,()->false));ok(s.open().file.equals(two.file));
   IkiDraftStore.Draft recovery=s.commit(rejected,hash,null,null,true,()->true);
   IkiDraftStore.Draft restored=new IkiDraftStore(root).open();ok(restored.reviewRequired&&restored.source.equals(hash)&&restored.parent==null&&restored.file.equals(recovery.file)&&!two.file.exists());
   Files.write(recovery.file.toPath(),new byte[]{6});reject(()->s.open());s.discard();ok(!s.exists()&&!recovery.file.exists()&&!root.exists());
   ok(root.mkdir());ok(s.emptySlot()&&!root.exists());ok(s.emptySlot());
   ok(root.mkdir());File unknown=new File(root,"unknown.txt");Files.write(unknown.toPath(),new byte[]{1});
   ok(!s.emptySlot()&&unknown.isFile());unknown.delete();
  }finally{for(File f:root.listFiles())f.delete();root.delete();}
  System.out.println("Iki private draft atomic replacement, lineage, restart, cancellation and corruption passed");
 }
}
