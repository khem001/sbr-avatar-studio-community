package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public final class HubAssetInboxTest{
 static void check(boolean v){if(!v)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("asset-inbox").toFile();HubAssetInbox box=new HubAssetInbox(root,"qa-device");
  byte[] png=BenchmarkFixture.png(1);String hash=MeshRevision.hash(new ByteArrayInputStream(png));int offset=0;
  while(offset<png.length){int end=Math.min(png.length,offset+1000);String b64=Base64.getEncoder().encodeToString(Arrays.copyOfRange(png,offset,end));check(box.append(hash,png.length,offset,b64,()->true).getInt("next_offset")==end);check(box.append(hash,png.length,offset,b64,()->true).getInt("next_offset")==end);offset=end;}
  check(box.status(hash,png.length).getBoolean("ready"));check(box.png(hash,()->true).equals(PngLayer.PREFIX+Base64.getEncoder().encodeToString(png)));
  boolean rejected=false;try{box.png(hash,()->false);}catch(Exception e){rejected=true;}check(rejected);
  HubAssetInbox other=new HubAssetInbox(root,"other-device");check(!other.status(hash,png.length).getBoolean("ready"));
  String bad="0".repeat(64);rejected=false;try{box.append(bad,png.length,1,Base64.getEncoder().encodeToString(new byte[]{1}),()->true);}catch(Exception e){rejected=true;}check(rejected);
  check(box.release(hash,()->true).getBoolean("removed"));check(!box.status(hash,png.length).getBoolean("ready"));check(!box.release(hash,()->true).getBoolean("removed"));
  HubAssetInbox.clearAll(root);
  try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){for(Path p:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(p);}
  System.out.println("Bounded asset inbox: PNG integrity, chunk retry, installation isolation, permissions");
 }
}
