import { LIMITS, checkSelection, pngSize, checkPixels, inputBudget } from "./sbr-limits.mjs";
export async function preflightNativePng(files: File[]) {
  checkSelection(files);
  let pixels=0, dims="";
  for (const f of files) {
    const [w,h]=pngSize(await f.slice(0,33).arrayBuffer());
    pixels=checkPixels(pixels,w,h,inputBudget(new URLSearchParams(location.search).get("ramTier")==="high"));
    const key=w+"x"+h;
    if (dims && key!==dims) throw Error("Layer canvas dimensions differ");
    dims=key;
  }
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
  if (bundle?.format!=="sbrlayers/1" || !Array.isArray(bundle.layers) ||
      !bundle.layers.length || bundle.layers.length>LIMITS.layers) throw Error("Invalid layer bundle");
  let encoded=0;
  const names=new Set<string>(), files:File[]=[];
  for (const l of bundle.layers) {
    if (typeof l?.name!=="string" || !/^[A-Za-z0-9_]+[.]png$/.test(l.name) ||
        names.has(l.name) || typeof l.png!=="string" || l.png.length>LIMITS.file*1.4 ||
        (encoded+=l.png.length)>cap) throw Error("Invalid layer payload");
    names.add(l.name);
    files.push(new File([Uint8Array.from(atob(l.png),c=>c.charCodeAt(0))],l.name,{type:"image/png"}));
  }
  await preflightNativePng(files);
  const warnings=Array.isArray(bundle.warnings)?bundle.warnings.filter((w:unknown):w is string=>typeof w==="string").slice(0,40).map((w:string)=>w.slice(0,240)):[];
  return {files,raw,warnings};
}
export async function readNativeLayers(response: Response): Promise<File[]> {return (await readLayerBundle(response)).files;}
