import test from "node:test";
import assert from "node:assert/strict";
import {accessoryMesh,isFlexibleAccessory,headIntermediatePoses,attachmentWarps,animalSwayKind,swayProgress,namedChainGroups,directionalChainLayout,hullOverlapRatio,chooseChainRange,newContactExcess,namedChainRole,articulatedLimbRole,limbJointPivots,landingParameterIds,limbSeamWarp,limbMotionPoses,bodyBalancePlan,maskEditState,sharedMaskGroup,moveLayerBlock} from "./rig-quality.mjs";
const image=(w,h,fn)=>{const rgba=new Uint8Array(w*h*4);for(let y=0;y<h;y++)for(let x=0;x<w;x++)rgba[(y*w+x)*4+3]=fn(x,y);return rgba;};
test("narrow accessory retains enough segments for a curved sway",()=>{
 const m=accessoryMesh(image(8,16,()=>255),8,16,{x:0,y:0,w:8,h:16});
 assert.equal(m.indices.length,24);assert.equal(new Set(m.vertices.filter((_,i)=>i%2)).size,5);
 assert.ok(isFlexibleAccessory("extra_body_scarf"));assert.ok(!isFlexibleAccessory("extra_head_pin"));
});
test("sparse art retains every visible pixel and reduces empty geometry",()=>{
 const w=96,h=96,rgba=image(w,h,(x,y)=>x===y?255:x===95-y?1:0);
 const m=accessoryMesh(rgba,w,h,{x:0,y:0,w,h});
 assert.ok(m.indices.length<4*6*6);
 for(let y=0;y<h;y++)for(let x=0;x<w;x++)if(rgba[(y*w+x)*4+3]){
  const u=(x+.5)/w,v=(y+.5)/h;
  assert.ok(m.indices.some((_,i)=>{if(i%3)return false;const q=m.indices.slice(i,i+3).map(k=>[m.uvs[2*k],m.uvs[2*k+1]]);const a=q.map((p,j)=>(q[(j+1)%3][0]-p[0])*(v-p[1])-(q[(j+1)%3][1]-p[1])*(u-p[0]));return a.every(n=>n<=1e-9)||a.every(n=>n>=-1e-9);}));
 }
 for(let i=0;i<m.indices.length;i+=3){const [a,b,c]=m.indices.slice(i,i+3).map(k=>m.vertices.slice(k*2,k*2+2));assert.ok((b[0]-a[0])*(c[1]-a[1])-(b[1]-a[1])*(c[0]-a[0])>0);}
 assert.throws(()=>accessoryMesh(new Uint8Array(4),w,h,{x:0,y:0,w,h}));
});
test("midpoint review uses actual ranges and does not modify authored keyforms",()=>{
 const model={parameters:[{id:"x",min:-30,max:30,default:0},{id:"y",min:-20,max:40,default:10}]};
 const poses=headIntermediatePoses(model,["x","y"]);assert.equal(poses.length,85);assert.ok(poses.some(p=>p.x===3.75&&p.y===25));assert.ok(poses.some(p=>p.x===7.5&&p.y===25));assert.ok(poses.some(p=>p.x===15&&p.y===25));assert.deepEqual(headIntermediatePoses(model,["x","z"]),[]);
});

test("accessory follows the authored anchor without deforming or moving at rest",()=>{
 const source={"id":"hair_front","deformer":"headDeformer","width":100,"height":100,"transform":{"x":0,"y":0},"mesh":{"vertices":[-0.5,0.5,0.5,0.5,-0.5,-0.5,0.5,-0.5],"indices":[2,3,0,0,3,1]},"warps":[{"parameter":"x","keyforms":[{"value":-30,"offsets":[-0.1,0,-0.2,0,-0.1,0,-0.2,0]},{"value":0,"offsets":[0,0,0,0,0,0,0,0]},{"value":30,"offsets":[0.1,0,0.2,0,0.1,0,0.2,0]}]}]};
 const part={"width":10,"height":20,"transform":{"x":0,"y":10},"mesh":{"vertices":[-0.5,0.5,0.5,0.5,-0.5,-0.5,0.5,-0.5]}};
 const frames=attachmentWarps(source,part,["x","y"]);assert.equal(frames.length,1);
 assert.deepEqual(frames[0].keyforms.map(f=>f.value),[-30,0,30]);
 assert.ok(frames[0].keyforms[1].offsets.every(v=>v===0));
 assert.ok(frames[0].keyforms[2].offsets.every((v,i)=>Math.abs(v-(i%2?0:1.5))<1e-9));
 assert.deepEqual(attachmentWarps(source,{...part,transform:{x:1000,y:0}},["x"]),[]);
});

test("animal presets require explicit orientation and preserve the root",()=>{
 const ear="extra_ear_fox_ear_L",tail="extra_body_tail_down";
 assert.equal(animalSwayKind(ear),"ear");assert.equal(animalSwayKind(tail),"tail");
 assert.equal(animalSwayKind("extra_body_tail"),null);assert.equal(animalSwayKind("extra_ear_ear_L"),null);
 assert.ok(isFlexibleAccessory(ear)&&isFlexibleAccessory(tail));
 assert.equal(swayProgress(ear,-.5,0),0);assert.equal(swayProgress(ear,.5,0),1);
 assert.equal(swayProgress(tail,.5,0),0);assert.equal(swayProgress(tail,-.5,0),1);
 assert.equal(swayProgress(ear,-.3,.4),0);assert.equal(swayProgress(tail,.3,.4),0);
});

test("named chain groups are deterministic and refuse incomplete groups",()=>{
 const a="extra_head_hair_chain_lock_",b="extra_body_tail_chain_fox_";
 assert.deepEqual(namedChainGroups([a+"2",b+"3",b+"1",a+"1",b+"2"]),[
  {key:b.slice(0,-1),body:true,ids:[b+"1",b+"2",b+"3"]},
  {key:a.slice(0,-1),body:false,ids:[a+"1",a+"2"]}
 ]);
 assert.throws(()=>namedChainGroups([a+"1",a+"3"]),/consecutive/);
 assert.throws(()=>namedChainGroups([a+"1",a+"1"]),/Duplicate/);
 assert.deepEqual(namedChainGroups(["extra_body_tail_down","extra_head_pin"]),[]);
});

test("directional paths infer root, seam and rest angles without assuming downward",()=>{
 const box=(x,y)=>({x,y,width:10,height:10});
 const up=directionalChainLayout([box(0,0),box(0,10)]);
 assert.deepEqual(up,[{pivot:{x:0,y:-5},restAngle:90},{pivot:{x:0,y:5},restAngle:0}]);
 const arc=directionalChainLayout([box(0,0),box(8,8),box(8,18)]);
 assert.ok(Math.abs(arc[0].restAngle-45)<1e-8);assert.ok(arc[1].restAngle>0);
 assert.throws(()=>directionalChainLayout([box(0,0),box(50,0)]),/not adjacent/);
 assert.throws(()=>directionalChainLayout([box(0,0),box(0,10),box(0,0)]),/doubles back/);
 assert.deepEqual(namedChainGroups(["extra_head_hair_path_arc_2","extra_head_hair_path_arc_1"]),[{key:"extra_head_hair_path_arc",body:false,ids:["extra_head_hair_path_arc_1","extra_head_hair_path_arc_2"],directional:true}]);
});

test("convex mesh overlap ignores touching edges and recognizes containment",()=>{
 const rect=(x,y,w=10,h=10)=>[x,y,x+w,y,x+w,y+h,x,y+h];
 assert.equal(hullOverlapRatio(rect(0,0),rect(10,0)),0);
 assert.ok(Math.abs(hullOverlapRatio(rect(0,0),rect(5,0))-.5)<1e-8);
 assert.equal(hullOverlapRatio(rect(0,0),rect(2,2,2,2)),1);
 assert.equal(hullOverlapRatio(rect(0,0),rect(20,20)),0);
 assert.ok(Math.abs(hullOverlapRatio(rect(0,0),[5,-2,12,5,5,12,-2,5])-82/98)<1e-8);
});
test("sampled range reduction preserves existing art overlap and refuses unsafe extremes",()=>{
 const ps=[{id:"a",min:-12,max:12}];
 assert.equal(chooseChainRange(ps,p=>.2+Math.abs(p.a)/100),.5);
 assert.equal(chooseChainRange(ps,()=>.4),1);
 assert.throws(()=>chooseChainRange(ps,p=>p.a===0?0:.5),/overlap/);
 assert.equal(chooseChainRange([{id:"a",min:-12,max:12},{id:"b",min:-12,max:12}],p=>Math.abs(p.a-p.b)/200),.5);
});

test("new body contact compares matching parent poses and retains intentional overlap",()=>{
 assert.equal(newContactExcess(.5,.9),0);
 assert.ok(Math.abs(newContactExcess(.01,.2)-.19)<1e-9);
 assert.equal(newContactExcess(.01,0),0);
 assert.throws(()=>newContactExcess(NaN,.1),/Invalid/);
 const params=[{id:"joint",min:-12,max:12}];
 assert.equal(chooseChainRange(params,p=>Math.max(newContactExcess(.4,.9),newContactExcess(0,Math.abs(p.joint)/100))),.5);
});
test("segmented chain uses occupied mesh without adding a second spring",()=>{
 assert.ok(namedChainRole("extra_head_hair_chain_lock_2"));
 assert.ok(namedChainRole("extra_body_tail_path_arc_3"));
 assert.equal(namedChainRole("extra_body_tail_down"),false);
 assert.equal(isFlexibleAccessory("extra_body_tail_path_arc_3"),false);
});

test("articulated limbs require ordered adjacent seams and retain original crop space",()=>{
 const box=(x,y,width=10,height=20)=>({x,y,width,height});
 assert.deepEqual(limbJointPivots([box(0,0),box(0,-18),box(3,-31,16,8)]),[{x:0,y:10},{x:0,y:-9},{x:0,y:-27.5}]);
 assert.throws(()=>limbJointPivots([box(0,0),box(50,-20)]),/not adjacent/);
 assert.throws(()=>limbJointPivots([box(0,0),box(0,20)]),/not adjacent/);
 assert.ok(articulatedLimbRole("extra_body_hand_R"));assert.ok(articulatedLimbRole("extra_body_foot_L"));assert.equal(articulatedLimbRole("extra_body_scarf"),false);
});

test("landing dependencies include ancestors and both warp axes but exclude siblings",()=>{
 const part={deformer:"w",bindings:[{parameter:"part"}],warps:[{parameter:"own"}],warp2d:{parameter:"x",parameterY:"y"}};
 const model={deformers:[{id:"w",parent:"m",warps:[{parameter:"grid"}],warp2d:{parameter:"gx",parameterY:"gy"}},{id:"m",bindings:[{parameter:"parent"}]},{id:"other",bindings:[{parameter:"unrelated"}]}]};
 assert.deepEqual([...landingParameterIds(model,part)].sort(),["grid","gx","gy","own","parent","part","x","y"]);
 assert.deepEqual([...landingParameterIds(model,{})],[]);
 assert.throws(()=>landingParameterIds(model,{deformer:"missing"}),/Missing/);
 assert.throws(()=>landingParameterIds({deformers:[{id:"a",parent:"a"}]},{deformer:"a"}),/cycle/);
});

