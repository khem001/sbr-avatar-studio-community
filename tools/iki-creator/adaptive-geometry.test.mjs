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

test("wrist evidence requires a supported palm and preserves seam displacement",async()=>{
 const {wristEvidence,wristShift}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const runs=Array.from({length:100},(_,i)=>i>=69&&i<=73?[25,35]:[20,40]);
 const g=wristEvidence(runs,30,99);
 assert.ok(g&&g.row>=69&&g.row<=73);
 assert.equal(wristShift(30,g,1),0);
 assert.equal(wristShift(g.row,g,1),0);
 assert.equal(wristShift(99,g,0),0);
 assert.ok(wristShift(99,g,1)>0&&wristShift(99,g,1)<=10);
 assert.equal(wristShift(99,g,-1),-wristShift(99,g,1));
 assert.equal(wristEvidence(Array.from({length:100},()=>[20,40]),30,99),undefined);
 assert.equal(wristEvidence(undefined,30,99),undefined);
 assert.equal(wristEvidence(runs.map((r,i)=>i>=75?[20,24,36,40]:r),30,99),undefined);
});
test("moving silhouette holes do not establish a leg split",async()=>{
 const {bodyRigTemplate}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const runs=Array.from({length:100},(_,i)=>i>=50?i%2?[20,33,38,80]:[20,60,65,80]:[20,80]);
 assert.deepEqual(bodyRigTemplate(runs,{x:20,y:10,w:60,h:100},130,50),{kind:"default",row:50});
});

test("wrist detection refuses disconnected palm evidence",async()=>{
 const {wristEvidence}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const runs=Array.from({length:100},(_,i)=>i>=69&&i<=73?[25,35]:i>=74?[60,80]:[20,40]);
 assert.equal(wristEvidence(runs,30,99),undefined);
});

test("observed wrist ranks only alpha-supported candidates",async()=>{
 const {wristEvidence}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const runs=Array.from({length:100},(_,i)=>i>=69&&i<=73?[25,35]:[20,40]);
 const base=wristEvidence(runs,30,99);
 assert.ok(base);
 assert.deepEqual(wristEvidence(runs,30,99,{row:71,x:100}),base);
 assert.equal(wristEvidence(runs,30,99,{row:71,x:30})?.row,71);
 assert.equal(wristEvidence(Array.from({length:100},()=>[20,40]),30,99,{row:71,x:30}),undefined);
});

test("shared feature knots preserve base endpoints and bounded spacing",async()=>{
 const {featureKnots,pairedMouthFrame}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 assert.deepEqual(featureKnots([0,20,40],[10,30,1,39,100]),[0,10,20,30,40]);
 assert.deepEqual(featureKnots([0,20,40],[10,30,15,25],3,2),[0,10,20,30,40]);
 assert.deepEqual(featureKnots([0,20,40],[20,NaN,Infinity]),[0,20,40]);
 const closed={x0:10,x1:30,y0:5,y1:9},open={x0:9,x1:31,y0:0,y1:9};
 assert.deepEqual(pairedMouthFrame(closed,open),{c:20,half:11,amp:1.2});
 assert.equal(pairedMouthFrame(closed,{...open,x0:40,x1:62}),undefined);
 assert.equal(pairedMouthFrame(closed,{...open,y0:30,y1:39}),undefined);
 // Tall crop passes the old top-edge test but is entirely detached.
 assert.equal(pairedMouthFrame(closed,{...open,y0:-20,y1:0}),undefined);
 // Preserve overlapping and closely adjacent drawings.
 assert.ok(pairedMouthFrame(closed,{...open,y0:-5,y1:4}));
 assert.equal(pairedMouthFrame(closed,{...open,y0:-8,y1:2}),undefined);
});

