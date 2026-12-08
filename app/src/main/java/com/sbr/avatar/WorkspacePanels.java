package com.sbr.avatar;
import android.app.*;
import android.content.*;
import android.widget.*;
/** Local layout preference only; no asset or permission mutations. */
final class WorkspacePanels {
 private final Activity owner;private final SharedPreferences prefs;private final String key;
 int layerMode,toolsMode;boolean hideLayers,hideTools;
 WorkspacePanels(Activity a,String id){owner=a;key=id+".";prefs=a.getSharedPreferences("workspace_panels_v1",Context.MODE_PRIVATE);layerMode=EditorWorkspace.panelMode(prefs.getInt(key+"layers",1));toolsMode=EditorWorkspace.panelMode(prefs.getInt(key+"tools",1));hideLayers=prefs.getBoolean(key+"hideLayers",false);hideTools=prefs.getBoolean(key+"hideTools",false);}
 private void save(){prefs.edit().putInt(key+"layers",layerMode).putInt(key+"tools",toolsMode).putBoolean(key+"hideLayers",hideLayers).putBoolean(key+"hideTools",hideTools).apply();}
 void show(boolean layerOptions,Runnable apply){
  LinearLayout form=new LinearLayout(owner);form.setOrientation(LinearLayout.VERTICAL);int pad=StudioStyle.dp(owner,18);form.setPadding(pad,0,pad,pad);
  CheckBox layers=new CheckBox(owner);layers.setText("ซ่อนแผง Layers");layers.setChecked(hideLayers);Spinner left=choices();left.setSelection(layerMode);
  if(layerOptions){form.addView(layers);label(form,"ขนาด Layers");form.addView(left);}
  CheckBox tools=new CheckBox(owner);tools.setText("ซ่อนแผงเครื่องมือ / Properties");tools.setChecked(hideTools);form.addView(tools);
  label(form,"ขนาดแผงเครื่องมือ");Spinner right=choices();right.setSelection(toolsMode);form.addView(right);
  label(form,"เลือกขนาดให้เหมาะกับจอ · เปิดแผงกลับได้จากปุ่ม Workspace · แนวตั้งใช้สัดส่วน Canvas");
  ScrollView scroll=new ScrollView(owner);scroll.setFillViewport(true);scroll.addView(form);
  new AlertDialog.Builder(owner).setTitle("พื้นที่ทำงาน").setView(scroll).setNegativeButton("ยกเลิก",null)
   .setNeutralButton("คืนค่า",(d,n)->{layerMode=toolsMode=1;hideLayers=hideTools=false;save();apply.run();})
   .setPositiveButton("ใช้ค่า",(d,n)->{if(layerOptions){hideLayers=layers.isChecked();layerMode=left.getSelectedItemPosition();}hideTools=tools.isChecked();toolsMode=right.getSelectedItemPosition();save();apply.run();}).show();
 }
 private Spinner choices(){Spinner s=new Spinner(owner);ArrayAdapter<String> a=new ArrayAdapter<>(owner,android.R.layout.simple_spinner_dropdown_item,new String[]{"แคบ · เน้น Canvas","สมดุล","กว้าง · เน้นเครื่องมือ"});s.setAdapter(a);s.setMinimumHeight(StudioStyle.dp(owner,48));return s;}
 private void label(LinearLayout l,String value){TextView t=new TextView(owner);t.setText(value);t.setPadding(0,StudioStyle.dp(owner,8),0,StudioStyle.dp(owner,8));l.addView(t);}
}
