package com.sbr.avatar;

import java.util.regex.Pattern;

/** Common local Iki resource routing. Each owner still authorizes its session and data. */
final class IkiResourceRoute {
 private static final Pattern ASSET=Pattern.compile("/iki/assets/[A-Za-z0-9_.-]+\\.(js|css)");
 private static final Pattern TEXTURE=Pattern.compile("/iki/local-texture/[a-f0-9]{64}\\.png");
 private IkiResourceRoute(){}
 static boolean local(String scheme,String host,int port,String method,String path){
  return "https".equals(scheme)&&"iki.sbr.invalid".equals(host)&&port==-1&&"GET".equals(method)&&path!=null;
 }
 static String textureHash(String path,String query,boolean mainFrame){
  if(mainFrame||query!=null||path==null||!TEXTURE.matcher(path).matches())return null;
  return path.substring("/iki/local-texture/".length(),path.length()-4);
 }
 static String assetMime(String path,boolean runtime){
  if(path==null)return null;
  if(path.equals(runtime?"/iki/runtime.html":"/iki/index.html"))return "text/html";
  if(!ASSET.matcher(path).matches())return null;
  return path.endsWith(".js")?"application/javascript":"text/css";
 }
}