test("limb seam counter-rotates the root, leaves the tip free and keeps neutral art",()=>{
 const mesh=accessoryMesh(image(14,24,()=>255),14,24,{x:0,y:0,w:14,h:24});
 const p={id:"shin",width:14,height:24,transform:{x:0,y:-20},mesh};
 for(const sign of [-1,1]){
  const w=limbSeamWarp(p,{x:0,y:-8},{id:"k",min:0,max:30,default:0},sign);
  assert.deepEqual(w.keyforms.map(f=>f.value),[0,5,10,15,20,25,30]);
  assert.ok(w.keyforms[0].offsets.every(v=>v===0));
  for(const f of w.keyforms){const t=f.value*sign*Math.PI/180;
   for(let i=0;i<mesh.vertices.length;i+=2){const vx=mesh.vertices[i],vy=mesh.vertices[i+1];
    if(vy===.5){const x=(vx+f.offsets[i])*14,y=(vy+f.offsets[i+1]-.5)*24;
     assert.ok(Math.hypot(x*Math.cos(t)-y*Math.sin(t)-vx*14,x*Math.sin(t)+y*Math.cos(t))<1e-8);}
    if(vy===-.5)assert.ok(Math.abs(f.offsets[i])+Math.abs(f.offsets[i+1])<1e-10);
   }
  }
 }
});
test("limb stress poses combine local joints and roll without unrelated cross products",()=>{
 const params=["a","b","c","roll","other"].map(id=>({id,min:-1,max:1,default:0}));
 const poses=limbMotionPoses({parameters:params},[["a","b","c"]],"roll");
 assert.equal(poses.length,81);assert.ok(poses.some(p=>p.a===-1&&p.b===1&&p.c===0&&p.roll===1));
 assert.ok(poses.every(p=>!("other" in p)));
});

test("bilateral balance bounds displacement by shorter leg and torso width",()=>{
 const legs=[{hip:{x:-20,y:0},ankle:{x:-20,y:-40}},{hip:{x:20,y:0},ankle:{x:20,y:-60}}];
 const p=bodyBalancePlan(100,legs);
 assert.equal(p.shift,3);assert.ok(p.angles[0]>p.angles[1]&&p.angles[0]<5);
 for(let i=0;i<legs.length;i++){
  const len=legs[i].hip.y-legs[i].ankle.y;
  assert.ok(Math.abs(p.shift-len*Math.sin(p.angles[i]*Math.PI/180))<.02);
 }
 assert.throws(()=>bodyBalancePlan(100,legs.slice(0,1)),/Invalid/);
 assert.throws(()=>bodyBalancePlan(100,[legs[0],{hip:{x:0,y:0},ankle:{x:0,y:5}}]),/Invalid/);
});

test("mask authoring supports union, explicit nested clips and independent keyed occlusion",()=>{
 const model={parts:[{id:"a",mesh:{}},{id:"b",mesh:{}},{id:"c",mesh:{}},{id:"d",mesh:{},clip:{masks:["b"]}}],parameters:[{id:"x",min:-1,max:1,default:0},{id:"spring",min:-1,max:1,default:0}],physics:[{output:{parameter:"spring"}}]};
 assert.deepEqual(maskEditState(model,"a","clip",["b","c"]),{clip:{masks:["b","c"]}});
 assert.deepEqual(maskEditState(model,"a","occlusion",["b"],"x",[0,.3,1]),{occlusion:{by:["b"],parameter:"x",stops:[{value:-1,amount:0},{value:0,amount:.3},{value:1,amount:1}]}});
 assert.deepEqual(maskEditState(model,"d","none",[]),{});
 assert.throws(()=>maskEditState(model,"a","clip",["a"]),/independent/);
 assert.deepEqual(maskEditState(model,"a","clip",["d"]),{clip:{masks:["d"],nested:true}});
 assert.throws(()=>maskEditState(model,"a","occlusion",["d"],"x",[0,0,1]),/independent/);
 assert.throws(()=>maskEditState(model,"b","clip",["c"]),/itself/);
 assert.throws(()=>maskEditState(model,"a","occlusion",["c"],"spring",[0,0,1]),/non-physics/);
 assert.throws(()=>maskEditState(model,"a","occlusion",["c"],"x",[0,0,2]),/0–1/);
 assert.throws(()=>maskEditState(model,"a","clip",["b","b"]),/unique/);
});

test("shared mask block keeps painter order and does not mutate other geometry",()=>{
 const model={parts:[{id:"a",order:2,clip:{masks:["m","n"]}},{id:"b",order:0},{id:"c",order:1,clip:{masks:["n","m"]}},{id:"d",order:3}]};
 const old=structuredClone(model);
 assert.deepEqual(sharedMaskGroup(model,"a"),["a","c"]);
 assert.deepEqual(moveLayerBlock(model.parts,["a","c"],"front").map(p=>p.id),["b","d","c","a"]);
 assert.deepEqual(moveLayerBlock(model.parts,["a","c"],"back").map(p=>p.id),["c","a","b","d"]);
 assert.deepEqual(model,old);
 assert.throws(()=>moveLayerBlock(model.parts,["bad"],"front"),/Invalid/);
});

test("shared mask moves existing consumers too, not the mask source or other mask modes",()=>{
 const parts=[{id:"face",order:0},{id:"brow_L",order:1,clip:{masks:["face"]}},{id:"other",order:2},{id:"brow_R",order:3,clip:{masks:["face"]}},{id:"pin",order:4,clip:{masks:["face"]}},{id:"ribbon",order:5,clip:{masks:["face"]}},{id:"hidden",order:6,occlusion:{by:["face"]}},{id:"mixed",order:7,clip:{masks:["face","other"]}}];
 const ids=sharedMaskGroup({parts},"pin");
 assert.deepEqual(ids,["brow_L","brow_R","pin","ribbon"]);
 assert.deepEqual(moveLayerBlock(parts,ids,"back").map(p=>p.id),["brow_L","brow_R","pin","ribbon","face","other","hidden","mixed"]);
});

test("custom expressions capture only supported facial channels without replacing tracking",async()=>{
 const {customExpressionChannels,customExpressionFromPose}=await import("./rig-quality.mjs");
 const model={parameters:[{id:"ParamMouthForm",min:-1,max:1,default:0},{id:"ParamEyeLOpen",min:0,max:1,default:1},{id:"ParamMouthOpenY",min:0,max:1,default:0},{id:"ParamCheek",min:0,max:1,default:0}],physics:[{output:{parameter:"ParamCheek"}}]};
 assert.deepEqual(customExpressionChannels(model).map(p=>p.id),["ParamMouthForm","ParamEyeLOpen"]);
 assert.deepEqual(customExpressionFromPose(model,"sbr_soft","Soft",.2,.4,{ParamMouthForm:.5,ParamEyeLOpen:.6}).parameters,[{parameter:"ParamMouthForm",value:.5,blend:"add"},{parameter:"ParamEyeLOpen",value:.6,blend:"multiply"}]);
 assert.throws(()=>customExpressionFromPose(model,"smile","Soft",.2,.4,{ParamMouthForm:.5}),/metadata/);
 assert.throws(()=>customExpressionFromPose(model,"sbr_soft","Soft",.2,.4,{ParamMouthOpenY:.5}),/channel/);
 assert.throws(()=>customExpressionFromPose(model,"sbr_soft","Soft",.2,.4,{ParamCheek:.5}),/channel/);
 assert.throws(()=>customExpressionFromPose(model,"sbr_soft","Soft",.2,.4,{ParamMouthForm:0}),/Change at least/);
});

test("partial keyform rebuild preserves neutral and interpolates new stops",async()=>{
 const {partialKeyforms}=await import("./rig-quality.mjs");
 const w={parameter:"x",keyforms:[{value:-1,offsets:[-2,3]},{value:0,offsets:[1,2]},{value:1,offsets:[4,5]}]};
 const before=structuredClone(w),refined=partialKeyforms(w,{x:0},"insertX");
 assert.deepEqual(refined.keyforms.map(f=>f.value),[-1,-.5,0,.5,1]);
 assert.deepEqual(refined.keyforms[1].offsets,[-.5,2.5]);
 assert.deepEqual(partialKeyforms(w,{x:0},"strength",0).keyforms.map(f=>f.offsets),[[1,2],[1,2],[1,2]]);
 assert.deepEqual(w,before);
 const g={parameter:"x",parameterY:"y",valuesX:[-1,0,1],valuesY:[0,1],keyforms2d:Array.from({length:6},(_,i)=>({offsets:[i,i*2]}))};
 assert.deepEqual(partialKeyforms(g,{x:0,y:0},"insertY").keyforms2d[4].offsets,[2.5,5]);
 assert.deepEqual(partialKeyforms(g,{x:0,y:0},"insertX").keyforms2d[1].offsets,[.5,1]);
 assert.throws(()=>partialKeyforms(w,{x:.1},"strength",.5),/neutral/);
 assert.throws(()=>partialKeyforms(w,{x:0},"strength",2),/Strength/);
});

test("conforming topology transfer shares edges and preserves original attributes",async()=>{
 const {edgeSubdivision,transferEdgeAttributes}=await import("./rig-quality.mjs");
 const mesh={vertices:[0,0,1,0,1,1,0,1],uvs:[0,0,1,0,1,1,0,1],indices:[0,1,2,0,2,3]};
 const old=structuredClone(mesh),r=edgeSubdivision(mesh);
 assert.equal(r.edges.length,5);assert.equal(r.mesh.indices.length,24);assert.equal(r.mesh.vertices.length,18);
 assert.equal(r.edges.filter(e=>e[0]===0&&e[1]===2).length,1);
 assert.deepEqual(r.mesh.vertices.slice(0,8),mesh.vertices);assert.deepEqual(mesh,old);
 assert.deepEqual(transferEdgeAttributes([0,0,2,0,2,2,0,2],4,r.edges).slice(8,10),[1,0]);
 assert.throws(()=>transferEdgeAttributes([1],4,r.edges),/attribute mismatch/);
 assert.throws(()=>edgeSubdivision({...mesh,indices:[0,0,2]}),/Invalid triangle/);
});

test("rectangular coverage permits conforming refinement but rejects holes and shifted UVs",async()=>{
 const {rectangularCoverage,edgeSubdivision}=await import("./rig-quality.mjs");
 const uv={x:.1,y:.2,width:.3,height:.4},mesh={vertices:[-.5,-.5,.5,-.5,.5,.5,-.5,.5],uvs:[.1,.6,.4,.6,.4,.2,.1,.2],indices:[0,1,2,0,2,3]};
 assert.equal(rectangularCoverage(mesh,uv),true);
 const refined=edgeSubdivision(mesh).mesh;assert.equal(rectangularCoverage(refined,uv),true);
 assert.equal(rectangularCoverage({...refined,indices:refined.indices.slice(3)},uv),false);
 assert.equal(rectangularCoverage({...mesh,indices:[0,1,2,0,1,2]},uv),false);
 assert.equal(rectangularCoverage({...mesh,indices:[0,2,1,0,2,3]},uv),false);
 const moved=structuredClone(mesh);moved.uvs[0]+=.01;assert.equal(rectangularCoverage(moved,uv),false);
 const trimmed=structuredClone(mesh);trimmed.vertices[0]+=.1;trimmed.uvs[0]+=.03;assert.equal(rectangularCoverage(trimmed,uv),false);
});

