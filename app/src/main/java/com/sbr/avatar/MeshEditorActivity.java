package com.sbr.avatar;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Offline layer/vertex editor. Editing is non-destructive; save always creates a new validated model. */
public final class MeshEditorActivity extends Activity {
 private static final String[] KINDS={"body","hairBack","neck","face","eyeL","eyeR","irisL","irisR","browL","browR","mouth","hairFront","accessory"};
 private static final String[] PARAMS={"yaw","pitch","roll","blinkL","blinkR","jaw","smile","gazeX","gazeY","browL","browR","pucker","funnel"};
 private final ArrayList<JSONObject> layers=new ArrayList<>();
 private final ArrayList<Bitmap> textures=new ArrayList<>();
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
 private LinearLayout workspaceBody,inspector,sectionHost,keyformControls,layerPane;private ListView layerList;private TextView layerCount;private EditText layerSearchInline;private Button focusButton;private WorkspacePanels workspacePanels;private final ArrayList<Integer> layerRows=new ArrayList<>();private ArrayAdapter<String> layerAdapter;
 private ScrollView toolsScroll;private HorizontalScrollView tabsScroll;
 private Stage stage;private TextView status;private Spinner param,endpoint;private String endpointAxis="";
 private EditorWorkspace.Tab activeTab=EditorWorkspace.Tab.LAYERS;
 private final EnumMap<EditorWorkspace.Tab,LinearLayout> sections=new EnumMap<>(EditorWorkspace.Tab.class);
 private final EnumMap<EditorWorkspace.Tab,Button> tabButtons=new EnumMap<>(EditorWorkspace.Tab.class);
 private final LinkedHashMap<String,LayerOrganization> organization=new LinkedHashMap<>();
 private static final LayerOrganization DEFAULT_ORG=emptyOrganization();
 private static LayerOrganization emptyOrganization(){try{return new LayerOrganization("","",false,false);}catch(IOException e){throw new AssertionError(e);}}
 private int meshVersion=14;
 private JSONArray deformers=new JSONArray(),customParameters=new JSONArray();
 private AlertDialog poseDialog;private android.webkit.WebView poseWeb;
 private final IdentityHashMap<JSONObject,IndexedMesh> indexedCache=new IdentityHashMap<>();
 private int selected=-1,sequence=1;private boolean dirty=false,busy=false,rebuilding=false;private volatile boolean closed=false;
 private CreatorProjectStore drafts;private String draftId,draftName;private long draftRevision,draftBase;private boolean draftDirty;
 private String sourceId,importKind;
 private final KeyformHistory history=new KeyformHistory();
 private final android.os.Handler recoveryHandler=new android.os.Handler(android.os.Looper.getMainLooper());
 private boolean recoveryEnabled=true,recoverySaved=false,resumed=false;
 private final Runnable recoveryTask=this::autoRecover;
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private void msg(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 private void problem(Exception e){msg(e.getMessage()==null?"ดำเนินการไม่สำเร็จ":e.getMessage());}
 private TextView label(String s){TextView t=new TextView(this);t.setText(s);t.setTextColor(0xff292638);t.setPadding(dp(4),dp(4),dp(4),dp(4));return t;}
 private Button btn(String s,Runnable action){Button b=new Button(this);b.setText(s);StudioStyle.button(b,false);b.setOnClickListener(v->{if(!busy)action.run();});return b;}
 private Spinner spin(String[] a){Spinner s=new Spinner(this);ArrayAdapter<String> ad=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,a);s.setAdapter(ad);return s;}
 @Override public void onCreate(Bundle state){
  super.onCreate(state);if(HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){finish();return;}
  drafts=new CreatorProjectStore(new File(getFilesDir(),"rig-drafts-v1"),RigDraftArchive.MAX_ARCHIVE,128L*1024*1024);
  LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(12),dp(8),dp(12),dp(8));root.setBackgroundColor(0xfff6f5f9);
  TextView title=label("Model Editor");title.setTextSize(23);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);root.addView(title);status=label("สร้างจากภาพ PNG โปร่งใส · บันทึกเป็นสำเนา");root.addView(status);
  workspaceBody=new LinearLayout(this);root.addView(workspaceBody,new LinearLayout.LayoutParams(-1,0,1));
  layerPane=new LinearLayout(this);layerPane.setOrientation(LinearLayout.VERTICAL);layerPane.setPadding(dp(8),dp(8),dp(8),dp(8));StudioStyle.panel(layerPane);workspaceBody.addView(layerPane);
  layerCount=label("Layers");layerCount.setTypeface(Typeface.DEFAULT,Typeface.BOLD);layerPane.addView(layerCount);
  layerSearchInline=new EditText(this);layerSearchInline.setSingleLine(true);layerSearchInline.setTextSize(14);layerSearchInline.setHint("ค้นหาชื่อ / กลุ่ม / ID");layerSearchInline.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});layerPane.addView(layerSearchInline);
  layerList=new ListView(this);layerList.setDividerHeight(dp(1));layerList.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
  layerAdapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_activated_1,new ArrayList<String>());layerList.setAdapter(layerAdapter);layerPane.addView(layerList,new LinearLayout.LayoutParams(-1,0,1));
  layerList.setOnItemClickListener((p,v,pos,id)->{if(busy||closed||pos>=layerRows.size())return;int next=layerRows.get(pos);if(next>=0&&next<layers.size()&&next!=selected){stage.cancelDrag();selected=next;rebuild();}});
  layerList.setOnItemLongClickListener((parent,row,pos,id)->{if(busy||closed||pos>=layerRows.size()||!layerSearchInline.getText().toString().trim().isEmpty())return false;int from=layerRows.get(pos);if(from<0||from>=layers.size()||!editable(layers.get(from)))return true;return row.startDragAndDrop(ClipData.newPlainText("SBR layer",""),new View.DragShadowBuilder(row),layers.get(from),0);});
  layerList.setOnDragListener((view,event)->{if(!(event.getLocalState() instanceof JSONObject))return false;switch(event.getAction()){
   case DragEvent.ACTION_DRAG_STARTED:return !busy&&!closed&&layerSearchInline.getText().toString().trim().isEmpty();
   case DragEvent.ACTION_DROP:int row=layerList.pointToPosition((int)event.getX(),(int)event.getY());if(!busy&&!closed&&layerSearchInline.getText().toString().trim().isEmpty()&&row>=0&&row<layerRows.size()){int from=layers.indexOf(event.getLocalState());int dest=layerRows.get(row);if(from>=0)moveLayerTo(from,dest);}return true;
   default:return true;}});
  layerSearchInline.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){if(!closed){stage.cancelDrag();refreshLayerPane();}}public void afterTextChanged(android.text.Editable e){}});
  layerPane.addView(btn("จัดการกลุ่ม / เลเยอร์",this::layerManager));
  stage=new Stage();workspaceBody.addView(stage);
  inspector=new LinearLayout(this);inspector.setOrientation(LinearLayout.VERTICAL);inspector.setPadding(dp(6),dp(4),dp(6),0);inspector.setBackgroundColor(Color.WHITE);workspaceBody.addView(inspector);
  tabsScroll=new HorizontalScrollView(this);tabsScroll.setHorizontalScrollBarEnabled(false);inspector.addView(tabsScroll,new LinearLayout.LayoutParams(-1,-2));
  LinearLayout tabs=new LinearLayout(this);tabs.setOrientation(LinearLayout.HORIZONTAL);tabsScroll.addView(tabs,new HorizontalScrollView.LayoutParams(-2,-2));
  for(EditorWorkspace.Tab tab:EditorWorkspace.Tab.values()){
   Button b=btn(tab.title,()->selectWorkspace(tab));b.setTextSize(13);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setMinWidth(dp(76));b.setMinimumWidth(dp(76));tabs.addView(b,new LinearLayout.LayoutParams(-2,dp(48)));tabButtons.put(tab,b);
  }
  keyformControls=new LinearLayout(this);keyformControls.setOrientation(LinearLayout.VERTICAL);inspector.addView(keyformControls,new LinearLayout.LayoutParams(-1,-2));
  toolsScroll=new ScrollView(this);toolsScroll.setFillViewport(true);inspector.addView(toolsScroll,new LinearLayout.LayoutParams(-1,0,1));
  sectionHost=new LinearLayout(this);sectionHost.setOrientation(LinearLayout.VERTICAL);toolsScroll.addView(sectionHost,new ScrollView.LayoutParams(-1,-2));
  workspacePanels=new WorkspacePanels(this,"model");
  Button workspaceButton=btn("Workspace · แผงเครื่องมือ",()->workspacePanels.show(true,()->{stage.cancelDrag();applyWorkspaceLayout(getResources().getConfiguration());}));
  LinearLayout workspaceBar=new LinearLayout(this);workspaceBar.addView(workspaceButton,new LinearLayout.LayoutParams(0,-2,1));
  focusButton=btn("ขยาย Canvas",()->{});focusButton.setContentDescription("ขยาย Canvas หรือคืนแผง");focusButton.setOnClickListener(v->{if(busy)return;stage.cancelDrag();workspacePanels.toggleFocus(()->applyWorkspaceLayout(getResources().getConfiguration()));});workspaceBar.addView(focusButton,new LinearLayout.LayoutParams(-2,-2));
  root.addView(workspaceBar,2,new LinearLayout.LayoutParams(-1,-2));
  applyWorkspaceLayout(getResources().getConfiguration());
  LinearLayout bottom=new LinearLayout(this);Button back=btn("กลับ",this::leave);LinearLayout.LayoutParams backSize=new LinearLayout.LayoutParams(0,-2,1);backSize.rightMargin=dp(10);bottom.addView(back,backSize);Button saveModel=btn("บันทึกเป็นโมเดล",this::saveDialog);StudioStyle.button(saveModel,true);bottom.addView(saveModel,new LinearLayout.LayoutParams(0,-2,1));root.addView(bottom);setContentView(root);
  sourceId=getIntent().getStringExtra("model");String targetTab=getIntent().getStringExtra("editor_tab");if(targetTab!=null)try{activeTab=EditorWorkspace.Tab.valueOf(targetTab);}catch(IllegalArgumentException ignored){}rebuild();worker.execute(()->{try{drafts.cleanup();}catch(Exception ignored){}});if(sourceId!=null)loadExisting();else if(getIntent().getBooleanExtra("local_aligned_handoff",false)){File handoff=new File(getCacheDir(),"creator-aligned-handoff.zip");if(handoff.isFile())importAligned(Uri.fromFile(handoff),false,handoff);else msg("ไม่พบชุดเลเยอร์ · กลับไปตรวจชุดใน Image Editor อีกครั้ง");}else{String requested=getIntent().getStringExtra("project_id");if(requested!=null){if(ProjectSelection.valid(requested))chooseDraftRevision(requested);else msg("รหัสโปรเจกต์ไม่ถูกต้อง");}}
 }
 private void loadExisting(){
  busy=true;status.setText("กำลังเปิดโมเดล");
  worker.execute(()->{ArrayList<JSONObject> a=new ArrayList<>();ArrayList<Bitmap> b=new ArrayList<>();String error=null;JSONArray graph=new JSONArray(),custom=new JSONArray();int version=3;try{
   JSONObject data=new JSONObject(ModelLibrary.editableMesh(this,sourceId));custom=MeshPack.cleanParameters(data.optJSONArray("parameters")==null?new JSONArray():data.getJSONArray("parameters"));graph=MeshPack.cleanDeformers(data.optJSONArray("deformers")==null?new JSONArray():data.getJSONArray("deformers"),MeshPack.parameterNames(custom));version=Math.max(2,data.getInt("version"));JSONArray list=data.getJSONArray("layers");
   for(int i=0;i<list.length();i++){JSONObject l=list.getJSONObject(i);if(data.getInt("version")==1){l.put("id","layer"+(i+1));l.put("grid",4);}a.add(l);b.add(bitmap(l.getString("png")));}
  }catch(OutOfMemoryError e){error="RAM ไม่พอ · เปิดโมเดลไม่ได้";}catch(Exception e){error=e.getMessage()==null?"เปิดโมเดลไม่ได้":e.getMessage();}
  final String err=error;final int loadedVersion=version;final JSONArray loadedGraph=graph,loadedCustom=custom;runOnUiThread(()->{if(closed||err!=null){for(Bitmap image:b)image.recycle();if(!closed){busy=false;msg(err);finish();}return;}meshVersion=loadedVersion;deformers=loadedGraph;customParameters=loadedCustom;layers.addAll(a);textures.addAll(b);sequence=layers.size()+1;int requestedLayer=getIntent().getIntExtra("editor_layer",-1);selected=requestedLayer>=0&&requestedLayer<layers.size()?requestedLayer:0;busy=false;rebuild();});});
 }
 private static Bitmap bitmap(String uri)throws Exception{
  byte[] bytes=java.util.Base64.getDecoder().decode(uri.substring(PngLayer.PREFIX.length()));PngLayer.inspect(bytes);
  BitmapFactory.Options opt=new BitmapFactory.Options();opt.inPreferredConfig=Bitmap.Config.ARGB_8888;Bitmap b=BitmapFactory.decodeByteArray(bytes,0,bytes.length,opt);if(b==null)throw new IOException("อ่านภาพ PNG ไม่ได้");return b;
 }
 private static byte[] read(InputStream raw)throws Exception{
  if(raw==null)throw new IOException("เปิดไฟล์ไม่ได้");try(InputStream in=raw;ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>PngLayer.MAX_BYTES)throw new IOException("PNG ใหญ่เกิน 2 MB");out.write(buf,0,n);}return out.toByteArray();
  }
 }
 private JSONObject layer(){return selected>=0&&selected<layers.size()?layers.get(selected):null;}
 private String[] parameterOptions(){String[] a=Arrays.copyOf(PARAMS,PARAMS.length+customParameters.length());for(int i=0;i<customParameters.length();i++)a[PARAMS.length+i]=customParameters.optJSONObject(i).optString("id");return a;}
 private String parameter(){Object value=param==null?null:param.getSelectedItem();return value==null?"jaw":value.toString();}
 private double at(){try{if(endpoint!=null&&endpoint.getSelectedItem()!=null){double value=Double.parseDouble(endpoint.getSelectedItem().toString());if(KeyformSheet.valid(parameter(),value))return value;}}catch(Exception ignored){}return 1;}
 private void refreshKeyChoices(double preferred){
  if(endpoint==null)return;String axis=parameter();try{
   String[] options=KeyformSheet.choices(layer(),axis);endpointAxis=axis;ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options);endpoint.setAdapter(adapter);
   int index=Arrays.asList(options).indexOf(Double.toString(preferred));if(index<0)index=Arrays.asList(options).indexOf("1.0");endpoint.setSelection(Math.max(0,index));
  }catch(Exception e){problem(e);}
 }
 private void applyWorkspaceLayout(android.content.res.Configuration c){
  if(workspaceBody!=null)EditorLayoutViews.mesh(c,workspaceBody,layerPane,stage,inspector,workspacePanels);
  if(focusButton!=null)focusButton.setText(workspacePanels.focused()?"คืนแผง":"ขยาย Canvas");
 }
 @Override public void onConfigurationChanged(android.content.res.Configuration c){
  super.onConfigurationChanged(c);
  if(stage!=null){stage.cancelDrag();applyWorkspaceLayout(c);}
 }
 private LinearLayout section(EditorWorkspace.Tab tab){
  LinearLayout group=new LinearLayout(this);group.setOrientation(LinearLayout.VERTICAL);sections.put(tab,group);
  sectionHost.addView(group,new LinearLayout.LayoutParams(-1,-2));return group;
 }
 private void selectWorkspace(EditorWorkspace.Tab tab){
  if(busy||closed||tab==activeTab)return;stage.cancelDrag();activeTab=tab;refreshWorkspace(true);stage.invalidate();
 }
 private void refreshWorkspace(boolean resetScroll){
  for(EditorWorkspace.Tab tab:EditorWorkspace.Tab.values()){
   boolean active=tab==activeTab;LinearLayout group=sections.get(tab);if(group!=null)group.setVisibility(active?View.VISIBLE:View.GONE);
   Button b=tabButtons.get(tab);if(b!=null){b.setSelected(active);b.setTextColor(active?Color.WHITE:0xff393147);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(active?0xff6545bd:0xffeee9f5));}
  }
  if(keyformControls.getChildCount()>0){for(int i=1;i<keyformControls.getChildCount();i++)keyformControls.getChildAt(i).setVisibility(activeTab==EditorWorkspace.Tab.RIG?View.VISIBLE:View.GONE);}
  Button chosen=tabButtons.get(activeTab);if(chosen!=null)tabsScroll.post(()->{if(!closed&&tabButtons.get(activeTab)==chosen)tabsScroll.smoothScrollTo(Math.max(0,chosen.getLeft()-dp(8)),0);});
  if(resetScroll)toolsScroll.scrollTo(0,0);
 }
 private String textureUsage(){
  long pixels=0,allocated=0,raw=0;boolean known=true;
  for(Bitmap b:textures){if(b!=null&&!b.isRecycled()){pixels+=(long)b.getWidth()*b.getHeight();allocated+=b.getAllocationByteCount();}else known=false;}
  for(JSONObject item:layers){String png=item.optString("png");long size=CreatorTextureUsage.encodedPngBytes(png);if(size<0){known=false;continue;}raw+=size;}
  return "Texture ใน Draft · "+layers.size()+"/"+MeshLimits.layers(meshVersion)+" ชิ้น\n"+CreatorTextureUsage.modelSummary(pixels,raw,allocated,known&&layers.size()==textures.size());
 }
 private void refreshLayerPane(){
  layerRows.clear();layerAdapter.setNotifyOnChange(false);layerAdapter.clear();int chosen=-1;
  String query=layerSearchInline.getText().toString();
  for(int i=layers.size()-1;i>=0;i--){JSONObject item=layers.get(i);if(!org(item).matches(item.optString("id"),item.optString("kind"),query,null))continue;if(i==selected)chosen=layerRows.size();layerRows.add(i);layerAdapter.add((i==selected?"✓ ":"")+layerTitle(item));}
  layerAdapter.notifyDataSetChanged();layerList.clearChoices();if(chosen>=0)layerList.setItemChecked(chosen,true);layerCount.setText("Layers · "+layerRows.size()+" / "+layers.size()+(query.trim().isEmpty()?"":" · ปิดค้นหาเพื่อลากเรียง"));
 }
 private void rebuild(){
  String prev=parameter();double end=at();rebuilding=true;stage.cancelDrag();sectionHost.removeAllViews();sections.clear();keyformControls.removeAllViews();updateDraftStatus();
  LinearLayout project=section(EditorWorkspace.Tab.PROJECT),parts=section(EditorWorkspace.Tab.LAYERS),mesh=section(EditorWorkspace.Tab.MESH),rig=section(EditorWorkspace.Tab.RIG),physics=section(EditorWorkspace.Tab.PHYSICS),test=section(EditorWorkspace.Tab.TEST);
  project.addView(label("PROJECT · Draft & Recovery"));
  project.addView(btn("บันทึก Rig Draft / เวอร์ชันใหม่",()->saveDraft(false)));project.addView(btn("เปิด Rig Draft / กู้คืน",this::openDrafts));
  project.addView(btn("Autosave · "+(recoveryEnabled?"เปิด":"ปิด"),this::toggleRecovery));
  project.addView(label("Draft บันทึกชิ้นส่วนที่ยังไม่ครบได้ · โมเดลเล่นจริงต้องผ่านตัวตรวจสอบ"));
  project.addView(label(textureUsage()));
  project.addView(btn("ส่งออกแพ็ก Texture แยกไฟล์ (.zip)",this::exportTexturePack));
  project.addView(btn("นำเข้าแพ็ก Texture เป็น Draft ใหม่",this::importTexturePack));
  project.addView(btn("ตรวจแพ็ก Texture V2 ขนาดใหญ่",this::inspectLargeTexturePack));
  project.addView(btn("เปิด Editor / Preview V2 (ทดลอง)",()->{if(!busy&&!closed)startActivity(new Intent(this,LargeTexturePreviewActivity.class));}));
  project.addView(btn("ส่งออกสำเนา Texture V2",this::exportLargeTexturePack));
  if(meshVersion<14)project.addView(btn("อัปเกรดสำเนาเป็น Mesh V14 (320 เลเยอร์)",this::upgradeV3));
  parts.addView(label("LAYERS · Import & Order"));
  Button importLayers=btn("เพิ่ม / นำเข้าเลเยอร์",this::importLayerMenu);StudioStyle.button(importLayers,true);parts.addView(importLayers);
  rig.addView(label("RIG · Parameters & Keyforms"));rig.addView(btn("Custom Parameters · "+(PARAMS.length+customParameters.length())+" ตัว",this::parameterManager));
  mesh.addView(label("MESH · Geometry"));physics.addView(label("PHYSICS · Motion Groups"));test.addView(label("TEST · Validation & Preview"));
  if(layers.size()>=5&&layers.stream().anyMatch(l->!l.has("mesh")))mesh.addView(btn("สร้างสำเนา Indexed Mesh · ตัดช่องโปร่งใส",this::indexedCopyDialog));
  if(!layers.isEmpty()){
   keyformControls.setVisibility(View.VISIBLE);
   Button selectedLayer=btn("เลือก: "+layerTitle(layer()),this::layerManager);selectedLayer.setMaxLines(2);keyformControls.addView(selectedLayer,new LinearLayout.LayoutParams(-1,-2));
   LinearLayout parameters=new LinearLayout(this);parameters.setOrientation(LinearLayout.HORIZONTAL);
   String[] options=parameterOptions();param=spin(options);param.setSelection(Math.max(0,Arrays.asList(options).indexOf(prev)));parameters.addView(param,new LinearLayout.LayoutParams(0,dp(48),1));
   endpoint=spin(new String[]{"1.0"});refreshKeyChoices(end);parameters.addView(endpoint,new LinearLayout.LayoutParams(dp(96),dp(48)));
   keyformControls.addView(parameters,new LinearLayout.LayoutParams(-1,-2));
   AdapterView.OnItemSelectedListener redraw=new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> v){}public void onItemSelected(AdapterView<?> v,View item,int i,long id){if(!rebuilding&&(v==param||v==endpoint)){stage.cancelDrag();if(v==param&&!parameter().equals(endpointAxis))refreshKeyChoices(1);stage.invalidate();}}};
   param.setOnItemSelectedListener(redraw);endpoint.setOnItemSelectedListener(redraw);
   TextView hint=label("ลาก Vertex ในแท็บ Rig · ภาพแก้ไขไม่ใช่ผล Tracking/Mask จริง");hint.setTextSize(12);keyformControls.addView(hint);
   parts.addView(btn("ชื่อ / กลุ่ม / ซ่อน / ล็อก",this::organizeSelected));
   LinearLayout quick=new LinearLayout(this);Button visibility=btn(org(layer()).hidden?"แสดง":"ซ่อน",()->quickLayer(false));Button locked=btn(org(layer()).locked?"ปลดล็อก":"ล็อก",()->quickLayer(true));quick.addView(visibility,new LinearLayout.LayoutParams(0,-2,1));quick.addView(locked,new LinearLayout.LayoutParams(0,-2,1));parts.addView(quick);
   LinearLayout row=new LinearLayout(this);row.addView(btn("ไปด้านหลัง",()->moveLayer(-1)),new LinearLayout.LayoutParams(0,-2,1));row.addView(btn("ไปด้านหน้า",()->moveLayer(1)),new LinearLayout.LayoutParams(0,-2,1));parts.addView(row);
   parts.addView(btn("ตำแหน่ง / Mesh / Mask / Blend / Physics",this::properties));parts.addView(btn("ลบชิ้นส่วน",this::removeLayer));
   mesh.addView(btn("แปลง Grid ของชิ้นที่เลือกเป็น Indexed",this::convertSelected));mesh.addView(btn("Adaptive Auto Mesh · ขอบเว้า / ช่องว่าง",this::adaptiveDialog));mesh.addView(btn("Contour Auto Mesh · ขอบ Alpha",this::contourDialog));mesh.addView(btn("เพิ่ม Vertex เฉพาะจุด · Split Triangle",this::refineDialog));
   mesh.addView(btn("แก้ UV / ตำแหน่งท่ากลาง",this::precisionUvDialog));mesh.addView(btn("เพิ่ม Vertex ตาม UV / ลบจุดภายใน",this::topologyDialog));
   mesh.addView(label("Indexed · แก้ UV และ topology ที่เครื่องมือด้านบน · ลาก Keyform ใน Rig"));
   rig.addView(btn("Smart Auto Rig · สร้าง Rig เริ่มต้น",this::smartRigDialog));rig.addView(btn("Deformer · "+deformers.length()+" กลุ่มเคลื่อนไหว",this::deformerManager));rig.addView(label("Deformer ของชิ้นที่เลือก: "+layer().optString("deformer","ไม่มี")));
   rig.addView(btn("เครื่องมือเลือก Vertex / Soft Selection",stage::selectionDialog));rig.addView(btn("แสดง / ซ่อน Vertex ID",()->{stage.showVertexIds=!stage.showVertexIds;stage.invalidate();}));
   LinearLayout historyRow=new LinearLayout(this);historyRow.addView(btn("Undo",()->applyHistory(false)),new LinearLayout.LayoutParams(0,-2,1));historyRow.addView(btn("Redo",()->applyHistory(true)),new LinearLayout.LayoutParams(0,-2,1));rig.addView(historyRow);
   rig.addView(btn("Graphical Warp · ลากจุดควบคุม",this::chooseGraphicalWarp));rig.addView(btn("Keyform Sheet · เลือกและเพิ่ม Key",this::keyformSheetDialog));rig.addView(btn("Keyform 2 แกน · Pair Correction",this::pairDialog));rig.addView(btn("สะท้อน Keyform ซ้าย–ขวา",this::mirrorDialog));rig.addView(btn("ล้าง Keyform พารามิเตอร์นี้",this::clearChannel));
   physics.addView(btn("Physics Lab · ทดลองและปรับกลุ่ม",this::physicsLab));physics.addView(btn("Physics Groups · ดูสมาชิกและค่าร่วม",this::showPhysicsGroups));physics.addView(btn("ตั้งค่า Physics ของชิ้นที่เลือก",this::properties));
   test.addView(btn("Model Quality Inspector · ตรวจทั้งโมเดล",this::modelQualityDialog));test.addView(btn("ตรวจ Mesh และ Keyform",this::precisionInspect));test.addView(btn("ตรวจท่าผสมหลาย Parameter",this::combinedInspect));test.addView(btn("Pose Preview · Renderer จริง",this::previewPose));
  }else{
   param=null;endpoint=null;keyformControls.setVisibility(View.GONE);parts.addView(label("เพิ่มอย่างน้อย body, face, eyeL, eyeR และ mouth ก่อนบันทึกเป็นโมเดล"));
   for(LinearLayout g:new LinearLayout[]{mesh,rig,physics,test})g.addView(label("เพิ่มเลเยอร์ใน Layers ก่อน"));
  }
  for(LinearLayout group:sections.values())for(int n=0;n<group.getChildCount();n++){View child=group.getChildAt(n);if(child instanceof Button&&child.getLayoutParams() instanceof LinearLayout.LayoutParams){LinearLayout.LayoutParams gap=(LinearLayout.LayoutParams)child.getLayoutParams();gap.bottomMargin=dp(10);child.setLayoutParams(gap);}}
  rebuilding=false;indexedCache.clear();stage.resetSelection();boolean indexed=false;for(JSONObject l:layers)if(l.has("mesh")){indexed=true;break;}stage.setLayerType(indexed?View.LAYER_TYPE_SOFTWARE:View.LAYER_TYPE_NONE,null);refreshWorkspace(false);refreshLayerPane();stage.invalidate();
 }
 private LayerOrganization org(JSONObject l){if(l==null)return DEFAULT_ORG;LayerOrganization o=organization.get(l.optString("id"));return o==null?DEFAULT_ORG:o;}
 private String groupOf(JSONObject l){LayerOrganization o=org(l);return o.group.isEmpty()?l.optString("kind"):o.group;}
 private String layerTitle(JSONObject l){if(l==null)return "ไม่มี";LayerOrganization o=org(l);return (o.name.isEmpty()?l.optString("id"):o.name)+" · "+l.optString("kind")+" · "+groupOf(l)+(o.hidden?" · ซ่อน":"")+(o.locked?" · ล็อก":"");}
 private boolean editable(JSONObject l){if(l==null)return false;if(org(l).locked){msg("ปลดล็อกชิ้นส่วนก่อนแก้ไข");return false;}return true;}
 private void importLayerMenu(){
  if(busy||closed)return;
  String[] labels=layers.isEmpty()?new String[]{"PNG ชิ้นเดียว","PNG หลายภาพ (สูงสุด 16)","ZIP เลเยอร์ / Auto Setup","Advanced ZIP หลายชิ้นส่วน","PSD แบบ Raster","คู่มือชื่อไฟล์ ZIP / PSD"}:new String[]{"PNG ชิ้นเดียว","PNG หลายภาพ (สูงสุด 16)"};
  new AlertDialog.Builder(this).setTitle("เพิ่ม / นำเข้าเลเยอร์").setItems(labels,(d,n)->{if(busy||closed)return;switch(n){case 0:pickKind();break;case 1:pickBatch();break;case 2:if(layers.isEmpty())pickAligned();break;case 3:if(layers.isEmpty())pickAdvancedAligned();break;case 4:if(layers.isEmpty())pickPsd();break;case 5:alignedHelp();break;}}).setNegativeButton("ปิด",null).show();
 }
 private void layerManager(){
  if(busy||layers.isEmpty())return;
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(12),0,dp(12),0);
  EditText search=new EditText(this);search.setSingleLine(true);search.setHint("ค้นหาชื่อ, ID, ประเภท หรือกลุ่ม");form.addView(search);
  ArrayList<String> groups=new ArrayList<>(new TreeSet<String>());for(JSONObject l:layers)if(!groups.contains(groupOf(l)))groups.add(groupOf(l));Collections.sort(groups);groups.add(0,"ทุกกลุ่ม");
  Spinner group=spin(groups.toArray(new String[0]));form.addView(group);TextView count=label("");form.addView(count);
  ListView list=new ListView(this);form.addView(list,new LinearLayout.LayoutParams(-1,dp(320)));
  ArrayList<Integer> indices=new ArrayList<>();ArrayAdapter<String> rows=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,new ArrayList<>());list.setAdapter(rows);
  Runnable refresh=()->{indices.clear();rows.clear();String filter=group.getSelectedItemPosition()<=0?null:groups.get(group.getSelectedItemPosition());
   // Front-to-back display only; never changes the painter order.
   for(int i=layers.size()-1;i>=0;i--){JSONObject l=layers.get(i);if(org(l).matches(l.optString("id"),l.optString("kind"),search.getText().toString(),filter)){indices.add(i);rows.add((i==selected?"✓ ":"")+layerTitle(l)+"\n"+l.optString("id")+" · ลำดับ "+(i+1));}}
   count.setText(indices.size()+" / "+layers.size()+" ชิ้น · ด้านหน้าอยู่บนสุด");rows.notifyDataSetChanged();
  };
  search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){refresh.run();}public void afterTextChanged(android.text.Editable e){}});
  group.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> v){}public void onItemSelected(AdapterView<?> v,View item,int i,long id){refresh.run();}});
  AlertDialog d=new AlertDialog.Builder(this).setTitle("Layer Manager").setView(form).setNegativeButton("ปิด",null).create();
  list.setOnItemClickListener((parent,v,pos,id)->{if(busy||pos>=indices.size())return;stage.cancelDrag();selected=indices.get(pos);d.dismiss();rebuild();});
  d.show();refresh.run();
 }
 private void quickLayer(boolean lock){JSONObject l=layer();if(busy||l==null)return;LayerOrganization old=org(l);try{organization.put(l.optString("id"),new LayerOrganization(old.name,old.group,lock?old.hidden:!old.hidden,lock?!old.locked:old.locked));history.clear();stage.cancelDrag();changed();rebuild();}catch(Exception ex){problem(ex);}}
 private void organizeSelected(){
  JSONObject l=layer();if(busy||l==null)return;LayerOrganization old=org(l);
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(16),0,dp(16),0);
  EditText name=field(form,"ชื่อสำหรับ Editor",old.name),group=field(form,"กลุ่ม (ว่าง = ประเภทเดิม)",old.group);
  name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});group.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
  CheckBox hide=new CheckBox(this),lock=new CheckBox(this);hide.setText("ซ่อนเฉพาะใน Editor");hide.setChecked(old.hidden);lock.setText("ล็อกการแก้ไข");lock.setChecked(old.locked);form.addView(hide);form.addView(lock);
  form.addView(label("ชื่อ กลุ่ม ซ่อน และล็อก เก็บใน Rig Draft เท่านั้น · ไม่เปลี่ยนการแสดงผลใน Studio"));
  AlertDialog d=new AlertDialog.Builder(this).setTitle("จัดระเบียบชิ้นส่วน").setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้ค่า",null).create();
  d.setOnShowListener(v->d.getButton(-1).setOnClickListener(b->{try{if(busy||l!=layer())return;
   organization.put(l.optString("id"),new LayerOrganization(name.getText().toString(),group.getText().toString(),hide.isChecked(),lock.isChecked()));history.clear();stage.cancelDrag();changed();d.dismiss();rebuild();
  }catch(Exception e){problem(e);}}));d.show();
 }
 private static JSONObject orgJson(Map<String,LayerOrganization> map,List<JSONObject> items)throws Exception{
  JSONObject out=new JSONObject();for(JSONObject l:items){String id=l.getString("id");LayerOrganization o=map.get(id);if(o!=null)out.put(id,new JSONArray().put(o.name).put(o.group).put(o.hidden).put(o.locked));}return out;
 }
 private static LinkedHashMap<String,LayerOrganization> readOrganization(JSONObject meta,JSONArray list)throws Exception{
  LinkedHashMap<String,LayerOrganization> out=new LinkedHashMap<>();if(!meta.has("organization"))return out;
  JSONObject data=meta.getJSONObject("organization");if(data.length()>list.length())throw new IOException("Invalid layer organization");
  HashSet<String> ids=new HashSet<>();for(int i=0;i<list.length();i++)ids.add(list.getJSONObject(i).getString("id"));
  Iterator<String> keys=data.keys();while(keys.hasNext()){String id=keys.next();JSONArray a=data.getJSONArray(id);if(!ids.contains(id)||a.length()!=4||!(a.get(0) instanceof String)||!(a.get(1) instanceof String)||!(a.get(2) instanceof Boolean)||!(a.get(3) instanceof Boolean))throw new IOException("Invalid layer organization");out.put(id,new LayerOrganization(a.getString(0),a.getString(1),a.getBoolean(2),a.getBoolean(3)));}return out;
 }
 private JSONObject withGraph(JSONObject data,int version)throws Exception{
  if(version>=6)data.put("deformers",deformers);if(version>=8)data.put("parameters",customParameters);return data;
 }
 private boolean parameterUsed(String id){
  for(int i=0;i<deformers.length();i++)if(id.equals(deformers.optJSONObject(i).optString("param")))return true;
  for(JSONObject l:layers){JSONObject pair=l.optJSONObject("pairKeyform");if(pair!=null&&(id.equals(pair.optString("a"))||id.equals(pair.optString("b"))))return true;JSONArray a=l.optJSONArray("keyforms");if(a!=null)for(int i=0;i<a.length();i++)if(id.equals(a.optJSONObject(i).optString("param")))return true;}return false;
 }
 private void parameterManager(){
  if(busy)return;
  new AlertDialog.Builder(this).setTitle("Custom Parameters").setItems(new String[]{"เพิ่ม Parameter","แก้แหล่ง Tracking / Gain","ดูรายการและการใช้งาน","ลบ Parameter ที่ไม่ถูกใช้"},(d,i)->{if(i==0)editParameter(-1);else if(i==2)showParameters();else chooseParameter(i==3);}).setNegativeButton("ปิด",null).show();
 }
 private void showParameters(){
  StringBuilder b=new StringBuilder();for(int i=0;i<customParameters.length();i++){JSONObject a=customParameters.optJSONObject(i);String id=a.optString("id"),source=a.optString("source");b.append(id).append(" · ").append(source.isEmpty()?"Manual Preview":source+" × "+a.optString("gain")).append(parameterUsed(id)?" · ใช้อยู่":" · ยังไม่ใช้").append('\n');}
  new AlertDialog.Builder(this).setTitle("Custom "+customParameters.length()+" / "+CustomParameters.MAX).setMessage(b.length()==0?"ยังไม่มี Custom Parameter":b.toString()).setPositiveButton("ปิด",null).show();
 }
 private void chooseParameter(boolean delete){
  ArrayList<String> names=new ArrayList<>();ArrayList<Integer> indices=new ArrayList<>();for(int i=0;i<customParameters.length();i++){String id=customParameters.optJSONObject(i).optString("id");if(!delete||!parameterUsed(id)){names.add(id);indices.add(i);}}
  if(names.isEmpty()){msg(delete?"ไม่มี Parameter ที่ลบได้":"ยังไม่มี Custom Parameter");return;}
  new AlertDialog.Builder(this).setTitle(delete?"ลบ Parameter ที่ไม่ถูกใช้":"เลือก Parameter").setItems(names.toArray(new String[0]),(d,i)->{int index=indices.get(i);if(!delete){editParameter(index);return;}new AlertDialog.Builder(this).setTitle("ลบ "+names.get(i)+"?").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(a,v)->{if(!busy&&!parameterUsed(names.get(i))&&names.get(i).equals(customParameters.optJSONObject(index).optString("id"))){customParameters.remove(index);history.clear();changed();rebuild();}}).show();}).setNegativeButton("ปิด",null).show();
 }
 private void editParameter(int index){
  if(busy)return;final JSONObject old=index<0?null:customParameters.optJSONObject(index);if(old==null&&customParameters.length()>=CustomParameters.MAX){msg("สูงสุด 147 Custom Parameters");return;}
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(16),0,dp(16),0);
  int serial=1;while(Arrays.asList(parameterOptions()).contains("cp_Param"+serial))serial++;
  EditText id=field(form,"ID: cp_ ตามด้วยชื่ออังกฤษ",old==null?"cp_Param"+serial:old.optString("id"));id.setEnabled(old==null);
  String[] names=new String[PARAMS.length+1];names[0]="Manual Preview (Studio = 0)";System.arraycopy(PARAMS,0,names,1,PARAMS.length);
  Spinner source=spin(names);form.addView(label("แหล่ง Tracking"));form.addView(source);
  if(old!=null)source.setSelection(Math.max(0,Arrays.asList(PARAMS).indexOf(old.optString("source"))+1));
  EditText gain=field(form,"Gain -1 ถึง 1",old==null?"1":old.optString("gain"));
  form.addView(label("ช่วง -1 ถึง +1 · Neutral 0 · ใช้กับ Keyform, Affine และ Warp · Manual ปรับได้ใน Pose Preview เท่านั้น · การแก้แหล่ง Tracking เปลี่ยนผลของ Rig ที่ผูกไว้"));
  AlertDialog d=new AlertDialog.Builder(this).setTitle(old==null?"เพิ่ม Custom Parameter":"แก้ Custom Parameter").setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("บันทึก",null).create();
  d.setOnShowListener(v->d.getButton(-1).setOnClickListener(b->{try{
   if(busy||(old!=null&&customParameters.optJSONObject(index)!=old))throw new IOException("Parameter เปลี่ยน");
   // Editing a shared driver may change locked layers indirectly. Conservative guard.
   if(old!=null&&parameterUsed(old.optString("id")))for(JSONObject l:layers)if(org(l).locked)throw new IOException("ปลดล็อกเลเยอร์ก่อนแก้แหล่งของ Parameter ที่ถูกใช้");
   JSONArray next=new JSONArray(customParameters.toString());JSONObject a=new JSONObject().put("id",id.getText().toString().trim()).put("source",source.getSelectedItemPosition()==0?"":names[source.getSelectedItemPosition()]).put("gain",num(gain,-1,1));
   if(old==null)next.put(a);else next.put(index,a);customParameters=MeshPack.cleanParameters(next);meshVersion=Math.max(8,meshVersion);history.clear();changed();d.dismiss();rebuild();
  }catch(Exception e){problem(e);}}));d.show();
 }
 private String[] nodeNames(){
  String[] a=new String[deformers.length()+1];a[0]="ไม่มี / Root";for(int i=0;i<deformers.length();i++)a[i+1]=deformers.optJSONObject(i).optString("id");return a;
 }
 private void smartRigDialog(){
  if(busy||closed||layers.isEmpty())return;
  if(draftDirty||draftId==null){msg("บันทึก Rig Draft ก่อน เพื่อย้อนกลับไปก่อน Auto Rig ได้");return;}
  if(meshVersion<10){msg("อัปเกรดสำเนาเป็น Mesh V14 แล้วบันทึก Draft ก่อน");return;}
  stage.cancelDrag();
  final String raw;final Set<String> locked=new HashSet<>();final int version=meshVersion;
  try{JSONArray a=new JSONArray();for(JSONObject l:layers){a.put(l);if(org(l).locked)locked.add(l.getString("id"));}raw=withGraph(new JSONObject().put("version",version).put("layers",a),version).toString();}
  catch(Exception e){problem(e);return;}
  busy=true;status.setText("กำลังวิเคราะห์ตำแหน่งและกลุ่ม Rig");
  worker.execute(()->{
   SmartRigPlanner.Plan plan=null;String error=null;
   try{plan=SmartRigPlanner.plan(raw,locked,()->closed);}
   catch(OutOfMemoryError e){error="RAM ไม่พอ · ยังไม่เปลี่ยน Draft";}
   catch(Exception e){error=e.getMessage()==null?"สร้าง Rig ไม่สำเร็จ":e.getMessage();}
   final SmartRigPlanner.Plan result=plan;final String err=error;
   runOnUiThread(()->{
    if(closed||isFinishing())return;
    if(err!=null){busy=false;updateDraftStatus();msg(err);return;}
    String report=String.format(Locale.US,"จุดอ้างอิงศีรษะ: %.1f, %.1f\\nชดเชยการเอียง: X %.2f / Y %.2f (ไม่หมุนซ้ำ)\\nชิ้นส่วนศีรษะ: %d\\nผม: %d ชิ้น / %d Physics Groups\\nเครื่องประดับที่ตามศีรษะ: %d\\nตา ปาก และการขยับเดิมยังทำงาน · ไม่สร้าง Keyform ใหม่\\nเป็นค่าเริ่มต้นจากกรอบเลเยอร์ ไม่ใช่การตรวจจุดใบหน้าด้วย AI\\nตรวจ Pose หลังใช้ก่อนบันทึกเวอร์ชันใหม่",result.pivotX,result.pivotY,result.tx,result.ty,result.headParts,result.hairParts,result.physicsGroups,result.accessories);
    AlertDialog review=new AlertDialog.Builder(this).setTitle("ตรวจแผน Smart Auto Rig").setMessage(report).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้กับ Draft",(d,v)->{
     if(closed||isFinishing())return;
     try{
      JSONArray list=result.model.getJSONArray("layers");ArrayList<JSONObject> next=new ArrayList<>();
      if(list.length()!=layers.size())throw new IOException("จำนวนเลเยอร์เปลี่ยน");
      for(int i=0;i<list.length();i++){JSONObject l=list.getJSONObject(i);if(!l.getString("id").equals(layers.get(i).getString("id")))throw new IOException("ลำดับเลเยอร์เปลี่ยน");next.add(l);}
      JSONArray graph=result.model.getJSONArray("deformers");layers.clear();layers.addAll(next);deformers=graph;changed();
     }catch(Exception e){problem(e);}
    }).create();
    review.setOnDismissListener(d->{busy=false;if(!closed&&!isFinishing())rebuild();});review.show();
   });
  });
 }
 private void deformerManager(){
  if(busy||layer()==null)return;
  new AlertDialog.Builder(this).setTitle("Deformer Hierarchy").setItems(new String[]{"เพิ่ม Deformer","แก้ Deformer / เปลี่ยน Parent","ผูกชิ้นที่เลือก / กลุ่ม Editor","Warp Cage · 3/5/7/9","ทดลอง Pose ใน Renderer","ดูโครงสร้าง","ลบ Deformer ที่ไม่ถูกใช้"},(d,i)->{if(i==0)newDeformer();else if(i==1)chooseDeformer();else if(i==2)assignDeformer();else if(i==3)chooseWarp();else if(i==4)previewPose();else if(i==5)showGraph();else deleteDeformer();}).setNegativeButton("ปิด",null).show();
 }
 private void newDeformer(){editDeformer(-1);}
 private void chooseDeformer(){if(deformers.length()==0){msg("ยังไม่มี Deformer");return;}String[] names=nodeNames();new AlertDialog.Builder(this).setTitle("เลือก Deformer ที่จะแก้").setItems(Arrays.copyOfRange(names,1,names.length),(d,i)->editDeformer(i)).setNegativeButton("ยกเลิก",null).show();}
 private boolean affectedLocked(String node){for(JSONObject l:layers)if(org(l).locked){String id=l.optString("deformer");for(int depth=0;depth<DeformerGraph.DEPTH&&!id.isEmpty();depth++){if(id.equals(node))return true;String parent="";for(int j=0;j<deformers.length();j++){JSONObject n=deformers.optJSONObject(j);if(id.equals(n.optString("id"))){parent=n.optString("parent");break;}}id=parent;}}return false;}
 private void editDeformer(int index){
  if(busy)return;final JSONObject old=index<0?null:deformers.optJSONObject(index);if(index>=0&&old==null)return;
  if(old==null&&deformers.length()>=DeformerGraph.MAX){msg("สูงสุด 64 Deformer");return;}if(old!=null&&affectedLocked(old.optString("id"))){msg("ปลดล็อกชิ้นที่ได้รับผลจาก Deformer นี้ก่อน");return;}
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(16),0,dp(16),0);
  String[] names=nodeNames();int serial=1;while(Arrays.asList(names).contains("node"+serial))serial++;
  EditText id=field(form,"ID (A–Z, ตัวเลข, _ หรือ -)",old==null?"node"+serial:old.optString("id"));id.setEnabled(old==null);
  form.addView(label("Parent"));Spinner parent=spin(names);form.addView(parent);if(old!=null)for(int i=1;i<names.length;i++)if(names[i].equals(old.optString("parent")))parent.setSelection(i);
  form.addView(label("Parameter ที่ควบคุม"));String[] choices=parameterOptions();Spinner source=spin(choices);source.setSelection(old==null?2:Math.max(0,Arrays.asList(choices).indexOf(old.optString("param"))));form.addView(source);
  EditText x=field(form,"Pivot X (0–260)","130"),y=field(form,"Pivot Y (0–330)","155"),tx=field(form,"เลื่อน X เมื่อ Parameter = +1","0"),ty=field(form,"เลื่อน Y","0"),angle=field(form,"หมุนเพิ่ม (องศา ±45)","10"),sx=field(form,"Scale X เพิ่ม (±0.25)","0"),sy=field(form,"Scale Y เพิ่ม (±0.25)","0");
  if(old!=null){EditText[] fields={x,y,tx,ty,angle,sx,sy};String[] keys={"x","y","tx","ty","angle","sx","sy"};for(int i=0;i<keys.length;i++)fields[i].setText(old.optString(keys[i]));}
  form.addView(label("Transform เพิ่มจากการขยับเดิมของ Renderer · ท่ากลางไม่เปลี่ยน · Scale 0.1 = +10% ที่ค่า +1"));
  ScrollView scroll=new ScrollView(this);scroll.addView(form);
  AlertDialog d=new AlertDialog.Builder(this).setTitle(old==null?"เพิ่ม Deformer":"แก้ Deformer / Parent").setView(scroll).setNegativeButton("ยกเลิก",null).setPositiveButton("บันทึก",null).create();
  d.setOnShowListener(v->d.getButton(-1).setOnClickListener(b->{try{
   if(busy||(old!=null&&(deformers.optJSONObject(index)!=old||affectedLocked(old.optString("id")))))throw new IOException("Deformer เปลี่ยนหรือถูกล็อก");JSONArray candidate=new JSONArray(deformers.toString());String par=parent.getSelectedItemPosition()==0?"":names[parent.getSelectedItemPosition()];
   JSONObject node=new JSONObject().put("id",id.getText().toString().trim()).put("parent",par).put("param",choices[source.getSelectedItemPosition()]).put("x",num(x,0,260)).put("y",num(y,0,330)).put("tx",num(tx,-40,40)).put("ty",num(ty,-40,40)).put("angle",num(angle,-45,45)).put("sx",num(sx,-.25,.25)).put("sy",num(sy,-.25,.25));
   if(old!=null&&old.has("warp"))node.put("warp",old.getJSONObject("warp"));if(old==null)candidate.put(node);else candidate.put(index,node);
   LinkedHashMap<String,String> parents=new LinkedHashMap<>();Map<String,JSONObject> byId=new HashMap<>();for(int i=0;i<candidate.length();i++){JSONObject n=candidate.getJSONObject(i);String key=n.getString("id");if(byId.put(key,n)!=null)throw new IOException("ID ซ้ำ");parents.put(key,n.getString("parent"));}
   JSONArray ordered=new JSONArray();for(String key:DeformerGraph.order(parents))ordered.put(byId.get(key));
   deformers=MeshPack.cleanDeformers(ordered,MeshPack.parameterNames(customParameters));meshVersion=Math.max(6,meshVersion);changed();d.dismiss();rebuild();
  }catch(Exception e){problem(e);}}));d.show();
 }
 private void chooseGraphicalWarp(){
  if(busy||deformers.length()==0){msg("สร้าง Deformer ก่อน");return;}
  String[] names=nodeNames();
  new AlertDialog.Builder(this).setTitle("เลือก Deformer สำหรับ Graphical Warp").setItems(Arrays.copyOfRange(names,1,names.length),(d,i)->{
   JSONObject node=deformers.optJSONObject(i);if(node==null||affectedLocked(node.optString("id"))){msg("ปลดล็อกชิ้นส่วนก่อน");return;}
   try{WarpCage old=node.has("warp")?MeshPack.readWarp(node.getJSONObject("warp")):new WarpCage(0,0,260,330,new double[18]);
    int[] sizes={3,5,7,9};new AlertDialog.Builder(this).setTitle("เลือก Grid").setItems(new String[]{"3×3","5×5","7×7","9×9"},(a,b)->{try{graphicalWarp(i,node,old.resample(sizes[b]));}catch(Exception e){problem(e);}}).setNegativeButton("ยกเลิก",null).show();
   }catch(Exception e){problem(e);}
  }).setNegativeButton("ปิด",null).show();
 }
 private void graphicalWarp(int index,JSONObject node,WarpCage cage){
  if(busy||closed||deformers.optJSONObject(index)!=node||affectedLocked(node.optString("id")))return;
  stage.cancelDrag();LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(12),dp(8),dp(12),dp(8));
  TextView info=label("ลากจุดสีม่วง · ค่า +1 · ภาพอ้างอิงท่ากลาง ไม่ใช่ภาพ Warp จริง");form.addView(info);
  WarpControlView view=new WarpControlView(cage,info);int height=Math.max(180,Math.min(360,getResources().getConfiguration().screenHeightDp-240));form.addView(view,new LinearLayout.LayoutParams(-1,dp(height)));
  form.addView(btn("คืนค่าจุดทั้งหมดในตัวอย่าง",()->{view.current=cage;view.drag=-1;view.invalidate();info.setText("คืนค่าก่อนแก้แล้ว");}));
  AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Graphical Warp · "+node.optString("id")).setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้ Warp",null).create();
  dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(b->{try{if(view.drag>=0)throw new IOException("ปล่อยจุดควบคุมก่อน");publishWarp(index,node,view.current);dialog.dismiss();}catch(Exception e){problem(e);}}));dialog.show();
 }
 private final class WarpControlView extends View{
  WarpCage current,gesture;int drag=-1;float scale=1,ox,oy,startX,startY;final TextView info;
  final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  WarpControlView(WarpCage c,TextView t){super(MeshEditorActivity.this);current=c;info=t;setContentDescription("ลากจุดควบคุม Warp บนภาพอ้างอิง");}
  private float x(int i){return (float)(current.x+current.w*(i%current.size)/(current.size-1)+current.offsets[2*i]);}
  private float y(int i){return (float)(current.y+current.h*(i/current.size)/(current.size-1)+current.offsets[2*i+1]);}
  @Override protected void onDraw(Canvas c){
   super.onDraw(c);scale=Math.max(.001f,Math.min(getWidth()/310f,getHeight()/380f));ox=(getWidth()-260*scale)/2;oy=(getHeight()-330*scale)/2;
   c.drawColor(0xffe6e3ed);c.save();c.translate(ox,oy);c.scale(scale,scale);p.setColor(Color.WHITE);c.drawRect(0,0,260,330,p);
   if(!closed)for(int i=0;i<layers.size()&&i<textures.size();i++){JSONObject l=layers.get(i);Bitmap image=textures.get(i);if(org(l).hidden||image.isRecycled())continue;
    float left=(float)l.optDouble("x"),top=(float)l.optDouble("y");p.setAlpha(Math.round(160*(float)l.optDouble("opacity",1)));c.drawBitmap(image,null,new RectF(left,top,left+(float)l.optDouble("w"),top+(float)l.optDouble("h")),p);
   }
   p.setAlpha(255);p.setColor(0xff6545bd);p.setStrokeWidth(dp(1)/scale);
   for(int i=0;i<current.size*current.size;i++){if(i%current.size<current.size-1)c.drawLine(x(i),y(i),x(i+1),y(i+1),p);if(i/current.size<current.size-1)c.drawLine(x(i),y(i),x(i+current.size),y(i+current.size),p);}
   for(int i=0;i<current.size*current.size;i++){p.setColor(i==drag?0xffe48b22:0xff6545bd);c.drawCircle(x(i),y(i),dp(4)/scale,p);}c.restore();
  }
  private void cancel(){if(drag>=0&&gesture!=null)current=gesture;drag=-1;gesture=null;invalidate();}
  @Override protected void onSizeChanged(int w,int h,int ow,int oh){super.onSizeChanged(w,h,ow,oh);cancel();}
  @Override public boolean onTouchEvent(MotionEvent e){
   if(closed||busy){cancel();return true;}float px=(e.getX()-ox)/scale,py=(e.getY()-oy)/scale;
   switch(e.getActionMasked()){
    case MotionEvent.ACTION_DOWN:
     cancel();double best=dp(22)/scale;for(int i=0;i<current.size*current.size;i++){double distance=Math.hypot(x(i)-px,y(i)-py);if(distance<best){best=distance;drag=i;}}
     if(drag>=0){gesture=current;startX=px;startY=py;invalidate();}return true;
    case MotionEvent.ACTION_MOVE:
     if(drag>=0)try{current=WarpControlEdit.move(gesture,drag,gesture.offsets[2*drag]+px-startX,gesture.offsets[2*drag+1]+py-startY);info.setText(String.format(Locale.US,"จุด %d · ΔX %.2f · ΔY %.2f · จำกัดความชันอัตโนมัติ",drag+1,current.offsets[2*drag],current.offsets[2*drag+1]));invalidate();}catch(Exception ex){cancel();}return true;
    case MotionEvent.ACTION_UP:drag=-1;gesture=null;invalidate();performClick();return true;
    case MotionEvent.ACTION_CANCEL:case MotionEvent.ACTION_POINTER_DOWN:cancel();return true;
    default:return true;
   }
  }
  @Override public boolean performClick(){super.performClick();return true;}
 }
 private void chooseWarp(){
  if(busy||deformers.length()==0){msg("สร้าง Deformer ก่อน");return;}String[] names=nodeNames();
  new AlertDialog.Builder(this).setTitle("เลือก Deformer สำหรับ Warp").setItems(Arrays.copyOfRange(names,1,names.length),(d,i)->editWarp(i)).setNegativeButton("ปิด",null).show();
 }
 private void editWarp(int index){
  final JSONObject node=deformers.optJSONObject(index);if(busy||node==null)return;final String id=node.optString("id");
  if(affectedLocked(id)){msg("ปลดล็อกชิ้นที่ได้รับผลจาก Deformer นี้ก่อน");return;}
  try{
   WarpCage old=node.has("warp")?MeshPack.readWarp(node.getJSONObject("warp")):new WarpCage(0,0,260,330,new double[18]);
   String[] sizes={"3×3","5×5","7×7","9×9"};int[] grids={3,5,7,9};
   new AlertDialog.Builder(this).setTitle("ความละเอียด Warp · ปัจจุบัน "+old.size+"×"+old.size).setItems(sizes,(dialog,pick)->{try{editWarpGrid(index,node,old.resample(grids[pick]));}catch(Exception ex){problem(ex);}}).setNegativeButton("ยกเลิก",null).show();
  }catch(Exception ex){problem(ex);}
 }
 private void editWarpGrid(int index,JSONObject node,WarpCage old){
  if(busy||deformers.optJSONObject(index)!=node||affectedLocked(node.optString("id")))return;String id=node.optString("id");
  try{
   LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(16),0,dp(16),0);
   form.addView(label("Warp · "+id+" · "+node.optString("param")+" · ค่า Offset ที่ Parameter +1 · ท่ากลางไม่เปลี่ยน"));
   EditText x=field(form,"กรอบ X",String.valueOf(old.x)),y=field(form,"กรอบ Y",String.valueOf(old.y)),w=field(form,"ความกว้าง ≥20",String.valueOf(old.w)),h=field(form,"ความสูง ≥20",String.valueOf(old.h));
   int count=old.size*old.size;form.addView(label(count+" จุด · เรียงซ้ายไปขวา บนลงล่าง · ±20 ต่อแกน · เปลี่ยน Grid โดยสุ่มค่าจากตาข่ายเดิม; ขนาดที่จุดไม่ตรงกันอาจเปลี่ยนรูปเล็กน้อย"));
   EditText[] dx=new EditText[count],dy=new EditText[count];
   for(int i=0;i<count;i++){form.addView(label("แถว "+(i/old.size+1)+" · คอลัมน์ "+(i%old.size+1)));LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
    dx[i]=new EditText(this);dy[i]=new EditText(this);for(EditText e:new EditText[]{dx[i],dy[i]}){e.setSingleLine(true);e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);row.addView(e,new LinearLayout.LayoutParams(0,-2,1));}
    dx[i].setHint("ΔX");dy[i].setHint("ΔY");dx[i].setText(String.valueOf(old.offsets[2*i]));dy[i].setText(String.valueOf(old.offsets[2*i+1]));form.addView(row);
   }
   form.addView(label("ดัดรูปตามค่า Parameter แบบเชิงเส้นและผสมจุดแบบ bilinear · ตรวจความชันเพื่อป้องกันการพับของสนาม Warp · ทดลองผลจริงผ่าน Pose Preview"));
   ScrollView scroll=new ScrollView(this);scroll.addView(form);
   AlertDialog d=new AlertDialog.Builder(this).setTitle("Warp Cage "+old.size+"×"+old.size).setView(scroll).setNegativeButton("ยกเลิก",null).setNeutralButton("เอา Warp ออก",null).setPositiveButton("บันทึก",null).create();
   d.setOnShowListener(v->{d.getButton(-1).setOnClickListener(b->{try{
    double[] offsets=new double[count*2];for(int i=0;i<count;i++){offsets[2*i]=num(dx[i],-20,20);offsets[2*i+1]=num(dy[i],-20,20);}
    WarpCage cage=new WarpCage(num(x,0,260),num(y,0,330),num(w,20,260),num(h,20,330),old.size,offsets);
    publishWarp(index,node,cage);d.dismiss();
   }catch(Exception e){problem(e);}});
   d.getButton(-3).setEnabled(node.has("warp"));d.getButton(-3).setOnClickListener(b->new AlertDialog.Builder(this).setTitle("เอา Warp ออก?").setMessage("คง Affine Deformer และการผูกเลเยอร์เดิม").setNegativeButton("ยกเลิก",null).setPositiveButton("เอาออก",(a,k)->{try{publishWarp(index,node,null);d.dismiss();}catch(Exception e){problem(e);}}).show());});d.show();
  }catch(Exception e){problem(e);}
 }
 private void publishWarp(int index,JSONObject old,WarpCage cage)throws Exception{
  if(busy||deformers.optJSONObject(index)!=old||affectedLocked(old.optString("id")))throw new IOException("Deformer เปลี่ยนหรือถูกล็อก");
  JSONArray candidate=new JSONArray(deformers.toString());JSONObject n=candidate.getJSONObject(index);if(cage==null)n.remove("warp");else n.put("warp",MeshPack.warpJson(cage));
  deformers=MeshPack.cleanDeformers(candidate,MeshPack.parameterNames(customParameters));meshVersion=Math.max(cage!=null&&cage.size!=3?14:7,meshVersion);stage.cancelDrag();changed();rebuild();
 }
 private void previewPose(){
  if(busy||closed)return;
  // Use the actual Studio WebGL renderer and final-model validator, not a second approximation.
  if(AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){msg("หยุด Studio และ Voice ก่อนทดลอง");return;}
  stage.cancelDrag();busy=true;status.setText("กำลังเตรียม Pose Preview");
  final ArrayList<JSONObject> snapshot=new ArrayList<>(layers);final int version=meshVersion;
  worker.execute(()->{String html=null,error=null;try{
   JSONArray list=new JSONArray();for(JSONObject l:snapshot)list.put(l);
   html=ModelLibrary.benchmarkHtml(this,withGraph(new JSONObject().put("version",version).put("layers",list),version).toString());
  }catch(OutOfMemoryError e){error="RAM ไม่พอ";}catch(Exception e){error="โมเดลต้องครบและผ่านการตรวจสอบก่อนทดลอง: "+e.getMessage();}
   final String page=html,err=error;runOnUiThread(()->{if(closed)return;busy=false;updateDraftStatus();if(err!=null){msg(err);return;}if(isFinishing()||!hasWindowFocus())return;openPoseDialog(page);});
  });
 }
 private void openPoseDialog(String html){
  if(closed||poseDialog!=null)return;
  try{
   LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(12),0,dp(12),0);
   TextView info=label("กำลังโหลด Renderer · ไม่มีการเปิดกล้อง/ไมค์");form.addView(info);
   android.webkit.WebView view=RendererHost.create(this);poseWeb=view;form.addView(view,new LinearLayout.LayoutParams(-1,dp(300)));
   String[] previewOptions=parameterOptions();Spinner paramChoice=spin(previewOptions);form.addView(paramChoice);paramChoice.setSelection(2);
   SeekBar value=new SeekBar(this);value.setMax(200);value.setProgress(100);form.addView(value);TextView number=label("0.00");form.addView(number);
   value.setEnabled(false);paramChoice.setEnabled(false);
   boolean[] ready={false};double[] values=new double[previewOptions.length];boolean[] manual=new boolean[customParameters.length()];
   Runnable send=()->{if(!ready[0]||poseWeb!=view)return;int index=paramChoice.getSelectedItemPosition();if(index<0)return;double v=(value.getProgress()-100)/100.0;
    if(index>=3&&index<=6||index>=11&&index<13)v=Math.max(0,v);values[index]=v;
    number.setText(String.format(Locale.US,"%s = %.2f",previewOptions[index],v));
    StringBuilder code=new StringBuilder("window.setPose(");for(int i=0;i<PARAMS.length;i++){if(i>0)code.append(',');code.append(values[i]*(i==0?30:i<3?25:1));}code.append(");window.sbrSetCustomPose&&window.sbrSetCustomPose([");for(int i=0;i<manual.length;i++){if(i>0)code.append(',');code.append(manual[i]?Double.toString(values[PARAMS.length+i]):"null");}view.evaluateJavascript(code.append("])").toString(),null);
   };
   value.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}public void onProgressChanged(SeekBar s,int v,boolean user){int i=paramChoice.getSelectedItemPosition()-PARAMS.length;if(user&&i>=0&&i<manual.length)manual[i]=true;send.run();}});
   paramChoice.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?> p,View v,int pos,long id){value.setProgress((int)Math.round(100+values[pos]*100));send.run();}});
   form.addView(btn("คืนทุก Parameter เป็นกลาง",()->{Arrays.fill(values,0);Arrays.fill(manual,false);value.setProgress(100);send.run();}));
   form.addView(btn("คืน Custom ที่เลือกให้ Tracking",()->{int i=paramChoice.getSelectedItemPosition()-PARAMS.length;if(i>=0&&i<manual.length){manual[i]=false;send.run();}}));
   AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Pose Preview · Renderer จริง").setView(form).setPositiveButton("ปิด",null).create();poseDialog=dialog;
   dialog.setOnDismissListener(d->{if(poseDialog==dialog)closePose();});
   view.setWebViewClient(new android.webkit.WebViewClient(){@Override public boolean onRenderProcessGone(android.webkit.WebView v,android.webkit.RenderProcessGoneDetail detail){closePose();msg("Renderer หยุดทำงาน");return true;}});
   dialog.show();RendererHost.load(view,"https://sbr.invalid/mesh-preview?fps=30&dpr=1&physics=1&frame=full",html);
   long start=android.os.SystemClock.elapsedRealtime();view.post(new Runnable(){public void run(){
    if(poseWeb!=view||closed)return;
    if(android.os.SystemClock.elapsedRealtime()-start>RendererGate.TIMEOUT_MS){info.setText("Renderer โหลดไม่ทัน · ปิดแล้วลองใหม่");return;}
    view.evaluateJavascript(RendererGate.READY_PROBE,raw->{if(poseWeb!=view||closed)return;int code=RendererGate.parse(raw);if(code>0){ready[0]=true;info.setText("เลือก Parameter และเลื่อนค่า · ทดสอบหลายค่าร่วมกันได้ · ไม่บันทึกการเปลี่ยน Rig");value.setEnabled(true);paramChoice.setEnabled(true);send.run();}else if(code==-2||code==-3)info.setText("Renderer โหลดไม่สำเร็จ / Context lost");else view.postDelayed(this,250);});
   }});
  }catch(Exception|OutOfMemoryError e){closePose();msg("เปิด Pose Preview ไม่ได้");}
 }
 private void closePose(){
  AlertDialog d=poseDialog;poseDialog=null;android.webkit.WebView w=poseWeb;poseWeb=null;
  if(d!=null&&d.isShowing())d.dismiss();RendererHost.release(w);
 }
 @Override protected void onResume(){super.onResume();resumed=true;scheduleRecovery();}
 @Override protected void onPause(){resumed=false;recoveryHandler.removeCallbacks(recoveryTask);if(stage!=null)stage.cancelDrag();closePose();super.onPause();}
 private void assignDeformer(){
  if(!editable(layer()))return;JSONObject target=layer();
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(16),0,dp(16),0);Spinner choice=spin(nodeNames());form.addView(choice);
  String current=target.optString("deformer");String[] names=nodeNames();for(int i=1;i<names.length;i++)if(names[i].equals(current))choice.setSelection(i);
  CheckBox group=new CheckBox(this);group.setText("ใช้กับทุกชิ้นในกลุ่ม "+groupOf(target)+" (ข้ามชิ้นที่ล็อก)");form.addView(group);
  new AlertDialog.Builder(this).setTitle("ผูก Deformer").setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้",(d,v)->{
   if(busy||target!=layer())return;try{int count=0;String id=choice.getSelectedItemPosition()==0?"":names[choice.getSelectedItemPosition()];
    for(JSONObject l:layers)if(!org(l).locked&&(l==target||(group.isChecked()&&groupOf(l).equals(groupOf(target))))){if(id.isEmpty())l.remove("deformer");else l.put("deformer",id);count++;}
    if(!id.isEmpty())meshVersion=Math.max(6,meshVersion);changed();rebuild();msg("ปรับ "+count+" ชิ้น");
   }catch(Exception e){problem(e);}
  }).show();
 }
 private void showGraph(){
  StringBuilder b=new StringBuilder();for(int i=0;i<deformers.length();i++){JSONObject n=deformers.optJSONObject(i);String id=n.optString("id"),par=n.optString("parent");int count=0;for(JSONObject l:layers)if(id.equals(l.optString("deformer")))count++;b.append(id).append(" ← ").append(par.isEmpty()?"Root":par).append(" · ").append(n.optString("param")).append(n.has("warp")?" · Warp "+n.optJSONObject("warp").optInt("size",3)+"×"+n.optJSONObject("warp").optInt("size",3):" · Affine").append(" · ").append(count).append(" ชิ้น\n");}
  new AlertDialog.Builder(this).setTitle("Deformer Hierarchy").setMessage(b.length()==0?"ยังไม่มี Deformer":b.toString()).setPositiveButton("ปิด",null).show();
 }
 private void deleteDeformer(){
  ArrayList<String> unused=new ArrayList<>();for(int i=0;i<deformers.length();i++){String id=deformers.optJSONObject(i).optString("id");boolean used=false;for(JSONObject l:layers)if(id.equals(l.optString("deformer")))used=true;for(int j=0;j<deformers.length();j++)if(id.equals(deformers.optJSONObject(j).optString("parent")))used=true;if(!used)unused.add(id);}
  if(unused.isEmpty()){msg("ไม่มี Deformer ที่ลบได้ · ยกเลิกการผูกและลบลูกก่อน");return;}
  new AlertDialog.Builder(this).setTitle("ลบ Deformer ที่ไม่ถูกใช้").setItems(unused.toArray(new String[0]),(d,i)->{for(int j=0;j<deformers.length();j++)if(unused.get(i).equals(deformers.optJSONObject(j).optString("id"))){deformers.remove(j);changed();rebuild();break;}}).setNegativeButton("ยกเลิก",null).show();
 }
 private void updateDraftStatus(){status.setText("V"+meshVersion+" · "+layers.size()+" / "+MeshLimits.layers(meshVersion)+" ชิ้น · "+(draftId==null?(dirty?"ยังไม่ได้บันทึก":"แก้ไขแบบสำเนา"):draftName+" v"+draftRevision+(draftDirty?(recoverySaved?" · มีไฟล์กู้คืน":" · มีการแก้ไขใหม่"):" · เก็บ Draft แล้ว")));}
 private void changed(){history.clear();changedKeyform();}
 private void changedKeyform(){dirty=true;draftDirty=true;recoverySaved=false;updateDraftStatus();stage.invalidate();scheduleRecovery();}
 private void toggleRecovery(){
  if(busy)return;recoveryEnabled=!recoveryEnabled;if(recoveryEnabled)scheduleRecovery();else recoveryHandler.removeCallbacks(recoveryTask);rebuild();
 }
 private void scheduleRecovery(){
  recoveryHandler.removeCallbacks(recoveryTask);
  if(resumed&&recoveryEnabled&&!closed&&draftId!=null&&draftRevision==draftBase&&draftDirty&&!recoverySaved&&!layers.isEmpty())recoveryHandler.postDelayed(recoveryTask,30000);
 }
 private void autoRecover(){
  if(closed||!resumed||!recoveryEnabled||!draftDirty||recoverySaved||draftId==null||draftRevision!=draftBase||layers.isEmpty())return;
  if(busy||!hasWindowFocus()||stage.dragLayer!=null||stage.lassoActive){recoveryHandler.postDelayed(recoveryTask,5000);return;}
  final String id=draftId,name=draftName,pr=parameter();final long base=draftBase;final int version=meshVersion,chosen=selected;final double endpointValue=at();
  final ArrayList<JSONObject> snapshot=new ArrayList<>(layers);final LinkedHashMap<String,LayerOrganization> orgSnapshot=new LinkedHashMap<>(organization);
  final JSONArray graph=deformers,custom=customParameters;
  busy=true;status.setText("กำลังบันทึกไฟล์กู้คืนอัตโนมัติ");
  worker.execute(()->{
   String error=null;
   try{
    JSONArray a=new JSONArray();for(JSONObject l:snapshot)a.put(l);
    JSONObject raw=new JSONObject().put("version",version).put("layers",a);if(version>=6)raw.put("deformers",graph);if(version>=8)raw.put("parameters",custom);
    String clean=MeshPack.validateDraft(raw.toString());
    String meta=new JSONObject().put("version",1).put("type","sbr-rig-draft").put("name",name).put("selected",chosen).put("param",pr).put("endpoint",endpointValue).put("organization",orgJson(orgSnapshot,snapshot)).toString();
    if(closed)throw new InterruptedIOException("Cancelled");
    drafts.saveRecovery(id,base,file->{RigDraftArchive.save(file,meta,clean);if(closed)throw new InterruptedIOException("Cancelled");});
   }catch(Exception|OutOfMemoryError e){error=e.getMessage()==null?"Autosave failed":e.getMessage();}
   final String err=error;runOnUiThread(()->{if(closed)return;busy=false;recoverySaved=err==null;updateDraftStatus();if(err!=null)msg("Autosave ไม่สำเร็จ · "+err+" · บันทึก Draft ด้วยตนเอง");});
  });
 }
 private void upgradeV3(){if(busy||meshVersion==14)return;new AlertDialog.Builder(this).setTitle("อัปเกรดสำเนาเป็น Mesh V14?").setMessage("รองรับ 320 เลเยอร์ · งบ Vertex และ Texture รวมเท่าเดิม · โมเดลต้นฉบับและ Draft เดิมไม่ถูกเขียนทับ").setNegativeButton("ยกเลิก",null).setPositiveButton("อัปเกรด",(d,v)->{meshVersion=14;changed();rebuild();}).show();}
 private IndexedMesh indexed(JSONObject l)throws Exception{
  JSONObject data=l.getJSONObject("mesh");IndexedMesh m=indexedCache.get(data);if(m==null){m=MeshPack.readIndexed(data);indexedCache.put(data,m);}return m;
 }
 private int vertexCount(JSONObject l)throws Exception{return l.has("mesh")?indexed(l).uv.length/2:(l.getInt("grid")+1)*(l.getInt("grid")+1);}
 private void convertSelected(){if(!editable(layer()))return;
  JSONObject l=layer();if(busy||l==null)return;if(l.has("mesh")){msg("ชิ้นนี้เป็น Indexed อยู่แล้ว");return;}
  new AlertDialog.Builder(this).setTitle("แปลง Grid เป็น Indexed?").setMessage("รักษาพิกัด UV, ลำดับ Vertex, สามเหลี่ยม และ Keyform ทุกช่องเดิม · ไม่ตัดภาพ · เก็บเวอร์ชันปัจจุบัน (อย่างต่ำ V4)").setNegativeButton("ยกเลิก",null).setPositiveButton("แปลง",(d,v)->{
   if(busy||l!=layer())return;
   try{RigKeyforms.indexed(l);IndexedMesh m=MeshPack.readIndexed(l.getJSONObject("mesh"));meshVersion=Math.max(4,meshVersion);history.clear();changed();rebuild();msg("แปลงแล้ว · "+m.uv.length/2+" Vertex · "+m.triangles.length/3+" triangles");}catch(Exception e){problem(e);}
  }).show();
 }
 private void refineDialog(){if(!editable(layer()))return;
  final JSONObject l=layer();if(busy||l==null)return;
  try{
   // Grid conversion uses the exact renderer topology and preserves old indices.
   IndexedMesh m=l.has("mesh")?indexed(l):IndexedMesh.regular(l.getInt("grid"));
   if(m.uv.length/2>=IndexedMesh.MAX_VERTICES||m.triangles.length/3+2>IndexedMesh.MAX_TRIANGLES){msg("ชิ้นนี้ถึงงบ Vertex หรือ Triangle แล้ว");return;}
   final int index=selected;final Bitmap image=textures.get(index);
   LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(12),0,dp(12),0);
   TextView hint=label("แตะในสามเหลี่ยมที่ต้องการเพิ่มความละเอียด · ภาพท่ากลาง");form.addView(hint);
   RefinePreview preview=new RefinePreview(image,m,hint);form.addView(preview,new LinearLayout.LayoutParams(-1,dp(270)));
   TextView note=label("เพิ่ม 1 Vertex / 2 triangles สุทธิ · คงจุดเดิมและคำนวณ Keyform ทุกค่าให้จุดใหม่ · การดัดรูปอัตโนมัติแบบไม่เชิงเส้นอาจเปลี่ยนเล็กน้อย · บันทึก Draft ก่อนแก้หากต้องการย้อน topology");form.addView(note);
   ScrollView scroll=new ScrollView(this);scroll.addView(form);
   AlertDialog d=new AlertDialog.Builder(this).setTitle("เพิ่ม Vertex เฉพาะจุด").setView(scroll).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้การแบ่ง",null).create();
   d.setOnShowListener(v->{Button apply=d.getButton(-1);apply.setEnabled(false);preview.apply=apply;apply.setOnClickListener(b->{
    if(busy||l!=layer()||index!=selected||preview.face<0)return;
    try{MeshRefinement change=MeshRefinement.split(m,preview.face);d.dismiss();runRefine(l,index,change);}catch(Exception e){problem(e);}
   });});d.show();
  }catch(Exception e){problem(e);}
 }
 private void runRefine(JSONObject original,int index,MeshRefinement change){
  if(busy||index!=selected||layer()!=original)return;
  stage.cancelDrag();busy=true;status.setText("กำลังตรวจ Mesh และ Keyform");final int targetVersion=Math.max(4,meshVersion);
  final ArrayList<JSONObject> snapshot=new ArrayList<>(layers);
  DiagnosticLog log=DiagnosticLog.get(this);long ticket=log.ticket(),started=android.os.SystemClock.elapsedRealtime();
  worker.execute(()->{JSONObject clean=null;String error=null;DiagnosticLog.Outcome outcome=DiagnosticLog.Outcome.OK;
   try{
    JSONObject candidate=new JSONObject(original.toString());
    RigKeyforms.refine(candidate,change);
    if(closed)throw new InterruptedIOException("ยกเลิก");
    // Check full draft budget and schema before publishing even a single-layer change.
    JSONArray list=new JSONArray();for(int i=0;i<snapshot.size();i++)list.put(i==index?candidate:snapshot.get(i));
    JSONObject draft=withGraph(new JSONObject().put("version",targetVersion).put("layers",list),targetVersion);
    clean=new JSONObject(MeshPack.validateDraft(draft.toString())).getJSONArray("layers").getJSONObject(index);
    if(closed)throw new InterruptedIOException("ยกเลิก");
   }catch(InterruptedIOException e){outcome=DiagnosticLog.Outcome.CANCELLED;error="ยกเลิก";}catch(OutOfMemoryError e){outcome=DiagnosticLog.Outcome.OOM;error="RAM ไม่พอ · งานเดิมยังอยู่";}catch(Exception e){outcome=DiagnosticLog.Outcome.ERROR;error=e.getMessage()==null?"แบ่งสามเหลี่ยมไม่สำเร็จ":e.getMessage();}
   log.job(ticket,DiagnosticLog.Event.MESH_REFINE,outcome,started,0,0);
   final JSONObject result=clean;final String err=error;
   runOnUiThread(()->{if(closed)return;busy=false;
    if(err!=null||result==null){rebuild();msg(err==null?"แบ่งสามเหลี่ยมไม่สำเร็จ":err);return;}
    if(index>=layers.size()||layers.get(index)!=original){rebuild();msg("ชิ้นส่วนเปลี่ยน · ไม่ใช้ผล");return;}
    layers.set(index,result);selected=index;meshVersion=Math.max(4,meshVersion);history.clear();changed();rebuild();
    msg("Vertex "+change.oldVertices+" → "+change.mesh.uv.length/2+" · เก็บ Keyform เดิมและเพิ่มค่าให้จุดใหม่แล้ว");
   });
  });
 }
 private final class RefinePreview extends View{
  final Bitmap image;final IndexedMesh mesh;final TextView hint;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  int face=-1;Button apply;float x,y,w,h;
  RefinePreview(Bitmap image,IndexedMesh mesh,TextView hint){super(MeshEditorActivity.this);this.image=image;this.mesh=mesh;this.hint=hint;setContentDescription("เลือกสามเหลี่ยมบนภาพเพื่อเพิ่ม Vertex");}
  @Override protected void onDraw(Canvas c){
   super.onDraw(c);if(image.isRecycled())return;
   float s=Math.min((getWidth()-dp(16))/(float)image.getWidth(),(getHeight()-dp(16))/(float)image.getHeight());if(s<=0)return;
   w=image.getWidth()*s;h=image.getHeight()*s;x=(getWidth()-w)/2;y=(getHeight()-h)/2;
   c.drawColor(0xffe7e4ec);p.setColor(Color.WHITE);c.drawRect(x,y,x+w,y+h,p);c.drawBitmap(image,null,new RectF(x,y,x+w,y+h),p);
   if(face>=0){
    int j=face*3;Path triangle=new Path();float cx=0,cy=0;
    for(int k=0;k<3;k++){int v=2*mesh.triangles[j+k];float px=x+mesh.uv[v]*w,py=y+mesh.uv[v+1]*h;cx+=px/3;cy+=py/3;if(k==0)triangle.moveTo(px,py);else triangle.lineTo(px,py);}
    triangle.close();p.setColor(0x667345c5);c.drawPath(triangle,p);p.setColor(0xffad5700);p.setStrokeWidth(dp(2));
    for(int k=0;k<3;k++){int v=2*mesh.triangles[j+k];c.drawLine(cx,cy,x+mesh.uv[v]*w,y+mesh.uv[v+1]*h,p);}c.drawCircle(cx,cy,dp(4),p);
   }
   p.setColor(0xff7345c5);p.setStrokeWidth(dp(1));
   for(int i=0;i<mesh.triangles.length;i+=3)for(int j=0;j<3;j++){int a=2*mesh.triangles[i+j],b=2*mesh.triangles[i+(j+1)%3];c.drawLine(x+mesh.uv[a]*w,y+mesh.uv[a+1]*h,x+mesh.uv[b]*w,y+mesh.uv[b+1]*h,p);}
  }
  @Override public boolean onTouchEvent(MotionEvent e){
   if(e.getActionMasked()==MotionEvent.ACTION_UP&&w>0&&h>0){
    face=MeshRefinement.pick(mesh,(e.getX()-x)/w,(e.getY()-y)/h);
    boolean valid=false;if(face>=0)try{MeshRefinement.split(mesh,face);valid=true;}catch(IOException ignored){}
    if(apply!=null)apply.setEnabled(valid);
    hint.setText(valid?"สามเหลี่ยม "+(face+1)+" · Vertex "+mesh.uv.length/2+" → "+(mesh.uv.length/2+1):"เลือกสามเหลี่ยมที่แบ่งได้ · จุดนอก Mesh หรือสามเหลี่ยมเล็กเกินไป");invalidate();performClick();
   }return true;
  }
  @Override public boolean performClick(){super.performClick();return true;}
 }
 private boolean contourAllowed(JSONObject l){
  if(l==null||l.has("deformer")||l.has("mesh")||l.has("mask")||l.has("physics")||!Arrays.asList("body","neck","accessory").contains(l.optString("kind")))return false;
  if(l.has("pairKeyform"))return false;JSONArray keys=l.optJSONArray("keyforms");if(keys!=null&&keys.length()>0)return false;
  for(JSONObject a:layers)if(l.optString("id").equals(a.optString("mask")))return false;
  return true;
 }
 private boolean adaptiveAllowed(JSONObject l){return HubCreatorAssist.adaptiveAllowed(l,layers);}
 private void adaptiveDialog(){
  JSONObject l=layer();if(busy||!editable(l))return;
  if(!adaptiveAllowed(l)){msg("เริ่มจาก Grid ของ body / neck / accessory ที่ยังไม่มี Rig, Mask หรือ Physics");return;}
  int old=vertexCountUnchecked(l);
  new AlertDialog.Builder(this).setTitle("Adaptive Auto Mesh").setMessage("ตรวจ Alpha พร้อมขอบเผื่อ 1 พิกเซล · ใช้ Grid สูงสุด 12 แล้วตัดช่องว่างออก · ไม่เกิน "+old+" Vertex เดิม · ไม่แก้ภาพหรือ Keyform เดิม\\nใช้กับชิ้นส่วนที่ยังไม่ Rig เท่านั้น").setNegativeButton("ยกเลิก",null).setPositiveButton("สร้าง",(d,v)->runAdaptive(l,old)).show();
 }
 private void runAdaptive(JSONObject l,int cap){
  if(busy||l!=layer()||!editable(l)||!adaptiveAllowed(l))return;
  stage.cancelDrag();final Bitmap image=textures.get(selected);busy=true;status.setText("กำลังตรวจ Alpha และงบ Vertex");
  worker.execute(()->{
   AdaptiveAlphaMesh.Result result=null;String error=null;
   try{int w=image.getWidth(),h=image.getHeight();result=AdaptiveAlphaMesh.build(w,h,cap,12,(y,row)->image.getPixels(row,0,w,0,y,w,1),()->closed);}
   catch(OutOfMemoryError e){error="RAM ไม่พอ · เก็บตาข่ายเดิม";}
   catch(Exception e){error=e.getMessage()==null?"สร้าง Mesh ไม่สำเร็จ":e.getMessage();}
   final AdaptiveAlphaMesh.Result r=result;final String err=error;
   runOnUiThread(()->{
    if(closed||isFinishing())return;busy=false;updateDraftStatus();
    if(err!=null){msg(err);return;}if(l!=layer()||!editable(l)||!adaptiveAllowed(l))return;
    int oldGrid=l.optInt("grid",4);
    if(r.grid==oldGrid&&r.occupied==oldGrid*oldGrid){msg("ตาข่ายเดิมเหมาะสมอยู่แล้ว");return;}
    ContourPreview preview=new ContourPreview(image,r.mesh);
    new AlertDialog.Builder(this).setTitle("ตรวจ Adaptive Mesh ก่อนใช้").setMessage("Vertex "+cap+" → "+r.mesh.uv.length/2+" · Triangle "+(2*oldGrid*oldGrid)+" → "+r.mesh.triangles.length/3+"\\nGrid "+r.grid+" · เก็บ "+r.occupied+" / "+(r.grid*r.grid)+" ช่อง\\nตรวจพื้นที่โปร่งใสและขอบเผื่อแล้ว · ตรวจภาพท่ากลางก่อนใช้").setView(preview).setNegativeButton("เก็บเดิม",null).setPositiveButton("ใช้ Mesh",(d,v)->{
     if(busy||l!=layer()||!editable(l)||!adaptiveAllowed(l))return;
     try{JSONObject candidate=new JSONObject(l.toString());candidate.remove("grid");candidate.put("mesh",MeshPack.indexedJson(r.mesh));commitPrecision(l,candidate,Math.max(4,meshVersion));}catch(Exception e){problem(e);}
    }).show();
   });
  });
 }
 private void contourDialog(){if(!editable(layer()))return;
  JSONObject l=layer();if(busy||l==null)return;
  if(!contourAllowed(l)){msg("ใช้กับ Grid ของ body / neck / accessory ที่ยังไม่มี Keyform, Mask หรือ Physics เท่านั้น");return;}
  int old=(l.optInt("grid",4)+1)*(l.optInt("grid",4)+1);
  int cap=Math.min(24,old);
  new AlertDialog.Builder(this).setTitle("สร้าง Contour Auto Mesh").setMessage("สร้างขอบนอกนูนจาก Alpha ทุกพิกเซล รวมขอบเผื่อการกรองภาพ · ไม่ตัดภาพจริง · ไม่เกิน "+cap+" Vertex · ตรวจผลก่อนใช้ · รูและขอบเว้ายังคงโปร่งใสตาม Texture").setNegativeButton("ยกเลิก",null).setPositiveButton("สร้าง",(d,v)->runContour(l,cap)).show();
 }
 private void runContour(JSONObject l,int cap){
  if(busy||l!=layer()||!contourAllowed(l))return;stage.cancelDrag();
  final Bitmap image=textures.get(selected);final int old=vertexCountUnchecked(l);busy=true;status.setText("กำลังตรวจขอบ Alpha ทีละแถว");
  DiagnosticLog log=DiagnosticLog.get(this);long ticket=log.ticket(),started=android.os.SystemClock.elapsedRealtime();
  worker.execute(()->{IndexedMesh result=null;String error=null;DiagnosticLog.Outcome outcome=DiagnosticLog.Outcome.OK;
   try{int w=image.getWidth(),h=image.getHeight();result=ContourMesh.build(w,h,cap,(y,row)->image.getPixels(row,0,w,0,y,w,1),()->closed);}
   catch(InterruptedIOException e){outcome=DiagnosticLog.Outcome.CANCELLED;error="ยกเลิก";}catch(OutOfMemoryError e){outcome=DiagnosticLog.Outcome.OOM;error="RAM ไม่พอ";}catch(Exception e){outcome=DiagnosticLog.Outcome.ERROR;error="สร้าง Contour ไม่สำเร็จ · ภาพอาจโปร่งใสทั้งหมด";}
   log.job(ticket,DiagnosticLog.Event.CONTOUR_MESH,outcome,started,image.getWidth(),image.getHeight());
   final IndexedMesh m=result;final String err=error;
   runOnUiThread(()->{if(closed)return;busy=false;updateDraftStatus();if(err!=null){msg(err);return;}if(l!=layer()||!contourAllowed(l))return;
    if(m.uv.length/2>=old&&m.triangles.length/3>=2*l.optInt("grid",4)*l.optInt("grid",4)){msg("Contour ไม่ลดจำนวนจุดหรือสามเหลี่ยม · เก็บ Grid เดิม");return;}
    ContourPreview preview=new ContourPreview(image,m);
    new AlertDialog.Builder(this).setTitle("ตรวจ Contour ก่อนใช้").setMessage("Vertex "+old+" → "+m.uv.length/2+" · "+m.triangles.length/3+" triangles\nตรวจพื้นที่ Alpha พร้อมขอบเผื่อแล้ว · ยังไม่แก้ไฟล์ต้นฉบับ").setView(preview).setNegativeButton("เก็บ Grid เดิม",null).setPositiveButton("ใช้ Contour",(d,v)->{
     if(busy||l!=layer()||!contourAllowed(l))return;
     try{int total=0;for(JSONObject a:layers)total=MeshLimits.addVertexCount(Math.max(4,meshVersion),total,a==l?m.uv.length/2:vertexCount(a));l.put("mesh",MeshPack.indexedJson(m));l.remove("grid");meshVersion=Math.max(4,meshVersion);history.clear();changed();rebuild();}catch(Exception e){problem(e);}
    }).show();
   });
  });
 }
 private int vertexCountUnchecked(JSONObject l){int g=l.optInt("grid",4);return (g+1)*(g+1);}
 private final class ContourPreview extends View{
  final Bitmap image;final IndexedMesh mesh;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  ContourPreview(Bitmap image,IndexedMesh mesh){super(MeshEditorActivity.this);this.image=image;this.mesh=mesh;setMinimumHeight(dp(240));setContentDescription("ภาพต้นฉบับและสามเหลี่ยม Contour");}
  @Override protected void onDraw(Canvas c){super.onDraw(c);if(image.isRecycled())return;
   float s=Math.min((getWidth()-dp(20))/(float)image.getWidth(),(getHeight()-dp(20))/(float)image.getHeight());if(s<=0)return;
   float w=image.getWidth()*s,h=image.getHeight()*s,x=(getWidth()-w)/2,y=(getHeight()-h)/2;
   c.drawColor(0xffe7e4ec);p.setColor(Color.WHITE);c.drawRect(x,y,x+w,y+h,p);c.drawBitmap(image,null,new RectF(x,y,x+w,y+h),p);p.setColor(0xff7345c5);p.setStrokeWidth(dp(1));
   for(int i=0;i<mesh.triangles.length;i+=3)for(int j=0;j<3;j++){int a=mesh.triangles[i+j]*2,b=mesh.triangles[i+(j+1)%3]*2;c.drawLine(x+mesh.uv[a]*w,y+mesh.uv[a+1]*h,x+mesh.uv[b]*w,y+mesh.uv[b+1]*h,p);}
   for(int i=0;i<mesh.uv.length;i+=2)c.drawCircle(x+mesh.uv[i]*w,y+mesh.uv[i+1]*h,dp(2),p);
  }
 }
 private String batchKind,batchGroup;
 private void pickBatch(){
  if(busy||layers.size()>=MeshLimits.layers(meshVersion)){msg("จำนวนเลเยอร์เต็ม");return;}
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(16),0,dp(16),0);form.addView(label("เลือกประเภทสำหรับภาพชุดนี้ · ตำแหน่งเริ่มต้นกลางเวที ต้องจัดเอง ไม่ใช่ aligned ZIP"));
  Spinner kinds=spin(KINDS);kinds.setSelection(KINDS.length-1);form.addView(kinds);EditText group=field(form,"กลุ่ม (ไม่บังคับ)","");group.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
  new AlertDialog.Builder(this).setTitle("นำเข้า PNG หลายภาพ").setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("เลือกไฟล์",(d,v)->{
   batchKind=KINDS[kinds.getSelectedItemPosition()];batchGroup=LayerOrganization.safeLabel(group.getText().toString());
   startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/png").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true),73);
  }).show();
 }
 private String displayName(Uri uri){
  try(android.database.Cursor c=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
   if(c!=null&&c.moveToFirst()){String n=c.getString(0);if(n!=null&&n.toLowerCase(Locale.ROOT).endsWith(".png"))n=n.substring(0,n.length()-4);return LayerOrganization.safeLabel(n);}
  }catch(Exception ignored){}return "";
 }
 private void importBatch(Intent data){
  if(busy||closed||batchKind==null)return;LinkedHashSet<Uri> unique=new LinkedHashSet<>();
  ClipData clip=data.getClipData();if(clip!=null){if(clip.getItemCount()>LayerOrganization.MAX_BATCH){msg("เลือกไม่เกิน 16 ภาพต่อครั้ง");return;}for(int i=0;i<clip.getItemCount();i++){Uri u=clip.getItemAt(i).getUri();if(u!=null)unique.add(u);}}else if(data.getData()!=null)unique.add(data.getData());
  try{LayerOrganization.batchCount(layers.size(),unique.size(),MeshLimits.layers(meshVersion));}catch(Exception e){problem(e);return;}
  final ArrayList<Uri> uris=new ArrayList<>(unique);final ArrayList<JSONObject> src=new ArrayList<>(layers);final int version=meshVersion;
  final String kind=batchKind,group=batchGroup;final int firstSequence=sequence;stage.cancelDrag();busy=true;status.setText("กำลังตรวจ PNG "+uris.size()+" ภาพ");
  DiagnosticLog log=DiagnosticLog.get(this);long ticket=log.ticket(),started=android.os.SystemClock.elapsedRealtime();
  worker.execute(()->{ArrayList<JSONObject> added=new ArrayList<>();ArrayList<Bitmap> images=new ArrayList<>();LinkedHashMap<String,LayerOrganization> labels=new LinkedHashMap<>();String error=null;int seq=firstSequence;DiagnosticLog.Outcome outcome=DiagnosticLog.Outcome.OK;
   try{
    PngLayer.Budget budget=new PngLayer.Budget(MeshLimits.layers(version));HashSet<String> ids=new HashSet<>();JSONArray all=new JSONArray();
    for(JSONObject l:src){budget.accept(l.getString("png"));ids.add(l.getString("id"));all.put(l);}
    for(Uri uri:uris){
     if(closed)throw new InterruptedIOException("ยกเลิก");
     String png=budget.accept(PngLayer.PREFIX+java.util.Base64.getEncoder().encodeToString(read(getContentResolver().openInputStream(uri))));
     Bitmap b=bitmap(png);images.add(b);String id;do{id="layer"+seq++;}while(!ids.add(id));
     double[] r=LayerOrganization.placement(b.getWidth(),b.getHeight());
     JSONObject l=new JSONObject().put("id",id).put("kind",kind).put("grid",4).put("x",r[0]).put("y",r[1]).put("w",r[2]).put("h",r[3]).put("png",png);
     labels.put(id,new LayerOrganization(displayName(uri),group,false,false));added.add(l);all.put(l);
    }
    MeshPack.validateDraft(withGraph(new JSONObject().put("version",version).put("layers",all),version).toString());
    if(closed)throw new InterruptedIOException("ยกเลิก");
   }catch(InterruptedIOException e){outcome=DiagnosticLog.Outcome.CANCELLED;error="ยกเลิก";}catch(OutOfMemoryError e){outcome=DiagnosticLog.Outcome.OOM;error="RAM ไม่พอ · ยังไม่เพิ่มภาพชุดนี้";}catch(Exception e){outcome=DiagnosticLog.Outcome.ERROR;error=e.getMessage()==null?"ตรวจชุดภาพไม่ผ่าน":e.getMessage();}
   log.job(ticket,DiagnosticLog.Event.BATCH_LAYER_IMPORT,outcome,started,0,0);
   final String err=error;final int next=seq;
   runOnUiThread(()->{if(closed||err!=null){for(Bitmap b:images)b.recycle();if(!closed){busy=false;rebuild();msg(err);}return;}
    layers.addAll(added);textures.addAll(images);organization.putAll(labels);sequence=next;selected=layers.size()-1;history.clear();busy=false;changed();rebuild();msg("นำเข้า "+added.size()+" ภาพแล้ว · จัดตำแหน่งและบันทึก Draft");
   });
  });
 }
 private void pickKind(){if(layers.size()>=MeshLimits.layers(meshVersion)){msg("สูงสุด "+MeshLimits.layers(meshVersion)+" ชิ้น");return;}new AlertDialog.Builder(this).setTitle("ประเภทชิ้นส่วน").setItems(KINDS,(d,n)->{importKind=KINDS[n];startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/png"),70);}).show();}
 private void alignedHelp(){new AlertDialog.Builder(this).setTitle("ZIP เลเยอร์พร้อมจัด Rig พื้นฐาน").setMessage("PNG โปร่งใสทุกไฟล์ต้องมีขนาดผืนภาพเท่ากัน (สูงสุด 2048×2048) และอยู่ตำแหน่งเดิมบนผืนภาพ ไม่ต้องตัดขอบเอง\n\nจำเป็น: body.png, face.png, eyeL.png, eyeR.png, mouth.png\n\nเสริม: hairBack.png, neck.png, irisL.png, irisR.png, browL.png, browR.png, hairFront.png, accessory.png\n\nไฟล์อยู่ระดับบนสุดของ ZIP ไม่ใส่โฟลเดอร์ ขนาด PNG ไม่เกิน 2 MB ต่อไฟล์ รวมก่อนตัดขอบไม่เกิน 12 MB · แพ็กสุดท้ายต้องผ่านงบ PNG เดิม\n\nPSD: RGB 8-bit, สูงสุด 24 MiB และ 2048×2048, Normal raster เท่านั้น, RAW/RLE, ชื่อเลเยอร์เหมือนชื่อ PNG แต่ไม่มี .png · ไม่รองรับกลุ่ม เอฟเฟกต์ clipping หรือ layer mask ที่ยังไม่ได้ Apply\n\nภาพปากควรเป็นท่าเปิด ตาควรเปิด แยกผมและใบหน้าที่ไม่ซ้อนรายละเอียดซ้ำ ระบบใช้การขยับตามชนิดเลเยอร์ ไม่ได้สร้างส่วนที่ถูกบังให้เอง").setPositiveButton("ตกลง",null).show();}
 private void pickAligned(){if(!layers.isEmpty())return;startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip"),71);}
 private void pickPsd(){if(!layers.isEmpty())return;startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),72);}
 private void pickAdvancedAligned(){if(busy||!layers.isEmpty())return;new AlertDialog.Builder(this).setTitle("Advanced ZIP · หลายชิ้นส่วน").setMessage("PNG ผืนภาพเท่ากัน ระดับบนสุดของ ZIP\\nชื่อชนิดเดิม หรือ kind__ชื่อชิ้น เช่น hairFront__bangs.png\\nสูงสุด 320 ชิ้น ภายในงบเดิม · ขาดชิ้นส่วนได้ใน Draft\\nตา/ม่านตาหลายชิ้นใช้ suffix ตรงกัน · ไม่รองรับ PSD กลุ่มในโหมดนี้").setNegativeButton("ยกเลิก",null).setPositiveButton("เลือก ZIP",(d,v)->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip"),74)).show();}
 private void importAdvancedAligned(Uri uri){
  if(busy||!layers.isEmpty())return;busy=true;status.setText("กำลังตรวจ Advanced ZIP และงบ Texture");
  worker.execute(()->{
   ArrayList<JSONObject> a=new ArrayList<>();ArrayList<Bitmap> b=new ArrayList<>();String report=null,error=null;
   try{report=AdvancedAlignedImport.prepare(getContentResolver().openInputStream(uri),a,b);}
   catch(Exception e){error=e.getMessage()==null?"ตรวจ ZIP ไม่สำเร็จ":e.getMessage();}
   catch(OutOfMemoryError e){error="หน่วยความจำไม่พอ · ลดขนาดภาพแล้วลองใหม่";}
   final String result=report,err=error;
   runOnUiThread(()->{
    if(closed||isFinishing()||err!=null){for(Bitmap image:b)if(!image.isRecycled())image.recycle();busy=false;if(!closed&&!isFinishing()){rebuild();msg(err);}return;}
    final boolean[] adopted={false};
    AlertDialog review=new AlertDialog.Builder(this).setTitle("ตรวจชุดเลเยอร์ก่อนนำเข้า").setMessage(result)
      .setNegativeButton("ยกเลิก",null).setPositiveButton("นำเข้า Draft",(d,v)->{
       if(closed||isFinishing()||!layers.isEmpty())return;
       Map<String,LayerOrganization> labels=new LinkedHashMap<>();
       try{for(JSONObject l:a){String id=l.getString("id"),kind=l.getString("kind");labels.put(id,new LayerOrganization(id,kind,false,false));}}
       catch(Exception e){msg("จัดชื่อเลเยอร์ไม่สำเร็จ");return;}
       layers.addAll(a);textures.addAll(b);organization.putAll(labels);adopted[0]=true;meshVersion=AdvancedAlignedSource.VERSION;sequence=layers.size()+1;selected=0;history.clear();dirty=true;draftDirty=true;
      }).create();
    review.setOnDismissListener(d->{if(!adopted[0])for(Bitmap image:b)if(!image.isRecycled())image.recycle();busy=false;if(!closed&&!isFinishing())rebuild();});
    review.show();
   });
  });
 }
 private void importAligned(Uri uri,boolean psd){importAligned(uri,psd,null);}
 private void importAligned(Uri uri,boolean psd,File consumed){if(busy||!layers.isEmpty())return;busy=true;status.setText("กำลังจัดเลเยอร์และตาข่าย");worker.execute(()->{ArrayList<JSONObject> a=new ArrayList<>();ArrayList<Bitmap> b=new ArrayList<>();String error=null;try{if(psd)PsdRigImport.prepare(getContentResolver().openInputStream(uri),a,b);else AlignedRigImport.prepare(consumed==null?getContentResolver().openInputStream(uri):new FileInputStream(consumed),a,b);}catch(Exception e){error=e.getMessage()==null?"จัดเลเยอร์ไม่สำเร็จ":e.getMessage();}catch(OutOfMemoryError e){error="หน่วยความจำไม่พอ · ลดขนาดภาพแล้วลองใหม่";}final String err=error;if(consumed!=null)consumed.delete();runOnUiThread(()->{busy=false;if(closed||err!=null){for(Bitmap image:b)image.recycle();if(!closed){rebuild();msg(err);}return;}layers.addAll(a);textures.addAll(b);sequence=layers.size()+1;selected=0;history.clear();dirty=true;draftDirty=true;rebuild();msg("จัดตาข่ายแล้ว · ตรวจตำแหน่งและบันทึกเป็นโมเดลใหม่");});});}
 @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(req==75){if(res==RESULT_OK&&data!=null&&data.getData()!=null)writeTexturePack(data.getData());return;}if(req==77){if(res==RESULT_OK&&data!=null&&data.getData()!=null)inspectLargeTextureUri(data.getData());return;}if(req==78){if(res==RESULT_OK&&data!=null&&data.getData()!=null)writeTexturePack(data.getData(),true);return;}if(req==76){if(res==RESULT_OK&&data!=null&&data.getData()!=null)readTexturePack(data.getData());return;}if(req==74){if(res==RESULT_OK&&data!=null&&data.getData()!=null)importAdvancedAligned(data.getData());return;}if(req==73){if(res==RESULT_OK&&data!=null)importBatch(data);return;}if(req==71||req==72){if(res==RESULT_OK&&data!=null&&data.getData()!=null)importAligned(data.getData(),req==72);return;}if(req!=70||res!=RESULT_OK||data==null||data.getData()==null||importKind==null)return;
  final Uri uri=data.getData();final String kind=importKind;final ArrayList<String> existing=new ArrayList<>();for(JSONObject l:layers)existing.add(l.optString("png"));final int importVersion=meshVersion;busy=true;
  worker.execute(()->{Bitmap b=null;String png=null,error=null;try{PngLayer.Budget budget=new PngLayer.Budget(MeshLimits.layers(importVersion));for(String old:existing)budget.accept(old);png=budget.accept(PngLayer.PREFIX+java.util.Base64.getEncoder().encodeToString(read(getContentResolver().openInputStream(uri))));b=bitmap(png);}catch(OutOfMemoryError e){error="RAM ไม่พอ";}catch(Exception e){error=e.getMessage()==null?"นำเข้าภาพไม่ได้":e.getMessage();}
   final Bitmap image=b;final String encoded=png,err=error;runOnUiThread(()->{busy=false;if(closed){if(image!=null)image.recycle();return;}if(err!=null){if(image!=null)image.recycle();msg(err);return;}try{
    if(meshVersion>=3){int total=0;for(JSONObject a:layers)total=MeshLimits.addVertexCount(meshVersion,total,vertexCount(a));MeshLimits.addVertices(meshVersion,total,4);}
    JSONObject l=new JSONObject();String id;do{id="layer"+sequence++;}while(indexOf(id)>=0);l.put("id",id);l.put("kind",kind);l.put("grid",4);double[] r=LayerOrganization.placement(image.getWidth(),image.getHeight());
    l.put("x",r[0]);l.put("y",r[1]);l.put("w",r[2]);l.put("h",r[3]);l.put("png",encoded);layers.add(l);textures.add(image);selected=layers.size()-1;history.clear();changed();rebuild();
   }catch(Exception e){image.recycle();problem(e);}});});
 }
 private int indexOf(String id){for(int i=0;i<layers.size();i++)if(id.equals(layers.get(i).optString("id")))return i;return -1;}
 private boolean orderValid(){Set<String> prev=new HashSet<>();for(JSONObject l:layers){if(l.has("mask")&&!prev.contains(l.optString("mask")))return false;prev.add(l.optString("id"));}return true;}
 private void moveLayer(int d){moveLayerTo(selected,selected+d);}
 private void moveLayerTo(int from,int dest){
  if(busy||closed||from<0||dest<0||from>=layers.size()||dest>=layers.size()||from==dest)return;
  for(int i=Math.min(from,dest);i<=Math.max(from,dest);i++)if(!editable(layers.get(i)))return;
  JSONObject item=layers.remove(from);layers.add(dest,item);
  if(!orderValid()){layers.remove(dest);layers.add(from,item);msg("Mask ต้องอยู่ด้านหลังชิ้นที่ถูกตัด");return;}
  Bitmap image=textures.remove(from);textures.add(dest,image);selected=dest;history.clear();stage.cancelDrag();changed();rebuild();
 }
 private void removeLayer(){if(!editable(layer()))return;JSONObject l=layer();if(l==null)return;for(JSONObject a:layers)if(l.optString("id").equals(a.optString("mask"))){msg("ยกเลิก Mask ที่อ้างชิ้นนี้ก่อน");return;}new AlertDialog.Builder(this).setMessage("ลบชิ้นส่วนที่เลือกออกจากสำเนา?").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(d,b)->{organization.remove(l.optString("id"));layers.remove(selected);textures.remove(selected).recycle();selected=Math.min(selected,layers.size()-1);history.clear();changed();rebuild();}).show();}
 private EditText field(LinearLayout box,String name,String value){box.addView(label(name));EditText e=new EditText(this);e.setSingleLine(true);e.setText(value);box.addView(e);return e;}
 private double num(EditText e,double lo,double hi)throws Exception{double v=Double.parseDouble(e.getText().toString().trim());if(!Double.isFinite(v)||v<lo||v>hi)throw new IOException("ค่าตัวเลขเกินช่วง");return v;}
 private void physicsLab(){
  JSONObject target=layer();if(busy||closed||!editable(target))return;stage.cancelDrag();
  JSONObject ph=target.optJSONObject("physics");String group=ph==null?"":ph.optString("group","");
  int members=0;for(JSONObject l:layers){JSONObject p=l.optJSONObject("physics");if(l==target||(!group.isEmpty()&&p!=null&&group.equals(p.optString("group")))){if(org(l).locked){msg("ปลดล็อกสมาชิก Physics Group ก่อน");return;}members++;}}
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(12),dp(8),dp(12),dp(8));
  form.addView(label("Physics Lab · "+layerTitle(target)+"\n"+(group.isEmpty()?"ชิ้นเดียว":"กลุ่ม "+group+" · "+members+" ชิ้น")+" · ค่าร่วม Stiffness / Damping · Weight เปลี่ยนเฉพาะชิ้นที่เลือก"));
  PhysicsGraph graph=new PhysicsGraph();form.addView(graph,new LinearLayout.LayoutParams(-1,dp(150)));
  TextView metrics=label("");form.addView(metrics);
  TextView sl=label(""),dl=label(""),wl=label("");SeekBar stiffness=new SeekBar(this),damping=new SeekBar(this),weight=new SeekBar(this);
  stiffness.setMax(160);damping.setMax(210);weight.setMax(200);
  stiffness.setProgress((int)Math.round((ph==null?85:ph.optDouble("stiffness",85))-20));damping.setProgress((int)Math.round(((ph==null?9:ph.optDouble("damping",9))-4)*10));weight.setProgress((int)Math.round((ph==null?1:ph.optDouble("weight",1))*100));
  form.addView(sl);form.addView(stiffness);form.addView(dl);form.addView(damping);form.addView(wl);form.addView(weight);
  // Keep precise authored values until the corresponding slider is touched.
  final double[] config={ph==null?85:ph.optDouble("stiffness",85),ph==null?9:ph.optDouble("damping",9),ph==null?1:ph.optDouble("weight",1)};
  Runnable refresh=()->{try{
   sl.setText(String.format(Locale.US,"Stiffness %.2f",config[0]));dl.setText(String.format(Locale.US,"Damping %.2f",config[1]));wl.setText(String.format(Locale.US,"Weight %.2f",config[2]));
   graph.result=PhysicsResponse.sample(config[0],config[1],config[2]);graph.invalidate();
   PhysicsResponse.Result r=graph.result;metrics.setText(String.format(Locale.US,"Peak %.2f · Overshoot %.2f · ค้างหลังปล่อย 2s %.3f\nDamping ratio %.2f · ทดลองแรงคงที่ 1s แล้วปล่อย 2s (60Hz)",r.peak,r.overshoot,r.residual,r.ratio));
  }catch(Exception ex){problem(ex);}};
  SeekBar.OnSeekBarChangeListener listener=new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}public void onProgressChanged(SeekBar s,int v,boolean user){if(!user)return;if(s==stiffness)config[0]=20+v;else if(s==damping)config[1]=4+v/10.0;else config[2]=v/100.0;refresh.run();}};
  stiffness.setOnSeekBarChangeListener(listener);damping.setOnSeekBarChangeListener(listener);weight.setOnSeekBarChangeListener(listener);
  Spinner presets=spin(new String[]{"เลือก Preset","Soft · 45 / 7","Balanced · 85 / 9","Firm · 140 / 18","Damped · 100 / 20"});form.addView(presets);
  presets.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> v){}public void onItemSelected(AdapterView<?> v,View item,int i,long id){
   if(i==0)return;double[][] p={{45,7},{85,9},{140,18},{100,20}};config[0]=p[i-1][0];config[1]=p[i-1][1];stiffness.setProgress((int)config[0]-20);damping.setProgress((int)((config[1]-4)*10));refresh.run();
  }});
  form.addView(label("กราฟแสดงการตอบสนองของสปริงและน้ำหนัก ณ ปลายชิ้นส่วน ไม่ใช่ภาพ Renderer จริง · Preset เป็นค่าเริ่มต้น ไม่ใช่ผลวัดบนเครื่อง"));
  ScrollView scroll=new ScrollView(this);scroll.addView(form);AlertDialog d=new AlertDialog.Builder(this).setTitle("Physics Lab").setView(scroll).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้ค่า",null).create();
  d.setOnShowListener(v->{refresh.run();d.getButton(-1).setOnClickListener(b->{if(busy||closed||layer()!=target)return;d.dismiss();applyPhysicsLab(target,config[0],config[1],config[2]);});});d.show();
 }
 private final class PhysicsGraph extends View{
  PhysicsResponse.Result result;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
  PhysicsGraph(){super(MeshEditorActivity.this);setContentDescription("กราฟการตอบสนองสปริงสามวินาที");}
  @Override protected void onDraw(Canvas c){super.onDraw(c);c.drawColor(0xfff6f3fa);if(result==null)return;
   float left=dp(12),right=getWidth()-dp(12),top=dp(8),bottom=getHeight()-dp(8),center=(top+bottom)/2,amplitude=(bottom-top)/2;
   if(right<=left||amplitude<=0)return;
   double max=Math.max(10,result.peak);p.setColor(0xffb9b1c7);p.setStrokeWidth(dp(1));c.drawLine(left,center,right,center,p);float release=left+(right-left)/3;c.drawLine(release,top,release,bottom,p);
   p.setColor(0xff6545bd);p.setStrokeWidth(dp(2));for(int i=1;i<result.tip.length;i++){float x0=left+(right-left)*(i-1)/PhysicsResponse.FRAMES,x1=left+(right-left)*i/PhysicsResponse.FRAMES;c.drawLine(x0,center-(float)(result.tip[i-1]/max)*amplitude,x1,center-(float)(result.tip[i]/max)*amplitude,p);}
  }
 }
 private void applyPhysicsLab(JSONObject target,double stiff,double damp,double weight){
  if(busy||closed||layer()!=target||!editable(target))return;stage.cancelDrag();final String raw,id=target.optString("id");final Set<String> locked=new HashSet<>();final int version=meshVersion;
  try{JSONArray a=new JSONArray();for(JSONObject l:layers){a.put(l);if(org(l).locked)locked.add(l.getString("id"));}raw=withGraph(new JSONObject().put("version",version).put("layers",a),version).toString();}catch(Exception e){problem(e);return;}
  busy=true;status.setText("กำลังตรวจ Physics ทั้งกลุ่ม");
  worker.execute(()->{
   JSONArray candidate=null;String error=null;try{candidate=new JSONObject(PhysicsGroupEdit.prepare(raw,id,locked,stiff,damp,weight)).getJSONArray("layers");}
   catch(Exception|OutOfMemoryError e){error=e.getMessage()==null?"ตรวจ Physics ไม่สำเร็จ":e.getMessage();}
   final JSONArray next=candidate;final String err=error;runOnUiThread(()->{
    if(closed||isFinishing())return;busy=false;updateDraftStatus();if(err!=null){msg(err);return;}
    try{ArrayList<JSONObject> checked=new ArrayList<>();if(next.length()!=layers.size()||target!=layer())throw new IOException("Draft changed");
     for(int i=0;i<next.length();i++){JSONObject l=next.getJSONObject(i);if(!l.getString("id").equals(layers.get(i).getString("id")))throw new IOException("Layer order changed");checked.add(l);}
     layers.clear();layers.addAll(checked);changed();rebuild();msg("ปรับ Physics แล้ว · ทดลอง Pose ก่อนบันทึก");
    }catch(Exception e){problem(e);}
   });
  });
 }
 private void showPhysicsGroups(){
  TreeMap<String,Integer> counts=new TreeMap<>();Map<String,JSONObject> configs=new HashMap<>();int individual=0;
  for(JSONObject l:layers){JSONObject ph=l.optJSONObject("physics");String id=ph==null?"":ph.optString("group");if(id.isEmpty()){if(ph!=null||l.optString("kind").startsWith("hair"))individual++;continue;}counts.put(id,counts.containsKey(id)?counts.get(id)+1:1);configs.put(id,ph);}
  int members=individual;StringBuilder b=new StringBuilder();for(String id:counts.keySet()){int count=counts.get(id);members+=count;JSONObject ph=configs.get(id);b.append(id).append(" · ").append(count).append(" ชิ้น · stiffness ").append(ph.optString("stiffness")).append(" · damping ").append(ph.optString("damping")).append('\n');}
  new AlertDialog.Builder(this).setTitle("Physics Groups").setMessage("สมาชิก "+members+" · สถานะสปริง "+(individual+counts.size())+" · กลุ่ม "+counts.size()+"/32\nแยกเดี่ยว "+individual+" ชิ้น\n\n"+b+"ตั้งกลุ่มในคุณสมบัติของแต่ละชิ้น · ชื่อกลุ่มและค่าร่วมต้องตรงกัน · Weight แยกตามชิ้น").setPositiveButton("ปิด",null).show();
 }
 private void properties(){if(!editable(layer()))return;JSONObject l=layer();if(l==null)return;LinearLayout b=new LinearLayout(this);b.setOrientation(LinearLayout.VERTICAL);b.setPadding(dp(16),0,dp(16),0);
  EditText x=field(b,"X (0–260)",l.optString("x")),y=field(b,"Y (0–330)",l.optString("y")),w=field(b,"กว้าง",l.optString("w")),h=field(b,"สูง",l.optString("h")),grid=field(b,l.has("mesh")?"Indexed · Grid locked":"Grid 2–12",l.optString("grid","4")),opacity=field(b,"Opacity 0–1",String.valueOf(l.optDouble("opacity",1)));
  grid.setEnabled(!l.has("mesh"));
  ArrayList<String> masks=new ArrayList<>();masks.add("ไม่มี");for(int i=0;i<selected;i++)if(!layers.get(i).has("mask"))masks.add(layers.get(i).optString("id"));Spinner mask=spin(masks.toArray(new String[0]));mask.setSelection(Math.max(0,masks.indexOf(l.optString("mask"))));b.addView(label("Mask"));b.addView(mask);
  CheckBox reverse=new CheckBox(this);reverse.setText("Reverse Mask · แสดงด้านนอก Mask");reverse.setChecked(l.optBoolean("reverseMask",false));b.addView(reverse);
  b.addView(label("Blend Mode · ทดลองผลใน Pose Preview"));Spinner blend=spin(new String[]{"Normal","Additive","Multiply"});blend.setSelection("add".equals(l.optString("blend"))?1:"multiply".equals(l.optString("blend"))?2:0);b.addView(blend);
  b.addView(label("Additive รวมสีและ Alpha · Multiply คูณสีพร้อม Alpha (สูงสุด 4 ชิ้นต่อโมเดล) · ใช้ Texture ชั่วคราวร่วม · ตัวแก้ Keyform ยังแสดงแบบปกติ"));
  JSONObject ph=l.optJSONObject("physics");CheckBox physics=new CheckBox(this);physics.setText("กำหนด Physics เอง");physics.setChecked(ph!=null);b.addView(physics);EditText weight=field(b,"น้ำหนัก 0–2",String.valueOf(ph==null?1:ph.optDouble("weight",1))),stiff=field(b,"สปริง 20–180",String.valueOf(ph==null?85:ph.optDouble("stiffness",85))),damp=field(b,"แรงหน่วง 4–25",String.valueOf(ph==null?9:ph.optDouble("damping",9)));
  EditText group=field(b,"Physics Group ID (ว่าง = แยกเดี่ยว)",ph==null?"":ph.optString("group"));
  b.addView(label("ใช้ Physics เองและใส่ ID เดียวกันเพื่อแชร์สปริง · stiffness และ damping ต้องเท่ากัน · Weight แยกได้ · ดูกลุ่มใน Physics Groups"));
  ScrollView scroll=new ScrollView(this);scroll.addView(b);AlertDialog dialog=new AlertDialog.Builder(this).setTitle("คุณสมบัติ "+l.optString("id")).setView(scroll).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้ค่า",null).create();
  dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(view->{try{double xx=num(x,0,260),yy=num(y,0,330),ww=num(w,1,260),hh=num(h,1,330),gg=num(grid,2,12),op=num(opacity,0,1);if(xx+ww>260.001||yy+hh>330.001||gg!=(int)gg)throw new IOException("พิกัดหรือ Grid ไม่ถูกต้อง");if(meshVersion>=3){int total=0;for(JSONObject a:layers)total=MeshLimits.addVertexCount(meshVersion,total,a==l&&!a.has("mesh")?((int)gg+1)*((int)gg+1):vertexCount(a));}if(!l.has("mesh")&&gg!=l.getInt("grid")&&(l.has("pairKeyform")||l.optJSONArray("keyforms")!=null&&l.getJSONArray("keyforms").length()>0))throw new IOException("ล้าง Keyform ทุกช่องก่อนเปลี่ยน Grid");
   int blendChoice=blend.getSelectedItemPosition();if(blendChoice==2){int count=1;for(JSONObject a:layers)if(a!=l&&"multiply".equals(a.optString("blend")))count++;if(count>4)throw new IOException("Multiply สูงสุด 4 เลเยอร์");}
   String mk=masks.get(mask.getSelectedItemPosition());if(reverse.isChecked()&&mk.equals("ไม่มี"))throw new IOException("เลือก Mask ก่อนเปิด Reverse");if(!mk.equals("ไม่มี"))for(JSONObject a:layers)if(l.optString("id").equals(a.optString("mask")))throw new IOException("ไม่รองรับ Mask ซ้อน");
   JSONObject config=null;if(physics.isChecked()){config=new JSONObject();config.put("weight",num(weight,0,2));config.put("stiffness",num(stiff,20,180));config.put("damping",num(damp,4,25));String id=group.getText().toString().trim();if(!id.isEmpty()){PhysicsGroups check=new PhysicsGroups();for(JSONObject a:layers){if(a==l)continue;JSONObject other=a.optJSONObject("physics");if(other!=null&&other.has("group"))check.accept(other.getString("group"),other.getDouble("stiffness"),other.getDouble("damping"));}check.accept(id,config.getDouble("stiffness"),config.getDouble("damping"));config.put("group",id);}}else if(!group.getText().toString().trim().isEmpty())throw new IOException("เปิด Physics เองก่อนเลือกกลุ่ม หรือเว้น ID ว่าง");
   l.put("x",xx);l.put("y",yy);l.put("w",ww);l.put("h",hh);if(!l.has("mesh"))l.put("grid",(int)gg);l.put("opacity",op);if(mk.equals("ไม่มี"))l.remove("mask");else l.put("mask",mk);if(reverse.isChecked())l.put("reverseMask",true);else l.remove("reverseMask");if(blendChoice==1)l.put("blend","add");else if(blendChoice==2)l.put("blend","multiply");else l.remove("blend");if(blendChoice==2)meshVersion=Math.max(11,meshVersion);else if(reverse.isChecked()||blendChoice==1)meshVersion=Math.max(9,meshVersion);if(config==null)l.remove("physics");else{l.put("physics",config);if(config.has("group"))meshVersion=Math.max(10,meshVersion);}history.clear();changed();dialog.dismiss();
  }catch(Exception e){problem(e);}}));dialog.show();
 }
 private void topologyDialog(){
  JSONObject l=layer();if(!editable(l))return;
  try{IndexedMesh m=MeshPrecision.mesh(l);LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(12),0,dp(12),0);
   form.addView(label("เพิ่มจุดภายในสามเหลี่ยมที่แตะด้วย UV · คำนวณ Keyform ใหม่แบบ barycentric · ลบได้เฉพาะจุดภายในวงนูนปิด · จุดอื่นคง offset เดิม แต่รูปทรงอาจเปลี่ยนเมื่อเล่น Rig"));
   EditText u=field(form,"U (0–1)","0.25"),v=field(form,"V (0–1)","0.25"),index=field(form,"Vertex ID ที่จะลบ (0–"+(m.uv.length/2-1)+")","0");
   AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Mesh Topology").setView(form).setNegativeButton("ยกเลิก",null).setNeutralButton("ลบจุดภายใน",null).setPositiveButton("เพิ่มจุด",null).create();
   dialog.setOnShowListener(x->{
    dialog.getButton(-1).setOnClickListener(b->{try{if(layer()!=l||busy||!editable(l))return;double uu=num(u,0,1),vv=num(v,0,1);int face=MeshRefinement.pick(m,uu,vv);JSONObject candidate=new JSONObject(l.toString());RigKeyforms.refine(candidate,MeshRefinement.insert(m,face,uu,vv));dialog.dismiss();commitPrecision(l,candidate,Math.max(4,meshVersion));}catch(Exception ex){problem(ex);}});
    dialog.getButton(-3).setOnClickListener(b->{try{if(layer()!=l||busy||!editable(l))return;double n=num(index,0,m.uv.length/2-1);if(n!=(int)n)throw new IOException("Vertex ID ต้องเป็นจำนวนเต็ม");JSONObject candidate=new JSONObject(l.toString());MeshTopology.removeInterior(candidate,(int)n);dialog.dismiss();commitPrecision(l,candidate,Math.max(4,meshVersion));}catch(Exception ex){problem(ex);}});
   });dialog.show();
  }catch(Exception ex){problem(ex);}
 }
 private void precisionUvDialog(){
  JSONObject l=layer();if(!editable(l))return;
  try{IndexedMesh m=MeshPrecision.mesh(l);LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(12),0,dp(12),0);
   form.addView(label("UV คือพิกัด Texture และท่ากลางร่วมกัน · เก็บ Keyform ตามดัชนีเดิม · ไม่อนุญาตสามเหลี่ยมกลับด้าน"));
   EditText index=field(form,"Vertex ID (0–"+(m.uv.length/2-1)+")","0"),u=field(form,"U (0–1)",Float.toString(m.uv[0])),v=field(form,"V (0–1)",Float.toString(m.uv[1]));
   form.addView(btn("อ่าน UV ของจุดที่เลือก",()->{try{int i=(int)num(index,0,m.uv.length/2-1);if(num(index,0,m.uv.length/2-1)!=i)throw new IOException("Vertex ID ต้องเป็นจำนวนเต็ม");u.setText(Float.toString(m.uv[i*2]));v.setText(Float.toString(m.uv[i*2+1]));}catch(Exception ex){problem(ex);}}));
   AlertDialog dialog=new AlertDialog.Builder(this).setTitle("แก้ UV").setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้ค่า",null).create();
   dialog.setOnShowListener(x->dialog.getButton(-1).setOnClickListener(b->{try{if(layer()!=l||busy||!editable(l))return;double n=num(index,0,m.uv.length/2-1);if(n!=(int)n)throw new IOException("Vertex ID ต้องเป็นจำนวนเต็ม");JSONObject candidate=new JSONObject(l.toString());MeshPrecision.uv(candidate,new JSONArray().put(new JSONObject().put("index",(int)n).put("u",num(u,0,1)).put("v",num(v,0,1))));dialog.dismiss();commitPrecision(l,candidate,Math.max(4,meshVersion));}catch(Exception ex){problem(ex);}}));dialog.show();
  }catch(Exception ex){problem(ex);}
 }
 private void mirrorDialog(){
  final JSONObject target=layer();if(busy||!editable(target))return;stage.cancelDrag();
  try{ArrayList<JSONObject> sources=new ArrayList<>(layers);String[] titles=new String[sources.size()];for(int i=0;i<titles.length;i++)titles[i]=layerTitle(sources.get(i));
   String[] names=parameterOptions();LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(12),0,dp(12),0);
   form.addView(label("สะท้อน UV ตามแกน X · พลิกทิศ ΔX คง ΔY · ใช้หน่วย Stage เดิม · จำนวน Vertex ต่างกันได้เมื่อ Mesh ต้นทางครอบคลุมทุกจุดปลายทาง · ไม่แก้ภาพหรือเลเยอร์ต้นทาง"));
   Spinner src=spin(titles);src.setSelection(Math.max(0,selected));form.addView(label("เลเยอร์ต้นทาง"));form.addView(src);
   Spinner from=spin(names),to=spin(names);int current=Math.max(0,Arrays.asList(names).indexOf(parameter()));from.setSelection(current);to.setSelection(current);form.addView(label("Parameter ต้นทาง"));form.addView(from);form.addView(label("Parameter ปลายทาง (เลเยอร์ที่เลือก)"));form.addView(to);
   EditText sourceAt=field(form,"Key ต้นทาง (-1 ถึง +1 ไม่รวม 0)","1"),targetAt=field(form,"Key ปลายทาง (-1 ถึง +1 ไม่รวม 0)",String.valueOf(at()));
   CheckBox replace=new CheckBox(this);replace.setText("อนุญาตแทนที่เฉพาะ Key ปลายทางนี้");form.addView(replace);
   ScrollView scroll=new ScrollView(this);scroll.addView(form);AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Mirror Keyform").setView(scroll).setNegativeButton("ยกเลิก",null).setPositiveButton("สะท้อน",null).create();
   dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(b->{try{if(layer()!=target||busy||!editable(target))return;JSONObject source=sources.get(src.getSelectedItemPosition());if(!layers.contains(source))throw new IOException("Source changed");JSONObject candidate=new JSONObject(target.toString());RigMirror.transfer(source,candidate,from.getSelectedItem().toString(),num(sourceAt,-1,1),to.getSelectedItem().toString(),num(targetAt,-1,1),replace.isChecked());dialog.dismiss();commitPrecision(target,candidate,meshVersion);}catch(Exception ex){problem(ex);}}));dialog.show();
  }catch(Exception ex){problem(ex);}
 }
 private void keyformSheetDialog(){
  JSONObject l=layer();if(busy||!editable(l))return;stage.cancelDrag();
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(12),dp(8),dp(12),dp(8));
  form.addView(label("Keyform Sheet · "+layerTitle(l)+" · Neutral 0 แก้ไม่ได้ · สูงสุด 5 keys / 4 parameters"));
  String[] names=parameterOptions();Spinner axis=spin(names);axis.setSelection(Math.max(0,Arrays.asList(names).indexOf(parameter())));form.addView(axis);
  LinearLayout rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);form.addView(rows);
  EditText value=field(form,"เพิ่ม Key (-1 ถึง +1 ไม่รวม 0)","0.5");
  AlertDialog d=new AlertDialog.Builder(this).setTitle("Keyform Sheet").setView(form).setNegativeButton("ปิด",null).setPositiveButton("เพิ่ม Key",null).create();
  Runnable refresh=()->{
   rows.removeAllViews();String name=axis.getSelectedItem().toString();
   try{
    JSONArray keys=KeyformSheet.keys(l,name);TreeSet<Double> authored=new TreeSet<>();for(int i=0;i<keys.length();i++)authored.add(keys.getJSONObject(i).getDouble("at"));
    rows.addView(label("Key ที่มี: "+authored.size()+" / 5 · 0 = neutral"));
    for(String key:KeyformSheet.choices(l,name)){double at=Double.parseDouble(key);Button b=btn(key+(authored.contains(at)?" · มี Key":" · ยังไม่มี Key"),()->{
     if(busy||layer()!=l)return;d.dismiss();selectWorkspace(EditorWorkspace.Tab.RIG);param.setSelection(Arrays.asList(parameterOptions()).indexOf(name));refreshKeyChoices(at);stage.invalidate();
    });rows.addView(b);}
   }catch(Exception ex){problem(ex);}
  };
  axis.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> v){}public void onItemSelected(AdapterView<?> v,View item,int i,long id){refresh.run();}});
  d.setOnShowListener(v->{refresh.run();d.getButton(-1).setOnClickListener(b->{try{
   if(busy||layer()!=l||!editable(l))return;String name=axis.getSelectedItem().toString();JSONObject candidate=new JSONObject(l.toString());KeyformSheet.insert(candidate,name,num(value,-1,1));d.dismiss();commitPrecision(l,candidate,meshVersion);
  }catch(Exception ex){problem(ex);}});});d.show();
 }
 private void pairDialog(){
  JSONObject l=layer();if(!editable(l))return;
  try{JSONObject pair=l.optJSONObject("pairKeyform");String[] names=parameterOptions();LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(12),0,dp(12),0);
   form.addView(label("แก้เฉพาะส่วนชดเชยเพิ่มจาก Keyform เดิม · เมื่อแกนใดเป็น 0 ค่าชดเชยเป็น 0 · ตั้ง 1 คู่ต่อเลเยอร์ · ใช้ Mesh V15"));
   Spinner a=spin(names),b=spin(names);a.setSelection(pair==null?0:Math.max(0,Arrays.asList(names).indexOf(pair.getString("a"))));b.setSelection(pair==null?1:Math.max(0,Arrays.asList(names).indexOf(pair.getString("b"))));form.addView(label("แกน A"));form.addView(a);form.addView(label("แกน B"));form.addView(b);
   Spinner x=spin(new String[]{"+1","-1"}),y=spin(new String[]{"+1","-1"});form.addView(label("ปลายแกน A"));form.addView(x);form.addView(label("ปลายแกน B"));form.addView(y);
   int count=RigKeyforms.vertexCount(l);EditText index=field(form,"Vertex ID (0–"+(count-1)+")","0"),dx=field(form,"Correction X","0"),dy=field(form,"Correction Y","0");
   form.addView(btn("อ่านค่าของจุด",()->{try{double n=num(index,0,count-1);if(n!=(int)n)throw new IOException("Vertex ID ต้องเป็นจำนวนเต็ม");JSONArray values=pair==null||!a.getSelectedItem().equals(pair.getString("a"))||!b.getSelectedItem().equals(pair.getString("b"))?null:PairKeyform.corner(pair,x.getSelectedItemPosition()==0?1:-1,y.getSelectedItemPosition()==0?1:-1);dx.setText(values==null?"0":String.valueOf(values.getDouble(2*(int)n)));dy.setText(values==null?"0":String.valueOf(values.getDouble(2*(int)n+1)));}catch(Exception ex){problem(ex);}}));
   ScrollView scroll=new ScrollView(this);scroll.addView(form);AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Two-axis Keyform").setView(scroll).setNegativeButton("ยกเลิก",null).setNeutralButton("ล้างคู่เดิม",null).setPositiveButton("ใช้ค่า",null).create();
   dialog.setOnShowListener(z->{dialog.getButton(-1).setOnClickListener(v->{try{if(layer()!=l||busy||!editable(l))return;double n=num(index,0,count-1);if(n!=(int)n)throw new IOException("Vertex ID ต้องเป็นจำนวนเต็ม");JSONObject candidate=new JSONObject(l.toString());PairKeyform.setVertex(candidate,a.getSelectedItem().toString(),b.getSelectedItem().toString(),x.getSelectedItemPosition()==0?1:-1,y.getSelectedItemPosition()==0?1:-1,(int)n,num(dx,-40,40),num(dy,-40,40));dialog.dismiss();commitPrecision(l,candidate,15);}catch(Exception ex){problem(ex);}});
    dialog.getButton(-3).setEnabled(pair!=null);dialog.getButton(-3).setOnClickListener(v->{if(layer()!=l||busy||!editable(l))return;new AlertDialog.Builder(this).setMessage("ล้างค่าชดเชยสองแกนทั้งหมด? Keyform เดิมไม่เปลี่ยน").setNegativeButton("ยกเลิก",null).setPositiveButton("ล้าง",(zz,kk)->{try{JSONObject candidate=new JSONObject(l.toString());candidate.remove("pairKeyform");dialog.dismiss();commitPrecision(l,candidate,meshVersion);}catch(Exception ex){problem(ex);}}).show();});});dialog.show();
  }catch(Exception ex){problem(ex);}
 }
 private void modelQualityDialog(){
  if(busy||closed||layers.isEmpty())return;
  stage.cancelDrag();final String raw;
  try{JSONArray a=new JSONArray();for(JSONObject l:layers)a.put(l);raw=withGraph(new JSONObject().put("version",meshVersion).put("layers",a),meshVersion).toString();}
  catch(Exception e){problem(e);return;}
  busy=true;status.setText("กำลังตรวจโครงสร้างและ Keyform ทั้งโมเดล");
  worker.execute(()->{
   ModelQualityInspector.Report report=null;String error=null;
   try{report=ModelQualityInspector.inspect(raw,()->!closed);}
   catch(OutOfMemoryError e){error="RAM ไม่พอ · ไม่ได้แก้โมเดล";}
   catch(Exception e){error=e.getMessage()==null?"ตรวจไม่สำเร็จ":e.getMessage();}
   final ModelQualityInspector.Report result=report;final String err=error;
   runOnUiThread(()->{
    if(closed||isFinishing())return;busy=false;updateDraftStatus();
    if(err!=null){new AlertDialog.Builder(this).setTitle("ตรวจโครงสร้างไม่ผ่าน").setMessage(err).setPositiveButton("ปิด",null).show();return;}
    try{new AlertDialog.Builder(this).setTitle("Model Quality Inspector").setMessage(result.summary())
     .setNegativeButton("ปิด",null).setNeutralButton("ดูคำเตือน",(d,v)->qualityIssues(result))
     .setPositiveButton("ทดลอง Pose",(d,v)->previewPose()).show();}
    catch(Exception e){problem(e);}
   });
  });
 }
 private void qualityIssues(ModelQualityInspector.Report report){
  if(closed||busy)return;if(report.issues.length()==0){msg("ไม่พบคำเตือนจากขอบเขตที่ตรวจ");return;}
  ArrayList<String> titles=new ArrayList<>();
  for(int i=0;i<report.issues.length();i++){JSONObject q=report.issues.optJSONObject(i);String id=q.optString("layer");titles.add((q.optString("severity").equals("blocker")?"ขาด / ไม่พร้อม":"คำเตือน")+" · "+q.optString("code")+(id.isEmpty()?"":" · "+id));}
  new AlertDialog.Builder(this).setTitle("รายละเอียด "+report.issues.length()+" รายการ").setItems(titles.toArray(new String[0]),(d,i)->{
   JSONObject q=report.issues.optJSONObject(i);String id=q.optString("layer");AlertDialog.Builder detail=new AlertDialog.Builder(this).setTitle(titles.get(i)).setMessage(q.optString("detail")).setNegativeButton("กลับ",(a,b)->qualityIssues(report));
   if(!id.isEmpty())detail.setPositiveButton("ไปที่เลเยอร์",(a,b)->{if(busy||closed)return;int index=indexOf(id);if(index>=0){selected=index;stage.cancelDrag();rebuild();}});
   else detail.setPositiveButton("ปิด",null);detail.show();
  }).setNegativeButton("ปิด",null).show();
 }
 private void combinedInspect(){
  if(busy||layer()==null)return;stage.cancelDrag();final JSONObject snapshot;final JSONArray custom;
  try{snapshot=new JSONObject(layer().toString());custom=new JSONArray(customParameters.toString());}catch(Exception ex){problem(ex);return;}
  busy=true;status.setText("กำลังตรวจตัวอย่างท่าผสม");
  worker.execute(()->{JSONObject report=null;String error=null;try{report=MeshPoseInspector.inspect(snapshot,custom,null,()->!closed);}catch(Exception|OutOfMemoryError ex){error="ตรวจท่าผสมไม่สำเร็จ";}final JSONObject result=report;final String err=error;runOnUiThread(()->{if(closed)return;busy=false;updateDraftStatus();if(err!=null){msg(err);return;}
   try{JSONObject worst=result.getJSONObject("worst");String message="ทดสอบ "+result.getInt("samples")+" ตัวอย่าง · "+result.getInt("faces")+" สามเหลี่ยมต่อท่า\nท่าที่มีคำเตือน "+result.getInt("samples_with_warnings")+"\nตัวอย่างสามเหลี่ยมกลับด้าน/ยุบ "+result.getInt("folded_triangle_samples")+"\nตัวอย่างพื้นที่เหลือน้อยกว่า 10% "+result.getInt("compressed_triangle_samples")+"\nท่าที่แย่ที่สุด "+worst.getJSONObject("pose").toString()+"\nTriangle IDs: "+worst.getJSONArray("folded_triangle_ids").toString()+"\nตรวจผลรวม Keyform และค่าชดเชยสองแกนที่เขียนไว้ ไม่รวม Warp, Physics หรือการดัดรูปอัตโนมัติ · ท่าทั้งหมดเป็นตัวอย่าง ไม่ใช่การรับรองทุกท่า";new AlertDialog.Builder(this).setTitle("Combined Keyform Inspector").setMessage(message).setPositiveButton("ปิด",null).show();}catch(Exception ex){problem(ex);}
  });});
 }
 private void precisionInspect(){
  if(layer()==null)return;try{JSONObject result=MeshPrecision.inspect(layer());String message="Vertex "+result.getInt("vertex_count")+" · Triangle "+result.getInt("triangle_count")+"\nตัวอย่างสามเหลี่ยมกลับด้าน: "+result.getInt("folded_triangle_samples")+"\nตรวจเฉพาะ Keyform ทีละช่อง ไม่รวมท่าผสมหรือ Physics";JSONArray warnings=result.getJSONArray("warnings");for(int i=0;i<warnings.length();i++){JSONObject q=warnings.getJSONObject(i);message+="\n"+q.getString("param")+" @ "+q.getDouble("at")+": "+q.getInt("folded_triangles");}new AlertDialog.Builder(this).setTitle("Mesh Inspector").setMessage(message).setPositiveButton("ปิด",null).show();}catch(Exception ex){problem(ex);}
 }
 private void commitPrecision(JSONObject original,JSONObject candidate,int version){
  if(busy||layer()!=original||!editable(original))return;stage.cancelDrag();busy=true;final int index=selected;final ArrayList<JSONObject> snapshot=new ArrayList<>(layers);status.setText("กำลังตรวจ Mesh");
  worker.execute(()->{JSONObject clean=null;String error=null;try{JSONArray all=new JSONArray();for(int i=0;i<snapshot.size();i++)all.put(i==index?candidate:snapshot.get(i));clean=new JSONObject(MeshPack.validateDraft(withGraph(new JSONObject().put("version",version).put("layers",all),version).toString())).getJSONArray("layers").getJSONObject(index);}catch(Exception|OutOfMemoryError ex){error="ตรวจ Mesh ไม่ผ่าน: "+ex.getMessage();}final JSONObject result=clean;final String err=error;runOnUiThread(()->{if(closed)return;busy=false;if(err!=null){updateDraftStatus();msg(err);return;}if(selected!=index||layer()!=original)return;layers.set(index,result);meshVersion=version;history.clear();changed();rebuild();msg("ปรับ Mesh แล้ว · บันทึก Draft เพื่อเก็บเวอร์ชัน");});});
 }
 private JSONArray channel(JSONObject l,String name,double endpoint,boolean create)throws Exception{return RigKeyforms.channel(l,name,endpoint,create);}
 private float[] offsets(JSONObject l){int count;try{count=vertexCount(l);}catch(Exception e){return new float[0];}float[] values=new float[2*count];try{JSONArray a=channel(l,parameter(),at(),false);if(a!=null)for(int n=0;n<values.length;n++)values[n]=(float)a.getDouble(n);}catch(Exception ignored){}return values;}
 private void clearChannel(){if(!editable(layer()))return;JSONObject l=layer();if(l==null)return;new AlertDialog.Builder(this).setMessage("ล้างทุก Keyform ของ "+parameter()+" ในชิ้นนี้?").setNegativeButton("ยกเลิก",null).setPositiveButton("ล้าง",(d,v)->{JSONArray a=l.optJSONArray("keyforms");if(a!=null)for(int i=a.length()-1;i>=0;i--)if(parameter().equals(a.optJSONObject(i).optString("param")))a.remove(i);history.clear();changed();}).show();}
 private static String keysSnapshot(JSONObject l){JSONArray a=l.optJSONArray("keyforms");return a==null?null:a.toString();}
 private static void restoreKeys(JSONObject l,String snapshot)throws Exception{if(snapshot==null)l.remove("keyforms");else l.put("keyforms",new JSONArray(snapshot));}
 private void applyHistory(boolean redo){
  if(busy||closed)return;stage.cancelDrag();KeyformHistory.Edit e=history.peek(redo);
  if(e==null){msg(redo?"ไม่มี Keyform ให้ทำซ้ำ":"ไม่มี Keyform ให้ย้อน");return;}
  int index=indexOf(e.id);if(index<0){history.clear();msg("โครงสร้างเลเยอร์เปลี่ยนแล้ว");return;}
  JSONObject l=layers.get(index);if(!editable(l))return;
  if(!Objects.equals(keysSnapshot(l),redo?e.before:e.after)){history.clear();msg("Keyform ถูกแก้จากเครื่องมืออื่น");return;}
  try{restoreKeys(l,redo?e.after:e.before);history.applied(redo,e);selected=index;changedKeyform();rebuild();}
  catch(Exception ex){problem(ex);}
 }
 private final class Stage extends View{
  private boolean showVertexIds=false;
  private final ArrayList<Float> lassoPath=new ArrayList<>();private boolean lassoActive=false;
  private float scale=1,ox,oy;private int drag=-1,mode=0;private float touchX,touchY,radius=35;
  private final LinkedHashSet<Integer> selectedVertices=new LinkedHashSet<>();private float[] dragBase,dragWeights;private JSONObject dragLayer;private String dragBefore,dragParam;private double dragAt;private boolean moved;
  Stage(){super(MeshEditorActivity.this);setContentDescription("พื้นที่แก้จุดตาข่าย");}
  @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);cancelDrag();}
  void resetSelection(){selectedVertices.clear();invalidate();}
  void cancelDrag(){lassoPath.clear();lassoActive=false;if(dragLayer!=null&&moved){try{restoreKeys(dragLayer,dragBefore);}catch(Exception ignored){}invalidate();}endDrag();}
  private void endDrag(){drag=-1;dragLayer=null;dragBase=dragWeights=null;dragBefore=null;moved=false;}
  void selectionDialog(){cancelDrag();LinearLayout form=new LinearLayout(MeshEditorActivity.this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(16),0,dp(16),0);Spinner choice=spin(new String[]{"ลากจุดเดียว","แตะเลือกหลายจุด","ลากกลุ่มที่เลือก","Soft Selection","Lasso · วาดล้อมจุด"});choice.setSelection(mode);form.addView(choice);TextView hint=label("รัศมี Soft Selection: "+Math.round(radius)+" หน่วย Stage");form.addView(hint);SeekBar slider=new SeekBar(MeshEditorActivity.this);slider.setMax(145);slider.setProgress(Math.round(radius)-5);form.addView(slider);slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}public void onProgressChanged(SeekBar s,int p,boolean user){hint.setText("รัศมี Soft Selection: "+(p+5)+" หน่วย Stage");}});form.addView(label("แตะเลือกหลายจุดก่อนสลับเป็นลากกลุ่ม · Soft Selection เลือกจุดศูนย์กลางแล้วลาก · จุดใกล้ขยับมากกว่าจุดไกล · Lasso วาดล้อมจุดแล้วสลับเป็นลากกลุ่ม"));new AlertDialog.Builder(MeshEditorActivity.this).setTitle("Vertex Selection").setView(form).setNeutralButton("ล้างจุดที่เลือก",(dialog,v)->resetSelection()).setNegativeButton("ยกเลิก",null).setPositiveButton("ใช้",(dialog,v)->{mode=choice.getSelectedItemPosition();radius=slider.getProgress()+5;invalidate();}).show();}
  float[] vertices(JSONObject l,boolean active){if(l.has("mesh"))try{IndexedMesh m=indexed(l);return m.positions((float)l.optDouble("x"),(float)l.optDouble("y"),(float)l.optDouble("w"),(float)l.optDouble("h"),active?offsets(l):new float[m.uv.length]);}catch(Exception e){return new float[0];}int g=l.optInt("grid",4);float[] off=active?offsets(l):new float[2*(g+1)*(g+1)],v=new float[off.length];for(int i=0;i<v.length/2;i++){float[] p=RigEditorMath.vertex(g,i,(float)l.optDouble("x"),(float)l.optDouble("y"),(float)l.optDouble("w"),(float)l.optDouble("h"),off);v[2*i]=p[0];v[2*i+1]=p[1];}return v;}
  @Override protected void onDraw(Canvas c){super.onDraw(c);scale=Math.max(.001f,Math.min(getWidth()/280f,getHeight()/350f));ox=(getWidth()-260*scale)/2;oy=(getHeight()-330*scale)/2;c.drawColor(StudioLayout.RAIL);c.save();c.translate(ox,oy);c.scale(scale,scale);paint.setColor(Color.WHITE);c.drawRect(0,0,260,330,paint);
   for(int i=0;i<layers.size();i++){JSONObject l=layers.get(i);if(org(l).hidden)continue;int g=l.optInt("grid",4);float[] v=vertices(l,i==selected);paint.setAlpha(Math.round(255*(float)l.optDouble("opacity",1)));if(l.has("mesh"))drawIndexed(c,l,textures.get(i),v);else c.drawBitmapMesh(textures.get(i),g,g,v,0,null,0,paint);}
   paint.setAlpha(255);JSONObject l=layer();if(l!=null&&(activeTab==EditorWorkspace.Tab.MESH||EditorWorkspace.editKeyforms(activeTab))&&!org(l).hidden&&!org(l).locked){int g=l.optInt("grid",4);float[] v=vertices(l,true);paint.setColor(0xff6545bd);paint.setStrokeWidth(1/scale);if(l.has("mesh")){try{short[] tri=indexed(l).triangles;for(int i=0;i<tri.length;i+=3)for(int j=0;j<3;j++){int a=tri[i+j]*2,b=tri[i+(j+1)%3]*2;c.drawLine(v[a],v[a+1],v[b],v[b+1],paint);}for(int i=0;i<v.length;i+=2)c.drawCircle(v[i],v[i+1],3.5f/scale,paint);}catch(Exception ignored){}}else for(int i=0;i<v.length/2;i++){int col=i%(g+1),row=i/(g+1);if(col<g)c.drawLine(v[2*i],v[2*i+1],v[2*i+2],v[2*i+3],paint);if(row<g)c.drawLine(v[2*i],v[2*i+1],v[2*(i+g+1)],v[2*(i+g+1)+1],paint);c.drawCircle(v[2*i],v[2*i+1],3.5f/scale,paint);}}
   if(l!=null&&EditorWorkspace.editKeyforms(activeTab)&&!org(l).hidden&&!org(l).locked){float[] v=vertices(l,true);paint.setColor(0xffe48b22);for(int i:selectedVertices)if(i>=0&&2*i+1<v.length)c.drawCircle(v[2*i],v[2*i+1],5.5f/scale,paint);if(dragWeights!=null&&mode==3){for(int i=0;i<dragWeights.length&&2*i+1<v.length;i++)if(dragWeights[i]>0){paint.setAlpha(Math.round(70+185*dragWeights[i]));c.drawCircle(v[2*i],v[2*i+1],(3+3*dragWeights[i])/scale,paint);}paint.setAlpha(255);}if(showVertexIds){paint.setTextSize(10/scale);paint.setColor(0xff252039);for(int i=0;i<v.length/2;i++)c.drawText(Integer.toString(i),v[2*i]+4/scale,v[2*i+1]-4/scale,paint);}}if(lassoActive&&lassoPath.size()>=4){paint.setColor(0xffe48b22);paint.setStrokeWidth(1.5f/scale);for(int i=2;i<lassoPath.size();i+=2)c.drawLine(lassoPath.get(i-2),lassoPath.get(i-1),lassoPath.get(i),lassoPath.get(i+1),paint);}c.restore();
  }
  private void drawIndexed(Canvas c,JSONObject l,Bitmap image,float[] v){
   try{IndexedMesh m=indexed(l);if(v.length!=m.uv.length)return;float[] t=m.uv.clone();for(int i=0;i<t.length;i+=2){t[i]*=image.getWidth();t[i+1]*=image.getHeight();}
    paint.setShader(new BitmapShader(image,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP));c.drawVertices(Canvas.VertexMode.TRIANGLES,v.length,v,0,t,0,null,0,m.triangles,0,m.triangles.length,paint);
   }catch(Exception ignored){}finally{paint.setShader(null);}
  }
  @Override public boolean onTouchEvent(android.view.MotionEvent e){
   if(busy||!EditorWorkspace.editKeyforms(activeTab)||layer()==null||org(layer()).hidden||org(layer()).locked){cancelDrag();return true;}
   float x=(e.getX()-ox)/scale,y=(e.getY()-oy)/scale;
   switch(e.getActionMasked()){
    case MotionEvent.ACTION_DOWN:{
     cancelDrag();if(mode==4){lassoActive=true;lassoPath.add(x);lassoPath.add(y);invalidate();return true;}float[] pos=vertices(layer(),true);int hit=RigEditorMath.nearest(pos,x,y,18/scale);if(hit<0)return true;
     if(mode==1){if(!selectedVertices.add(hit))selectedVertices.remove(hit);invalidate();return true;}
     if(mode==2&&!selectedVertices.contains(hit)){msg("แตะจุดที่เลือกไว้เพื่อลากกลุ่ม");return true;}
     try{int[] seeds=mode==2?selectedVertices.stream().mapToInt(Integer::intValue).toArray():new int[]{hit};dragBase=RigKeyforms.readOffsets(layer(),parameter(),at());dragWeights=MeshSelection.weights(pos,seeds,mode==3?radius:0);dragLayer=layer();dragBefore=keysSnapshot(dragLayer);dragParam=parameter();dragAt=at();drag=hit;touchX=x;touchY=y;invalidate();}catch(Exception err){cancelDrag();problem(err);}return true;
    }
    case MotionEvent.ACTION_MOVE:{
     if(lassoActive){if(lassoPath.size()<510&&Math.hypot(x-lassoPath.get(lassoPath.size()-2),y-lassoPath.get(lassoPath.size()-1))>2/scale){lassoPath.add(x);lassoPath.add(y);invalidate();}return true;}
     if(drag>=0&&dragLayer==layer())try{if(!moved&&Math.hypot(x-touchX,y-touchY)<.25)return true;float[] values=MeshSelection.translate(dragBase,dragWeights,x-touchX,y-touchY);moved=true;RigKeyforms.writeOffsets(dragLayer,dragParam,dragAt,values);invalidate();}catch(Exception err){cancelDrag();problem(err);}return true;
    }
    case MotionEvent.ACTION_UP:{
     if(lassoActive){try{lassoPath.add(x);lassoPath.add(y);float[] polygon=new float[lassoPath.size()];for(int i=0;i<polygon.length;i++)polygon[i]=lassoPath.get(i);int[] picked=MeshSelection.lasso(vertices(layer(),true),polygon);selectedVertices.clear();for(int i:picked)selectedVertices.add(i);msg("เลือก "+picked.length+" จุด · สลับโหมดลากกลุ่มเพื่อแก้");}catch(Exception err){problem(err);}finally{lassoPath.clear();lassoActive=false;invalidate();}performClick();return true;}
     if(dragLayer!=null&&moved){String after=keysSnapshot(dragLayer);if(!Objects.equals(dragBefore,after)){history.record(dragLayer.optString("id"),dragBefore,after);changedKeyform();}}endDrag();invalidate();performClick();return true;
    }
    case MotionEvent.ACTION_CANCEL:case MotionEvent.ACTION_POINTER_DOWN:cancelDrag();return true;
    default:return true;
   }
  }
  @Override public boolean performClick(){super.performClick();return true;}
 }
 private static JSONObject metadata(String text)throws Exception{
  JSONObject m=new JSONObject(text);if(m.getInt("version")!=1||!"sbr-rig-draft".equals(m.getString("type")))throw new IOException("Invalid draft version");
  String n=m.getString("name");if(n.trim().isEmpty()||n.length()>80)throw new IOException("Invalid draft name");
  return m;
 }
 private void inspectLargeTexturePack(){
  if(busy||closed)return;
  try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),77);}catch(Exception e){msg("เปิดตัวเลือกไฟล์ไม่ได้");}
 }
 private void inspectLargeTextureUri(Uri uri){
  if(busy||closed)return;stage.cancelDrag();busy=true;status.setText("ตรวจ Texture V2 ทีละภาพ");
  worker.execute(()->{File temp=null;String result;
   try{
    if(getCacheDir().getUsableSpace()<128L*1048576+LargeTextureBudget.MAX_ARCHIVE)throw new IOException("Storage reserve");
    temp=File.createTempFile("sbr-large-textures-",".zip",getCacheDir());long size=0;
    try(InputStream in=getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(temp)){
     if(in==null)throw new IOException("Open import failed");byte[] buffer=new byte[65536];int n;
     while((n=in.read(buffer))!=-1){if(closed)throw new InterruptedIOException("Cancelled");if(n>LargeTextureBudget.MAX_ARCHIVE-size)throw new IOException("Archive size");out.write(buffer,0,n);size+=n;}
    }
    LargeRigTexturePack.Info info=LargeRigTexturePack.inspect(temp,()->closed);
    result="ตรวจโครงสร้าง / Hash / Mesh ผ่าน · "+info.layers+" เลเยอร์ / "+info.textures+" ภาพไม่ซ้ำ\nPNG ไม่ซ้ำ "+CreatorTextureUsage.mib(info.uniqueBytes)+" MiB · รวมตามเลเยอร์ "+CreatorTextureUsage.mib(info.logicalBytes)+" MiB\n"+info.logicalPixels+" พิกเซล\nขอบเขตภาพสูงสุด "+info.maxWidth+" × "+info.maxHeight+" · ไฟล์ภาพใหญ่สุด "+CreatorTextureUsage.mib(info.maxImageBytes)+" MiB\n"+(info.legacyTextureBudget?"อยู่ในงบ Texture เดิม (ยังต้องตรวจการเล่นจริง)":"เกินงบ Texture รุ่นเดิม")+"\nV2 ยังไม่รองรับเปิดแก้ไขหรือเล่นโดยตรง · ต้นฉบับไม่เปลี่ยน";
   }catch(Exception|OutOfMemoryError e){result="ตรวจแพ็ก V2 ไม่สำเร็จ · ตรวจรูปแบบ ขนาด หรือพื้นที่ว่าง";}
   finally{if(temp!=null)temp.delete();}
   final String done=result;runOnUiThread(()->{if(!closed){busy=false;updateDraftStatus();new AlertDialog.Builder(this).setTitle("Texture V2").setMessage(done).setPositiveButton("ปิด",null).show();}});
  });
 }
 private void exportLargeTexturePack(){
  if(busy||closed||layers.isEmpty())return;
  new AlertDialog.Builder(this).setTitle("ส่งออก Texture V2").setMessage("สร้างสำเนาจาก Draft ปัจจุบัน · ไม่เข้ารหัส · V2 รองรับตรวจแพ็กขนาดใหญ่ แต่ยังไม่เปิดแก้หรือเล่นโดยตรง").setNegativeButton("ยกเลิก",null).setPositiveButton("เลือกตำแหน่ง",(d,n)->{
   try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE,"SBR-textures-v2-"+System.currentTimeMillis()+".zip"),78);}catch(Exception e){msg("เปิดตัวเลือกไฟล์ไม่ได้");}
  }).show();
 }
 private void importTexturePack(){
  if(busy||closed)return;
  new AlertDialog.Builder(this).setTitle("นำเข้าแพ็ก Texture").setMessage("เลือก ZIP ของคุณเอง · ตรวจภาพและ Mesh/Rig ก่อนสร้าง Draft ID ใหม่ · ไม่เปิดหรือแทนที่งานที่กำลังแก้ไข · ไม่เผยแพร่โมเดล").setNegativeButton("ยกเลิก",null).setPositiveButton("เลือกไฟล์",(d,n)->{
   try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),76);}catch(Exception e){msg("เปิดตัวเลือกไฟล์ไม่ได้");}
  }).show();
 }
 private void readTexturePack(Uri uri){
  if(busy||closed)return;stage.cancelDrag();busy=true;status.setText("กำลังตรวจแพ็ก Texture ที่นำเข้า");
  worker.execute(()->{File temp=null;String message;
   try{
    temp=File.createTempFile("sbr-textures-import-",".zip",getCacheDir());long size=0;
    try(InputStream in=getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(temp)){
     if(in==null)throw new IOException("Open import failed");byte[] buf=new byte[65536];int n;
     while((n=in.read(buf))!=-1){if(closed)throw new InterruptedIOException("Cancelled");if(n>TextureArchive.MAX_ARCHIVE-size)throw new IOException("Archive size");out.write(buf,0,n);size+=n;}out.getFD().sync();
    }
    RigDraftArchive.Data data=RigTexturePack.load(temp,()->closed);JSONObject m=metadata(data.meta),validated=new JSONObject(data.mesh);JSONArray list=validated.getJSONArray("layers");
    String parameter=m.getString("param");double endpoint=m.getDouble("endpoint");int selectedIndex=m.getInt("selected");
    if(selectedIndex<0||selectedIndex>=list.length()||!KeyformSheet.valid(parameter,endpoint)||!MeshPack.parameterNames(MeshPack.cleanParameters(validated.optJSONArray("parameters")==null?new JSONArray():validated.getJSONArray("parameters"))).contains(parameter))throw new IOException("Invalid editor settings");
    readOrganization(m,list);Set<String> decoded=new HashSet<>();
    for(int i=0;i<list.length();i++){if(closed)throw new InterruptedIOException("Cancelled");String png=list.getJSONObject(i).getString("png");if(decoded.add(png)){Bitmap image=bitmap(png);image.recycle();}}
    if(closed)throw new InterruptedIOException("Cancelled");
    String id=CreatorProjectStore.newId();drafts.saveExpected(id,0,f->{RigDraftArchive.save(f,data.meta,data.mesh);if(closed)throw new InterruptedIOException("Cancelled");});
    message="นำเข้าเป็น Draft ใหม่แล้ว · เปิดจากรายการ Rig Draft · งานปัจจุบันไม่เปลี่ยน";
   }catch(Exception|OutOfMemoryError e){message="นำเข้าไม่สำเร็จ · ตรวจไฟล์หรือพื้นที่อีกครั้ง · งานปัจจุบันไม่เปลี่ยน";}
   finally{if(temp!=null)temp.delete();}
   final String done=message;runOnUiThread(()->{if(!closed){busy=false;updateDraftStatus();msg(done);}});
  });
 }
 private void exportTexturePack(){
  if(busy||closed||layers.isEmpty()){if(layers.isEmpty())msg("เพิ่มเลเยอร์ก่อนส่งออก");return;}
  new AlertDialog.Builder(this).setTitle("ส่งออกสำเนา Texture แยกไฟล์").setMessage("ZIP ใหม่เก็บ Mesh/Rig และ PNG แยกตาม Hash · ยังไม่ใช่ไฟล์โมเดลเล่นจริง · มีภาพส่วนตัวและไม่ได้เข้ารหัส · ไม่เปลี่ยน Draft เดิม").setNegativeButton("ยกเลิก",null).setPositiveButton("เลือกตำแหน่ง",(d,n)->{
   try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE,"SBR-rig-textures-"+System.currentTimeMillis()+".zip"),75);}catch(Exception e){msg("เปิดตัวเลือกไฟล์ไม่ได้");}
  }).show();
 }
 private void writeTexturePack(Uri uri){writeTexturePack(uri,false);}
 private void writeTexturePack(Uri uri,boolean large){
  if(busy||closed||layers.isEmpty())return;stage.cancelDrag();busy=true;status.setText("กำลังตรวจแพ็ก Texture");
  final ArrayList<JSONObject> snapshot=new ArrayList<>(layers);final LinkedHashMap<String,LayerOrganization> orgSnapshot=new LinkedHashMap<>(organization);
  final int version=meshVersion,chosen=selected;final String paramName=parameter(),name=draftName==null?"Draft":draftName;final double end=at();
  worker.execute(()->{File temp=null;String message;
   try{
    JSONArray items=new JSONArray();for(JSONObject layer:snapshot)items.put(layer);
    String clean=MeshPack.validateDraft(withGraph(new JSONObject().put("version",version).put("layers",items),version).toString());
    String meta=new JSONObject().put("version",1).put("type","sbr-rig-draft").put("name",name).put("selected",chosen).put("param",paramName).put("endpoint",end).put("organization",orgJson(orgSnapshot,snapshot)).toString();
    temp=File.createTempFile("sbr-textures-",".zip",getCacheDir());
    if(large){LargeRigTexturePack.writeFromLegacy(temp,meta,clean,()->closed);}else{
     RigTexturePack.write(temp,meta,clean,()->closed);
     RigDraftArchive.Data verify=RigTexturePack.load(temp,()->closed);if(!meta.equals(verify.meta)||!MeshRevision.hash(clean).equals(MeshRevision.hash(verify.mesh)))throw new IOException("Texture roundtrip");
    }
    if(closed)throw new InterruptedIOException("Cancelled");
    try(InputStream in=new FileInputStream(temp);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
     if(out==null)throw new IOException("Open export failed");byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1){if(closed)throw new InterruptedIOException("Cancelled");out.write(buf,0,n);}
    }
    message="ส่งออกแพ็ก Texture "+CreatorTextureUsage.mib(temp.length())+" MiB · ตรวจสำเนาชั่วคราวผ่าน";
   }catch(Exception|OutOfMemoryError e){message="ส่งออกไม่สำเร็จ · Draft เดิมไม่เปลี่ยน · ไฟล์ปลายทางอาจไม่สมบูรณ์";}
   finally{if(temp!=null)temp.delete();}
   final String done=message;runOnUiThread(()->{if(!closed){busy=false;updateDraftStatus();msg(done);}});
  });
 }
 private void saveDraft(boolean exit){
  if(busy)return;if(layers.isEmpty()){msg("เพิ่มอย่างน้อยหนึ่งชิ้นก่อนบันทึก Draft");return;}
  if(draftId!=null){writeDraft(draftId,draftName,exit);return;}
  EditText name=new EditText(this);name.setSingleLine(true);name.setHint("ชื่อ Rig Draft");name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
  AlertDialog d=new AlertDialog.Builder(this).setTitle("บันทึก Rig Draft ในเครื่อง").setView(name).setNegativeButton("ยกเลิก",null).setPositiveButton("บันทึก",null).create();
  d.setOnShowListener(v->d.getButton(-1).setOnClickListener(b->{String n=name.getText().toString().trim();if(n.isEmpty()){name.setError("ระบุชื่อ");return;}d.dismiss();writeDraft(CreatorProjectStore.newId(),n,exit);}));d.show();
 }
 private void writeDraft(String id,String name,boolean exit){
  if(busy||layers.isEmpty())return;stage.cancelDrag();recoveryHandler.removeCallbacks(recoveryTask);busy=true;status.setText("กำลังตรวจและบันทึก Rig Draft");
  final String paramName=parameter();final double endpointValue=at();final int chosen=selected,version=meshVersion;
  final long expected=draftId==null?0:draftBase;
  final ArrayList<JSONObject> snapshot=new ArrayList<>(layers);final LinkedHashMap<String,LayerOrganization> orgSnapshot=new LinkedHashMap<>(organization);
  DiagnosticLog log=DiagnosticLog.get(this);long ticket=log.ticket(),started=android.os.SystemClock.elapsedRealtime();
  worker.execute(()->{CreatorProjectStore.Revision saved=null;String err=null;DiagnosticLog.Outcome outcome=DiagnosticLog.Outcome.OK;
   try{
    JSONObject raw=new JSONObject().put("version",version);JSONArray a=new JSONArray();for(JSONObject l:snapshot)a.put(l);raw.put("layers",a);withGraph(raw,version);
    String clean=MeshPack.validateDraft(raw.toString());
    String meta=new JSONObject().put("version",1).put("type","sbr-rig-draft").put("name",name).put("selected",chosen).put("param",paramName).put("endpoint",endpointValue).put("organization",orgJson(orgSnapshot,snapshot)).toString();
    if(closed)throw new InterruptedIOException("ยกเลิก");
    saved=drafts.saveExpected(id,expected,f->{RigDraftArchive.save(f,meta,clean);if(closed)throw new InterruptedIOException("ยกเลิก");});
   }catch(InterruptedIOException e){outcome=DiagnosticLog.Outcome.CANCELLED;err="ยกเลิก";}catch(OutOfMemoryError e){outcome=DiagnosticLog.Outcome.OOM;err="RAM ไม่พอ";}catch(Exception e){outcome=DiagnosticLog.Outcome.ERROR;err=e.getMessage()==null?"บันทึก Draft ไม่ได้":e.getMessage();}
   log.job(ticket,DiagnosticLog.Event.RIG_DRAFT_SAVE,outcome,started,0,0);
   final CreatorProjectStore.Revision rev=saved;final String error=err;
   runOnUiThread(()->{if(closed)return;busy=false;if(error!=null){updateDraftStatus();msg(error);return;}draftId=id;draftName=name;draftRevision=draftBase=rev.number;draftDirty=false;recoverySaved=false;updateDraftStatus();if(exit)finish();else msg("บันทึก Rig Draft v"+rev.number+" แล้ว");});
  });
 }
 private void openDrafts(){
  if(busy)return;busy=true;status.setText("กำลังอ่านคลัง Rig Draft");
  worker.execute(()->{List<CreatorProjectStore.Revision> list;ArrayList<String> names=new ArrayList<>();
   try{list=drafts.projects();for(CreatorProjectStore.Revision r:list){String name;try{name=metadata(RigDraftArchive.load(r.file).meta).getString("name");}catch(Exception e){name="Draft "+r.id.substring(0,8)+" (อ่านล่าสุดไม่ได้)";}names.add(name+" · v"+r.number);}}
   catch(Exception e){runOnUiThread(()->{if(!closed){busy=false;updateDraftStatus();msg("เปิดคลังไม่ได้");}});return;}
   final List<CreatorProjectStore.Revision> items=list;runOnUiThread(()->{if(closed)return;busy=false;updateDraftStatus();if(items.isEmpty()){msg("ยังไม่มี Rig Draft");return;}
    new AlertDialog.Builder(this).setTitle("Rig Draft ที่บันทึกไว้").setItems(names.toArray(new String[0]),(d,i)->draftActions(items.get(i).id,names.get(i))).setNegativeButton("ปิด",null).show();
   });
  });
 }
 private void draftActions(String id,String name){
  if(busy)return;new AlertDialog.Builder(this).setTitle(name).setItems(new String[]{"เปิดเวอร์ชัน","ลบ Draft และประวัติ"},(d,i)->{
   if(i==0)chooseDraftRevision(id);else new AlertDialog.Builder(this).setTitle("ลบทุกเวอร์ชันของ Draft?").setMessage("โมเดลเล่นจริงและโปรเจกต์ภาพไม่ถูกลบ").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(a,b)->deleteDraft(id)).show();
  }).setNegativeButton("ปิด",null).show();
 }
 private void deleteDraft(String id){
  if(busy)return;busy=true;worker.execute(()->{boolean ok;try{drafts.delete(id);ok=true;}catch(Exception e){ok=false;}final boolean success=ok;
   runOnUiThread(()->{if(closed)return;busy=false;if(success&&id.equals(draftId)){draftId=draftName=null;draftRevision=draftBase=0;recoverySaved=false;recoveryHandler.removeCallbacks(recoveryTask);draftDirty=dirty=true;}updateDraftStatus();msg(success?"ลบ Draft แล้ว":"ลบไม่สำเร็จ");});});
 }
 private void chooseDraftRevision(String id){
  if(busy)return;busy=true;worker.execute(()->{
   try{List<CreatorProjectStore.Revision> list=drafts.revisions(id);CreatorProjectStore.Revision recovery=drafts.recovery(id);ArrayList<CreatorProjectStore.Revision> options=new ArrayList<>(list);ArrayList<String> labels=new ArrayList<>();for(int i=0;i<list.size();i++)labels.add("เวอร์ชัน "+list.get(i).number+(i==0?" · ล่าสุด":""));if(recovery!=null){options.add(0,recovery);labels.add(0,"กู้คืน Autosave · ฐาน v"+recovery.number);}String[] names=labels.toArray(new String[0]);
    runOnUiThread(()->{if(closed)return;busy=false;if(list.isEmpty()){msg("ไม่มีเวอร์ชัน");return;}new AlertDialog.Builder(this).setTitle("เลือกเวอร์ชันที่จะเปิด").setItems(names,(d,i)->{
      new AlertDialog.Builder(this).setTitle("เปิด "+names[i]+"?").setMessage("งานที่ยังไม่ได้บันทึกจะถูกแทนที่เมื่อเปิดสำเร็จ").setNegativeButton("ยกเลิก",null).setPositiveButton("เปิด",(a,b)->loadDraft(options.get(i))).show();
    }).setNegativeButton("ปิด",null).show();});
   }catch(Exception e){runOnUiThread(()->{if(!closed){busy=false;msg("อ่านประวัติไม่ได้");}});}
  });
 }
 private void loadDraft(CreatorProjectStore.Revision rev){
  if(busy)return;stage.cancelDrag();recoveryHandler.removeCallbacks(recoveryTask);final boolean recovering=rev.file.getName().startsWith("recovery-");busy=true;status.setText("กำลังตรวจ Rig Draft");
  DiagnosticLog log=DiagnosticLog.get(this);long ticket=log.ticket(),started=android.os.SystemClock.elapsedRealtime();
  worker.execute(()->{ArrayList<JSONObject> a=new ArrayList<>();ArrayList<Bitmap> b=new ArrayList<>();String error=null,name="",parameter="jaw";LinkedHashMap<String,LayerOrganization> restored=new LinkedHashMap<>();JSONArray graph=new JSONArray(),custom=new JSONArray();int sel=0,version=3;long base=0;double end=1;DiagnosticLog.Outcome outcome=DiagnosticLog.Outcome.OK;
   try{
    List<CreatorProjectStore.Revision> current=drafts.revisions(rev.id);if(current.isEmpty())throw new IOException("Draft missing");base=current.get(0).number;if(recovering&&base!=rev.number)throw new IOException("Autosave base changed");
    RigDraftArchive.Data data=RigDraftArchive.load(rev.file);JSONObject m=metadata(data.meta);name=m.getString("name");parameter=m.getString("param");sel=m.getInt("selected");end=m.getDouble("endpoint");
    if(!KeyformSheet.valid(parameter,end))throw new IOException("Invalid editor settings");
    JSONObject validated=new JSONObject(MeshPack.validateDraft(data.mesh));version=validated.getInt("version");custom=MeshPack.cleanParameters(validated.optJSONArray("parameters")==null?new JSONArray():validated.getJSONArray("parameters"));Set<String> allowed=MeshPack.parameterNames(custom);if(!allowed.contains(parameter))throw new IOException("Invalid editor parameter");graph=MeshPack.cleanDeformers(validated.optJSONArray("deformers")==null?new JSONArray():validated.getJSONArray("deformers"),allowed);JSONArray list=validated.getJSONArray("layers");
    if(sel<0||sel>=list.length())throw new IOException("Invalid selected layer");restored=readOrganization(m,list);
    for(int i=0;i<list.length();i++){if(closed)throw new InterruptedIOException("ยกเลิก");JSONObject l=list.getJSONObject(i);a.add(l);b.add(bitmap(l.getString("png")));}
   }catch(InterruptedIOException e){outcome=DiagnosticLog.Outcome.CANCELLED;error="ยกเลิก";}catch(OutOfMemoryError e){outcome=DiagnosticLog.Outcome.OOM;error="RAM ไม่พอ · งานเดิมยังอยู่";}catch(Exception e){outcome=DiagnosticLog.Outcome.ERROR;error=e.getMessage()==null?"เปิด Draft ไม่ได้":e.getMessage();}
   log.job(ticket,DiagnosticLog.Event.RIG_DRAFT_OPEN,outcome,started,0,0);
   final String err=error,title=name,pr=parameter;final int index=sel,loadedVersion=version;final long loadedBase=base;final double ep=end;final LinkedHashMap<String,LayerOrganization> loadedOrg=restored;final JSONArray loadedGraph=graph,loadedCustom=custom;
   runOnUiThread(()->{if(closed||err!=null){for(Bitmap image:b)image.recycle();if(!closed){busy=false;updateDraftStatus();msg(err);}return;}
    for(Bitmap old:textures)old.recycle();layers.clear();textures.clear();organization.clear();organization.putAll(loadedOrg);layers.addAll(a);textures.addAll(b);sequence=layers.size()+1;selected=index;meshVersion=loadedVersion;deformers=loadedGraph;customParameters=loadedCustom;history.clear();draftId=rev.id;draftName=title;draftRevision=rev.number;draftBase=loadedBase;sourceId=null;dirty=true;draftDirty=recovering;recoverySaved=recovering;busy=false;
    rebuild();if(param!=null)param.setSelection(Math.max(0,Arrays.asList(parameterOptions()).indexOf(pr)));if(endpoint!=null)refreshKeyChoices(ep);stage.invalidate();msg(recovering?"กู้คืน Autosave แล้ว · บันทึกเป็น Revision ใหม่เมื่อพร้อม":"เปิด Rig Draft v"+rev.number+" แล้ว");
   });
  });
 }
 private void indexedCopyDialog(){
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(16),0,dp(16),0);
  form.addView(label("แปลงเฉพาะ body / neck / accessory ที่ไม่มี Keyform, Mask หรือ Physics เป็น Indexed Mesh ตัดช่องโปร่งใส · สำเนาเดิมไม่เปลี่ยน"));
  EditText name=field(form,"ชื่อโมเดล","Indexed Avatar"),rights=field(form,"ที่มา / สิทธิ์ของภาพทั้งหมด","");CheckBox agree=new CheckBox(this);agree.setText("ยืนยันสิทธิ์ใช้และดัดแปลงเชิงพาณิชย์");form.addView(agree);
  AlertDialog d=new AlertDialog.Builder(this).setTitle("สร้างโมเดล Indexed สำเนาใหม่").setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("สร้าง",null).create();
  d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{String note=rights.getText().toString().trim(),title=name.getText().toString().trim();if(!agree.isChecked()||note.length()<5||note.length()>2000||title.isEmpty()){msg("กรอกชื่อ ที่มา และยืนยันสิทธิ์");return;}d.dismiss();indexedCopy(title,note);}));d.show();
 }
 private void indexedCopy(String title,String rights){
  if(busy||layers.size()<5)return;stage.cancelDrag();busy=true;status.setText("กำลังสร้าง Indexed Mesh ทีละชิ้น");
  final ArrayList<JSONObject> src=new ArrayList<>(layers);final ArrayList<Bitmap> images=new ArrayList<>(textures);final int targetVersion=Math.max(4,meshVersion);final HashSet<String> lockedIds=new HashSet<>();for(JSONObject l:src)if(org(l).locked)lockedIds.add(l.optString("id"));
  worker.execute(()->{String id=null,error=null;int before=0,after=0,changedCount=0;
   try{
    HashSet<String> maskIds=new HashSet<>();for(JSONObject a:src)if(a.has("mask")){maskIds.add(a.getString("id"));maskIds.add(a.getString("mask"));}
    JSONArray list=new JSONArray();for(int i=0;i<src.size();i++){
     if(closed)throw new InterruptedIOException("ยกเลิก");JSONObject l=new JSONObject(src.get(i).toString());if(l.has("mesh")){int count=MeshPack.readIndexed(l.getJSONObject("mesh")).uv.length/2;before+=count;after+=count;list.put(l);continue;}int g=l.getInt("grid"),old=(g+1)*(g+1);before+=old;
     int kept=old;String k=l.optString("kind");JSONArray keys=l.optJSONArray("keyforms");
     if(Arrays.asList("body","neck","accessory").contains(k)&&!l.has("deformer")&&!lockedIds.contains(l.optString("id"))&&!maskIds.contains(l.optString("id"))&&!l.has("physics")&&(keys==null||keys.length()==0)){
      Bitmap image=images.get(i);int w=image.getWidth(),h=image.getHeight();boolean[] cells=new boolean[g*g];int[] row=new int[w];
      boolean any=false;for(int y=0;y<h;y++){if(closed)throw new InterruptedIOException("ยกเลิก");image.getPixels(row,0,w,0,y,w,1);
       for(int x=0;x<w;x++)if((row[x]>>>24)!=0){any=true;int x0=Math.max(0,(x-1)*g/w),x1=Math.min(g-1,(x+1)*g/w),y0=Math.max(0,(y-1)*g/h),y1=Math.min(g-1,(y+1)*g/h);for(int cy=y0;cy<=y1;cy++)for(int cx=x0;cx<=x1;cx++)cells[cy*g+cx]=true;}}
      if(any){IndexedMesh m=IndexedMesh.trim(g,cells);if(m.uv.length/2<old||m.triangles.length<g*g*6){l.put("mesh",MeshPack.indexedJson(m));l.remove("grid");kept=m.uv.length/2;changedCount++;}}
     }after+=kept;list.put(l);
    }
    if(changedCount==0)throw new IOException("ไม่มีช่องโปร่งใสที่ตัดได้ในชิ้นส่วนที่รองรับ");
    if(closed)throw new InterruptedIOException("ยกเลิก");
    id=ModelLibrary.storeMesh(this,title,withGraph(new JSONObject().put("version",targetVersion).put("layers",list),targetVersion).toString(),rights);
   }catch(OutOfMemoryError e){error="RAM ไม่พอ";}catch(Exception e){error=e.getMessage()==null?"สร้างสำเนาไม่สำเร็จ":e.getMessage();}
   final String saved=id,err=error;final int b=before,a=after,count=changedCount;
   runOnUiThread(()->{if(closed)return;busy=false;updateDraftStatus();if(err!=null){msg(err);return;}new AlertDialog.Builder(this).setTitle("สร้างสำเนา V"+targetVersion+" แล้ว").setMessage(saved+"\n"+count+" ชิ้น · Vertex "+b+" → "+a+"\nโมเดลต้นฉบับและ Draft ยังอยู่ · เปิดสำเนาใน Studio หรือ Model Editor").setPositiveButton("ตกลง",null).show();});
  });
 }
 private void saveDialog(){
  if(layers.size()<5){msg("ต้องมีอย่างน้อย 5 ชิ้น");return;}
  LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(16),0,dp(16),0);EditText name=field(form,"ชื่อโมเดลใหม่","My Avatar");EditText rights=field(form,"ที่มา / สิทธิ์ของภาพทั้งหมด","");CheckBox agree=new CheckBox(this);agree.setText("ยืนยันสิทธิ์ใช้และดัดแปลงเชิงพาณิชย์");form.addView(agree);
  AlertDialog d=new AlertDialog.Builder(this).setTitle("บันทึกสำเนาใหม่").setView(form).setNegativeButton("ยกเลิก",null).setPositiveButton("บันทึก",null).create();d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{String note=rights.getText().toString().trim(),title=name.getText().toString().trim();if(!agree.isChecked()||note.length()<5||note.length()>2000||title.isEmpty()){msg("กรอกชื่อ ที่มา และยืนยันสิทธิ์");return;}d.dismiss();save(title,note);}));d.show();
 }
 private void save(String title,String note){stage.cancelDrag();busy=true;status.setText("กำลังตรวจสอบแพ็ก");final String raw;try{JSONObject data=new JSONObject();data.put("version",meshVersion);JSONArray list=new JSONArray();for(JSONObject l:layers)list.put(l);data.put("layers",list);withGraph(data,meshVersion);raw=data.toString();}catch(Exception e){busy=false;problem(e);return;}
  worker.execute(()->{String id=null,err=null;try{id=ModelLibrary.storeMesh(this,title,raw,note);}catch(Exception e){err=e.getMessage()==null?"บันทึกไม่ได้":e.getMessage();}final String saved=id,error=err;runOnUiThread(()->{if(closed)return;busy=false;if(error!=null){status.setText("ตรวจสอบไม่ผ่าน · แก้ไขได้");msg(error);return;}dirty=false;setResult(RESULT_OK,new Intent().putExtra("model",saved));finish();});});
 }
 private void leave(){if(busy)return;if(!dirty||(!draftDirty&&draftId!=null)){finish();return;}new AlertDialog.Builder(this).setTitle("ออกจาก Model Editor?").setMessage("บันทึก Draft เพื่อกลับมาทำต่อได้ · หากออกโดยไม่บันทึกเพิ่ม ไฟล์ Autosave ที่มีอยู่ยังคงอยู่").setNegativeButton("แก้ไขต่อ",null).setNeutralButton("ออกโดยไม่บันทึกเพิ่ม",(d,v)->finish()).setPositiveButton("บันทึก Draft แล้วออก",(d,v)->saveDraft(true)).show();}
 @Override public void onBackPressed(){leave();}
 @Override protected void onDestroy(){closed=true;recoveryHandler.removeCallbacks(recoveryTask);history.clear();closePose();ArrayList<Bitmap> release=new ArrayList<>(textures);textures.clear();worker.execute(()->{for(Bitmap b:release)if(!b.isRecycled())b.recycle();});worker.shutdown();super.onDestroy();}
}
