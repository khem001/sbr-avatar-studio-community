package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
public final class DiagnosticStoreTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  DiagnosticStore.Milestones voice=new DiagnosticStore.Milestones(true,100);
  ok(voice.mark(DiagnosticStore.Milestone.VOICE_RUN_BEGIN,120)==20);
  ok(voice.mark(DiagnosticStore.Milestone.VOICE_RUN_BEGIN,130)==-1);
  ok(voice.mark(DiagnosticStore.Milestone.CAMERA_BOUND,140)==-1);
  ok(voice.mark(DiagnosticStore.Milestone.VOICE_FIRST_INPUT,99)==-1);
  ok(voice.mark(DiagnosticStore.Milestone.VOICE_FIRST_INPUT,145)==45);
  ok(voice.mark(DiagnosticStore.Milestone.VOICE_FIRST_WRITE,200)==100);
  ok(voice.mark(DiagnosticStore.Milestone.VOICE_STOP_REQUESTED,210)==110);
  ok(voice.mark(DiagnosticStore.Milestone.VOICE_END,260)==160);
  ok(voice.mark(DiagnosticStore.Milestone.VOICE_END,280)==-1);
  ok(voice.mark(DiagnosticStore.Milestone.VOICE_MODEL_READY,281)==-1);
  DiagnosticStore.Milestones camera=new DiagnosticStore.Milestones(false,500);
  ok(camera.mark(DiagnosticStore.Milestone.CAMERA_MODEL_READY,500)==0);
  ok(camera.mark(DiagnosticStore.Milestone.CAMERA_FIRST_FACE,550)==50);
  ok(camera.mark(DiagnosticStore.Milestone.CAMERA_FIRST_INFERENCE,549)==49);
  ok(camera.mark(DiagnosticStore.Milestone.VOICE_END,560)==-1);
  ok(camera.mark(DiagnosticStore.Milestone.CAMERA_END,561)==61);
  ok(camera.mark(DiagnosticStore.Milestone.CAMERA_BOUND,562)==-1);
  DiagnosticStore.ModelComplexity model=new DiagnosticStore.ModelComplexity();
  model.mesh(24,18);model.mesh(8,6);ok(model.meshKnown&&model.meshParts==2&&model.vertices==16&&model.triangles==8);
  model.pixels=64_000_000;ok(model.rgbaEstimate()==256_000_000L);
  ok(DiagnosticStore.ModelComplexity.optional(-2,0)==0);
  ok(DiagnosticStore.ModelComplexity.optional(0,2)==-1);
  ok(DiagnosticStore.ModelComplexity.optional(-1,2)==-1);
  ok(DiagnosticStore.ModelComplexity.count(-2)==0&&DiagnosticStore.ModelComplexity.count(-1)==-1);
  model.mesh(3,6);ok(!model.meshKnown&&model.meshParts==2&&model.vertices==16);
  DiagnosticStore.ModelComplexity unknown=new DiagnosticStore.ModelComplexity();unknown.mesh(-2,3);ok(!unknown.meshKnown);
  DiagnosticStore.MemoryWindow mem=new DiagnosticStore.MemoryWindow();
  ok(!mem.record(DiagnosticStore.MemoryPhase.READY,100,10,20));
  ok(!mem.record(DiagnosticStore.MemoryPhase.BEFORE,-2,10,20));
  ok(mem.record(DiagnosticStore.MemoryPhase.BEFORE,100,10,20));
  ok(!mem.record(DiagnosticStore.MemoryPhase.BEFORE,200,30,40));
  ok(mem.record(DiagnosticStore.MemoryPhase.READY,250,40,50));
  ok(mem.firstPss==100&&mem.peakPss==250&&mem.firstJava==10&&mem.firstNative==20);
  ok(mem.record(DiagnosticStore.MemoryPhase.AFTER,120,12,25));
  ok(mem.peakPss==250&&!mem.record(DiagnosticStore.MemoryPhase.INCOMPLETE,300,30,40));
  ok(!mem.accepts(DiagnosticStore.MemoryPhase.READY));
  DiagnosticStore.MemoryWindow ui=new DiagnosticStore.MemoryWindow();
  ok(ui.record(DiagnosticStore.MemoryPhase.BEFORE,-1,10,20));
  ok(ui.record(DiagnosticStore.MemoryPhase.INCOMPLETE,90,11,22));
  ok(ui.firstPss==-1&&ui.peakPss==90&&!ui.accepts(DiagnosticStore.MemoryPhase.AFTER));
  DiagnosticStore.RuntimeWindow ram=new DiagnosticStore.RuntimeWindow();
  ram.observe(1,1,0,60,0,0,-1,-1);
  ok(ram.firstPss==-1&&ram.latestPss==-1);
  ram.observe(2,2,0,60,300,0,-1,-1);ram.observe(3,3,0,60,500,0,-1,-1);ram.observe(4,4,0,60,350,0,-1,-1);
  ok(ram.firstPss==300&&ram.peakPss==500&&ram.latestPss==350);
  // New diagnostics retain their original category and local export routing.
  for(String event:new String[]{"FRAME_PACING","RESOURCE_MEMORY","CAMERA_TIMELINE","CAMERA_WORKER_RETIRE","PRESENTATION_PDF_RENDER"})
   ok(DiagnosticStore.eventGroup(event)==DiagnosticStore.Policy.PERFORMANCE&&DiagnosticStore.exportMatches("performance",event,"SAMPLE")&&!DiagnosticStore.exportMatches("voice",event,"SAMPLE"));
  ok(DiagnosticStore.exportMatches("voice","VOICE_TIMELINE","SAMPLE"));
  ok(DiagnosticStore.exportMatches("connect","HUB_BATCH_METRIC","ERROR"));
  ok(DiagnosticStore.exportMatches("creator","IKI_MODEL_COMPLEXITY","OK")&&DiagnosticStore.exportMatches("creator","RIG_NATIVE_IMPORT","OK"));
  ok(DiagnosticStore.exportMatches("errors","RESOURCE_MEMORY","OOM")&&!DiagnosticStore.exportMatches("errors","FRAME_PACING","SAMPLE"));
  String firstRow="x".repeat(4095)+"\n",many=firstRow.repeat(4)+"ไทย\n\n{}\npartial";
  byte[] raw=many.getBytes(StandardCharsets.UTF_8);ByteArrayOutputStream copied=new ByteArrayOutputStream();
  ok(DiagnosticStore.copyCompleteLines(new ByteArrayInputStream(raw),raw.length,copied)==6);
  ok(copied.toString("UTF-8").equals(firstRow.repeat(4)+"ไทย\n{}\n"));
  copied.reset();ok(DiagnosticStore.copyCompleteLines(new ByteArrayInputStream(raw),4096,copied)==1&&copied.toString("UTF-8").equals(firstRow));
  try{DiagnosticStore.copyCompleteLines(new ByteArrayInputStream(raw),raw.length+1,copied);throw new AssertionError();}catch(IOException expected){}
  byte[] tooLong=("x".repeat(4097)+"\n").getBytes(StandardCharsets.UTF_8);
  try{DiagnosticStore.copyCompleteLines(new ByteArrayInputStream(tooLong),tooLong.length,copied);throw new AssertionError();}catch(IOException expected){}
  byte[] max=("x".repeat(4096)+"\n{}\n").getBytes(StandardCharsets.UTF_8);
  copied.reset();ok(DiagnosticStore.copyCompleteLines(new ByteArrayInputStream(max),max.length,copied)==1&&copied.toString("UTF-8").equals("{}\n"));
  File dir=Files.createTempDirectory("diagnostic-test").toFile();
  DiagnosticStore store=new DiagnosticStore(dir);long d=100*DiagnosticStore.DAY;
  store.configure(new DiagnosticStore.Policy(DiagnosticStore.MAX_DAY+DiagnosticStore.MAX_CRITICAL,7,120,31),d);
  try{
   ok(store.append(d,"{\"event\":1}"));ok(store.append(d+DiagnosticStore.DAY,"{\"event\":2}"));
   ByteArrayOutputStream out=new ByteArrayOutputStream();ok(store.write(d+DiagnosticStore.DAY,out)==2);ok(out.toString("UTF-8").equals("{\"event\":1}\n{\"event\":2}\n"));
   try{store.append(d+DiagnosticStore.DAY,"bad\nline");throw new AssertionError();}catch(IOException expected){}
   try{store.append(d+DiagnosticStore.DAY,"x".repeat(4096));throw new AssertionError();}catch(IOException expected){}
   File f=new File(dir,"d-101.jsonl");try(RandomAccessFile r=new RandomAccessFile(f,"rw")){r.setLength(DiagnosticStore.MAX_DAY);r.seek(DiagnosticStore.MAX_DAY-1);r.write('\n');}
   // Full legacy daily file does not block new segments. Preserve its bytes.
   ok(store.append(d+DiagnosticStore.DAY,"{}"));ok(f.length()==DiagnosticStore.MAX_DAY);store.clear();ok(store.size(d+DiagnosticStore.DAY)==0);
   ok(store.append(d,"{}"));ok(store.append(d+7*DiagnosticStore.DAY,"{\"new\":1}"));out.reset();ok(store.write(d+7*DiagnosticStore.DAY,out)==1);ok(out.toString("UTF-8").equals("{\"new\":1}\n"));
   try(FileOutputStream r=new FileOutputStream(new File(dir,"d-107.jsonl"),true)){r.write("partial".getBytes(StandardCharsets.UTF_8));}
   out.reset();ok(store.write(d+7*DiagnosticStore.DAY,out)==1);ok(!out.toString("UTF-8").contains("partial"));
   ok(store.append(d+7*DiagnosticStore.DAY,"{\"recovered\":1}"));out.reset();
   ok(store.write(d+7*DiagnosticStore.DAY,out)==2);ok(out.toString("UTF-8").equals("{\"new\":1}\n{\"recovered\":1}\n"));
   // Independent critical stream and rolling retention retain newest complete lines.
   store.clear();String filler="a".repeat(2000);
   ok(store.append(d,"{\"important\":1}",true));
   for(int i=0;i<650;i++)ok(store.append(d,"{\"i\":"+i+",\"data\":\""+filler+"\"}"));
   out.reset();store.write(d,out);String recent=out.toString("UTF-8");
   ok(recent.contains("{\"important\":1}"));ok(recent.contains("{\"i\":649,"));ok(!recent.contains("{\"i\":0,"));
   ok(store.size(d)<=DiagnosticStore.MAX_DAY+DiagnosticStore.MAX_CRITICAL);
   for(String line:recent.split("\\n"))ok(line.startsWith("{")&&line.endsWith("}"));
   store.clear();
   // Simulate a week of runtime and renderer samples, 120-second cadence, with repeated interrupted writes.
   store.clear();store.configure(new DiagnosticStore.Policy(50*DiagnosticStore.MIB,7,120,31),d);int days=8,records=720;
   for(int day=0;day<days;day++){
    long start=d+day*DiagnosticStore.DAY;
    for(int i=0;i<records;i++){
     if(i%90==0){File tail=new File(dir,"d-"+start/DiagnosticStore.DAY+".jsonl");try(FileOutputStream stream=new FileOutputStream(tail,true)){stream.write("{\"truncated\":".getBytes(StandardCharsets.UTF_8));}}
     long now=start+i*120000L;
     ok(store.append(now,"{\"runtime\":"+i+",\"day\":"+day+"}"));
     ok(store.append(now,"{\"renderer\":"+i+",\"day\":"+day+"}"));
    }
   }
   long end=d+7*DiagnosticStore.DAY+86399999L;out.reset();ok(store.write(end,out)==7*records*2);
   String exported=out.toString("UTF-8");ok(!exported.contains("truncated"));ok(!exported.contains("\"day\":0}"));ok(store.size(end)<=7*DiagnosticStore.MAX_DAY);
   for(String line:exported.split("\n"))ok(line.matches("\\{\"(?:runtime|renderer)\":[0-9]+,\"day\":[1-7]\\}"));
   // A crash before the first complete record must also be recoverable.
   store.clear();File first=new File(dir,"d-100.jsonl");Files.write(first.toPath(),"{\"broken".getBytes(StandardCharsets.UTF_8));
   ok(store.append(d,"{}"));out.reset();ok(store.write(d,out)==1);ok(out.toString("UTF-8").equals("{}\n"));
   // Existing data remains when budget grows; no daily cap. Retention shrink
   // is explicit, and remote scan still has its old byte envelope.
   store.clear();store.configure(new DiagnosticStore.Policy(50*DiagnosticStore.MIB,30,15,31),d);
   for(int i=0;i<600;i++)ok(store.append(d,"{\"data\":\""+filler+"\"}"));
   ok(store.size(d)>DiagnosticStore.MAX_DAY);
   ok(store.append(d+8*DiagnosticStore.DAY,"{\"later\":1}",true));
   out.reset();ok(store.write(d+8*DiagnosticStore.DAY,out)==601);
   out.reset();ok(store.write(d+8*DiagnosticStore.DAY,d+8*DiagnosticStore.DAY,d+8*DiagnosticStore.DAY,out)==1);
   store.configure(new DiagnosticStore.Policy(50*DiagnosticStore.MIB,7,15,31),d+8*DiagnosticStore.DAY);
   out.reset();ok(store.write(d+8*DiagnosticStore.DAY,out)==1);
   ok(store.evicted()>0);
   store.clear();store.configure(new DiagnosticStore.Policy(50*DiagnosticStore.MIB,30,15,31),d);
   ok(store.appendBatch(d,java.util.Arrays.asList("{\"batch\":1}","{\"batch\":2}"),false));
   out.reset();ok(store.write(d,out)==2);
   ok(out.toString("UTF-8").equals("{\"batch\":1}\n{\"batch\":2}\n"));
   try{store.appendBatch(d,java.util.Arrays.asList("{}","bad\nline"),false);throw new AssertionError();}catch(IOException expected){}
   out.reset();ok(store.write(d,out)==2);
   // A trim may remove the current segment; appending must use the retained rows.
   store.clear();store.configure(new DiagnosticStore.Policy(8192,7,15,31),d);
   String big="x".repeat(4000);
   ok(store.append(d,big,false));ok(store.append(d,big,false));ok(store.append(d,big,false));
   out.reset();ok(store.write(d,out)==2&&out.size()==8002&&store.size(d)==8002);
   store.clear();store.configure(new DiagnosticStore.Policy(50*DiagnosticStore.MIB,30,15,31),d);
   ok(store.append(d,"{}",false));
   // Remote scan must not consume the expanded local budget.
   byte[] block=("{\"padding\":\""+filler+"\"}\n").getBytes(StandardCharsets.UTF_8);
   try(FileOutputStream fill=new FileOutputStream(new File(dir,"d-100-s1.jsonl"))){for(int j=0;j<4000;j++)fill.write(block);}
   try(FileOutputStream fill=new FileOutputStream(new File(dir,"d-100-s2.jsonl"))){for(int j=0;j<4000;j++)fill.write(block);}
   ok(store.size(d)>DiagnosticStore.REMOTE_SCAN);
   out.reset();ok(store.writeRecent(d,d,d,out));ok(out.size()<=DiagnosticStore.REMOTE_SCAN);
   out.reset();ok(!store.writeRecent(d,d,d,out,true));ok(out.size()>DiagnosticStore.REMOTE_SCAN);
  }finally{store.clear();dir.delete();}
  DiagnosticStore.RuntimeWindow w=new DiagnosticStore.RuntimeWindow();
  ok("start".equals(w.observe(1000,100,2,60,400,0,60,30)));
  ok(w.observe(3000,300,2,60,400,0,60,30)==null);
  ok(w.observe(5000,500,2,60,400,0,20,30)==null);
  ok("render_slow".equals(w.observe(7000,700,2,60,400,0,20,30)));
  ok(w.observe(9000,900,2,60,400,0,20,30)==null);
  ok("render_recovered".equals(w.observe(11000,1100,2,60,400,0,60,30)));
  ok("memory_change".equals(w.observe(13000,1300,2,60,550,0,60,30)));
  ok("thermal_change".equals(w.observe(15000,1500,2,60,550,2,60,30)));
  ok("state_change".equals(w.observe(17000,1700,6,60,550,2,-1,-1)));
  ok("checkpoint".equals(w.observe(137000,13700,6,60,550,2,-1,-1)));
  ok(w.samples==10&&w.renderSamples==8&&w.trackSamples==8&&w.peakPss==550&&w.peakThermal==2);
  ok(w.meanRender()==45&&w.meanTrack()==30&&Math.abs(w.cpu(137000,13700)-10)<.01);
  ok(DiagnosticStore.exitReasonLabel(13,"MemoryLimiter:AnonSwap private-details").contains("MemoryLimiter"));
  ok(!DiagnosticStore.exitReasonLabel(13,"MemoryLimiter:AnonSwap private-details").contains("private-details"));
  ok(!DiagnosticStore.exitReasonLabel(13,null).contains("MemoryLimiter"));
  ok(!DiagnosticStore.exitReasonLabel(4,"MemoryLimiter:AnonSwap").contains("MemoryLimiter"));
  ok(DiagnosticStore.exitReasonLabel(3,null).contains("หน่วยความจำ"));
  System.out.println("Diagnostic retention, event windows, export and partial-line tests passed");
 }
}
