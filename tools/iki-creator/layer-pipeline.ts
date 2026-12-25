import {detectAlphaBbox,createLayerSetMeasurer,parseLayerRoles,partIdsOfRole,packAtlas,uvRectFor,ATLAS_PADDING,EditorDocument,type LocalTextureAsset,type LayerSetMeasurement} from "@ikijs/editor";
import {bitmapRgba} from "./auto-rig-image";
import {layerFrame,type LayerFrame} from "./sbr-import-policy";
import {accessoryMesh,isFlexibleAccessory,namedChainRole,articulatedLimbRole,sourceAlphaFootprint,sourceAlphaOverlap,sourceSeamProfile,accessoryRootSamples,accessoryContact,accessoryContactAnchor,bodyContactRole} from "./rig-quality.mjs";
import type {IkiMesh} from "@ikijs/format";
import {atlasPlan,planPages} from "./atlas-plan.mjs";
import {LIMITS,pngSize,splitTextureBudget} from "./limits.mjs";
const options:ImageBitmapOptions={premultiplyAlpha:"none",imageOrientation:"none"};
type ExtraLayer={role:string;fileName:string;bbox:{x:number;y:number;w:number;h:number};cropW:number;cropH:number;mesh?:IkiMesh;contact?:{role:string;root:number;anchor?:{x:number;y:number;minX:number;maxX:number}}};
export type SbrLayerMeasurement=LayerSetMeasurement&{extras:ExtraLayer[];alphaAlignmentError?:string;seams:Map<string,ReturnType<typeof sourceSeamProfile>>};
/** Reuse the existing full-canvas measurement buffer. Frames have
 * already passed the source bundle dimension checks. Only the preceding
 * crop can contain old pixels; every other byte is still zero.
 * Consumers must finish reading the returned buffer before the next call.
 */
