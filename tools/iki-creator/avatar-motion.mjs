// Host-side time-based interpolation. No inference, prediction, or fabricated FPS.
// Head/gaze are smoothed gently after native tracking; blink and jaw stay fast.
const RATES=[28,28,28,60,60,85,55,40,40,38,38];
export const REST=Object.freeze([0,0,0,0,0,0,0,0,0,0,0]);
export const clamp=(v,lo,hi)=>Math.max(lo,Math.min(hi,v));
const BOUNDS=[[-30,30],[-25,25],[-25,25],[0,1],[0,1],[0,1],[0,1],[-1,1],[-1,1],[-1,1],[-1,1]];
export class PoseMotion {
 constructor(){this.current=REST.slice();this.target=REST.slice();this.held=false;this.last=null;this.time=0;}
 set(values){if(this.held)return;for(let i=0;i<BOUNDS.length;i++)if(Number.isFinite(values[i]))this.target[i]=clamp(values[i],...BOUNDS[i]);}
 hold(value){if(this.held===!!value)return;this.held=!!value;this.last=null;if(this.held)this.target=this.current.slice();}
 resetClock(){this.last=null;}
 step(now){
  if(!Number.isFinite(now)||this.held)return this.current;
  const dt=this.last===null?0:clamp((now-this.last)/1000,0,.05);
  this.last=now;this.time+=dt*1000;
  for(let i=0;i<this.current.length;i++){
   const d=this.target[i]-this.current[i];
   this.current[i]=Math.abs(d)<.0001?this.target[i]:this.current[i]+d*(-Math.expm1(-dt*RATES[i]));
  }
  return this.current;
 }
}
