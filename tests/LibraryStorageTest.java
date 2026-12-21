package com.sbr.avatar;
import java.io.*;
public final class LibraryStorageTest {
 static void reject(InputStream in,ByteArrayOutputStream out,long cap,java.util.function.LongSupplier free)throws Exception{
  try{LibraryStorage.copyBounded(in,out,cap,free);throw new AssertionError("Invalid stream accepted");}catch(IOException expected){}
 }
 public static void main(String[] args)throws Exception{
  byte[] data=new byte[300000];for(int i=0;i<data.length;i++)data[i]=(byte)i;
  ByteArrayOutputStream out=new ByteArrayOutputStream();
  long reserve=LibraryStorage.RESERVE;
  long n=LibraryStorage.copyBounded(new ByteArrayInputStream(data),out,1024L*1024*1024,()->reserve+data.length-out.size());
  if(n!=data.length||!java.util.Arrays.equals(out.toByteArray(),data))throw new AssertionError("Actual-size import");
  out.reset();reject(new ByteArrayInputStream(data),out,data.length-1,()->Long.MAX_VALUE);
  out.reset();reject(new ByteArrayInputStream(data),out,data.length,()->reserve+data.length-out.size()-1);
  if(out.size()>=data.length)throw new AssertionError("Disk reserve");
  out.reset();reject(new ByteArrayInputStream(new byte[0]),out,data.length,()->Long.MAX_VALUE);
  System.out.println("Actual-size model import, format bound and disk reserve passed");
 }
}
