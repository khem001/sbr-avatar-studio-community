package com.sbr.avatar;
import java.io.IOException;
/** Authoring preview of the existing mesh.js analytic spring, not a renderer. */
final class PhysicsResponse {
 static final int FPS=60, FRAMES=180;
 static void bounds(double stiff,double damp,double weight)throws IOException{
  if(!Double.isFinite(stiff)||stiff<20||stiff>180||!Double.isFinite(damp)||damp<4||damp>25||!Double.isFinite(weight)||weight<0||weight>2)throw new IOException("Physics bounds");
 }
 static void step(double[] state,double goal,double dt,double stiff,double damp){
  goal=Math.max(-18,Math.min(18,goal));dt=Math.min(dt,.1);
  double z=state[0]-goal,v=state[1],a=damp*.5,disc=stiff-a*a,e=Math.exp(-a*dt),c,s;
  if(disc>1e-7){double w=Math.sqrt(disc);c=Math.cos(w*dt);s=Math.sin(w*dt)/w;}
  else if(disc< -1e-7){double w=Math.sqrt(-disc);c=Math.cosh(w*dt);s=Math.sinh(w*dt)/w;}
  else{c=1;s=dt;}
  state[0]=Math.max(-18,Math.min(18,goal+e*(z*c+(v+a*z)*s)));
  state[1]=e*(v*c-(a*v+stiff*z)*s);
  if((state[0]>=18&&state[1]>0)||(state[0]<=-18&&state[1]<0))state[1]=0;
  if(Math.abs(goal-state[0])<=.03&&Math.abs(state[1])<=.03){state[0]=goal;state[1]=0;}
 }
 static final class Result{
  final double[] tip;final double peak,residual,overshoot,ratio;
  Result(double[] tip,double peak,double residual,double overshoot,double ratio){this.tip=tip;this.peak=peak;this.residual=residual;this.overshoot=overshoot;this.ratio=ratio;}
 }
 static Result sample(double stiff,double damp,double weight)throws IOException{
  bounds(stiff,damp,weight);double[] state={0,0},tip=new double[FRAMES+1];double peak=0,over=0;
  // Step to +10 for one second, then release to zero for two seconds.
  for(int i=1;i<=FRAMES;i++){step(state,i<=FPS?10:0,1.0/FPS,stiff,damp);tip[i]=state[0]*weight;peak=Math.max(peak,Math.abs(tip[i]));if(i<=FPS)over=Math.max(over,tip[i]-10*weight);}
  return new Result(tip,peak,Math.abs(tip[FRAMES]),over,damp/(2*Math.sqrt(stiff)));
 }
}
