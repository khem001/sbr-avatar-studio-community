package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
public final class RendererTextureSourceTest {
 static int checks;
 static void ok(boolean v){if(!v)throw new AssertionError();checks++;}
 public static void main(String[] args)throws Exception{
  Path cache=Files.createTempDirectory("sbr-disk-texture");
  RendererTextureSource src=new RendererTextureSource(cache.toFile());
  try{
   byte[] png=TextureArchiveTest.png(0xffabcdef);String hash=MeshRevision.hash(new ByteArrayInputStream(png)),url=RendererTextureSource.url(hash);
   src.put(hash,png);src.put(hash,png);ok(src.storedBytes()==png.length);
   AtomicBoolean grant=new AtomicBoolean(true);
   RendererTextureSource.Body b=src.open("GET",url,false,grant::get);ok(b!=null&&b.length==png.length&&Arrays.equals(png,b.stream.readAllBytes()));
   RendererTextureSource.Body afterEof=src.open("GET",url,false,grant::get),another=src.open("GET",url,false,grant::get);ok(afterEof!=null&&another!=null);afterEof.stream.close();another.stream.close();b.stream.close();
   for(String bad:new String[]{url+"?x=1",url+"#x",url.replace("sbr.invalid","evil.example"),url.replace("https","http"),url.replace("/__sbr_texture/","/../__sbr_texture/")})ok(src.open("GET",bad,false,()->true)==null);
   ok(src.open("POST",url,false,()->true)==null&&src.open("GET",url,true,()->true)==null);
   ok(src.open("GET",RendererTextureSource.url("0".repeat(64)),false,()->true)==null);
   b=src.open("GET",url,false,grant::get);RendererTextureSource.Body second=src.open("GET",url,false,grant::get);ok(second!=null&&src.open("GET",url,false,grant::get)==null);second.stream.close();
   grant.set(false);ok(src.open("GET",url,false,grant::get)==null);
   try{b.stream.read();throw new AssertionError();}catch(InterruptedIOException expected){checks++;}
   grant.set(true);b=src.open("GET",url,false,grant::get);
   Path root=cache.resolve("renderer-textures-v1"),file;
   try(java.util.stream.Stream<Path> walk=Files.walk(root)){file=walk.filter(p->p.getFileName().toString().equals(hash+".png")).findFirst().orElseThrow();}
   byte[] bad=png.clone();bad[bad.length-1]^=1;Files.write(file,bad);
   ok(src.open("GET",url,false,grant::get)==null);
   src.close();ok(src.open("GET",url,false,grant::get)==null);
   try{b.stream.read();throw new AssertionError();}catch(InterruptedIOException expected){checks++;}
   try(java.util.stream.Stream<Path> children=Files.list(root)){ok(children.count()==0);}
   // More abandoned sessions than the old directory quota cannot block recovery.
   for(int i=0;i<12;i++){
    Path stale=Files.createDirectory(root.resolve("session-"+i));
    Files.write(stale.resolve(hash+".png"),png);
    Files.setLastModifiedTime(stale,java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()-RendererTextureSource.STALE_MS-60000));
   }
   Path unrelated=Files.write(root.resolve("keep.txt"),new byte[]{7});
   Path fresh=Files.createDirectory(root.resolve("session-999"));
   ArrayList<RendererTextureSource> active=new ArrayList<>();
   try{
    for(int i=0;i<RendererTextureSource.MAX_SESSIONS;i++)active.add(new RendererTextureSource(cache.toFile()));
    for(int i=0;i<12;i++)ok(!Files.exists(root.resolve("session-"+i)));
    ok(Files.exists(unrelated)&&Files.isDirectory(fresh));
    try{RendererTextureSource unexpected=new RendererTextureSource(cache.toFile());unexpected.close();throw new AssertionError("active limit accepted");}catch(IOException expected){checks++;}
    active.get(0).close();
    RendererTextureSource replacement=new RendererTextureSource(cache.toFile());replacement.close();
   }finally{for(RendererTextureSource a:active)a.close();}
   ok(Files.exists(unrelated)&&Files.isDirectory(fresh));
   System.out.println("RendererTextureSourceTest: "+checks+" checks passed");
  }finally{src.close();try(java.util.stream.Stream<Path> walk=Files.walk(cache)){for(Path f:walk.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(f);}}
 }
}
