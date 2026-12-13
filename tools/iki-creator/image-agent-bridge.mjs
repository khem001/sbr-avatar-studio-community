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
 // Local exported JSON is NOT a native queue receipt. A future authenticated
 // transport must separately confirm the exact source on the target installation.
 need(sourceConfirmed===true,"Authenticated source confirmation required");
 return createAgentTask({id,source_sha256:registration.source_sha256,capabilities});
}
