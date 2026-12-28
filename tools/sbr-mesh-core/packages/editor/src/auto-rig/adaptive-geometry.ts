/** Bounded geometry evidence from measured opaque runs, no new rig format.
 * All positions are crop row coordinates; no claim of anatomical detection.
 */
function singleWidth(runs: number[] | undefined): number {
  return runs?.length === 2 ? runs[1] - runs[0] : 0;
}
// One shared definition of connected single-run joint evidence. Adjacent
// rows must overlap substantially: a transparent gap or displaced island
// cannot be promoted to a measured elbow/wrist.
export function connectedJointBand(runs:number[][],lo:number,hi:number,minimum=3):boolean{
 if(!Number.isInteger(lo)||!Number.isInteger(hi)||lo<0||hi>=runs.length||hi<lo)return false;
 for(let j=lo;j<=hi;j++){
  const a=runs[j],aw=singleWidth(a);
  if(!Number.isFinite(aw)||aw<minimum)return false;
  if(j===lo)continue;
  const b=runs[j-1],bw=singleWidth(b);
  if(Math.min(a[1],b[1])-Math.max(a[0],b[0])<Math.min(aw,bw)*.4)return false;
 }
 return true;
}
/** Source-space contact over three consecutive measured alpha rows.
 * Weak, disconnected or absent evidence is inert. */
export function sharedAttachmentBand(
 child:{bbox:{x:number;y:number;w:number;h:number};rowRuns?:number[][]},
 parent:{bbox:{x:number;y:number;w:number;h:number};rowRuns?:number[][]},
 row:number,x:number,
):{left:number;right:number}|undefined{
 if(!child.rowRuns||!parent.rowRuns||!Number.isFinite(row)||!Number.isFinite(x))return undefined;
 const y=Math.floor(row);
 let left=-Infinity,right=Infinity;
 for(let k=y-1;k<=y+1;k++){
  const a=child.rowRuns[k-child.bbox.y],b=parent.rowRuns[k-parent.bbox.y];
  if(!a||a.length!==2||a[1]-a[0]<3||!b||!b.length||b.length%2)return undefined;
  if(x<a[0]||x>=a[1])return undefined;
  const overlaps=[];
  for(let j=0;j<b.length;j+=2){
   const lo=Math.max(a[0],b[j]),hi=Math.min(a[1],b[j+1]);
   if(hi-lo>=Math.max(3,(a[1]-a[0])*.35))overlaps.push({left:lo,right:hi});
  }
  if(overlaps.length!==1)return undefined;
  left=Math.max(left,overlaps[0].left);right=Math.min(right,overlaps[0].right);
 }
 return right-left>=3?{left,right}:undefined;
}
/** Keep supported pivots; correct only small horizontal offsets into
 * measured contact. No elbow-row or topology change. */
export function shoulderContactX(
 child:Parameters<typeof sharedAttachmentBand>[0],
 parent:Parameters<typeof sharedAttachmentBand>[1],
 row:number,x:number,radius:number,
):number{
 if(!Number.isFinite(radius)||radius<=0)return x;
 const band=sharedAttachmentBand(child,parent,row,x);
 if(!band||x>=band.left+.5&&x<=band.right-.5)return x;
 const target=Math.max(band.left+.5,Math.min(band.right-.5,x));
 return Math.abs(target-x)<=Math.min(radius*.5,child.bbox.w*.2)?target:x;
}
/** Keep the nominal shoulder whenever its contact band exists. If the
 * nominal row misses the torso, look only toward the painted proximal
 * end, within half the cap radius and 5% of the arm height. A connected
 * child path and the same three-row overlap proof are required. */
export function shoulderContactPoint(
 child:Parameters<typeof sharedAttachmentBand>[0],
 parent:Parameters<typeof sharedAttachmentBand>[1],
 row:number,x:number,radius:number,
):{row:number;x:number}{
 const fallback={row,x:shoulderContactX(child,parent,row,x,radius)};
 if(!Number.isFinite(radius)||radius<=0||!child.rowRuns||!parent.rowRuns||
    !Number.isFinite(row)||!Number.isFinite(x)||sharedAttachmentBand(child,parent,row,x))return fallback;
 const limit=Math.floor(Math.min(radius*.5,child.bbox.h*.05));
 const nominal=Math.floor(row)-child.bbox.y;
 for(let delta=1;delta<=limit;delta++){
  const candidate=row-delta,k=Math.floor(candidate)-child.bbox.y;
  if(!connectedJointBand(child.rowRuns,k-1,nominal))break;
  const band=sharedAttachmentBand(child,parent,candidate,x);
  if(!band)continue;
  const target=Math.max(band.left+.5,Math.min(band.right-.5,x));
  if(Math.abs(target-x)>Math.min(radius*.5,child.bbox.w*.2))continue;
  return {row:candidate,x:target};
 }
 return fallback;
}
/** Add rows near abrupt silhouette changes, never remove a base row.
 * Base endpoints and special rig knots are preserved. */
