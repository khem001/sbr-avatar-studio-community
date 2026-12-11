const assert=require("node:assert/strict"),m=require("../app/src/main/assets/mesh.js"),g=m.grid(4);
assert.equal(g.uv.length,50);assert.equal(g.indices.length,96);assert(Math.max(...g.indices)<25);
const layer={kind:"mouth",x:117,y:139,w:26,h:24};
const a=m.deform(layer,g.uv,m.pose([]),0,new Float32Array(50));
const b=m.deform(layer,g.uv,m.pose([0,0,0,0,0,.12]),0,new Float32Array(50));
const height=p=>Math.max(...p.filter((_,i)=>i%2))-Math.min(...p.filter((_,i)=>i%2));
assert(height(b)>height(a)*3);
for(const kind of ["face","mouth","body","eyeL","irisL","hairBack","hairFront","browR"])for(let n=0;n<100;n++){
 const p=m.pose(Array.from({length:13},(_,j)=>Math.sin(n+j)*100));
 assert(m.deform({...layer,kind},g.uv,p,14,new Float32Array(50)).every(Number.isFinite));
}
assert(m.camera("face",true,350,100,100)[2]>=260);
console.log("Mesh geometry checks passed");

assert.equal(m.resolution("mouth",2),12);assert.equal(m.resolution("body",0),4);assert.equal(m.grid(12).uv.length,338);
assert.equal(m.paramValue(m.pose([-15]),"yaw"),-.5);
const keys=[{at:-1,offsets:[-8]},{at:0,offsets:[0]},{at:1,offsets:[4]}];assert.equal(m.sample(keys,.5,0),2);assert.equal(m.sample(keys,-.5,0),-4);
const kmesh=m.grid(2),zeros=Array(kmesh.uv.length).fill(0),offset=zeros.map((_,i)=>i%2===0?6:0),keyed={kind:"body",x:20,y:30,w:20,h:30,keyforms:[{param:"smile",keys:[{at:0,offsets:zeros},{at:1,offsets:offset}]}]};
const neutral=m.deform(keyed,kmesh.uv,m.pose([]),0,new Float32Array(18)),changed=m.deform(keyed,kmesh.uv,m.pose([0,0,0,0,0,0,.5]),0,new Float32Array(18));assert(Math.abs(changed[0]-neutral[0]-3)<.001);
for(const dt of [.008,.016,.033,.06]){const state={x:0,v:0};for(let i=0;i<Math.ceil(4/dt);i++)m.spring(state,12,dt,180,4);assert(Number.isFinite(state.x)&&Math.abs(state.x)<=18);}
console.log("Advanced rig keyforms, adaptive density, spring tests passed");

const fixture=(version,n,g)=>({version,layers:Array.from({length:n},()=>({grid:g}))});
assert.equal(m.geometryBudget(fixture(2,24,4)).layers,24);
// The draft preview path allows incomplete layer counts, not unsafe geometry.
// V9+ requires a unique layer ID. Use a valid fixture to test each actual guard.
const draftFixture=(n,g)=>({version:14,layers:Array.from({length:n},(_,i)=>({id:"draft_"+i,kind:"body",grid:g}))});
assert.throws(()=>m.geometryBudget(draftFixture(1,4)),/layer budget/);
assert.equal(m.geometryBudget(draftFixture(1,4),true).layers,1);
assert.throws(()=>m.geometryBudget(draftFixture(0,4),true),/layer budget/);
assert.throws(()=>m.geometryBudget(draftFixture(1,13),true),/grid budget/);
assert.throws(()=>m.geometryBudget(draftFixture(321,4),true),/layer budget/);
assert.throws(()=>m.geometryBudget(draftFixture(64,12),true),/vertex budget/);
assert.throws(()=>m.geometryBudget({version:14,layers:[{kind:"body",grid:4}]},true),/layer ID/);
assert.throws(()=>m.geometryBudget(fixture(2,25,4)));
assert.equal(m.geometryBudget(fixture(3,64,8)).vertices,5184);
assert.throws(()=>m.geometryBudget(fixture(3,65,4)));
assert.throws(()=>m.geometryBudget(fixture(3,64,12)));
assert.throws(()=>m.geometryBudget(fixture(3,5,13)));
console.log("Version-specific V3 geometry budgets passed");