test("body fallback ignores isolated split evidence and reuses one stable detector",async()=>{
 const {defaultBodyRow,stableLegSplit,bodyRigTemplate}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const box={x:20,y:10,w:60,h:100};
 const notch=Array.from({length:100},(_,i)=>i===38?[20,43,57,80]:[20,80]);
 assert.equal(stableLegSplit(notch,box),undefined);
 assert.equal(defaultBodyRow(box,130),50);
 assert.deepEqual(bodyRigTemplate(notch,box,130,defaultBodyRow(box,130)),{kind:"default",row:50});
 const stable=notch.map((r,i)=>i>=55?[20,43,57,80]:r);
 assert.equal(stableLegSplit(stable,box),55);
 assert.deepEqual(bodyRigTemplate(stable,box,130,50),{kind:"split",row:55});
 assert.equal(defaultBodyRow(box,110),100);
 assert.deepEqual(bodyRigTemplate(undefined,box,110,100),{kind:"cropped",row:100});
});
test("elbow evidence rejects disconnected islands and supports fractional shoulder pivots",async()=>{
 const {connectedJointBand,elbowRow,landmarkElbowRow}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const connected=Array.from({length:101},(_,i)=>i>=53&&i<=57?[13,27]:[10,30]);
 assert.ok(connectedJointBand(connected,48,63));
 const seam=elbowRow(connected,10.5,100,48);
 assert.ok(Number.isInteger(seam)&&seam>=53&&seam<=57);
 const broken=connected.map((r,i)=>i>=53&&i<=57?[50,64]:r);
 assert.equal(connectedJointBand(broken,48,63),false);
 assert.equal(elbowRow(broken,10.5,100,48),48);
 assert.equal(connectedJointBand(connected,-1,5),false);
 assert.equal(connectedJointBand(connected,1,101),false);
 const hint={shoulder:[20,20],elbow:[57,65],wrist:[20,100]};
 const box={x:10,y:10,w:60,h:101};
 assert.equal(landmarkElbowRow(broken,box,10,100,47,hint),47);
 // An island may be solid throughout the old five-row elbow band, or
 // have a gap farther toward the shoulder/wrist. Reject either.
 const gap=connected.map((r,i)=>i===35?[]:r);
 const validHint={...hint,elbow:[20,65]};
 assert.equal(landmarkElbowRow(connected,box,10,100,47,validHint),55);
 assert.equal(landmarkElbowRow(gap,box,10,100,47,validHint),47);
 const gradual=connected.map((r,i)=>[10+Math.floor(i/10),30+Math.floor(i/10)]);
 assert.equal(landmarkElbowRow(gradual,box,10,100,47,{shoulder:[21,20],elbow:[25,65],wrist:[29,100]}),55);
});

test("ear band search skips an early rise without a supported fall",async()=>{
 const {earProfileBand}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const raw=Array.from({length:100},(_,i)=>i<20?50:i<55?60:i<68?72:60);
 assert.deepEqual(earProfileBand(raw,72,10,90,5,20),{top:52,bottom:70});
 assert.equal(earProfileBand(Array.from({length:100},()=>50),50,10,90,5,20),undefined);
 assert.equal(earProfileBand(raw,72,10,90,0,1),undefined);
});
test("eye lines share measured eye coordinates while preserving crop bounds",async()=>{
 const {eyeSharedRows}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const eye={y0:10,y1:30};
 const white=eyeSharedRows([0,20],30,eye);
 const lash=eyeSharedRows([0,30],35,eye);
 assert.deepEqual(white,[0,5,10,15,20]);
 assert.deepEqual(lash,[0,10,15,20,30]);
 assert.deepEqual(eyeSharedRows([0,5],40,eye),[0,5]);
});
test("side-lock contour refinement retains exact ramp rows and endpoints",async()=>{
 const {lockContourRows}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const base=[100,80,73,60,40],runs=Array.from({length:60},(_,i)=>i<31?[0,30]:[10,20]);
 const out=lockContourRows(base,100,60,runs);
 assert.ok(out.length>base.length&&out.length<=base.length+3);
 for(const y of base)assert.ok(out.includes(y));
 assert.ok(out.every((y,i)=>!i||y<out[i-1]));
 assert.deepEqual(lockContourRows(base,100,60,undefined),base);
});

