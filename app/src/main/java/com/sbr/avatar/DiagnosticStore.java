package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/** Private, bounded daily JSONL files. Only DiagnosticLog constructs records. */
final class DiagnosticStore {
 static final long DAY=86400000L,MAX_DAY=1024L*1024;
 static final int DAYS=7,MAX_LINE=4096;
 final File root;
 DiagnosticStore(File root){this.root=root;}
 private File[] files(){File[] f=root.listFiles((d,n)->n.matches("d-[0-9]{1,9}\\.jsonl"));return f==null?new File[0]:f;}
 private long day(File f){return Long.parseLong(f.getName().substring(2,f.getName().length()-6));}
 synchronized void prune(long now)throws IOException{
  long today=now/DAY;for(File f:files())if(day(f)<today-DAYS+1||day(f)>today)Files.deleteIfExists(f.toPath());
 }
 synchronized boolean append(long now,String line)throws IOException{
  if(now<0||line==null||line.indexOf('\n')>=0||line.indexOf('\r')>=0)throw new IOException("Invalid record");
  byte[] b=(line+"\n").getBytes(StandardCharsets.UTF_8);if(b.length>MAX_LINE)throw new IOException("Record too large");
  if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Cannot open diagnostics directory");
  prune(now);File f=new File(root,"d-"+now/DAY+".jsonl");
  // Recover only the incomplete final record; never join new JSON to a crash fragment.
  try(RandomAccessFile out=new RandomAccessFile(f,"rw")){
   long end=out.length();if(end>MAX_DAY)throw new IOException("Diagnostic file exceeds budget");
   if(end>0){out.seek(end-1);if(out.read()!='\n'){
    long floor=Math.max(0,end-MAX_LINE);long pos=end-1;
    while(pos>=floor){out.seek(pos);if(out.read()=='\n')break;pos--;}
    if(pos<floor&&floor>0)return false; // Unrecognizable tail: preserve the file.
    end=pos>=floor?pos+1:0;out.setLength(end);
   }}
   if(end+b.length>MAX_DAY)return false;out.seek(end);out.write(b);return true;
  }
 }
 synchronized long size(long now)throws IOException{prune(now);long n=0;for(File f:files())n+=f.length();return n;}
 synchronized int write(long now,OutputStream out)throws IOException{
  prune(now);File[] fs=files();Arrays.sort(fs,(a,b)->Long.compare(day(a),day(b)));int count=0;
  for(File f:fs){
   if(f.length()>MAX_DAY)throw new IOException("Diagnostic file exceeds budget");
   // Ignore an incomplete final line after a crash; don't emit a partial JSON record.
   try(InputStream in=new BufferedInputStream(new FileInputStream(f))){ByteArrayOutputStream line=new ByteArrayOutputStream();int c;
    while((c=in.read())!=-1){if(c=='\n'){if(line.size()>0&&line.size()<MAX_LINE){line.writeTo(out);out.write('\n');count++;}line.reset();}else{if(line.size()>=MAX_LINE)throw new IOException("Invalid diagnostic record");line.write(c);}}
   }
  }return count;
 }
 synchronized void clear()throws IOException{for(File f:files())Files.deleteIfExists(f.toPath());}
}
