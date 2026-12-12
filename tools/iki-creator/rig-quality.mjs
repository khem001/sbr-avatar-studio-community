// Conservative occupancy mesh for newly generated flexible accessories only.
// Retains unit-square UVs and Iki's positive triangle winding; no second renderer.
export function isFlexibleAccessory(role) {
  return /^extra_(head|ear|body)_(earring|earrings|earwear|ribbon|hair_ribbon|hair_tassel|tassel|scarf|necktie|tie)(?:_[LR])?$/.test(role);
}

export function accessoryMesh(rgba,width,height,bbox) {
  const {x,y,w,h}=bbox;
  if(![width,height,x,y,w,h].every(Number.isSafeInteger)||width<1||height<1||width>4096||height>4096||x<0||y<0||w<1||h<1||x+w>width||y+h>height||rgba.length!==width*height*4)throw Error("Invalid accessory mesh source");
  // Give the quadratic sway field enough vertical samples even for a narrow ribbon.
  const cols=Math.max(1,Math.min(24,Math.ceil(w/24)));
  const rows=Math.max(4,Math.min(24,Math.ceil(h/16)));
  const active=new Uint8Array(cols*rows);
  // A pixel has area, not just a centre. Include its full footprint and a
  // one-pixel guard for interpolation / antialiasing. Keep faint alpha too.
  for(let j=0;j<h;j++)for(let i=0;i<w;i++){
    if(rgba[((y+j)*width+x+i)*4+3]===0)continue;
    const c0=Math.max(0,Math.floor((i-1)*cols/w)),c1=Math.min(cols-1,Math.floor((i+2)*cols/w));
    const r0=Math.max(0,Math.floor((j-1)*rows/h)),r1=Math.min(rows-1,Math.floor((j+2)*rows/h));
    for(let r=r0;r<=r1;r++)for(let c=c0;c<=c1;c++)active[r*cols+c]=1;
  }
  const vertices=[],uvs=[],indices=[],used=new Map();
  function at(r,c){
    const key=r*(cols+1)+c;
    if(!used.has(key)){
      used.set(key,vertices.length/2);
      const u=c/cols,v=r/rows;
      vertices.push(u-.5,.5-v);uvs.push(u,v);
    }
    return used.get(key);
  }
  for(let r=0;r<rows;r++)for(let c=0;c<cols;c++)if(active[r*cols+c]){
    const tl=at(r,c),tr=at(r,c+1),bl=at(r+1,c),br=at(r+1,c+1);
    indices.push(bl,br,tl,tl,br,tr);
  }
  if(!indices.length)throw Error("Empty accessory mesh");
  return {vertices,uvs,indices};
}

export function headIntermediatePoses(model,axes) {
  const [ax,ay]=axes.map(id=>model.parameters.find(p=>p.id===id));
  if(!ax||!ay)return [];
  function samples(p){const rest=Math.max(p.min,Math.min(p.max,p.default));return [...new Set([p.min,(p.min+rest)/2,rest,(rest+p.max)/2,p.max])];}
  return samples(ax).flatMap(x=>samples(ay).map(y=>({[ax.id]:x,[ay.id]:y})));
}
