import test from "node:test";import assert from "node:assert/strict";import {LIMITS,RIG_AUTHOR_LIMITS,requireChainBudget,inputBudget,checkSelection,pngSize,checkPixels,decodeLayerBase64,utf8Length,readBoundedUtf8,validateModelEnvelope,splitTextureBudget,parseSplitDescriptor,requireGpuTextureSize,readSplitTexture} from "./limits.mjs";
test("preflight all authored physics chains before texture allocation",()=>{
 const model={parameters:Array(250).fill({}),deformers:Array(122).fill({}),physicsChains:[]};
 assert.doesNotThrow(()=>requireChainBudget(model,[3,3]));
 assert.throws(()=>requireChainBudget(model,[3,3,1]),/Chain budget/);
 assert.throws(()=>requireChainBudget({...model,parameters:[],deformers:[]},Array(9).fill(1)),/Chain budget/);
 assert.throws(()=>requireChainBudget({...model,parameters:[],deformers:[],physicsChains:[{segments:Array(23).fill({})}]},[2]),/Chain budget/);
 assert.throws(()=>requireChainBudget(model,[0]),/Chain budget/);
 assert.throws(()=>requireChainBudget(model,[4]),/Chain budget/);
 assert.equal(RIG_AUTHOR_LIMITS.deformers,128);
});
test("file size and extension limits",()=>{assert.doesNotThrow(()=>checkSelection([{name:"face.png",size:100}]));assert.throws(()=>checkSelection([]));assert.throws(()=>checkSelection([{name:"flat.jpg",size:100}]));assert.throws(()=>checkSelection([{name:"face.png",size:LIMITS.file+1}]));assert.throws(()=>checkSelection(Array(4).fill({name:"x.png",size:LIMITS.file})));});
test("reject huge PNG before decode",()=>{const a=new Uint8Array(33);a.set([137,80,78,71,13,10,26,10,0,0,0,13,73,72,68,82]);const d=new DataView(a.buffer);d.setUint32(16,1024);d.setUint32(20,1024);assert.deepEqual(pngSize(a),[1024,1024]);d.setUint32(16,99999);assert.throws(()=>pngSize(a));assert.throws(()=>pngSize(new Uint8Array(2)));});
test("decoded aggregate cap",()=>{assert.equal(checkPixels(0,1024,1024),1048576);assert.throws(()=>checkPixels(LIMITS.pixels,1,1));assert.throws(()=>checkPixels(0,0,1));});

test("high memory input profile does not raise GPU budget",()=>{
 assert.throws(()=>checkPixels(0,4096,4096));
 assert.equal(checkPixels(0,4096,4096,inputBudget(true)),16777216);
 assert.equal(checkPixels(15*4096*4096,2048,2048,inputBudget(true)),15*4096*4096+2048*2048);
 assert.throws(()=>checkPixels(250_000_000,4096,4096,inputBudget(true)));
 assert.equal(inputBudget(true).pixels,256_000_000);
 assert.equal(LIMITS.pixels,32_000_000);
});

test("256 named source layers fit without relaxing byte and pixel caps",()=>{const files=Array.from({length:256},(_,i)=>({name:"extra_head_"+i+".png",size:100}));assert.equal(LIMITS.layers,256);assert.equal(LIMITS.parts,320);assert.doesNotThrow(()=>checkSelection(files));assert.throws(()=>checkSelection([...files,{name:"overflow.png",size:100}]));assert.equal(checkPixels(255*256*256,256,256),256*256*256);});

test("bounded layer decoding preserves bytes across chunk boundaries",()=>{
 for(const n of [1,2,3,49151,49152,49153,150001]){
  const original=Uint8Array.from({length:n},(_,i)=>(i*17+3)&255);
  const raw=Buffer.from(original).toString("base64");
  assert.deepEqual(decodeLayerBase64(raw,n),original);
  assert.deepEqual(decodeLayerBase64(raw.replace(/=+$/,""),n),original);
  assert.throws(()=>decodeLayerBase64(raw,Math.max(0,n-1)));
 }
 assert.deepEqual(decodeLayerBase64(" YW\nJj\tZA== ",4),Uint8Array.of(97,98,99,100));
 for(const bad of ["A","AA=A","YQ==YQ==","AA===","@@@@",""])assert.throws(()=>decodeLayerBase64(bad));
});
test("UTF-8 count without extra buffer matches TextEncoder",()=>{
 for(const s of ["","ASCII","ภาษาไทย","🎨","a\ud800b","\udc00","\ud800\ud800","é漢字",JSON.stringify({name:"ตัวละคร🎨"})])
  assert.equal(utf8Length(s),new TextEncoder().encode(s).length);
});
test("bounded model reader handles split multibyte and rejects overflow or malformed UTF-8",async()=>{
 const data=new TextEncoder().encode("โมเดล🎨");
 const response=(chunks)=>new Response(new ReadableStream({start(c){for(const b of chunks)c.enqueue(b);c.close();}}));
 assert.equal(await readBoundedUtf8(response([...data].map(b=>Uint8Array.of(b))),data.length),"โมเดล🎨");
 await assert.rejects(readBoundedUtf8(response([data]),data.length-1),/byte budget/);
 await assert.rejects(readBoundedUtf8(response([Uint8Array.of(0xff)])),/encoded data/);
 await assert.rejects(readBoundedUtf8(response([])),/Empty model/);
});
test("one editor/runtime envelope preserves texture and part caps",()=>{
 const header=new Uint8Array(24);header.set([137,80,78,71,13,10,26,10,0,0,0,13,73,72,68,82]);
 const d=new DataView(header.buffer);d.setUint32(16,4096);d.setUint32(20,4096);
 const texture={source:"data:image/png;base64,"+btoa(String.fromCharCode(...header))};
 const model={canvas:{width:4096,height:4096},parts:Array(320).fill({}),parameters:[],textures:[texture]};
 assert.deepEqual(validateModelEnvelope(model,true),[{width:4096,height:4096}]);
 assert.throws(()=>validateModelEnvelope({...model,parts:Array(321).fill({})},true));
 assert.throws(()=>validateModelEnvelope({...model,textures:[texture,texture]},true));
 assert.throws(()=>validateModelEnvelope({...model,textures:[]},true));
 assert.throws(()=>validateModelEnvelope({...model,textures:[{source:"https://example.invalid/image.png"}]},true));
});

