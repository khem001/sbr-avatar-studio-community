package com.sbr.avatar;
/** PCM math and monotonic capture alignment. No model or external dependencies. */
final class StreamAudioMath {
 static final int RATE=48000;
 static long samples(long nanos){return Math.round(nanos*(RATE/1_000_000_000.0));}
 static long pts(long frames){return frames*1_000_000L/RATE;}
 static short gain(short sample,int pct){return (short)Math.max(-32768,Math.min(32767,Math.round(sample*Math.max(0,Math.min(200,pct))/100f)));}
 static long sourceIndex(long videoFrame,long firstMicFrame){return videoFrame-firstMicFrame;}
}
