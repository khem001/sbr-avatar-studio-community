package com.sbr.avatar;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public final class HubReplayCacheTest {
 static int checks;
 static void check(boolean ok){if(!ok)throw new AssertionError();checks++;}
 interface Action{void run()throws Exception;}
 static void reject(Action a)throws Exception{try{a.run();}catch(IOException e){checks++;return;}throw new AssertionError("Expected rejection");}
 static HubLocalCommands.Request request(String id,String name,long now)throws Exception{return HubLocalCommands.parse(new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id",id).put("operation","draft.create_asset").put("expires_at",now+120).put("args",new JSONObject().put("sha256","a".repeat(64)).put("name",name).put("layer_id","face").put("kind","face")).toString(),now);}
 static JSONObject receipt(HubLocalCommands.Request r)throws Exception{return new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id",r.id).put("operation",r.op).put("source","android-local").put("status","ok").put("result",new JSONObject().put("revision",1));}
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("mutation-ledger").toFile();String scope="avatar.creator";long now=1000;
  try{
   HubReplayCache cache=new HubReplayCache(root);HubLocalCommands.Request r=request("a","QA",now);
   check(cache.checkpoint("device",scope,r,now).getString("state").equals("missing"));check(root.list().length==0);
   check(cache.noIntent("device",r));
   File intentTmp=new File(root,MeshRevision.hash("device\n"+r.id)+".json.tmp");Files.write(intentTmp.toPath(),new byte[]{1});
   check(!cache.noIntent("device",r));Files.delete(intentTmp.toPath());
   check(cache.begin("device",scope,r,now)==null);
   check(!cache.noIntent("device",r));
   JSONObject pending=new HubReplayCache(root).checkpoint("device",scope,r,now+1);
   check(pending.getString("state").equals("uncertain")&&!pending.getBoolean("retry_authorized")&&!pending.has("native_receipt"));
   reject(()->cache.checkpoint("device",scope,request("a","Changed",now),now+1));
   reject(()->cache.checkpoint("device","avatar.read",r,now+1));
   reject(()->new HubReplayCache(root).begin("device",scope,r,now+1));
   reject(()->new HubReplayCache(root).begin("device",scope,request("a","Changed",now),now+1));
   reject(()->cache.complete("device",scope,r,receipt(r).put("request_id","different")));
   cache.complete("device",scope,r,receipt(r));
   check(!cache.noIntent("device",r));
   JSONObject done=new HubReplayCache(root).checkpoint("device",scope,r,now+121);
   check(done.getString("state").equals("native_completed")&&done.getJSONObject("native_receipt").toString().equals(receipt(r).toString())&&!done.getBoolean("retry_authorized"));
   check(cache.checkpoint("other",scope,r,now+2).getString("state").equals("missing"));
   check(cache.checkpoint("device",scope,r,now+720).getString("state").equals("expired"));
   check(root.list().length==1);
   check(new HubReplayCache(root).begin("device",scope,r,now+2).getJSONObject("result").getInt("revision")==1);
   reject(()->cache.begin("device","avatar.read",r,now+2));
   reject(()->cache.begin("device",scope,request("a","Changed",now),now+2));
   check(cache.begin("other",scope,r,now+2)==null);
   reject(()->cache.begin("other",scope,r,now+3));
   reject(()->cache.begin("device",scope,r,now+120));
   reject(()->cache.begin("device",scope,request("a","QA",now+121),now+121));
   HubLocalCommands.Request fresh=request("fresh","QA",now+721);
   check(cache.begin("device",scope,fresh,now+721)==null);
   check(root.list().length==1);
   // Exceed the old 256 pending-record limit without evicting live records.
   for(int i=1;i<=264;i++)check(cache.begin("device",scope,request("id"+i,"QA",now+721),now+721)==null);
   check(cache.begin("device",scope,request("overflow","QA",now+721),now+721)==null);
   HubReplayCache full=new HubReplayCache(root,()->LibraryStorage.RESERVE);
   reject(()->full.begin("device",scope,request("low-disk","QA",now+721),now+721));
   check(full.checkpoint("device",scope,fresh,now+722).getString("state").equals("uncertain"));
   reject(()->new HubReplayCache(root).begin("device",scope,fresh,now+722));
   File durableRoot=new File(root,"durable");
   HubReplayCache dc=new HubReplayCache(durableRoot);
   HubLocalCommands.Request ik=HubLocalCommands.parse(new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id","iki-qa").put("operation","iki.create").put("expires_at",now+120).put("args",new JSONObject().put("source_sha256","a".repeat(64))).toString(),now);
   HubQueueContract.Lease lease=new HubQueueContract.Lease("lease_abcdefghijklmnop",ik,scope);
   JSONObject binding=new JSONObject().put("lease_id",lease.id).put("permission_epoch",3).put("module_epoch",0).put("request_sha256",HubReplayCache.fingerprint(scope,ik));
   check(dc.checkpointDurable("device",scope,ik,now,3,0).getString("state").equals("unknown"));
   check(dc.offer("device",lease,binding,now)==null);
   check(new HubReplayCache(durableRoot).checkpointDurable("device",scope,ik,now+1,3,0).getString("state").equals("never_started"));
   check(dc.offer("device",lease,binding,now+1)==null);
   reject(()->dc.begin("device",scope,ik,now+1));
   JSONObject changed=new JSONObject(binding.toString()).put("module_epoch",1);
   reject(()->dc.startOffered("device",lease,changed,now+1));
   reject(()->dc.startOffered("device",lease,binding,now+120));
   dc.startOffered("device",lease,binding,now+1);
   check(new HubReplayCache(durableRoot).checkpointDurable("device",scope,ik,now+2,3,0).getString("state").equals("started"));
   reject(()->dc.offer("device",lease,binding,now+2));
   dc.complete("device",scope,ik,receipt(ik));
   JSONObject downgraded=new HubReplayCache(durableRoot).checkpoint("device",scope,ik,now+121);
   check(downgraded.getString("state").equals("uncertain")&&!downgraded.has("native_receipt")&&!downgraded.getBoolean("retry_authorized"));
   JSONObject durableDone=new HubReplayCache(durableRoot).checkpointDurable("device",scope,ik,now+90000,3,0);
   check(durableDone.getString("state").equals("completed")&&durableDone.getJSONObject("native_receipt").toString().equals(receipt(ik).toString())&&!durableDone.getBoolean("retry_authorized"));
   check(dc.checkpointDurable("device",scope,ik,now+90000,4,0).getString("state").equals("unknown"));
   check(dc.checkpointDurable("device",scope,ik,now+120+HubReplayCache.DURABLE_GRACE,3,0).getString("state").equals("unknown"));
   check(dc.offer("device",lease,binding,now+3).getJSONObject("result").getInt("revision")==1);
   // A candidate alone is not completion. Only exact readback can finalize.
   File stagedRoot=new File(root,"staged");
   HubReplayCache sc=new HubReplayCache(stagedRoot);
   check(sc.offer("device",lease,binding,now)==null);
   sc.startOffered("device",lease,binding,now+1);
   JSONObject candidate=receipt(ik);
   String marker=sc.stageCommit("device",scope,ik,candidate);
   check(MeshRevision.validHash(marker));
   reject(()->sc.stageCommit("device",scope,ik,candidate));
   reject(()->sc.complete("device",scope,ik,receipt(ik).put("result",new JSONObject().put("revision",2))));
   HubReplayCache restarted=new HubReplayCache(stagedRoot);
   check(restarted.checkpointDurable("device",scope,ik,now+2,3,0).getString("state").equals("started"));
   check(restarted.checkpointDurable("device",scope,ik,now+2,4,0,(proofResult,m)->{throw new AssertionError("wrong epoch called proof");}).getString("state").equals("unknown"));
   check(restarted.checkpointDurable("device",scope,ik,now+2,3,0,(proofResult,m)->false).getString("state").equals("started"));
   reject(()->restarted.offer("device",lease,binding,now+2));
   JSONObject recovered=restarted.checkpointDurable("device",scope,ik,now+121,3,0,(proofResult,m)->m.equals(marker)&&proofResult.toString().equals(candidate.toString()));
   check(recovered.getString("state").equals("completed")&&!recovered.getBoolean("retry_authorized")&&recovered.getJSONObject("native_receipt").toString().equals(candidate.toString()));
   check(new HubReplayCache(stagedRoot).checkpointDurable("device",scope,ik,now+122,3,0).getString("state").equals("completed"));
   check(restarted.offer("device",lease,binding,now+3).toString().equals(candidate.toString()));
   // A recovery repair is a different durable mutation, bound to the
   // actual atomic draft pointer. Crash after intent is not completion.
   JSONObject originRequest=new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id",ik.id).put("operation",ik.op).put("expires_at",ik.expires).put("args",ik.args);
   String sourceHash="a".repeat(64),originBinding=HubQueueContract.recoveryDraftBinding("device",ik,binding);
   IkiDraftStore drafts=new IkiDraftStore(new File(root,"recovery-draft"));
   File initial=drafts.stageRecovery();Files.write(initial.toPath(),new byte[]{1,2});
   IkiDraftStore.Draft originalDraft=drafts.commitRecovery(initial,sourceHash,originBinding,()->true);
   JSONObject edit=new JSONObject().put("type","keyform.repair_local").put("id","nose").put("parameter","ParamAngleX");
   HubLocalCommands.Request repair=HubLocalCommands.parse(new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id","repair-qa").put("operation","iki.recovery_repair").put("expires_at",now+120).put("args",new JSONObject().put("original",originRequest).put("draft_sha256",originalDraft.hash).put("edit",edit)).toString(),now);
   HubQueueContract.Lease repairLease=new HubQueueContract.Lease("lease_repair_abcdefghijkl",repair,scope);
   JSONObject repairBinding=new JSONObject(binding.toString()).put("lease_id",repairLease.id).put("request_sha256",HubReplayCache.fingerprint(scope,repair));
   File repairRoot=new File(root,"repair-ledger");HubReplayCache repairCache=new HubReplayCache(repairRoot);
   check(HubReplayCache.tracked(repair.op)&&HubReplayCache.durableOperation(repair.op));
   check(repairCache.offer("device",repairLease,repairBinding,now)==null);
   repairCache.startOffered("device",repairLease,repairBinding,now+1);
   File repairedFile=drafts.stage();Files.write(repairedFile.toPath(),new byte[]{3,4});
   String repairedHash=MeshRevision.hashIkiArchive(new FileInputStream(repairedFile));
   JSONObject repairCandidate=receipt(repair).put("result",new JSONObject().put("draft_sha256",repairedHash).put("review_required",true));
   String repairMarker=repairCache.stageCommit("device",scope,repair,repairCandidate);
   HubReplayCache.CommitProof repairProof=(result,m)->drafts.verifiedRepairCommit(sourceHash,originBinding,result.getJSONObject("result").getString("draft_sha256"),m,()->true);
   check(repairCache.checkpointDurable("device",scope,repair,now+2,3,0,repairProof).getString("state").equals("started"));
   reject(()->repairCache.offer("device",repairLease,repairBinding,now+2,repairProof));
   reject(()->drafts.commitRepairedRecovery(repairedFile,originalDraft,"c".repeat(64),repairMarker,()->true));
   check(drafts.open().hash.equals(originalDraft.hash));
   drafts.commitRepairedRecovery(repairedFile,originalDraft,repairedHash,repairMarker,()->true);
   check(!drafts.verifiedRepairCommit(sourceHash,originBinding,repairedHash,"d".repeat(64),()->true));
   check(new IkiDraftStore(new File(root,"recovery-draft")).open().repairMarker.equals(repairMarker));
   JSONObject repairedReceipt=new HubReplayCache(repairRoot).checkpointDurable("device",scope,repair,now+121,3,0,repairProof);
   check(repairedReceipt.getString("state").equals("completed")&&!repairedReceipt.getBoolean("retry_authorized"));
   check(repairedReceipt.getJSONObject("native_receipt").toString().equals(repairCandidate.toString()));
   check(repairCache.offer("device",repairLease,repairBinding,now+3,repairProof).toString().equals(repairCandidate.toString()));
   // A publication uses the original reserved slot but a distinct
   // journal. No candidate on the expired exact Create is required.
   String publicationSlot=HubModelSlot.derive("device","scoped-recovery-create");
   JSONObject scopedCreate=new JSONObject(originRequest.toString()).put("request_id","scoped-recovery-create");
   scopedCreate.getJSONObject("args").put("model_slot",publicationSlot);
   HubLocalCommands.Request publicationCreate=HubLocalCommands.parse(scopedCreate.toString(),now);
   HubQueueContract.Lease scLease=new HubQueueContract.Lease("lease_scoped_recovery_1234",publicationCreate,scope);
   JSONObject scBinding=new JSONObject(binding.toString()).put("lease_id",scLease.id).put("request_sha256",HubReplayCache.fingerprint(scope,publicationCreate));
   HubReplayCache scCache=new HubReplayCache(new File(root,"publication-origin"));
   reject(()->scCache.recoveryPublicationOrigin("device",scope,publicationCreate,now+121,3,0));
   check(scCache.offer("device",scLease,scBinding,now)==null);
   reject(()->scCache.recoveryPublicationOrigin("device",scope,publicationCreate,now+121,3,0));
   scCache.startOffered("device",scLease,scBinding,now+1);
   reject(()->scCache.recoveryPublicationOrigin("device",scope,publicationCreate,now+2,3,0));
   reject(()->scCache.recoveryPublicationOrigin("device",scope,publicationCreate,now+121,4,0));
   check(scCache.recoveryPublicationOrigin("device",scope,publicationCreate,now+121,3,0).toString().equals(scBinding.toString()));
   String scIdentity=HubQueueContract.recoveryDraftBinding("device",publicationCreate,scBinding);
   IkiDraftStore scDrafts=new IkiDraftStore(new File(root,"publication-draft"));
   File scStaged=scDrafts.stageRecovery();Files.write(scStaged.toPath(),new byte[]{5,6});
   IkiDraftStore.Draft scDraft=scDrafts.commitRecovery(scStaged,sourceHash,scIdentity,()->true);
   File copy=File.createTempFile("publication-",".tmp",root);
   scDrafts.copyRecoveryForPublication(scDraft,copy,()->true);
   check(scDraft.hash.equals(MeshRevision.hashIkiArchive(new FileInputStream(copy)))&&scDraft.file.exists());
   reject(()->scDrafts.copyRecoveryForPublication(scDraft,copy,()->false));
   HubLocalCommands.Request publication=HubLocalCommands.parse(new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id","recovery-publish-qa").put("operation","iki.recovery_publish").put("expires_at",now+240).put("args",new JSONObject().put("original",scopedCreate).put("model_slot",publicationSlot).put("draft_sha256",scDraft.hash).put("visual_review_sha256",scDraft.hash)).toString(),now+121);
   HubQueueContract.Lease pubLease=new HubQueueContract.Lease("lease_publication_123456",publication,scope);
   JSONObject pubBinding=new JSONObject(binding.toString()).put("lease_id",pubLease.id).put("request_sha256",HubReplayCache.fingerprint(scope,publication));
   check(scCache.offer("device",pubLease,pubBinding,now+121)==null);
   scCache.startOffered("device",pubLease,pubBinding,now+122);
   JSONObject published=receipt(publication).put("result",new JSONObject().put("model_id",publicationSlot).put("sha256",scDraft.hash));
   String pubMarker=scCache.stageCommit("device",scope,publication,published);
   reject(()->scCache.offer("device",pubLease,pubBinding,now+123,(v,m)->false));
   check(scCache.checkpointDurable("device",scope,publication,now+123,3,0,(v,m)->false).getString("state").equals("started"));
   check(scCache.checkpointDurable("device",scope,publication,now+124,3,0,(v,m)->m.equals(pubMarker)&&v.toString().equals(published.toString())).getString("state").equals("completed"));
   check(scCache.checkpointDurable("device",scope,publicationCreate,now+124,3,0).getString("state").equals("started"));
   check(scDrafts.open().hash.equals(scDraft.hash));
   scCache.stageCommit("device",scope,publicationCreate,receipt(publicationCreate).put("result",new JSONObject().put("model_id",publicationSlot)));
   reject(()->scCache.recoveryPublicationOrigin("device",scope,publicationCreate,now+125,3,0));
   // Exact original delivery can recover a committed candidate without
   // a separate checkpoint or second invocation of the model writer.
   File redeliveryRoot=new File(root,"candidate-redelivery");
   HubReplayCache redelivery=new HubReplayCache(redeliveryRoot);
   check(redelivery.offer("device",lease,binding,now)==null);
   redelivery.startOffered("device",lease,binding,now+1);
   String redeliveryMarker=redelivery.stageCommit("device",scope,ik,candidate);
   File redeliveryRow=new File(redeliveryRoot,MeshRevision.hash("device\n"+ik.id)+".json");
   byte[] pendingBytes=Files.readAllBytes(redeliveryRow.toPath());
   HubReplayCache resumed=new HubReplayCache(redeliveryRoot);
   reject(()->resumed.offer("device",lease,binding,now+2,(body,m)->false));
   check(Arrays.equals(pendingBytes,Files.readAllBytes(redeliveryRow.toPath())));
   reject(()->resumed.offer("device",lease,binding,now+2,(body,m)->{throw new IOException("readback unavailable");}));
   check(Arrays.equals(pendingBytes,Files.readAllBytes(redeliveryRow.toPath())));
   reject(()->resumed.offer("device",lease,changed,now+2,(body,m)->{throw new AssertionError("wrong epoch called proof");}));
   reject(()->resumed.offer("device",lease,binding,now+120,(body,m)->{throw new AssertionError("expired lease called proof");}));
   HubQueueContract.Lease changedLease=new HubQueueContract.Lease("lease_changed_abcdefghijkl",ik,scope);
   JSONObject changedBinding=new JSONObject(binding.toString()).put("lease_id",changedLease.id);
   reject(()->resumed.offer("device",changedLease,changedBinding,now+2,(body,m)->{throw new AssertionError("wrong lease called proof");}));
   check(Arrays.equals(pendingBytes,Files.readAllBytes(redeliveryRow.toPath())));
   int[] reads={0};
   JSONObject fromRedelivery=resumed.offer("device",lease,binding,now+2,(body,m)->{reads[0]++;return m.equals(redeliveryMarker)&&body.toString().equals(candidate.toString());});
   check(reads[0]==1&&fromRedelivery.toString().equals(candidate.toString()));
   check(resumed.offer("device",lease,binding,now+3,(body,m)->{throw new AssertionError("completed result rechecked");}).toString().equals(candidate.toString()));
   check(new HubReplayCache(redeliveryRoot).checkpointDurable("device",scope,ik,now+121,3,0).getString("state").equals("completed"));
   File legacyPendingRoot=new File(root,"legacy-pending");
   HubReplayCache legacyPending=new HubReplayCache(legacyPendingRoot);
   check(legacyPending.offer("device",lease,binding,now)==null);
   legacyPending.startOffered("device",lease,binding,now+1);
   reject(()->legacyPending.offer("device",lease,binding,now+2,(body,m)->{throw new AssertionError("pending without candidate called proof");}));
   check(new HubReplayCache(legacyPendingRoot).checkpointDurable("device",scope,ik,now+121,3,0,(proofResult,m)->{throw new AssertionError("legacy journal has no candidate");}).getString("state").equals("started"));
   // Scoped abort: exact expired write-ahead record plus unused slot only.
   String slot=HubModelSlot.derive("device","scoped-qa");
   HubLocalCommands.Request scoped=HubLocalCommands.parse(new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id","scoped-qa").put("operation","iki.create").put("expires_at",now+120).put("args",new JSONObject().put("source_sha256","a".repeat(64)).put("model_slot",slot)).toString(),now);
   HubQueueContract.Lease sl=new HubQueueContract.Lease("lease_scoped_abcdefgh",scoped,scope);
   JSONObject sb=new JSONObject().put("lease_id",sl.id).put("permission_epoch",3).put("module_epoch",0).put("request_sha256",HubReplayCache.fingerprint(scope,scoped));
   // A verified pre-commit error uses the existing error envelope, not a success.
   HubReplayCache fc=new HubReplayCache(new File(root,"scoped-failure"));
   check(fc.offer("device",sl,sb,now)==null);
   reject(()->fc.failBeforeCommit("device",sl,x->true));
   fc.startOffered("device",sl,sb,now+1);
   reject(()->fc.failBeforeCommit("device",sl,x->false));
   JSONObject error=fc.failBeforeCommit("device",sl,x->x.equals(slot));
   check("error".equals(error.getString("status"))&&"local_command_failed".equals(error.getString("error")));
   check(new HubReplayCache(new File(root,"scoped-failure")).offer("device",sl,sb,now+2).toString().equals(error.toString()));
   check(fc.checkpointDurable("device",scope,scoped,now+2,3,0).getString("state").equals("started"));
   // A verified failed Create cannot resume even before expiry.
   // Publication can use its exact binding immediately, without
   // changing checkpoint semantics or the original error receipt.
   File failedRow=new File(new File(root,"scoped-failure"),MeshRevision.hash("device\n"+scoped.id)+".json");
   byte[] failureBytes=Files.readAllBytes(failedRow.toPath());
   check(fc.recoveryPublicationOrigin("device",scope,scoped,now+2,3,0).toString().equals(sb.toString()));
   check(new HubReplayCache(new File(root,"scoped-failure")).recoveryPublicationOrigin("device",scope,scoped,now+121,3,0).toString().equals(sb.toString()));
   check(Arrays.equals(failureBytes,Files.readAllBytes(failedRow.toPath())));
   reject(()->fc.recoveryPublicationOrigin("device",scope,scoped,now+2,4,0));
   reject(()->fc.recoveryPublicationOrigin("device",scope,scoped,now+120+HubReplayCache.DURABLE_GRACE,3,0));
   JSONObject damagedFailure=new JSONObject(new String(failureBytes,java.nio.charset.StandardCharsets.UTF_8));
   damagedFailure.getJSONObject("result").put("error","unverified_error");
   Files.write(failedRow.toPath(),damagedFailure.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
   reject(()->fc.recoveryPublicationOrigin("device",scope,scoped,now+2,3,0));
   Files.write(failedRow.toPath(),failureBytes);
   check(fc.offer("device",sl,sb,now+3).toString().equals(error.toString()));
   reject(()->fc.stageCommit("device",scope,scoped,receipt(scoped).put("result",new JSONObject().put("model_id",slot))));
   HubReplayCache candidateCache=new HubReplayCache(new File(root,"scoped-candidate"));
   candidateCache.offer("device",sl,sb,now);candidateCache.startOffered("device",sl,sb,now+1);
   candidateCache.stageCommit("device",scope,scoped,receipt(scoped).put("result",new JSONObject().put("model_id",slot)));
   reject(()->candidateCache.failBeforeCommit("device",sl,x->true));
   reject(()->candidateCache.recoveryPublicationOrigin("device",scope,scoped,now+121,3,0));
   HubReplayCache ab=new HubReplayCache(new File(root,"scoped-abort"));
   check(ab.offer("device",sl,sb,now)==null);ab.startOffered("device",sl,sb,now+1);
   JSONObject abortHealth=HubQueueContract.pollBody("device",scope).put("state","active").put("app_id","avatar").put("protocol","sbr-hub/1").put("avatar_queue_protocol",HubQueueContract.CAPABILITY).put("avatar_iki_mutation_begin_protocol",HubQueueContract.MUTATION_BEGIN).put("avatar_iki_model_slot_protocol",HubModelSlot.PROTOCOL).put("avatar_iki_agent_checkpoint_protocol",HubQueueContract.CHECKPOINT_V2).put("avatar_iki_scoped_abort_protocol",HubQueueContract.SCOPED_ABORT).put("permission_epoch",3).put("module_epoch",0);
   JSONObject original=new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id",scoped.id).put("operation",scoped.op).put("expires_at",scoped.expires).put("args",scoped.args);
   JSONObject abortReq=new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id","abort-qa").put("operation","iki.agent_checkpoint").put("expires_at",now+240).put("args",new JSONObject().put("original",original).put("abort",true));
   JSONObject abortReply=HubQueueContract.pollBody("device",scope).put("state","leased").put("lease_id","lease_abort_abcdefghijkl").put("request",abortReq);
   HubQueueContract.Lease al=HubQueueContract.lease(abortReply,"device",now+121,scope);
   JSONObject a=new JSONObject().put("protocol",HubQueueContract.SCOPED_ABORT).put("installation_id","device").put("scope",scope).put("checkpoint_request_id",al.request.id).put("checkpoint_lease_id",al.id).put("original_request_id",scoped.id).put("original_lease_id",sl.id).put("request_sha256",HubReplayCache.fingerprint(scope,scoped)).put("permission_epoch",3).put("module_epoch",0).put("model_slot",slot).put("expires_at",now+240).put("review_sha256","c".repeat(64));
   abortReply.put("scoped_abort_authorization",a);
   HubQueueContract.AbortAuthorization auth=HubQueueContract.abortAuthorization(abortReply,abortHealth,"device",al,scoped,now+121);
   File ledger=new File(new File(root,"scoped-abort"),MeshRevision.hash("device\n"+scoped.id)+".json");
   byte[] before=Files.readAllBytes(ledger.toPath());
   check(ab.checkpointDurable("device",scope,scoped,now+121,3,0,null,null,s->{throw new AssertionError("read checked abort slot");}).getString("state").equals("started"));
   check(Arrays.equals(before,Files.readAllBytes(ledger.toPath())));
   check(ab.checkpointDurable("device",scope,scoped,now+121,3,0,null,auth,s->false).getString("state").equals("started"));
   check(ab.checkpointDurable("device",scope,scoped,now+121,4,0,null,auth,s->true).getString("state").equals("unknown"));
   JSONObject badReply=new JSONObject(abortReply.toString());badReply.getJSONObject("scoped_abort_authorization").put("original_lease_id","lease_wrong_abcdefghijkl");
   HubQueueContract.AbortAuthorization badAuth=HubQueueContract.abortAuthorization(badReply,abortHealth,"device",al,scoped,now+121);
   reject(()->ab.checkpointDurable("device",scope,scoped,now+121,3,0,null,badAuth,s->true));
   check(Arrays.equals(before,Files.readAllBytes(ledger.toPath())));
   JSONObject aborted=ab.checkpointDurable("device",scope,scoped,now+121,3,0,null,auth,s->s.equals(slot));
   check(aborted.getString("state").equals("failed_before_commit")&&!aborted.getBoolean("retry_authorized")&&aborted.getString("model_slot").equals(slot)&&aborted.getJSONObject("abort_evidence").getString("checkpoint_request_id").equals(al.request.id));
   reject(()->ab.offer("device",sl,sb,now+3));
   byte[] after=Files.readAllBytes(ledger.toPath());
   check(new HubReplayCache(new File(root,"scoped-abort")).checkpointDurable("device",scope,scoped,now+122,3,0).getString("state").equals("failed_before_commit"));
   check(Arrays.equals(after,Files.readAllBytes(ledger.toPath())));
   reject(()->ab.recoveryPublicationOrigin("device",scope,scoped,now+122,3,0));
   check(legacyPending.checkpointDurable("device",scope,ik,now+121,3,0,null,null,s->true).getString("state").equals("started"));
   // Expired durable pending evidence remains on disk; proof window is unchanged.
   long later=now+120+HubReplayCache.DURABLE_GRACE;
   HubLocalCommands.Request next=request("later","QA",later);
   check(legacyPending.begin("device",scope,next,later)==null);
   check(legacyPendingRoot.list().length==2);
   check(legacyPending.checkpointDurable("device",scope,ik,later,3,0).getString("state").equals("unknown"));
   // Point-in-time absence and corruption must be distinguishable without retry authority.
   File source=new File(root,"sources");String hash="a".repeat(64);
   try{IkiLayerBundle.proveRetainedDetailed(source,hash,()->true);throw new AssertionError();}catch(IkiLayerBundle.SourceAbsent expected){checks++;}
   check(source.mkdir());Files.write(new File(source,hash+".json").toPath(),new byte[]{1});
   try{IkiLayerBundle.proveRetainedDetailed(source,hash,()->true);throw new AssertionError();}catch(IkiLayerBundle.SourceUnverifiable expected){checks++;}
   // Completed receipts and pending records have no fixed aggregate quota.
   File compactRoot=new File(root,"compact");HubReplayCache compact=new HubReplayCache(compactRoot);
   for(int i=0;i<264;i++){
    HubLocalCommands.Request rr=request("compact"+i,"QA",now);
    check(compact.begin("device",scope,rr,now)==null);
    compact.complete("device",scope,rr,receipt(rr));
   }
   check(compactRoot.list().length>256);
   HubLocalCommands.Request larger=request("larger","QA",now);
   check(compact.begin("device",scope,larger,now)==null);
   JSONObject largeReceipt=receipt(larger);largeReceipt.getJSONObject("result").put("detail","x".repeat(5000));
   compact.complete("device",scope,larger,largeReceipt);
   check(new HubReplayCache(compactRoot).checkpoint("device",scope,larger,now+1).getJSONObject("native_receipt").toString().equals(largeReceipt.toString()));
   // Read-only preview batch is independent of mutation begin/abort, but uses
   // the same durable journal and exact original lease/epochs.
   HubReplayCache previews=new HubReplayCache(new File(root,"preview-batch"));
   JSONObject previewArgs=new JSONObject().put("model_id","Avatar.iki").put("sha256","a".repeat(64)).put("poses",new JSONArray().put(new JSONObject().put("name","neutral").put("pose",new JSONObject())));
   HubLocalCommands.Request pr=HubLocalCommands.parse(new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id","preview-batch").put("operation","iki.preview_batch").put("expires_at",now+120).put("args",previewArgs).toString(),now);
   HubQueueContract.Lease pl=new HubQueueContract.Lease("lease_preview_abcdefghijkl",pr,scope);
   check(previews.beginPreviewBatch("device",pl,3,0,now)==null);
   reject(()->new HubReplayCache(new File(root,"preview-batch")).beginPreviewBatch("device",pl,3,0,now+1));
   reject(()->previews.beginPreviewBatch("device",pl,4,0,now+1));
   HubQueueContract.Lease wrongPreviewLease=new HubQueueContract.Lease("lease_other_abcdefghijkl",pr,scope);
   reject(()->previews.beginPreviewBatch("device",wrongPreviewLease,3,0,now+1));
   JSONObject savedPreview=receipt(pr);
   savedPreview.getJSONObject("result").put("preview_batch_protocol",HubLocalCommands.PREVIEW_BATCH_PROTOCOL);
   previews.completePreviewBatch("device",pl,3,0,savedPreview);
   check(new HubReplayCache(new File(root,"preview-batch")).beginPreviewBatch("device",pl,3,0,now+2).toString().equals(savedPreview.toString()));
   reject(()->previews.completePreviewBatch("device",pl,3,0,HubQueueContract.failure(pl)));
   reject(()->previews.beginPreviewBatch("device",pl,3,1,now+3));
   reject(()->previews.beginPreviewBatch("device",pl,3,0,now+120));
   check(!HubReplayCache.tracked(pr.op)&&!HubReplayCache.durableOperation(pr.op));
   HubLocalCommands.Request fr=HubLocalCommands.parse(new JSONObject().put("protocol",HubLocalCommands.PROTOCOL).put("request_id","preview-failure").put("operation","iki.preview_batch").put("expires_at",now+120).put("args",previewArgs).toString(),now);
   HubQueueContract.Lease fl=new HubQueueContract.Lease("lease_preview_failure_abcdefghijkl",fr,scope);
   check(previews.beginPreviewBatch("device",fl,3,0,now)==null);
   JSONObject failedPreview=HubQueueContract.failure(fl);previews.completePreviewBatch("device",fl,3,0,failedPreview);
   check(previews.beginPreviewBatch("device",fl,3,0,now+1).toString().equals(failedPreview.toString()));
   System.out.println("Restart-safe mutation and preview ledger: "+checks+" checks passed");
  }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){for(Path f:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(f);}}
 }
}
