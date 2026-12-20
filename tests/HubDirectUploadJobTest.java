package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
public final class HubDirectUploadJobTest{
 static int checks;
 static void ok(boolean b){if(!b)throw new AssertionError();checks++;}
 interface Action{void run()throws Exception;}
 static void reject(Action a)throws Exception{try{a.run();}catch(IOException expected){checks++;return;}throw new AssertionError("Accepted invalid upload");}
 public static void main(String[] args)throws Exception{
  File cache=Files.createTempDirectory("upload-test").toFile();
  byte[] data=new byte[135000];new Random(44).nextBytes(data);
  String hash=MeshRevision.hash(new ByteArrayInputStream(data));HubDirectUploadJob.Binding b=new HubDirectUploadJob.Binding("upload_1",hash,HubDirectUploadJob.PNG,data.length);
  HubDirectUploadJob.Source source=()->new ByteArrayInputStream(data);HubDirectUploadJob.Validate validator=(file,identity,permit)->ok(file.length()==data.length);
  try{
   ByteArrayOutputStream sent=new ByteArrayOutputStream();long[] progress={0};
   HubDirectUploadJob.Receipt receipt=HubDirectUploadJob.run(cache,b,source,validator,(id,body,permit)->{body.writeTo(sent);return new HubDirectUploadJob.Receipt(id,true);},(n,total)->{if(n<progress[0]||total!=data.length)throw new AssertionError();progress[0]=n;},()->true);
   ok(receipt.stored&&Arrays.equals(data,sent.toByteArray())&&progress[0]==data.length);
   reject(()->HubDirectUploadJob.run(cache,b,()->new ByteArrayInputStream(Arrays.copyOf(data,data.length-1)),validator,(id,body,permit)->{throw new AssertionError();},null,()->true));
   reject(()->HubDirectUploadJob.run(cache,b,()->new ByteArrayInputStream(Arrays.copyOf(data,data.length+1)),validator,(id,body,permit)->{throw new AssertionError();},null,()->true));
   byte[] changed=data.clone();changed[0]^=1;
   reject(()->HubDirectUploadJob.run(cache,b,()->new ByteArrayInputStream(changed),validator,(id,body,permit)->{throw new AssertionError();},null,()->true));
   reject(()->HubDirectUploadJob.run(cache,b,source,validator,(id,body,permit)->new HubDirectUploadJob.Receipt(id,true),null,()->true));
   reject(()->HubDirectUploadJob.run(cache,b,source,validator,(id,body,permit)->{body.writeTo(new ByteArrayOutputStream());return new HubDirectUploadJob.Receipt(id,false);},null,()->true));
   reject(()->HubDirectUploadJob.run(cache,b,source,validator,(id,body,permit)->{body.writeTo(new ByteArrayOutputStream());return new HubDirectUploadJob.Receipt(new HubDirectUploadJob.Binding("different",hash,id.type,id.bytes),true);},null,()->true));
   reject(()->HubDirectUploadJob.run(cache,b,source,validator,(id,body,permit)->{body.writeTo(new ByteArrayOutputStream());body.writeTo(new ByteArrayOutputStream());return new HubDirectUploadJob.Receipt(id,true);},null,()->true));
   AtomicBoolean permission=new AtomicBoolean(true);
   reject(()->HubDirectUploadJob.run(cache,b,source,validator,(id,body,permit)->{body.writeTo(new ByteArrayOutputStream());return new HubDirectUploadJob.Receipt(id,true);},(n,total)->permission.set(false),permission::get));
   reject(()->HubDirectUploadJob.run(cache,b,source,(file,id,permit)->{throw new IOException("invalid");},(id,body,permit)->{throw new AssertionError();},null,()->true));
   ok(HubDirectTransferJob.acquire());try{reject(()->HubDirectUploadJob.run(cache,b,source,validator,(id,body,permit)->{throw new AssertionError();},null,()->true));}finally{HubDirectTransferJob.release();}
   reject(()->new HubDirectUploadJob.Binding("../bad",hash,b.type,1));reject(()->new HubDirectUploadJob.Binding("good",hash,b.type,2097153));reject(()->new HubDirectUploadJob.Binding("good",hash,"text/plain",1));
   ok(new HubDirectUploadJob.Binding("large",hash,HubDirectUploadJob.V2,24L*1048576).bytes==24L*1048576);
   reject(()->new HubDirectUploadJob.Binding("large",hash,HubDirectUploadJob.V2,24L*1048576+1));
   ok(new File(cache,"direct-upload-v1").list().length==0);
   // Recent or unrelated files cannot block a new unique snapshot. Only
   // known stale scratch files are deleted; unknown data remains untouched.
   Path dir=cache.toPath().resolve("direct-upload-v1");
   Path recent=Files.write(dir.resolve("upload-123.tmp"),new byte[]{1});
   Path stale=Files.write(dir.resolve("upload-456.tmp"),new byte[]{1});
   Files.setLastModifiedTime(stale,java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()-2*86400000L));
   for(int i=0;i<12;i++)Files.write(dir.resolve("owner-"+i+".txt"),new byte[]{1});
   HubDirectUploadJob.Receipt next=HubDirectUploadJob.run(cache,b,source,validator,(id,body,permit)->{body.writeTo(new ByteArrayOutputStream());return new HubDirectUploadJob.Receipt(id,true);},null,()->true);
   ok(next.stored&&Files.exists(recent)&&!Files.exists(stale)&&Files.exists(dir.resolve("owner-11.txt")));
   ok(dir.toFile().list().length==13);
   System.out.println("HubDirectUploadJobTest: "+checks+" checks passed");
  }finally{try(java.util.stream.Stream<Path> walk=Files.walk(cache.toPath())){for(Path path:walk.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(path);}}
 }
}
