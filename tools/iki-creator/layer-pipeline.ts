import {createLayerSetMeasurer,parseLayerRoles,partIdsOfRole,packAtlas,uvRectFor,ATLAS_PADDING,type LayerSetMeasurement} from "@ikijs/editor";
import {bitmapRgba} from "./upstream/auto-rig-image";
import {atlasPlan,atlasBudget} from "./atlas-plan.mjs";
import {LIMITS} from "./limits.mjs";
const options:ImageBitmapOptions={premultiplyAlpha:"none",imageOrientation:"none"};
export async function measureFiles(files:File[],w:number,h:number,status:(s:string)=>void):Promise<LayerSetMeasurement>{
 const roles=parseLayerRoles(files.map(f=>f.name)),byName=new Map(roles.map(r=>[r.fileName,r.role]));
 const measurer=createLayerSetMeasurer({width:w,height:h});
 for(const file of files){
  status("วัด Layer: "+file.name);
  const bitmap=await createImageBitmap(file,options);
  try{
   if(bitmap.width!==w||bitmap.height!==h)throw Error("Decoded canvas dimensions changed: "+file.name);
   if(!measurer.add({fileName:file.name,role:byName.get(file.name)!,rgba:bitmapRgba(bitmap)}))throw Error("Empty layer: "+file.name);
  }finally{bitmap.close();}
 }
 return measurer.finish();
}
export async function createSharedAtlas(files:File[],measurement:LayerSetMeasurement,status:(s:string)=>void){
 const {sources,owners}=atlasPlan(measurement.layers,partIdsOfRole),layout=packAtlas(sources,ATLAS_PADDING,LIMITS.atlas);
 const pixels=atlasBudget(layout,LIMITS.atlas,LIMITS.pixels),byRole=new Map(measurement.layers.map(l=>[l.role,l])),byFile=new Map(files.map(f=>[f.name,f]));
 const canvas=document.createElement("canvas");canvas.width=layout.pageWidth;canvas.height=layout.pageHeight;
 try{
  const ctx=canvas.getContext("2d");if(!ctx)throw Error("Atlas canvas unavailable");
  const uvByRole=new Map();
  for(const p of layout.placements){
   const l=byRole.get(p.id)!,file=byFile.get(l.fileName)!;
   status("จัด Texture: "+l.role);
   // Decode only the cropped region; the browser may internally decode the full PNG.
   // The application never retains all full-size or cropped bitmaps concurrently.
   const bitmap=await createImageBitmap(file,l.bbox.x,l.bbox.y,l.bbox.w,l.bbox.h,options);
   try{
    const {x,y,width:w,height:h}=p,pad=layout.padding;
    if(bitmap.width!==w||bitmap.height!==h)throw Error("Crop dimensions changed");
    ctx.drawImage(bitmap,x,y,w,h);
    if(pad>0){ctx.drawImage(bitmap,w-1,0,1,h,x+w,y,pad,h);ctx.drawImage(bitmap,0,h-1,w,1,x,y+h,w,pad);ctx.drawImage(bitmap,w-1,h-1,1,1,x+w,y+h,pad,pad);}
    uvByRole.set(p.id,uvRectFor(p,{width:layout.pageWidth,height:layout.pageHeight}));
   }finally{bitmap.close();}
  }
  const source=canvas.toDataURL("image/png");
  if(!source.startsWith("data:image/png;base64,")||source.length>LIMITS.model)throw Error("Atlas PNG exceeds model budget");
  return {textures:[{source}],partTextureAssignments:[...owners].map(([partId,role])=>({partId,uv:uvByRole.get(role)!})),stats:{sources:sources.length,parts:owners.size,pixels,width:layout.pageWidth,height:layout.pageHeight}};
 }finally{canvas.width=canvas.height=0;}
}
