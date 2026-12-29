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

// Only explicitly separated hanging garment panels; never the entire
// body, fitted shirt, shoulder, sleeve or an arbitrary extra layer.
export function garmentSwayRole(role){
 return /^extra_body_(?:skirt_panel|skirt_hem|coat_tail|cape_panel|cloth_flap|dress_hem)(?:_[LR])?$/.test(role);
}
export function isFlexibleAccessory(role) {
  return garmentSwayRole(role) || animalSwayKind(role)!==null || /^extra_(head|ear|body)_(earring|earrings|earwear|ribbon|hair_ribbon|hair_tassel|tassel|scarf|necktie|tie)(?:_[LR])?$/.test(role);
}

export function accessoryMesh(rgba,width,height,bbox,adaptive=false) {
  const {x,y,w,h}=bbox;
  if(![width,height,x,y,w,h].every(Number.isSafeInteger)||width<1||height<1||width>4096||height>4096||x<0||y<0||w<1||h<1||x+w>width||y+h>height||rgba.length!==width*height*4)throw Error("Invalid accessory mesh source");
  const cols=Math.max(1,Math.min(24,Math.ceil(w/24)));
  const rows=Math.max(4,Math.min(24,Math.ceil(h/16)));
  const uniform=n=>Array.from({length:n+1},(_,i)=>i/n);
  const alpha=(i,j)=>rgba[((y+j)*width+x+i)*4+3]!==0;
  const useAdaptive=adaptive&&Math.max(w,h)>=64;
  const sx=new Uint32Array(cols),sy=new Uint32Array(rows);
  // Rank intervals by actual internal alpha transitions, not crop size alone.
  // A transition on an existing grid line needs no additional split there.
  function collectTransitions(i,j,visible){
    if(i>0&&visible!==alpha(i-1,j)){
      const t=i*cols/w,k=Math.floor(t);
      if(k<cols&&t-k>1e-8)sx[k]++;
    }
    if(j>0&&visible!==alpha(i,j-1)){
      const t=j*rows/h,k=Math.floor(t);
      if(k<rows&&t-k>1e-8)sy[k]++;
    }
  }
  function build(xs,ys,baseline){
    const nc=xs.length-1,nr=ys.length-1,active=new Uint8Array(nc*nr);
    function guard(stops,size,uniformAxis){
      const n=stops.length-1,result=[];
      const cell=p=>{
        if(uniformAxis)return Math.max(0,Math.min(n-1,Math.floor(p*n/size)));
        const u=p/size;let lo=0,hi=n;
        while(lo+1<hi){const m=(lo+hi)>>1;if(stops[m]<=u)lo=m;else hi=m;}
        return lo;
      };
      for(let i=0;i<size;i++)result.push([cell(i-1),cell(i+2)]);
      return result;
    }
    const gx=guard(xs,w,baseline),gy=guard(ys,h,baseline);
    for(let j=0;j<h;j++)for(let i=0;i<w;i++){
      const visible=alpha(i,j);
      if(baseline&&useAdaptive)collectTransitions(i,j,visible);
      if(!visible)continue;
      // Preserve every nonzero-alpha pixel's complete footprint and a guard.
      for(let r=gy[j][0];r<=gy[j][1];r++)for(let c=gx[i][0];c<=gx[i][1];c++)active[r*nc+c]=1;
    }
    const vertices=[],uvs=[],indices=[],used=new Map();let area=0;
    function at(r,c){
      const key=r*(nc+1)+c;
      if(!used.has(key)){
        used.set(key,vertices.length/2);
        const u=xs[c],v=ys[r];
        vertices.push(u-.5,.5-v);uvs.push(u,v);
      }
      return used.get(key);
    }
    for(let r=0;r<nr;r++)for(let c=0;c<nc;c++)if(active[r*nc+c]){
      const tl=at(r,c),tr=at(r,c+1),bl=at(r+1,c),br=at(r+1,c+1);
      indices.push(bl,br,tl,tl,br,tr);
      area+=(xs[c+1]-xs[c])*(ys[r+1]-ys[r]);
    }
    if(!indices.length)throw Error("Empty accessory mesh");
    return {mesh:{vertices,uvs,indices},area};
  }
  const xs=uniform(cols),ys=uniform(rows),base=build(xs,ys,true);
  if(!useAdaptive)return base.mesh;
  function refine(stops,scores,size){
    const n=stops.length-1;
    if(size/n<8||n>=24)return stops;
    const selected=Array.from(scores,(score,i)=>({score,i})).filter(v=>v.score>0)
      .sort((a,b)=>b.score-a.score||a.i-b.i).slice(0,Math.min(4,24-n));
    return [...stops,...selected.map(({i})=>(stops[i]+stops[i+1])/2)].sort((a,b)=>a-b);
  }
  const rx=refine(xs,sx,w),ry=refine(ys,sy,h);
  if(rx.length===xs.length&&ry.length===ys.length)return base.mesh;
  // Global conforming axes avoid T-junctions. The original stops remain,
  // including the end rows used by sway roots. Bound refinement cost and
  // require a measurable reduction in covered (mostly transparent) area.
  const candidate=build(rx,ry,false);
  return candidate.area<=base.area*.95&&candidate.mesh.indices.length<=base.mesh.indices.length*2?candidate.mesh:base.mesh;
}

// Canonical effective pose: ParameterStore treats absent, neutral and
// clamped-equivalent overrides identically. Never change the model.
export function effectiveReviewPose(parameters,values){
 const out={};
 for(const [id,value] of Object.entries(values)){
  const p=parameters.get(id);
  if(!p||!Number.isFinite(value))continue;
  const rest=Math.max(p.min,Math.min(p.max,p.default));
  const actual=Math.max(p.min,Math.min(p.max,value));
  if(actual!==rest)Object.defineProperty(out,id,{value:actual,enumerable:true,writable:true,configurable:true});
 }
 return out;
}
// Bounded intermediate facial stress poses. Separate gaze from mouth/eye
// interactions to avoid the full Cartesian product of tracking channels.
export function facialInteractionPoses(model,ids){
 const byId=new Map(model.parameters.map(p=>[p.id,p]));
 const x=byId.get(ids.x),y=byId.get(ids.y);
 if(!x||!y||x.min===x.max||y.min===y.max)return [];
 const out=new Map();
 const mid=(p,end)=>(Math.max(p.min,Math.min(p.max,p.default))+p[end])/2;
 const assign=(values,id,kind)=>{
  const p=byId.get(id);if(!p||p.min===p.max)return;
  values[id]=kind==="partial"?(p.min+p.max)/2:p[kind];
 };
 const add=values=>{
  const effective=effectiveReviewPose(byId,values);
  out.set(JSON.stringify(Object.entries(effective).sort(([a],[b])=>a.localeCompare(b))),effective);
 };
 const active=id=>{const p=byId.get(id);return p&&p.min!==p.max;};
 for(const sx of ["min","max"])for(const sy of ["min","max"]){
  const head={[ids.x]:mid(x,sx),[ids.y]:mid(y,sy)};
  if(active(ids.gazeX)||active(ids.gazeY))for(const gx of ["min","max"])for(const gy of ["min","max"]){
   const pose={...head};assign(pose,ids.gazeX,gx);assign(pose,ids.gazeY,gy);add(pose);
  }
  for(const [eye,smile] of [[ids.leftOpen,ids.leftSmile],[ids.rightOpen,ids.rightSmile]]){
   if(!active(eye))continue;
   const pose={...head};assign(pose,eye,"partial");assign(pose,smile,"max");
   assign(pose,ids.gazeX,sx==="min"?"max":"min");add(pose);
   // One near-closure sample per side and head quadrant. This exercises
   // the narrow mask aperture, lash fade and speech together without
   // adding an all-channel Cartesian product or changing existing poses.
   const p=byId.get(eye);
   if(p.min===0&&p.max===1&&p.default===1){
    const near={...head,[eye]:sx===sy ? .02 : .05};
    assign(near,smile,"max");
    assign(near,ids.gazeX,sx==="min"?"max":"min");
    assign(near,ids.gazeY,sy==="min"?"max":"min");
    assign(near,ids.mouthOpen,"partial");
    assign(near,ids.mouthForm,sx);
    add(near);
   }
  }
  if(active(ids.mouthOpen)&&active(ids.mouthForm))for(const form of ["min","max"]){
   const pose={...head};assign(pose,ids.mouthOpen,"partial");assign(pose,ids.mouthForm,form);add(pose);
  }
 }
 return [...out.values()];
}

export function headIntermediatePoses(model,axes) {
  const [ax,ay]=axes.map(id=>model.parameters.find(p=>p.id===id));
  if(!ax||!ay)return [];
  function samples(p){const rest=Math.max(p.min,Math.min(p.max,p.default));return [...new Set([p.min,(p.min+rest)/2,rest,(rest+p.max)/2,p.max])];}
  const subdivide=xs=>[...new Set(xs.flatMap((v,i)=>i?[(xs[i-1]+v)/2,v]:[v]))];
  const dense=subdivide(subdivide(samples(ax)));
  // Check quarter-turn authored stops and their between-stop midpoints.
  return dense.flatMap(x=>samples(ay).map(y=>({[ax.id]:x,[ay.id]:y})));
}

// Sample the already-authored parent mesh, using its triangle or closest edge.
function anchorWeights(source,x,y,insideOnly=false){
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
    if(insideOnly)continue;
    for(let j=0;j<3;j++){
      const ia=ids[j],ib=ids[(j+1)%3],p=xy(ia),n=xy(ib);
      const dx=(n[0]-p[0])*source.width,dy=(n[1]-p[1])*source.height;
      const len=dx*dx+dy*dy;if(!len)continue;
      const f=Math.max(0,Math.min(1,((u-p[0])*source.width*dx+(v-p[1])*source.height*dy)/len));
      consider([ia,ib],[1-f,f]);
    }
  }
  return !insideOnly&&dist<=Math.max(source.width,source.height)**2/16?best:null;
}

function attachmentGradientSafe(mesh,warps){
 const n=mesh.vertices.length;
 if(n<6||n>1250||n%2||!mesh.indices?.length||mesh.indices.length%3||mesh.indices.length>3456||warps.length>4||warps.some(w=>!w.keyforms.length||w.keyforms.length>128||w.keyforms.some(f=>f.offsets.length!==n||f.offsets.some(v=>!Number.isFinite(v)))))return false;
 // For a triangle, the displacement Jacobian is affine in a 1D
 // interpolated keyform. Its Frobenius norm is convex. Summing each
 // channel's maximum therefore bounds every combination of poses.
 for(let i=0;i<mesh.indices.length;i+=3){
  const [a,b,c]=mesh.indices.slice(i,i+3).map(k=>k*2),v=mesh.vertices;
  const bx=v[b]-v[a],by=v[b+1]-v[a+1],cx=v[c]-v[a],cy=v[c+1]-v[a+1],det=bx*cy-by*cx;
  if(!Number.isFinite(det)||det<=1e-10)return false;
  let budget=0;
  for(const w of warps){
   let worst=0;
   for(const {offsets:o} of w.keyforms){
    const x=o[b]-o[a],y=o[b+1]-o[a+1],z=o[c]-o[a],t=o[c+1]-o[a+1];
    const norm=Math.hypot(x*cy-z*by,z*bx-x*cx,y*cy-t*by,t*bx-y*cx)/det;
    worst=Math.max(worst,norm);
   }
   budget+=worst;
  }
  if(!Number.isFinite(budget)||budget>.85)return false;
 }
 return true;
}

