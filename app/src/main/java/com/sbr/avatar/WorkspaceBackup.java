package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import java.util.function.BooleanSupplier;

/** Portable bounded export and private staging. Integrity is not authenticity. */
final class WorkspaceBackup {
 static final long MIB=1048576L, MAX_FILE=96*MIB;
 // Bound in-memory metadata, not the total streamed payload. Each record is >70 bytes.
 static final int MAX_MANIFEST=512*1024, MAX_ENTRIES=MAX_MANIFEST/70;
 static final String MANIFEST="SBR-BACKUP-SHA256.txt", HEADER="SBR-WORKSPACE-BACKUP/1\n", HEADER_V2="SBR-WORKSPACE-BACKUP/2\n", HEADER_V3="SBR-WORKSPACE-BACKUP/3\n", HEADER_V4="SBR-WORKSPACE-BACKUP/4\n", HEADER_V5="SBR-WORKSPACE-BACKUP/5\n", HEADER_V6="SBR-WORKSPACE-BACKUP/6\n";
 static boolean v3Model(String n){return n!=null&&n.startsWith("models/")&&n.endsWith(".sbrmesh3");}
 static boolean iki(String n){return v3Model(n)||(n!=null&&n.startsWith("models/")&&n.endsWith(".iki"));}
 static boolean ikiSource(String n){return n!=null&&n.matches("iki-source-v1/[a-f0-9]{64}\\.json");}
 static boolean ikiDraft(String n){return n!=null&&(n.equals("iki-rig-draft-v1/current")||n.matches("iki-rig-draft-v1/draft-[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}\\.zip"));}
 static String header(Collection<String> names){return names.stream().anyMatch(WorkspaceBackup::ikiDraft)?HEADER_V6:names.stream().anyMatch(WorkspaceBackup::ikiSource)?HEADER_V5:names.stream().anyMatch(WorkspaceBackup::v3Model)?HEADER_V4:names.stream().anyMatch(WorkspaceBackup::iki)?HEADER_V3:names.stream().anyMatch(WorkspaceBackup::v2)?HEADER_V2:HEADER;}
 static long fileLimit(String name){return "model-metadata.json".equals(name)?MAX_MANIFEST:"iki-rig-draft-v1/current".equals(name)?4096:ikiDraft(name)?256*MIB:ikiSource(name)?44*MIB:v3Model(name)?256*MIB:iki(name)?32*MIB:MAX_FILE;}
 static boolean v2(String n){return n!=null&&(n.startsWith("rig-texture-projects-v2/")||n.startsWith("models/")&&n.endsWith(".sbrv2"));}
 static boolean allowed(String n){
  return n!=null&&(n.equals("workspace-settings.json")||n.equals("model-metadata.json")||ikiSource(n)||ikiDraft(n)||
   n.matches("models/(?!\\.)[\\p{L}\\p{M}\\p{N}_ .()-]{1,90}\\.(svg|pngt|sbrmesh|sbrv2|iki|sbrmesh3)")||
   n.matches("rig-texture-projects-v2/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/(r|recovery)-[1-9][0-9]{0,17}\\.zip")||
   n.matches("(creator-projects-v1|rig-drafts-v1)/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/((r|recovery)-[1-9][0-9]{0,17}\\.zip|visual-[1-9][0-9]{0,17}\\.png)"));
 }
 static final class Item {
  final String name;final File file;final byte[] bytes;
  Item(String name,File file){this.name=name;this.file=file;bytes=null;}
  Item(String name,byte[] bytes){this.name=name;this.bytes=bytes;file=null;}
  long size(){return file==null?bytes.length:file.length();}
  InputStream open()throws IOException{return file==null?new ByteArrayInputStream(bytes):new FileInputStream(file);}
 }
 static List<Item> collect(File root)throws IOException{
  ArrayList<Item> result=new ArrayList<>();File canonical=root.getCanonicalFile();
  for(String base:new String[]{"models","creator-projects-v1","rig-drafts-v1","rig-texture-projects-v2"}){
   File folder=new File(canonical,base);if(!folder.exists())continue;
   if(!folder.getCanonicalFile().equals(folder)||!folder.isDirectory())throw new IOException("Invalid backup directory");
   File[] list=folder.listFiles();if(list==null)throw new IOException("Cannot list backup directory");
   for(File f:list){
    if(base.equals("models")){if(allowed(base+"/"+f.getName()))add(result,canonical,base+"/"+f.getName(),f);}
    else if(f.getName().matches("[0-9a-f-]{36}")){
     if(!f.getCanonicalFile().equals(f)||!f.isDirectory())throw new IOException("Invalid project directory");
     File[] files=f.listFiles();if(files==null)throw new IOException("Cannot list project");
     for(File revision:files){String name=base+"/"+f.getName()+"/"+revision.getName();if(allowed(name))add(result,canonical,name,revision);}
    }
   }
  }
  result.sort(Comparator.comparing(i->i.name));return result;
 }
 private static void add(List<Item> result,File root,String name,File f)throws IOException{
  if(!f.isFile()||Files.isSymbolicLink(f.toPath())||!f.getCanonicalFile().equals(new File(root,name)))throw new IOException("Invalid backup file");
  if(result.size()>=MAX_ENTRIES-2)throw new IOException("Too many entries");
  result.add(new Item(name,f));
 }
 static long estimate(List<Item> items)throws IOException{
  long sum=0,manifestBytes=HEADER_V6.getBytes(StandardCharsets.UTF_8).length;Set<String> names=new HashSet<>();
  if(items.size()>MAX_ENTRIES)throw new IOException("Entry limit");
  for(Item i:items){long size=i.size();if(!allowed(i.name)||!names.add(i.name)||size<1||size>fileLimit(i.name)||sum>Long.MAX_VALUE-size)throw new IOException("Backup size or path limit");sum+=size;manifestBytes+=record(i.name,size,"0".repeat(64)).getBytes(StandardCharsets.UTF_8).length;if(manifestBytes>MAX_MANIFEST)throw new IOException("Manifest limit");}
  return sum;
 }
 private static MessageDigest digest(){try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
 private static String hex(byte[] data){StringBuilder b=new StringBuilder();for(byte x:data)b.append(String.format(Locale.ROOT,"%02x",x&255));return b.toString();}
 private static void check(BooleanSupplier stop)throws IOException{if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");}
 private static String record(String name,long n,String hash){return hash+"\t"+n+"\t"+name+"\n";}
 static long write(OutputStream raw,List<Item> items,BooleanSupplier stop)throws IOException{
  // Freeze admitted lengths before callbacks or opening the ZIP. Never admit a
  // changed file using a second, unvalidated length read.
  items=new ArrayList<>(items);long[] expectedSizes=new long[items.size()],modified=new long[items.size()];
  for(int i=0;i<items.size();i++){Item item=items.get(i);expectedSizes[i]=item.size();modified[i]=item.file==null?0:item.file.lastModified();}
  estimate(items);StringBuilder manifest=new StringBuilder(header(items.stream().map(i->i.name).collect(java.util.stream.Collectors.toList())));long total=0;
  try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(raw))){
   zip.setLevel(1);byte[] buf=new byte[65536];
   for(int index=0;index<items.size();index++){Item item=items.get(index);check(stop);long expected=expectedSizes[index],n=0;
    if(expected<1||expected>fileLimit(item.name)||item.size()!=expected||item.file!=null&&item.file.lastModified()!=modified[index])throw new IOException("Backup changed or too large");
    MessageDigest sha=digest();zip.putNextEntry(new ZipEntry(item.name));
    try(InputStream in=item.open()){int count;while((count=in.read(buf))!=-1){check(stop);if(count>expected-n||count>Long.MAX_VALUE-total)throw new IOException("Backup changed or too large");zip.write(buf,0,count);sha.update(buf,0,count);n+=count;total+=count;}}
    if(n!=expected||item.size()!=expected||item.file!=null&&item.file.lastModified()!=modified[index])throw new IOException("Backup changed");zip.closeEntry();manifest.append(record(item.name,n,hex(sha.digest())));
   }
   // Detect earlier entries changed while later entries were being copied.
   for(int i=0;i<items.size();i++){check(stop);Item item=items.get(i);if(item.size()!=expectedSizes[i]||item.file!=null&&item.file.lastModified()!=modified[i])throw new IOException("Backup changed");}
   byte[] bytes=manifest.toString().getBytes(StandardCharsets.UTF_8);if(bytes.length>MAX_MANIFEST)throw new IOException("Manifest limit");
   check(stop);zip.putNextEntry(new ZipEntry(MANIFEST));zip.write(bytes);zip.closeEntry();zip.finish();
  }
  return total;
 }
 static int verify(InputStream raw,BooleanSupplier stop)throws IOException{return inspect(raw,null,stop);}
 static int stage(InputStream raw,File target,BooleanSupplier stop)throws IOException{
  if(!target.isDirectory()||Files.isSymbolicLink(target.toPath())||!target.getCanonicalFile().equals(target.getAbsoluteFile()))throw new IOException("Invalid staging directory");
  String[] existing=target.list();if(existing==null||existing.length!=0)throw new IOException("Staging directory must be empty");
  return inspect(raw,target,stop);
 }
 private static int inspect(InputStream raw,File target,BooleanSupplier stop)throws IOException{
  StringBuilder actual=new StringBuilder();Set<String> seen=new HashSet<>();long total=0;int manifestBytes=0;boolean manifest=false;
  try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(raw))){byte[] buf=new byte[65536];ZipEntry e;
   while((e=zip.getNextEntry())!=null){check(stop);String name=e.getName();if(manifest||e.isDirectory()||!seen.add(name))throw new IOException("Unexpected entry");
    if(MANIFEST.equals(name)){ByteArrayOutputStream out=new ByteArrayOutputStream();int count;while((count=zip.read(buf))!=-1){check(stop);if(count>MAX_MANIFEST-out.size())throw new IOException("Manifest limit");out.write(buf,0,count);}if(!Arrays.equals(out.toByteArray(),(header(seen)+actual).getBytes(StandardCharsets.UTF_8)))throw new IOException("Backup integrity mismatch");manifest=true;}
    else{if(!allowed(name)||seen.size()>MAX_ENTRIES)throw new IOException("Unexpected entry");MessageDigest sha=digest();long n=0;int count;
     File dest=target==null?null:new File(target,name);if(dest!=null){if(!dest.getCanonicalFile().equals(dest.getAbsoluteFile())||(!dest.getParentFile().isDirectory()&&!dest.getParentFile().mkdirs()))throw new IOException("Unsafe staging path");}
     try(OutputStream out=dest==null?null:Files.newOutputStream(dest.toPath(),java.nio.file.StandardOpenOption.CREATE_NEW,java.nio.file.StandardOpenOption.WRITE)){
      while((count=zip.read(buf))!=-1){check(stop);if(count>fileLimit(name)-n||count>Long.MAX_VALUE-total)throw new IOException("Backup size limit");
       if(out!=null){if(!LibraryStorage.enough(target.getUsableSpace(),count))throw new IOException("Insufficient staging space");out.write(buf,0,count);}
       sha.update(buf,0,count);n+=count;total+=count;}
     }if(n==0)throw new IOException("Empty file");String row=record(name,n,hex(sha.digest()));
     manifestBytes+=row.getBytes(StandardCharsets.UTF_8).length;if(manifestBytes>MAX_MANIFEST)throw new IOException("Manifest limit");actual.append(row);}
    zip.closeEntry();
   }
  }
  if(!manifest)throw new IOException("Incomplete backup");return seen.size()-1;
 }
}
