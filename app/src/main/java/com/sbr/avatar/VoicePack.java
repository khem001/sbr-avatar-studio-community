package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
/** Strict one-archive import. No extraction paths are supplied by the archive. */
final class VoicePack {
 static final long LIMIT=512L*1024*1024,TOTAL=1536L*1024*1024,MARGIN=300L*1024*1024;
 static final String[] REQUIRED={"contentvec.onnx","rmvpe.onnx","voice.onnx"};
 static final Set<String> ALLOWED=new HashSet<>(Arrays.asList("contentvec.onnx","rmvpe.onnx","voice.onnx","LICENSE.txt"));
 interface Space{boolean available(long remaining);}
 static void extract(InputStream source,File dir,String rights,Space space)throws Exception{extract(source,dir,rights,space,LIMIT,TOTAL);}
 static void extract(InputStream source,File dir,String rights,Space space,long each,long max)throws Exception{
  if(source==null)throw new IOException("เปิดแพ็กไม่ได้");if(rights==null||rights.trim().length()<5||rights.length()>2000)throw new IOException("ต้องบันทึกที่มาและสิทธิ์ของโมเดลทั้งสาม");
  Set<String> found=new HashSet<>();long total=0;StringBuilder record=new StringBuilder("ผู้ใช้นำเข้าเองและยืนยันสิทธิ์: "+rights.trim()+"\n");
  try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(source))){
   ZipEntry e;byte[] buf=new byte[65536];while((e=zip.getNextEntry())!=null){
    String name=e.getName();if(e.isDirectory()||!ALLOWED.contains(name)||!found.add(name))throw new IOException("แพ็กรองรับเฉพาะไฟล์ ONNX ตามชื่อที่กำหนดและ LICENSE.txt ที่ root; ไม่รองรับ PTH/INDEX");
    long limit=name.equals("LICENSE.txt")?65536:each;if(e.getSize()>limit)throw new IOException("ไฟล์ใหญ่เกินกำหนด");
    MessageDigest digest=MessageDigest.getInstance("SHA-256");long size=0;
    try(OutputStream out=new BufferedOutputStream(new FileOutputStream(new File(dir,name)))){
     int n;while((n=zip.read(buf))!=-1){size+=n;total+=n;if(size>limit||total>max||!space.available(MARGIN))throw new IOException("เกินขนาดหรือพื้นที่ไม่พอ");out.write(buf,0,n);digest.update(buf,0,n);}
    }
    if(size<(name.equals("LICENSE.txt")?1:64))throw new IOException("ไฟล์ไม่สมบูรณ์");zip.closeEntry();record.append(name).append(" · ").append(size).append(" bytes · SHA-256 ");for(byte b:digest.digest())record.append(String.format(Locale.ROOT,"%02x",b&255));record.append('\n');
   }
  }
  if(!found.containsAll(Arrays.asList(REQUIRED)))throw new IOException("แพ็กไม่ครบ contentvec.onnx / rmvpe.onnx / voice.onnx");
  try(OutputStream out=new FileOutputStream(new File(dir,"rights.txt"))){out.write(record.toString().getBytes(StandardCharsets.UTF_8));}
 }
 static String validName(String value)throws IOException{
  if(value==null)throw new IOException("ระบุชื่อโมเดล");
  String name=value.trim();
  if(name.isEmpty()||name.length()>48||name.codePoints().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT||c==0x2028||c==0x2029))throw new IOException("ชื่อโมเดลต้องมี 1–48 ตัวอักษรและไม่มีอักขระควบคุม");
  return name;
 }
 static String name(File pack){
  File f=new File(pack,"display-name.txt");
  if(f.isFile()&&f.length()<=256)try{return validName(new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8));}catch(IOException ignored){}
  String id=pack.getName();return "Voice "+id.substring(Math.max(0,id.length()-8));
 }
 static void rename(File pack,String label)throws IOException{
  String value=validName(label);
  File target=new File(pack,"display-name.txt"),tmp=File.createTempFile("label-",".tmp",pack);
  try{Files.write(tmp.toPath(),value.getBytes(StandardCharsets.UTF_8));Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}finally{tmp.delete();}
 }
 static long size(File pack){long bytes=0;File[] items=pack.listFiles(File::isFile);if(items!=null)for(File item:items)bytes+=item.length();return bytes;}
 static String label(File pack){return name(pack)+" · "+formatSize(size(pack));}
 static String formatSize(long bytes){return String.format(Locale.US,"%.1f MB",bytes/1000000.0);}
 static void remove(File f){if(f.isDirectory()){File[] children=f.listFiles();if(children!=null)for(File c:children)remove(c);}f.delete();}
}
