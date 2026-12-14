import test from "node:test";
import assert from "node:assert/strict";
import {contourRows,elbowRow,weightRampCells} from "../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts";
test("silhouette refinement preserves base knots and is bounded",()=>{
 const runs=Array.from({length:60},(_,i)=>i<30?[4,36]:[14,24]);
 const base=[0,20,40,60], out=contourRows(base,runs,60);
 assert.ok(out.length>base.length&&out.length<=base.length+4);
 for(const p of base)assert.ok(out.includes(p));
 assert.ok(out.some(p=>p>26&&p<34));
 assert.deepEqual(contourRows(base,undefined,60),base);
 assert.deepEqual(contourRows(base,Array.from({length:60},()=>[4,36]),60),base);
});
test("elbow moves only toward supported local narrowing",()=>{
 const straight=Array.from({length:101},()=>[10,30]);
 assert.equal(elbowRow(straight,10,100,48),48);
 const shaped=straight.map((r,i)=>i>=53&&i<=57?[13,27]:r);
 const joint=elbowRow(shaped,10,100,48);
 assert.ok(joint>=53&&joint<=57);
 assert.equal(elbowRow(undefined,10,100,48),48);
 const split=straight.map((r,i)=>i>=50&&i<=60?[10,15,25,30]:r);
 assert.equal(elbowRow(split,10,100,48),48);
});
test("weight ramp respects available length and never reduces existing sampling",()=>{
 assert.equal(weightRampCells(3,2),2);
 assert.equal(weightRampCells(48,2),4);
 assert.equal(weightRampCells(400,8),8);
});

test("observed elbow must agree with actual hanging-arm alpha and original seam",async()=>{
 const {landmarkElbowRow}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const runs=Array.from({length:100},()=>[20,40]),box={x:20,y:10,w:20,h:100};
 const hint={shoulder:[30,20],elbow:[30,63],wrist:[30,100]};
 assert.equal(landmarkElbowRow(runs,box,10,99,47,hint),53);
 assert.equal(landmarkElbowRow(runs,box,10,99,47,{...hint,elbow:[55,63]}),47);
 assert.equal(landmarkElbowRow(runs,box,10,99,47,{...hint,wrist:[30,40]}),47);
 runs[53]=[20,25,35,40];assert.equal(landmarkElbowRow(runs,box,10,99,47,hint),47);
 assert.equal(landmarkElbowRow(runs,box,10,99,47),47);
});

test("body template selects stable separated legs and preserves cropped bust",async()=>{
 const {bodyRigTemplate}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const box={x:20,y:10,w:60,h:100},whole=Array.from({length:100},()=>[20,80]);
 const split=whole.map((r,i)=>i===38||i>=54?[20,43,57,80]:r);
 assert.deepEqual(bodyRigTemplate(split,box,130,38),{kind:"split",row:54});
 const hips={left:[37,67],right:[63,67]};
 assert.deepEqual(bodyRigTemplate(whole,box,130,50,hips),{kind:"observed_hips",row:57});
 assert.deepEqual(bodyRigTemplate(whole,box,110,100,hips),{kind:"cropped",row:100});
 assert.deepEqual(bodyRigTemplate(whole,box,130,50,{...hips,left:[10,67]}),{kind:"default",row:50});
 assert.deepEqual(bodyRigTemplate(whole,box,130,50,{left:[37,91],right:[63,91]}),{kind:"default",row:50});
 assert.deepEqual(bodyRigTemplate(whole,box,130,50),{kind:"default",row:50});
});
test("adaptive weight knots preserve fixed endpoints, ordering and grid budget",async()=>{
 const {weightContourKnots}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const runs=Array.from({length:100},(_,i)=>i<42?[10,90]:[35,65]);
 const base=[20,60,85],out=weightContourKnots(base,runs,100);
 assert.ok(out.length>base.length&&out.length<=base.length+2);
 for(const k of base)assert.ok(out.includes(k));
 assert.equal(out[0],20);assert.equal(out.at(-1),85);
 assert.ok(out.every((v,i)=>i===0||v-out[i-1]>=6));
 assert.deepEqual(weightContourKnots(base,undefined,100),base);
});
