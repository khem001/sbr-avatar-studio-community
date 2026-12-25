export const LIMITS=Object.freeze({layers:256,parts:320,parameters:256,texturePages:8,side:4096,pixels:32_000_000,file:24*1024*1024,total:64*1024*1024,model:32*1024*1024,atlas:4096});
// Existing authoring envelope, shared by auto-rig and manual chain edits.
export const RIG_AUTHOR_LIMITS=Object.freeze({deformers:128,chains:8,chainOutputs:24,segments:3});
export function requireChainBudget(model,segments){
 const limits=RIG_AUTHOR_LIMITS;
 const count=segments.length, added=segments.reduce((n,s)=>n+s,0);
 const existing=model.physicsChains??[];
 const outputs=existing.reduce((n,c)=>n+c.segments.length,0);
 if(segments.some(s=>!Number.isSafeInteger(s)||s<1||s>limits.segments)||
    existing.length+count>limits.chains||outputs+added>limits.chainOutputs||
    model.parameters.length+added>LIMITS.parameters||
    (model.deformers?.length??0)+added>limits.deformers)throw Error("Chain budget exceeded");
}
// Storage maximum is independent of device admission and legacy interchange.
export const SPLIT_LIMITS=Object.freeze({texturePages:16,pixels:64_000_000});
export function splitTextureBudget(high=false){return high?SPLIT_LIMITS:LIMITS;}
// Input work is separate from the decoded GPU texture envelope.
export function inputBudget(high=false){return Object.freeze(high?{side:4096,pixels:256_000_000}:{side:2048,pixels:32_000_000});}
export function checkSelection(files){if(!files.length||files.length>LIMITS.layers)throw Error("Select 1–"+LIMITS.layers+" named PNG layers");let total=0;for(const f of files){if(!/\.png$/i.test(f.name)||f.size<=0||f.size>LIMITS.file)throw Error("Invalid PNG file: "+f.name);total+=f.size;}if(total>LIMITS.total)throw Error("Input size budget exceeded");}
export function pngSize(bytes){const a=new Uint8Array(bytes);const sig=[137,80,78,71,13,10,26,10];if(a.length<33||sig.some((v,i)=>a[i]!==v)||new DataView(a.buffer,a.byteOffset,a.byteLength).getUint32(8)!==13||String.fromCharCode(...a.subarray(12,16))!=="IHDR")throw Error("Invalid PNG header");const d=new DataView(a.buffer,a.byteOffset,a.byteLength),w=d.getUint32(16),h=d.getUint32(20);if(!w||!h||w>LIMITS.side||h>LIMITS.side)throw Error("PNG dimensions exceed budget");return [w,h];}
export function checkPixels(total,w,h,budget=inputBudget()){if(!Number.isSafeInteger(total)||!Number.isSafeInteger(w)||!Number.isSafeInteger(h)||total<0||w<1||h<1||w>budget.side||h>budget.side||total+w*h>budget.pixels)throw Error("Decoded pixel budget exceeded");return total+w*h;}

/** Decode one source payload with bounded transient binary strings.
 * Preserve atob's ASCII whitespace and unpadded-tail behavior. Never decode
 * padding in the middle of a payload as if it were a separate layer. */
export function decodeLayerBase64(encoded,maxBytes=LIMITS.file){
 if(typeof encoded!=="string"||!Number.isSafeInteger(maxBytes)||maxBytes<1||encoded.length>Math.ceil(maxBytes/3)*4+4096)throw Error("Invalid layer payload");
 const raw=/[\t\n\f\r ]/.test(encoded)?encoded.replace(/[\t\n\f\r ]/g,""):encoded;
 const pad=raw.endsWith("==")?2:raw.endsWith("=")?1:0;
 const body=raw.length-pad;
 const size=Math.floor(body*3/4);
 if(!size||size>maxBytes||body%4===1||raw.indexOf("=")>=0&&raw.indexOf("=")!==body||pad&&raw.length%4!==0)throw Error("Invalid layer payload");
 const bytes=new Uint8Array(size);
 let written=0;
 for(let start=0;start<raw.length;start+=65536){
  const chunk=atob(raw.slice(start,start+65536));
  if(written+chunk.length>size)throw Error("Invalid layer payload");
  for(let i=0;i<chunk.length;i++)bytes[written++]=chunk.charCodeAt(i);
 }
 if(written!==size)throw Error("Invalid layer payload");
 return bytes;
}