test("agent review uses only declared channels, bounds values and deduplicates poses",async()=>{
 const {agentModelReviewPlan}=await import("./rig-quality.mjs");
 const model={parts:[{id:"face",mesh:{vertices:[0,0,1,0,0,1],indices:[0,1,2]}}],parameters:[{id:"ParamAngleX",min:-20,max:30,default:5},{id:"ParamEyeLOpen",min:0,max:1,default:1}]};
 const plan=agentModelReviewPlan(model);
 assert.equal(plan.counts.vertices,3);assert.equal(plan.counts.triangles,1);assert.equal(plan.cases[0].name,"neutral");
 assert.deepEqual(plan.cases.find(c=>c.name==="blink").pose,{ParamEyeLOpen:0});
 assert.deepEqual(plan.cases.find(c=>c.name==="yaw_left").pose,{ParamAngleX:-20});
 assert.equal(new Set(plan.cases.map(c=>JSON.stringify(c.pose))).size,plan.cases.length);
 for(const c of plan.cases)for(const [id,v] of Object.entries(c.pose)){const p=model.parameters.find(p=>p.id===id);assert.ok(p&&v>=p.min&&v<=p.max);}
 assert.deepEqual(agentModelReviewPlan({parts:[],parameters:[]}).cases,[{name:"neutral",pose:{}}]);
});

test("agent review spends the same preview budget on expressive and isolated leg controls",async()=>{
 const {agentModelReviewPlan}=await import("./rig-quality.mjs");
 const ids=["ParamAngleX","ParamAngleY","ParamAngleZ","ParamEyeLOpen","ParamEyeROpen","ParamEyeLSmile","ParamEyeRSmile","ParamEyeBallX","ParamEyeBallY","ParamBrowLY","ParamBrowRY","ParamBrowLAngle","ParamBrowRAngle","ParamMouthOpenY","ParamMouthForm","ParamBodyAngleX","ParamBodyAngleY","ParamBodyAngleZ","SbrBodyBalance","SbrHip_L","SbrAnkle_R"];
 const model={parts:[],parameters:ids.map(id=>id.endsWith("Open")?{id,min:0,max:1,default:1}:{id,min:-1,max:1,default:0})};
 const before=structuredClone(model),plan=agentModelReviewPlan(model);
 assert.equal(plan.cases.length,12);
 assert.deepEqual(plan.cases[0],{name:"neutral",pose:{}});
 assert.deepEqual(plan.cases.find(c=>c.name==="limb_l").pose,{SbrHip_L:.5});
 assert.deepEqual(plan.cases.find(c=>c.name==="limb_r").pose,{SbrAnkle_R:.5});
 const combined=plan.cases.find(c=>c.name==="combined").pose;
 assert.ok(Math.abs(combined.ParamEyeLOpen-.35)<1e-10);
 assert.equal(combined.ParamEyeROpen,undefined);
 assert.equal(combined.ParamBrowLY,.5);
 assert.equal(combined.ParamBrowRY,-.5);
 assert.equal(combined.ParamEyeBallX,-.5);
 assert.equal(combined.ParamAngleZ,.5);
 assert.equal(combined.SbrBodyBalance,.5);
 assert.deepEqual(plan.channels.find(c=>c.name==="gaze").declared,["ParamEyeBallX","ParamEyeBallY"]);
 assert.equal(plan.channels.find(c=>c.name==="brow").declared.length,4);
 for(const c of plan.cases){
  assert.ok(Object.keys(c.pose).length<=32);
  for(const [id,v] of Object.entries(c.pose)){const p=model.parameters.find(p=>p.id===id);assert.ok(p&&v>=p.min&&v<=p.max);}
 }
 const sparse=agentModelReviewPlan({parts:[],parameters:model.parameters.filter(p=>["ParamEyeLOpen","ParamEyeROpen","ParamEyeBallX"].includes(p.id))});
 assert.ok(sparse.cases.find(c=>c.name==="opposite_expression").pose.ParamEyeROpen<1);
 assert.deepEqual(model,before);
});

test("source alpha evidence distinguishes overlapping bounds from shared pixels",async()=>{
 const {sourceAlphaFootprint,sourceAlphaOverlap}=await import("./rig-quality.mjs");
 const a=new Uint8Array(4*4*4),b=new Uint8Array(a.length);
 for(const i of [0,3,12,15])a[4*i+3]=255;
 for(const i of [5,6,9,10])b[4*i+3]=255;
 const mask=sourceAlphaFootprint(a,4,4),part=sourceAlphaFootprint(b,4,4);
 assert.equal(mask.count,4);assert.equal(sourceAlphaOverlap(part,mask).pixels,0);
 b[3]=1;const faint=sourceAlphaFootprint(b,4,4);
 assert.equal(faint.solid,4);assert.equal(faint.count,5);
 assert.deepEqual(sourceAlphaOverlap(faint,mask),{pixels:1,coverage:.2});
 assert.throws(()=>sourceAlphaFootprint(a,4,3));
 assert.throws(()=>sourceAlphaOverlap(mask,sourceAlphaFootprint(new Uint8Array(4*3*4),4,3)));
});

test("adaptive accessory mesh selects boundary density only when coverage improves",()=>{
 const w=96,h=96,box={x:0,y:0,w,h},rgba=image(w,h,(x,y)=>Math.abs(x-y)<=1?255:0);
 const base=accessoryMesh(rgba,w,h,box),next=accessoryMesh(rgba,w,h,box,true);
 const area=m=>{let total=0;for(let i=0;i<m.indices.length;i+=3){
  const [a,b,c]=m.indices.slice(i,i+3).map(k=>m.vertices.slice(k*2,k*2+2));
  const v=((b[0]-a[0])*(c[1]-a[1])-(b[1]-a[1])*(c[0]-a[0]))/2;
  assert.ok(v>0);total+=v;
 }return total;};
 assert.ok(area(next)<=area(base)*.95);
 assert.ok(next.indices.length<=base.indices.length*2&&next.vertices.length/2<=625);
 assert.deepEqual(next,accessoryMesh(rgba,w,h,box,true));
 assert.ok(next.vertices.some((v,i)=>i%2===1&&v===.5)&&next.vertices.some((v,i)=>i%2===1&&v===-.5));
 // Test all corners of every painted pixel (not just its centre).
 const tris=Array.from({length:next.indices.length/3},(_,i)=>next.indices.slice(i*3,i*3+3).map(k=>next.uvs.slice(k*2,k*2+2)));
 const covered=(u,v)=>tris.some(q=>{const signs=q.map((p,j)=>(q[(j+1)%3][0]-p[0])*(v-p[1])-(q[(j+1)%3][1]-p[1])*(u-p[0]));return signs.every(n=>n<=1e-9)||signs.every(n=>n>=-1e-9);});
 for(let y=0;y<h;y++)for(let x=0;x<w;x++)if(rgba[(y*w+x)*4+3])for(const dx of [0,1])for(const dy of [0,1])assert.ok(covered((x+dx)/w,(y+dy)/h));
 const solid=image(w,h,()=>255);
 assert.deepEqual(accessoryMesh(solid,w,h,box,true),accessoryMesh(solid,w,h,box));
 const tiny=image(8,16,()=>255),small={x:0,y:0,w:8,h:16};
 assert.deepEqual(accessoryMesh(tiny,8,16,small,true),accessoryMesh(tiny,8,16,small));
});

test("explicit limb seam uses painted support, bounds shift and falls back for ambiguity",async()=>{
 const {sourceSeamProfile,sourceSeamCenter}=await import("./rig-quality.mjs");
 const w=24,h=32,box={x:0,y:0,w,h};
 const profile=fn=>sourceSeamProfile(image(w,h,fn),w,h,box);
 const parent=profile((x,y)=>y<24||x>=14?255:0),child=profile((x,y)=>y>=8||x>=14?255:0);
 assert.equal(parent.band,8);assert.equal(sourceSeamCenter(parent,child),18);
 assert.equal(sourceSeamCenter(profile(()=>255),profile(()=>255)),12);
 assert.equal(sourceSeamCenter(parent,profile(x=>x<6?255:0)),null);
 const two=profile(x=>x<6||x>=18?255:0);
 assert.equal(sourceSeamCenter(two,two),null);
 assert.equal(sourceSeamCenter(parent,profile(()=>1)),null);
 assert.equal(sourceSeamCenter(undefined,child),null);
 const offset=sourceSeamProfile(image(32,32,()=>255),32,32,{x:8,y:0,w:24,h:32});
 assert.equal(sourceSeamCenter(profile(()=>255),offset),16);
 assert.throws(()=>sourceSeamProfile(new Uint8Array(4),w,h,box));
});

test("source joint pivots correct transparent vertical guards only with adjacent painted evidence",async()=>{
 const {sourceSeamProfile,sourceJointPivots,limbSeamStops}=await import("./rig-quality.mjs");
 const w=64,h=96;
 const parent={x:20,y:8,w:24,h:40},child={x:20,y:46,w:24,h:40};
 const modelBox=b=>({x:b.x+b.w/2-w/2,y:h/2-b.y-b.h/2,width:b.w,height:b.h});
 const profile=(b,top,bottom)=>sourceSeamProfile(image(w,h,(x,y)=>x>=b.x&&x<b.x+b.w&&y>=b.y+top&&y<b.y+b.h-bottom?255:0),w,h,b);
 const boxes=[modelBox(parent),modelBox(child)],neutral=limbJointPivots(boxes);
 const a=profile(parent,0,4),c=profile(child,1,0);
 const before=JSON.stringify({boxes,a,c});
 assert.equal(neutral[1].y,1);
 const corrected=sourceJointPivots(boxes,[a,c],w);
 assert.deepEqual(corrected,[neutral[0],{x:0,y:2.5}]);
 assert.deepEqual(sourceJointPivots(boxes,[profile(parent,0,0),profile(child,0,0)],w),neutral);
 assert.deepEqual(sourceJointPivots(boxes,[undefined,c],w),neutral);
 // Ambiguous contact and an excessive real vertical gap retain the old pivot.
 const two=sourceSeamProfile(image(w,h,(x,y)=>((x>=20&&x<26)||(x>=38&&x<44))&&y>=8&&y<44?255:0),w,h,parent);
 assert.deepEqual(sourceJointPivots(boxes,[two,c],w),neutral);
 assert.deepEqual(sourceJointPivots(boxes,[profile(parent,0,9),profile(child,9,0)],w),neutral);
 // Vertical correction is signed; the entire source remains immutable.
 assert.equal(sourceJointPivots(boxes,[profile(parent,0,1),profile(child,4,0)],w)[1].y,-.5);
 assert.equal(JSON.stringify({boxes,a,c}),before);
 const part={id:"shin",width:24,height:40,transform:{x:boxes[1].x,y:boxes[1].y},mesh:{vertices:[-.5,.5,.5,.5,-.5,-.5,.5,-.5],uvs:[0,0,1,0,0,1,1,1],indices:[2,3,0,0,3,1]}};
 const param={id:"k",min:0,max:30,default:0};
 const warp=limbSeamWarp(part,corrected[1],param,1);
 assert.deepEqual(warp.keyforms.map(f=>f.value),limbSeamStops(part,corrected[1],param));
 assert.ok(warp.keyforms[0].offsets.every(v=>v===0));
 for(const frame of warp.keyforms){
  const theta=frame.value*Math.PI/180,cos=Math.cos(theta),sin=Math.sin(theta),pivot=corrected[1];
  for(let i=0;i<4;i+=2){
   const x=part.transform.x+(part.mesh.vertices[i]+frame.offsets[i])*part.width-pivot.x;
   const y=part.transform.y+(part.mesh.vertices[i+1]+frame.offsets[i+1])*part.height-pivot.y;
   const rx=pivot.x+cos*x-sin*y,ry=pivot.y+sin*x+cos*y;
   assert.ok(Math.abs(rx-(part.transform.x+part.mesh.vertices[i]*part.width))<1e-8);
   assert.ok(Math.abs(ry-(part.transform.y+part.height/2))<1e-8);
  }
 }
});

