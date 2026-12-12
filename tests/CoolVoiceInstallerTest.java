package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.net.URL;
import java.util.zip.*;
public final class CoolVoiceInstallerTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 static byte[] zip(byte[] voice,boolean extra)throws Exception{
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();
  try(ZipOutputStream z=new ZipOutputStream(bytes)){z.putNextEntry(new ZipEntry("voice.onnx"));z.write(voice);z.closeEntry();if(extra){z.putNextEntry(new ZipEntry("../bad"));z.write(1);z.closeEntry();}}
  return bytes.toByteArray();
 }
 public static void main(String[] args)throws Exception{
  check(CoolVoiceInstaller.allowed(new URL("https://huggingface.co/file")));
  check(CoolVoiceInstaller.allowed(new URL("https://cas-bridge.xethub.hf.co/file")));
  check(!CoolVoiceInstaller.allowed(new URL("https://huggingface.co.evil.example/file")));
  check(!CoolVoiceInstaller.allowed(new URL("http://huggingface.co/file")));
  check(!CoolVoiceInstaller.allowed(new URL("https://huggingface.co:8443/file")));
  File tmp=Files.createTempDirectory("cool-voice-test").toFile(),dest=new File(tmp,"voice.onnx");
  try{
   byte[] voice=new byte[128];String sha=CoolVoiceInstaller.hex(MessageDigest.getInstance("SHA-256").digest(voice));
   CoolVoiceInstaller.extractVoice(new ByteArrayInputStream(zip(voice,false)),dest,sha,()->true);check(dest.length()==128);
   check(CoolVoiceInstaller.verified(dest,128,sha,()->true));check(!CoolVoiceInstaller.verified(dest,127,sha,()->true));check(!CoolVoiceInstaller.verified(dest,128,"0".repeat(64),()->true));
   CoolVoiceInstaller.reuseOrDownload("not-a-url",dest,sha,()->true,x->{});check(dest.length()==128);
   try{CoolVoiceInstaller.verified(dest,128,sha,()->false);throw new AssertionError("cancel ignored");}catch(IOException expected){check(dest.exists());}
   for(boolean extra:new boolean[]{false,true}){try{CoolVoiceInstaller.extractVoice(new ByteArrayInputStream(zip(voice,extra)),dest,extra?sha:"0".repeat(64),()->true);throw new AssertionError("bad archive accepted");}catch(IOException e){check(!dest.exists());}}
   try{CoolVoiceInstaller.extractVoice(new ByteArrayInputStream(zip(voice,false)),dest,sha,()->false);throw new AssertionError("cancel ignored");}catch(IOException e){check(!dest.exists());}
  }finally{VoicePack.remove(tmp);}
  System.out.println("Cool Style archive integrity, cancellation and redirect allowlist passed");
 }
}
