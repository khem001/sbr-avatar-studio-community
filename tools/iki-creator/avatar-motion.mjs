// Host-side time-based interpolation. No inference, prediction, or fabricated FPS.
// Head/gaze are smoothed gently after native tracking; blink and jaw stay fast.
const FACE_COUNT=11,DIGIT_COUNT=30;
const RATES=[28,28,28,60,60,85,55,40,40,38,38,...Array(DIGIT_COUNT).fill(22)];
export const REST=Object.freeze(Array(FACE_COUNT+DIGIT_COUNT).fill(0));
export const clamp=(v,lo,hi)=>Math.max(lo,Math.min(hi,v));
const BOUNDS=[[-30,30],[-25,25],[-25,25],[0,1],[0,1],[0,1],[0,1],[-1,1],[-1,1],[-1,1],[-1,1],...Array.from({length:DIGIT_COUNT},()=>[0,1])];
// Native camera uses unmirrored, rotated image coordinates: screen-left
// slot 0 corresponds to character R, screen-right slot 1 to character L.
const FINGERS=["thumb","index","middle","ring","little"];
export function nativePoseValues(values){
 const out=values.slice(0,FACE_COUNT);
 while(out.length<FACE_COUNT)out.push(0);
 for(let i=0;i<DIGIT_COUNT;i++)out.push(Number.isFinite(values[20+i])?clamp(values[20+i],0,1):0);
 return out;
}
export function fingerBindingPlan(parameters,blocked=new Set()){
 const result=[];
 for(const p of parameters){
  const match=/^SbrFinger_(thumb|index|middle|ring|little)(?:_([123]))?_([LR])$/.exec(p.id);
  if(!match||blocked.has(p.id)||![p.min,p.max,p.default].every(Number.isFinite)||p.min>p.default||p.default>=p.max)continue;
  const base=FACE_COUNT+(match[3]==="L"?15:0)+FINGERS.indexOf(match[1])*3;
  const indices=match[2]?[base+Number(match[2])-1]:[base,base+1,base+2];
  result.push({id:p.id,indices,neutral:p.default,max:p.max});
 }
 return result;
}
export function fingerParameterValue(binding,pose){
 const bend=Math.max(0,...binding.indices.map(i=>Number.isFinite(pose[i])?clamp(pose[i],0,1):0));
 return binding.neutral+(binding.max-binding.neutral)*bend;
}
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
