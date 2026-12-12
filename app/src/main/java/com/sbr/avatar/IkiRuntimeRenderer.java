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
 private static final class Session{
  final Context context;final String id;final File file;final boolean split;IkiSplitModel archive;boolean closed;
  Session(Context c,String i,File f,boolean split){context=c.getApplicationContext();id=i;file=f;this.split=split;}
  synchronized InputStream descriptor()throws Exception{
   if(closed)throw new IOException("Iki session closed");
   if(!split){verify(context,id,file);return new FileInputStream(file);}
   if(archive==null){
    String hash=ModelLibrary.runtimeRightsHash(context,id);
    if(!hash.equals(MeshRevision.hashIkiArchive(new FileInputStream(file))))throw new IOException("Split rights hash mismatch");
    IkiSplitModel candidate=IkiSplitModel.open(file,()->Thread.currentThread().isInterrupted());
    boolean ok=false;
    try{if(!hash.equals(MeshRevision.hashIkiArchive(new FileInputStream(file))))throw new IOException("Split file changed");archive=candidate;ok=true;}
    finally{if(!ok)candidate.close();}
   }
   return archive.descriptor();
  }
  synchronized InputStream texture(String hash)throws IOException{if(closed||archive==null)throw new IOException("Split session unavailable");return archive.texture(hash);}
  synchronized void close(){closed=true;if(archive!=null){try{archive.close();}catch(IOException ignored){}archive=null;}}
 }
 static synchronized boolean attached(WebView v){return sessions.containsKey(v);}
 static void release(WebView v){Session s;synchronized(IkiRuntimeRenderer.class){s=sessions.remove(v);}if(s!=null)s.close();}
 private static synchronized Session get(WebView v){return sessions.get(v);}
 static void verify(Context c,String id,File f)throws Exception{
  if(!f.isFile()||f.length()<1||f.length()>32L*1024*1024)throw new IOException("Iki file size");
  String hash=ModelLibrary.runtimeRightsHash(c,id);
  try(InputStream in=new FileInputStream(f)){if(!hash.equals(MeshRevision.hashIkiModel(in)))throw new IOException("Iki rights hash mismatch");}
 }
 static void load(Context c,WebView v,String id,File f,String options)throws Exception{
  start(c,v,id,f,options,false);
 }
 /** Staged split reader; library publication must opt in after editor and backup support. */
 static void loadSplit(Context c,WebView v,String id,File f,String options)throws Exception{
  if(!IkiSplitModel.isArchive(f))throw new IOException("Split archive required");start(c,v,id,f,options,true);
 }
 private static void start(Context c,WebView v,String id,File f,String options,boolean split)throws Exception{
  release(v);if(!BuildConfig.IKI_CREATOR_ENABLED)throw new IOException("Iki disabled");
  synchronized(IkiRuntimeRenderer.class){if(sessions.size()>=4)throw new IOException("Iki renderer session limit");sessions.put(v,new Session(c,id,f,split));}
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
   if(p.equals("/iki/local-model")&&!r.isForMainFrame())return new WebResourceResponse("application/json","UTF-8",200,"OK",headers,s.descriptor());
   if(s.split&&!r.isForMainFrame()&&u.getQuery()==null&&p.matches("/iki/local-texture/[a-f0-9]{64}\\.png")){
    String hash=p.substring("/iki/local-texture/".length(),p.length()-4);
    return new WebResourceResponse("image/png",null,200,"OK",headers,s.texture(hash));
   }
   if(!p.equals("/iki/runtime.html")&&!p.matches("/iki/assets/[A-Za-z0-9_.-]+\\.(js|css)"))return deny();
   return new WebResourceResponse(p.endsWith(".js")?"application/javascript":p.endsWith(".css")?"text/css":"text/html","UTF-8",200,"OK",headers,s.context.getAssets().open(p.substring(1)));
  }catch(Exception e){return deny();}
 }
}