const tiles=Array.from({length:64},()=>({w:16,h:16})),packed=m.atlasPlan(tiles);
assert(packed&&packed.count===1&&packed.pages.length===1&&packed.pixels<=packed.sourcePixels*1.35);
for(let i=0;i<64;i++){const a=packed.slots[i],p=packed.pages[a.page];assert(a.x>=1&&a.y>=1&&a.x+a.w<p.w&&a.y+a.h<p.h);
 for(let j=0;j<i;j++){const b=packed.slots[j];if(a.page!==b.page)continue;assert(a.x+a.w+2<=b.x||b.x+b.w+2<=a.x||a.y+a.h+2<=b.y||b.y+b.h+2<=a.y);}}
assert.equal(m.atlasPlan([{w:2048,h:2048}]),null);
assert.equal(m.atlasPlan([{w:1,h:1},{w:1,h:1}]),null);
assert.equal(m.atlasPlan(tiles,2048,16384),null);
const mixed=m.atlasPlan([...tiles.slice(0,63),{w:2048,h:512}]);assert(mixed&&mixed.slots[63]===null&&mixed.count<64);
assert.throws(()=>m.pngSize("data:image/png;base64,AAAA"));
console.log("Atlas packing, border separation, mixed textures and allocation limits passed");

assert.equal(m.runtimeGrid({kind:"body",grid:12},0),12);
assert.equal(m.runtimeGrid({kind:"body",grid:12},1),4);
assert.equal(m.runtimeGrid({kind:"neck",grid:12},2),2);
for(const l of [{kind:"face",grid:12},{kind:"hairFront",grid:12},{kind:"accessory",grid:12,physics:{weight:1}},{kind:"body",grid:12,keyforms:[{}]}])assert.equal(m.runtimeGrid(l,2),12);
assert.equal(m.runtimeGrid({kind:"body",grid:12},2,true),12);
assert.deepEqual(m.timingSummary([]),{samples:0,p95:0,mean:0});
assert.deepEqual(m.timingSummary([1,2,3,4,5]),{samples:5,p95:5,mean:3});
// Check all sampled points of a purely affine body/neck/accessory against bilinear interpolation of corners.
for(const kind of ["body","neck","accessory"]){
 const l={kind,x:15,y:20,w:90,h:70},q=m.pose([17,-11,21]),fine=m.grid(12),coarse=m.grid(2);
 const a=m.deform(l,fine.uv,q,0,new Float32Array(fine.uv.length)),b=m.deform(l,coarse.uv,q,0,new Float32Array(coarse.uv.length));
 for(let i=0;i<fine.uv.length;i+=2){const u=fine.uv[i],v=fine.uv[i+1];for(let k=0;k<2;k++){const expected=b[k]+u*(b[4+k]-b[k])+v*(b[12+k]-b[k]);assert(Math.abs(expected-a[i+k])<.0001);}}
}
console.log("Adaptive affine mesh preservation and timing percentile checks passed");

const iq={uv:[0,0,1,0,0,1,1,1],triangles:[0,1,2,1,3,2]};
assert.equal(m.indexedGeometry(iq).uv.length,8);
assert.throws(()=>m.indexedGeometry({...iq,triangles:[0,2,1,1,3,2]}));
assert.throws(()=>m.indexedGeometry({...iq,triangles:[0,1,4]}));
const v4={version:4,layers:Array.from({length:64},()=>({mesh:iq}))};
assert.equal(m.geometryBudget(v4).vertices,256);
assert.throws(()=>m.geometryBudget({...v4,version:3}));
console.log("Indexed V4 geometry and legacy isolation passed");

assert.equal(m.geometryBudget(fixture(5,128,6)).vertices,6272);
assert.throws(()=>m.geometryBudget(fixture(5,129,4)));
assert.throws(()=>m.geometryBudget(fixture(5,128,8)));
assert.throws(()=>m.geometryBudget(fixture(4,65,4)));
const mixed5={version:5,layers:Array.from({length:128},(_,i)=>i%2?{mesh:iq}:{grid:6})};
assert.equal(m.geometryBudget(mixed5).vertices,3392);
const p128=m.atlasPlan(Array.from({length:128},()=>({w:128,h:128})));
assert(p128&&p128.count<128&&p128.pixels<=8000000);
assert.equal(m.atlasPlan(Array.from({length:321},()=>({w:16,h:16}))),null);
console.log("V5 128-layer mixed geometry and bounded atlas passed");