export function contourRows(base: number[], runs: number[][] | undefined, height: number, limit = 4): number[] {
  if (!runs || runs.length !== height || height < 12 || base.length < 2) return base;
  const candidates: { y: number; score: number }[] = [];
  for (let k = 2; k < height - 2; k++) {
    const a = runs[k - 2], b = runs[k + 2];
    if (!a.length || !b.length) continue;
    const span = Math.max(a.at(-1)! - a[0], b.at(-1)! - b[0], 1);
    const edge = (Math.abs(a[0] - b[0]) + Math.abs(a.at(-1)! - b.at(-1)!)) / span;
    // Run-count change is evidence of an island/split, not a bone or landmark.
    const score = edge + (a.length !== b.length ? 0.5 : 0);
    if (score >= 0.32) candidates.push({y:k + 0.5,score});
  }
  candidates.sort((a,b) => b.score-a.score || a.y-b.y);
  const out = base.slice();
  for (const {y} of candidates) {
    if (out.length >= base.length + limit) break;
    if (out.every(v => Math.abs(v-y) >= 3)) out.push(y);
  }
  return out.sort((a,b)=>a-b);
}
/** Select a narrow, well-supported seam near the existing elbow estimate.
 * A straight, noisy, split or ambiguous sleeve retains the original estimate.
 * This is a silhouette heuristic, not a detected joint. */
export function elbowRow(runs: number[][] | undefined, shoulder: number, last: number, nominal: number): number {
  if (!runs || last-shoulder < 30) return nominal;
  const length=last-shoulder, window=Math.max(3,Math.round(length*.08));
  const lo=Math.ceil(Math.max(shoulder+window+1,shoulder+length*.32));
  const hi=Math.floor(Math.min(last-window-1,shoulder+length*.55));
  const mean=(k:number,r:number):number=>{
    let sum=0;for(let i=k-r;i<=k+r;i++){const w=singleWidth(runs[i]);if(w<3)return 0;sum+=w;}return sum/(2*r+1);
  };
  let best=nominal,bestScore=0;
  for(let k=lo;k<=hi;k++){
    if(!connectedJointBand(runs,k-window-1,k+window+1))continue;
    const middle=mean(k,1),up=mean(k-window,1),down=mean(k+window,1);
    if(!middle||!up||!down)continue;
    const score=1-middle/Math.min(up,down);
    if(score>=.18&&(score>bestScore+1e-9||Math.abs(score-bestScore)<1e-9&&Math.abs(k-nominal)<Math.abs(best-nominal))){best=k;bestScore=score;}
  }
  return best;
}
/** Sample the existing smooth weight field with a bounded minimum number
 * of ramp cells when there is physical space. Upper attachment and hip
 * boundaries stay exact; no extra deformation or skinning system. */
export function weightRampCells(span: number, original: number): number {
  return Math.max(original, Math.min(4, Math.max(1, Math.floor(span/12))));
}

/** Refine a seam only when all observed joints agree with the same painted hanging arm. */
export function landmarkElbowRow(runs:number[][]|undefined,box:{x:number;y:number;w:number;h:number},shoulder:number,last:number,fallback:number,hint?:{shoulder:[number,number];elbow:[number,number];wrist:[number,number]}):number{
 if(!runs||!hint||last-shoulder<30)return fallback;
 const pts=[hint.shoulder,hint.elbow,hint.wrist];
 if(pts.some(p=>!Array.isArray(p)||p.length!==2||!p.every(Number.isFinite)))return fallback;
 const [s,e,w]=pts, length=last-shoulder,k=Math.floor(e[1])-box.y;
 if(e[1]-s[1]<length*.18||w[1]-e[1]<length*.18||Math.abs(s[1]-box.y-shoulder)>Math.max(8,length*.18)||k<shoulder+length*.28||k>shoulder+length*.65||Math.abs(k-fallback)>length*.18)return fallback;
 const contained=(p:[number,number])=>{
  const row=runs[Math.floor(p[1])-box.y];
  return !!row&&row.length===2&&row[1]-row[0]>=3&&p[0]>=row[0]&&p[0]<row[1];
 };
 if(!pts.every(contained))return fallback;
 const middle=runs[k];if(!middle||middle.length!==2||Math.abs(e[0]-(middle[0]+middle[1])/2)>(middle[1]-middle[0])*.35)return fallback;
 // The small elbow band alone can lie entirely inside an isolated
 // painted island. Require a connected path between the actual observed
 // shoulder and wrist as well, using the same single-run overlap rule.
 const first=Math.floor(s[1])-box.y,lastObserved=Math.floor(w[1])-box.y;
 if(!connectedJointBand(runs,Math.min(first,k-2),Math.max(lastObserved,k+2)))return fallback;
 return k;
}

