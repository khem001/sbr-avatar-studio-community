package com.sbr.avatar;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.security.MessageDigest;

/** Separate append-only model namespace for durable remote mutations. */
final class HubModelSlot {
 static final String PROTOCOL="sbr-iki-model-slot/1";
 static boolean valid(String id){return id!=null&&id.matches("SBR Job [a-f0-9]{64}\\.sbrmesh3");}
 static String derive(String installation,String request)throws Exception{
  if(installation==null||!installation.matches("[A-Za-z0-9_-]{1,128}")||request==null||!request.matches("[A-Za-z0-9_-]{1,80}"))throw new IOException("Model slot identity");
  byte[] digest=MessageDigest.getInstance("SHA-256").digest((PROTOCOL+"\n"+installation+"\n"+request).getBytes(StandardCharsets.UTF_8));
  StringBuilder hex=new StringBuilder(64);
  for(byte b:digest){hex.append(Character.forDigit((b>>>4)&15,16));hex.append(Character.forDigit(b&15,16));}
  return "SBR Job "+hex+".sbrmesh3";
 }
 static void requireUnused(File target,boolean rights,boolean revision)throws IOException{
  if(target==null||!valid(target.getName())||rights||revision||Files.exists(target.toPath(),LinkOption.NOFOLLOW_LINKS)||!Files.notExists(target.toPath(),LinkOption.NOFOLLOW_LINKS))throw new IOException("Model slot occupied or unavailable");
 }
}