const dn={id:"root",parent:"",param:"roll",x:10,y:20,tx:10,ty:0,angle:0,sx:0,sy:0},dc={...dn,id:"child",parent:"root",tx:0,angle:45};
const graph6={version:6,deformers:[dn,dc],layers:Array.from({length:5},()=>({grid:4,deformer:"child"}))};
assert.equal(m.geometryBudget(graph6).layers,5);
assert.throws(()=>m.geometryBudget({...graph6,version:5}));
assert.throws(()=>m.deformerGraph({...graph6,deformers:[dc,dn]}));
assert.throws(()=>m.deformerGraph({...graph6,deformers:[dn,{...dc,parent:"child"}]}));
assert.throws(()=>m.deformerGraph({...graph6,deformers:[dn,{...dc,sx:.5}]}));
const neutral6=m.deformerMatrices([dn,dc],m.pose([]));assert.deepEqual(neutral6.get("child"),[1,0,0,1,0,0]);
const moving6=m.deformerMatrices([dn,dc],m.pose([0,0,30]));
const pivot6=m.applyAffine(new Float32Array([10,20]),2,moving6.get("child"));
assert(Math.abs(pivot6[0]-20)<.001&&Math.abs(pivot6[1]-20)<.001);
console.log("V6 hierarchy validation, neutral and shared parent transforms passed");

const warp7={x:0,y:0,w:100,h:100,offsets:Array(18).fill(0)};warp7.offsets[8]=10;warp7.offsets[9]=-5;
m.validateWarp(warp7);
assert.deepEqual(Array.from(m.applyWarp(new Float32Array([50,50,25,25,-10,50]),6,warp7,1)),[60,45,27.5,23.75,-10,50]);
assert.deepEqual(Array.from(m.applyWarp(new Float32Array([50,50]),2,warp7,0)),[50,50]);
assert.deepEqual(Array.from(m.applyWarp(new Float32Array([50,50]),2,warp7,-1)),[40,55]);
assert.throws(()=>m.validateWarp({...warp7,w:20,h:20}));
const wg={...graph6,version:7,deformers:[{...dn,warp:warp7},dc]};
assert.equal(m.geometryBudget(wg).layers,5);
assert.throws(()=>m.geometryBudget({...wg,version:6}));
assert.deepEqual(m.warpChains(wg.deformers).get("child").map(n=>n.id),["child","root"]);
for(const size of [5,7,9]){
 const offsets=[];for(let y=0;y<size;y++)for(let x=0;x<size;x++){const v=10*Math.max(0,1-Math.abs(x/(size-1)*2-1))*Math.max(0,1-Math.abs(y/(size-1)*2-1));offsets.push(v,-v*.5);}
 const dense={...warp7,size,offsets};m.validateWarp(dense);
 const points=new Float32Array([50,50,25,25,-10,50,100,100,16,82]),oldPoints=points.slice();
 m.applyWarp(oldPoints,oldPoints.length,warp7,.75);m.applyWarp(points,points.length,dense,.75);assert(points.every((x,i)=>Math.abs(x-oldPoints[i])<1e-5));
 assert.throws(()=>m.deformerGraph({...wg,deformers:[{...dn,warp:dense},dc]}));
 m.deformerGraph({...wg,version:14,deformers:[{...dn,warp:dense},dc]});
}
assert.throws(()=>m.validateWarp({...warp7,size:5}));
assert.throws(()=>m.validateWarp({...warp7,size:4,offsets:Array(32).fill(0)}));
console.log("V7 and V14 bounded warp cages, interpolation and inherited chain passed");

