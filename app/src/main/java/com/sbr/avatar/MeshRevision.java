package com.sbr.avatar;
import java.io.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
/** Content identity for local copies, not a Hub revision assertion. */
final class MeshRevision {
 static final int MAX_BYTES=4*1024*1024;
 static String hash(String text)throws Exception{return hash(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));}
 static String hash(InputStream input)throws Exception{return hashBounded(input,MAX_BYTES);}
 static String hashCreatorTexture(InputStream input)throws Exception{return hashBounded(input,PngLayer.CREATOR_MAX_BYTES);}
 static String hashIkiModel(InputStream input)throws Exception{return hashBounded(input,32*1024*1024);}
 static String hashIkiArchive(InputStream input)throws Exception{return hashBounded(input,256*1024*1024);}
 static String hashIkiFile(File f)throws Exception{boolean split;try(InputStream in=new FileInputStream(f)){split=in.read()==0x50&&in.read()==0x4b&&in.read()==3&&in.read()==4;}return split?hashIkiArchive(new FileInputStream(f)):hashIkiModel(new FileInputStream(f));}
 static String hashIkiSource(InputStream input)throws Exception{return hashBounded(input,44*1024*1024);}
 private static String hashBounded(InputStream input,int maxBytes)throws Exception{
  if(input==null)throw new IOException("Missing input");
  MessageDigest digest=MessageDigest.getInstance("SHA-256");
  try(InputStream in=input){byte[] buf=new byte[8192];int n,total=0;while((n=in.read(buf))!=-1){if(n>maxBytes-total)throw new IOException("Mesh exceeds budget");total+=n;digest.update(buf,0,n);}}
  StringBuilder hex=new StringBuilder(64);for(byte b:digest.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));return hex.toString();
 }
 static boolean validHash(String s){return s!=null&&s.matches("[a-f0-9]{64}");}
 static boolean identical(long length,String hash,long expectedLength,String expectedHash){return length==expectedLength&&validHash(hash)&&validHash(expectedHash)&&hash.equals(expectedHash);}
}
