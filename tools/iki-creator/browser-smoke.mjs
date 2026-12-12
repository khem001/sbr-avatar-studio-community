import {chromium} from "playwright";
import {createServer} from "node:http";
import {readFile} from "node:fs/promises";
import assert from "node:assert/strict";
import {resolve} from "node:path";
const dist=resolve("../iki-upstream/dist-android");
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
 await page.route("**/local-layers",route=>route.fulfill({contentType:"application/json",body:JSON.stringify(bundle)}));
 assert.equal(await page.evaluate(()=>window.sbrIkiImportNativePsd()),true);
 await page.waitForFunction(()=>{const n=window.sbrIkiExportBegin();window.sbrIkiExportEnd();return n>0;},{},{timeout:60000});
 const readExport=async()=>{
  await page.waitForFunction(()=>{const n=window.sbrIkiExportBegin();window.sbrIkiExportEnd();return n>0;},{},{timeout:60000});
  return page.evaluate(()=>{const n=window.sbrIkiExportBegin(),chunks=[];for(let i=0;i<n;i+=24576)chunks.push(window.sbrIkiExportChunk(i,Math.min(24576,n-i)));window.sbrIkiExportEnd();return chunks;});
 };
 const decode=chunks=>JSON.parse(Buffer.concat(chunks.map(c=>Buffer.from(c,"base64"))).toString("utf8"));
 const model=decode(await readExport());
 assert.ok(model.parts.some(p=>p.id==="face")&&model.textures.length===1);
 const initial=await page.evaluate(()=>window.sbrIkiLocalCommand({op:"inspect",offset:0}));
 assert.ok(initial.ok&&initial.ready);
 const edit=await page.evaluate(q=>window.sbrIkiLocalCommand(q),{op:"apply",session:initial.session,revision:initial.revision,edit:{type:"part.transform",id:"face",field:"opacity",value:.95}});
 assert.ok(edit.ok,JSON.stringify(edit));
 assert.equal(decode(await readExport()).parts.find(p=>p.id==="face").transform.opacity,.95);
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
