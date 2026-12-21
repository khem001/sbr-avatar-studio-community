package com.sbr.avatar;
/** Conservative admission check for experimental preview only, not a measured GPU/RAM limit. */
final class CreatorMemoryBudget {
 static final long MIB=1048576L;
 static final String SEMANTIC_THREADS="semanticCpuThreads",SEMANTIC_TRIAL_RAM="semanticTrialRam";
 static int semanticThreads(int requested,int processors){
  int n=requested==1||requested==2||requested==4||requested==6||requested==8?requested:2;
  return Math.min(n,Math.max(1,processors));
 }
 // Both modes retain the model-size multiplier and Android's memory floor.
 // These are admission heuristics, not proven native peak-memory budgets.
 // Shared existing 2 GiB floor and optional model-size multiplier.
 // Zero bytes is the pre-verification estimate, not a verified model.
 static long imageInferenceReserve(long modelBytes){
  if(modelBytes<0||modelBytes>Long.MAX_VALUE/4)throw new IllegalArgumentException("Image model bytes");
  return Math.max(2048L*MIB,modelBytes*4);
 }
 static boolean permitImageInference(long available,long threshold,boolean low,long modelBytes){
  return !low&&threshold>=0&&available>=threshold&&modelBytes>=0&&modelBytes<=Long.MAX_VALUE/4&&available-threshold>=imageInferenceReserve(modelBytes);
 }
 static long semanticReserve(long modelBytes,boolean trial){
  if(modelBytes<=0||modelBytes>Long.MAX_VALUE/6)throw new IllegalArgumentException("Semantic model bytes");
  return Math.max((trial?3072L:4096L)*MIB,modelBytes*6);
 }
 static boolean permitSemantic(long available,long threshold,boolean low,long modelBytes,boolean trial){
  if(low||threshold<0||available<threshold||modelBytes<=0||modelBytes>Long.MAX_VALUE/6)return false;
  return available-threshold>=semanticReserve(modelBytes,trial);
 }
 /** Local sampling throttle and recovery delay; uses elapsed realtime, never network. */
 static final class Gate {
  static final long SAMPLE_MS=5000,RECOVERY_MS=15000;
  private long next;private boolean allowed;
  boolean due(long now){return now>=next;}
  boolean allowed(){return allowed;}
  void sample(long now,boolean ok){allowed=ok;next=now+(ok?SAMPLE_MS:RECOVERY_MS);}
  void reset(){next=0;allowed=false;}
 }
 // 4K bitmap/mask admission heuristic, not a measured peak.
 static long editorReserve(long pixels,boolean restore){
  if(pixels<1||pixels>16L*1024*1024)throw new IllegalArgumentException("Editor pixels");
  return (restore?192:128)*MIB+pixels*(restore?24:12);
 }
 static boolean permitEditor(long available,long threshold,boolean low,long pixels,boolean restore){
  return !low&&threshold>=0&&available>=threshold&&pixels>=1&&pixels<=16L*1024*1024&&available-threshold>=editorReserve(pixels,restore);
 }
 // Iki uses sequential decoded crops and at most 64M texture pixels in the
 // high split profile. Reserve four RGBA copies plus 512 MiB for renderer/
 // geometry overhead. This is an admission estimate, not a device benchmark.
 // Use current system headroom, not installed RAM size or Android memoryClass.
 static long ikiHighReserve(){return 64_000_000L*4*4+512*MIB;}
 static boolean permitIkiHigh(long available,long threshold,boolean low){return !low&&threshold>=0&&available>=threshold&&available-threshold>=ikiHighReserve();}
 // Native PSD decoding also holds the bounded compressed source and Java
 // pixel arrays. A separate measured heap check is only needed for that path.
 static boolean permitIkiPsdHigh(long available,long threshold,boolean low,long heapHeadroom){return permitIkiHigh(available,threshold,low)&&heapHeadroom>=192*MIB;}
 // Memory admission only. No application thermal policy or wait loop.
 static boolean permitImport(long available,long threshold,boolean lowMemory){
  return !lowMemory&&threshold>=0&&available>=threshold&&available-threshold>=512*MIB;
 }
 static long reserve(long pixels){
  if(pixels<1||pixels>PngLayer.MAX_PIXELS)throw new IllegalArgumentException("Pixel budget");
  return 64*MIB+pixels*8;
 }
 static boolean permitLarge(long available,long systemThreshold,boolean lowMemory,long pixels){
  if(lowMemory||pixels<1||pixels>LargeTextureBudget.MAX_LOGICAL_PIXELS||available<0||systemThreshold<0||available<systemThreshold)return false;
  return available-systemThreshold>=128*MIB+pixels*8;
 }
 static boolean permit(long available,long systemThreshold,boolean lowMemory,long pixels){
  if(lowMemory||available<0||systemThreshold<0||pixels<1||pixels>PngLayer.MAX_PIXELS)return false;
  return available>=systemThreshold&&available-systemThreshold>=reserve(pixels);
 }
}
