import {detectAlphaBbox,createLayerSetMeasurer,parseLayerRoles,partIdsOfRole,packAtlas,uvRectFor,ATLAS_PADDING,EditorDocument,type LayerSetMeasurement} from "@ikijs/editor";
import {bitmapRgba} from "./auto-rig-image";
import {atlasPlan,planPages} from "./atlas-plan.mjs";
import {LIMITS} from "./limits.mjs";
const options:ImageBitmapOptions={premultiplyAlpha:"none",imageOrientation:"none"};
type ExtraLayer={role:string;fileName:string;bbox:{x:number;y:number;w:number;h:number};cropW:number;cropH:number};
export type SbrLayerMeasurement=LayerSetMeasurement&{extras:ExtraLayer[]};
export async function measureFiles(files:File[],w:number,h:number,status:(s:string)=>void):Promise<SbrLayerMeasurement>{
 const roles=parseLayerRoles(files.map(f=>f.name)),byName=new Map(roles.map(r=>[r.fileName,r.role]));
 const measurer=createLayerSetMeasurer({width:w,height:h});
 const extras:ExtraLayer[]=[];
 for(const file of files){
  status("วัด Layer: "+file.name);
  const bitmap=await createImageBitmap(file,options);
  try{
   if(bitmap.width!==w||bitmap.height!==h)throw Error("Decoded canvas dimensions changed: "+file.name);
   const role=byName.get(file.name)!,rgba=bitmapRgba(bitmap);
   if(role.startsWith("extra_")){
    const bbox=detectAlphaBbox(rgba,w,h);if(!bbox)throw Error("Empty layer: "+file.name);
    extras.push({role,fileName:file.name,bbox,cropW:bbox.w,cropH:bbox.h});
   }else if(!measurer.add({fileName:file.name,role,rgba}))throw Error("Empty layer: "+file.name);
  }finally{bitmap.close();}
 }
 return {...measurer.finish(),extras};
}
export async function createSharedAtlas(files:File[],measurement:SbrLayerMeasurement,status:(s:string)=>void){
 const layers=[...measurement.layers,...measurement.extras];
 const {sources,owners}=atlasPlan(layers,(role:string)=>role.startsWith("extra_")?[role]:partIdsOfRole(role));
 const {pages,pixels}=planPages(sources,packAtlas,ATLAS_PADDING,LIMITS.atlas,LIMITS.pixels);
 const byRole=new Map(layers.map(l=>[l.role,l])),byFile=new Map(files.map(f=>[f.name,f]));
 const output:{textures:{source:string}[];partTextureAssignments:{partId:string;uv:ReturnType<typeof uvRectFor>}[]}[]=[];
 let encoded=0;
 for(const [pageIndex,layout] of pages.entries()){
  const canvas=document.createElement("canvas");canvas.width=layout.pageWidth;canvas.height=layout.pageHeight;
  try{
   const ctx=canvas.getContext("2d");if(!ctx)throw Error("Atlas canvas unavailable");
   const uvByRole=new Map<string,ReturnType<typeof uvRectFor>>();
   for(const p of layout.placements){
    const l=byRole.get(p.id)!,file=byFile.get(l.fileName)!;
    status("จัด Texture "+(pageIndex+1)+"/"+pages.length+": "+l.role);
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
   if(!source.startsWith("data:image/png;base64,")||(encoded+=source.length)>LIMITS.model)throw Error("Atlas PNG exceeds model budget");
   output.push({textures:[{source}],partTextureAssignments:[...owners].filter(([,role])=>uvByRole.has(role)).map(([partId,role])=>({partId,uv:uvByRole.get(role)!}))});
  }finally{canvas.width=canvas.height=0;}
 }
 return {pages:output,stats:{sources:sources.length,parts:owners.size,pixels,width:Math.max(...pages.map(p=>p.pageWidth)),height:Math.max(...pages.map(p=>p.pageHeight)),pages:pages.length}};
}
/** Only used on a newly generated document. Let upstream compute each page's UVs. */
export function applySharedAtlas(doc:EditorDocument,atlas:Awaited<ReturnType<typeof createSharedAtlas>>){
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
