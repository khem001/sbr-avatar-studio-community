'use strict';
const assert=require('node:assert/strict');
const crypto=require('node:crypto');
const {Pipeline,requestId,validateLayer,pngInfo}=require('../tools/android-creator-pipeline');
const sha=b=>crypto.createHash('sha256').update(b).digest('hex');
// Tiny real PNG fixture; mock transport only, never claims Android interoperability.
const png=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGOocdzyHwAFHwJxOveMvgAAAABJRU5ErkJggg==','base64');
const id='12345678-1234-1234-1234-123456789abc';
const h1='1'.repeat(64),h2='2'.repeat(64),h3='3'.repeat(64);
const layer={id:'face',kind:'face',x:10,y:20,w:100,h:100,grid:4};
const calls=[],receipts=new Map();let revision=0,currentHash='',staged=false;
const command=async({request_id,operation,args})=>{
 if(receipts.has(request_id))return structuredClone(receipts.get(request_id));
 calls.push(operation);let result;
 switch(operation){
 case 'asset.status':result={sha256:args.sha256,total_bytes:args.total_bytes,next_offset:0,ready:false};break;
 case 'asset.append':assert.equal(args.offset,0);assert.equal(Buffer.from(args.base64,'base64').compare(png),0);staged=true;result={sha256:args.sha256,total_bytes:args.total_bytes,next_offset:args.total_bytes,ready:true};break;
 case 'draft.create_asset':assert(staged);revision=1;currentHash=h1;result={project_id:id,revision,normalized_sha256:currentHash};break;
 case 'draft.patch_check':assert.equal(args.revision,revision);result={project_id:id,revision,base_sha256:currentHash,candidate_sha256:revision===1?h2:h3,persisted:false};break;
 case 'draft.patch':assert.equal(args.revision,revision);if(args.operations.at(-1).type==='layer.replace_asset')assert.equal(args.operations.at(-1).sha256,sha(png));else assert.equal(args.operations.at(-1).fields.x,10);currentHash=revision===1?h2:h3;revision++;result={project_id:id,revision,normalized_sha256:currentHash};break;
 case 'asset.release':assert(staged);staged=false;result={sha256:args.sha256,released:true};break;
 case 'draft.creator_plan':case 'draft.quality_inspect':result={project_id:id,revision,normalized_sha256:currentHash};break;
 case 'draft.preview':result={project_id:id,revision,sha256:sha(png),mime_type:'image/png',width:1,height:1,total_bytes:png.length,offset:0,next_offset:20,done:false,base64:png.subarray(0,20).toString('base64')};break;
 case 'draft.preview_read':assert.equal(args.offset,20);result={project_id:id,revision,sha256:sha(png),mime_type:'image/png',width:1,height:1,total_bytes:png.length,offset:20,next_offset:png.length,done:true,base64:png.subarray(20).toString('base64')};break;
 default:throw Error(operation);
 }
 const envelope={protocol:'sbr-avatar-local/1',source:'android-local',request_id,operation,status:'ok',result};receipts.set(request_id,structuredClone(envelope));return envelope;
};
(async()=>{
 const p=new Pipeline({job:'fixture-123',command,resolveFile:async(file,max)=>{assert.equal(file,'authorized');assert(max>=png.length);return png;}});
 const a=await p.create({name:'QA',layer,file:'authorized'});assert.equal(a.revision,2);
 const b=await p.add({revision:a,layer:{...layer,id:'body',kind:'body'},file:'authorized',step:'body'});assert.equal(b.revision,3);
 const repeat=await p.add({revision:a,layer:{...layer,id:'body',kind:'body'},file:'authorized',step:'body'});assert.deepEqual(repeat,b);assert.equal(revision,3);
 const c=await p.replace({revision:b,layer_id:'face',file:'authorized',step:'replace-face'});assert.equal(c.revision,4);assert.equal((await p.inspect(c)).auto_publish,false);
 assert.deepEqual((await p.preview(c,{})).bytes,png);
 assert(!calls.includes('draft.publish'));assert(!staged);
 assert.equal(requestId('job','step','op',{b:2,a:1}),requestId('job','step','op',{a:1,b:2}));
 assert.throws(()=>validateLayer({...layer,x:250}));
 const bad=new Pipeline({job:'bad-job-123',resolveFile:async()=>png,command:async()=>({status:'pending'})});
 await assert.rejects(()=>bad.create({name:'QA',layer,file:'authorized'}),/pending/);
 const corrupt=new Pipeline({job:'bad-hash-123',resolveFile:async()=>png,command:async req=>{const e=await command(req);if(req.operation==='draft.preview_read')e.result.base64=Buffer.alloc(png.length-20).toString('base64');return e;}});
 await assert.rejects(()=>corrupt.preview(c,{}),/hash/);
 assert.equal(pngInfo(png).width,1);const broken=Buffer.from(png);broken[broken.length-18]^=1;assert.throws(()=>pngInfo(broken),/CRC/);
 const partialCalls=[];const partial=new Pipeline({job:'promotion-test',resolveFile:async()=>png,command:async req=>{partialCalls.push(req);const ready=req.operation==='asset.append';return {protocol:'sbr-avatar-local/1',source:'android-local',request_id:req.request_id,operation:req.operation,status:'ok',result:{sha256:sha(png),total_bytes:png.length,next_offset:png.length,ready}};}});
 assert.equal((await partial.asset('face','authorized')).sha256,sha(png));assert.deepEqual(partialCalls.map(x=>x.operation),['asset.status','asset.append']);assert.equal(partialCalls[1].args.offset,0);
 const invalid=new Pipeline({job:'invalid-png-test',resolveFile:async()=>broken,command:async()=>{throw Error('must not enqueue');}});await assert.rejects(()=>invalid.asset('face','authorized'),/CRC/);
 console.log('Android creator pipeline mock contract tests passed');
})().catch(e=>{console.error(e);process.exitCode=1;});
