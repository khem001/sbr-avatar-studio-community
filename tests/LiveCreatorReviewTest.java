package com.sbr.avatar;
import org.json.*;
public final class LiveCreatorReviewTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 static JSONObject result(String op,JSONObject body){return new JSONObject().put("status","ok").put("operation",op).put("result",body);}
 public static void main(String[] args){
  String id="12345678-1234-1234-1234-123456789abc";JSONObject a=new JSONObject().put("project_id",id).put("revision",2);
  JSONObject q=new JSONObject(a.toString()).put("blockers",1).put("warnings",2).put("issues",new JSONArray().put(new JSONObject().put("code","MISSING").put("detail","face")));
  LiveCreatorReview empty=LiveCreatorReview.empty(),r=LiveCreatorReview.accept(empty,"draft.quality_inspect",a,result("draft.quality_inspect",q));check(r.matches(id,2)&&r.quality.contains("Blockers: 1")&&r.quality.contains("MISSING"));
  JSONObject plan=new JSONObject(a.toString()).put("steps",new JSONArray().put("inspect")).put("quality",q);
  r=LiveCreatorReview.accept(r,"draft.creator_plan",a,result("draft.creator_plan",plan));check(r.plan.contains("inspect")&&r.quality.contains("MISSING"));
  JSONObject dry=new JSONObject(q.toString()).put("persisted",false);r=LiveCreatorReview.accept(r,"draft.patch_check",a,result("draft.patch_check",dry));check(r.dryRun.contains("ยังไม่ได้บันทึก"));
  check(LiveCreatorReview.accept(r,"draft.patch_check",a,result("draft.patch_check",new JSONObject(dry.toString()).put("persisted",true)))==r);
  check(LiveCreatorReview.accept(r,"draft.quality_inspect",new JSONObject(a.toString()).put("revision",3),result("draft.quality_inspect",q))==r);
  JSONObject cap=new JSONObject(a.toString()).put("mime_type","image/png").put("sha256","a".repeat(64)).put("width",320).put("height",480).put("total_bytes",200);
  r=LiveCreatorReview.accept(r,"draft.preview",a,result("draft.preview",cap));check(r.preview.contains("320 × 480")&&r.preview.contains("ยังไม่ได้ประเมิน"));
  JSONObject next=new JSONObject(q.toString()).put("revision",3);r=LiveCreatorReview.accept(r,"draft.quality_inspect",new JSONObject(a.toString()).put("revision",3),result("draft.quality_inspect",next));check(r.revision==3&&r.plan.isEmpty()&&r.preview.isEmpty()&&r.dryRun.isEmpty());
  System.out.println("LiveCreatorReviewTest passed");
 }
}
