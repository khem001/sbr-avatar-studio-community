import test from "node:test";import assert from "node:assert/strict";import {PoseMotion} from "./avatar-motion.mjs";
test("elapsed time, fast mouth, smooth head",()=>{
 const a=new PoseMotion(),b=new PoseMotion();for(const p of [a,b]){p.set([30,0,0,1,0,1]);p.step(0);}
 for(let t=10;t<=100;t+=10)a.step(t);for(let t=20;t<=100;t+=20)b.step(t);
 assert.ok(Math.abs(a.current[0]-b.current[0])<1e-8);assert.ok(a.current[0]<30&&a.current[0]>20);assert.ok(a.current[5]>.99);
});
test("hold and pause do not catch up; invalid samples ignored",()=>{
 const p=new PoseMotion();p.set([30]);p.step(0);p.step(16);const v=p.current[0],time=p.time;
 p.hold(true);p.set([-30]);p.step(10000);assert.equal(p.current[0],v);assert.equal(p.time,time);
 p.hold(false);p.set([NaN]);p.step(10001);assert.equal(p.current[0],v);
 p.set([-30]);p.step(10017);assert.ok(p.current[0]<v);
 p.resetClock();const t=p.time;p.step(20000);assert.equal(p.time,t);
});

test("native digits map independently to declared rig controls and decay with old packets",async()=>{
 const {nativePoseValues,fingerBindingPlan,fingerParameterValue}=await import("./avatar-motion.mjs");
 const packet=Array(50).fill(0);packet[23]=.8;packet[39]=.5;packet[40]=1;
 const params=["SbrFinger_index_1_R","SbrFinger_index_2_R","SbrFinger_index_L","SbrFinger_middle_1_L","SbrFinger_middle_2_L","SbrFinger_unknown_L"].map(id=>({id,min:-12,max:12,default:0}));
 const bindings=fingerBindingPlan(params,new Set(["SbrFinger_middle_2_L"])),values=nativePoseValues(packet);
 const result=Object.fromEntries(bindings.map(b=>[b.id,fingerParameterValue(b,values)]));
 assert.ok(Math.abs(result.SbrFinger_index_1_R-9.6)<1e-9);
 assert.equal(result.SbrFinger_index_2_R,0);assert.equal(result.SbrFinger_index_L,12);
 assert.equal(result.SbrFinger_middle_1_L,0);assert.equal(Object.keys(result).length,4);
 const pose=new PoseMotion();pose.set(values);pose.step(0);pose.step(50);
 assert.ok(pose.current[14]>0);pose.hold(true);const before=pose.current.slice();pose.step(1000);assert.deepEqual(pose.current,before);
 pose.hold(false);pose.set(nativePoseValues([0,0,0]));pose.step(1050);pose.step(1100);assert.ok(pose.current[14]<before[14]);
});

test("upper body maps mirrored shoulders and elbows, exclusive wrist owner, neutral and declared bounds",async()=>{
 const {nativePoseValues,upperBodyBindingPlan,upperBodyParameterValue}=await import("./avatar-motion.mjs");
 const packet=Array(52).fill(0);
 packet[13]=15;packet[14]=40;packet[15]=-45;packet[16]=-20;packet[17]=30;packet[50]=20;packet[51]=-25;
 const params=[
  {id:"ParamBodyAngleZ",min:-10,max:10,default:0},
  ...["L","R"].flatMap(s=>[{id:"ParamArm"+s,min:-8,max:32,default:0},{id:"ParamElbow"+s,min:-10,max:90,default:0},{id:"ParamWrist"+s,min:-1,max:1,default:0}]),
  {id:"SbrWrist_L",min:-25,max:25,default:0},
  {id:"ParamBodyAngleX",min:-10,max:10,default:0}
 ];
 const plan=upperBodyBindingPlan(params),values=nativePoseValues(packet);
 const result=Object.fromEntries(plan.map(b=>[b.id,upperBodyParameterValue(b,values)]));
 assert.deepEqual(result,{ParamBodyAngleZ:10,ParamArmR:32,ParamElbowR:45,ParamWristR:-.8,ParamArmL:20,ParamElbowL:30,SbrWrist_L:25});
 assert.ok(!upperBodyBindingPlan(params,new Set(["SbrWrist_L","ParamArmR"])).some(b=>["SbrWrist_L","ParamWristL","ParamArmR"].includes(b.id)));
 const old=nativePoseValues(packet.slice(0,20));assert.ok(plan.every(b=>upperBodyParameterValue(b,old)===b.neutral));
 const legacy=nativePoseValues(packet.slice(0,50));assert.equal(upperBodyParameterValue(plan.find(b=>b.id==="SbrWrist_L"),legacy),0);
 const pose=new PoseMotion();pose.set(values);pose.step(0);pose.step(50);const previous=pose.current.slice();pose.hold(true);pose.set(old);pose.step(5000);assert.deepEqual(pose.current,previous);
 pose.hold(false);pose.set(old);pose.step(5050);pose.step(5100);assert.ok(pose.current[42]<previous[42]);
});


