// Bridge from explicitly reviewed local image evidence into the existing Iki agent planner.
// Caller verifies the actual bundle bytes and authenticates installation/source availability.
import {createAgentTask} from "./agent-task.mjs";
const HASH=/^[a-f0-9]{64}$/;
const valid=x=>typeof x==="string"&&HASH.test(x);
function need(ok,message){if(!ok)throw Error(message);}
export function createFromReviewedLayers({id,report,registration,verifiedBundle,capabilities,sourceConfirmed}){
 need(report?.format==="sbr-layer-review/1"&&valid(report.source_sha256)&&valid(report.bundle_sha256)&&report.visual_review==="required","Invalid local layer report");
 need(registration?.format==="sbr-layer-registration/1"&&registration.visual_accepted===true&&registration.rig_created===false&&registration.source_sha256===report.bundle_sha256&&registration.image_sha256===report.source_sha256,"Registration mismatch");
 need(verifiedBundle?.sha256===report.bundle_sha256&&Number.isSafeInteger(verifiedBundle.bytes)&&verifiedBundle.bytes>0&&verifiedBundle.bytes<=44*1024*1024&&verifiedBundle.bytes===registration.bytes,"Bundle evidence mismatch");
 need(Array.isArray(report.layers)&&report.layers.length>=4&&report.layers.length<=12&&report.layers.every(l=>typeof l.role==="string"&&valid(l.sha256))&&new Set(report.layers.map(l=>l.role)).size===report.layers.length,"Invalid layer evidence");
 const roles=new Set(report.layers.map(l=>l.role));
 // Mirror the minimum body/face/lip contract of the Android prompt path.
 // Do not send a reviewed but structurally incomplete source into create.
 need(["body","face","eye_L","eye_R"].every(r=>roles.has(r)),"Required body/face roles missing");
 const lips=["mouth_inner","lip_lower","lip_upper"];
 if(lips.some(r=>roles.has(r)))need(lips.every(r=>roles.has(r))&&!roles.has("mouth")&&!roles.has("mouth_open"),"Incomplete or mixed lip set");
 else need(roles.has("mouth")&&!roles.has("mouth_tongue")&&!roles.has("mouth_teeth"),"Mouth role missing or mixed");
 for(const role of roles){
  const match=/^extra_body_finger_(thumb|index|middle|ring|little)(?:_([123]))?_([LR])$/.exec(role);
  if(!role.startsWith("extra_body_finger_"))continue;
  need(match,"Invalid finger role");
  const [,digit,segment,side]=match,plain="extra_body_finger_"+digit+"_"+side;
  need(roles.has("extra_body_hand_"+side)&&roles.has("arm_"+side),"Missing finger parent");
  if(segment){need(!roles.has(plain),"Mixed finger template");if(Number(segment)>1)need(roles.has("extra_body_finger_"+digit+"_"+(Number(segment)-1)+"_"+side),"Missing finger segment");}
 }
 // Local exported JSON is NOT a native queue receipt. A future authenticated
 // transport must separately confirm the exact source on the target installation.
 need(sourceConfirmed===true,"Authenticated source confirmation required");
 return createAgentTask({id,source_sha256:registration.source_sha256,capabilities});
}
