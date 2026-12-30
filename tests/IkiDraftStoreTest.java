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
   reject(()->s.stageRecovery());ok(s.open().file.equals(two.file));
   File rejected=s.stage();Files.write(rejected.toPath(),new byte[]{7});reject(()->s.commit(rejected,null,null,null,true,()->true));ok(s.open().file.equals(two.file));
   reject(()->s.commit(rejected,hash,null,null,true,()->false));ok(s.open().file.equals(two.file));
   IkiDraftStore.Draft recovery=s.commit(rejected,hash,null,null,true,()->true);
   IkiDraftStore.Draft restored=new IkiDraftStore(root).open();ok(restored.reviewRequired&&restored.source.equals(hash)&&restored.parent==null&&restored.file.equals(recovery.file)&&!two.file.exists());
   Files.write(recovery.file.toPath(),new byte[]{6});reject(()->s.open());s.discard();ok(!s.exists()&&!recovery.file.exists()&&!root.exists());
   File remote=s.stageRecovery();Files.write(remote.toPath(),new byte[]{8});
   reject(()->s.commitRecovery(remote,hash,()->false));ok(!s.exists());
   File manual=s.stage();Files.write(manual.toPath(),new byte[]{9});
   IkiDraftStore.Draft manualSaved=s.commit(manual,null,null,null,()->true);
   reject(()->s.commitRecovery(remote,hash,()->true));ok(s.open().file.equals(manualSaved.file));remote.delete();s.discard();
   File vacant=s.stageRecovery();Files.write(vacant.toPath(),new byte[]{10});
   IkiDraftStore.Draft remoteSaved=s.commitRecovery(vacant,hash,()->true);
   ok(s.open().reviewRequired&&s.open().source.equals(hash)&&s.open().file.equals(remoteSaved.file));
   reject(()->s.stageRecovery());
   String binding="b".repeat(64);
   ok(s.matchingRecovery(hash,binding,()->true)==null); // unbound v2
   s.discard();
   File exact=s.stageRecovery();Files.write(exact.toPath(),new byte[]{11});
   IkiDraftStore.Draft bound=s.commitRecovery(exact,hash,binding,()->true);
   ok(s.open().recoveryBinding.equals(binding)&&s.open().reviewRequired);
   ok(new IkiDraftStore(root).matchingRecovery(hash,binding,()->true).hash.equals(bound.hash));
   ok(s.matchingRecovery("c".repeat(64),binding,()->true)==null);
   ok(s.matchingRecovery(hash,"c".repeat(64),()->true)==null);
   reject(()->s.matchingRecovery(hash,binding,()->false));
   // Cached read uses one verified revision, with no callback for stale
   // hashes, foreign identity, corruption or revoked permission.
   int[] reads={0};
   ok(s.readMatchingRecovery(hash,binding,bound.hash,()->true,d->{reads[0]++;ok(d.file.equals(bound.file));return d.hash;}).equals(bound.hash));
   ok(reads[0]==1);
   for(String wrong:new String[]{hash,binding,"c".repeat(64)})reject(()->s.readMatchingRecovery(hash,binding,wrong,()->true,d->{throw new AssertionError("stale read callback");}));
   reject(()->s.readMatchingRecovery(hash,"c".repeat(64),bound.hash,()->true,d->{throw new AssertionError("foreign read callback");}));
   reject(()->s.readMatchingRecovery(hash,binding,bound.hash,()->false,d->{throw new AssertionError("revoked read callback");}));
   java.util.concurrent.atomic.AtomicBoolean readPermit=new java.util.concurrent.atomic.AtomicBoolean(true);
   reject(()->s.readMatchingRecovery(hash,binding,bound.hash,readPermit::get,d->{readPermit.set(false);return d.hash;}));
   Files.write(bound.file.toPath(),new byte[]{99});
   reject(()->s.readMatchingRecovery(hash,binding,bound.hash,()->true,d->{throw new AssertionError("corrupt read callback");}));
   // A stale requested revision is rejected before hashing unrelated bytes.
   ok(s.matchingRecovery(hash,binding,"c".repeat(64),()->true)==null);
   Files.write(bound.file.toPath(),new byte[]{11});
   ok(s.open().hash.equals(bound.hash));
   // Exact compare-and-replace, not a new slot or an unbound manual save.
   File repair=s.stage();Files.write(repair.toPath(),new byte[]{12,13});
   reject(()->s.commitRepairedRecovery(repair,bound,()->false));ok(s.open().file.equals(bound.file)&&repair.exists());
   IkiDraftStore.Draft repaired=s.commitRepairedRecovery(repair,bound,()->true);
   ok(!bound.file.exists()&&repaired.reviewRequired&&repaired.source.equals(hash)&&repaired.recoveryBinding.equals(binding));
   ok(!repaired.hash.equals(bound.hash)&&new IkiDraftStore(root).matchingRecovery(hash,binding,()->true).hash.equals(repaired.hash));
   reject(()->s.readMatchingRecovery(hash,binding,bound.hash,()->true,d->{throw new AssertionError("replaced revision read");}));
   ok(s.readMatchingRecovery(hash,binding,repaired.hash,()->true,d->d.hash).equals(repaired.hash));
   File stale=s.stage();Files.write(stale.toPath(),new byte[]{14});
   reject(()->s.commitRepairedRecovery(stale,bound,()->true));ok(s.open().file.equals(repaired.file)&&stale.exists());stale.delete();
   File interrupted=s.stage();Files.write(interrupted.toPath(),new byte[]{15});
   java.util.concurrent.atomic.AtomicInteger permits=new java.util.concurrent.atomic.AtomicInteger();
   reject(()->s.commitRepairedRecovery(interrupted,repaired,()->permits.incrementAndGet()<6));
   ok(s.open().file.equals(repaired.file)&&repaired.file.exists());interrupted.delete();
   File racing=s.stage();Files.write(racing.toPath(),new byte[]{16});
   File local=s.stage();Files.write(local.toPath(),new byte[]{17});
   IkiDraftStore.Draft manualNew=s.commit(local,hash,null,null,true,()->true);
   reject(()->s.commitRepairedRecovery(racing,repaired,()->true));ok(s.open().file.equals(manualNew.file));racing.delete();
   reject(()->s.commitRepairedRecovery(s.stage(),manualNew,()->true));
   Files.write(manualNew.file.toPath(),new byte[]{18});reject(()->s.open());
   s.discard();
   ok(root.mkdir());ok(s.emptySlot()&&!root.exists());ok(s.emptySlot());
   ok(root.mkdir());File unknown=new File(root,"unknown.txt");Files.write(unknown.toPath(),new byte[]{1});
   ok(!s.emptySlot()&&unknown.isFile());reject(()->s.stageRecovery());ok(unknown.isFile());unknown.delete();
  }finally{for(File f:root.listFiles())f.delete();root.delete();}
  System.out.println("Iki private draft atomic replacement, lineage, restart, cancellation and corruption passed");
 }
}