test("large limb seam samples bound interpolated proximal-edge drift while preserving original stops",async()=>{
 const {limbSeamStops}=await import("./rig-quality.mjs");
 const part={id:"wide_shin",width:1000,height:600,transform:{x:0,y:-300},mesh:{vertices:[-.5,.5,.5,.5,-.5,-.5,.5,-.5],uvs:[0,0,1,0,0,1,1,1],indices:[2,3,0,0,3,1]}};
 const pivot={x:0,y:0},parameter={id:"k",min:0,max:30,default:0};
 const stops=limbSeamStops(part,pivot,parameter);
 assert.ok(stops.length>7&&stops.length<=128);
 for(const v of [0,5,10,15,20,25,30])assert.ok(stops.includes(v));
 const frames=limbSeamWarp(part,pivot,parameter,1).keyforms;
 assert.deepEqual(frames.map(f=>f.value),stops);
 assert.ok(frames[0].offsets.every(v=>v===0));
 let max=0;
 for(let k=1;k<frames.length;k++){
  const a=frames[k-1],b=frames[k],theta=(a.value+b.value)/2*Math.PI/180;
  for(const i of [0,2]){
   const x=(part.mesh.vertices[i]+(a.offsets[i]+b.offsets[i])/2)*part.width;
   const y=(part.mesh.vertices[i+1]+(a.offsets[i+1]+b.offsets[i+1])/2)*part.height+part.transform.y;
   max=Math.max(max,Math.hypot(x*Math.cos(theta)-y*Math.sin(theta)-part.mesh.vertices[i]*part.width,x*Math.sin(theta)+y*Math.cos(theta)));
  }
 }
 assert.ok(max<=.020001);
 assert.ok(max<500*(1-Math.cos(2.5*Math.PI/180))*.1);
 assert.throws(()=>limbSeamStops({...part,width:1e9},pivot,parameter),/budget/);
 assert.throws(()=>limbSeamStops(part,pivot,{...parameter,max:181}),/Invalid/);
});

test("multi-anchor accessory transfers parent edge motion and releases its tip safely",()=>{
 const mesh={vertices:[-.5,.5,.5,.5,-.5,-.5,.5,-.5],indices:[2,3,0,0,3,1]};
 const source={id:"hair_front",deformer:"headDeformer",width:100,height:100,transform:{x:0,y:0},mesh,warps:[{parameter:"x",keyforms:[{value:0,offsets:Array(8).fill(0)},{value:30,offsets:[-.05,0,.05,0,-.05,0,.05,0]}]}]};
 const part={id:"extra_head_ribbon",deformer:"headDeformer",width:20,height:40,transform:{x:0,y:0},mesh};
 const rigid=attachmentWarps(source,part,["x"]),weighted=attachmentWarps(source,part,["x"],true);
 assert.ok(rigid[0].keyforms[1].offsets.every(v=>Math.abs(v)<1e-9));
 assert.ok(weighted[0].keyforms[0].offsets.every(v=>v===0));
 const o=weighted[0].keyforms[1].offsets;
 assert.ok(Math.abs(o[0]+.05)<1e-9&&Math.abs(o[2]-.05)<1e-9);
 assert.ok(o.slice(4).every(v=>Math.abs(v)<1e-9));
 const ear={...part,id:"extra_ear_fox_ear_L"};
 const e=attachmentWarps(source,ear,["x"],true)[0].keyforms[1].offsets;
 assert.ok(e.slice(0,4).every(v=>Math.abs(v)<1e-9));
 assert.ok(Math.abs(e[4]+.05)<1e-9&&Math.abs(e[6]-.05)<1e-9);
 const outside={...part,transform:{x:45,y:0}};
 assert.deepEqual(attachmentWarps(source,outside,["x"],true),attachmentWarps(source,outside,["x"]));
 const strong=structuredClone(source);strong.warps[0].keyforms[1].offsets=[-1,0,1,0,-1,0,1,0];
 assert.deepEqual(attachmentWarps(strong,part,["x"],true),attachmentWarps(strong,part,["x"]));
 const combined={...part,warps:[{parameter:"sway",keyforms:[{value:1,offsets:[0,0,0,0,1,0,1,0]}]}]};
 assert.deepEqual(attachmentWarps(source,combined,["x"],true),rigid);
});

test("explicit accessory bake scales selected channels without touching sway or source",async()=>{
 const {bakeAccessoryAttachment}=await import("./rig-quality.mjs");
 const mesh={vertices:[-.5,.5,.5,.5,-.5,-.5,.5,-.5],indices:[2,3,0,0,3,1]};
 const source={id:"face",deformer:"headDeformer",width:100,height:100,transform:{x:0,y:0},mesh,warps:[{parameter:"ParamAngleX",keyforms:[{value:0,offsets:Array(8).fill(0)},{value:30,offsets:[-.05,0,.05,0,-.05,0,.05,0]}]}]};
 const sway={parameter:"SbrSway_extra_head_ribbon",keyforms:[{value:0,offsets:Array(8).fill(0)},{value:1,offsets:[0,0,0,0,.02,0,.02,0]}]};
 const part={id:"extra_head_ribbon",deformer:"headDeformer",width:20,height:40,transform:{x:0,y:0},mesh,warps:[sway]};
 const snapshot=structuredClone({source,part});
 const full=bakeAccessoryAttachment(source,part,["ParamAngleX"],1,true),half=bakeAccessoryAttachment(source,part,["ParamAngleX"],.5,true);
 assert.deepEqual(full[0],sway);assert.deepEqual(half[0],sway);
 assert.ok(full[1].keyforms[1].offsets.some(v=>Math.abs(v)>.01));
 assert.deepEqual(half[1].keyforms,full[1].keyforms.map(f=>({...f,offsets:f.offsets.map(v=>v*.5)})));
 assert.deepEqual({source,part},snapshot);
 assert.throws(()=>bakeAccessoryAttachment(source,part,["ParamAngleY"],1,true),/compatible/);
 assert.throws(()=>bakeAccessoryAttachment(source,part,["ParamAngleX"],1.1,true),/Invalid/);
});

test("motion weight brush keeps neutral and locked roots; mirrored point must be unique",async()=>{
 const {motionBrushWeights,mirroredBrushPoint,partialKeyforms}=await import("./rig-quality.mjs");
 const points=[-.5,.5,.5,.5,-.5,0,.5,0,-.5,-.5,.5,-.5];
 const a=motionBrushWeights(points,2,.6,true),b=motionBrushWeights(points,3,.6,true);
 assert.equal(mirroredBrushPoint(points,2,points),3);
 assert.equal(mirroredBrushPoint(points,2,[...points,.5,0]),null);
 assert.equal(mirroredBrushPoint(points,2,[0,0]),null);
 assert.equal(a[0],0);assert.equal(a[2],1);assert.equal(b[3],1);assert.equal(a[3],0);
 assert.ok(a[4]>0&&a[4]<1);
 const warp={parameter:"k",keyforms:[{value:0,offsets:points.map(()=>.01)},{value:1,offsets:points.map(()=>.03)}]};
 const changed=partialKeyforms(warp,{k:0},"strength",.5,a);
 assert.deepEqual(changed.keyforms[0],warp.keyforms[0]);
 assert.equal(changed.keyforms[1].offsets[0],.03);
 assert.ok(Math.abs(changed.keyforms[1].offsets[4]-.02)<1e-12);
 assert.equal(changed.keyforms[1].offsets[6],.03);
 assert.throws(()=>motionBrushWeights(points,2,.001));
 assert.throws(()=>partialKeyforms(warp,{k:0},"strength",.5,[1]));
});

test("bounded surface transfer interpolates authored motion and seam weights preserve unselected points",async()=>{
 const {transferPartMotion}=await import("./rig-quality.mjs");
 const mesh={vertices:[-.5,-.5,.5,-.5,0,.5],indices:[0,1,2]};
 const source={id:"source",width:20,height:20,transform:{x:0,y:0},mesh,warps:[{parameter:"p",keyforms:[{value:-1,offsets:[-.01,0,-.02,0,-.03,0]},{value:0,offsets:[0,0,0,0,0,0]},{value:1,offsets:[.01,0,.02,0,.03,0]}]}]};
 const target={id:"target",width:20,height:20,transform:{x:0,y:0},mesh:{vertices:[...mesh.vertices,0,-.1],indices:[0,1,3,1,2,3,2,0,3]}};
 const before=structuredClone({source,target});
 const surface=transferPartMotion(source,target,"p",0,"surface",[],1,false);
 assert.ok(Math.abs(surface[0].keyforms[2].offsets[6]-.021)<1e-12);
 assert.deepEqual(surface[0].keyforms[1].offsets,new Array(8).fill(0));
 const seam=transferPartMotion(source,target,"p",0,"seam",[{source:1,target:1,weight:.5}],1,false);
 assert.deepEqual(seam[0].keyforms[2].offsets,[0,0,.01,0,0,0,0,0]);
 assert.deepEqual({source,target},before);
 assert.throws(()=>transferPartMotion(source,{...target,transform:{x:1,y:0}},"p",0,"seam",[{source:1,target:1,weight:1}],1,false));
 assert.throws(()=>transferPartMotion(source,{...target,warps:seam},"p",0,"surface",[],1,false));
 assert.throws(()=>transferPartMotion(source,{...target,mesh:{...target.mesh,vertices:[...mesh.vertices,2,2]}},"p",0,"surface",[],1,false));
});