export function alignFramedRgba(buffer:Uint8ClampedArray,previous:LayerFrame|undefined,frame:LayerFrame,rgba:Uint8ClampedArray){
 const stride=frame.canvasWidth*4;
 if(previous)for(let y=0;y<previous.height;y++){
  const start=(previous.y+y)*stride+previous.x*4;
  buffer.fill(0,start,start+previous.width*4);
 }
 const width=frame.width*4;
 for(let y=0;y<frame.height;y++)
  buffer.set(rgba.subarray(y*width,(y+1)*width),(frame.y+y)*stride+frame.x*4);
 return buffer;
}
export async function measureFiles(files:File[],w:number,h:number,status:(s:string)=>void,stage:(phase:"IKI_LAYER_ROLES"|"IKI_LAYER_MEASURE")=>void=()=>{}):Promise<SbrLayerMeasurement>{
 stage("IKI_LAYER_ROLES");
 const roles=parseLayerRoles(files.map(f=>f.name)),byName=new Map(roles.map(r=>[r.fileName,r.role]));
 stage("IKI_LAYER_MEASURE");
 const measurer=createLayerSetMeasurer({width:w,height:h});
 const extras:ExtraLayer[]=[];
 const seams=new Map<string,ReturnType<typeof sourceSeamProfile>>();
 // Keep only bit-packed masks for explicit clipped roles. At most one bit
 // per admitted source pixel; decoded RGBA remains sequential.
 const alpha=new Map<string,ReturnType<typeof sourceAlphaFootprint>>();
 const pairs:[string,string][]=[];
 for(const side of ["L","R"])for(const name of ["iris","pupil","highlight"])pairs.push([name+"_"+side,"eye_"+side]);
 pairs.push(["mouth_tongue","mouth_inner"],["mouth_teeth","mouth_inner"]);
 const needed=new Set(pairs.flat());
 const contactRoles=["hair_front","hair_back","face"];
 const needHeadContacts=roles.some(r=>isFlexibleAccessory(r.role)&&!r.role.startsWith("extra_body_"));
 const needBodyContacts=roles.some(r=>bodyContactRole(r.role));
 const contactAlpha=new Map<string,ReturnType<typeof sourceAlphaFootprint>>();
 const samples=new Map<string,number[][]>();
 // The measurer and seam/alpha helpers retain derived values, not RGBA.
 // Reuse one aligned work buffer rather than allocating one per cropped layer.
 let aligned:Uint8ClampedArray|undefined,previousFrame:LayerFrame|undefined;
 for(const file of files){
  status("วัด Layer: "+file.name);
  const frame=layerFrame(file);
  const bitmap=await createImageBitmap(file,options);
  let rgba:Uint8ClampedArray;
  try{
   if(bitmap.width!==(frame?.width??w)||bitmap.height!==(frame?.height??h)||
      (frame&&(frame.canvasWidth!==w||frame.canvasHeight!==h)))
     throw Error("Decoded canvas dimensions changed: "+file.name);
   rgba=bitmapRgba(bitmap);
  }finally{bitmap.close();}
  // The pixel reader has copied RGBA. No decoded bitmap remains live
  // during subsequent CPU measurement of masks, seams or accessory meshes.
  const role=byName.get(file.name)!;
  if(frame){
   aligned??=new Uint8ClampedArray(w*h*4);
   rgba=alignFramedRgba(aligned,previousFrame,frame,rgba);
   previousFrame=frame;
  }
   if(needed.has(role))alpha.set(role,sourceAlphaFootprint(rgba,w,h));
   if((needHeadContacts&&contactRoles.includes(role))||(needBodyContacts&&role==="body"))contactAlpha.set(role,sourceAlphaFootprint(rgba,w,h,128));
   if(articulatedLimbRole(role)||/^arm_[LR]$/.test(role)){
    const bbox=detectAlphaBbox(rgba,w,h);if(!bbox)throw Error("Empty layer: "+file.name);
    seams.set(role,sourceSeamProfile(rgba,w,h,bbox));
   }
   if(role.startsWith("extra_")){
    const bbox=detectAlphaBbox(rgba,w,h);if(!bbox)throw Error("Empty layer: "+file.name);
    if((needHeadContacts&&isFlexibleAccessory(role)&&!role.startsWith("extra_body_"))||(needBodyContacts&&bodyContactRole(role)))samples.set(role,accessoryRootSamples(rgba,w,h,bbox,role));
    extras.push({role,fileName:file.name,bbox,cropW:bbox.w,cropH:bbox.h,...((isFlexibleAccessory(role)||namedChainRole(role)||articulatedLimbRole(role))?{mesh:accessoryMesh(rgba,w,h,bbox,isFlexibleAccessory(role)&&!namedChainRole(role)&&!articulatedLimbRole(role))}:{})});
   }else if(!measurer.add({fileName:file.name,role,rgba}))throw Error("Empty layer: "+file.name);
 }
 // The aligned scratch is no longer needed after the last layer.
 aligned=undefined;previousFrame=undefined;
 const measured=measurer.finish();
 // Measure alpha now while the source pixels are available, but let the
 // existing semantic/placement checks report their more specific errors first.
 let alphaAlignmentError:string|undefined;
 for(const [part,mask] of pairs){
  const a=alpha.get(part),b=alpha.get(mask);
  if(!a)continue;
  if(!b){alphaAlignmentError="Source alignment: "+part+" requires "+mask;break;}
  const overlap=sourceAlphaOverlap(a,b);
  if(overlap.pixels===0){alphaAlignmentError="Source alignment: "+part+" does not overlap "+mask+" (no shared alpha pixels)";break;}
 }
 alpha.clear();
 for(const extra of extras){
  const bands=samples.get(extra.role);if(!bands)continue;
  const candidates=bodyContactRole(extra.role)?["body"]:(extra.role.startsWith("extra_ear_")||/^extra_head_(?:animal|fox|cat|wolf|rabbit)_ear_[LR]$/.test(extra.role))?["face"]:contactRoles;
  const parents=candidates.flatMap(role=>{const mask=contactAlpha.get(role);return mask?[[role,mask] as [string,typeof mask]]:[];});
  const contact=accessoryContact(bands,parents,bodyContactRole(extra.role)?6:4);
  if(contact){
   const anchor=bodyContactRole(extra.role)?undefined:accessoryContactAnchor(bands,contactAlpha.get(contact.role),extra.bbox,contact.root);
   extra.contact={...contact,...(anchor?{anchor}:{})};
  }
 }
 contactAlpha.clear();samples.clear();
 return {...measured,extras,alphaAlignmentError,seams};
}
export async function createSharedAtlas(files:File[],measurement:SbrLayerMeasurement,status:(s:string)=>void,blobBacked=false){
 const layers=[...measurement.layers,...measurement.extras];
 const {sources,owners}=atlasPlan(layers,(role:string)=>role.startsWith("extra_")?[role]:partIdsOfRole(role));
 const budget=splitTextureBudget(blobBacked&&new URLSearchParams(location.search).get("ramTier")==="high");
 // Use the existing shelf packer with exact pixel-area minimization. No crop
 // changes, no source resizing and no extra page/canvas trial allocations.
 const {pages,pixels}=planPages(sources,(rows,pad,side)=>packAtlas(rows,pad,side,true),ATLAS_PADDING,LIMITS.atlas,budget.pixels,budget.texturePages);
 const byRole=new Map(layers.map(l=>[l.role,l])),byFile=new Map(files.map(f=>[f.name,f]));
 const output:{textures:{source:string}[];partTextureAssignments:{partId:string;uv:ReturnType<typeof uvRectFor>}[]}[]=[];
 const assets:LocalTextureAsset[]=[];
 let encoded=0,compressed=0;
 for(const [pageIndex,layout] of pages.entries()){
  const canvas=document.createElement("canvas");canvas.width=layout.pageWidth;canvas.height=layout.pageHeight;
  try{
   const ctx=canvas.getContext("2d");if(!ctx)throw Error("Atlas canvas unavailable");
   const uvByRole=new Map<string,ReturnType<typeof uvRectFor>>();
   for(const p of layout.placements){
    const l=byRole.get(p.id)!,file=byFile.get(l.fileName)!;
    status("จัด Texture "+(pageIndex+1)+"/"+pages.length+": "+l.role);
    const frame=layerFrame(file);
    const x=l.bbox.x-(frame?.x??0),y=l.bbox.y-(frame?.y??0);
    // The shared alpha bbox includes one transparent pixel for AA.
    // createImageBitmap fills out-of-source pixels with transparent black.
    if(frame&&(x< -1||y< -1||x+l.bbox.w>frame.width+1||y+l.bbox.h>frame.height+1||
        x>=frame.width||y>=frame.height||x+l.bbox.w<=0||y+l.bbox.h<=0))
      throw Error("Atlas crop outside source frame");
    const bitmap=await createImageBitmap(file,x,y,l.bbox.w,l.bbox.h,options);
    try{
     const {x,y,width:w,height:h}=p,pad=layout.padding;
     if(bitmap.width!==w||bitmap.height!==h)throw Error("Crop dimensions changed");
     ctx.drawImage(bitmap,x,y,w,h);
     if(pad>0){ctx.drawImage(bitmap,w-1,0,1,h,x+w,y,pad,h);ctx.drawImage(bitmap,0,h-1,w,1,x,y+h,w,pad);ctx.drawImage(bitmap,w-1,h-1,1,1,x+w,y+h,pad,pad);}
     uvByRole.set(p.id,uvRectFor(p,{width:layout.pageWidth,height:layout.pageHeight}));
    }finally{bitmap.close();}
   }
   let source:string;
   if(blobBacked){
    // Encode exactly once per page; never expand the complete atlas to Base64.
    const blob=await new Promise<Blob>((resolve,reject)=>canvas.toBlob(value=>value?resolve(value):reject(Error("Atlas PNG encode failed")),"image/png"));
    // Encoding is complete. Release the uncompressed backing store
    // before reading/hash-checking the compressed page; the Blob is immutable.
    canvas.width=canvas.height=0;
    if(blob.type!=="image/png"||blob.size<45||blob.size>68*1024*1024||(compressed+=blob.size)>256*1024*1024)throw Error("Atlas PNG exceeds archive budget");
    const [width,height]=pngSize(await blob.slice(0,33).arrayBuffer());
    if(width!==layout.pageWidth||height!==layout.pageHeight)throw Error("Atlas PNG dimensions changed");
    const sha256=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",await blob.arrayBuffer())),b=>b.toString(16).padStart(2,"0")).join("");
    source="sbr-texture:"+sha256;assets.push({sha256,width,height,blob});
   }else{
    // Desktop .iki interchange and the negotiated legacy Connect protocol.
    source=canvas.toDataURL("image/png");
    if(!source.startsWith("data:image/png;base64,")||(encoded+=source.length)>LIMITS.model)throw Error("Atlas PNG exceeds model budget");
   }
   output.push({textures:[{source}],partTextureAssignments:[...owners].filter(([,role])=>uvByRole.has(role)).map(([partId,role])=>({partId,uv:uvByRole.get(role)!}))});
  }finally{if(canvas.width||canvas.height)canvas.width=canvas.height=0;}
 }
 return {pages:output,assets,stats:{sources:sources.length,parts:owners.size,pixels,width:Math.max(...pages.map(p=>p.pageWidth)),height:Math.max(...pages.map(p=>p.pageHeight)),pages:pages.length}};
}
/** Only used on a newly generated document. Let upstream compute each page's UVs. */
export function applySharedAtlas(doc:EditorDocument,atlas:Awaited<ReturnType<typeof createSharedAtlas>>){
 for(const asset of atlas.assets)doc.retainLocalTexture(asset);
 if(atlas.pages.length===1){doc.applyAtlas(atlas.pages[0]);return;}
 const model=doc.getModel();
 if(model.parts.some(p=>p.texture))throw Error("Multi-page assembly requires a new untextured rig");
 const assigned=new Map<string,{texture:NonNullable<typeof model.parts[number]["texture"]>;mesh:typeof model.parts[number]["mesh"]}>();
 for(const [index,page] of atlas.pages.entries()){
  doc.applyAtlas(page);
  for(const row of page.partTextureAssignments){
   const part=doc.findPart(row.partId);
   if(!part.texture||assigned.has(part.id))throw Error("Atlas assignment conflict");
   assigned.set(part.id,{texture:{...part.texture,index},mesh:part.mesh});
  }
 }
 model.textures=atlas.pages.flatMap(p=>p.textures);
 for(const part of model.parts){
  const entry=assigned.get(part.id);
  if(entry){part.texture=entry.texture;if(entry.mesh)part.mesh=entry.mesh;}
 }
}