export function attachmentWarps(source,part,axes,multiAnchor=false,contact){
 if(!part.mesh||part.width<=0||part.height<=0)return [];
 const ear=animalSwayKind(part.id)==="ear";
 // Optional measured source contact is already in model coordinates.
 // Use it only inside both the child crop and an actual parent triangle.
 const tr=part.transform,lo=tr.x-part.width/2,hi=tr.x+part.width/2;
 const measured=contact&&[contact.x,contact.y,contact.minX,contact.maxX,contact.root].every(Number.isFinite)&&contact.minX>=lo&&contact.maxX<=hi&&contact.minX<=contact.x&&contact.x<=contact.maxX&&contact.maxX>contact.minX&&contact.y>=tr.y-part.height/2&&contact.y<=tr.y+part.height/2&&contact.root>=.125&&contact.root<=.375&&swayProgress(part.id,(contact.y-tr.y)/part.height,contact.root)<1e-8
  ?anchorWeights(source,contact.x,contact.y,true):null;
 const rootY=measured?contact.y:tr.y+(ear?-1:1)*part.height/2;
 const rootX=measured?contact.x:tr.x;
 const anchor=measured??anchorWeights(source,rootX,rootY);
 if(!anchor)return [];
 const result=[],selected=[];
 function displacement(frame,at){
  return [at.ids.reduce((n,i,k)=>n+frame.offsets[2*i]*at.weights[k],0)*source.width/part.width,
          at.ids.reduce((n,i,k)=>n+frame.offsets[2*i+1]*at.weights[k],0)*source.height/part.height];
 }
 for(const parameter of axes){
  const warp=source.warps?.find(w=>w.parameter===parameter);
  if(!warp||!warp.keyforms.some(f=>f.value===0&&f.offsets.every(v=>v===0)))continue;
  const keyforms=warp.keyforms.map(f=>{
   const [dx,dy]=displacement(f,anchor);
   return {value:f.value,offsets:part.mesh.vertices.map((_,i)=>i%2?dy:dx)};
  });
  if(keyforms.every(f=>f.offsets.every(Number.isFinite))){result.push({parameter,keyforms});selected.push(warp);}
 }
 if(!multiAnchor||!result.length||part.deformer!=="headDeformer"||part.warp2d||part.bindings?.length||part.mesh.vertices.length>1250||source.mesh.indices.length>12288)return result;
 if((tr.rotation??0)!==0||(tr.scaleX??1)!==1||(tr.scaleY??1)!==1)return result;
 const center=anchorWeights(source,rootX,rootY,true);
 if(!center)return result;
 const columns=[...new Set(part.mesh.vertices.filter((_,i)=>i%2===0))];
 if(columns.length<2||columns.length>25)return result;
 const contacts=new Map();
 for(const x of columns){
  const worldX=tr.x+x*part.width;
  // Clamp only the transfer sample, never the geometry. Unsupported
  // columns receive the nearest evidenced band edge, not extrapolation.
  const sampleX=measured?Math.max(contact.minX,Math.min(contact.maxX,worldX)):worldX;
  const at=anchorWeights(source,sampleX,rootY,true);
  if(!at)return result; // Never extrapolate a multi-anchor seam off the parent.
  contacts.set(x,at);
 }
 const candidate=selected.map(w=>({parameter:w.parameter,keyforms:w.keyforms.map(f=>{
  const [dx,dy]=displacement(f,center),byX=new Map(columns.map(x=>[x,displacement(f,contacts.get(x))]));
  const offsets=part.mesh.vertices.map((_,i)=>{
   const j=i-i%2,x=part.mesh.vertices[j],y=part.mesh.vertices[j+1];
   const u=swayProgress(part.id,y,measured?contact.root:0),weight=1-u*u*(3-2*u);
   const d=i%2?dy:dx;
   return d+weight*(byX.get(x)[i%2]-d);
  });
  return {value:f.value,offsets};
 })}));
 // The existing spring and all new channels must jointly stay within
 // a conservative local gradient bound. A rigid follow remains the fallback.
 const existing=part.warps??[];
 if(attachmentGradientSafe(part.mesh,[...existing,...candidate]))return candidate;
 // Repair only the new differential attachment field. Keep the rigid
 // parent carry, existing sway, exact rest, topology and UVs unchanged.
 // Never accept a repaired field unless the same combined bound passes.
 // Two attempts are sufficient; extreme distortion uses legacy fallback.
 for(const strength of [.75,.5]){
  const repaired=candidate.map((w,i)=>({parameter:w.parameter,keyforms:w.keyforms.map((f,j)=>{
   const rigid=result[i].keyforms[j].offsets;
   return {value:f.value,offsets:f.offsets.map((v,k)=>rigid[k]+strength*(v-rigid[k]))};
  })}));
  if(attachmentGradientSafe(part.mesh,[...existing,...repaired]))return repaired;
 }
 return result;
}

// Explicit local authoring: replace only the selected follow channels.
// Scale the baked offsets, not the source mesh or its physics.
export function bakeAccessoryAttachment(source,part,axes,strength,multiAnchor){
 if(!Number.isFinite(strength)||strength<0||strength>1||typeof multiAnchor!=="boolean"||!Array.isArray(axes)||!axes.length||axes.length>2||new Set(axes).size!==axes.length||!axes.every(a=>a==="ParamAngleX"||a==="ParamAngleY"))throw Error("Invalid attachment settings");
 const kept=(part.warps??[]).filter(w=>!axes.includes(w.parameter));
 const follow=attachmentWarps(source,{...part,warps:kept},axes,multiAnchor);
 if(follow.length!==axes.length)throw Error("Parent has no compatible neutral follow channels");
 const scaled=follow.map(w=>({...w,keyforms:w.keyforms.map(f=>({value:f.value,offsets:f.offsets.map(v=>v*strength)}))}));
 if(!attachmentGradientSafe(part.mesh,[...kept,...scaled]))throw Error("Attachment exceeds combined deformation budget");
 return [...kept,...scaled];
}

export function namedChainGroups(roles){
 const groups=new Map();
 for(const role of roles){
  const m=/^(extra_head_hair_(?:chain|path)|extra_body_tail_(?:chain|path))_([a-z][a-z0-9]{0,15})_([1-3])$/.exec(role);
  if(!m)continue;
  const key=m[1]+"_"+m[2],n=Number(m[3]);
  const g=groups.get(key)??{key,body:m[1].startsWith("extra_body_"),directional:m[1].endsWith("_path"),members:new Map()};
  if(g.members.has(n))throw Error("Duplicate chain segment: "+role);
  g.members.set(n,role);groups.set(key,g);
 }
 if(groups.size>8)throw Error("Named chain budget exceeds 8");
 return [...groups.values()].sort((a,b)=>a.key.localeCompare(b.key)).map(g=>{
  const ids=[...g.members.keys()].sort((a,b)=>a-b);
  if(ids.length<2||ids.some((n,i)=>n!==i+1))throw Error("Named chain requires consecutive segments 1–2 or 1–3: "+g.key);
  return {key:g.key,body:g.body,ids:ids.map(n=>g.members.get(n)),...(g.directional?{directional:true}:{})};
 });
}

export function directionalChainLayout(boxes){
 if(boxes.length<2||boxes.length>3||boxes.some(b=>![b.x,b.y,b.width,b.height].every(Number.isFinite)||b.width<=0||b.height<=0))throw Error("Invalid directional chain geometry");
 const dirs=[],seams=[];
 const edge=(b,d)=>Math.min(d.x===0?Infinity:b.width/(2*Math.abs(d.x)),d.y===0?Infinity:b.height/(2*Math.abs(d.y)));
 for(let i=1;i<boxes.length;i++){
  const a=boxes[i-1],b=boxes[i],dx=b.x-a.x,dy=b.y-a.y,len=Math.hypot(dx,dy);
  if(len<1e-6)throw Error("Coincident chain centers");
  const d={x:dx/len,y:dy/len},ra=edge(a,d),rb=edge(b,d);
  if(len<Math.max(ra,rb)*.65||len>ra+rb+Math.min(Math.max(a.width,a.height),Math.max(b.width,b.height))*.25)throw Error("Directional chain segments not adjacent");
  if(dirs.length&&d.x*dirs.at(-1).x+d.y*dirs.at(-1).y<-.25)throw Error("Directional chain doubles back");
  dirs.push(d);
  seams.push({x:(a.x+d.x*ra+b.x-d.x*rb)/2,y:(a.y+d.y*ra+b.y-d.y*rb)/2});
 }
 const first=boxes[0],last=boxes.at(-1),d0=dirs[0],dn=dirs.at(-1),r0=edge(first,d0),rn=edge(last,dn);
 const points=[{x:first.x-d0.x*r0,y:first.y-d0.y*r0},...seams,{x:last.x+dn.x*rn,y:last.y+dn.y*rn}];
 let prev=0;
 return points.slice(0,-1).map((p,i)=>{
  const q=points[i+1];if(Math.hypot(q.x-p.x,q.y-p.y)<1e-6)throw Error("Collapsed chain segment");
  const a=Math.atan2(q.y-p.y,q.x-p.x)*180/Math.PI;
  const restAngle=((a-prev+540)%360)-180;prev=a;
  return {pivot:p,restAngle};
 });
}

// Convex hull proxy: conservative for concave art, not pixel collision.
export function hullOverlapRatio(a,b){
 const cross=(p,q,r)=>(q[0]-p[0])*(r[1]-p[1])-(q[1]-p[1])*(r[0]-p[0]);
 function hull(v){
  if(v.length<6||v.length%2)throw Error("Invalid collision points");
  const pts=[];
  for(let i=0;i<v.length;i+=2){if(!Number.isFinite(v[i])||!Number.isFinite(v[i+1]))throw Error("Invalid collision points");pts.push([v[i],v[i+1]]);}
  pts.sort((p,q)=>p[0]-q[0]||p[1]-q[1]);
  function half(ps){const out=[];for(const p of ps){while(out.length>=2&&cross(out.at(-2),out.at(-1),p)<=0)out.pop();out.push(p);}return out;}
  const l=half(pts),r=half(pts.reverse());return l.slice(0,-1).concat(r.slice(0,-1));
 }
 function area(p){let sum=0;for(let i=0;i<p.length;i++){const q=p[(i+1)%p.length];sum+=p[i][0]*q[1]-p[i][1]*q[0];}return Math.abs(sum)*.5;}
 let poly=hull(a);const clip=hull(b),den=Math.min(area(poly),area(clip));
 if(den<1e-8)return 0;
 for(let j=0;j<clip.length&&poly.length;j++){
  const p=clip[j],q=clip[(j+1)%clip.length],out=[];
  for(let i=0;i<poly.length;i++){
   const x=poly[i],y=poly[(i+1)%poly.length],u=cross(p,q,x),v=cross(p,q,y);
   if(u>=0)out.push(x);
   if((u>=0)!==(v>=0)){const t=u/(u-v);out.push([x[0]+(y[0]-x[0])*t,x[1]+(y[1]-x[1])*t]);}
  }
  poly=out;
 }
 return Math.min(1,Math.max(0,area(poly)/den));
}

export function chooseChainRange(parameters,overlapAt){
 const rest=Object.fromEntries(parameters.map(p=>[p.id,0])),baseline=overlapAt(rest);
 if(!Number.isFinite(baseline))throw Error("Invalid rest overlap");
 for(const factor of [1,.75,.5,.25]){
  let poses=[{}];
  for(const p of parameters)poses=poses.flatMap(q=>[p.min*factor,0,p.max*factor].map(v=>({...q,[p.id]:v})));
  if(poses.every(p=>{const r=overlapAt(p);return Number.isFinite(r)&&r<=baseline+.08+1e-8;}))return factor;
 }
 throw Error("Nonadjacent chain overlap exceeds safe sampled range");
}

export function newContactExcess(reference,current){
 if(!Number.isFinite(reference)||!Number.isFinite(current)||reference<0||reference>1||current<0||current>1)throw Error("Invalid contact ratio");
 // Existing overlap is artwork, not evidence of a forbidden contact.
 return reference>.02?0:Math.max(0,current-reference);
}

export function namedChainRole(role){
 return /^(extra_head_hair_(?:chain|path)|extra_body_tail_(?:chain|path))_([a-z][a-z0-9]{0,15})_([1-3])$/.test(role);
}

const FINGER_ROLE=/^extra_body_finger_(thumb|index|middle|ring|little)(?:_([123]))?_([LR])$/;
export function articulatedLimbRole(role){return /^extra_body_(?:thigh|shin|foot|hand)_[LR]$/.test(role)||FINGER_ROLE.test(role);}

/** Explicit hanging digits. Single-layer or consecutive 1–3 segments.
 * No inference of digit identity or hidden anatomy from a palm texture. */
export function fingerRigGroups(roles){
 const seen=new Map();
 for(const role of roles){
  if(!role.startsWith("extra_body_finger_"))continue;
  const m=FINGER_ROLE.exec(role);
  if(!m)throw Error("Invalid explicit finger role: "+role);
  const digit=m[1],side=m[3],segment=m[2]?Number(m[2]):0,key=side+":"+digit;
  const group=seen.get(key)??{side,digit,members:new Map()};
  if(group.members.has(segment))throw Error("Duplicate finger segment: "+role);
  group.members.set(segment,role);seen.set(key,group);
 }
 const out=[];
 for(const g of seen.values()){
  const keys=[...g.members.keys()].sort((a,b)=>a-b);
  if(keys[0]===0?keys.length!==1:keys.some((n,i)=>n!==i+1))throw Error("Finger needs either one unnumbered layer or consecutive segments: "+g.side+" "+g.digit);
  out.push({side:g.side,digit:g.digit,roles:keys.map(n=>g.members.get(n))});
 }
 return out.sort((a,b)=>(a.side+":"+a.digit).localeCompare(b.side+":"+b.digit));
}

/** Each finger seam must be supported by adjacent boxes and real solid alpha.
 * A missing or ambiguous contact is not a usable template. */
