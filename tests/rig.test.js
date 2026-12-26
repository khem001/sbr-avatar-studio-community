const assert=require('node:assert/strict');
const rig=require('./fixtures/legacy-renderer/rig.js');
assert.equal(rig.normalize([]).length,20);
assert.equal(rig.normalize([Infinity,NaN,100])[2],25);
const neutral=rig.geometry([]), open=rig.geometry([0,0,0,0,0,1]);
assert.notEqual(open.mouth,neutral.mouth);
assert.notEqual(open.face,neutral.face);
assert.equal(neutral.inner,0);assert.equal(open.inner,1);
const wink=rig.geometry([0,0,0,1,0]);assert.notEqual(wink.eyeL,neutral.eyeL);assert.equal(wink.eyeR,neutral.eyeR);
const gaze=rig.geometry([0,0,0,0,0,0,0,1,-1]);assert.notEqual(gaze.pupil,neutral.pupil);
assert.notEqual(rig.geometry([],10).hair,neutral.hair);
for(let i=0;i<100;i++){const p=Array.from({length:13},(_,j)=>Math.sin(i+j)*100);for(const v of Object.values(rig.geometry(p,10)))assert(!/NaN|Infinity/.test(String(v)));}
console.log('SBR rig geometry checks passed');

const upper=rig.geometry([0,0,0,0,0,0,0,0,0,0,0,0,0,12,70,45,-70,-45,1,0]);assert.notEqual(upper.armL,neutral.armL);assert.notEqual(upper.foreR,neutral.foreR);assert.notEqual(upper.handL,neutral.handL);assert.equal(neutral.armOpacityL,0);assert.equal(upper.armOpacityL,1);

const subtle=rig.geometry([0,0,0,0,0,.08]);assert.notEqual(subtle.mouth,neutral.mouth);assert(subtle.inner>0);assert(subtle.closed<neutral.closed);

{
 const callbacks=[],elements=new Map();
 const element=id=>{if(!elements.has(id))elements.set(id,{setAttribute(){}});return elements.get(id);};
 const doc={getElementById:element,querySelectorAll:()=>[],querySelector:()=>element("svg")};
 const win={location:{search:"?physics=0&fps=60"},requestAnimationFrame:cb=>callbacks.push(cb)};
 rig.mount(doc,win);let now=0;
 const tick=()=>{const cb=callbacks.shift();assert(cb);cb(now+=20);};
 tick();assert.equal(win.sbrFrames,1);assert.equal(callbacks.length,0);
 for(let i=0;i<100;i++)win.setPose(0,0,0,0,0,0);
 assert.equal(callbacks.length,0);
 win.sbrSetPaused(true);win.setPose(0,0,0,0,0,.4);assert.equal(callbacks.length,0);
 win.sbrSetPaused(false);assert.equal(callbacks.length,1);
 let guard=0;while(callbacks.length&&guard++<100)tick();
 assert(guard<100);assert.equal(callbacks.length,0);
 const frames=win.sbrFrames;win.setPose(0,0,0,0,0,.4);assert.equal(callbacks.length,0);assert.equal(win.sbrFrames,frames);
 win.setPose(0,0,0,0,0,.40001);assert.equal(callbacks.length,1);tick();
 assert.equal(callbacks.length,0);
}
console.log("SVG idle duplicate suppression, exact final pose and pause/resume passed");

{
 const callbacks=[],attrs=new Map();
 const element=id=>({setAttribute(k,v){attrs.set(id+":"+k,v);}});
 const doc={getElementById:element,querySelectorAll:()=>[],querySelector:()=>element("svg")};
 const win={location:{search:"?physics=1&fps=60"},requestAnimationFrame:cb=>callbacks.push(cb)};
 rig.mount(doc,win);let now=0;const tick=()=>callbacks.shift()(now+=20);
 tick();win.setPose(20,5,10,0,0,.8);tick();
 const frozen=JSON.stringify([...attrs]),frames=win.sbrFrames;
 win.sbrSetTrackingHold(true);while(callbacks.length)tick();
 for(let i=0;i<100;i++)win.setPose(0,0,0,0,0,0);
 assert.equal(callbacks.length,0);assert.equal(win.sbrFrames,frames);assert.equal(JSON.stringify([...attrs]),frozen);
 win.sbrSetTrackingHold(false);win.setPose(-10,0,-8,0,0,.2);tick();
 assert.notEqual(JSON.stringify([...attrs]),frozen);assert.equal(win.sbrFrames,frames+1);
}
console.log("SVG tracking hold freezes visible pose and physics; resumes on new sample");