const cp8=[{id:"cp_Hair",source:"roll",gain:-.5},{id:"cp_Manual",source:"",gain:1}];
const g8={...graph6,version:8,parameters:cp8,deformers:[{...dn,param:"cp_Hair"},dc]};
assert.equal(m.geometryBudget(g8).layers,5);
const cv8=m.customValues(cp8,m.pose([0,0,25]),null);assert.equal(cv8.get("cp_Hair"),-.5);assert.equal(cv8.get("cp_Manual"),0);
assert.equal(m.customValues(cp8,m.pose([]),[null,.75]).get("cp_Manual"),.75);
assert.equal(m.deformerMatrices(g8.deformers,m.pose([]),new Map(),null,null,cv8).get("root")[4],-5);
const layer8={kind:"body",x:0,y:0,w:10,h:10,keyforms:[{param:"cp_Manual",keys:[{at:0,offsets:[0,0,0,0,0,0]},{at:1,offsets:[4,0,4,0,4,0]}]}]};
const pts8=new Float32Array([0,0,1,0,0,1]);const val8=m.customValues(cp8,m.pose([]),[null,.5]);
assert.equal(m.deform(layer8,pts8,m.pose([]),0,new Float32Array(6),val8)[0],2);
assert.throws(()=>m.geometryBudget({...g8,version:7}));
assert.throws(()=>m.geometryBudget({...g8,parameters:[cp8[0],cp8[0]]}));
assert.throws(()=>m.geometryBudget({...g8,parameters:[{...cp8[0],source:"cp_Manual"}]}));
assert.throws(()=>m.geometryBudget({...g8,parameters:[]}));
assert.equal(m.customDefinitions({...g8,parameters:Array.from({length:147},(_,i)=>({id:"cp_P"+i,source:"",gain:1}))}).names.size,160);
console.log("V8 custom parameters, tracking, manual overrides and references passed");

const masks9=[{id:"source",grid:4},{id:"a",grid:4,mask:"source"},{id:"b",grid:4},{id:"c",grid:4,mask:"source",reverseMask:true},{id:"d",grid:4,mask:"source",blend:"add"}];
const model9={version:9,layers:masks9};
assert.equal(m.geometryBudget(model9).masked,3);
assert.equal(m.maskPassCount(masks9),1);
assert.equal(m.maskPassCount([...masks9,{mask:"b"},{mask:"source"}]),3);
assert.throws(()=>m.geometryBudget({...model9,version:8}));
assert.throws(()=>m.geometryBudget({...model9,layers:masks9.map(l=>l.id==="b"?{...l,reverseMask:true}:l)}));
assert.throws(()=>m.geometryBudget({...model9,layers:masks9.map(l=>l.id==="d"?{...l,blend:"multiply"}:l)}));
assert.throws(()=>m.geometryBudget({...model9,layers:masks9.map(l=>l.id==="a"?{...l,mask:"c"}:l)}));
console.log("V9 mask reuse, reverse mask and compositing schema passed");

const pg10={group:"Hair",weight:1,stiffness:85,damping:9};
const ls10=Array.from({length:5},(_,i)=>({id:"pg"+i,kind:"accessory",grid:4,physics:{...pg10,weight:i*.5}}));
assert.equal(m.geometryBudget({version:10,layers:ls10}).layers,5);
assert.throws(()=>m.geometryBudget({version:9,layers:ls10}));
assert.throws(()=>m.geometryBudget({version:10,layers:ls10.map((l,i)=>i===0?{...l,physics:{...l.physics,damping:10}}:l)}));
assert.throws(()=>m.geometryBudget({version:10,layers:Array.from({length:33},(_,i)=>({id:"pg"+i,kind:"accessory",grid:2,physics:{...pg10,group:"G"+i}}))}));
const grouped10=ls10.map(l=>({...l})),solo10=ls10.map(l=>({...l,physics:{weight:l.physics.weight,stiffness:85,damping:9}}));
const shared10=m.physicsJobs(grouped10),independent10=m.physicsJobs(solo10);
assert.equal(shared10.members,5);assert.equal(shared10.groups,1);assert.equal(shared10.jobs.length,1);assert.equal(independent10.jobs.length,5);
assert.strictEqual(grouped10[0].spring,grouped10[4].spring);assert.notStrictEqual(solo10[0].spring,solo10[4].spring);
for(let i=0;i<300;i++){const goal=i<100?10:i<200?-8:0,dt=[.016,.033,.06][i%3];assert.equal(m.stepPhysics(shared10.jobs,goal,dt),m.stepPhysics(independent10.jobs,goal,dt));for(let j=0;j<5;j++)assert.deepEqual(grouped10[j].spring,solo10[j].spring);}
const uv10=new Float32Array([0,0,1,0,0,1]);for(let j=0;j<5;j++){const a={...grouped10[j],x:10,y:20,w:20,h:20},b={...solo10[j],x:10,y:20,w:20,h:20};assert.deepEqual(m.deform(a,uv10,m.pose([]),a.spring.x,new Float32Array(6)),m.deform(b,uv10,m.pose([]),b.spring.x,new Float32Array(6)));}
assert.equal(m.physicsJobs([{kind:"hairFront"},{kind:"body"}]).jobs.length,1);
console.log("V10 physics sharing, exact legacy integration parity and budgets passed");

