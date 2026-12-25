import { LIMITS, checkSelection, pngSize, checkPixels, inputBudget, decodeLayerBase64 } from "./sbr-limits.mjs";
/** Frames belong to the exact File instance produced by a validated /2 bundle. */
export type LayerFrame=Readonly<{x:number;y:number;width:number;height:number;canvasWidth:number;canvasHeight:number}>;
const frames=new WeakMap<File,LayerFrame>();
// Native bundle File bytes are immutable. Retain only verified IHDR dimensions,
// never a decoded bitmap or a previous selection/device admission result.
const nativeHeaders=new WeakMap<File,readonly [number,number]>();
export function layerFrame(file:File):LayerFrame|undefined {return frames.get(file);}
export async function preflightNativePng(files: File[]) {
  checkSelection(files);
  const high=new URLSearchParams(location.search).get("ramTier")==="high";
  const budget=inputBudget(high);
  let pixels=0, virtualPixels=0, canvasWidth=0, canvasHeight=0;
  const cropped=frames.has(files[0]);
  for (const f of files) {
    const [w,h]=nativeHeaders.get(f)??pngSize(await f.slice(0,33).arrayBuffer());
    pixels=checkPixels(pixels,w,h,budget);
    const frame=frames.get(f);
    if(!!frame!==cropped)throw Error("Mixed framed and aligned input");
    if(frame&&(frame.width!==w||frame.height!==h||frame.canvasWidth>budget.side||frame.canvasHeight>budget.side))
      throw Error("Layer frame dimensions differ");
    const cw=frame?.canvasWidth??w,ch=frame?.canvasHeight??h;
    if(canvasWidth&&(cw!==canvasWidth||ch!==canvasHeight))throw Error("Layer canvas dimensions differ");
    canvasWidth=cw;canvasHeight=ch;
    // Measurement uses one virtual full-canvas RGBA at a time. Bound its
    // cumulative scan work separately from real decoded pixels and GPU pages.
    virtualPixels+=cw*ch;
    if(cropped&&virtualPixels>(high?256_000_000:64_000_000))throw Error("Layer measurement work budget exceeded");
  }
  return {width:canvasWidth,height:canvasHeight};
}
function exactKeys(value:unknown,keys:string):boolean {
  return !!value&&typeof value==="object"&&!Array.isArray(value)&&Object.keys(value).sort().join(",")===keys;
}
function positiveInt(value:unknown):value is number {
  return typeof value==="number"&&Number.isSafeInteger(value)&&value>0;
}
export async function readLayerBundle(response: Response): Promise<{files:File[];raw:string;warnings:string[]}> {
  const cap=44*1024*1024;
  if (!response.ok || !response.body) throw Error("Local layer bundle unavailable");
  const reader=response.body.getReader();
  const decoder=new TextDecoder("utf-8",{fatal:true});
  let raw="", total=0;
  try {
    while (true) {
      const {value,done}=await reader.read();
      if (done) break;
      total+=value.byteLength;
      if (total>cap) throw Error("Layer bundle exceeds budget");
      raw+=decoder.decode(value,{stream:true});
    }
    raw+=decoder.decode();
  } finally { await reader.cancel().catch(()=>{}); reader.releaseLock(); }
  const bundle=JSON.parse(raw);
  const cropped=bundle?.format==="sbrlayers/2";
  if ((!cropped&&bundle?.format!=="sbrlayers/1") || !Array.isArray(bundle.layers) ||
      !bundle.layers.length || bundle.layers.length>LIMITS.layers) throw Error("Invalid layer bundle");
  if(cropped&&(!exactKeys(bundle,"canvas,format,layers,warnings")||
    !exactKeys(bundle.canvas,"height,width")||
    !positiveInt(bundle.canvas.width)||!positiveInt(bundle.canvas.height)||
    bundle.canvas.width>LIMITS.side||bundle.canvas.height>LIMITS.side))
    throw Error("Invalid layer bundle canvas");
  let encoded=0;
  const names=new Set<string>(), files:File[]=[];
  for (const l of bundle.layers) {
    if (typeof l?.name!=="string" || !/^[A-Za-z0-9_]+[.]png$/.test(l.name) ||
        names.has(cropped?l.name.toLowerCase():l.name) || typeof l.png!=="string" || l.png.length>LIMITS.file*1.4 ||
        (encoded+=l.png.length)>cap) throw Error("Invalid layer payload");
    const bytes=decodeLayerBase64(l.png);
    const [width,height]=pngSize(bytes.subarray(0,33));
    const file=new File([bytes],l.name,{type:"image/png"});
    nativeHeaders.set(file,[width,height]);
    if(cropped){
      if(!exactKeys(l,"height,name,png,width,x,y")||l.name.length>84||
        !Number.isSafeInteger(l.x)||l.x<0||!Number.isSafeInteger(l.y)||l.y<0||
        !positiveInt(l.width)||!positiveInt(l.height)||
        l.x>bundle.canvas.width-l.width||l.y>bundle.canvas.height-l.height)
        throw Error("Invalid layer frame: "+l.name);
      frames.set(file,Object.freeze({x:l.x,y:l.y,width:l.width,height:l.height,
        canvasWidth:bundle.canvas.width,canvasHeight:bundle.canvas.height}));
    }
    names.add(cropped?l.name.toLowerCase():l.name);
    files.push(file);
  }
  await preflightNativePng(files);
  const warnings=Array.isArray(bundle.warnings)?bundle.warnings.filter((w:unknown):w is string=>typeof w==="string").slice(0,40).map((w:string)=>w.slice(0,240)):[];
  return {files,raw,warnings};
}
export async function readNativeLayers(response: Response): Promise<File[]> {return (await readLayerBundle(response)).files;}
