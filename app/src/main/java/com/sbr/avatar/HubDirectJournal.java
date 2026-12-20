package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.json.JSONObject;

/** Private bounded direct-transfer metadata. No bearer token, PNG, URL, or arbitrary paths.
 * Same session/lease only. PUT intent survives restart; uncertain outcome cannot resend.
 */
final class HubDirectJournal {
 static final int MAX_BYTES=8192;
 static final long ACK_RETENTION_SECONDS=7L*24*60*60;
 private final File root;
 private final java.util.function.LongSupplier freeBytes;
 HubDirectJournal(File root){this(root,root::getUsableSpace);}
 HubDirectJournal(File root,java.util.function.LongSupplier freeBytes){this.root=root;this.freeBytes=freeBytes;}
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
  JSONObject j=read(f);
  // A retired key is never treated as absent, even under a new lease.
  need(!"retired_ack".equals(j.optString("state")));
  JSONObject expected=identity(s),actual=j.getJSONObject("binding");
  need(actual.length()==expected.length());HubDirectSession.same(expected,actual);
  need(j.getLong("expires_at")==s.expiry);
  String state=j.getString("state");need(state.equals("intent")||state.equals("verified")||state.equals("acknowledged"));
  if(state.equals("intent"))need(j.length()==3);
  else if(HubDirectSession.PUT.equals(s.request.direction)){need(j.length()==4);HubDirectSession.uploadReceipt(s.request,j.getJSONObject("receipt"));}
  else need(j.length()==3);
  return j;
 }
 /** Cold-process maintenance only. Keep full unresolved or recent records.
  * A compact tombstone remains at the exact existing key, so neither a new
  * lease nor a restart can make a previously acknowledged transfer absent. */
 static synchronized void compactAcknowledged(File root,long now)throws IOException{
  if(now<0||root==null||!Files.isDirectory(root.toPath(),LinkOption.NOFOLLOW_LINKS))return;
  compactDirectory(root,now);
  File archive=new File(root,"acknowledged");
  if(Files.isDirectory(archive.toPath(),LinkOption.NOFOLLOW_LINKS))compactDirectory(archive,now);
 }
 private static void compactDirectory(File root,long now)throws IOException{
  try(DirectoryStream<Path> entries=Files.newDirectoryStream(root.toPath())){
   for(Path path:entries){
    if(!path.getFileName().toString().matches("[a-f0-9]{64}\\.json")||!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))continue;
    try{
     JSONObject j=read(path.toFile());
     if(!"acknowledged".equals(j.optString("state")))continue;
     long expiry=j.getLong("expires_at");
     if(expiry<=0||now<expiry||now-expiry<ACK_RETENTION_SECONDS)continue;
     JSONObject binding=j.getJSONObject("binding");
     String installation=binding.getString("installation_id"),transfer=binding.getString("transfer_id");
     if(!installation.matches("[A-Za-z0-9_-]{1,128}")||!transfer.matches("[A-Za-z0-9_-]{1,100}")||
       !path.getFileName().toString().equals(MeshRevision.hash(installation+"\n"+transfer)+".json")||
       !HubDirectSession.PROTOCOL.equals(binding.optString("protocol"))||
       !MeshRevision.validHash(binding.optString("session_sha256"))||binding.getLong("expires_at")!=expiry)continue;
     String direction=binding.optString("direction");
     if(HubDirectSession.GET.equals(direction)){if(j.length()!=3)continue;}
     else if(HubDirectSession.PUT.equals(direction)){
      JSONObject receipt=j.getJSONObject("receipt");
      if(j.length()!=4||!Boolean.TRUE.equals(receipt.opt("stored"))||!transfer.equals(receipt.optString("transfer_id"))||
         !binding.getString("sha256").equals(receipt.optString("sha256"))||binding.getInt("total_bytes")!=receipt.getInt("total_bytes"))continue;
     }else continue;
     write(path.toFile(),new JSONObject().put("state","retired_ack").put("expires_at",expiry).put("evidence_sha256",MeshRevision.hash(j.toString())));
    }catch(Exception unreadable){/* Retain malformed or uncompactable evidence. */}
   }
  }
 }
 // No fixed active/archive count. Read old acknowledged archives in place;
 // new records stay in the same keyed journal, without scanning other jobs.
 private void capacity(File target)throws Exception{
  if(!target.exists())need(LibraryStorage.enough(freeBytes.getAsLong(),2L*MAX_BYTES));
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
