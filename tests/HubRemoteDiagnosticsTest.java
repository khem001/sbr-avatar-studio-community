package com.sbr.avatar;
import java.io.*;
import java.nio.file.*;
import org.json.*;
public final class HubRemoteDiagnosticsTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Action{void run()throws Exception;}
 static void reject(Action a)throws Exception{try{a.run();}catch(Exception e){return;}throw new AssertionError("accepted invalid request");}
 public static void main(String[] a)throws Exception{
  long now=1700000000000L;File root=Files.createTempDirectory("remote-log").toFile();DiagnosticStore store=new DiagnosticStore(root);
  try{
   for(int i=0;i<105;i++){JSONObject j=new JSONObject().put("schema",1).put("time_ms",now-i).put("elapsed_ms",i).put("app_version","4.9.5-rc.4").put("event","HUB_DIRECT_GET").put("outcome","ERROR").put("error_kind","io").put("token","secret").put("message","private").put("request_sha256","a".repeat(64));store.append(now,j.toString());}
   HubRemoteDiagnostics r=new HubRemoteDiagnostics();
   reject(()->r.read(store,new JSONObject(),"g",now,()->false));reject(()->r.read(store,new JSONObject().put("path","/data"),"g",now,()->true));
   JSONObject page=r.read(store,new JSONObject().put("filter","errors"),"g",now,()->true);ok(page.getJSONArray("records").length()==100);ok(!page.toString().contains("secret")&&!page.toString().contains("private"));ok(page.getBoolean("more"));
   String cursor=page.getString("next_cursor");reject(()->r.read(store,new JSONObject().put("cursor",cursor),"other",now,()->true));
   page=r.read(store,new JSONObject(),"g",now,()->true);String next=page.getString("next_cursor");
   ok(r.read(store,new JSONObject().put("cursor",next),"g",now+1,()->true).getJSONArray("records").length()==5);
   reject(()->r.read(store,new JSONObject().put("cursor",next),"g",now+2,()->true));
   ok(r.read(store,new JSONObject().put("filter","performance"),"g",now,()->true).getJSONArray("records").length()==0);
   ok(!HubRemoteDiagnostics.supported(new JSONObject()));ok(HubRemoteDiagnostics.supported(new JSONObject().put("avatar_diagnostics_protocol",HubRemoteDiagnostics.PROTOCOL)));
   reject(()->r.read(store,new JSONObject().put("from_ms",now-HubRemoteDiagnostics.MAX_AGE-1),"g",now,()->true));
   JSONObject detail=new JSONObject().put("schema",1).put("time_ms",now).put("elapsed_ms",1).put("app_version","4.9.5-rc.11").put("event","HUB_TRACE_STAGE").put("outcome","ERROR").put("phase","IKI_IMPORT").put("error_kind","iki_input_budget").put("message","private raw error");
   JSONObject clean=HubRemoteDiagnostics.sanitize(detail,now-1,now,"connect","");
   ok(clean.getString("phase").equals("IKI_IMPORT")&&clean.getString("error_kind").equals("iki_input_budget")&&!clean.has("message"));
   ok(!HubRemoteDiagnostics.sanitize(detail.put("error_kind","private raw error"),now-1,now,"connect","").has("error_kind"));
   ok(HubRemoteDiagnostics.sanitize(detail.put("phase","IKI_RIG_QUALITY"),now-1,now,"connect","").getString("phase").equals("IKI_RIG_QUALITY"));
   ok(!HubRemoteDiagnostics.sanitize(detail.put("phase","private name"),now-1,now,"connect","").has("phase"));
   for(String event:new String[]{"HUB_WAKE_ENQUEUE","HUB_WAKE_JOB","HUB_WAKE_DRAIN","HUB_WAKE_STOP","HUB_HEALTH_REUSE"}){
    JSONObject wake=new JSONObject(detail.toString()).put("event",event).put("duration_ms",42).put("job_stop_reason",3).put("generation","private").put("token","private");
    JSONObject safe=HubRemoteDiagnostics.sanitize(wake,now-1,now,"connect","");
    ok(safe.getString("event").equals(event)&&safe.getLong("duration_ms")==42&&safe.getInt("job_stop_reason")==3&&!safe.has("generation")&&!safe.has("token"));
    ok(!HubRemoteDiagnostics.sanitize(wake.put("job_stop_reason",256),now-1,now,"connect","").has("job_stop_reason"));
    ok(!HubRemoteDiagnostics.sanitize(wake.put("job_stop_reason",1.5),now-1,now,"connect","").has("job_stop_reason"));
   }
   String hash="a".repeat(64);
   String summary=HubDiagnosticTrace.meshQualitySummary("Mesh quality gate: 1 targets across 243 poses. repair=face_unresolved; part:iris_L flip triangle 12 ratio -0.125 @ ParamAngleX=30");
   JSONObject quality=new JSONObject(detail.toString()).put("phase","IKI_RIG_QUALITY").put("request_sha256",hash).put("rig_quality_summary",summary);
   ok(!HubRemoteDiagnostics.sanitize(quality,now-1,now,"connect","").has("rig_quality_summary"));
   ok(HubRemoteDiagnostics.sanitize(quality,now-1,now,"connect",hash).getString("rig_quality_summary").equals(summary));
   ok(HubRemoteDiagnostics.sanitize(quality,now-1,now,"connect","b".repeat(64))==null);
   for(String bad:new String[]{summary.replace("iris_L","privateName"),summary.replace("ParamAngleX","privateParam"),summary+" token=secret",summary.replace("retained=1","retained=2")}){
    ok(!HubRemoteDiagnostics.sanitize(new JSONObject(quality.toString()).put("rig_quality_summary",bad),now-1,now,"connect",hash).has("rig_quality_summary"));
   }
   ok(!HubRemoteDiagnostics.sanitize(new JSONObject(quality.toString()).put("outcome","OK"),now-1,now,"connect",hash).has("rig_quality_summary"));
   ok(!HubRemoteDiagnostics.sanitize(new JSONObject(quality.toString()).put("phase","IKI_ATLAS"),now-1,now,"connect",hash).has("rig_quality_summary"));
   store.append(now,quality.toString());
   reject(()->r.read(store,new JSONObject().put("request_sha256",hash),"g",now,()->false));
   JSONObject correlated=r.read(store,new JSONObject().put("request_sha256",hash),"g",now,()->true);
   boolean found=false;for(int i=0;i<correlated.getJSONArray("records").length();i++)if(summary.equals(correlated.getJSONArray("records").getJSONObject(i).optString("rig_quality_summary")))found=true;
   ok(found);
   System.out.println("Remote diagnostics consent, redaction, bounded pages, cursor and capability tests passed");
  }finally{store.clear();root.delete();}
 }
}
