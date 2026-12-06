package com.sbr.avatar;
import java.io.*;import java.nio.file.*;import java.util.zip.*;
public class VoicePackTest {
 static byte[] zip(String[] names,int size)throws Exception{ByteArrayOutputStream out=new ByteArrayOutputStream();try(ZipOutputStream z=new ZipOutputStream(out)){for(String n:names){z.putNextEntry(new ZipEntry(n));z.write(new byte[size]);z.closeEntry();}}return out.toByteArray();}
 static void reject(File dir,String[] names,int size)throws Exception{boolean failed=false;try{VoicePack.extract(new ByteArrayInputStream(zip(names,size)),dir,"test provenance",x->true,256,768);}catch(IOException e){failed=true;}if(!failed)throw new AssertionError("accepted unsafe pack");}
 public static void main(String[] a)throws Exception{File dir=Files.createTempDirectory("voicepack").toFile();try{VoicePack.extract(new ByteArrayInputStream(zip(VoicePack.REQUIRED,128)),dir,"test provenance",x->true,256,768);if(!new File(dir,"rights.txt").isFile())throw new AssertionError();reject(dir,new String[]{"../voice.onnx"},128);reject(dir,new String[]{"voice.pth"},128);reject(dir,new String[]{"voice.onnx"},128);reject(dir,VoicePack.REQUIRED,257);VoicePack.rename(dir,"เสียงทดสอบ");if(!VoicePack.name(dir).equals("เสียงทดสอบ")||VoicePack.size(dir)<384)throw new AssertionError("metadata");
 VoicePack.rename(dir,"  Model B  ");if(!VoicePack.name(dir).equals("Model B"))throw new AssertionError("rename");
 for(String invalid:new String[]{"","  ","bad\nname","bad\u202Ename","x".repeat(49)}){boolean rejected=false;try{VoicePack.rename(dir,invalid);}catch(IOException e){rejected=true;}if(!rejected||!VoicePack.name(dir).equals("Model B"))throw new AssertionError("invalid name");}
 if(!VoicePack.label(dir).startsWith("Model B · "))throw new AssertionError("label");
 System.out.println("Voice archive policy and library metadata tests passed");}finally{VoicePack.remove(dir);}}
}
