import {IkiPlayer,PhysicsMotion,HairChainMotion} from "@ikijs/engine";
import {loadIkiModel,StandardParameter as P,type IkiModel} from "@ikijs/format";
const canvas=document.querySelector<HTMLCanvasElement>("#avatar")!;
const w=window as any,q=new URLSearchParams(location.search);
const MAX=32*1024*1024;
let player:IkiPlayer|undefined,physics:PhysicsMotion|undefined,chains:HairChainMotion|undefined,model:IkiModel|undefined,raf=0,paused=false,dead=false;
w.sbrState="loading";
const finite=(x:number,lo:number,hi:number,def=0)=>Number.isFinite(x)?Math.max(lo,Math.min(hi,x)):def;
function view(z:number,x:number,y:number,frame:string){if(!player||!model)return;const f=({full:1,waist:1.45,bust:1.9,face:2.6} as Record<string,number>)[frame]??1;
 const scale=f*finite(z,50,350,100)/100, width=model.canvas.width/scale,height=model.canvas.height/scale;
 player.setView({width,height,x:-finite(x,-100,100)*width/100,y:finite(y,-100,100)*height/100+(f-1)*height*.30});}
w.sbrSetView=view;
w.setPose=(yaw=0,pitch=0,roll=0,blinkL=0,blinkR=0,mouth=0,smile=0,gazeX=0,gazeY=0,browL=0,browR=0)=>{
 if(!player)return;const pairs:[string,number][]=[[P.AngleX,finite(yaw,-30,30)],[P.AngleY,-finite(pitch,-25,25)],[P.AngleZ,finite(roll,-25,25)],[P.EyeOpenLeft,1-finite(blinkL,0,1)],[P.EyeOpenRight,1-finite(blinkR,0,1)],[P.MouthOpen,finite(mouth,0,1)],[P.MouthForm,finite(smile,0,1)],[P.EyeballX,finite(gazeX,-1,1)],[P.EyeballY,-finite(gazeY,-1,1)],[P.BrowLeftY,finite(browL,-1,1)],[P.BrowRightY,finite(browR,-1,1)]];
 for(const [id,value] of pairs)player.setParameter(id,value);
};
function tick(now:number){if(dead||paused||!player)return;physics?.update(now);chains?.update(now);if(w.sbrState==="loading")w.sbrState="loaded";raf=requestAnimationFrame(tick);}
w.sbrSetPaused=(value:boolean)=>{if(dead||!player||paused===value)return;paused=value;cancelAnimationFrame(raf);if(value)player.stop();else{player.start();raf=requestAnimationFrame(tick);}};
function shutdown(){dead=true;cancelAnimationFrame(raf);player?.destroy();player=undefined;}
canvas.addEventListener("webglcontextlost",e=>{e.preventDefault();w.sbrState="contextlost";shutdown();});
window.addEventListener("pagehide",shutdown);
function validate(model:IkiModel){if(model.parts.length>128||(model.textures??[]).length>8)throw Error("Model complexity");let pixels=0;for(const t of model.textures??[]){const src=t.source;if(!src.startsWith("data:image/png;base64,")||src.length>MAX)throw Error("Embedded PNG required");const b=Uint8Array.from(atob(src.slice(22,70)),x=>x.charCodeAt(0));const d=new DataView(b.buffer);if(b.length<24||[137,80,78,71,13,10,26,10].some((n,i)=>b[i]!==n)||d.getUint32(8)!==13||d.getUint32(12)!==0x49484452)throw Error("PNG header");const width=d.getUint32(16),height=d.getUint32(20);if(!width||!height||width>4096||height>4096||(pixels+=width*height)>32000000)throw Error("Texture budget");}}
(async()=>{try{
 const response=await fetch("./local-model",{cache:"no-store"});if(!response.ok)throw Error("Local model unavailable");
 const bytes=await response.arrayBuffer();if(!bytes.byteLength||bytes.byteLength>MAX)throw Error("Model size");
 model=loadIkiModel(new TextDecoder("utf-8",{fatal:true}).decode(bytes));validate(model);
 if(dead)return;player=new IkiPlayer(canvas);const result=await player.load(model);if(dead)return;if(result.superseded||result.failedTextures.length)throw Error("Texture failure");
 if(q.get("physics")!=="0"){const read=(id:string)=>player!.getParameter(id),sink=(id:string,value:number)=>player!.setParameter(id,value);physics=new PhysicsMotion(model.physics??[],model.parameters,read,sink);chains=new HairChainMotion(model.physicsChains??[],model.parameters,model.deformers??[],read,sink);}
 view(Number(q.get("zoom")??100),Number(q.get("x")??0),Number(q.get("y")??0),q.get("frame")??"full");
 player.start();raf=requestAnimationFrame(tick);
 }catch(e){console.error("Iki runtime",e);shutdown();w.sbrState="error";}})();