const mul11=masks9.map(l=>l.id==="d"?{...l,blend:"multiply"}:l);
assert.equal(m.geometryBudget({version:11,layers:mul11}).layers,5);
assert.throws(()=>m.geometryBudget({version:10,layers:mul11}));
assert.equal(m.geometryBudget({version:11,layers:masks9.map((l,i)=>i<4?{...l,blend:"multiply"}:l)}).layers,5);
assert.throws(()=>m.geometryBudget({version:11,layers:masks9.map(l=>({...l,blend:"multiply"}))}));
console.log("V11 Multiply compositing version and layer budget passed");

const layers12=Array.from({length:198},(_,i)=>({id:"v12_"+i,kind:"accessory",grid:5}));
const v12={version:12,layers:layers12};
assert.equal(m.geometryBudget(v12).vertices,7128);
assert.throws(()=>m.geometryBudget({...v12,version:11}));
assert.throws(()=>m.geometryBudget({...v12,layers:[...layers12,{id:"overflow",grid:2}]}));
assert.throws(()=>m.geometryBudget({...v12,layers:layers12.map(l=>({...l,grid:6}))}));
const plan12=m.atlasPlan(Array.from({length:198},()=>({w:128,h:128})));
assert(plan12&&plan12.count<198&&plan12.pixels<=8000000&&plan12.pixels<=198*128*128*1.35);
console.log("V12 198 layer limits, geometry and atlas budgets passed");

const layers13=Array.from({length:262},(_,i)=>{
 const l={id:"v13_"+i,kind:"accessory",...(i>=232?{mesh:iq}:{grid:i<12?5:4})};
 if(i>=32&&i<69){l.mask="v13_"+(8+Math.floor((i-32)*16/37));if(i<42)l.reverseMask=true;}
 return l;
});
const v13={version:13,layers:layers13};
assert.equal(m.geometryBudget(v13).vertices,6052);
assert.equal(m.geometryBudget(v13).masked,37);
assert.equal(m.maskPassCount(layers13),16);
assert.throws(()=>m.geometryBudget({...v13,version:12}));
assert.throws(()=>m.geometryBudget({...v13,layers:[...layers13,{id:"overflow",grid:2}]}));
assert.throws(()=>m.geometryBudget({...v13,layers:layers13.map(l=>({id:l.id,grid:5}))}));
const plan13=m.atlasPlan(Array.from({length:262},()=>({w:128,h:128})));
assert(plan13&&plan13.count<262&&plan13.pixels<=8000000&&plan13.pixels<=262*128*128*1.35);
console.log("V13 262 mixed geometry, 37 masks / 16 passes and atlas budgets passed");

const layers14=Array.from({length:320},(_,i)=>{
 const l={id:"v14_"+i,kind:"accessory",...(i>=280?{mesh:iq}:{grid:i<12?5:4})};
 if(i>=32&&i<82){l.mask="v14_"+(8+Math.floor((i-32)*20/50));if(i<46)l.reverseMask=true;}
 return l;
});
const v14={version:14,layers:layers14};
assert.equal(m.geometryBudget(v14).vertices,7292);
assert.equal(m.geometryBudget(v14).masked,50);
assert.equal(m.maskPassCount(layers14),20);
assert.throws(()=>m.geometryBudget({...v14,version:13}));
assert.throws(()=>m.geometryBudget({...v14,layers:[...layers14,{id:"overflow",grid:2}]}));
assert.throws(()=>m.geometryBudget({...v14,layers:layers14.map(l=>({id:l.id,grid:5}))}));
const plan14=m.atlasPlan(Array.from({length:320},()=>({w:128,h:128})));
assert(plan14&&plan14.count<320&&plan14.pixels<=8000000&&plan14.pixels<=320*128*128*1.35);
assert.equal(m.atlasPlan(Array.from({length:320},()=>({w:256,h:256}))),null);
console.log("V14 320 mixed geometry, 50 masks / 20 passes and atlas budgets passed");