export function fingerJointPivots(boxes,profiles,canvasWidth){
 if(!Array.isArray(boxes)||boxes.length<2||boxes.length>4||profiles.length!==boxes.length||!Number.isFinite(canvasWidth)||canvasWidth<1||canvasWidth>4096)throw Error("Invalid finger geometry");
 // detectAlphaBbox includes a transparent guard. For tiny digits a
 // two-pixel expansion can make valid painted joints look over-overlapped.
 // Measure the actual solid vertical edges, retaining the original mesh crop.
 const painted=boxes.map((b,i)=>{
  const s=profiles[i];
  if(!s||!Number.isSafeInteger(s.topInset)||!Number.isSafeInteger(s.bottomInset)||s.topInset<0||s.bottomInset<0||s.topInset>=s.band||s.bottomInset>=s.band||s.topInset+s.bottomInset>=b.height)throw Error("Finger seam has no unique painted contact");
  return {...b,y:b.y+(s.bottomInset-s.topInset)/2,height:b.height-s.topInset-s.bottomInset};
 });
 const pivots=[];
 for(let i=1;i<boxes.length;i++){
  const p=limbJointPivots([painted[i-1],painted[i]])[1];
  const center=sourceSeamCenter(profiles[i-1],profiles[i]);
  if(center===null)throw Error("Finger seam has no unique painted contact");
  pivots.push({...p,x:center-canvasWidth/2});
 }
 return pivots;
}

export function limbJointPivots(boxes){
 if(boxes.length<2||boxes.length>3||boxes.some(b=>![b.x,b.y,b.width,b.height].every(Number.isFinite)||b.width<=0||b.height<=0))throw Error("Invalid limb geometry");
 const pivots=[{x:boxes[0].x,y:boxes[0].y+boxes[0].height/2}];
 for(let i=1;i<boxes.length;i++){
  const a=boxes[i-1],b=boxes[i],bottom=a.y-a.height/2,top=b.y+b.height/2;
  const left=Math.max(a.x-a.width/2,b.x-b.width/2),right=Math.min(a.x+a.width/2,b.x+b.width/2);
  if(b.y>=a.y||right<=left||Math.abs(top-bottom)>Math.min(a.height,b.height)*.35)throw Error("Limb seam is not adjacent");
  pivots.push({x:(left+right)/2,y:(top+bottom)/2});
 }
 return pivots;
}

// Preserve the existing box-based admission and neutral root. For an
// admitted adjacent pair, use the same measured solid edge insets as
// fingers, but only when unique horizontal contact and the painted
// vertical edges support a modest correction. A transparent guard is
// not part of the joint anatomy; an ambiguous contact is not a new bone.
export function sourceJointPivots(boxes,profiles,canvasWidth){
 if(!Array.isArray(profiles)||profiles.length!==boxes.length||!Number.isSafeInteger(canvasWidth)||canvasWidth<1||canvasWidth>4096)throw Error("Invalid source joint evidence");
 const pivots=limbJointPivots(boxes);
 for(let i=1;i<boxes.length;i++){
  const parent=profiles[i-1],child=profiles[i];
  const center=sourceSeamCenter(parent,child);
  if(center===null)continue;
  const p=pivots[i],a=boxes[i-1],b=boxes[i];
  if(Math.abs(center-canvasWidth/2-p.x)>=.5)p.x=center-canvasWidth/2;
  // Profiles describe these same source rectangles. Do not use the
  // vertical measurements when they do not match the geometry.
  const matches=(profile,box)=>Math.abs(profile.w-box.width)<1e-6&&Math.abs(profile.x-(box.x+canvasWidth/2-box.width/2))<1e-6;
  if(!matches(parent,a)||!matches(child,b))continue;
  const bottom=parent.bottomInset,top=child.topInset;
  if(!Number.isSafeInteger(bottom)||!Number.isSafeInteger(top)||bottom<0||top<0||bottom>=parent.band||top>=child.band)continue;
  const paintedBottom=a.y-a.height/2+bottom,paintedTop=b.y+b.height/2-top;
  const span=Math.min(a.height,b.height),proposed=(paintedTop+paintedBottom)/2;
  // Retain the prior vertical pivot when the real edges no longer
  // meet the existing adjacency envelope or the offset is excessive.
  if(Math.abs(paintedTop-paintedBottom)>span*.35||Math.abs(proposed-p.y)>span*.125)continue;
  if(Math.abs(proposed-p.y)>=.5)p.y=proposed;
 }
 return pivots;
}

// Source alpha bands are compact evidence for explicitly named joints.
export function sourceSeamProfile(rgba,width,height,bbox){
 const {x,y,w,h}=bbox;
 if(![width,height,x,y,w,h].every(Number.isSafeInteger)||width<1||height<1||width>4096||height>4096||x<0||y<0||w<1||h<1||x+w>width||y+h>height||rgba.length!==width*height*4)throw Error("Invalid seam source");
 const band=Math.max(1,Math.min(32,Math.ceil(h*.25)));
 const top=new Uint8Array(w),bottom=new Uint8Array(w);
 let topInset=band,bottomInset=band;
 for(let j=0;j<band;j++)for(let i=0;i<w;i++){
  if(rgba[((y+j)*width+x+i)*4+3]>=128){top[i]++;topInset=Math.min(topInset,j);}
  if(rgba[((y+h-1-j)*width+x+i)*4+3]>=128){bottom[i]++;bottomInset=Math.min(bottomInset,j);}
 }
 return {x,w,band,top,bottom,topInset,bottomInset};
}
export function sourceSeamCenter(parent,child){
 if(!parent||!child)return null;
 const valid=p=>Number.isSafeInteger(p.x)&&p.x>=0&&Number.isSafeInteger(p.w)&&p.w>0&&p.x+p.w<=4096&&Number.isSafeInteger(p.band)&&p.band>=1&&p.band<=32&&p.top.length===p.w&&p.bottom.length===p.w;
 if(!valid(parent)||!valid(child))throw Error("Invalid seam profile");
 const left=Math.max(parent.x,child.x),right=Math.min(parent.x+parent.w,child.x+child.w),width=right-left;
 if(width<4)return null;
 // Compare real solid-alpha support in the two seam bands. Ignore isolated
 // antialias/noise and avoid choosing between two disjoint strong contacts.
 const runs=[];let run=null;
 for(let x=left;x<right;x++){
  const weight=Math.min(parent.bottom[x-parent.x]/parent.band,child.top[x-child.x]/child.band);
  if(weight>=.25){
   if(!run)run={start:x,end:x+1,mass:0,moment:0};
   run.end=x+1;run.mass+=weight;run.moment+=(x+.5)*weight;
  }else if(run){runs.push(run);run=null;}
 }
 if(run)runs.push(run);
 runs.sort((a,b)=>b.mass-a.mass||a.start-b.start);
 const best=runs[0];
 if(!best||best.end-best.start<Math.max(2,Math.ceil(width*.2))||best.mass<width*.1||(runs[1]&&runs[1].mass>=best.mass*.5))return null;
 const center=(left+right)/2,proposal=best.moment/best.mass;
 // A modest horizontal correction; do not guess anatomical depth, vertical
 // joint height, or topology. The existing pose/fold proof still decides.
 const limit=width*.25;
 const corrected=Math.max(center-limit,Math.min(center+limit,proposal));
 // A clamp must not turn observed contact into an anchor in empty art.
 return corrected>=best.start+.5&&corrected<=best.end-.5?corrected:null;
}

// The actual landing path reads only the part and its ancestor chain.
export function landingParameterIds(model,part){
 const ids=new Set();
 function collect(node){
  for(const b of node.bindings??[])ids.add(b.parameter);
  for(const w of node.warps??[])ids.add(w.parameter);
  if(node.warp2d){ids.add(node.warp2d.parameter);ids.add(node.warp2d.parameterY);}
 }
 collect(part);
 const seen=new Set();
 let parent=part.deformer;
 while(parent){
  if(seen.has(parent))throw Error("Deformer cycle");
  seen.add(parent);
  const node=model.deformers?.find(d=>d.id===parent);
  if(!node)throw Error("Missing landing deformer");
  collect(node);parent=node.parent;
 }
 return ids;
}

// Test an edited channel with each other driver that actually moves its
// mesh or ancestor. For a coupled 2D channel, retain both edited axes in
// each interaction. No Cartesian product of unrelated model parameters.
export function motionInteractionPoses(model,part,active){
 const relevant=landingParameterIds(model,part);
 const keys=[...new Set(active)];
 if(!keys.length||keys.length>2||keys.some(id=>!relevant.has(id)))throw Error("Invalid interaction drivers");
 const ends=id=>{
  const p=model.parameters.find(p=>p.id===id);
  if(!p)throw Error("Unknown interaction driver");
  return [...new Set([p.min,p.max])].filter(v=>v!==p.default);
 };
 let edited=[{}];
 for(const id of keys)edited=edited.flatMap(p=>ends(id).map(v=>({...p,[id]:v})));
 const poses=[];
 for(const id of relevant){
  if(keys.includes(id))continue;
  for(const pose of edited)for(const value of ends(id))poses.push({...pose,[id]:value});
 }
 return poses;
}

// Counter-rotation of the proximal edge, fading to rigid distal motion.
export function limbSeamStops(part,pivot,parameter){
 const {min,max}=parameter;
 if(![min,max,part.width,part.height,part.transform.x,part.transform.y,pivot.x,pivot.y].every(Number.isFinite)||parameter.default!==0||min>0||max<=0||min< -180||max>180||part.width<=0||part.height<=0)throw Error("Invalid seam sampling geometry");
 // Bound the linear chord error of a counter-rotated proximal edge.
 // Radius in model pixels, not normalized mesh units. Retain 5-degree
 // stops for small art and subdivide each original interval as needed.
 const y=part.transform.y+part.height/2-pivot.y;
 const radius=Math.max(Math.hypot(part.transform.x-part.width/2-pivot.x,y),Math.hypot(part.transform.x+part.width/2-pivot.x,y));
 const base=[...new Set([min,0,max,...[min,max].flatMap(v=>Array.from({length:Math.ceil(Math.abs(v)/5)},(_,i)=>v*i/Math.ceil(Math.abs(v)/5)))])].sort((a,b)=>a-b);
 const result=[base[0]],target=.02;
 for(let i=1;i<base.length;i++){
  const lo=base[i-1],hi=base[i];
  // r*(theta^2)/8 bounds the circular-arc chord error conservatively.
  const count=Math.max(1,Math.ceil((hi-lo)*Math.PI/180*Math.sqrt(radius/(8*target))));
  if(result.length+count>128)throw Error("Limb seam sampling budget");
  for(let k=1;k<=count;k++)result.push(k===count?hi:lo+(hi-lo)*k/count);
 }
 return result;
}

export function limbSeamWarp(part,pivot,parameter,sign){
 const mesh=part.mesh;
 if(!mesh||!Number.isFinite(sign)||Math.abs(sign)!==1||part.width<=0||part.height<=0||parameter.default!==0||parameter.min>0||parameter.max<=0)throw Error("Invalid limb seam");
 const values=limbSeamStops(part,pivot,parameter);
 const area=(v,i)=>{
  const [a,b,c]=mesh.indices.slice(i,i+3).map(k=>k*2);
  return (v[b]-v[a])*(v[c+1]-v[a+1])-(v[b+1]-v[a+1])*(v[c]-v[a]);
 };
 // The triangle's area is quadratic between two interpolated keyforms.
 // Check endpoints and its interior minimum, not only keyframe poses.
 function safe(frames){
  for(let k=1;k<frames.length;k++){
   const a=frames[k-1].offsets,b=frames[k].offsets;
   const p=mesh.vertices.map((v,i)=>v+a[i]),q=mesh.vertices.map((v,i)=>v+b[i]),mid=p.map((v,i)=>(v+q[i])/2);
   for(let i=0;i<mesh.indices.length;i+=3){
    const base=area(mesh.vertices,i);
    if(Math.abs(base)<1e-12)continue;
    const lo=area(p,i)/base,hi=area(q,i)/base,m=area(mid,i)/base;
    const A=2*(lo+hi-2*m),B=hi-lo-A;
    const t=A>0?Math.max(0,Math.min(1,-B/(2*A))):0;
    if(![lo,hi,m].every(Number.isFinite)||Math.min(lo,hi,A*t*t+B*t+lo)<.18)return false;
   }
  }
  return true;
 }
 for(const band of [.55,.75,1]){
  const keyforms=values.map(value=>{
   const theta=-value*sign*Math.PI/180,c=Math.cos(theta),s=Math.sin(theta);
   const offsets=[];
   for(let i=0;i<mesh.vertices.length;i+=2){
    const vx=mesh.vertices[i],vy=mesh.vertices[i+1],u=Math.max(0,Math.min(1,(.5-vy)/band));
    const weight=1-u*u*(3-2*u);
    const x=part.transform.x+vx*part.width-pivot.x,y=part.transform.y+vy*part.height-pivot.y;
    offsets.push(value===0?0:weight*((c-1)*x-s*y)/part.width,value===0?0:weight*(s*x+(c-1)*y)/part.height);
   }
   return {value,offsets};
  });
  if(safe(keyforms))return {parameter:parameter.id,keyforms};
 }
 throw Error("Limb seam cannot bend safely: "+part.id);
}

