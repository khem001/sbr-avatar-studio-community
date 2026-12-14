import test from "node:test";
import assert from "node:assert/strict";
import {createFromReviewedLayers} from "./image-agent-bridge.mjs";
import {nextAgentStep} from "./agent-task.mjs";
const hash="a".repeat(64),image="b".repeat(64);
const report={format:"sbr-layer-review/1",source_sha256:image,bundle_sha256:hash,visual_review:"required",layers:["body","face","eye_L","eye_R","mouth"].map(role=>({role,sha256:"c".repeat(64)}))};
const registration={format:"sbr-layer-registration/1",visual_accepted:true,rig_created:false,source_sha256:hash,image_sha256:image,bytes:100};
const input={id:"imagejob",report,registration,verifiedBundle:{sha256:hash,bytes:100},capabilities:{agent:true,write:true,publish:true},sourceConfirmed:true};
test("reviewed registered exact source enters existing agent planner",()=>{
 const {request}=nextAgentStep(createFromReviewedLayers(input));assert.equal(request.operation,"iki.create");assert.deepEqual(request.args,{source_sha256:hash});
});
test("reject stale registration, unreviewed source, missing authenticated confirmation and missing grants",()=>{
 for(const change of [{sourceConfirmed:false},{registration:{...registration,visual_accepted:false}},{registration:{...registration,source_sha256:image}},{verifiedBundle:{sha256:image,bytes:100}},{verifiedBundle:{sha256:hash,bytes:101}},{capabilities:{agent:true}},{report:{...report,source_sha256:hash}}])assert.throws(()=>createFromReviewedLayers({...input,...change}));
});

test("review bridge refuses incomplete required roles and broken finger parents before create",()=>{
 const layers=roles=>roles.map(role=>({role,sha256:"c".repeat(64)}));
 const base=["body","face","eye_L","eye_R","mouth"];
 for(const names of [base.filter(r=>r!=="body"),base.filter(r=>r!=="mouth"),[...base,"lip_upper"],[...base,"extra_body_finger_index_L"],[...base,"arm_L","extra_body_hand_L","extra_body_finger_index_2_L"],[...base,"arm_L","extra_body_hand_L","extra_body_finger_index_L","extra_body_finger_index_1_L"]]){
  assert.throws(()=>createFromReviewedLayers({...input,report:{...report,layers:layers(names)}}));
 }
 const valid=[...base,"arm_L","extra_body_hand_L","extra_body_finger_index_1_L","extra_body_finger_index_2_L"];
 assert.equal(nextAgentStep(createFromReviewedLayers({...input,report:{...report,layers:layers(valid)}})).request.operation,"iki.create");
});

test("review bridge accepts expanded 32-role local batch and refuses 33",()=>{
 const layers=[...report.layers,...Array.from({length:27},(_,i)=>({role:"extra_body_piece_"+i,sha256:"d".repeat(64)}))];
 assert.equal(nextAgentStep(createFromReviewedLayers({...input,report:{...report,layers}})).request.operation,"iki.create");
 assert.throws(()=>createFromReviewedLayers({...input,report:{...report,layers:[...layers,{role:"extra_body_over",sha256:"e".repeat(64)}]}}));
});
