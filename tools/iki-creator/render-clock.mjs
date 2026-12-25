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