export function limbMotionPoses(model,groups,bodyRoll){
 const byId=new Map(model.parameters.map(p=>[p.id,p])),out=new Map();
 for(const group of groups){
  const params=group.map(id=>byId.get(id)).filter(p=>p&&p.min!==p.max);
  if(!params.length||params.length>3)continue;
  let poses=[{}];
  for(const p of params)poses=poses.flatMap(q=>[...new Set([p.min,p.default,p.max])].map(v=>({...q,[p.id]:v})));
  const roll=byId.get(bodyRoll);
  for(const pose of poses)for(const v of roll?[...new Set([roll.min,roll.default,roll.max])]:[undefined]){
   const q=v===undefined?pose:{...pose,[bodyRoll]:v};
   out.set(JSON.stringify(Object.entries(q).sort()),q);
  }
 }
 return [...out.values()];
}

// Whole-hand authoring checks: per-digit sweeps cannot reveal every
// overlap or fold when several fingers and their ancestors move together.
export function handGripReviewPoses(model){
 const byId=new Map(model.parameters.map(p=>[p.id,p])),out=[];
 for(const side of ["L","R"]){
  const digits=model.parameters.filter(p=>new RegExp("^SbrFinger_(thumb|index|middle|ring|little)(?:_[123])?_"+side+"$").test(p.id)&&p.min<p.max);
  if(!digits.length)continue;
  const wrist=byId.get("SbrWrist_"+side)??byId.get("ParamWrist"+side);
  const arm=byId.get("ParamArm"+side),elbow=byId.get("ParamElbow"+side),roll=byId.get("ParamBodyAngleZ");
  for(const curl of ["min","max"])for(const bend of ["min","default","max"])for(const phase of ["min","max"]){
   const values=Object.fromEntries(digits.map(p=>[p.id,p[curl]]));
   if(wrist)values[wrist.id]=wrist[bend];
   if(arm)values[arm.id]=arm[phase];
   if(elbow)values[elbow.id]=elbow[phase];
   if(roll)values[roll.id]=roll[phase];
   out.push(values);
  }
 }
 return out;
}

// Bounded visual stance correction, not a physical balance or IK solver.
export function bodyBalancePlan(width,legs){
 if(!Number.isFinite(width)||width<=0||legs.length!==2||legs.some(l=>![l.hip.x,l.hip.y,l.ankle.x,l.ankle.y].every(Number.isFinite)||l.hip.y<=l.ankle.y))throw Error("Invalid balance geometry");
 const lengths=legs.map(l=>l.hip.y-l.ankle.y);
 // Small 2D stance shift; preserve independent manual joint controls.
 const horizontal=legs.map(l=>Math.abs(l.ankle.x-l.hip.x));
 // Limit the even-in-angle horizontal error for a slanted stance.
 // asin gives exact horizontal compensation from the vertical span
 // at both endpoints; the residual dx*(cos(theta)-1) is bounded.
 const shift=Math.min(width*.035,Math.min(...lengths)*.075,...lengths.map((len,i)=>horizontal[i]>0?.09*len*len/horizontal[i]:Infinity));
 const angles=lengths.map(len=>Math.asin(shift/len)*180/Math.PI);
 return {shift,angles};
}

// Use only the existing flat union/parameter-keyed stencil contract.
export function maskEditState(model,targetId,mode,sources,parameterId,amounts){
 const target=model.parts.find(p=>p.id===targetId);
 if(!target)throw Error("Mask target not found");
 if(mode==="none")return {};
 if(mode!=="clip"&&mode!=="occlusion")throw Error("Unknown mask mode");
 if(!Array.isArray(sources)||sources.length<1||sources.length>8||new Set(sources).size!==sources.length)throw Error("Choose 1–8 unique mask sources");
 if(model.parts.some(p=>p.id!==targetId&&(p.clip?.masks.includes(targetId)||p.occlusion?.by.includes(targetId))))throw Error("A mask source cannot itself be masked");
 for(const id of sources){
  const p=model.parts.find(p=>p.id===id);
  if(id===targetId||!p?.mesh||p.occlusion||(mode==="occlusion"&&p.clip))throw Error("Mask source must be an eligible independent mesh: "+id);
 }
 if(mode==="clip"){
  const nested=sources.some(id=>model.parts.find(p=>p.id===id)?.clip);
  return {clip:{masks:[...sources],...(nested?{nested:true}:{})}};
 }
 const p=model.parameters.find(p=>p.id===parameterId);
 const physics=[...(model.physics??[]).map(r=>r.output.parameter),...(model.physicsChains??[]).flatMap(c=>c.segments.map(s=>s.output.parameter))];
 if(!p||p.min>=p.max||physics.includes(parameterId))throw Error("Choose a non-physics parameter");
 if(!Array.isArray(amounts)||amounts.length!==3||amounts.some(v=>!Number.isFinite(v)||v<0||v>1))throw Error("Mask amount must be 0–1");
 const stops=[{value:p.min,amount:amounts[0]}];
 if(p.default>p.min&&p.default<p.max)stops.push({value:p.default,amount:amounts[1]});
 stops.push({value:p.max,amount:amounts[2]});
 return {occlusion:{by:[...sources],parameter:p.id,stops}};
}

// A flat shared mask group is not an offscreen composite.
export function sharedMaskGroup(model,targetId){
 const target=model.parts.find(p=>p.id===targetId);
 if(!target)throw Error("Layer not found");
 // Coverage semantics, not merely a matching list of source IDs.
 const key=p=>p.clip?JSON.stringify(["clip",p.clip.nested===true,[...p.clip.masks].sort()]):p.occlusion?JSON.stringify(["occlusion",[...p.occlusion.by].sort(),p.occlusion.parameter,p.occlusion.stops?.map(s=>[s.value,s.amount])]):null;
 const signature=key(target);
 if(signature===null)return [targetId];
 return model.parts.filter(p=>key(p)===signature).map(p=>p.id);
}

export function moveLayerBlock(parts,ids,direction){
 if(!ids.length||new Set(ids).size!==ids.length||ids.some(id=>!parts.some(p=>p.id===id))||!["front","back"].includes(direction))throw Error("Invalid layer block");
 const ordered=[...parts].sort((a,b)=>a.order-b.order);
 const selected=new Set(ids),block=ordered.filter(p=>selected.has(p.id)),rest=ordered.filter(p=>!selected.has(p.id));
 const result=direction==="front"?[...rest,...block]:[...block,...rest];
 if(result.every((p,i)=>p.id===ordered[i].id))return parts.map(p=>({id:p.id,order:p.order}));
 return result.map((p,i)=>({id:p.id,order:i}));
}

// Capture a facial preset against authored neutral, never current tracking output.
export function customExpressionChannels(model){
 const facial=new Set(["ParamMouthForm","ParamEyeLOpen","ParamEyeROpen","ParamEyeLSmile","ParamEyeRSmile","ParamBrowLY","ParamBrowRY","ParamBrowLAngle","ParamBrowRAngle","ParamCheek"]);
 const outputs=new Set([...(model.physics??[]).map(p=>p.output.parameter),...(model.physicsChains??[]).flatMap(c=>c.segments.map(s=>s.output.parameter))]);
 return model.parameters.filter(p=>facial.has(p.id)&&!outputs.has(p.id)&&p.min<p.max&&(!/^ParamEye[LR]Open$/.test(p.id)||p.min===0&&p.default>0));
}
export function customExpressionFromPose(model,id,description,fadeIn,fadeOut,pose){
 if(!/^sbr_[a-z0-9][a-z0-9_]{0,39}$/.test(id)||typeof description!=="string"||!description.trim()||description.length>160||![fadeIn,fadeOut].every(v=>Number.isFinite(v)&&v>=0&&v<=2))throw Error("Invalid custom expression metadata");
 const allowed=new Map(customExpressionChannels(model).map(p=>[p.id,p]));
 const parameters=[];
 for(const [key,v] of Object.entries(pose)){
  const p=allowed.get(key);
  if(!p||!Number.isFinite(v)||v<p.min||v>p.max)throw Error("Invalid expression channel or value: "+key);
  if(Math.abs(v-p.default)<1e-8)continue;
  if(/^ParamEye[LR]Open$/.test(key)){
   if(v>p.default)throw Error("Eye openness cannot exceed neutral in a live expression");
   parameters.push({parameter:key,value:v/p.default,blend:"multiply"});
  }else parameters.push({parameter:key,value:v-p.default,blend:"add"});
 }
 if(!parameters.length)throw Error("Change at least one eligible facial parameter");
 return {id,description:description.trim(),fadeIn,fadeOut,parameters};
}

// Rebuild only an existing authored part-local channel.
export function motionBrushWeights(points,point,radius,lockRoot=false){
 if(!Array.isArray(points)||points.length<6||points.length>8192||points.length%2||!points.every(Number.isFinite)||!Number.isSafeInteger(point)||point<0||point>=points.length/2||!Number.isFinite(radius)||radius<.02||radius>1||typeof lockRoot!=="boolean")throw Error("Invalid motion brush");
 const x=points[2*point],y=points[2*point+1],weights=[];
 for(let i=0;i<points.length;i+=2){
  const distance=Math.hypot(points[i]-x,points[i+1]-y),u=Math.max(0,1-distance/radius);
  weights.push(lockRoot&&Math.abs(points[i+1]-.5)<1e-8?0:u*u*(3-2*u));
 }
 if(!weights.some(w=>w>0))throw Error("No editable vertices in brush");
 return weights;
}

export function mirroredBrushPoint(points,point,other){
 if(!Array.isArray(points)||!Array.isArray(other)||points.length%2||other.length%2||points.length>8192||other.length>8192||!Number.isSafeInteger(point)||point<0||point>=points.length/2)return null;
 const x=-points[point*2],y=points[point*2+1];if(!Number.isFinite(x)||!Number.isFinite(y))return null;
 let match=null;for(let i=0;i<other.length;i+=2)if(Math.abs(other[i]-x)<=1e-7&&Math.abs(other[i+1]-y)<=1e-7){if(match!==null)return null;match=i/2;}
 return match;
}

export function partialKeyforms(warp,neutral,operation,strength=1,weights){
 const two="keyforms2d" in warp,frames=two?warp.keyforms2d:warp.keyforms;
 const xs=two?warp.valuesX:frames.map(f=>f.value),ys=two?warp.valuesY:[0];
 const n=frames[0]?.offsets.length;
 if(!n||n>8192||frames.length>128||frames.length!==xs.length*ys.length||frames.some(f=>f.offsets.length!==n||f.offsets.some(v=>!Number.isFinite(v))))throw Error("Keyform budget or shape");
 const ix=xs.indexOf(neutral[warp.parameter]),iy=two?ys.indexOf(neutral[warp.parameterY]):0;
 if(ix<0||iy<0)throw Error("An authored neutral stop is required");
 const rest=frames[iy*xs.length+ix].offsets;
 if(operation==="strength"){
  if(!Number.isFinite(strength)||strength<0||strength>1.25)throw Error("Strength must be 0–125%");
  if(weights!==undefined&&(!Array.isArray(weights)||weights.length*2!==n||weights.some(v=>!Number.isFinite(v)||v<0||v>1)))throw Error("Invalid vertex weights");
  if(weights!==undefined&&frames.length*n>262144)throw Error("Motion brush keyform budget");
  const changed=frames.map(f=>({...f,offsets:f.offsets.map((v,i)=>{
   const factor=weights===undefined?strength:1+(strength-1)*weights[Math.floor(i/2)];
   return v===rest[i]||factor===1?v:rest[i]+(v-rest[i])*factor;
  })}));
  return two?{...warp,keyforms2d:changed}:{...warp,keyforms:changed};
 }
 if(!["insertX","insertY"].includes(operation)||!two&&operation==="insertY")throw Error("Unsupported refinement axis");
 const split=a=>a.flatMap((v,i)=>i===a.length-1?[v]:[v,v+(a[i+1]-v)/2]);
 const nx=operation==="insertX"?split(xs):xs.slice(),ny=operation==="insertY"?split(ys):ys.slice();
 if(nx.length*ny.length>128||nx.length*ny.length*n>262144||nx.length>65||ny.length>65)throw Error("Refinement keyform budget");
 const lerp=(a,b)=>a.map((v,i)=>v+(b[i]-v)*.5);
 const result=[];
 for(let y=0;y<ny.length;y++)for(let x=0;x<nx.length;x++){
  const ox=operation==="insertX"?Math.floor(x/2):x,oy=operation==="insertY"?Math.floor(y/2):y;
  const a=frames[oy*xs.length+ox].offsets;
  const offsets=operation==="insertX"&&x%2?lerp(a,frames[oy*xs.length+ox+1].offsets):operation==="insertY"&&y%2?lerp(a,frames[(oy+1)*xs.length+ox].offsets):a.slice();
  result.push(two?{offsets}:{value:nx[x],offsets});
 }
 return two?{...warp,valuesX:nx,valuesY:ny,keyforms2d:result}:{...warp,keyforms:result};
}

