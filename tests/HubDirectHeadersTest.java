package com.sbr.avatar;
import java.io.*;
import java.util.*;
public final class HubDirectHeadersTest {
 static int checks;
 interface Action{void run()throws Exception;}
 static void ok(boolean v){if(!v)throw new AssertionError();checks++;}
 static void reject(Action a)throws Exception{try{a.run();}catch(IOException expected){checks++;return;}throw new AssertionError("Accepted ambiguous header");}
 public static void main(String[] args)throws Exception{
  Map<String,List<String>> h=new HashMap<>();h.put(null,Collections.singletonList("HTTP/1.1 200 OK"));h.put("content-length",Collections.singletonList("118"));
  ok("118".equals(HubDirectHeaders.single(h,"Content-Length")));ok(HubDirectHeaders.single(h,"ETag")==null);
  HubDirectHeaders.requireNoTransferEncoding(h);checks++;
  h.put("Content-Length",Collections.singletonList("118"));reject(()->HubDirectHeaders.single(h,"Content-Length"));h.remove("Content-Length");
  h.put("content-length",Arrays.asList("118","118"));reject(()->HubDirectHeaders.single(h,"Content-Length"));
  h.put("content-length",Collections.singletonList("118\r\n"));reject(()->HubDirectHeaders.single(h,"Content-Length"));
  h.put("Transfer-Encoding",Collections.singletonList("chunked"));reject(()->HubDirectHeaders.requireNoTransferEncoding(h));
  h.put("empty",Collections.emptyList());reject(()->HubDirectHeaders.single(h,"empty"));
  h.put("invalid",Collections.singletonList(null));reject(()->HubDirectHeaders.single(h,"invalid"));
  ok("\"abc\"".equals(HubDirectHeaders.strongEtag("\"abc\"")));
  reject(()->HubDirectHeaders.strongEtag("W/\"abc\""));reject(()->HubDirectHeaders.strongEtag("\"a\r\nb\""));reject(()->HubDirectHeaders.strongEtag(null));
  String hash="a".repeat(64);
  ok(("\""+hash+"\"").equals(HubDirectHeaders.pngEtag(hash,"\""+hash+"\"")));
  reject(()->HubDirectHeaders.pngEtag(hash,"\"abc\""));
  reject(()->HubDirectHeaders.pngEtag(hash,"W/\""+hash+"\""));
  reject(()->HubDirectHeaders.pngEtag("b".repeat(64),"\""+hash+"\""));
  System.out.println("HubDirectHeadersTest: "+checks+" checks passed");
 }
}