/** Select a body anchor from measurable shape, not a guessed costume label.
 * The legacy fallback is kept when evidence is weak. Row coordinates are
 * crop-relative; a cropped bust never gets an invented visible hip. */
export type BodyTemplate={kind:"cropped"|"split"|"observed_hips"|"default";row:number};
/** Neutral plant line for weak/absent evidence, not a detected hip. */
export function defaultBodyRow(box:{y:number;h:number},canvasH:number):number{
 return box.y+box.h===canvasH?box.h:box.h*.5;
}
/** A single stable split detector for both public hipLine and adaptive rig.
 * Weak/transient alpha notches must not become the legacy fallback. */
export function stableLegSplit(runs:number[][]|undefined,box:{x:number;y:number;w:number;h:number}):number|undefined{
 const {x,w,h}=box;
 if(!runs||runs.length!==h||h<24||w<12)return undefined;
 // Two substantial lower runs must remain separate for a short band,
 // and a connected row must exist just above it. A single stray pixel
 // or transient notch does not establish a split-leg template.
 const band=Math.max(3,Math.min(8,Math.round(h*.035)));
 const pair=(r:number[]|undefined)=>!!r&&r.length===4&&r[1]-r[0]>=w*.1&&r[3]-r[2]>=w*.1&&r[2]-r[1]>=Math.max(2,w*.04);
 for(let k=Math.ceil(h*.35);k<=Math.floor(h*.75)&&k+band<=h;k++){
  if(!pair(runs[k])||!Array.from({length:band},(_,j)=>pair(runs[k+j])).every(Boolean))continue;
  // A stable central gap, with overlapping left/right regions throughout
  // the band, is stronger than a sequence of unrelated silhouette holes.
  const rows=runs.slice(k,k+band);
  const gapL=Math.max(...rows.map(r=>r[1])),gapR=Math.min(...rows.map(r=>r[2]));
  const leftOverlap=Math.min(...rows.map(r=>r[1]))-Math.max(...rows.map(r=>r[0]));
  const rightOverlap=Math.min(...rows.map(r=>r[3]))-Math.max(...rows.map(r=>r[2]));
  if(gapR-gapL<Math.max(2,w*.03)||gapL>x+w*.7||gapR<x+w*.3||leftOverlap<w*.07||rightOverlap<w*.07)continue;
  let joined=false;for(let j=Math.max(0,k-band*2);j<k;j++)if(singleWidth(runs[j])>=w*.35){joined=true;break;}
  if(joined)return k;
 }
 return undefined;
}
export function bodyRigTemplate(runs:number[][]|undefined,box:{x:number;y:number;w:number;h:number},canvasH:number,fallback:number,hint?:{left:[number,number];right:[number,number]}):BodyTemplate{
 const {x,y,w,h}=box;
 const base={kind:"default" as const,row:fallback};
 const split=stableLegSplit(runs,box);
 if(split!==undefined)return {kind:"split",row:split};
 if(y+h===canvasH)return {kind:"cropped",row:h};
 if(!runs||runs.length!==h||h<24||w<12)return base;
 if(!hint)return base;
 const {left:l,right:r}=hint;
 if(![l,r].every(p=>Array.isArray(p)&&p.length===2&&p.every(Number.isFinite)))return base;
 if(r[0]-l[0]<w*.15||r[0]-l[0]>w*.85||Math.abs(r[1]-l[1])>h*.06)return base;
 const k=Math.round((l[1]+r[1])/2-y);
 if(k<h*.35||k>h*.7||Math.abs(k-fallback)>h*.12||Math.abs((l[0]+r[0])/2-(x+w/2))>w*.2)return base;
 const contained=(p:[number,number])=>{const row=runs[Math.floor(p[1])-y];return !!row&&row.length===2&&p[0]>=row[0]+1&&p[0]<row[1]-1;};
 if(!contained(l)||!contained(r))return base;
 for(let j=k-2;j<=k+2;j++)if(singleWidth(runs[j])<w*.25)return base;
 return {kind:"observed_hips",row:k};
}
/** Add at most two contour-supported knots to an existing weight ramp.
 * Coordinates are crop rows; never replace the fixed endpoints. */
