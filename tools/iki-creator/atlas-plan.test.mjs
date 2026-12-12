import test from "node:test";import assert from "node:assert/strict";import {atlasPlan,atlasBudget,planPages} from "./atlas-plan.mjs";
test("one crop shared by all derived parts without changing ownership",()=>{
 const layers=[{role:"arm_L",cropW:100,cropH:200},{role:"lash_L",cropW:50,cropH:20}];
 const p=atlasPlan(layers,r=>r==="arm_L"?["arm_L","forearm_L","elbow_L"]:["lash_L","lash_closed_L","lash_smile_L"]);
 assert.equal(p.sources.length,2);assert.equal(p.owners.size,6);assert.equal(p.owners.get("elbow_L"),"arm_L");assert.equal(p.owners.get("lash_smile_L"),"lash_L");
 assert.throws(()=>atlasPlan(layers,()=>["same"]));assert.throws(()=>atlasPlan([{role:"tiny",cropW:1,cropH:2}],r=>[r]));
});
test("check atlas allocation before creating canvas",()=>{assert.equal(atlasBudget({pageWidth:100,pageHeight:200},4096,32000000),20000);assert.throws(()=>atlasBudget({pageWidth:4097,pageHeight:1},4096,32000000));assert.throws(()=>atlasBudget({pageWidth:4096,pageHeight:4096},4096,1000000));});

test("multi-page plan preserves sources and total budget",()=>{
 const sources=[{id:"a",width:7,height:7},{id:"b",width:7,height:7},{id:"c",width:7,height:7}];
 const pack=(rows,pad)=>({pageWidth:9*rows.length,pageHeight:9,padding:pad,placements:rows.map((r,i)=>({...r,x:i*9,y:0}))});
 const out=planPages(sources,pack,2,10,243,8);
 assert.equal(out.pages.length,3);assert.equal(out.pixels,243);
 assert.deepEqual(out.pages.flatMap(p=>p.placements.map(r=>r.id)),["a","b","c"]);
 assert.throws(()=>planPages(sources,pack,2,10,242));
 assert.throws(()=>planPages(sources,pack,2,10,243,2));
 assert.throws(()=>planPages(sources,pack,2,8,243));
});
