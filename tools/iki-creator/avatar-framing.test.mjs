import test from "node:test";import assert from "node:assert/strict";import {measureFraming,frameView,overlayBounds} from "./avatar-framing.mjs";
const part=(id,x,y,w,h)=>({id,width:w,height:h,transform:{x,y}});
const m={canvas:{width:1000,height:1000},parts:[part("face",40,120,150,160),part("body",40,-100,220,300),part("hat",40,250,350,90),part("hair_side_L",140,100,50,200)]};
test("neutral content fit ignores transparent canvas, stable top includes hat",()=>{
 const b=measureFraming(m);assert.equal(b.source,"neutral-part-geometry");
 const full=frameView(b,"full"),bust=frameView(b,"bust");assert.ok(full.height<1000);assert.ok(bust.height<full.height);assert.ok(bust.y+bust.height/2>=295);assert.ok(bust.anchorBottom>full.anchorBottom);
 assert.deepEqual(frameView(b,"full"),full);assert.ok(full.width/full.height>0);
 const bounds=overlayBounds(full,400,600);assert.ok(bounds[1]>=.45&&bounds[1]<=1);assert.equal(bounds[0],full.width/full.height);
});
test("rotation, zoom and fallback",()=>{
 const b=measureFraming({canvas:{width:400,height:600},parts:[{...part("test",0,0,80,40),transform:{x:0,y:0,rotation:90}}]});
 assert.ok(Math.abs((b.all.x1-b.all.x0)-40)<1e-7);
 const v=frameView(b,"full"),z=frameView(b,"full",200,10,-10);assert.equal(z.width,v.width/2);assert.ok(z.x<v.x&&z.y<v.y);
 const empty=measureFraming({canvas:{width:100,height:200},parts:[]});assert.equal(empty.source,"canvas-fallback");assert.ok(frameView(empty,"face").height>200);
});
