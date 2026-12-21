package com.sbr.avatar;
import java.io.*;
/** Disk reserve, not a count limit. Already-staged files need only the reserve. */
final class LibraryStorage {
 static final long RESERVE=128L*1024*1024;
 static boolean enough(long free,long incoming){return free>=RESERVE&&incoming>=0&&incoming<=free-RESERVE;}
 /** Stream a user-selected file against actual disk headroom, not its maximum format size.
  * The caller owns the temporary file and deletes it on any failure. */
 static long copyBounded(InputStream in,OutputStream out,long limit,java.util.function.LongSupplier free)throws IOException{
  if(in==null||out==null||limit<1)throw new IOException("Invalid import stream");
  byte[] buffer=new byte[256*1024];long total=0;int n;
  while((n=in.read(buffer))!=-1){
   if(n==0)throw new IOException("Empty read");
   if(n>limit-total)throw new IOException("Model archive budget");
   if(!enough(free.getAsLong(),n))throw new IOException("พื้นที่ว่างไม่พอสำหรับโมเดล");
   out.write(buffer,0,n);total+=n;
  }
  if(total==0)throw new IOException("Empty model");
  return total;
 }
 static void require(File directory,long incoming)throws IOException{if(!enough(directory.getUsableSpace(),incoming))throw new IOException("พื้นที่ว่างไม่พอสำหรับโมเดล");}
}
