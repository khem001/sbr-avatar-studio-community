/* SBR SVG rig, original project code. No external assets or network. */
(function(root){
'use strict';
const clamp=(v,a,b)=>Math.max(a,Math.min(b,v));
const bounds=[[ -30,30],[-25,25],[-25,25],[0,1],[0,1],[0,1],[0,1],[-1,1],[-1,1],[-1,1],[-1,1],[0,1],[0,1],[-18,18],[-155,155],[-130,130],[-155,155],[-130,130],[0,1],[0,1]];
function normalize(input){return bounds.map(([a,b],i)=>clamp(Number.isFinite(input[i])?input[i]:0,a,b));}
function geometry(p,hair=0){
 const [yaw,pitch,roll,blinkL,blinkR,jaw,smile,gazeX,gazeY,browL,browR,pucker,funnel,lean,armL,foreL,armR,foreR,gripL,gripR]=normalize(p);
 const shift=yaw*.23, chin=jaw*5, width=10+smile*5-pucker*5-funnel*2;
 const x=130+shift*.4,y=148-smile*2, top=Math.max(.4,jaw*3+funnel*1.4), bottom=Math.max(.5,jaw*13+funnel*3);
 const left=x-width,right=x+width;
 return {
  head:'translate('+yaw*.17+' '+pitch*.15+') rotate('+roll+' 130 155) translate(130 0) scale('+(1-Math.abs(yaw)*.004)+' 1) translate(-130 0)',
  body:'rotate('+(roll*.14+lean*.65)+' 130 285)',
  armLayer:'rotate('+(roll*.14+lean*.65)+' 130 285)',
  armL:'translate(55 205) rotate('+armL+')',armR:'translate(205 205) rotate('+armR+')',
  foreL:'translate(0 61) rotate('+foreL+')',foreR:'translate(0 61) rotate('+foreR+')',
  handL:'translate(0 55) scale(1 '+(1-gripL*.48)+')',handR:'translate(0 55) scale(1 '+(1-gripR*.48)+')',
  armOpacityL:clamp((Math.abs(armL)+Math.abs(foreL))/18,0,1),armOpacityR:clamp((Math.abs(armR)+Math.abs(foreR))/18,0,1),
  face:'M72 72 Q76 40 130 40 Q185 40 188 72 L'+(181+shift*.2)+' 123 Q'+(173+shift*.4)+' 157 '+(130+shift)+' '+(178+chin)+' Q'+(87+shift*.4)+' 157 '+(79+shift*.2)+' 123Z',
  nose:'M'+(130+shift)+' 112 L'+(125+shift)+' 132 L'+(132+shift)+' 135',
  eyeL:'translate('+(100+shift*.6)+' 108) scale(1 '+Math.max(.045,1-blinkL)+')',
  eyeR:'translate('+(160+shift*.6)+' 108) scale(1 '+Math.max(.045,1-blinkR)+')',
  pupil:'translate('+clamp(gazeX*8,-8,8)+' '+clamp(gazeY*5,-5,5)+')',
  browL:'translate('+shift*.6+' '+(-browL*7)+') rotate('+(-browL*7)+' 100 93)',
  browR:'translate('+shift*.6+' '+(-browR*7)+') rotate('+(browR*7)+' 160 93)',
  mouth:'M'+left+' '+y+' Q'+x+' '+(y-top*2)+' '+right+' '+y+' Q'+x+' '+(y+bottom*2)+' '+left+' '+y+'Z',
  teeth:'M'+(x-width*.58)+' '+(y-.1)+' Q'+x+' '+(y-top*1.0)+' '+(x+width*.58)+' '+(y-.1)+' Q'+x+' '+(y+Math.min(2,bottom*.24))+' '+(x-width*.58)+' '+(y-.1)+'Z',
  tongue:'M'+(x-width*.43)+' '+(y+bottom*.67)+' Q'+x+' '+(y+bottom*.24)+' '+(x+width*.43)+' '+(y+bottom*.67)+' Q'+x+' '+(y+bottom*1.05)+' '+(x-width*.43)+' '+(y+bottom*.67)+'Z',
  smile:'M'+left+' '+y+' Q'+x+' '+(y+1+smile*6)+' '+right+' '+y,
  inner:clamp((jaw-.045)*5,0,1), closed:1-clamp(jaw*10+funnel*2,0,1),
  hair:'M73 73 Q'+(65+hair*.2)+' 135 '+(80+hair)+' 177 L'+(69+hair*1.3)+' 202 Q'+(57+hair*.5)+' 166 58 120Z M186 69 Q'+(197+hair*.2)+' 136 '+(180+hair)+' 180 L'+(192+hair*1.3)+' 203 Q'+(206+hair*.5)+' 168 202 114Z'
 };
}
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
function mount(doc,win,custom=false){
 const $=id=>doc.getElementById(id), pupils=Array.from(doc.querySelectorAll('.pupil'));
 const attr=(id,k,v)=>{const el=$(id);if(el)el.setAttribute(k,String(v));};
 const options=new URLSearchParams(win.location.search);const physics=options.get('physics')!=='0';
 const svg=doc.querySelector('svg');
 win.sbrSetView=(z,x,y,mode)=>{const factor={full:1,waist:.86,bust:.65,face:.45}[mode]||1,zoom=clamp(Number(z)/100,.5,3.5),vw=260*factor/zoom,vh=330*factor/zoom;if(svg){if(options.get('stream')==='1')svg.setAttribute('viewBox',[-13,-13,286,330*factor+13].join(' '));else svg.setAttribute('viewBox',[(260-vw)/2-x*vw/100,-y*vh/100,vw,vh].join(' '));}};
 win.sbrSetView(Number(options.get('zoom')||100),Number(options.get('x')||0),Number(options.get('y')||0),options.get('frame')||'full');
 const fps=Math.max(15,Math.min(144,Number(options.get('fps')||60))),arms=options.get('arms')==='1';
 let target=normalize([]),current=target.slice(),hair=0,last=0,pending=false;const hairSpring={x:0,v:0};win.sbrFrames=0;win.sbrState="loading";
 function frame(now){
  pending=false;if(win.sbrPaused||win.sbrTrackingHeld){last=0;return;}if(last&&now-last<1000/Math.min(fps,win.sbrRenderCap||fps)-1.2){schedule();return;}const dt=last?clamp((now-last)/1000,.001,.1):.016;last=now;
  let moving=false;
  for(let i=0;i<current.length;i++){
   const d=target[i]-current[i];const k=i===5||i===11||i===12?65:i===3||i===4?34:19;
   current[i]=Math.abs(d)<.002?target[i]:current[i]+d*(1-Math.exp(-dt*k));
   if(target[i]!==current[i])moving=true;
  }
  if(physics){const goal=clamp(-current[2]*.4-current[0]*.15,-15,15);spring(hairSpring,goal,dt,95,9);hair=hairSpring.x;if(Math.abs(goal-hair)>.03||Math.abs(hairSpring.v)>.03)moving=true;}
  const g=geometry(current,hair);
  for(const id of ['head','body','eyeL','eyeR','browL','browR','armLayer','armL','armR','foreL','foreR','handL','handR'])attr(id,'transform',g[id]);
  attr('armL','opacity',custom?g.armOpacityL:1);attr('armR','opacity',custom?g.armOpacityR:1);
  if(custom){
   const [yaw,pitch,roll,bl,br,jaw,smile,gx,gy,bL,bR,pucker,funnel]=current;
   attr('mouth','transform','translate(130 148) scale('+Math.max(.45,1+smile*.45-pucker*.4-funnel*.15)+' '+Math.max(.055,jaw+funnel*.3)+') translate(-130 -148)');
   attr('sideHair','transform','translate('+hair*.4+' 0) rotate('+hair*.25+' 130 90)');
   pupils.forEach(e=>e.setAttribute('transform',g.pupil));
  }else{
  for(const [id,key] of [['faceShape','face'],['nose','nose'],['mouthOpen','mouth'],['teeth','teeth'],['tongue','tongue'],['smile','smile'],['sideHair','hair']])attr(id,'d',g[key]);
  pupils.forEach(e=>e.setAttribute('transform',g.pupil));
  attr('teeth','opacity',g.inner);attr('tongue','opacity',g.inner);attr('smile','opacity',g.closed);attr('mouthOpen','opacity',1-g.closed*.8);
  }
  win.sbrFrames++;win.sbrState="loaded";if(moving)schedule();else last=0;
 }
 function schedule(){if(!pending&&!win.sbrPaused&&!win.sbrTrackingHeld){pending=true;win.requestAnimationFrame(frame);}}
 win.sbrSetPaused=value=>{const next=value===true;if(!!win.sbrPaused===next)return;win.sbrPaused=next;last=0;if(!next)schedule();};
 win.sbrSetTrackingHold=value=>{const next=value===true;if(!!win.sbrTrackingHeld===next)return;win.sbrTrackingHeld=next;last=0;if(!next)schedule();};
 win.setPose=(...p)=>{if(win.sbrTrackingHeld)return;const next=normalize(p);if(!arms){for(let n=13;n<20;n++)next[n]=0;}if(next.every((v,i)=>v===target[i]))return;target=next;schedule();};
 schedule();
}
const api={normalize,geometry,spring,mount};if(typeof module!=='undefined'&&module.exports)module.exports=api;else root.AvatarRig=api;
})(typeof window!=='undefined'?window:this);
