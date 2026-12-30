import {chromium} from "playwright";
import {createServer} from "node:http";
import {readFile,stat} from "node:fs/promises";
import assert from "node:assert/strict";
import {resolve} from "node:path";
import {createHash} from "node:crypto";
const dist=resolve("../iki-upstream/dist-android");
const cli=process.argv.slice(2);
let privateSource=null;
if(cli.length){
 if(cli[0]!=="--source"||!cli[1]||cli.slice(2).some(x=>x!=="--split"&&x!=="--high")||new Set(cli.slice(2)).size!==cli.length-2||cli.includes("--high")&&!cli.includes("--split"))throw Error("Usage: npm run validate:source -- /absolute/source.sbrlayers [--split [--high]]");
 const path=resolve(cli[1]),info=await stat(path);
 if(!info.isFile()||info.size<1||info.size>44*1024*1024)throw Error("Source file bounds");
 privateSource=await readFile(path);
 if(privateSource.length!==info.size)throw Error("Source changed during read");
}
let saved;let recoveryDraftHeader=false;
const separateTextures=new Map();let corruptTexture=false;
const server=createServer(async(req,res)=>{
 try{
  const url=new URL(req.url,"http://127.0.0.1");
  if(url.pathname==="/local-model"){
   if(!saved){res.writeHead(404).end();return;}
   res.writeHead(200,{"Content-Type":"application/json",...(recoveryDraftHeader?{"X-SBR-Draft-Review":"1"}:{})}).end(saved);return;
  }
  const match=/^\/local-texture\/([a-f0-9]{64})\.png$/.exec(url.pathname);
  if(match){const bytes=separateTextures.get(match[1]);if(!bytes){res.writeHead(404).end();return;}
   const data=Buffer.from(bytes);if(corruptTexture)data[data.length-1]^=1;
   res.writeHead(200,{"Content-Type":"image/png"}).end(data);return;
  }
  const path=url.pathname==="/"?"index.html":url.pathname.slice(1);
  if(!/^(index\.html|runtime\.html|assets\/[A-Za-z0-9_.-]+\.(js|css))$/.test(path)){res.writeHead(404).end();return;}
  const mime=path.endsWith(".js")?"application/javascript":path.endsWith(".css")?"text/css":"text/html";
  res.writeHead(200,{"Content-Type":mime}).end(await readFile(resolve(dist,path)));
 }catch{res.writeHead(500).end();}
});
await new Promise(r=>server.listen(0,"127.0.0.1",r));
const origin="http://127.0.0.1:"+server.address().port;
let browser;
try{
 browser=await chromium.launch({headless:true,args:["--use-gl=angle","--use-angle=swiftshader","--enable-unsafe-swiftshader"]});
 const page=await browser.newPage({viewport:{width:900,height:1000}});
 const errors=[];page.on("pageerror",e=>errors.push(String(e)));
 page.on("console",m=>{if(m.type()==="error")console.log("browser:",m.text());});
 if(privateSource){
  // Same packaged Android editor, same native import bridge, no network or publication.
  await page.route("**/*",route=>{
   const url=route.request().url();
   if(url===origin+"/local-layers")return route.fulfill({contentType:"application/json",body:privateSource});
   if(url.startsWith(origin+"/")||url.startsWith("data:")||url.startsWith("blob:"))return route.continue();
   return route.abort();
  });
 }
 const mode=privateSource&&cli.includes("--split")?"&storage=split"+(cli.includes("--high")?"&ramTier=high":""):"";
 await page.goto(origin+"/index.html?host=android"+mode);
 await page.waitForFunction(()=>typeof window.sbrIkiExportBegin==="function");
 if(privateSource){
  let failure=null,renderReady=false;
  try{
   assert.equal(await page.evaluate(()=>window.sbrIkiImportNativePsd()),true);
   await page.waitForFunction(()=>window.sbrIkiNativeImportStatus().state!=="pending",{},{timeout:600000});
   const status=await page.evaluate(()=>window.sbrIkiNativeImportStatus());
   if(status.state==="committed"){
    await page.waitForFunction(()=>{const r=window.sbrIkiLocalCommand({op:"inspect",offset:0});return r.ok&&r.ready&&r.parts.length>0;},{},{timeout:60000});
    renderReady=true;
   }
  }catch(e){failure=e instanceof Error?e.name:"ValidationError";}
  const status=await page.evaluate(()=>window.sbrIkiNativeImportStatus()).catch(()=>({state:"unavailable",trace:[]}));
  const passed=!failure&&status.state==="committed"&&renderReady&&errors.length===0;
  console.log(JSON.stringify({source_sha256:createHash("sha256").update(privateSource).digest("hex"),source_bytes:privateSource.length,storage:cli.includes("--split")?"split":"embedded",high:cli.includes("--high"),passed,import_status:status,render_ready:renderReady,browser_errors:errors.length,failure,physical_android_verified:false},null,2));
  if(!passed)process.exitCode=1;
 }else{
 // Panel layout keeps the same live canvas mounted while switching.
 const initialCanvas=await page.locator("main canvas").elementHandle();
 const panelNav=page.getByRole("navigation",{name:"Workspace panels"});
 await panelNav.getByRole("button",{name:"Canvas",exact:true}).click();
 assert(await page.locator(".sbr-layers-panel").isHidden()&&await page.locator(".sbr-inspector-panel").isHidden());
 assert(await initialCanvas.evaluate(el=>el.isConnected));
 await page.setViewportSize({width:420,height:760});
 await panelNav.getByRole("button",{name:"Layers",exact:true}).click();
 assert(await page.locator(".sbr-layers-panel").isVisible()&&await page.locator(".sbr-inspector-panel").isHidden());
 await panelNav.getByRole("button",{name:"Inspector",exact:true}).click();
 assert(await page.locator(".sbr-inspector-panel").isVisible()&&await page.locator(".sbr-layers-panel").isHidden());
 assert(await initialCanvas.evaluate(el=>el.isConnected&&el.getBoundingClientRect().height>0));
 await page.setViewportSize({width:900,height:1000});
 await panelNav.getByRole("button",{name:"Auto",exact:true}).click();
 assert(await page.locator(".sbr-layers-panel").isVisible()&&await page.locator(".sbr-inspector-panel").isVisible());
 const searchLayers=page.getByRole("searchbox",{name:"Search layers and deformers"});
 await searchLayers.fill("sbr_nonexistent_layer_qa");assert(await page.getByText("No matching layers",{exact:true}).isVisible());
 await searchLayers.fill("");assert(await page.getByText("No matching layers",{exact:true}).isHidden());
 // Synthetic original shapes, no third-party art. The fixture is not an AI inference result.
 const bundle=await page.evaluate(()=>{
  const layers=[];
  for(const [name,x,y,rx,ry,color] of [
   ["body",128,218,74,60,"#7565a0"],
   ["face",128,108,68,79,"#edc9ac"],
   ["eye_R",98,103,19,11,"#fff"],
   ["eye_L",158,103,19,11,"#fff"],
   ["iris_R",98,103,7,8,"#6446ab"],
   ["iris_L",158,103,7,8,"#6446ab"],
   ["brow_R",98,83,20,3,"#4b3750"],
   ["brow_L",158,83,20,3,"#4b3750"],
   ["mouth",128,147,14,5,"#a65c66"],
   ["hair_front",128,42,65,23,"#4b3750"],
   ["extra_head_pin",180,45,8,8,"#9933dd"],
   ["extra_head_ribbon",180,65,6,17,"#7733cc"],
   ["extra_ear_earring_R",60,127,4,13,"#ddbb33"],
   ["extra_body_scarf",128,202,10,21,"#5555cc"],
   ["extra_ear_fox_ear_L",170,25,10,16,"#b88865"],
   ["extra_body_tail_down",218,223,7,23,"#a87b65"],
   ["extra_head_hair_chain_lock_2",196,88,5,12,"#4b3750"],
   ["extra_head_hair_chain_lock_1",196,66,5,12,"#4b3750"],
   ["extra_body_tail_chain_fox_1",174,196,6,12,"#a87b65"],
   ["extra_body_tail_chain_fox_2",174,218,6,12,"#a87b65"],
   ["extra_body_tail_path_arc_1",151,199,10,10,"#a87b65"],
   ["extra_body_tail_path_arc_2",167,183,10,10,"#a87b65"],
   ["extra_body_tail_path_arc_3",167,164,10,10,"#a87b65"],
   ["extra_body_thigh_R",70,190,8,12,"#403a65"],
   ["extra_body_shin_R",70,212,7,12,"#403a65"],
   ["extra_body_foot_R",67,227,10,5,"#403a65"],
   ["extra_body_thigh_L",150,190,8,12,"#403a65"],
   ["extra_body_shin_L",150,212,7,12,"#403a65"],
   ["extra_body_foot_L",153,227,10,5,"#403a65"],
   ["arm_L",191,185,7,24,"#7565a0"],
   ["extra_body_hand_L",191,215,6,8,"#edc9ac"],
   ["extra_body_finger_index_2_L",189,233,2,4,"#edc9ac"],
   ["extra_body_finger_middle_L",193,225,2,5,"#edc9ac"],
   ["extra_body_finger_index_1_L",189,225,2,5,"#edc9ac"]
  ]){
   const c=document.createElement("canvas");c.width=c.height=256;
   const ctx=c.getContext("2d");ctx.fillStyle=color;
   if(name.startsWith("extra_body_finger_"))ctx.fillRect(x-rx,y-ry,rx*2,ry*2);
   else{ctx.beginPath();ctx.ellipse(x,y,rx,ry,0,0,Math.PI*2);ctx.fill();}
   layers.push({name:name+".png",png:c.toDataURL("image/png").split(",")[1]});
  }
  return {format:"sbrlayers/1",layers,warnings:[]};
 });
 const sourceToken="a1234567-1234-4234-8234-123456789abc";
 await page.route("**/local-layers",route=>route.fulfill({contentType:"application/json",headers:{"X-SBR-Source":sourceToken},body:JSON.stringify(bundle)}));
 // Check every actual pixel read against a fresh independent copy of the
 // same WebGL frame. Observe the production read without adding a second
 // getImageData call to its context (which can alter Chromium readback).
 await page.evaluate(()=>{
  const proto=CanvasRenderingContext2D.prototype,draw=proto.drawImage,read=proto.getImageData;
  const targets=new Set(),sizes=new Set(),expectedByContext=new WeakMap();
  let draws=0,reads=0,mismatches=0;
  proto.drawImage=function(source,...args){
   draw.call(this,source,...args);
   const c=this.canvas;
   if(source!==document.querySelector("main canvas")||c.width!==c.height||![384,256].includes(c.width)||args.length!==4)return;
   targets.add(c);sizes.add(c.width);draws++;
   const fresh=document.createElement("canvas");fresh.width=c.width;fresh.height=c.height;
   const ctx=fresh.getContext("2d");draw.call(ctx,source,...args);
   expectedByContext.set(this,read.call(ctx,0,0,c.width,c.height).data);
   fresh.width=fresh.height=0;
  };
  proto.getImageData=function(...args){
   const actual=read.apply(this,args);
   const expected=expectedByContext.get(this);
   if(expected){
    expectedByContext.delete(this);reads++;
    if(actual.data.length!==expected.length||expected.some((v,i)=>v!==actual.data[i]))mismatches++;
   }
   return actual;
  };
  window.sbrReviewScratchProof=()=>{proto.drawImage=draw;proto.getImageData=read;return {draws,reads,mismatches,canvases:targets.size,sizes:[...sizes].sort(),released:[...targets].every(c=>c.width===0&&c.height===0)};};
 });
 assert.equal(await page.evaluate(()=>window.sbrIkiImportNativePsd()),true);
 // Surface a rejected native import immediately instead of timing out
 // waiting for an export of a model that was never committed.
 await page.waitForFunction(()=>window.sbrIkiNativeImportStatus().state!=="pending",{},{timeout:60000});
 const initialImport=await page.evaluate(()=>window.sbrIkiNativeImportStatus());
 assert.equal(initialImport.state,"committed",JSON.stringify(initialImport));
 await page.waitForFunction(()=>{const n=window.sbrIkiExportBegin();window.sbrIkiExportEnd();return n>0;},{},{timeout:60000});
 const readExport=async()=>{
  await page.waitForFunction(()=>{const n=window.sbrIkiExportBegin();window.sbrIkiExportEnd();return n>0;},{},{timeout:60000});
  return page.evaluate(()=>{const n=window.sbrIkiExportBegin(),chunks=[];for(let i=0;i<n;i+=24576)chunks.push(window.sbrIkiExportChunk(i,Math.min(24576,n-i)));window.sbrIkiExportEnd();return chunks;});
 };
 const decode=chunks=>JSON.parse(Buffer.concat(chunks.map(c=>Buffer.from(c,"base64"))).toString("utf8"));
 const model=decode(await readExport());
 const pixelReview=page.getByTestId("generated-pixel-review");
 await pixelReview.waitFor({state:"visible",timeout:60000});
 assert.ok(Number(await pixelReview.getAttribute("data-checked"))>=5);
 assert.ok(Number(await pixelReview.getAttribute("data-capture-draws"))>=Number(await pixelReview.getAttribute("data-checked"))+7);
 assert.equal(Number(await pixelReview.getAttribute("data-restore-draws")),1,"Generated review restores live preview exactly once");
 const scratch=await page.evaluate(()=>window.sbrReviewScratchProof());
 assert.equal(scratch.draws,Number(await pixelReview.getAttribute("data-capture-draws")));
 assert.equal(scratch.reads,scratch.draws,"Every actual review readback was compared");
 assert.equal(scratch.canvases,scratch.draws,"Use fresh independent canvas backing for each capture");
 assert.deepEqual(scratch.sizes,[256,384]);
 assert.equal(scratch.mismatches,0,"Every actual readback matches a fresh canvas exactly");
 assert.equal(scratch.released,true,"Review releases its canvas backing");
 assert.ok(!(await pixelReview.textContent()).includes("empty render"));
 assert.ok(await pixelReview.locator('[data-review-region="eye_L"]').count()>0);
 assert.ok(await pixelReview.locator('[data-review-region="mouth"]').count()>0);
 assert.ok(await pixelReview.locator('[data-review-region="hair_front"]').count()>0);
 assert.ok((await pixelReview.textContent()).includes("changed pixels"));
 const irisEvidence=pixelReview.locator('[data-layer-review="iris_L"][data-layer-pose="neutral"]');
 assert.equal(await irisEvidence.count(),1);
 assert.ok(Number(await irisEvidence.getAttribute("data-raw"))>0);
 assert.ok(Number(await irisEvidence.getAttribute("data-masked"))>0);
 assert.ok(Number(await irisEvidence.getAttribute("data-effect"))>0);
 assert.ok(await pixelReview.locator('[data-layer-review="hair_front"][data-layer-pose="neutral"]').count()===1);
 assert.ok(await pixelReview.locator("[data-layer-review]").count()<=6);
 assert.equal(await pixelReview.locator("[data-visual-order-fallback]").count(),0,"Unrelated model must not be auto-edited");
 assert.equal(await pixelReview.locator("[data-visual-mask-fallback]").count(),0,"Ordinary iris-only generation must preserve masks");
 assert.equal(await pixelReview.locator("[data-visual-motion-fallback]").count(),0,"Ordinary generation must retain gaze travel");
 const transition=pixelReview.locator('[data-transition-review="sampled"]');
 assert.equal(await transition.count(),1,"Generated motion must use actual runtime samples");
 assert.equal(Number(await transition.getAttribute("data-transition-samples")),15);
 assert.ok(Number(await transition.getAttribute("data-transition-frames"))>=169);
 assert.ok(Number(await transition.getAttribute("data-physics-active"))>0,"Generated head movement must drive existing physics");
 const transitionText=await transition.textContent();
 for(const frame of [39,42,45,48,51,54,144,168])assert.ok(transitionText.includes("Frame "+frame+" ("),"Missing event-focused rendered sample "+frame);
 assert.deepEqual(decode(await readExport()),model,"Diagnostic draws must preserve serialized model");
 {const {state,source,trace}=await page.evaluate(()=>window.sbrIkiNativeImportStatus());assert.deepEqual({state,source},{state:"committed",source:sourceToken});assert.equal(trace.length,12);assert.ok(trace.every(row=>row.state==="ok"));}
 assert.ok(model.parts.some(p=>p.id==="face")&&model.textures.length===1);
 // Generated white and facial borders never inherit iris gaze.
 for(const p of model.parts){
  const gaze=(p.bindings??[]).filter(b=>["ParamEyeBallX","ParamEyeBallY"].includes(b.parameter));
  if(!/^(iris|pupil|highlight)_[LR]$/.test(p.id))assert.equal(gaze.length,0);
 }
 for(const side of ["L","R"]){
  const eye=model.parts.find(p=>p.id==="eye_"+side),iris=model.parts.find(p=>p.id==="iris_"+side);
  assert.deepEqual(iris.clip.masks,[eye.id]);
  for(const [axis,dim] of [["X","width"],["Y","height"]]){
   const key="ParamEyeBall"+axis,b=iris.bindings.find(b=>b.parameter===key);
   assert.ok(b,"Generated gaze binding "+key);
   assert.equal(b.from,-b.to);
   const center=iris.transform[axis.toLowerCase()],origin=eye.transform[axis.toLowerCase()],half=eye[dim]*.4;
   assert.ok(b.to<=Math.max(0,half-Math.abs(center-origin))+.001,"Gaze must respect measured eye-box centre travel");
  }
 }
 // Local framed /2 handoff: retain original canvas and geometry while PNGs
 // contain only their occupied crop. Same Android import bridge and rig engine.
 {
  const cropped=await page.evaluate(async input=>{
   const layers=[];
   for(const l of input.layers){
    const bmp=await createImageBitmap(new Blob([Uint8Array.from(atob(l.png),c=>c.charCodeAt(0))],{type:"image/png"}));
    const c=document.createElement("canvas");c.width=bmp.width;c.height=bmp.height;
    const ctx=c.getContext("2d");ctx.drawImage(bmp,0,0);bmp.close();
    const data=ctx.getImageData(0,0,c.width,c.height);
    let x0=c.width,y0=c.height,x1=0,y1=0;
    for(let y=0;y<c.height;y++)for(let x=0;x<c.width;x++)if(data.data[(y*c.width+x)*4+3]){
     x0=Math.min(x0,x);y0=Math.min(y0,y);x1=Math.max(x1,x+1);y1=Math.max(y1,y+1);
    }
    const width=x1-x0,height=y1-y0;
    const out=document.createElement("canvas");out.width=width;out.height=height;
    out.getContext("2d").putImageData(ctx.getImageData(x0,y0,width,height),0,0);
    layers.push({name:l.name,png:out.toDataURL("image/png").split(",")[1],x:x0,y:y0,width,height});
   }
   return {format:"sbrlayers/2",canvas:{width:256,height:256},layers,warnings:[]};
  },bundle);
  const useBundle=async input=>{
   await page.unroute("**/local-layers");
   await page.route("**/local-layers",route=>route.fulfill({contentType:"application/json",headers:{"X-SBR-Source":sourceToken},body:JSON.stringify(input)}));
   assert.equal(await page.evaluate(()=>window.sbrIkiImportNativePsd()),true);
   await page.waitForFunction(()=>window.sbrIkiNativeImportStatus().state!=="pending",{},{timeout:60000});
   return page.evaluate(()=>window.sbrIkiNativeImportStatus());
  };
  const invalid=structuredClone(cropped);invalid.layers[0].x=256;
  assert.equal((await useBundle(invalid)).state,"rejected");
  assert.deepEqual(decode(await readExport()),model);
  const receipt=await useBundle(cropped);
  assert.equal(receipt.state,"committed",JSON.stringify(receipt));
  const cropModel=decode(await readExport());
  assert.deepEqual(cropModel.canvas,model.canvas);
  assert.deepEqual(cropModel.parts,model.parts);
  // Compare actual decoded atlas pixels after reusing the alignment
  // buffer across overlapping and disjoint source crops.
  assert.equal(await page.evaluate(async ([a,b])=>{
   if(a.length!==b.length)return false;
   const read=async source=>{
    const bitmap=await createImageBitmap(await (await fetch(source)).blob(),{premultiplyAlpha:"none"});
    const c=document.createElement("canvas");c.width=bitmap.width;c.height=bitmap.height;
    try{
     const ctx=c.getContext("2d",{willReadFrequently:true});ctx.drawImage(bitmap,0,0);
     return {width:c.width,height:c.height,rgba:ctx.getImageData(0,0,c.width,c.height).data};
    }finally{bitmap.close();c.width=c.height=0;}
   };
   for(let i=0;i<a.length;i++){
    const x=await read(a[i].source),y=await read(b[i].source);
    if(x.width!==y.width||x.height!==y.height||x.rgba.length!==y.rgba.length||!x.rgba.every((v,k)=>v===y.rgba[k]))return false;
   }
   return true;
  },[model.textures,cropModel.textures]),true,"Framed import preserves decoded atlas pixels");
  // Restore the original fixture for the remaining legacy regression.
  assert.equal((await useBundle(bundle)).state,"committed");
  assert.deepEqual(decode(await readExport()),model);
 }
 // Agent review uses actual geometry and renderer, without mutating model.
 {
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  const state=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  const q={session:state.session,revision:state.revision};
  const plan=await page.evaluate(q=>window.sbrIkiAgentPlan(q),q);
  assert.ok(plan.ok,JSON.stringify(plan));assert.equal(plan.counts.parts,model.parts.length);
  assert.equal(plan.capabilities.remote,"not_negotiated");assert.equal(plan.capabilities.imageInference,"not_verified");
  assert.ok(plan.cases.some(c=>c.name==="yaw_left"));
  assert.deepEqual(plan.advancedOperations,["mesh.refine_layer","keyform.rebuild","keyform.motion_weight","part.mask","part.blend","part.mask_group_order","part.attachment","part.sway"]);
  assert.deepEqual(plan.legacyOperations,state.operations);
  assert.deepEqual(plan.detailedOperations,["mesh.points","mesh.smooth","keyform.points"]);
  assert.deepEqual(plan.transferOperations,["keyform.transfer","keyform.transfer_grid"]);
  assert.deepEqual(plan.templateOperations,["keyform.transfer_batch","keyform.create"]);
  assert.deepEqual(plan.poseOperations,["parameter.create","keyform.create2d","keyform.pose_batch"]);
  assert.deepEqual(plan.physicsOperations,["physics.tune_batch"]);
  assert.deepEqual(plan.motionOperations,["motion.set_clip","motion.delete_clip"]);
  assert.equal(plan.motionReview,"sbrIkiMotionReview");
  assert.ok(plan.detailedOperations.every(op=>plan.operations.includes(op)&&!state.operations.includes(op)));
  assert.ok(plan.advancedOperations.every(op=>plan.operations.includes(op)&&!state.operations.includes(op)));
  // An old session, revision, unknown op or extra field must never edit.
  for(const request of [
   {...q,session:"stale",edit:{type:"part.blend",id:"face",mode:"screen"}},
   {...q,revision:q.revision+1,edit:{type:"part.blend",id:"face",mode:"screen"}},
   {...q,edit:{type:"publish"}},
   {...q,edit:{type:"part.blend",id:"face",mode:"screen",extra:true}},
   {...q,edit:{type:"part.mask",id:"face",mode:"clip",sources:["face"],parameter:null,amounts:null,replace:true}},
  ]){
   const rejected=await page.evaluate(input=>window.sbrIkiAgentApply(input),request);
   assert.equal(rejected.ok,false,JSON.stringify(rejected));
  }
  assert.deepEqual(decode(await readExport()),model);
  assert.equal((await page.evaluate(q=>window.sbrIkiAgentPlan({...q,revision:q.revision+1}),q)).ok,false);
  const result=await page.evaluate(async q=>{
   const first=window.sbrIkiAgentReview(q),busy=await window.sbrIkiAgentReview(q);
   return {review:await first,busy};
  },q);
  assert.equal(result.busy.ok,false);assert.ok(result.review.ok,JSON.stringify(result.review));
  assert.equal(result.review.geometry,"passed");assert.ok(result.review.testedPoses>=85);
  assert.equal(result.review.visualReview,"required");
  const preview=await page.evaluate(q=>{
   const r=window.sbrIkiAgentPreview({...q,case:"yaw_left"});
   const chunk=r.ok?window.sbrIkiPreviewChunk(0,Math.min(r.bytes,24576)):null;
   window.sbrIkiPreviewEnd();return {r,chunk};
  },q);
  assert.ok(preview.r.ok,JSON.stringify(preview.r));assert.ok(Buffer.from(preview.chunk,"base64").subarray(0,8).equals(Buffer.from([137,80,78,71,13,10,26,10])));
  assert.equal((await page.evaluate(q=>window.sbrIkiAgentPreview({...q,case:"missing"}),q)).ok,false);
  const localImage=await page.evaluate(q=>window.sbrIkiLocalReviewImage({...q,case:"yaw_left"}),q);
  assert.ok(localImage.ok,JSON.stringify({...localImage,image:undefined}));
  assert.equal(localImage.visualReview,"required");
  assert.equal(localImage.case,"yaw_left");
  const localPng=Buffer.from(localImage.image.split(",")[1],"base64");
  assert.equal(localPng.length,localImage.bytes);
  assert.ok(localPng.subarray(0,8).equals(Buffer.from([137,80,78,71,13,10,26,10])));
  assert.equal(await page.evaluate(()=>window.sbrIkiPreviewChunk(0,8)),null,"Local image must release native preview bytes");
  assert.equal((await page.evaluate(q=>window.sbrIkiLocalReviewImage({...q,revision:q.revision+1,case:"neutral"}),q)).ok,false);
  assert.equal((await page.evaluate(q=>window.sbrIkiLocalReviewImage({...q,case:"missing"}),q)).ok,false);
  const reviewToolsPanel=page.locator("details.sbr-rig-tools");
  const reviewToolsOpen=await reviewToolsPanel.getAttribute("open")!==null;
  if(!reviewToolsOpen)await reviewToolsPanel.locator(":scope > summary").click();
  const localReviewPanel=reviewToolsPanel.locator("details").filter({has:page.locator("summary").filter({hasText:/^Agent review$/})});
  const localReviewOpen=await localReviewPanel.getAttribute("open")!==null;
  if(!localReviewOpen)await localReviewPanel.locator(":scope > summary").click();
  await localReviewPanel.getByRole("button",{name:"Review current rig",exact:true}).click();
  await localReviewPanel.getByRole("img",{name:"Rig review neutral",exact:true}).waitFor({state:"visible",timeout:60000});
  await localReviewPanel.getByRole("button",{name:"Render next review pose",exact:true}).click();
  await localReviewPanel.getByRole("img",{name:"Rig review yaw_left",exact:true}).waitFor({state:"visible",timeout:10000});
  assert.equal(await localReviewPanel.locator("figure img").count(),1,"Retain only selected pose");
  if(!localReviewOpen)await localReviewPanel.locator(":scope > summary").click();
  if(!reviewToolsOpen)await reviewToolsPanel.locator(":scope > summary").click();
  // A passing model must not be weakened merely because repair was requested.
  const repairTarget=model.parts.find(p=>p.id==="hair_front");
  const repairChannel=repairTarget.warps[0].parameter;
  const repair=await page.evaluate(q=>window.sbrIkiLocalFoldRepair(q),{...q,id:repairTarget.id,parameter:repairChannel,apply:true});
  assert.equal(repair.ok,false);assert.match(repair.error,/exactly one measured failing part/);
  assert.equal((await page.evaluate(q=>window.sbrIkiLocalFoldRepair(q),{...q,revision:q.revision+1,id:repairTarget.id,parameter:repairChannel,apply:false})).ok,false);
  assert.deepEqual(decode(await readExport()),model,"Agent review must not mutate the model");
 }
 // Authored motion uses the existing format and one reviewed local command.
 {
  const p=model.parameters.find(p=>p.id==="ParamAngleX");assert.ok(p);
  const clip={description:"Timeline QA",duration:1,fadeIn:0,fadeOut:0,curves:[{parameter:p.id,interpolation:"smooth",keys:[[0,p.default],[.5,p.default],[1,p.default]]}]};
  async function editMotion(edit){await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);const s=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));return page.evaluate(q=>window.sbrIkiAgentApply(q),{session:s.session,revision:s.revision,edit});}
  assert.equal((await editMotion({type:"motion.set_clip",group:"Nod",clip,replace:true})).ok,false);
  assert.equal((await editMotion({type:"motion.set_clip",group:"sbr_test",clip:{...clip,curves:[{...clip.curves[0],keys:[[0,p.max+1]]}]},replace:false})).ok,false);
  assert.equal((await editMotion({type:"motion.set_clip",group:"sbr_test",clip:{...clip,curves:[{...clip.curves[0],interpolation:"invalid"}]},replace:false})).ok,false);
  // Capture a real baseline and compare exactly one reviewed revision
  // using identical pose, view and viewport. No second renderer.
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  const beforeRevision=(await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}))).revision;
  const baseline=await page.evaluate(revision=>window.sbrIkiComparisonBegin({revision,pose:{ParamAngleX:15}}),beforeRevision);
  assert.ok(baseline.ok,JSON.stringify({...baseline,image:undefined}));
  const verifyImage=r=>{const png=Buffer.from(r.image.split(",")[1],"base64");assert.equal(png.length,r.bytes);assert.equal(createHash("sha256").update(png).digest("hex"),r.sha256);assert.equal(png.readUInt32BE(16),r.width);assert.equal(png.readUInt32BE(20),r.height);};
  verifyImage(baseline);assert.equal(baseline.width,768);assert.equal(baseline.height,768);
  const framed=await page.evaluate(q=>{
   const n=window.sbrIkiFramedPreviewBegin(q),chunks=[];
   try{for(let i=0;i<n;i+=24576)chunks.push(window.sbrIkiPreviewChunk(i,Math.min(24576,n-i)));return {n,data:chunks.join("")};}finally{window.sbrIkiPreviewEnd();}
  },{pose:baseline.pose,view:baseline.view});
  assert.ok(framed.n>0);assert.equal(createHash("sha256").update(Buffer.from(framed.data,"base64")).digest("hex"),baseline.sha256);
  assert.equal(await page.evaluate(()=>window.sbrIkiFramedPreviewBegin({pose:{},view:{x:0,y:0,width:0,height:100}})),0);
  assert.equal((await page.evaluate(q=>window.sbrIkiComparisonFinish(q),{token:baseline.token,revision:beforeRevision})).ok,false);
  assert.equal((await page.evaluate(q=>window.sbrIkiComparisonBegin(q),{revision:beforeRevision,pose:{}})).ok,false);
  await page.evaluate(()=>{
   const proto=WebGL2RenderingContext.prototype,original=proto.texImage2D;
   window.sbrMotionTextureUploads=0;
   proto.texImage2D=function(...args){window.sbrMotionTextureUploads++;return original.apply(this,args);};
   window.sbrRestoreTextureProbe=()=>{proto.texImage2D=original;};
  });
  const added=await editMotion({type:"motion.set_clip",group:"sbr_test",clip,replace:false});assert.ok(added.ok,JSON.stringify(added));
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  const afterRevision=(await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}))).revision;
  assert.equal(afterRevision,beforeRevision+1);
  const textureUploads=await page.evaluate(()=>{window.sbrRestoreTextureProbe();return window.sbrMotionTextureUploads;});
  assert.ok(model.textures.length>0);
  assert.equal(textureUploads,0,"Motion-only edit must retain identical GPU textures");
  assert.equal((await page.evaluate(q=>window.sbrIkiComparisonFinish(q),{token:"stale",revision:afterRevision})).ok,false);
  const originalViewport=page.viewportSize();assert.ok(originalViewport);
  await page.setViewportSize({width:originalViewport.width+73,height:originalViewport.height+41});
  const compared=await page.evaluate(q=>window.sbrIkiComparisonFinish(q),{token:baseline.token,revision:afterRevision});
  await page.setViewportSize(originalViewport);
  assert.ok(compared.ok,JSON.stringify({...compared,image:undefined}));verifyImage(compared);
  assert.equal(compared.beforeSha256,baseline.sha256);assert.deepEqual(compared.pose,baseline.pose);assert.deepEqual(compared.view,baseline.view);
  assert.equal(compared.width,baseline.width);assert.equal(compared.height,baseline.height);assert.equal(compared.visualReview,"required");
  assert.equal((await page.evaluate(q=>window.sbrIkiComparisonFinish(q),{token:baseline.token,revision:afterRevision})).ok,false);
  assert.equal(await page.evaluate(()=>window.sbrIkiPreviewChunk(0,8)),null);
  assert.deepEqual(decode(await readExport()).motions.sbr_test,[clip]);
  assert.equal((await editMotion({type:"motion.set_clip",group:"sbr_test",clip,replace:false})).ok,false);
  await page.locator("summary").filter({hasText:"Motion timeline"}).click();
  await page.getByLabel("SBR motion load",{exact:true}).selectOption("sbr_test");
  await page.getByRole("button",{name:"Preview frame",exact:true}).click();
  assert.deepEqual(decode(await readExport()).motions.sbr_test,[clip]);
  await page.getByRole("button",{name:"Stop motion",exact:true}).click();
  await page.locator("summary").filter({hasText:"Runtime playback and review"}).click();
  await page.getByLabel("SBR runtime repeat",{exact:true}).selectOption("2");
  await page.getByRole("button",{name:"Review runtime",exact:true}).click();
  assert.match(await page.getByLabel("SBR runtime report",{exact:true}).innerText(),/2 clips/);
  await page.getByRole("button",{name:"Play runtime",exact:true}).click();
  await page.waitForFunction(()=>document.querySelector('[aria-label="SBR runtime progress"]')?.textContent?.includes("clips"));
  await page.getByRole("button",{name:"Stop runtime",exact:true}).click();
  assert.deepEqual(decode(await readExport()).motions.sbr_test,[clip]);
  const st=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  const q={session:st.session,revision:st.revision,clip,options:{repeat:2,loop:"Idle",expression:"",next:"Nod"}};
  const review=await page.evaluate(q=>window.sbrIkiMotionReview(q),q);
  assert.ok(review.ok,JSON.stringify(review));assert.equal(review.completedClips,3);assert.ok(review.frames>60);assert.equal(review.testedPoses,Math.min(120,review.frames));
  // Match the Android integrated sequence on a single loaded editor document.
  const integratedReviewEvidence=await page.evaluate(async q=>{
   const rig=await window.sbrIkiAgentReview({session:q.session,revision:q.revision});
   const motion=window.sbrIkiMotionReview(q);
   const after=window.sbrIkiLocalCommand({op:"inspect",offset:0});
   return {rig,motion,session:after.session,revision:after.revision};
  },q);
  assert.ok(integratedReviewEvidence.rig.ok,JSON.stringify(integratedReviewEvidence.rig));
  assert.equal(integratedReviewEvidence.rig.revision,q.revision);
  assert.equal(integratedReviewEvidence.rig.visualReview,"required");
  assert.ok(integratedReviewEvidence.rig.testedPoses>0);
  assert.deepEqual(integratedReviewEvidence.motion,review);
  // Repeated standalone review also uses the same per-run idle input stream.
  assert.deepEqual(await page.evaluate(q=>window.sbrIkiMotionReview(q),q),review);
  assert.equal(integratedReviewEvidence.session,q.session);assert.equal(integratedReviewEvidence.revision,q.revision);
  assert.deepEqual(decode(await readExport()).motions.sbr_test,[clip]);
  assert.equal((await page.evaluate(q=>window.sbrIkiMotionReview({...q,revision:q.revision+1}),q)).ok,false);
  assert.equal((await page.evaluate(q=>window.sbrIkiMotionReview({...q,options:{...q.options,repeat:4}}),q)).ok,false);
  const frame=await page.evaluate(({clip,options})=>{
   const result=window.sbrIkiMotionPreviewBegin({clip,options,frame:30});
   if(!result)return null;
   const chunks=[];for(let offset=0;offset<result.bytes;offset+=24576)chunks.push(window.sbrIkiPreviewChunk(offset,Math.min(24576,result.bytes-offset)));
   window.sbrIkiPreviewEnd();return {result,chunks};
  },q);
  assert.ok(frame,"Motion frame refused");assert.equal(frame.result.frame,30);assert.equal(frame.result.elapsed_ms,500);
  const repeatedReviewFrame=await page.evaluate(({clip,options})=>{
   const result=window.sbrIkiMotionPreviewBegin({clip,options,frame:30});
   if(!result)return null;
   const chunks=[];try{for(let offset=0;offset<result.bytes;offset+=24576)chunks.push(window.sbrIkiPreviewChunk(offset,Math.min(24576,result.bytes-offset)));return {result,chunks};}finally{window.sbrIkiPreviewEnd();}
  },q);
  assert.deepEqual(repeatedReviewFrame,frame);
  const image=Buffer.concat(frame.chunks.map(x=>Buffer.from(x,"base64")));
  assert.equal(image.length,frame.result.bytes);assert.equal(image.subarray(1,4).toString(),"PNG");
  assert.equal(await page.evaluate(({clip,options})=>window.sbrIkiMotionPreviewBegin({clip,options,frame:3901}),q),null);
  assert.deepEqual(decode(await readExport()).motions.sbr_test,[clip]);
  await page.locator("summary").filter({hasText:"Motion timeline"}).click();
  const deleted=await editMotion({type:"motion.delete_clip",group:"sbr_test"});assert.ok(deleted.ok,JSON.stringify(deleted));
  assert.deepEqual(decode(await readExport()),model);
 }
 // Existing Creator preview uses weighted expressions without editing the rig.
 await page.locator("summary").filter({hasText:"Expression mix preview"}).click();
 for(const id of ["smile","laugh"]){
  await page.getByLabel("SBR expression choice",{exact:true}).selectOption(id);
  await page.getByRole("button",{name:"Add expression",exact:true}).click();
  await page.getByLabel("SBR expression weight "+id,{exact:true}).fill(id==="smile"?"0.25":"0.5");
 }
 assert.deepEqual(decode(await readExport()),model);
 await page.getByRole("button",{name:"Clear expression mix",exact:true}).click();
 assert.deepEqual(decode(await readExport()),model);
 await page.locator("summary").filter({hasText:"Expression mix preview"}).click();
 // Body extensions share original body/forearm graph; no duplicate physics.
 const leg=["thigh","shin","foot"].map(r=>model.parts.find(p=>p.id==="extra_body_"+r+"_R"));
 const nodes=leg.map(p=>model.deformers.find(d=>d.id===p.deformer));
 assert.equal(nodes[0].parent,"bodyWarp");assert.equal(nodes[1].parent,nodes[0].id);assert.equal(nodes[2].parent,nodes[1].id);
 assert.ok(leg[2].order<leg[1].order&&leg[1].order<leg[0].order&&leg[0].order<model.parts.find(p=>p.id==="body").order);
 for(const id of ["SbrHip_R","SbrKnee_R","SbrAnkle_R","SbrWrist_L"]){
  const p=model.parameters.find(p=>p.id===id);assert.ok(p&&p.default===0&&p.max>0);
 }
 const hand=model.parts.find(p=>p.id==="extra_body_hand_L");
 assert.equal(model.deformers.find(d=>d.id===hand.deformer).parent,"forearmDeformer_L");
 assert.ok(model.parts.some(p=>p.id==="elbow_L"));
 const fingerIds=["extra_body_finger_index_1_L","extra_body_finger_index_2_L","extra_body_finger_middle_L"];
 const fingers=fingerIds.map(id=>model.parts.find(p=>p.id===id));
 const fingerNodes=fingers.map(p=>model.deformers.find(d=>d.id===p.deformer));
 assert.equal(fingerNodes[0].parent,hand.deformer);
 assert.equal(fingerNodes[1].parent,fingerNodes[0].id);
 assert.equal(fingerNodes[2].parent,hand.deformer);
 assert.ok(fingers[1].order<fingers[0].order&&fingers[0].order<hand.order&&fingers[2].order<hand.order);
 for(const part of fingers){
  const id=part.id.replace("extra_body_finger_","SbrFinger_"),param=model.parameters.find(p=>p.id===id);
  assert.ok(param&&param.default===0&&param.min===-12&&param.max===12);
  const warp=part.warps.find(w=>w.parameter===id);
  assert.ok(warp.keyforms.find(f=>f.value===0).offsets.every(v=>v===0));
  assert.ok(warp.keyforms.at(-1).offsets.some(v=>Math.abs(v)>1e-5));
 }
 // Actual generated seam keyforms retain neutral art and release the tip.
 for(const [part,id] of [[leg[1],"SbrKnee_R"],[leg[2],"SbrAnkle_R"],[hand,"SbrWrist_L"]]){
  const seam=part.warps.find(w=>w.parameter===id);
  assert.ok(seam&&seam.keyforms.length>=7);
  assert.ok(seam.keyforms.find(f=>f.value===0).offsets.every(v=>v===0));
  assert.ok(seam.keyforms.at(-1).offsets.some(v=>Math.abs(v)>1e-5));
  for(const frame of seam.keyforms)for(let i=0;i<part.mesh.vertices.length;i+=2)if(part.mesh.vertices[i+1]===-.5){
   assert.ok(Math.abs(frame.offsets[i])+Math.abs(frame.offsets[i+1])<1e-9);
  }
 }
 assert.ok(!leg[0].warps?.some(w=>w.parameter==="SbrHip_R"));
 const balance=model.parameters.find(p=>p.id==="SbrBodyBalance");
 assert.ok(balance&&balance.min===-1&&balance.max===1&&balance.default===0);
 const bw=model.deformers.find(d=>d.id==="bodyWarp").warps.find(w=>w.parameter===balance.id);
 assert.deepEqual(bw.keyforms.map(f=>f.value),[-1,0,1]);
 assert.ok(bw.keyforms[1].offsets.every(v=>v===0));
 assert.ok(bw.keyforms[2].offsets.every((v,i)=>i%2?v===0:v>0));
 for(const side of ["L","R"]){
  const hip=model.deformers.find(d=>d.id==="sbrLimb_extra_body_thigh_"+side);
  const b=hip.bindings.find(b=>b.parameter===balance.id);
  assert.ok(b.from>0&&b.to===-b.from&&b.from<5);
  assert.ok(hip.bindings.some(b=>b.parameter==="SbrHip_"+side));
 }
 // New auto-rigs author quarter-turn poses in the original engine format.
 const headGrids=model.deformers.filter(d=>d.warp2d?.parameter==="ParamAngleX"&&d.warp2d?.parameterY==="ParamAngleY");
 assert.ok(headGrids.length>=3);
 for(const d of headGrids){
  const w=d.warp2d;
  assert.deepEqual(w.valuesX,[-30,-22.5,-15,-7.5,0,7.5,15,22.5,30]);assert.deepEqual(w.valuesY,[-30,0,30]);
  assert.equal(w.keyforms2d.length,27);
  assert.ok(w.keyforms2d[w.valuesY.indexOf(0)*w.valuesX.length+w.valuesX.indexOf(0)].offsets.every(v=>v===0),"Neutral pose must retain source art");
  assert.ok(w.keyforms2d.every(k=>k.offsets.length===d.grid.points.length&&k.offsets.every(Number.isFinite)));
 }
 const faceTurn=model.parts.find(p=>p.id==="face").warps.find(w=>w.parameter==="ParamAngleX");
 assert.deepEqual(faceTurn.keyforms.map(k=>k.value),[-30,-22.5,-15,-7.5,0,7.5,15,22.5,30]);
 assert.ok(faceTurn.keyforms.find(k=>k.value===0).offsets.every(v=>v===0));
 // The actual mouth feature grid contains a bounded non-additive
 // yaw/pitch width response. Opposite corners must not just sum axes.
 {
  const d=model.deformers.find(d=>d.id==="mouthWarp"),w=d.warp2d;
  const offsets=(x,y)=>w.keyforms2d[w.valuesY.indexOf(y)*w.valuesX.length+w.valuesX.indexOf(x)].offsets;
  const mixed=offsets(30,30),yaw=offsets(30,0),pitch=offsets(0,30);
  assert.ok(mixed.some((v,i)=>i%2===0&&Math.abs(v-yaw[i]-pitch[i])>.15),"Mouth lattice must include actual oblique correction");
  assert.ok(mixed.every((v,i)=>Math.abs(v-yaw[i]-pitch[i])<10),"Oblique correction must remain bounded");
 }
 // The generated physical-yaw midpoint is a real nonlinear sample, not
 // a duplicate of linear interpolation. Compare a moving head vertex.
 const end=faceTurn.keyforms.find(k=>k.value===30).offsets,mid=faceTurn.keyforms.find(k=>k.value===15).offsets;
 const strongest=end.reduce((best,v,i)=>i%2===0&&Math.abs(v)>Math.abs(end[best])?i:best,0);
 assert.ok(Math.abs(end[strongest])>.01);
 assert.ok(Math.abs(mid[strongest]-end[strongest]*Math.sin(Math.PI/12)/Math.sin(Math.PI/6))<.0002);
 assert.ok(Math.abs(mid[strongest]-end[strongest]*.5)>.0001);
 for(const angle of [7.5,22.5]){
  const offsets=faceTurn.keyforms.find(k=>k.value===angle).offsets;
  const factor=Math.sin(angle*Math.PI/180)/Math.sin(Math.PI/6);
  assert.ok(Math.abs(offsets[strongest]-end[strongest]*factor)<.0002);
  const lo=faceTurn.keyforms.find(k=>k.value===angle-7.5).offsets[strongest],hi=faceTurn.keyforms.find(k=>k.value===angle+7.5).offsets[strongest];
  assert.ok(Math.abs(offsets[strongest]-(lo+hi)/2)>.00001,"New stop must be an analytic sample");
 }
 // At positive yaw, the screen-left eye is the near side. Translation
 // cancels when measuring the horizontal grid span; near expansion
 // must grow more slowly at the midpoint while the far law is retained.
 const near=model.deformers.find(d=>d.id==="eyeWarp_R");
 const far=model.deformers.find(d=>d.id==="eyeWarp_L");
 const spanDelta=(d,angle)=>{const w=d.warp2d,k=w.valuesY.indexOf(0)*w.valuesX.length+w.valuesX.indexOf(angle),f=w.keyforms2d[k].offsets;return f[d.grid.cols*2]-f[0];};
 const a=Math.sin(Math.PI/12)/Math.sin(Math.PI/6);
 for(const [d,factor] of [[near,a*(.65+.35*a)],[far,a]]){
  const full=spanDelta(d,30),half=spanDelta(d,15);
  assert.ok(Math.abs(full)>.2,"fixture must exercise foreshortening");
  assert.ok(Math.abs(half-full*factor)<=.21,"authored width progression");
 }
 // Real generated output: two independent springs, neutral root, distinct
 // editable keyforms, original parent and no automatic motion for a pin.
 // Independent reference interpolation over the exported source mesh.
 // For a weighted attachment every target column has a real parent contact.
 // Do not call the implementation being tested to construct expected offsets.
 function contactDisplacement(source,frame,x,y){
  if(source.deformer!=="headDeformer"||!source.mesh)return null;
  const m=source.mesh,u=(x-source.transform.x)/source.width,v=(y-source.transform.y)/source.height;
  for(let i=0;i<m.indices.length;i+=3){
   const ids=m.indices.slice(i,i+3),[a,b,c]=ids.map(k=>m.vertices.slice(k*2,k*2+2));
   const det=(b[0]-a[0])*(c[1]-a[1])-(b[1]-a[1])*(c[0]-a[0]);
   if(Math.abs(det)<1e-12)continue;
   const q=((u-a[0])*(c[1]-a[1])-(v-a[1])*(c[0]-a[0]))/det;
   const r=((b[0]-a[0])*(v-a[1])-(b[1]-a[1])*(u-a[0]))/det;
   if(q>=-1e-9&&r>=-1e-9&&q+r<=1+1e-9){
    const weights=[1-q-r,q,r];
    return [0,1].map(axis=>ids.reduce((sum,k,j)=>sum+frame.offsets[k*2+axis]*weights[j],0)*(axis?source.height:source.width));
   }
  }
  return null;
 }
 function weightedAttachmentMatches(p,follow,source){
  if(!source||!source.mesh)return false;
  const rootY=p.transform.y+p.height/2;
  for(const w of follow){
   const parent=source.warps?.find(q=>q.parameter===w.parameter);
   if(!parent||parent.keyforms.length!==w.keyforms.length)return false;
   for(const f of w.keyforms){
    const frame=parent.keyforms.find(q=>q.value===f.value);
    if(!frame)return false;
    const center=contactDisplacement(source,frame,p.transform.x,rootY);
    if(!center)return false;
    for(let i=0;i<p.mesh.vertices.length;i+=2){
     const x=p.mesh.vertices[i],y=p.mesh.vertices[i+1];
     const root=contactDisplacement(source,frame,p.transform.x+x*p.width,rootY);
     if(!root)return false;
     const t=Math.max(0,Math.min(1,.5-y)),weight=1-t*t*(3-2*t);
     const expected=[(center[0]+weight*(root[0]-center[0]))/p.width,(center[1]+weight*(root[1]-center[1]))/p.height];
     if(Math.abs(f.offsets[i]-expected[0])>1e-7||Math.abs(f.offsets[i+1]-expected[1])>1e-7)return false;
    }
   }
  }
  return true;
 }
 let weightedAttachments=0;
 for(const id of ["extra_head_ribbon","extra_ear_earring_R"]){
  const p=model.parts.find(p=>p.id===id),parameter="SbrSway_"+id;
  assert.equal(p.deformer,"headDeformer");
  assert.deepEqual(model.parameters.find(p=>p.id===parameter),{id:parameter,name:"Sway "+id,min:-1,max:1,default:0});
  const spring=model.physics.find(r=>r.output.parameter===parameter);
  // Independent expected authoring defaults: ribbon retains its original
  // response; earring prioritizes roll. Do not derive the oracle from
  // accessoryMotionProfile, since that would mask a generator regression.
  const earring=id==="extra_ear_earring_R";
  const roll=earring ? .8:.65,yaw=earring ? .2:.35;
  const stiffness=earring?72:60,damping=earring?8:7;
  const expectedInputs=[["ParamAngleZ","ParamBodyAngleZ",roll],["ParamAngleX","ParamBodyAngleX",yaw]].flatMap(([head,body,weight])=>{
   const torso=model.parameters.find(p=>p.id===body&&p.min<p.max);
   return torso?[{parameter:head,weight:weight*.8,mode:"lag"},{parameter:body,weight:weight*.2,mode:"lag"}]:[{parameter:head,weight,mode:"lag"}];
  });
  assert.deepEqual(spring.inputs,expectedInputs);
  assert.ok(spring.stiffness>=stiffness*.8&&spring.stiffness<=stiffness*1.25);
  assert.ok(Math.abs(spring.damping/Math.sqrt(spring.stiffness)-damping/Math.sqrt(stiffness))<1e-10);
  assert.ok(Math.abs(spring.inputs.reduce((sum,input)=>sum+input.weight,0)-1)<1e-12);
  assert.equal(p.warps[0].parameter,parameter);
   const follow=p.warps.filter(w=>w.parameter==="ParamAngleX"||w.parameter==="ParamAngleY");
   if(id==="extra_head_ribbon"){
    assert.equal(follow.length,2);
    assert.ok(follow.some(w=>w.keyforms.some(f=>f.offsets.some(v=>Math.abs(v)>1e-6))));
   }
   for(const w of follow){
    assert.ok(w.keyforms.find(f=>f.value===0).offsets.every(v=>v===0));
    for(const f of w.keyforms){
     assert.equal(f.offsets.length,p.mesh.vertices.length);
     assert.ok(f.offsets.every(Number.isFinite));
    }
   }
   const rigid=follow.every(w=>w.keyforms.every(f=>f.offsets.every((v,i)=>Math.abs(v-f.offsets[i%2])<1e-10)));
   if(!rigid){
    const parents=id==="extra_ear_earring_R"?["face"]:["hair_front","hair_back","face"];
    assert.ok(parents.some(name=>weightedAttachmentMatches(p,follow,model.parts.find(q=>q.id===name))),"Weighted root must follow actual parent keyforms with smooth release: "+id);
    weightedAttachments++;
   }
  const [minus,rest,plus]=p.warps[0].keyforms;
  assert.deepEqual([minus.value,rest.value,plus.value],[-1,0,1]);
  for(let i=0;i<p.mesh.vertices.length;i+=2){
   assert.equal(rest.offsets[i],0);assert.equal(rest.offsets[i+1],0);
   assert.equal(plus.offsets[i+1],0);assert.equal(minus.offsets[i+1],0);
   assert.ok(Math.abs(plus.offsets[i]+minus.offsets[i])<1e-12);
   if(p.mesh.vertices[i+1]===.5)assert.equal(plus.offsets[i],0);
  }
  assert.ok(plus.offsets.some(v=>v>0));
 }
 assert.ok(weightedAttachments>0,"Generated fixture must exercise non-rigid multi-anchor attachment");
 assert.equal(model.parts.find(p=>p.id==="extra_head_pin").warps,undefined);
 // Actual imported chains use existing engine graph and independent outputs.
 for(const [prefix,body] of [["extra_head_hair_chain_lock_",false],["extra_body_tail_chain_fox_",true]]){
  const first=model.parts.find(p=>p.id===prefix+"1"),second=model.parts.find(p=>p.id===prefix+"2");
  assert.ok(first&&second);
  const root=model.deformers.find(d=>d.id===first.deformer),tip=model.deformers.find(d=>d.id===second.deformer);
  assert.equal(tip.parent,root.id);
  const chain=model.physicsChains.find(c=>c.anchorDeformer===root.parent&&c.segments[0].output.parameter===root.bindings[0].parameter);
  assert.ok(chain);assert.equal(chain.segments.length,2);
  assert.ok(chain.segments.every(s=>s.limitToParameterRange===true));
  assert.equal(chain.segments[1].output.parameter,tip.bindings[0].parameter);
  assert.ok(!first.warps&&!second.warps);
  assert.ok(first.mesh.vertices.length>=20&&second.mesh.vertices.length>=20);
  for(const p of [first,second]){
   const d=model.deformers.find(d=>d.id===p.deformer),binding=d.bindings[0];
   const limit=model.parameters.find(v=>v.id===binding.parameter);
   assert.ok([12,9,6,3].includes(limit.max));assert.equal(binding.from,limit.min);assert.equal(binding.to,limit.max);
   assert.equal(model.physics.some(r=>r.output.parameter==="SbrSway_"+p.id),false);
  }
  assert.equal(root.parent,body?"sbrAutoAnchor_extra_body_tail_chain_fox":"headDeformer");
  if(body)assert.ok(first.order<model.parts.find(p=>p.id==="body").order);
 }
 // An upward/diagonal three-piece tail has explicit non-downward rest angles.
 const arcParts=[1,2,3].map(n=>model.parts.find(p=>p.id==="extra_body_tail_path_arc_"+n));
 const arcNodes=arcParts.map(p=>model.deformers.find(d=>d.id===p.deformer));
 const arc=model.physicsChains.find(c=>c.anchorDeformer==="sbrAutoAnchor_extra_body_tail_path_arc");
 assert.ok(arc);assert.equal(arc.segments.length,3);assert.equal(arc.gravity.strength,1.5);
 assert.ok(arc.segments.every(s=>s.limitToParameterRange===true));
 assert.ok(arc.segments[0].restAngle>0&&arc.segments[0].restAngle<90);
 assert.ok(Math.abs(arc.segments[1].restAngle)>5);
 assert.equal(arcNodes[1].parent,arcNodes[0].id);assert.equal(arcNodes[2].parent,arcNodes[1].id);
 assert.deepEqual(arcNodes[0].pivot,model.deformers.find(d=>d.id===arc.anchorDeformer).pivot);
 // The constraint range and rotation binding must remain consistent after
 // collision preflight. No hidden change to the authored neutral pose.
 for(const d of arcNodes){
  const b=d.bindings[0],p=model.parameters.find(p=>p.id===b.parameter);
  assert.equal(p.default,0);assert.equal(p.min,-p.max);
  assert.ok([12,9,6,3].includes(p.max));
  assert.equal(b.from,p.min);assert.equal(b.to,p.max);
 }
 // Explicit animal roles: opposite root directions and two lag inputs.
 for(const [id,ear] of [["extra_ear_fox_ear_L",true],["extra_body_tail_down",false]]){
  const part=model.parts.find(p=>p.id===id),parameter="SbrSway_"+id;
  assert.ok(part?.mesh);
  const spring=model.physics.find(r=>r.output.parameter===parameter);
  assert.ok(spring);
  const expectedInputs=[["ParamAngleZ","ParamBodyAngleZ",.65],["ParamAngleX","ParamBodyAngleX",.35]].flatMap(([head,body,weight])=>{
   if(!ear)return [{parameter:body,weight,mode:"lag"}];
   const torso=model.parameters.find(p=>p.id===body&&p.min<p.max);
   return torso?[{parameter:head,weight:weight*.8,mode:"lag"},{parameter:body,weight:weight*.2,mode:"lag"}]:[{parameter:head,weight,mode:"lag"}];
  });
  assert.deepEqual(spring.inputs,expectedInputs);
  assert.ok(spring.stiffness>=(ear?75:24)*.8&&spring.stiffness<=(ear?75:24)*1.25);
  const warp=part.warps.find(w=>w.parameter===parameter),plus=warp.keyforms[2].offsets;
  assert.ok(warp.keyforms[1].offsets.every(v=>v===0));
  const extent=Math.min(ear?.08:.16,part.height*(ear?.07:.12)/part.width);
  for(let i=0;i<part.mesh.vertices.length;i+=2){
   const t=Math.max(0,Math.min(1,.5+(ear?1:-1)*part.mesh.vertices[i+1]));
   assert.ok(Math.abs(plus[i]-extent*t*t)<1e-10);assert.equal(plus[i+1],0);
  }
  assert.ok(plus.some(v=>v>0));
  if(!ear)assert.ok(part.order<model.parts.find(p=>p.id==="body").order);
 }
 // A body-warp child retains its nonlinear attachment but has separate sway.
 const scarf=model.parts.find(p=>p.id==="extra_body_scarf"),scarfParam="SbrSway_"+scarf.id;
 assert.equal(scarf.deformer,"bodyWarp");
 assert.equal(scarf.warps[0].parameter,scarfParam);
 assert.deepEqual(model.physics.find(r=>r.output.parameter===scarfParam).inputs,[{parameter:"ParamBodyAngleZ",weight:.65,mode:"lag"},{parameter:"ParamBodyAngleX",weight:.35,mode:"lag"}]);
 const bodyGrid=model.deformers.find(d=>d.id==="bodyWarp").grid;
 for(const f of scarf.warps[0].keyforms)for(let i=0;i<scarf.mesh.vertices.length;i+=2){
  const x=scarf.transform.x+(scarf.mesh.vertices[i]+f.offsets[i])*scarf.width;
  const y=scarf.transform.y+(scarf.mesh.vertices[i+1]+f.offsets[i+1])*scarf.height;
  assert.ok(x>bodyGrid.points[0]&&x<bodyGrid.points[bodyGrid.cols*2]);
  assert.ok(y<bodyGrid.points[1]&&y>bodyGrid.points[bodyGrid.rows*(bodyGrid.cols+1)*2+1]);
 }
 // Prove that a malformed prepared AI layer result cannot replace the
 // current document. Use the actual native import route, not a mock rig.
 const originalState=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 const detached=await page.evaluate(()=>{
  const c=document.createElement("canvas");c.width=c.height=256;
  const ctx=c.getContext("2d");ctx.fillStyle="#3300cc";ctx.fillRect(12,12,8,8);
  return c.toDataURL("image/png").split(",")[1];
 });
 let selectedBundle=structuredClone(bundle);
 selectedBundle.layers.find(l=>l.name==="iris_L.png").png=detached;
 await page.unroute("**/local-layers");
 await page.route("**/local-layers",route=>route.fulfill({contentType:"application/json",headers:{"X-SBR-Source":sourceToken,"X-SBR-Draft-Recovery":"1"},body:JSON.stringify(selectedBundle)}));
 assert.equal(await page.evaluate(()=>window.sbrIkiImportNativePsd()),true);
 await page.waitForFunction(()=>window.sbrIkiNativeImportStatus().state==="rejected",{},{timeout:60000});
 const rejectedReceipt=await page.evaluate(()=>window.sbrIkiNativeImportStatus());
 assert.equal(rejectedReceipt.source,sourceToken);
 assert.match(rejectedReceipt.error,/Source alignment: iris_L does not overlap eye_L/);
 assert.equal(rejectedReceipt.recoverySource,undefined,"Preflight failures must never create recovery drafts");
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin("recovery")),false);
 await page.waitForFunction(()=>document.body.textContent.includes("Source alignment: iris_L does not overlap eye_L"),{},{timeout:60000});
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 assert.equal((await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}))).revision,originalState.revision);
 assert.deepEqual(decode(await readExport()),model,"Rejected source must preserve the previous rig");
 // Eye crop bounds overlap the iris, but neither painted strip intersects
 // the iris. Real alpha inspection must reject before the rig is replaced.
 const hollow=await page.evaluate(()=>{
  const c=document.createElement("canvas");c.width=c.height=256;
  const ctx=c.getContext("2d");ctx.fillStyle="#fff";ctx.fillRect(139,92,5,22);ctx.fillRect(172,92,5,22);
  return c.toDataURL("image/png").split(",")[1];
 });
 selectedBundle=structuredClone(bundle);
 selectedBundle.layers.find(l=>l.name==="eye_L.png").png=hollow;
 assert.equal(await page.evaluate(()=>window.sbrIkiImportNativePsd()),true);
 await page.waitForFunction(()=>window.sbrIkiNativeImportStatus().state==="rejected",{},{timeout:60000});
 assert.match((await page.evaluate(()=>window.sbrIkiNativeImportStatus())).error,/no shared alpha pixels/);
 assert.equal((await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}))).revision,originalState.revision);
 assert.deepEqual(decode(await readExport()),model);
 // Retry with the original valid bundle, proving the failed import did not
 // poison the shared importer or replace its existing provenance.
 selectedBundle=bundle;
 assert.equal(await page.evaluate(()=>window.sbrIkiImportNativePsd()),true);
 await page.waitForFunction(rev=>{const s=window.sbrIkiLocalCommand({op:"inspect",offset:0});return s.ready&&s.revision>rev;},originalState.revision,{timeout:60000});
 assert.deepEqual(decode(await readExport()),model);
 {const {state,source,trace}=await page.evaluate(()=>window.sbrIkiNativeImportStatus());assert.deepEqual({state,source},{state:"committed",source:sourceToken});assert.equal(trace.length,12);assert.ok(trace.every(row=>row.state==="ok"));}
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin("recovery")),false);
 // Tune one generated sway preset through the real Advanced rig UI.
 const swayId="extra_head_ribbon";
 await page.locator("summary").filter({hasText:"Advanced rig tools"}).click();
 // Explicit local attachment edit, preserve all non-follow data and Undo.
 {
  const before=decode(await readExport());
  await page.locator("summary").filter({hasText:"Accessory attachment"}).click();
  await page.getByLabel("SBR attachment layer",{exact:true}).selectOption(swayId);
  const parent=await page.getByLabel("SBR attachment parent",{exact:true}).locator("option").evaluateAll(options=>options.map(o=>o.value).find(v=>v==="hair_front")??options.find(o=>o.value)?.value);
  assert.ok(parent);
  await page.getByLabel("SBR attachment parent",{exact:true}).selectOption(parent);
  await page.getByLabel("SBR attachment mode",{exact:true}).selectOption("rigid");
  await page.getByLabel("SBR attachment strength",{exact:true}).fill("50");
  page.once("dialog",d=>d.accept());
  await page.getByRole("button",{name:"Bake attachment",exact:true}).click();
  const half=decode(await readExport()),target=half.parts.find(p=>p.id===swayId),prior=before.parts.find(p=>p.id===swayId);
  const axes=["ParamAngleX","ParamAngleY"];
  const follow=target.warps.filter(w=>axes.includes(w.parameter));
  assert.equal(follow.length,2);
  assert.ok(follow.some(w=>w.keyforms.some(f=>f.offsets.some(v=>Math.abs(v)>1e-6))));
  for(const w of follow)for(const f of w.keyforms)assert.ok(f.offsets.every((v,i)=>Math.abs(v-f.offsets[i%2])<1e-10));
  assert.deepEqual({...half,parts:half.parts.map(p=>p.id===swayId?{...p,warps:prior.warps}:p)},before);
  await page.getByLabel("SBR attachment strength",{exact:true}).fill("100");
  page.once("dialog",d=>d.accept());
  await page.getByRole("button",{name:"Bake attachment",exact:true}).click();
  const full=decode(await readExport()),after=full.parts.find(p=>p.id===swayId);
  for(const w of follow){
   const f=after.warps.find(q=>q.parameter===w.parameter);
   assert.deepEqual(w.keyforms,f.keyforms.map(k=>({...k,offsets:k.offsets.map(v=>v*.5)})));
  }
  assert.deepEqual(after.warps.filter(w=>!axes.includes(w.parameter)),prior.warps.filter(w=>!axes.includes(w.parameter)));
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(decode(await readExport()),half);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(decode(await readExport()),before);
  await page.locator("summary").filter({hasText:"Accessory attachment"}).click();
 }
 // Actual mirrored brush on the prepared bilateral shin channels.
 {
  const before=decode(await readExport()),r=before.parts.find(p=>p.id==="extra_body_shin_R"),l=before.parts.find(p=>p.id==="extra_body_shin_L");
  const axis=r.warps.findIndex(w=>w.parameter==="SbrKnee_R"),la=l.warps.findIndex(w=>w.parameter==="SbrKnee_L");
  const point=Array.from({length:r.mesh.vertices.length/2},(_,i)=>i).find(i=>{
   const x=r.mesh.vertices[2*i],y=r.mesh.vertices[2*i+1];
   return Math.abs(y)<.45&&Math.abs(y)>.01&&l.mesh.vertices.some((v,k)=>k%2===0&&Math.abs(v+x)<1e-7&&Math.abs(l.mesh.vertices[k+1]-y)<1e-7)&&r.warps[axis].keyforms.some(f=>Math.abs(f.offsets[2*i])+Math.abs(f.offsets[2*i+1])>1e-6);
  });
  assert.ok(point!==undefined);
  await page.getByLabel("SBR keyform",{exact:true}).selectOption(JSON.stringify({kind:"part",id:r.id,axis}));
  await page.getByLabel("SBR point",{exact:true}).fill(String(point));
  await page.locator("summary").filter({hasText:"Partial re-rig"}).click();
  await page.locator("summary").filter({hasText:"Motion weight brush"}).click();
  await page.getByLabel("SBR brush radius",{exact:true}).fill("20");
  await page.getByLabel("SBR brush strength",{exact:true}).fill("50");
  await page.getByLabel("SBR mirrored brush",{exact:true}).check();
  page.once("dialog",d=>d.accept());
  await page.getByRole("button",{name:"Apply motion brush",exact:true}).click();
  const out=decode(await readExport()),expected=structuredClone(before);
  for(const [prior,k,x] of [[r,axis,r.mesh.vertices[2*point]],[l,la,-r.mesh.vertices[2*point]]]){
   const part=expected.parts.find(p=>p.id===prior.id),warp=part.warps[k],neutral=warp.keyforms.find(f=>f.value===0).offsets;
   for(const f of warp.keyforms)f.offsets=f.offsets.map((v,i)=>{
    const j=i-i%2,px=part.mesh.vertices[j],py=part.mesh.vertices[j+1];
    const u=Math.max(0,1-Math.hypot(px-x,py-r.mesh.vertices[2*point+1])/.2),weight=Math.abs(py-.5)<1e-8?0:u*u*(3-2*u);
    const factor=1-.5*weight;return v===neutral[i]||factor===1?v:neutral[i]+(v-neutral[i])*factor;
   });
   assert.notDeepEqual(part.warps[k],prior.warps[k]);
  }
  assert.deepEqual(out,expected);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(decode(await readExport()),before);
  await page.locator("summary").filter({hasText:"Partial re-rig"}).click();
  // Execute the identical mirrored edit through the local Agent contract.
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  const state=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  const request={session:state.session,revision:state.revision,edit:{type:"keyform.motion_weight",target:{kind:"part",id:r.id,axis},point,radius:.2,strength:.5,paired:true}};
  const applied=await page.evaluate(input=>window.sbrIkiAgentApply(input),request);
  assert.ok(applied.ok,JSON.stringify(applied));assert.equal(applied.localOnly,true);assert.equal(applied.remote,"not_negotiated");
  assert.ok(applied.revision>state.revision);
  assert.equal((await page.evaluate(input=>window.sbrIkiAgentApply(input),request)).ok,false);
  assert.deepEqual(decode(await readExport()),expected);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(decode(await readExport()),before);
 }
 // Create a facial preset without modifying textures, geometry or built-ins.
 const beforeCustom=decode(await readExport());
 await page.locator("summary").filter({hasText:"Custom expressions"}).click();
 await page.getByLabel("SBR custom expression name",{exact:true}).fill("soft");
 await page.getByLabel("SBR custom expression description",{exact:true}).fill("Soft smile");
 await page.getByLabel("SBR custom value ParamMouthForm",{exact:true}).fill("0.5");
 await page.getByRole("button",{name:"Save custom expression",exact:true}).click();
 const expectedCustom=structuredClone(beforeCustom);
 const mouth=beforeCustom.parameters.find(p=>p.id==="ParamMouthForm");
 expectedCustom.expressions.push({id:"sbr_soft",description:"Soft smile",fadeIn:.4,fadeOut:.4,parameters:[{parameter:"ParamMouthForm",value:.5-mouth.default,blend:"add"}]});
 assert.deepEqual(decode(await readExport()),expectedCustom);
 await page.locator("summary").filter({hasText:"Expression mix preview"}).click();
 await page.getByLabel("SBR expression choice",{exact:true}).selectOption("sbr_soft");
 await page.getByRole("button",{name:"Add expression",exact:true}).click();
 assert.deepEqual(decode(await readExport()),expectedCustom);
 await page.getByRole("button",{name:"Clear expression mix",exact:true}).click();
 await page.locator("summary").filter({hasText:"Expression mix preview"}).click();
 page.once("dialog",d=>d.accept());
 await page.getByRole("button",{name:"Delete custom expression",exact:true}).click();
 assert.deepEqual(decode(await readExport()),beforeCustom);
 await page.locator("summary").filter({hasText:"Custom expressions"}).click();
 {
 // Refine one existing part-local motion channel without changing the rest.
 const partialBefore=decode(await readExport());
 await page.getByLabel("SBR keyform",{exact:true}).selectOption(JSON.stringify({kind:"part",id:swayId,axis:0}));
 await page.locator("summary").filter({hasText:"Partial re-rig"}).click();
 await page.getByRole("button",{name:"Insert intermediate X / 1D stops",exact:true}).click();
 const refined=decode(await readExport()),expectedRefined=structuredClone(partialBefore);
 const sourceWarp=expectedRefined.parts.find(p=>p.id===swayId).warps[0];
 sourceWarp.keyforms=sourceWarp.keyforms.flatMap((f,i,a)=>i===a.length-1?[f]:[f,{value:f.value+(a[i+1].value-f.value)/2,offsets:f.offsets.map((v,j)=>v+(a[i+1].offsets[j]-v)*.5)}]);
 assert.deepEqual(refined,expectedRefined);
 await page.getByLabel("SBR partial strength",{exact:true}).fill("50");
 page.once("dialog",d=>d.accept());
 await page.getByRole("button",{name:"Apply partial strength",exact:true}).click();
 const expectedStrength=structuredClone(expectedRefined),sw=expectedStrength.parts.find(p=>p.id===swayId).warps[0],rest=sw.keyforms.find(f=>f.value===0).offsets;
 sw.keyforms=sw.keyforms.map(f=>({...f,offsets:f.offsets.map((v,i)=>v===rest[i]?v:rest[i]+(v-rest[i])*.5)}));
 assert.deepEqual(decode(await readExport()),expectedStrength);
 // Restore via existing source import used below; first undo both operations.
 await page.getByRole("button",{name:"Undo",exact:true}).click();
 assert.deepEqual(decode(await readExport()),expectedRefined);
 await page.getByRole("button",{name:"Undo",exact:true}).click();
 assert.deepEqual(decode(await readExport()),partialBefore);
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 const state=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 const applied=await page.evaluate(input=>window.sbrIkiAgentApply(input),{session:state.session,revision:state.revision,edit:{type:"keyform.rebuild",target:{kind:"part",id:swayId,axis:0},operation:"insertX",strength:1}});
 assert.ok(applied.ok,JSON.stringify(applied));assert.deepEqual(decode(await readExport()),expectedRefined);
 await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(decode(await readExport()),partialBefore);
 await page.locator("summary").filter({hasText:"Partial re-rig"}).click();
 }
 await page.getByLabel("SBR sway layer",{exact:true}).selectOption(swayId);
 await page.getByLabel("SBR sway root",{exact:true}).fill("90");
 assert.equal(await page.getByRole("button",{name:"Rebuild sway anchor"}).isDisabled(),true);
 await page.getByLabel("SBR sway root",{exact:true}).fill("40");
 await page.getByLabel("SBR sway strength",{exact:true}).fill("50");
 page.once("dialog",d=>d.accept());
 await page.getByRole("button",{name:"Rebuild sway anchor"}).click();
 await page.waitForFunction(()=>document.body.textContent.includes("Applied — use the editor Undo / Redo"));
 const tuned=decode(await readExport()),beforeSway=model.parts.find(p=>p.id===swayId),afterSway=tuned.parts.find(p=>p.id===swayId);
 const plus=afterSway.warps[0].keyforms[2].offsets;
 for(let i=0;i<plus.length;i+=2){
  const t=Math.max(0,Math.min(1,(.5-afterSway.mesh.vertices[i+1]-.4)/.6));
  assert.ok(Math.abs(plus[i]-Math.min(.08,afterSway.height*.07/afterSway.width)*.5*t*t)<1e-10);
  assert.equal(plus[i+1],0);
 }
 assert.notDeepEqual(afterSway.warps,beforeSway.warps);
 const expectedTuned=structuredClone(model);expectedTuned.parts.find(p=>p.id===swayId).warps=afterSway.warps;
 assert.deepEqual(tuned,expectedTuned,"Only the selected sway channel may change");
 // Exercise actual local authoring of union masks and keyed occlusion.
 await page.getByLabel("SBR mask target",{exact:true}).selectOption("extra_head_pin");
 for(const id of ["face","hair_front"]){
  await page.getByLabel("SBR mask source",{exact:true}).selectOption(id);
  await page.getByRole("button",{name:"Add mask source",exact:true}).click();
 }
 await page.getByRole("button",{name:"Apply layer mask",exact:true}).click();
 const clipped=decode(await readExport());
 const clipExpected=structuredClone(tuned);clipExpected.parts.find(p=>p.id==="extra_head_pin").clip={masks:["face","hair_front"]};
 assert.deepEqual(clipped,clipExpected);
 await page.getByLabel("SBR mask mode",{exact:true}).selectOption("occlusion");
 await page.getByLabel("SBR mask parameter",{exact:true}).selectOption("ParamAngleX");
 page.once("dialog",d=>d.accept());
 await page.getByRole("button",{name:"Apply layer mask",exact:true}).click();
 const hidden=decode(await readExport()),hideExpected=structuredClone(tuned),angle=tuned.parameters.find(p=>p.id==="ParamAngleX");
 hideExpected.parts.find(p=>p.id==="extra_head_pin").occlusion={by:["face","hair_front"],parameter:angle.id,stops:[{value:angle.min,amount:0},{value:angle.default,amount:0},{value:angle.max,amount:1}]};
 assert.deepEqual(hidden,hideExpected);
 // The same agent route must require explicit replacement and preserve Undo.
 {
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  const state=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  const request={session:state.session,revision:state.revision,edit:{type:"part.mask",id:"extra_head_pin",mode:"none",sources:[],parameter:null,amounts:null,replace:false}};
  assert.equal((await page.evaluate(input=>window.sbrIkiAgentApply(input),request)).ok,false);
  assert.deepEqual(decode(await readExport()),hidden);
  request.edit.replace=true;
  const applied=await page.evaluate(input=>window.sbrIkiAgentApply(input),request);
  assert.ok(applied.ok,JSON.stringify(applied));assert.deepEqual(decode(await readExport()),tuned);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(decode(await readExport()),hidden);
 }
 await page.getByLabel("SBR mask mode",{exact:true}).selectOption("none");
 page.once("dialog",d=>d.accept());
 await page.getByRole("button",{name:"Apply layer mask",exact:true}).click();
 assert.deepEqual(decode(await readExport()),tuned);
 await page.getByLabel("SBR layer blend",{exact:true}).selectOption("screen");
 const screenEdited=decode(await readExport()),screenExpected=structuredClone(tuned);
 screenExpected.parts.find(p=>p.id==="extra_head_pin").blendMode="screen";
 assert.deepEqual(screenEdited,screenExpected);
 await page.getByLabel("SBR layer blend",{exact:true}).selectOption("multiply");
 const multiplyExpected=structuredClone(tuned);multiplyExpected.parts.find(p=>p.id==="extra_head_pin").blendMode="multiply";
 assert.deepEqual(decode(await readExport()),multiplyExpected);
 await page.getByLabel("SBR layer blend",{exact:true}).selectOption("normal");
 assert.deepEqual(decode(await readExport()),tuned);
 // Group two consumers, then move them as a block without changing artwork.
 for(const target of ["extra_head_pin","extra_head_ribbon"]){
  await page.getByLabel("SBR mask target",{exact:true}).selectOption(target);
  await page.getByLabel("SBR mask mode",{exact:true}).selectOption("clip");
  // Selecting the same target after clearing retains draft sources; add only absent entries.
  const source=page.getByLabel("SBR mask source",{exact:true});
  if(await source.locator('option[value="face"]').count()){
   await source.selectOption("face");await page.getByRole("button",{name:"Add mask source",exact:true}).click();
  }
  if(await page.getByRole("button",{name:"Remove mask source hair_front",exact:true}).count())await page.getByRole("button",{name:"Remove mask source hair_front",exact:true}).click();
  await page.getByRole("button",{name:"Apply layer mask",exact:true}).click();
 }
 // The authored face mask already has consumers (e.g. brows). A shared
 // group includes those too, but not the face source itself. Establish the
 // expected membership from the untouched baseline, not from the move result.
 const priorConsumers=tuned.parts.filter(p=>p.clip?.masks.length===1&&p.clip.masks[0]==="face").map(p=>p.id);
 assert.ok(priorConsumers.length>=1,"Fixture must exercise existing face-mask consumers");
 const groupIds=new Set([...priorConsumers,"extra_head_pin","extra_head_ribbon"]);
 const grouped=decode(await readExport());
 const expectedGrouped=structuredClone(tuned);
 for(const id of ["extra_head_pin","extra_head_ribbon"])expectedGrouped.parts.find(p=>p.id===id).clip={masks:["face"]};
 assert.deepEqual(grouped,expectedGrouped,"Only the two new clip assignments may change");
 await page.getByLabel("SBR move mask group",{exact:true}).check();
 const visibleMembers=await page.getByLabel("SBR mask group members",{exact:true}).textContent();
 assert.deepEqual(visibleMembers.replace("Moving together: ","").split(", ").sort(),[...groupIds].sort());
 await page.getByRole("button",{name:"Move to back",exact:true}).click();
 const movedGroup=decode(await readExport()),ordered=[...grouped.parts].sort((a,b)=>a.order-b.order);
 const sequence=[...ordered.filter(p=>groupIds.has(p.id)),...ordered.filter(p=>!groupIds.has(p.id))];
 const orderMap=new Map(sequence.map((p,i)=>[p.id,i]));
 const groupExpected=structuredClone(grouped);for(const p of groupExpected.parts)p.order=orderMap.get(p.id);
 assert.deepEqual(movedGroup,groupExpected);
 await page.getByLabel("SBR mask target",{exact:true}).selectOption("extra_head_pin");
 await page.getByRole("button",{name:"Remove mask source face",exact:true}).click();
 await page.getByLabel("SBR mask source",{exact:true}).selectOption("extra_head_ribbon");
 await page.getByRole("button",{name:"Add mask source",exact:true}).click();
 page.once("dialog",d=>d.accept());
 await page.getByRole("button",{name:"Apply layer mask",exact:true}).click();
 const nestedExpected=structuredClone(movedGroup);
 nestedExpected.parts.find(p=>p.id==="extra_head_pin").clip={masks:["extra_head_ribbon"],nested:true};
 assert.deepEqual(decode(await readExport()),nestedExpected);
 // Restore the original source for all existing mesh/atlas regressions.
 const tunedState=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 assert.equal(await page.evaluate(()=>window.sbrIkiImportNativePsd()),true);
 await page.waitForFunction(rev=>{const s=window.sbrIkiLocalCommand({op:"inspect",offset:0});return s.ready&&s.revision>rev;},tunedState.revision,{timeout:60000});
 assert.deepEqual(decode(await readExport()),model);
 await page.unroute("**/local-layers");
 await page.route("**/local-layers",route=>route.fulfill({contentType:"application/json",headers:{"X-SBR-Source":sourceToken},body:JSON.stringify(bundle)}));
 const initial=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 assert.ok(initial.ok&&initial.ready);
 const edit=await page.evaluate(q=>window.sbrIkiLocalCommand(q),{op:"apply",session:initial.session,revision:initial.revision,edit:{type:"part.transform",id:"face",field:"opacity",value:.95}});
 assert.ok(edit.ok,JSON.stringify(edit));
 assert.equal(decode(await readExport()).parts.find(p=>p.id==="face").transform.opacity,.95);
 const savedModel=decode(await readExport());
 saved=Buffer.from(JSON.stringify(savedModel));
 // Real Creator split-export snapshot: same geometry and original PNG bytes.
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
 await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
 const splitInfo=await page.evaluate(()=>window.sbrIkiSplitStatus());
 assert.equal(splitInfo.state,"ready",JSON.stringify(splitInfo));
 assert.equal(splitInfo.source,sourceToken,"Native prepared layers must retain source provenance");
 assert.equal(await page.evaluate(()=>window.sbrIkiExportBegin()),0);
 const readSplit=async(index,size,info=splitInfo)=>{
  const chunks=[];
  for(let offset=0;offset<size;offset+=24576){
   const length=Math.min(24576,size-offset);
   assert.equal(await page.evaluate(({token,index,offset,length})=>window.sbrIkiSplitChunk(token,index,offset,length),{token:info.token,index,offset,length}),true);
   await page.waitForFunction(()=>window.sbrIkiSplitChunkResult().state!=="pending");
   const result=await page.evaluate(()=>window.sbrIkiSplitChunkResult());
   assert.equal(result.state,"ready");assert.equal(result.token,info.token);assert.equal(result.index,index);assert.equal(result.offset,offset);
   const bytes=Buffer.from(result.data,"base64");assert.equal(bytes.length,length);chunks.push(bytes);
  }return Buffer.concat(chunks);
 };
 const actualDescriptor=JSON.parse((await readSplit(-1,splitInfo.descriptorBytes)).toString("utf8"));
 assert.equal(actualDescriptor.format,"sbr-texture-model/1");
 assert.deepEqual(actualDescriptor.model.parts,savedModel.parts);
 assert.deepEqual(actualDescriptor.model.deformers,savedModel.deformers);
 assert.deepEqual(actualDescriptor.model.parameters,savedModel.parameters);
 for(const [i,p] of splitInfo.pages.entries()){
  const bytes=await readSplit(i,p.bytes);assert.deepEqual(bytes,Buffer.from(savedModel.textures[i].source.split(",")[1],"base64"));
  assert.equal(createHash("sha256").update(bytes).digest("hex"),p.sha256);
  assert.equal(actualDescriptor.model.textures[i].source,"sbr-texture:"+p.sha256);
 }
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitChunk("wrong",-1,0,1)),null);
 assert.equal(await page.evaluate(token=>window.sbrIkiSplitMarkSaved(token),splitInfo.token),true);
 await page.evaluate(()=>window.sbrIkiSplitEnd());
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitStatus().state),"idle");
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
 await page.evaluate(()=>window.sbrIkiSplitEnd());
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitStatus().state),"idle");
 assert.deepEqual(decode(await readExport()),savedModel);
 for(const [i,entry] of splitInfo.pages.entries())separateTextures.set(entry.sha256,Buffer.from(savedModel.textures[i].source.split(",")[1],"base64"));
 saved=Buffer.from(JSON.stringify(actualDescriptor));
 // Replace the generated document in the SAME editor instance. Old preview
 // bytes, generated review and source provenance must not survive adoption.
 const oldRevision=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).revision);
 // Verify full PNG parity across sequential requests on one real renderer.
 const batchPreviewSequence=await page.evaluate(()=>{
  function shot(pose){const n=window.sbrIkiPreviewBegin(pose);try{if(!n)return {status:window.sbrIkiPreviewStatus()};let png="";for(let off=0;off<n;off+=24576)png+=window.sbrIkiPreviewChunk(off,Math.min(24576,n-off));return {status:"ok",png};}finally{window.sbrIkiPreviewEnd();}}
  const first=shot({}),smile=shot({ParamMouthForm:1}),bad=shot({SBR_Unknown_Test_Parameter:1}),blink=shot({ParamEyeLOpen:0,ParamEyeROpen:0}),last=shot({});
  return {first:first.status,smile:smile.status,bad:bad.status,blink:blink.status,last:last.status,neutralSame:first.png===last.png,valid:[first,smile,blink,last].every(x=>x.png?.startsWith("iVBORw0KGgo")),revision:window.sbrIkiLocalCommand({op:"inspect",offset:0}).revision};
 });
 assert.deepEqual(batchPreviewSequence,{first:"ok",smile:"ok",bad:"unknown_parameter",blink:"ok",last:"ok",neutralSame:true,valid:true,revision:oldRevision});
 // Isolate smile from other poses and verify native bridge failure categories.
 assert.equal(await page.evaluate(()=>window.sbrIkiPreviewBegin({SBR_Unknown_Test_Parameter:1})),0);
 assert.equal(await page.evaluate(()=>window.sbrIkiPreviewStatus()),"unknown_parameter");
 assert.equal(await page.evaluate(()=>window.sbrIkiPreviewBegin({ParamMouthForm:100001})),0);
 assert.equal(await page.evaluate(()=>window.sbrIkiPreviewStatus()),"parameter_range");
 assert.ok(await page.evaluate(()=>window.sbrIkiPreviewBegin({ParamMouthForm:1}))>0);
 assert.equal(await page.evaluate(()=>window.sbrIkiPreviewStatus()),"ok");
 assert.ok((await page.evaluate(()=>window.sbrIkiPreviewChunk(0,24))).startsWith("iVBORw0KGgo"));
 await page.evaluate(()=>window.sbrIkiPreviewEnd());
 assert.ok(await page.evaluate(()=>window.sbrIkiPreviewBegin({}))>0);
 assert.ok(await page.evaluate(()=>window.sbrIkiPreviewChunk(0,8)));
 assert.equal(await page.evaluate(()=>window.sbrIkiOpenNativeModel()),true);
 await page.waitForFunction(()=>window.sbrIkiNativeImportStatus().state!=="pending");
 assert.equal(await page.evaluate(()=>window.sbrIkiNativeImportStatus().state),"committed");
 await page.waitForFunction(rev=>{const x=window.sbrIkiLocalCommand({op:"inspect",offset:0});return x.ok&&x.ready&&x.revision>rev&&x.parts.length>0;},oldRevision);
 assert.equal(await page.evaluate(()=>window.sbrIkiPreviewChunk(0,8)),null,"Old document preview must be released");
 assert.equal(await page.evaluate(()=>window.sbrIkiNativeImportStatus().source),null,"Opened model cannot inherit prior generation source");
 assert.equal(await page.getByTestId("generated-pixel-review").count(),0);
 assert.equal(await page.evaluate(()=>window.sbrIkiExportBegin()),0,"Blob-backed models must not leak external references into legacy JSON");
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
 await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
 const reopened=await page.evaluate(()=>window.sbrIkiSplitStatus());
 assert.equal(reopened.state,"ready");assert.equal(reopened.parent,true);
 assert.deepEqual(JSON.parse((await readSplit(-1,reopened.descriptorBytes,reopened)).toString("utf8")),actualDescriptor);
 for(const [i,entry] of reopened.pages.entries())assert.deepEqual(await readSplit(i,entry.bytes,reopened),separateTextures.get(entry.sha256));
 await page.evaluate(()=>window.sbrIkiSplitEnd());
 const local=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 const modified=await page.evaluate(q=>window.sbrIkiLocalCommand(q),{op:"apply",session:local.session,revision:local.revision,edit:{type:"part.transform",id:"face",field:"opacity",value:.9}});
 assert.ok(modified.ok,JSON.stringify(modified));
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
 await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
 const edited=await page.evaluate(()=>window.sbrIkiSplitStatus());
 assert.equal(edited.state,"ready");
 const editedDescriptor=JSON.parse((await readSplit(-1,edited.descriptorBytes,edited)).toString("utf8"));
 assert.equal(editedDescriptor.model.parts.find(p=>p.id==="face").transform.opacity,.9);
 assert.deepEqual(editedDescriptor.textures,actualDescriptor.textures);
 await page.evaluate(()=>window.sbrIkiSplitEnd());
 // Restore a private flagged recovery draft with a deliberately folded
 // synthetic independent mesh. Normal save must reject; explicit draft
 // export preserves the review flag, bytes and original geometry.
 {
  const originalSaved=saved;
  const rejected=structuredClone(actualDescriptor);
  rejected.model.parameters.push({id:"SbrRecoveryProof",min:-1,max:1,default:0});
  rejected.model.parts.push({id:"recovery_fixture",width:20,height:20,color:[1,1,1,1],order:100,transform:{x:0,y:0},mesh:{vertices:[-.5,-.5,.5,-.5,0,.5],uvs:[0,1,1,1,.5,0],indices:[0,1,2]},warps:[{parameter:"SbrRecoveryProof",keyforms:[-1,0,1].map(value=>({value,offsets:value===1?[0,0,-1.4,0,0,0]:Array(6).fill(0)}))}]});
  saved=Buffer.from(JSON.stringify(rejected));recoveryDraftHeader=true;
  assert.equal(await page.evaluate(()=>window.sbrIkiOpenNativeModel()),true);
  await page.waitForFunction(()=>window.sbrIkiNativeImportStatus().state!=="pending");
  assert.equal(await page.evaluate(()=>window.sbrIkiNativeImportStatus().state),"committed");
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin("recovery")),false);
  assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
  await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending",{},{timeout:120000});
  const refused=await page.evaluate(()=>window.sbrIkiSplitStatus());
  assert.equal(refused.state,"error");assert.match(refused.error,/Recovered draft requires mesh quality repair/);
  await page.evaluate(()=>window.sbrIkiSplitEnd());
  const identity=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  const report=await page.evaluate(q=>window.sbrIkiAgentReview(q),{session:identity.session,revision:identity.revision});
  assert.ok(report.ok&&report.localOnly&&report.geometry==="issues"&&report.testedPoses>0,JSON.stringify(report));
  assert.ok(report.issueDetails.some(d=>d.target.id==="recovery_fixture"&&d.target.kind==="part"&&Number.isInteger(d.where.triangle)&&d.pose.SbrRecoveryProof===1));
  assert.equal(report.visualReview,"required");
  assert.equal((await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}))).revision,identity.revision);
  const q={session:identity.session,revision:identity.revision,id:"recovery_fixture",parameter:"SbrRecoveryProof",apply:false};
  const proposal=await page.evaluate(q=>window.sbrIkiLocalFoldRepair(q),q);
  assert.ok(proposal.ok&&proposal.applied===false&&proposal.revision===identity.revision,JSON.stringify(proposal));
  assert.ok(proposal.before.issues>0&&proposal.after.issues===0&&proposal.after.testedPoses>0);
  assert.equal(proposal.visualReview,"required");
  assert.equal((await page.evaluate(q=>window.sbrIkiLocalFoldRepair({...q,parameter:"unknown"}),q)).ok,false);
  assert.equal((await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}))).revision,identity.revision);
  assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin("draft")),true);
  await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
  const draft=await page.evaluate(()=>window.sbrIkiSplitStatus());
  assert.equal(draft.state,"ready");assert.equal(draft.mode,"draft");assert.equal(draft.reviewRequired,true);
  assert.equal(await page.evaluate(token=>window.sbrIkiSplitMarkSaved(token),draft.token),false);
  const archived=JSON.parse((await readSplit(-1,draft.descriptorBytes,draft)).toString("utf8"));
  assert.deepEqual(archived.model.parts.find(p=>p.id==="recovery_fixture"),rejected.model.parts.at(-1));
  assert.equal(await page.evaluate(token=>window.sbrIkiSplitDraftStored(token),draft.token),true);
  // Apply through the existing editor, then export the actual repaired
  // revision as a draft, retaining the review flag and texture pages.
  const applied=await page.evaluate(q=>window.sbrIkiLocalFoldRepair({...q,apply:true}),q);
  assert.ok(applied.ok&&applied.applied===true&&applied.revision===identity.revision+1,JSON.stringify(applied));
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  const repairedIdentity=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  const checked=await page.evaluate(q=>window.sbrIkiAgentReview(q),{session:repairedIdentity.session,revision:repairedIdentity.revision});
  assert.ok(checked.ok&&checked.geometry==="passed"&&checked.issueCount===0&&!checked.issueDetailsTruncated,JSON.stringify(checked));
  assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin("draft")),true);
  await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
  const repairedDraft=await page.evaluate(()=>window.sbrIkiSplitStatus());
  assert.equal(repairedDraft.state,"ready");assert.equal(repairedDraft.reviewRequired,true);assert.equal(repairedDraft.parent,true);
  const repairedBytes=await readSplit(-1,repairedDraft.descriptorBytes,repairedDraft);
  const repairedDescriptor=JSON.parse(repairedBytes.toString("utf8"));
  assert.deepEqual(repairedDescriptor.textures,archived.textures);
  assert.deepEqual(repairedDescriptor.model.parts.filter(p=>p.id!=="recovery_fixture"),archived.model.parts.filter(p=>p.id!=="recovery_fixture"));
  const repairedPart=repairedDescriptor.model.parts.find(p=>p.id==="recovery_fixture"),oldPart=archived.model.parts.find(p=>p.id==="recovery_fixture");
  assert.deepEqual(repairedPart.mesh,oldPart.mesh);assert.notDeepEqual(repairedPart.warps,oldPart.warps);
  assert.equal(await page.evaluate(token=>window.sbrIkiSplitDraftStored(token),repairedDraft.token),true);
  // Reopen the actual repaired descriptor, not the earlier healthy fixture.
  saved=repairedBytes;
  assert.equal(await page.evaluate(()=>window.sbrIkiOpenNativeModel()),true);
  await page.waitForFunction(()=>window.sbrIkiNativeImportStatus().state!=="pending");
  assert.equal(await page.evaluate(()=>window.sbrIkiNativeImportStatus().state),"committed");
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  const reopened=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  const reopenedReview=await page.evaluate(q=>window.sbrIkiAgentReview(q),{session:reopened.session,revision:reopened.revision});
  assert.ok(reopenedReview.ok&&reopenedReview.geometry==="passed"&&reopenedReview.issueCount===0,JSON.stringify(reopenedReview));
  // Actual native PNG capture of the reopened, repaired draft. Compare
  // repeated neutral captures around the repaired parameter and a mixed pose.
  const visual=await page.evaluate(()=>{
   function shot(pose){const n=window.sbrIkiPreviewBegin(pose);try{if(!n)return null;let png="";for(let off=0;off<n;off+=24576)png+=window.sbrIkiPreviewChunk(off,Math.min(24576,n-off));return png;}finally{window.sbrIkiPreviewEnd();}}
   const neutral=shot({}),repaired=shot({SbrRecoveryProof:1}),mixed=shot({SbrRecoveryProof:1,ParamMouthForm:1}),again=shot({});
   return {valid:[neutral,repaired,mixed,again].every(p=>p?.startsWith("iVBORw0KGgo")),neutralSame:neutral===again,revision:window.sbrIkiLocalCommand({op:"inspect",offset:0}).revision};
  });
  assert.deepEqual(visual,{valid:true,neutralSame:true,revision:reopened.revision});
  // A valid flagged draft still allows an ordinary reviewed save.
  saved=originalSaved;
  assert.equal(await page.evaluate(()=>window.sbrIkiOpenNativeModel()),true);
  await page.waitForFunction(()=>window.sbrIkiNativeImportStatus().state!=="pending");
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
  await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending",{},{timeout:120000});
  const accepted=await page.evaluate(()=>window.sbrIkiSplitStatus());
  assert.equal(accepted.state,"ready",JSON.stringify(accepted));assert.equal(accepted.reviewRequired,false);
  await page.evaluate(()=>window.sbrIkiSplitEnd());
  recoveryDraftHeader=false;
 }
 // Use a free affine test part to prove reversible local refinement with authored keyforms.
 const fixture=structuredClone(actualDescriptor);
 const testPart={id:"refine_fixture",width:32,height:32,color:[1,1,1,1],order:100,transform:{x:0,y:0},mesh:{vertices:[-.5,-.5,.5,-.5,0,.5],uvs:[0,1,1,1,.5,0],indices:[0,1,2]},warps:[{parameter:fixture.model.parameters[0].id,keyforms:[{value:fixture.model.parameters[0].min,offsets:[0,0,.01,0,0,.01]},{value:fixture.model.parameters[0].max,offsets:[0,0,-.01,0,0,-.01]}]}]};
 fixture.model.parts.push(testPart);
 const transferDriver={id:"SbrTransferProof",name:"Transfer proof",min:-1,max:1,default:0};
 const secondDriver={id:"SbrTransferProof2",name:"Transfer proof 2",min:-1,max:1,default:0};
 const physicsDriver={id:"SbrPhysicsProofOut",name:"Physics proof output",min:-1,max:1,default:0};
 fixture.model.parameters.push(transferDriver,secondDriver,physicsDriver);
 const proofSpring={id:"refine_physics_proof",inputs:[{parameter:transferDriver.id,weight:1,mode:"lag"},{parameter:secondDriver.id,weight:.5,mode:"lag"}],output:{parameter:physicsDriver.id,scale:.3},mass:1,stiffness:40,damping:8};
 (fixture.model.physics??=[]).push(proofSpring);
 const transferSource={...structuredClone(testPart),id:"refine_transfer_source",order:104,warps:[{parameter:transferDriver.id,keyforms:[{value:-1,offsets:[-.01,0,-.02,0,-.03,0]},{value:0,offsets:[0,0,0,0,0,0]},{value:1,offsets:[.01,0,.02,0,.03,0]}]}]};
 const transferTarget={...structuredClone(testPart),id:"refine_transfer_target",order:105};
 delete transferTarget.warps;
 transferSource.warps.push({parameter:secondDriver.id,keyforms:[{value:-1,offsets:[0,-.01,0,-.02,0,-.03]},{value:0,offsets:[0,0,0,0,0,0]},{value:1,offsets:[0,.01,0,.02,0,.03]}]});
 fixture.model.parts.push(transferSource,transferTarget);
 const param=fixture.model.parameters[0];
 const affineGrid={id:"refine_affine_grid",kind:"warp",grid:{cols:1,rows:1,points:[-32,32,32,32,-32,-32,32,-32]},warps:[{parameter:param.id,keyforms:[{value:param.min,offsets:[0,0,0,0,0,0,0,0]},{value:param.max,offsets:[2,1,2,1,2,1,2,1]}]}]};
 const nonlinearGrid=structuredClone(affineGrid);nonlinearGrid.id="refine_nonlinear_grid";nonlinearGrid.warps[0].keyforms[1].offsets=[0,0,16,0,0,0,0,0];
 fixture.model.deformers.push(affineGrid,nonlinearGrid);
 const mask={...structuredClone(testPart),id:"refine_mask",order:101,deformer:affineGrid.id};
 const masked={...structuredClone(testPart),id:"refine_masked",order:102,clip:{masks:[mask.id]}};
 const nonlinear={...structuredClone(testPart),id:"refine_nonlinear",order:103,deformer:nonlinearGrid.id};
 // Break the symmetric triangle: a bilinear warp can preserve its centroid
 // despite being nonlinear. This fixture must exceed the 0.01 model-space tolerance.
 nonlinear.mesh.vertices[4]=.25;
 fixture.model.parts.push(mask,masked,nonlinear);
 // Additional independent drivers must not exhaust a local landing proof.
 // Keep the real non-affine refusal and both safe mask edits below unchanged.
 for(let i=0;i<24;i++)fixture.model.parameters.push({id:"SbrUnrelatedProof_"+i,name:"Unrelated "+i,min:-1,max:1,default:0});
 saved=Buffer.from(JSON.stringify(fixture));
 await page.goto(origin+"/index.html?host=android&storage=split");
 await page.waitForFunction(()=>typeof window.sbrIkiOpenNativeModel==="function");
 assert.equal(await page.evaluate(()=>window.sbrIkiOpenNativeModel()),true);
 await page.waitForFunction(()=>{const x=window.sbrIkiLocalCommand({op:"inspect",offset:0});return x.ok&&x.ready&&x.parts.length>0;});
 const command=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 const refined=await page.evaluate(q=>window.sbrIkiLocalCommand(q),{op:"apply",session:command.session,revision:command.revision,edit:{type:"mesh.refine",id:"refine_fixture",triangle:0}});
 assert.ok(refined.ok,JSON.stringify(refined));
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
 await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
 const refinedInfo=await page.evaluate(()=>window.sbrIkiSplitStatus());
 assert.equal(refinedInfo.state,"ready");
 const refinedModel=JSON.parse((await readSplit(-1,refinedInfo.descriptorBytes,refinedInfo)).toString("utf8")).model;
 const rp=refinedModel.parts.find(p=>p.id==="refine_fixture");
 assert.deepEqual(rp.mesh.vertices.slice(0,6),testPart.mesh.vertices);
 assert.deepEqual(rp.mesh.uvs.slice(0,6),testPart.mesh.uvs);
 assert.deepEqual(rp.mesh.indices,[0,1,3,1,2,3,2,0,3]);
 assert.equal(rp.mesh.vertices.length,8);
 assert.equal(rp.warps[0].keyforms[0].offsets.length,8);
 assert.ok(Math.abs(rp.warps[0].keyforms[0].offsets[6]-.01/3)<1e-12);
 assert.deepEqual(refinedModel.parts.filter(p=>!p.id.startsWith("refine_")),actualDescriptor.model.parts);
 await page.evaluate(()=>window.sbrIkiSplitEnd());
 // A displaced interior centroid is smoothed toward the original neighbor
 // mean; boundary vertices, all UVs, authored offsets and other parts stay.
 {
  const edit=async payload=>{
   await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
   const state=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
   return page.evaluate(q=>window.sbrIkiAgentApply(q),{session:state.session,revision:state.revision,edit:payload});
  };
  const snapshot=async()=>{
   await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
   assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
   await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
   const info=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(info.state,"ready");
   const result=JSON.parse((await readSplit(-1,info.descriptorBytes,info)).toString("utf8")).model;
   await page.evaluate(()=>window.sbrIkiSplitEnd());return result;
  };
  const moved=await edit({type:"mesh.points",id:"refine_fixture",moves:[{point:3,dx:.01,dy:0}]});
  assert.ok(moved.ok,JSON.stringify(moved));
  const displaced=structuredClone(refinedModel);displaced.parts.find(p=>p.id==="refine_fixture").mesh.vertices[6]+=.01;
  assert.deepEqual(await snapshot(),displaced);
  const smooth=await edit({type:"mesh.smooth",id:"refine_fixture",points:[3],strength:.5});
  assert.ok(smooth.ok,JSON.stringify(smooth));
  const expected=structuredClone(displaced),vertices=expected.parts.find(p=>p.id==="refine_fixture").mesh.vertices;
  vertices[6]+=(0-vertices[6])*.5;
  assert.deepEqual(await snapshot(),expected);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),displaced);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),refinedModel);
 }
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 const collapseState=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 const collapse=point=>page.evaluate(q=>window.sbrIkiLocalCommand(q),{op:"apply",session:collapseState.session,revision:collapseState.revision,edit:{type:"mesh.coarsen",id:"refine_fixture",point}});
 assert.equal((await collapse(0)).ok,false,"Boundary vertex must not be removed");
 assert.ok((await collapse(3)).ok,"Redundant centroid must be removable");
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
 await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
 const collapsed=await page.evaluate(()=>window.sbrIkiSplitStatus());
 assert.equal(collapsed.state,"ready");
 const cp=JSON.parse((await readSplit(-1,collapsed.descriptorBytes,collapsed)).toString("utf8")).model.parts.find(p=>p.id==="refine_fixture");
 assert.deepEqual(cp.mesh,testPart.mesh);assert.deepEqual(cp.warps,testPart.warps);
 await page.evaluate(()=>window.sbrIkiSplitEnd());
 // Detailed agent edits use a real split-backed model and one undo per batch.
 {
  const state=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  const applyEdit=async edit=>{
   await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
   const s=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
   return page.evaluate(q=>window.sbrIkiAgentApply(q),{session:s.session,revision:s.revision,edit});
  };
  const snapshot=async()=>{
   await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
   assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
   await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
   const info=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(info.state,"ready");
   const model=JSON.parse((await readSplit(-1,info.descriptorBytes,info)).toString("utf8")).model;
   await page.evaluate(()=>window.sbrIkiSplitEnd());return model;
  };
  const before=await snapshot(),p=before.parts.find(x=>x.id==="refine_fixture");
  assert.equal((await applyEdit({type:"mesh.points",id:p.id,moves:[{point:0,dx:.001,dy:0},{point:0,dx:.001,dy:0}]})).ok,false);
  assert.equal((await applyEdit({type:"mesh.smooth",id:p.id,points:[0],strength:.5})).ok,false);
  assert.deepEqual(await snapshot(),before);
  const moves=[{point:0,dx:.001,dy:0},{point:1,dx:.001,dy:0}];
  const m=await applyEdit({type:"mesh.points",id:p.id,moves});assert.ok(m.ok,JSON.stringify(m));assert.ok(m.revision>state.revision);
  const expected=structuredClone(before);for(const x of moves)expected.parts.find(x=>x.id===p.id).mesh.vertices[x.point*2]+=x.dx;
  assert.deepEqual(await snapshot(),expected);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),before);
  const changes=[{component:0,value:p.warps[0].keyforms[0].offsets[0]+.001},{component:2,value:p.warps[0].keyforms[0].offsets[2]+.001}];
  const target={kind:"part",id:p.id,axis:0};
  assert.equal((await applyEdit({type:"keyform.points",target,frame:0,changes:[changes[0],changes[0]]})).ok,false);
  const k=await applyEdit({type:"keyform.points",target,frame:0,changes});assert.ok(k.ok,JSON.stringify(k));
  const keyed=structuredClone(before);for(const x of changes)keyed.parts.find(x=>x.id===p.id).warps[0].keyforms[0].offsets[x.component]=x.value;
  assert.deepEqual(await snapshot(),keyed);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),before);
 }
 // Real weighted seam transfer between separate affine meshes; exact saved
 // channel, unchanged source, neutral and undo. Then normalized surface transfer.
 {
  const applyEdit=async edit=>{
   await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
   const state=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
   return page.evaluate(q=>window.sbrIkiAgentApply(q),{session:state.session,revision:state.revision,edit});
  };
  const snapshot=async()=>{
   await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
   assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
   await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
   const info=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(info.state,"ready");
   const model=JSON.parse((await readSplit(-1,info.descriptorBytes,info)).toString("utf8")).model;
   await page.evaluate(()=>window.sbrIkiSplitEnd());return model;
  };
  const before=await snapshot(),base={type:"keyform.transfer",source:transferSource.id,target:transferTarget.id,parameter:transferDriver.id,strength:1,replace:false};
  const seam={...base,mode:"seam",links:[{source:0,target:0,weight:1},{source:1,target:1,weight:.5}]};
  assert.equal((await applyEdit({...seam,links:[{source:0,target:1,weight:1}]})).ok,false);
  assert.deepEqual(await snapshot(),before);
  const applied=await applyEdit(seam);assert.ok(applied.ok,JSON.stringify(applied));
  const expected=structuredClone(before);
  expected.parts.find(p=>p.id===transferTarget.id).warps=[{parameter:transferDriver.id,keyforms:transferSource.warps[0].keyforms.map(f=>({value:f.value,offsets:[f.offsets[0],0,f.offsets[2]*.5,0,0,0]}))}];
  assert.deepEqual(await snapshot(),expected);
  assert.equal((await applyEdit(seam)).ok,false);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),before);
  const surface=await applyEdit({...base,mode:"surface",links:[]});assert.ok(surface.ok,JSON.stringify(surface));
  expected.parts.find(p=>p.id===transferTarget.id).warps=[transferSource.warps[0]];
  assert.deepEqual(await snapshot(),expected);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),before);
  const {type:_,...job}=base;
  const jobs=[{...job,mode:"surface",links:[]},{...job,parameter:secondDriver.id,mode:"surface",links:[]}];
  assert.equal((await applyEdit({type:"keyform.transfer_batch",jobs:[jobs[0],{...jobs[1],parameter:"missing"}]})).ok,false);
  assert.deepEqual(await snapshot(),before,"A failed second job must not leave the first applied");
  assert.equal((await applyEdit({type:"keyform.transfer_batch",jobs:[jobs[0],jobs[0]]})).ok,false);
  const batch=await applyEdit({type:"keyform.transfer_batch",jobs});assert.ok(batch.ok,JSON.stringify(batch));
  expected.parts.find(p=>p.id===transferTarget.id).warps=transferSource.warps;
  assert.deepEqual(await snapshot(),expected);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),before);
  // Automatic repair uses the same checked candidate planner and undo.
  const toolsPanel=page.locator("details.sbr-rig-tools");
  const toolsWasOpen=await toolsPanel.getAttribute("open")!==null;
  if(!toolsWasOpen)await toolsPanel.locator(":scope > summary").click();
  const seamPanel=toolsPanel.locator("details").filter({has:page.locator("summary").filter({hasText:"Motion transfer / seam links"})});
  const seamWasOpen=await seamPanel.getAttribute("open")!==null;
  if(!seamWasOpen)await seamPanel.locator(":scope > summary").click();
  await page.getByLabel("SBR transfer source",{exact:true}).selectOption(transferSource.id);
  await page.getByLabel("SBR transfer target",{exact:true}).selectOption(transferTarget.id);
  await page.getByLabel("SBR transfer parameter",{exact:true}).selectOption(transferDriver.id);
  await seamPanel.locator("select").nth(3).selectOption("seam");
  let seamRepairProposal="";
  page.once("dialog",async d=>{seamRepairProposal=d.message();await d.dismiss();});
  await page.getByRole("button",{name:"Repair matching seam",exact:true}).click();
  assert.ok(seamRepairProposal.includes("Matching seam:")&&seamRepairProposal.includes("→ 0.000 px"),seamRepairProposal);
  assert.deepEqual(await snapshot(),before,"Cancelled repair cannot change the model");
  page.once("dialog",d=>d.accept());
  await page.getByRole("button",{name:"Repair matching seam",exact:true}).click();
  expected.parts.find(p=>p.id===transferTarget.id).warps=[transferSource.warps[0]];
  assert.deepEqual(await snapshot(),expected);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),before);
  const refinedSeam=await applyEdit({type:"mesh.refine_layer",id:transferTarget.id});assert.ok(refinedSeam.ok,JSON.stringify(refinedSeam));
  const refinedBefore=await snapshot(),refinedPart=refinedBefore.parts.find(p=>p.id===transferTarget.id);
  assert.ok(refinedPart.mesh.vertices.length>before.parts.find(p=>p.id===transferTarget.id).mesh.vertices.length);
  let edgeRepairProposal="";
  page.once("dialog",async d=>{edgeRepairProposal=d.message();await d.accept();});
  await page.getByRole("button",{name:"Repair matching seam",exact:true}).click();
  assert.ok(edgeRepairProposal.includes("→ 0.000 px")&&edgeRepairProposal.includes("interpolated points"),edgeRepairProposal);
  const refinedAfter=await snapshot(),repaired=refinedAfter.parts.find(p=>p.id===transferTarget.id);
  assert.deepEqual(repaired.mesh,refinedPart.mesh);
  assert.deepEqual(refinedAfter.parts.find(p=>p.id===transferSource.id),refinedBefore.parts.find(p=>p.id===transferSource.id));
  assert.equal(repaired.warps[0].keyforms[0].offsets.length,refinedPart.mesh.vertices.length);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),refinedBefore);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),before);
  if(!seamWasOpen)await seamPanel.locator(":scope > summary").click();
  if(!toolsWasOpen)await toolsPanel.locator(":scope > summary").click();
  const create={type:"keyform.create",id:transferTarget.id,parameter:transferDriver.id,stops:[-1,0,.5,1]};
  assert.equal((await applyEdit({...create,stops:[-1,.5,1]})).ok,false);
  const made=await applyEdit(create);assert.ok(made.ok,JSON.stringify(made));
  expected.parts.find(p=>p.id===transferTarget.id).warps=[{parameter:transferDriver.id,keyforms:create.stops.map(value=>({value,offsets:new Array(6).fill(0)}))}];
  assert.deepEqual(await snapshot(),expected);
  assert.equal((await applyEdit(create)).ok,false);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),before);
  const driver={id:"SbrCustom_Proof",name:"Proof custom",min:-1,max:1,default:0};
  const custom=await applyEdit({type:"parameter.create",...driver});assert.ok(custom.ok,JSON.stringify(custom));
  const withDriver=structuredClone(before);withDriver.parameters.push(driver);
  assert.deepEqual(await snapshot(),withDriver);
  assert.equal((await applyEdit({type:"parameter.create",...driver})).ok,false);
  const lattice={type:"keyform.create2d",kind:"part",id:transferTarget.id,parameterX:driver.id,parameterY:secondDriver.id,stopsX:[-1,0,1],stopsY:[-1,0,1]};
  assert.equal((await applyEdit({...lattice,parameterY:driver.id})).ok,false);
  const lat=await applyEdit(lattice);assert.ok(lat.ok,JSON.stringify(lat));
  const withLattice=structuredClone(withDriver);
  withLattice.parts.find(p=>p.id===transferTarget.id).warp2d={parameter:driver.id,parameterY:secondDriver.id,valuesX:lattice.stopsX,valuesY:lattice.stopsY,keyforms2d:Array.from({length:9},()=>({offsets:new Array(6).fill(0)}))};
  assert.deepEqual(await snapshot(),withLattice);
  const jobs2=[{target:{kind:"part",id:transferTarget.id,axis:-1},frame:8,changes:[{component:0,value:.005}]},{target:{kind:"part",id:transferSource.id,axis:0},frame:2,changes:[{component:0,value:.015}]}];
  assert.equal((await applyEdit({type:"keyform.pose_batch",jobs:[jobs2[0],{...jobs2[1],frame:99}]})).ok,false);
  assert.deepEqual(await snapshot(),withLattice);
  assert.equal((await applyEdit({type:"keyform.pose_batch",jobs:[{...jobs2[0],frame:4}]})).ok,false);
  assert.deepEqual(await snapshot(),withLattice);
  const pose=await applyEdit({type:"keyform.pose_batch",jobs:jobs2});assert.ok(pose.ok,JSON.stringify(pose));
  const moved=structuredClone(withLattice);moved.parts.find(p=>p.id===transferTarget.id).warp2d.keyforms2d[8].offsets[0]=.005;moved.parts.find(p=>p.id===transferSource.id).warps[0].keyforms[2].offsets[0]=.015;
  assert.deepEqual(await snapshot(),moved);
  const gridJob={type:"keyform.transfer_grid",source:transferTarget.id,target:transferSource.id,parameter:driver.id,mode:"surface",links:[],strength:1,replace:false};
  assert.equal((await applyEdit({...gridJob,parameter:"missing"})).ok,false);
  assert.deepEqual(await snapshot(),moved);
  const gridApplied=await applyEdit(gridJob);assert.ok(gridApplied.ok,JSON.stringify(gridApplied));
  const both=structuredClone(moved);both.parts.find(p=>p.id===transferSource.id).warp2d=both.parts.find(p=>p.id===transferTarget.id).warp2d;
  assert.deepEqual(await snapshot(),both);
  assert.equal((await applyEdit(gridJob)).ok,false);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),moved);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),withLattice);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),withDriver);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),before);
  const springJob={kind:"spring",id:proofSpring.id,segment:-1,field:"damping",value:10};
  const scaleJob={...springJob,field:"scale",value:.25};
  assert.equal((await applyEdit({type:"physics.tune_batch",jobs:[springJob,{...scaleJob,value:99}]})).ok,false);
  assert.deepEqual(await snapshot(),before);
  assert.equal((await applyEdit({type:"physics.tune_batch",jobs:[springJob,springJob]})).ok,false);
  const tuned=await applyEdit({type:"physics.tune_batch",jobs:[springJob,scaleJob]});assert.ok(tuned.ok,JSON.stringify(tuned));
  const tunedModel=structuredClone(before),spring=tunedModel.physics.find(r=>r.id===proofSpring.id);
  spring.damping=10;spring.output.scale=.25;
  assert.deepEqual(await snapshot(),tunedModel);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),before);
  const weak=await applyEdit({type:"physics.tune_batch",jobs:[{...springJob,value:.5}]});assert.ok(weak.ok,JSON.stringify(weak));
  const weakModel=await snapshot();
  // Open the existing section without toggling it closed if already open.
  const advanced=page.locator("details.sbr-rig-tools");
  if(!(await advanced.getAttribute("open")!==null))await advanced.locator(":scope > summary").click();
  const panel=advanced.locator("details").filter({has:page.locator("summary").filter({hasText:"Physics batch and motion test"})});
  if(await panel.getAttribute("open")===null)await panel.locator(":scope > summary").click();
  await page.getByLabel("SBR batch physics rig",{exact:true}).selectOption(proofSpring.id);
  await page.getByRole("button",{name:"Suggest physics tuning",exact:true}).click();
  const proposal=page.getByLabel("SBR physics suggestion",{exact:true});
  try{await proposal.waitFor({state:"visible",timeout:60000});}
  catch(e){throw Error("Physics suggestion missing. Editor status: "+(await advanced.innerText()).slice(-6000),{cause:e});}
  assert.deepEqual(await snapshot(),weakModel);
  page.once("dialog",d=>d.accept());
  await page.getByRole("button",{name:"Apply suggested physics",exact:true}).click();
  const improved=await snapshot();
  assert.ok(improved.physics.find(r=>r.id===proofSpring.id).damping>.5);
  assert.deepEqual(improved.parts,weakModel.parts);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),weakModel);
  await page.getByRole("button",{name:"Undo",exact:true}).click();assert.deepEqual(await snapshot(),before);
  await advanced.locator(":scope > summary").click();
 }
 // Whole-layer transfer on the actual split-backed editor; undo exact data.
 {
  await page.locator("summary").filter({hasText:"Advanced rig tools"}).click();
  await page.getByLabel("SBR mesh part",{exact:true}).selectOption("refine_fixture");
  await page.locator("summary").filter({hasText:"Refine layer topology"}).click();
  page.once("dialog",d=>d.accept());
  await page.getByRole("button",{name:"Refine whole layer",exact:true}).click();
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
  await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
  const info=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(info.state,"ready");
  const got=JSON.parse((await readSplit(-1,info.descriptorBytes,info)).toString("utf8")).model;
  const layer=got.parts.find(p=>p.id==="refine_fixture");
  const expected=structuredClone(testPart),transfer=a=>[...a,...[[0,1],[1,2],[0,2]].flatMap(([i,j])=>[(a[i*2]+a[j*2])*.5,(a[i*2+1]+a[j*2+1])*.5])];
  expected.mesh={vertices:transfer(expected.mesh.vertices),uvs:transfer(expected.mesh.uvs),indices:[0,3,5,3,1,4,5,4,2,3,4,5]};
  for(const w of expected.warps)for(const f of w.keyforms)f.offsets=transfer(f.offsets);
  assert.deepEqual(layer,expected);
  assert.deepEqual(got.parts.filter(p=>p.id!=="refine_fixture"),fixture.model.parts.filter(p=>p.id!=="refine_fixture"));
  await page.evaluate(()=>window.sbrIkiSplitEnd());
  await page.getByRole("button",{name:"Undo",exact:true}).click();
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
  await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
  const restored=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(restored.state,"ready");
  const restoredModel=JSON.parse((await readSplit(-1,restored.descriptorBytes,restored)).toString("utf8")).model;
  assert.deepEqual(restoredModel.parts,fixture.model.parts);
  await page.evaluate(()=>window.sbrIkiSplitEnd());
 }
 const topo=async edit=>{
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  const state=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  return page.evaluate(q=>window.sbrIkiLocalCommand(q),{op:"apply",session:state.session,revision:state.revision,edit});
 };
 const refused=await topo({type:"mesh.refine",id:nonlinear.id,triangle:0});
 assert.equal(refused.ok,false,"Asymmetric triangle must reject a non-equivalent warp subdivision");assert.match(refused.error,/Subdivision changes rendered/);
 const safe=await topo({type:"mesh.refine",id:mask.id,triangle:0});assert.ok(safe.ok,JSON.stringify(safe));
 const safeMasked=await topo({type:"mesh.refine",id:masked.id,triangle:0});assert.ok(safeMasked.ok,JSON.stringify(safeMasked));
 const remove=await topo({type:"mesh.coarsen",id:mask.id,point:3});assert.ok(remove.ok,JSON.stringify(remove));
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
 await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
 const topoInfo=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(topoInfo.state,"ready");
 const topoModel=JSON.parse((await readSplit(-1,topoInfo.descriptorBytes,topoInfo)).toString("utf8")).model;
 assert.deepEqual(topoModel.parts.find(p=>p.id===mask.id).mesh,mask.mesh);
 assert.deepEqual(topoModel.parts.find(p=>p.id===masked.id).clip,masked.clip);
 assert.deepEqual(topoModel.parts.find(p=>p.id===nonlinear.id).mesh,nonlinear.mesh);
 assert.deepEqual(topoModel.deformers,fixture.model.deformers);
 await page.evaluate(()=>window.sbrIkiSplitEnd());
 // Actual local Android creation path: atlas starts as a document-owned PNG blob.
 await page.goto(origin+"/index.html?host=android&storage=split");
 await page.waitForFunction(()=>typeof window.sbrIkiImportNativePsd==="function");
 assert.equal(await page.evaluate(()=>window.sbrIkiImportNativePsd()),true);
 await page.waitForFunction(()=>{const x=window.sbrIkiLocalCommand({op:"inspect",offset:0});return x.ok&&x.ready&&x.parts.length>0;},{},{timeout:60000});
 assert.equal(await page.evaluate(()=>window.sbrIkiExportBegin()),0,"Local generation must be blob-backed");
 const fresh=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 assert.ok((await page.evaluate(q=>window.sbrIkiLocalCommand(q),{op:"apply",session:fresh.session,revision:fresh.revision,edit:{type:"part.transform",id:"face",field:"opacity",value:.95}})).ok);
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
 await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
 const generated=await page.evaluate(()=>window.sbrIkiSplitStatus());
 assert.equal(generated.state,"ready",JSON.stringify(generated));assert.equal(generated.parent,false);
 const generatedDescriptor=JSON.parse((await readSplit(-1,generated.descriptorBytes,generated)).toString("utf8"));
 assert.deepEqual({...generatedDescriptor.model,textures:[]},{...actualDescriptor.model,textures:[]});
 assert.equal(generated.pages.length,splitInfo.pages.length);
 for(const [i,entry] of generated.pages.entries()){
  const bytes=await readSplit(i,entry.bytes,generated);
  assert.equal(createHash("sha256").update(bytes).digest("hex"),entry.sha256);
  assert.equal(entry.width,splitInfo.pages[i].width);assert.equal(entry.height,splitInfo.pages[i].height);
  // The encoders may use different PNG container metadata; decoded pixels must match.
  const equal=await page.evaluate(async ([a,b])=>{
    const read=async(src)=>{const blob=await (await fetch("data:image/png;base64,"+src)).blob(),bitmap=await createImageBitmap(blob,{premultiplyAlpha:"none"});
     const c=document.createElement("canvas");c.width=bitmap.width;c.height=bitmap.height;
     const ctx=c.getContext("2d");ctx.drawImage(bitmap,0,0);bitmap.close();const rgba=ctx.getImageData(0,0,c.width,c.height).data;c.width=c.height=0;return rgba;};
    const x=await read(a),y=await read(b);return x.length===y.length&&x.every((v,i)=>v===y[i]);
  },[bytes.toString("base64"),savedModel.textures[i].source.split(",")[1]]);
  assert.equal(equal,true,"Blob atlas must preserve every decoded pixel");
 }
 await page.evaluate(()=>window.sbrIkiSplitEnd());
 // Test partial shape edit on a real generated independent accessory.
 const accessory=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 const region=await page.evaluate(q=>window.sbrIkiLocalCommand(q),{op:"read",session:accessory.session,revision:accessory.revision,section:"texture.region",id:"extra_head_pin",offset:0,axis:0,frame:0});
 assert.ok(region.ok,JSON.stringify(region));
 const editShape=allowShape=>page.evaluate(async ({state,region,allowShape})=>{
  const c=document.createElement("canvas");c.width=region.rect.w;c.height=region.rect.h;const ctx=c.getContext("2d");ctx.fillStyle="#22cc88";ctx.fillRect(2,2,c.width-4,c.height-4);
  const blob=await new Promise(resolve=>c.toBlob(resolve,"image/png"));const file=new File([blob],"pin.png",{type:"image/png"});
  return window.sbrIkiLocalReplaceTexture({session:state.session,revision:state.revision,id:"extra_head_pin",owners:region.owners,allowShape},file);
 },{state:accessory,region:region.data,allowShape});
 assert.equal((await editShape(false)).ok,false);
 const changed=await editShape(true);assert.ok(changed.ok,JSON.stringify(changed));
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
 await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
 const changedInfo=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(changedInfo.state,"ready");
 const changedModel=JSON.parse((await readSplit(-1,changedInfo.descriptorBytes,changedInfo)).toString("utf8"));
 assert.deepEqual({...changedModel.model,textures:[]},{...generatedDescriptor.model,textures:[]});
 assert.notEqual(changedModel.textures[region.data.index].sha256,generatedDescriptor.textures[region.data.index].sha256);
 await page.evaluate(()=>window.sbrIkiSplitEnd());
 // Source-aware local subdivision on the same blob-backed model.
 const refineState=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 const partial=await page.evaluate(async ({state,region})=>{
  const c=document.createElement("canvas");c.width=region.rect.w;c.height=region.rect.h;
  const ctx=c.getContext("2d");ctx.fillStyle="#7733ee";ctx.fillRect(1,1,c.width-2,c.height-2);
  const blob=await new Promise(resolve=>c.toBlob(resolve,"image/png"));
  const file=new File([blob],"pin-refined.png",{type:"image/png"});
  return window.sbrIkiLocalReplaceTexture({session:state.session,revision:state.revision,id:"extra_head_pin",owners:region.owners,allowShape:true,refineShape:true},file);
 },{state:refineState,region:region.data});
 assert.ok(partial.ok,JSON.stringify(partial));assert.ok(partial.refinedTriangles>0&&partial.refinedTriangles<=16);
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
 await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
 const partialInfo=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(partialInfo.state,"ready");
 const partialModel=JSON.parse((await readSplit(-1,partialInfo.descriptorBytes,partialInfo)).toString("utf8"));
 const beforePart=changedModel.model.parts.find(p=>p.id==="extra_head_pin"),afterPart=partialModel.model.parts.find(p=>p.id==="extra_head_pin");
 assert.deepEqual(afterPart.mesh.vertices.slice(0,beforePart.mesh.vertices.length),beforePart.mesh.vertices);
 assert.deepEqual(afterPart.mesh.uvs.slice(0,beforePart.mesh.uvs.length),beforePart.mesh.uvs);
 assert.equal(afterPart.mesh.vertices.length,beforePart.mesh.vertices.length+partial.refinedTriangles*2);
 assert.equal(afterPart.mesh.indices.length,beforePart.mesh.indices.length+partial.refinedTriangles*6);
 assert.deepEqual({...afterPart,mesh:null},{...beforePart,mesh:null});
 assert.deepEqual(partialModel.model.parts.filter(p=>p.id!==afterPart.id),changedModel.model.parts.filter(p=>p.id!==beforePart.id));
 assert.deepEqual(partialModel.model.deformers,changedModel.model.deformers);
 assert.deepEqual(partialModel.model.physicsChains,changedModel.model.physicsChains);
 assert.notEqual(partialModel.textures[region.data.index].sha256,changedModel.textures[region.data.index].sha256);
 await page.evaluate(()=>window.sbrIkiSplitEnd());
 // A refined full-coverage accessory remains eligible for a subsequent
 // shape change; no need to discard the mesh or prior keyform edits.
 {
  const state=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  const repeated=await page.evaluate(async ({state,region})=>{
   const c=document.createElement("canvas");c.width=region.rect.w;c.height=region.rect.h;
   const ctx=c.getContext("2d");ctx.fillStyle="#cc6622";ctx.fillRect(0,0,c.width,c.height);
   const blob=await new Promise(resolve=>c.toBlob(resolve,"image/png"));
   return window.sbrIkiLocalReplaceTexture({session:state.session,revision:state.revision,id:"extra_head_pin",owners:region.owners,allowShape:true},new File([blob],"pin-repeat.png",{type:"image/png"}));
  },{state,region:region.data});
  assert.ok(repeated.ok,JSON.stringify(repeated));
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
  await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
  const info=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(info.state,"ready");
  const output=JSON.parse((await readSplit(-1,info.descriptorBytes,info)).toString("utf8"));
  assert.deepEqual({...output.model,textures:[]},{...partialModel.model,textures:[]});
  assert.notEqual(output.textures[region.data.index].sha256,partialModel.textures[region.data.index].sha256);
  await page.evaluate(()=>window.sbrIkiSplitEnd());
  const inspect=()=>page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  const ready=()=>page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  const before=(await inspect()).textureHistory;
  assert.equal(before.managed,3);
  await page.getByRole("button",{name:"Undo",exact:true}).click();await ready();
  assert.deepEqual((await inspect()).textureHistory,before,"Undo retains redo texture");
  await page.getByRole("button",{name:"Redo",exact:true}).click();await ready();
  assert.deepEqual((await inspect()).textureHistory,before,"Redo reuses exact asset");
  await page.getByRole("button",{name:"Undo",exact:true}).click();await ready();
  const branch=await inspect();
  const edited=await page.evaluate(q=>window.sbrIkiLocalCommand(q),{op:"apply",session:branch.session,revision:branch.revision,edit:{type:"part.transform",id:"face",field:"opacity",value:.94}});
  assert.ok(edited.ok,JSON.stringify(edited));await ready();
  const after=(await inspect()).textureHistory;
  assert.equal(after.assets,before.assets-1);assert.equal(after.managed,before.managed-1);
  assert.equal(after.bytes,before.bytes-output.textures[region.data.index].bytes);
  await page.getByRole("button",{name:"Undo",exact:true}).click();await ready();
  assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
  await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
  const restored=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(restored.state,"ready");
  assert.deepEqual(JSON.parse((await readSplit(-1,restored.descriptorBytes,restored)).toString("utf8")),partialModel);
  await page.evaluate(()=>window.sbrIkiSplitEnd());
 }
 // Reopen authored full-grid accessories with 1D and 2D keyforms separately.
 // Use the original verified PNG pages, and deliberately nonconstant offsets.
 for(const mode of ["1d","2d"]){
  const fixture=structuredClone(actualDescriptor),part=fixture.model.parts.find(p=>p.id==="extra_head_pin");
  assert.ok(part&&part.mesh);
  const [px,py]=fixture.model.parameters.filter(p=>p.min!==p.max);
  assert.ok(px&&py);
  const offsets=f=>part.mesh.vertices.map((v,i)=>v*f+(i%2===0?f/4:0));
  if(mode==="1d")part.warps=[{parameter:px.id,keyforms:[{value:px.min,offsets:offsets(.01)},{value:px.max,offsets:offsets(-.01)}]}];
  else part.warp2d={parameter:px.id,parameterY:py.id,valuesX:[px.min,px.max],valuesY:[py.min,py.max],keyforms2d:[-.02,-.01,.01,.02].map(f=>({offsets:offsets(f)}))};
  saved=Buffer.from(JSON.stringify(fixture));
  await page.goto(origin+"/index.html?host=android&storage=split");
  await page.waitForFunction(()=>typeof window.sbrIkiOpenNativeModel==="function");
  assert.equal(await page.evaluate(()=>window.sbrIkiOpenNativeModel()),true);
  await page.waitForFunction(()=>{const x=window.sbrIkiLocalCommand({op:"inspect",offset:0});return x.ok&&x.ready&&x.parts.length>0;});
  const state=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  const patch=refineShape=>page.evaluate(async ({state,region,refineShape})=>{
   const c=document.createElement("canvas");c.width=region.rect.w;c.height=region.rect.h;
   const ctx=c.getContext("2d");ctx.fillStyle="#2277cc";ctx.fillRect(2,2,c.width-4,c.height-4);
   const blob=await new Promise(resolve=>c.toBlob(resolve,"image/png"));
   return window.sbrIkiLocalReplaceTexture({session:state.session,revision:state.revision,id:"extra_head_pin",owners:region.owners,allowShape:true,refineShape},new File([blob],"authored.png",{type:"image/png"}));
  },{state,region:region.data,refineShape});
  const refused=await patch(false);assert.equal(refused.ok,false);assert.match(refused.error,/Authored keyforms require/);
  const result=await patch(true);assert.ok(result.ok,JSON.stringify(result));assert.ok(result.refinedTriangles>0);
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
  await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
  const info=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(info.state,"ready");
  const out=JSON.parse((await readSplit(-1,info.descriptorBytes,info)).toString("utf8"));
  const after=out.model.parts.find(p=>p.id===part.id),oldCount=part.mesh.vertices.length/2;
  assert.deepEqual(after.mesh.vertices.slice(0,oldCount*2),part.mesh.vertices);
  assert.deepEqual(after.mesh.uvs.slice(0,oldCount*2),part.mesh.uvs);
  assert.equal(after.mesh.vertices.length,part.mesh.vertices.length+2*result.refinedTriangles);
  const beforeFrames=mode==="1d"?part.warps[0].keyforms:part.warp2d.keyforms2d;
  const afterFrames=mode==="1d"?after.warps[0].keyforms:after.warp2d.keyforms2d;
  assert.equal(afterFrames.length,beforeFrames.length);
  for(let f=0;f<beforeFrames.length;f++){
   const before=beforeFrames[f],next=afterFrames[f];
   assert.deepEqual(next.offsets.slice(0,oldCount*2),before.offsets);
   assert.deepEqual({...next,offsets:[]},{...before,offsets:[]});
   for(let v=oldCount;v<after.mesh.vertices.length/2;v++){
    // Each new centroid is the final vertex of three original-vertex triangles.
    const neighbors=new Set();
    for(let k=0;k<after.mesh.indices.length;k+=3){
     const tri=after.mesh.indices.slice(k,k+3);
     if(tri.includes(v))for(const n of tri)if(n!==v)neighbors.add(n);
    }
    assert.equal(neighbors.size,3);assert.ok([...neighbors].every(n=>n<oldCount));
    for(let axis=0;axis<2;axis++){
     const expected=[...neighbors].reduce((sum,n)=>sum+before.offsets[2*n+axis],0)/3;
     assert.ok(Math.abs(next.offsets[2*v+axis]-expected)<1e-12);
    }
   }
  }
  const withoutMesh=p=>({...p,mesh:null,warps:undefined,warp2d:undefined});
  assert.deepEqual(withoutMesh(after),withoutMesh(part));
  assert.deepEqual(out.model.parts.filter(p=>p.id!==part.id),fixture.model.parts.filter(p=>p.id!==part.id));
  assert.deepEqual(out.model.parameters,fixture.model.parameters);
  assert.deepEqual(out.model.deformers,fixture.model.deformers);
  assert.deepEqual(out.model.physicsChains,fixture.model.physicsChains);
  await page.evaluate(()=>window.sbrIkiSplitEnd());
  // Rebuild the original authored grid around a small visible island.
  saved=Buffer.from(JSON.stringify(fixture));
  await page.goto(origin+"/index.html?host=android&storage=split");
  await page.waitForFunction(()=>typeof window.sbrIkiOpenNativeModel==="function");
  assert.equal(await page.evaluate(()=>window.sbrIkiOpenNativeModel()),true);
  await page.waitForFunction(()=>{const x=window.sbrIkiLocalCommand({op:"inspect",offset:0});return x.ok&&x.ready&&x.parts.length>0;});
  const trimState=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  const trim=await page.evaluate(async ({state,region})=>{
   const c=document.createElement("canvas");c.width=region.rect.w;c.height=region.rect.h;
   const ctx=c.getContext("2d");ctx.fillStyle="#9933ee";ctx.fillRect(Math.floor(c.width/2)-1,Math.floor(c.height/2)-1,2,2);
   const blob=await new Promise(resolve=>c.toBlob(resolve,"image/png"));
   return window.sbrIkiLocalReplaceTexture({session:state.session,revision:state.revision,id:"extra_head_pin",owners:region.owners,allowShape:true,trimShape:true},new File([blob],"trim.png",{type:"image/png"}));
  },{state:trimState,region:region.data});
  assert.ok(trim.ok,JSON.stringify(trim));assert.ok(trim.trimmedTriangles>0);assert.equal(trim.refinedTriangles,0);
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
  assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
  await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
  const trimInfo=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(trimInfo.state,"ready");
  const trimmed=JSON.parse((await readSplit(-1,trimInfo.descriptorBytes,trimInfo)).toString("utf8"));
  const trimmedPart=trimmed.model.parts.find(p=>p.id===part.id),tm=trimmedPart.mesh;
  assert.equal(tm.indices.length/3,trim.trimmedTriangles);
  // Source offsets are affine in local coordinates; all transferred vertices
  // must satisfy that same function even though the old topology is gone.
  const frames=mode==="1d"?trimmedPart.warps[0].keyforms:trimmedPart.warp2d.keyforms2d;
  const factors=mode==="1d"?[.01,-.01]:[-.02,-.01,.01,.02];
  for(let f=0;f<factors.length;f++)for(let i=0;i<tm.vertices.length;i++){
   const expected=tm.vertices[i]*factors[f]+(i%2===0?factors[f]/4:0);
   assert.ok(Math.abs(frames[f].offsets[i]-expected)<1e-10);
  }
  assert.ok(tm.vertices.every(v=>Math.abs(v)<.49),"Transparent outer grid must be removed");
  assert.deepEqual(withoutMesh(trimmedPart),withoutMesh(part));
  assert.deepEqual(trimmed.model.parts.filter(p=>p.id!==part.id),fixture.model.parts.filter(p=>p.id!==part.id));
  assert.deepEqual(trimmed.model.deformers,fixture.model.deformers);
  assert.deepEqual(trimmed.model.physicsChains,fixture.model.physicsChains);
  assert.deepEqual(trimmed.model.parameters,fixture.model.parameters);
  await page.evaluate(()=>window.sbrIkiSplitEnd());
  if(mode==="1d"){
   // Reopen the original full grid and move the accessory to its own padded page.
   saved=Buffer.from(JSON.stringify(fixture));
   await page.goto(origin+"/index.html?host=android&storage=split");
   await page.waitForFunction(()=>typeof window.sbrIkiOpenNativeModel==="function");
   assert.equal(await page.evaluate(()=>window.sbrIkiOpenNativeModel()),true);
   await page.waitForFunction(()=>{const x=window.sbrIkiLocalCommand({op:"inspect",offset:0});return x.ok&&x.ready&&x.parts.length>0;});
   const resizeState=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
   const resized=await page.evaluate(async ({state,region})=>{
    const c=document.createElement("canvas");c.width=region.rect.w*2;c.height=region.rect.h;
    const ctx=c.getContext("2d");ctx.fillStyle="#4499ee";ctx.fillRect(0,0,c.width,c.height);
    const blob=await new Promise(resolve=>c.toBlob(resolve,"image/png"));
    return window.sbrIkiLocalReplaceTexture({session:state.session,revision:state.revision,id:"extra_head_pin",owners:region.owners,allowShape:true,resizeShape:true},new File([blob],"wide.png",{type:"image/png"}));
   },{state:resizeState,region:region.data});
   assert.ok(resized.ok,JSON.stringify(resized));assert.equal(resized.resized,true);assert.equal(resized.pageAction,"append");
   await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
   assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
   await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
   const resizeInfo=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(resizeInfo.state,"ready");
   const wide=JSON.parse((await readSplit(-1,resizeInfo.descriptorBytes,resizeInfo)).toString("utf8"));
   const wp=wide.model.parts.find(p=>p.id===part.id);
   assert.equal(wp.width,part.width*2);assert.equal(wp.height,part.height);
   assert.deepEqual(wp.mesh.vertices,part.mesh.vertices);assert.deepEqual(wp.mesh.indices,part.mesh.indices);
   assert.deepEqual(wp.warps,part.warps);
   assert.deepEqual(wide.model.parts.filter(p=>p.id!==part.id),fixture.model.parts.filter(p=>p.id!==part.id));
   assert.deepEqual(wide.model.deformers,fixture.model.deformers);assert.deepEqual(wide.model.physicsChains,fixture.model.physicsChains);
   assert.deepEqual(wide.textures.slice(0,fixture.textures.length),fixture.textures);
   assert.equal(wp.texture.index,fixture.textures.length);assert.equal(wide.textures.length,fixture.textures.length+1);
   assert.equal(wide.textures[wp.texture.index].width,region.data.rect.w*2+2);
   assert.equal(wide.textures[wp.texture.index].height,region.data.rect.h+2);
   for(let i=0;i<wp.mesh.uvs.length;i++){
    const a=part.texture.uv,b=wp.texture.uv;
    const expected=i%2===0?b.x+(part.mesh.uvs[i]-a.x)/a.width*b.width:b.y+(part.mesh.uvs[i]-a.y)/a.height*b.height;
    assert.ok(Math.abs(wp.mesh.uvs[i]-expected)<1e-10);
   }
   // Keep the exact new PNG for a separate orphan-page fixture.
   const added=wide.textures[wp.texture.index];
   separateTextures.set(added.sha256,await readSplit(wp.texture.index,added.bytes,resizeInfo));
   await page.evaluate(()=>window.sbrIkiSplitEnd());
   const resizeAgain=async (color)=>{
    const state=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
    const current=await page.evaluate(q=>window.sbrIkiLocalCommand(q),{op:"read",session:state.session,revision:state.revision,section:"texture.region",id:part.id,offset:0,axis:0,frame:0});
    assert.ok(current.ok,JSON.stringify(current));
    return page.evaluate(async ({state,region,color})=>{
     const c=document.createElement("canvas");c.width=region.rect.w;c.height=region.rect.h*2;
     const ctx=c.getContext("2d");ctx.fillStyle=color;ctx.fillRect(0,0,c.width,c.height);
     const blob=await new Promise(resolve=>c.toBlob(resolve,"image/png"));
     return window.sbrIkiLocalReplaceTexture({session:state.session,revision:state.revision,id:"extra_head_pin",owners:region.owners,allowShape:true,resizeShape:true},new File([blob],"tall.png",{type:"image/png"}));
    },{state,region:current.data,color});
   };
   const captureResize=async ()=>{
    await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
    assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
    await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
    const info=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(info.state,"ready");
    const result=JSON.parse((await readSplit(-1,info.descriptorBytes,info)).toString("utf8"));
    await page.evaluate(()=>window.sbrIkiSplitEnd());return result;
   };
   // Repeat resize on the dedicated page without appending a new page.
   const repeated=await resizeAgain("#77aa22");
   assert.ok(repeated.ok,JSON.stringify(repeated));assert.equal(repeated.pageAction,"replace");assert.equal(repeated.textureIndex,wp.texture.index);
   const tall=await captureResize(),tp=tall.model.parts.find(p=>p.id===part.id);
   assert.equal(tall.textures.length,wide.textures.length);
   assert.deepEqual(tall.textures.slice(0,fixture.textures.length),fixture.textures);
   assert.equal(tp.width,wp.width);assert.equal(tp.height,wp.height*2);assert.deepEqual(tp.warps,part.warps);
   assert.deepEqual(tall.model.parts.filter(p=>p.id!==part.id),fixture.model.parts.filter(p=>p.id!==part.id));
   // Import a valid texture table with one orphan page. Reuse its index,
   // without moving any referenced page or changing the other parts.
   const orphan=structuredClone(fixture);
   orphan.textures.push(added);orphan.model.textures.push({source:"sbr-texture:"+added.sha256});
   saved=Buffer.from(JSON.stringify(orphan));
   await page.goto(origin+"/index.html?host=android&storage=split");
   await page.waitForFunction(()=>typeof window.sbrIkiOpenNativeModel==="function");
   assert.equal(await page.evaluate(()=>window.sbrIkiOpenNativeModel()),true);
   await page.waitForFunction(()=>{const x=window.sbrIkiLocalCommand({op:"inspect",offset:0});return x.ok&&x.ready&&x.parts.length>0;});
   const reused=await resizeAgain("#ee5533");
   assert.ok(reused.ok,JSON.stringify(reused));assert.equal(reused.pageAction,"reuse");assert.equal(reused.textureIndex,fixture.textures.length);
   const reclaimed=await captureResize(),rp=reclaimed.model.parts.find(p=>p.id===part.id);
   assert.equal(reclaimed.textures.length,orphan.textures.length);
   assert.deepEqual(reclaimed.textures.slice(0,fixture.textures.length),fixture.textures);
   assert.notEqual(reclaimed.textures[reused.textureIndex].sha256,added.sha256);
   assert.equal(rp.width,part.width);assert.equal(rp.height,part.height*2);assert.deepEqual(rp.warps,part.warps);
   assert.deepEqual(reclaimed.model.parts.filter(p=>p.id!==part.id),fixture.model.parts.filter(p=>p.id!==part.id));
  }
 }
 // Actual WebGL blend state proof, without replacing or mocking draw calls.
 const screenRuntime=structuredClone(savedModel);
 screenRuntime.parts.find(p=>p.id==="extra_head_pin").blendMode="screen";
 saved=Buffer.from(JSON.stringify(screenRuntime));
 await page.addInitScript(()=>{
  const proto=WebGL2RenderingContext.prototype,sep=proto.blendFuncSeparate,normal=proto.blendFunc;
  let screens=0,restores=0,active=false;
  proto.blendFuncSeparate=function(...args){if(args[0]===this.ONE&&args[1]===this.ONE_MINUS_SRC_COLOR&&args[2]===this.ONE&&args[3]===this.ONE_MINUS_SRC_ALPHA){screens++;active=true;}return sep.apply(this,args);};
  proto.blendFunc=function(...args){if(active&&args[0]===this.ONE&&args[1]===this.ONE_MINUS_SRC_ALPHA){restores++;active=false;}return normal.apply(this,args);};
  window.sbrBlendProof=()=>({screens,restores,active});
 });
 await page.goto(origin+"/runtime.html?view=1&physics=0");
 await page.waitForFunction(()=>window.sbrState==="loaded"&&window.sbrBlendProof().screens>0,{},{timeout:30000});
 const blendProof=await page.evaluate(()=>window.sbrBlendProof());
 assert.ok(blendProof.screens>0&&blendProof.screens===blendProof.restores&&!blendProof.active);
 // Read actual premultiplied framebuffer pixels immediately after the final
 // multiply pass, before the browser discards its drawing buffer.
 await page.addInitScript(()=>{
  const proto=WebGL2RenderingContext.prototype,draw=proto.drawArrays;
  window.sbrMultiplyPixel=null;
  proto.drawArrays=function(...args){
   const result=draw.apply(this,args);
   if(this.getParameter(this.BLEND_SRC_RGB)===this.ONE_MINUS_DST_ALPHA&&this.getParameter(this.BLEND_DST_RGB)===this.ONE){
    const px=new Uint8Array(4);this.readPixels(Math.floor(this.drawingBufferWidth/2),Math.floor(this.drawingBufferHeight/2),1,1,this.RGBA,this.UNSIGNED_BYTE,px);
    window.sbrMultiplyPixel=[...px];
   }
   return result;
  };
 });
 for(const [alpha,expected] of [[0,[102,64,32,128]],[.5,[97,89,80,191]],[1,[92,115,128,255]]]){
  const fixture=structuredClone(savedModel);
  // Keep one valid atlas for native admission, but use two solid centered
  // quads so alpha/color expectations are independent of image decoding.
  fixture.parts=[
   {id:"multiply_back",width:160,height:160,order:0,color:[.4,.6,.8,alpha],transform:{x:0,y:0}},
   {id:"multiply_front",width:160,height:160,order:1,color:[.8,.5,.25,.5],transform:{x:0,y:0},blendMode:"multiply"}
  ];
  fixture.deformers=[];fixture.physics=[];fixture.physicsChains=[];delete fixture.expressions;delete fixture.motions;delete fixture.loops;
  saved=Buffer.from(JSON.stringify(fixture));
  await page.goto(origin+"/runtime.html?view=1&physics=0");
  await page.waitForFunction(()=>window.sbrState==="loaded"&&Array.isArray(window.sbrMultiplyPixel),{},{timeout:30000});
  const actual=await page.evaluate(()=>window.sbrMultiplyPixel);
  assert.ok(actual.every((v,i)=>Math.abs(v-expected[i])<=3),JSON.stringify({alpha,actual,expected}));
 }
 // Actual nested stencil coverage, sibling union and restored normal draw.
 const nestedFixture=structuredClone(savedModel);
 const quadMesh={vertices:[-.5,-.5,.5,-.5,-.5,.5,.5,.5],uvs:[0,1,1,1,0,0,1,0],indices:[0,1,2,2,1,3]};
 const piece=(id,x,width,color,order,clip)=>({id,width,height:100,order,color,transform:{x,y:0},mesh:quadMesh,...(clip?{clip}:{})});
 nestedFixture.parts=[
  piece("inner",-30,100,[1,0,0,1],0),
  piece("middle",30,100,[0,0,1,1],1,{masks:["inner"]}),
  piece("middle_reuse",30,100,[0,0,1,1],2,{masks:["inner"]}),
  piece("other",65,20,[1,1,0,1],3),
  piece("outer",0,160,[0,1,0,1],4,{masks:["middle","other"],nested:true}),
  {id:"sentinel",width:20,height:20,order:5,color:[1,1,1,1],transform:{x:0,y:65}},
  piece("outer_reuse",0,160,[0,1,0,1],6,{masks:["middle","other"],nested:true})
 ];
 // The inner mesh is drawn normally and reused by both stencil passes.
 // Zero-valued keyforms keep the pixel oracle unchanged while exercising the
 // actual dynamic VBO path (including subsequent frames).
 const dynamicParam=nestedFixture.parameters.find(p=>p.id==="ParamAngleX");
 assert.ok(dynamicParam);
 nestedFixture.parts[0].warps=[{parameter:dynamicParam.id,keyforms:[{value:dynamicParam.min,offsets:Array(8).fill(0)},{value:dynamicParam.max,offsets:Array(8).fill(0)}]}];
 nestedFixture.deformers=[];nestedFixture.physics=[];nestedFixture.physicsChains=[];
 delete nestedFixture.expressions;delete nestedFixture.motions;delete nestedFixture.loops;
 saved=Buffer.from(JSON.stringify(nestedFixture));
 await page.addInitScript(()=>{
  if(!new URLSearchParams(location.search).has("nestedProof"))return;
  const proto=WebGL2RenderingContext.prototype,draw=proto.drawArrays,clear=proto.clear,upload=proto.bufferSubData,meshDraw=proto.drawElements,colorMask=proto.colorMask;
  let uploads=0,maskClears=0,started=false,coverageOnly=false,writes=0;
  window.sbrMaskWrites=[];window.sbrMaskBits=0;
  proto.colorMask=function(...args){coverageOnly=args.every(v=>v===false);return colorMask.apply(this,args);};
  proto.drawElements=function(...args){if(coverageOnly)writes++;return meshDraw.apply(this,args);};
  window.sbrNestedPixels=null;window.sbrNestedUploads=[];window.sbrNestedMaskClears=[];window.sbrNestedProbe=null;
  proto.clear=function(mask){
   if(mask&this.COLOR_BUFFER_BIT){
    if(started&&maskClears>0&&window.sbrNestedMaskClears.length<8)window.sbrNestedMaskClears.push(maskClears);
    if(started&&writes>0&&window.sbrMaskWrites.length<8)window.sbrMaskWrites.push(writes);
    window.sbrMaskBits=this.getParameter(this.STENCIL_BITS);
    started=true;uploads=0;maskClears=0;writes=0;
   }else if(mask&this.STENCIL_BUFFER_BIT)maskClears++;
   return clear.call(this,mask);
  };
  proto.bufferSubData=function(...args){if(args[0]===this.ARRAY_BUFFER)uploads++;return upload.apply(this,args);};
  proto.drawArrays=function(...args){
   const result=draw.apply(this,args),v=window.sbrIkiMotionState?.().view;
   if(v){
    const w=this.drawingBufferWidth,h=this.drawingBufferHeight,fit=Math.min(w/v.width,h/v.height);
    if(window.sbrNestedUploads.length<8)window.sbrNestedUploads.push(uploads);
    window.sbrNestedPixels=[[-45,0],[0,0],[45,0],[65,0],[0,65]].map(([x,y])=>{
     const px=new Uint8Array(4);this.readPixels(Math.floor(w/2+(x-v.x)*fit),Math.floor(h/2+(y-v.y)*fit),1,1,this.RGBA,this.UNSIGNED_BYTE,px);return [...px];
    });
    const probe=new Uint8Array(4);this.readPixels(Math.floor(w/2+(-70-v.x)*fit),Math.floor(h/2-v.y*fit),1,1,this.RGBA,this.UNSIGNED_BYTE,probe);window.sbrNestedProbe=[...probe];
   }
   return result;
  };
 });
 await page.goto(origin+"/runtime.html?view=1&physics=0&nestedProof=1");
 await page.waitForFunction(()=>window.sbrState==="loaded"&&Array.isArray(window.sbrNestedPixels),{},{timeout:30000});
 assert.deepEqual(await page.evaluate(()=>window.sbrNestedPixels),[[255,0,0,255],[0,255,0,255],[0,0,0,0],[0,255,0,255],[255,255,255,255]]);
 await page.waitForFunction(()=>window.sbrNestedUploads.length>=3);
 assert.ok((await page.evaluate(()=>window.sbrNestedUploads)).every(n=>n<=1),"Dynamic mask uploads at most once per frame, including nested stencil reuse");
 assert.ok((await page.evaluate(()=>window.sbrNestedUploads)).includes(1),"First dynamic buffer must upload");
 await page.evaluate(()=>{window.sbrSetTrackingHold(true);window.sbrNestedUploads=[];});
 await page.waitForFunction(()=>window.sbrNestedUploads.length>=3);
 assert.ok((await page.evaluate(()=>window.sbrNestedUploads)).every(n=>n===0),"Held pose reuses dynamic positions without upload");
 await page.evaluate(()=>{window.sbrNestedUploads=[];window.sbrSetTrackingHold(false);window.setPose(20,0,0,1,1,0);});
 await page.waitForFunction(()=>window.sbrNestedUploads.some(n=>n===1),{},{timeout:10000});
 assert.ok((await page.evaluate(()=>window.sbrNestedUploads)).every(n=>n<=1));
 await page.waitForFunction(()=>window.sbrNestedMaskClears.length>=2);
 assert.ok(await page.evaluate(()=>window.sbrNestedMaskClears.every(n=>n===(window.sbrMaskBits>=5?2:3))),"Repeated flat and nested mask groups share coverage within each frame");
 for(const invalid of ["missing-opt-in","cycle","depth"]){
  const bad=structuredClone(nestedFixture);
  if(invalid==="missing-opt-in")delete bad.parts.find(p=>p.id==="outer").clip.nested;
  if(invalid==="cycle"){bad.parts.find(p=>p.id==="middle").clip.nested=true;bad.parts.find(p=>p.id==="inner").clip={masks:["outer"],nested:true};}
  if(invalid==="depth"){
   bad.parts.find(p=>p.id==="middle").clip.nested=true;
   bad.parts.find(p=>p.id==="inner").clip={masks:["deep1"],nested:true};
   bad.parts.push(piece("deep1",-30,100,[1,0,0,1],5,{masks:["deep2"],nested:true}),piece("deep2",-30,100,[1,0,0,1],6,{masks:["deep3"]}),piece("deep3",-30,100,[1,0,0,1],7));
  }
  saved=Buffer.from(JSON.stringify(bad));
  await page.goto(origin+"/runtime.html?view=1&physics=0");
  await page.waitForFunction(()=>["loaded","error","contextlost"].includes(window.sbrState),{},{timeout:30000});
  assert.equal(await page.evaluate(()=>window.sbrState),"error",invalid);
 }
 // Interleaved flat unions and occlusion share the same high stencil bits.
 // The final sentinel is the existing pixel readback hook.
 const interleaved=structuredClone(nestedFixture);
 interleaved.parts=[
  piece("a",-30,100,[1,0,0,1],0),
  piece("b",30,100,[0,0,1,1],1),
  piece("a_first",0,160,[0,1,0,1],2,{masks:["a"]}),
  piece("b_first",0,160,[1,1,0,1],3,{masks:["b"]}),
  {...piece("occluded",0,160,[1,1,1,1],4),occlusion:{by:["a"],parameter:dynamicParam.id,stops:[{value:dynamicParam.min,amount:0},{value:dynamicParam.default,amount:0},{value:dynamicParam.max,amount:1}]}},
  piece("a_again",-30,20,[0,1,0,1],5,{masks:["a"]}),
  {id:"sentinel",width:20,height:20,order:6,color:[1,1,1,1],transform:{x:0,y:65}}
 ];
 saved=Buffer.from(JSON.stringify(interleaved));
 await page.goto(origin+"/runtime.html?view=1&physics=0&nestedProof=1");
 await page.waitForFunction(()=>window.sbrState==="loaded"&&Array.isArray(window.sbrNestedPixels),{},{timeout:30000});
 assert.deepEqual(await page.evaluate(()=>window.sbrNestedPixels[1]),[255,255,255,255]);
 await page.evaluate(x=>window.setPose(x,0,0,1,1,0),dynamicParam.max);
 await page.waitForFunction(()=>JSON.stringify(window.sbrNestedPixels?.[1])==="[255,255,0,255]"&&JSON.stringify(window.sbrNestedPixels?.[0])==="[0,255,0,255]",{},{timeout:10000});
 await page.evaluate(()=>{window.sbrSetTrackingHold(true);window.sbrMaskWrites=[];});
 await page.waitForFunction(()=>window.sbrMaskWrites.length>=3);
 assert.ok(await page.evaluate(()=>window.sbrMaskWrites.every(n=>n===(window.sbrMaskBits>=6?2:3))),"Interleaved clipping and occlusion reuse exact coverage, or safely replace limited bits");
 // Force eviction: five distinct flat groups, then reuse the first.
 // If a replaced bit were not cleared, the final green draw would leak
 // into the fifth source's coverage at x=65.
 const eviction=structuredClone(nestedFixture);
 const centers=[-45,-20,0,45,65];
 eviction.parts=centers.map((x,i)=>piece("source_"+i,x,12,[1,0,0,1],i));
 for(let i=0;i<5;i++)eviction.parts.push(piece("consumer_"+i,0,160,[0,0,1,1],5+i,{masks:["source_"+i]}));
 eviction.parts.push(piece("consumer_again",0,160,[0,1,0,1],10,{masks:["source_0"]}),{id:"sentinel",width:20,height:20,order:11,color:[1,1,1,1],transform:{x:0,y:65}});
 saved=Buffer.from(JSON.stringify(eviction));
 await page.goto(origin+"/runtime.html?view=1&physics=0&nestedProof=1");
 await page.waitForFunction(()=>window.sbrState==="loaded"&&Array.isArray(window.sbrNestedPixels),{},{timeout:30000});
 assert.deepEqual(await page.evaluate(()=>window.sbrNestedPixels),[[0,255,0,255],[0,0,255,255],[0,0,255,255],[0,0,255,255],[255,255,255,255]]);
 await page.waitForFunction(()=>window.sbrMaskWrites.length>=2);
 assert.ok(await page.evaluate(()=>window.sbrMaskWrites.every(n=>n===6)),"Eviction rebuilds exactly the requested union");
 // Consumers move together with stable mask source indices. Reuse pixel oracle.
 const keyedFixture=structuredClone(nestedFixture);
 for(const id of ["outer","outer_reuse"])keyedFixture.parts.find(p=>p.id===id).orderTrack={
  parameter:dynamicParam.id,stops:[{value:dynamicParam.default,offset:0},{value:dynamicParam.max,offset:-12}]
 };
 saved=Buffer.from(JSON.stringify(keyedFixture));
 await page.goto(origin+"/runtime.html?view=1&physics=0&nestedProof=1");
 await page.waitForFunction(()=>window.sbrState==="loaded"&&Array.isArray(window.sbrNestedPixels),{},{timeout:30000});
 assert.deepEqual(await page.evaluate(()=>window.sbrNestedPixels[1]),[0,255,0,255]);
 await page.evaluate(x=>window.setPose(x,0,0,0,0,0),dynamicParam.max);
 await page.waitForFunction(()=>JSON.stringify(window.sbrNestedPixels?.[1])==="[0,0,255,255]"&&JSON.stringify(window.sbrNestedPixels?.[3])==="[255,255,0,255]",{},{timeout:10000});
 await page.evaluate(()=>window.setPose(0,0,0,0,0,0));
 await page.waitForFunction(()=>JSON.stringify(window.sbrNestedPixels?.[1])==="[0,255,0,255]",{},{timeout:10000});
 // Same nested stencil oracle with a genuine inherited grid displacement.
 // The only dynamic mesh is the mask; changed ancestor pose must update it,
 // and holding afterward must reuse the exact uploaded result.
 const inherited=structuredClone(nestedFixture);
 const inner=inherited.parts.find(p=>p.id==="inner");
 delete inner.warps;inner.deformer="proof_warp";
 inherited.deformers=[{id:"proof_warp",kind:"warp",grid:{cols:1,rows:1,points:[-100,100,100,100,-100,-100,100,-100]},
  warps:[{parameter:dynamicParam.id,keyforms:[{value:dynamicParam.min,offsets:[-20,0,-20,0,-20,0,-20,0]},{value:dynamicParam.default,offsets:Array(8).fill(0)},{value:dynamicParam.max,offsets:[20,0,20,0,20,0,20,0]}]}]}];
 saved=Buffer.from(JSON.stringify(inherited));
 await page.goto(origin+"/runtime.html?view=1&physics=0&nestedProof=1");
 await page.waitForFunction(()=>window.sbrState==="loaded"&&Array.isArray(window.sbrNestedProbe),{},{timeout:30000});
 assert.deepEqual(await page.evaluate(()=>window.sbrNestedProbe),[255,0,0,255]);
 await page.evaluate(x=>{window.sbrNestedUploads=[];window.setPose(x,0,0,1,1,0);},dynamicParam.max);
 await page.waitForFunction(()=>JSON.stringify(window.sbrNestedProbe)==="[0,0,0,0]"&&window.sbrNestedUploads.some(n=>n===1),{},{timeout:10000});
 await page.evaluate(()=>{window.sbrSetTrackingHold(true);window.sbrNestedUploads=[];});
 await page.waitForFunction(()=>window.sbrNestedUploads.length>=3);
 assert.ok((await page.evaluate(()=>window.sbrNestedUploads)).every(n=>n===0));
 assert.deepEqual(await page.evaluate(()=>window.sbrNestedProbe),[0,0,0,0]);
 await page.evaluate(()=>{window.sbrSetTrackingHold(false);window.setPose(0,0,0,1,1,0);});
 await page.waitForFunction(()=>JSON.stringify(window.sbrNestedProbe)==="[255,0,0,255]",{},{timeout:10000});
 saved=Buffer.from(JSON.stringify(savedModel));
 // Exercise real runtime load + host pose and lifecycle interface.
 await page.goto(origin+"/runtime.html?view=1&physics=1");
 await page.waitForFunction(()=>["loaded","error","contextlost"].includes(window.sbrState),{},{timeout:30000});
 assert.equal(await page.evaluate(()=>window.sbrState),"loaded");
 // Actual runtime maps native finger slots to independently declared controls.
 await page.evaluate(()=>{const packet=Array(50).fill(0);packet[38]=1;window.setPose(...packet);});
 await page.waitForFunction(()=>{const f=window.sbrIkiMotionState().fingers;return f.SbrFinger_index_1_L>10&&Math.abs(f.SbrFinger_index_2_L)<.01&&Math.abs(f.SbrFinger_middle_L)<.01;},{},{timeout:10000});
 const heldFinger=await page.evaluate(()=>{window.sbrSetTrackingHold(true);return window.sbrIkiMotionState().fingers;});
 await page.evaluate(()=>window.setPose(0,0,0));await page.waitForTimeout(100);
 assert.deepEqual(await page.evaluate(()=>window.sbrIkiMotionState().fingers),heldFinger);
 await page.evaluate(()=>{window.sbrSetTrackingHold(false);window.setPose(0,0,0);});
 await page.waitForFunction(()=>Math.abs(window.sbrIkiMotionState().fingers.SbrFinger_index_1_L)<.05,{},{timeout:10000});
 // Actual runtime maps upper-body observations independently of finger
 // and face values, preserving the separately authored wrist owner.
 await page.evaluate(()=>{const packet=Array(52).fill(0);packet[13]=6;packet[16]=-20;packet[17]=45;packet[51]=-15;packet[38]=.75;window.setPose(...packet);});
 await page.waitForFunction(()=>{const s=window.sbrIkiMotionState(),u=s.upperBody;return Math.abs(u.ParamBodyAngleZ-6)<.1&&Math.abs(u.ParamArmL-20)<.1&&Math.abs(u.ParamElbowL-45)<.1&&Math.abs(u.SbrWrist_L-15)<.1&&s.fingers.SbrFinger_index_1_L>8&&!Object.hasOwn(u,"ParamWristL");},{},{timeout:10000});
 const heldUpper=await page.evaluate(()=>{window.sbrSetTrackingHold(true);return window.sbrIkiMotionState().upperBody;});
 await page.evaluate(()=>window.setPose(0,0,0));await page.waitForTimeout(100);
 assert.deepEqual(await page.evaluate(()=>window.sbrIkiMotionState().upperBody),heldUpper);
 await page.evaluate(()=>{window.sbrSetTrackingHold(false);window.setPose(0,0,0);});
 await page.waitForFunction(()=>Object.values(window.sbrIkiMotionState().upperBody).every(v=>Math.abs(v)<.05),{},{timeout:10000});
 // Real runtime applies two expressions to fresh tracked parameters.
 assert.ok((await page.evaluate(()=>window.sbrListExpressions())).includes("smile"));
 assert.equal(await page.evaluate(()=>window.sbrSetExpressionMix([{id:"smile",weight:.25},{id:"laugh",weight:.5}])),true);
 await page.waitForFunction(()=>{const s=window.sbrIkiExpressionState();return s.progress>0&&s.progress<1&&s.applied.ParamMouthForm>0&&s.applied.ParamMouthForm<.625;},{},{timeout:10000});
 const heldMix=await page.evaluate(()=>{window.sbrSetTrackingHold(true);return window.sbrIkiExpressionState();});
 await page.waitForTimeout(120);
 assert.deepEqual(await page.evaluate(()=>window.sbrIkiExpressionState()),heldMix);
 await page.evaluate(()=>window.sbrSetTrackingHold(false));
 await page.waitForFunction(()=>{const s=window.sbrIkiExpressionState(),a=s.applied;return s.progress===1&&Math.abs(a.ParamMouthForm-.625)<.005&&Math.abs(a.ParamEyeLOpen-.5)<.005;},{},{timeout:10000});
 assert.equal(await page.evaluate(()=>window.sbrSetExpressionMix([{id:"smile",weight:2}])),false);
 assert.equal(await page.evaluate(()=>window.sbrSetExpressionMix([{id:"smile",weight:.5},{id:"smile",weight:.5}])),false);
 await page.evaluate(()=>window.setPose(0,0,0,1,0,.37,0));
 await page.waitForFunction(()=>{const s=window.sbrIkiExpressionState();return s.applied.ParamEyeLOpen<.01&&s.applied.ParamEyeROpen>.49&&!Object.hasOwn(s.applied,"ParamMouthOpenY")&&Math.abs(window.sbrIkiMotionState().current[5]-.37)<.01;},{},{timeout:10000});
 assert.equal(await page.evaluate(()=>window.sbrSetExpressionMix([])),true);
 await page.waitForFunction(()=>{const s=window.sbrIkiExpressionState();return s.progress>0&&s.progress<1&&s.applied.ParamEyeROpen>.5&&s.applied.ParamEyeROpen<1;},{},{timeout:10000});
 await page.waitForFunction(()=>Object.keys(window.sbrIkiExpressionState().applied).length===0);
 await page.evaluate(()=>{window.setPose(20,-10,8,1,0,.8,.5,.4,-.4,.3,-.3);window.sbrSetView(120,0,0,"bust");});
 await page.waitForTimeout(250);
 assert.equal(await page.evaluate(()=>window.sbrState),"loaded");
 const motion=await page.evaluate(()=>window.sbrIkiMotionState());assert.ok(motion.current[0]>10&&motion.current[0]<=20);assert.ok(motion.current[5]>.7);assert.ok(motion.view.width>0&&motion.view.height>0);assert.equal(motion.framing,"sampled-posed-geometry");assert.ok(motion.samples>=8);
 const bounds=await page.evaluate(()=>window.sbrOverlayBounds());assert.ok(bounds.length===2&&bounds[0]>0&&bounds[1]>=.45&&bounds[1]<=1);
 await page.evaluate(()=>window.sbrSetTrackingHold(true));const held=await page.evaluate(()=>window.sbrIkiMotionState());await page.evaluate(()=>window.setPose(-30,0,0,0,0,0));await page.waitForTimeout(100);assert.deepEqual((await page.evaluate(()=>window.sbrIkiMotionState())).current,held.current);await page.evaluate(()=>{window.sbrSetTrackingHold(false);window.setPose(0,0,0,0,0,0);});
 const png=await page.locator("canvas").screenshot();assert.ok(png.length>1000,"Canvas screenshot is unexpectedly small");
 assert.equal(await page.evaluate(()=>window.sbrTakeFrameTiming()),null);
 const count=await page.evaluate(()=>{window.sbrSetTiming(true,1);window.sbrRenderCap=15;return {n:window.sbrFrames,t:performance.now()};});
 await page.waitForFunction(n=>window.sbrFrames>n,count.n,{timeout:10000});await page.waitForTimeout(400);
 const capped=await page.evaluate(()=>({n:window.sbrFrames,t:performance.now(),cap:window.sbrIkiMotionState().renderCap}));
 assert.equal(capped.cap,15);assert.ok(capped.n-count.n<=Math.ceil((capped.t-count.t)*15/1000)+2,"Actual draw calls must respect runtime cap");
 const pausedCount=await page.evaluate(()=>{window.sbrSetPaused(true);return window.sbrFrames;});
 await page.waitForTimeout(150);assert.equal(await page.evaluate(()=>window.sbrFrames),pausedCount);
 await page.evaluate(()=>{window.sbrRenderCap=60;window.sbrSetPaused(false);});
 await page.waitForFunction(n=>window.sbrFrames>n,pausedCount,{timeout:10000});
 assert.equal(await page.evaluate(()=>window.sbrTakeFrameTiming()),null);
 const timingHandle=await page.waitForFunction(()=>window.sbrTakeFrameTiming(),undefined,{timeout:30000,polling:250});
 const timing=await timingHandle.jsonValue();await timingHandle.dispose();
 assert.equal(timing.length,10);assert.equal(timing[0],60);assert.ok(timing[1]>0&&timing[2]>=10000);
 assert.ok(timing[3]>0&&timing[3]<=timing[4]&&timing[4]<=timing[5]);
 assert.ok(timing[8]>=0&&timing[8]<=timing[9]);
 await page.evaluate(()=>window.sbrSetTiming(false));assert.equal(await page.evaluate(()=>window.sbrTakeFrameTiming()),null);
 // Exercise the exact acknowledged native packet path and its lifecycle,
 // without substituting a mock runtime or changing pose smoothing.
 assert.equal(await page.evaluate(()=>window.sbrApplyTrackingPose(false,18,0,0,0,0,.7)),true);
 await page.waitForFunction(()=>window.sbrIkiMotionState().current[0]>17&&window.sbrIkiMotionState().current[5]>.69);
 assert.equal(await page.evaluate(()=>window.sbrApplyTrackingPose("invalid",0)),false);
 const ackHeld=await page.evaluate(()=>{if(window.sbrApplyTrackingPose(true,-18,0,0)!==true)throw Error("hold not acknowledged");return window.sbrIkiMotionState().current;});
 await page.waitForTimeout(100);assert.deepEqual(await page.evaluate(()=>window.sbrIkiMotionState().current),ackHeld);
 assert.equal(await page.evaluate(()=>window.sbrApplyTrackingPose(false,-18,0,0,0,0,.2)),true);
 await page.waitForFunction(()=>window.sbrIkiMotionState().current[0]<-17);
 // Inject a synchronous failure outside draw() through the normal
 // frame's cap access. The runtime must report error and stop scheduling.
 await page.evaluate(()=>Object.defineProperty(window,"sbrRenderCap",{configurable:true,get(){throw Error("injected frame failure");}}));
 await page.waitForFunction(()=>window.sbrState==="error");
 const failedCount=await page.evaluate(()=>window.sbrFrames);
 assert.equal(await page.evaluate(()=>window.sbrApplyTrackingPose(false,0)),false);
 await page.waitForTimeout(100);assert.equal(await page.evaluate(()=>window.sbrFrames),failedCount);
 // Proof of the split runtime descriptor using exact original PNG bytes.
 const split=JSON.parse(saved.toString("utf8"));
 const entries=split.textures.map(t=>{
  const png=Buffer.from(t.source.split(",")[1],"base64"),sha256=createHash("sha256").update(png).digest("hex");
  separateTextures.set(sha256,png);t.source="sbr-texture:"+sha256;
  return {sha256,bytes:png.length,width:png.readUInt32BE(16),height:png.readUInt32BE(20)};
 });
 // Include a second distinct valid PNG to exercise sequential decoding.
 const second=await page.evaluate(()=>{const c=document.createElement("canvas");c.width=c.height=4;c.getContext("2d").fillRect(0,0,4,4);return c.toDataURL("image/png").split(",")[1];});
 const image=Buffer.from(second,"base64"),sha=createHash("sha256").update(image).digest("hex");
 separateTextures.set(sha,image);entries.push({sha256:sha,bytes:image.length,width:4,height:4});split.textures.push({source:"sbr-texture:"+sha});
 saved=Buffer.from(JSON.stringify({format:"sbr-texture-model/1",model:split,textures:entries}));
 await page.addInitScript(()=>{const original=window.createImageBitmap.bind(window);let active=0,max=0,closed=0;
  window.sbrDecodeStats=()=>({active,max,closed});
  window.createImageBitmap=async(...args)=>{active++;max=Math.max(max,active);try{const b=await original(...args),close=b.close.bind(b);b.close=()=>{active--;closed++;close();};return b;}catch(e){active--;throw e;}};
 });
 await page.goto(origin+"/runtime.html?view=1&physics=0");
 await page.waitForFunction(()=>["loaded","error","contextlost"].includes(window.sbrState),{},{timeout:30000});
 assert.equal(await page.evaluate(()=>window.sbrState),"loaded");
 assert.deepEqual(await page.evaluate(()=>window.sbrDecodeStats()),{active:0,max:1,closed:2});
 // Exercise actual high-profile runtime uploads beyond the old 8-page cap.
 const more=await page.evaluate(()=>Array.from({length:7},(_,i)=>{const c=document.createElement("canvas");c.width=c.height=4;const ctx=c.getContext("2d");ctx.fillStyle="rgb("+(i+1)+",100,200)";ctx.fillRect(0,0,4,4);return c.toDataURL("image/png").split(",")[1];}));
 for(const data of more){const png=Buffer.from(data,"base64"),sha256=createHash("sha256").update(png).digest("hex");separateTextures.set(sha256,png);entries.push({sha256,bytes:png.length,width:4,height:4});split.textures.push({source:"sbr-texture:"+sha256});}
 saved=Buffer.from(JSON.stringify({format:"sbr-texture-model/1",model:split,textures:entries}));
 await page.goto(origin+"/runtime.html?view=1&physics=0");
 await page.waitForFunction(()=>["loaded","error","contextlost"].includes(window.sbrState));
 assert.equal(await page.evaluate(()=>window.sbrState),"error");
 await page.goto(origin+"/runtime.html?view=1&physics=0&ramTier=high");
 await page.waitForFunction(()=>["loaded","error","contextlost"].includes(window.sbrState));
 assert.equal(await page.evaluate(()=>window.sbrState),"loaded");
 assert.deepEqual(await page.evaluate(()=>window.sbrDecodeStats()),{active:0,max:1,closed:9});
 // Restore the ordinary two-page fixture for corruption test.
 entries.splice(2);split.textures.splice(2);
 saved=Buffer.from(JSON.stringify({format:"sbr-texture-model/1",model:split,textures:entries}));
 corruptTexture=true;
 await page.goto(origin+"/runtime.html?view=1&physics=0");
 await page.waitForFunction(()=>["loaded","error","contextlost"].includes(window.sbrState),{},{timeout:30000});
 assert.equal(await page.evaluate(()=>window.sbrState),"error","Corrupt separate PNG must fail closed");
 // Separate rear-only hair and aligned two-drawing mouth fixture. Reuse
 // the actual import/rig/render path rather than asserting a mock spring.
 const rearLayers=await page.evaluate(()=>{
  const out=[];
  for(const [name,x,y,rx,ry,color] of [["hair_back",128,91,77,84,"#4b3750"],["mouth_open",128,151,14,9,"#8b4253"],["extra_body_skirt_hem",128,224,18,16,"#7755bb"],["lash_L",158,94,19,3,"#362537"],["lash_R",98,94,19,3,"#362537"],["lash_lower_L",158,112,17,2,"#362537"],["lash_lower_R",98,112,17,2,"#362537"]]){
   const c=document.createElement("canvas");c.width=c.height=256;const ctx=c.getContext("2d");ctx.fillStyle=color;ctx.beginPath();ctx.ellipse(x,y,rx,ry,0,0,Math.PI*2);ctx.fill();
   out.push({name:name+".png",png:c.toDataURL("image/png").split(",")[1]});
  }return out;
 });
 const rearBundle={...bundle,layers:[...bundle.layers.filter(l=>/^(body|face|eye_[LR]|iris_[LR]|brow_[LR]|mouth)\.png$/.test(l.name)),...rearLayers]};
 await page.unroute("**/local-layers");
 await page.route("**/local-layers",route=>route.fulfill({contentType:"application/json",headers:{"X-SBR-Source":sourceToken},body:JSON.stringify(rearBundle)}));
 await page.goto(origin+"/index.html?host=android");
 await page.waitForFunction(()=>typeof window.sbrIkiImportNativePsd==="function");
 assert.equal(await page.evaluate(()=>window.sbrIkiImportNativePsd()),true);
 await page.waitForFunction(()=>window.sbrIkiNativeImportStatus().state!=="pending",{},{timeout:60000});
 const rearReceipt=await page.evaluate(()=>window.sbrIkiNativeImportStatus());assert.equal(rearReceipt.state,"committed",JSON.stringify(rearReceipt));
 const rear=decode(await readExport());
 assert.ok(rear.physics.some(r=>r.id==="hairBack"&&r.output.parameter==="ParamHairBackSway"));
 assert.ok(!rear.physics.some(r=>r.id==="hairSway"||r.id==="hairTilt"));
 const rearPart=rear.parts.find(p=>p.id==="hair_back");assert.ok(rearPart.warps.some(w=>w.parameter==="ParamHairBackSway"));
 assert.ok(rear.parameters.some(p=>p.id==="ParamAmbientSway"));
 assert.ok(rear.physics.some(r=>r.id==="hairBackPitch"&&r.output.parameter==="SbrHairBackPitch"&&r.input.parameter==="ParamAngleY"));
 const pitchWarp=rearPart.warps.find(w=>w.parameter==="SbrHairBackPitch");assert.ok(pitchWarp);
 assert.ok(pitchWarp.keyforms[1].offsets.every(v=>v===0));
 assert.ok(pitchWarp.keyforms[2].offsets.some((v,i)=>i%2===1&&v!==0));
 assert.ok(pitchWarp.keyforms[2].offsets.every((v,i)=>i%2===0?v===0:Math.abs(v)<=.0351));
 assert.ok(!rear.parameters.some(p=>/^SbrHairSide/.test(p.id)));
 // Actual native-generated brows have the same neutral geometry, an
 // authored 3x3 grid and local curvature independent of rigid tilt.
 for(const side of ["L","R"]){
  const brow=rear.parts.find(p=>p.id==="brow_"+side);assert.ok(brow?.warp2d);
  const w=brow.warp2d;
  assert.deepEqual(w.valuesX,[-1,0,1]);assert.deepEqual(w.valuesY,[-1,0,1]);
  assert.equal(w.keyforms2d.length,9);
  assert.ok(w.keyforms2d[4].offsets.every(v=>v===0));
  assert.ok(w.keyforms2d[5].offsets.some((v,i)=>i%2===1&&v>0));
  assert.ok(w.keyforms2d[3].offsets.some((v,i)=>i%2===1&&v<0));
  assert.ok(brow.bindings.some(b=>b.channel==="rotate"));
  for(const k of w.keyforms2d)for(let i=0;i<brow.mesh.vertices.length;i+=2){
   assert.equal(k.offsets[i],0);
   assert.ok(Math.abs(k.offsets[i+1])<=.3001);
   if(Math.abs(brow.mesh.vertices[i])>=.4999)assert.equal(k.offsets[i+1],0);
  }
 }
 assert.ok(rear.parts.some(p=>p.id==="mouth_open"));
 // The aligned two-drawing mouth must close around the authored closed
 // drawing, not the top of the taller open crop. Preserve the full-open Y
 // drawing and positive local thickness at every interpolated opening.
 {
  const closed=rear.parts.find(p=>p.id==="mouth"),open=rear.parts.find(p=>p.id==="mouth_open");
  const fold=open.warps.find(w=>w.parameter==="ParamMouthOpenY");
  const form=open.warps.find(w=>w.parameter==="ParamMouthForm");
  const shut=fold.keyforms.find(k=>k.value===0).offsets,wide=fold.keyforms.find(k=>k.value===1).offsets;
  const ys=open.mesh.vertices.flatMap((v,i)=>i%2?[open.transform.y+open.height*(v+shut[i])]:[]);
  assert.ok(Math.abs((Math.max(...ys)+Math.min(...ys))/2-closed.transform.y)<.01,"Aligned mouth closure must land at closed drawing centre");
  assert.ok(Math.abs(Math.max(...ys)-Math.min(...ys)-open.height*.2)<.01);
  assert.ok(wide.every((v,i)=>i%2===0||v===0),"Full open retains authored height");
  assert.ok(form.keyforms.find(k=>k.value===0).offsets.every(v=>v===0));
  for(const p of [closed,open]){
   const coupled=p.warp2d;assert.ok(coupled);
   assert.deepEqual(coupled.valuesX,[0,.5,1]);assert.deepEqual(coupled.valuesY,[-1,0,1]);
   for(const i of [0,3,4,5,6])assert.ok(coupled.keyforms2d[i].offsets.every(v=>v===0));
   assert.ok(coupled.keyforms2d[2].offsets.some((v,i)=>i%2===0&&v!==0));
   assert.ok(coupled.keyforms2d[8].offsets.some((v,i)=>i%2===0&&v!==0));
   assert.ok(coupled.keyforms2d.every(k=>k.offsets.every((v,i)=>i%2===0||v===0)));
  }
  // At shared world-x samples the extra speech displacement matches
  // regardless of crop width; vertical closure remains the old fold.
  for(let i=0;i<closed.mesh.vertices.length;i+=2){
   const x=closed.transform.x+closed.width*closed.mesh.vertices[i];
   const j=open.mesh.vertices.findIndex((v,k)=>k%2===0&&Math.abs(open.transform.x+open.width*v-x)<.001);
   if(j<0)continue;
   for(let k=0;k<9;k++)assert.ok(Math.abs(closed.warp2d.keyforms2d[k].offsets[i]*closed.width-open.warp2d.keyforms2d[k].offsets[j]*open.width)<.01);
  }
  const columns=p=>p.mesh.vertices.flatMap((v,i)=>i%2===0?[p.transform.x+p.width*v]:[]);
  const shared=columns(closed).filter(x=>columns(open).some(y=>Math.abs(x-y)<.001));
  assert.ok(shared.some(x=>Math.abs(x-closed.transform.x)<.001),"Both drawings sample the shared centre");
  for(const mouthOpen of [0,.25,.5,.75,1]){
   const v=open.mesh.vertices.map((x,i)=>x+(1-mouthOpen)*shut[i]+mouthOpen*wide[i]);
   const {indices}=open.mesh,area=(v,a,b,c)=>(v[b*2]-v[a*2])*(v[c*2+1]-v[a*2+1])-(v[b*2+1]-v[a*2+1])*(v[c*2]-v[a*2]);
   for(let k=0;k<indices.length;k+=3){const [a,b,c]=indices.slice(k,k+3);assert.ok(area(v,a,b,c)/area(open.mesh.vertices,a,b,c)>.19,"Mouth opening must preserve local triangle orientation and thickness");}
  }
 }
 // Actual source lashes are now present, including separate lower lids.
 for(const side of ["L","R"]){
  const key=side==="L"?"ParamEyeLOpen":"ParamEyeROpen";
  const white=rear.parts.find(p=>p.id==="eye_"+side),iris=rear.parts.find(p=>p.id==="iris_"+side);
  assert.deepEqual(iris.clip.masks,[white.id]);
  assert.ok(!iris.warp2d,"Iris keeps its own shape under the eyelid mask");
  const grin=white.warp2d;assert.ok(grin&&grin.keyforms2d[1].offsets.every(v=>v===0));
  assert.ok(grin.keyforms2d[3].offsets.some((v,i)=>i%2===1&&v>0));
  for(const id of ["lash_"+side,"lash_lower_"+side,"lash_closed_"+side,"lash_smile_"+side]){
   const p=rear.parts.find(p=>p.id===id);
   assert.ok(p?.mesh?.indices.length,id+" must have renderable geometry");
   assert.ok(!p.bindings?.some(b=>["ParamEyeBallX","ParamEyeBallY"].includes(b.parameter)),id+" must not receive gaze");
   const fold=p.warps.find(w=>w.parameter===key);
   assert.ok(fold&&fold.keyforms.every(k=>k.offsets.length===p.mesh.vertices.length&&k.offsets.every(Number.isFinite)));
   assert.ok(fold.keyforms.find(k=>k.value===1).offsets.every(v=>v===0),id+" open pose must retain its original geometry");
   assert.ok(p.warp2d?.keyforms2d[3].offsets.some((v,i)=>i%2===1&&v>0),id+" shares open smile lift");
   if(id==="lash_"+side){
    const blink=p.warps.find(w=>w.parameter===key);
    assert.ok(p.bindings.some(b=>b.parameter===key&&b.channel==="opacity"&&b.from===0&&b.to===1),"Upper lash hides through opacity at closure");
    const open=blink.keyforms.find(k=>k.value===1);
    assert.ok(open.offsets.every(v=>v===0),"Open source geometry is unchanged");
    const {vertices,indices}=p.mesh;
    const area=(v,a,b,c)=>(v[b*2]-v[a*2])*(v[c*2+1]-v[a*2+1])-(v[b*2+1]-v[a*2+1])*(v[c*2]-v[a*2]);
    const closed=blink.keyforms[0],tenth=blink.keyforms.find(k=>k.value===.1);
    for(const value of [0,.002,.01,.02,.05,.1]){
     const v=vertices.map((x,i)=>x+closed.offsets[i]+value/.1*(tenth.offsets[i]-closed.offsets[i]));
     for(let k=0;k<indices.length;k+=3){
      const [a,b,c]=indices.slice(k,k+3);
      assert.ok(area(v,a,b,c)/area(vertices,a,b,c)>=.249,"Upper lash ribbon must not collapse in near-closed blink");
     }
    }
   }
   if(id.startsWith("lash_lower_")){
    const {vertices,indices}=p.mesh,closed=fold.keyforms.find(k=>k.value===0).offsets;
    const area=(v,a,b,c)=>(v[b*2]-v[a*2])*(v[c*2+1]-v[a*2+1])-(v[b*2+1]-v[a*2+1])*(v[c*2]-v[a*2]);
    for(const open of [0,.1,.25,.5,1]){
     const v=vertices.map((x,i)=>x+(1-open)*closed[i]);
     for(let k=0;k<indices.length;k+=3){
      const [a,b,c]=indices.slice(k,k+3);
      assert.ok(area(v,a,b,c)/area(vertices,a,b,c)>=.249,"Lower lash must retain thickness, including fully shut");
     }
    }
   }
  }
 }
 // Capture from the actual renderer with asymmetric blink, smile, gaze and
 // head rotation together. A valid PNG is evidence of execution, not visual approval.
 for(const pose of [{ParamAngleX:15,ParamAngleY:-15,ParamEyeLOpen:.02,ParamEyeROpen:.05,ParamEyeLSmile:1,ParamEyeBallX:1},{ParamAngleX:-15,ParamAngleY:15,ParamEyeLOpen:.05,ParamEyeROpen:.02,ParamEyeRSmile:1,ParamEyeBallY:-1},{ParamAngleX:15,ParamAngleY:-15,ParamEyeLOpen:1,ParamEyeROpen:1,ParamEyeLSmile:1,ParamEyeRSmile:1,ParamEyeBallX:1},{ParamAngleX:15,ParamAngleY:-15,ParamEyeLOpen:0.25,ParamEyeROpen:0.75,ParamEyeBallX:1,ParamEyeLSmile:0.5},{ParamAngleX:-15,ParamAngleY:15,ParamEyeLOpen:0,ParamEyeROpen:0,ParamEyeLSmile:1,ParamEyeRSmile:1},{ParamAngleX:30,ParamAngleZ:30,ParamEyeBallX:1,ParamAngleY:-30,ParamBodyAngleX:-10,ParamEyeBallY:-1,ParamBodyAngleZ:10,ParamMouthOpenY:1,ParamMouthForm:1,ParamEyeLOpen:.1,ParamEyeLSmile:1,ParamBrowLY:1,ParamBrowLAngle:-1,ParamBrowRY:-1},{ParamAngleX:-22.5,ParamAngleY:15,ParamMouthOpenY:.5,ParamMouthForm:-1},{ParamAngleX:-22.5,ParamAngleY:15,ParamMouthOpenY:.35,ParamMouthForm:-1},{ParamAngleX:22.5,ParamAngleY:-15,ParamMouthOpenY:.65,ParamMouthForm:1},{ParamAngleX:-15,ParamAngleY:15,ParamMouthOpenY:.15,ParamMouthForm:1},{ParamAngleX:15,ParamAngleY:-15,ParamMouthOpenY:.85,ParamMouthForm:-1}]){
  const png=await page.evaluate(p=>{const n=window.sbrIkiPreviewBegin(p);try{return n>0?window.sbrIkiPreviewChunk(0,Math.min(n,24)):null;}finally{window.sbrIkiPreviewEnd();}},pose);
  assert.ok(png?.startsWith("iVBORw0KGgo"),"Combined facial pose must render a PNG");
 }
 const garment=rear.parts.find(p=>p.id==="extra_body_skirt_hem"),garmentId="SbrSway_extra_body_skirt_hem";
 assert.ok(garment?.mesh&&garment.deformer==="bodyWarp");
 const clothSpring=rear.physics.find(r=>r.output.parameter===garmentId);
 assert.ok(clothSpring?.inputs?.some(i=>i.parameter==="ParamBodyAngleX"));
 const clothWarp=garment.warps.find(w=>w.parameter===garmentId);
 {
  const pitchId="SbrClothPitch_"+garment.id;
  const pitchSpring=rear.physics.find(r=>r.output.parameter===pitchId);
  const pitchWarp=garment.warps.find(w=>w.parameter===pitchId);
  // The optional second channel is admitted only where the full combined
  // footprint fits the body grid. The pure engine proof covers admission.
  assert.equal(!!pitchSpring,!!pitchWarp);
  if(pitchWarp){
   assert.equal(pitchSpring.input.parameter,"ParamBodyAngleY");
   assert.ok(pitchWarp.keyforms[1].offsets.every(v=>v===0));
   assert.ok(pitchWarp.keyforms[2].offsets.some((v,i)=>i%2===1&&v!==0));
   assert.ok(pitchWarp.keyforms.every(f=>f.offsets.every((v,i)=>i%2===1||v===0)));
   assert.ok(garment.mesh.vertices.every((v,i)=>i%2!==1||v<.25||pitchWarp.keyforms[2].offsets[i]===0));
  }
 }
 assert.ok(clothWarp.keyforms[2].offsets.some(v=>Math.abs(v)>.001));
 assert.ok(clothWarp.keyforms[1].offsets.every(v=>v===0));
 assert.ok(garment.mesh.vertices.every((v,i)=>i%2!==0||garment.mesh.vertices[i+1]<.25||clothWarp.keyforms[2].offsets[i]===0));
 // Subtractive crop on authored rear hair: no new source, no mesh or physics rebuild.
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 const rearState=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 const rearRegion=await page.evaluate(q=>window.sbrIkiLocalCommand(q),{op:"read",session:rearState.session,revision:rearState.revision,section:"texture.region",id:"hair_back",offset:0,axis:0,frame:0});
 assert.ok(rearRegion.ok,JSON.stringify(rearRegion));
 const cropPlan=await page.evaluate(q=>window.sbrIkiAgentPlan(q),{session:rearState.session,revision:rearState.revision});
 assert.ok(cropPlan.ok&&cropPlan.hairCropOperations.includes("part.hair_crop"));
 assert.deepEqual(cropPlan.hairCropTargets.find(p=>p.id==="hair_back"),{id:"hair_back",width:rearRegion.data.rect.w,height:rearRegion.data.rect.h});
 const cropInput={session:rearState.session,revision:rearState.revision,id:"hair_back",margins:{left:0,top:0,right:0,bottom:Math.floor(rearRegion.data.rect.h/3)}};
 const rejected=await page.evaluate(q=>window.sbrIkiLocalCropHair(q),{...cropInput,id:"face"});
 assert.equal(rejected.ok,false);
 const invalid=await page.evaluate(q=>window.sbrIkiLocalCropHair(q),{...cropInput,margins:{left:0,top:0,right:0,bottom:rearRegion.data.rect.h}});
 assert.equal(invalid.ok,false);
 const cropped=await page.evaluate(q=>window.sbrIkiLocalCropHair(q),cropInput);
 assert.ok(cropped.ok,JSON.stringify(cropped));assert.equal(cropped.protocol,"sbr-agent-review/1");assert.equal(cropped.operation,"part.hair_crop");
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 const cut=decode(await readExport());
 assert.deepEqual({...cut,textures:[]},{...rear,textures:[]},"Crop must preserve all mesh, UV, keyform, parameter and physics data");
 const {index,rect}=rearRegion.data;
 assert.notEqual(cut.textures[index].source,rear.textures[index].source);
 const pixelProof=await page.evaluate(async ({before,after,rect,bottom})=>{
  const read=async source=>{const b=await createImageBitmap(await (await fetch(source)).blob(),{premultiplyAlpha:"none"});const c=document.createElement("canvas");c.width=b.width;c.height=b.height;const ctx=c.getContext("2d");ctx.drawImage(b,0,0);b.close();return {w:c.width,h:c.height,data:ctx.getImageData(0,0,c.width,c.height).data};};
  const a=await read(before),b=await read(after);let removed=0;
  if(a.w!==b.w||a.h!==b.h)return false;
  for(let y=0;y<a.h;y++)for(let x=0;x<a.w;x++){
   const i=(y*a.w+x)*4,inPadding=x>=rect.x&&x<rect.x+rect.w+2&&y>=rect.y&&y<rect.y+rect.h+2&&!(x<rect.x+rect.w&&y<rect.y+rect.h);
   if(inPadding)continue;
   const erased=x>=rect.x&&x<rect.x+rect.w&&y>=rect.y+rect.h-bottom&&y<rect.y+rect.h;
   if(erased){if(b.data[i+3]!==0)return false;if(a.data[i+3])removed++;}
   else for(let k=0;k<4;k++)if(a.data[i+k]!==b.data[i+k])return false;
  }
  return removed>0;
 },{before:rear.textures[index].source,after:cut.textures[index].source,rect,bottom:cropInput.margins.bottom});
 assert.equal(pixelProof,true,"Only selected hair pixels and padding may change");
 assert.equal((await page.evaluate(q=>window.sbrIkiLocalCropHair(q),cropInput)).ok,false,"Stale crop request");
 await page.getByRole("button",{name:"Undo",exact:true}).click();
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 assert.deepEqual(decode(await readExport()),rear);
 // Verified small PNG placed in the original hair frame, with authored rig unchanged.
 const replacementBytes=Buffer.from(await page.evaluate(()=>{const c=document.createElement("canvas");c.width=16;c.height=12;const ctx=c.getContext("2d");ctx.fillStyle="#b14a73";ctx.fillRect(0,0,16,12);return c.toDataURL("image/png").split(",")[1];}),"base64");
 const replacementHash=createHash("sha256").update(replacementBytes).digest("hex"),wrongHash="0".repeat(64);
 await page.route("**/local-replacement/*.png",route=>route.fulfill({contentType:"image/png",body:replacementBytes}));
 const replaceState=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 const replacementInput={session:replaceState.session,revision:replaceState.revision,id:"hair_back",asset_sha256:replacementHash,frame:{x:Math.floor(rect.w/2)-8,y:Math.floor(rect.h/2)-6,width:16,height:12}};
 assert.equal((await page.evaluate(q=>window.sbrIkiLocalReplaceHair(q),{...replacementInput,asset_sha256:wrongHash})).ok,false);
 assert.equal((await page.evaluate(q=>window.sbrIkiLocalReplaceHair(q),{...replacementInput,frame:{...replacementInput.frame,x:rect.w}})).ok,false);
 const replaced=await page.evaluate(q=>window.sbrIkiLocalReplaceHair(q),replacementInput);
 assert.ok(replaced.ok,JSON.stringify(replaced));assert.equal(replaced.operation,"part.hair_replace");
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 const afterReplacement=decode(await readExport());
 assert.deepEqual({...afterReplacement,textures:[]},{...rear,textures:[]});
 assert.notEqual(afterReplacement.textures[index].source,rear.textures[index].source);
 const replacementProof=await page.evaluate(async ({before,after,rect,frame})=>{
  const read=async source=>{const b=await createImageBitmap(await (await fetch(source)).blob());const c=document.createElement("canvas");c.width=b.width;c.height=b.height;const ctx=c.getContext("2d");ctx.drawImage(b,0,0);b.close();return {w:c.width,h:c.height,data:ctx.getImageData(0,0,c.width,c.height).data};};
  const a=await read(before),b=await read(after);
  if(a.w!==b.w||a.h!==b.h)return false;
  for(let y=0;y<a.h;y++)for(let x=0;x<a.w;x++){const i=(y*a.w+x)*4,inside=x>=rect.x&&x<rect.x+rect.w&&y>=rect.y&&y<rect.y+rect.h,padding=x>=rect.x&&x<rect.x+rect.w+2&&y>=rect.y&&y<rect.y+rect.h+2&&!inside;
   if(padding)continue;
   if(inside){const painted=x>=rect.x+frame.x&&x<rect.x+frame.x+frame.width&&y>=rect.y+frame.y&&y<rect.y+frame.y+frame.height;
    if(painted){if(b.data[i]!==177||b.data[i+1]!==74||b.data[i+2]!==115||b.data[i+3]!==255)return false;}else if(b.data[i+3]!==0)return false;
   }else for(let k=0;k<4;k++)if(a.data[i+k]!==b.data[i+k])return false;
  }return true;
 },{before:rear.textures[index].source,after:afterReplacement.textures[index].source,rect,frame:replacementInput.frame});
 assert.equal(replacementProof,true);
 const optimizeState=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 const optimizePlan=await page.evaluate(q=>window.sbrIkiAgentPlan(q),{session:optimizeState.session,revision:optimizeState.revision});
 assert.ok(optimizePlan.ok&&optimizePlan.hairOptimizeOperations.includes("part.hair_optimize"));
 assert.deepEqual(optimizePlan.hairOptimizeTargets.find(p=>p.id==="hair_back"),{id:"hair_back",prune:true,sway:true});
 const optimizeInput={session:optimizeState.session,revision:optimizeState.revision,id:"hair_back",prune:true,swayScale:.5};
 assert.equal((await page.evaluate(q=>window.sbrIkiLocalOptimizeHair(q),{...optimizeInput,swayScale:2})).ok,false);
 const optimized=await page.evaluate(q=>window.sbrIkiLocalOptimizeHair(q),optimizeInput);
 assert.ok(optimized.ok,JSON.stringify(optimized));assert.equal(optimized.operation,"part.hair_optimize");assert.equal(optimized.protocol,"sbr-agent-review/1");assert.ok(optimized.removedTriangles>0);
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 const optimizedModel=decode(await readExport()),oldHair=afterReplacement.parts.find(p=>p.id==="hair_back"),newHair=optimizedModel.parts.find(p=>p.id==="hair_back");
 assert.deepEqual({...optimizedModel,parts:optimizedModel.parts.filter(p=>p.id!=="hair_back")},{...afterReplacement,parts:afterReplacement.parts.filter(p=>p.id!=="hair_back")});
 assert.equal(newHair.mesh.indices.length,oldHair.mesh.indices.length-optimized.removedTriangles*3);
 assert.equal(newHair.mesh.vertices.length,oldHair.mesh.vertices.length-optimized.removedVertices*2);
 const retained=[];
 for(let i=0;i<newHair.mesh.vertices.length;i+=2){
  const j=oldHair.mesh.vertices.findIndex((v,k)=>k%2===0&&v===newHair.mesh.vertices[i]&&oldHair.mesh.vertices[k+1]===newHair.mesh.vertices[i+1]&&oldHair.mesh.uvs[k]===newHair.mesh.uvs[i]&&oldHair.mesh.uvs[k+1]===newHair.mesh.uvs[i+1]);
  assert.ok(j>=0);retained.push(j,j+1);
 }
 for(const w of newHair.warps??[]){const old=oldHair.warps.find(p=>p.parameter===w.parameter),neutral=old.keyforms.find(f=>f.value===afterReplacement.parameters.find(p=>p.id===w.parameter).default);
  for(const [i,k] of w.keyforms.entries())assert.deepEqual(k.offsets,retained.map(j=>["ParamHairBackSway","SbrHairBackPitch"].includes(w.parameter)?neutral.offsets[j]+(old.keyforms[i].offsets[j]-neutral.offsets[j])*.5:old.keyforms[i].offsets[j]));
 }
 await page.getByRole("button",{name:"Undo",exact:true}).click();
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 assert.deepEqual(decode(await readExport()),afterReplacement);
 await page.getByRole("button",{name:"Undo",exact:true}).click();
 await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready);
 assert.deepEqual(decode(await readExport()),rear);
 await page.unroute("**/local-replacement/*.png");
 // Reference-count proof for the actual Iki WebGL runtime, not the legacy
 // Mesh V3 benchmark or a licensed character. No FPS threshold on shared CI.
 {
  const texture=await page.evaluate(()=>{
   const c=document.createElement("canvas");c.width=c.height=32;
   const ctx=c.getContext("2d");ctx.fillStyle="#ffffff";ctx.fillRect(0,0,32,32);
   return c.toDataURL("image/png");
  });
  const meshFor=n=>{
   const vertices=[],uvs=[],indices=[];
   for(let y=0;y<=n;y++)for(let x=0;x<=n;x++){vertices.push(x/n-.5,y/n-.5);uvs.push(x/n,1-y/n);}
   for(let y=0;y<n;y++)for(let x=0;x<n;x++){const a=y*(n+1)+x,b=a+1,c=a+n+1,d=c+1;indices.push(a,b,c,c,b,d);}
   return {vertices,uvs,indices};
  };
  const grids=new Map([1,4,5].map(n=>[n,meshFor(n)]));
  const parameters=[{id:"ParamAngleX",min:-30,max:30,default:0},...Array.from({length:131},(_,i)=>({id:"ReferenceControl_"+i,min:-1,max:1,default:0}))];
  const physics=Array.from({length:16},(_,i)=>({id:"referenceSpring_"+i,input:{parameter:"ParamAngleX",weight:.7,mode:"lag"},output:{parameter:parameters[i+1].id,scale:.5},mass:1,stiffness:45+i,damping:6}));
  const parts=Array.from({length:262},(_,i)=>{
   const source=i>=32&&i<69?8+Math.floor((i-32)*16/37):-1,slot=source>=0?source:i,n=i<12?5:i>=232?1:4;
   const p={id:"reference_"+i,width:11,height:11,order:i,color:[.3+(i%5)*.1,.5,.7,1],transform:{x:(slot%20-9.5)*13,y:(6-Math.floor(slot/20))*13},mesh:grids.get(n),texture:{index:0,uv:{x:0,y:0,width:1,height:1}},
    bindings:[{parameter:parameters[i%132].id,channel:"translateX",from:-.3,to:.3}]};
   if(source>=0)p.clip={masks:["reference_"+source]};
   // Small genuine keyform path on the secondary-motion consumers.
   if(i>=1&&i<=16){const offsets=p.mesh.vertices.map((v,k)=>k%2?0:.015*(p.mesh.vertices[k+1]+.5));
    p.warps=[{parameter:parameters[i].id,keyforms:[{value:-1,offsets:offsets.map(v=>-v)},{value:0,offsets:offsets.map(()=>0)},{value:1,offsets}]}];}
   return p;
  });
  const fixture={version:rear.version,name:"Synthetic reference-count Iki proof",canvas:{width:280,height:200},textures:[{source:texture}],parameters,parts,physics};
  const counts={parts:parts.length,parameters:parameters.length,vertices:parts.reduce((s,p)=>s+p.mesh.vertices.length/2,0),triangles:parts.reduce((s,p)=>s+p.mesh.indices.length/3,0),clips:parts.filter(p=>p.clip).length,maskGroups:new Set(parts.flatMap(p=>p.clip?[p.clip.masks[0]]:[])).size,springs:physics.length};
  assert.deepEqual(counts,{parts:262,parameters:132,vertices:6052,triangles:7700,clips:37,maskGroups:16,springs:16});
  saved=Buffer.from(JSON.stringify(fixture));
  await page.addInitScript(()=>{
   if(!new URLSearchParams(location.search).has("referenceProof"))return;
   const proto=WebGL2RenderingContext.prototype,clear=proto.clear,draw=proto.drawElements,pointer=proto.vertexAttribPointer,create=proto.createVertexArray,remove=proto.deleteVertexArray,uv=proto.uniform2f;
   let current=0,started=false,pointers=0,uvCalls=0;
   window.sbrReferenceDraws=[];window.sbrReferenceStates=[];window.sbrReferenceVaos={created:0,deleted:0};
   proto.createVertexArray=function(){const v=create.call(this);if(v)window.sbrReferenceVaos.created++;return v;};
   proto.deleteVertexArray=function(v){if(v)window.sbrReferenceVaos.deleted++;return remove.call(this,v);};
   proto.vertexAttribPointer=function(...args){if(started)pointers++;return pointer.apply(this,args);};
   proto.uniform2f=function(...args){if(started)uvCalls++;return uv.apply(this,args);};
   proto.clear=function(mask){
    if(mask&this.COLOR_BUFFER_BIT){
     if(started&&current>0&&window.sbrReferenceDraws.length<8){window.sbrReferenceDraws.push(current);window.sbrReferenceStates.push({pointers,uvCalls});}
     started=true;current=0;pointers=0;uvCalls=0;
    }
    return clear.call(this,mask);
   };
   proto.drawElements=function(...args){if(started)current++;return draw.apply(this,args);};
  });
  await page.goto(origin+"/runtime.html?view=1&physics=1&referenceProof=1");
  await page.waitForFunction(()=>["loaded","error","contextlost"].includes(window.sbrState),{},{timeout:30000});
  assert.equal(await page.evaluate(()=>window.sbrState),"loaded");
  await page.evaluate(()=>window.setPose(20,0,0,1,1,0));
  await page.waitForFunction(()=>window.sbrFrames>=4&&window.sbrReferenceDraws.length>=3,{},{timeout:30000});
  const observed=await page.evaluate(()=>({draws:window.sbrFrames,calls:window.sbrReferenceDraws.slice(0,3),states:window.sbrReferenceStates.slice(0,3),vaos:window.sbrReferenceVaos,state:window.sbrState}));
  assert.equal(observed.state,"loaded");assert.ok(observed.calls.every(n=>n>=262),"Every textured mesh must reach WebGL, including masked consumers");
  assert.equal(observed.states.length,3);
  assert.ok(observed.states.every(s=>s.pointers===0&&s.uvCalls===0),"Mesh frames need no attribute pointer rebuild or quad UV uniforms");
  assert.equal(observed.vaos.created,263,"One VAO per mesh and one quad VAO");
  const released=await page.evaluate(()=>{window.dispatchEvent(new Event("pagehide"));return window.sbrReferenceVaos;});
  assert.equal(released.deleted,released.created,"Runtime teardown must release every VAO");
  console.log(JSON.stringify({reference_count_iki:counts,rendered_frames:observed.draws,mesh_draw_calls:observed.calls,attribute_and_uv_state:observed.states,vao_lifecycle:released,physical_device:false}));
  // Exercise the same editor review and actual PNG capture at the existing
  // maximum model part/parameter envelope. No extra art or texture pages.
  const expanded={...fixture,name:"Creator envelope motion review",parameters:[...parameters,...Array.from({length:124},(_,i)=>({id:"ReviewUnused_"+i,min:-1,max:1,default:0}))],
   parts:[...parts,...Array.from({length:58},(_,i)=>({...parts[0],id:"review_extra_"+i,order:262+i,mesh:grids.get(1),bindings:undefined,transform:{x:(i%20-9.5)*13,y:-85+Math.floor(i/20)*8}}))]};
  assert.equal(expanded.parts.length,320);assert.equal(expanded.parameters.length,256);
  saved=Buffer.from(JSON.stringify(expanded));
  await page.goto(origin+"/index.html?host=android");
  await page.waitForFunction(()=>typeof window.sbrIkiOpenNativeModel==="function");
  assert.equal(await page.evaluate(()=>window.sbrIkiOpenNativeModel()),true);
  await page.waitForFunction(()=>{const r=window.sbrIkiLocalCommand({op:"inspect",offset:0});return r.ok&&r.ready&&r.parts.length>0;},{},{timeout:60000});
  const baseline=decode(await readExport());
  assert.equal(baseline.parts.length,320);assert.equal(baseline.parameters.length,256);
  const state=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
  const clip={description:"Reference envelope turn",duration:2,fadeIn:0,fadeOut:0,curves:[{parameter:"ParamAngleX",interpolation:"linear",keys:[[0,0],[.4,24],[1.2,-24],[2,0]]}]};
  const options={repeat:1,loop:"Idle",expression:"",next:""};
  const result=await page.evaluate(q=>window.sbrIkiMotionReview(q),{session:state.session,revision:state.revision,clip,options});
  assert.ok(result.ok,JSON.stringify(result));assert.equal(result.geometry,"passed");assert.equal(result.testedPoses,120);
  assert.equal(result.completedClips,1);assert.equal(result.physicsOutputs,16);assert.ok(Object.values(result.physicsPeak).some(v=>v>0));
  assert.ok(result.sampledParameters>=17&&result.sampledParameters<256);
  assert.ok(result.historyBytes>0&&result.historyBytes<1024*1024);
  const frame=await page.evaluate(({clip,options})=>{
   const result=window.sbrIkiMotionPreviewBegin({clip,options,frame:30});
   if(!result)return null;
   const chunks=[];for(let offset=0;offset<result.bytes;offset+=24576)chunks.push(window.sbrIkiPreviewChunk(offset,Math.min(24576,result.bytes-offset)));
   window.sbrIkiPreviewEnd();return {result,chunks};
  },{clip,options});
  assert.ok(frame,"Creator envelope motion frame refused");assert.equal(frame.result.elapsed_ms,500);
  const image=Buffer.concat(frame.chunks.map(x=>Buffer.from(x,"base64")));
  assert.equal(image.length,frame.result.bytes);assert.equal(image.subarray(1,4).toString(),"PNG");
  assert.deepEqual(decode(await readExport()),baseline,"Review must not change original model or texture");
  console.log(JSON.stringify({creator_envelope_motion:{parts:320,parameters:256,testedPoses:result.testedPoses,sampledParameters:result.sampledParameters,historyBytes:result.historyBytes,physicsOutputs:result.physicsOutputs},physical_device:false}));
 }
 // High-tier framed import: synthetic 2304px canvas, original crop
 // coordinates and real split PNG export. The fixture is enlarged artwork,
 // not a claim that interpolation adds detail or that Android PSD decode ran.
 {
  const high=await page.evaluate(async input=>{
   const layers=[],scale=9;
   const roles=new Set(["body","face","eye_R","eye_L","iris_R","iris_L","brow_R","brow_L","mouth","hair_front"]);
   for(const l of input.layers){
    if(!roles.has(l.name.replace(/\.png$/,"")))continue;
    const bmp=await createImageBitmap(new Blob([Uint8Array.from(atob(l.png),c=>c.charCodeAt(0))],{type:"image/png"}));
    const c=document.createElement("canvas");c.width=bmp.width;c.height=bmp.height;
    const ctx=c.getContext("2d");ctx.drawImage(bmp,0,0);bmp.close();
    const rgba=ctx.getImageData(0,0,c.width,c.height).data;
    let x0=c.width,y0=c.height,x1=0,y1=0;
    for(let y=0;y<c.height;y++)for(let x=0;x<c.width;x++)if(rgba[(y*c.width+x)*4+3]){
      x0=Math.min(x0,x);y0=Math.min(y0,y);x1=Math.max(x1,x+1);y1=Math.max(y1,y+1);
    }
    const out=document.createElement("canvas");out.width=(x1-x0)*scale;out.height=(y1-y0)*scale;
    const oc=out.getContext("2d");oc.imageSmoothingEnabled=false;oc.drawImage(c,x0,y0,x1-x0,y1-y0,0,0,out.width,out.height);
    layers.push({name:l.name,png:out.toDataURL("image/png").split(",")[1],x:x0*scale,y:y0*scale,width:out.width,height:out.height});
    c.width=c.height=out.width=out.height=0;
   }
   return {format:"sbrlayers/2",canvas:{width:2304,height:2304},layers,warnings:[]};
  },bundle);
  assert.equal(high.layers.length,10);
  await page.unroute("**/local-layers");
  await page.route("**/local-layers",route=>route.fulfill({contentType:"application/json",headers:{"X-SBR-Source":sourceToken},body:JSON.stringify(high)}));
  await page.goto(origin+"/index.html?host=android&storage=split&ramTier=high");
  await page.waitForFunction(()=>typeof window.sbrIkiImportNativePsd==="function");
  assert.equal(await page.evaluate(()=>window.sbrIkiImportNativePsd()),true);
  await page.waitForFunction(()=>window.sbrIkiNativeImportStatus().state!=="pending",{},{timeout:60000});
  const receipt=await page.evaluate(()=>window.sbrIkiNativeImportStatus());assert.equal(receipt.state,"committed",JSON.stringify(receipt));
  await page.waitForFunction(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}).ready,{},{timeout:60000});
  assert.equal(await page.evaluate(()=>window.sbrIkiSplitBegin()),true);
  await page.waitForFunction(()=>window.sbrIkiSplitStatus().state!=="pending");
  const info=await page.evaluate(()=>window.sbrIkiSplitStatus());assert.equal(info.state,"ready");
  const descriptor=JSON.parse((await readSplit(-1,info.descriptorBytes,info)).toString("utf8"));
  assert.deepEqual(descriptor.model.canvas,high.canvas);
  assert.ok(descriptor.model.parts.find(p=>p.id==="face").width>1000);
  const face=descriptor.model.parts.find(p=>p.id==="face"),atlas=info.pages[face.texture.index];
  assert.ok(atlas.width>=high.layers.find(l=>l.name==="face.png").width);
  assert.ok(atlas.height>=high.layers.find(l=>l.name==="face.png").height);
  await page.evaluate(()=>window.sbrIkiSplitEnd());
  console.log(JSON.stringify({high_resolution_framed:{canvas:high.canvas,sourceLayers:high.layers.length,atlasPages:info.pages.length},physical_device:false}));
 }
 assert.deepEqual(errors,[]);
 console.log("Synthetic aligned layers, embedded and split runtime, sequential texture decode and hash rejection passed");
 }
}finally{await browser?.close();await new Promise(r=>server.close(r));}
