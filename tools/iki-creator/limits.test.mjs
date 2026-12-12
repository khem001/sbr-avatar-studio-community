import test from "node:test";import assert from "node:assert/strict";import {LIMITS,inputBudget,checkSelection,pngSize,checkPixels} from "./limits.mjs";
test("file size and extension limits",()=>{assert.doesNotThrow(()=>checkSelection([{name:"face.png",size:100}]));assert.throws(()=>checkSelection([]));assert.throws(()=>checkSelection([{name:"flat.jpg",size:100}]));assert.throws(()=>checkSelection([{name:"face.png",size:LIMITS.file+1}]));assert.throws(()=>checkSelection(Array(4).fill({name:"x.png",size:LIMITS.file})));});
test("reject huge PNG before decode",()=>{const a=new Uint8Array(33);a.set([137,80,78,71,13,10,26,10,0,0,0,13,73,72,68,82]);const d=new DataView(a.buffer);d.setUint32(16,1024);d.setUint32(20,1024);assert.deepEqual(pngSize(a),[1024,1024]);d.setUint32(16,99999);assert.throws(()=>pngSize(a));assert.throws(()=>pngSize(new Uint8Array(2)));});
test("decoded aggregate cap",()=>{assert.equal(checkPixels(0,1024,1024),1048576);assert.throws(()=>checkPixels(LIMITS.pixels,1,1));assert.throws(()=>checkPixels(0,0,1));});

test("high memory input profile does not raise GPU budget",()=>{
 assert.throws(()=>checkPixels(0,4096,4096));
 assert.equal(checkPixels(0,4096,4096,inputBudget(true)),16777216);
 assert.equal(checkPixels(15*4096*4096,2048,2048,inputBudget(true)),15*4096*4096+2048*2048);
 assert.throws(()=>checkPixels(250_000_000,4096,4096,inputBudget(true)));
 assert.equal(inputBudget(true).pixels,256_000_000);
 assert.equal(LIMITS.pixels,32_000_000);
});

test("256 named source layers fit without relaxing byte and pixel caps",()=>{const files=Array.from({length:256},(_,i)=>({name:"extra_head_"+i+".png",size:100}));assert.equal(LIMITS.layers,256);assert.equal(LIMITS.parts,320);assert.doesNotThrow(()=>checkSelection(files));assert.throws(()=>checkSelection([...files,{name:"overflow.png",size:100}]));assert.equal(checkPixels(255*256*256,256,256),256*256*256);});
