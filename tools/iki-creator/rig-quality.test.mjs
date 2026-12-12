import test from "node:test";
import assert from "node:assert/strict";
import {accessoryMesh,isFlexibleAccessory,headIntermediatePoses} from "./rig-quality.mjs";
const image=(w,h,fn)=>{const rgba=new Uint8Array(w*h*4);for(let y=0;y<h;y++)for(let x=0;x<w;x++)rgba[(y*w+x)*4+3]=fn(x,y);return rgba;};
test("narrow accessory retains enough segments for a curved sway",()=>{
 const m=accessoryMesh(image(8,16,()=>255),8,16,{x:0,y:0,w:8,h:16});
 assert.equal(m.indices.length,24);assert.equal(new Set(m.vertices.filter((_,i)=>i%2)).size,5);
 assert.ok(isFlexibleAccessory("extra_body_scarf"));assert.ok(!isFlexibleAccessory("extra_head_pin"));
});
test("sparse art retains every visible pixel and reduces empty geometry",()=>{
 const w=96,h=96,rgba=image(w,h,(x,y)=>x===y?255:x===95-y?1:0);
 const m=accessoryMesh(rgba,w,h,{x:0,y:0,w,h});
 assert.ok(m.indices.length<4*6*6);
 for(let y=0;y<h;y++)for(let x=0;x<w;x++)if(rgba[(y*w+x)*4+3]){
  const u=(x+.5)/w,v=(y+.5)/h;
  assert.ok(m.indices.some((_,i)=>{if(i%3)return false;const q=m.indices.slice(i,i+3).map(k=>[m.uvs[2*k],m.uvs[2*k+1]]);const a=q.map((p,j)=>(q[(j+1)%3][0]-p[0])*(v-p[1])-(q[(j+1)%3][1]-p[1])*(u-p[0]));return a.every(n=>n<=1e-9)||a.every(n=>n>=-1e-9);}));
 }
 for(let i=0;i<m.indices.length;i+=3){const [a,b,c]=m.indices.slice(i,i+3).map(k=>m.vertices.slice(k*2,k*2+2));assert.ok((b[0]-a[0])*(c[1]-a[1])-(b[1]-a[1])*(c[0]-a[0])>0);}
 assert.throws(()=>accessoryMesh(new Uint8Array(4),w,h,{x:0,y:0,w,h}));
});
test("midpoint review uses actual ranges and does not modify authored keyforms",()=>{
 const model={parameters:[{id:"x",min:-30,max:30,default:0},{id:"y",min:-20,max:40,default:10}]};
 const poses=headIntermediatePoses(model,["x","y"]);assert.equal(poses.length,25);assert.ok(poses.some(p=>p.x===15&&p.y===25));assert.deepEqual(headIntermediatePoses(model,["x","z"]),[]);
});
