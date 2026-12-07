package com.sbr.avatar;
import java.util.Arrays;
public final class ReplayTimelineTest {
 private static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  check(Arrays.equals(ReplayTimeline.retained(new long[]{4,2,9,0,4,7,-1}),new long[]{4,7,9}));
  check(ReplayTimeline.retained(new long[]{}).length==0);
  check(Arrays.equals(ReplayTimeline.retained(new long[]{1,2}),new long[]{1,2}));
  check(ReplayTimeline.pts(0)==0&&ReplayTimeline.pts(15)==1000000&&ReplayTimeline.pts(45)==3000000);
  for(int i=1;i<=45;i++)check(ReplayTimeline.pts(i)>ReplayTimeline.pts(i-1));
  boolean bad=false;try{ReplayTimeline.pts(46);}catch(IllegalArgumentException e){bad=true;}check(bad);
  System.out.println("ReplayTimelineTest passed");
 }
}
