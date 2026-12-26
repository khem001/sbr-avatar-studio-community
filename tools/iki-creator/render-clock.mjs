// One draw at most per display callback; missed slots are discarded.
export function frameCap(value,fallback=60){
 const n=Number(value);
 return Number.isFinite(n)&&n>0?Math.max(15,Math.min(144,n)):fallback;
}
export class RenderClock{
 constructor(cap){this.cap=frameCap(cap);this.next=null;this.last=null;}
 reset(){this.next=null;this.last=null;}
 accepts(now){return Number.isFinite(now)&&(this.last===null||now>this.last);}
 due(now,cap){
  if(!this.accepts(now))return false;
  const limit=frameCap(cap,this.cap);
  if(limit!==this.cap){this.cap=limit;this.reset();}
  this.last=now;
  const period=1000/this.cap;
  if(this.next===null){this.next=now+period;return true;}
  if(now+0.25<this.next)return false;
  this.next+=Math.max(1,Math.floor((now+.25-this.next)/period)+1)*period;
  return true;
 }
}
// @ikijs/engine 0.15.0 has no public single-frame API. Its TypeScript
// private renderFrame is a normal prototype method at runtime. Isolate
// this pinned compatibility adapter and fail closed on incompatible upgrades.
export function bindDraw(player){
 if(typeof player.renderFrame!=="function")throw Error("Pinned Iki single-frame adapter unavailable");
 player.stop();
 return player.renderFrame.bind(player);
}

// Opt-in draw interval distribution. Constant storage, no allocation per
// accepted draw; a histogram gives conservative 1 ms percentile bounds.
export class FrameTiming{
 constructor(){this.bins=new Uint32Array(251);this.reset();}
 clear(){this.bins.fill(0);this.count=0;this.sum=0;this.max=0;this.slow=0;this.long=0;this.drawSum=0;this.drawMax=0;}
 reset(){this.clear();this.last=null;this.cap=0;}
 record(now,cap,drawMs){
  if(!Number.isFinite(now)||!Number.isFinite(cap)||cap<15||cap>144||!Number.isFinite(drawMs)||drawMs<0)return;
  if(this.cap!==cap){this.reset();this.cap=cap;}
  if(this.last===null){this.last=now;return;}
  if(now<=this.last)return;
  const dt=now-this.last;this.last=now;
  if(!Number.isFinite(dt)){this.reset();return;}
  this.bins[Math.min(250,Math.ceil(dt))]++;this.count++;this.sum+=dt;this.max=Math.max(this.max,dt);
  if(dt>2000/cap+.25)this.slow++;
  if(dt>50)this.long++;
  this.drawSum+=drawMs;this.drawMax=Math.max(this.drawMax,drawMs);
 }
 percentile(p){
  const rank=Math.ceil(this.count*p);let cumulative=0;
  for(let i=0;i<this.bins.length;i++){
   cumulative+=this.bins[i];if(cumulative>=rank)return i===250?this.max:Math.min(i,this.max);
  }
  return this.max;
 }
 take(){
  if(this.sum<10000||!this.count)return null;
  const result=[this.cap,this.count,this.sum,this.percentile(.95),this.percentile(.99),this.max,this.slow,this.long,this.drawSum/this.count,this.drawMax];
  this.clear();return result;
 }
}
