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

/** Preserve the usual fitting layout. If aggregate padding/empty shelf area
 * exceeds the pixel budget, try bounded beneficial splits before refusing.
 * pack is the pinned upstream packAtlas function, not a replacement packer. */
export function planPages(sources,pack,padding,side,totalPixels,maxPages=8){
 if(!sources.length)throw Error("No atlas sources");
 const groups=[];let pixels=0;
 function fit(group){
  let layout=pack(group,padding,side);
  // A single full-resolution crop may fit the hardware limit exactly
  // while its two-pixel atlas gutter does not. No adjacent texture can
  // bleed on a dedicated page: the existing UV inset and CLAMP_TO_EDGE
  // remain in effect. Do not drop padding on shared pages.
  if((layout.pageWidth>side||layout.pageHeight>side)&&group.length===1&&padding>0){
   const source=group[0];
   if(source.width<=side&&source.height<=side)layout=pack(group,0,side);
  }
  if(layout.pageWidth>side||layout.pageHeight>side)return null;
  return {group,layout,area:atlasBudget(layout,side,side*side)};
 }
 function halves(group){const mid=Math.ceil(group.length/2);return [group.slice(0,mid),group.slice(mid)];}
 function visit(group){
  const entry=fit(group);
  if(entry){
   if(groups.length>=maxPages)throw Error("Total atlas budget exceeded");
   groups.push(entry);pixels+=entry.area;return;
  }
  if(group.length===1)throw Error("Single crop exceeds atlas side: "+group[0].id);
  for(const half of halves(group))visit(half);
 }
 visit([...sources].sort((a,b)=>b.height*b.width-a.height*a.width||a.id.localeCompare(b.id)));
 // Only plan extra layouts on budget failure, never allocate trial canvases.
 // Each successful split consumes one existing page slot; cache unsuccessful
 // and successful candidates to keep repeated searches bounded.
 const candidates=new Map();
 while(pixels>totalPixels&&groups.length<maxPages){
  let best=null,index=-1,saving=0;
  for(const [i,entry] of groups.entries()){
   if(entry.group.length<2)continue;
   if(!candidates.has(entry)){
    const [left,right]=halves(entry.group).map(fit);
    candidates.set(entry,left&&right&&left.area+right.area<entry.area?{left,right,saving:entry.area-left.area-right.area}:null);
   }
   const candidate=candidates.get(entry);
   if(candidate&&candidate.saving>saving){best=candidate;index=i;saving=candidate.saving;}
  }
  if(!best)break;
  candidates.delete(groups[index]);groups.splice(index,1,best.left,best.right);pixels-=saving;
 }
 if(pixels>totalPixels)throw Error("Total atlas budget exceeded");
 return {pages:groups.map(entry=>entry.layout),pixels};
}
