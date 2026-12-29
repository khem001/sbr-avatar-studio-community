package com.sbr.avatar;
import java.util.*;
public final class HubDiagnosticTraceTest{
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  List<HubDiagnosticTrace.Record> rows=new ArrayList<>();
  HubDiagnosticTrace.bind("abc",rows::add);
  check(HubDiagnosticTrace.correlation().equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));
  HubDirectDeadline.run(2000,()->true,p->{try(HubDiagnosticTrace.Span s=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.GET_BODY)){s.bytes(123);s.ok();}return 1;});
  check(rows.size()==2&&rows.get(0).start&&rows.get(1).ok&&rows.get(1).bytes==123);
  try(HubDiagnosticTrace.Span s=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.PNG_DECODE)){}
  check(!rows.get(3).ok&&!rows.get(3).start);
  HubDiagnosticTrace.Context old=HubDiagnosticTrace.capture();HubDiagnosticTrace.clear();HubDiagnosticTrace.attach(old);
  try(HubDiagnosticTrace.Span s=HubDiagnosticTrace.begin(HubDiagnosticTrace.Phase.ACK)){s.ok();}
  check(rows.size()==4&&HubDiagnosticTrace.correlation().isEmpty());
  HubDiagnosticTrace.bind("invalid/id",rows::add);check(HubDiagnosticTrace.correlation().isEmpty());
  check("iki_source_alignment".equals(HubDiagnosticTrace.importFailure("Error: Source alignment: private layer")));
  check("iki_source_alignment".equals(HubDiagnosticTrace.importFailure("Error: Error: Source alignment: private layer")));
  check("iki_layer_roles".equals(HubDiagnosticTrace.importFailure("Error: Error: auto-rig: private layer")));
  check("iki_mesh_quality".equals(HubDiagnosticTrace.ikiError("Error: Error: Iki layer import rejected: iki_mesh_quality")));
  check("iki_import_rejected".equals(HubDiagnosticTrace.importFailure("Error: Error: private data")));
  check("iki_mesh_quality".equals(HubDiagnosticTrace.ikiError("Iki layer import rejected: iki_mesh_quality")));
  check("iki_import_rejected".equals(HubDiagnosticTrace.ikiError("Iki layer import rejected: private data")));
  check("iki_renderer_crash".equals(HubDiagnosticTrace.ikiError("Iki renderer crashed")));
  check("iki_renderer_load".equals(HubDiagnosticTrace.ikiError("Iki renderer page load failed")));
  check("iki_import_conflict".equals(HubDiagnosticTrace.importFailure("Document changed during split import")));
  check("iki_import_payload".equals(HubDiagnosticTrace.importFailure("Empty layer: private.png")));
  check("iki_mesh_quality".equals(HubDiagnosticTrace.importFailure("Error: auto-rig: body would fold")));
  check("iki_atlas".equals(HubDiagnosticTrace.importFailure("Atlas PNG exceeds archive budget")));
  check("iki_export_rejected".equals(HubDiagnosticTrace.ikiError("Split archive write failed")));
  check("iki_export_rejected".equals(HubDiagnosticTrace.ikiError("Split archive readback failed")));
  String[][] previewCases={{"unknown_parameter","iki_preview_pose_unknown"},{"parameter_range","iki_preview_pose_range"},{"invalid_pose","iki_preview_pose_invalid"},{"invalid_view","iki_preview_pose_invalid"},{"empty","iki_preview_empty"},{"png","iki_preview_png"},{"render","iki_preview_render"},{"not_ready","iki_preview_not_ready"},{"private/path","iki_preview_render"}};
  for(String[] row:previewCases)check(row[1].equals(HubDiagnosticTrace.ikiError(HubDiagnosticTrace.previewMessage(row[0]))));
  check("iki_model_budget".equals(HubDiagnosticTrace.ikiError("Texture budget exceeds current device profile")));
  check("iki_model_archive".equals(HubDiagnosticTrace.ikiError("Iki model archive invalid")));
  check("iki_model_rights".equals(HubDiagnosticTrace.ikiError("Missing model rights")));
  check("iki_model_revision".equals(HubDiagnosticTrace.ikiError("Iki revision conflict")));
  check("iki_preview_capability".equals(HubDiagnosticTrace.ikiError("Review view not negotiated")));
  check("iki_preview_permission".equals(HubDiagnosticTrace.ikiError("Iki preview permission")));
  check("iki_preview_missing".equals(HubDiagnosticTrace.ikiError("Preview missing or expired")));
  check("iki_preview_render".equals(HubDiagnosticTrace.ikiError(HubDiagnosticTrace.previewMessage(null))));
  check(HubDiagnosticTrace.ikiError("private/path")==null);
  HubDiagnosticTrace.bind("abc",rows::add);int before=rows.size();
  HubDiagnosticTrace.nativeImportStage("IKI_LAYER_MEASURE",true,false,0);
  HubDiagnosticTrace.nativeImportStage("IKI_LAYER_MEASURE",false,false,123);
  HubDiagnosticTrace.nativeImportStage("private/path",false,false,1);
  HubDiagnosticTrace.nativeImportStage("IKI_STORE",false,true,1);
  check(rows.size()==before+2&&rows.get(before).start&&!rows.get(before+1).ok&&rows.get(before+1).millis==123);
  int batchStart=rows.size();
  try(HubDiagnosticTrace.Batch b=HubDiagnosticTrace.batch(HubDiagnosticTrace.Phase.IKI_PREVIEW_BATCH,4)){
   b.item(0,HubDiagnosticTrace.BatchState.VERIFIED,System.nanoTime(),100,null);
   b.item(1,HubDiagnosticTrace.BatchState.ERROR,System.nanoTime(),999,"private/path");
   b.item(2,HubDiagnosticTrace.BatchState.NOT_RUN,System.nanoTime(),-1,null);
   b.item(3,HubDiagnosticTrace.BatchState.VERIFIED,System.nanoTime(),200,null);
   b.item(0,HubDiagnosticTrace.BatchState.EXPIRED,System.nanoTime(),-1,"iki_preview_missing");
   b.item(0,HubDiagnosticTrace.BatchState.EXPIRED,System.nanoTime(),-1,"iki_preview_missing");
   b.item(3,HubDiagnosticTrace.BatchState.VERIFIED,System.nanoTime(),300,null);
   b.finish();
  }
  check(rows.size()==batchStart+6);
  check(rows.get(batchStart).item==1&&rows.get(batchStart).bytes==100);
  check(rows.get(batchStart+1).bytes==-1&&rows.get(batchStart+1).errorKind==null);
  check(rows.get(batchStart+4).batchState==HubDiagnosticTrace.BatchState.EXPIRED&&"iki_preview_missing".equals(rows.get(batchStart+4).errorKind));
  check(rows.get(batchStart+5).item==0&&rows.get(batchStart+5).total==4&&rows.get(batchStart+5).completed==1&&rows.get(batchStart+5).batchState==HubDiagnosticTrace.BatchState.PARTIAL);
  try(HubDiagnosticTrace.Batch b=HubDiagnosticTrace.batch(HubDiagnosticTrace.Phase.DIRECT_GET_BATCH,2)){
   b.item(0,HubDiagnosticTrace.BatchState.VERIFIED,System.nanoTime(),55,null);
  }
  check(rows.get(rows.size()-1).batchState==HubDiagnosticTrace.BatchState.ABORTED&&rows.get(rows.size()-1).completed==1);
  int end=rows.size();try(HubDiagnosticTrace.Batch b=HubDiagnosticTrace.batch(HubDiagnosticTrace.Phase.IKI_PREVIEW_BATCH,13)){b.finish();}
  check(rows.size()==end);
  HubDiagnosticTrace.clear();
  try(HubDiagnosticTrace.Batch b=HubDiagnosticTrace.batch(HubDiagnosticTrace.Phase.IKI_PREVIEW_BATCH,1)){b.item(0,HubDiagnosticTrace.BatchState.VERIFIED,System.nanoTime(),42,null);b.finish();}
  check(rows.size()==end);
  String meshReport="Error: Mesh quality gate: 2 targets across 243 poses. repair=face_unresolved; part:iris_L flip triangle 12 ratio -0.1250000 @ ParamAngleX=30 ParamEyeBallX=-1 privateName=9; part:customSecret collapse triangle 3 ratio 0.02 @ ParamEyeLOpen=0.5";
  String meshSummary=HubDiagnosticTrace.meshQualitySummary(meshReport);
  check(meshSummary!=null&&meshSummary.contains("targets=2 poses=243 repair=face_unresolved")&&meshSummary.contains("part:iris_L flip triangle=12 ratio=-0.125 pose=ParamAngleX=30.0 ParamEyeBallX=-1.0")&&meshSummary.contains("part:other collapse triangle=3")&&meshSummary.contains("retained=2")&&!meshSummary.contains("privateName")&&!meshSummary.contains("customSecret"));
  check(meshSummary.equals(HubDiagnosticTrace.verifiedQualitySummary(meshSummary)));
  String body=HubDiagnosticTrace.meshQualitySummary("Mesh quality gate: 2 targets across 243 poses. repair=unsupported_target; deformer:bodyWarp collapse cell 2,3 ratio 0.01 @ SbrHairBackPitch=1; part:lip_upper flip triangle 3 ratio -0.1 @ ParamMouthOpenY=0.5");
  check(body.contains("deformer:bodyWarp")&&body.contains("SbrHairBackPitch")&&body.contains("part:lip_upper")&&body.equals(HubDiagnosticTrace.verifiedQualitySummary(body)));
  String feature=HubDiagnosticTrace.meshQualitySummary("Mesh quality gate: 1 targets across 243 poses. repair=unsupported_target; deformer:eyeWarp_L flip cell 1,2 ratio -0.1 @ ParamAngleX=30");
  check(feature.contains("deformer:eyeWarp_L")&&feature.equals(HubDiagnosticTrace.verifiedQualitySummary(feature)));
  check(HubDiagnosticTrace.verifiedQualitySummary(feature.replace("eyeWarp_L","privateWarp"))==null);
  check(HubDiagnosticTrace.verifiedQualitySummary(meshSummary.replace("part:iris_L","part:privateName"))==null);
  check(HubDiagnosticTrace.verifiedQualitySummary(meshSummary.replace("ParamAngleX","privateParam"))==null);
  check(HubDiagnosticTrace.verifiedQualitySummary(meshSummary+" private")==null);
  check(HubDiagnosticTrace.meshQualitySummary("Error: private text")==null);
  check(HubDiagnosticTrace.meshQualitySummary("Mesh quality gate: 1 targets across 32769 poses. invalid")==null);
  check(HubDiagnosticTrace.meshQualitySummary("Mesh quality gate: 1 targets across 1 poses. part:face flip triangle 0 ratio -1 @ rest").contains("pose=rest"));
  check(!HubDiagnosticTrace.meshQualitySummary("Mesh quality gate: 1 targets across 1 poses. repair=private_name; part:face flip triangle 0 ratio -1 @ rest").contains("private_name"));
  check(HubDiagnosticTrace.meshQualitySummary("x".repeat(8193))==null);
  int qualityStart=rows.size();
  HubDiagnosticTrace.bind("quality-test",rows::add);
  HubDiagnosticTrace.nativeImportStage("IKI_RIG_QUALITY",true,false,0,meshReport);
  HubDiagnosticTrace.nativeImportStage("IKI_RIG_QUALITY",false,true,1,meshReport);
  HubDiagnosticTrace.nativeImportStage("IKI_ATLAS",false,false,1,meshReport);
  HubDiagnosticTrace.nativeImportStage("IKI_RIG_QUALITY",false,false,1,meshReport);
  HubDiagnosticTrace.clear();
  check(rows.size()==qualityStart+4&&rows.get(qualityStart).rigQualitySummary==null&&rows.get(qualityStart+1).rigQualitySummary==null&&rows.get(qualityStart+2).rigQualitySummary==null&&meshSummary.equals(rows.get(qualityStart+3).rigQualitySummary));
  System.out.println("Diagnostic trace hash, propagated stages, errors, bounded batch summaries and closed-context rejection passed");
 }
}
