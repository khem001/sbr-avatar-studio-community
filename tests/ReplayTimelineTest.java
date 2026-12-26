package com.sbr.avatar;
import java.util.Arrays;
public final class ReplayTimelineTest {
 private static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  check(Arrays.equals(ReplayTimeline.retained(new long[]{4,2,9,0,4,7,-1}),new long[]{2,4,7,9}));
  long[] many=new long[30];for(int i=0;i<30;i++)many[i]=i+1;long[] kept=ReplayTimeline.retained(many);check(kept.length==24&&kept[0]==7&&kept[23]==30);
  check(ReplayTimeline.retained(new long[]{}).length==0);
  check(Arrays.equals(ReplayTimeline.retained(new long[]{1,2}),new long[]{1,2}));
  check(ReplayTimeline.pts(0)==0&&ReplayTimeline.pts(15)==1000000&&ReplayTimeline.pts(360)==24000000);
  for(int i=1;i<=360;i++)check(ReplayTimeline.pts(i)>ReplayTimeline.pts(i-1));
  boolean bad=false;try{ReplayTimeline.pts(361);}catch(IllegalArgumentException e){bad=true;}check(bad);
  check(Arrays.equals(ReplayTimeline.savedImages(java.util.Arrays.asList(9L,2L,9L,7L)),new long[]{2,7,9}));
  check(ReplayTimeline.savedImages(java.util.Collections.emptyList()).length==0);
  check(ReplayTimeline.savedImages(java.util.Arrays.asList(0L,-1L)).length==0);
  System.out.println("ReplayTimelineTest passed");
 }
}
