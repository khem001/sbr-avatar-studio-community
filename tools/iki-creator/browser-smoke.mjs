import {chromium} from "playwright";
import {createServer} from "node:http";
import {readFile} from "node:fs/promises";
import assert from "node:assert/strict";
import {resolve} from "node:path";
const dist=resolve("dist");
let saved;
const server=createServer(async(req,res)=>{
 try{
  const url=new URL(req.url,"http://127.0.0.1");
  if(url.pathname==="/local-model"){
   if(!saved){res.writeHead(404).end();return;}
   res.writeHead(200,{"Content-Type":"application/json"}).end(saved);return;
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
 await page.goto(origin+"/index.html?host=android");
 await page.waitForFunction(()=>typeof window.sbrIkiExportBegin==="function");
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
   ["hair_front",128,42,65,23,"#4b3750"]
  ]){
   const c=document.createElement("canvas");c.width=c.height=256;
   const ctx=c.getContext("2d");ctx.fillStyle=color;ctx.beginPath();ctx.ellipse(x,y,rx,ry,0,0,Math.PI*2);ctx.fill();
   layers.push({name:name+".png",png:c.toDataURL("image/png").split(",")[1]});
  }
  return {format:"sbrlayers/1",layers,warnings:[]};
 });
 await page.locator("#bundle").setInputFiles({name:"fixture.sbrlayers",mimeType:"application/json",buffer:Buffer.from(JSON.stringify(bundle))});
 await page.waitForFunction(()=>/สร้าง Rig และโหลด Texture สำเร็จ|ไม่สำเร็จ:/.test(document.querySelector("#status").textContent),{},{timeout:60000});
 const status=await page.locator("#status").textContent();assert.match(status,/สร้าง Rig และโหลด Texture สำเร็จ/,status);assert.match(status,/Texture: 10 crops \/ \d+ parts/);
 // Target the inspector's own summary, not its nested history disclosure.
 await page.locator("#rigInspector > summary").click();
 assert.equal(await page.locator("#rigInspector").evaluate(el=>el.open),true);
 await page.locator("#editTarget").selectOption("part:face");await page.locator("#editField").selectOption("opacity");await page.locator("#editValue").fill("0.95");await page.locator("#editApply").click();
 await page.waitForFunction(()=>/ปรับแล้ว|ไม่บันทึกการแก้ไข/.test(document.querySelector("#editNote").textContent),{},{timeout:60000});assert.match(await page.locator("#editNote").textContent(),/ปรับแล้ว/);
 await page.locator("#editUndo").click();await page.waitForFunction(()=>!document.querySelector("#editRedo").disabled,{},{timeout:60000});
 await page.locator("#editRedo").click();await page.waitForFunction(()=>!document.querySelector("#editUndo").disabled,{},{timeout:60000});assert.match(await page.locator("#editNote").textContent(),/ปรับแล้ว/);
 await page.locator("#editField").selectOption("x");
 const originalX=Number(await page.locator("#editValue").inputValue());
 await page.locator("#graphicalEdit").check();
 await page.locator("#previewStage").scrollIntoViewIfNeeded();
 await page.locator("#rigHandle").waitFor({state:"visible"});
 // Verify the same handle survives initial ResizeObserver delivery and scrolling.
 assert.ok(await page.locator("#rigHandle").evaluate(async node=>{
  await new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve)));
  return node.isConnected&&node===document.querySelector("#rigHandle");
 }));
 await page.locator("#rigHandle").scrollIntoViewIfNeeded();
 const handle=await page.locator("#rigHandle").boundingBox();assert.ok(handle);
 await page.mouse.move(handle.x+handle.width/2,handle.y+handle.height/2);await page.mouse.down();await page.mouse.move(handle.x+handle.width/2+4,handle.y+handle.height/2,{steps:3});await page.mouse.up();
 await page.waitForFunction(()=>/ปรับแล้ว|ไม่บันทึกการแก้ไข/.test(document.querySelector("#editNote").textContent)&&!document.querySelector("#graphicalEdit").disabled,{},{timeout:60000});assert.match(await page.locator("#editNote").textContent(),/ปรับแล้ว/);
 const movedX=Number(await page.locator("#editValue").inputValue());assert.ok(movedX>originalX+0.01,"Dragging must change model X, not only status text");
 await page.locator("#editUndo").click();await page.waitForFunction(x=>Math.abs(Number(document.querySelector("#editValue").value)-x)<1e-6,originalX,{timeout:60000});
 await page.locator("#editRedo").click();await page.waitForFunction(x=>Math.abs(Number(document.querySelector("#editValue").value)-x)<1e-6,movedX,{timeout:60000});
 await page.locator("#graphicalEdit").uncheck();await page.locator("#editReview").click();await page.waitForFunction(()=>/ท่าที่ตรวจ/.test(document.querySelector("#editNote").textContent),{},{timeout:60000});
 const bytes=await page.evaluate(()=>{
  const total=window.sbrIkiExportBegin();if(!total)throw Error("No native export");
  const chunks=[];for(let offset=0;offset<total;offset+=24576)chunks.push(window.sbrIkiExportChunk(offset,Math.min(24576,total-offset)));
  window.sbrIkiExportEnd();return {total,chunks};
 });
 saved=Buffer.concat(bytes.chunks.map(x=>Buffer.from(x,"base64")));assert.equal(saved.length,bytes.total);
 const model=JSON.parse(saved);assert.ok(model.parts.length>=4);assert.equal(model.textures.length,1);assert.ok(model.parts.every(p=>!p.texture||p.texture.index===0));assert.equal(model.parts.find(p=>p.id==="face").transform.opacity,.95);assert.ok(Math.abs(model.parts.find(p=>p.id==="face").transform.x-movedX)<1e-6);
 // Edit an existing authored 2D grid stop, preserving mesh/UV topology.
 const grid=model.deformers.find(d=>d.kind==="warp"&&d.warp2d);assert.ok(grid,"generated model needs a 2D grid");
 const target="key:"+JSON.stringify({kind:"grid",id:grid.id,axis:-1});
 await page.locator("#editTarget").selectOption(target);await page.locator("#keyFrame").selectOption("0");await page.locator("#keyPoint").selectOption("0");await page.locator("#editField").selectOption("dx");
 const oldOffset=Number(await page.locator("#editValue").inputValue()),newOffset=oldOffset+.001;
 await page.locator("#editValue").fill(String(newOffset));await page.locator("#editApply").click();
 await page.waitForFunction(()=>/ปรับแล้ว|ไม่บันทึกการแก้ไข/.test(document.querySelector("#editNote").textContent)&&!document.querySelector("#editApply").disabled,{},{timeout:60000});
 assert.match(await page.locator("#editNote").textContent(),/ปรับแล้ว/);
 const keyExport=async()=>JSON.parse(Buffer.concat((await page.evaluate(()=>{const n=window.sbrIkiExportBegin(),a=[];for(let i=0;i<n;i+=24576)a.push(window.sbrIkiExportChunk(i,Math.min(n-i,24576)));window.sbrIkiExportEnd();return a;})).map(x=>Buffer.from(x,"base64"))).toString("utf8"));
 const edited=await keyExport(),editedGrid=edited.deformers.find(d=>d.id===grid.id);
 assert.ok(Math.abs(editedGrid.warp2d.keyforms2d[0].offsets[0]-newOffset)<1e-8);assert.deepEqual(edited.parts,model.parts);assert.deepEqual(edited.textures,model.textures);assert.deepEqual(editedGrid.grid,grid.grid);
 await page.locator("#editUndo").click();await page.waitForFunction(x=>Math.abs(Number(document.querySelector("#editValue").value)-x)<1e-8,oldOffset,{timeout:60000});
 assert.deepEqual((await keyExport()).deformers.find(d=>d.id===grid.id).warp2d,grid.warp2d);
 await page.locator("#editRedo").click();await page.waitForFunction(x=>Math.abs(Number(document.querySelector("#editValue").value)-x)<1e-8,newOffset,{timeout:60000});
 // Separate synthetic chain fixture on the actual generated model. No claim
 // that the current auto-rigger creates a chain from a flat image.
 const chainModel=structuredClone(model),anchor=chainModel.deformers.find(d=>d.kind!=="warp");
 assert.ok(anchor);
 chainModel.parameters.push({id:"SBR_TestChain",min:-30,max:30,default:0});
 chainModel.physicsChains=[{id:"test-chain",anchorDeformer:anchor.id,gravity:{angle:-90,strength:2},segments:[{mass:1,stiffness:12,damping:3,output:{parameter:"SBR_TestChain",scale:1}}]}];
 await page.locator("#model").setInputFiles({name:"chain.iki",mimeType:"application/json",buffer:Buffer.from(JSON.stringify(chainModel))});
 await page.waitForFunction(()=>Array.from(document.querySelector("#editTarget").options).some(o=>o.value.startsWith("chain:")),{},{timeout:60000});
 await page.locator("#editTarget").selectOption('chain:["test-chain",0]');await page.locator("#editField").selectOption("damping");await page.locator("#editValue").fill("4");
 await page.locator("#editApply").click();await page.waitForFunction(()=>/ปรับแล้ว|ไม่บันทึกการแก้ไข/.test(document.querySelector("#editNote").textContent)&&!document.querySelector("#editApply").disabled,{},{timeout:60000});
 assert.match(await page.locator("#editNote").textContent(),/ปรับแล้ว/);
 const readExport=()=>page.evaluate(()=>{const n=window.sbrIkiExportBegin(),chunks=[];for(let offset=0;offset<n;offset+=24576)chunks.push(window.sbrIkiExportChunk(offset,Math.min(n-offset,24576)));window.sbrIkiExportEnd();return chunks;});
 const decode=chunks=>JSON.parse(Buffer.concat(chunks.map(x=>Buffer.from(x,"base64"))).toString("utf8"));
 assert.equal(decode(await readExport()).physicsChains[0].segments[0].damping,4);
 await page.locator("#editUndo").click();await page.waitForFunction(()=>Number(document.querySelector("#editValue").value)===3,{},{timeout:60000});
 assert.equal(decode(await readExport()).physicsChains[0].segments[0].damping,3);
 await page.locator("#editRedo").click();await page.waitForFunction(()=>Number(document.querySelector("#editValue").value)===4,{},{timeout:60000});
 saved=Buffer.from(JSON.stringify(decode(await readExport())));
 // Original synthetic two-piece pendant fixture, attached to the same
 // head matrix as the generated portrait. Exercises new authoring, not
 // just editing an unused chain definition.
 const authorModel=JSON.parse(saved);
 const head=authorModel.deformers.find(d=>d.kind!=="warp"&&d.bindings?.some(b=>b.parameter==="ParamAngleZ"&&b.channel==="rotate"));
 assert.ok(head,"fixture needs a rotating head anchor");
 for(const [id,y] of [["pendant_root",0],["pendant_tip",-28]])authorModel.parts.push({id,width:12,height:28,color:[.8,.6,.2,1],order:100,transform:{x:78,y},deformer:head.id});
 await page.locator("#model").setInputFiles({name:"pendant.iki",mimeType:"application/json",buffer:Buffer.from(JSON.stringify(authorModel))});
 await page.waitForFunction(()=>Array.from(document.querySelector("#editTarget").options).some(o=>o.value==="part:pendant_root"),{},{timeout:60000});
 await page.locator("#editTarget").selectOption("part:pendant_root");await page.locator("#chainSecond").selectOption("pendant_tip");await page.locator("#chainCreate").click();
 await page.waitForFunction(()=>/ปรับแล้ว|ไม่บันทึกการแก้ไข/.test(document.querySelector("#editNote").textContent)&&!document.querySelector("#editApply").disabled,{},{timeout:60000});
 assert.match(await page.locator("#editNote").textContent(),/ปรับแล้ว/);
 const authored=decode(await readExport()),newChain=authored.physicsChains.find(c=>c.id.startsWith("sbr_hang_"));
 assert.ok(newChain&&newChain.segments.length===2);
 const rootPart=authored.parts.find(p=>p.id==="pendant_root"),tipPart=authored.parts.find(p=>p.id==="pendant_tip");
 assert.equal(authored.deformers.find(d=>d.id===tipPart.deformer).parent,rootPart.deformer);
 assert.equal(authored.deformers.find(d=>d.id===rootPart.deformer).parent,head.id);
 await page.locator("#editUndo").click();await page.waitForFunction(()=>!Array.from(document.querySelector("#editTarget").options).some(o=>o.value.includes("sbr_hang_")),{},{timeout:60000});
 assert.equal(decode(await readExport()).parts.find(p=>p.id==="pendant_root").deformer,head.id);
 await page.locator("#editRedo").click();await page.waitForFunction(()=>Array.from(document.querySelector("#editTarget").options).some(o=>o.value.includes("sbr_hang_")),{},{timeout:60000});
 saved=Buffer.from(JSON.stringify(decode(await readExport())));
 // Exercise real runtime load + host pose and lifecycle interface.
 await page.goto(origin+"/runtime.html?view=1&physics=1");
 await page.waitForFunction(()=>["loaded","error","contextlost"].includes(window.sbrState),{},{timeout:30000});
 assert.equal(await page.evaluate(()=>window.sbrState),"loaded");
 await page.evaluate(()=>{window.setPose(20,-10,8,1,0,.8,.5,.4,-.4,.3,-.3);window.sbrSetView(120,0,0,"bust");});
 await page.waitForTimeout(250);
 assert.equal(await page.evaluate(()=>window.sbrState),"loaded");
 const motion=await page.evaluate(()=>window.sbrIkiMotionState());assert.ok(motion.current[0]>10&&motion.current[0]<=20);assert.ok(motion.current[5]>.7);assert.ok(motion.view.width>0&&motion.view.height>0);assert.equal(motion.framing,"sampled-posed-geometry");assert.ok(motion.samples>=8);
 const bounds=await page.evaluate(()=>window.sbrOverlayBounds());assert.ok(bounds.length===2&&bounds[0]>0&&bounds[1]>=.45&&bounds[1]<=1);
 await page.evaluate(()=>window.sbrSetTrackingHold(true));const held=await page.evaluate(()=>window.sbrIkiMotionState());await page.evaluate(()=>window.setPose(-30,0,0,0,0,0));await page.waitForTimeout(100);assert.deepEqual((await page.evaluate(()=>window.sbrIkiMotionState())).current,held.current);await page.evaluate(()=>{window.sbrSetTrackingHold(false);window.setPose(0,0,0,0,0,0);});
 const png=await page.locator("canvas").screenshot();assert.ok(png.length>1000,"Canvas screenshot is unexpectedly small");
 const count=await page.evaluate(()=>{window.sbrRenderCap=15;return {n:window.sbrFrames,t:performance.now()};});
 await page.waitForFunction(n=>window.sbrFrames>n,count.n,{timeout:10000});await page.waitForTimeout(400);
 const capped=await page.evaluate(()=>({n:window.sbrFrames,t:performance.now(),cap:window.sbrIkiMotionState().renderCap}));
 assert.equal(capped.cap,15);assert.ok(capped.n-count.n<=Math.ceil((capped.t-count.t)*15/1000)+2,"Actual draw calls must respect runtime cap");
 const pausedCount=await page.evaluate(()=>{window.sbrSetPaused(true);return window.sbrFrames;});
 await page.waitForTimeout(150);assert.equal(await page.evaluate(()=>window.sbrFrames),pausedCount);
 await page.evaluate(()=>{window.sbrRenderCap=60;window.sbrSetPaused(false);});
 await page.waitForFunction(n=>window.sbrFrames>n,pausedCount,{timeout:10000});
 assert.deepEqual(errors,[]);
 console.log("Synthetic aligned layers -> actual Iki auto-rig -> native export -> WebGL2 runtime/pose passed");
}finally{await browser?.close();await new Promise(r=>server.close(r));}
