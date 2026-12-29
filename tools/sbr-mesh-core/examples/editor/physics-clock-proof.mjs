import assert from "node:assert/strict";
import {resolve} from "node:path";
import {createServer} from "vite";
const vite=await createServer({server:{middlewareMode:true,watch:null},appType:"custom"});
try{
 const {PhysicsMotion,HairChainMotion,checkFolds,prepareFoldReview}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/index.ts"));
 const {FixedStepClock}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/frame-clock.ts"));
 {
  const {mixExpressionFrame,prepareExpressionMix}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/index.ts"));
  const parameters=[{id:"eye",min:.2,max:1.5,default:1.1},{id:"mouth",min:-1,max:1,default:0},{id:"brow",min:-2,max:2,default:.3}];
  const expressions=[
   {id:"a",parameters:[{parameter:"eye",value:.5,blend:"multiply"},{parameter:"mouth",value:2},{parameter:"brow",value:-1,blend:"overwrite"},{parameter:"missing",value:1}]},
   {id:"b",parameters:[{parameter:"mouth",value:-.7,blend:"add"},{parameter:"eye",value:.8,blend:"multiply"},{parameter:"brow",value:2,blend:"multiply"},{parameter:"eye",value:1,blend:"add"}]},
   {id:"c",parameters:[{parameter:"mouth",value:.3,blend:"overwrite"}]}
  ];
  const allowed=term=>term.parameter!=="brow"&&(term.parameter!=="eye"||term.blend==="multiply");
  for(const allow of [()=>true,allowed])for(const weights of [[],[{id:"a",weight:0}],[{id:"a",weight:1}],[{id:"a",weight:.3},{id:"b",weight:.7},{id:"c",weight:.4}],[{id:"b",weight:.7},{id:"a",weight:.3}]]){
   let admissions=0;
   const evaluate=prepareExpressionMix(expressions,parameters,weights,term=>{admissions++;return allow(term);});
   const preparedCount=admissions;
   for(let n=0;n<128;n++){
    const base=id=>n%17===0?NaN:Math.sin(n*.17+id.length)*3;
    const expected=mixExpressionFrame(expressions,parameters,weights,base,allow),actual=evaluate(base);
    assert.deepEqual([...actual],[...expected]);actual.clear();
    assert.deepEqual([...evaluate(base)],[...expected]);
   }
   assert.equal(admissions,preparedCount,"No per-frame term admission or model lookup rebuild");
  }
  for(const invalid of [[{id:"unknown",weight:1}],[{id:"a",weight:-1}],[{id:"a",weight:NaN}],[{id:"a",weight:1},{id:"a",weight:0}]])assert.throws(()=>prepareExpressionMix(expressions,parameters,invalid));
 }
 {
  // Header-only fixtures: full PNG decode remains a separate browser gate.
  const {File:NodeFile}=await import("node:buffer");
  const {readLayerBundle,preflightNativePng}=await vite.ssrLoadModule("/src/sbr-import-policy.ts");
  const oldFile=Object.getOwnPropertyDescriptor(globalThis,"File"),oldLocation=Object.getOwnPropertyDescriptor(globalThis,"location");
  let reads=0;
  class ProbeFile extends NodeFile {
   slice(...args){reads++;return super.slice(...args);}
  }
  const header=(w,h)=>{
   const bytes=new Uint8Array(33),view=new DataView(bytes.buffer);
   bytes.set([137,80,78,71,13,10,26,10]);view.setUint32(8,13);bytes.set([73,72,68,82],12);view.setUint32(16,w);view.setUint32(20,h);return bytes;
  };
  const layer=(name,w,h)=>({name,png:Buffer.from(header(w,h)).toString("base64")});
  const bundle=(layers)=>new Response(JSON.stringify({format:"sbrlayers/1",layers,warnings:[]}));
  try{
   Object.defineProperty(globalThis,"File",{value:ProbeFile,configurable:true,writable:true});
   Object.defineProperty(globalThis,"location",{value:{search:"?ramTier=high"},configurable:true,writable:true});
   const {files}=await readLayerBundle(bundle([layer("face.png",2304,2304),layer("body.png",2304,2304)]));
   assert.equal(reads,0,"Native bundle header parsed from already decoded bytes");
   assert.deepEqual(await preflightNativePng(files),{width:2304,height:2304});
   assert.equal(reads,0,"Same immutable native File needs no duplicate header read");
   globalThis.location.search="";
   await assert.rejects(preflightNativePng(files),/pixel budget/);
   globalThis.location.search="?ramTier=high";
   await assert.rejects(preflightNativePng([...files,new ProbeFile([header(64,64)],"other.png")]),/dimensions differ/);
   assert.equal(reads,1,"Different File must still be read");
   const clone=new ProbeFile([header(64,64)],"face.png");
   assert.deepEqual(await preflightNativePng([clone]),{width:64,height:64});
   assert.equal(reads,2,"Name equality never grants native header reuse");
   await assert.rejects(readLayerBundle(bundle([{name:"bad.png",png:"AAAA"}])),/Invalid PNG header/);
   const framed=new Response(JSON.stringify({format:"sbrlayers/2",canvas:{width:256,height:256},layers:[{...layer("face.png",64,64),x:0,y:0,width:63,height:64}],warnings:[]}));
   await assert.rejects(readLayerBundle(framed),/Layer frame dimensions differ/);
   await assert.rejects(preflightNativePng(Array(60).fill(files[0])),/pixel budget/);
  }finally{
   if(oldFile)Object.defineProperty(globalThis,"File",oldFile);else delete globalThis.File;
   if(oldLocation)Object.defineProperty(globalThis,"location",oldLocation);else delete globalThis.location;
  }
 }
 {
  // Exercise actual player load/cancel/destroy ownership with controlled
  // decode promises and GL handles. This is not a physical GPU benchmark.
  const {IkiPlayer}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/index.ts"));
  let next=0;const created=[],deleted=[];
  const handle=()=>({id:++next});
  const gl=new Proxy({
   NO_ERROR:0,getError:()=>0,getContextAttributes:()=>({stencil:true}),getParameter:()=>4096,
   getProgramParameter:()=>true,getShaderParameter:()=>true,getAttribLocation:()=>0,getUniformLocation:handle,
   createProgram:handle,createShader:handle,createBuffer:handle,createVertexArray:handle,
   createTexture:()=>{const h=handle();created.push(h);return h;},
   deleteTexture:h=>deleted.push(h),isContextLost:()=>false,
  },{get:(target,key)=>key in target?target[key]:typeof key==="string"&&/^[A-Z_0-9]+$/.test(key)?1:()=>{}});
  const player=new IkiPlayer({getContext:()=>gl});
  const oldDecode=globalThis.createImageBitmap;
  let closes=0;const bitmap=()=>({width:2,height:2,close:()=>{closes++;}});
  const blobs=[0,1,2,3].map(x=>new Blob([String(x)]));
  const model=ids=>({version:1,name:"lifecycle",canvas:{width:2,height:2},parameters:[],parts:[],textures:ids.map(i=>({source:"sbr-texture:"+String(i).repeat(64)}))});
  const resolver=source=>Promise.resolve(blobs[Number(source.at(-1))]);
  let release,entered;
  const gate=()=>new Promise(resolve=>{entered=resolve;});
  try{
   // Actual renderer mesh path, controlled GL. Compare every world-space
   // result to a fresh independent local+grid computation, including tiny
   // local changes, ancestor-only changes and diagnostic part substitution.
   {
    const {resolveDeformers}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/deform.ts"));
    const {applyPartKeyforms}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/warp.ts"));
    const {applyWarpToChild}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/warp-grid.ts"));
    const {multiply,translate,rotate,scale}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/affine.ts"));
    const params=["head","local","shift"].map(id=>({id,min:-1,max:1,default:0}));
    const grid={kind:"warp",id:"grid",grid:{cols:1,rows:1,points:[-50,50,50,50,-50,-50,50,-50]},warps:[{parameter:"head",keyforms:[{value:-1,offsets:[-2,0,-2,0,-2,0,-2,0]},{value:1,offsets:[2,0,2,0,2,0,2,0]}]}]};
    const part={id:"face",order:0,width:20,height:20,color:[1,1,1,1],transform:{x:0,y:0},deformer:"grid",mesh:{vertices:[-.5,-.5,.5,-.5,-.5,.5,.5,.5],uvs:[0,1,1,1,0,0,1,0],indices:[0,1,2,1,3,2]},warps:[{parameter:"local",keyforms:[{value:-1,offsets:[-.1,0,0,0,0,0,0,0]},{value:1,offsets:[.1,0,0,0,0,0,0,0]}]}],bindings:[{parameter:"shift",channel:"x",from:-2,to:2}]};
    const rig={version:1,name:"local cache",canvas:{width:100,height:100},parameters:params,parts:[part],deformers:[grid]};
    assert.deepEqual(await player.load(rig),{failedTextures:[],superseded:false});
    const pm=player.partMeshes.get(0),set=pm.local.set.bind(pm.local);
    let copies=0;pm.local.set=(...args)=>{copies++;return set(...args);};
    const draw=()=>{
     player.frameSerial++;player.frameTransforms.length=0;player.frameMatrices.length=0;
     const resolved=resolveDeformers(rig.deformers,player.params);
     player.drawPart(0,scale(1,1),resolved.worlds,resolved.grids);
     const current=player.parts[0],fresh=new Float32Array(pm.rest.length),expected=new Float32Array(pm.rest.length);
     applyPartKeyforms(pm.rest,pm.warps,pm.warp2d,player.params,fresh);
     const t=player.evaluate(current);
     const affine=multiply(multiply(translate(t.x,t.y),rotate(t.rotation)),scale(current.width*t.scaleX,current.height*t.scaleY));
     applyWarpToChild(fresh,affine,grid.grid,resolved.grids.get("grid"),expected);
     assert.deepEqual(pm.scratch,expected);
    };
    draw();assert.equal(copies,1);
    for(let i=1;i<=20;i++){player.setParameter("head",i/20);draw();}
    assert.equal(copies,1);
    player.setParameter("shift",.4);draw();assert.equal(copies,1);
    player.setParameter("local",.000001);draw();assert.equal(copies,2);
    player.setParameter("local",.5);draw();assert.equal(copies,3);
    player.parts[0]={...part,bindings:[{parameter:"shift",channel:"x",from:-4,to:4}]};
    draw();assert.equal(copies,4);
    player.parts[0]=part;draw();assert.equal(copies,5);
    draw();assert.equal(copies,5);
    assert.deepEqual(await player.load(rig),{failedTextures:[],superseded:false});
    assert.notEqual(player.partMeshes.get(0).local,pm.local);
   }
   globalThis.createImageBitmap=async()=>bitmap();
   assert.deepEqual(await player.load(model([0]),resolver),{failedTextures:[],superseded:false});
   const installed=created[0];
   for(const mode of ["cancel","supersede","destroy"]){
    const reached=gate();
    globalThis.createImageBitmap=async blob=>{
     if(blob===blobs[2])return new Promise(resolve=>{release=()=>resolve(bitmap());entered();});
     return bitmap();
    };
    const pending=player.load(model([0,1,2]),resolver);
    await reached;
    const staged=created.at(-1);
    assert.notEqual(staged,installed);
    assert.ok(!deleted.includes(staged));
    let replacement;
    if(mode==="cancel")player.cancelLoad();
    if(mode==="supersede")replacement=player.load(model([0,3]),resolver);
    if(mode==="destroy")player.destroy();
    assert.equal(deleted.filter(h=>h===staged).length,1,"Retire staged page before late decode finishes");
    assert.equal(deleted.includes(installed),mode==="destroy");
    if(replacement)assert.deepEqual(await replacement,{failedTextures:[],superseded:false});
    const beforeClose=closes;
    release();
    assert.deepEqual(await pending,{failedTextures:[],superseded:true});
    assert.equal(closes,beforeClose+1,"Close late bitmap without uploading");
    assert.equal(deleted.filter(h=>h===staged).length,1);
   }
   assert.equal(new Set(deleted).size,deleted.length);
   assert.equal(deleted.length,created.length);
  }finally{
   player.destroy();
   if(oldDecode===undefined)delete globalThis.createImageBitmap;else globalThis.createImageBitmap=oldDecode;
  }
 }
 {
  const {alignFramedRgba}=await vite.ssrLoadModule("/src/layer-pipeline.ts");
  const w=64,h=48,buffer=new Uint8ClampedArray(w*h*4);
  const frames=[[0,0,5,7],[3,4,8,6],[60,44,4,4],[0,0,w,h],[20,12,1,1],[20,12,1,1],[0,0,3,3]];
  let previous,cleared=0,expectedCleared=0;
  const fill=buffer.fill.bind(buffer);
  buffer.fill=(value,start,end)=>{assert.equal(value,0);cleared+=end-start;return fill(value,start,end);};
  for(const [i,[x,y,width,height]] of frames.entries()){
   const frame={x,y,width,height,canvasWidth:w,canvasHeight:h};
   const pixels=Uint8ClampedArray.from({length:width*height*4},(_,k)=>(k*17+i*23)%256);
   const expected=new Uint8ClampedArray(w*h*4);
   for(let r=0;r<height;r++)expected.set(pixels.subarray(r*width*4,(r+1)*width*4),((y+r)*w+x)*4);
   assert.equal(alignFramedRgba(buffer,previous,frame,pixels),buffer);
   assert.deepEqual(Array.from(buffer),Array.from(expected));
   if(previous)expectedCleared+=previous.width*previous.height*4;
   assert.equal(cleared,expectedCleared);
   previous=frame;
  }
  assert.ok(cleared<frames.length*w*h*4);
 }
 {
  // Compare reusable sampling with the allocating API at boundaries and
  // outside the grid, with changing transforms.
  const {bindPointToRestGrid,sampleWarpGrid,applyWarpToChild}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/warp-grid.ts"));
  const {toMat3}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/affine.ts"));
  const grid={cols:2,rows:2,points:[-2,3,0,3,4,3,-2,1,0,1,4,1,-2,-4,0,-4,4,-4]};
  const deformed={cols:2,rows:2,points:Float32Array.from(grid.points,(x,i)=>x+Math.sin(i*.43)*.7)};
  const local=Float32Array.from([-8,10,-2,3,0,1,4,-4,8,-10,.125,.75,-1.25,-2.5]);
  const borrowed={cell:-1,s:NaN,t:NaN},pair=[NaN,NaN],matrixScratch=new Float32Array(9);
  for(let frame=0;frame<100;frame++){
   const affine=[1+frame*.003,.13,-.2,.9,Math.sin(frame),Math.cos(frame)];
   const out=new Float32Array(local.length),expected=new Float32Array(local.length);
   for(let i=0;i<local.length;i+=2){
    const x=affine[0]*local[i]+affine[2]*local[i+1]+affine[4],y=affine[1]*local[i]+affine[3]*local[i+1]+affine[5];
    const fresh=bindPointToRestGrid(x,y,grid);
    assert.equal(bindPointToRestGrid(x,y,grid,borrowed),borrowed);assert.deepEqual(borrowed,fresh);
    const xy=sampleWarpGrid(deformed,fresh);
    assert.equal(sampleWarpGrid(deformed,borrowed,pair),pair);assert.deepEqual(pair,xy);
    expected.set(xy,i);
   }
   applyWarpToChild(local,affine,grid,deformed,out);assert.deepEqual(out,expected);
   matrixScratch.fill(NaN);assert.equal(toMat3(affine,matrixScratch),matrixScratch);assert.deepEqual(matrixScratch,toMat3(affine));
  }
 }
 {
  const {hairDetailWarp,sideLockSpring}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/auto-rig/drivers.ts"));
  const {sideRootBlend}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/auto-rig/fields.ts"));
  const b={x0:-5,x1:5,y0:-70,y1:30};
  const frame={hh:100,hairRuns:(role,y)=>role==="hair_front"?(y>10?[-10,10]:[-10,-2]):[-5,5]};
  const root=sideRootBlend(frame,"hair_side_L",b);
  assert.equal(root.rootEnd,10);
  assert.equal(root.weight(10),0);assert.equal(root.weight(-10),1);
  assert.ok(root.weight(0)>0&&root.weight(0)<1);
  const hidden=sideRootBlend({hh:100,hairRuns:()=>[-5,5]},"hair_side_L",b);
  assert.equal(hidden.rootEnd,b.y0);assert.equal(hidden.weight(b.y0),0);
  const missing=sideRootBlend({hh:100,hairRuns:()=>undefined},"hair_side_L",b);
  assert.equal(missing.rootEnd,5);
  const disjoint=sideRootBlend({hh:100,hairRuns:r=>r==="hair_front"?[-10,-6]:[-5,5]},"hair_side_L",b);
  assert.equal(disjoint.rootEnd,b.y1);
  for(const side of ["L","R"]){
   const normal=sideLockSpring(side,100,100),short=sideLockSpring(side,25,100),long=sideLockSpring(side,200,100);
   assert.equal(normal.stiffness,side==="L"?46:54);assert.equal(normal.damping,6);
   assert.ok(short.stiffness>normal.stiffness&&long.stiffness<normal.stiffness);
   assert.ok(short.damping>normal.damping&&long.damping<normal.damping);
   assert.ok(Math.abs(short.damping/Math.sqrt(short.stiffness)-long.damping/Math.sqrt(long.stiffness))<1e-12);
   assert.deepEqual(sideLockSpring(side,0,100),normal);
   assert.deepEqual(sideLockSpring(side,NaN,100),normal);
   assert.deepEqual(sideLockSpring(side,80,100),sideLockSpring(side,320,400));
   assert.deepEqual(sideLockSpring(side,1,100),short);
   assert.deepEqual(sideLockSpring(side,999,100),long);
  }
  const mesh={vertices:[-.5,.5,.5,.5,-.5,0,.5,0,-.5,-.5,.5,-.5],uvs:[0,0,1,0,0,.5,1,.5,0,1,1,1],indices:[0,2,1,1,2,3,2,4,3,3,4,5]};
  const box={x0:0,y0:0,x1:20,y1:100};
  const free=y=>y>=50?0:1-y/50;
  for(const axis of ["horizontal","vertical"]){
   const warp=hairDetailWarp("detail",mesh,box,50,axis,free);
   assert.deepEqual(warp.keyforms.map(k=>k.value),[-20,0,20]);
   assert.ok(warp.keyforms[1].offsets.every(v=>v===0));
   for(const k of [warp.keyforms[0],warp.keyforms[2]]){
    assert.ok(k.offsets.slice(0,8).every(v=>v===0));
    assert.ok(k.offsets.every((v,i)=>i%2===(axis==="horizontal"?1:0)?v===0:Math.abs(v)<=.0801));
    assert.ok(k.offsets.slice(8).some(v=>v!==0));
   }
   assert.ok(hairDetailWarp("detail",mesh,box,0,axis,free).keyforms.every(k=>k.offsets.every(v=>v===0)));
  }
 }
 {
  // Overlapping side-lock bounding boxes with different measured root
  // rows. The shared x coordinate must not select the other lock's field.
  const rootPath="../../packages/editor/src/auto-rig/";
  const {familyField,sideRootBlend}=await vite.ssrLoadModule("/@fs"+resolve(rootPath+"fields.ts"));
  const {buildHeadFrame}=await vite.ssrLoadModule("/@fs"+resolve(rootPath+"head.ts"));
  const {boxOfLayer}=await vite.ssrLoadModule("/@fs"+resolve(rootPath+"layout.ts"));
  const {buildTurn,analyticLander}=await vite.ssrLoadModule("/@fs"+resolve(rootPath+"solve.ts"));
  const {TURN}=await vite.ssrLoadModule("/@fs"+resolve(rootPath+"profile.ts"));
  const {projectedYaw}=await vite.ssrLoadModule("/@fs"+resolve(rootPath+"grid.ts"));
  const layer=(role,x,y,w,h)=>({role,fileName:role+".png",canvasW:256,canvasH:256,bbox:{x,y,w,h},cropW:w,cropH:h,rowRuns:Array.from({length:h},()=>[x,x+w])});
  const layers=[layer("face",66,45,124,125),layer("eye_L",142,80,30,15),layer("eye_R",84,80,30,15),layer("mouth",111,125,34,10),layer("hair_front",65,10,126,65),layer("hair_side_L",110,20,65,100),layer("hair_side_R",115,30,90,110)];
  const boxes=Object.fromEntries(layers.filter(l=>l.role.startsWith("eye_")||l.role.startsWith("hair_side_")).map(l=>[l.role,boxOfLayer(l)]));
  const frame=buildHeadFrame(layers,{});
  const m=buildTurn(frame,{boxes,hairTop:118},{turn:1,lead:1,follow:.7,outline:.5,earFar:.5,fore:1,shell:1},TURN);
  const left=sideRootBlend(frame,"hair_side_L",boxes.hair_side_L),right=sideRootBlend(frame,"hair_side_R",boxes.hair_side_R);
  assert.equal(left.rootEnd,53);assert.equal(right.rootEnd,98);
  const x=0,y=60;
  assert.equal(left.weight(y),0);assert.equal(right.weight(y),1);
  const front=familyField(m,"hair_front"),face=familyField(m,"face");
  const l=familyField(m,"hair_side","hair_side_L"),r=familyField(m,"hair_side","hair_side_R");
  for(const ax of [-30,30])for(const ay of [-30,30]){
   assert.deepEqual(l(x,y,ax,ay),front(x,y,ax,ay));
   assert.deepEqual(r(x,y,ax,ay),face(x,y,ax,ay));
  }
  assert.notDeepEqual(l(x,y,30,0),r(x,y,30,0));
  assert.deepEqual(l(x,y,0,0),[0,0]);assert.deepEqual(r(x,y,0,0),[0,0]);
  const land=analyticLander(m);
  for(const ax of [-30,30]){
   assert.equal(land("hair_side_L",x,y,ax),x+l(x,y,projectedYaw(ax),0)[0]);
   assert.equal(land("hair_side_R",x,y,ax),x+r(x,y,projectedYaw(ax),0)[0]);
  }
 }
 {
  const {browShape}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/auto-rig/drivers.ts"));
  const mesh={vertices:[-.5,.5,0,.5,.5,.5,-.5,-.5,0,-.5,.5,-.5],uvs:[0,0,.5,0,1,0,0,1,.5,1,1,1],indices:[0,3,1,1,3,4,1,4,2,2,4,5]};
  const box={x0:0,x1:40,y0:0,y1:8};
  for(const side of ["L","R"]){
   const w=browShape(side,mesh,box);
   assert.deepEqual(w.valuesX,[-1,0,1]);assert.deepEqual(w.valuesY,[-1,0,1]);
   assert.ok(w.keyforms2d[4].offsets.every(v=>v===0));
   assert.ok(w.keyforms2d[5].offsets[3]>0&&w.keyforms2d[3].offsets[3]<0);
   for(const k of w.keyforms2d){
    assert.ok(k.offsets.every((v,i)=>i%2===0?v===0:Math.abs(v)<=.3001));
    assert.equal(k.offsets[1],0);assert.equal(k.offsets[5],0);
    for(let i=0;i<6;i++)assert.equal(k.offsets[i],k.offsets[i+6]);
   }
  }
 }
 {
  const {smileBend,openSmileLift,smileReach}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/auto-rig/drivers.ts"));
  const mesh={vertices:[-.5,.5,0,.5,.5,.5,-.5,-.5,0,-.5,.5,-.5],uvs:[0,0,.5,0,1,0,0,1,.5,1,1,1],indices:[0,3,1,1,3,4,1,4,2,2,4,5]};
  const eye={x0:0,x1:40,y0:0,y1:20},lash={x0:0,x1:40,y0:19,y1:23};
  for(const kind of ["closed","arch"]){
   const w=smileBend("open","smile",mesh,eye,eye,.65,kind),l=smileBend("open","smile",mesh,lash,eye,.65,kind);
   assert.ok(w.keyforms2d[1].offsets.every(v=>v===0));
   assert.equal(w.keyforms2d[3].offsets[1],0);assert.equal(w.keyforms2d[3].offsets[5],0);
   assert.ok(w.keyforms2d[3].offsets[3]>0);
   for(let i=0;i<6;i++){
    assert.equal(w.keyforms2d[3].offsets[i],w.keyforms2d[3].offsets[i+6]);
    assert.ok(Math.abs(w.keyforms2d[3].offsets[i]*20-l.keyforms2d[3].offsets[i]*4)<.002);
   }
   assert.ok(smileReach(w,eye)>=openSmileLift(eye,20)-.002);
  }
 }
 {
  const {gazeReference,gazeBindings,gazeReach}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/auto-rig/drivers.ts"));
  const {boxOfLayer}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/auto-rig/layout.ts"));
  const layer=(role,x,y,w,h)=>({role,fileName:role+".png",canvasW:100,canvasH:100,bbox:{x,y,w,h},cropW:w,cropH:h});
  const eye=layer("eye_L",55,30,30,20),iris=layer("iris_L",65,35,10,10),pupil=layer("pupil_L",80,35,3,6),highlight=layer("highlight_L",66,31,2,2),opposite=layer("iris_R",15,35,10,10);
  const box=boxOfLayer(eye),map=new Map([eye,iris,pupil,highlight,opposite].map(l=>[l.role,l])),before=JSON.stringify([...map]);
  const standard=gazeReference(map,"L",box);
  assert.equal(standard.width,10);assert.deepEqual(standard.anchor,boxOfLayer(iris));
  assert.ok(gazeReach(standard.width,1,box,standard.anchor).every(v=>v>0));
  assert.equal(JSON.stringify([...map]),before);
  map.delete("iris_L");
  const fallback=gazeReference(map,"L",box);
  assert.equal(fallback.width,.46*30);assert.deepEqual(fallback.anchor,boxOfLayer(pupil));
  const pupilReach=gazeReach(fallback.width,1,box,fallback.anchor),reflectionReach=gazeReach(fallback.width,.5,box,fallback.anchor);
  assert.equal(pupilReach[0],.5);assert.ok(pupilReach[1]>0);
  assert.ok(reflectionReach.every((v,i)=>v<=pupilReach[i]));
  const bindings=gazeBindings(fallback.width,1,box,fallback.anchor);
  assert.deepEqual(bindings.map(b=>b.to),pupilReach);
  assert.ok(bindings.every(b=>b.from===-b.to));
  map.delete("pupil_L");
  const reflection=gazeReference(map,"L",box);
  assert.deepEqual(reflection.anchor,boxOfLayer(highlight));
  assert.equal(gazeReach(reflection.width,.5,box,reflection.anchor)[1],0);
  map.delete("highlight_L");
  assert.equal(gazeReference(map,"L",box).anchor,undefined);
 }
 {
  const {motionReach}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/auto-rig/drivers.ts"));
  const mesh={vertices:[-.5,-.5,.5,-.5,0,0],uvs:[0,1,1,1,.5,.5],indices:[0,1,2]},box={x0:0,x1:20,y0:0,y1:10};
  const zero=Array(6).fill(0);
  const warp=(parameter,dx,dy)=>({parameter,keyforms:[{value:0,offsets:zero.slice()},{value:1,offsets:[0,0,0,0,dx,dy]}]});
  const a=warp("open",.4,.4),b=warp("form",.4,.4),warps=[a,b],before=JSON.stringify(warps);
  assert.deepEqual(motionReach(warps,mesh,box),{left:0,right:0,bottom:0,top:0});
  const combined=motionReach(warps,mesh,box,[2,1],true);
  assert.equal(combined.left,2);assert.equal(combined.bottom,1);
  assert.ok(Math.abs(combined.right-8)<1e-9);assert.ok(Math.abs(combined.top-4)<1e-9);
  const opposite=motionReach([a,warp("other",-.4,-.4)],mesh,box,[0,0],true);
  assert.deepEqual(opposite,{left:0,right:0,bottom:0,top:0});
  assert.deepEqual(motionReach([a],mesh,box,[0,0],true),motionReach([a],mesh,box));
  assert.equal(JSON.stringify(warps),before);
 }
 {
  const {mouthSpeechShape,mouthSpeechReach}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/auto-rig/drivers.ts"));
  const mesh={vertices:[-.5,.5,0,.5,.5,.5,-.5,-.5,0,-.5,.5,-.5],uvs:[0,0,.5,0,1,0,0,1,.5,1,1,1],indices:[0,3,1,1,3,4,1,4,2,2,4,5]};
  const box={x0:-20,x1:20,y0:-5,y1:5},inner={x0:-10,x1:10,y0:-8,y1:0},frame={c:0,half:20,amp:3};
  const w=mouthSpeechShape(mesh,box,frame),n=mouthSpeechShape(mesh,inner,frame);
  assert.deepEqual(w.valuesX,[0,.5,1]);assert.deepEqual(w.valuesY,[-1,0,1]);
  for(const i of [0,3,4,5,6])assert.ok(w.keyforms2d[i].offsets.every(v=>v===0));
  assert.ok(w.keyforms2d[2].offsets[0]>0&&w.keyforms2d[8].offsets[0]<0);
  assert.ok(Math.abs(w.keyforms2d[1].offsets[0])>Math.abs(w.keyforms2d[2].offsets[0])*.5);
  for(let k=0;k<9;k++){
   const v=w.keyforms2d[k].offsets;
   assert.ok(v.every((x,i)=>i%2===1?x===0:Math.abs(x)<=.0601));
   for(let i=0;i<6;i++)assert.equal(v[i],v[i+6]);
   assert.equal(v[2],0);
   assert.equal(v[0],n.keyforms2d[k].offsets[0]);
  }
  assert.ok(Math.abs(mouthSpeechReach(w,box)-2.4)<.001);
 }
 {
  const {cheekNodDetail,obliqueMouthWidth,obliqueNoseTip}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/auto-rig/fields.ts"));
  const frame={axisX:0,headMax:60,hh:80,eyeY:40,cheekY:0,jawY:-24,cutAt:()=>-40};
  const lift=cheekNodDetail(frame,36,0,-30);
  assert.ok(lift>0&&lift<=1.44);
  assert.equal(cheekNodDetail(frame,-36,0,-30),lift);
  assert.equal(cheekNodDetail(frame,36,0,30),-lift);
  for(const [x,y] of [[0,0],[60,0],[36,40],[36,-24],[36,-40]])for(const pitch of [-30,0,30])assert.equal(cheekNodDetail(frame,x,y,pitch),0);
  assert.equal(cheekNodDetail({...frame,cutAt:()=>0},36,0,30),0);
  for(const yaw of [-30,-15,0,15,30])for(const pitch of [-30,-15,0,15,30]){
   const w=obliqueMouthWidth(yaw,pitch),tip=obliqueNoseTip(0,20,0,80,yaw,pitch);
   assert.ok(w>=-.035&&w<=0&&Math.abs(tip)<=1.6);
   assert.equal(obliqueNoseTip(20,20,0,80,yaw,pitch),0);
   if(!yaw||!pitch){assert.equal(w,0);assert.equal(tip,0);}
   else {assert.ok(w<0);assert.equal(Math.sign(tip),Math.sign(yaw*pitch));}
  }
 }
 {
  const {resolveDeformers}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/deform.ts"));
  const {ParameterStore}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/parameter-store.ts"));
  const params=[{id:"head",min:-1,max:1,default:0},{id:"sway",min:-30,max:30,default:0},{id:"sway2",min:-30,max:30,default:0}];
  const matrix=(id,parent)=>({kind:"matrix",id,parent,pivot:{x:2,y:3},transform:{x:1,y:2,rotation:12,scaleX:1.1,scaleY:.9},bindings:[{parameter:"head",channel:"rotate",from:-20,to:20}]});
  const root=matrix("root"),anchor=matrix("anchor","warp"),child=matrix("child","anchor");
  const warp={kind:"warp",id:"warp",parent:"root",grid:{cols:1,rows:1,points:[-50,50,50,50,-50,-50,50,-50]},warps:[{parameter:"head",keyforms:[{value:-1,offsets:[0,0,-3,0,0,0,2,1]},{value:1,offsets:[0,0,3,0,0,0,-2,-1]}]}]};
  let unrelatedReads=0;
  const unrelated={kind:"warp",id:"unrelated",get grid(){unrelatedReads++;return {cols:1,rows:1,points:[-20,20,20,20,-20,-20,20,-20]};}};
  const defs=[child,unrelated,anchor,warp,root],store=new ParameterStore(params);
  for(let n=0;n<121;n++){
   store.set("head",Math.sin(n*.27));
   const full=resolveDeformers(defs,store),before=unrelatedReads;
   const selected=resolveDeformers(defs,store,["child","anchor","child"]);
   for(const id of ["root","anchor","child"])assert.deepEqual(selected.worlds.get(id),full.worlds.get(id));
   assert.deepEqual(selected.grids.get("warp"),full.grids.get("warp"));
   assert.equal(selected.grids.has("unrelated"),false);assert.equal(unrelatedReads,before);
  }
  assert.throws(()=>resolveDeformers(defs,store,["absent"]));
  assert.throws(()=>resolveDeformers(defs,store,["warp"]));
  const chain=(id,anchorDeformer,output)=>({id,anchorDeformer,gravity:{angle:-90,strength:4},segments:[{output:{parameter:output,scale:1},mass:1,stiffness:25,damping:5,restAngle:20,limitToParameterRange:true}]});
  const chains=[chain("a","anchor","sway"),chain("b","child","sway2")];
  const out=new Map(),reference=new Map();
  const driver=new HairChainMotion(chains,params,defs,id=>store.get(id),(id,v)=>out.set(id,v));
  const clean=new HairChainMotion(chains,params,[child,anchor,warp,root],id=>store.get(id),(id,v)=>reference.set(id,v));
  const before=unrelatedReads;
  for(let n=0;n<240;n++){store.set("head",Math.sin(n*.13));driver.update(n*17);clean.update(n*17);assert.deepEqual([...out],[...reference]);}
  assert.equal(unrelatedReads,before);assert.deepEqual(driver.resets,clean.resets);
 }
 const a=new FixedStepClock(),b=new FixedStepClock();
 assert.equal(a.advance(NaN),0);assert.equal(a.isSeedFrame,true);
 a.advance(100);b.advance(100);a.advance(120);b.advance(120);
 assert.equal(a.advance(90),0);assert.equal(a.advance(Infinity),0);
 assert.equal(a.advance(140),b.advance(140));assert.equal(a.remainderS,b.remainderS);
 const params=[{id:"head",min:-1,max:1,default:0},{id:"sway",min:-20,max:20,default:0}];
 const spring={id:"spring",inputs:[{parameter:"head",weight:1,mode:"lag"}],output:{parameter:"sway",scale:7},mass:1,stiffness:40,damping:8};
 const chain={id:"chain",anchorDeformer:"root",gravity:{angle:-90,strength:5},segments:[{output:{parameter:"sway",scale:1},mass:1,stiffness:25,damping:5,restAngle:20,limitToParameterRange:true}]};
 const deformers=[{id:"root",pivot:{x:0,y:0},transform:{rotation:25}}];
 for(const kind of ["spring","chain"]){
  const create=()=>{
   let value=0,reads=0,last;const read=()=>{reads++;return value;},sink=(_,v)=>{last=v;};
   const driver=kind==="spring"?new PhysicsMotion([spring],params,read,sink):new HairChainMotion([chain],params,deformers,read,sink);
   return {driver,set:v=>value=v,reads:()=>reads,last:()=>last};
  };
  const x=create(),y=create();
  x.driver.update(NaN);assert.equal(x.reads(),0);assert.equal(x.last(),undefined);
  x.driver.update(100);y.driver.update(100);
  x.set(.8);y.set(.8);x.driver.update(120);y.driver.update(120);
  assert.equal(x.last(),y.last());
  const held=x.last(),reads=x.reads();
  x.set(-.8);x.driver.update(90);x.driver.update(Infinity);assert.equal(x.last(),held);assert.equal(x.reads(),reads);
  x.set(NaN);x.driver.update(140);y.driver.update(140);
  assert.ok(Number.isFinite(x.last()));assert.equal(x.last(),y.last());
  x.set(.2);y.set(.2);x.driver.update(160);y.driver.update(160);
  assert.equal(x.last(),y.last());assert.deepEqual(x.driver.resets,[0]);
 }
 // Two springs sharing an input get one frame read but independent
 // spring state, weights and last-finite contributions.
 const pairedParams=[...params,{id:"sway2",min:-20,max:20,default:0}];
 const spring2={...spring,id:"spring2",output:{parameter:"sway2",scale:3}};
 let shared=0,readCount=0;const pairedOut=new Map(),singleOut=new Map();
 const combined=new PhysicsMotion([spring,spring2],pairedParams,()=>{readCount++;return shared;},(id,v)=>pairedOut.set(id,v));
 const separate=[spring,spring2].map(r=>new PhysicsMotion([r],pairedParams,()=>shared,(id,v)=>singleOut.set(id,v)));
 combined.update(100);for(const d of separate)d.update(100);
 for(let i=1;i<=120;i++){
  shared=i===7?NaN:Math.sin(i*.16);
  const now=100+i*1000/60,before=readCount;
  combined.update(now);for(const d of separate)d.update(now);
  assert.equal(readCount-before,1);
  assert.deepEqual([...pairedOut],[...singleOut]);
 }
 assert.deepEqual(combined.resets,[0,0]);
 {
  // Compare shared normalization to independent actual drivers, including
  // different weights, modes, missing inputs, clamped asymmetric rest,
  // invalid samples and an output that is read during sequential seeding.
  let normalizedReads=0,source=0;
  const observed={id:"head",min:-2,max:3,get default(){normalizedReads++;return .7;}};
  const parameters=[observed,{id:"sway",min:-20,max:20,default:2},{id:"sway2",min:-20,max:20,default:-3}];
  const rigs=[{...spring,inputs:[{parameter:"head",weight:.6,mode:"lag"},{parameter:"missing",weight:.4,mode:"follow"}]},
   {...spring2,inputs:[{parameter:"head",weight:-.4,mode:"follow"},{parameter:"sway",weight:.5,mode:"lag"}]}];
  const actual=new Map(),expected=new Map();
  const read=out=>id=>id==="head"?source:out.get(id)??0;
  const sink=out=>(id,v)=>out.set(id,v);
  const sharedDriver=new PhysicsMotion(rigs,parameters,read(actual),sink(actual));
  // Independent instances sample before any sink writes in ordinary
  // updates, just like the combined driver. Seed uses sequential writes.
  let sample=expected;
  const independent=rigs.map(r=>new PhysicsMotion([r],parameters,id=>read(sample)(id),sink(expected)));
  sharedDriver.update(0);independent.forEach(v=>v.update(0));assert.deepEqual([...actual],[...expected]);
  for(let n=1;n<=180;n++){
   source=n%11===0?NaN:n%19===0?Infinity:Math.sin(n*.29)*5;
   const before=normalizedReads;sharedDriver.update(n*17);
   assert.equal(normalizedReads-before,Number.isFinite(source)?1:0);
   sample=new Map(expected);independent.forEach(v=>v.update(n*17));
   assert.deepEqual([...actual],[...expected]);
  }
  assert.deepEqual(sharedDriver.resets,[0,0]);
 }
 // Generic translated triangle; no owner art or exact source geometry.
 // In Float32 landing a nominal 10% opening measures slightly below 0.1.
 const foldModel={canvas:{width:768,height:768},parameters:[{id:"open",name:"Open",min:-1,max:1,default:1}],deformers:[],parts:[{id:"test_eye",width:24,height:64,order:0,transform:{x:0,y:300},mesh:{vertices:[-.5,-.5,.5,-.5,-.5,.5],uvs:[0,1,1,1,0,0],indices:[0,1,2]},warps:[{parameter:"open",keyforms:[{value:-1,offsets:[0,0,0,0,0,-2]},{value:1,offsets:[0,0,0,0,0,0]}]}]}]};
 const fold=value=>checkFolds(foldModel,{poses:[{name:String(value),values:{open:value}}]});
 const boundary=fold(.1);
 assert.ok(boundary.targets[0].worst.ratio>=.1-1e-5&&boundary.targets[0].worst.ratio<.1);
 assert.equal(boundary.targets[0].kind,"ok");assert.equal(boundary.offenders.length,0);
 assert.equal(fold(.099995).targets[0].kind,"ok");
 assert.equal(fold(.0999).targets[0].kind,"collapse");
 assert.equal(fold(0).targets[0].kind,"flip");
 assert.equal(fold(-.1).targets[0].kind,"flip");
 assert.equal(fold(1).targets[0].kind,"ok");
 // One preparation serves independent batches, with no old minima or
 // pose values carried forward. Exercise a real warp parent as well.
 const preparedModel=structuredClone(foldModel);
 preparedModel.parts[0].deformer="test_grid";
 preparedModel.deformers=[{kind:"warp",id:"test_grid",grid:{cols:1,rows:1,points:[-384,384,384,384,-384,-384,384,-384]},
  warps:[{parameter:"open",keyforms:[{value:-1,offsets:[0,0,0,0,0,0,-40,0]},{value:1,offsets:Array(8).fill(0)}]}]}];
 const preparedBefore=JSON.stringify(preparedModel),reviewBatch=prepareFoldReview(preparedModel);
 const batches=[
  {poses:[{name:"flip",values:{open:-.5}},{name:"narrow",values:{open:.05}}]},
  {poses:[{name:"default",values:{}}]},
  {poses:[{name:"expected",values:{open:-1}}],expected:target=>target.kind==="part"},
  {poses:[{name:"scaled",values:{open:.025}}],collapseScale:target=>target.kind==="part" ? .025 : 1},
  {poses:[]},
  {poses:[{name:"clamped",values:{open:999}},{name:"reset",values:{}}]}
 ];
 const held=reviewBatch(batches[0]),heldCopy=structuredClone(held);
 for(let pass=0;pass<3;pass++)for(const opts of batches)assert.deepEqual(reviewBatch(opts),checkFolds(preparedModel,opts));
 assert.deepEqual(held,heldCopy);
 assert.equal(reviewBatch(batches[1]).offenders.length,0);
 assert.ok(reviewBatch(batches[2]).targets.find(t=>t.target.kind==="part").expected);
 assert.equal(reviewBatch(batches[4]).poses,0);
 assert.throws(()=>reviewBatch({poses:batches[0].poses,expected:()=>{throw Error("interrupted review");}}),/interrupted review/);
 assert.deepEqual(reviewBatch(batches[1]),checkFolds(preparedModel,batches[1]));
 assert.equal(JSON.stringify(preparedModel),preparedBefore);
 // Verify reuse actually avoids constructing a fresh baseline from the
 // mesh each batch. The read count is a structural work proxy, not FPS.
 let vertexReads=0;
 const observed=structuredClone(preparedModel);
 const vertices=observed.parts[0].mesh.vertices;
 Object.defineProperty(observed.parts[0].mesh,"vertices",{get:()=>{vertexReads++;return vertices;},enumerable:true});
 const reused=prepareFoldReview(observed),initialReads=vertexReads;
 assert.ok(initialReads>0);
 for(const opts of batches)reused(opts);
 assert.equal(vertexReads,initialReads);
 for(const opts of batches)checkFolds(observed,opts);
 assert.ok(vertexReads>initialReads);

 // Prepared preview landing must match the independent one-shot path
 // exactly, including reset/clamp, warp parent, free and matrix parts.
 {
 const {landParts,prepareLandParts}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/index.ts"));
 const model=structuredClone(preparedModel);
 model.deformers.push({kind:"matrix",id:"matrix",pivot:{x:0,y:0},transform:{x:5,y:-2},bindings:[{parameter:"open",channel:"translateX",from:-3,to:3}]});
 model.parts.push({...structuredClone(model.parts[0]),id:"matrix_part",deformer:"matrix"});
 model.parts.push({id:"quad",width:12,height:8,transform:{x:10,y:-10},order:1});
 const ids=["test_eye","missing","matrix_part","quad","test_eye"];
 const before=JSON.stringify(model),land=prepareLandParts(model,ids);
 const poses=[{open:-.5},{},{open:999},{open:NaN},{unknown:1},{open:-1},{open:1}];
 const held=land(poses[0]),snapshot=structuredClone(held);
 for(let pass=0;pass<3;pass++)for(const pose of poses)assert.deepEqual(land(pose),landParts(model,pose,ids));
 assert.deepEqual(held,snapshot);
 held.get("test_eye")[0]=12345;
 assert.deepEqual(land(poses[0]),snapshot);
 assert.equal(JSON.stringify(model),before);
 let reads=0;const mesh=model.parts[0].mesh,verts=mesh.vertices;
 Object.defineProperty(mesh,"vertices",{get:()=>{reads++;return verts;},enumerable:true});
 const prepared=prepareLandParts(model,ids),initial=reads;
 assert.ok(initial>0);
 for(const pose of poses)prepared(pose);
 assert.equal(reads,initial);
 for(const pose of poses)landParts(model,pose,ids);
 assert.ok(reads>initial);
 }
 const {reviewFoldPolicy}=await vite.ssrLoadModule("/src/sbr-fold-policy.ts");
 const {reviewView}=await vite.ssrLoadModule("/src/sbr-review-framing.ts");
 const eye=structuredClone(foldModel);eye.parameters[0]={id:"ParamEyeLOpen",name:"Eye",min:0,max:1,default:1};
 eye.parts[0].id="eye_L";eye.parts[0].warps[0]={parameter:"ParamEyeLOpen",keyforms:[{value:0,offsets:[0,0,0,0,0,-1]},{value:1,offsets:[0,0,0,0,0,0]}]};
 const blink=(model,value)=>checkFolds(model,{poses:[{name:"blink",values:{ParamEyeLOpen:value}}],...reviewFoldPolicy(model)});
 assert.equal(blink(eye,.025).offenders.length,0);
 assert.ok(blink(eye,.025).targets[0].worst.ratio<.1);
 const malformed=structuredClone(eye);malformed.parts[0].warps[0].keyforms[0].offsets[5]=-1.2;
 assert.equal(blink(malformed,.025).targets[0].kind,"flip");
 const other=structuredClone(eye);other.parts[0].id="other";
 assert.equal(blink(other,.025).targets[0].kind,"collapse");
 const view=reviewView(eye);assert.ok(view.height<100&&view.y>250&&view.width>24);
 const body=structuredClone(eye);body.parameters.push({id:"ParamArmL",name:"Arm",min:0,max:1,default:0});
 body.parts[0].warps.push({parameter:"ParamArmL",keyforms:[{value:0,offsets:[0,0,0,0,0,0]},{value:1,offsets:[2,0,2,0,2,0]}]});
 const snapshot=JSON.stringify(body),bodyView=reviewView(body);
 assert.ok(bodyView.width>view.width&&bodyView.x>view.x);assert.equal(JSON.stringify(body),snapshot);
 // Full-body preview must include the authored leg chain, not just arms.
 const leg=structuredClone(eye);
 for(const id of ["SbrHip_L","SbrKnee_L","SbrAnkle_L"]){
  leg.parameters.push({id,name:id,min:0,max:1,default:0});
  leg.parts[0].warps.push({parameter:id,keyforms:[{value:0,offsets:[0,0,0,0,0,0]},{value:1,offsets:[1,0,1,0,1,0]}]});
 }
 const legSnapshot=JSON.stringify(leg),legView=reviewView(leg);
 const oneJoint=structuredClone(leg);
 oneJoint.parameters=oneJoint.parameters.filter(p=>p.id!=="SbrKnee_L"&&p.id!=="SbrAnkle_L");
 oneJoint.parts[0].warps=oneJoint.parts[0].warps.filter(w=>w.parameter!=="SbrKnee_L"&&w.parameter!=="SbrAnkle_L");
 assert.ok(reviewView(oneJoint).width>view.width);
 assert.ok(legView.width>reviewView(oneJoint).width&&legView.x>view.x);
 assert.equal(JSON.stringify(leg),legSnapshot);
 // A garment near a body lattice boundary keeps a smaller valid sway
 // instead of losing physics completely. Its source mesh is never mutated.
 const {supplementalSwayFrames,supplementalSwayHasRoom,fitSupplementalSway,garmentMotionProfile}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const cloth={id:"extra_body_skirt_hem",width:20,height:20,deformer:"bodyWarp",transform:{x:39.5,y:0},mesh:{vertices:[-.5,.5,.5,.5,-.5,-.5,.5,-.5],uvs:[0,0,1,0,0,1,1,1],indices:[0,2,1,1,2,3]}};
 const lattice={deformers:[{id:"bodyWarp",kind:"warp",grid:{cols:1,rows:1,points:[-50,50,50,50,-50,-50,50,-50]}}]};
 const source=JSON.stringify(cloth),full=supplementalSwayFrames(cloth,.25);
 {
  const tail={...cloth,id:"extra_body_tail_down",transform:{x:0,y:0},
   mesh:{...cloth.mesh,vertices:[-.5,.5,.5,.5,-.5,.25,.5,.25,-.5,-.5,.5,-.5]}};
  const ear={...tail,id:"extra_head_fox_ear_L"};
  const t=supplementalSwayFrames(tail,.375),e=supplementalSwayFrames(ear,.375);
  assert.ok(t[2].offsets.slice(0,8).every(v=>v===0));
  assert.ok(t[2].offsets[8]>0);
  assert.ok(e[2].offsets.slice(8).every(v=>v===0));
  assert.ok(e[2].offsets[0]>0);
  for(const frames of [t,e])assert.ok(frames[1].offsets.every(v=>v===0));
 }
 assert.equal(supplementalSwayHasRoom(lattice,cloth,full),false);
 const fitted=fitSupplementalSway(lattice,cloth,.25);
 assert.ok(fitted&&supplementalSwayHasRoom(lattice,cloth,fitted));
 assert.ok(fitted[2].offsets[6]>0&&fitted[2].offsets[6]<full[2].offsets[6]);
 assert.deepEqual(fitted[2].offsets.slice(0,4),[0,0,0,0]);
 assert.ok(fitted[1].offsets.every(v=>v===0));
 assert.equal(JSON.stringify(cloth),source);
 assert.equal(fitSupplementalSway(lattice,{...cloth,transform:{x:41,y:0}},.25),undefined);
 {
  const {fitGarmentPitch}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
  const pitch=fitGarmentPitch(lattice,cloth,.25,fitted);
  assert.ok(pitch);
  assert.ok(pitch[1].offsets.every(v=>v===0));
  assert.ok(pitch[2].offsets.slice(0,4).every(v=>v===0));
  assert.ok(pitch[2].offsets[5]>0&&pitch[2].offsets[5]<=.025);
  assert.ok(pitch.every(f=>f.offsets.every((v,i)=>i%2===1||v===0)));
  const combined=fitted.flatMap(a=>pitch.map(b=>({value:a.value,offsets:a.offsets.map((v,i)=>v+b.offsets[i])})));
  assert.ok(supplementalSwayHasRoom(lattice,cloth,combined));
  const pitchId="SbrClothPitch_"+cloth.id;
  const withPitch={...cloth,warps:[{parameter:"SbrSway_"+cloth.id,keyforms:fitted},{parameter:pitchId,keyforms:pitch}]};
  const both={...lattice,parameters:[{id:pitchId,min:-1,max:1,default:0}]};
  assert.ok(supplementalSwayHasRoom(both,withPitch,fitted));
  assert.ok(!supplementalSwayHasRoom(both,withPitch,full));
  assert.equal(fitGarmentPitch(both,withPitch,.25,fitted),undefined);
  assert.ok(!supplementalSwayHasRoom({...both,parameters:[]},withPitch,fitted));
  const invalid=structuredClone(withPitch);invalid.warps[1].keyforms[2].offsets[5]=4;
  assert.ok(!supplementalSwayHasRoom(both,invalid,fitted));
  assert.equal(fitGarmentPitch(lattice,{...cloth,transform:{x:39.5,y:-40}},.25,fitted),undefined);
  assert.equal(fitGarmentPitch(lattice,{...cloth,id:"extra_body_shirt"},.25,fitted),undefined);
  assert.equal(JSON.stringify(cloth),source);
 }
 {
  const roles=["extra_body_skirt_hem","extra_body_cape_panel_L","extra_body_coat_tail_R","extra_body_cloth_flap"];
  const panels=roles.map(id=>({...cloth,id,transform:{x:0,y:0},mesh:{...cloth.mesh,vertices:[-.5,.5,.5,.5,-.5,0,.5,0,-.5,-.5,.5,-.5]}}));
  const curves=panels.map(p=>supplementalSwayFrames(p,.25));
  for(let j=0;j<panels.length;j++){
   const p=panels[j],profile=garmentMotionProfile(p.id),frames=curves[j];
   assert.ok(Math.abs(profile.roll+profile.yaw-1)<1e-10);
   assert.ok(frames[1].offsets.every(v=>v===0));
   assert.ok(frames[2].offsets.slice(0,4).every(v=>v===0));
   assert.ok(frames[2].offsets.every((v,i)=>i%2?v===0:v>=0&&v<=.05));
   assert.ok(frames[0].offsets.every((v,i)=>v===-frames[2].offsets[i]));
   assert.ok(frames[2].offsets[4]>0&&frames[2].offsets[4]<frames[2].offsets[8]);
   assert.ok(supplementalSwayFrames(p,.25,0).every(f=>f.offsets.every(v=>v===0)));
  }
  assert.ok(curves[1][2].offsets[4]<curves[3][2].offsets[4]);
  assert.ok(curves[1][2].offsets[8]<curves[1][2].offsets[10]);
  assert.ok(curves[2][2].offsets[8]>curves[2][2].offsets[10]);
  assert.equal(garmentMotionProfile("extra_body_shirt"),undefined);
 }
 // Use actual declared parameter ids for asymmetric facial transitions.
 const {facialTransitionPoses}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const {StandardParameter:P}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const faceParams=[P.AngleX,P.AngleY,P.AngleZ,P.BodyAngleX,P.BodyAngleZ,P.EyeballX,P.EyeballY,P.MouthForm,P.BrowLeftY,P.BrowRightY,P.BrowLeftAngle,P.BrowRightAngle].map(id=>({id,min:-1,max:1,default:0}));
 for(const id of [P.MouthOpen,P.EyeSmileLeft,P.EyeSmileRight])faceParams.push({id,min:0,max:1,default:0});
 for(const id of [P.EyeOpenLeft,P.EyeOpenRight])faceParams.push({id,min:0,max:1,default:1});
 const faceSource=JSON.stringify(faceParams),transitions=facialTransitionPoses({parameters:faceParams});
 assert.equal(transitions.length,16);
 assert.equal(new Set(transitions.map(p=>JSON.stringify(p))).size,16);
 for(let i=0;i<transitions.length;i+=2){
  const base=transitions[i],reversed=transitions[i+1];
  assert.notEqual(base[P.BrowLeftAngle],0);
  assert.notEqual(base[P.BrowRightAngle],0);
  assert.deepEqual(reversed,{...base,[P.BrowLeftAngle]:-base[P.BrowLeftAngle],[P.BrowRightAngle]:-base[P.BrowRightAngle]});
  assert.equal(base[P.BrowLeftAngle],-base[P.BrowRightAngle]);
 }
 const withoutAngles=faceParams.filter(p=>p.id!==P.BrowLeftAngle&&p.id!==P.BrowRightAngle);
 assert.equal(facialTransitionPoses({parameters:withoutAngles}).length,8);
 for(const pose of transitions){
  assert.equal(Object.hasOwn(pose,P.EyeOpenLeft)!==Object.hasOwn(pose,P.EyeOpenRight),true);
  assert.ok(pose[P.MouthOpen]>0&&pose[P.AngleZ]!==0);
  assert.equal(pose[P.BrowLeftY],-pose[P.BrowRightY]);
  for(const [id,value] of Object.entries(pose)){
   const p=faceParams.find(p=>p.id===id);assert.ok(p&&value>=p.min&&value<=p.max);
  }
 }
 assert.ok(transitions.some(p=>p[P.EyeOpenLeft]===.5));
 assert.ok(transitions.some(p=>p[P.EyeOpenRight]<.11));
 assert.equal(JSON.stringify(faceParams),faceSource);
 assert.deepEqual(facialTransitionPoses({parameters:[]}),[]);
 // The runtime itself must respond to yaw without roll, then settle at
 // neutral when the lag input is held. No extra physics solver.
 const dualParams=[P.AngleZ,P.AngleX,"sway"].map(id=>({id,min:-1,max:1,default:0}));
 const dual={id:"ribbon",inputs:[{parameter:P.AngleZ,weight:.65,mode:"lag"},{parameter:P.AngleX,weight:.35,mode:"lag"}],output:{parameter:"sway",scale:.75},mass:1,stiffness:60,damping:7};
 let yaw=0,lastSway=0;
 const driver=new PhysicsMotion([dual],dualParams,id=>id===P.AngleX?yaw:0,(_,v)=>{lastSway=v;});
 driver.update(100);yaw=1;driver.update(120);
 assert.ok(lastSway<-.05&&lastSway>-.35);
 for(let i=1;i<=300;i++)driver.update(120+i*1000/60);
 assert.ok(Math.abs(lastSway)<.001);assert.deepEqual(driver.resets,[0]);
 const {secondaryMotionPoses}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const hairIds=[P.HairSwayX,P.HairSwayZ,P.HairBackSway];
 const hairModel={parameters:hairIds.map(id=>({id,min:-1,max:1,default:0})),physics:hairIds.map(parameter=>({output:{parameter}}))};
 const hairPoses=secondaryMotionPoses(hairModel);
 {
  const left="SbrSway_extra_ear_fox_ear_L",right="SbrSway_extra_head_fox_ear_R",tail="SbrSway_extra_body_tail_down",locked="SbrSway_extra_body_tail_down_R";
  const ids=[left,right,tail,P.AngleZ,P.BodyAngleZ];
  const animalModel={parameters:[...hairModel.parameters,...ids.map(id=>({id,min:-1,max:1,default:0})),{id:locked,min:0,max:0,default:0}],physics:[...hairModel.physics,...[left,right,tail,locked].map(parameter=>({output:{parameter}}))]};
  const before=JSON.stringify(animalModel),poses=secondaryMotionPoses(animalModel);
  for(const sign of [-1,1]){
   assert.ok(poses.some(p=>p[left]===sign&&p[right]===-sign&&p[P.AngleZ]===sign));
   assert.ok(poses.some(p=>p[tail]===-sign&&p[P.BodyAngleZ]===sign));
  }
  assert.ok(poses.every(p=>!Object.hasOwn(p,locked)));
  assert.equal(new Set(poses.map(p=>JSON.stringify(p))).size,poses.length);
  assert.ok(poses.length<=64);
  assert.equal(JSON.stringify(animalModel),before);
 }
 {
  const left="SbrSway_extra_body_cape_panel_L",right="SbrSway_extra_body_cape_panel_R",pitch="SbrClothPitch_extra_body_cape_panel_L";
  const clothModel={parameters:[...hairModel.parameters,...[left,right,pitch,P.BodyAngleY,P.BodyAngleZ].map(id=>({id,min:-1,max:1,default:0})),{id:P.Breath,min:0,max:1,default:0}],physics:[...hairModel.physics,...[left,right,pitch].map(parameter=>({output:{parameter}}))]};
  const poses=secondaryMotionPoses(clothModel);
  for(const sign of [-1,1])assert.ok(poses.some(p=>p[left]===sign&&p[right]===-sign&&p[P.Breath]===1&&p[P.BodyAngleY]===sign));
  assert.equal(new Set(poses.map(p=>JSON.stringify(p))).size,poses.length);
  assert.ok(poses.length<=192);
 }
 for(const sign of [-1,1])assert.ok(hairPoses.some(p=>p[P.HairSwayX]===sign&&p[P.HairBackSway]===-sign));
 {
  const ids=[P.HairSwayX,P.HairSwayZ,P.HairBackSway,"SbrHairSideL","SbrHairSideR","SbrHairBackPitch"];
  const model={parameters:[...ids,P.AngleX,P.AngleY,P.AngleZ,P.BodyAngleX,P.BodyAngleY,P.BodyAngleZ].map(id=>({id,min:-1,max:1,default:0})),physics:ids.map(parameter=>({output:{parameter}}))};
  const before=JSON.stringify(model),poses=secondaryMotionPoses(model);
  const mixed=poses.filter(p=>p[P.AngleX]===-p[P.AngleY]);
  assert.equal(mixed.length,4);
  for(const yaw of [-1,1])for(const roll of [-1,1])assert.ok(mixed.some(p=>p[P.AngleX]===yaw&&p[P.AngleY]===-yaw&&p[P.AngleZ]===roll&&p.SbrHairSideL===-yaw&&p.SbrHairSideR===yaw&&p[P.HairBackSway]===-yaw&&p[P.BodyAngleZ]===-roll));
  assert.equal(new Set(poses.map(p=>JSON.stringify(p))).size,poses.length);
  assert.ok(poses.length<=84);
  assert.equal(JSON.stringify(model),before);
 }
 // The first batch collapses a triangle; a later batch flips it.
 // The review receipt must retain the actual later, more severe pose.
 const {reviewRigQuality}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const faulty=structuredClone(foldModel);
 // Dummy controls have two distinct non-neutral endpoints so the flip
 // actually lands in a later eight-pose batch after neutral deduplication.
 faulty.parameters=["collapse_test","dummy_a","dummy_b","dummy_c","dummy_d","flip_test"].map(id=>({id,name:id,min:id.startsWith("dummy_")?-1:0,max:1,default:0}));
 faulty.parts[0].warps=[["collapse_test",-.95],["flip_test",-2]].map(([parameter,dy])=>({parameter,keyforms:[{value:0,offsets:[0,0,0,0,0,0]},{value:1,offsets:[0,0,0,0,0,dy]}]}));
 const sourceFault=JSON.stringify(faulty),finding=await reviewRigQuality(faulty,()=>{});
 assert.ok(finding.poses>8);
 assert.equal(finding.issues.length,1);
 assert.equal(finding.details.length,1);
 const detail=finding.details[0];
 assert.equal(detail.kind,"flip");
 assert.deepEqual(detail.target,{kind:"part",id:"test_eye"});
 assert.deepEqual(detail.where,{triangle:0});
 assert.equal(detail.pose.flip_test,1);
 assert.ok(detail.ratio<0&&Number.isFinite(detail.rest.x)&&Number.isFinite(detail.rest.y));
 assert.equal(checkFolds(faulty,{poses:[{name:"replay",values:detail.pose}]}).offenders[0].worst.ratio,detail.ratio);
 assert.equal(JSON.stringify(faulty),sourceFault);
 {
 // Direct feature grid evidence: a corner of the upper-left cell crosses
 // its neighbor at one head stop. Repair only that cell/stop, not its
 // child mesh, other feature grids or shared head transform.
 const {repairGeneratedFeatureGrid,reviewInstalledGeneratedRig}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const {landParts}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/index.ts"));
 const {EditorDocument}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/index.ts"));
 const {parseIkiModel}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const mesh={vertices:[-.5,-.5,.5,-.5,-.5,.5,.5,.5],uvs:[0,1,1,1,0,0,1,0],indices:[0,1,2,1,3,2]};
 const part={id:"nose",width:8,height:8,order:0,color:[1,1,1,1],transform:{x:-10,y:10},mesh,deformer:"noseWarp"};
 const grid={kind:"warp",id:"noseWarp",parent:"headDeformer",grid:{cols:2,rows:2,points:[-20,20,0,20,20,20,-20,0,0,0,20,0,-20,-20,0,-20,20,-20]},warp2d:{parameter:P.AngleX,parameterY:P.AngleY,valuesX:[-30,0,30],valuesY:[-30,0,30],keyforms2d:Array.from({length:9},()=>({offsets:Array(18).fill(0)}))}};
 grid.warp2d.keyforms2d[5].offsets[0]=25;
 const model={version:1,name:"feature grid",canvas:{width:100,height:100},parameters:[P.AngleX,P.AngleY].map(id=>({id,min:-30,max:30,default:0})),parts:[part],deformers:[{id:"headDeformer",pivot:{x:0,y:0}},grid]};
 const before=JSON.stringify(model),evidence=await reviewRigQuality(model,()=>{}),owned=new Set(["noseWarp"]);
 const hit=evidence.details.find(d=>d.target.id==="noseWarp");
 assert.ok(hit&&hit.kind==="flip");assert.deepEqual(hit.where,{col:0,row:0});
 const repaired=await repairGeneratedFeatureGrid(model,evidence,owned,()=>{});
 assert.ok(repaired&&repaired.review.issues.length===0);
 assert.equal(JSON.stringify(model),before);
 assert.equal(repaired.candidate.parts,model.parts);
 assert.equal(repaired.candidate.deformers[0],model.deformers[0]);
 const out=repaired.candidate.deformers[1];assert.equal(out.grid,grid.grid);
 for(let j=0;j<9;j++)if(j!==5)assert.equal(out.warp2d.keyforms2d[j],grid.warp2d.keyforms2d[j]);
 for(let j=0;j<18;j++)if(![0,1,2,3,6,7,8,9].includes(j))assert.equal(out.warp2d.keyforms2d[5].offsets[j],grid.warp2d.keyforms2d[5].offsets[j]);
 assert.deepEqual(landParts(repaired.candidate,{},["nose"]),landParts(model,{},["nose"]));
 const doc=new EditorDocument(parseIkiModel(model));doc.findWarpDeformer("noseWarp").warp2d=structuredClone(out.warp2d);
 const installed=parseIkiModel(JSON.parse(doc.serialize())),canonical=parseIkiModel(repaired.candidate);
 assert.deepEqual(installed,canonical);assert.equal((await reviewInstalledGeneratedRig(installed,canonical,repaired.review,()=>{})).issues.length,0);
 assert.equal(await repairGeneratedFeatureGrid(model,evidence,new Set(),()=>{}),undefined);
 assert.equal(await repairGeneratedFeatureGrid(model,{...evidence,details:evidence.details.filter(d=>d.target.kind==="part")},owned,()=>{}),undefined);
 const unrelated=structuredClone(model);unrelated.parts.push({...structuredClone(part),id:"unrelated",deformer:undefined,warps:[{parameter:P.AngleX,keyforms:[{value:0,offsets:Array(8).fill(0)},{value:30,offsets:[0,0,-2,0,0,0,0,0]}]}]});
 assert.equal(await repairGeneratedFeatureGrid(unrelated,await reviewRigQuality(unrelated,()=>{}),owned,()=>{}),undefined);
 // Two sibling grids need different strengths. Preserve the strongest
 // independently proven local candidate rather than weakening both.
 const multi=structuredClone(model),browGrid=structuredClone(grid);
 browGrid.id="browWarp_L";
 browGrid.grid.points=browGrid.grid.points.map((v,i)=>i%2===0?v+40:v);
 browGrid.warp2d.keyforms2d[5].offsets[0]=38;
 multi.canvas.width=160;
 multi.deformers.push(browGrid);
 multi.parts.push({...structuredClone(part),id:"brow_L",deformer:browGrid.id,transform:{x:30,y:10}});
 const multiBefore=JSON.stringify(multi),multiReview=await reviewRigQuality(multi,()=>{}),owners=new Set(["noseWarp","browWarp_L"]);
 assert.deepEqual(new Set(multiReview.details.filter(d=>d.target.kind==="deformer").map(d=>d.target.id)),owners);
 const mixed=await repairGeneratedFeatureGrid(multi,multiReview,owners,()=>{});
 assert.ok(mixed&&mixed.review.issues.length===0);
 assert.deepEqual(new Set(mixed.ids),owners);
 assert.ok(mixed.retained.noseWarp>mixed.retained.browWarp_L);
 assert.equal(JSON.stringify(multi),multiBefore);
 assert.equal(mixed.candidate.parts,multi.parts);
 assert.deepEqual(landParts(mixed.candidate,{},["nose","brow_L"]),landParts(multi,{},["nose","brow_L"]));
 const multiDoc=new EditorDocument(parseIkiModel(multi));
 for(const id of mixed.ids){
  const d=mixed.candidate.deformers.find(d=>d.id===id);
  const old=multi.deformers.find(d=>d.id===id);
  for(let i=0;i<9;i++)if(i!==5)assert.equal(d.warp2d.keyforms2d[i],old.warp2d.keyforms2d[i]);
  multiDoc.findWarpDeformer(id).warp2d=structuredClone(d.warp2d);
 }
 const parsedMulti=parseIkiModel(JSON.parse(multiDoc.serialize()));
 assert.deepEqual(parsedMulti,parseIkiModel(mixed.candidate));
 assert.equal((await reviewRigQuality(parsedMulti,()=>{})).issues.length,0);
 assert.equal(await repairGeneratedFeatureGrid(multi,multiReview,owned,()=>{}),undefined);
 assert.equal(await repairGeneratedFeatureGrid(multi,{...multiReview,details:multiReview.details.slice(1)},owners,()=>{}),undefined);
 // A separate facial mesh fault must no longer prevent repairing the
 // measured sibling warp cells. Both families must pass before install.
 const {repairGeneratedCombined}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const combined=structuredClone(multi);
 combined.parameters.push({id:P.BrowRightY,min:-1,max:1,default:0});
 const independent={...structuredClone(part),id:"brow_R",deformer:undefined,transform:{x:0,y:0},warps:[{parameter:P.BrowRightY,keyforms:[-1,0,1].map(value=>({value,offsets:value===1?[0,0,-1.4,0,0,0,0,0]:Array(8).fill(0)}))}]};
 combined.parts.push(independent);
 const combinedBefore=JSON.stringify(combined),combinedReview=await reviewRigQuality(combined,()=>{});
 assert.ok(combinedReview.details.some(d=>d.target.id==="brow_R"));
 assert.equal(await repairGeneratedFeatureGrid(combined,combinedReview,owners,()=>{}),undefined);
 const allFixed=await repairGeneratedCombined(combined,combinedReview,owners,new Set(),new Set(["brow_R"]),()=>{});
 assert.ok(allFixed&&allFixed.review.issues.length===0);
 assert.deepEqual(new Set(allFixed.gridIds),owners);assert.deepEqual(allFixed.ids,["brow_R"]);
 assert.equal(JSON.stringify(combined),combinedBefore);
 const combinedDoc=new EditorDocument(parseIkiModel(combined));
 for(const id of allFixed.gridIds)combinedDoc.findWarpDeformer(id).warp2d=structuredClone(allFixed.candidate.deformers.find(d=>d.id===id).warp2d);
 combinedDoc.findPart("brow_R").warps=structuredClone(allFixed.candidate.parts.find(p=>p.id==="brow_R").warps);
 const combinedInstalled=parseIkiModel(JSON.parse(combinedDoc.serialize()));
 assert.deepEqual(combinedInstalled,parseIkiModel(JSON.parse(JSON.stringify(allFixed.candidate))));
 assert.equal((await reviewRigQuality(combinedInstalled,()=>{})).issues.length,0);
 assert.equal(await repairGeneratedCombined(combined,combinedReview,owners,new Set(),new Set(),()=>{}),undefined);
 assert.equal(JSON.stringify(combined),combinedBefore);
 // A genuine interpolation-only cell fold: both adjacent authored stops
 // are valid but the signed area becomes negative at their midpoint.
 // These independent synthetic offsets do not come from reference art.
 const between=structuredClone(model),lattice=between.deformers[1].warp2d;
 between.parts[0].transform={x:10,y:-10};
 lattice.keyforms2d.forEach(f=>f.offsets.fill(0));
 const left=[23,5,12,4,0,0,-27,12,2,11,0,0,0,0,0,0,0,0];
 const right=[13,14,2,28,0,0,0,2,-1,24,0,0,0,0,0,0,0,0];
 lattice.keyforms2d[7].offsets=left.slice();
 lattice.keyforms2d[8].offsets=right.slice();
 const betweenBefore=JSON.stringify(between);
 const pose=(x,y)=>({name:"sample",values:{[P.AngleX]:x,[P.AngleY]:y}});
 const gridFailures=(m,poses)=>checkFolds(m,{poses}).offenders.filter(d=>d.target.id==="noseWarp");
 assert.equal(gridFailures(between,[pose(0,30),pose(30,30)]).length,0);
 assert.ok(gridFailures(between,[pose(15,30)])[0].worst.ratio<0);
 const betweenReview=await reviewRigQuality(between,()=>{});
 const betweenHit=betweenReview.details.find(d=>d.target.id==="noseWarp");
 assert.equal(betweenHit.pose[P.AngleX],15);assert.equal(betweenHit.pose[P.AngleY],30);
 const betweenFixed=await repairGeneratedFeatureGrid(between,betweenReview,owned,()=>{});
 assert.ok(betweenFixed&&betweenFixed.review.issues.length===0);
 assert.equal(JSON.stringify(between),betweenBefore);
 const after=betweenFixed.candidate.deformers[1].warp2d;
 for(let i=0;i<9;i++)if(i!==7&&i!==8)assert.equal(after.keyforms2d[i],lattice.keyforms2d[i]);
 for(const i of [7,8]){
  const a=lattice.keyforms2d[i].offsets,b=after.keyforms2d[i].offsets;
  assert.notDeepEqual(a,b);
  for(let j=0;j<a.length;j++)if(![0,1,2,3,6,7,8,9].includes(j))assert.equal(b[j],a[j]);
  for(const axis of [0,1])assert.ok(Math.abs([0,1,3,4].reduce((sum,k)=>sum+b[2*k+axis]-a[2*k+axis],0))<1e-9);
 }
 assert.deepEqual(landParts(betweenFixed.candidate,{},["nose"]),landParts(between,{},["nose"]));
 assert.equal(gridFailures(betweenFixed.candidate,[pose(0,30),pose(15,30),pose(30,30)]).length,0);
 const betweenDoc=new EditorDocument(parseIkiModel(between));
 betweenDoc.findWarpDeformer("noseWarp").warp2d=structuredClone(after);
 const parsedBetween=parseIkiModel(JSON.parse(betweenDoc.serialize()));
 assert.deepEqual(parsedBetween,parseIkiModel(betweenFixed.candidate));
 assert.equal((await reviewRigQuality(parsedBetween,()=>{})).issues.length,0);
 // A second fixture makes both axes interpolate. Only four contributing
 // stops may change; all other authored stops and neutral remain exact.
 const both=structuredClone(between),bw=both.deformers[1].warp2d;
 bw.valuesY=[-30,0,10,20,30];
 bw.keyforms2d=Array.from({length:15},()=>({offsets:Array(18).fill(0)}));
 for(const y of [2,3]){bw.keyforms2d[y*3+1].offsets=left.slice();bw.keyforms2d[y*3+2].offsets=right.slice();}
 const bothReview=await reviewRigQuality(both,()=>{}),bothHit=bothReview.details.find(d=>d.target.id==="noseWarp");
 assert.equal(bothHit.pose[P.AngleX],15);assert.equal(bothHit.pose[P.AngleY],15);
 const bothFixed=await repairGeneratedFeatureGrid(both,bothReview,owned,()=>{});
 assert.ok(bothFixed&&bothFixed.review.issues.length===0);
 const bf=bothFixed.candidate.deformers[1].warp2d;
 for(let i=0;i<15;i++)if([7,8,10,11].includes(i))assert.notDeepEqual(bf.keyforms2d[i],bw.keyforms2d[i]);else assert.equal(bf.keyforms2d[i],bw.keyforms2d[i]);
 assert.deepEqual(landParts(bothFixed.candidate,{},["nose"]),landParts(both,{},["nose"]));
 }
 {
 // Root body has a sampled near-collapse in its transition row. The
 // upper attachment cell and zero-weight rows must remain exact.
 const {repairGeneratedBodyGrid}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const {landParts}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/index.ts"));
 const {EditorDocument,bodyWarpHasFoldMargin}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/index.ts"));
 const {parseIkiModel}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const points=[40,20,0,-20,-40].flatMap(y=>[-20,0,20].flatMap(x=>[x,y]));
 const frame=(parameter,fn)=>({parameter,keyforms:[-10,0,10].map(value=>({value,offsets:points.map((_,i)=>fn(value,i))}))});
 const bow=frame(P.BodyAngleY,(v,i)=>i%2?v*.1*[1,1,.5,0,0][Math.floor(i/6)]:0);
 const turn=frame(P.BodyAngleX,(v,i)=>i%2===0&&Math.floor(i/6)===2&&v===10?-.95*points[i]:0);
 const balance={parameter:"SbrBodyBalance",keyforms:[-1,0,1].map(value=>({value,offsets:points.map((_,i)=>i%2?0:3*value)}))};
 const body={kind:"warp",id:"bodyWarp",grid:{cols:2,rows:4,points},warps:[turn,bow,balance]};
 const mesh={vertices:[-.5,-.5,.5,-.5,-.5,.5,.5,.5],uvs:[0,1,1,1,0,0,1,0],indices:[0,1,2,1,3,2]};
 const part=(id,deformer,x,y)=>({id,deformer,width:10,height:10,order:0,color:[1,1,1,1],transform:{x,y},mesh:structuredClone(mesh)});
 const bodyModel={version:1,name:"body row repair",canvas:{width:100,height:100},parameters:[P.BodyAngleX,P.BodyAngleY].map(id=>({id,min:-10,max:10,default:0})).concat([{id:"SbrBodyBalance",min:-1,max:1,default:0}]),parts:[part("body","bodyWarp",0,0),part("face","headDeformer",0,30),part("arm_L","shoulder_L",-10,30),part("extra_body_foot_L","hip_L",0,-30)],deformers:[body,{id:"headDeformer",parent:"bodyWarp",pivot:{x:0,y:30}},{id:"shoulder_L",parent:"bodyWarp",pivot:{x:-10,y:30}},{id:"hip_L",parent:"bodyWarp",pivot:{x:0,y:-30}}]};
 const before=JSON.stringify(bodyModel),review=await reviewRigQuality(bodyModel,()=>{});
 assert.ok(review.details.some(d=>d.target.id==="bodyWarp"&&d.kind==="collapse"));
 assert.equal(bodyWarpHasFoldMargin(body),true);
 const owned=new Set(["bodyWarp"]),fixed=await repairGeneratedBodyGrid(bodyModel,review,owned,()=>{});
 assert.ok(fixed&&fixed.review.issues.length===0);
 assert.deepEqual(fixed.rows,[2]);assert.deepEqual(fixed.channels,[P.BodyAngleX]);
 assert.equal(JSON.stringify(bodyModel),before);
 const out=fixed.candidate.deformers[0];
 assert.equal(out.grid,body.grid);assert.equal(out.warps[1],bow);assert.equal(out.warps[2],balance);
 assert.equal(out.warps[0].keyforms[0],turn.keyforms[0]);assert.equal(out.warps[0].keyforms[1],turn.keyforms[1]);
 for(let i=0;i<points.length;i++)if(Math.floor(i/6)!==2)assert.equal(out.warps[0].keyforms[2].offsets[i],turn.keyforms[2].offsets[i]);
 const anchored=["face","arm_L","extra_body_foot_L"];
 for(const x of [-10,-5,0,5,10])for(const y of [-10,0,10])for(const balance of [-1,0,1]){
  const pose={[P.BodyAngleX]:x,[P.BodyAngleY]:y,SbrBodyBalance:balance};
  assert.deepEqual(landParts(fixed.candidate,pose,anchored),landParts(bodyModel,pose,anchored));
 }
 assert.equal(bodyWarpHasFoldMargin(out),true);
 const doc=new EditorDocument(parseIkiModel(bodyModel));doc.findWarpDeformer("bodyWarp").warps=structuredClone(out.warps);
 const installed=parseIkiModel(JSON.parse(doc.serialize()));
 // JSON numbers canonicalize negative zero to zero (the synthetic bow
 // multiplies negative values by zero row weights). Compare against the
 // exact expected wire representation, not a pre-serialization JS object.
 assert.ok(bow.keyforms[0].offsets.some(v=>Object.is(v,-0)));
 const expected=parseIkiModel(JSON.parse(JSON.stringify(fixed.candidate)));
 assert.deepEqual(installed,expected);
 assert.equal((await reviewRigQuality(installed,()=>{})).issues.length,0);
 assert.equal(bodyWarpHasFoldMargin(installed.deformers[0]),true);
 assert.equal(await repairGeneratedBodyGrid(bodyModel,review,new Set(),()=>{}),undefined);
 const pinned=structuredClone(bodyModel);pinned.deformers[1].pivot.y=10;
 assert.equal(await repairGeneratedBodyGrid(pinned,await reviewRigQuality(pinned,()=>{}),owned,()=>{}),undefined);
 const {repairGeneratedCombined}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const combined=structuredClone(bodyModel),brow=part("brow_R",undefined,0,0);
 combined.parameters.push({id:P.BrowRightY,min:-1,max:1,default:0});
 brow.warps=[{parameter:P.BrowRightY,keyforms:[-1,0,1].map(value=>({value,offsets:value===1?[0,0,-1.4,0,0,0,0,0]:Array(8).fill(0)}))}];
 combined.parts.push(brow);
 const combinedBefore=JSON.stringify(combined),combinedReview=await reviewRigQuality(combined,()=>{});
 assert.ok(combinedReview.details.some(d=>d.target.id==="brow_R"));
 assert.equal(await repairGeneratedBodyGrid(combined,combinedReview,owned,()=>{}),undefined);
 const result=await repairGeneratedCombined(combined,combinedReview,owned,new Set(),new Set(["brow_R"]),()=>{});
 assert.ok(result&&result.review.issues.length===0);
 assert.deepEqual(result.gridIds,["bodyWarp"]);assert.deepEqual(result.ids,["brow_R"]);
 assert.equal(bodyWarpHasFoldMargin(result.candidate.deformers[0]),true);
 assert.equal(JSON.stringify(combined),combinedBefore);
 assert.equal(await repairGeneratedCombined(combined,combinedReview,owned,new Set(),new Set(),()=>{}),undefined);
 }
 {
 // Test real compensated roots in the final engine geometry, including
 // parent body grid motion and independent ancestor rotation.
 const {verifyGeneratedLimbRoot,verifyGeneratedGarmentRoot,supplementalSwayFrames,fitGarmentPitch}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const {limbSeamWarp}=await vite.ssrLoadModule("/src/rig-quality.mjs");
 const mesh={vertices:[-.5,.5,.5,.5,-.5,.25,.5,.25,-.5,-.5,.5,-.5],uvs:[0,0,1,0,0,.25,1,.25,0,1,1,1],indices:[0,2,1,1,2,3,2,4,3,3,4,5]};
 const points=[-50,50,50,50,-50,-50,50,-50];
 const drivers=[P.BodyAngleX,P.BodyAngleY,P.BodyAngleZ,"SbrBodyBalance"];
 const parameters=drivers.map(id=>({id,min:-1,max:1,default:0}));
 const body={kind:"warp",id:"bodyWarp",grid:{cols:1,rows:1,points},warps:drivers.map((id,j)=>({parameter:id,keyforms:[-1,0,1].map(value=>({value,offsets:points.map((_,i)=>i%2===j%2?value:0)}))}))};
 const hip={id:"hip",parent:"bodyWarp",pivot:{x:0,y:0},bindings:[{parameter:"hipBend",channel:"rotate",from:-20,to:20}]};
 const joint={id:"knee",parent:"hip",pivot:{x:0,y:-5},bindings:[{parameter:"kneeBend",channel:"rotate",from:0,to:30}]};
 const knee={id:"kneeBend",min:0,max:30,default:0};
 const leg={id:"extra_body_shin_L",deformer:"knee",width:6,height:20,order:0,transform:{x:0,y:-15},mesh:structuredClone(mesh)};
 leg.warps=[limbSeamWarp(leg,joint.pivot,knee,1)];
 const cloth={id:"extra_body_skirt_hem",deformer:"bodyWarp",width:20,height:20,order:1,transform:{x:0,y:0},mesh:structuredClone(mesh)};
 const swayId="SbrSway_"+cloth.id,pitchId="SbrClothPitch_"+cloth.id;
 const model={version:1,name:"final seam review",canvas:{width:100,height:100},parameters:[...parameters,{id:"hipBend",min:-20,max:20,default:0},knee,{id:swayId,min:-1,max:1,default:0},{id:pitchId,min:-1,max:1,default:0}],parts:[leg,cloth],deformers:[body,hip,joint]};
 const sway=supplementalSwayFrames(cloth,.25),pitch=fitGarmentPitch(model,cloth,.25,sway);
 assert.ok(pitch);
 cloth.warps=[{parameter:swayId,keyforms:sway},{parameter:pitchId,keyforms:pitch}];
 const snapshot=JSON.stringify(model);
 assert.ok(verifyGeneratedLimbRoot(model,leg.id,joint.id,knee.id)>20);
 assert.equal(verifyGeneratedGarmentRoot(model,cloth.id,.25),12);
 assert.equal(JSON.stringify(model),snapshot);
 const damaged=structuredClone(model);damaged.parts[0].warps[0].keyforms.at(-1).offsets[0]+=.1;
 assert.throws(()=>verifyGeneratedLimbRoot(damaged,leg.id,joint.id,knee.id),/Limb seam anchor moved/);
 const slipped=structuredClone(model);slipped.parts[1].warps[1].keyforms[2].offsets[1]=.02;
 assert.throws(()=>verifyGeneratedGarmentRoot(slipped,cloth.id,.25),/Garment seam anchor moved/);
 const outside=structuredClone(model);outside.parts[1].warps[0].keyforms[2].offsets[8]=4;
 assert.throws(()=>verifyGeneratedGarmentRoot(outside,cloth.id,.25),/Garment motion exceeds body grid/);
 }
 // Test only a synthetic generator-owned sway; source remains unchanged.
 const {repairGeneratedSway}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const swayModel=structuredClone(foldModel),swayId="extra_head_ribbon",swayParam="SbrSway_"+swayId;
 swayModel.parameters=[{id:swayParam,name:"Sway",min:-1,max:1,default:0},{id:P.AngleX,name:"Yaw",min:-30,max:30,default:0}];
 swayModel.parts[0].id=swayId;
 swayModel.parts[0].warps=[{parameter:swayParam,keyforms:[{value:-1,offsets:[0,0,0,0,0,0]},{value:0,offsets:[0,0,0,0,0,0]},{value:1,offsets:[0,0,-1.4,0,0,0]}]}];
 swayModel.physics=[{id:"sbrSpring_"+swayId,input:{parameter:P.AngleX,weight:1,mode:"lag"},output:{parameter:swayParam,scale:.75},mass:1,stiffness:60,damping:7}];
 const originalSway=JSON.stringify(swayModel);
 const bad=await reviewRigQuality(swayModel,()=>{});
 assert.ok(bad.issues.length&&bad.details[0].kind==="flip");
 assert.equal(await repairGeneratedSway(swayModel,bad,new Set(),()=>{}),undefined);
 const repair=await repairGeneratedSway(swayModel,bad,new Set([swayId]),()=>{});
 assert.ok(repair&&repair.strength===.5&&repair.review.issues.length===0);
 assert.equal(JSON.stringify(swayModel),originalSway);
 assert.deepEqual(repair.candidate.parts[0].mesh,swayModel.parts[0].mesh);
 assert.deepEqual(repair.candidate.physics,swayModel.physics);
 assert.deepEqual(repair.candidate.parameters,swayModel.parameters);
 assert.deepEqual(repair.candidate.parts[0].warps[0].keyforms[1].offsets,[0,0,0,0,0,0]);
 assert.equal(await repairGeneratedSway(swayModel,{...bad,details:[]},new Set([swayId]),()=>{}),undefined);
 // A fourth vertex outside the offending triangle retains its authored
 // sway when the local candidate passes the same complete geometry review.
 const local=structuredClone(swayModel);
 local.parts[0].mesh={vertices:[-.5,-.5,.5,-.5,-.5,.5,.5,.5],uvs:[0,1,1,1,0,0,1,0],indices:[0,1,2,1,3,2]};
 for(const frame of local.parts[0].warps[0].keyforms)frame.offsets.push(frame.value*.2,0);
 const localBefore=JSON.stringify(local),localBad=await reviewRigQuality(local,()=>{});
 assert.equal(localBad.details[0].where.triangle,0);
 const localRepair=await repairGeneratedSway(local,localBad,new Set([swayId]),()=>{});
 assert.ok(localRepair&&localRepair.mode==="local"&&localRepair.review.issues.length===0);
 assert.equal(localRepair.candidate.parts[0].warps[0].keyforms[2].offsets[6],.2);
 assert.equal(localRepair.candidate.parts[0].warps[0].keyforms[0].offsets[6],-.2);
 assert.equal(JSON.stringify(local),localBefore);
 assert.equal(await repairGeneratedSway(local,{...localBad,details:localBad.details.map(d=>({...d,where:{triangle:999}}))},new Set([swayId]),()=>{}),undefined);
 {
 // Separate generated parts can need different repair strengths.
 const multi=structuredClone(swayModel);
 const otherId="extra_head_ribbon_R",otherParam="SbrSway_"+otherId;
 const other=structuredClone(multi.parts[0]);other.id=otherId;other.warps[0].parameter=otherParam;
 other.warps[0].keyforms[2].offsets[2]=-2.5;
 multi.parts.push(other);multi.parameters.push({...multi.parameters[0],id:otherParam});
 multi.physics.push({...multi.physics[0],id:"sbrSpring_"+otherId,output:{...multi.physics[0].output,parameter:otherParam}});
 const multiBefore=JSON.stringify(multi),multiBad=await reviewRigQuality(multi,()=>{});
 assert.equal(multiBad.issues.length,2);
 const multiFixed=await repairGeneratedSway(multi,multiBad,new Set([swayId,otherId]),()=>{});
 assert.ok(multiFixed&&multiFixed.review.issues.length===0);
 assert.deepEqual(new Set(multiFixed.channels),new Set([swayParam,otherParam]));
 assert.equal(JSON.stringify(multi),multiBefore);
 assert.equal(await repairGeneratedSway(multi,multiBad,new Set([swayId]),()=>{}),undefined);
 // A generated vertical garment channel may fold without horizontal sway.
 const hem=structuredClone(swayModel),hemId="extra_body_skirt_hem",hemParam="SbrClothPitch_"+hemId;
 hem.parts[0].id=hemId;hem.parts[0].warps=[{parameter:hemParam,keyforms:[{value:-1,offsets:[0,0,0,0,0,0]},{value:0,offsets:[0,0,0,0,0,0]},{value:1,offsets:[0,0,0,0,0,-1.4]}]}];
 hem.parameters[0].id=hemParam;hem.physics[0].id="sbrHem_"+hemId;hem.physics[0].output.parameter=hemParam;
 const hemBefore=JSON.stringify(hem),hemBad=await reviewRigQuality(hem,()=>{});
 const hemFixed=await repairGeneratedSway(hem,hemBad,new Set([hemId]),()=>{});
 assert.ok(hemFixed&&hemFixed.review.issues.length===0&&hemFixed.channels.includes(hemParam));
 assert.equal(JSON.stringify(hem),hemBefore);
 assert.deepEqual(hemFixed.candidate.parts[0].mesh,hem.parts[0].mesh);
 const authored=structuredClone(hem);authored.physics[0].id="customHem";
 assert.equal(await repairGeneratedSway(authored,hemBad,new Set([hemId]),()=>{}),undefined);
 // Local evidence is not a transport receipt. A generated rig with
 // thirteen independently folded parts previously lost the thirteenth
 // detail and was refused before any valid repair could be attempted.
 {
  const {repairGeneratedRig,rigQualityFailureMessage,boundedRigReviewDetails}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
  const many=structuredClone(swayModel),owned=new Set([swayId]);
  for(let i=1;i<13;i++){
   const id=swayId+"_"+i,parameter="SbrSway_"+id;
   const p=structuredClone(swayModel.parts[0]);p.id=id;p.warps[0].parameter=parameter;
   many.parts.push(p);many.parameters.push({...swayModel.parameters[0],id:parameter});
   many.physics.push({...swayModel.physics[0],id:"sbrSpring_"+id,output:{...swayModel.physics[0].output,parameter}});
   owned.add(id);
  }
  const snapshot=JSON.stringify(many),evidence=await reviewRigQuality(many,()=>{});
  assert.equal(evidence.issues.length,13);assert.equal(evidence.details.length,13);
  const receipt=boundedRigReviewDetails(evidence);
  assert.equal(receipt.issueDetailsTruncated,true);
  assert.ok(receipt.issueDetails.length>0&&receipt.issueDetails.length<=12);
  assert.deepEqual(receipt.issueDetails,evidence.details.slice(0,receipt.issueDetails.length));
  assert.ok(new TextEncoder().encode(JSON.stringify(receipt.issueDetails)).length<=8192);
  const huge={...evidence.details[0],pose:{...evidence.details[0].pose,["P".repeat(9000)]:1}};
  assert.deepEqual(boundedRigReviewDetails({...evidence,details:[huge,...evidence.details.slice(1)]}),{issueDetails:[],issueDetailsTruncated:true});
  assert.equal(evidence.details.length,13);
  assert.deepEqual(new Set(evidence.details.map(d=>d.target.id)),owned);
  for(const d of evidence.details){
   const hit=checkFolds(many,{poses:[{name:"replay",values:d.pose}]}).offenders.find(v=>v.target.id===d.target.id);
   assert.equal(hit.worst.ratio,d.ratio);
  }
  const summary=rigQualityFailureMessage(evidence,"sway_unresolved");
  assert.equal(summary,"Mesh quality gate: 13 targets across "+evidence.poses+" poses. repair=sway_unresolved; "+evidence.issues.slice(0,4).join("; "));
  const fixed=await repairGeneratedRig(many,evidence,owned,new Set(),()=>{});
  assert.ok(fixed&&fixed.review.issues.length===0);
  assert.deepEqual(new Set(fixed.ids),owned);
  assert.equal(JSON.stringify(many),snapshot);
  for(let i=0;i<many.parts.length;i++)assert.equal(fixed.candidate.parts[i].mesh,many.parts[i].mesh);
  let reason;
  assert.equal(await repairGeneratedRig(many,{...evidence,details:evidence.details.slice(0,12)},owned,new Set(),()=>{},r=>reason=r),undefined);
  assert.equal(reason,"incomplete_evidence");
  const oversized=evidence.issues[0]+" "+("ParamAngleX=1 ".repeat(1000));
  const bounded=rigQualityFailureMessage({...evidence,issues:[evidence.issues[0],oversized,...evidence.issues.slice(2)]},"sway_unresolved");
  assert.equal(bounded,"Mesh quality gate: 13 targets across "+evidence.poses+" poses. repair=sway_unresolved; "+evidence.issues[0]);
  assert.ok(new TextEncoder().encode("Error: "+bounded).length<=8192);
  assert.ok(rigQualityFailureMessage({...evidence,issues:[oversized,...evidence.issues.slice(1)]},"sway_unresolved").endsWith("details unavailable"));
 }
 // Diagnostic: separate bilateral panels cross only when driven.
 const {reviewGarmentCrossings,trianglesCross,secondaryMotionPoses}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const crossing=structuredClone(swayModel);
 const leftId="extra_body_cape_panel_L",rightId="extra_body_cape_panel_R",leftParam="SbrSway_"+leftId;
 const left=crossing.parts[0];left.id=leftId;left.transform.x=-18;
 left.warps=[{parameter:leftParam,keyforms:[-1,0,1].map(value=>({value,offsets:[value,0,value,0,value,0]}))}];
 crossing.parameters[0].id=leftParam;crossing.physics[0].id="sbrSpring_"+leftId;crossing.physics[0].output.parameter=leftParam;
 const right=structuredClone(left);right.id=rightId;right.transform.x=18;right.warps=[];crossing.parts.push(right);
 const clear=structuredClone(crossing);clear.parts[0].warps[0].keyforms.forEach(f=>f.offsets.fill(0));
 assert.equal((await reviewGarmentCrossings(clear,()=>{})).findings.length,0);
 const crossBefore=JSON.stringify(crossing),crossReport=await reviewGarmentCrossings(crossing,()=>{});
 assert.ok(crossReport.complete&&crossReport.findings.length===1);
 assert.equal(crossReport.findings[0].left,leftId);
 assert.equal(JSON.stringify(crossing),crossBefore);
 const intended=structuredClone(crossing);intended.parts[1].transform.x=-18;
 assert.equal((await reviewGarmentCrossings(intended,()=>{})).pairs,0);
 // Independent pre-optimization SAT predicate, including exact boundary
 // cases and deterministic floating-point triangles.
 const originalCross=(a,b)=>{
  const area=t=>Math.abs((t[2]-t[0])*(t[5]-t[1])-(t[3]-t[1])*(t[4]-t[0]));
  if(!(area(a)>.0001&&area(b)>.0001))return false;
  for(const t of [a,b])for(let i=0;i<6;i+=2){
   const j=(i+2)%6,dx=t[j]-t[i],dy=t[j+1]-t[i+1],length=Math.hypot(dx,dy);
   if(length<.000001)return false;
   const nx=-dy/length,ny=dx/length;
   const pa=[a[0]*nx+a[1]*ny,a[2]*nx+a[3]*ny,a[4]*nx+a[5]*ny];
   const pb=[b[0]*nx+b[1]*ny,b[2]*nx+b[3]*ny,b[4]*nx+b[5]*ny];
   if(Math.min(Math.max(...pa),Math.max(...pb))-Math.max(Math.min(...pa),Math.min(...pb))<=.01)return false;
  }
  return true;
 };
 const tri=[0,0,2,0,0,2];
 for(const b of [tri,[2,0,4,0,2,2],[1.99,0,3.99,0,1.99,2],[1.98,0,3.98,0,1.98,2],[0,0,0,0,0,0],[NaN,0,2,0,0,2]])assert.equal(trianglesCross(tri,b),originalCross(tri,b));
 let random=0x184a;
 const sample=()=>Array.from({length:6},()=>{random=(Math.imul(random,1664525)+1013904223)>>>0;return random/4294967296*10-5;});
 for(let i=0;i<2048;i++){const a=sample(),b=sample();assert.equal(trianglesCross(a,b),originalCross(a,b));}
 // Exercise multiple async slices of the actual non-crossing diagnostic.
 const many=structuredClone(clear);
 many.parameters.push({id:P.BodyAngleX,min:-10,max:10,default:0},{id:P.HairSwayX,min:-1,max:1,default:0},{id:P.HairBackSway,min:-1,max:1,default:0});
 for(const id of [P.HairSwayX,P.HairBackSway])many.physics.push({...many.physics[0],id:"test_"+id,output:{...many.physics[0].output,parameter:id}});
 const poses=secondaryMotionPoses(many);
 assert.ok(poses.length>8);
 const baseline=await reviewGarmentCrossings(many,()=>{});
 assert.deepEqual(baseline,{findings:[],complete:true,pairs:1,checks:0});
 let reads=0,yields=0;
 const vertices=many.parts[0].mesh.vertices;
 Object.defineProperty(many.parts[0].mesh,"vertices",{get:()=>{reads++;return vertices;},enumerable:true});
 const observed=await reviewGarmentCrossings(many,()=>{yields++;});
 assert.deepEqual(observed,baseline);
 assert.equal(yields,Math.floor(poses.length/8));
 assert.ok(reads>0&&reads<poses.length,"Prepare garment geometry per synchronous slice, not per pose");
 }
 {
 const {adaptiveAccessorySpring,accessoryLagInputs,accessoryMotionProfile,addSupplementalSway}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const short=adaptiveAccessorySpring({width:40,height:50},1000,.25,40,6);
 const long=adaptiveAccessorySpring({width:40,height:240},1000,.25,40,6);
 assert.ok(short.stiffness>long.stiffness);
 assert.ok(short.damping>long.damping);
 assert.deepEqual(long,adaptiveAccessorySpring({width:80,height:480},2000,.25,40,6));
 const anchored=adaptiveAccessorySpring({width:40,height:240},1000,.6,40,6);
 assert.ok(anchored.stiffness>long.stiffness);
 for(const s of [short,long,anchored]){
   assert.ok(s.stiffness>=32&&s.stiffness<=50);
   assert.ok(Math.abs(s.damping/Math.sqrt(s.stiffness)-6/Math.sqrt(40))<1e-10);
 }
 assert.throws(()=>adaptiveAccessorySpring({width:0,height:10},1000,0,40,6));
 const parameters=[P.AngleZ,P.AngleX,P.BodyAngleZ,P.BodyAngleX].map(id=>({id,min:-1,max:1,default:0}));
 const inputs=accessoryLagInputs({parameters},false,.65,.35);
 assert.deepEqual(inputs.map(i=>i.parameter),[P.AngleZ,P.BodyAngleZ,P.AngleX,P.BodyAngleX]);
 assert.ok(Math.abs(inputs.reduce((n,i)=>n+i.weight,0)-1)<1e-12);
 assert.ok(Math.abs(inputs.filter(i=>i.parameter===P.BodyAngleX||i.parameter===P.BodyAngleZ).reduce((n,i)=>n+i.weight,0)-.2)<1e-12);
 assert.deepEqual(accessoryLagInputs({parameters:parameters.slice(0,2)},false,.65,.35),[{parameter:P.AngleZ,weight:.65,mode:"lag"},{parameter:P.AngleX,weight:.35,mode:"lag"}]);
 assert.deepEqual(accessoryLagInputs({parameters},true,.65,.35),[{parameter:P.BodyAngleZ,weight:.65,mode:"lag"},{parameter:P.BodyAngleX,weight:.35,mode:"lag"}]);
 const locked=parameters.map(p=>p.id===P.BodyAngleX?{...p,min:0,max:0}:p);
 assert.ok(!accessoryLagInputs({parameters:locked},false,.65,.35).some(i=>i.parameter===P.BodyAngleX));
 const torsoOnly=parameters.filter(p=>p.id===P.BodyAngleX||p.id===P.BodyAngleZ);
 assert.deepEqual(accessoryLagInputs({parameters:torsoOnly},false,.65,.35),[{parameter:P.BodyAngleZ,weight:.65,mode:"lag"},{parameter:P.BodyAngleX,weight:.35,mode:"lag"}]);
 assert.deepEqual(accessoryLagInputs({parameters:locked},true,.65,.35),[{parameter:P.BodyAngleZ,weight:1,mode:"lag"}]);
 assert.deepEqual(accessoryLagInputs({parameters:[]},false,.65,.35),[]);
 const roles=["extra_ear_earring_L","extra_head_hair_ribbon_R","extra_head_tassel_L","extra_body_scarf"];
 const mesh={vertices:[-.5,.5,.5,.5,-.5,-.5,.5,-.5],uvs:[0,0,1,0,0,1,1,1],indices:[0,2,1,1,2,3]};
 const part=id=>({id,width:20,height:40,order:0,color:[1,1,1,1],transform:{x:0,y:0},mesh:structuredClone(mesh)});
 const created=roles.map(id=>{
  const p=part(id),m={canvas:{width:1000,height:1000},parameters:structuredClone(parameters),parts:[p]};
  const original=JSON.stringify(p.mesh);
  addSupplementalSway(m,p,.25);
  assert.equal(m.physics.length,1);assert.equal(m.parameters.length,parameters.length+1);
  assert.equal(m.physics[0].output.parameter,"SbrSway_"+id);
  assert.equal(p.warps.length,1);
  assert.ok(p.warps[0].keyforms[1].offsets.every(v=>v===0));
  assert.ok(p.warps[0].keyforms[2].offsets.slice(0,4).every(v=>v===0));
  assert.equal(JSON.stringify(p.mesh),original);
  const profile=accessoryMotionProfile(id),expected=adaptiveAccessorySpring(p,m.canvas.height,.25,profile.stiffness,profile.damping);
  assert.equal(m.physics[0].stiffness,expected.stiffness);assert.equal(m.physics[0].damping,expected.damping);
  return m.physics[0];
 });
 assert.ok(created[0].stiffness>created[1].stiffness&&created[1].stiffness>created[2].stiffness&&created[2].stiffness>created[3].stiffness);
 assert.equal(accessoryMotionProfile("extra_head_hat"),undefined);
 assert.equal(accessoryMotionProfile("extra_body_cape_panel_L"),undefined);
 const inactive=part(roles[0]),noMotion={canvas:{width:1000,height:1000},parameters:parameters.map(p=>({...p,min:0,max:0})),parts:[inactive]};
 const inactiveBefore=JSON.stringify(noMotion);addSupplementalSway(noMotion,inactive,.25);assert.equal(JSON.stringify(noMotion),inactiveBefore);
 const pinned=part(roles[0]);pinned.mesh.vertices=[-.5,.5,.5,.5,-.5,.3,.5,.3];
 const pinnedModel={canvas:{width:1000,height:1000},parameters:structuredClone(parameters),parts:[pinned]};
 const pinnedBefore=JSON.stringify(pinnedModel);addSupplementalSway(pinnedModel,pinned,.25);assert.equal(JSON.stringify(pinnedModel),pinnedBefore);
 const panel=part("extra_body_cape_panel_L");panel.deformer="bodyWarp";
 const garment={canvas:{width:1000,height:1000},parameters:[...structuredClone(locked),{id:P.BodyAngleY,min:-1,max:1,default:0}],parts:[panel],deformers:[{id:"bodyWarp",kind:"warp",grid:{cols:1,rows:1,points:[-100,100,100,100,-100,-100,100,-100]}}]};
 addSupplementalSway(garment,panel,.25);
 assert.equal(garment.physics.length,2);
 assert.deepEqual(garment.physics[0].inputs,[{parameter:P.BodyAngleZ,weight:1,mode:"lag"}]);
 assert.equal(garment.physics[1].input.parameter,P.BodyAngleY);
 assert.equal(panel.warps.length,2);
 assert.ok(panel.warps.every(w=>w.keyforms[2].offsets.slice(0,4).every(v=>v===0)));

 }
 {
 const {clipPlanOf}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/auto-rig/roles.ts"));
 const {createLayerSetMeasurer}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/layer-measure.ts"));
 const layer=(role,x,y,w,h)=>({role,fileName:role+".png",canvasW:32,canvasH:32,bbox:{x,y,w,h},cropW:w,cropH:h,rowRuns:Array.from({length:h},()=>[x,x+w])});
 const eye=layer("eye_L",2,2,20,18),iris=layer("iris_L",5,5,10,10),pupil=layer("pupil_L",8,8,3,3);
 const by=new Map([eye,iris,pupil].map(l=>[l.role,l]));
 assert.deepEqual(clipPlanOf("iris_L",by),{masks:["eye_L"]});
 assert.deepEqual(clipPlanOf("pupil_L",by),{masks:["iris_L"],nested:true});
 assert.deepEqual(clipPlanOf("highlight_L",by),{masks:["eye_L"]});
 const gap=structuredClone(iris);gap.rowRuns[4]=[5,8,12,15];
 assert.deepEqual(clipPlanOf("pupil_L",new Map([...by,["iris_L",gap]])),{masks:["eye_L"]});
 const empty={...pupil,rowRuns:[[],[],[]]};
 assert.deepEqual(clipPlanOf("pupil_L",new Map([...by,["pupil_L",empty]])),{masks:["eye_L"]});
 const face=layer("face",0,0,32,32),blush=layer("blush_L",2,2,4,4);
 assert.deepEqual(clipPlanOf("blush_L",new Map([["face",face],["blush_L",blush]])),{masks:["face"]});
 assert.equal(clipPlanOf("blush_L",new Map([["face",face],["blush_L",{...blush,rowRuns:undefined}]])),undefined);
 const measurer=createLayerSetMeasurer({width:32,height:32}),rgba=new Uint8ClampedArray(32*32*4);
 for(let y=6;y<10;y++)for(let x=5;x<9;x++)rgba[(y*32+x)*4+3]=255;
 const measured=measurer.add({role:"highlight_R",fileName:"highlight_R.png",rgba});
 assert.ok(measured.rowRuns.some(r=>r[0]===5&&r[1]===9));
 assert.ok(measured.visibleRowExtents.some(r=>r[0]===5&&r[1]===9));
 // Measure actual decoded alpha: the opaque highlight core fits the
 // iris, but its soft reflection reaches an internal iris gap.
 const m=createLayerSetMeasurer({width:32,height:32});
 const irisPixels=new Uint8ClampedArray(32*32*4),detailPixels=new Uint8ClampedArray(32*32*4);
 for(let y=5;y<19;y++)for(let x=5;x<19;x++)if(!(y===11&&x===14))irisPixels[(y*32+x)*4+3]=255;
 for(let y=10;y<13;y++)for(let x=10;x<13;x++)detailPixels[(y*32+x)*4+3]=255;
 detailPixels[(11*32+13)*4+3]=90;detailPixels[(11*32+14)*4+3]=40;
 const ir=m.add({role:"iris_L",fileName:"iris_L.png",rgba:irisPixels});
 const hi=m.add({role:"highlight_L",fileName:"highlight_L.png",rgba:detailPixels});
 assert.deepEqual(hi.rowRuns[11-hi.bbox.y],[10,13]);
 assert.deepEqual(hi.visibleRowExtents[11-hi.bbox.y],[10,15]);
 const actual=new Map([["eye_L",eye],["iris_L",ir],["highlight_L",hi]]);
 assert.deepEqual(clipPlanOf("highlight_L",actual),{masks:["eye_L"]});
 // Once the complete painted extent is covered, retain mask reuse.
 irisPixels[(11*32+14)*4+3]=255;
 const irFull=m.add({role:"iris_R",fileName:"iris_R.png",rgba:irisPixels});
 assert.deepEqual(clipPlanOf("highlight_L",new Map([...actual,["iris_L",{...irFull,role:"iris_L"}]])),{masks:["iris_L"],nested:true});
 const softBlush={...blush,visibleRowExtents:[[2,6],[2,6],[2,6],[2,6]]};
 const gappedFace=structuredClone(face);gappedFace.rowRuns[2]=[0,5,6,32];
 assert.equal(clipPlanOf("blush_L",new Map([["face",gappedFace],["blush_L",softBlush]])),undefined);
 }
 {
 const {parseIkiModel}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const {EditorDocument,SetPartOrderTrack}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/index.ts"));
 const {PoseDrawOrder,orderOffset}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/draw-order.ts"));
 const part=(id,order)=>({id,order,color:[1,1,1,1],width:10,height:10,transform:{x:0,y:0}});
 const base=parseIkiModel({version:1,name:"order proof",canvas:{width:100,height:100},parameters:[{id:"turn",name:"Turn",min:-1,max:1,default:0}],parts:[part("a",0),part("b",1),part("c",2)]});
 const track={parameter:"turn",stops:[{value:-1,offset:3},{value:0,offset:0},{value:1,offset:-3}]};
 const doc=new EditorDocument(base);
 doc.execute(new SetPartOrderTrack(["a","b"],track));
 const keyed=doc.toIkiModel(),before=JSON.stringify(keyed);
 assert.deepEqual(keyed.parts.slice(0,2).map(p=>p.orderTrack),[track,track]);
 assert.deepEqual(parseIkiModel(JSON.parse(doc.serialize())),keyed);
 assert.equal(orderOffset(track,-.5),1.5);
 const plan=new PoseDrawOrder(keyed.parts);let value=0;const read={get:()=>value};
 assert.deepEqual(plan.resolve(read),[0,1,2]);
 value=-1;const moved=plan.resolve(read);assert.deepEqual(moved,[2,0,1]);assert.equal(plan.resolve(read),moved);
 value=0;assert.deepEqual(plan.resolve(read),[0,1,2]);assert.equal(JSON.stringify(keyed),before);
 doc.undo();assert.equal(doc.toIkiModel().parts[0].orderTrack,undefined);
 doc.redo();assert.deepEqual(doc.toIkiModel().parts[1].orderTrack,track);
 for(const invalid of [{...track,parameter:"missing"},{...track,stops:[{value:0,offset:1},{value:1,offset:0}]},{...track,stops:[...track.stops].reverse()}]){
  assert.throws(()=>doc.execute(new SetPartOrderTrack(["a","b"],invalid)));
  assert.deepEqual(doc.toIkiModel(),keyed);
 }
 }
 {
 const {parseIkiModel}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const {motionTransferFrames,landParts}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/index.ts"));
 const {transferPartMotion,transferPartGridMotion,suggestSeamLinks}=await vite.ssrLoadModule("/src/rig-quality.mjs");
 const mesh=vertices=>({vertices,uvs:[0,0,1,0,0,1],indices:[0,1,2]});
 const part=(id,deformer,vertices)=>({id,deformer,order:0,color:[1,1,1,1],width:20,height:20,transform:{x:0,y:0},mesh:mesh(vertices)});
 const a=part("a","left",[0,0,1,0,0,1]),b=part("b","right",[0,0,0,-.5,.5,0]);
 a.warps=[{parameter:"x",keyforms:[-1,0,1].map(value=>({value,offsets:[.02*value,0,.02*value,0,.02*value,0]}))}];
 const matrix=(id,parent,transform,bindings)=>({id,kind:"matrix",parent,pivot:{x:0,y:0},transform,bindings});
 const model=parseIkiModel({version:1,name:"cross transfer",canvas:{width:100,height:100},parameters:["x","y","turn"].map(id=>({id,min:-1,max:1,default:0})),parts:[a,b],deformers:[
 matrix("shared",undefined,{x:0,y:0},[{parameter:"turn",channel:"rotate",from:-20,to:20}]),
 matrix("left","shared",{x:0,y:0}),matrix("right","shared",{x:0,y:0,rotation:90,scaleX:2,scaleY:2})]});
 const [source,target]=model.parts,original=JSON.stringify(model),frames=motionTransferFrames(model,source,target);
 const links=suggestSeamLinks(source,target,frames);assert.equal(links.length,3);
 const warps=transferPartMotion(source,target,"x",0,"seam",links,1,false,frames);
 const changed={...model,parts:[source,{...target,warps}]};
 for(const x of [-1,-.4,0,.6,1])for(const turn of [-1,0,1]){
  const q=landParts(changed,{x,turn},["a","b"]);
  assert.ok(q.get("a").every((v,i)=>Math.abs(v-q.get("b")[i])<.002));
 }
 const surface=transferPartMotion(source,target,"x",0,"surface",[],1,false,frames);
 assert.ok(Math.abs(surface[0].keyforms[2].offsets[1]+.01)<1e-12);
 const grid={parameter:"x",parameterY:"y",valuesX:[-1,0,1],valuesY:[-1,0,1],keyforms2d:[-1,0,1].flatMap(y=>[-1,0,1].map(x=>({offsets:[.02*x*y,0,.02*x*y,0,.02*x*y,0]})))};
 const lattice=transferPartGridMotion({...source,warp2d:grid},target,{x:0,y:0},"seam",links,1,false,frames);
 assert.ok(Math.abs(lattice.keyforms2d[8].offsets[1]+.01)<1e-12);
 assert.equal(JSON.stringify(model),original);
 const bad=structuredClone(model);bad.deformers.find(d=>d.id==="right").bindings=[{parameter:"turn",channel:"rotate",from:0,to:10}];
 assert.throws(()=>motionTransferFrames(bad,source,target),/Independent/);
 const mirror=structuredClone(model);mirror.deformers.find(d=>d.id==="right").transform.scaleX=-2;
 assert.throws(()=>motionTransferFrames(mirror,source,target),/reflected/);
 }
 {
 const {reviewRigQuality,repairGeneratedFace}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const {StandardParameter:P}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const mesh={vertices:[-.5,-.5,.5,-.5,-.5,.5,.5,.5],uvs:[0,1,1,1,0,0,1,0],indices:[0,1,2,1,3,2]};
 const piece=(id,clip)=>({id,width:20,height:20,order:0,color:[1,1,1,1],transform:{x:0,y:0},mesh:structuredClone(mesh),...(clip?{clip}:{})});
 const white=piece("eye_L"),iris=piece("iris_L",{masks:["eye_L"]}),pupil=piece("pupil_L",{masks:["iris_L"],nested:true});
 const warp=(parameter,dy)=>({parameter,keyforms:[{value:-1,offsets:Array(8).fill(0)},{value:0,offsets:Array(8).fill(0)},{value:1,offsets:[0,0,dy,0,0,0,0,0]}]});
 pupil.warps=[warp(P.EyeballX,-1.4),warp("unrelated",0)];
 const model={version:1,name:"generated eye repair",canvas:{width:100,height:100},parameters:[P.EyeballX,"unrelated"].map(id=>({id,min:-1,max:1,default:0})),parts:[white,iris,pupil]};
 const original=JSON.stringify(model),review=await reviewRigQuality(model,()=>{});
 assert.equal(review.issues.length,1);assert.equal(review.details[0].target.id,"pupil_L");
 assert.equal(await repairGeneratedFace(model,review,new Set(),()=>{}),undefined);
 assert.equal(await repairGeneratedFace(model,{...review,details:[]},new Set(["pupil_L"]),()=>{}),undefined);
 const fixed=await repairGeneratedFace(model,review,new Set(["pupil_L"]),()=>{});
 assert.ok(fixed&&fixed.review.issues.length===0);
 assert.equal(fixed.changes[0].parameter,P.EyeballX);
 assert.equal(fixed.candidate.parts[0],white);assert.equal(fixed.candidate.parts[1],iris);
 const result=fixed.candidate.parts[2];
 assert.equal(result.clip,pupil.clip);assert.equal(result.mesh,pupil.mesh);
 assert.equal(result.warps[1],pupil.warps[1]);
 assert.deepEqual(result.warps[0].keyforms[1].offsets,Array(8).fill(0));
 assert.equal(result.warps[0].keyforms[2].offsets[6],0);
 assert.equal(JSON.stringify(model),original);
 const foreign={...model,parts:[...model.parts,piece("other",{masks:["iris_L"],nested:true})]};
 assert.equal(await repairGeneratedFace(foreign,review,new Set(["pupil_L"]),()=>{}),undefined);
 const neutralBad=structuredClone(model);neutralBad.parts[2].warps[0].keyforms[1].offsets[2]=-1.4;
 assert.equal(await repairGeneratedFace(neutralBad,review,new Set(["pupil_L"]),()=>{}),undefined);
 // Two simultaneous gaze fields fold the same triangle. Even the
 // strongest existing single-channel attenuation leaves the other
 // channel capable of folding it. Prove each single trial is inadequate.
 const coupled=structuredClone(model);
 coupled.parameters.push(...[P.EyeballY,P.AngleX,P.AngleY].map(id=>({id,min:-1,max:1,default:0})));
 coupled.parts[2].warps=[warp(P.EyeballX,-1.4),warp(P.EyeballY,-1.4),warp("unrelated",0)];
 const coupledBefore=JSON.stringify(coupled),combinedReview=await reviewRigQuality(coupled,()=>{});
 assert.equal(combinedReview.issues.length,1);
 assert.equal(combinedReview.details[0].pose[P.EyeballX],1);
 assert.equal(combinedReview.details[0].pose[P.EyeballY],1);
 for(const axis of [P.EyeballX,P.EyeballY]){
  const single=structuredClone(coupled);
  single.parts[2].warps.find(w=>w.parameter===axis).keyforms[2].offsets[2]*=.25;
  assert.ok((await reviewRigQuality(single,()=>{})).issues.length>0);
 }
 const paired=await repairGeneratedFace(coupled,combinedReview,new Set(["pupil_L"]),()=>{});
 assert.ok(paired&&paired.review.issues.length===0);
 assert.equal(paired.changes.length,2);
 assert.deepEqual(new Set(paired.changes.map(c=>c.parameter)),new Set([P.EyeballX,P.EyeballY]));
 assert.equal(paired.candidate.parts[0],coupled.parts[0]);assert.equal(paired.candidate.parts[1],coupled.parts[1]);
 const repaired=paired.candidate.parts[2];
 assert.equal(repaired.mesh,coupled.parts[2].mesh);assert.equal(repaired.clip,coupled.parts[2].clip);
 assert.equal(repaired.warps[2],coupled.parts[2].warps[2]);
 assert.ok(repaired.warps.slice(0,2).every(w=>w.keyforms[1].offsets.every(v=>v===0)&&w.keyforms[2].offsets[2]!==0&&w.keyforms[2].offsets[6]===0));
 assert.equal(JSON.stringify(coupled),coupledBefore);
 assert.equal(await repairGeneratedFace(coupled,combinedReview,new Set(),()=>{}),undefined);

 // Independent brows may fold on their own coupled expression grid.
 // Repair the observed side only; preserve neutral and unrelated parts.
 const brow=piece("brow_L"),otherBrow=piece("brow_R");
 const zeros=()=>Array(8).fill(0);
 brow.warp2d={parameter:P.BrowLeftY,parameterY:P.BrowLeftAngle,valuesX:[0,1],valuesY:[0,1],
   keyforms2d:[{offsets:zeros()},{offsets:zeros()},{offsets:zeros()},{offsets:[0,0,-1.4,0,0,0,0,0]}]};
 const browModel={version:1,name:"brow repair",canvas:{width:100,height:100},parameters:[P.BrowLeftY,P.BrowLeftAngle].map(id=>({id,min:0,max:1,default:0})),parts:[brow,otherBrow]};
 const browBefore=JSON.stringify(browModel),browReview=await reviewRigQuality(browModel,()=>{});
 assert.equal(browReview.issues.length,1);
 const browFixed=await repairGeneratedFace(browModel,browReview,new Set([brow.id]),()=>{});
 assert.ok(browFixed&&browFixed.review.issues.length===0);
 assert.equal(browFixed.changes[0].parameter,P.BrowLeftY);
 assert.equal(browFixed.changes[0].parameterY,P.BrowLeftAngle);
 assert.equal(browFixed.candidate.parts[1],otherBrow);
 assert.equal(browFixed.candidate.parts[0].mesh,brow.mesh);
 assert.deepEqual(browFixed.candidate.parts[0].warp2d.keyforms2d[0].offsets,zeros());
 assert.equal(JSON.stringify(browModel),browBefore);
 assert.equal(await repairGeneratedFace(browModel,browReview,new Set([otherBrow.id]),()=>{}),undefined);
 const wrongSide=structuredClone(browModel);
 wrongSide.parts[0].id="brow_R";wrongSide.parts.pop();
 assert.equal(await repairGeneratedFace(wrongSide,await reviewRigQuality(wrongSide,()=>{}),new Set(["brow_R"]),()=>{}),undefined);
 // Generated independent face interior: keep all indexed island
 // boundary vertices exactly, plus all unrelated channels and parts.
 const face=piece("face");face.deformer="headDeformer";
 face.mesh={vertices:[-.5,-.5,.5,-.5,.5,.5,-.5,.5,0,0],uvs:[0,1,1,1,1,0,0,0,.5,.5],indices:[0,1,4,1,2,4,2,3,4,3,0,4]};
 face.warps=[{parameter:P.AngleX,keyforms:[{value:-1,offsets:Array(10).fill(0)},{value:0,offsets:Array(10).fill(0)},{value:1,offsets:[0,0,0,0,0,0,0,0,.8,0]}]}];
 const faceModel={version:1,name:"face interior",canvas:{width:100,height:100},parameters:[{id:P.AngleX,min:-1,max:1,default:0}],parts:[face],deformers:[{id:"headDeformer",pivot:{x:0,y:0}}]};
 const faceBefore=JSON.stringify(faceModel),faceReview=await reviewRigQuality(faceModel,()=>{});
 assert.equal(faceReview.issues.length,1);
 const faceFixed=await repairGeneratedFace(faceModel,faceReview,new Set(["face"]),()=>{});
 assert.ok(faceFixed&&faceFixed.review.issues.length===0);
 assert.deepEqual(new Set(faceFixed.changes.flatMap(c=>c.vertices)),new Set([4]));
 const faceOut=faceFixed.candidate.parts[0];
 assert.equal(faceOut.mesh,face.mesh);
 assert.deepEqual(faceOut.warps[0].keyforms[2].offsets.slice(0,8),Array(8).fill(0));
 assert.ok(faceOut.warps[0].keyforms[2].offsets[8]>0&&faceOut.warps[0].keyforms[2].offsets[8]<.5);
 assert.deepEqual(faceOut.warps[0].keyforms[1].offsets,Array(10).fill(0));
 assert.equal(JSON.stringify(faceModel),faceBefore);
 assert.equal(await repairGeneratedFace(faceModel,faceReview,new Set(),()=>{}),undefined);
 const neck=structuredClone(faceModel);neck.parts[0].warps.push({parameter:P.Breath,keyforms:[{value:0,offsets:Array(10).fill(0)},{value:1,offsets:Array(10).fill(0)}]});
 neck.parameters.push({id:P.Breath,min:0,max:1,default:0});
 assert.equal(await repairGeneratedFace(neck,await reviewRigQuality(neck,()=>{}),new Set(["face"]),()=>{}),undefined);
 // The single mouth has a 1D form field and a separately authored
 // horizontal speech grid on the same form driver. Repair the grid
 // without touching the form channel, closure, visibility or neutral.
 const mouth=piece("mouth");mouth.deformer="mouthWarp";
 mouth.warps=[warp(P.MouthForm,.02)];
 mouth.warp2d={parameter:P.MouthOpen,parameterY:P.MouthForm,valuesX:[0,.5,1],valuesY:[-1,0,1],keyforms2d:Array.from({length:9},()=>({offsets:Array(8).fill(0)}))};
 mouth.warp2d.keyforms2d[8].offsets[2]=-1.4;
 mouth.bindings=[{parameter:P.MouthOpen,channel:"scaleY",from:0,to:.3}];
 const mouthModel={version:1,name:"single mouth speech",canvas:{width:100,height:100},parameters:[{id:P.MouthOpen,min:0,max:1,default:0},{id:P.MouthForm,min:-1,max:1,default:0}],parts:[mouth],deformers:[{id:"headDeformer",pivot:{x:0,y:0}},{kind:"warp",id:"mouthWarp",parent:"headDeformer",grid:{cols:1,rows:1,points:[-50,50,50,50,-50,-50,50,-50]}}]};
 const mouthBefore=JSON.stringify(mouthModel),mouthReview=await reviewRigQuality(mouthModel,()=>{});
 assert.equal(mouthReview.issues.length,1);
 const mouthFixed=await repairGeneratedFace(mouthModel,mouthReview,new Set(["mouth"]),()=>{});
 assert.ok(mouthFixed&&mouthFixed.review.issues.length===0);
 const mouthOut=mouthFixed.candidate.parts[0];
 assert.equal(mouthOut.warps,mouth.warps);assert.equal(mouthOut.bindings,mouth.bindings);assert.equal(mouthOut.mesh,mouth.mesh);
 assert.equal(mouthFixed.changes[0].parameter,P.MouthOpen);assert.equal(mouthFixed.changes[0].parameterY,P.MouthForm);
 for(let i=0;i<9;i++)if(i!==8)assert.deepEqual(mouthOut.warp2d.keyforms2d[i],mouth.warp2d.keyforms2d[i]);
 assert.equal(JSON.stringify(mouthModel),mouthBefore);
 const pairedMouth=structuredClone(mouthModel);pairedMouth.parts.push(piece("mouth_open"));
 assert.equal(await repairGeneratedFace(pairedMouth,await reviewRigQuality(pairedMouth,()=>{}),new Set(["mouth"]),()=>{}),undefined);
 const invalidSpeech=structuredClone(mouthModel);invalidSpeech.parts[0].warp2d.keyforms2d[8].offsets[3]=.01;
 assert.equal(await repairGeneratedFace(invalidSpeech,await reviewRigQuality(invalidSpeech,()=>{}),new Set(["mouth"]),()=>{}),undefined);
 // Paired and full lip-stack drawings share a synthetic faulty affine
 // horizontal speech field. Different crop widths and positions must
 // still use a single factor in canvas units.
 const {landParts}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/index.ts"));
 const {EditorDocument}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/index.ts"));
 const {parseIkiModel}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 for(const roles of [["mouth","mouth_open"],["mouth_inner","lip_upper","lip_lower","mouth_teeth","mouth_tongue"]]){
  const shared=structuredClone(mouthModel);
  shared.parts=roles.map((id,i)=>{
   const p=piece(id);p.deformer="mouthWarp";p.width=20-i*2;p.height=8;p.transform={x:i*.5,y:i-2};p.order=i;
   p.warps=[warp(P.MouthForm,.02),{parameter:P.MouthOpen,keyforms:[{value:0,offsets:Array(8).fill(0)},{value:1,offsets:Array(8).fill(0)}]}];
   p.warp2d=structuredClone(mouth.warp2d);
   p.warp2d.keyforms2d[8].offsets=p.mesh.vertices.map((v,k)=>k%2?0:-1.4*(p.transform.x+v*p.width)/p.width);
   if(id==="mouth_teeth"||id==="mouth_tongue")p.clip={masks:["mouth_inner"]};
   if(roles.length===2)p.bindings=[{parameter:P.MouthOpen,channel:"opacity",from:i,to:1-i}];
   return p;
  });
  const source=JSON.stringify(shared),review=await reviewRigQuality(shared,()=>{}),owned=new Set(roles);
  assert.ok(review.issues.length>0);
  const group=await repairGeneratedFace(shared,review,owned,()=>{});
  assert.ok(group&&group.review.issues.length===0);
  assert.deepEqual(new Set(group.ids),owned);
  assert.equal(JSON.stringify(shared),source);
  for(let i=0;i<roles.length;i++){
   const a=shared.parts[i],b=group.candidate.parts[i];
   assert.equal(b.mesh,a.mesh);assert.equal(b.warps,a.warps);assert.equal(b.clip,a.clip);assert.equal(b.bindings,a.bindings);
   for(let j=0;j<8;j++)assert.equal(b.warp2d.keyforms2d[j],a.warp2d.keyforms2d[j]);
   assert.deepEqual(b.warp2d.keyforms2d[8].offsets,a.warp2d.keyforms2d[8].offsets.map(v=>v===0?v:v*group.strength));
  }
  for(const form of [-1,0,1])assert.deepEqual(landParts(group.candidate,{[P.MouthOpen]:0,[P.MouthForm]:form},roles),landParts(shared,{[P.MouthOpen]:0,[P.MouthForm]:form},roles));
  const doc=new EditorDocument(parseIkiModel(shared));
  for(const p of group.candidate.parts)doc.findPart(p.id).warp2d=structuredClone(p.warp2d);
  const installed=parseIkiModel(JSON.parse(doc.serialize()));
  assert.deepEqual(installed,parseIkiModel(group.candidate));
  assert.equal((await reviewRigQuality(installed,()=>{})).issues.length,0);
  assert.equal(await repairGeneratedFace(shared,review,new Set(roles.slice(1)),()=>{}),undefined);
  const mismatch=structuredClone(shared);mismatch.parts[0].warp2d.keyforms2d[8].offsets[0]+=.2;
  assert.equal(await repairGeneratedFace(mismatch,await reviewRigQuality(mismatch,()=>{}),owned,()=>{}),undefined);
  const foreign=structuredClone(shared);foreign.parts.push(piece("external",{masks:[roles[0]]}));
  assert.equal(await repairGeneratedFace(foreign,await reviewRigQuality(foreign,()=>{}),owned,()=>{}),undefined);
 }
 // Three isolated mesh regions: two fold, one is healthy. The full
 // reviewer originally returns only the worst region of the same part.
 const multiRegion=structuredClone(model);
 const target=multiRegion.parts[2];
 target.mesh={vertices:[-.5,-.5,-.2,-.5,-.5,-.2,0,-.5,.3,-.5,0,-.2,-.5,.1,-.2,.1,-.5,.4],
   uvs:[0,1,.3,1,0,.7,.5,1,.8,1,.5,.7,0,.4,.3,.4,0,.1],indices:[0,1,2,3,4,5,6,7,8]};
 const rest=Array(18).fill(0),extreme=rest.slice();
 extreme[2]=-.42;extreme[8]=-.39;extreme[12]=extreme[14]=extreme[16]=.02;
 target.warps=[{parameter:P.EyeballX,keyforms:[{value:-1,offsets:rest.slice()},{value:0,offsets:rest.slice()},{value:1,offsets:extreme}]}];
 const regionBefore=JSON.stringify(multiRegion),regionReview=await reviewRigQuality(multiRegion,()=>{});
 assert.equal(regionReview.issues.length,1);
 const regions=await repairGeneratedFace(multiRegion,regionReview,new Set([target.id]),()=>{});
 assert.ok(regions&&regions.review.issues.length===0);
 assert.equal(regions.changes.length,2);
 assert.deepEqual(new Set(regions.changes.flatMap(c=>c.vertices)),new Set([0,1,2,3,4,5]));
 assert.deepEqual(regions.candidate.parts[2].warps[0].keyforms[2].offsets.slice(12),extreme.slice(12));
 assert.deepEqual(regions.candidate.parts[2].warps[0].keyforms[1].offsets,rest);
 assert.equal(regions.candidate.parts[2].mesh,target.mesh);
 assert.equal(regions.candidate.parts[0],multiRegion.parts[0]);
 assert.equal(regions.candidate.parts[1],multiRegion.parts[1]);
 assert.equal(JSON.stringify(multiRegion),regionBefore);
 }
 {
 const {repairGeneratedSeams,reviewSeamMotion,reviewInstalledGeneratedRig,seamLandingGap}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const {StandardParameter:P}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const mesh={vertices:[-.5,-.5,.5,-.5,-.5,.5,.5,.5],uvs:[0,1,1,1,0,0,1,0],indices:[0,1,2,1,3,2]};
 const part=(id,y)=>({id,width:20,height:20,order:0,color:[1,1,1,1],transform:{x:0,y},mesh:structuredClone(mesh)});
 const source=part("hair_front",0),target=part("extra_head_ribbon",-20);
 source.warps=[{parameter:P.AngleX,keyforms:[-1,0,1].map(value=>({value,offsets:Array.from({length:8},(_,i)=>i%2?0:.02*value)}))}];
 const model={version:1,name:"generated seam",canvas:{width:100,height:100},parameters:[{id:P.AngleX,min:-1,max:1,default:0}],parts:[source,target]};
 const contact={source:source.id,target:target.id,root:.25,x:0,y:-10,minX:-10,maxX:10};
 const old=JSON.stringify(model);
 const fixed=await repairGeneratedSeams(model,[contact],()=>{});
 assert.equal(fixed.repaired.length,1);assert.equal(fixed.repaired[0].links,2);
 assert.ok(fixed.review&&fixed.review.issues.length===0);
 assert.equal(await reviewInstalledGeneratedRig(structuredClone(fixed.candidate),fixed.candidate,fixed.review,()=>{}),fixed.review);
 const altered=structuredClone(fixed.candidate);altered.parts[1].warps=[];
 assert.notEqual(await reviewInstalledGeneratedRig(altered,fixed.candidate,fixed.review,()=>{}),fixed.review);
 assert.ok(fixed.repaired[0].before>.3&&fixed.repaired[0].after<.002);
 const result=fixed.candidate.parts[1];
 assert.equal(result.mesh,target.mesh);
 assert.deepEqual(result.warps[0].keyforms[2].offsets.slice(0,4),[0,0,0,0]);
 assert.equal(result.warps[0].keyforms[2].offsets[4],.02);
 assert.equal(fixed.candidate.parts[0],source);
 assert.equal(JSON.stringify(model),old);
 const stable=await repairGeneratedSeams(fixed.candidate,[contact],()=>{});
 assert.equal(stable.repaired.length,0);
 // Both isolated discrepancies remain inside the existing .06 px
 // tolerance. Their sum fails only at intermediate mixed head poses.
 const mixed=structuredClone(model);
 mixed.parameters.push({id:P.AngleY,min:-1,max:1,default:0});
 mixed.parts[0].warps=[P.AngleX,P.AngleY].map(parameter=>({parameter,keyforms:[-1,-.5,0,.5,1].map(value=>({value,offsets:Array.from({length:8},(_,i)=>i%2?0:Math.abs(value)===.5 ? .002 : 0)}))}));
 const links=[{source:0,target:2,weight:1},{source:1,target:3,weight:1}];
 for(const id of [P.AngleX,P.AngleY]){
  const single=reviewSeamMotion(mixed,source.id,target.id,[id],links);
  assert.ok(single.worst>.038&&single.worst<.042);
 }
 const both=reviewSeamMotion(mixed,source.id,target.id,[P.AngleX,P.AngleY],links);
 assert.ok(both.worst>.078&&both.worst<.082);
 assert.equal(Math.abs(both.worstPose[P.AngleX]),.5);assert.equal(Math.abs(both.worstPose[P.AngleY]),.5);
 // Compare the production seam sweep to independent one-shot engine
 // landing at every original isolated and mixed sample, in original order.
 const {landParts}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/index.ts"));
 const expectedPoses=[{}];
 const stops=[-1,-.75,-.5,-.25,0,.25,.5,.75,1];
 for(const id of [P.AngleX,P.AngleY])for(const value of stops)if(value!==0)expectedPoses.push({[id]:value});
 for(const x of [-1,-.5,.5,1])for(const y of [-1,-.5,.5,1])expectedPoses.push({[P.AngleX]:x,[P.AngleY]:y});
 let max=0,rest=0,worstPose={};
 for(const [i,pose] of expectedPoses.entries()){
  const points=landParts(mixed,pose,[source.id,target.id]);
  for(const link of links){
   const gap=seamLandingGap(points.get(source.id),points.get(target.id),link);
   if(i===0)rest=Math.max(rest,gap);
   if(gap>max){max=gap;worstPose=pose;}
  }
 }
 assert.deepEqual(both,{links:2,poses:expectedPoses.length,rest,worst:max,worstPose});
 // Count source geometry preparation on the real seam path, not a mock.
 const observed=structuredClone(mixed);let reads=0;
 const vertices=observed.parts[0].mesh.vertices;
 Object.defineProperty(observed.parts[0].mesh,"vertices",{get:()=>{reads++;return vertices;},enumerable:true});
 assert.deepEqual(reviewSeamMotion(observed,source.id,target.id,[P.AngleX,P.AngleY],links),both);
 const preparedReads=reads;
 reads=0;
 for(const pose of expectedPoses)landParts(observed,pose,[source.id,target.id]);
 assert.ok(preparedReads>0&&preparedReads<reads,"Seam preparation must not reread base mesh per pose");
 const mixedBefore=JSON.stringify(mixed);
 const corrected=await repairGeneratedSeams(mixed,[contact],()=>{});
 assert.equal(corrected.repaired.length,1);
 assert.equal(corrected.repaired[0].channels.length,1);
 assert.ok(corrected.repaired[0].after>.038&&corrected.repaired[0].after<.042);
 assert.equal(corrected.candidate.parts[0],mixed.parts[0]);
 assert.equal(corrected.candidate.parts[1].mesh,mixed.parts[1].mesh);
 assert.equal(corrected.candidate.parts[1].warps.length,1);
 assert.ok(corrected.candidate.parts[1].warps[0].keyforms.find(f=>f.value===0).offsets.every(v=>v===0));
 assert.equal(JSON.stringify(mixed),mixedBefore);
 assert.equal((await repairGeneratedSeams(corrected.candidate,[contact],()=>{})).repaired.length,0);
 const uncertain=structuredClone(mixed);uncertain.parts[1].clip={masks:[source.id]};
 const uncertainBefore=JSON.stringify(uncertain),refused=await repairGeneratedSeams(uncertain,[contact],()=>{});
 assert.equal(refused.repaired.length,0);assert.equal(refused.candidate,uncertain);assert.equal(JSON.stringify(uncertain),uncertainBefore);
 for(const c of [{...contact,y:-20},{...contact,minX:-1,maxX:1},{...contact,root:0}]){
  const rejected=await repairGeneratedSeams(model,[c],()=>{});
  assert.equal(rejected.repaired.length,0);assert.equal(rejected.candidate,model);
 }
 }
 {
 const {planGeneratedDrawOrder}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const {PoseDrawOrder}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/draw-order.ts"));
 const {parseIkiModel,StandardParameter:P}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const mesh={vertices:[-.5,-.5,.5,-.5,-.5,.5,.5,.5],uvs:[0,1,1,1,0,0,1,0],indices:[0,1,2,1,3,2]};
 const part=(id,x,order)=>({id,order,width:20,height:20,color:[1,1,1,1],transform:{x,y:0},mesh:structuredClone(mesh)});
 const face=part("face",0,0),a=part("hair_side_R",-15,1),b=part("hair_side_L",15,2),front=part("hair_front",0,3);
 b.warps=[{parameter:P.AngleX,keyforms:[{value:-30,offsets:Array(8).fill(0)},{value:0,offsets:Array(8).fill(0)},{value:30,offsets:[-1.2,0,-1.2,0,-1.2,0,-1.2,0]}]}];
 const model=parseIkiModel({version:1,name:"bilateral order",canvas:{width:100,height:100},parameters:[{id:P.AngleX,min:-30,max:30,default:0}],parts:[face,a,b,front]});
 const owned=new Set(["hair_side_L","hair_side_R"]),before=JSON.stringify(model);
 const updates=planGeneratedDrawOrder(model,owned);
 assert.deepEqual(updates.map(p=>p.id),["hair_side_R","hair_side_L"]);
 const candidate=parseIkiModel({...model,parts:model.parts.map(p=>({...p,orderTrack:updates.find(q=>q.id===p.id)?.track}))});
 const plan=new PoseDrawOrder(candidate.parts);let value=0;const read={get:()=>value};
 assert.deepEqual(plan.resolve(read),[0,1,2,3]);
 value=30;assert.deepEqual(plan.resolve(read),[0,2,1,3]);
 value=-30;assert.deepEqual(plan.resolve(read),[0,1,2,3]);
 value=0;assert.deepEqual(plan.resolve(read),[0,1,2,3]);
 assert.equal(JSON.stringify(model),before);
 assert.deepEqual(planGeneratedDrawOrder(model,new Set(["hair_side_L"])),[]);
 assert.deepEqual(planGeneratedDrawOrder(candidate,owned),[]);
 const separated=structuredClone(model);delete separated.parts[2].warps;
 assert.deepEqual(planGeneratedDrawOrder(separated,owned),[]);
 const intervening=structuredClone(model);intervening.parts[3].order=1.5;
 assert.deepEqual(planGeneratedDrawOrder(intervening,owned),[]);
 const restOverlap=structuredClone(model);restOverlap.parts[2].transform.x=0;
 assert.deepEqual(planGeneratedDrawOrder(restOverlap,owned),[]);
 const early=structuredClone(model);early.parts[2].warps[0].keyforms.splice(2,0,{value:1,offsets:[-1.2,0,-1.2,0,-1.2,0,-1.2,0]});
 assert.deepEqual(planGeneratedDrawOrder(early,owned),[]);
 // The endpoint can be separated while an authored middle key overlaps.
 const middle=structuredClone(model);
 middle.parts[2].warps[0].keyforms[2].offsets=Array(8).fill(0);
 middle.parts[2].warps[0].keyforms.splice(2,0,{value:13,offsets:[-1.2,0,-1.2,0,-1.2,0,-1.2,0]});
 assert.equal(planGeneratedDrawOrder(middle,owned).length,2);
 // A short early overlap between fixed sampling points must refuse the switch.
 const pulse=structuredClone(model);
 pulse.parts[2].warps[0].keyforms.splice(2,0,
  {value:.2,offsets:Array(8).fill(0)},
  {value:.4,offsets:[-1.2,0,-1.2,0,-1.2,0,-1.2,0]},
  {value:.6,offsets:Array(8).fill(0)});
 assert.deepEqual(planGeneratedDrawOrder(pulse,owned),[]);
 // Mirror geometry and authored yaw to exercise signed sampling.
 const mirror=structuredClone(middle);
 for(const p of mirror.parts){p.transform.x=-p.transform.x;for(const w of p.warps??[]){w.keyforms=w.keyforms.map(k=>({value:-k.value,offsets:k.offsets.map((v,i)=>i%2?v:-v)})).reverse();}}
 const reverse=planGeneratedDrawOrder(mirror,owned);
 assert.equal(reverse.length,2);
 const reverseModel=parseIkiModel({...mirror,parts:mirror.parts.map(p=>({...p,orderTrack:reverse.find(q=>q.id===p.id)?.track}))});
 const reverseOrder=new PoseDrawOrder(reverseModel.parts);
 value=-13;assert.deepEqual(reverseOrder.resolve(read),[0,2,1,3]);
 value=0;assert.deepEqual(reverseOrder.resolve(read),[0,1,2,3]);
 const masked=structuredClone(model);masked.parts[3].clip={masks:["hair_side_L"]};
 assert.deepEqual(planGeneratedDrawOrder(masked,owned),[]);
 }
 {
 const {reviewRigQuality,repairGeneratedRig,reviewInstalledGeneratedRig}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const {StandardParameter:P}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const mesh={vertices:[-.5,-.5,.5,-.5,-.5,.5,.5,.5],uvs:[0,1,1,1,0,0,1,0],indices:[0,1,2,1,3,2]};
 const part=(id,x,clip)=>({id,width:20,height:20,order:0,color:[1,1,1,1],transform:{x,y:0},mesh:structuredClone(mesh),...(clip?{clip}:{})});
 const white=part("eye_L",0),iris=part("iris_L",0,{masks:["eye_L"]}),pupil=part("pupil_L",0,{masks:["iris_L"],nested:true}),ribbon=part("extra_head_ribbon",40),nose=part("nose",0);
 const sway="SbrSway_"+ribbon.id;
 const warp=(parameter,dx)=>({parameter,keyforms:[{value:-1,offsets:Array(8).fill(0)},{value:0,offsets:Array(8).fill(0)},{value:1,offsets:[0,0,dx,0,0,0,0,0]}]});
 pupil.warps=[warp(P.EyeballX,-1.4),warp("unrelated",0)];
 ribbon.warps=[warp(sway,-1.4)];
 const model={version:1,name:"mixed repair",canvas:{width:100,height:100},parameters:[P.EyeballX,sway,"unrelated",P.AngleX].map(id=>({id,min:-1,max:1,default:0})),parts:[white,iris,pupil,ribbon,nose],physics:[{id:"sbrSpring_"+ribbon.id,input:{parameter:P.AngleX,weight:1,mode:"lag"},output:{parameter:sway,scale:.75},mass:1,stiffness:60,damping:7}]};
 const before=JSON.stringify(model),review=await reviewRigQuality(model,()=>{});
 assert.equal(review.issues.length,2);
 const faces=new Set(["eye_L","iris_L","pupil_L","nose"]),sw= new Set([ribbon.id]);
 const repaired=await repairGeneratedRig(model,review,sw,faces,()=>{});
 assert.ok(repaired&&repaired.sway&&repaired.face&&repaired.review.issues.length===0);
 assert.deepEqual(new Set(repaired.ids),new Set(["pupil_L",ribbon.id]));
 assert.equal(repaired.candidate.parts[0],white);assert.equal(repaired.candidate.parts[1],iris);assert.equal(repaired.candidate.parts[4],nose);
 assert.equal(repaired.candidate.parts[2].clip,pupil.clip);assert.equal(repaired.candidate.parts[2].warps[1],pupil.warps[1]);
 assert.equal(repaired.candidate.parts[3].mesh,ribbon.mesh);assert.equal(repaired.candidate.physics,model.physics);
 // Mimic the final document installation using the existing editor,
 // roundtrip and independently validate before reusing the successful proof.
 const {EditorDocument}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/index.ts"));
 const {parseIkiModel}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const canonical=parseIkiModel(repaired.candidate);
 const proof=await reviewRigQuality(canonical,()=>{});
 assert.equal(proof.issues.length,0);
 const doc=new EditorDocument(parseIkiModel(model));
 for(const id of repaired.ids){
  const next=canonical.parts.find(p=>p.id===id);
  doc.findPart(id).warps=structuredClone(next.warps);
 }
 const installed=parseIkiModel(JSON.parse(doc.serialize()));
 assert.deepEqual(installed,canonical);
 const log=[];
 assert.equal(await reviewInstalledGeneratedRig(installed,canonical,proof,v=>log.push(v)),proof);
 assert.ok(log.some(v=>v.includes("poses reused")));
 const changed=structuredClone(installed);
 changed.parts.find(p=>p.id===pupil.id).warps[0]=structuredClone(pupil.warps[0]);
 const rechecked=await reviewInstalledGeneratedRig(changed,canonical,proof,()=>{});
 assert.notEqual(rechecked,proof);assert.ok(rechecked.issues.length>0);
 const renamed=structuredClone(installed);renamed.name+=" changed";
 const independent=await reviewInstalledGeneratedRig(renamed,canonical,proof,()=>{});
 assert.notEqual(independent,proof);assert.equal(independent.issues.length,0);
 assert.notEqual(await reviewInstalledGeneratedRig(installed,canonical,undefined,()=>{}),proof);
 assert.equal(JSON.stringify(model),before);
 assert.equal(await repairGeneratedRig(model,review,new Set(),faces,()=>{}),undefined);
 assert.equal(await repairGeneratedRig(model,{...review,details:[]},sw,faces,()=>{}),undefined);
 assert.equal(await repairGeneratedRig(model,review,sw,new Set([...faces,ribbon.id]),()=>{}),undefined);
 const unsupported=structuredClone(model);unsupported.parts[4].warps=[warp("unrelated",-1.4)];
 const unsupportedReview=await reviewRigQuality(unsupported,()=>{}),original=JSON.stringify(unsupported);
 assert.equal(unsupportedReview.issues.length,3);
 assert.equal(await repairGeneratedRig(unsupported,unsupportedReview,sw,faces,()=>{}),undefined);
 assert.equal(JSON.stringify(unsupported),original);
 }
 {
 const {summarizePreviewPixels}=await vite.ssrLoadModule("/src/sbr-review-framing.ts");
 const pixels=new Uint8Array(4*3*3);
 assert.deepEqual(summarizePreviewPixels(pixels,3,3),{visible:0,edge:0});
 pixels[4*4+3]=255;pixels[3]=1;
 assert.deepEqual(summarizePreviewPixels(pixels,3,3),{visible:2,edge:1});
 assert.throws(()=>summarizePreviewPixels(pixels,4,3));
 }
 {
 const {previewRegionBounds,preparePreviewRegionBounds,summarizePreviewRegion,expressionRegionComparison}=await vite.ssrLoadModule("/src/sbr-review-framing.ts");
 const part=(id,x,y)=>({id,width:2,height:2,order:0,color:[1,1,1,1],transform:{x,y}});
 const model={version:1,name:"region proof",canvas:{width:10,height:10},parameters:[],parts:[part("face",0,0),part("eye_L",2,2),part("mouth",0,-2),part("hair_front",0,3)]};
 const regions=previewRegionBounds(model,{}, {x:0,y:0,width:8,height:8},8,8);
 assert.deepEqual(regions.find(r=>r.name==="eye_L").bounds,{x0:5,y0:1,x1:7,y1:3});
 assert.deepEqual(regions.find(r=>r.name==="mouth").bounds,{x0:3,y0:5,x1:5,y1:7});
 assert.equal(regions.some(r=>r.name==="eye_R"),false);
 model.parameters.push({id:"move",min:-1,max:1,default:0});
 model.parts[1].bindings=[{parameter:"move",channel:"translateX",from:-2,to:2}];
 const region=preparePreviewRegionBounds(model),view={x:0,y:0,width:8,height:8};
 for(const pose of [{move:1},{move:-1},{},{move:NaN},{move:10}])
  assert.deepEqual(region(pose,view,8,8),previewRegionBounds(model,pose,view,8,8));
 assert.deepEqual(region({},view,8,8),regions);
 const before=new Uint8Array(400),after=new Uint8Array(400),box={x0:2,y0:2,x1:4,y1:4};
 const i=(2*10+2)*4;before[i+3]=255;after.set(before);after[i]=200;
 const row=summarizePreviewRegion(after,10,10,"eye_L",box,before,box);
 assert.equal(row.pixels,4);assert.equal(row.visible,1);assert.equal(row.solid,1);assert.equal(row.changed,1);assert.equal(row.comparisonPixels,1);
 assert.equal(summarizePreviewRegion(before,10,10,"eye_L",box,before,box).changed,0);
 const transparent=new Uint8Array(400);transparent[i]=255;
 assert.equal(summarizePreviewRegion(transparent,10,10,"eye_L",box,new Uint8Array(400),box).changed,0);
 assert.equal(summarizePreviewRegion(after,10,10,"edge",{x0:-1,y0:0,x1:2,y1:2}).clipped,true);
 assert.equal(summarizePreviewRegion(after,10,10,"edge",{x0:11,y0:0,x1:12,y1:2}).pixels,0);
 assert.ok(expressionRegionComparison("blink","eye_L"));assert.ok(expressionRegionComparison("mouth_open","mouth"));assert.ok(!expressionRegionComparison("yaw_left","eye_L"));
 }
 {
 const {summarizeLayerEvidence,layerEvidenceTargets}=await vite.ssrLoadModule("/src/sbr-review-framing.ts");
 const pixels=(n,color=200)=>{const a=new Uint8Array(32*4);for(let i=0;i<n;i++){a[i*4]=color;a[i*4+3]=255;}return a;};
 const raw=pixels(24),masked=pixels(16),full=pixels(32),omitted=pixels(32,0);
 const partial=summarizeLayerEvidence("neutral","iris_L",raw,masked,full,omitted);
 assert.deepEqual([partial.rawPixels,partial.maskedPixels,partial.maskReducedPixels,partial.effectPixels,partial.observation],[24,16,8,16,"partial_mask"]);
 assert.equal(summarizeLayerEvidence("neutral","iris_L",raw,pixels(0),full,omitted).observation,"fully_masked");
 assert.equal(summarizeLayerEvidence("neutral","iris_L",raw,raw,full,full).observation,"no_detectable_effect");
 assert.equal(summarizeLayerEvidence("neutral","iris_L",pixels(0),pixels(0),full,full).observation,"no_raw_coverage");
 assert.equal(summarizeLayerEvidence("neutral","iris_L",pixels(1),pixels(1),full,omitted).observation,"insufficient_resolution");
 assert.throws(()=>summarizeLayerEvidence("neutral","iris_L",raw,masked,full,new Uint8Array(4)));
 const m={parts:["iris_L","pupil_L","iris_R","hair_front","hair_back"].map(id=>({id}))};
 assert.deepEqual(layerEvidenceTargets(m,"neutral"),["pupil_L","iris_R","hair_front","hair_back"]);
 assert.deepEqual(layerEvidenceTargets(m,"yaw_left"),["pupil_L"]);
 assert.deepEqual(layerEvidenceTargets(m,"blink"),[]);
 }
 {
 const {previewPixelDifference,planVisualOrderFallback}=await vite.ssrLoadModule("/src/sbr-review-framing.ts");
 const {StandardParameter:P}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const track=offset=>({parameter:P.AngleX,stops:[{value:-30,offset:0},{value:0,offset:0},{value:3.75,offset},{value:30,offset}]});
 const model={parameters:[{id:P.AngleX,min:-30,max:30,default:0},{id:P.AngleY,min:-30,max:30,default:0}],parts:[{id:"hair_side_R",order:0,orderTrack:track(1)},{id:"hair_side_L",order:1,orderTrack:track(-1)}]};
 const original=JSON.stringify(model),poses=[];
 const proposal=planVisualOrderFallback(model,(ids,pose)=>{poses.push(pose);const changed=pose[P.AngleX]>0&&pose[P.AngleX]<3&&pose[P.AngleY]===-30?20:0;return {changed,exact:changed};});
 assert.deepEqual(proposal.ids,["hair_side_R","hair_side_L"]);
 assert.equal(proposal.switchDifference,20);assert.equal(proposal.matchedPoses,9);
 assert.equal(proposal.switchPose[P.AngleY],-30);
 assert.equal(JSON.stringify(model),original);
 assert.equal(planVisualOrderFallback(model,()=>({changed:0,exact:0})),undefined);
 assert.equal(planVisualOrderFallback(model,()=>({changed:20,exact:20})),undefined);
 // Existing switch is useful at intermediate yaw despite equal full
 // turn pixels. Even a one-pixel difference prevents removal.
 for(const [yaw,pitch] of [[7.5,undefined],[15,undefined],[15,-30],[15,30]]){
  assert.equal(planVisualOrderFallback(model,(_ids,pose)=>{
   const early=pose[P.AngleX]>0&&pose[P.AngleX]<3&&pose[P.AngleY]===-30;
   const preserve=pose[P.AngleX]===yaw&&pose[P.AngleY]===pitch;
   return {changed:early?20:0,exact:early?20:preserve?1:0};
  }),undefined);
 }
 assert.ok(poses.some(p=>p[P.AngleX]===15&&p[P.AngleY]===30));
 const modified=structuredClone(model);modified.parts[0].orderTrack.stops[2].value=5;
 assert.equal(planVisualOrderFallback(modified,()=>({changed:20,exact:20})),undefined);
 const protectedModel=structuredClone(model);protectedModel.parts[0].clip={masks:["hair_side_L"]};
 assert.equal(planVisualOrderFallback(protectedModel,()=>({changed:20,exact:20})),undefined);
 assert.deepEqual(previewPixelDifference([200,0,0,0],[0,0,0,0]),{changed:0,exact:0});
 assert.deepEqual(previewPixelDifference([200,0,0,255],[0,0,0,255]),{changed:1,exact:1});
 assert.deepEqual(previewPixelDifference([201,0,0,255],[200,0,0,255]),{changed:0,exact:1});
 assert.throws(()=>previewPixelDifference([0],[0]));
 {
 const {readNeutralBaseline,summarizePreviewRegion,summarizeLayerEvidence,measureMaskFallback,gazeCompositeEvidence}=await vite.ssrLoadModule("/src/sbr-review-framing.ts");
 // Only an empty unmodified baseline request can reuse the prior pixels.
 const neutral=new Uint8ClampedArray([0,0,0,255]),fresh=new Uint8ClampedArray([1,0,0,255]);
 let calls=0;const read=()=>{calls++;return fresh;};
 assert.equal(readNeutralBaseline({},neutral,read),neutral);assert.equal(calls,0);
 assert.equal(readNeutralBaseline({x:0},neutral,read),fresh);
 assert.equal(readNeutralBaseline({x:1e-12},neutral,read),fresh);
 assert.equal(readNeutralBaseline({},undefined,read),fresh);assert.equal(calls,3);
 // Compare every public metric to the previous per-channel predicates.
 const exact=(a,b,i)=>a[i+3]!==b[i+3]||[0,1,2].some(k=>a[i+k]*a[i+3]!==b[i+k]*b[i+3]);
 const changed=(a,b,i)=>Math.abs(a[i+3]-b[i+3])>=12||[0,1,2].some(k=>Math.abs(a[i+k]*a[i+3]-b[i+k]*b[i+3])>=12*255);
 let seed=0x43821;
 const bytes=()=>Uint8ClampedArray.from({length:16*16*4},()=>{seed=(Math.imul(seed,1664525)+1013904223)>>>0;return seed>>>24;});
 for(let pass=0;pass<24;pass++){
  const a=bytes(),b=bytes(),eye=bytes(),raw=bytes(),masked=bytes();
  // Force exact and threshold boundary cases amid the seeded data.
  a.set([200,0,0,0,0,0,0,255,0,0,0,255,10,20,30,128,10,20,30,0]);
  b.set([0,0,0,0,11,0,0,255,12,0,0,255,10,20,30,128,10,20,30,12]);
  let n=0,e=0,visible=0,outside=0,alphaChanged=0,gained=0,lost=0,maskOutside=0,unrelated=0,effect=0,rawCount=0,maskedCount=0,reduced=0;
  for(let i=0;i<a.length;i+=4){
   if(a[i+3]||b[i+3])visible++;
   if(exact(a,b,i)){e++;if(!eye[i+3])outside++;}
   if(changed(a,b,i))n++;
   if(a[i+3]!==b[i+3])alphaChanged++;
   const x=raw[i+3],y=masked[i+3];
   if(y>=16&&x<16)gained++;
   if(y>0&&y>x&&!eye[i+3])maskOutside++;
   if(y<x)lost++;
   if(exact(a,b,i)&&y<=x)unrelated++;
   if(x>=16)rawCount++;
   if(y>=16)maskedCount++;
   if(x>=16&&x-y>=16)reduced++;
   if(y>=16&&changed(a,b,i))effect++;
  }
  assert.deepEqual(previewPixelDifference(a,b),{changed:n,exact:e});
  assert.deepEqual(gazeCompositeEvidence(a,b,eye),{changed:n,outside,alphaChanged});
  assert.deepEqual(measureMaskFallback(raw,masked,eye,a,b),{gained,outside:maskOutside,lost,changed:n,unrelated,alphaChanged});
  const layer=summarizeLayerEvidence("neutral","iris_L",raw,masked,a,b);
  assert.deepEqual([layer.rawPixels,layer.maskedPixels,layer.maskReducedPixels,layer.effectPixels],[rawCount,maskedCount,reduced,effect]);
  const box={x0:0,y0:0,x1:16,y1:16},region=summarizePreviewRegion(a,16,16,"eye_L",box,b,box);
  assert.equal(region.changed,n);assert.equal(region.comparisonPixels,visible);
 }
 }
 }
 {
 const {measureMaskFallback,planVisualMaskFallback}=await vite.ssrLoadModule("/src/sbr-review-framing.ts");
 const rgba=(n,c=20,a=255)=>{const p=new Uint8Array(32*4);for(let i=0;i<n;i++){p[i*4]=c;p[i*4+3]=a;}return p;};
 const empty=rgba(0),restored=rgba(20),iris=rgba(20,30,100),full=rgba(32,100),next=rgba(32,100);
 for(let i=0;i<20;i++)next[i*4]=20;
 const good=measureMaskFallback(empty,restored,iris,full,next);
 assert.deepEqual(good,{gained:20,outside:0,lost:0,changed:20,unrelated:0,alphaChanged:0});
 assert.equal(measureMaskFallback(empty,restored,rgba(19),full,next).outside,1);
 const leak=next.slice();leak[31*4]=0;assert.equal(measureMaskFallback(empty,restored,iris,full,leak).unrelated,1);
 const part=(id,clip)=>({id,mesh:{},...(clip?{clip}:{})});
 const model={parts:[part("eye_L"),part("iris_L",{masks:["eye_L"]}),part("pupil_L",{masks:["iris_L"],nested:true})]};
 const report={layers:[{pose:"neutral",id:"pupil_L",maskedPixels:20,effectPixels:20},{pose:"yaw_left",id:"pupil_L",observation:"fully_masked",rawPixels:20}]};
 const poses=["neutral","yaw_left","yaw_right","blink","mouth_open"].map((name,i)=>({name,pose:{p:i}}));
 const before=JSON.stringify(model),result=planVisualMaskFallback(model,report,poses,(id,iris,pose,affected)=>affected?good:{exact:0});
 assert.deepEqual(result,{id:"pupil_L",mask:"eye_L",pose:"yaw_left",gained:20,changed:20,matchedPoses:4});
 assert.equal(planVisualMaskFallback(model,report,poses,(id,iris,pose,affected)=>affected?{...good,outside:1}:{exact:0}),undefined);
 assert.equal(planVisualMaskFallback(model,report,poses,(id,iris,pose,affected)=>affected?good:{exact:1}),undefined);
 assert.equal(planVisualMaskFallback(model,report,poses.filter(p=>p.name!=="blink"),()=>good),undefined);
 assert.equal(planVisualMaskFallback({...model,parts:[...model.parts,part("highlight_L",{masks:["pupil_L"]})]},report,poses,()=>good),undefined);
 assert.equal(JSON.stringify(model),before);
 }
 {
 const {gazeCompositeEvidence,planVisualMotionFallback}=await vite.ssrLoadModule("/src/sbr-review-framing.ts");
 const {StandardParameter:P}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const rgba=(n,c=20)=>{const p=new Uint8Array(32*4);for(let i=0;i<n;i++){p[i*4]=c;p[i*4+3]=255;}return p;};
 const full=rgba(32,100),changed=full.slice();for(let i=0;i<20;i++)changed[i*4]=20;
 assert.deepEqual(gazeCompositeEvidence(full,changed,rgba(20)),{changed:20,outside:0,alphaChanged:0});
 assert.equal(gazeCompositeEvidence(full,changed,rgba(19)).outside,1);
 const part=(id,clip,share=1)=>({id,mesh:{},...(clip?{clip,bindings:[{parameter:P.EyeballX,channel:"translateX",from:-4*share,to:4*share},{parameter:P.EyeballY,channel:"translateY",from:-2,to:2}]}:{})});
 const model={parameters:[{id:P.EyeballX,min:-1,max:1,default:0}],parts:[part("eye_L"),part("iris_L",{masks:["eye_L"]}),part("pupil_L",{masks:["iris_L"],nested:true}),part("highlight_L",{masks:["iris_L"],nested:true},.5)]};
 const report={layers:[{pose:"neutral",id:"pupil_L",maskedPixels:20,effectPixels:20}]},poses=[{name:"neutral",pose:{}},{name:"blink",pose:{blink:1}}];
 const initial=JSON.stringify(model);
 const read=(pose,layer,updates)=>{
  if(layer?.id==="eye_L")return rgba(20);
  if(layer?.mode==="raw")return rgba(20);
  if(layer?.mode==="omit")return full;
  if(layer?.mode==="isolated")return pose[P.EyeballX]===-1&&!updates?rgba(0):rgba(20);
  return pose[P.EyeballX]===-1&&updates?changed:full;
 };
 const proposal=planVisualMotionFallback(model,report,poses,read);
 // Baseline synthetic evidence preserves the blink silhouette when
 // gaze is active. A faulty candidate that reveals a closed eye must
 // not be accepted, even when the isolated endpoint improves.
 assert.equal(proposal,undefined);
 const safeRead=(pose,layer,updates)=>{
  if(pose.blink&&layer?.mode==="isolated"&&layer.id!=="eye_L")return rgba(0);
  if(pose.blink&&!layer)return full;
  return read(pose,layer,updates);
 };
 const accepted=planVisualMotionFallback(model,report,poses,safeRead);
 assert.ok(accepted);assert.equal(accepted.strength,.75);assert.equal(accepted.gained,20);assert.equal(accepted.matchedPoses,7);
 assert.equal(planVisualMotionFallback(model,report,poses,(pose,layer,updates)=>{
  if(pose[P.EyeballX]===.5&&layer?.mode==="isolated"&&layer.id==="pupil_L"&&updates)return rgba(19);
  return safeRead(pose,layer,updates);
 }),undefined);
 const turned=[...poses,{name:"yaw_left",pose:{[P.AngleX]:-30}},{name:"yaw_right",pose:{[P.AngleX]:30}}];
 const turnedResult=planVisualMotionFallback(model,report,turned,safeRead);
 assert.ok(turnedResult);assert.equal(turnedResult.matchedPoses,13);
 assert.equal(planVisualMotionFallback(model,report,turned,(pose,layer,updates)=>{
  if(pose[P.AngleX]===30&&pose[P.EyeballX]===1&&layer?.mode==="isolated"&&layer.id==="pupil_L"&&updates)return rgba(19);
  return safeRead(pose,layer,updates);
 }),undefined);
 assert.deepEqual(accepted.updates.map(u=>u.bindings[0].to),[3,3,1.5]);
 assert.equal(accepted.updates[0].bindings[1],model.parts[1].bindings[1]);assert.equal(JSON.stringify(model),initial);
 assert.equal(planVisualMotionFallback(model,report,poses,()=>rgba(20)),undefined);
 assert.equal(planVisualMotionFallback(model,report,poses,(p,l,u)=>l?.id==="eye_L"?rgba(19):read(p,l,u)),undefined);
 assert.equal(planVisualMotionFallback(model,report,poses.filter(p=>p.name!=="blink"),read),undefined);
 }
 {
 const {generatedTransitionClip,generatedTransitionFrames,transitionReviewFrames}=await vite.ssrLoadModule("/src/sbr-review-framing.ts");
 const {StandardParameter:P}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const parameter=(id,min,max,def)=>({id,min,max,default:def});
 const model={parameters:[parameter(P.AngleX,-30,30,0),parameter("ParamEyeLOpen",0,1,1),parameter(P.MouthOpen,0,1,0),parameter(P.BodyAngleX,-10,10,0),parameter(P.EyeballX,-1,1,0)],parts:[],physics:[{output:{parameter:P.BodyAngleX}}],physicsChains:[{segments:[{output:{parameter:P.EyeballX}}]}]};
 const before=JSON.stringify(model),clip=generatedTransitionClip(model);
 assert.ok(clip);assert.equal(clip.duration,2);assert.deepEqual(clip.curves.map(c=>c.parameter),[P.AngleX,"ParamEyeLOpen",P.MouthOpen]);
 assert.deepEqual(clip.curves[0].keys,[[0,0],[.4,24],[.8,12],[1.2,-24],[2,0]]);
 assert.equal(clip.curves[1].keys[2][1],0);assert.equal(clip.curves[2].keys[3][1],.85);
 assert.equal(generatedTransitionClip({parameters:[],parts:[]}),undefined);
 assert.deepEqual([...generatedTransitionFrames],[0,24,48,72,96,120,144,168]);
 assert.deepEqual(transitionReviewFrames(clip),[0,24,36,39,42,45,48,51,54,60,72,96,120,144,168]);
 assert.deepEqual(transitionReviewFrames({...clip,curves:clip.curves.filter(c=>c.parameter!=="ParamEyeLOpen")}),[...generatedTransitionFrames]);
 assert.deepEqual(clip.curves[1].keys,[[0,1],[.6,1],[.7,0],[.85,1],[2,1]]);
 assert.equal(clip.fadeOut,.2);
 assert.equal(JSON.stringify(model),before);
 // Actual Iki motion, not a second curve simulator: observe the two
 // eyelids at the event-focused samples while the mouth remains active.
 const {IkiMotion,ParameterStore}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/index.ts"));
 const runtimeModel={version:1,name:"blink transition",canvas:{width:100,height:100},
  parameters:[parameter(P.AngleX,-30,30,0),parameter("ParamEyeLOpen",0,1,1),parameter("ParamEyeROpen",0,1,1),parameter(P.MouthOpen,0,1,0)],parts:[]};
 const runtimeClip=generatedTransitionClip(runtimeModel);
 assert.deepEqual(runtimeClip.curves.find(c=>c.parameter==="ParamEyeROpen").keys,[[0,1],[.7,1],[.8,0],[.9,1],[2,1]]);
 const store=new ParameterStore(runtimeModel.parameters);
 const motion=new IkiMotion({...runtimeModel,motions:{sbr_test:[runtimeClip]}},id=>store.get(id),(id,v)=>store.set(id,v));
 assert.ok(motion.setLoop("Idle"));assert.ok(motion.playMotion("sbr_test",0));
 const observed=new Map(),frames=new Set(transitionReviewFrames(runtimeClip));
 for(let i=0;i<=60;i++){
  motion.update(1+i*1000/60);
  if(frames.has(i))observed.set(i,[store.get("ParamEyeLOpen"),store.get("ParamEyeROpen"),store.get(P.MouthOpen)]);
 }
 const near=(a,b)=>assert.ok(Math.abs(a-b)<1e-6,JSON.stringify({a,b}));
 near(observed.get(39)[0],.5);near(observed.get(39)[1],1);
 near(observed.get(42)[0],0);near(observed.get(42)[1],1);
 near(observed.get(45)[0],1/3);near(observed.get(45)[1],.5);
 near(observed.get(48)[0],2/3);near(observed.get(48)[1],0);
 near(observed.get(54)[0],1);near(observed.get(54)[1],1);
 for(const i of [39,42,45,48,51,54])assert.ok(observed.get(i)[2]>0);
 }
 {
 const {ParameterStore,ParameterSnapshot}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/parameter-store.ts"));
 const params=new ParameterStore(["x","y","other"].map(id=>({id,min:-1,max:1,default:0})));
 const snapshot=new ParameterSnapshot(["x","y","x"]),constant=new ParameterSnapshot([]);
 assert.equal(snapshot.matches(params),false);assert.equal(constant.matches(params),false);
 snapshot.record(params);constant.record(params);
 params.set("other",1);assert.equal(snapshot.matches(params),true);
 params.set("x",Number.EPSILON);assert.equal(snapshot.matches(params),false);
 snapshot.record(params);params.set("x",Number.EPSILON);assert.equal(snapshot.matches(params),true);
 params.set("y",2);assert.equal(snapshot.matches(params),false);
 snapshot.record(params);params.set("y",99);assert.equal(snapshot.matches(params),true);
 params.set("y",NaN);assert.equal(snapshot.matches(params),true);
 params.reset();assert.equal(snapshot.matches(params),false);assert.equal(constant.matches(params),true);
 }
 {
 const {packAtlas}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/atlas.ts"));
 const sources=[{id:"a",width:100,height:100},{id:"b",width:20,height:100},{id:"c",width:100,height:100}];
 const before=JSON.stringify(sources),legacy=packAtlas(sources,2,4096),tight=packAtlas(sources,2,4096,true);
 assert.equal(legacy.pageWidth*legacy.pageHeight,25296);
 assert.equal(tight.pageWidth*tight.pageHeight,23052);
 const verify=(layout,rows,side)=>{
  assert.ok(layout.pageWidth<=side&&layout.pageHeight<=side);
  assert.equal(layout.placements.length,rows.length);
  for(const p of layout.placements){
   const src=rows.find(s=>s.id===p.id);
   assert.equal(p.width,src.width);assert.equal(p.height,src.height);
   assert.ok(p.x>=0&&p.y>=0&&p.x+p.width+2<=layout.pageWidth&&p.y+p.height+2<=layout.pageHeight);
   for(const q of layout.placements)if(p!==q)assert.ok(p.x+p.width+2<=q.x||q.x+q.width+2<=p.x||p.y+p.height+2<=q.y||q.y+q.height+2<=p.y);
  }
 };
 verify(tight,sources,4096);
 assert.deepEqual(packAtlas([...sources].reverse(),2,4096,true),tight);
 assert.equal(JSON.stringify(sources),before);
 const hd=[{id:"face",width:2048,height:3072},{id:"eye",width:560,height:420},{id:"hair",width:1200,height:3072},{id:"mouth",width:500,height:320}];
 const high=packAtlas(hd,2,4096,true);verify(high,hd,4096);
 const normal=packAtlas(hd,2,4096);
 if(normal.pageWidth<=4096&&normal.pageHeight<=4096)assert.ok(high.pageWidth*high.pageHeight<=normal.pageWidth*normal.pageHeight);
 // No valid shelf fit: retain the host's existing split/refusal signal.
 const huge=[{id:"a",width:4000,height:4000},{id:"b",width:4000,height:4000}];
 const split=packAtlas(huge,2,4096,true);assert.ok(split.pageWidth>4096||split.pageHeight>4096);
 // Actual pinned packer plus Creator page planner. A dedicated texture
 // uses the full page without changing its source dimensions or UV inset.
 const {planPages}=await vite.ssrLoadModule("/src/atlas-plan.mjs");
 const {uvRectFor}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/atlas.ts"));
 const edge=[{id:"full",width:4096,height:64},{id:"other",width:24,height:24}];
 const planned=planPages(edge,(rows,pad,side)=>packAtlas(rows,pad,side,true),2,4096,4096*64+26*26,2);
 assert.equal(planned.pages.length,2);
 const page=planned.pages.find(p=>p.placements[0].id==="full");
 assert.equal(page.padding,0);assert.equal(page.pageWidth,4096);assert.equal(page.pageHeight,64);
 const uv=uvRectFor(page.placements[0],{width:page.pageWidth,height:page.pageHeight});
 assert.equal(uv.x,.5/4096);assert.equal(uv.y,.5/64);
 assert.equal(uv.width,4095/4096);assert.equal(uv.height,63/64);
 const fractional=[{id:"a",width:5.5,height:6},{id:"b",width:3,height:8}];
 assert.deepEqual(packAtlas(fractional,2,20,true),packAtlas(fractional,2,20));
 }
 {
 const {EditorDocument}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/document.ts"));
 const doc=new EditorDocument({version:1,name:"Texture staging proof",canvas:{width:16,height:16},parameters:[],parts:[]});
 const asset={sha256:"a".repeat(64),width:2,height:2,blob:new Blob([new Uint8Array(64)],{type:"image/png"})};
 const key="sbr-texture:"+asset.sha256;
 assert.throws(()=>doc.withLocalTexture(asset,source=>{assert.equal(source,key);assert.ok(doc.localTexture(key));throw Error("Rejected edit");}),/Rejected edit/);
 assert.equal(doc.localTexture(key),undefined);
 doc.retainLocalTexture(asset);
 assert.throws(()=>doc.withLocalTexture(asset,()=>{throw Error("Rejected existing");}),/Rejected existing/);
 assert.ok(doc.localTexture(key),"Previously retained texture must survive failure");
 const next={...asset,sha256:"b".repeat(64)};
 const source=doc.withLocalTexture(next,s=>{doc.getModel().textures=[{source:s}];return s;});
 assert.ok(doc.localTexture(source));assert.equal(doc.getModel().textures[0].source,source);
 }
 {
 const {EditorDocument}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/document.ts"));
 const asset=id=>({sha256:id.repeat(64),width:2,height:2,blob:new Blob([new Uint8Array(64)],{type:"image/png"})});
 const doc=new EditorDocument({version:1,name:"History branch proof",canvas:{width:16,height:16},parameters:[],parts:[]});
 const first=doc.retainLocalTexture(asset("a"));doc.getModel().textures=[{source:first}];
 const edit=(from,to)=>({label:"Texture",apply(d){assert.equal(d.getModel().textures[0].source,from);assert.ok(d.localTexture(to));d.getModel().textures[0].source=to;},invert(d){assert.equal(d.getModel().textures[0].source,to);assert.ok(d.localTexture(from));d.getModel().textures[0].source=from;}});
 const stage=id=>doc.withLocalTexture(asset(id),source=>{doc.execute(edit(doc.getModel().textures[0].source,source));return source;});
 const second=stage("b"),third=stage("c");assert.deepEqual(doc.textureHistoryStats(),{assets:3,bytes:192,managed:2});
 doc.undo();assert.ok(doc.canRedo());assert.ok(doc.localTexture(third));doc.redo();assert.equal(doc.getModel().textures[0].source,third);
 doc.undo();assert.throws(()=>doc.execute({label:"Rejected",apply(){throw Error("Rejected");},invert(){}}),/Rejected/);
 assert.ok(doc.canRedo());assert.ok(doc.localTexture(third));
 const fourth=stage("d");assert.equal(doc.canRedo(),false);assert.equal(doc.localTexture(third),undefined);
 assert.ok(doc.localTexture(first));assert.ok(doc.localTexture(second));assert.ok(doc.localTexture(fourth));
 assert.deepEqual(doc.textureHistoryStats(),{assets:3,bytes:192,managed:2});
 doc.undo();doc.undo();assert.equal(doc.getModel().textures[0].source,first);
 const fifth=stage("e");assert.equal(doc.localTexture(second),undefined);assert.equal(doc.localTexture(fourth),undefined);
 assert.ok(doc.localTexture(first));assert.ok(doc.localTexture(fifth));
 assert.deepEqual(doc.textureHistoryStats(),{assets:2,bytes:128,managed:1});
 doc.undo();doc.redo();assert.equal(doc.getModel().textures[0].source,fifth);
 // Explicit retention pins even an earlier staged asset.
 doc.retainLocalTexture(asset("e"));doc.undo();stage("f");assert.ok(doc.localTexture(fifth));
 }
 {
 // Exercise the real hanging-arm generator and matrix hierarchy, not
 // merely the standalone source contact heuristic.
 const {armGeometry,armDeformers,armParts}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/auto-rig/arms.ts"));
 const arm={role:"arm_R",fileName:"arm_R.png",canvasW:100,canvasH:160,bbox:{x:20,y:10,w:20,h:100},cropW:20,cropH:100,rowRuns:Array.from({length:100},()=>[20,40])};
 const body={role:"body",fileName:"body.png",canvasW:100,canvasH:160,bbox:{x:31,y:0,w:19,h:19},cropW:19,cropH:19,rowRuns:Array.from({length:19},()=>[31,50])};
 const original=JSON.stringify({arm,body}),nominal=armGeometry(arm,0),measured=armGeometry(arm,0,body);
 assert.deepEqual(nominal.shoulder,{x:-20,y:59.5});
 assert.deepEqual(measured.shoulder,{x:-18.5,y:62.5});
 assert.equal(measured.shoulderRadius,nominal.shoulderRadius);
 assert.ok(measured.elbow.y<measured.shoulder.y);
 const [root,forearm]=armDeformers("arm_R",measured);
 assert.equal(root.parent,"bodyWarp");assert.deepEqual(root.pivot,measured.shoulder);
 assert.equal(forearm.parent,root.id);assert.deepEqual(forearm.pivot,measured.elbow);
 assert.deepEqual(root.bindings,armDeformers("arm_R",nominal)[0].bindings);
 const parts=armParts("arm_R",arm,measured,0);
 assert.equal(parts.length,3);assert.ok(parts.every(p=>p.mesh.vertices.every(Number.isFinite)));
 assert.equal(JSON.stringify({arm,body}),original);
 }
 {
 // Verify actual generated torso keyforms: lateral breathing is confined
 // to the transition band; full-weight shoulder/head and planted hips
 // retain precisely the old vertical-only field.
 const {buildBodyWarp,hipLine}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/auto-rig/body.ts"));
 const {StandardParameter:P}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/format/src/index.ts"));
 const body={role:"body",fileName:"body.png",canvasW:600,canvasH:600,bbox:{x:180,y:160,w:240,h:440},cropW:240,cropH:440};
 const chin={x:0,y:140},pivots=[{x:-90,y:100},{x:90,y:100}],anchor=hipLine(body);
 const before=JSON.stringify(body),{deformer}=buildBodyWarp({body,chin,hh:100,pivots}),{grid,warps}=deformer;
 const breath=warps.find(w=>w.parameter===P.Breath),off=breath.keyforms[1].offsets;
 assert.ok(breath.keyforms[0].offsets.every(v=>v===0));
 let expanded=0;
 for(let k=0;k<grid.points.length;k+=2){
  const x=grid.points[k],y=grid.points[k+1],dx=off[k],dy=off[k+1];
  if(y>=Math.min(...pivots.map(p=>p.y)))assert.equal(dx,0);
  if(y<=anchor){assert.equal(dx,0);assert.equal(dy,0);}
  assert.ok(Math.abs(dx)<=Math.abs(x)*.01+.011);
  if(dx!==0){assert.ok(dx*x>0);expanded++;}
 }
 assert.ok(expanded>0);
 assert.equal(JSON.stringify(body),before);
 const {bodyBreathPoses}=await vite.ssrLoadModule("/src/sbr-bounded-rig.ts");
 const ids=[P.Breath,P.BodyAngleX,P.BodyAngleY,P.BodyAngleZ,P.AngleX,P.AngleZ,P.ArmLeft,P.ArmRight,P.ElbowLeft,P.ElbowRight,"SbrKnee_L","SbrKnee_R"];
 const model={parameters:ids.map(id=>({id,min:id===P.Breath?0:-1,max:1,default:0}))};
 const saved=JSON.stringify(model),poses=bodyBreathPoses(model);
 assert.equal(poses.length,8);
 for(const fraction of [.5,1])for(const phase of [-1,1])for(const opposed of [false,true]){
  assert.ok(poses.some(p=>p[P.Breath]===fraction&&p[P.BodyAngleX]===phase*fraction&&p[P.BodyAngleY]===-phase*fraction&&p[P.ArmLeft]===phase*fraction&&p[P.ArmRight]===(opposed?-phase:phase)*fraction&&p.SbrKnee_R===(opposed?-phase:phase)*fraction));
 }
 assert.equal(JSON.stringify(model),saved);
 assert.deepEqual(bodyBreathPoses({parameters:model.parameters.filter(p=>p.id!==P.Breath)}),[]);
 const limited=bodyBreathPoses({parameters:[{id:P.Breath,min:0,max:1,default:0},{id:P.BodyAngleX,min:-1,max:1,default:0},{id:P.ArmLeft,min:0,max:0,default:0}]});
 assert.ok(limited.length>0&&limited.every(p=>Object.keys(p).length===2&&!(P.ArmLeft in p)));
 }
 {
 // The high-resolution browser fixture exposed a pixel-dependent short
 // waist ramp. Keep the same source anchor, pivot and motion envelope.
 const {bodyLattice,buildBodyWarp,hipLine}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/editor/src/auto-rig/body.ts"));
 const body={role:"body",fileName:"body.png",canvasW:2304,canvasH:2304,bbox:{x:486,y:1422,w:1332,h:882},cropW:1332,cropH:882};
 const chin={x:0,y:-532},hh=750,anchor=hipLine(body);
 assert.equal(anchor,-1152);
 const initial=bodyLattice(body,chin,hh,[],anchor),retry=bodyLattice(body,chin,hh,[],anchor,false,true);
 assert.ok(initial.yFull-anchor<30);
 assert.ok(retry.yFull-anchor>400&&retry.yFull<chin.y);
 const result=buildBodyWarp({body,chin,hh,pivots:[]}),grid=result.deformer.grid,stride=grid.cols+1;
 const rows=Array.from({length:grid.rows+1},(_,i)=>grid.points[i*stride*2+1]);
 assert.ok(rows.includes(anchor));assert.equal(result.deformer.warps.length,6);
 for(const warp of result.deformer.warps){
  for(const key of warp.keyforms){
   if(key.value===0)assert.ok(key.offsets.every(v=>v===0));
   for(let row=0;row<rows.length;row++)if(rows[row]<=anchor)
    assert.ok(key.offsets.slice(row*stride*2,(row+1)*stride*2).every(v=>v===0));
  }
 }
 assert.throws(()=>buildBodyWarp({body,chin:{x:0,y:anchor},hh,pivots:[]}),/hips/);
 }
 console.log("Physics clock, dropped input, recovery, Float32 fold boundary, blink compression, full-body framing, fitted cloth sway, facial transitions, two-axis secondary motion and reproducible fold evidence passed");
}finally{await vite.close();}