{
 // Exact cached/uncached parity, including unrelated parameters, mask reuse,
 // keyforms, custom controls, physics, LOD and deformer invalidation.
const cacheMesh=m.grid(4), cachePose=m.pose([]), cacheCustom=new Map([["cp_Test",0]]);
function cacheLayer(kind,extra={}){return {kind,x:12,y:20,w:30,h:40,mesh:cacheMesh,spring:{x:0},...extra};}
const noTransform=()=>{throw Error("unexpected transform");};
const plain=cacheLayer("accessory");
let q=m.cachedGeometry(plain,cachePose,cacheCustom,1,noTransform);
assert(!q.hit);assert.deepEqual(q.points,m.deform(plain,plain.mesh.uv,cachePose,0,new Float32Array(plain.mesh.uv.length),cacheCustom));
assert(m.cachedGeometry(plain,cachePose,cacheCustom,1,noTransform).hit);
const jawOnly=m.pose([0,0,0,0,0,.6]);
assert(m.cachedGeometry(plain,jawOnly,cacheCustom,2,noTransform).hit);
assert(!m.cachedGeometry(plain,m.pose([4]),cacheCustom,3,noTransform).hit);
plain.mesh=m.grid(2);assert(!m.cachedGeometry(plain,m.pose([4]),cacheCustom,4,noTransform).hit);
assert.equal(plain.geometryCache.points.length,18);
const face=cacheLayer("face");m.cachedGeometry(face,cachePose,cacheCustom,1,noTransform);
assert(!m.cachedGeometry(face,jawOnly,cacheCustom,2,noTransform).hit);
const physicsLayer=cacheLayer("accessory",{physics:{weight:1}});m.cachedGeometry(physicsLayer,cachePose,cacheCustom,1,noTransform);
physicsLayer.spring.x=2;assert(!m.cachedGeometry(physicsLayer,cachePose,cacheCustom,2,noTransform).hit);
const offsets=Array(cacheMesh.uv.length).fill(0),shift=offsets.map((_,i)=>i%2===0?2:0);
const keyed=cacheLayer("body",{keyforms:[{param:"cp_Test",keys:[{at:0,offsets},{at:1,offsets:shift}]}]});
m.cachedGeometry(keyed,cachePose,cacheCustom,1,noTransform);cacheCustom.set("cp_Test",.8);
assert(!m.cachedGeometry(keyed,cachePose,cacheCustom,2,noTransform).hit);
assert.deepEqual(keyed.geometryCache.points,m.deform(keyed,keyed.mesh.uv,cachePose,0,new Float32Array(keyed.mesh.uv.length),cacheCustom));
const transformed=cacheLayer("body",{deformer:"test"});let transforms=0;
const transform=(layer,points)=>{transforms++;points[0]+=transforms;};
assert(!m.cachedGeometry(transformed,cachePose,cacheCustom,1,transform).hit);
assert(m.cachedGeometry(transformed,cachePose,cacheCustom,1,transform).hit);
assert(!m.cachedGeometry(transformed,cachePose,cacheCustom,2,transform).hit);assert.equal(transforms,2);
for(const kind of ["body","neck","face","mouth","eyeL","eyeR","irisL","irisR","browL","browR","hairFront","hairBack","accessory"]){
 const l=cacheLayer(kind);let seq=0;
 for(let i=0;i<25;i++){const p=m.pose(Array.from({length:13},(_,j)=>((i*17+j*11)%23-11)/11*(j<3?15:1)));l.spring.x=i%3;
  const a=m.cachedGeometry(l,p,cacheCustom,++seq,noTransform).points,b=m.deform(l,l.mesh.uv,p,l.spring.x,new Float32Array(l.mesh.uv.length),cacheCustom);assert.deepEqual(a,b);
  assert(m.cachedGeometry(l,p,cacheCustom,++seq,noTransform).hit);
 }
}
console.log("V3.7 exact per-layer deformation cache parity and invalidation passed");

}

// Exact equality: no quantization of small changes or custom values.
assert(m.sameValues(m.pose([]),m.pose([0,0])));
assert(!m.sameValues(m.pose([]),m.pose([.00001])));
assert(m.sameValues([null,0],[null,0]));
assert(!m.sameValues(null,[]));assert(!m.sameValues([null],[0]));