test("alpha crop retains bounded adjacent translucent fringe without chasing isolated specks",async()=>{
 const {detectAlphaBbox}=await import("../sbr-mesh-core/packages/editor/src/alpha-bbox.ts");
 const w=14,h=14,p=new Uint8Array(w*h*4);
 const a=(x,y,v)=>p[(y*w+x)*4+3]=v;
 for(let y=5;y<=7;y++)for(let x=5;x<=7;x++)a(x,y,255);
 assert.deepEqual(detectAlphaBbox(p,w,h),{x:4,y:4,w:5,h:5});
 a(1,6,5);a(2,6,5);
 assert.deepEqual(detectAlphaBbox(p,w,h),{x:4,y:4,w:5,h:5});
 a(4,6,7);a(3,6,5);
 assert.deepEqual(detectAlphaBbox(p,w,h),{x:2,y:4,w:7,h:5});
 a(6,8,5);a(6,9,3);
 assert.deepEqual(detectAlphaBbox(p,w,h),{x:2,y:4,w:7,h:6});
 assert.equal(detectAlphaBbox(new Uint8Array(w*h*4).fill(1),w,h),null);
 const edge=new Uint8Array(4*4*4);edge[3]=255;edge[7]=4;edge[11]=2;
 assert.deepEqual(detectAlphaBbox(edge,4,4),{x:0,y:0,w:3,h:2});
});

test("shoulder and neck attachment require stable painted overlap, not bounding boxes",async()=>{
 const {sharedAttachmentBand,shoulderContactX}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const child={bbox:{x:20,y:10,w:20,h:30},rowRuns:Array.from({length:30},()=>[20,40])};
 const parent={bbox:{x:0,y:0,w:50,h:60},rowRuns:Array.from({length:60},()=>[31,50])};
 assert.deepEqual(sharedAttachmentBand(child,parent,20,30),{left:31,right:40});
 assert.equal(shoulderContactX(child,parent,20,30,8),31.5);
 assert.equal(shoulderContactX(child,parent,20,35,8),35);
 assert.equal(shoulderContactX(child,parent,20,24,8),24);
 const gap={...parent,rowRuns:parent.rowRuns.map((r,i)=>i===20?[]:r)};
 assert.equal(sharedAttachmentBand(child,gap,20,30),undefined);
 assert.equal(shoulderContactX(child,gap,20,30,8),30);
 const split={...child,rowRuns:child.rowRuns.map((r,i)=>i===10?[20,28,30,40]:r)};
 assert.equal(sharedAttachmentBand(split,parent,20,30),undefined);
 assert.equal(sharedAttachmentBand(child,{...parent,rowRuns:undefined},20,30),undefined);
 const shifting={...parent,rowRuns:parent.rowRuns.map((r,i)=>i===19?[20,28]:i===21?[32,40]:r)};
 assert.equal(sharedAttachmentBand(child,shifting,20,30),undefined);
});

test("proximal shoulder correction requires nearby connected source contact",async()=>{
 const {shoulderContactPoint}=await import("../sbr-mesh-core/packages/editor/src/auto-rig/adaptive-geometry.ts");
 const child={bbox:{x:20,y:10,w:20,h:100},rowRuns:Array.from({length:100},()=>[20,40])};
 const torso=(height,x=31)=>({bbox:{x:0,y:0,w:50,h:height},rowRuns:Array.from({length:height},()=>[x,50])});
 const before=JSON.stringify(child);
 assert.deepEqual(shoulderContactPoint(child,torso(19),20.5,30,10),{row:17.5,x:31.5});
 assert.deepEqual(shoulderContactPoint(child,torso(60),20.5,30,10),{row:20.5,x:31.5});
 assert.deepEqual(shoulderContactPoint(child,torso(60),20.5,35,10),{row:20.5,x:35});
 assert.deepEqual(shoulderContactPoint(child,torso(13),20.5,30,10),{row:20.5,x:30});
 assert.deepEqual(shoulderContactPoint(child,torso(19,35),20.5,30,10),{row:20.5,x:30});
 const gap={...child,rowRuns:child.rowRuns.map((r,i)=>i===9?[]:r)};
 assert.deepEqual(shoulderContactPoint(gap,torso(19),20.5,30,10),{row:20.5,x:30});
 assert.deepEqual(shoulderContactPoint(child,{...torso(19),rowRuns:undefined},20.5,30,10),{row:20.5,x:30});
 assert.deepEqual(shoulderContactPoint(child,torso(19),20.5,30,0),{row:20.5,x:30});
 assert.equal(JSON.stringify(child),before);
});
