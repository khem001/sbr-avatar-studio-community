package com.sbr.avatar;

public final class IkiResourceRouteTest {
 private static int checks;
 private static void ok(boolean b){if(!b)throw new AssertionError("check "+checks);checks++;}
 public static void main(String[] args){
  String path="/iki/index.html",hash="a1".repeat(32),texture="/iki/local-texture/"+hash+".png";
  for(String scheme:new String[]{"https","http","data",null})
   for(String host:new String[]{"iki.sbr.invalid","evil.example","iki.sbr.invalid.evil.example",null})
    for(int port:new int[]{-1,443,80})
     for(String method:new String[]{"GET","POST","get",null})
      for(String p:new String[]{path,null})
       ok(IkiResourceRoute.local(scheme,host,port,method,p)==("https".equals(scheme)&&"iki.sbr.invalid".equals(host)&&port==-1&&"GET".equals(method)&&p!=null));
  ok(hash.equals(IkiResourceRoute.textureHash(texture,null,false)));
  ok(IkiResourceRoute.textureHash(texture,"",false)==null);
  ok(IkiResourceRoute.textureHash(texture,"x=1",false)==null);
  ok(IkiResourceRoute.textureHash(texture,null,true)==null);
  for(String bad:new String[]{null,texture+"/",texture.replace("a1","A1"),texture.replace(".png",".jpg"),texture.replace("/iki/local-texture/","/iki/../local-texture/"),"/iki/local-texture/a.png"})ok(IkiResourceRoute.textureHash(bad,null,false)==null);
  ok("text/html".equals(IkiResourceRoute.assetMime(path,false)));
  ok("text/html".equals(IkiResourceRoute.assetMime("/iki/runtime.html",true)));
  ok(IkiResourceRoute.assetMime(path,true)==null);
  ok(IkiResourceRoute.assetMime("/iki/runtime.html",false)==null);
  for(boolean runtime:new boolean[]{false,true}){
   ok("application/javascript".equals(IkiResourceRoute.assetMime("/iki/assets/App-1.2.js",runtime)));
   ok("text/css".equals(IkiResourceRoute.assetMime("/iki/assets/main_1.css",runtime)));
   for(String bad:new String[]{null,"/iki/assets/a/b.js","/iki/assets/a.js/","/iki/assets/a.png","/iki/assets/../a.js","/iki/local-model",texture})ok(IkiResourceRoute.assetMime(bad,runtime)==null);
  }
  System.out.println("IkiResourceRouteTest: "+checks+" checks passed");
 }
}
