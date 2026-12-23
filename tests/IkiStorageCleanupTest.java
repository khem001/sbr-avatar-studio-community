package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.Comparator;
public final class IkiStorageCleanupTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static Path put(Path root,String name)throws IOException{Path f=root.resolve(name);Files.createDirectories(f.getParent());return Files.write(f,new byte[]{1});}
 public static void main(String[] args)throws Exception{
  Path root=Files.createTempDirectory("iki-cleanup"),files=Files.createDirectory(root.resolve("files")),cache=Files.createDirectory(root.resolve("cache"));
  String id="aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",hash="b".repeat(64);
  try{
   Path save=put(files,"models/iki-save-"+id+".tmp"),stage=put(files,"models/iki-split-stage-123/model.json"),draft=put(files,"iki-rig-draft-v1/receive-"+id+".tmp"),source=put(files,"iki-source-v1/iki-source-123.tmp"),imported=put(cache,"iki-import-123.tmp");
   Path keep=put(files,"models/model.sbrmesh3"),pointer=put(files,"iki-rig-draft-v1/current"),archive=put(files,"iki-rig-draft-v1/draft-"+id+".zip"),original=put(files,"iki-source-v1/"+hash+".json"),handoff=put(cache,"iki-guided-"+id+".json"),unknown=put(files,"models/iki-split-stage-456/unknown.txt"),recovery=put(files,"layer-batch-recovery-v1/plan.json");
   Path link=files.resolve("models/iki-save-bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb.tmp");Files.createSymbolicLink(link,keep);
   Path checkpointTmp=put(files,"layer-batch-recovery-v1/stage-777.tmp"),extensionTmp=put(files,"layer-extension-recovery-v1/stage-888.tmp"),bundleTmp=put(cache,"cutout-"+id+"/iki-bundle-123.tmp"),handoffTmp=put(cache,"iki-handoff-123.tmp");
   Path committedPng=put(files,"layer-batch-recovery-v1/body.png"),marker=put(files,"layer-batch-recovery-v1/body.sha256"),unknownStage=put(files,"layer-batch-recovery-v1/stage-owner.tmp"),work=put(cache,"cutout-"+id+"/review.png");
   Path remote=put(files,"models/iki-remote-234.tmp"),remoteSource=put(cache,"iki-remote-345.json"),upload=put(cache,"direct-upload-v1/upload-456.tmp");
   Path keepRemote=put(cache,"iki-remote-owner.json"),keepUpload=put(cache,"direct-upload-v1/owner.txt");
   Path rolePng=put(cache,"iki-role-789.png"),ownerPng=put(cache,"iki-role-owner.png");
   Path thumbTmp=put(cache,"catalog-neutral-v1/thumb-123.tmp"),samTmp=put(files,"pinned-sam-v1/sam-456.tmp");
   Path thumb=put(cache,"catalog-neutral-v1/"+hash+".png"),model=put(files,"pinned-sam-v1/encoder.onnx"),unknownThumb=put(cache,"catalog-neutral-v1/thumb-owner.tmp");
   IkiStorageCleanup.coldStart(files.toFile(),cache.toFile());
   ok(!Files.exists(thumbTmp)&&!Files.exists(samTmp)&&Files.exists(thumb)&&Files.exists(model)&&Files.exists(unknownThumb));
   ok(!Files.exists(rolePng)&&Files.exists(ownerPng));
   ok(Files.exists(keepRemote)&&Files.exists(keepUpload));
   for(Path f:new Path[]{save,stage,draft,source,imported,checkpointTmp,extensionTmp,bundleTmp,handoffTmp,remote,remoteSource,upload})ok(!Files.exists(f));
   for(Path f:new Path[]{committedPng,marker,unknownStage,work})ok(Files.exists(f));
   for(Path f:new Path[]{keep,pointer,archive,original,handoff,unknown,recovery,link})ok(Files.exists(f));
   IkiStorageCleanup.coldStart(files.toFile(),cache.toFile());
   // Missing cache directory must not prevent known files-root cleanup.
   Path another=put(files,"models/iki-remote-999.tmp");
   IkiStorageCleanup.coldStart(files.toFile(),root.resolve("missing-cache").toFile());
   ok(!Files.exists(another)&&Files.exists(keep)&&Files.exists(original));
  }finally{try(java.util.stream.Stream<Path> walk=Files.walk(root)){for(Path p:walk.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(p);}}
  System.out.println("Iki cold-start staging cleanup preserves committed assets and unknown files");
 }
}
