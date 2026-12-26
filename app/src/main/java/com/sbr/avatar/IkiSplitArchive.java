package com.sbr.avatar;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.zip.*;

/** Local split-model ZIP storage primitive. Caller must validate the descriptor
 * schema and ordered texture references before making an archive available to
 * the editor or runtime. No path extraction, network access or Base64 expansion. */
final class IkiSplitArchive {
 static final String DESCRIPTOR="model.json";
 static final int MAX_DESCRIPTOR=32*1024*1024, MAX_PAGE=68*1024*1024, MAX_PAGES=16;
 static final long MAX_ARCHIVE=256L*1024*1024, MAX_PIXELS=64_000_000L;
 static final class Page {
  final String hash;final long bytes;final int width,height;
  Page(String hash,long bytes,int width,int height)throws IOException{
   if(hash==null||!hash.matches("[a-f0-9]{64}")||bytes<45||bytes>MAX_PAGE||width<1||height<1||width>4096||height>4096)throw new IOException("Split texture envelope");
   this.hash=hash;this.bytes=bytes;this.width=width;this.height=height;
  }
  String path(){return "textures/"+hash+".png";}
 }
 interface Source {InputStream open(Page page)throws IOException;}
 interface ChunkReader {byte[] read(long offset,int length)throws IOException;}
 /** Adapt the existing bounded snapshot chunk protocol to the existing
  * archive writer. Keep at most one chunk and never seek or retry stale
  * offsets. EOF is known from the validated descriptor, not a remote hint.
  */
 static InputStream chunkStream(long size,int chunk,ChunkReader reader,BooleanSupplier stop)throws IOException{
  if(size<1||size>MAX_PAGE||chunk<1||chunk>24576||reader==null||stop==null)throw new IOException("Split chunk stream bounds");
  return new InputStream(){
   private long offset;
   private byte[] bytes;
   private int cursor;
   private boolean closed;
   private boolean availableChunk()throws IOException{
    check(stop);
    if(closed)throw new IOException("Split chunk stream closed");
    if(bytes!=null&&cursor<bytes.length)return true;
    bytes=null;cursor=0;
    if(offset==size)return false;
    int n=(int)Math.min(chunk,size-offset);
    byte[] next=reader.read(offset,n);check(stop);
    if(next==null||next.length!=n)throw new IOException("Split chunk length");
    bytes=next;offset+=n;return true;
   }
   @Override public int read()throws IOException{return availableChunk()?bytes[cursor++]&255:-1;}
   @Override public int read(byte[] out,int off,int len)throws IOException{
    if(off<0||len<0||off>out.length-len)throw new IndexOutOfBoundsException("Split chunk buffer bounds");
    if(len==0)return 0;
    if(!availableChunk())return -1;
    int n=Math.min(len,bytes.length-cursor);
    System.arraycopy(bytes,cursor,out,off,n);cursor+=n;return n;
   }
   @Override public void close(){closed=true;bytes=null;}
  };
 }
 static final class DeviceBudgetExceeded extends IOException{
  DeviceBudgetExceeded(){super("Texture budget exceeds current device profile");}
 }
 static void requireDeviceBudget(int count,long pixels,boolean high)throws IOException{
  if(count<1||count>(high?MAX_PAGES:8)||pixels<1||pixels>(high?MAX_PIXELS:32_000_000L))throw new DeviceBudgetExceeded();
 }
 static void requireDeviceBudget(Collection<Page> pages,boolean high)throws IOException{
  long pixels=0;for(Page p:pages)pixels+=(long)p.width*p.height;
  requireDeviceBudget(pages.size(),pixels,high);
 }
 private static void check(BooleanSupplier stop)throws IOException{
  if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Split archive cancelled");
 }
 private static Map<String,Page> plan(List<Page> pages,long descriptorBytes)throws IOException{
  if(pages==null||pages.isEmpty()||pages.size()>MAX_PAGES||descriptorBytes<1||descriptorBytes>MAX_DESCRIPTOR)throw new IOException("Split archive envelope");
  Map<String,Page> map=new LinkedHashMap<>();long total=descriptorBytes,pixels=0;
  for(Page p:pages){
   if(p==null||map.put(p.path(),p)!=null||(total+=p.bytes)>MAX_ARCHIVE||(pixels+=(long)p.width*p.height)>MAX_PIXELS)throw new IOException("Split archive budget or duplicate page");
  }
  return map;
 }
 private static String hex(byte[] bytes){
  StringBuilder s=new StringBuilder(64);for(byte b:bytes)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
 }
 /** Stream static PNG chunks, checking both per-chunk CRC and full SHA-256.
  * No decompression of pixels here; the existing decoder performs that check. */
 private static void png(InputStream source,OutputStream out,Page p,BooleanSupplier stop)throws Exception{
  MessageDigest sha=MessageDigest.getInstance("SHA-256");
  CRC32 zipCrc=new CRC32();
  long[] count={0};byte[] buffer=new byte[65536];
  InputStream checked=new FilterInputStream(source){
   @Override public int read(byte[] b,int off,int len)throws IOException{
    check(stop);int n=in.read(b,off,len);if(n>0){if((count[0]+=n)>p.bytes)throw new IOException("PNG length");sha.update(b,off,n);zipCrc.update(b,off,n);if(out!=null)out.write(b,off,n);}return n;
   }
   @Override public int read()throws IOException{byte[] one=new byte[1];return read(one,0,1)==-1?-1:one[0]&255;}
  };
  DataInputStream in=new DataInputStream(checked);
  byte[] sig=new byte[8];in.readFully(sig);
  if(!Arrays.equals(sig,new byte[]{(byte)137,80,78,71,13,10,26,10}))throw new IOException("PNG signature");
  boolean idat=false,end=false;int chunks=0;
  while(!end){
   check(stop);long size=Integer.toUnsignedLong(in.readInt());
   if(++chunks>4096||size>p.bytes-count[0]-8)throw new IOException("PNG chunk size");
   byte[] typeBytes=new byte[4];in.readFully(typeBytes);String type=new String(typeBytes,StandardCharsets.US_ASCII);
   if(!type.matches("[A-Za-z]{4}")||Set.of("acTL","fcTL","fdAT","iCCP","zTXt","iTXt").contains(type))throw new IOException("Unsupported PNG chunk");
   if(Character.isUpperCase(type.charAt(0))&&!Set.of("IHDR","PLTE","IDAT","IEND").contains(type))throw new IOException("Unknown PNG critical chunk");
   CRC32 crc=new CRC32();crc.update(typeBytes);
   if(chunks==1){
    if(!type.equals("IHDR")||size!=13)throw new IOException("PNG IHDR");
    in.readFully(buffer,0,13);crc.update(buffer,0,13);
    int w=java.nio.ByteBuffer.wrap(buffer).getInt(0),h=java.nio.ByteBuffer.wrap(buffer).getInt(4);
    if(w!=p.width||h!=p.height)throw new IOException("PNG dimensions");
   }else{
    if(type.equals("IHDR"))throw new IOException("Duplicate PNG IHDR");
    if(type.equals("IDAT"))idat=true;
    if(type.equals("IEND")){if(size!=0||!idat)throw new IOException("PNG end");end=true;}
    long left=size;while(left>0){int n=(int)Math.min(buffer.length,left);in.readFully(buffer,0,n);crc.update(buffer,0,n);left-=n;}
   }
   if(Integer.toUnsignedLong(in.readInt())!=crc.getValue())throw new IOException("PNG CRC");
  }
  if(in.read()!=-1||count[0]!=p.bytes||!hex(sha.digest()).equals(p.hash))throw new IOException("PNG length or SHA-256");
 }
 /** Verify archive identity and all pages, retaining only descriptor bytes.
  * The expected descriptor is supplied by a separately validated manifest. */
 static void verify(File file,byte[] descriptor,List<Page> pages,BooleanSupplier stop)throws Exception{
  check(stop);if(descriptor==null||!file.isFile()||file.length()<1||file.length()>MAX_ARCHIVE)throw new IOException("Split archive size");
  try(ZipFile zip=new ZipFile(file)){verify(zip,descriptor,pages,stop);}
 }
 /** Verify the same open ZIP handle used for later local reads. */
 static void verify(ZipFile zip,byte[] descriptor,List<Page> pages,BooleanSupplier stop)throws Exception{
  check(stop);if(descriptor==null)throw new IOException("Missing split descriptor");
  Map<String,Page> expected=plan(pages,descriptor.length);Set<String> seen=new HashSet<>();
   if(zip.size()!=expected.size()+1)throw new IOException("Split archive entries");
   Enumeration<? extends ZipEntry> rows=zip.entries();
   while(rows.hasMoreElements()){
    check(stop);ZipEntry e=rows.nextElement();String name=e.getName();
    if(e.isDirectory()||!seen.add(name))throw new IOException("Split archive path");
    if(DESCRIPTOR.equals(name)){
     TextureArchive.verifyEntry(zip,e,descriptor,MAX_DESCRIPTOR,stop);
    }else{
     Page p=expected.get(name);if(p==null||e.getSize()!=p.bytes||e.getCrc()<0)throw new IOException("Unexpected split texture");
     CRC32 crc=new CRC32();
     try(InputStream raw=zip.getInputStream(e);InputStream in=new CheckedInputStream(raw,crc)){png(in,null,p,stop);}
     if(crc.getValue()!=e.getCrc())throw new IOException("ZIP texture CRC");
    }
   }
  if(!seen.contains(DESCRIPTOR)||!seen.containsAll(expected.keySet()))throw new IOException("Missing split archive entry");
 }
 /** New immutable staged archive. No overwrite and no publication on cancellation. */
 static void write(File dest,byte[] descriptor,List<Page> pages,Source source,BooleanSupplier stop)throws Exception{
  if(descriptor==null||!Files.notExists(dest.toPath(),LinkOption.NOFOLLOW_LINKS))throw new IOException("Split output exists or descriptor missing");
  Map<String,Page> expected=plan(pages,descriptor.length);check(stop);
  File parent=dest.getAbsoluteFile().getParentFile();if(!parent.isDirectory())throw new IOException("Split output directory");
  long need=descriptor.length+1024*1024;for(Page page:pages)need+=page.bytes;
  if(parent.getUsableSpace()<need+128L*1024*1024)throw new IOException("Split storage reserve");
  File temp=File.createTempFile("iki-split-",".tmp",parent);
  try{
   try(FileOutputStream raw=new FileOutputStream(temp);ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(raw))){
    zip.setLevel(1);zip.putNextEntry(new ZipEntry(DESCRIPTOR));
    for(int i=0;i<descriptor.length;i+=65536){check(stop);zip.write(descriptor,i,Math.min(65536,descriptor.length-i));}zip.closeEntry();
    for(Page p:expected.values()){
     check(stop);zip.putNextEntry(new ZipEntry(p.path()));
     try(InputStream in=source.open(p)){if(in==null)throw new IOException("Missing split texture");png(in,zip,p,stop);}
     zip.closeEntry();
    }
    zip.finish();zip.flush();raw.getFD().sync();
   }
   verify(temp,descriptor,pages,stop);check(stop);
   // Android's SELinux policy denies hard links for ordinary apps. This
   // path is a unique, app-private staging file, not a registered model.
   // Claim the destination exclusively AFTER verifying the archive. Only
   // replace our own empty reservation with a same-directory atomic rename.
   // A concurrent writer or existing symlink/file must never be overwritten.
   Path target=dest.toPath();
   Files.createFile(target);
   boolean moved=false;
   try{
    check(stop);
    Files.move(temp.toPath(),target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    moved=true;
   }finally{if(!moved)Files.deleteIfExists(target);}
  }finally{Files.deleteIfExists(temp.toPath());}
 }
}