{
 const layers=[{mesh:m.grid(5)},{mesh:m.grid(4)},{mesh:m.grid(2)}];
 const plan=m.positionSlots(layers);
 assert.equal(plan.bytes,(36+25+9)*8);
 assert.deepEqual(plan.slots.map(s=>[s.offset,s.capacity]),[[0,288],[288,200],[488,72]]);
 assert(m.needsPositionUpload(plan.slots[0],{hit:true}));
 plan.slots[0].uploaded=true;
 assert(!m.needsPositionUpload(plan.slots[0],{hit:true}));
 assert(m.needsPositionUpload(plan.slots[0],{hit:false}));
 assert.throws(()=>m.positionSlots(layers,69));
 assert.throws(()=>m.positionSlots([{mesh:{uv:new Float32Array(340)}}]));
 const stress=m.positionSlots(layers14.map(l=>({mesh:l.mesh?m.indexedGeometry(l.mesh):m.grid(l.grid)})));
 assert.equal(stress.bytes,7292*8);
}
console.log("Persistent GPU positions: aligned slots, bounds and upload invalidation passed");

// Closed-form spring: equivalent constant-goal trajectories at different frame rates
// away from hard displacement stops and the final idle snap.
{
 const svg=require('../app/src/main/assets/rig.js');
 for(const [stiff,damp] of [[85,9],[100,20],[20,25],[180,4],[95,9]]){
  const integrate=dt=>{const st={x:0,v:0};for(let i=0;i<Math.round(.3/dt);i++)m.spring(st,2,dt,stiff,damp);return st;};
  const a=integrate(.01),b=integrate(.03),c=integrate(.06);
  for(const other of [b,c]){assert(Math.abs(a.x-other.x)<1e-9);assert(Math.abs(a.v-other.v)<1e-9);}
  const mesh={x:1,v:3},rig={x:1,v:3};
  for(const dt of [.007,.016,.033,.067,.1]){m.spring(mesh,-3,dt,stiff,damp);svg.spring(rig,-3,dt,stiff,damp);assert.deepEqual(mesh,rig);}
 }
 const st={x:0,v:0};for(let i=0;i<500;i++){m.spring(st,i<100?14:i<200?-14:0,.067,180,4);assert(Math.abs(st.x)<=18&&Number.isFinite(st.v));}assert.deepEqual(st,{x:0,v:0});
 const a={x:4,v:2},b={...a};m.spring(a,9,20,85,9);m.spring(b,9,.1,85,9);assert.deepEqual(a,b);
 const hold={x:2,v:4};m.spring(hold,7,0);assert.deepEqual(hold,{x:2,v:4});
 const invalid={x:NaN,v:0};m.spring(invalid,3,.016);assert.deepEqual(invalid,{x:3,v:0});
 const edge={x:17.9,v:100};m.spring(edge,14,.02,20,4);assert.equal(edge.x,18);assert.equal(edge.v,0);
}
console.log("Analytic spring: under/critical/overdamped, constant-goal timing, SVG parity, hard stops, bounded resume and idle settlement passed");

// V15 paired keyform residual on top of legacy motion; neutral axes remain unchanged.
{const mesh=m.grid(2),values=Array(mesh.uv.length).fill(0);values[0]=8;values[1]=-4;const layer={kind:"body",x:20,y:30,w:20,h:30,pairKeyform:{a:"yaw",b:"pitch",corners:[{x:1,y:-1,offsets:values}]}};const p=m.pose([15,-12.5,0]),a=new Float32Array(mesh.uv.length),b=a.slice();m.deform(layer,mesh.uv,p,0,a);m.deform({...layer,pairKeyform:undefined},mesh.uv,p,0,b);assert(Math.abs(a[0]-b[0]-2)<1e-6&&Math.abs(a[1]-b[1]+1)<1e-6);assert(m.geometryInputs(layer).channels.includes("yaw")&&m.geometryInputs(layer).channels.includes("pitch"));assert.equal(m.runtimeGrid({...layer,grid:12},2),12);}

// Native internal split textures: no arbitrary URLs or legacy opt-in bypass.
const splitHash="a".repeat(64),splitLayer={texture_sha256:splitHash,texture_width:128,texture_height:256};
assert.deepEqual(m.textureDescriptor(splitLayer,true),{src:"https://sbr.invalid/__sbr_texture/"+splitHash+".png",size:{w:128,h:256}});
assert.throws(()=>m.textureDescriptor(splitLayer));
for(const bad of [{...splitLayer,texture_sha256:"../x"},{...splitLayer,texture_width:4096},{...splitLayer,png:"https://example.com/a.png"},{...splitLayer,texture_height:0}])assert.throws(()=>m.textureDescriptor(bad,true));

