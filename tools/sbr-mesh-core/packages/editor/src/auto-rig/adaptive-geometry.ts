/** Bounded geometry evidence from measured opaque runs, no new rig format.
 * All positions are crop row coordinates; no claim of anatomical detection.
 */
function singleWidth(runs: number[] | undefined): number {
  return runs?.length === 2 ? runs[1] - runs[0] : 0;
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
  const lo=Math.max(shoulder+window+1,Math.ceil(shoulder+length*.32));
  const hi=Math.min(last-window-1,Math.floor(shoulder+length*.55));
  const mean=(k:number,r:number):number=>{
    let sum=0;for(let i=k-r;i<=k+r;i++){const w=singleWidth(runs[i]);if(w<3)return 0;sum+=w;}return sum/(2*r+1);
  };
  let best=nominal,bestScore=0;
  for(let k=lo;k<=hi;k++){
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
 for(let j=k-2;j<=k+2;j++)if(singleWidth(runs[j])<3)return fallback;
 return k;
}
