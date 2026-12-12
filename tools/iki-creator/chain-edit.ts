import type {EditCommand,EditorDocument} from "@ikijs/editor";
import type {IkiPhysicsChain} from "@ikijs/format";
// The pinned editor exposes spring commands but no chain command. Preserve the
// entire authored chain and change only a single existing segment's coefficient.
export class SetChainSegment implements EditCommand{
 readonly label="Tune chain segment";
 private previous:IkiPhysicsChain|undefined;
 constructor(private id:string,private segment:number,private key:string,private value:number){}
 apply(doc:EditorDocument){
  const chain=doc.getModel().physicsChains?.find(c=>c.id===this.id);
  if(!chain||!chain.segments[this.segment])throw Error("Chain segment missing");
  const next=structuredClone(chain),s=next.segments[this.segment],v=this.value;
  if(!Number.isFinite(v))throw Error("Nonfinite chain coefficient");
  if(this.key==="scale")s.output.scale=v;
  else if(this.key==="mass"||this.key==="stiffness"||this.key==="damping"||this.key==="restAngle")s[this.key]=v;
  else throw Error("Unknown chain field");
  // Conservative edit-only fixed-step guard. Not a mathematical proof of
  // nonlinear chain stability; untouched imported coefficients are preserved.
  if(s.mass<.1||s.mass>10||s.stiffness<0||s.stiffness>200||s.damping<0||s.damping>40||Math.abs(s.output.scale)>4||
    (s.stiffness+next.gravity.strength)/s.mass>1800||s.damping/s.mass>90)throw Error("Physics coefficient outside safe edit range");
  if(!this.previous)this.previous=structuredClone(chain);
  const list=doc.getModel().physicsChains!;const index=list.findIndex(c=>c.id===this.id);
  list[index]=next;
  try{doc.toIkiModel();}catch(e){list[index]=chain;throw e;}
 }
 invert(doc:EditorDocument){
  const list=doc.getModel().physicsChains!,index=list.findIndex(c=>c.id===this.id);
  if(index<0||!this.previous)throw Error("Chain undo target missing");list[index]=structuredClone(this.previous);
 }
}
