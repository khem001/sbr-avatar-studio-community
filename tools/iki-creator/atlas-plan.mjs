// Pure host policy: one crop per source role, shared by every generated part.
export function atlasPlan(layers,partIds){
 const sources=[],owners=new Map();
 for(const l of layers){
  if(!Number.isSafeInteger(l.cropW)||!Number.isSafeInteger(l.cropH)||l.cropW<2||l.cropH<2)throw Error("Crop too small for inset UV: "+l.role);
  const ids=partIds(l.role);if(!ids.length)throw Error("No parts for role "+l.role);
  sources.push({id:l.role,width:l.cropW,height:l.cropH});
  for(const id of ids){if(owners.has(id))throw Error("Duplicate part: "+id);owners.set(id,l.role);}
 }
 return {sources,owners};
}
export function atlasBudget(layout,side,pixels){
 const {pageWidth:w,pageHeight:h}=layout;
 if(!Number.isSafeInteger(w)||!Number.isSafeInteger(h)||w<1||h<1||w>side||h>side||w*h>pixels)throw Error("Atlas budget exceeded; use smaller aligned source images");
 return w*h;
}

/** Split only if one page cannot fit. Deterministic; no downscale or lost crop.
 * pack is the pinned upstream packAtlas function, not a replacement packer. */
export function planPages(sources,pack,padding,side,totalPixels,maxPages=8){
 if(!sources.length)throw Error("No atlas sources");
 const pages=[];let pixels=0;
 function visit(group){
  const layout=pack(group,padding,side);
  if(layout.pageWidth<=side&&layout.pageHeight<=side){
   pixels+=atlasBudget(layout,side,totalPixels);
   if(pages.length>=maxPages||pixels>totalPixels)throw Error("Total atlas budget exceeded");
   pages.push(layout);return;
  }
  if(group.length===1)throw Error("Single crop exceeds atlas side: "+group[0].id);
  const mid=Math.ceil(group.length/2);visit(group.slice(0,mid));visit(group.slice(mid));
 }
 visit([...sources].sort((a,b)=>b.height*b.width-a.height*a.width||a.id.localeCompare(b.id)));
 return {pages,pixels};
}
