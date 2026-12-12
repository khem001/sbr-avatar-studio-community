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
