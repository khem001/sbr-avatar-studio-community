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

test("native digits map independently to declared rig controls and decay with old packets",async()=>{
 const {nativePoseValues,fingerBindingPlan,fingerParameterValue}=await import("./avatar-motion.mjs");
 const packet=Array(50).fill(0);packet[23]=.8;packet[39]=.5;packet[40]=1;
 const params=["SbrFinger_index_1_R","SbrFinger_index_2_R","SbrFinger_index_L","SbrFinger_middle_1_L","SbrFinger_middle_2_L","SbrFinger_unknown_L"].map(id=>({id,min:-12,max:12,default:0}));
 const bindings=fingerBindingPlan(params,new Set(["SbrFinger_middle_2_L"])),values=nativePoseValues(packet);
 const result=Object.fromEntries(bindings.map(b=>[b.id,fingerParameterValue(b,values)]));
 assert.ok(Math.abs(result.SbrFinger_index_1_R-9.6)<1e-9);
 assert.equal(result.SbrFinger_index_2_R,0);assert.equal(result.SbrFinger_index_L,12);
 assert.equal(result.SbrFinger_middle_1_L,0);assert.equal(Object.keys(result).length,4);
 const pose=new PoseMotion();pose.set(values);pose.step(0);pose.step(50);
 assert.ok(pose.current[14]>0);pose.hold(true);const before=pose.current.slice();pose.step(1000);assert.deepEqual(pose.current,before);
 pose.hold(false);pose.set(nativePoseValues([0,0,0]));pose.step(1050);pose.step(1100);assert.ok(pose.current[14]<before[14]);
});