test("seam suggestion selects unique matching boundaries, not interior or separated vertices",async()=>{
 const {suggestSeamLinks}=await import("./rig-quality.mjs");
 const a={id:"a",width:20,height:20,transform:{x:0,y:0},mesh:{vertices:[-.5,-.5,.5,-.5,0,.5],indices:[0,1,2]}};
 const b={...structuredClone(a),id:"b",mesh:{vertices:[...a.mesh.vertices,0,0],indices:[0,1,3,1,2,3,2,0,3]}};
 assert.deepEqual(suggestSeamLinks(a,b),[0,1,2].map(i=>({source:i,target:i,weight:1})));
 assert.throws(()=>suggestSeamLinks(a,{...b,transform:{x:100,y:0}}));
 assert.throws(()=>suggestSeamLinks(a,{...b,deformer:"other"}));
 assert.throws(()=>suggestSeamLinks(a,{...b,mesh:{...b.mesh,indices:[0,1,3,0,1,2]}}));
});
test("connected weight brush preserves disconnected islands and root lock",async()=>{
 const {connectedMotionBrushWeights,motionBrushWeights}=await import("./rig-quality.mjs");
 const mesh={vertices:[0,0,.1,0,0,.1,.01,.01,.11,.01,.01,.11],indices:[0,1,2,3,4,5]};
 const w=connectedMotionBrushWeights(mesh,0,.3);
 assert.equal(w[0],1);assert.ok(w[1]>0&&w[2]>0);assert.deepEqual(w.slice(3),[0,0,0]);
 assert.ok(motionBrushWeights(mesh.vertices,0,.3)[3]>0);
 const root={vertices:[0,.4,.1,.5,0,.5],indices:[0,1,2]};
 assert.deepEqual(connectedMotionBrushWeights(root,0,.3,true),[1,0,0]);
 assert.throws(()=>connectedMotionBrushWeights({...mesh,indices:[0,1,8]},0,.3));
});

test("attachment repairs a moderately excessive differential without modifying rest or source",()=>{
 const mesh={vertices:[-.5,.5,.5,.5,-.5,-.5,.5,-.5],indices:[2,3,0,0,3,1]};
 const source={id:"face",deformer:"headDeformer",width:100,height:100,transform:{x:0,y:0},mesh,warps:[{parameter:"x",keyforms:[{value:0,offsets:Array(8).fill(0)},{value:30,offsets:[-.6,0,.6,0,-.6,0,.6,0]}]}]};
 const part={id:"extra_head_ribbon",deformer:"headDeformer",width:20,height:40,transform:{x:0,y:0},mesh};
 const before=structuredClone({source,part});
 const o=attachmentWarps(source,part,["x"],true)[0].keyforms;
 assert.ok(o[0].offsets.every(v=>v===0));
 assert.ok(Math.abs(o[1].offsets[0]+.3)<1e-9);
 assert.ok(Math.abs(o[1].offsets[2]-.3)<1e-9);
 assert.ok(o[1].offsets.slice(4).every(v=>Math.abs(v)<1e-9));
 assert.deepEqual({source,part},before);
});

test("agent preview allocates bounded cases to declared arm and hand channels",async()=>{
 const {agentModelReviewPlan}=await import("./rig-quality.mjs");
 const ids=["ParamAngleX","ParamAngleY","ParamEyeLOpen","ParamEyeROpen","ParamMouthOpenY","ParamMouthForm","ParamBodyAngleX","ParamBodyAngleZ","ParamArmL","ParamElbowL","ParamWristL","ParamArmR","SbrWrist_R"];
 const plan=agentModelReviewPlan({parts:[],parameters:ids.map(id=>({id,min:-1,max:1,default:0}))});
 assert.ok(plan.cases.length<=12);
 assert.deepEqual(plan.cases[0],{name:"neutral",pose:{}});
 assert.deepEqual(plan.cases.find(c=>c.name==="limb_l").pose,{ParamArmL:1,ParamElbowL:1,ParamWristL:1});
 assert.deepEqual(plan.cases.find(c=>c.name==="limb_r").pose,{ParamArmR:1,SbrWrist_R:1});
 assert.ok(plan.channels.find(c=>c.name==="limb_l").declared.includes("ParamWristL"));
});

test("explicit finger templates support independent digits and consecutive segments",async()=>{
 const {fingerRigGroups,articulatedLimbRole}=await import("./rig-quality.mjs");
 const a="extra_body_finger_index_",b="extra_body_finger_middle_";
 assert.deepEqual(fingerRigGroups([a+"2_L",b+"R",a+"1_L","extra_body_hand_L"]),[
  {side:"L",digit:"index",roles:[a+"1_L",a+"2_L"]},{side:"R",digit:"middle",roles:[b+"R"]}
 ]);
 assert.ok(articulatedLimbRole(a+"1_L"));
 assert.throws(()=>fingerRigGroups([a+"2_L"]),/consecutive/);
 assert.throws(()=>fingerRigGroups([a+"L",a+"1_L"]),/consecutive/);
 assert.throws(()=>fingerRigGroups([a+"1_L",a+"1_L"]),/Duplicate/);
 assert.throws(()=>fingerRigGroups(["extra_body_finger_unknown_L"]),/Invalid/);
});
test("finger pivots require painted contact, not only overlapping boxes",async()=>{
 const {fingerJointPivots,sourceSeamProfile}=await import("./rig-quality.mjs");
 const w=32,h=32,rgba=image(w,h,()=>255);
 const boxes=[{x:0,y:8,width:12,height:8},{x:0,y:1,width:6,height:8},{x:0,y:-6,width:6,height:8}];
 const profiles=[sourceSeamProfile(rgba,w,h,{x:10,y:4,w:12,h:8}),sourceSeamProfile(rgba,w,h,{x:13,y:11,w:6,h:8}),sourceSeamProfile(rgba,w,h,{x:13,y:18,w:6,h:8})];
 assert.deepEqual(fingerJointPivots(boxes,profiles,w),[{x:0,y:4.5},{x:0,y:-2.5}]);
 assert.throws(()=>fingerJointPivots(boxes,[profiles[0],undefined,profiles[2]],w),/contact/);
 const empty={...profiles[1],top:new Uint8Array(6)};
 assert.throws(()=>fingerJointPivots(boxes,[profiles[0],empty,profiles[2]],w),/contact/);
});
test("agent review includes actual digit controls in bounded limb capture",async()=>{
 const {agentModelReviewPlan}=await import("./rig-quality.mjs");
 const ids=["ParamArmL","SbrWrist_L","SbrFinger_index_1_L","SbrFinger_index_2_L","SbrFinger_middle_L"];
 const plan=agentModelReviewPlan({parts:[],parameters:ids.map(id=>({id,min:-12,max:12,default:0}))});
 assert.deepEqual(plan.cases.find(c=>c.name==="limb_l").pose,Object.fromEntries(ids.map(id=>[id,12])));
 assert.ok(plan.cases.length<=12&&plan.channels.find(c=>c.name==="limb_l").declared.includes(ids[2]));
});

test("finger seam checks exclude transparent mesh crop guards",async()=>{
 const {fingerJointPivots,sourceSeamProfile,limbJointPivots}=await import("./rig-quality.mjs");
 const w=32,h=32;
 // Painted overlap = 3 px; crop overlap = 5 px. The padded boxes alone
 // wrongly reject the valid join at the original 35% tolerance.
 const palm=image(w,h,(x,y)=>x>=10&&x<22&&y>=4&&y<20?255:0);
 const digit=image(w,h,(x,y)=>x>=13&&x<17&&y>=17&&y<27?255:0);
 const a={x:9,y:3,w:14,h:18},b={x:12,y:16,w:6,h:12};
 const box=r=>({x:r.x+r.w/2-w/2,y:h/2-r.y-r.h/2,width:r.w,height:r.h});
 const boxes=[box(a),box(b)],profiles=[sourceSeamProfile(palm,w,h,a),sourceSeamProfile(digit,w,h,b)];
 assert.throws(()=>limbJointPivots(boxes),/adjacent/);
 assert.equal(profiles[0].bottomInset,1);assert.equal(profiles[1].topInset,1);
 assert.deepEqual(fingerJointPivots(boxes,profiles,w),[{x:-1,y:-2.5}]);
 const distant={...boxes[1],y:boxes[1].y-15};
 assert.throws(()=>fingerJointPivots([boxes[0],distant],profiles,w),/adjacent/);
});

test("resource audit distinguishes unused declarations from authored motion and reachable physics anchors",async()=>{
 const {rigResourceAudit}=await import("./rig-quality.mjs");
 const model={parts:[{id:"p",deformer:"child",texture:{index:0},bindings:[{parameter:"direct"}],occlusion:{parameter:"occlusion"}}],textures:[{},{}],
  deformers:[{id:"root",bindings:[{parameter:"rootDrive"}]},{id:"child",parent:"root",warp2d:{parameter:"x",parameterY:"y"}},{id:"staged",bindings:[{parameter:"stagedDrive"}]},{id:"anchor",bindings:[{parameter:"anchorDrive"}]}],
  parameters:["direct","occlusion","rootDrive","x","y","stagedDrive","anchorDrive","springInput","springOut","chainOut","expression","motion","loop","unused"].map(id=>({id})),
  physics:[{inputs:[{parameter:"springInput"}],output:{parameter:"springOut"}}],physicsChains:[{anchorDeformer:"anchor",segments:[{output:{parameter:"chainOut"}}]}],
  expressions:[{parameters:[{parameter:"expression"}]}],motions:{a:[{curves:[{parameter:"motion"}]}]},loops:{a:[{curves:[{parameter:"loop"}]}]}};
 const before=structuredClone(model),r=rigResourceAudit(model);
 assert.deepEqual(r.unreferencedParameters,{count:1,items:["unused"]});
 assert.deepEqual(r.unreferencedTextures,{count:1,items:["1"]});
 assert.deepEqual(r.unattachedDeformers,{count:1,items:["staged"]});
 assert.deepEqual(r.parametersWithoutGeometryOrPhysicsInput.items,["stagedDrive","springOut","chainOut","expression","motion","loop","unused"]);
 assert.deepEqual(model,before);
 const many=rigResourceAudit({parts:[],parameters:Array.from({length:40},(_,i)=>({id:"p"+i}))});
 assert.equal(many.unreferencedParameters.count,40);assert.equal(many.unreferencedParameters.items.length,24);
});

test("resource audit counts parameter-keyed painter order as a visible driver",async()=>{
 const {rigResourceAudit}=await import("./rig-quality.mjs");
 const model={parts:[{id:"p",orderTrack:{parameter:"turn",stops:[{value:0,offset:0},{value:1,offset:1}]}}],parameters:[{id:"turn"},{id:"unused"}]};
 const before=structuredClone(model),r=rigResourceAudit(model);
 assert.deepEqual(r.unreferencedParameters.items,["unused"]);
 assert.deepEqual(r.parametersWithoutGeometryOrPhysicsInput.items,["unused"]);
 assert.deepEqual(model,before);
});

