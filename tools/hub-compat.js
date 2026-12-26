/* Read-only transport preflight for Hub exports, not an Android MeshPack replacement. */
'use strict';
const mesh=require('../tests/fixtures/legacy-renderer/mesh.js');
const LIMITS=Object.freeze({layerCaps:Object.freeze([0,24,24,64,64,128,128,128,128,128,128,128,198,262,320,320]),vertices:8192,pixels:8000000,pngBytes:3*1024*1024,pngPerLayer:2*1024*1024,fileBytes:4*1024*1024,maxDimension:2048});
const kinds=new Set(['body','hairBack','neck','face','eyeL','eyeR','irisL','irisR','browL','browR','mouth','hairFront','accessory']);
function check(v,reason){if(!v)throw Error(reason);}
function integer(v,min,max){return Number.isSafeInteger(v)&&v>=min&&v<=max;}
function inspect(raw){
 check(typeof raw==='string'&&Buffer.byteLength(raw,'utf8')<=LIMITS.fileBytes,'file budget');
 const model=JSON.parse(raw);
 check(model&&integer(model.version,1,15)&&Array.isArray(model.layers),'version or layers');
 const budget=mesh.geometryBudget(model);mesh.deformerGraph(model);
 let pngBytes=0,texels=0,triangles=0;const seen=new Set(),masked=new Set(),present=new Set();
 for(const l of model.layers){
  check(kinds.has(l.kind),'layer kind');present.add(l.kind);
  check([l.x,l.y,l.w,l.h].every(Number.isFinite)&&l.x>=0&&l.y>=0&&l.w>=1&&l.h>=1&&l.x+l.w<=260.001&&l.y+l.h<=330.001,'placement');
  if(model.version>=2){
   check(typeof l.id==='string'&&/^[A-Za-z][A-Za-z0-9_-]{0,39}$/.test(l.id)&&!seen.has(l.id),'layer id');
   if(l.mask!==undefined){check(seen.has(l.mask)&&!masked.has(l.mask),'mask order');masked.add(l.id);}
   seen.add(l.id);
  }
  const prefix='data:image/png;base64,';
  check(typeof l.png==='string'&&l.png.startsWith(prefix),'PNG data URI');
  const encoded=l.png.slice(prefix.length);
  check(encoded.length<=Math.ceil(LIMITS.pngPerLayer/3)*4,'PNG encoded budget');
  const png=Buffer.from(encoded,'base64');
  check(png.length>=45&&png.length<=LIMITS.pngPerLayer&&png.toString('base64')===encoded,'PNG bytes');
  const size=mesh.pngSize(l.png);
  check(integer(size.w,1,LIMITS.maxDimension)&&integer(size.h,1,LIMITS.maxDimension),'PNG dimensions');
  pngBytes+=png.length;texels+=size.w*size.h;
  check(pngBytes<=LIMITS.pngBytes&&texels<=LIMITS.pixels,'texture budget');
  if(l.mesh)triangles+=l.mesh.triangles.length/3;else if(model.version>=2)triangles+=2*l.grid*l.grid;
 }
 check(['body','face','eyeL','eyeR','mouth'].every(k=>present.has(k)),'required kinds');
 return {scope:'geometry-and-transport-preflight',androidValidated:false,version:model.version,layers:budget.layers,vertices:model.version===1?null:budget.vertices,triangles:model.version===1?null:triangles,masked:budget.masked,texels,pngBytes,fileBytes:Buffer.byteLength(raw,'utf8')};
}
module.exports={LIMITS,inspect};
if(require.main===module){
 const fs=require('node:fs');
 try{const path=process.argv[2];check(path,'usage: node tools/hub-compat.js export.sbrmesh');check(fs.statSync(path).size<=LIMITS.fileBytes,'file budget');console.log(JSON.stringify(inspect(fs.readFileSync(path,'utf8')),null,2));}
 catch(e){console.error('Preflight failed: '+e.message);process.exitCode=1;}
}
