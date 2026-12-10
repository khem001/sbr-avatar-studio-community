package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.json.JSONObject;

/** Private bounded direct-transfer metadata. No bearer token, PNG, URL, or arbitrary paths.
 * Same session/lease only. PUT intent survives restart; uncertain outcome cannot resend.
 */
final class HubDirectJournal {
 static final int MAX=64,MAX_ARCHIVED=4096,MAX_BYTES=8192;
 private final File root;
 private final java.util.function.LongSupplier seconds;
 HubDirectJournal(File root){this(root,()->System.currentTimeMillis()/1000);}
 HubDirectJournal(File root,java.util.function.LongSupplier seconds){this.root=root;this.seconds=seconds;}
 private static void need(boolean b)throws IOException{if(!b)throw new IOException("Direct journal conflict or unavailable");}
 private File path(HubDirectSession.Session s)throws Exception{
  need(root!=null);
  if(!root.exists()&&!root.mkdirs()&&!root.isDirectory())throw new IOException("Direct journal root");
  need(Files.isDirectory(root.toPath(),LinkOption.NOFOLLOW_LINKS));
  // Key across leases: a new lease must not silently overwrite the old transfer identity.
  String name=MeshRevision.hash(s.request.installation+"\n"+s.request.id)+".json";
  File current=new File(root,name),archive=new File(root,"acknowledged");
  if(archive.exists()){
   need(Files.isDirectory(archive.toPath(),LinkOption.NOFOLLOW_LINKS));
   File old=new File(archive,name);
   if(Files.exists(old.toPath(),LinkOption.NOFOLLOW_LINKS)){need(!Files.exists(current.toPath(),LinkOption.NOFOLLOW_LINKS));return old;}
  }
  return current;
 }
 private static JSONObject identity(HubDirectSession.Session s)throws Exception{
  return s.statusRequest().put("session_sha256",MeshRevision.hash(s.token));
 }
 private static JSONObject read(File f)throws Exception{
  need(Files.isRegularFile(f.toPath(),LinkOption.NOFOLLOW_LINKS)&&f.length()>0&&f.length()<=MAX_BYTES);
  JSONObject j=new JSONObject(new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8));
  need(j.length()==3||j.length()==4);return j;
 }
 private static void write(File f,JSONObject j)throws Exception{
  byte[] b=j.toString().getBytes(StandardCharsets.UTF_8);need(b.length<=MAX_BYTES);
  File tmp=new File(f.getParentFile(),f.getName()+".tmp");need(!Files.isSymbolicLink(tmp.toPath()));
  try{try(FileOutputStream out=new FileOutputStream(tmp)){out.write(b);out.getFD().sync();}
   Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
  }finally{Files.deleteIfExists(tmp.toPath());}
 }
 private JSONObject load(HubDirectSession.Session s)throws Exception{
  File f=path(s);if(!f.exists())return null;
  JSONObject j=read(f),expected=identity(s),actual=j.getJSONObject("binding");
  need(actual.length()==expected.length());HubDirectSession.same(expected,actual);
  need(j.getLong("expires_at")==s.expiry);
  String state=j.getString("state");need(state.equals("intent")||state.equals("verified")||state.equals("acknowledged"));
  if(state.equals("intent"))need(j.length()==3);
  else if(HubDirectSession.PUT.equals(s.request.direction)){need(j.length()==4);HubDirectSession.uploadReceipt(s.request,j.getJSONObject("receipt"));}
  else need(j.length()==3);
  return j;
 }
 private void capacity(File target)throws Exception{
  if(target.exists())return;
  File[] list=root.listFiles((dir,name)->name.matches("[a-f0-9]{64}\\.json"));need(list!=null);
  if(list.length<MAX)return;
  File archive=new File(root,"acknowledged");
  if(!archive.exists())need(archive.mkdir());
  need(Files.isDirectory(archive.toPath(),LinkOption.NOFOLLOW_LINKS));
  File[] archived=archive.listFiles();need(archived!=null&&archived.length<=MAX_ARCHIVED);
  int active=list.length,stored=archived.length;long now=seconds.getAsLong();
  for(File old:list){
   if(active<MAX||stored>=MAX_ARCHIVED)break;
   JSONObject entry=read(old);
   // Keep all unresolved and unexpired records in the active journal. Archive intact
   // completed records only; path() still checks their original identity across leases.
   if(!"acknowledged".equals(entry.getString("state"))||entry.getLong("expires_at")>=now)continue;
   File to=new File(archive,old.getName());need(!Files.exists(to.toPath(),LinkOption.NOFOLLOW_LINKS));
   Files.move(old.toPath(),to.toPath(),StandardCopyOption.ATOMIC_MOVE);
   active--;stored++;
  }
  need(active<MAX);
 }
 String state(HubDirectSession.Session s)throws Exception{synchronized(HubDirectJournal.class){JSONObject j=load(s);return j==null?"absent":j.getString("state");}}
 void beginUpload(HubDirectSession.Session s)throws Exception{synchronized(HubDirectJournal.class){
  need(HubDirectSession.PUT.equals(s.request.direction)&&load(s)==null);
  File f=path(s);capacity(f);write(f,new JSONObject().put("binding",identity(s)).put("expires_at",s.expiry).put("state","intent"));
 }}
 void verifiedUpload(HubDirectSession.Session s,JSONObject receipt)throws Exception{synchronized(HubDirectJournal.class){
  JSONObject j=load(s);need(j!=null&&"intent".equals(j.getString("state")));
  j.put("receipt",HubDirectSession.uploadReceipt(s.request,receipt)).put("state","verified");write(path(s),j);
 }}
 void verifyExistingUpload(HubDirectSession.Session s,JSONObject receipt)throws Exception{synchronized(HubDirectJournal.class){
  JSONObject j=load(s);need(j!=null&&("verified".equals(j.getString("state"))||"acknowledged".equals(j.getString("state"))));
  JSONObject expected=HubDirectSession.uploadReceipt(s.request,j.getJSONObject("receipt")),actual=HubDirectSession.uploadReceipt(s.request,receipt);
  HubDirectSession.same(expected,actual);
 }}
 void beginDownload(HubDirectSession.Session s)throws Exception{synchronized(HubDirectJournal.class){
  need(HubDirectSession.GET.equals(s.request.direction)&&load(s)==null);
  File f=path(s);capacity(f);write(f,new JSONObject().put("binding",identity(s)).put("expires_at",s.expiry).put("state","intent"));
 }}
 void verifiedDownload(HubDirectSession.Session s)throws Exception{synchronized(HubDirectJournal.class){
  need(HubDirectSession.GET.equals(s.request.direction));JSONObject j=load(s);
  if(j!=null){if("intent".equals(j.getString("state"))){j.put("state","verified");write(path(s),j);}return;}
  File f=path(s);capacity(f);write(f,new JSONObject().put("binding",identity(s)).put("expires_at",s.expiry).put("state","verified"));
 }}
 void acknowledged(HubDirectSession.Session s)throws Exception{synchronized(HubDirectJournal.class){
  JSONObject j=load(s);need(j!=null&&!"intent".equals(j.getString("state")));
  if(!"acknowledged".equals(j.getString("state"))){j.put("state","acknowledged");write(path(s),j);}
 }}
}
