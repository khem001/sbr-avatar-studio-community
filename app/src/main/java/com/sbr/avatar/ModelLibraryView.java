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
 interface Actions{void select(String id);void studio();void requestIkiImport();void openProject(String id);}
 private final Activity activity;private final Actions actions;private final SharedPreferences prefs;private final ThumbnailCache thumbnails;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final ArrayList<Item> items=new ArrayList<>();private final ArrayList<Project> projects=new ArrayList<>();
 private final LinearLayout grid,projectList;private final TextView stats;private final EditText search;private final Spinner sort;private final Button mode;private final Button[] tabs=new Button[4];
 private final Map<String,LinearLayout> visibleCards=new HashMap<>();
 private final String selected;private int width,tab;private volatile boolean closed,foreground;private boolean ready,capturing,thumbnailsSuspended;private int page=0;private volatile long thumbEpoch;private List<String> thumbPage=Collections.emptyList();private volatile long captureEpoch;private AlertDialog captureDialog;private boolean list;private final Set<String> favorites,hidden;
 private static final class Project{final String id,name;final long revision,modified;Project(String id,String name,long revision,long modified){this.id=id;this.name=name;this.revision=revision;this.modified=modified;}}
 private static final class Item{String id,label,format,hiddenKey;long modified;Bitmap thumb;String key;}
 ModelLibraryView(Activity a,String selected,int width,Actions actions){
  super(a);activity=a;this.actions=actions;this.selected=selected;this.width=width;prefs=a.getSharedPreferences("avatar_library",0);thumbnails=new ThumbnailCache(a.getCacheDir());favorites=new HashSet<>(prefs.getStringSet("favorites",Collections.emptySet()));hidden=new HashSet<>(prefs.getStringSet("hiddenModels",Collections.emptySet()));list=prefs.getBoolean("list",false);tab=LibraryQuery.restoreTab(prefs.getInt("tab",0),0);
  setOrientation(VERTICAL);
  LinearLayout header=column();header.setBackground(StudioStyle.shape(a,StudioLayout.WHITE,16,StudioLayout.LINE));header.setPadding(dp(14),dp(12),dp(14),dp(12));addView(header);
  stats=label("กำลังอ่านคลังในเครื่อง",13,false);header.addView(stats);
  LinearLayout tabBar=new LinearLayout(a);String[] names={"โมเดล","โปรเจกต์","โปรด","ซ่อน"};for(int i=0;i<tabs.length;i++){final int n=i;tabs[i]=button(names[i],i==tab,()->{tab=n;page=0;prefs.edit().putInt("tab",n).apply();refreshTabs();redraw();});tabBar.addView(tabs[i],new LayoutParams(0,-2,1));}header.addView(tabBar);
  Button importModel=button("นำเข้าโมเดล",false,actions::requestIkiImport);header.addView(importModel);
  search=new EditText(a);search.setSingleLine(true);search.setTextSize(14);search.setHint("ค้นหาชื่อโมเดลหรือชนิดไฟล์");header.addView(search);
  LinearLayout controls=new LinearLayout(a);
  sort=new Spinner(a);sort.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,new String[]{"ชื่อ A–Z","แก้ไขล่าสุด"}));controls.addView(sort,new LayoutParams(0,-2,1));mode=button(list?"แบบตาราง":"แบบรายการ",false,()->{});mode.setOnClickListener(v->{list=!list;prefs.edit().putBoolean("list",list).apply();mode.setText(list?"แบบตาราง":"แบบรายการ");redraw();});controls.addView(mode);header.addView(controls);
  grid=column();grid.setPadding(0,dp(8),0,dp(8));addView(grid,new LayoutParams(-1,-2));projectList=column();projectList.setPadding(0,dp(8),0,dp(8));addView(projectList,new LayoutParams(-1,-2));refreshTabs();
  search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int count,int after){}public void onTextChanged(CharSequence s,int st,int before,int count){page=0;redraw();}public void afterTextChanged(Editable e){}});
  AdapterView.OnItemSelectedListener listener=new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?> p,View v,int i,long id){page=0;redraw();}};sort.setOnItemSelectedListener(listener);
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
    Item item=new Item();item.id=id;item.label=HubModelSlot.valid(id)?"งาน Hub · "+id.substring(8,16):ModelLibrary.label(id);item.format="IKI";
    try{item.hiddenKey=LibraryQuery.hiddenKey(id,ModelLibrary.runtimeRightsHash(activity,id));}catch(Exception ignored){}
    try{item.modified=ModelLibrary.modified(activity,id);}catch(Exception ignored){}
    loaded.add(item);
   }
   CreatorProjectStore images=new CreatorProjectStore(new File(activity.getFilesDir(),"creator-projects-v1"));
   for(CreatorProjectStore.Revision row:images.projects()){if(Thread.currentThread().isInterrupted()){release(loaded);return;}try{drafts.add(new Project(row.id,ImageProjectArchive.title(row.file),row.number,row.file.lastModified()));}catch(Exception ignored){}}
  }catch(Exception|OutOfMemoryError ignored){}
  activity.runOnUiThread(()->{if(closed){release(loaded);return;}items.addAll(loaded);projects.addAll(drafts);projects.sort(Comparator.comparingLong((Project x)->x.modified).reversed());ready=true;redraw();});
 }
 private void refreshTabs(){for(int i=0;i<tabs.length;i++)StudioStyle.button(tabs[i],i==tab);grid.setVisibility(tab==1?GONE:VISIBLE);projectList.setVisibility(tab==1?VISIBLE:GONE);mode.setVisibility(tab==1?GONE:VISIBLE);search.setHint(tab==1?"ค้นหาชื่อโปรเจกต์":"ค้นหาชื่อโมเดลหรือชนิดไฟล์");}
 private void drawProjects(){
  projectList.removeAllViews();ArrayList<Project> visible=new ArrayList<>();String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);for(Project project:projects)if(project.name.toLowerCase(Locale.ROOT).contains(q))visible.add(project);if(sort.getSelectedItemPosition()!=1)visible.sort(Comparator.comparing(x->x.name,String.CASE_INSENSITIVE_ORDER));if(visible.isEmpty()){projectList.addView(label("ไม่พบโปรเจกต์ตามคำค้น",13,false));return;}
  int pages=LibraryQuery.pageCount(visible.size());page=LibraryQuery.page(page,visible.size());
  for(Project project:visible.subList(page*LibraryQuery.PAGE,Math.min(visible.size(),(page+1)*LibraryQuery.PAGE))){
   LinearLayout cell=new LinearLayout(activity);cell.setGravity(Gravity.CENTER_VERTICAL);cell.setPadding(dp(10),dp(8),dp(10),dp(8));cell.setBackground(StudioStyle.shape(activity,StudioLayout.WHITE,12,StudioLayout.LINE));
   LinearLayout info=column();info.addView(label(project.name,15,true));info.addView(label("Image Project · R"+project.revision+" · "+java.text.DateFormat.getDateTimeInstance().format(new Date(project.modified)),12,false));cell.addView(info,new LayoutParams(0,-2,1));
   cell.addView(button("เปิด",false,()->actions.openProject(project.id)));LayoutParams lp=new LayoutParams(-1,-2);lp.bottomMargin=dp(6);projectList.addView(cell,lp);
  }
  addPageNavigation(projectList,pages);
 }
 private void loadPage(List<Item> rows){
  List<String> ids=new ArrayList<>();for(Item item:rows)ids.add(item.id);
  if(ids.equals(thumbPage))return;
  thumbPage=ids;long epoch=++thumbEpoch;
  // Caller removes old ImageViews before releasing their bitmap references.
  for(Item item:items){if(item.thumb!=null&&!item.thumb.isRecycled())item.thumb.recycle();item.thumb=null;item.key=null;}
  if(rows.isEmpty())return;
  List<Item> requested=new ArrayList<>(rows);
  worker.execute(()->{
   for(Item target:requested){
    if(closed||epoch!=thumbEpoch||Thread.currentThread().isInterrupted())return;
    Item loaded=new Item();
    try{
     String hash=ModelLibrary.runtimeRightsHash(activity,target.id);
     loaded.key=ThumbnailKey.ofIki(hash);
     loaded.thumb=thumbnails.read(loaded.key);
     // Cache misses do not hash/parse the whole model or start a renderer.
     if(loaded.thumb!=null)verifiedModel(target.id,loaded.key);
    }catch(Exception|OutOfMemoryError ignored){
     if(loaded.thumb!=null)loaded.thumb.recycle();loaded.thumb=null;loaded.key=null;
    }
    activity.runOnUiThread(()->{
     if(closed||epoch!=thumbEpoch){if(loaded.thumb!=null)loaded.thumb.recycle();return;}
     target.thumb=loaded.thumb;target.key=loaded.key;
     // A decoded thumbnail changes only its own card, not the entire grid.
     LinearLayout card=visibleCards.get(target.id);if(card!=null)populateCard(card,target);
    });
   }
  });
 }
 private void redraw(){
  if(closed||!ready||thumbnailsSuspended)return;visibleCards.clear();if(tab==1){grid.removeAllViews();loadPage(Collections.emptyList());stats.setText("โปรเจกต์ในเครื่อง · "+projects.size());drawProjects();return;}grid.removeAllViews();ArrayList<Item> visible=new ArrayList<>();
  for(Item i:items)if(LibraryQuery.visibleInTab(tab,isHidden(i),favorites.contains(i.id),selected.equals(i.id))&&LibraryQuery.includes(i.label,i.format,favorites.contains(i.id),tab==2?LibraryQuery.FAVORITES:LibraryQuery.ALL,search.getText().toString()))visible.add(i);
  visible.sort(sort.getSelectedItemPosition()==1?Comparator.<Item>comparingLong(i->i.modified).reversed().thenComparing(i->i.label,String.CASE_INSENSITIVE_ORDER):Comparator.comparing(i->i.label,String.CASE_INSENSITIVE_ORDER));
  stats.setText((tab==3?"โมเดลที่ซ่อน ":tab==2?"รายการโปรด ":"โมเดล ")+visible.size()+" / "+items.size());
  if(visible.isEmpty()){loadPage(Collections.emptyList());grid.addView(label("ไม่พบโมเดลตามตัวกรอง",14,false));return;}
  int pages=LibraryQuery.pageCount(visible.size());page=LibraryQuery.page(page,visible.size());
  List<Item> shown=new ArrayList<>(visible.subList(page*LibraryQuery.PAGE,Math.min(visible.size(),(page+1)*LibraryQuery.PAGE)));loadPage(shown);
  int cols=WorkspaceDesign.libraryColumns(width,list);LinearLayout row=null;int index=0;
  for(Item item:shown){
   if(index%cols==0){row=new LinearLayout(activity);row.setGravity(Gravity.TOP);grid.addView(row);}
   LinearLayout cell=column();visibleCards.put(item.id,cell);populateCard(cell,item);
   LayoutParams lp=new LayoutParams(0,-2,1);lp.setMargins(dp(6),0,dp(6),dp(12));row.addView(cell,lp);index++;
  }
  if(row!=null&&index%cols!=0)for(int i=index%cols;i<cols;i++)row.addView(new View(activity),new LayoutParams(0,1,1));
  addPageNavigation(grid,pages);
 }
 private boolean isHidden(Item item){return item.hiddenKey!=null&&hidden.contains(item.hiddenKey);}
 private void modelOptions(Item item){
  if(closed||capturing)return;
  boolean archived=isHidden(item),active=selected.equals(item.id);
  ArrayList<String> names=new ArrayList<>();ArrayList<Runnable> runs=new ArrayList<>();
  if(item.key!=null){names.add(item.thumb!=null?"สร้างภาพย่อใหม่":"สร้างภาพย่อ");runs.add(()->capture(item));}
  names.add(archived?"แสดงในคลัง":"ซ่อนจากคลัง");
  runs.add(()->{
   if(closed||capturing)return;
   if(item.hiddenKey==null){Toast.makeText(activity,"ยังตรวจข้อมูลรุ่นของโมเดลไม่ได้",Toast.LENGTH_SHORT).show();return;}
   if(active&&!archived){Toast.makeText(activity,"ยกเลิกเลือกโมเดลก่อนซ่อน",Toast.LENGTH_SHORT).show();return;}
   if(archived)hidden.remove(item.hiddenKey);else hidden.add(item.hiddenKey);
   prefs.edit().putStringSet("hiddenModels",new HashSet<>(hidden)).apply();redraw();
  });
  new AlertDialog.Builder(activity).setTitle(item.label).setItems(names.toArray(new String[0]),(d,n)->runs.get(n).run()).setNegativeButton("ปิด",null).show();
 }
 private void populateCard(LinearLayout cell,Item item){
   cell.removeAllViews();cell.setPadding(dp(9),dp(9),dp(9),dp(9));boolean active=selected.equals(item.id);cell.setBackground(StudioStyle.shape(activity,active?StudioLayout.PALE:StudioLayout.WHITE,12,active?StudioLayout.PURPLE:StudioLayout.LINE));
   if(item.thumb!=null){ImageView iv=new ImageView(activity);iv.setImageBitmap(item.thumb);iv.setScaleType(ImageView.ScaleType.FIT_CENTER);iv.setContentDescription("ภาพเรนเดอร์โมเดล Iki จริง");iv.setBackground(StudioStyle.shape(activity,0xffe9e5f2,10,0));cell.addView(iv,new LayoutParams(-1,dp(list?104:154)));cell.addView(label("ภาพเรนเดอร์จริง · ท่ากลาง",11,false));}
   else{TextView placeholder=label(item.format+" · เปิด Studio เพื่อดูภาพ",13,false);placeholder.setGravity(Gravity.CENTER);placeholder.setBackground(StudioStyle.shape(activity,0xffe9e5f2,10,0));cell.addView(placeholder,new LayoutParams(-1,dp(64)));}
   cell.addView(label(item.label,15,true));cell.addView(label(item.format+(active?" · เลือกแล้ว":"")+(isHidden(item)?" · ซ่อนจากคลัง":""),12,false));
   cell.addView(label(item.modified>0?java.text.DateFormat.getDateTimeInstance().format(new Date(item.modified)):"โมเดลในตัวแอป",11,false));
   LinearLayout actionsRow=new LinearLayout(activity);Button select=button(active?"เปิด Studio":isHidden(item)?"แสดงในคลัง":"เลือก",active,active?actions::studio:isHidden(item)?()->{if(closed||capturing)return;hidden.remove(item.hiddenKey);prefs.edit().putStringSet("hiddenModels",new HashSet<>(hidden)).apply();redraw();}:()->actions.select(item.id));actionsRow.addView(select,new LayoutParams(0,-2,1));Button star=button(favorites.contains(item.id)?"★":"☆",false,()->{if(!favorites.add(item.id))favorites.remove(item.id);prefs.edit().putStringSet("favorites",new HashSet<>(favorites)).apply();redraw();});star.setContentDescription(favorites.contains(item.id)?"นำออกจากรายการโปรด":"เพิ่มในรายการโปรด");actionsRow.addView(star,new LayoutParams(dp(48),-2));
   Button more=button("⋯",false,()->modelOptions(item));more.setContentDescription("เครื่องมือโมเดล");more.setEnabled(!capturing);
   actionsRow.addView(more,new LayoutParams(dp(48),-2));cell.addView(actionsRow);
 }
 private void addPageNavigation(LinearLayout parent,int pages){
  if(pages>1){LinearLayout nav=new LinearLayout(activity);Button prev=button("ก่อนหน้า",false,()->{page--;redraw();});prev.setEnabled(page>0&&!capturing);nav.addView(prev,new LayoutParams(0,-2,1));TextView count=label((page+1)+" / "+pages,14,true);count.setGravity(Gravity.CENTER);nav.addView(count,new LayoutParams(0,-2,1));Button next=button("ถัดไป",false,()->{page++;redraw();});next.setEnabled(page+1<pages&&!capturing);nav.addView(next,new LayoutParams(0,-2,1));parent.addView(nav);}
 }
 private static void release(List<Item> list){for(Item item:list)if(item.thumb!=null&&!item.thumb.isRecycled())item.thumb.recycle();}
 private boolean studioIdle(){return !HubQueueService.running&&!AvatarService.studioOccupied()&&!BackgroundVoiceService.busy;}
 private boolean permit(long ticket){return !closed&&foreground&&captureEpoch==ticket&&studioIdle();}
 void resume(){foreground=true;if(thumbnailsSuspended){thumbnailsSuspended=false;redraw();}}
 void pause(){foreground=false;cancelCapture();}
 /** Hidden Activity: release only derived decoded thumbnails. Keep catalog,
  * tab, query, page, favorites and on-disk cache. Invalidate pending loads. */
 void suspendThumbnails(){
  if(closed||thumbnailsSuspended)return;
  thumbnailsSuspended=true;thumbEpoch++;thumbPage=Collections.emptyList();
  visibleCards.clear();grid.removeAllViews();
  for(Item item:items){if(item.thumb!=null&&!item.thumb.isRecycled())item.thumb.recycle();item.thumb=null;item.key=null;}
 }
 private File verifiedModel(String id,String key)throws Exception{
  File model=ModelLibrary.ikiFile(activity,id);
  String hash=ModelLibrary.runtimeRightsHash(activity,id);
  if(!key.equals(ThumbnailKey.ofIki(hash))||!hash.equals(MeshRevision.hashIkiFile(model))||!hash.equals(ModelLibrary.runtimeRightsHash(activity,id)))throw new java.io.IOException("Iki model changed");
  return model;
 }
 private void cancelCapture(){captureEpoch++;if(captureDialog!=null){AlertDialog d=captureDialog;captureDialog=null;d.dismiss();}}
 private void capture(Item item){
  if(closed||!foreground||capturing||item.key==null)return;
  if(!studioIdle()||AvatarService.presentationInUse()){Toast.makeText(activity,"ปิด Connect และ Studio ก่อนสร้างภาพย่อ",Toast.LENGTH_LONG).show();return;}
  capturing=true;long ticket=++captureEpoch;final long pageTicket=thumbEpoch;final String key=item.key;redraw();
  AlertDialog dialog=new AlertDialog.Builder(activity).setTitle(item.label).setMessage("กำลังเรนเดอร์โมเดล Iki จริง · ท่ากลาง").setNegativeButton("ยกเลิก",(d,w)->cancelCapture()).create();captureDialog=dialog;
  dialog.setOnDismissListener(d->{if(captureDialog==dialog)cancelCapture();});dialog.show();
  worker.execute(()->{Bitmap bitmap=null;String error=null;try{
   // Reuse the real native Iki capture path; local explicit action only.
   // Bound the existing worker permit for the complete private editor job.
   long deadline=SystemClock.elapsedRealtime()+60_000L;
   java.util.function.BooleanSupplier allowed=()->permit(ticket)&&pageTicket==thumbEpoch&&SystemClock.elapsedRealtime()<deadline;
   if(!allowed.getAsBoolean())throw new java.io.InterruptedIOException("Cancelled");
   File model=verifiedModel(item.id,key);
   if(!allowed.getAsBoolean())throw new java.io.InterruptedIOException("Cancelled");
   byte[] png=IkiRemoteEditor.preview(activity,model,new JSONObject(),true,allowed);
   if(!allowed.getAsBoolean())throw new java.io.InterruptedIOException("Cancelled");
   bitmap=LibraryThumbnail.decode(png,ThumbnailKey.SIDE);
   verifiedModel(item.id,key);
   if(!allowed.getAsBoolean())throw new java.io.InterruptedIOException("Cancelled");
   try{thumbnails.write(key,bitmap);}catch(Exception ignored){}
  }catch(Exception|OutOfMemoryError e){error="สร้างภาพย่อ Iki ไม่สำเร็จ · ตรวจโมเดลและ Renderer";}
  final Bitmap result=bitmap;final String failure=error;
  activity.runOnUiThread(()->{boolean accepted=permit(ticket)&&pageTicket==thumbEpoch&&failure==null&&result!=null;if(captureDialog==dialog){captureDialog=null;dialog.dismiss();}capturing=false;
   if(!accepted){if(result!=null)result.recycle();if(!closed&&permit(ticket)&&failure!=null)Toast.makeText(activity,failure,Toast.LENGTH_LONG).show();}
   else{Bitmap previous=item.thumb;item.thumb=result;LinearLayout card=visibleCards.get(item.id);if(card!=null)populateCard(card,item);if(previous!=null)previous.recycle();}
   if(!closed)redraw();
  });
  });
 }
 String query(){return search.getText().toString();}int selectedFilter(){return 0;}int selectedSort(){return sort.getSelectedItemPosition();}
 void restoreQuery(String q,int type,int order){search.setText(q);int restored=LibraryQuery.restoreTab(tab,type);if(restored!=tab){tab=restored;prefs.edit().putInt("tab",tab).apply();refreshTabs();}sort.setSelection(Math.max(0,Math.min(1,order)));redraw();}
 void resize(int available){if(width!=available){width=available;redraw();}}
 void close(){closed=true;thumbEpoch++;pause();worker.shutdownNow();visibleCards.clear();grid.removeAllViews();projectList.removeAllViews();for(Item item:items)if(item.thumb!=null&&!item.thumb.isRecycled())item.thumb.recycle();items.clear();projects.clear();}
}