// Candidate for one existing local motion channel at a reported bad triangle.
 // Preserve topology, UVs, neutral offsets and every other channel.
// Explicit same-eye dependencies only. Support the generator's nested
// iris -> eye-white coverage as well as existing direct eye-white masks.
// The white and all mask definitions stay intact. Reject external users,
// cross-eye links, arbitrary recursion, occlusion and mixed mask lists.
export function eyeRepairGroup(model,side){
 if(!["L","R"].includes(side))throw Error("Invalid eye side");
 const maskId="eye_"+side,irisId="iris_"+side,mask=model.parts.find(p=>p.id===maskId);
 if(!mask?.mesh||mask.clip||mask.occlusion)throw Error("Eye mask must be independent");
 const users=id=>model.parts.filter(p=>p.clip?.masks.includes(id)||p.occlusion?.by.includes(id));
 const allowed=new Set(["iris","pupil","highlight"].map(r=>r+"_"+side));
 const direct=users(maskId);
 const validDirect=p=>allowed.has(p.id)&&!!p.mesh&&!p.occlusion&&!p.clip?.nested&&p.clip?.masks.length===1&&p.clip.masks[0]===maskId;
 if(!direct.length||direct.some(p=>!validDirect(p)))throw Error("Unsupported eye mask dependencies");
 const iris=direct.find(p=>p.id===irisId);
 const nested=iris?users(irisId):[];
 const validNested=p=>["pupil_"+side,"highlight_"+side].includes(p.id)&&!!p.mesh&&!p.occlusion&&p.clip?.nested===true&&p.clip.masks.length===1&&p.clip.masks[0]===irisId;
 if(nested.some(p=>!validNested(p)))throw Error("Unsupported eye mask dependencies");
 const consumers=[...direct,...nested];
 if(new Set(consumers.map(p=>p.id)).size!==consumers.length||consumers.some(p=>p.id!==irisId&&users(p.id).length))throw Error("Unsupported eye mask dependencies");
 const lashes=model.parts.filter(p=>["lash_","lash_lower_","lash_closed_","lash_smile_"].some(r=>p.id===r+side)&&p.mesh&&!p.clip&&!p.occlusion&&!users(p.id).length);
 return {mask:maskId,parts:[...consumers,...lashes].map(p=>p.id)};
}
// Explicit generator-only exception: the single mouth drawing has
// one additive 1D form field and a distinct horizontal speech lattice.
// Do not apply this to a lip stack, paired drawing, or arbitrary shared driver.
export function singleMouthSpeechRepair(model,id){
 const p=model.parts.find(p=>p.id===id),g=p?.warp2d;
 if(id!=="mouth"||!p?.mesh||p.deformer!=="mouthWarp"||!g||p.clip||p.occlusion||
    model.parts.some(q=>q.id!==id&&/^(?:mouth(?:_|$)|lip_|teeth(?:_|$)|tongue(?:_|$))/.test(q.id)))return false;
 if(g.parameter!=="ParamMouthOpenY"||g.parameterY!=="ParamMouthForm"||
    g.valuesX.join(",")!=="0,0.5,1"||g.valuesY.join(",")!=="-1,0,1"||g.keyforms2d.length!==9)return false;
 const x=model.parameters.find(v=>v.id===g.parameter),y=model.parameters.find(v=>v.id===g.parameterY);
 if(!x||!y||x.min!==0||x.max!==1||x.default!==0||y.min!==-1||y.max!==1||y.default!==0)return false;
 if((p.warps??[]).filter(w=>w.parameter===g.parameterY).length!==1||(p.warps??[]).some(w=>w.parameter===g.parameter))return false;
 return g.keyforms2d.every((f,i)=>f.offsets.length===p.mesh.vertices.length&&f.offsets.every((v,k)=>Number.isFinite(v)&&(!(i%3===0||Math.floor(i/3)===1||k%2===1)||v===0)));
}

export function localFoldRepairCandidate(model,id,parameter,triangle,strength,parameterY,adjacent=false,eyeSide,generatedKind){
 const part=model.parts.find(p=>p.id===id),param=model.parameters.find(p=>p.id===parameter);
 if(!part?.mesh||!param||!Number.isFinite(strength)||strength<=0||strength>=1||typeof adjacent!=="boolean")throw Error("Invalid repair target");
 if(eyeSide!==undefined){
  const group=eyeRepairGroup(model,eyeSide);
  // Only existing non-blink motion can be attenuated. Preserve the mask,
  // closing/smile fields and visibility bindings exactly as authored.
  const permitted=new Set(["ParamAngleX","ParamAngleY","ParamEyeBallX","ParamEyeBallY"]);
  if(!group.parts.includes(id)||!permitted.has(parameter)||parameterY!==undefined&&!permitted.has(parameterY))throw Error("Eye repair preserves mask and blink channels");
 }else if(part.clip||part.occlusion||model.parts.some(p=>p.clip?.masks.includes(id)||p.occlusion?.by.includes(id)))throw Error("Repair requires independent part");
 const mesh=part.mesh,n=mesh.vertices.length/2;
 if(!Number.isSafeInteger(n)||n<3||n>4096||mesh.indices.length>24576||mesh.indices.length%3||!Number.isSafeInteger(triangle)||triangle<0||triangle>=mesh.indices.length/3)throw Error("Invalid repair triangle");
 const speech=generatedKind==="singleMouthSpeech",interior=generatedKind==="faceInterior";
 if(generatedKind!==undefined&&!speech&&!interior||generatedKind!==undefined&&eyeSide!==undefined)throw Error("Invalid generated repair kind");
 if(speech&&(!singleMouthSpeechRepair(model,id)||parameter!==part.warp2d.parameter||parameterY!==part.warp2d.parameterY))throw Error("Repair requires independent generated speech grid");
 // A face plate with additional neck/breath/roll channels needs a
 // separate seam-aware repair. Do not alter it by this interior path.
 if(interior&&(id!=="face"||part.deformer!=="headDeformer"||parameterY!==undefined||!["ParamAngleX","ParamAngleY"].includes(parameter)||part.warp2d||
  (part.warps??[]).some(w=>!["ParamAngleX","ParamAngleY"].includes(w.parameter))))throw Error("Repair requires independent face interior");
 const matches=(part.warps??[]).filter(w=>w.parameter===parameter);
 const two=parameterY!==undefined,grid=part.warp2d,y=two?model.parameters.find(p=>p.id===parameterY):undefined;
 let old;
 if(two){
  if(!y||parameter===parameterY||!grid||grid.parameter!==parameter||grid.parameterY!==parameterY||!speech&&(part.warps??[]).some(w=>w.parameter===parameter||w.parameter===parameterY))throw Error("Select unambiguous existing 2D channel");
  old=grid;
 }else{
  if(matches.length!==1||grid&&(grid.parameter===parameter||grid.parameterY===parameter))throw Error("Select one existing 1D channel");
  old=matches[0];
 }
 const ids=mesh.indices.slice(triangle*3,triangle*3+3);
 const valid=i=>Number.isSafeInteger(i)&&i>=0&&i<n;
 if(ids.length!==3||new Set(ids).size!==3||ids.some(i=>!valid(i)))throw Error("Invalid repair vertices");
 const seed=new Set(ids),neighbors=new Set();
 if(adjacent){
  // One edge-sharing ring only. A vertex-only contact or another island
  // is not evidence that its authored motion should change.
  for(let k=0;k<mesh.indices.length;k+=3){
   const t=mesh.indices.slice(k,k+3);
   if(t.some(i=>!valid(i))||new Set(t).size!==3)throw Error("Invalid repair vertices");
   if(t.filter(i=>seed.has(i)).length>=2)for(const i of t)if(!seed.has(i))neighbors.add(i);
  }
  if(!neighbors.size||neighbors.size>61)throw Error("No bounded adjacent repair region");
 }
 const locked=new Set();
 if(interior){
  // Preserve the boundary of every indexed island, including the jaw
  // and any hidden ear/neck seam. Refuse non-manifold edge topology.
  const edges=new Map();
  for(let k=0;k<mesh.indices.length;k+=3){
   const t=mesh.indices.slice(k,k+3);
   if(t.some(i=>!valid(i))||new Set(t).size!==3)throw Error("Invalid repair vertices");
   for(let j=0;j<3;j++){
    const a=Math.min(t[j],t[(j+1)%3]),b=Math.max(t[j],t[(j+1)%3]),key=a*n+b;
    const count=(edges.get(key)??0)+1;
    if(count>2)throw Error("Non-manifold face repair");
    edges.set(key,count);
   }
  }
  for(const [key,count] of edges)if(count===1){locked.add(Math.floor(key/n));locked.add(key%n);}
 }
 const weights=Array.from({length:n},(_,i)=>locked.has(i)?0:seed.has(i)?1:neighbors.has(i)?.5:0);
 if(!weights.some(v=>v>0))throw Error("No editable repair vertices");
 const neutral=two?{[parameter]:param.default,[parameterY]:y.default}:{[parameter]:param.default};
 const next=partialKeyforms(old,neutral,"strength",strength,weights);
 if(JSON.stringify(old)===JSON.stringify(next))throw Error("No local motion to repair");
 const warps=two?part.warps:part.warps.map(w=>w===old?next:w);
 const warp2d=two?next:part.warp2d;
 const repaired={...part,warps,warp2d};
 return {candidate:{...model,parts:model.parts.map(p=>p===part?repaired:p)},vertices:[...ids,...[...neighbors].sort((a,b)=>a-b)].filter(i=>weights[i]>0),warps,warp2d};
}
// Conforming subdivision: each shared edge has one new vertex.
export function edgeSubdivision(mesh){
 const n=mesh.vertices.length/2;
 if(!Number.isInteger(n)||n<3||n>4096||mesh.uvs.length!==2*n||mesh.indices.length<3||mesh.indices.length%3||mesh.indices.length>6144||[...mesh.vertices,...mesh.uvs].some(v=>!Number.isFinite(v)))throw Error("Mesh refinement budget or attributes");
 const edges=[],lookup=new Map(),indices=[];
 const midpoint=(a,b)=>{
  const key=Math.min(a,b)+":"+Math.max(a,b);
  if(!lookup.has(key)){
   if(n+edges.length>=4096)throw Error("Refined vertex budget");
   lookup.set(key,n+edges.length);edges.push([Math.min(a,b),Math.max(a,b)]);
  }
  return lookup.get(key);
 };
 for(let i=0;i<mesh.indices.length;i+=3){
  const [a,b,c]=mesh.indices.slice(i,i+3);
  if([a,b,c].some(v=>!Number.isInteger(v)||v<0||v>=n)||new Set([a,b,c]).size!==3)throw Error("Invalid triangle");
  const v=mesh.vertices,area=(v[b*2]-v[a*2])*(v[c*2+1]-v[a*2+1])-(v[b*2+1]-v[a*2+1])*(v[c*2]-v[a*2]);
  if(!Number.isFinite(area)||Math.abs(area)<1e-10)throw Error("Degenerate triangle");
  const ab=midpoint(a,b),bc=midpoint(b,c),ca=midpoint(c,a);
  indices.push(a,ab,ca,ab,b,bc,ca,bc,c,ab,bc,ca);
 }
 return {mesh:{vertices:transferEdgeAttributes(mesh.vertices,n,edges),uvs:transferEdgeAttributes(mesh.uvs,n,edges),indices},edges};
}
export function transferEdgeAttributes(values,n,edges){
 if(values.length!==n*2||values.some(v=>!Number.isFinite(v)))throw Error("Keyform attribute mismatch");
 const result=values.slice();
 for(const [a,b] of edges){
  if(!Number.isInteger(a)||!Number.isInteger(b)||a<0||b<0||a>=n||b>=n)throw Error("Invalid source edge");
  result.push(values[2*a]*.5+values[2*b]*.5,values[2*a+1]*.5+values[2*b+1]*.5);
 }
 return result;
}