/** Count UTF-8 bytes without allocating a second model-sized byte array.
 * Match TextEncoder's replacement of unpaired UTF-16 surrogate code units. */
export function utf8Length(raw){
 let bytes=0;
 for(let i=0;i<raw.length;i++){
  const c=raw.charCodeAt(i);
  if(c<128)bytes++;
  else if(c<2048)bytes+=2;
  else if(c>=0xd800&&c<=0xdbff&&i+1<raw.length&&raw.charCodeAt(i+1)>=0xdc00&&raw.charCodeAt(i+1)<=0xdfff){bytes+=4;i++;}
  else bytes+=3;
 }
 return bytes;
}
/** Reject before accumulating more than the declared byte budget. */
export async function readBoundedUtf8(response,cap=LIMITS.model){
 if(!response.ok||!response.body)throw Error("Local model unavailable");
 const reader=response.body.getReader(),decoder=new TextDecoder("utf-8",{fatal:true});
 let raw="",bytes=0;
 try{
  while(true){const {done,value}=await reader.read();if(done)break;
   bytes+=value.byteLength;if(bytes>cap)throw Error("Model exceeds byte budget");
   raw+=decoder.decode(value,{stream:true});
  }
  raw+=decoder.decode();if(!bytes)throw Error("Empty model");
  return raw;
 }finally{await reader.cancel().catch(()=>{});reader.releaseLock();}
}
/** Shared policy after upstream format validation. No image decoding here. */
export function validateGeometryEnvelope(model,native=false,budget=LIMITS){
 const textures=model.textures??[];
 if(model.canvas.width>LIMITS.side||model.canvas.height>LIMITS.side||
    model.parameters.length>LIMITS.parameters||!model.parts.length||
    model.parts.length>LIMITS.parts||textures.length>budget.texturePages||
    (native&&!textures.length))throw Error("Model complexity exceeds SBR limits");
}
export function validateModelEnvelope(model,native=false){
 validateGeometryEnvelope(model,native);
 const textures=model.textures??[];
 let pixels=0;const dimensions=[];
 const prefix="data:image/png;base64,";
 for(const texture of textures){
  const src=texture.source;
  if(!src.startsWith(prefix)||src.length>LIMITS.model)throw Error("Only embedded PNG textures are supported");
  const a=Uint8Array.from(atob(src.slice(prefix.length,prefix.length+32)),c=>c.charCodeAt(0));
  const d=new DataView(a.buffer);
  if(a.length<24||d.getUint32(0)!==0x89504e47||d.getUint32(4)!==0x0d0a1a0a||d.getUint32(8)!==13||d.getUint32(12)!==0x49484452)throw Error("Invalid PNG header");
  const width=d.getUint32(16),height=d.getUint32(20);
  if(!width||!height||width>LIMITS.atlas||height>LIMITS.atlas||(pixels+=width*height)>LIMITS.pixels)throw Error("Embedded PNG pixel budget exceeded");
  dimensions.push({width,height});
 }
 return dimensions;
}

/** Actual runtime GL ceiling, checked before decoding any texture. Archive caps stay independent. */
export function requireGpuTextureSize(dimensions,maxTextureSize){
 if(!Number.isSafeInteger(maxTextureSize)||maxTextureSize<1)throw Error("GPU texture capability unavailable");
 for(const {width,height} of dimensions){
  if(!Number.isSafeInteger(width)||!Number.isSafeInteger(height)||width<1||height<1||width>maxTextureSize||height>maxTextureSize)throw Error("Texture exceeds device GPU limit");
 }
}

