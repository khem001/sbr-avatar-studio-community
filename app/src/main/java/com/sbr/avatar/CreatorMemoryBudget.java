package com.sbr.avatar;
/** Conservative admission check for experimental preview only, not a measured GPU/RAM limit. */
final class CreatorMemoryBudget {
 static final long MIB=1048576L;
 static long reserve(long pixels){
  if(pixels<1||pixels>PngLayer.MAX_PIXELS)throw new IllegalArgumentException("Pixel budget");
  return 64*MIB+pixels*8;
 }
 static boolean permit(long available,long systemThreshold,boolean lowMemory,int thermal,long pixels){
  if(lowMemory||thermal>=3||available<0||systemThreshold<0||pixels<1||pixels>PngLayer.MAX_PIXELS)return false;
  return available>=systemThreshold&&available-systemThreshold>=reserve(pixels);
 }
}
