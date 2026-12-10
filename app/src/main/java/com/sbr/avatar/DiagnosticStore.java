package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/** Private, bounded daily JSONL files. Only DiagnosticLog constructs records. */
final class DiagnosticStore {
 static final long DAY=86400000L,MAX_DAY=1024L*1024,MAX_CRITICAL=256L*1024;
 static final int DAYS=7,MAX_LINE=4096;
 final File root;
 DiagnosticStore(File root){this.root=root;}
 private File[] files(){File[] f=root.listFiles((d,n)->n.matches("d-[0-9]{1,9}(?:-critical)?\\.jsonl"));return f==null?new File[0]:f;}
 private long day(File f){return Long.parseLong(f.getName().substring(2,f.getName().length()-6).replace("-critical",""));}
 synchronized void prune(long now)throws IOException{
  long today=now/DAY;for(File f:files())if(day(f)<today-DAYS+1||day(f)>today)Files.deleteIfExists(f.toPath());
 }
 synchronized boolean append(long now,String line)throws IOException{return append(now,line,false);}
 synchronized boolean append(long now,String line,boolean critical)throws IOException{
  if(now<0||line==null||line.indexOf('\n')>=0||line.indexOf('\r')>=0)throw new IOException("Invalid record");
  byte[] b=(line+"\n").getBytes(StandardCharsets.UTF_8);if(b.length>MAX_LINE)throw new IOException("Record too large");
  if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Cannot open diagnostics directory");
  prune(now);File f=new File(root,"d-"+now/DAY+(critical?"-critical":"")+".jsonl");long limit=critical?MAX_CRITICAL:MAX_DAY;
  // Recover only the incomplete final record; never join new JSON to a crash fragment.
  try(RandomAccessFile out=new RandomAccessFile(f,"rw")){
   long end=out.length();if(end>limit)throw new IOException("Diagnostic file exceeds budget");
   if(end>0){out.seek(end-1);if(out.read()!='\n'){
    long floor=Math.max(0,end-MAX_LINE);long pos=end-1;
    while(pos>=floor){out.seek(pos);if(out.read()=='\n')break;pos--;}
    if(pos<floor&&floor>0)return false; // Unrecognizable tail: preserve the file.
    end=pos>=floor?pos+1:0;out.setLength(end);
   }}
   if(end+b.length<=limit){out.seek(end);out.write(b);return true;}
  }
  // Rotate atomically at a complete-line boundary. If malformed, preserve evidence.
  File temp=new File(root,f.getName()+".rotate");long length=f.length();
  try(RandomAccessFile in=new RandomAccessFile(f,"r")){
   long cut=Math.max(1,length-limit*3/4),stop=Math.min(length,cut+MAX_LINE);in.seek(cut-1);
   if(in.read()!='\n'){boolean boundary=false;while(in.getFilePointer()<stop){if(in.read()=='\n'){boundary=true;break;}}if(!boundary||in.getFilePointer()==length)return false;}
   long remain=length-in.getFilePointer();if(remain+b.length>limit)return false;
   try(FileOutputStream out=new FileOutputStream(temp)){byte[] buffer=new byte[8192];while(remain>0){int n=in.read(buffer,0,(int)Math.min(remain,buffer.length));if(n<=0)throw new EOFException("Diagnostic rotate");out.write(buffer,0,n);remain-=n;}out.write(b);out.getFD().sync();}
  }catch(IOException e){Files.deleteIfExists(temp.toPath());throw e;}
  try{Files.move(temp.toPath(),f.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING);}finally{Files.deleteIfExists(temp.toPath());}
  return true;
 }
 synchronized long size(long now)throws IOException{prune(now);long n=0;for(File f:files())n+=f.length();return n;}
 synchronized int write(long now,OutputStream out)throws IOException{
  prune(now);File[] fs=files();Arrays.sort(fs,(a,b)->{int order=Long.compare(day(a),day(b));return order!=0?order:a.getName().compareTo(b.getName());});int count=0;
  for(File f:fs){
   if(f.length()>(f.getName().contains("-critical")?MAX_CRITICAL:MAX_DAY))throw new IOException("Diagnostic file exceeds budget");
   // Ignore an incomplete final line after a crash; don't emit a partial JSON record.
   try(InputStream in=new BufferedInputStream(new FileInputStream(f))){ByteArrayOutputStream line=new ByteArrayOutputStream();int c;
    while((c=in.read())!=-1){if(c=='\n'){if(line.size()>0&&line.size()<MAX_LINE){line.writeTo(out);out.write('\n');count++;}line.reset();}else{if(line.size()>=MAX_LINE)throw new IOException("Invalid diagnostic record");line.write(c);}}
   }
  }return count;
 }
 synchronized void clear()throws IOException{for(File f:files())Files.deleteIfExists(f.toPath());File[] temps=root.listFiles((d,n)->n.matches("d-[0-9]{1,9}(?:-critical)?\\.jsonl\\.rotate"));if(temps!=null)for(File f:temps)Files.deleteIfExists(f.toPath());}
}
