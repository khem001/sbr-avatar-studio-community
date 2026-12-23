// Host-side time-based interpolation. No inference, prediction, or fabricated FPS.
// Head/gaze are smoothed gently after native tracking; blink and jaw stay fast.
const FACE_COUNT=11,DIGIT_COUNT=30,UPPER_COUNT=7,UPPER_OFFSET=FACE_COUNT+DIGIT_COUNT;
const RATES=[28,28,28,60,60,85,55,40,40,38,38,...Array(DIGIT_COUNT).fill(22),...Array(UPPER_COUNT).fill(18)];
export const REST=Object.freeze(Array(UPPER_OFFSET+UPPER_COUNT).fill(0));
export const clamp=(v,lo,hi)=>Math.max(lo,Math.min(hi,v));
const UPPER_BOUNDS=[[-18,18],[-155,155],[-130,130],[-155,155],[-130,130],[-25,25],[-25,25]];
const BOUNDS=[[-30,30],[-25,25],[-25,25],[0,1],[0,1],[0,1],[0,1],[-1,1],[-1,1],[-1,1],[-1,1],...Array.from({length:DIGIT_COUNT},()=>[0,1]),...UPPER_BOUNDS];
// Native camera uses unmirrored, rotated image coordinates: screen-left
// slot 0 corresponds to character R, screen-right slot 1 to character L.
const FINGERS=["thumb","index","middle","ring","little"];
export function nativePoseValues(values){
 const out=values.slice(0,FACE_COUNT);
 while(out.length<FACE_COUNT)out.push(0);
 for(let i=0;i<DIGIT_COUNT;i++)out.push(Number.isFinite(values[20+i])?clamp(values[20+i],0,1):0);
 // Extended native packets contain the observed relative shoulder angles.
 // Older face/demo packets retain the previous neutral upper-body behavior.
 const native=[13,14,15,16,17,50,51];
 for(let i=0;i<UPPER_COUNT;i++){
  const v=values.length>=50?values[native[i]]:0;
  out.push(Number.isFinite(v)?clamp(v,...UPPER_BOUNDS[i]):0);
 }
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
 let bend=0;
 for(const i of binding.indices)if(Number.isFinite(pose[i]))bend=Math.max(bend,clamp(pose[i],0,1));
 return binding.neutral+(binding.max-binding.neutral)*bend;
}
// Native direction is positive toward screen-left from a hanging arm.
// Iki shoulder positive = outward, elbow positive = inward. Wrist matrix
// uses side-specific rotation, whereas integrated wrist shear uses +x.
// Use only declared channels; explicit wrist has priority over shear.
export function upperBodyBindingPlan(parameters,blocked=new Set()){
 const byId=new Map(parameters.map(p=>[p.id,p])),result=[];
 const add=(id,slot,scale)=>{
  const p=byId.get(id);
  if(!p||blocked.has(id)||![p.min,p.max,p.default].every(Number.isFinite)||p.min>p.default||p.default>p.max||p.min===p.max)return;
  result.push({id,index:UPPER_OFFSET+slot,scale,neutral:p.default,min:p.min,max:p.max});
 };
 add("ParamBodyAngleZ",0,1);
 for(const [side,shoulder,elbow,wrist,sign] of [["R",1,2,5,1],["L",3,4,6,-1]]){
  add("ParamArm"+side,shoulder,sign);add("ParamElbow"+side,elbow,-sign);
  const explicit="SbrWrist_"+side;
  if(byId.has(explicit))add(explicit,wrist,sign);
  else add("ParamWrist"+side,wrist,-1/25);
 }
 return result;
}
export function upperBodyParameterValue(binding,pose){
 const v=pose[binding.index];
 return clamp(binding.neutral+(Number.isFinite(v)?v:0)*binding.scale,binding.min,binding.max);
}
// Native blink/jaw are normalized signals, not authored parameter units.
 // Keep the exact neutral at no input, and the model's own closed/open stop.
export function trackedAperture(parameter,signal,eye){
 const t=Number.isFinite(signal)?clamp(signal,0,1):0;
 if(!parameter||![parameter.min,parameter.max,parameter.default].every(Number.isFinite)||parameter.min>parameter.default||parameter.default>parameter.max)return eye?1-t:t;
 const d=parameter.default;
 return eye?d+(parameter.min-d)*t:d+(parameter.max-d)*t;
}
// The eye effect acts on the distance above the closed stop, not the
// absolute parameter. A full blink stays at min for any expression.
export function eyeExpressionEffect(parameter,reference,target){
 const span=reference-parameter.min;
 return span>0?clamp((target-parameter.min)/span,0,1)-1:0;
}
export function applyEyeExpression(parameter,live,effect){
 return clamp(parameter.min+(live-parameter.min)*clamp(1+effect,0,1),parameter.min,parameter.max);
}
// Fade down using fadeOut even when the same expression remains selected.
// Reordering equally weighted expressions can alter ordered composition;
// use the affected expressions' fade-in rather than an instant change.
export function expressionMixDuration(previous,next,expressions,defaultFade){
 const byId=new Map((expressions??[]).map(e=>[e.id,e])),old=new Map(previous.map(w=>[w.id,w.weight])),fresh=new Map(next.map(w=>[w.id,w.weight]));
 let seconds=0;
 const duration=(id,down)=>{const e=byId.get(id),v=(down?e?.fadeOut:e?.fadeIn)??defaultFade;return Number.isFinite(v)?clamp(v,0,2):0;};
 for(const [id,w] of fresh)if(w>(old.get(id)??0))seconds=Math.max(seconds,duration(id,false));
 for(const [id,w] of old)if(w>(fresh.get(id)??0))seconds=Math.max(seconds,duration(id,true));
 const oldOrder=previous.filter(w=>w.weight>0&&fresh.get(w.id)>0).map(w=>w.id);
 const newOrder=next.filter(w=>w.weight>0&&old.get(w.id)>0).map(w=>w.id);
 if(oldOrder.some((id,i)=>id!==newOrder[i]))for(const id of newOrder)seconds=Math.max(seconds,duration(id,false));
 return seconds*1000;
}
export class PoseMotion {
 constructor(){this.current=REST.slice();this.target=REST.slice();this.held=false;this.last=null;this.time=0;}
 set(values){if(this.held)return;for(let i=0;i<BOUNDS.length;i++)if(Number.isFinite(values[i]))this.target[i]=clamp(values[i],...BOUNDS[i]);}
 hold(value){if(this.held===!!value)return;this.held=!!value;this.last=null;if(this.held)this.target=this.current.slice();}
 resetClock(){this.last=null;}
 step(now){
  if(!Number.isFinite(now)||this.held||(this.last!==null&&now<this.last))return this.current;
  const dt=this.last===null?0:clamp((now-this.last)/1000,0,.05);
  this.last=now;this.time+=dt*1000;
  // The thirty digit channels and seven upper-body channels share
  // smoothing rates. Calculate each coefficient only when needed and
  // reuse it for that group; preserve the exact per-channel equation.
  let digitAlpha,upperAlpha;
  for(let i=0;i<this.current.length;i++){
   const d=this.target[i]-this.current[i];
   if(Math.abs(d)<.0001){this.current[i]=this.target[i];continue;}
   const alpha=i<FACE_COUNT?-Math.expm1(-dt*RATES[i]):i<UPPER_OFFSET?
    (digitAlpha??=-Math.expm1(-dt*RATES[i])):(upperAlpha??=-Math.expm1(-dt*RATES[i]));
   this.current[i]+=d*alpha;
  }
  return this.current;
 }
}
