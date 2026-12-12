package com.sbr.avatar;
/** Conservative admission check for experimental preview only, not a measured GPU/RAM limit. */
final class CreatorMemoryBudget {
 static final long MIB=1048576L;
 /** Local sampling throttle and recovery delay; uses elapsed realtime, never network. */
 static final class Gate {
  static final long SAMPLE_MS=5000,RECOVERY_MS=15000;
  private long next;private boolean allowed;
  boolean due(long now){return now>=next;}
  boolean allowed(){return allowed;}
  void sample(long now,boolean ok){allowed=ok;next=now+(ok?SAMPLE_MS:RECOVERY_MS);}
  void reset(){next=0;allowed=false;}
 }
 // A slow high-quality import may pause at a safe boundary rather than
 // lowering resolution. Memory pressure is a hard stop; thermal pressure
 // uses hysteresis (moderate to pause, light to resume).
 static int importDecision(long available,long threshold,boolean lowMemory,int thermal,boolean paused){
  if(lowMemory||threshold<0||available<threshold||available-threshold<512*MIB)return -1;
  return thermal>=(paused?2:3)?0:1;
 }
 static long reserve(long pixels){
  if(pixels<1||pixels>PngLayer.MAX_PIXELS)throw new IllegalArgumentException("Pixel budget");
  return 64*MIB+pixels*8;
 }
 static boolean permitLarge(long available,long systemThreshold,boolean lowMemory,int thermal,long pixels){
  if(lowMemory||thermal>=3||pixels<1||pixels>LargeTextureBudget.MAX_LOGICAL_PIXELS||available<0||systemThreshold<0||available<systemThreshold)return false;
  return available-systemThreshold>=128*MIB+pixels*8;
 }
 static boolean permit(long available,long systemThreshold,boolean lowMemory,int thermal,long pixels){
  if(lowMemory||thermal>=3||available<0||systemThreshold<0||pixels<1||pixels>PngLayer.MAX_PIXELS)return false;
  return available>=systemThreshold&&available-systemThreshold>=reserve(pixels);
 }
}
