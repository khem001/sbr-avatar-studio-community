/* SBR Advanced Mesh Engine v3: project-owned WebGL1, no external runtime. */
(function(root){
"use strict";
const clamp=(v,a,b)=>Math.max(a,Math.min(b,Number.isFinite(v)?v:a));
const limits=[[-30,30],[-25,25],[-25,25],[0,1],[0,1],[0,1],[0,1],[-1,1],[-1,1],[-1,1],[-1,1],[0,1],[0,1]];
function pose(p){return limits.map(([a,b],i)=>clamp(Number.isFinite(p[i])?p[i]:0,a,b));}
function sameValues(a,b){return a===b||(a!==null&&b!==null&&a.length===b.length&&a.every((v,i)=>v===b[i]));}
function grid(n=4){const uv=[],indices=[];for(let y=0;y<=n;y++)for(let x=0;x<=n;x++)uv.push(x/n,y/n);for(let y=0;y<n;y++)for(let x=0;x<n;x++){const a=y*(n+1)+x,b=a+1,c=a+n+1,d=c+1;indices.push(a,b,c,b,d,c);}return {uv:new Float32Array(uv),indices:new Uint16Array(indices)};}
const params=["yaw","pitch","roll","blinkL","blinkR","jaw","smile","gazeX","gazeY","browL","browR","pucker","funnel"];
function resolution(kind,quality=1){const detail=/^(face|mouth|eye|iris|hair)/.test(kind);return quality===0?4:quality===2?(detail?12:6):(detail?8:4);}
function paramValue(p,name,custom=null){const i=params.indexOf(name);return i<0?(custom?.get(name)??0):clamp(p[i]/(i<3?limits[i][1]:1),-1,1);}
function customDefinitions(manifest){
 const defs=manifest&&manifest.parameters!==undefined?manifest.parameters:[],names=new Set(params);
 if(!Array.isArray(defs)||defs.length>147||(defs.length&&manifest.version<8))throw Error("parameter budget");
 for(const d of defs){if(!d||typeof d.id!=="string"||!/^cp_[A-Za-z][A-Za-z0-9_-]{0,35}$/.test(d.id)||names.has(d.id)||typeof d.source!=="string"||(d.source&&!params.includes(d.source))||!Number.isFinite(d.gain)||Math.abs(d.gain)>1)throw Error("custom parameter");names.add(d.id);}
 if(manifest)for(const l of manifest.layers){if(l.keyforms)for(const c of l.keyforms)if(!names.has(c.param))throw Error("parameter reference");if(l.pairKeyform&&(!names.has(l.pairKeyform.a)||!names.has(l.pairKeyform.b)))throw Error("pair parameter reference");}
 return {defs,names};
}
function customValues(defs,p,overrides,out=new Map()){
 out.clear();for(let i=0;i<defs.length;i++){const d=defs[i],v=overrides&&overrides[i];out.set(d.id,Number.isFinite(v)?clamp(v,-1,1):d.source?clamp(paramValue(p,d.source)*d.gain,-1,1):0);}return out;
}
function sample(keys,v,k){if(v<=keys[0].at)return keys[0].offsets[k];for(let i=1;i<keys.length;i++){const b=keys[i],a=keys[i-1];if(v<=b.at){const f=(v-a.at)/(b.at-a.at);return a.offsets[k]+(b.offsets[k]-a.offsets[k])*f;}}return keys[keys.length-1].offsets[k];}
// Analytic damped oscillator for a constant goal during this interval.
// Kept standalone in both renderer bundles; parity is checked by tests.
function spring(state,goal,dt,stiff=85,damp=9){
 if(!Number.isFinite(goal)||!Number.isFinite(dt)||dt<=0||!Number.isFinite(stiff)||stiff<=0||!Number.isFinite(damp)||damp<0)return state;
 goal=Math.max(-18,Math.min(18,goal));dt=Math.min(dt,.1);
 if(!Number.isFinite(state.x)||!Number.isFinite(state.v)){state.x=goal;state.v=0;return state;}
 const z=state.x-goal,v=state.v,a=damp*.5,disc=stiff-a*a,e=Math.exp(-a*dt);
 let c,s;
 if(disc>1e-7){const w=Math.sqrt(disc);c=Math.cos(w*dt);s=Math.sin(w*dt)/w;}
 else if(disc< -1e-7){const w=Math.sqrt(-disc);c=Math.cosh(w*dt);s=Math.sinh(w*dt)/w;}
 else{c=1;s=dt;}
 const x=goal+e*(z*c+(v+a*z)*s),velocity=e*(v*c-(a*v+stiff*z)*s);
 state.x=Math.max(-18,Math.min(18,x));state.v=velocity;
 if((state.x>=18&&state.v>0)||(state.x<=-18&&state.v<0))state.v=0;
 if(Math.abs(goal-state.x)<=.03&&Math.abs(state.v)<=.03){state.x=goal;state.v=0;}
 return state;
}
function pairCorner(pair,a,b){if(!pair||!a||!b)return null;return pair.corners.find(c=>c.x===Math.sign(a)&&c.y===Math.sign(b))||null;}
function validatePair(pair,count){if(!pair||typeof pair.a!=="string"||typeof pair.b!=="string"||pair.a===pair.b||!Array.isArray(pair.corners)||pair.corners.length<1||pair.corners.length>4)throw Error("pair schema");const seen=new Set();for(const c of pair.corners){const id=c.x+":"+c.y;if(![-1,1].includes(c.x)||![-1,1].includes(c.y)||seen.has(id)||!Array.isArray(c.offsets)||c.offsets.length!==count||c.offsets.some(v=>!Number.isFinite(v)||Math.abs(v)>40))throw Error("pair corner");for(const [axis,sign] of [[pair.a,c.x],[pair.b,c.y]]){const idx=params.indexOf(axis);if(sign<0&&idx>=0&&!(idx<3||idx>=7&&idx<=10))throw Error("pair unsigned axis");}seen.add(id);}return pair.corners.length*count;}
function deform(l,uv,p,hair,out,custom=null){
 const [yaw,pitch,roll,bl,br,jaw,smile,gx,gy,bL,bR,pucker,funnel]=p,kind=l.kind,head=kind!=="body"&&kind!=="neck",r=roll*Math.PI/180*(head?1:.14),co=Math.cos(r),si=Math.sin(r),cx=l.x+l.w*.5,cy=l.y+l.h*.5;
 const authored=l.authoredMotion===true;
 const pair=l.pairKeyform,pa=pair?paramValue(p,pair.a,custom):0,pb=pair?paramValue(p,pair.b,custom):0,corner=pairCorner(pair,pa,pb),weight=Math.abs(pa*pb);
 for(let k=0;k<uv.length;k+=2){const u=uv[k],v=uv[k+1];let x=l.x+u*l.w,y=l.y+v*l.h;
 if(!authored&&kind==="mouth"){x=cx+(x-cx)*clamp(1+smile*.24-pucker*.42-funnel*.18,.55,1.3);y=cy+(y-cy)*(.045+.955*clamp(jaw+funnel*.25,0,1))-smile*2;}
 if(!authored&&/^(eye|iris)[LR]$/.test(kind)){const blink=kind.endsWith("L")?bl:br;if(kind.startsWith("iris")){x+=gx*2;y+=gy*1.2;}y=cy+(y-cy)*Math.max(.035,1-blink);}
 if(!authored&&(kind==="browL"||kind==="browR"))y-=(kind.endsWith("L")?bL:bR)*5;
 if(!authored&&kind==="face"){x+=yaw*.17*Math.sin(Math.PI*u)*Math.sin(Math.PI*v);y+=jaw*4*v*v;}
 if(l.physics||(!authored&&(kind==="hairBack"||kind==="hairFront"))){const weight=l.physics?l.physics.weight:1;x+=hair*weight*v*v;y+=Math.abs(hair*weight)*.10*v*v;}
 if(l.keyforms)for(const channel of l.keyforms){const val=paramValue(p,channel.param,custom);x+=sample(channel.keys,val,k);y+=sample(channel.keys,val,k+1);}
 if(corner){x+=weight*corner.offsets[k];y+=weight*corner.offsets[k+1];}
 if(authored){out[k]=x;out[k+1]=y;continue;}
 if(head){x=130+(x-130)*(1-Math.abs(yaw)*.003)+yaw*.22;y+=pitch*.18;}
 const py=head?155:285,dx=x-130,dy=y-py;out[k]=130+co*dx-si*dy;out[k+1]=py+si*dx+co*dy;
 }return out;
}
// Cache only inputs that affect the actual deformation. Immutable authored layer
// properties are fixed for the lifetime of a mount; mesh identity invalidates LOD.
// Deformer chains are conservatively recomputed once each frame.
function geometryInputs(layer){
 const kind=layer.kind,head=kind!=="body"&&kind!=="neck",indices=new Set([2]);
 if(layer.authoredMotion===true)return {indices:[],channels:[...new Set([...(layer.keyforms||[]).map(c=>c.param),...(layer.pairKeyform?[layer.pairKeyform.a,layer.pairKeyform.b]:[])])],hair:!!layer.physics};
 if(head){indices.add(0);indices.add(1);}
 if(kind==="mouth")for(const i of [5,6,11,12])indices.add(i);
 if(/^(eye|iris)[LR]$/.test(kind)){indices.add(kind.endsWith("L")?3:4);if(kind.startsWith("iris")){indices.add(7);indices.add(8);}}
 if(kind==="browL")indices.add(9);if(kind==="browR")indices.add(10);
 if(kind==="face")indices.add(5);
 return {indices:[...indices],channels:[...new Set([...(layer.keyforms||[]).map(c=>c.param),...(layer.pairKeyform?[layer.pairKeyform.a,layer.pairKeyform.b]:[])])],hair:kind==="hairBack"||kind==="hairFront"||!!layer.physics};
}
function cachedGeometry(layer,p,custom,frame,transform){
 let c=layer.geometryCache;
 if(!c){const inputs=geometryInputs(layer);c=layer.geometryCache={inputs,mesh:null,frame:-1,points:null,values:new Float64Array(inputs.indices.length+inputs.channels.length+(inputs.hair?1:0)),hit:false};}
 const sameMesh=c.mesh===layer.mesh;
 if(sameMesh&&c.frame===frame){c.hit=true;return c;}
 let same=sameMesh&&!layer.deformer,j=0;
 for(const i of c.inputs.indices){const v=p[i];if(c.values[j]!==v)same=false;c.values[j++]=v;}
 for(const name of c.inputs.channels){const v=paramValue(p,name,custom);if(c.values[j]!==v)same=false;c.values[j++]=v;}
 if(c.inputs.hair){const v=layer.spring.x;if(c.values[j]!==v)same=false;c.values[j++]=v;}
 c.frame=frame;c.hit=same;
 if(same)return c;
 c.mesh=layer.mesh;
 if(!c.points||c.points.length!==layer.mesh.uv.length)c.points=new Float32Array(layer.mesh.uv.length);
 deform(layer,layer.mesh.uv,p,layer.spring.x,c.points,custom);
 if(layer.deformer)transform(layer,c.points);
 return c;
}
// One bounded position buffer; each layer owns a stable aligned byte range.
function positionSlots(layers,maxVertices=10816){
 let bytes=0;const slots=[];
 for(const l of layers){
  const size=l.mesh.uv.byteLength;
  if(!Number.isSafeInteger(size)||size<24||size>1352||size%8!==0||bytes+size>maxVertices*8)throw Error("position budget");
  slots.push({offset:bytes,capacity:size,uploaded:false});bytes+=size;
 }
 return {slots,bytes};
}
function needsPositionUpload(slot,geometry){return !slot.uploaded||!geometry.hit;}
function camera(mode,stream,z,x,y){const f={full:1,waist:.86,bust:.65,face:.49}[mode]||1,zoom=clamp(z,50,350)/100;if(stream)return [-24,-23,308,330*f+30];const w=260*f/zoom,h=330*f/zoom;return [(260-w)/2-clamp(x,-100,100)*w/100,-clamp(y,-100,100)*h/100,w,h];}
function demo(doc){
 const specs=[
 ["body",48,169,164,161,"M8 161L15 47Q24 15 56 8L82 30 108 8Q140 15 149 47L156 161Z","#36364c","M35 28L63 87 52 109 75 161M129 28L101 87 112 109 89 161","#b1a1c7"],
 ["hairBack",47,7,166,227,"M9 105Q0 12 83 3Q162 3 157 102L165 222 132 209 105 225 83 189 60 225 30 208 2 222Z","#323243","M22 65Q12 137 20 193M144 65Q154 137 145 193","#66657c"],
 ["neck",99,146,62,55,"M3 0H59V40Q31 62 3 40Z","#d5a290",null,null],
 ["face",68,34,124,148,"M2 40Q6 4 62 4Q118 4 122 40L114 93Q106 128 62 145Q18 128 10 93Z","#f1c8b5","M63 80L57 99 64 102","#be897d"],
 ["eyeL",81,99,37,17,"M1 8Q18 -6 36 8Q18 22 1 8Z","#fff3ec","M1 8Q18 -6 36 8","#302b3e"],
 ["eyeR",142,99,37,17,"M1 8Q18 -6 36 8Q18 22 1 8Z","#fff3ec","M1 8Q18 -6 36 8","#302b3e"],
 ["irisL",94,99,11,17,"M5.5 1C13 1 13 16 5.5 16C-2 16 -2 1 5.5 1Z","#665aa8",null,null],
 ["irisR",155,99,11,17,"M5.5 1C13 1 13 16 5.5 16C-2 16 -2 1 5.5 1Z","#665aa8",null,null],
 ["browL",80,85,38,11,null,null,"M2 8Q18 0 36 8","#48333c"],
 ["browR",142,85,38,11,null,null,"M2 8Q18 0 36 8","#48333c"],
 ["mouth",117,139,26,24,"M1 4Q13 -1 25 4Q23 23 13 23Q3 23 1 4Z","#7f3c50","M5 5Q13 3 21 5","#f4d7c9"],
 ["hairFront",49,4,162,113,"M4 99Q-2 13 57 5Q116 -6 143 29Q161 54 155 103L139 93 124 45 99 88 107 42 73 91 82 43 43 93 36 72 21 105Z","#37354b","M21 64Q31 20 73 14M77 15Q119 12 137 41","#77738f"]
 ];return specs.map(([kind,x,y,w,h,path,fill,line,stroke])=>{const c=doc.createElement("canvas");c.width=w*4;c.height=h*4;const ctx=c.getContext("2d");ctx.scale(4,4);ctx.lineJoin="round";ctx.lineCap="round";if(path){ctx.fillStyle=fill;ctx.fill(new Path2D(path));}if(line){ctx.strokeStyle=stroke;ctx.lineWidth=kind.startsWith("eye")?2:kind.startsWith("brow")?3:1.5;ctx.stroke(new Path2D(line));}if(kind.startsWith("iris")){ctx.fillStyle="#231e35";ctx.beginPath();ctx.ellipse(5.5,9,2.5,4.2,0,0,7);ctx.fill();ctx.fillStyle="#fff";ctx.beginPath();ctx.arc(7,4,1.4,0,7);ctx.fill();}return {kind,x,y,w,h,source:c};});
}
function indexedGeometry(m){
 if(!m||!Array.isArray(m.uv)||!Array.isArray(m.triangles)||m.uv.length<6||m.uv.length>338||m.uv.length%2||m.triangles.length<3||m.triangles.length>864||m.triangles.length%3)throw Error("indexed geometry");
 const uv=new Float32Array(m.uv.length),n=uv.length/2,used=new Set(),faces=new Set();
 for(let i=0;i<uv.length;i++){const v=m.uv[i];if(!Number.isFinite(v)||v<0||v>1)throw Error("indexed UV");uv[i]=v;}
 for(let i=0;i<m.triangles.length;i+=3){const a=m.triangles[i],b=m.triangles[i+1],c=m.triangles[i+2];
  if(![a,b,c].every(v=>Number.isInteger(v)&&v>=0&&v<n)||a===b||b===c||a===c)throw Error("indexed triangle");
  const area=(uv[2*b]-uv[2*a])*(uv[2*c+1]-uv[2*a+1])-(uv[2*b+1]-uv[2*a+1])*(uv[2*c]-uv[2*a]);if(area<=1e-7)throw Error("indexed winding");
  const key=[a,b,c].sort((x,y)=>x-y).join(",");if(faces.has(key))throw Error("duplicate triangle");faces.add(key);used.add(a);used.add(b);used.add(c);
 }if(used.size!==n)throw Error("unused vertex");return {uv,indices:new Uint16Array(m.triangles)};
}
function validateWarp(w){
 if(!w)throw Error("warp cage");const n=w.size===undefined?3:w.size,steps=n-1;
 if(![3,5,7,9].includes(n)||!Array.isArray(w.offsets)||w.offsets.length!==2*n*n)throw Error("warp cage");
 for(const [k,lo,hi] of [["x",0,260],["y",0,330],["w",20,260],["h",20,330]])if(!Number.isFinite(w[k])||w[k]<lo||w[k]>hi)throw Error("warp bounds");
 if(w.x+w.w>260.001||w.y+w.h>330.001||w.offsets.some(v=>!Number.isFinite(v)||Math.abs(v)>20))throw Error("warp range");
 for(let k=0;k<2;k++){let dx=0,dy=0;for(let j=0;j<n;j++)for(let i=0;i<n;i++){const a=2*(j*n+i)+k;
 if(i<steps)dx=Math.max(dx,Math.abs(w.offsets[a+2]-w.offsets[a])*steps/w.w);
 if(j<steps)dy=Math.max(dy,Math.abs(w.offsets[a+2*n]-w.offsets[a])*steps/w.h);}
 if(dx+dy>.8+1e-12)throw Error("warp slope");
 }return w;
}
function applyWarp(points,length,w,value){
 if(!w||value===0)return points;
 const d=w.offsets,n=w.size===undefined?3:w.size,steps=n-1,stride=n*2;
 for(let k=0;k<length;k+=2){
  const u=clamp((points[k]-w.x)*steps/w.w,0,steps),v=clamp((points[k+1]-w.y)*steps/w.h,0,steps),i=Math.min(steps-1,Math.floor(u)),j=Math.min(steps-1,Math.floor(v)),s=u-i,t=v-j,a=2*(j*n+i);
  for(let c=0;c<2;c++)points[k+c]+=value*((1-t)*((1-s)*d[a+c]+s*d[a+2+c])+t*((1-s)*d[a+stride+c]+s*d[a+stride+2+c]));
 }return points;
}
function warpChains(nodes){
 const byId=new Map(),chains=new Map();
 for(const n of nodes){byId.set(n.id,n);const parent=n.parent?chains.get(n.parent):null;if(n.warp||parent){let chain=[n];let p=n.parent;while(p){const next=byId.get(p);chain.push(next);p=next.parent;}chains.set(n.id,chain);}}
 return chains;
}
function deformerGraph(manifest){
 const allowed=customDefinitions(manifest).names;
 const nodes=manifest&&manifest.deformers!==undefined?manifest.deformers:[],depth=new Map();
 if(!Array.isArray(nodes)||nodes.length>64||(nodes.length&&manifest.version<6))throw Error("deformer budget");
 const ranges={x:[0,260],y:[0,330],tx:[-40,40],ty:[-40,40],angle:[-45,45],sx:[-.25,.25],sy:[-.25,.25]};
 for(const n of nodes){if(!n||typeof n.id!=="string"||!/^[A-Za-z][A-Za-z0-9_-]{0,39}$/.test(n.id)||depth.has(n.id)||typeof n.parent!=="string"||(n.parent&&!depth.has(n.parent))||!allowed.has(n.param))throw Error("deformer graph");
  for(const [k,r] of Object.entries(ranges))if(!Number.isFinite(n[k])||n[k]<r[0]||n[k]>r[1])throw Error("deformer range");
  if(n.warp!==undefined){if(manifest.version<7||(manifest.version<14&&n.warp.size!==undefined&&n.warp.size!==3))throw Error("warp version");validateWarp(n.warp);}
  const d=n.parent?depth.get(n.parent)+1:1;if(d>4)throw Error("deformer depth");depth.set(n.id,d);
 }
 if(manifest)for(const l of manifest.layers)if(l.deformer!==undefined&&(manifest.version<6||!depth.has(l.deformer)))throw Error("deformer reference");
 return nodes;
}
function composeAffine(a,b){return [a[0]*b[0]+a[2]*b[1],a[1]*b[0]+a[3]*b[1],a[0]*b[2]+a[2]*b[3],a[1]*b[2]+a[3]*b[3],a[0]*b[4]+a[2]*b[5]+a[4],a[1]*b[4]+a[3]*b[5]+a[5]];}
function deformerMatrices(nodes,p,out=new Map(),locals=null,values=null,custom=null){
 out.clear();for(const n of nodes){const v=paramValue(p,n.param,custom),r=n.angle*v*Math.PI/180,c=Math.cos(r),s=Math.sin(r),a=c*(1+n.sx*v),b=s*(1+n.sx*v),e=-s*(1+n.sy*v),d=c*(1+n.sy*v);
 const local=v===0?[1,0,0,1,0,0]:[a,b,e,d,n.x+n.tx*v-a*n.x-e*n.y,n.y+n.ty*v-b*n.x-d*n.y];if(locals)locals.set(n.id,local);if(values)values.set(n.id,v);out.set(n.id,n.parent?composeAffine(out.get(n.parent),local):local);
 }return out;
}
function applyAffine(points,length,m){if(m)for(let i=0;i<length;i+=2){const x=points[i],y=points[i+1];points[i]=m[0]*x+m[2]*y+m[4];points[i+1]=m[1]*x+m[3]*y+m[5];}return points;}
// Cache one stencil source per frame. Color-only draws do not modify it.
function maskPassCount(layers){let cached=null,count=0;for(const l of layers)if(l.mask&&l.mask!==cached){cached=l.mask;count++;}return count;}
function validateCompositing(manifest){
 const seen=new Set(),masked=new Set();let multiply=0;
 for(const l of manifest.layers){
  if(manifest.version<9&&(l.reverseMask!==undefined||l.blend!==undefined))throw Error("compositing version");
  if(l.reverseMask!==undefined&&(typeof l.reverseMask!=="boolean"||!l.mask))throw Error("reverse mask");
  if(l.blend==="multiply"){if(manifest.version<11||++multiply>4)throw Error("multiply budget");}else if(l.blend!==undefined&&!["normal","add"].includes(l.blend))throw Error("blend mode");
  if(manifest.version>=9){if(typeof l.id!=="string"||seen.has(l.id))throw Error("layer ID");if(l.mask){if(!seen.has(l.mask)||masked.has(l.mask))throw Error("mask reference");masked.add(l.id);}seen.add(l.id);}
 }
}
function validatePhysicsGroups(manifest){
 const groups=new Map();
 for(const l of manifest.layers){const ph=l.physics;if(!ph||ph.group===undefined)continue;
  if(manifest.version<10||typeof ph.group!=="string"||!/^[A-Za-z][A-Za-z0-9_-]{0,39}$/.test(ph.group)||!Number.isFinite(ph.weight)||ph.weight<0||ph.weight>2||!Number.isFinite(ph.stiffness)||ph.stiffness<20||ph.stiffness>180||!Number.isFinite(ph.damping)||ph.damping<4||ph.damping>25)throw Error("physics group");
  const old=groups.get(ph.group);if(old){if(old.stiffness!==ph.stiffness||old.damping!==ph.damping)throw Error("physics group mismatch");}
  else{if(groups.size>=32)throw Error("physics group count");groups.set(ph.group,ph);}
 }return groups;
}
// Runtime jobs assembled once, with a shared state pointer for explicit groups.
// Ungrouped hair and per-layer physics retain independent states and coefficients.
function physicsJobs(layers){
 const jobs=[],groups=new Map();let members=0;
 for(const l of layers){if(!l.physics&&(l.authoredMotion===true||!l.kind.startsWith("hair")))continue;members++;
  const ph=l.physics||{stiffness:85,damping:9,weight:1},id=ph.group;let job=id?groups.get(id):null;
  if(!job){job={state:{x:0,v:0},stiffness:ph.stiffness,damping:ph.damping};jobs.push(job);if(id)groups.set(id,job);}
  l.spring=job.state;
 }return {jobs,members,groups:groups.size};
}
function stepPhysics(jobs,goal,dt){let moving=false;for(const j of jobs){spring(j.state,goal,dt,j.stiffness,j.damping);if(Math.abs(goal-j.state.x)>.03||Math.abs(j.state.v)>.03)moving=true;}return moving;}
function geometryBudget(manifest,draftPreview=false){
 if(!manifest)return null;
 const version=manifest.version,ls=manifest.layers;if(![1,2,3,4,5,6,7,8,9,10,11,12,13,14,15].includes(version)||!Array.isArray(ls)||ls.length<(draftPreview?1:5)||ls.length>(version>=14?320:version===13?262:version===12?198:version>=5?128:version>=3?64:24))throw Error("layer budget");
 let vertices=0,masked=0,pairValues=0;for(const l of ls){if(l.authoredMotion!==undefined&&(version<15||l.authoredMotion!==true))throw Error("authored motion schema");if(l.pairKeyform!==undefined){if(version<15)throw Error("pair version");pairValues+=validatePair(l.pairKeyform,l.mesh?l.mesh.uv.length:2*(l.grid+1)*(l.grid+1));if(pairValues>80000)throw Error("pair budget");}if(l.mesh){if(version<4||l.grid!==undefined)throw Error("indexed version");vertices+=indexedGeometry(l.mesh).uv.length/2;}else{if(version>=2&&(!Number.isInteger(l.grid)||l.grid<2||l.grid>12))throw Error("grid budget");const n=l.grid||4;vertices+=(n+1)*(n+1);}if(l.mask)masked++;}
 if(version>=3&&vertices>8192)throw Error("vertex budget");deformerGraph(manifest);validateCompositing(manifest);validatePhysicsGroups(manifest);return {version,layers:ls.length,vertices,masked};
}
// Shelf packing, one extruded texel on each edge; no rotation or rescaling.
function atlasPlan(sizes,maxSide=2048,maxPixels=8000000){
 if(!Array.isArray(sizes)||sizes.length>320||!Number.isInteger(maxSide)||maxSide<1)return null;
 const limit=Math.min(2048,maxSide);let sourcePixels=0;
 for(const s of sizes){if(!s||!Number.isInteger(s.w)||!Number.isInteger(s.h)||s.w<1||s.h<1||s.w>limit||s.h>limit)return null;sourcePixels+=s.w*s.h;}
 if(sourcePixels>maxPixels)return null;
 const candidates=sizes.map((s,i)=>({...s,i})).filter(s=>s.w+2<=limit&&s.h+2<=limit).sort((a,b)=>b.h-a.h||b.w-a.w||a.i-b.i);
 let best=null;
 for(const side of [...new Set([128,256,512,1024,limit].filter(n=>n<=limit))]){
  const pages=[],slots=Array(sizes.length).fill(null);
  for(const s of candidates){
   const w=s.w+2,h=s.h+2;if(w>side||h>side)continue;
   let page=null,row=null;
   for(const p of pages){const r=p.rows.find(r=>r.h>=h&&r.x+w<=side);if(r){page=p;row=r;break;}}
   if(!page){page=pages.find(p=>p.bottom+h<=side);if(!page){page={w:0,h:0,bottom:0,rows:[],items:[]};pages.push(page);}
    row={x:0,y:page.bottom,h};page.rows.push(row);page.bottom+=h;}
   const slot={page:pages.indexOf(page),x:row.x+1,y:row.y+1,w:s.w,h:s.h};slots[s.i]=slot;page.items.push(s.i);
   row.x+=w;page.w=Math.max(page.w,row.x);page.h=Math.max(page.h,row.y+h);
  }
  // Single-item pages are not useful; keep their textures standalone.
  const packed=pages.filter(p=>p.items.length>1),remap=new Map(packed.map((p,i)=>[pages.indexOf(p),i]));
  for(let i=0;i<slots.length;i++)if(slots[i]){const s=slots[i];slots[i]=remap.has(s.page)?{...s,page:remap.get(s.page)}:null;}
  const standalone=sizes.reduce((n,s,i)=>n+(slots[i]?0:s.w*s.h),0);
  const pixels=standalone+packed.reduce((n,p)=>n+p.w*p.h,0),count=packed.length+slots.filter(s=>!s).length;
  if(!packed.length||count>=sizes.length||pixels>maxPixels||pixels>sourcePixels*1.35)continue;
  if(!best||count<best.count||count===best.count&&pixels<best.pixels)best={pages:packed.map(p=>({w:p.w,h:p.h})),slots,pixels,count,sourcePixels};
 }
 return best;
}
function pngSize(uri){
 const prefix="data:image/png;base64,";
 if(typeof uri!=="string"||!uri.startsWith(prefix))throw Error("image_header");
 const h=atob(uri.slice(prefix.length,prefix.length+32));if(h.length!==24||h.slice(0,8)!=="\x89PNG\r\n\x1a\n"||h.slice(12,16)!=="IHDR")throw Error("image_header");
 const u32=i=>h.charCodeAt(i)*16777216+h.charCodeAt(i+1)*65536+h.charCodeAt(i+2)*256+h.charCodeAt(i+3);
 return {w:u32(16),h:u32(20)};
}
// Native split pages opt in explicitly; never accept a URL supplied by a model.
function textureDescriptor(layer,allowSplit=false,large=false){
 if(layer.texture_sha256===undefined){if(large)throw Error("image_header");return {src:layer.png,size:pngSize(layer.png)};}
 const h=layer.texture_sha256,w=layer.texture_width,t=layer.texture_height;
 if(!allowSplit||layer.png!==undefined||typeof h!=="string"||!/^[a-f0-9]{64}$/.test(h)||!Number.isInteger(w)||!Number.isInteger(t)||w<1||t<1||w>(large?4096:2048)||t>(large?4096:2048))throw Error("image_header");
 return {src:"https://sbr.invalid/__sbr_texture/"+h+".png",size:{w,h:t}};
}
// Share only native-validated, hash-addressed textures. Logical layer budget remains unchanged.
function textureLayout(layers,allowSplit=false,maxSide=2048,large=false){
 const unique=[],indices=[],seen=new Map();let logicalPixels=0,uniquePixels=0;
 for(const layer of layers){
  const descriptor=textureDescriptor(layer,allowSplit,large),{w,h}=descriptor.size;
  if(!Number.isInteger(w)||!Number.isInteger(h)||w<1||h<1||w>Math.min(large?4096:2048,maxSide)||h>Math.min(large?4096:2048,maxSide))throw Error("texture budget");
  logicalPixels+=w*h;if(logicalPixels>(large?32000000:8000000))throw Error("texture budget");
  const key=allowSplit&&layer.texture_sha256!==undefined?layer.texture_sha256:null;
  if(key!==null&&seen.has(key)){
   const index=seen.get(key),size=unique[index].size;
   if(size.w!==w||size.h!==h)throw Error("image_header");
   indices.push(index);
  }else{
   const index=unique.length;unique.push(descriptor);indices.push(index);uniquePixels+=w*h;
   if(key!==null)seen.set(key,index);
  }
 }
 return {unique,indices,logicalPixels,uniquePixels};
}
// Only reduce provably affine layers. Preserve authored keyforms and clipping geometry.
function runtimeGrid(layer,pressure,protectedMask=false){
 const n=layer.grid||4;
 if(pressure<1||protectedMask||layer.physics||(layer.keyforms&&layer.keyforms.length)||layer.pairKeyform||!["body","neck","accessory"].includes(layer.kind))return n;
 return Math.min(n,pressure>=2?2:4);
}
function timingSummary(values){
 if(!values.length)return {samples:0,p95:0,mean:0};
 const a=values.slice().sort((a,b)=>a-b);
 return {samples:a.length,p95:a[Math.ceil(a.length*.95)-1],mean:a.reduce((n,v)=>n+v,0)/a.length};
}
function mount(doc,win,manifest){
 const canvas=doc.getElementById("stage"),opts=new URLSearchParams(win.location.search),stream=opts.get("stream")==="1";
 win.sbrState="loading";win.sbrFrames=0;win.sbrModelStats=null;win.sbrLoadProgress={loaded:0,total:manifest&&Array.isArray(manifest.layers)?manifest.layers.length:0};win.sbrLoadError=null;
 const largePreview=win.location.origin==="https://sbr.invalid"&&win.location.pathname==="/creator-pack-preview"&&opts.get("splitTextures")==="1";
 const largeRuntime=win.location.origin==="https://sbr.invalid"&&win.location.pathname==="/creator-pack-runtime"&&opts.get("splitTextures")==="1",largeProfile=largePreview||largeRuntime;
 const draftCapture=win.location.pathname==="/connect-preview"&&win.location.origin==="https://sbr.invalid";
  const pixelLimit=largeProfile?32000000:8000000,sideLimit=largeProfile?4096:2048;
 try{geometryBudget(manifest,largePreview||draftCapture);}catch(e){win.sbrLoadError="geometry_budget";win.sbrState="error";return;}let target=pose([]),current=target.slice(),hair=0,vel=0,last=0,queued=false,loaded=false,view=camera(opts.get("frame"),stream,Number(opts.get("zoom")||100),Number(opts.get("x")||0),Number(opts.get("y")||0));
 const nodes=deformerGraph(manifest),matrices=new Map(),chains=warpChains(nodes),locals=new Map(),values=new Map(),definitions=customDefinitions(manifest).defs,custom=new Map();let overrides=null;
 const adaptiveMesh=!!manifest&&manifest.version>=3&&opts.get("adaptiveMesh")==="1";
 const maskIds=new Set(manifest?manifest.layers.filter(l=>l.mask).flatMap(l=>[l.id,l.mask]):[]);
 let pressure=0,timingEnabled=false,timing=[],windowStart=0,windowTotals=new Float64Array(7);
 const fps=clamp(Number(opts.get("fps")||60),15,144),physics=opts.get("physics")!=="0",quality=clamp(Number(opts.get("meshQuality")||1),0,2);
 const gl=canvas.getContext("webgl",{alpha:true,premultipliedAlpha:true,antialias:true,depth:false,stencil:true});if(!gl){win.sbrLoadError="webgl_unavailable";win.sbrState="error";return;}
 const connectPreview=win.location.pathname==="/connect-preview";
 const splitTextures=largeProfile||(connectPreview&&win.location.origin==="https://sbr.invalid"&&opts.get("splitTextures")==="1");
 let capturePending=false;
 let disposed=false,frameRequest=null,benchmarkRequest=null,observer=null,cancelDecode=null;
 const ownedBuffers=new Set(),ownedShaders=new Set();
 function createBuffer(){const b=gl.createBuffer();if(!b)throw Error("buffer allocation");ownedBuffers.add(b);return b;}
 function releaseShaders(){for(const shader of ownedShaders)gl.deleteShader(shader);ownedShaders.clear();}
 function contextLost(e){e.preventDefault();dispose("contextlost");}
 function pageHidden(e){if(!e.persisted)dispose("disposed");}
 canvas.addEventListener("webglcontextlost",contextLost);
 const highp=gl.getShaderPrecisionFormat(gl.FRAGMENT_SHADER,gl.HIGH_FLOAT),uvPrecision=highp&&highp.precision>0?"highp":"mediump";
 const needsMultiply=!!manifest&&manifest.layers.some(l=>l.blend==="multiply");
 if(needsMultiply&&uvPrecision!=="highp"){win.sbrLoadError="multiply_precision";win.sbrState="error";return;}
 const multiplyUniforms=needsMultiply?"uniform sampler2D backdrop;uniform vec2 backdropSize;uniform float multiplyPass;":"";
 // Both source and destination are premultiplied RGBA. Source-over with the
 // multiply blend function is Cs*(1-Ad)+Cd*(1-As)+Cs*Cd; alpha is union.
 const multiplyShader=needsMultiply?"if(multiplyPass>0.5){vec4 d=texture2D(backdrop,gl_FragCoord.xy/backdropSize);vec3 rgb=s.rgb*(1.0-d.a)+d.rgb*(1.0-s.a)+s.rgb*d.rgb;gl_FragColor=vec4(rgb,s.a+d.a*(1.0-s.a));return;}":"";
 function shader(type,src){const s=gl.createShader(type);if(!s)throw Error("shader allocation");ownedShaders.add(s);gl.shaderSource(s,src);gl.compileShader(s);if(!gl.getShaderParameter(s,gl.COMPILE_STATUS))throw Error("shader compile");return s;}
 let program;try{program=gl.createProgram();gl.attachShader(program,shader(gl.VERTEX_SHADER,"attribute vec2 p;attribute vec2 uv;uniform vec4 view;uniform vec4 uvRect;varying "+uvPrecision+" vec2 t;void main(){vec2 k=(p-view.xy)/view.zw;gl_Position=vec4(k.x*2.0-1.0,1.0-k.y*2.0,0.0,1.0);t=uvRect.xy+uv*uvRect.zw;}"));gl.attachShader(program,shader(gl.FRAGMENT_SHADER,"precision "+(needsMultiply?"highp":"mediump")+" float;uniform sampler2D tex;uniform float maskPass;uniform float opacity;"+multiplyUniforms+"varying "+uvPrecision+" vec2 t;void main(){vec4 c=texture2D(tex,t);if(maskPass>0.5&&c.a<0.15)discard;vec4 s=vec4(c.rgb*c.a*opacity,c.a*opacity);"+multiplyShader+"gl_FragColor=s;}"));gl.linkProgram(program);if(!gl.getProgramParameter(program,gl.LINK_STATUS))throw Error("link");gl.useProgram(program);for(const shader of ownedShaders)gl.detachShader(program,shader);releaseShaders();}catch(e){releaseShaders();if(program)gl.deleteProgram(program);canvas.removeEventListener("webglcontextlost",contextLost);win.sbrLoadError="shader";win.sbrState="error";return;}
 const pos=createBuffer(),pa=gl.getAttribLocation(program,"p"),ua=gl.getAttribLocation(program,"uv"),viewLoc=gl.getUniformLocation(program,"view"),maskLoc=gl.getUniformLocation(program,"maskPass"),opacityLoc=gl.getUniformLocation(program,"opacity"),uvRectLoc=gl.getUniformLocation(program,"uvRect");
 const meshes=new Map(),positions=new Float32Array(338),hasStencil=gl.getParameter(gl.STENCIL_BITS)>0;
 gl.bindBuffer(gl.ARRAY_BUFFER,pos);gl.bufferData(gl.ARRAY_BUFFER,positions.byteLength,gl.DYNAMIC_DRAW);gl.enableVertexAttribArray(pa);gl.vertexAttribPointer(pa,2,gl.FLOAT,false,0,0);gl.enableVertexAttribArray(ua);gl.enable(gl.BLEND);gl.blendFunc(gl.ONE,gl.ONE_MINUS_SRC_ALPHA);gl.clearColor(0,0,0,0);gl.uniform1i(gl.getUniformLocation(program,"tex"),0);
 function makeBuffers(mesh){const uv=createBuffer(),idx=createBuffer();gl.bindBuffer(gl.ARRAY_BUFFER,uv);gl.bufferData(gl.ARRAY_BUFFER,mesh.uv,gl.STATIC_DRAW);gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER,idx);gl.bufferData(gl.ELEMENT_ARRAY_BUFFER,mesh.indices,gl.STATIC_DRAW);return {...mesh,uvBuffer:uv,indexBuffer:idx};}
 function buffers(n){if(!meshes.has(n))meshes.set(n,makeBuffers(grid(n)));return meshes.get(n);}
 const indexedBuffers=new Map();
 function indexedFor(layer){if(!indexedBuffers.has(layer.id))indexedBuffers.set(layer.id,makeBuffers(indexedGeometry(layer.mesh)));return indexedBuffers.get(layer.id);}
 let layers=[],byId=new Map(),texturePixels=0,allocatedPixels=0,textureBinds=0,boundTexture=null,atlasPages=0,atlasFallback=false;
 let geometryFrame=0,geometryComputations=0,geometryHits=0,positionUploads=0,positionUploadBytes=0,positionBufferBytes=1352,persistentPositions=false;let cachedMask=null,maskPasses=0,drawCalls=0,activeBlend="normal",physicsPlan={jobs:[],members:0,groups:0};
 const maxTexture=gl.getParameter(gl.MAX_TEXTURE_SIZE),ownedTextures=new Set();
 const multiplyLoc=needsMultiply?gl.getUniformLocation(program,"multiplyPass"):null,backdropSizeLoc=needsMultiply?gl.getUniformLocation(program,"backdropSize"):null;
 let backdrop=null,backdropW=0,backdropH=0,multiplyCopies=0;
 if(needsMultiply)gl.uniform1i(gl.getUniformLocation(program,"backdrop"),1);
 // One lazily allocated scratch texture; never part of the model atlas or texture count.
 function prepareBackdrop(w,h){
  if(!needsMultiply)return;
  if(w>maxTexture||h>maxTexture||w*h>4194304)throw Error("multiply_budget");
  if(backdrop&&backdropW===w&&backdropH===h)return;
  gl.activeTexture(gl.TEXTURE1);
  try{
   if(backdrop)gl.deleteTexture(backdrop);backdrop=gl.createTexture();if(!backdrop)throw Error("multiply_allocation");
   gl.bindTexture(gl.TEXTURE_2D,backdrop);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.NEAREST);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.NEAREST);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_T,gl.CLAMP_TO_EDGE);
   gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,w,h,0,gl.RGBA,gl.UNSIGNED_BYTE,null);if(gl.getError()!==gl.NO_ERROR)throw Error("multiply_allocation");backdropW=w;backdropH=h;gl.uniform2f(backdropSizeLoc,w,h);
  }finally{gl.activeTexture(gl.TEXTURE0);}
 }
 function copyBackdrop(){
  gl.activeTexture(gl.TEXTURE1);try{gl.bindTexture(gl.TEXTURE_2D,backdrop);gl.copyTexSubImage2D(gl.TEXTURE_2D,0,0,0,0,0,backdropW,backdropH);if(gl.getError()!==gl.NO_ERROR)throw Error("multiply_copy");multiplyCopies++;}finally{gl.activeTexture(gl.TEXTURE0);}
 }
 function texture(w,h,source=null){
  if(allocatedPixels+w*h>pixelLimit)throw Error("texture budget");
  const tex=gl.createTexture();if(!tex)throw Error("texture allocation");
  gl.bindTexture(gl.TEXTURE_2D,tex);gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL,false);
  gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE);gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_T,gl.CLAMP_TO_EDGE);
  if(source)gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,gl.RGBA,gl.UNSIGNED_BYTE,source);
  else gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,w,h,0,gl.RGBA,gl.UNSIGNED_BYTE,null);
  if(gl.getError()!==gl.NO_ERROR){gl.deleteTexture(tex);throw Error("texture upload");}
  ownedTextures.add(tex);allocatedPixels+=w*h;return tex;
 }
 function clearTextures(){for(const tex of ownedTextures)gl.deleteTexture(tex);ownedTextures.clear();allocatedPixels=texturePixels=atlasPages=0;boundTexture=null;}
 function dispose(state="disposed"){
  if(disposed)return win.sbrReleaseStats;
  disposed=true;loaded=false;queued=false;
  if(frameRequest!==null)win.cancelAnimationFrame(frameRequest);
  if(benchmarkRequest!==null)win.cancelAnimationFrame(benchmarkRequest);
  frameRequest=benchmarkRequest=null;
  if(observer){observer.disconnect();observer=null;}
  win.removeEventListener("resize",schedule);win.removeEventListener("pagehide",pageHidden);canvas.removeEventListener("webglcontextlost",contextLost);
  if(cancelDecode){const cancel=cancelDecode;cancelDecode=null;cancel();}
  const released={textures:ownedTextures.size+(backdrop?1:0),buffers:ownedBuffers.size,programs:program?1:0};
  clearTextures();if(backdrop)gl.deleteTexture(backdrop);backdrop=null;backdropW=backdropH=0;
  gl.bindBuffer(gl.ARRAY_BUFFER,null);gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER,null);gl.useProgram(null);
  for(const buffer of ownedBuffers)gl.deleteBuffer(buffer);ownedBuffers.clear();releaseShaders();if(program)gl.deleteProgram(program);program=null;
  layers=[];byId.clear();meshes.clear();indexedBuffers.clear();matrices.clear();chains.clear();locals.clear();values.clear();custom.clear();maskIds.clear();physicsPlan={jobs:[],members:0,groups:0};timing=[];overrides=null;manifest=null;
  win.sbrModelStats=null;win.sbrLoadProgress=null;win.sbrState=state;
  win.sbrReleaseStats={...released,remainingTextures:ownedTextures.size,remainingBuffers:ownedBuffers.size,remainingPrograms:program?1:0};
  return win.sbrReleaseStats;
 }
 win.sbrDispose=()=>dispose();
 win.addEventListener("pagehide",pageHidden);
 function uploadTile(page,slot,source){
  // One temporary tile canvas, not a full-page bitmap. Duplicate the edge and corner
  // texels so LINEAR sampling at a layer boundary matches CLAMP_TO_EDGE.
  const w=slot.w,h=slot.h,c=doc.createElement("canvas");c.width=w+2;c.height=h+2;
  const ctx=c.getContext("2d");if(!ctx)throw Error("atlas_canvas");
  try{
   ctx.imageSmoothingEnabled=false;ctx.drawImage(source,0,0,w,h,1,1,w,h);
   ctx.drawImage(source,0,0,w,1,1,0,w,1);ctx.drawImage(source,0,h-1,w,1,1,h+1,w,1);
   ctx.drawImage(source,0,0,1,h,0,1,1,h);ctx.drawImage(source,w-1,0,1,h,w+1,1,1,h);
   ctx.drawImage(source,0,0,1,1,0,0,1,1);ctx.drawImage(source,w-1,0,1,1,w+1,0,1,1);
   ctx.drawImage(source,0,h-1,1,1,0,h+1,1,1);ctx.drawImage(source,w-1,h-1,1,1,w+1,h+1,1,1);
   gl.bindTexture(gl.TEXTURE_2D,page.tex);gl.texSubImage2D(gl.TEXTURE_2D,0,slot.x-1,slot.y-1,gl.RGBA,gl.UNSIGNED_BYTE,c);
   if(gl.getError()!==gl.NO_ERROR)throw Error("atlas_upload");
  }finally{c.width=c.height=1;}
 }
 function add(layer,source,slot=null,page=null,shared=null){
  const width=shared?shared.width:(source.naturalWidth||source.width),height=shared?shared.height:(source.naturalHeight||source.height);
  if(width<1||height<1||width>Math.min(sideLimit,maxTexture)||height>Math.min(sideLimit,maxTexture)||texturePixels+width*height>pixelLimit)throw Error("texture budget");
  let tex,uvRect;
  if(shared){tex=shared.tex;uvRect=shared.uvRect;}
  else if(slot){if(width!==slot.w||height!==slot.h)throw Error("image_header");uploadTile(page,slot,source);tex=page.tex;uvRect=new Float32Array([slot.x/page.w,slot.y/page.h,width/page.w,height/page.h]);}
  else{tex=texture(width,height,source);uvRect=new Float32Array([0,0,1,1]);}
  texturePixels+=width*height;
  return {kind:layer.kind,id:layer.id||layer.kind,mask:layer.mask||(!manifest&&layer.kind==="irisL"?"eyeL":!manifest&&layer.kind==="irisR"?"eyeR":null),x:layer.x,y:layer.y,w:layer.w,h:layer.h,opacity:layer.opacity??1,reverseMask:layer.reverseMask===true,blend:layer.blend==="add"?"add":layer.blend==="multiply"?"multiply":"normal",authoredMotion:layer.authoredMotion===true,keyforms:layer.keyforms,pairKeyform:layer.pairKeyform,physics:layer.physics,deformer:layer.deformer,authoredGrid:layer.mesh?0:(layer.grid||resolution(layer.kind,quality)),mesh:layer.mesh?indexedFor(layer):buffers(layer.grid||resolution(layer.kind,quality)),spring:{x:0,v:0},tex,uvRect};
 }
 function selectBlend(mode){if(activeBlend===mode)return;activeBlend=mode;if(mode==="add")gl.blendFunc(gl.ONE,gl.ONE);else gl.blendFunc(gl.ONE,gl.ONE_MINUS_SRC_ALPHA);}
 function preparePositions(list){
  const plan=positionSlots(list);
  gl.bindBuffer(gl.ARRAY_BUFFER,pos);
  // Keep a small streaming fallback if a driver rejects the bounded allocation.
  if(plan.bytes>0){
   gl.bufferData(gl.ARRAY_BUFFER,plan.bytes,gl.DYNAMIC_DRAW);
   if(gl.getError()===gl.NO_ERROR){persistentPositions=true;positionBufferBytes=plan.bytes;list.forEach((l,i)=>l.positionSlot=plan.slots[i]);return;}
  }
  gl.bufferData(gl.ARRAY_BUFFER,positions.byteLength,gl.DYNAMIC_DRAW);
  if(gl.getError()!==gl.NO_ERROR)throw Error("position allocation");
  persistentPositions=false;positionBufferBytes=positions.byteLength;
 }
 function transformGeometry(layer,points){
  const length=layer.mesh.uv.length,chain=chains.get(layer.deformer);
  if(chain){for(const n of chain){if(n.warp)applyWarp(points,length,n.warp,values.get(n.id));applyAffine(points,length,locals.get(n.id));}}
  else applyAffine(points,length,matrices.get(layer.deformer));
 }
 function paint(layer,mask=false){
   const multiply=!mask&&layer.blend==="multiply";
   if(multiply){copyBackdrop();gl.disable(gl.BLEND);}else if(!mask)selectBlend(layer.blend);
   if(needsMultiply)gl.uniform1f(multiplyLoc,multiply?1:0);drawCalls++;
   const mesh=layer.mesh,c=cachedGeometry(layer,current,custom,geometryFrame,transformGeometry);if(c.hit)geometryHits++;else geometryComputations++;
   gl.bindBuffer(gl.ARRAY_BUFFER,mesh.uvBuffer);gl.vertexAttribPointer(ua,2,gl.FLOAT,false,0,0);
   gl.bindBuffer(gl.ARRAY_BUFFER,pos);
   const slot=layer.positionSlot,offset=persistentPositions?slot.offset:0;
   if(persistentPositions&&c.points.byteLength>slot.capacity)throw Error("position budget");
   if(!persistentPositions||needsPositionUpload(slot,c)){
    gl.bufferSubData(gl.ARRAY_BUFFER,offset,c.points);positionUploads++;positionUploadBytes+=c.points.byteLength;
    if(persistentPositions)slot.uploaded=true;
   }
   gl.vertexAttribPointer(pa,2,gl.FLOAT,false,0,offset);
   gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER,mesh.indexBuffer);if(boundTexture!==layer.tex){gl.bindTexture(gl.TEXTURE_2D,layer.tex);boundTexture=layer.tex;textureBinds++;}gl.uniform4fv(uvRectLoc,layer.uvRect);gl.uniform1f(maskLoc,mask?1:0);gl.uniform1f(opacityLoc,mask?1:layer.opacity);gl.drawElements(gl.TRIANGLES,mesh.indices.length,gl.UNSIGNED_SHORT,0);
   if(multiply){gl.enable(gl.BLEND);gl.uniform1f(multiplyLoc,0);}
 }
 function paintLayer(layer){
   const mask=layer.mask&&byId.get(layer.mask);
   if(!mask){paint(layer);return;}
   // No stencil = fail closed for masked parts, not unmasked iris leaking over skin.
   if(!hasStencil)return;
   gl.enable(gl.STENCIL_TEST);
   if(cachedMask!==mask.id){
    gl.stencilMask(255);gl.clearStencil(0);gl.clear(gl.STENCIL_BUFFER_BIT);
    gl.colorMask(false,false,false,false);gl.stencilFunc(gl.ALWAYS,1,255);gl.stencilOp(gl.KEEP,gl.KEEP,gl.REPLACE);paint(mask,true);
    gl.colorMask(true,true,true,true);cachedMask=mask.id;maskPasses++;
   }
   gl.stencilMask(0);gl.stencilFunc(layer.reverseMask?gl.NOTEQUAL:gl.EQUAL,1,255);gl.stencilOp(gl.KEEP,gl.KEEP,gl.KEEP);paint(layer);gl.stencilMask(255);gl.disable(gl.STENCIL_TEST);
 }
 function fit(){const rect=canvas.getBoundingClientRect();if(rect.width<1||rect.height<1)return null;const dpr=Math.min(clamp(Number(opts.get("dpr")||1.5),1,3),win.devicePixelRatio||1,2048/Math.max(rect.width,rect.height));const W=Math.max(1,Math.round(rect.width*dpr)),H=Math.max(1,Math.round(rect.height*dpr));if(canvas.width!==W||canvas.height!==H){canvas.width=W;canvas.height=H;}const k=Math.min(W/view[2],H/view[3]);return {w:W,h:H,k,box:[view[0]-(W/k-view[2])/2,view[1]-(H/k-view[3])/2,W/k,H/k]};}
 function draw(now){frameRequest=null;queued=false;if(disposed||!loaded||win.sbrPaused){last=0;return;}const cap=clamp(win.sbrRenderCap||fps,15,fps);if(last&&now-last<1000/cap-1.2){schedule();return;}const started=timingEnabled?performance.now():0;const dt=last?clamp((now-last)/1000,.001,.1):.016;last=now;let moving=false;if(!win.sbrTrackingHeld)for(let n=0;n<current.length;n++){let d=target[n]-current[n];current[n]=Math.abs(d)<.001?target[n]:current[n]+d*(1-Math.exp(-dt*(n===5||n===11||n===12?70:n===3||n===4?45:22)));if(target[n]!==current[n])moving=true;}
 if(physics&&!win.sbrTrackingHeld){const goal=clamp(-current[2]*.42-current[0]*.17,-14,14);if(stepPhysics(physicsPlan.jobs,goal,dt))moving=true;}
 const f=fit();if(!f){schedule();return;}gl.viewport(0,0,f.w,f.h);gl.disable(gl.SCISSOR_TEST);gl.clear(gl.COLOR_BUFFER_BIT);if(stream){const x=Math.max(0,Math.floor((f.w-view[2]*f.k)/2)),y=Math.max(0,Math.floor((f.h-view[3]*f.k)/2));gl.enable(gl.SCISSOR_TEST);gl.scissor(x,y,Math.max(1,f.w-2*x),Math.max(1,f.h-2*y));}gl.uniform4fv(viewLoc,f.box);gl.bindBuffer(gl.ARRAY_BUFFER,pos);
 geometryFrame++;geometryComputations=0;geometryHits=0;positionUploads=0;positionUploadBytes=0;textureBinds=0;boundTexture=null;cachedMask=null;maskPasses=0;drawCalls=0;multiplyCopies=0;selectBlend("normal");if(definitions.length)customValues(definitions,current,overrides,custom);if(nodes.length)deformerMatrices(nodes,current,matrices,locals,values,custom);
 try{prepareBackdrop(f.w,f.h);for(const layer of layers)paintLayer(layer);}catch(e){
  loaded=false;gl.colorMask(true,true,true,true);gl.disable(gl.STENCIL_TEST);gl.disable(gl.SCISSOR_TEST);gl.enable(gl.BLEND);gl.clear(gl.COLOR_BUFFER_BIT);win.sbrLoadError=["multiply_budget","multiply_allocation","multiply_copy"].includes(e.message)?e.message:"draw_failed";dispose("error");return;
 }
 if(win.sbrModelStats){win.sbrModelStats.lastDrawTextureBinds=textureBinds;win.sbrModelStats.lastMaskPasses=maskPasses;win.sbrModelStats.lastDrawCalls=drawCalls;win.sbrModelStats.lastGeometryComputations=geometryComputations;win.sbrModelStats.lastGeometryHits=geometryHits;win.sbrModelStats.lastPositionUploads=positionUploads;win.sbrModelStats.lastPositionUploadBytes=positionUploadBytes;win.sbrModelStats.lastPhysicsSteps=physics&&!win.sbrTrackingHeld?physicsPlan.jobs.length:0;win.sbrModelStats.lastMultiplyCopies=multiplyCopies;win.sbrModelStats.compositeScratchPixels=backdropW*backdropH;}
 if(timingEnabled){windowTotals[0]++;windowTotals[1]+=drawCalls;windowTotals[2]+=geometryComputations;windowTotals[3]+=geometryHits;windowTotals[4]+=positionUploads;windowTotals[5]+=positionUploadBytes;const ms=performance.now()-started;windowTotals[6]=Math.max(windowTotals[6],Math.min(10000000,Math.max(0,Math.round(ms*1000))));if(Number.isFinite(ms)&&ms>=0&&ms<=10000){if(timing.length===(win.location.pathname==="/benchmark"?360:120))timing.shift();timing.push(ms);}}
 win.sbrFrames++;win.sbrState="loaded";if(connectPreview&&capturePending&&!moving){capturePending=false;try{if(gl.getError()!==gl.NO_ERROR||gl.isContextLost())throw Error("capture");win.sbrCaptureResult=canvas.toDataURL("image/png");}catch(e){win.sbrCaptureResult="capture_failed";}}if(moving)schedule();else last=0;}
 function schedule(){if(!disposed&&!queued&&!win.sbrPaused){queued=true;frameRequest=win.requestAnimationFrame(draw);}}
 win.sbrSetPaused=value=>{const next=value===true;if(!!win.sbrPaused===next)return;win.sbrPaused=next;last=0;if(!next)schedule();};
 win.sbrSetTrackingHold=value=>{const next=value===true;if(!!win.sbrTrackingHeld===next)return;win.sbrTrackingHeld=next;last=0;if(!next)schedule();};
 win.setPose=(...p)=>{if(win.sbrTrackingHeld)return;const next=pose(p);if(sameValues(target,next))return;target=next;schedule();};
 if(connectPreview){win.sbrCaptureResult=null;win.sbrCapturePose=(base,manual)=>{if(disposed||!loaded||capturePending||!Array.isArray(base)||base.length!==limits.length||!base.every((v,i)=>Number.isFinite(v)&&v>=limits[i][0]&&v<=limits[i][1])||!Array.isArray(manual)||manual.length!==definitions.length||!manual.every(v=>v===null||(Number.isFinite(v)&&Math.abs(v)<=1)))return false;win.sbrCaptureResult=null;target=pose(base);overrides=manual.slice();capturePending=true;schedule();return true;};}
 if(win.location.pathname==="/mesh-preview")win.sbrSetCustomPose=v=>{if(Array.isArray(v)&&v.length===definitions.length&&v.every(x=>x===null||(Number.isFinite(x)&&Math.abs(x)<=1))&&!sameValues(overrides,v)){overrides=v.slice();schedule();}};
 win.sbrSetView=(z,x,y,f)=>{const next=camera(f,stream,z,x,y);if(sameValues(view,next))return;view=next;schedule();};win.addEventListener("resize",schedule);if(win.ResizeObserver){observer=new win.ResizeObserver(schedule);observer.observe(canvas);}
 win.sbrOverlayBounds=()=>[view[2]/view[3],1];
 win.sbrSetMeshPressure=value=>{
  const next=adaptiveMesh?Math.max(0,Math.min(2,Number(value)||0)):0;
  const changed=pressure!==next;pressure=next;if(!loaded)return;
  if(!changed&&win.sbrModelStats&&win.sbrModelStats.meshPressure===next)return;
  let vertices=0,reduced=0;
  for(const l of layers){
   if(!l.authoredGrid){vertices+=l.mesh.uv.length/2;continue;}
   const n=runtimeGrid({...l,grid:l.authoredGrid},pressure,maskIds.has(l.id)||chains.has(l.deformer));
   l.mesh=buffers(n);vertices+=(n+1)*(n+1);if(n<l.authoredGrid)reduced++;
  }
  if(win.sbrModelStats){win.sbrModelStats.runtimeVertices=vertices;win.sbrModelStats.reducedLayers=reduced;win.sbrModelStats.meshPressure=pressure;}
  schedule();
 };
 function resetTimingWindow(){timing=[];windowTotals.fill(0);windowStart=performance.now();}
 win.sbrSetTiming=enabled=>{const next=enabled===true;if(next!==timingEnabled){resetTimingWindow();timingEnabled=next;}};
 win.sbrTakeMetrics=()=>{
  if(!win.sbrModelStats||!loaded)return null;
  const s=win.sbrModelStats,t=timingSummary(timing);timing=[];
  return [s.version,s.layers,s.vertices,s.runtimeVertices,s.texturePixels,s.allocatedTexturePixels,s.textureCount,s.atlasPages,s.masked,s.reducedLayers,s.meshPressure,s.lastDrawTextureBinds,t.samples,Math.round(t.mean*1000),Math.round(t.p95*1000),s.atlasFallback?1:0];
 };
 win.sbrTakeRuntimeMetrics=()=>{
  if(!timingEnabled)return null;
  const base=win.sbrTakeMetrics();if(!base)return null;
  const result=base.concat([Math.max(0,Math.round(performance.now()-windowStart)),...windowTotals,positionBufferBytes]);resetTimingWindow();return result;
 };
 // Benchmark entry points exist only in the isolated local benchmark page.
 if(win.location.pathname==="/benchmark"){
  let active=false,origin=0;
  function animate(now){benchmarkRequest=null;if(disposed||!active||!loaded)return;const t=(now-origin)/1000;win.setPose(18*Math.sin(t*1.6),9*Math.cos(t*1.3),12*Math.sin(t*.8),Math.max(0,Math.sin(t*3)),Math.max(0,Math.sin(t*3+.3)),.5+.4*Math.sin(t*4),.3,0,0,0,0,0,0);benchmarkRequest=win.requestAnimationFrame(animate);}
  win.sbrBenchmarkStart=()=>{if(!loaded||active)return;active=true;origin=performance.now();benchmarkRequest=win.requestAnimationFrame(animate);};
  win.sbrBenchmarkMeasure=()=>{if(!loaded||!active)return -1;resetTimingWindow();timingEnabled=true;return win.sbrFrames;};
  win.sbrBenchmarkFinish=()=>{active=false;if(benchmarkRequest!==null){win.cancelAnimationFrame(benchmarkRequest);benchmarkRequest=null;}const values=win.sbrTakeMetrics();win.sbrSetTiming(false);return values;};
 }
 // Decode/upload sequentially, preserving painter order and limiting transient image allocations.
 async function loadLayers(plan,layout){
  const list=[],pages=[],uploaded=new Map();
  try{
   if(plan){for(const p of plan.pages){pages.push({...p,tex:texture(p.w,p.h)});}atlasPages=pages.length;}
   if(manifest){for(let i=0;i<manifest.layers.length;i++){
    const layer=manifest.layers[i],index=layout.indices[i],descriptor=layout.unique[index];if(disposed)throw Error("disposed");if(gl.isContextLost())throw Error("context lost");
    const shared=uploaded.get(index);if(shared){list.push(add(layer,null,null,null,shared));win.sbrLoadProgress.loaded=list.length;continue;}
    const img=await new Promise((resolve,reject)=>{
     const image=new Image();
     const clear=()=>{image.onload=null;image.onerror=null;cancelDecode=null;};
     cancelDecode=()=>{clear();image.removeAttribute("src");reject(Error("disposed"));};
     image.onload=()=>{clear();resolve(image);};
     image.onerror=()=>{clear();image.removeAttribute("src");reject(Error("image_decode"));};
     image.src=descriptor.src;
    });
    try{if(disposed)throw Error("disposed");if(gl.isContextLost())throw Error("context lost");if(img.naturalWidth!==descriptor.size.w||img.naturalHeight!==descriptor.size.h)throw Error("image_header");const slot=plan?plan.slots[index]:null,entry=add(layer,img,slot,slot?pages[slot.page]:null);list.push(entry);uploaded.set(index,{tex:entry.tex,uvRect:entry.uvRect,width:descriptor.size.w,height:descriptor.size.h});win.sbrLoadProgress.loaded=list.length;}finally{img.onload=null;img.onerror=null;img.removeAttribute("src");}
   }}else{const demoLayers=demo(doc);win.sbrLoadProgress.total=demoLayers.length;for(const l of demoLayers){list.push(add(l,l.source));win.sbrLoadProgress.loaded=list.length;}}
   if(!hasStencil&&list.some(l=>l.mask))throw Error("stencil unavailable");
   return list;
  }catch(e){clearTextures();throw e;}
 }
 let uniqueTextureCount=0,uniqueTexturePixels=0;
 async function load(){
  let plan=null;const layout=manifest?textureLayout(manifest.layers,splitTextures,maxTexture,largeProfile):null;
  if(layout){if(largeProfile&&uvPrecision!=="highp"&&layout.unique.some(d=>d.size.w>2048||d.size.h>2048))throw Error("texture budget");uniqueTextureCount=layout.unique.length;uniqueTexturePixels=layout.uniquePixels;}
  if(!largeProfile&&manifest&&manifest.version>=3&&uvPrecision==="highp"&&opts.get("atlas")!=="0"){
   try{plan=atlasPlan(layout.unique.map(d=>d.size),maxTexture);}catch(e){plan=null;}
  }
  if(plan){try{return await loadLayers(plan,layout);}catch(e){if(disposed||gl.isContextLost()||["image_decode","image_header","stencil unavailable"].includes(e.message))throw e;atlasFallback=true;win.sbrLoadProgress.loaded=0;}}
  return loadLayers(null,layout);
 }
 load().then(list=>{if(disposed)return;layers=list;preparePositions(layers);physicsPlan=physicsJobs(layers);byId=new Map(layers.map(l=>[l.id,l]));win.sbrModelStats={version:manifest?manifest.version:0,layers:layers.length,vertices:layers.reduce((n,l)=>n+l.mesh.uv.length/2,0),texturePixels,allocatedTexturePixels:allocatedPixels,textureCount:ownedTextures.size,uniqueTextureCount:manifest?uniqueTextureCount:layers.length,uniqueTexturePixels:manifest?uniqueTexturePixels:texturePixels,atlasPages,atlasFallback,masked:layers.filter(l=>l.mask).length,physicsMembers:physicsPlan.members,physicsGroups:physicsPlan.groups,physicsStates:physicsPlan.jobs.length,lastPhysicsSteps:0,lastDrawTextureBinds:0,positionBufferBytes,persistentPositions,lastPositionUploads:0,lastPositionUploadBytes:0,runtimeVertices:layers.reduce((n,l)=>n+l.mesh.uv.length/2,0),reducedLayers:0,meshPressure:0};loaded=true;win.sbrSetMeshPressure(pressure);schedule();}).catch(e=>{if(disposed)return;const reason=e&&e.message;win.sbrLoadError=["context lost","image_decode","image_header","texture budget","texture allocation","texture upload","atlas_upload","atlas_canvas","stencil unavailable","position budget","position allocation"].includes(reason)?reason:"load_failed";dispose(gl.isContextLost()?"contextlost":"error");});
}
const api={pose,sameValues,grid,deform,geometryInputs,cachedGeometry,positionSlots,needsPositionUpload,camera,resolution,paramValue,sample,spring,physicsJobs,stepPhysics,validatePhysicsGroups,geometryBudget,maskPassCount,validateCompositing,customDefinitions,customValues,deformerGraph,deformerMatrices,applyAffine,composeAffine,validateWarp,applyWarp,warpChains,indexedGeometry,atlasPlan,pngSize,textureDescriptor,textureLayout,runtimeGrid,timingSummary,mount};if(typeof module!=="undefined"&&module.exports)module.exports=api;else root.SBRMesh=api;
})(typeof window!=="undefined"?window:this);