// Geometry certificate for repeat source-aware shape edits after subdivision.
// Conservative empty-margin removal: retain original triangles and vertices,
 // including every triangle whose UV AABB intersects even translucent pixels.
 // The two-pixel margin covers linear sampling and atlas edge duplication.
 export function hairEmptyMarginPlan(mesh,rgba,rect,atlasWidth,atlasHeight){
  const {x,y,w,h}=rect,n=mesh.vertices.length/2;
  if(![x,y,w,h,atlasWidth,atlasHeight].every(Number.isSafeInteger)||x<0||y<0||w<2||h<2||x+w+2>atlasWidth||y+h+2>atlasHeight||atlasWidth>4096||atlasHeight>4096||rgba.length!==w*h*4||
     !Number.isSafeInteger(n)||n<3||n>4096||mesh.uvs.length!==n*2||mesh.indices.length<3||mesh.indices.length%3||mesh.indices.length>24576)throw Error("Hair mesh or alpha budget");
  let left=w,top=h,right=-1,bottom=-1;
  for(let j=0;j<h;j++)for(let i=0;i<w;i++)if(rgba[(j*w+i)*4+3]!==0){left=Math.min(left,i);right=Math.max(right,i);top=Math.min(top,j);bottom=Math.max(bottom,j);}
  if(right<0)throw Error("Hair texture is empty");
  left-=2;top-=2;right+=3;bottom+=3;
  const points=[];
  for(let i=0;i<n;i++){
   const u=mesh.uvs[2*i]*atlasWidth-x,v=mesh.uvs[2*i+1]*atlasHeight-y;
   if(!Number.isFinite(u)||!Number.isFinite(v)||u<.5-1e-5||v<.5-1e-5||u>w-.5+1e-5||v>h-.5+1e-5)throw Error("Hair UV outside region");
   points.push([u,v]);
  }
  const kept=[],used=new Set();
  for(let i=0;i<mesh.indices.length;i+=3){
   const ids=mesh.indices.slice(i,i+3);
   if(ids.some(j=>!Number.isSafeInteger(j)||j<0||j>=n)||new Set(ids).size!==3)throw Error("Hair mesh index");
   const xs=ids.map(j=>points[j][0]),ys=ids.map(j=>points[j][1]);
   if(Math.max(...xs)<left||Math.min(...xs)>right||Math.max(...ys)<top||Math.min(...ys)>bottom)continue;
   kept.push(...ids);for(const id of ids)used.add(id);
  }
  if(!kept.length)throw Error("No visible hair triangles");
  const vertices=[...used].sort((a,b)=>a-b),remap=new Map(vertices.map((id,i)=>[id,i]));
  return {vertices,indices:kept.map(id=>remap.get(id)),removedTriangles:(mesh.indices.length-kept.length)/3,removedVertices:n-vertices.length};
 }
 export function rectangularCoverage(mesh,uv){
 const v=mesh.vertices,u=mesh.uvs,idx=mesh.indices,n=v.length/2,eps=1e-8;
 if(!Number.isInteger(n)||n<4||n>4096||u.length!==v.length||idx.length<6||idx.length%3||idx.length>24576||![uv.x,uv.y,uv.width,uv.height].every(Number.isFinite)||uv.width<=0||uv.height<=0)return false;
 const near=(a,b)=>Math.abs(a-b)<=eps,edges=new Map(),used=new Set(),coords=new Set();
 for(let i=0;i<n;i++){
  const x=v[i*2],y=v[i*2+1];
  if(!Number.isFinite(x)||!Number.isFinite(y)||x<-.5-eps||x>.5+eps||y<-.5-eps||y>.5+eps||!near(u[i*2],uv.x+(x+.5)*uv.width)||!near(u[i*2+1],uv.y+(.5-y)*uv.height))return false;
  const key=x.toFixed(10)+":"+y.toFixed(10);
  if(coords.has(key))return false;coords.add(key);
 }
 let area=0;
 for(let k=0;k<idx.length;k+=3){
  const [a,b,c]=idx.slice(k,k+3);
  if([a,b,c].some(i=>!Number.isInteger(i)||i<0||i>=n)||new Set([a,b,c]).size!==3)return false;
  const cross=(v[b*2]-v[a*2])*(v[c*2+1]-v[a*2+1])-(v[b*2+1]-v[a*2+1])*(v[c*2]-v[a*2]);
  if(!Number.isFinite(cross)||cross<=1e-10)return false;area+=cross*.5;
  for(const [i,j] of [[a,b],[b,c],[c,a]]){
   used.add(i);const key=Math.min(i,j)+":"+Math.max(i,j),e=edges.get(key);
   if(!e)edges.set(key,{i,j,count:1});
   else if(e.count!==1||e.i!==j||e.j!==i)return false;
   else e.count=2;
  }
 }
 if(used.size!==n||Math.abs(area-1)>eps)return false;
 // Positive oriented triangles with cancelling interior edges and a
 // single rectangular oriented boundary have coverage degree one.
 // Verify complete monotonic boundary intervals; reject holes, duplicate
 // faces, disconnected seams, reversed faces and T-junctions conservatively.
 const sides=[[],[],[],[]];
 for(const e of edges.values()){
  if(e.count===2)continue;
  const ax=v[e.i*2],ay=v[e.i*2+1],bx=v[e.j*2],by=v[e.j*2+1];
  if(near(ay,-.5)&&near(by,-.5)&&bx>ax)sides[0].push([ax,bx]);
  else if(near(ax,.5)&&near(bx,.5)&&by>ay)sides[1].push([ay,by]);
  else if(near(ay,.5)&&near(by,.5)&&bx<ax)sides[2].push([bx,ax]);
  else if(near(ax,-.5)&&near(bx,-.5)&&by<ay)sides[3].push([by,ay]);
  else return false;
 }
 return sides.every(side=>{
  side.sort((a,b)=>a[0]-b[0]);let end=-.5;
  for(const [lo,hi] of side){if(!near(lo,end)||hi<=lo)return false;end=hi;}
  return near(end,.5);
 });
}

// Advisory reference evidence. Never delete staged authoring resources.
export function rigResourceAudit(model){
 const nodes=new Map((model.deformers??[]).map(d=>[d.id,d])),reachable=new Set(),geometry=new Set(),referenced=new Set(),textures=new Set();
 const mark=id=>{if(typeof id==="string")referenced.add(id);};
 const refs=(node,target)=>{
  for(const b of node.bindings??[])target(b.parameter);
  for(const w of node.warps??[])target(w.parameter);
  if(node.warp2d){target(node.warp2d.parameter);target(node.warp2d.parameterY);}
  if(node.occlusion)target(node.occlusion.parameter);
  if(node.orderTrack)target(node.orderTrack.parameter);
 };
 const effect=id=>{if(typeof id==="string"){geometry.add(id);mark(id);}};
 const visit=id=>{while(id&&!reachable.has(id)&&nodes.has(id)){reachable.add(id);id=nodes.get(id).parent;}};
 for(const part of model.parts){visit(part.deformer);if(Number.isSafeInteger(part.texture?.index))textures.add(part.texture.index);refs(part,effect);}
 for(const chain of model.physicsChains??[])visit(chain.anchorDeformer);
 for(const node of nodes.values())refs(node,reachable.has(node.id)?effect:mark);
 for(const spring of model.physics??[]){
  for(const input of spring.inputs??(spring.input?[spring.input]:[]))effect(input.parameter);
  mark(spring.output?.parameter);
 }
 for(const chain of model.physicsChains??[])for(const segment of chain.segments)mark(segment.output?.parameter);
 for(const expression of model.expressions??[])for(const term of expression.parameters??[])mark(term.parameter);
 for(const groups of [model.motions??{},model.loops??{}])for(const clips of Object.values(groups))for(const clip of clips)for(const curve of clip.curves??[])mark(curve.parameter);
 const bounded=items=>({count:items.length,items:items.slice(0,24).map(x=>String(x).slice(0,128))});
 return {
  unreferencedParameters:bounded(model.parameters.map(p=>p.id).filter(id=>!referenced.has(id))),
  parametersWithoutGeometryOrPhysicsInput:bounded(model.parameters.map(p=>p.id).filter(id=>!geometry.has(id))),
  unreferencedTextures:bounded((model.textures??[]).map((_,i)=>i).filter(i=>!textures.has(i))),
  unattachedDeformers:bounded([...nodes.keys()].filter(id=>!reachable.has(id))),
  advisory:true
 };
}
// Read-only review; declared parameters are not proof of visible motion.
export function agentModelReviewPlan(model){
 const byId=new Map(model.parameters.map(p=>[p.id,p]));
 const cases=[],seen=new Set();
 const add=(name,requested)=>{
  const pose={};
  for(const [id,position] of Object.entries(requested)){
   const p=byId.get(id);if(!p||p.min===p.max)continue;
   pose[id]=position===-1?p.min:position===1?p.max:p.default+(position<0?p.default-p.min:p.max-p.default)*position;
   if(pose[id]===p.default)delete pose[id];
  }
  const k=JSON.stringify(Object.entries(pose).sort(([a],[b])=>a.localeCompare(b)));
  if(!seen.has(k)&&cases.length<12){seen.add(k);cases.push({name,pose});}
 };
 add("neutral",{});
 add("yaw_left",{ParamAngleX:-1});add("yaw_right",{ParamAngleX:1});
 add("pitch_up",{ParamAngleY:1});add("pitch_down",{ParamAngleY:-1});
 const digits=side=>model.parameters.filter(p=>new RegExp("^SbrFinger_(?:thumb|index|middle|ring|little)(?:_[123])?_"+side+"$").test(p.id)).map(p=>p.id);
 const limbs=["L","R"].filter(side=>["ParamArm","ParamElbow","ParamWrist","SbrWrist_","SbrHip_","SbrKnee_","SbrAnkle_"].some(prefix=>byId.has(prefix+side))||digits(side).length);
 if(!limbs.length){add("left_up",{ParamAngleX:-1,ParamAngleY:1});add("right_down",{ParamAngleX:1,ParamAngleY:-1});}
 add("blink",{ParamEyeLOpen:-1,ParamEyeROpen:-1});
 add("mouth_open",{ParamMouthOpenY:1});add("smile",{ParamMouthForm:1});
 add("body_turn",{ParamBodyAngleX:1,ParamBodyAngleZ:-1});
 // Prioritize actual limb motion over redundant head combinations when
 // the model declares those controls. Never exceed native preview budget.
 for(const side of limbs){
  add("limb_"+side.toLowerCase(),{["ParamArm"+side]:1,["ParamElbow"+side]:1,["ParamWrist"+side]:1,["SbrWrist_"+side]:1,["SbrHip_"+side]:.5,["SbrKnee_"+side]:1,["SbrAnkle_"+side]:.5,...Object.fromEntries(digits(side).map(id=>[id,1]))});
 }
 // Keep the existing 12-image budget, but spend the combined capture
 // on controls absent from isolated yaw/pitch/blink/mouth previews.
 add("combined",{ParamAngleX:.5,ParamAngleY:-.5,ParamAngleZ:.5,
  ParamEyeLOpen:-.65,ParamEyeLSmile:.5,ParamEyeBallX:-.5,ParamEyeBallY:.5,
  ParamBrowLY:.5,ParamBrowRY:-.5,ParamBrowLAngle:.5,ParamBrowRAngle:-.5,
  ParamMouthOpenY:.7,ParamMouthForm:.5,ParamBodyAngleY:.5,SbrBodyBalance:.5});
 // If isolated controls deduplicated, use the remaining slot for the
 // opposite wink and gaze rather than requesting extra images.
 add("opposite_expression",{ParamAngleX:-.5,ParamAngleZ:-.5,ParamEyeROpen:-.65,ParamEyeRSmile:.5,ParamEyeBallX:.5,ParamEyeBallY:-.5,ParamBrowRY:.5,ParamBrowLY:-.5,ParamBrowRAngle:.5,ParamBrowLAngle:-.5,ParamMouthForm:-.5});
 const counts={parts:model.parts.length,meshes:model.parts.filter(p=>p.mesh).length,vertices:model.parts.reduce((n,p)=>n+(p.mesh?.vertices.length??0)/2,0),triangles:model.parts.reduce((n,p)=>n+(p.mesh?p.mesh.indices.length/3:2),0),parameters:model.parameters.length,deformers:model.deformers?.length??0,springs:model.physics?.length??0,chains:model.physicsChains?.length??0,expressions:model.expressions?.length??0,textures:model.textures?.length??0};
 const roles=[["head",["ParamAngleX","ParamAngleY","ParamAngleZ"]],["blink",["ParamEyeLOpen","ParamEyeROpen","ParamEyeLSmile","ParamEyeRSmile"]],["gaze",["ParamEyeBallX","ParamEyeBallY"]],["brow",["ParamBrowLY","ParamBrowRY","ParamBrowLAngle","ParamBrowRAngle"]],["mouth",["ParamMouthOpenY","ParamMouthForm"]],["body",["ParamBodyAngleX","ParamBodyAngleY","ParamBodyAngleZ","SbrBodyBalance"]]];
 for(const side of limbs)roles.push(["limb_"+side.toLowerCase(),[...["ParamArm","ParamElbow","ParamWrist","SbrWrist_","SbrHip_","SbrKnee_","SbrAnkle_"].map(prefix=>prefix+side),...digits(side)]]);
 return {counts,channels:roles.map(([name,ids])=>({name,declared:ids.filter(id=>byId.has(id))})),cases};
}