export function weightContourKnots(base:number[],runs:number[][]|undefined,height:number):number[]{
 if(base.length<2||base.length>=9||!runs||height<24)return base;
 const lo=base[0],hi=base[base.length-1];
 if(hi-lo<24)return base;
 const candidates=contourRows([lo,hi],runs,height,4).filter(k=>k>lo+6&&k<hi-6);
 const out=base.slice();
 for(const k of candidates){
  if(out.length>=Math.min(9,base.length+2))break;
  if(out.every(v=>Math.abs(v-k)>=6))out.push(k);
 }
 return out.sort((a,b)=>a-b);
}

// A hanging hand may have a narrower wrist followed by a wider palm.
// Require a persistent single painted run in all three bands. Never infer
// a wrist from missing alpha, a sleeve-only crop or disconnected fingers.
export type WristEvidence={row:number;span:number};
export function wristEvidence(runs:number[][]|undefined,elbow:number,last:number,hint?:{row:number;x:number}):WristEvidence|undefined{
 if(!runs||!Number.isFinite(elbow)||!Number.isInteger(last)||last>=runs.length||last-elbow<36)return undefined;
 const length=last-elbow,window=Math.max(3,Math.min(8,Math.round(length*.08)));
 const mean=(k:number)=>{let sum=0;for(let j=k-1;j<=k+1;j++){const v=singleWidth(runs[j]);if(v<4)return 0;sum+=v;}return sum/3;};
 let best:WristEvidence|undefined,score=0,observed:WristEvidence|undefined,observedDistance=Infinity;
 const validHint=hint&&Number.isFinite(hint.row)&&Number.isFinite(hint.x)&&hint.row>=elbow+length*.5&&hint.row<=elbow+length*.78;
 for(let k=Math.ceil(elbow+length*.5);k<=Math.floor(elbow+length*.78);k++){
  if(k+window+1>last)continue;
  const a=mean(k-window),b=mean(k),c=mean(k+window);
  if(!a||!b||!c||b>Math.min(a,c)*.82)continue;
  // A narrower row and a wider palm must be connected in the source art,
  // not merely present at unrelated horizontal positions.
  if(!connectedJointBand(runs,k-window-1,k+window+1,4))continue;
  const span=last-k;
  if(span<12||span>length*.5)continue;
  const q=1-b/Math.min(a,c);
  if(q>score){score=q;best={row:k,span};}
  // Observed wrist only ranks already admitted silhouette candidates.
  if(validHint&&hint){
   const distance=Math.abs(k-hint.row),row=runs[k];
   if(distance<=Math.max(3,length*.08)&&hint.x>=row[0]&&hint.x<row[1]&&distance<observedDistance){
    observed={row:k,span};observedDistance=distance;
   }
  }
 }
 return observed??best;
}
// Horizontal row displacement is a bounded shear, not independent digit
// rotation. Every vertex on a row has the same dx and unchanged y, keeping
// strip triangle areas and the elbow seam unchanged at every interpolated key.
export function wristShift(row:number,wrist:WristEvidence,value:number):number{
 const t=Math.max(0,Math.min(1,(row-wrist.row)/wrist.span));
 return Math.max(-1,Math.min(1,value))*Math.min(10,wrist.span*.18)*t*t;
}

/** Preserve every existing knot; add a few well-spaced samples of a shared
 * feature curve. Coordinates are model pixels, not guessed landmarks. */
export function featureKnots(base:number[],candidates:number[],spacing=3,limit=3):number[]{
 if(base.length<2||!base.every(Number.isFinite)||base.some((v,i)=>i>0&&v<=base[i-1])||!Number.isFinite(spacing)||spacing<=0)return base;
 const out=base.slice(),lo=base[0],hi=base[base.length-1];
 for(const value of candidates){
  if(out.length>=base.length+limit)break;
  if(Number.isFinite(value)&&value>lo&&value<hi&&out.every(v=>Math.abs(v-value)>=spacing))out.push(value);
 }
 return out.sort((x,y)=>x-y);
}
/** A shared expression frame only when both mouth drawings plausibly align.
 * An offset or unrelated drawing retains its previous independent rig. */
