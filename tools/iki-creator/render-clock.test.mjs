import test from "node:test";import assert from "node:assert/strict";import {RenderClock,frameCap,bindDraw} from "./render-clock.mjs";
test("cap follows display callbacks without issuing catch-up draws",()=>{
 for(const refresh of [60,90,120,144])for(const cap of [15,30,60,90,120,144]){
  const c=new RenderClock(cap);let count=0;
  for(let i=0;i<refresh*10;i++)if(c.due(i*1000/refresh,cap))count++;
  assert.ok(count<=Math.min(refresh,cap)*10+1);
  assert.ok(count>=Math.min(refresh,cap)*10-2);
 }
 const c=new RenderClock(30);assert.ok(c.due(0,30));assert.ok(c.due(10000,30));assert.ok(!c.due(10001,30));c.reset();assert.ok(c.due(10001,30));
});
test("cap change, invalid values and pinned draw compatibility",()=>{
 const c=new RenderClock(60);assert.ok(c.due(0,60));assert.ok(c.due(1,15));assert.ok(!c.due(20,15));
 assert.equal(frameCap(undefined),60);assert.equal(frameCap(999),144);assert.equal(frameCap(1),15);
 const p={n:0,stopped:false,stop(){this.stopped=true;},renderFrame(){this.n++;}};
 const draw=bindDraw(p);draw();assert.equal(p.n,1);assert.ok(p.stopped);assert.throws(()=>bindDraw({stop(){}}));
});


test("duplicate or backward display callbacks cannot draw even on a cap change",()=>{
 const c=new RenderClock(60);assert.ok(c.due(100,60));assert.ok(!c.due(100,15));assert.ok(!c.due(90,15));assert.equal(c.cap,60);
 assert.ok(c.due(120,15));assert.ok(!c.due(119,60));assert.equal(c.cap,15);
 c.reset();assert.ok(c.due(1,15));
});


test("display admission is nonmutating and rejects duplicate motion callbacks, including skipped draw slots",()=>{
 const c=new RenderClock(30);
 const frames=[0,0,8,7,16,NaN,25,33,33,50,Infinity,67,300,301];
 const motion=[],draws=[];
 for(const now of frames){
  if(!c.accepts(now))continue;
  motion.push(now);
  if(c.due(now,30))draws.push(now);
 }
 assert.deepEqual(motion,[0,8,16,25,33,50,67,300,301]);
 assert.deepEqual(draws,[0,50,67,300]);
 c.reset();assert.ok(c.accepts(1));assert.ok(c.accepts(1));assert.ok(c.due(1,60));assert.ok(!c.accepts(1));
});
