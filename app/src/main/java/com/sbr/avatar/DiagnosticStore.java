package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** Local segmented JSONL, total retention budget (not a daily quota).
 * Legacy daily files are segment zero; no destructive migration. */
final class DiagnosticStore {
 static final long DAY=86400000L,MIB=1048576L,MAX_DAY=MIB,MAX_CRITICAL=256L*1024;
 static final int DAYS=7,MAX_LINE=4096;
 static final long SEGMENT=8*MIB,MAX_TOTAL=5120*MIB,REMOTE_SCAN=7*(MAX_DAY+MAX_CRITICAL);
 /** Android 17.0/17.1 memory limiter is identified by the documented marker.
  * Only classified labels leave this method, never the raw description. */
 static String exitReasonLabel(int reason,String description){
  if(reason==13&&description!=null&&description.contains("MemoryLimiter:AnonSwap"))return "เกินเกณฑ์ RAM ของระบบ (MemoryLimiter)";
  switch(reason){
   case 3:return "หน่วยความจำระบบต่ำ";
   case 4:return "Java crash";
   case 5:return "Native crash";
   case 6:return "ANR";
   case 9:return "ใช้ทรัพยากรสูง";
   case 10:return "ผู้ใช้สั่งปิด";
   case 13:return "สาเหตุอื่น";
   default:return "รหัส "+reason;
  }
 }
 final File root;
 static int eventGroup(String event){
  if(event.startsWith("HUB_"))return Policy.CONNECT;
  if(event.startsWith("VOICE_"))return Policy.VOICE;
  if(event.equals("IKI_MODEL_COMPLEXITY")||event.startsWith("IMAGE_")||event.startsWith("LAYER_")||event.startsWith("PROJECT_")||event.startsWith("RIG_")||event.startsWith("AI_MODEL_")||event.equals("CONTOUR_MESH")||event.equals("MESH_REFINE")||event.equals("BATCH_LAYER_IMPORT")||event.startsWith("EXPORT_"))return Policy.CREATOR;
  if(event.equals("RESOURCE_MEMORY")||event.equals("FRAME_PACING")||event.equals("CAMERA_TIMELINE")||event.equals("PRESENTATION_PDF_RENDER")||event.equals("CAMERA_WORKER_RETIRE")||event.equals("RUNTIME")||event.equals("RUNTIME_SUMMARY")||event.equals("RENDERER_SAMPLE")||event.startsWith("BENCHMARK_")||event.startsWith("V2_RUNTIME_"))return Policy.PERFORMANCE;
  return Policy.OTHER;
 }
 static boolean exportMatches(String filter,String event,String outcome){
  switch(filter){
   case "errors":return "ERROR".equals(outcome)||"OOM".equals(outcome)||"NATIVE_ERROR".equals(outcome);
   case "performance":return eventGroup(event)==Policy.PERFORMANCE;
   case "connect":return eventGroup(event)==Policy.CONNECT;
   case "creator":return eventGroup(event)==Policy.CREATOR;
   case "voice":return eventGroup(event)==Policy.VOICE;
   default:return true;
  }
 }
 /** Sparse process-memory checkpoints. Missing PSS is -1, not zero.
  * AFTER means the caller reached its close-attempt boundary, not GC or
  * proof that the OS/driver has returned every allocation. */
 enum MemoryPhase {BEFORE,READY,AFTER,INCOMPLETE}
 static final class MemoryWindow {
  private int seen;private boolean ended;
  long firstPss=-1,peakPss=-1,firstJava=-1,firstNative=-1;
  boolean accepts(MemoryPhase phase){
   if(phase==null||ended||(seen&(1<<phase.ordinal()))!=0)return false;
   return phase==MemoryPhase.BEFORE?seen==0:(seen&1)!=0;
  }
  boolean record(MemoryPhase phase,long pss,long javaHeap,long nativeHeap){
   if(!accepts(phase)||pss< -1||javaHeap<0||nativeHeap<0)return false;
   seen|=1<<phase.ordinal();
   if(phase==MemoryPhase.BEFORE){firstPss=pss;firstJava=javaHeap;firstNative=nativeHeap;}
   if(pss>=0)peakPss=Math.max(peakPss,pss);
   if(phase==MemoryPhase.AFTER||phase==MemoryPhase.INCOMPLETE)ended=true;
   return true;
  }
 }
 /** Declared model complexity, not GPU allocation or visual quality. */
 static final class ModelComplexity {
  int parts,parameters,textures,meshParts;long vertices,triangles,pixels;
  long textureBytes=-1;boolean meshKnown=true;
  int deformers=-2,physics=-2,chains=-2;
  void mesh(int coordinates,int indices){
   if(coordinates<0||indices<0||coordinates%2!=0||indices%3!=0){meshKnown=false;return;}
   meshParts++;vertices+=coordinates/2;triangles+=indices/3;
  }
  static int optional(int previous,int count){return previous==-2?count:-1;}
  static int count(int n){return n==-2?0:n;}
  long rgbaEstimate(){return pixels*4;}
 }
 /** One bounded timeline per admitted camera or voice session. All clocks
  * are monotonic; duplicate and late callbacks cannot write another mark. */
 enum Milestone {
  VOICE_RUN_BEGIN,VOICE_MODEL_READY,VOICE_WARM_READY,VOICE_ROUTE_READY,VOICE_MIC_READY,VOICE_FIRST_INPUT,VOICE_FIRST_CHUNK,VOICE_FIRST_INFERENCE,VOICE_FIRST_VALID,VOICE_FIRST_WRITE,VOICE_STOP_REQUESTED,VOICE_END,
  CAMERA_MODEL_READY,CAMERA_BOUND,CAMERA_FIRST_INFERENCE,CAMERA_FIRST_FACE,CAMERA_END
 }
 static final class Milestones {
  final boolean voice;final long origin;private long seen;private boolean ended;
  Milestones(boolean voice,long origin){this.voice=voice;this.origin=origin;}
  synchronized long mark(Milestone stage,long now){
   if(ended||stage==null||now<origin||voice!=stage.name().startsWith("VOICE_"))return -1;
   long bit=1L<<stage.ordinal();if((seen&bit)!=0)return -1;seen|=bit;
   if(stage==Milestone.VOICE_END||stage==Milestone.CAMERA_END)ended=true;
   return now-origin;
  }
 }
 /** Existing active monitor only: no timer or I/O. */
 static final class RuntimeWindow {
  static final long CHECKPOINT=120000,UNSTABLE_CHECKPOINT=15000;
  long started=-1,lastWrite=-1,startCpu;int samples,renderSamples,trackSamples,peakPss,peakThermal,lowStreak;
  int firstPss=-1,latestPss=-1;
  double renderSum,trackSum;int lastState=-1,lastCap=-1,lastThermal=-1,lastPss;boolean lastSlow;
  String observe(long now,long cpu,int state,int cap,int pss,int thermal,float render,float track){
   boolean first=started<0;
   if(first){started=now;startCpu=cpu;}
   if(pss>0){if(firstPss<0)firstPss=pss;latestPss=pss;}
   samples++;peakPss=Math.max(peakPss,pss);peakThermal=Math.max(peakThermal,thermal);
   if(Float.isFinite(render)&&render>=0){renderSum+=render;renderSamples++;}
   if(Float.isFinite(track)&&track>=0){trackSum+=track;trackSamples++;}
   boolean low=Float.isFinite(render)&&render>=0&&cap>0&&render<cap*.65f;
   lowStreak=low?Math.min(2,lowStreak+1):0;
   boolean slow=lowStreak>=2;
   String reason=first?"start":state!=lastState||cap!=lastCap?"state_change":thermal!=lastThermal?"thermal_change":slow!=lastSlow?(slow?"render_slow":"render_recovered"):Math.abs((long)pss-lastPss)>=128?"memory_change":now-lastWrite>=(slow?UNSTABLE_CHECKPOINT:CHECKPOINT)?"checkpoint":null;
   if(reason!=null){lastWrite=now;lastState=state;lastCap=cap;lastThermal=thermal;lastPss=pss;lastSlow=slow;}
   return reason;
  }
  double meanRender(){return renderSamples==0?-1:renderSum/renderSamples;}
  double meanTrack(){return trackSamples==0?-1:trackSum/trackSamples;}
  double cpu(long now,long cpu){return started<0||now<=started?-1:100.0*Math.max(0,cpu-startCpu)/(now-started);}
 }
 static final class Policy {
  final long bytes;final int days,seconds,groups;
  static final int PERFORMANCE=1,CREATOR=2,VOICE=4,CONNECT=8,OTHER=16,ALL=31;
  Policy(long bytes,int days,int seconds,int groups){
   if(bytes<MAX_LINE*2||bytes>MAX_TOTAL||days<1||days>180||seconds<1||seconds>120||groups<0||groups>ALL)throw new IllegalArgumentException("Diagnostic policy");
   this.bytes=bytes;this.days=days;this.seconds=seconds;this.groups=groups;
  }
  static Policy normal(){return new Policy(250*MIB,30,15,ALL);}
 }
 private Policy policy=Policy.normal();
 private long evicted;
 DiagnosticStore(File root){this.root=root;}
 synchronized Policy policy(){return policy;}
 synchronized void setPolicy(Policy p){policy=p;}
 synchronized void configure(Policy p,long now)throws IOException{policy=p;List<Part> rows=pruned(now);trim(rows,0,null);}
 synchronized long evicted(){return evicted;}
 private static final java.util.regex.Pattern NAME=java.util.regex.Pattern.compile("d-([0-9]{1,9})(-critical)?(?:-s([0-9]{1,9}))?\\.jsonl");
 private static final class Part {
  final File file;final long day,seq,length;final boolean critical;
  Part(File f,java.util.regex.Matcher m){file=f;day=Long.parseLong(m.group(1));critical=m.group(2)!=null;seq=m.group(3)==null?0:Long.parseLong(m.group(3));length=f.length();}
 }
 private List<Part> parts(){
  List<Part> out=new ArrayList<>();File[] fs=root.listFiles();
  if(fs!=null)for(File file:fs){java.util.regex.Matcher m=NAME.matcher(file.getName());if(file.isFile()&&m.matches())out.add(new Part(file,m));}
  out.sort(Comparator.comparingLong((Part p)->p.day).thenComparing(p->p.critical).thenComparingLong(p->p.seq));
  return out;
 }
 private long total(List<Part> parts){long n=0;for(Part p:parts)n+=p.length;return n;}
 private void delete(Part p)throws IOException{if(Files.deleteIfExists(p.file.toPath()))evicted+=p.length;}
 synchronized void prune(long now)throws IOException{pruned(now);}
 private List<Part> pruned(long now)throws IOException{
  List<Part> rows=parts();long today=now/DAY;
  for(Iterator<Part> it=rows.iterator();it.hasNext();){Part p=it.next();if(p.day<today-policy.days+1||p.day>today){delete(p);it.remove();}}
  return rows;
 }
 /** Evict ordinary segments before critical ones. Ordinary writes cannot
  * displace critical evidence; a critical-only full store rejects them. */
 private boolean trim(List<Part> all,long incoming,Boolean critical)throws IOException{
  long used=total(all);
  if(incoming>policy.bytes)return false;
  for(boolean important:new boolean[]{false,true}){
   if(important&&Boolean.FALSE.equals(critical))break;
   for(Iterator<Part> it=all.iterator();it.hasNext()&&used+incoming>policy.bytes;){Part p=it.next();if(p.critical==important){delete(p);used-=p.length;it.remove();}}
  }
  return used+incoming<=policy.bytes;
 }
 synchronized boolean append(long now,String line)throws IOException{return append(now,line,false);}
 synchronized boolean append(long now,String line,boolean critical)throws IOException{
  return appendBatch(now,Collections.singletonList(line),critical);
 }
 // Adjacent events in one stream/day share one append and one budget scan.
 synchronized boolean appendBatch(long now,List<String> lines,boolean critical)throws IOException{
  if(now<0||lines.isEmpty()||lines.size()>32)throw new IOException("Invalid batch");
  ByteArrayOutputStream batch=new ByteArrayOutputStream();
  for(String line:lines){
   if(line==null||line.indexOf('\n')>=0||line.indexOf('\r')>=0)throw new IOException("Invalid record");
   byte[] one=(line+"\n").getBytes(StandardCharsets.UTF_8);if(one.length>MAX_LINE)throw new IOException("Record too large");
   batch.write(one);
  }
  byte[] b=batch.toByteArray();
  if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Cannot open diagnostics directory");
  List<Part> rows=pruned(now);
  // Retain space for the app, not a preallocated log file. Never remove unrelated data.
  if(root.getUsableSpace()<128*MIB+b.length)return false;
  if(!trim(rows,b.length,critical))return false;
  long day=now/DAY;Part last=null;for(Part p:rows)if(p.day==day&&p.critical==critical)last=p;
  long segment=Math.min(SEGMENT,Math.max(MAX_LINE,policy.bytes/8));
  File file=last==null?new File(root,"d-"+day+(critical?"-critical":"")+".jsonl"):last.file;
  if(last!=null&&last.length+b.length>segment){
   if(last.seq>=999999999L)throw new IOException("Diagnostic segment sequence");
   file=new File(root,"d-"+day+(critical?"-critical":"")+"-s"+(last.seq+1)+".jsonl");
  }
  try(RandomAccessFile out=new RandomAccessFile(file,"rw")){
   long end=out.length();
   if(end>SEGMENT)throw new IOException("Diagnostic segment exceeds budget");
   if(end>0){out.seek(end-1);if(out.read()!='\n'){
    long floor=Math.max(0,end-MAX_LINE),pos=end-1;
    while(pos>=floor){out.seek(pos);if(out.read()=='\n')break;pos--;}
    if(pos<floor&&floor>0)return false;
    end=pos>=floor?pos+1:0;out.setLength(end);
   }}
   out.seek(end);out.write(b);return true;
  }
 }
 synchronized long size(long now)throws IOException{return total(snapshot(now));}
 private synchronized List<Part> snapshot(long now)throws IOException{List<Part> rows=pruned(now);trim(rows,0,null);return rows;}
 // Read a bounded snapshot without blocking the writer on a slow export
 // destination. Concurrent deletion is an explicit export failure, not success.
 // Copy complete newline-terminated records within the captured length.
 // Chunked I/O avoids a virtual read call for every byte of a large report.
 static int copyCompleteLines(InputStream in,long remaining,OutputStream out)throws IOException{
  if(remaining<0||remaining>SEGMENT)throw new IOException("Diagnostic segment exceeds budget");
  byte[] block=new byte[16384];ByteArrayOutputStream line=new ByteArrayOutputStream(256);int count=0;
  while(remaining>0){
   int n=in.read(block,0,(int)Math.min(block.length,remaining));
   if(n<=0)throw new IOException("Diagnostic snapshot changed; retry export");
   remaining-=n;int start=0;
   for(int i=0;i<n;i++)if(block[i]=='\n'){
    int size=i-start;
    if(line.size()+size>MAX_LINE)throw new IOException("Invalid diagnostic record");
    line.write(block,start,size);
    if(line.size()>0&&line.size()<MAX_LINE){line.writeTo(out);out.write('\n');count++;}
    line.reset();start=i+1;
   }
   int tail=n-start;
   if(line.size()+tail>MAX_LINE)throw new IOException("Invalid diagnostic record");
   line.write(block,start,tail);
  }
  return count; // Incomplete crash tail at the snapshot boundary is ignored.
 }
 private int copy(Part part,OutputStream out)throws IOException{
  try(InputStream in=new FileInputStream(part.file)){return copyCompleteLines(in,part.length,out);}
 }
 int write(long now,OutputStream out)throws IOException{return write(now,0,now,out);}
 int write(long now,long from,long to,OutputStream out)throws IOException{
  int n=0;for(Part p:snapshot(now))if(p.day>=from/DAY&&p.day<=to/DAY)n+=copy(p,out);return n;
 }
 /** Existing remote protocol remains bounded even with large local storage.
  * Select newest overlapping segments; report truncation if scan cap reached. */
 boolean writeRecent(long now,long from,long to,OutputStream out)throws IOException{return writeRecent(now,from,to,out,false);}
 boolean writeRecent(long now,long from,long to,OutputStream out,boolean targeted)throws IOException{
  List<Part> rows=snapshot(now);rows.removeIf(p->p.day<from/DAY||p.day>to/DAY);
  rows.sort(Comparator.comparingLong((Part p)->p.day).thenComparingLong(p->p.file.lastModified()).thenComparingLong(p->p.seq).reversed());
  long bytes=0;boolean truncated=false;
  for(Part p:rows){if(!targeted&&p.length>REMOTE_SCAN-bytes){truncated=true;continue;}bytes+=p.length;copy(p,out);}
  return truncated;
 }
 synchronized void clear()throws IOException{
  for(Part p:parts())Files.deleteIfExists(p.file.toPath());
  File[] temps=root.listFiles((d,n)->n.matches("d-[0-9]{1,9}(?:-critical)?\\.jsonl\\.rotate"));
  if(temps!=null)for(File p:temps)Files.deleteIfExists(p.toPath());evicted=0;
 }
}