export function pairedMouthFrame(closed:{x0:number;x1:number;y0:number;y1:number},open:{x0:number;x1:number;y0:number;y1:number}):{c:number;half:number;amp:number}|undefined{
 const w=closed.x1-closed.x0,h=closed.y1-closed.y0,ow=open.x1-open.x0,oh=open.y1-open.y0;
 if(![w,h,ow,oh,closed.x0,closed.y0,open.x0,open.y0].every(Number.isFinite)||Math.min(w,h,ow,oh)<=0)return undefined;
 const c=(closed.x0+closed.x1)/2,oc=(open.x0+open.x1)/2;
 if(Math.abs(c-oc)>Math.min(w,ow)*.15||Math.min(w,ow)/Math.max(w,ow)<.6||Math.abs(closed.y1-open.y1)>Math.max(h,oh)*.6)return undefined;
 // Top-edge proximity alone can admit a completely detached open crop
 // when that crop is tall. Require overlap or a small measured vertical
 // gap relative to the closed stroke; otherwise keep independent art.
 const gap=Math.max(0,closed.y0-open.y1,open.y0-closed.y1);
 if(gap>Math.max(2,h*.25))return undefined;
 const half=Math.max(Math.abs(open.x0-c),Math.abs(open.x1-c),w/2);
 // Preserve the closed drawing's conservative lift; never increase it.
 return {c,half,amp:Math.min(.3*h,.12*2*half)};
}

/** Candidate ear band in measured half-width profile. Preserve the existing
 * rise/fall heuristic, but a failed early rise must not hide a later band.
 * Require a nonzero minimum band; never invent ear paint. */
export function earProfileBand(raw:number[],wMax:number,firstRow:number,lastRow:number,minRows:number,maxRows:number):{top:number;bottom:number}|undefined{
 const stride=3,step=Math.max(4,.03*wMax);
 const lo=Math.max(stride,Math.ceil(firstRow)),hi=Math.min(raw.length-1,Math.floor(lastRow));
 const minimum=Math.max(stride,Math.ceil(minRows)),maximum=Math.floor(maxRows);
 if(!Number.isFinite(step)||maximum<minimum)return undefined;
 for(let t=lo;t<hi;t++){
  if(raw[t]-raw[t-stride]<step)continue;
  for(let b=t+minimum;b<=Math.min(hi,t+maximum);b++){
   if(raw[b-stride]-raw[b]<step)continue;
   let end=b;
   for(let k=b+1;k<=Math.min(hi,b+minimum);k++)
    if(raw[k-stride]-raw[k]>=step)end=k;
   return {top:t-stride,bottom:end};
  }
 }
 return undefined;
}
/** Shared model-space columns for the curved closing line. Replace a nearby
 * interior grid sample rather than skipping the shared knot on one crop.
 * Keep each crop boundary, avoid subpixel slivers, and cap added columns. */
export function sharedFeatureColumns(base:number[],feature:{x0:number;x1:number}):number[]{
 const w=feature.x1-feature.x0;
 if(!Number.isFinite(w)||w<=0||base.length<2||!base.every(Number.isFinite)||base.some((v,i)=>i>0&&v<=base[i-1]))return base;
 const lo=base[0],hi=base[base.length-1],out=base.slice();
 const shared=[.5,.25,.75,0,1].map(t=>feature.x0+w*t);
 const spacing=Math.min(2,w*.075);
 for(const x of shared){
  if(x-lo<spacing||hi-x<spacing)continue;
  if(out.some(v=>Math.abs(v-x)<1e-8))continue;
  const near=out.findIndex((v,i)=>i>0&&i<out.length-1&&Math.abs(v-x)<spacing&&!shared.some(k=>Math.abs(k-v)<1e-8));
  const removed=near>=0?out.splice(near,1)[0]:undefined;
  if(out.every(v=>Math.abs(v-x)>=spacing))out.push(x);
  else if(removed!==undefined)out.push(removed);
  out.sort((a,b)=>a-b);
 }
 return out;
}
export const eyeSharedColumns=sharedFeatureColumns;
/** Add the same eye-space horizontal lines to the white/lash meshes when
 * the lines lie inside each crop. Existing contour and endpoints survive. */
export function eyeSharedRows(base:number[],top:number,eye:{y0:number;y1:number}):number[]{
 const height=eye.y1-eye.y0;
 if(!Number.isFinite(height)||height<=0)return base;
 return featureKnots(base,[top-(eye.y0+height*.5),top-(eye.y0+height*.25),top-(eye.y0+height*.75)],Math.max(2,height*.04),3);
}
/** Add a few measured silhouette rows without displacing the attachment
 * ramp knots. Input is descending model-space Y; contourRows uses crop Y. */
export function lockContourRows(ys:number[],top:number,height:number,runs:number[][]|undefined):number[]{
 const base=ys.map(y=>top-y).sort((a,b)=>a-b);
 return contourRows(base,runs,height,3).map(y=>top-y);
}
