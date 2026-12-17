package com.sbr.avatar;

import java.io.*;
import java.util.function.BooleanSupplier;

/** Pure candidate response contract. Does not open a URL or advertise a capability. */
final class HubDirectPngResponse {
 static final int MAX_BYTES=2*1024*1024;
 static final class Range {
  final int total,start,end;
  final boolean ranged;
  private Range(int total,int start,int end){this.total=total;this.start=start;this.end=end;ranged=start!=0||end!=total-1;}
  int length(){return end-start+1;}
  String requestHeader(){return ranged?"bytes="+start+"-"+end:null;}
 }
 /** Default maxResponse=MAX_BYTES means one GET for a new file, or its remaining suffix. */
 static Range plan(int total,int offset,int maxResponse)throws IOException{
  if(total<1||total>MAX_BYTES||offset<0||offset>=total||maxResponse<1||maxResponse>MAX_BYTES)throw new IOException("Direct range bounds");
  return new Range(total,offset,offset+Math.min(total-offset,maxResponse)-1);
 }
 private static boolean strongTag(String tag){return tag!=null&&tag.matches("\"[\\x21\\x23-\\x7e]{1,128}\"");}
 static void validate(Range range,int status,String type,String encoding,String length,String contentRange,String etag,String expectedEtag)throws IOException{
  if(range==null||status!=(range.ranged?206:200))throw new IOException("Direct HTTP status");
  if(!"image/png".equalsIgnoreCase(type)||encoding!=null&&!"identity".equalsIgnoreCase(encoding))throw new IOException("Direct content type or encoding");
  if(!Integer.toString(range.length()).equals(length))throw new IOException("Direct content length");
  String expectedRange="bytes "+range.start+"-"+range.end+"/"+range.total;
  if(range.ranged?!expectedRange.equals(contentRange):contentRange!=null)throw new IOException("Direct content range");
  if(!strongTag(expectedEtag)||!expectedEtag.equals(etag))throw new IOException("Direct ETag");
 }
 private static void check(BooleanSupplier permitted)throws InterruptedIOException{
  if(!permitted.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Direct cancelled");
 }
 /** Buffer only one validated response, at most 2 MiB; never hand a short/long body to storage. */
 static byte[] read(Range range,InputStream in,BooleanSupplier permitted)throws IOException{return read(range,in,permitted,null);}
 static byte[] read(Range range,InputStream in,BooleanSupplier permitted,java.util.function.LongConsumer progress)throws IOException{
  if(range==null||in==null||permitted==null)throw new IOException("Direct input");
  try(InputStream raw=in){
   check(permitted);byte[] bytes=new byte[range.length()];int pos=0;
   while(pos<bytes.length){check(permitted);int n=raw.read(bytes,pos,Math.min(65536,bytes.length-pos));check(permitted);if(n<=0)throw new EOFException("Direct short or stalled body");pos+=n;if(progress!=null)progress.accept((long)range.start+pos);}
   check(permitted);if(raw.read()!=-1)throw new IOException("Direct long body");check(permitted);return bytes;
  }
 }
}
