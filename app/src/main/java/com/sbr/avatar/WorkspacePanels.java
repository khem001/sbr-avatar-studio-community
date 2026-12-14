package com.sbr.avatar;
import android.app.*;
import android.content.*;
import android.widget.*;
/** Local layout preference only; no asset or permission mutations. */
final class WorkspacePanels {
 private final Activity owner;private final SharedPreferences prefs;private final String key;
 int layerMode,toolsMode;boolean hideLayers,hideTools;private boolean focus,previousLayers,previousTools;
 WorkspacePanels(Activity a,String id){owner=a;key=id+".";prefs=a.getSharedPreferences("workspace_panels_v1",Context.MODE_PRIVATE);layerMode=EditorWorkspace.percent(prefs.getInt(key+"layersPercent",EditorWorkspace.panelMode(prefs.getInt(key+"layers",1))*50));toolsMode=EditorWorkspace.percent(prefs.getInt(key+"toolsPercent",EditorWorkspace.panelMode(prefs.getInt(key+"tools",1))*50));hideLayers=prefs.getBoolean(key+"hideLayers",false);hideTools=prefs.getBoolean(key+"hideTools",false);}
 private void save(){prefs.edit().putInt(key+"layersPercent",layerMode).putInt(key+"toolsPercent",toolsMode).putBoolean(key+"hideLayers",hideLayers).putBoolean(key+"hideTools",hideTools).apply();}
 void toggleFocus(Runnable apply){if(!focus){previousLayers=hideLayers;previousTools=hideTools;hideLayers=hideTools=true;focus=true;}else{hideLayers=previousLayers;hideTools=previousTools;focus=false;}apply.run();}
 boolean focused(){return focus;}
 void show(boolean layerOptions,Runnable apply){
  // Opening/canceling the dialog is not an edit. When focused, expose
  // the saved panel choices but keep the current canvas until Apply.
  boolean initialLayers=focus?previousLayers:hideLayers,initialTools=focus?previousTools:hideTools;
  LinearLayout form=new LinearLayout(owner);form.setOrientation(LinearLayout.VERTICAL);int pad=StudioStyle.dp(owner,18);form.setPadding(pad,0,pad,pad);
  CheckBox layers=new CheckBox(owner);layers.setText("ซ่อนแผง Layers");layers.setChecked(initialLayers);SeekBar left=choices();left.setProgress(layerMode);
  if(layerOptions){form.addView(layers);label(form,"ขนาด Layers");form.addView(left);}
  CheckBox tools=new CheckBox(owner);tools.setText("ซ่อนแผงเครื่องมือ / Properties");tools.setChecked(initialTools);form.addView(tools);
  label(form,"ขนาดแผงเครื่องมือ");SeekBar right=choices();right.setProgress(toolsMode);form.addView(right);
  label(form,"เลือกขนาดให้เหมาะกับจอ · เปิดแผงกลับได้จากปุ่ม Workspace · แนวตั้งใช้สัดส่วน Canvas");
  ScrollView scroll=new ScrollView(owner);scroll.setFillViewport(true);scroll.addView(form);
  new AlertDialog.Builder(owner).setTitle("พื้นที่ทำงาน").setView(scroll).setNegativeButton("ยกเลิก",null)
   .setNeutralButton("คืนค่า",(d,n)->{focus=false;layerMode=toolsMode=50;hideLayers=hideTools=false;save();apply.run();})
   .setPositiveButton("ใช้ค่า",(d,n)->{focus=false;hideLayers=initialLayers;if(layerOptions){hideLayers=layers.isChecked();layerMode=left.getProgress();}hideTools=tools.isChecked();toolsMode=right.getProgress();save();apply.run();}).show();
 }
 private SeekBar choices(){SeekBar s=new SeekBar(owner);s.setMax(100);s.setMinimumHeight(StudioStyle.dp(owner,48));s.setContentDescription("ปรับขนาดแผง แคบถึงกว้าง");return s;}
 private void label(LinearLayout l,String value){TextView t=new TextView(owner);t.setText(value);t.setPadding(0,StudioStyle.dp(owner,8),0,StudioStyle.dp(owner,8));l.addView(t);}
}
