import assert from "node:assert/strict";
import {resolve} from "node:path";
import {createServer} from "vite";
const vite=await createServer({server:{middlewareMode:true,watch:null},appType:"custom"});
try{
 const {PhysicsMotion,HairChainMotion}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/index.ts"));
 const {FixedStepClock}=await vite.ssrLoadModule("/@fs"+resolve("../../packages/engine/src/frame-clock.ts"));
 const a=new FixedStepClock(),b=new FixedStepClock();
 assert.equal(a.advance(NaN),0);assert.equal(a.isSeedFrame,true);
 a.advance(100);b.advance(100);a.advance(120);b.advance(120);
 assert.equal(a.advance(90),0);assert.equal(a.advance(Infinity),0);
 assert.equal(a.advance(140),b.advance(140));assert.equal(a.remainderS,b.remainderS);
 const params=[{id:"head",min:-1,max:1,default:0},{id:"sway",min:-20,max:20,default:0}];
 const spring={id:"spring",inputs:[{parameter:"head",weight:1,mode:"lag"}],output:{parameter:"sway",scale:7},mass:1,stiffness:40,damping:8};
 const chain={id:"chain",anchorDeformer:"root",gravity:{angle:-90,strength:5},segments:[{output:{parameter:"sway",scale:1},mass:1,stiffness:25,damping:5,restAngle:20,limitToParameterRange:true}]};
 const deformers=[{id:"root",pivot:{x:0,y:0},transform:{rotation:25}}];
 for(const kind of ["spring","chain"]){
  const create=()=>{
   let value=0,reads=0,last;const read=()=>{reads++;return value;},sink=(_,v)=>{last=v;};
   const driver=kind==="spring"?new PhysicsMotion([spring],params,read,sink):new HairChainMotion([chain],params,deformers,read,sink);
   return {driver,set:v=>value=v,reads:()=>reads,last:()=>last};
  };
  const x=create(),y=create();
  x.driver.update(NaN);assert.equal(x.reads(),0);assert.equal(x.last(),undefined);
  x.driver.update(100);y.driver.update(100);
  x.set(.8);y.set(.8);x.driver.update(120);y.driver.update(120);
  assert.equal(x.last(),y.last());
  const held=x.last(),reads=x.reads();
  x.set(-.8);x.driver.update(90);x.driver.update(Infinity);assert.equal(x.last(),held);assert.equal(x.reads(),reads);
  x.set(NaN);x.driver.update(140);y.driver.update(140);
  assert.ok(Number.isFinite(x.last()));assert.equal(x.last(),y.last());
  x.set(.2);y.set(.2);x.driver.update(160);y.driver.update(160);
  assert.equal(x.last(),y.last());assert.deepEqual(x.driver.resets,[0]);
 }
 console.log("Physics clock, dropped input, backward frame and spring/chain recovery proof passed");
}finally{await vite.close();}
