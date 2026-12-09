package com.sbr.avatar;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
public final class RendererTextureSourceTest {
 static void ok(boolean v){if(!v)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  byte[] png=TextureArchiveTest.png(0xffabcdef);String hash=MeshRevision.hash(new ByteArrayInputStream(png)),url=RendererTextureSource.url(hash);
  RendererTextureSource src=new RendererTextureSource(Collections.singletonMap(hash,png));AtomicBoolean grant=new AtomicBoolean(true);
  RendererTextureSource.Body b=src.open("GET",url,false,grant::get);ok(b!=null&&b.length==png.length&&Arrays.equals(png,b.stream.readAllBytes()));
  for(String bad:new String[]{url+"?x=1",url+"#x",url.replace("sbr.invalid","evil.example"),url.replace("https","http"),url.replace("/__sbr_texture/","/../__sbr_texture/")})ok(src.open("GET",bad,false,()->true)==null);
  ok(src.open("POST",url,false,()->true)==null&&src.open("GET",url,true,()->true)==null);
  ok(src.open("GET",RendererTextureSource.url("0".repeat(64)),false,()->true)==null);
  b=src.open("GET",url,false,grant::get);grant.set(false);ok(src.open("GET",url,false,grant::get)==null);
  try{b.stream.read();throw new AssertionError();}catch(InterruptedIOException expected){}
  grant.set(true);b=src.open("GET",url,false,grant::get);src.close();ok(src.open("GET",url,false,grant::get)==null);
  try{b.stream.read();throw new AssertionError();}catch(InterruptedIOException expected){}
  System.out.println("RendererTextureSourceTest passed");
 }
}