test("subdivided boundary seam interpolates only complete unique shared edges",async()=>{
 const {suggestInterpolatedSeamLinks,transferPartMotion}=await import("./rig-quality.mjs");
 const source={id:"a",width:20,height:20,transform:{x:0,y:0},mesh:{vertices:[-.5,-.5,.5,-.5,0,.5],indices:[0,1,2]},warps:[{parameter:"p",keyforms:[{value:-1,offsets:[-.01,0,-.03,0,-.02,0]},{value:0,offsets:[0,0,0,0,0,0]},{value:1,offsets:[.01,0,.03,0,.02,0]}]}]};
 const target={id:"b",width:20,height:20,transform:{x:0,y:0},mesh:{vertices:[-.5,-.5,.5,-.5,0,.5,0,-.5],indices:[0,3,2,3,1,2]}};
 const before=structuredClone({source,target}),links=suggestInterpolatedSeamLinks(source,target);
 assert.equal(links.length,4);
 assert.deepEqual(links.find(l=>l.target===3),{source:0,sourceEnd:1,fraction:.5,target:3,weight:1});
 const warps=transferPartMotion(source,target,"p",0,"seam",links,1,false);
 assert.ok(Math.abs(warps[0].keyforms[2].offsets[6]-.02)<1e-12);
 assert.deepEqual(warps[0].keyforms[1].offsets,new Array(8).fill(0));
 assert.deepEqual({source,target},before);
 assert.throws(()=>transferPartMotion(source,target,"p",0,"seam",[{...links[3],fraction:.7}],1,false),/Unverified/);
 const interior={...target,mesh:{vertices:[-.5,-.5,.5,-.5,0,.5,0,-.49],indices:[0,1,3,1,2,3,2,0,3]}};
 assert.equal(suggestInterpolatedSeamLinks(source,interior).length,3);
 const detached={...target,mesh:{vertices:[-.5,-.5,.5,-.5,0,.5,0,-.5,.05,-.7,-.05,-.7],indices:[0,1,2,3,5,4]}};
 assert.equal(suggestInterpolatedSeamLinks(source,detached).length,3);
 assert.throws(()=>suggestInterpolatedSeamLinks(source,{...target,transform:{x:100,y:0}}));
});

test("explicit garment panels have a bounded root band and slanted stance compensation",async()=>{
 const {garmentSwayRole,isFlexibleAccessory,swayProgress,bodyBalancePlan}=await import("./rig-quality.mjs");
 for(const id of ["extra_body_skirt_hem","extra_body_cape_panel_L","extra_body_coat_tail_R","extra_body_cloth_flap"]){
  assert.ok(garmentSwayRole(id)&&isFlexibleAccessory(id));
  assert.equal(swayProgress(id,.5,.25),0);assert.equal(swayProgress(id,.25,.25),0);assert.equal(swayProgress(id,-.5,.25),1);
 }
 for(const id of ["extra_body_shirt","extra_body_sleeve_L","extra_body_skin","extra_head_cape_panel","extra_body_skirt_panel_1"])assert.equal(garmentSwayRole(id),false);
 const legs=[{hip:{x:-10,y:0},ankle:{x:-45,y:-40}},{hip:{x:10,y:0},ankle:{x:70,y:-30}}];
 const plan=bodyBalancePlan(100,legs);
 for(let i=0;i<legs.length;i++)for(const v of [-1,1]){
  const dx=legs[i].ankle.x-legs[i].hip.x,dy=legs[i].ankle.y-legs[i].hip.y,a=-v*plan.angles[i]*Math.PI/180;
  const drift=v*plan.shift+dx*Math.cos(a)-dy*Math.sin(a)-dx;
  assert.ok(Math.abs(drift)<=plan.shift*.05+1e-9);
 }
});

test("whole hand fold review samples combined explicit digits with wrist and ancestors without Cartesian explosion",async()=>{
 const {handGripReviewPoses}=await import("./rig-quality.mjs");
 const ids=["SbrFinger_index_1_L","SbrFinger_index_2_L","SbrFinger_middle_L","SbrWrist_L","ParamWristL","ParamArmL","ParamElbowL","ParamBodyAngleZ","SbrFinger_thumb_R"];
 const model={parameters:ids.map(id=>({id,min:-1,default:0,max:1}))};
 const poses=handGripReviewPoses(model);
 assert.equal(poses.length,24);
 assert.ok(poses.some(p=>p.SbrFinger_index_1_L===1&&p.SbrFinger_index_2_L===1&&p.SbrFinger_middle_L===1&&p.SbrWrist_L===-1&&p.ParamArmL===1&&p.ParamElbowL===1&&p.ParamBodyAngleZ===1));
 assert.ok(poses.every(p=>!("ParamWristL" in p)&&!(("SbrFinger_thumb_R" in p)&&("SbrFinger_middle_L" in p))));
 assert.deepEqual(handGripReviewPoses({parameters:[]}),[]);
});


test("effective review pose preserves clamped values and removes only equivalent overrides",async()=>{
 const {effectiveReviewPose}=await import("./rig-quality.mjs");
 const parameters=new Map([["a",{min:-1,max:1,default:0}],["b",{min:0,max:1,default:2}],["c",{min:0,max:0,default:0}]]);
 assert.deepEqual(effectiveReviewPose(parameters,{a:0,b:1,c:99,unknown:1}),{});
 assert.deepEqual(effectiveReviewPose(parameters,{a:4,b:-2}),{a:1,b:0});
 assert.deepEqual(effectiveReviewPose(parameters,{a:NaN}),{});
});
test("intermediate facial poses cover asymmetric gaze, partial winks and mouth form",async()=>{
 const {facialInteractionPoses}=await import("./rig-quality.mjs");
 const ids={x:"x",y:"y",gazeX:"gx",gazeY:"gy",leftOpen:"lo",rightOpen:"ro",leftSmile:"ls",rightSmile:"rs",mouthOpen:"mo",mouthForm:"mf"};
 const parameters=[...["x","y"].map(id=>({id,min:-30,max:30,default:0})),...["gx","gy","mf"].map(id=>({id,min:-1,max:1,default:0})),...["lo","ro"].map(id=>({id,min:0,max:1,default:1})),...["ls","rs","mo"].map(id=>({id,min:0,max:1,default:0}))];
 const model={parameters},before=JSON.stringify(model),poses=facialInteractionPoses(model,ids);
 assert.equal(poses.length,40);
 assert.ok(poses.some(p=>p.x===-15&&p.y===15&&p.gx===1&&p.gy===-1));
 const near=poses.filter(p=>[.02,.05].includes(p.lo)||[.02,.05].includes(p.ro));
 assert.equal(near.length,8);
 for(const p of near){
  assert.equal(Object.hasOwn(p,"lo")!==Object.hasOwn(p,"ro"),true);
  assert.equal(p.gx,p.x<0?1:-1);assert.equal(p.gy,p.y<0?1:-1);
  assert.equal(p.mo,.5);assert.equal(p.mf,p.x<0?-1:1);
  assert.equal(p.ls??p.rs,1);
 }
 assert.equal(facialInteractionPoses({parameters:parameters.map(p=>p.id==="lo"?{...p,default:.8}:p)},ids).length,36);
 assert.ok(poses.some(p=>p.x===15&&p.y===-15&&p.lo===.5&&p.ls===1&&p.gx===-1&&!Object.hasOwn(p,"ro")));
 assert.ok(poses.some(p=>p.mo===.5&&p.mf===-1));
 assert.equal(JSON.stringify(model),before);
 assert.deepEqual(facialInteractionPoses({parameters:parameters.slice(0,2)},ids),[]);
});
test("seam correction cannot clamp an anchor outside observed solid contact",async()=>{
 const {sourceSeamProfile,sourceSeamCenter}=await import("./rig-quality.mjs");
 const w=40,h=16,box={x:0,y:0,w,h};
 const edge=sourceSeamProfile(image(w,h,(x)=>x>=32?255:0),w,h,box);
 assert.equal(sourceSeamCenter(edge,edge),null);
 const supported=sourceSeamProfile(image(w,h,(x)=>x>=24?255:0),w,h,box);
 assert.equal(sourceSeamCenter(supported,supported),30);
});


test("accessory contact uses visible attachment bands, keeps ambiguous legacy choice",async()=>{
 const {accessoryRootSamples,accessoryContact,sourceAlphaFootprint}=await import("./rig-quality.mjs");
 const w=32,h=32,paint=new Uint8Array(w*h*4),back=new Uint8Array(paint.length),front=new Uint8Array(paint.length);
 for(let y=0;y<h;y++)for(let x=8;x<24;x++){
  paint[(y*w+x)*4+3]=255;
  if(y<4)back[(y*w+x)*4+3]=255;
  if(y<4)front[(y*w+x)*4+3]=20; // translucent fringe is not a reliable anchor
 }
 const box={x:0,y:0,w,h},bands=accessoryRootSamples(paint,w,h,box,"extra_head_ribbon");
 const a=sourceAlphaFootprint(back,w,h,128),b=sourceAlphaFootprint(front,w,h,128);
 assert.equal(b.count,0);
 assert.deepEqual(accessoryContact(bands,[["hair_front",b],["hair_back",a]]),{role:"hair_back",root:.125});
 assert.deepEqual(accessoryContact(bands,[["hair_front",a],["hair_back",a]]),{role:"hair_front",root:.125});
 assert.equal(accessoryContact(bands,[["face",b]]),undefined);
 // Body panels are now deliberately measured against body alpha, not
 // head/hair contact. Keep the unsupported-role rejection and prove
 // that the previously excluded explicit panel is actually sampled.
 const skirt=accessoryRootSamples(paint,w,h,box,"extra_body_skirt_panel");
 assert.equal(skirt.length,8);
 assert.deepEqual(skirt,bands,"Downward garment roots use the same source-space samples");
 assert.deepEqual(accessoryContact(skirt,[["body",a]],6),{role:"body",root:.125});
 assert.deepEqual(accessoryRootSamples(paint,w,h,box,"extra_body_shirt"),[]);
 assert.deepEqual(accessoryRootSamples(paint,w,h,box,"extra_body_sleeve_L"),[]);
 const tail=accessoryRootSamples(paint,w,h,box,"extra_body_tail_down");
 assert.deepEqual(tail,bands);
 assert.deepEqual(accessoryContact(tail,[["body",a]],6),{role:"body",root:.125});
 assert.deepEqual(accessoryRootSamples(paint,w,h,box,"extra_body_tail_up"),[]);
 const ear=accessoryRootSamples(paint,w,h,box,"extra_ear_fox_ear_L");
 assert.ok(ear[0].every(i=>Math.floor(i/w)>=h-2));
 assert.equal(accessoryContact(ear,[["face",a]]),undefined);
 const full=sourceAlphaFootprint(paint,w,h,128);
 assert.deepEqual(accessoryContact(bands,[["face",full]]),{role:"face",root:0});
});

test("hair empty-margin pruning keeps original topology and low-alpha edge coverage",async()=>{
 const {hairEmptyMarginPlan}=await import("./rig-quality.mjs");
 const w=24,h=48,rect={x:2,y:3,w,h},aw=32,ah=56;
 // Four horizontal strips, identical to the original mesh at retained vertices.
 const vertices=[],uvs=[],indices=[];
 for(let j=0;j<=4;j++)for(const i of [0,1]){
  vertices.push(i-.5,.5-j/4);uvs.push((rect.x+.5+i*(w-1))/aw,(rect.y+.5+j/4*(h-1))/ah);
 }
 for(let j=0;j<4;j++){const a=j*2;indices.push(a,a+2,a+1,a+1,a+2,a+3);}
 const mesh={vertices,uvs,indices};
 const rgba=image(w,h,(x,y)=>y<8?255:y===14&&x===6?1:0);
 const plan=hairEmptyMarginPlan(mesh,rgba,rect,aw,ah);
 assert.deepEqual(plan.vertices,[0,1,2,3,4,5]);
 assert.deepEqual(plan.indices,indices.slice(0,12));
 assert.equal(plan.removedTriangles,4);assert.equal(plan.removedVertices,4);
 const full=hairEmptyMarginPlan(mesh,image(w,h,()=>255),rect,aw,ah);
 assert.equal(full.removedTriangles,0);assert.equal(full.removedVertices,0);
 assert.throws(()=>hairEmptyMarginPlan(mesh,image(w,h,()=>0),rect,aw,ah),/empty/);
 assert.throws(()=>hairEmptyMarginPlan({...mesh,uvs:uvs.map(()=>0)},rgba,rect,aw,ah),/UV/);
});