test("split high resource profile admits more pages and pixels without weakening legacy limits",()=>{
 const make=(n,w,h)=>{const textures=Array.from({length:n},(_,i)=>({sha256:i.toString(16).padStart(64,"0"),bytes:100,width:w,height:h}));return {format:"sbr-texture-model/1",textures,model:{canvas:{width:4096,height:4096},parts:[{}],parameters:[],textures:textures.map(t=>({source:"sbr-texture:"+t.sha256}))}};};
 const parse=x=>x;
 assert.equal(splitTextureBudget(true).texturePages,16);assert.equal(splitTextureBudget(true).pixels,64_000_000);
 assert.throws(()=>parseSplitDescriptor(make(9,4,4),parse));
 assert.doesNotThrow(()=>parseSplitDescriptor(make(16,4,4),parse,true));
 assert.throws(()=>parseSplitDescriptor(make(17,4,4),parse,true));
 assert.throws(()=>parseSplitDescriptor(make(3,4096,4096),parse));
 assert.doesNotThrow(()=>parseSplitDescriptor(make(3,4096,4096),parse,true));
 assert.throws(()=>parseSplitDescriptor(make(4,4096,4096),parse,true));
 assert.equal(LIMITS.pixels,32_000_000);assert.equal(LIMITS.texturePages,8);
});


test("GPU preflight honors device capability without changing archive limits",()=>{
 const dims=[{width:4096,height:2048},{width:2048,height:1024}];
 assert.doesNotThrow(()=>requireGpuTextureSize(dims,4096));
 assert.doesNotThrow(()=>requireGpuTextureSize(dims,8192));
 assert.throws(()=>requireGpuTextureSize(dims,2048),/GPU limit/);
 assert.throws(()=>requireGpuTextureSize(dims,null),/capability/);
 assert.throws(()=>requireGpuTextureSize([{width:0,height:1}],4096));
 assert.equal(LIMITS.atlas,4096);
});
test("cancelled split texture session stops before fetch",async()=>{
 const controller=new AbortController();controller.abort();
 await assert.rejects(readSplitTexture({},()=>false,controller.signal),/session unavailable/);
 await assert.rejects(readSplitTexture({},()=>true),/session unavailable/);
});

test("split texture stream hashes exact bytes before retaining an immutable PNG",async()=>{
 const {createHash}=await import("node:crypto");
 const png=Uint8Array.from(Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aK2sAAAAASUVORK5CYII=","base64"));
 const e={sha256:createHash("sha256").update(png).digest("hex"),bytes:png.length,width:1,height:1};
 const originalFetch=globalThis.fetch;
 let calls=0;
 const response=(data,type="image/png",step=7)=>new Response(new ReadableStream({
  start(c){for(let i=0;i<data.length;i+=step)c.enqueue(data.slice(i,i+step));c.close();}
 }),{headers:{"Content-Type":type}});
 const serve=(data,type,step)=>{globalThis.fetch=async(url,opts)=>{
  calls++;assert.equal(url,"./local-texture/"+e.sha256+".png");assert.equal(opts.cache,"no-store");assert.equal(opts.redirect,"error");
  return response(data,type,step);
 };};
 try{
  for(const step of [1,7,32,33,34,png.length]){
   serve(png,"image/png",step);
   const blob=await readSplitTexture(e);
   assert.equal(blob.type,"image/png");assert.equal(blob.size,png.length);
   assert.deepEqual(new Uint8Array(await blob.arrayBuffer()),png);
  }
  const changed=png.slice();changed[40]^=1;
  serve(changed);await assert.rejects(readSplitTexture(e),/hash\/session/);
  serve(png.slice(0,-1));await assert.rejects(readSplitTexture(e),/length mismatch/);
  serve(Uint8Array.from([...png,0]));await assert.rejects(readSplitTexture(e),/size\/session/);
  serve(png);await assert.rejects(readSplitTexture({...e,width:2}),/dimensions mismatch/);
  serve(png,"text/plain");await assert.rejects(readSplitTexture(e),/unavailable/);
  const broken=png.slice();broken[0]=0;serve(broken);await assert.rejects(readSplitTexture(e),/Invalid PNG header/);
  serve(png);const before=calls;
  await assert.rejects(readSplitTexture({...e,bytes:68*1024*1024+1}),/budget or identity/);
  assert.equal(calls,before);
  let checks=0;
  serve(png,"image/png",1);
  await assert.rejects(readSplitTexture(e,()=>++checks>6),/session/);
  const controller=new AbortController();
  globalThis.fetch=async()=>new Response(new ReadableStream({pull(c){c.enqueue(png.slice(0,10));controller.abort();}}),{headers:{"Content-Type":"image/png"}});
  await assert.rejects(readSplitTexture(e,()=>false,controller.signal),/session/);
  serve(png);assert.equal((await readSplitTexture(e)).size,png.length);
 }finally{globalThis.fetch=originalFetch;}
});
