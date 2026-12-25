package com.sbr.avatar;

import java.net.URI;

/** Explicit Canva view source only; no editor, login flow, local scheme or arbitrary browser. */
final class PresentationSource {
 private PresentationSource(){}
 private static URI view(String value){
  if(value==null||value.length()>4096)return null;
  try{
   URI u=new URI(value.trim());
   if(!"https".equalsIgnoreCase(u.getScheme())||!"www.canva.com".equalsIgnoreCase(u.getRawAuthority())||
      u.getRawPath()==null||!u.getRawPath().matches("/design/[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)?/view"))return null;
   return u;
  }catch(java.net.URISyntaxException e){return null;}
 }
 static String open(String input){
  URI u=view(input);if(u==null)return null;
  String query=u.getRawQuery();
  boolean embed=false;if(query!=null)for(String item:query.split("&"))if(item.equals("embed")||item.equals("embed=true"))embed=true;
  String joined=query==null||query.isEmpty()?"embed":query+(embed?"":"&embed");
  return "https://www.canva.com"+u.getRawPath()+"?"+joined+(u.getRawFragment()==null?"":"#"+u.getRawFragment());
 }
 static boolean sameView(String initial,String requested){
  URI a=view(initial),b=view(requested);
  return a!=null&&b!=null&&a.getRawPath().equals(b.getRawPath());
 }
}
