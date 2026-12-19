package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
public final class WorkspaceBackupTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Work {void run()throws Exception;}
 static void reject(Work w)throws Exception{try{w.run();throw new AssertionError("accepted");}catch(IOException expected){}}
 public static void main(String[] args)throws Exception{
  ok(WorkspaceBackup.allowed("models/ตัวละคร.sbrmesh"));ok(WorkspaceBackup.allowed("models/ตัวละคร.sbrv2")&&WorkspaceBackup.v2("models/ตัวละคร.sbrv2"));
  ok(WorkspaceBackup.allowed("models/ภาพที่หนึ่ง.pngt"));ok(!WorkspaceBackup.allowed("models/.hidden.svg"));ok(!WorkspaceBackup.allowed("models/a\\b.svg"));ok(!WorkspaceBackup.allowed("models/a\tb.svg"));ok(!WorkspaceBackup.allowed("../token"));ok(!WorkspaceBackup.allowed("shared_prefs/hub.xml"));ok(!WorkspaceBackup.allowed("models/../x.svg"));ok(!WorkspaceBackup.allowed("connect-assets-v1/a.png"));ok(!WorkspaceBackup.allowed("creator-projects-v1/aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa/.stage-x"));
  byte[] payload="test only".getBytes(StandardCharsets.UTF_8);List<WorkspaceBackup.Item> items=Arrays.asList(new WorkspaceBackup.Item("models/test.svg",payload),new WorkspaceBackup.Item("workspace-settings.json","{}".getBytes(StandardCharsets.UTF_8)));
  ByteArrayOutputStream out=new ByteArrayOutputStream();WorkspaceBackup.write(out,items,()->false);ok(WorkspaceBackup.verify(new ByteArrayInputStream(out.toByteArray()),()->false)==2);
  reject(()->WorkspaceBackup.write(new ByteArrayOutputStream(),Arrays.asList(items.get(0),items.get(0)),()->false));
  reject(()->WorkspaceBackup.write(new ByteArrayOutputStream(),items,()->true));
  ByteArrayOutputStream missing=new ByteArrayOutputStream();try(ZipOutputStream zip=new ZipOutputStream(missing)){zip.putNextEntry(new ZipEntry("models/test.svg"));zip.write(payload);zip.closeEntry();}
  reject(()->WorkspaceBackup.verify(new ByteArrayInputStream(missing.toByteArray()),()->false));
  ByteArrayOutputStream tampered=new ByteArrayOutputStream();try(ZipInputStream src=new ZipInputStream(new ByteArrayInputStream(out.toByteArray()));ZipOutputStream dst=new ZipOutputStream(tampered)){ZipEntry e;while((e=src.getNextEntry())!=null){dst.putNextEntry(new ZipEntry(e.getName()));byte[] bytes=src.readAllBytes();if(e.getName().endsWith(".svg"))bytes[0]^=1;dst.write(bytes);dst.closeEntry();}}
  reject(()->WorkspaceBackup.verify(new ByteArrayInputStream(tampered.toByteArray()),()->false));
  File root=java.nio.file.Files.createTempDirectory("sbr-restore-test").toFile().getCanonicalFile();
  try{
   File changing=new File(root,"changing.svg");java.nio.file.Files.write(changing.toPath(),payload);
   List<WorkspaceBackup.Item> changingItems=List.of(new WorkspaceBackup.Item("models/changing.svg",changing));
   java.util.concurrent.atomic.AtomicBoolean changed=new java.util.concurrent.atomic.AtomicBoolean();
   reject(()->WorkspaceBackup.write(new ByteArrayOutputStream(),changingItems,()->{if(changed.compareAndSet(false,true)){try{java.nio.file.Files.write(changing.toPath(),new byte[]{1});}catch(IOException e){throw new java.io.UncheckedIOException(e);}}return false;}));
   ok(changed.get());
   java.nio.file.Files.write(changing.toPath(),payload);
   List<WorkspaceBackup.Item> stable=List.of(new WorkspaceBackup.Item("models/changing.svg",changing),items.get(1));
   java.util.concurrent.atomic.AtomicInteger calls=new java.util.concurrent.atomic.AtomicInteger();
   reject(()->WorkspaceBackup.write(new ByteArrayOutputStream(),stable,()->{if(calls.incrementAndGet()==3){try{java.nio.file.Files.write(changing.toPath(),new byte[]{1,2});}catch(IOException e){throw new java.io.UncheckedIOException(e);}}return false;}));
   ok(calls.get()>=3);
   File stage=new File(root,"stage");ok(stage.mkdir());
   ok(WorkspaceBackup.stage(new ByteArrayInputStream(out.toByteArray()),stage,()->false)==2);
   ok(Arrays.equals(payload,java.nio.file.Files.readAllBytes(new File(stage,"models/test.svg").toPath())));
   reject(()->WorkspaceBackup.stage(new ByteArrayInputStream(out.toByteArray()),stage,()->false));
   File bad=new File(root,"bad");ok(bad.mkdir());
   reject(()->WorkspaceBackup.stage(new ByteArrayInputStream(tampered.toByteArray()),bad,()->false));
   File cancelled=new File(root,"cancel");ok(cancelled.mkdir());
   reject(()->WorkspaceBackup.stage(new ByteArrayInputStream(out.toByteArray()),cancelled,()->true));
  }finally{try(java.util.stream.Stream<java.nio.file.Path> walk=java.nio.file.Files.walk(root.toPath())){for(java.nio.file.Path p:walk.sorted(Comparator.reverseOrder()).toArray(java.nio.file.Path[]::new))java.nio.file.Files.deleteIfExists(p);}}
  String v2="rig-texture-projects-v2/aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa/r-1.zip";
  ok(WorkspaceBackup.allowed(v2)&&WorkspaceBackup.allowed(v2.replace("r-1","recovery-1"))&&!WorkspaceBackup.allowed(v2.replace("r-1","visual-1")));
  ByteArrayOutputStream v2out=new ByteArrayOutputStream();WorkspaceBackup.write(v2out,Arrays.asList(items.get(0),new WorkspaceBackup.Item(v2,payload)),()->false);
  ok(WorkspaceBackup.verify(new ByteArrayInputStream(v2out.toByteArray()),()->false)==2);
  try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(v2out.toByteArray()))){ZipEntry e;boolean found=false;while((e=zip.getNextEntry())!=null){if(e.getName().equals(WorkspaceBackup.MANIFEST)){found=new String(zip.readAllBytes(),StandardCharsets.UTF_8).startsWith(WorkspaceBackup.HEADER_V2);}}ok(found);}
  ok(WorkspaceBackup.allowed("models/avatar.iki")&&WorkspaceBackup.iki("models/avatar.iki"));
  ok(!WorkspaceBackup.allowed("models/../avatar.iki")&&WorkspaceBackup.fileLimit("models/avatar.iki")==32*WorkspaceBackup.MIB);
  ByteArrayOutputStream ikiOut=new ByteArrayOutputStream();WorkspaceBackup.write(ikiOut,Arrays.asList(new WorkspaceBackup.Item("models/avatar.iki",payload),items.get(0)),()->false);
  ok(WorkspaceBackup.verify(new ByteArrayInputStream(ikiOut.toByteArray()),()->false)==2);
  try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(ikiOut.toByteArray()))){ZipEntry e;boolean found=false;while((e=zip.getNextEntry())!=null){if(e.getName().equals(WorkspaceBackup.MANIFEST))found=new String(zip.readAllBytes(),StandardCharsets.UTF_8).startsWith(WorkspaceBackup.HEADER_V3);}ok(found);}
  ok(WorkspaceBackup.allowed("models/avatar.sbrmesh3")&&WorkspaceBackup.iki("models/avatar.sbrmesh3"));
  ok(!WorkspaceBackup.allowed("models/../avatar.sbrmesh3")&&WorkspaceBackup.fileLimit("models/avatar.sbrmesh3")==256*WorkspaceBackup.MIB);
  ByteArrayOutputStream v3out=new ByteArrayOutputStream();WorkspaceBackup.write(v3out,Arrays.asList(new WorkspaceBackup.Item("models/avatar.sbrmesh3",payload),new WorkspaceBackup.Item("models/avatar.iki",payload)),()->false);
  ok(WorkspaceBackup.verify(new ByteArrayInputStream(v3out.toByteArray()),()->false)==2);
  try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(v3out.toByteArray()))){ZipEntry e;boolean found=false;while((e=zip.getNextEntry())!=null){if(e.getName().equals(WorkspaceBackup.MANIFEST))found=new String(zip.readAllBytes(),StandardCharsets.UTF_8).startsWith(WorkspaceBackup.HEADER_V4);}ok(found);}
  String source="iki-source-v1/"+"a".repeat(64)+".json";
  ok(WorkspaceBackup.ikiSource(source)&&WorkspaceBackup.fileLimit(source)==44*WorkspaceBackup.MIB);
  ok(!WorkspaceBackup.allowed("iki-source-v1/../test.json"));
  ByteArrayOutputStream sourceOut=new ByteArrayOutputStream();WorkspaceBackup.write(sourceOut,Arrays.asList(new WorkspaceBackup.Item(source,payload),new WorkspaceBackup.Item("models/avatar.sbrmesh3",payload)),()->false);
  ok(WorkspaceBackup.verify(new ByteArrayInputStream(sourceOut.toByteArray()),()->false)==2);
  ok(WorkspaceBackup.header(List.of(source)).equals(WorkspaceBackup.HEADER_V5));
  String draft="iki-rig-draft-v1/draft-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa.zip",pointer="iki-rig-draft-v1/current";
  ok(WorkspaceBackup.ikiDraft(draft)&&WorkspaceBackup.ikiDraft(pointer)&&WorkspaceBackup.fileLimit(draft)==256*WorkspaceBackup.MIB&&WorkspaceBackup.fileLimit(pointer)==4096);
  ok(!WorkspaceBackup.allowed("iki-rig-draft-v1/receive-x.tmp")&&!WorkspaceBackup.allowed("iki-rig-draft-v1/../current"));
  ByteArrayOutputStream draftOut=new ByteArrayOutputStream();WorkspaceBackup.write(draftOut,Arrays.asList(new WorkspaceBackup.Item(draft,payload),new WorkspaceBackup.Item(pointer,payload),new WorkspaceBackup.Item(source,payload)),()->false);
  ok(WorkspaceBackup.verify(new ByteArrayInputStream(draftOut.toByteArray()),()->false)==3);
  ok(WorkspaceBackup.header(List.of(draft,pointer,source)).equals(WorkspaceBackup.HEADER_V6));
  List<WorkspaceBackup.Item> many=new ArrayList<>();for(int n=0;n<1100;n++)many.add(new WorkspaceBackup.Item("models/model-"+n+".iki",payload));
  ByteArrayOutputStream manyOut=new ByteArrayOutputStream();WorkspaceBackup.write(manyOut,many,()->false);ok(WorkspaceBackup.verify(new ByteArrayInputStream(manyOut.toByteArray()),()->false)==1100);
  reject(()->WorkspaceBackup.estimate(Collections.singletonList(new WorkspaceBackup.Item("model-metadata.json",new byte[WorkspaceBackup.MAX_MANIFEST+1]))));
  ok(LibraryStorage.enough(LibraryStorage.RESERVE+100,100)&&!LibraryStorage.enough(LibraryStorage.RESERVE+99,100)&&!LibraryStorage.enough(Long.MAX_VALUE,Long.MAX_VALUE));
  ok(LibraryQuery.pageCount(0)==1&&LibraryQuery.pageCount(25)==2&&LibraryQuery.pageCount(64)==3&&LibraryQuery.page(9,64)==2&&LibraryQuery.page(-1,64)==0);
  System.out.println("Workspace backup allowlist, integrity, duplicate, cancellation and incomplete archive passed");
 }
}
