import test from "node:test";import assert from "node:assert/strict";import {PoseMotion} from "./avatar-motion.mjs";
test("elapsed time, fast mouth, smooth head",()=>{
 const a=new PoseMotion(),b=new PoseMotion();for(const p of [a,b]){p.set([30,0,0,1,0,1]);p.step(0);}
 for(let t=10;t<=100;t+=10)a.step(t);for(let t=20;t<=100;t+=20)b.step(t);
 assert.ok(Math.abs(a.current[0]-b.current[0])<1e-8);assert.ok(a.current[0]<30&&a.current[0]>20);assert.ok(a.current[5]>.99);
});
test("hold and pause do not catch up; invalid samples ignored",()=>{
 const p=new PoseMotion();p.set([30]);p.step(0);p.step(16);const v=p.current[0],time=p.time;
 p.hold(true);p.set([-30]);p.step(10000);assert.equal(p.current[0],v);assert.equal(p.time,time);
 p.hold(false);p.set([NaN]);p.step(10001);assert.equal(p.current[0],v);
 p.set([-30]);p.step(10017);assert.ok(p.current[0]<v);
 p.resetClock();const t=p.time;p.step(20000);assert.equal(p.time,t);
});