/** Shared split descriptor and verified local PNG retrieval. */
export function parseSplitDescriptor(parsed,parseModel,high=false){
 const budget=splitTextureBudget(high);
 if(parsed?.format!=="sbr-texture-model/1"||Object.keys(parsed).sort().join(",")!=="format,model,textures"||!Array.isArray(parsed.textures))throw Error("Split descriptor envelope");
 const model=parseModel(parsed.model);validateGeometryEnvelope(model,true,budget);
 const entries=parsed.textures;
 if(entries.length!==model.textures?.length)throw Error("Split texture count");
 let pixels=0,bytes=0;const seen=new Set();
 for(const [index,e] of entries.entries()){
  if(!e||Object.keys(e).sort().join(",")!=="bytes,height,sha256,width"||typeof e.sha256!=="string"||!(/^[a-f0-9]{64}$/).test(e.sha256)||
    !Number.isSafeInteger(e.bytes)||e.bytes<45||e.bytes>68*1024*1024||
    !Number.isSafeInteger(e.width)||!Number.isSafeInteger(e.height)||e.width<1||e.height<1||e.width>LIMITS.atlas||e.height>LIMITS.atlas||
    seen.has(e.sha256)||model.textures[index].source!=="sbr-texture:"+e.sha256||
    (pixels+=e.width*e.height)>budget.pixels||(bytes+=e.bytes)>256*1024*1024)throw Error("Split texture budget or identity");
  seen.add(e.sha256);
 }
 return {model,entries};
}
export async function readSplitTexture(e,stopped=()=>false,signal){
 if(stopped()||signal?.aborted)throw Error("Texture session unavailable");
 // The descriptor normally supplies these validated values. Bound the
 // allocation here as well, including standalone calls.
 if(!e||typeof e.sha256!=="string"||!(/^[a-f0-9]{64}$/).test(e.sha256)||
    !Number.isSafeInteger(e.bytes)||e.bytes<45||e.bytes>68*1024*1024||
    !Number.isSafeInteger(e.width)||!Number.isSafeInteger(e.height)||
    e.width<1||e.height<1||e.width>LIMITS.atlas||e.height>LIMITS.atlas)throw Error("Split texture budget or identity");
 const r=await fetch("./local-texture/"+e.sha256+".png",{cache:"no-store",redirect:"error",signal});
 if(!r.ok||!r.body||r.headers.get("Content-Type")?.split(";")[0]!=="image/png")throw Error("Local texture unavailable");
 const reader=r.body.getReader();let count=0,bytes;
 try{
  while(true){
   if(stopped()||signal?.aborted)throw Error("Texture size/session");
   const {done,value}=await reader.read();if(done)break;
   if(stopped()||signal?.aborted||value.byteLength>e.bytes-count)throw Error("Texture size/session");
   if(!value.byteLength)continue;
   // One bounded contiguous buffer, not a list of retained stream
   // chunks followed by a Blob-to-ArrayBuffer copy for hashing.
   bytes??=new Uint8Array(e.bytes);
   bytes.set(value,count);count+=value.byteLength;
   if(count>=33&&count-value.byteLength<33){
    const [width,height]=pngSize(bytes.subarray(0,33));
    if(width!==e.width||height!==e.height)throw Error("Texture dimensions mismatch");
   }
  }
 }finally{await reader.cancel().catch(()=>{});reader.releaseLock();}
 if(count!==e.bytes||!bytes)throw Error("Texture length mismatch");
 if(stopped()||signal?.aborted)throw Error("Texture hash/session");
 const digest=await crypto.subtle.digest("SHA-256",bytes);
 const hex=Array.from(new Uint8Array(digest),b=>b.toString(16).padStart(2,"0")).join("");
 if(hex!==e.sha256||stopped()||signal?.aborted)throw Error("Texture hash/session");
 // Only validated bytes become the immutable document-owned PNG.
 return new Blob([bytes],{type:"image/png"});
}