// Hash sharing is restricted to native split mode; logical validation is never discounted.
const duplicateTexture={texture_sha256:"b".repeat(64),texture_width:512,texture_height:512};
const distinctTexture={...duplicateTexture,texture_sha256:"c".repeat(64)};
const sharedLayout=m.textureLayout([duplicateTexture,distinctTexture,duplicateTexture],true);
assert.deepEqual(sharedLayout.indices,[0,1,0]);
assert.equal(sharedLayout.unique.length,2);
assert.equal(sharedLayout.logicalPixels,3*512*512);
assert.equal(sharedLayout.uniquePixels,2*512*512);
assert.throws(()=>m.textureLayout([duplicateTexture],false));
assert.throws(()=>m.textureLayout([duplicateTexture,{...duplicateTexture,texture_width:256}],true));
assert.throws(()=>m.textureLayout([duplicateTexture],true,256));
assert.throws(()=>m.textureLayout(Array(31).fill(duplicateTexture),true));
const tinyPng="data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAAB";
assert.equal(m.textureLayout([{png:tinyPng},{png:tinyPng}],false).unique.length,2);
console.log("Split texture deduplication and logical budget checks passed");

const hdLayer={texture_sha256:"d".repeat(64),texture_width:4096,texture_height:4096};
assert.equal(m.textureLayout([hdLayer],true,4096,true).logicalPixels,16777216);
assert.throws(()=>m.textureLayout([hdLayer],true,4096));
assert.throws(()=>m.textureLayout([hdLayer],true,2048,true));
assert.throws(()=>m.textureLayout([hdLayer,hdLayer],true,4096,true));
assert.throws(()=>m.textureLayout([{png:tinyPng}],true,4096,true));
console.log("Creator preview profile bounds passed");

 
// Authored Motion is explicit and does not double-apply legacy procedural motion.
{
 const geo=m.grid(4),pose=m.pose([23,-17,20,1,1,.85,.7,.8,.4,.7,-.4,.2,.3]);
 for(const kind of ["face","body","neck","mouth","eyeL","irisL","hairBack","hairFront","accessory"]){
  const l={id:"test",kind,x:30,y:40,w:40,h:60,grid:4,authoredMotion:true};
  const rest=m.deform(l,geo.uv,m.pose([]),0,new Float32Array(geo.uv.length));
  assert.deepEqual(m.deform(l,geo.uv,pose,14,new Float32Array(geo.uv.length)),rest);
  assert.equal(m.geometryInputs(l).indices.length,0);
 }
 const l={id:"test",kind:"face",x:30,y:40,w:40,h:60,grid:4,authoredMotion:true};
 assert.notDeepEqual(m.deform({...l,authoredMotion:undefined},geo.uv,pose,0,new Float32Array(geo.uv.length)),m.deform(l,geo.uv,pose,0,new Float32Array(geo.uv.length)));
 const zero=Array(geo.uv.length).fill(0),shift=zero.map((_,i)=>i%2?0:4);
 const keyed={...l,keyforms:[{param:"yaw",keys:[{at:0,offsets:zero},{at:1,offsets:shift}]}]};
 assert.equal(m.deform(keyed,geo.uv,m.pose([15]),0,new Float32Array(geo.uv.length))[0],32);
 assert.equal(m.physicsJobs([{kind:"hairFront",authoredMotion:true}]).members,0);
 assert.equal(m.physicsJobs([{kind:"hairFront"}]).members,1);
 assert.equal(m.physicsJobs([{kind:"hairFront",authoredMotion:true,physics:{weight:1,stiffness:85,damping:9}}]).members,1);
 assert.equal(m.geometryBudget({version:15,layers:[l]},true).layers,1);
 assert.throws(()=>m.geometryBudget({version:14,layers:[l]},true),/authored motion/);
 assert.throws(()=>m.geometryBudget({version:15,layers:[{...l,authoredMotion:"true"}]},true),/authored motion/);
 console.log("V15 authored motion isolation, neutral pose, legacy parity and explicit physics passed");
}
