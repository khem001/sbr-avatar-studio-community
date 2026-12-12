package com.sbr.avatar;
import android.content.Context;
import android.net.Uri;
import android.webkit.*;
import java.io.*;
import java.util.*;
/** Guarded same-origin runtime for rights-confirmed local Iki models. No network fallback. */
final class IkiRuntimeRenderer {
 private static final String ORIGIN="https://iki.sbr.invalid";
 private static final Map<WebView,Session> sessions=new IdentityHashMap<>();
 private static final class Session{final Context context;final String id;final File file;Session(Context c,String i,File f){context=c.getApplicationContext();id=i;file=f;}}
 static synchronized boolean attached(WebView v){return sessions.containsKey(v);}
 static synchronized void release(WebView v){sessions.remove(v);}
 private static synchronized Session get(WebView v){return sessions.get(v);}
 static void verify(Context c,String id,File f)throws Exception{
  if(!f.isFile()||f.length()<1||f.length()>32L*1024*1024)throw new IOException("Iki file size");
  String hash=ModelLibrary.runtimeRightsHash(c,id);
  try(InputStream in=new FileInputStream(f)){if(!hash.equals(MeshRevision.hashIkiModel(in)))throw new IOException("Iki rights hash mismatch");}
 }
 static void load(Context c,WebView v,String id,File f,String options)throws Exception{
  release(v);if(!BuildConfig.IKI_CREATOR_ENABLED)throw new IOException("Iki disabled");
  synchronized(IkiRuntimeRenderer.class){if(sessions.size()>=4)throw new IOException("Iki renderer session limit");sessions.put(v,new Session(c,id,f));}
  v.getSettings().setBlockNetworkLoads(false);
  try{v.loadUrl(ORIGIN+"/iki/runtime.html?view=1"+options);}catch(RuntimeException e){release(v);throw e;}
 }
 private static WebResourceResponse deny(){return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));}
 static WebResourceResponse intercept(WebView v,WebResourceRequest r){
  Session s=get(v);if(s==null)return null;
  Uri u=r.getUrl();String p=u.getPath();
  if("data".equals(u.getScheme()))return null;
  if(!"https".equals(u.getScheme())||!"iki.sbr.invalid".equals(u.getHost())||u.getPort()!=-1||!"GET".equals(r.getMethod())||p==null)return deny();
  try{
   Map<String,String> headers=Collections.singletonMap("Cache-Control","no-store");
   if(p.equals("/iki/local-model")&&!r.isForMainFrame()){verify(s.context,s.id,s.file);return new WebResourceResponse("application/json","UTF-8",200,"OK",headers,new FileInputStream(s.file));}
   if(!p.equals("/iki/runtime.html")&&!p.matches("/iki/assets/[A-Za-z0-9_.-]+\\.(js|css)"))return deny();
   return new WebResourceResponse(p.endsWith(".js")?"application/javascript":p.endsWith(".css")?"text/css":"text/html","UTF-8",200,"OK",headers,s.context.getAssets().open(p.substring(1)));
  }catch(Exception e){return deny();}
 }
}