test("body attachment samples extend garment lock only for sustained source contact",async()=>{
 const {accessoryRootSamples,accessoryContact,sourceAlphaFootprint,bodyContactRole,swayProgress}=await import("./rig-quality.mjs");
 const w=32,h=64,box={x:0,y:0,w,h};
 const paint=new Uint8Array(w*h*4);for(let i=3;i<paint.length;i+=4)paint[i]=255;
 const parent=(rows)=>{const p=new Uint8Array(w*h*4);for(let y=0;y<rows;y++)for(let x=0;x<w;x++)p[(y*w+x)*4+3]=255;return sourceAlphaFootprint(p,w,h,128);};
 for(const role of ["extra_body_skirt_hem","extra_body_thigh_L","extra_body_tail_down","extra_body_tail_down_R"]){
  assert.equal(bodyContactRole(role),true);
  const bands=accessoryRootSamples(paint,w,h,box,role);
  assert.equal(bands.length,8);
  const measured=accessoryContact(bands,[["body",parent(24)]],6);
  assert.deepEqual(measured,{role:"body",root:.375});
  assert.equal(accessoryContact(bands,[["body",parent(64)]],6)?.root,0,"No observed release must not imply an extended lock");
  assert.equal(accessoryContact(bands,[["body",parent(0)]],6),undefined);
 }
 assert.equal(bodyContactRole("extra_body_shirt"),false);
 assert.deepEqual(accessoryRootSamples(paint,w,h,box,"extra_body_shirt"),[]);
 assert.equal(swayProgress("extra_body_skirt_hem",.125,.375),0);
 assert.equal(swayProgress("extra_body_skirt_hem",-.5,.375),1);
 assert.equal(swayProgress("extra_body_tail_down",.125,.375),0);
 assert.equal(swayProgress("extra_body_tail_down",-.5,.375),1);
});

test("local fold repair changes only the selected triangle and channel around authored neutral",async()=>{
 const {localFoldRepairCandidate}=await import("./rig-quality.mjs");
 const mesh={vertices:[0,0,1,0,0,1,1,1],uvs:[0,0,1,0,0,1,1,1],indices:[0,1,2,1,3,2]};
 const neutral=[.1,0,.1,0,.1,0,.1,0],extreme=[.1,0,-1.9,0,.1,0,.4,.2];
 const warp={parameter:"p",keyforms:[{value:0,offsets:neutral},{value:1,offsets:extreme}]};
 const other={parameter:"q",keyforms:[{value:0,offsets:Array(8).fill(0)},{value:1,offsets:Array(8).fill(.01)}]};
 const part={id:"a",mesh,warps:[warp,other]},peer={id:"b",mesh,warps:[other]};
 const model={parts:[part,peer],parameters:[{id:"p",default:0},{id:"q",default:0}]},snapshot=structuredClone(model);
 const {candidate,vertices,warps}=localFoldRepairCandidate(model,"a","p",0,.25);
 assert.deepEqual(vertices,[0,1,2]);
 assert.deepEqual(warps[0].keyforms[0].offsets,neutral);
 assert.ok(Math.abs(warps[0].keyforms[1].offsets[2]+.4)<1e-12);
 assert.deepEqual(warps[0].keyforms[1].offsets.slice(6),extreme.slice(6));
 assert.equal(warps[1],other);assert.equal(candidate.parts[0].mesh,mesh);assert.equal(candidate.parts[1],peer);
 assert.deepEqual(model,snapshot);
 assert.throws(()=>localFoldRepairCandidate(model,"a","p",99,.5),/triangle/);
 assert.throws(()=>localFoldRepairCandidate({...model,parts:[part,{...peer,clip:{masks:["a"]}}]},"a","p",0,.5),/independent/);
 assert.throws(()=>localFoldRepairCandidate(model,"a","p",0,0),/Invalid/);
});

test("local fold repair supports explicit 2D neutral and only one edge-connected ring",async()=>{
 const {localFoldRepairCandidate}=await import("./rig-quality.mjs");
 const mesh={vertices:[0,0,1,0,0,1,1,1,-1,0,-1,1,3,0,4,0,3,1],indices:[0,1,2,1,3,2,0,4,5,6,7,8]};
 const neutral=mesh.vertices.map(()=>.1),extreme=neutral.map((v,i)=>i%2?v:v+1);
 const grid={parameter:"x",parameterY:"y",valuesX:[-1,0],valuesY:[0,1],keyforms2d:[{offsets:extreme},{offsets:neutral},{offsets:extreme},{offsets:extreme}]};
 const other={parameter:"z",keyforms:[{value:0,offsets:neutral}]};
 const part={id:"a",mesh,warps:[other],warp2d:grid},model={parts:[part],parameters:[{id:"x",default:0},{id:"y",default:0},{id:"z",default:0}]};
 const snapshot=structuredClone(model),r=localFoldRepairCandidate(model,"a","x",0,.5,"y",true);
 assert.deepEqual(r.vertices,[0,1,2,3]);
 assert.equal(r.warps,part.warps);
 assert.deepEqual(r.warp2d.keyforms2d[1].offsets,neutral);
 const result=r.warp2d.keyforms2d[0].offsets;
 assert.ok(Math.abs(result[0]-.6)<1e-10);
 assert.ok(Math.abs(result[6]-.85)<1e-10);
 assert.deepEqual(result.slice(8),extreme.slice(8));
 assert.deepEqual(model,snapshot);
 assert.throws(()=>localFoldRepairCandidate(model,"a","y",0,.5,"x"),/2D channel/);
 assert.throws(()=>localFoldRepairCandidate(model,"a","x",0,.5),/1D channel/);
 const detached={...model,parts:[{...part,mesh:{...mesh,indices:[0,1,2,0,4,5,6,7,8]}}]};
 assert.throws(()=>localFoldRepairCandidate(detached,"a","x",0,.5,"y",true),/adjacent repair region/);
});

test("eye group repair permits measured consumer motion without changing mask, blink or other eye",async()=>{
 const {eyeRepairGroup,localFoldRepairCandidate}=await import("./rig-quality.mjs");
 const mesh={vertices:[0,0,1,0,0,1],uvs:[0,0,1,0,0,1],indices:[0,1,2]},neutral=Array(6).fill(0);
 const warp=parameter=>({parameter,keyforms:[{value:0,offsets:neutral},{value:1,offsets:[0,0,-2,0,0,0]}]});
 const white={id:"eye_L",mesh,warps:[warp("ParamEyeLOpen")]};
 const iris={id:"iris_L",mesh,clip:{masks:["eye_L"]},warps:[warp("ParamEyeBallX")]};
 const lash={id:"lash_lower_L",mesh,warps:[warp("ParamEyeLOpen"),warp("ParamEyeBallX")]};
 const other={id:"iris_R",mesh,clip:{masks:["eye_R"]},warps:[warp("ParamEyeBallX")]};
 const model={parts:[white,iris,lash,other],parameters:["ParamEyeLOpen","ParamEyeBallX"].map(id=>({id,default:0}))};
 const snapshot=structuredClone(model);
 assert.deepEqual(eyeRepairGroup(model,"L"),{mask:"eye_L",parts:["iris_L","lash_lower_L"]});
 const a=localFoldRepairCandidate(model,"iris_L","ParamEyeBallX",0,.25,undefined,false,"L");
 const b=localFoldRepairCandidate(a.candidate,"lash_lower_L","ParamEyeBallX",0,.25,undefined,false,"L");
 assert.equal(b.candidate.parts[0],white);assert.equal(b.candidate.parts[3],other);
 assert.equal(b.candidate.parts[1].clip,iris.clip);assert.equal(b.candidate.parts[2].warps[0],lash.warps[0]);
 assert.equal(b.candidate.parts[1].warps[0].keyforms[1].offsets[2],-.5);
 assert.deepEqual(model,snapshot);
 assert.throws(()=>localFoldRepairCandidate(model,"eye_L","ParamEyeLOpen",0,.5,undefined,false,"L"),/preserves/);
 assert.throws(()=>localFoldRepairCandidate(model,"lash_lower_L","ParamEyeLOpen",0,.5,undefined,false,"L"),/preserves/);
 assert.throws(()=>localFoldRepairCandidate(model,"iris_R","ParamEyeBallX",0,.5,undefined,false,"L"),/preserves/);
 assert.throws(()=>eyeRepairGroup({...model,parts:[...model.parts,{id:"foreign",mesh,clip:{masks:["eye_L"]}}]},"L"),/dependencies/);
 assert.throws(()=>eyeRepairGroup({...model,parts:[white,{...iris,clip:{masks:["eye_L","eye_R"]}},lash,other]},"L"),/dependencies/);
});

test("measured accessory contact uses a painted off-centre row, not transparent crop centre",async()=>{
 const {accessoryRootSamples,accessoryContact,accessoryContactAnchor,sourceAlphaFootprint}=await import("./rig-quality.mjs");
 const w=40,h=40,bbox={x:0,y:0,w,h},child=new Uint8Array(w*h*4),parent=new Uint8Array(child.length);
 // Art is displaced to the right of the crop centre, with a two-band
 // solid contact followed by free hanging art.
 for(let y=0;y<h;y++)for(let x=25;x<35;x++){
  child[(y*w+x)*4+3]=255;if(y<5)parent[(y*w+x)*4+3]=255;
 }
 const bands=accessoryRootSamples(child,w,h,bbox,"extra_head_ribbon"),mask=sourceAlphaFootprint(parent,w,h,128);
 const contact=accessoryContact(bands,[["face",mask]]);assert.deepEqual(contact,{role:"face",root:.125});
 const p=accessoryContactAnchor(bands,mask,bbox,contact.root);
 assert.ok(p.x>=25&&p.x<35&&p.y>0&&p.y<5);
 assert.equal(p.minX,25.5);assert.equal(p.maxX,34.5);
 assert.equal(accessoryContactAnchor(bands,mask,bbox,0),undefined);
 const split=parent.slice();for(let y=0;y<5;y++)split[(y*w+29)*4+3]=0;
 assert.equal(accessoryContactAnchor(bands,sourceAlphaFootprint(split,w,h,128),bbox,contact.root),undefined);
 const mesh={vertices:[-.5,.5,.5,.5,-.5,-.5,.5,-.5],indices:[2,3,0,0,3,1]};
 const source={id:"face",deformer:"headDeformer",width:100,height:100,transform:{x:0,y:0},mesh,warps:[{parameter:"x",keyforms:[{value:0,offsets:Array(8).fill(0)},{value:30,offsets:[-.05,0,.05,0,-.05,0,.05,0]}]}]};
 const part={id:"extra_head_ribbon",deformer:"headDeformer",width:40,height:40,transform:{x:0,y:0},mesh};
 const measured={x:p.x-w/2,y:h/2-p.y,minX:p.minX-w/2,maxX:p.maxX-w/2,root:contact.root};
 const before=JSON.stringify([source,part]);
 const frames=attachmentWarps(source,part,["x"],true,measured)[0].keyforms;
 assert.ok(frames[0].offsets.every(v=>v===0));
 const offsets=frames[1].offsets;
 assert.ok(Math.abs(offsets[0]*40-measured.minX*.1)<1e-8);
 assert.ok(Math.abs(offsets[2]*40-measured.maxX*.1)<1e-8);
 assert.ok(Math.abs(offsets[4]*40-measured.x*.1)<1e-8);
 assert.ok(Math.abs(offsets[6]*40-measured.x*.1)<1e-8);
 assert.deepEqual(attachmentWarps(source,part,["x"],true,{...measured,y:100}),attachmentWarps(source,part,["x"],true));
 assert.equal(JSON.stringify([source,part]),before);
});

