package com.sbr.avatar;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.File;
import org.json.*;

/** Real local model catalog; no network or background renderers. */
final class ModelLibraryView extends LinearLayout {
 interface Actions{void select(String id);void studio();void creator();void requestMeshImport();void replay();void openProject(String id,boolean rig);}
 private final Activity activity;private final Actions actions;private final SharedPreferences prefs;private final ThumbnailCache thumbnails;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final ArrayList<Item> items=new ArrayList<>();private final ArrayList<Project> projects=new ArrayList<>();
 private final LinearLayout grid,projectList,body,mainColumn,overview,controls;private final TextView stats,overviewCounts;private final EditText search;private final Spinner filter,sort;private final Button[] tabs=new Button[3];
 private final String selected;private int width,tab;private volatile boolean closed,foreground;private boolean ready,capturing;private int page=0;private volatile long thumbEpoch;private List<String> thumbPage=Collections.emptyList();private volatile long captureEpoch;private HubPosePreview localPreview;private AlertDialog captureDialog;private boolean list;private final Set<String> favorites;
 private static final class Project{final String id,name;final boolean rig;final long revision,modified;Project(String id,String name,boolean rig,long revision,long modified){this.id=id;this.name=name;this.rig=rig;this.revision=revision;this.modified=modified;}}
 private static final class Item{String id,label,format;long modified;int layers=-1;Bitmap thumb;boolean full;String key;}
 ModelLibraryView(Activity a,String selected,int width,Actions actions){
  super(a);activity=a;this.actions=actions;this.selected=selected;this.width=width;prefs=a.getSharedPreferences("avatar_library",0);thumbnails=new ThumbnailCache(a.getCacheDir());favorites=new HashSet<>(prefs.getStringSet("favorites",Collections.emptySet()));list=prefs.getBoolean("list",false);tab=Math.max(0,Math.min(2,prefs.getInt("tab",0)));
  setOrientation(VERTICAL);
  LinearLayout header=column();header.setBackground(StudioStyle.shape(a,StudioLayout.WHITE,16,StudioLayout.LINE));header.setPadding(dp(14),dp(12),dp(14),dp(12));addView(header);
  stats=label("กำลังอ่านคลังในเครื่อง",13,false);header.addView(stats);
  LinearLayout tabBar=new LinearLayout(a);String[] names={"โมเดลทั้งหมด","โปรเจกต์","รายการโปรด"};for(int i=0;i<3;i++){final int n=i;tabs[i]=button(names[i],i==tab,()->{tab=n;page=0;prefs.edit().putInt("tab",n).apply();refreshTabs();redraw();});tabBar.addView(tabs[i],new LayoutParams(0,-2,1));}header.addView(tabBar);
  LinearLayout shortcuts=new LinearLayout(a);shortcuts.addView(button("สร้างโปรเจกต์",true,actions::creator),new LayoutParams(0,-2,1));shortcuts.addView(button("นำเข้า Mesh",false,actions::requestMeshImport),new LayoutParams(0,-2,1));shortcuts.addView(button("Replay",false,actions::replay),new LayoutParams(0,-2,1));LayoutParams shortcutSize=new LayoutParams(-1,-2);shortcutSize.topMargin=dp(12);header.addView(shortcuts,shortcutSize);
  search=new EditText(a);search.setSingleLine(true);search.setTextSize(14);search.setHint("ค้นหาชื่อโมเดลหรือชนิดไฟล์");header.addView(search);
  controls=new LinearLayout(a);filter=new Spinner(a);filter.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,new String[]{"ทั้งหมด",BuildConfig.IKI_CREATOR_ENABLED?"Mesh / Iki":"Mesh","PNGTuber","SVG","รายการโปรด"}));controls.addView(filter,new LayoutParams(0,-2,1));
  sort=new Spinner(a);sort.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,new String[]{"ชื่อ A–Z","แก้ไขล่าสุด"}));controls.addView(sort,new LayoutParams(0,-2,1));Button mode=button(list?"Grid":"List",false,()->{});mode.setOnClickListener(v->{list=!list;prefs.edit().putBoolean("list",list).apply();mode.setText(list?"Grid":"List");redraw();});controls.addView(mode);header.addView(controls);
  body=new LinearLayout(a);mainColumn=column();grid=column();grid.setPadding(0,dp(8),0,dp(8));mainColumn.addView(grid);projectList=column();projectList.setPadding(0,dp(8),0,dp(8));mainColumn.addView(projectList);overview=column();overview.setPadding(dp(12),dp(12),dp(12),dp(12));overview.setBackground(StudioStyle.shape(a,StudioLayout.WHITE,14,StudioLayout.LINE));overview.addView(label("ภาพรวมคลัง",17,true));overviewCounts=label("กำลังอ่านข้อมูล",13,false);overview.addView(overviewCounts);addView(body);reflow();refreshTabs();
  search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int count,int after){}public void onTextChanged(CharSequence s,int st,int before,int count){page=0;redraw();}public void afterTextChanged(Editable e){}});
  AdapterView.OnItemSelectedListener listener=new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?> p,View v,int i,long id){page=0;redraw();}};filter.setOnItemSelectedListener(listener);sort.setOnItemSelectedListener(listener);
  worker.execute(this::load);
 }
 private int dp(int n){return StudioStyle.dp(activity,n);}
 private LinearLayout column(){LinearLayout l=new LinearLayout(activity);l.setOrientation(VERTICAL);return l;}
 private TextView label(String value,int size,boolean bold){TextView t=new TextView(activity);t.setText(value);t.setTextSize(size);t.setTextColor(bold?StudioLayout.INK:StudioLayout.MUTED);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);t.setPadding(0,dp(4),0,dp(4));return t;}
 private Button button(String title,boolean primary,Runnable run){Button b=new Button(activity);b.setText(title);StudioStyle.button(b,primary);b.setOnClickListener(v->run.run());return b;}
 private void load(){
  ArrayList<Item> loaded=new ArrayList<>();ArrayList<Project> drafts=new ArrayList<>();
  try{
   for(String id:ModelLibrary.ids(activity)){
    if(Thread.currentThread().isInterrupted()){release(loaded);return;}
    Item item=new Item();item.id=id;item.label=ModelLibrary.label(id);item.format=ModelLibrary.iki(id)?"IKI":ModelLibrary.largeMesh(id)?"SBR V2":ModelLibrary.mesh(id)?"SBR MESH":ModelLibrary.pngt(id)?"PNGTUBER":"SVG";
    try{item.modified=ModelLibrary.modified(activity,id);}catch(Exception ignored){}
    loaded.add(item);
   }
   CreatorProjectStore rigs=new CreatorProjectStore(new File(activity.getFilesDir(),"rig-drafts-v1"),RigDraftArchive.MAX_ARCHIVE,128L*1024*1024);
   for(CreatorProjectStore.Revision row:rigs.projects()){if(Thread.currentThread().isInterrupted()){release(loaded);return;}try{JSONObject meta=new JSONObject(RigDraftArchive.load(row.file).meta);drafts.add(new Project(row.id,meta.optString("name","Draft"),true,row.number,row.file.lastModified()));}catch(Exception ignored){}}
   CreatorProjectStore images=new CreatorProjectStore(new File(activity.getFilesDir(),"creator-projects-v1"));
   for(CreatorProjectStore.Revision row:images.projects()){if(Thread.currentThread().isInterrupted()){release(loaded);return;}try{drafts.add(new Project(row.id,ImageProjectArchive.title(row.file),false,row.number,row.file.lastModified()));}catch(Exception ignored){}}
  }catch(Exception|OutOfMemoryError ignored){}
  activity.runOnUiThread(()->{if(closed){release(loaded);return;}items.addAll(loaded);projects.addAll(drafts);projects.sort(Comparator.comparingLong((Project x)->x.modified).reversed());ready=true;redraw();drawProjects();});
 }
 private void reflow(){body.removeAllViews();body.setOrientation(VERTICAL);body.addView(mainColumn,new LayoutParams(-1,-2));}
 private void refreshTabs(){for(int i=0;i<tabs.length;i++)StudioStyle.button(tabs[i],i==tab);grid.setVisibility(tab==1?GONE:VISIBLE);projectList.setVisibility(tab==1?VISIBLE:GONE);filter.setVisibility(tab==0?VISIBLE:GONE);search.setHint(tab==1?"ค้นหาชื่อโปรเจกต์":"ค้นหาชื่อโมเดลหรือชนิดไฟล์");}
 private void drawOverview(){while(overview.getChildCount()>2)overview.removeViewAt(2);int favoriteCount=0;for(Item i:items)if(favorites.contains(i.id))favoriteCount++;overviewCounts.setText("โมเดลในคลัง  "+items.size()+"\nโปรเจกต์ที่อ่านได้  "+projects.size()+"\nรายการโปรด  "+favoriteCount);overview.addView(label("โปรเจกต์ล่าสุด",16,true));if(projects.isEmpty())overview.addView(label("ยังไม่มีโปรเจกต์ที่อ่านได้",12,false));for(int i=0;i<Math.min(4,projects.size());i++){Project project=projects.get(i);overview.addView(button(project.name+" · R"+project.revision,false,()->actions.openProject(project.id,project.rig)));}overview.addView(label("เครื่องมือด่วน",16,true));overview.addView(button("สร้าง / แก้ไขโปรเจกต์",true,actions::creator));overview.addView(button("นำเข้าไฟล์ Mesh",false,actions::requestMeshImport));overview.addView(button("Replay / Time-lapse",false,actions::replay));}
 private void drawProjects(){
  projectList.removeAllViews();ArrayList<Project> visible=new ArrayList<>();String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);for(Project project:projects)if(project.name.toLowerCase(Locale.ROOT).contains(q))visible.add(project);if(sort.getSelectedItemPosition()!=1)visible.sort(Comparator.comparing(x->x.name,String.CASE_INSENSITIVE_ORDER));if(visible.isEmpty()){projectList.addView(label("ไม่พบโปรเจกต์ตามคำค้น",13,false));return;}
  for(Project project:visible){
   LinearLayout cell=new LinearLayout(activity);cell.setGravity(Gravity.CENTER_VERTICAL);cell.setPadding(dp(10),dp(8),dp(10),dp(8));cell.setBackground(StudioStyle.shape(activity,StudioLayout.WHITE,12,StudioLayout.LINE));
   LinearLayout info=column();info.addView(label(project.name,15,true));info.addView(label((project.rig?"Rig Draft":"Image Project")+" · R"+project.revision+" · "+java.text.DateFormat.getDateTimeInstance().format(new Date(project.modified)),12,false));cell.addView(info,new LayoutParams(0,-2,1));
   cell.addView(button("เปิด",false,()->actions.openProject(project.id,project.rig)));LayoutParams lp=new LayoutParams(-1,-2);lp.bottomMargin=dp(6);projectList.addView(cell,lp);
  }

 }
 private void loadPage(List<Item> rows){
  List<String> ids=new ArrayList<>();for(Item item:rows)ids.add(item.id);
  if(ids.equals(thumbPage))return;
  thumbPage=ids;long epoch=++thumbEpoch;
  // Caller removes old ImageViews before releasing their bitmap references.
  for(Item item:items){if(item.thumb!=null&&!item.thumb.isRecycled())item.thumb.recycle();item.thumb=null;item.key=null;item.full=false;item.layers=-1;}
  if(rows.isEmpty())return;
  List<Item> requested=new ArrayList<>(rows);
  worker.execute(()->{
   for(Item target:requested){
    if(closed||epoch!=thumbEpoch||Thread.currentThread().isInterrupted())return;
    Item loaded=new Item();
    try{
     JSONArray layers=null;
     if(ModelLibrary.custom(target.id)&&ModelLibrary.mesh(target.id)){
      String normalized=ModelLibrary.editableMesh(activity,target.id);layers=new JSONObject(normalized).getJSONArray("layers");
      loaded.layers=layers.length();loaded.key=ThumbnailKey.of(normalized);loaded.thumb=thumbnails.read(loaded.key);loaded.full=loaded.thumb!=null;
     }
     if(loaded.thumb==null){byte[] png=ModelLibrary.libraryPng(activity,target.id,layers);if(png!=null)loaded.thumb=LibraryThumbnail.decode(png,128);}
    }catch(Exception|OutOfMemoryError ignored){}
    activity.runOnUiThread(()->{
     if(closed||epoch!=thumbEpoch){if(loaded.thumb!=null)loaded.thumb.recycle();return;}
     target.thumb=loaded.thumb;target.key=loaded.key;target.layers=loaded.layers;target.full=loaded.full;
     redraw();
    });
   }
  });
 }
 private void redraw(){
  if(closed||!ready)return;if(tab==1){grid.removeAllViews();loadPage(Collections.emptyList());stats.setText("โปรเจกต์ในเครื่อง · "+projects.size());drawProjects();return;}grid.removeAllViews();ArrayList<Item> visible=new ArrayList<>();
  for(Item i:items)if((tab!=2||favorites.contains(i.id))&&LibraryQuery.includes(i.label,i.format,favorites.contains(i.id),tab==2?LibraryQuery.FAVORITES:filter.getSelectedItemPosition(),search.getText().toString()))visible.add(i);
  visible.sort(sort.getSelectedItemPosition()==1?Comparator.<Item>comparingLong(i->i.modified).reversed().thenComparing(i->i.label,String.CASE_INSENSITIVE_ORDER):Comparator.comparing(i->i.label,String.CASE_INSENSITIVE_ORDER));
  stats.setText("โมเดล "+items.size()+" · โปรเจกต์ที่อ่านได้ "+projects.size()+" · แสดง "+visible.size());
  if(visible.isEmpty()){loadPage(Collections.emptyList());grid.addView(label("ไม่พบโมเดลตามตัวกรอง",14,false));return;}
  int pages=LibraryQuery.pageCount(visible.size());page=LibraryQuery.page(page,visible.size());
  List<Item> shown=new ArrayList<>(visible.subList(page*LibraryQuery.PAGE,Math.min(visible.size(),(page+1)*LibraryQuery.PAGE)));loadPage(shown);
  int cols=WorkspaceDesign.libraryColumns(width,list);LinearLayout row=null;int index=0;
  for(Item item:shown){
   if(index%cols==0){row=new LinearLayout(activity);row.setGravity(Gravity.TOP);grid.addView(row);}
   LinearLayout cell=column();cell.setPadding(dp(9),dp(9),dp(9),dp(9));boolean active=selected.equals(item.id);cell.setBackground(StudioStyle.shape(activity,active?StudioLayout.PALE:StudioLayout.WHITE,12,active?StudioLayout.PURPLE:StudioLayout.LINE));
   if(item.thumb!=null){ImageView iv=new ImageView(activity);iv.setImageBitmap(item.thumb);iv.setScaleType(ImageView.ScaleType.FIT_CENTER);iv.setContentDescription(item.full?"ภาพเรนเดอร์โมเดลจริง":item.format.equals("SBR MESH")?"ภาพชิ้นส่วนจริง":"ภาพ PNG จริง");iv.setBackground(StudioStyle.shape(activity,0xffe9e5f2,10,0));cell.addView(iv,new LayoutParams(-1,dp(list?104:154)));cell.addView(label(item.full?"ภาพเรนเดอร์จริง · ท่ากลาง":item.format.equals("SBR MESH")?"ภาพชิ้นส่วน · ไม่ใช่ภาพเรนเดอร์":"ภาพสีหน้าปกติ",11,false));}
   else{TextView placeholder=label(item.format+" · เปิด Studio เพื่อดูภาพ",13,false);placeholder.setGravity(Gravity.CENTER);placeholder.setBackground(StudioStyle.shape(activity,0xffe9e5f2,10,0));cell.addView(placeholder,new LayoutParams(-1,dp(64)));}
   cell.addView(label(item.label,15,true));cell.addView(label(item.format+(item.layers>=0?" · "+item.layers+" layers":"")+(active?" · เลือกแล้ว":""),12,false));
   cell.addView(label(item.modified>0?java.text.DateFormat.getDateTimeInstance().format(new Date(item.modified)):"โมเดลในตัวแอป",11,false));
   LinearLayout actionsRow=new LinearLayout(activity);Button select=button(active?"เปิด Studio":"เลือก",active,active?actions::studio:()->actions.select(item.id));actionsRow.addView(select,new LayoutParams(0,-2,1));Button star=button(favorites.contains(item.id)?"★":"☆",false,()->{if(!favorites.add(item.id))favorites.remove(item.id);prefs.edit().putStringSet("favorites",new HashSet<>(favorites)).apply();redraw();});star.setContentDescription("สลับรายการโปรด");actionsRow.addView(star,new LayoutParams(dp(48),-2));cell.addView(actionsRow);
   if(item.key!=null){Button render=button(item.full?"สร้างภาพย่อใหม่":"สร้างภาพย่อเต็มตัว",false,()->capture(item));render.setEnabled(!capturing);cell.addView(render);}
   LayoutParams lp=new LayoutParams(0,-2,1);lp.setMargins(dp(6),0,dp(6),dp(12));row.addView(cell,lp);index++;
  }
  if(row!=null&&index%cols!=0)for(int i=index%cols;i<cols;i++)row.addView(new View(activity),new LayoutParams(0,1,1));
  if(pages>1){LinearLayout nav=new LinearLayout(activity);Button prev=button("ก่อนหน้า",false,()->{page--;redraw();});prev.setEnabled(page>0&&!capturing);nav.addView(prev,new LayoutParams(0,-2,1));TextView count=label((page+1)+" / "+pages,14,true);count.setGravity(Gravity.CENTER);nav.addView(count,new LayoutParams(0,-2,1));Button next=button("ถัดไป",false,()->{page++;redraw();});next.setEnabled(page+1<pages&&!capturing);nav.addView(next,new LayoutParams(0,-2,1));grid.addView(nav);}
 }
 private static void release(List<Item> list){for(Item item:list)if(item.thumb!=null&&!item.thumb.isRecycled())item.thumb.recycle();}
 private boolean studioIdle(){return !HubQueueService.running&&!AvatarService.running&&!AvatarService.streamFinalizing&&!BackgroundVoiceService.busy;}
 private boolean permit(long ticket){return !closed&&foreground&&captureEpoch==ticket&&studioIdle();}
 void resume(){foreground=true;}
 void pause(){foreground=false;cancelCapture();}
 private void cancelCapture(){captureEpoch++;if(localPreview!=null){localPreview.detach();localPreview=null;}if(captureDialog!=null){AlertDialog d=captureDialog;captureDialog=null;d.dismiss();}}
 private void capture(Item item){
  if(closed||!foreground||capturing||item.key==null)return;
  if(!studioIdle()){Toast.makeText(activity,"ปิด Connect และ Studio ก่อนสร้างภาพย่อ",Toast.LENGTH_LONG).show();return;}
  capturing=true;long ticket=++captureEpoch;final long pageTicket=thumbEpoch;redraw();
  FrameLayout host=new FrameLayout(activity);host.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(300)));LinearLayout wrapper=column();TextView status=label("กำลังเรนเดอร์โมเดลจริง · ท่ากลาง",14,false);wrapper.addView(status);wrapper.addView(host);
  HubPosePreview renderer=new HubPosePreview(activity,host);localPreview=renderer;renderer.attachLocal();
  AlertDialog dialog=new AlertDialog.Builder(activity).setTitle(item.label).setView(wrapper).setNegativeButton("ยกเลิก",(d,w)->cancelCapture()).create();captureDialog=dialog;
  dialog.setOnDismissListener(d->{if(captureDialog==dialog)cancelCapture();});dialog.show();
  worker.execute(()->{Bitmap bitmap=null;String error=null;try{
   String mesh=ModelLibrary.editableMesh(activity,item.id);String key=ThumbnailKey.of(mesh);if(!key.equals(item.key)||!permit(ticket))throw new java.io.IOException("โมเดลเปลี่ยนหรือยกเลิก");
   byte[] png=renderer.captureLocal(ModelLibrary.benchmarkHtml(activity,mesh),HubPreviewContract.command(new JSONObject(),mesh),false,()->permit(ticket));
   if(!permit(ticket))throw new java.io.IOException("ยกเลิก");
   bitmap=LibraryThumbnail.decode(png,ThumbnailKey.SIDE);
   if(!key.equals(ThumbnailKey.of(ModelLibrary.editableMesh(activity,item.id)))||!permit(ticket))throw new java.io.IOException("โมเดลเปลี่ยนหรือยกเลิก");
   try{thumbnails.write(key,bitmap);}catch(Exception ignored){}
  }catch(Exception|OutOfMemoryError e){error="สร้างภาพย่อไม่สำเร็จ · ตรวจ Renderer และอุณหภูมิ";}
  final Bitmap result=bitmap;final String failure=error;
  activity.runOnUiThread(()->{boolean accepted=permit(ticket)&&pageTicket==thumbEpoch&&failure==null&&result!=null;if(captureDialog==dialog){captureDialog=null;dialog.dismiss();}if(localPreview==renderer){renderer.detach();localPreview=null;}capturing=false;
   if(!accepted){if(result!=null)result.recycle();if(!closed&&permit(ticket)&&failure!=null)Toast.makeText(activity,failure,Toast.LENGTH_LONG).show();}
   else{Bitmap previous=item.thumb;item.thumb=result;item.full=true;redraw();if(previous!=null)previous.recycle();}
   if(!closed)redraw();
  });
  });
 }
 String query(){return search.getText().toString();}int selectedFilter(){return filter.getSelectedItemPosition();}int selectedSort(){return sort.getSelectedItemPosition();}
 void restoreQuery(String q,int type,int order){search.setText(q);filter.setSelection(Math.max(0,Math.min(4,type)));sort.setSelection(Math.max(0,Math.min(1,order)));}
 void resize(int available){if(width!=available){width=available;reflow();redraw();}}
 void close(){closed=true;thumbEpoch++;pause();worker.shutdownNow();grid.removeAllViews();projectList.removeAllViews();for(Item item:items)if(item.thumb!=null&&!item.thumb.isRecycled())item.thumb.recycle();items.clear();projects.clear();}
}