// Bit-packed aligned alpha evidence; retain antialiased pixels, not just boxes.
export function sourceAlphaFootprint(rgba,width,height,minAlpha=1){
 if(!Number.isSafeInteger(minAlpha)||minAlpha<1||minAlpha>255)throw Error("Invalid alpha threshold");
 if(!Number.isSafeInteger(width)||!Number.isSafeInteger(height)||width<1||height<1||width>4096||height>4096||rgba.length!==width*height*4)throw Error("Invalid alpha source");
 const bits=new Uint8Array(Math.ceil(width*height/8));let count=0,solid=0;
 for(let i=0;i<width*height;i++){const a=rgba[i*4+3];if(a>=minAlpha){bits[i>>3]|=1<<(i&7);count++;if(a>=128)solid++;}}
 return {width,height,bits,count,solid};
}
// Sample the visible attachment end of a flexible source layer. The
// measured crop already includes transparency padding. Eight depth bands,
// four rows per band and at most 48 columns: no retained source RGBA.
export function bodyContactRole(role){return garmentSwayRole(role)||animalSwayKind(role)==="tail"||/^extra_body_thigh_[LR]$/.test(role);}
export function accessoryRootSamples(rgba,width,height,bbox,role){
 const {x,y,w,h}=bbox;
 if(![width,height,x,y,w,h].every(Number.isSafeInteger)||width<1||height<1||width>4096||height>4096||x<0||y<0||w<1||h<1||x+w>width||y+h>height||rgba.length!==width*height*4)throw Error("Invalid attachment sample source");
 if((!bodyContactRole(role)&&(!isFlexibleAccessory(role)||role.startsWith("extra_body_")))||h<16)return [];
 const up=animalSwayKind(role)==="ear",bands=[];
 for(let b=0;b<8;b++){
  const pixels=new Set();
  for(let r=0;r<4;r++){
   const d=Math.min(h-1,Math.floor((b+(r+.5)/4)*h/16));
   const row=up?y+h-1-d:y+d;
   for(let c=x;c<x+w;c+=Math.max(1,Math.floor(w/24))){
    const i=row*width+c;if(rgba[i*4+3]>=128)pixels.add(i);
   }
  }
  bands.push([...pixels]);
 }
 return bands;
}
// Rank only source-supported parent contact at the attachment end.
// A tie retains the existing role preference. Weak/missing evidence
// produces no recommendation. Lock a small root band only when the
// first bands consistently touch and subsequent measured bands release.
export function accessoryContact(bands,parents,maxAttached=4){
 if(bands.length!==8||![4,6].includes(maxAttached))return undefined;
 const root=bands.slice(0,4).flat(),unique=new Set(root);
 if(unique.size<8)return undefined;
 let best,score=0;
 for(const [role,mask] of parents){
  if(!mask||root.some(i=>!Number.isSafeInteger(i)||i<0||i>=mask.width*mask.height))continue;
  const count=points=>points.reduce((n,i)=>n+((mask.bits[i>>3]&(1<<(i&7)))?1:0),0);
  const fraction=count([...unique])/unique.size;
  if(fraction<.5||fraction<=score)continue;
  const coverage=bands.map(p=>p.length>=3?count(p)/p.length:-1);
  let attached=0;
  for(let k=0;k<maxAttached&&coverage[k]>=.75;k++)attached++;
  const released=attached+2<=coverage.length&&coverage.slice(attached,attached+2).every(v=>v>=0&&v<=.25);
  const lock=attached>=2&&released?attached/16:0;
  best={role,root:lock};score=fraction;
 }
 return best;
}
// Locate one unambiguous painted row inside the already confirmed root
// bands. Keep only four numbers, not the masks. A missing or split row
// does not prove contact; preserve the caller's existing fallback.
export function accessoryContactAnchor(bands,mask,bbox,root){
 if(!mask||bands.length!==8||!Number.isFinite(root)||root<.125||root>.375)return undefined;
 const {width,height,bits}=mask,{x,y,w,h}=bbox;
 if(![width,height,x,y,w,h].every(Number.isSafeInteger)||width<1||height<1||x<0||y<0||w<1||h<1||x+w>width||y+h>height||bits.length!==Math.ceil(width*height/8))return undefined;
 const step=Math.max(1,Math.floor(w/24)),rows=new Map();
 for(const i of bands.slice(0,Math.round(root*16)).flat()){
  if(!Number.isSafeInteger(i)||i<0||i>=width*height)return undefined;
  const col=i%width,row=Math.floor(i/width);
  if(col<x||col>=x+w||row<y||row>=y+h)return undefined;
  if(!(bits[i>>3]&(1<<(i&7))))continue;
  if(!rows.has(row))rows.set(row,new Set());
  rows.get(row).add(col);
 }
 for(const [row,cols] of rows){
  const xs=[...cols].sort((a,b)=>a-b);
  if(xs.length<3||xs.some((v,i)=>i>0&&v-xs[i-1]!==step))continue;
  const first=xs[0],last=xs.at(-1);
  // Verify the entire parent row even when child samples are sparse.
  let contiguous=true;
  for(let c=first;c<=last;c++){const i=row*width+c;if(!(bits[i>>3]&(1<<(i&7)))){contiguous=false;break;}}
  if(contiguous)return {x:xs[Math.floor(xs.length/2)]+.5,y:row+.5,minX:first+.5,maxX:last+.5};
 }
 return undefined;
}
export function sourceAlphaOverlap(part,mask){
 if(part.width!==mask.width||part.height!==mask.height||part.bits.length!==mask.bits.length)throw Error("Alpha canvas mismatch");
 let pixels=0;
 for(let i=0;i<part.bits.length;i++){let v=part.bits[i]&mask.bits[i];v=v-((v>>>1)&0x55);v=(v&0x33)+((v>>>2)&0x33);pixels+=(v+(v>>>4))&0x0f;}
 return {pixels,coverage:part.count?pixels/part.count:0};
}


// One rest-space correspondence shared by 1D and 2D transfers.
function transferGeometry(part,frame){
 const vertices=part.mesh.vertices.map((v,i)=>{
  const x=part.mesh.vertices[i-i%2],y=part.mesh.vertices[i-i%2+1];
  return i%2?frame[1]*x+frame[3]*y+frame[5]:frame[0]*x+frame[2]*y+frame[4];
 });
 if(!vertices.every(Number.isFinite))throw Error("Invalid transfer geometry");
 return {...part,deformer:undefined,bindings:undefined,warp2d:undefined,width:1,height:1,transform:{x:0,y:0},mesh:{...part.mesh,vertices}};
}
function motionTransferMap(source,target,mode,links,strength,frames){
 if(frames){source=transferGeometry(source,frames.source);target=transferGeometry(target,frames.target);}
 const sv=source.mesh.vertices,tv=target.mesh.vertices;
 const mapped=[];
 if(mode==="seam"){
  if(!links.length||links.length>64)throw Error("Seam link budget");
  const seen=new Set(),interpolated=links.some(l=>l.sourceEnd!==undefined||l.fraction!==undefined);
  const permitted=interpolated?suggestInterpolatedSeamLinks({...source,warp2d:undefined},{...target,warp2d:undefined}):[];
  for(const {source:si,target:ti,weight,sourceEnd,fraction} of links){
   if(!Number.isSafeInteger(si)||!Number.isSafeInteger(ti)||si<0||ti<0||si*2+1>=sv.length||ti*2+1>=tv.length||seen.has(ti)||!Number.isFinite(weight)||weight<=0||weight>1)throw Error("Invalid or duplicate seam link");
   seen.add(ti);
   const edge=sourceEnd!==undefined||fraction!==undefined;
   if(edge&&!permitted.some(l=>l.source===si&&l.target===ti&&l.sourceEnd===sourceEnd&&l.fraction===fraction&&l.sourceEnd!==undefined))throw Error("Unverified interpolated seam link");
   const sx=edge?sv[si*2]*(1-fraction)+sv[sourceEnd*2]*fraction:sv[si*2];
   const sy=edge?sv[si*2+1]*(1-fraction)+sv[sourceEnd*2+1]*fraction:sv[si*2+1];
   const dx=source.transform.x+sx*source.width-target.transform.x-tv[ti*2]*target.width;
   const dy=source.transform.y+sy*source.height-target.transform.y-tv[ti*2+1]*target.height;
   if(!Number.isFinite(dx)||!Number.isFinite(dy)||Math.hypot(dx,dy)>.05)throw Error("Seam vertices must already meet at rest");
   mapped.push({ti,ids:edge?[si,sourceEnd]:[si],weights:edge?[1-fraction,fraction]:[1],weight:weight*strength});
  }
 }else{
  if(links.length)throw Error("Surface mode does not take seam links");
  for(let ti=0;ti<tv.length/2;ti++){
   const x=tv[ti*2],y=tv[ti*2+1];let hit;
   for(let k=0;k<source.mesh.indices.length;k+=3){
    const ids=source.mesh.indices.slice(k,k+3),[i,j,l]=ids.map(v=>v*2);
    const bx=sv[j]-sv[i],by=sv[j+1]-sv[i+1],cx=sv[l]-sv[i],cy=sv[l+1]-sv[i+1],det=bx*cy-by*cx;
    if(!Number.isFinite(det)||det<=1e-10)throw Error("Invalid source triangle");
    const u=((x-sv[i])*cy-(y-sv[i+1])*cx)/det,v=(bx*(y-sv[i+1])-by*(x-sv[i]))/det;
    if(u>=-1e-9&&v>=-1e-9&&u+v<=1+1e-9){
     const weights=[Math.max(0,1-u-v),Math.max(0,u),Math.max(0,v)],sum=weights.reduce((a,b)=>a+b,0);
     hit={ti,ids,weights:weights.map(w=>w/sum),weight:strength};break;
    }
   }
   if(!hit)throw Error("Target vertex outside source surface");
   mapped.push(hit);
  }
 }
 return mapped;
}
function blendTransferredOffsets(source,target,mode,mapped,sourceOffsets,offsets,frames){
  for(const {ti,ids,weights,weight} of mapped){
   if(frames){
    const x=ids.reduce((sum,si,i)=>sum+sourceOffsets[si*2]*weights[i],0),y=ids.reduce((sum,si,i)=>sum+sourceOffsets[si*2+1]*weights[i],0);
    const a=frames.source,b=frames.target,dx=a[0]*x+a[2]*y,dy=a[1]*x+a[3]*y,det=b[0]*b[3]-b[1]*b[2];
    const u=(b[3]*dx-b[2]*dy)/det,v=(-b[1]*dx+b[0]*dy)/det;
    for(const [axis,value] of [u,v].entries()){
     const j=ti*2+axis;offsets[j]=weight===1?value:offsets[j]+weight*(value-offsets[j]);
    }
   }else for(let axis=0;axis<2;axis++){
    let v=ids.reduce((sum,si,i)=>sum+sourceOffsets[si*2+axis]*weights[i],0);
    if(mode==="seam")v*=axis?source.height/target.height:source.width/target.width;
    const j=ti*2+axis;offsets[j]=weight===1?v:offsets[j]+weight*(v-offsets[j]);
   }
  }
}
// Bounded one-channel motion transfer. No inferred semantic correspondence,
// hidden pixels, live glue constraints or extrapolation outside source triangles.
export function transferPartMotion(source,target,parameter,neutral,mode,links,strength,replace,frames){
 const plain=p=>p.mesh&&p.mesh.vertices.length>=6&&p.mesh.vertices.length<=1250&&p.mesh.indices.length<=3456&&p.width>0&&p.height>0&&!p.warp2d&&!p.bindings?.length&&(frames||((p.transform.rotation??0)===0&&(p.transform.scaleX??1)===1&&(p.transform.scaleY??1)===1));
 if(source.id===target.id||!plain(source)||!plain(target)||(!frames&&source.deformer!==target.deformer)||!Number.isFinite(neutral)||!Number.isFinite(strength)||strength<=0||strength>1||typeof replace!=="boolean"||!Array.isArray(links)||!["seam","surface"].includes(mode))throw Error("Incompatible motion transfer");
 const src=source.warps?.filter(w=>w.parameter===parameter)??[],dst=target.warps?.filter(w=>w.parameter===parameter)??[];
 if(src.length!==1||dst.length>1||dst.length&&!replace)throw Error("Select source channel and explicitly replace existing motion");
 const a=src[0],b=dst[0],sv=source.mesh.vertices,tv=target.mesh.vertices;
 function valid(w,n){
  return w.keyforms.length>=2&&w.keyforms.length<=128&&w.keyforms.every((f,i)=>Number.isFinite(f.value)&&(!i||f.value>w.keyforms[i-1].value)&&f.offsets.length===n&&f.offsets.every(Number.isFinite))&&w.keyforms.some(f=>f.value===neutral&&f.offsets.every(v=>v===0));
 }
 if(!valid(a,sv.length)||b&&!valid(b,tv.length))throw Error("Transfer requires valid authored stops and zero neutral");
 // Union preserves every original target breakpoint and every source
 // breakpoint. Piecewise-linear blending stays exact between those stops.
 const stops=[...new Set([...a.keyforms.map(f=>f.value),...(b?.keyforms.map(f=>f.value)??[])])].sort((x,y)=>x-y);
 if(stops.length>128||stops.length*tv.length>160000)throw Error("Transfer work budget");
 const sample=(frames,value)=>{
  const exact=frames.find(f=>f.value===value);
  if(exact)return exact.offsets;
  if(value<frames[0].value)return frames[0].offsets;
  if(value>frames.at(-1).value)return frames.at(-1).offsets;
  const i=frames.findIndex(f=>f.value>value),lo=frames[i-1],hi=frames[i],t=(value-lo.value)/(hi.value-lo.value);
  return lo.offsets.map((v,j)=>v+(hi.offsets[j]-v)*t);
 };
 const mapped=motionTransferMap(source,target,mode,links,strength,frames);
 const keyforms=stops.map(value=>{
  const sourceOffsets=sample(a.keyforms,value);
  const offsets=b?sample(b.keyforms,value).slice():tv.map(()=>0);
  blendTransferredOffsets(source,target,mode,mapped,sourceOffsets,offsets,frames);
  return {value,offsets};
 });
 const next={parameter,keyforms},warps=b?(target.warps??[]).map(w=>w===b?next:w):[...(target.warps??[]),next];
 if(!attachmentGradientSafe(target.mesh,warps))throw Error("Transfer exceeds combined deformation budget");
 return warps;
}

