package com.sbr.avatar;
public class NeutralCalibrationTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  NeutralCalibration c=new NeutralCalibration();float[] q=new float[20],mean=new float[5];q[0]=2;q[1]=3;q[5]=.03f;
  for(int i=0;i<12;i++)check(!c.sample(100+i*100,true,q,.04f));
  check(c.sample(1300,true,q,.04f));c.copyMean(mean);check(Math.abs(mean[0]-2)<.001f);
  c.reset();
  for(int i=0;i<12;i++)check(!c.sample(2000+i*100,true,q,.04f));
  check(!c.sample(3200,false,q,.04f));
  check(!c.sample(3300,true,q,.04f));
  q[0]=20;check(!c.sample(3400,true,q,.04f));q[0]=2;
  check(!c.sample(3500,true,q,.04f));
  check(!c.sample(4000,true,q,.04f));
  q[5]=.4f;check(!c.sample(4100,true,q,.2f));
  q[5]=.03f;
  for(int i=0;i<12;i++)check(!c.sample(4200+i*100,true,q,.04f));
  check(c.sample(5400,true,q,.04f));c.copyMean(mean);check(Math.abs(mean[1]-3)<.001f);
  c.reset();q[5]=Float.NaN;
  for(int i=0;i<20;i++)check(!c.sample(6000+i*100,true,q,.04f));
  q[5]=0;
  for(int i=0;i<12;i++)check(!c.sample(8000+i*100,true,q,.04f));
  check(c.sample(9200,true,q,.04f));
  System.out.println("Neutral calibration stable window, motion, missing face, gap and open mouth passed");
 }
}