test("shared mask groups distinguish nested coverage and keyed occlusion semantics",()=>{
 const clip={masks:["a","b"]};
 const occ={by:["a"],parameter:"turn",stops:[{value:0,amount:0},{value:1,amount:1}]};
 const parts=[
 {id:"flat",order:0,clip},{id:"flat2",order:1,clip:{masks:["b","a"]}},
 {id:"nested",order:2,clip:{...clip,nested:true}},
 {id:"nested2",order:3,clip:{masks:["b","a"],nested:true}},
 {id:"occ",order:4,occlusion:occ},{id:"occ2",order:5,occlusion:structuredClone(occ)},
 {id:"differentDriver",order:6,occlusion:{...occ,parameter:"tilt"}},
 {id:"differentAmount",order:7,occlusion:{...occ,stops:[{value:0,amount:0},{value:1,amount:.5}]}},
 {id:"source",order:8}
 ];
 const m={parts},before=structuredClone(m);
 assert.deepEqual(sharedMaskGroup(m,"flat"),["flat","flat2"]);
 assert.deepEqual(sharedMaskGroup(m,"nested"),["nested","nested2"]);
 assert.deepEqual(sharedMaskGroup(m,"occ"),["occ","occ2"]);
 assert.deepEqual(sharedMaskGroup(m,"differentDriver"),["differentDriver"]);
 assert.deepEqual(sharedMaskGroup(m,"differentAmount"),["differentAmount"]);
 assert.deepEqual(sharedMaskGroup(m,"source"),["source"]);
 assert.deepEqual(m,before);
});
test("partial seam transfer merges unequal authored stops without modifying untouched vertices",async()=>{
 const {transferPartMotion}=await import("./rig-quality.mjs");
 const mesh={vertices:[-.5,-.5,.5,-.5,0,.5],indices:[0,1,2]};
 const part=(id,frames)=>({id,width:20,height:20,transform:{x:0,y:0},mesh:structuredClone(mesh),warps:[{parameter:"p",keyforms:frames.map(([value,offset])=>({value,offsets:[offset,0,offset,0,offset,0]}))}]});
 const source=part("source",[[-1,-.02],[0,0],[.5,.01],[1,.02]]);
 const target=part("target",[[-1,-.01],[-.5,-.005],[0,0],[1,.01]]);
 const old=structuredClone({source,target});
 const unrelated={parameter:"other",keyforms:[{value:-1,offsets:Array(6).fill(0)},{value:0,offsets:Array(6).fill(0)},{value:1,offsets:Array(6).fill(0)}]};
 target.warps.push(unrelated);
 const before=structuredClone({source,target});
 const next=transferPartMotion(source,target,"p",0,"seam",[{source:0,target:0,weight:.5}],1,true);
 assert.deepEqual(next[0].keyforms.map(f=>f.value),[-1,-.5,0,.5,1]);
 for(const f of next[0].keyforms){
  assert.ok(Math.abs(f.offsets[0]-.015*f.value)<1e-12);
  assert.ok(Math.abs(f.offsets[2]-.01*f.value)<1e-12);
  assert.ok(Math.abs(f.offsets[4]-.01*f.value)<1e-12);
 }
 assert.deepEqual(next[0].keyforms[2].offsets,Array(6).fill(0));
 assert.deepEqual(next[1],unrelated);
 assert.deepEqual({source,target},before);
 assert.deepEqual(target.warps[0],old.target.warps[0]);
 assert.throws(()=>transferPartMotion(source,target,"p",0,"seam",[{source:0,target:0,weight:1}],1,false));
});

test("nested same-eye repair preserves clipping links, blink and unrelated art",async()=>{
 const {eyeRepairGroup,localFoldRepairCandidate}=await import("./rig-quality.mjs");
 const mesh={vertices:[0,0,1,0,0,1],indices:[0,1,2]};
 const warp=parameter=>({parameter,keyforms:[{value:0,offsets:Array(6).fill(0)},{value:1,offsets:[0,0,-2,0,0,0]}]});
 const white={id:"eye_L",mesh,warps:[warp("ParamEyeLOpen")]};
 const iris={id:"iris_L",mesh,clip:{masks:["eye_L"]},warps:[warp("ParamEyeBallX")]};
 const pupil={id:"pupil_L",mesh,clip:{masks:["iris_L"],nested:true},warps:[warp("ParamEyeBallX"),warp("ParamEyeLOpen")]};
 const highlight={id:"highlight_L",mesh,clip:{masks:["iris_L"],nested:true},warps:[warp("ParamEyeBallX")]};
 const right={id:"iris_R",mesh,clip:{masks:["eye_R"]},warps:[warp("ParamEyeBallX")]};
 const model={parts:[white,iris,pupil,highlight,right],parameters:["ParamEyeLOpen","ParamEyeBallX"].map(id=>({id,default:0}))};
 const before=structuredClone(model);
 assert.deepEqual(eyeRepairGroup(model,"L"),{mask:"eye_L",parts:["iris_L","pupil_L","highlight_L"]});
 const r=localFoldRepairCandidate(model,"pupil_L","ParamEyeBallX",0,.5,undefined,false,"L");
 assert.equal(r.candidate.parts[2].clip,pupil.clip);
 assert.equal(r.candidate.parts[2].warps[1],pupil.warps[1]);
 assert.equal(r.candidate.parts[2].warps[0].keyforms[1].offsets[2],-1);
 assert.equal(r.candidate.parts[0],white);assert.equal(r.candidate.parts[1],iris);
 assert.equal(r.candidate.parts[3],highlight);assert.equal(r.candidate.parts[4],right);
 assert.deepEqual(model,before);
 assert.throws(()=>eyeRepairGroup({...model,parts:[...model.parts,{id:"foreign",mesh,clip:{masks:["iris_L"],nested:true}}]},"L"),/dependencies/);
 assert.throws(()=>eyeRepairGroup({...model,parts:[white,iris,{...pupil,clip:{masks:["iris_L"]}},highlight,right]},"L"),/dependencies/);
 assert.throws(()=>eyeRepairGroup({...model,parts:[...model.parts,{id:"foreign",mesh,clip:{masks:["pupil_L"],nested:true}}]},"L"),/dependencies/);
});
test("interaction poses combine edited 1D and 2D channels only with real landing dependencies",async()=>{
 const {motionInteractionPoses}=await import("./rig-quality.mjs");
 const part={id:"a",deformer:"head",warps:[{parameter:"x"}],warp2d:{parameter:"x",parameterY:"y"}};
 const model={parameters:["x","y","body","locked","unrelated"].map(id=>({id,min:id==="locked"?0:-1,max:id==="locked"?0:1,default:0})),parts:[part],deformers:[{id:"head",bindings:[{parameter:"body"},{parameter:"locked"}]}]};
 const before=structuredClone(model);
 const one=motionInteractionPoses(model,part,["x"]),two=motionInteractionPoses(model,part,["x","y"]);
 assert.equal(one.length,8);assert.equal(two.length,8);
 assert.ok(one.some(p=>p.x===1&&p.body===-1));
 assert.ok(two.some(p=>p.x===-1&&p.y===1&&p.body===-1));
 assert.ok(two.every(p=>Object.keys(p).length===3&&!Object.hasOwn(p,"unrelated")&&!Object.hasOwn(p,"locked")));
 assert.throws(()=>motionInteractionPoses(model,part,["unrelated"]));
 assert.deepEqual(model,before);
});

test("2D motion transfer shares seam mapping, retains unequal lattice stops and unrelated channels",async()=>{
 const {transferPartGridMotion}=await import("./rig-quality.mjs");
 const mesh={vertices:[-.5,-.5,.5,-.5,0,.5],indices:[0,1,2]};
 const lattice=(xs,ys,f)=>({parameter:"x",parameterY:"y",valuesX:xs,valuesY:ys,keyforms2d:ys.flatMap(y=>xs.map(x=>({offsets:Array.from({length:6},(_,i)=>i%2?0:f(x,y))})))});
 const source={id:"a",width:20,height:20,transform:{x:0,y:0},mesh,warp2d:lattice([-1,0,.5,1],[-1,0,1],(x,y)=>.02*x*y)};
 const target={id:"b",width:20,height:20,transform:{x:0,y:0},mesh,warp2d:lattice([-1,-.5,0,1],[-1,0,.5,1],(x,y)=>.01*x*y),warps:[{parameter:"other",keyforms:[{value:0,offsets:Array(6).fill(0)},{value:1,offsets:Array(6).fill(0)}]}]};
 const before=structuredClone({source,target}),neutral={x:0,y:0},links=[{source:0,target:0,weight:.5}];
 const grid=transferPartGridMotion(source,target,neutral,"seam",links,1,true);
 assert.deepEqual(grid.valuesX,[-1,-.5,0,.5,1]);assert.deepEqual(grid.valuesY,[-1,0,.5,1]);
 for(let j=0;j<grid.valuesY.length;j++)for(let i=0;i<grid.valuesX.length;i++){
  const xy=grid.valuesX[i]*grid.valuesY[j],o=grid.keyforms2d[j*grid.valuesX.length+i].offsets;
  assert.ok(Math.abs(o[0]-.015*xy)<1e-12);assert.ok(Math.abs(o[2]-.01*xy)<1e-12);assert.ok(Math.abs(o[4]-.01*xy)<1e-12);
 }
 const fresh={...target,warp2d:undefined};
 const copied=transferPartGridMotion(source,fresh,neutral,"surface",[],1,false);
 assert.deepEqual(copied.valuesX,source.warp2d.valuesX);assert.deepEqual(copied.valuesY,source.warp2d.valuesY);
 for(let k=0;k<copied.keyforms2d.length;k++)for(let i=0;i<6;i++)assert.ok(Math.abs(copied.keyforms2d[k].offsets[i]-source.warp2d.keyforms2d[k].offsets[i])<1e-12);
 assert.deepEqual({source,target},before);
 assert.throws(()=>transferPartGridMotion(source,target,neutral,"seam",links,1,false));
 assert.throws(()=>transferPartGridMotion(source,{...target,deformer:"other"},neutral,"seam",links,1,true));
 assert.throws(()=>transferPartGridMotion(source,target,neutral,"seam",[{source:0,target:1,weight:1}],1,true));
});
