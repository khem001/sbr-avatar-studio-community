// Conservative occupancy mesh for newly generated flexible accessories only.
// Retains unit-square UVs and Iki's positive triangle winding; no second renderer.
export function animalSwayKind(role){
 if(/^extra_(?:ear|head)_(?:animal|fox|cat|wolf|rabbit)_ear_[LR]$/.test(role))return "ear";
 if(/^extra_body_tail_down(?:_[LR])?$/.test(role))return "tail";
 return null;
}

export function swayProgress(role,y,root){
 const t=animalSwayKind(role)==="ear"?.5+y:.5-y;
 return Math.max(0,Math.min(1,(t-root)/(1-root)));
}

export function isFlexibleAccessory(role) {
  return animalSwayKind(role)!==null || /^extra_(head|ear|body)_(earring|earrings|earwear|ribbon|hair_ribbon|hair_tassel|tassel|scarf|necktie|tie)(?:_[LR])?$/.test(role);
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
  const xs=samples(ax),dense=[...new Set(xs.flatMap((v,i)=>i?[ (xs[i-1]+v)/2,v ]:[v]))];
  return dense.flatMap(x=>samples(ay).map(y=>({[ax.id]:x,[ay.id]:y})));
}

// Sample the already-authored parent mesh, using its triangle or closest edge.
function anchorWeights(source,x,y){
  const m=source.mesh;
  if(!m||source.deformer!=="headDeformer"||source.width<=0||source.height<=0)return null;
  const {transform:t}=source;
  if((t.rotation??0)!==0||(t.scaleX??1)!==1||(t.scaleY??1)!==1)return null;
  const u=(x-t.x)/source.width,v=(y-t.y)/source.height;
  let best=null,dist=Infinity;
  const xy=i=>[m.vertices[2*i],m.vertices[2*i+1]];
  function consider(ids,weights){
    const px=ids.reduce((sum,i,k)=>sum+xy(i)[0]*weights[k],0);
    const py=ids.reduce((sum,i,k)=>sum+xy(i)[1]*weights[k],0);
    const d=((px-u)*source.width)**2+((py-v)*source.height)**2;
    if(d<dist){best={ids,weights};dist=d;}
  }
  for(let k=0;k<m.indices.length;k+=3){
    const ids=m.indices.slice(k,k+3),[a,b,c]=ids.map(xy);
    const det=(b[0]-a[0])*(c[1]-a[1])-(c[0]-a[0])*(b[1]-a[1]);
    if(Math.abs(det)<1e-12)continue;
    const q=((u-a[0])*(c[1]-a[1])-(v-a[1])*(c[0]-a[0]))/det;
    const r=((b[0]-a[0])*(v-a[1])-(b[1]-a[1])*(u-a[0]))/det;
    if(q>=0&&r>=0&&q+r<=1)return {ids,weights:[1-q-r,q,r]};
    for(let j=0;j<3;j++){
      const ia=ids[j],ib=ids[(j+1)%3],p=xy(ia),n=xy(ib);
      const dx=(n[0]-p[0])*source.width,dy=(n[1]-p[1])*source.height;
      const len=dx*dx+dy*dy;if(!len)continue;
      const f=Math.max(0,Math.min(1,((u-p[0])*source.width*dx+(v-p[1])*source.height*dy)/len));
      consider([ia,ib],[1-f,f]);
    }
  }
  return dist<=Math.max(source.width,source.height)**2/16?best:null;
}

export function attachmentWarps(source,part,axes){
  if(!part.mesh||part.width<=0||part.height<=0)return [];
  // Flexible pieces attach at their explicit root, not their swinging tip.
  const anchor=anchorWeights(source,part.transform.x,part.transform.y+(animalSwayKind(part.id)==="ear"?-1:1)*part.height/2);
  if(!anchor)return [];
  const result=[];
  for(const parameter of axes){
    const warp=source.warps?.find(w=>w.parameter===parameter);
    if(!warp||!warp.keyforms.some(f=>f.value===0&&f.offsets.every(v=>v===0)))continue;
    const keyforms=warp.keyforms.map(f=>{
      const dx=anchor.ids.reduce((n,i,k)=>n+f.offsets[2*i]*anchor.weights[k],0)*source.width/part.width;
      const dy=anchor.ids.reduce((n,i,k)=>n+f.offsets[2*i+1]*anchor.weights[k],0)*source.height/part.height;
      return {value:f.value,offsets:part.mesh.vertices.map((_,i)=>i%2?dy:dx)};
    });
    if(keyforms.every(f=>f.offsets.every(Number.isFinite)))result.push({parameter,keyforms});
  }
  return result;
}

export function namedChainGroups(roles){
 const groups=new Map();
 for(const role of roles){
  const m=/^(extra_head_hair_chain|extra_body_tail_chain)_([a-z][a-z0-9]{0,15})_([1-3])$/.exec(role);
  if(!m)continue;
  const key=m[1]+"_"+m[2],n=Number(m[3]);
  const g=groups.get(key)??{key,body:m[1]==="extra_body_tail_chain",members:new Map()};
  if(g.members.has(n))throw Error("Duplicate chain segment: "+role);
  g.members.set(n,role);groups.set(key,g);
 }
 if(groups.size>8)throw Error("Named chain budget exceeds 8");
 return [...groups.values()].sort((a,b)=>a.key.localeCompare(b.key)).map(g=>{
  const ids=[...g.members.keys()].sort((a,b)=>a-b);
  if(ids.length<2||ids.some((n,i)=>n!==i+1))throw Error("Named chain requires consecutive segments 1–2 or 1–3: "+g.key);
  return {key:g.key,body:g.body,ids:ids.map(n=>g.members.get(n))};
 });
}
