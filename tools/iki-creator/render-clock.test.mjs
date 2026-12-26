import test from "node:test";import assert from "node:assert/strict";import {RenderClock,frameCap,bindDraw,FrameTiming} from "./render-clock.mjs";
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

test("bounded frame timing quantiles, slow intervals and measured draw cost",()=>{
 const timing=new FrameTiming();
 timing.record(0,60,2);
 for(let i=1;i<=600;i++)timing.record(i*16,60,2);
 assert.equal(timing.take(),null);
 let now=9600;
 for(let i=0;i<30;i++){now+=40;timing.record(now,60,4);}
 for(let i=0;i<10;i++){now+=100;timing.record(now,60,8);}
 const result=timing.take();
 assert.equal(result[0],60);assert.equal(result[1],640);assert.equal(result[2],11800);
 assert.equal(result[3],40);assert.equal(result[4],100);assert.equal(result[5],100);
 assert.equal(result[6],40);assert.equal(result[7],10);
 assert.equal(result[8],1400/640);assert.equal(result[9],8);
 assert.equal(timing.take(),null);assert.equal(timing.bins.length,251);
 timing.record(now+10001,60,3);
 assert.deepEqual(timing.take(),[60,1,10001,10001,10001,10001,1,1,3,3]);
});
test("pause and cap changes discard incomplete windows; invalid and duplicate clocks are ignored",()=>{
 const timing=new FrameTiming();timing.record(0,60,1);timing.record(9999,60,1);
 timing.record(10000,30,2);assert.equal(timing.take(),null);
 timing.record(10000,30,2);timing.record(9999,30,2);timing.record(NaN,30,2);timing.record(10001,30,-1);
 assert.equal(timing.count,0);
 timing.record(10100,30,2);timing.reset();timing.record(100000,30,1);
 assert.equal(timing.count,0);timing.record(100020,30,1);assert.equal(timing.sum,20);
 assert.equal(timing.take(),null);
});
