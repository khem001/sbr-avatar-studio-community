package com.sbr.avatar;

import java.io.IOException;
import java.util.*;

/** Strict single-valued response metadata; no untrusted header values in exceptions. */
final class HubDirectHeaders {
 static String single(Map<String,List<String>> headers,String name)throws IOException{
  if(headers==null||name==null)throw new IOException("Direct headers missing");
  String result=null;boolean seen=false;
  for(Map.Entry<String,List<String>> e:headers.entrySet()){
   if(e.getKey()==null||!name.equalsIgnoreCase(e.getKey()))continue;
   List<String> values=e.getValue();
   if(seen||values==null||values.size()!=1||values.get(0)==null)throw new IOException("Direct ambiguous header");
   result=values.get(0);seen=true;
   if(result.isEmpty()||result.indexOf('\r')>=0||result.indexOf('\n')>=0||result.indexOf('\0')>=0)throw new IOException("Direct invalid header");
  }
  return result;
 }
 static void requireNoTransferEncoding(Map<String,List<String>> headers)throws IOException{
  if(single(headers,"Transfer-Encoding")!=null)throw new IOException("Direct ambiguous body framing");
 }
 static String pngEtag(String hash,String tag)throws IOException{
  if(hash==null||!hash.matches("[a-f0-9]{64}")||!("\""+hash+"\"").equals(strongEtag(tag)))throw new IOException("Direct ETag does not match PNG hash");
  return tag;
 }
 static String strongEtag(String tag)throws IOException{
  if(tag==null||!tag.matches("\"[\\x21\\x23-\\x7e]{1,128}\""))throw new IOException("Direct invalid ETag");
  return tag;
 }
}