test("backward pose timestamps do not rewind the active clock",()=>{
 const a=new PoseMotion(),b=new PoseMotion();for(const p of [a,b]){p.set([30]);p.step(100);p.step(120);}
 const before=a.current.slice();a.step(90);a.step(Infinity);assert.deepEqual(a.current,before);
 a.step(140);b.step(140);assert.equal(a.time,b.time);assert.deepEqual(a.current,b.current);
 a.resetClock();a.step(1);assert.equal(a.time,b.time);
});

test("shared smoothing coefficients reproduce the original per-channel trajectory exactly",()=>{
 const p=new PoseMotion();
 const rates=[28,28,28,60,60,85,55,40,40,38,38,...Array(30).fill(22),...Array(7).fill(18)];
 const expected=p.current.slice();let last=null;
 for(const [frame,t] of [0,8,16,33,50,83,100,200,217,250].entries()){
  p.set(rates.map((_,i)=>Math.sin((i+1)*(frame+1)*.19)*(i<3||i>=41?20:1)));
  const dt=last===null?0:Math.max(0,Math.min(.05,(t-last)/1000));last=t;
  for(let i=0;i<expected.length;i++){
   const d=p.target[i]-expected[i];
   expected[i]=Math.abs(d)<.0001?p.target[i]:expected[i]+d*(-Math.expm1(-dt*rates[i]));
  }
  assert.deepEqual(p.step(t),expected);
 }
});


test("tracked aperture follows authored neutral and endpoints without expression reopening a blink",async()=>{
 const {trackedAperture,eyeExpressionEffect,applyEyeExpression}=await import("./avatar-motion.mjs");
 const eye={min:.2,max:1.5,default:1.1},mouth={min:-.1,max:2,default:.2};
 assert.equal(trackedAperture(eye,0,true),1.1);
 assert.ok(Math.abs(trackedAperture(eye,1,true)-.2)<1e-10);
 assert.equal(trackedAperture(mouth,0,false),.2);assert.equal(trackedAperture(mouth,1,false),2);
 assert.equal(trackedAperture(mouth,NaN,false),.2);
 const e=eyeExpressionEffect(eye,eye.max,.8);
 assert.ok(e<0&&e>-1);
 assert.equal(applyEyeExpression(eye,eye.min,e),eye.min);
 assert.ok(applyEyeExpression(eye,eye.default,e)<eye.default);
 assert.ok(Math.abs(applyEyeExpression(eye,eye.default,0)-eye.default)<1e-10);
 for(const x of [0,.1,.3,.5,1]){
  assert.equal(trackedAperture({min:0,max:1,default:1},x,true),1-x);
  assert.equal(trackedAperture({min:0,max:1,default:0},x,false),x);
 }
});
test("expression weight decreases use fade out and ordered changes fade in",async()=>{
 const {expressionMixDuration}=await import("./avatar-motion.mjs");
 const defs=[{id:"a",fadeIn:.1,fadeOut:.8},{id:"b",fadeIn:.3,fadeOut:.2}];
 const a=w=>({id:"a",weight:w}),b=w=>({id:"b",weight:w});
 assert.equal(expressionMixDuration([],[a(1)],defs,.4),100);
 assert.equal(expressionMixDuration([a(1)],[a(.4)],defs,.4),800);
 assert.equal(expressionMixDuration([a(.4)],[a(1)],defs,.4),100);
 assert.equal(expressionMixDuration([a(1)],[b(1)],defs,.4),800);
 assert.equal(expressionMixDuration([a(1),b(1)],[b(1),a(1)],defs,.4),300);
 assert.equal(expressionMixDuration([a(1),b(1)],[a(1),b(.5)],defs,.4),200);
 assert.equal(expressionMixDuration([a(1)],[a(1)],defs,.4),0);
});