// Existing row-major bilinear warp semantics, with exact authored cells
// returned directly. No extrapolation and no mutation of input offsets.
function gridSample(grid,x,y){
 const bracket=(values,v)=>{
  if(v<=values[0])return [0,0,0];
  const last=values.length-1;
  if(v>=values[last])return [last,last,0];
  const hi=values.findIndex(n=>n>=v);
  if(values[hi]===v)return [hi,hi,0];
  return [hi-1,hi,(v-values[hi-1])/(values[hi]-values[hi-1])];
 };
 const [i,j,u]=bracket(grid.valuesX,x),[k,l,v]=bracket(grid.valuesY,y),w=grid.valuesX.length;
 const a=grid.keyforms2d[k*w+i].offsets;
 if(i===j&&k===l)return a;
 const b=grid.keyforms2d[k*w+j].offsets,c=grid.keyforms2d[l*w+i].offsets,d=grid.keyforms2d[l*w+j].offsets;
 return a.map((z,n)=>{const top=z+(b[n]-z)*u,bot=c[n]+(d[n]-c[n])*u;return top+(bot-top)*v;});
}
export function transferPartGridMotion(source,target,neutral,mode,links,strength,replace,frames){
 const a=source.warp2d,b=target.warp2d;
 const plain=p=>p.mesh&&p.mesh.vertices.length>=6&&p.mesh.vertices.length<=1250&&p.mesh.indices.length<=3456&&p.width>0&&p.height>0&&!p.bindings?.length&&(frames||((p.transform.rotation??0)===0&&(p.transform.scaleX??1)===1&&(p.transform.scaleY??1)===1));
 if(!a||a.parameter===a.parameterY||source.id===target.id||!plain(source)||!plain(target)||(!frames&&source.deformer!==target.deformer)||!Array.isArray(links)||!["seam","surface"].includes(mode)||!Number.isFinite(strength)||strength<=0||strength>1||typeof replace!=="boolean"||b&&(!replace||b.parameter!==a.parameter||b.parameterY!==a.parameterY))throw Error("Incompatible 2D motion transfer");
 const nx=neutral[a.parameter],ny=neutral[a.parameterY],sv=source.mesh.vertices,tv=target.mesh.vertices;
 const axis=vs=>Array.isArray(vs)&&vs.length>=2&&vs.length<=128&&vs.every((v,i)=>Number.isFinite(v)&&(!i||v>vs[i-1]));
 const valid=(g,n)=>axis(g.valuesX)&&axis(g.valuesY)&&g.valuesX.includes(nx)&&g.valuesY.includes(ny)&&g.keyforms2d.length===g.valuesX.length*g.valuesY.length&&g.keyforms2d.length<=128&&g.keyforms2d.every(f=>f.offsets.length===n&&f.offsets.every(Number.isFinite))&&gridSample(g,nx,ny).every(v=>v===0);
 if(!Number.isFinite(nx)||!Number.isFinite(ny)||!valid(a,sv.length)||b&&!valid(b,tv.length))throw Error("Grid transfer requires valid authored lattice and zero neutral");
 const union=(x,y)=>[...new Set([...x,...(y??[])])].sort((u,v)=>u-v);
 const valuesX=union(a.valuesX,b?.valuesX),valuesY=union(a.valuesY,b?.valuesY),count=valuesX.length*valuesY.length;
 if(count>128||count*tv.length>160000)throw Error("Transfer work budget");
 const mapped=motionTransferMap(source,target,mode,links,strength,frames);
 const keyforms2d=valuesY.flatMap(y=>valuesX.map(x=>{
  const offsets=b?gridSample(b,x,y).slice():tv.map(()=>0);
  blendTransferredOffsets(source,target,mode,mapped,gridSample(a,x,y),offsets,frames);
  return {offsets};
 }));
 // A bilinear interpolation is a convex mixture of its corners. The same
 // per-triangle gradient bound applies to the grid plus existing 1D warps.
 if(!attachmentGradientSafe(target.mesh,[...(target.warps??[]),{keyforms:keyforms2d}]))throw Error("Transfer exceeds combined deformation budget");
 return {parameter:a.parameter,parameterY:a.parameterY,valuesX,valuesY,keyforms2d};
}

/** Exact, mutually unique boundary vertex candidates in shared parent space.
 * Does not weld geometry or guess a correspondence across visible gaps. */
function seamBoundary(p){
  const m=p.mesh,t=p.transform,n=(m?.vertices.length??0)/2;
  if(!m||!Number.isInteger(n)||n<3||n>625||m.indices.length<3||m.indices.length>3456||m.indices.length%3||!m.vertices.every(Number.isFinite)||![p.width,p.height,t?.x,t?.y].every(Number.isFinite)||p.width<=0||p.height<=0||p.warp2d||p.bindings?.length||(t.rotation??0)!==0||(t.scaleX??1)!==1||(t.scaleY??1)!==1)throw Error("Incompatible seam geometry");
  const edges=new Map();
  for(let k=0;k<m.indices.length;k+=3){
   const tri=m.indices.slice(k,k+3);
   if(new Set(tri).size!==3||tri.some(i=>!Number.isSafeInteger(i)||i<0||i>=n))throw Error("Invalid seam triangle");
   for(let j=0;j<3;j++){const a=tri[j],b=tri[(j+1)%3],key=Math.min(a,b)+":"+Math.max(a,b);const old=edges.get(key);
    if(!old)edges.set(key,{a,b,count:1});else{if(old.count!==1||old.a!==b||old.b!==a)throw Error("Ambiguous seam topology");old.count++;}
   }
  }
  const ids=new Set();for(const e of edges.values())if(e.count===1){ids.add(e.a);ids.add(e.b);}
  return {points:[...ids].sort((a,b)=>a-b).map(i=>({i,x:t.x+m.vertices[2*i]*p.width,y:t.y+m.vertices[2*i+1]*p.height})),edges:[...edges.values()].filter(e=>e.count===1)};
}
export function suggestSeamLinks(source,target,frames){
 if(frames){source=transferGeometry(source,frames.source);target=transferGeometry(target,frames.target);}
 if(source.id===target.id||source.deformer!==target.deformer)throw Error("Select distinct mesh siblings");
 const a=seamBoundary(source).points,b=seamBoundary(target).points,near=(p,q)=>Math.hypot(p.x-q.x,p.y-q.y)<=.025,links=[];
 for(const q of b){
  const hits=a.filter(p=>near(p,q));if(hits.length!==1)continue;
  const p=hits[0];if(b.filter(v=>near(p,v)).length!==1)continue;
  links.push({source:p.i,target:q.i,weight:1});
 }
 if(!links.length||links.length>64)throw Error("No unique matching boundary or seam link budget");
 return links;
}
/** Extend unique exact matches across complete contiguous target
 * boundary subdivisions. Never extrapolate or join disconnected islands. */
export function suggestInterpolatedSeamLinks(source,target,frames){
 if(frames){source=transferGeometry(source,frames.source);target=transferGeometry(target,frames.target);}
 const exact=suggestSeamLinks(source,target),a=seamBoundary(source),b=seamBoundary(target);
 const matched=new Map(exact.map(l=>[l.source,l.target])),used=new Set(exact.map(l=>l.target));
 const ap=new Map(a.points.map(p=>[p.i,p])),bp=new Map(b.points.map(p=>[p.i,p]));
 const key=(i,j)=>Math.min(i,j)+":"+Math.max(i,j);
 const targetEdges=new Set(b.edges.map(e=>key(e.a,e.b))),proposals=new Map(),ambiguous=new Set();
 const project=(q,u,v)=>{
  const dx=v.x-u.x,dy=v.y-u.y,len2=dx*dx+dy*dy;
  if(len2<=.05*.05)return null;
  const fraction=((q.x-u.x)*dx+(q.y-u.y)*dy)/len2;
  const distance=Math.hypot(q.x-u.x-fraction*dx,q.y-u.y-fraction*dy);
  return {fraction,distance,length:Math.sqrt(len2)};
 };
 for(const edge of a.edges){
  const first=matched.get(edge.a),last=matched.get(edge.b);
  if(first===undefined||last===undefined||first===last)continue;
  const u=ap.get(edge.a),v=ap.get(edge.b),chain=[{i:first,fraction:0},{i:last,fraction:1}];
  for(const q of b.points){
   if(used.has(q.i))continue;
   const hit=project(q,u,v);
   if(hit&&hit.distance<=.025&&hit.fraction*hit.length>.025&&(1-hit.fraction)*hit.length>.025)chain.push({i:q.i,fraction:hit.fraction});
  }
  if(chain.length<3)continue;
  chain.sort((x,y)=>x.fraction-y.fraction);
  if(chain.some((p,i)=>i>0&&(!targetEdges.has(key(p.i,chain[i-1].i))||Math.hypot(bp.get(p.i).x-bp.get(chain[i-1].i).x,bp.get(p.i).y-bp.get(chain[i-1].i).y)<=.025)))continue;
  for(const point of chain.slice(1,-1)){
   const q=bp.get(point.i);
   const hits=a.edges.filter(e=>{const h=project(q,ap.get(e.a),ap.get(e.b));return h&&h.distance<=.025&&h.fraction>=0&&h.fraction<=1;});
   if(hits.length!==1||proposals.has(point.i)){ambiguous.add(point.i);continue;}
   proposals.set(point.i,{source:edge.a,sourceEnd:edge.b,fraction:point.fraction,target:point.i,weight:1});
  }
 }
 const links=[...exact,...[...proposals.values()].filter(l=>!ambiguous.has(l.target))].sort((a,b)=>a.target-b.target);
 if(links.length>64)throw Error("Interpolated seam link budget");
 return links;
}
/** Graph-distance brush on actual triangle edges. Disconnected or distant
 * islands remain unchanged even when they overlap the brush in screen space. */
export function connectedMotionBrushWeights(mesh,point,radius,lockRoot=false){
 const p=mesh.vertices,idx=mesh.indices;
 // Reuse existing input/point/radius validation, including root lock semantics.
 motionBrushWeights(p,point,radius,false);
 const n=p.length/2;
 if(typeof lockRoot!=="boolean"||!Array.isArray(idx)||idx.length<3||idx.length>24576||idx.length%3)throw Error("Invalid brush topology");
 const graph=Array.from({length:n},()=>new Map());
 for(let k=0;k<idx.length;k+=3){
  const tri=idx.slice(k,k+3);
  if(new Set(tri).size!==3||tri.some(i=>!Number.isSafeInteger(i)||i<0||i>=n))throw Error("Invalid brush triangle");
  for(let j=0;j<3;j++){const a=tri[j],b=tri[(j+1)%3],d=Math.hypot(p[2*a]-p[2*b],p[2*a+1]-p[2*b+1]);if(!Number.isFinite(d)||d<=1e-12)throw Error("Degenerate brush edge");graph[a].set(b,d);graph[b].set(a,d);}
 }
 if(!graph[point].size)throw Error("Brush point has no connected triangles");
 const dist=new Float64Array(n);dist.fill(Infinity);dist[point]=0;
 const visited=new Uint8Array(n);
 // Bounded 4096 vertices, early stop at brush radius, no heap allocation per edge.
 for(let step=0;step<n;step++){
  let u=-1,best=radius;
  for(let i=0;i<n;i++)if(!visited[i]&&dist[i]<best){best=dist[i];u=i;}
  if(u<0)break;visited[u]=1;
  for(const [v,d] of graph[u])if(!visited[v]&&best+d<dist[v]&&best+d<radius)dist[v]=best+d;
 }
 const weights=Array.from(dist,(d,i)=>{const u=Math.max(0,1-d/radius);return lockRoot&&Math.abs(p[i*2+1]-.5)<1e-8?0:u*u*(3-2*u);});
 if(!weights.some(w=>w>0))throw Error("No editable vertices in connected brush");
 return weights;
}
