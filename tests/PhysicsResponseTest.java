package com.sbr.avatar;
public final class PhysicsResponseTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  for(double k:new double[]{20,45,85,100,180})for(double d:new double[]{4,9,20,25}){
   PhysicsResponse.Result a=PhysicsResponse.sample(k,d,1),b=PhysicsResponse.sample(k,d,2),z=PhysicsResponse.sample(k,d,0);
   ok(a.tip.length==181&&a.peak<=18&&b.peak<=36&&z.peak==0&&a.residual>=0);
   for(int i=0;i<a.tip.length;i++)ok(Double.isFinite(a.tip[i])&&Math.abs(b.tip[i]-2*a.tip[i])<1e-9);
  }
  double[] s={0,0};PhysicsResponse.step(s,10,.1,100,20);ok(Math.abs(s[0]-(10-20/Math.E))<1e-9&&Math.abs(s[1]-100/Math.E)<1e-9);
  ok(PhysicsResponse.sample(100,20,1).overshoot==0);
  ok(PhysicsResponse.sample(85,4,1).overshoot>0);
  try{PhysicsResponse.sample(0,9,1);throw new AssertionError();}catch(java.io.IOException expected){}
  System.out.println("Physics response: analytic critical case, bounded trajectories, weight scaling and limits passed");
 }
}
