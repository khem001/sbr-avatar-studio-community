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
  ok(WorkspaceBackup.allowed("models/ตัวละคร.sbrmesh"));
  ok(WorkspaceBackup.allowed("models/ภาพที่หนึ่ง.pngt"));ok(!WorkspaceBackup.allowed("models/.hidden.svg"));ok(!WorkspaceBackup.allowed("models/a\\b.svg"));ok(!WorkspaceBackup.allowed("models/a\tb.svg"));ok(!WorkspaceBackup.allowed("../token"));ok(!WorkspaceBackup.allowed("shared_prefs/hub.xml"));ok(!WorkspaceBackup.allowed("models/../x.svg"));ok(!WorkspaceBackup.allowed("connect-assets-v1/a.png"));ok(!WorkspaceBackup.allowed("creator-projects-v1/aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa/.stage-x"));
  byte[] payload="test only".getBytes(StandardCharsets.UTF_8);List<WorkspaceBackup.Item> items=Arrays.asList(new WorkspaceBackup.Item("models/test.svg",payload),new WorkspaceBackup.Item("workspace-settings.json","{}".getBytes(StandardCharsets.UTF_8)));
  ByteArrayOutputStream out=new ByteArrayOutputStream();WorkspaceBackup.write(out,items,()->false);ok(WorkspaceBackup.verify(new ByteArrayInputStream(out.toByteArray()),()->false)==2);
  reject(()->WorkspaceBackup.write(new ByteArrayOutputStream(),Arrays.asList(items.get(0),items.get(0)),()->false));
  reject(()->WorkspaceBackup.write(new ByteArrayOutputStream(),items,()->true));
  ByteArrayOutputStream missing=new ByteArrayOutputStream();try(ZipOutputStream zip=new ZipOutputStream(missing)){zip.putNextEntry(new ZipEntry("models/test.svg"));zip.write(payload);zip.closeEntry();}
  reject(()->WorkspaceBackup.verify(new ByteArrayInputStream(missing.toByteArray()),()->false));
  ByteArrayOutputStream tampered=new ByteArrayOutputStream();try(ZipInputStream src=new ZipInputStream(new ByteArrayInputStream(out.toByteArray()));ZipOutputStream dst=new ZipOutputStream(tampered)){ZipEntry e;while((e=src.getNextEntry())!=null){dst.putNextEntry(new ZipEntry(e.getName()));byte[] bytes=src.readAllBytes();if(e.getName().endsWith(".svg"))bytes[0]^=1;dst.write(bytes);dst.closeEntry();}}
  reject(()->WorkspaceBackup.verify(new ByteArrayInputStream(tampered.toByteArray()),()->false));
  System.out.println("Workspace backup allowlist, integrity, duplicate, cancellation and incomplete archive passed");
 }
}
