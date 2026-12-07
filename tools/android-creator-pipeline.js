'use strict';
// Server-side integration module, not a deployed MCP server. Only trusted file bytes and scoped command transport.
const crypto=require('node:crypto');
const MAX=2*1024*1024, CHUNK=4500, RESULT_CHUNK=24000;
const KINDS=new Set(['body','hairBack','neck','face','eyeL','eyeR','irisL','irisR','browL','browR','mouth','hairFront','accessory']);
const HASH=/^[a-f0-9]{64}$/, UUID=/^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/;
const sha=b=>crypto.createHash('sha256').update(b).digest('hex');
function requireOk(ok,message){if(!ok)throw Error(message);}
const CRC_TABLE=Uint32Array.from({length:256},(_,n)=>{for(let i=0;i<8;i++)n=(n&1)?(0xedb88320^(n>>>1)):n>>>1;return n>>>0;});
function crc32(bytes,start,end){let crc=0xffffffff;for(let i=start;i<end;i++)crc=CRC_TABLE[(crc^bytes[i])&255]^(crc>>>8);return (crc^0xffffffff)>>>0;}
function pngInfo(bytes){
 requireOk(Buffer.isBuffer(bytes)&&bytes.length>=45&&bytes.length<=MAX,'PNG size');
 requireOk(bytes.subarray(0,8).equals(Buffer.from([137,80,78,71,13,10,26,10]))&&bytes.readUInt32BE(8)===13&&bytes.toString('ascii',12,16)==='IHDR','PNG header');
 const width=bytes.readUInt32BE(16),height=bytes.readUInt32BE(20);
 requireOk(width>=1&&height>=1&&width<=2048&&height<=2048,'PNG dimensions');
 // Mirror Android PngLayer's static PNG framing checks. Bitmap decode and model budgets remain authoritative on device.
 let p=8,count=0,idat=false,ended=false;
 while(p<=bytes.length-12){
  const len=bytes.readUInt32BE(p),type=bytes.toString('latin1',p+4,p+8);
  requireOk(len<=bytes.length-p-12&&++count<=1024&&/^[A-Za-z]{4}$/.test(type),'PNG chunk bounds');
  requireOk(crc32(bytes,p+4,p+8+len)===bytes.readUInt32BE(p+8+len),'PNG CRC');
  requireOk(count===1?type==='IHDR'&&len===13:type!=='IHDR','PNG IHDR');
  requireOk(!['acTL','fcTL','fdAT','iCCP','zTXt','iTXt'].includes(type),'PNG unsupported chunk');
  requireOk(!/^[A-Z]/.test(type)||['IHDR','PLTE','IDAT','IEND'].includes(type),'PNG critical chunk');
  if(type==='IDAT')idat=true;
  p+=len+12;
  if(type==='IEND'){requireOk(len===0&&idat&&p===bytes.length,'PNG IEND');ended=true;break;}
 }
 requireOk(ended,'PNG incomplete');
 return {width,height,sha256:sha(bytes),total_bytes:bytes.length};
}
function validateLayer(layer){
 requireOk(layer&&typeof layer.id==='string'&&/^[A-Za-z][A-Za-z0-9_-]{0,39}$/.test(layer.id)&&KINDS.has(layer.kind),'Layer id/kind');
 const fields={x:layer.x,y:layer.y,w:layer.w,h:layer.h,grid:layer.grid??4};
 requireOk([fields.x,fields.y,fields.w,fields.h].every(Number.isFinite)&&fields.x>=0&&fields.y>=0&&fields.w>=1&&fields.h>=1&&fields.x+fields.w<=260.001&&fields.y+fields.h<=330.001,'Layer placement');
 requireOk(Number.isInteger(fields.grid)&&fields.grid>=2&&fields.grid<=12,'Grid');
 return fields;
}
function canonical(value){if(Array.isArray(value))return '['+value.map(canonical).join(',')+']';if(value&&typeof value==='object')return '{'+Object.keys(value).sort().map(k=>JSON.stringify(k)+':'+canonical(value[k])).join(',')+'}';return JSON.stringify(value);}
function requestId(job,step,op,args){return 'creator_'+sha(canonical([job,step,op,args]));}
function validRevision(r){return r&&UUID.test(r.project_id)&&Number.isSafeInteger(r.revision)&&r.revision>0&&HASH.test(r.normalized_sha256);}
class Pipeline{
 // command must authorize the owner/installation, enqueue once, await actual device result, persist
 // immutable request/result, and on retries return the SAME receipt or explicit pending/error.
 // A fresh job id is required for a new intentional mutation; never reuse after deleting a project.
 constructor({job,command,resolveFile}){
  requireOk(typeof job==='string'&&job.length>=8&&job.length<=128&&typeof command==='function'&&typeof resolveFile==='function','Pipeline dependencies');
  this.job=job;this.command=command;this.resolveFile=resolveFile;
 }
 async call(step,operation,args){
  const request_id=requestId(this.job,step,operation,args);
  requireOk(Buffer.byteLength(JSON.stringify({protocol:'sbr-avatar-local/1',request_id,operation,expires_at:9999999999,args}))<=8192,'Request too large');
  const envelope=await this.command({request_id,operation,args});
  requireOk(envelope&&envelope.protocol==='sbr-avatar-local/1'&&envelope.source==='android-local'&&envelope.request_id===request_id&&envelope.operation===operation&&envelope.status==='ok'&&envelope.result,'Device result pending/error or mismatched');
  return envelope.result;
 }
 async asset(step,file){
  // resolveFile accepts ONLY a user/ChatGPT-authorized file handle from the MCP host.
  // It must enforce streaming size bounds and reject arbitrary URLs, never forward credentials.
  const bytes=await this.resolveFile(file,MAX),info=pngInfo(bytes),{sha256,total_bytes}=info;
  let state=await this.call(step+':status','asset.status',{sha256,total_bytes});
  const check=s=>requireOk(s.sha256===sha256&&s.total_bytes===total_bytes&&Number.isSafeInteger(s.next_offset)&&s.next_offset>=0&&s.next_offset<=total_bytes&&typeof s.ready==='boolean'&&(!s.ready||s.next_offset===total_bytes),'Asset receipt mismatch');
  check(state);
  while(!state.ready){
   // A cancelled Android promotion can leave a complete .part with ready=false.
   // Replay its final bytes to let Android verify and promote it; use a separate immutable request ID.
   const promote=state.next_offset===total_bytes;
   const offset=promote?Math.max(0,total_bytes-CHUNK):state.next_offset,chunk=bytes.subarray(offset,offset+CHUNK);
   state=await this.call(step+(promote?':promote:':':chunk:')+offset,'asset.append',{sha256,total_bytes,offset,base64:chunk.toString('base64')});
   check(state);requireOk(state.next_offset>=offset+chunk.length&&(!promote||state.ready),'Asset offset mismatch');
  }
  return info;
 }
 async release(step,hash){
  const r=await this.call(step,'asset.release',{sha256:hash});
  requireOk(r.sha256===hash&&r.released===true,'Release receipt mismatch');
 }
 async checkedPatch(step,revision,operations){
  requireOk(validRevision(revision)&&Array.isArray(operations)&&operations.length>=1&&operations.length<=16&&typeof step==='string'&&step.length>0,'Patch input');
  const args={project_id:revision.project_id,revision:revision.revision,operations};
  const dry=await this.call(step+':check','draft.patch_check',args);
  requireOk(dry.project_id===revision.project_id&&dry.revision===revision.revision&&dry.base_sha256===revision.normalized_sha256&&HASH.test(dry.candidate_sha256)&&dry.persisted===false,'Dry-run receipt mismatch');
  const committed=await this.call(step+':commit','draft.patch',args);
  requireOk(validRevision(committed)&&committed.project_id===revision.project_id&&committed.revision===revision.revision+1&&committed.normalized_sha256===dry.candidate_sha256,'Commit receipt mismatch');
  return committed;
 }
 // Creates one staged part per step. No hidden-pixel synthesis, no fabricated alignment.
 // Caller must durably record each returned receipt and use a stable unique step per part.
 async create({name,layer,file,step='first'}){
  requireOk(typeof name==='string'&&name.trim().length>0&&name.length<=80,'Project name');
  const fields=validateLayer(layer),asset=await this.asset(step,file);
  let revision=await this.call(step+':create','draft.create_asset',{sha256:asset.sha256,name,layer_id:layer.id,kind:layer.kind});
  requireOk(validRevision(revision)&&revision.revision===1,'Create receipt mismatch');
  revision=await this.checkedPatch(step+':place',revision,[{type:'layer.set',layer_id:layer.id,fields}]);
  await this.release(step+':release',asset.sha256);
  return revision;
 }
 async add({revision,layer,file,step}){
  requireOk(validRevision(revision)&&typeof step==='string'&&step.length>0,'Add input');
  const fields=validateLayer(layer),asset=await this.asset(step,file);
  const next=await this.checkedPatch(step+':place',revision,[{type:'layer.add_asset',sha256:asset.sha256,new_id:layer.id,kind:layer.kind},{type:'layer.set',layer_id:layer.id,fields}]);
  await this.release(step+':release',asset.sha256);
  return next;
 }
 // Replace a generated part without changing authored geometry. Android enforces identical pixel canvas and lock/revision checks.
 async replace({revision,layer_id,file,step}){
  requireOk(validRevision(revision)&&typeof step==='string'&&step.length>0&&typeof layer_id==='string'&&/^[A-Za-z][A-Za-z0-9_-]{0,39}$/.test(layer_id),'Replace input');
  const asset=await this.asset(step,file);
  const next=await this.checkedPatch(step+':replace',revision,[{type:'layer.replace_asset',layer_id,sha256:asset.sha256}]);
  await this.release(step+':release',asset.sha256);
  return next;
 }
 async inspect(revision,step='inspect'){
  requireOk(validRevision(revision),'Revision input');
  const args={project_id:revision.project_id,revision:revision.revision};
  const plan=await this.call(step+':plan','draft.creator_plan',args);
  const quality=await this.call(step+':quality','draft.quality_inspect',{...args,offset:0});
  for(const r of [plan,quality])requireOk(r.project_id===args.project_id&&r.revision===args.revision&&r.normalized_sha256===revision.normalized_sha256,'Inspection receipt mismatch');
  return {plan,quality,visual_review_required:true,auto_publish:false};
 }
 async preview(revision,pose,physics=false,step='preview'){
  requireOk(validRevision(revision)&&pose&&typeof pose==='object'&&!Array.isArray(pose)&&typeof physics==='boolean','Preview input');
  const args={project_id:revision.project_id,revision:revision.revision};
  let receipt=await this.call(step+':render','draft.preview',{...args,pose,physics});
  const hash=receipt.sha256,total=receipt.total_bytes,width=receipt.width,height=receipt.height;
  requireOk(HASH.test(hash)&&Number.isSafeInteger(total)&&total>=45&&total<=MAX,'Preview metadata');
  let offset=0;const chunks=[];
  for(;;){
   requireOk(receipt.project_id===args.project_id&&receipt.revision===args.revision&&receipt.sha256===hash&&receipt.total_bytes===total&&receipt.width===width&&receipt.height===height&&receipt.mime_type==='image/png'&&receipt.offset===offset,'Preview binding mismatch');
   requireOk(typeof receipt.base64==='string'&&receipt.base64.length<=32000,'Preview chunk size');
   const chunk=Buffer.from(receipt.base64,'base64');requireOk(chunk.length>0&&chunk.length<=RESULT_CHUNK&&chunk.toString('base64')===receipt.base64&&receipt.next_offset===offset+chunk.length&&receipt.next_offset<=total,'Preview chunk invalid');
   chunks.push(chunk);offset=receipt.next_offset;requireOk(receipt.done===(offset===total),'Preview completion mismatch');
   if(receipt.done)break;
   receipt=await this.call(step+':read:'+offset,'draft.preview_read',{...args,sha256:hash,offset});
  }
  const bytes=Buffer.concat(chunks,total);requireOk(sha(bytes)===hash,'Preview hash mismatch');const info=pngInfo(bytes);requireOk(info.width===width&&info.height===height,'Preview dimensions mismatch');
  // MCP host must expose these verified bytes as image content, not a guessed visual score.
  return {project_id:args.project_id,revision:args.revision,sha256:hash,mime_type:'image/png',bytes,visual_review_required:true};
 }
}
module.exports={Pipeline,pngInfo,validateLayer,requestId};
