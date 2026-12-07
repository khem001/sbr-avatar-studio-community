package com.sbr.avatar;
import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Native inspector reads immutable library data and saved visual history on one worker.
 * Only preview display preferences are editable here; authored mesh edits use Model Editor.
 */
final class StudioInspector extends LinearLayout {
 interface Actions {void applyDisplay();void edit(int layer);void replay(String id);}
 private final Activity activity;private final String model,key;private final Actions actions;private final SharedPreferences prefs;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final TextView display,modelInfo,details;private final LinearLayout layerRows,history,expressionRow;private final Button[] tabs=new Button[2];private final LinearLayout properties,layers;
 private final ArrayList<Bitmap> owned=new ArrayList<>();private final ArrayList<Layer> layerData=new ArrayList<>();private int page,selection=-1;private volatile boolean closed;
 private static final int PAGE=8;
 private static final class Layer{String name,detail;Bitmap thumb;}
 private static final class Recent{String id,name;long revision,time;Bitmap thumb;}
 StudioInspector(Activity a,String model,Actions actions){
  super(a);activity=a;this.model=model;this.actions=actions;key=ModelDisplay.key(model,false);prefs=a.getSharedPreferences("avatar",0);
  setOrientation(VERTICAL);setPadding(dp(12),dp(12),dp(12),dp(12));StudioStyle.panel(this);
  addView(label("Layers & Properties",17,true));
  LinearLayout bar=new LinearLayout(a);String[] names={"Properties","Layers"};for(int i=0;i<2;i++){final int tab=i;tabs[i]=button(names[i],i==0,()->switchTab(tab));bar.addView(tabs[i],new LayoutParams(0,-2,1));}addView(bar);
  properties=column();layers=column();addView(properties);addView(layers);layers.setVisibility(GONE);
  modelInfo=label("กำลังอ่านข้อมูลโมเดล",13,false);properties.addView(modelInfo);
  display=label("",13,true);properties.addView(display);
  LinearLayout zoom=new LinearLayout(a);zoom.addView(button("−",false,()->changeZoom(-25)),new LayoutParams(0,-2,1));zoom.addView(button("100%",false,()->setZoom(100)),new LayoutParams(0,-2,1));zoom.addView(button("+",false,()->changeZoom(25)),new LayoutParams(0,-2,1));properties.addView(zoom);
  LinearLayout frames=new LinearLayout(a);String[] frameNames={"เต็มตัว","ครึ่งตัว","ช่วงอก","ใบหน้า"};for(int i=0;i<4;i++){final int n=i;Button b=button(frameNames[i],false,()->{prefs.edit().putInt(key+"frame",StudioProperties.frame(n)).putInt(key+"zoom",100).putInt(key+"x",0).putInt(key+"y",0).apply();apply();});b.setTextSize(11);b.setPadding(0,0,0,0);frames.addView(b,new LayoutParams(0,-2,1));}properties.addView(frames);
  properties.addView(button("คืนตำแหน่ง Preview",false,()->{prefs.edit().putInt(key+"x",0).putInt(key+"y",0).apply();apply();}));
  layerRows=column();layers.addView(layerRows);LinearLayout paging=new LinearLayout(a);paging.addView(button("ก่อนหน้า",false,()->{if(page>0){page--;drawLayers();}}),new LayoutParams(0,-2,1));paging.addView(button("ถัดไป",false,()->{if((page+1)*PAGE<layerData.size()){page++;drawLayers();}}),new LayoutParams(0,-2,1));layers.addView(paging);details=label("เลือกเลเยอร์เพื่อดูข้อมูล",13,false);layers.addView(details);if(ModelLibrary.custom(model)&&ModelLibrary.mesh(model))layers.addView(button("แก้ไขเลเยอร์ใน Model Editor",true,()->actions.edit(selection)));
  addView(label("ประวัติภาพล่าสุด · ทุกโปรเจกต์",16,true));history=column();addView(history);history.addView(label("กำลังอ่านภาพที่บันทึกในเครื่อง",12,false));
  expressionRow=column();addView(expressionRow);syncDisplay();worker.execute(this::load);
 }
 private int dp(int n){return StudioStyle.dp(activity,n);}
 private LinearLayout column(){LinearLayout l=new LinearLayout(activity);l.setOrientation(VERTICAL);return l;}
 private TextView label(String value,int size,boolean bold){TextView t=new TextView(activity);t.setText(value);t.setTextSize(size);t.setTextColor(bold?StudioLayout.INK:StudioLayout.MUTED);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);t.setPadding(dp(2),dp(5),dp(2),dp(5));return t;}
 private Button button(String title,boolean primary,Runnable action){Button b=new Button(activity);b.setText(title);StudioStyle.button(b,primary);b.setOnClickListener(v->action.run());return b;}
 private void switchTab(int tab){properties.setVisibility(tab==0?VISIBLE:GONE);layers.setVisibility(tab==1?VISIBLE:GONE);for(int i=0;i<2;i++)StudioStyle.button(tabs[i],i==tab);}
 void syncDisplay(){if(closed)return;String value=ModelDisplay.FRAME_LABELS[ModelDisplay.get(activity,key+"frame",0,0,3)]+" · "+ModelDisplay.get(activity,key+"zoom",100,50,350)+"%\nX "+ModelDisplay.get(activity,key+"x",0,-100,100)+" · Y "+ModelDisplay.get(activity,key+"y",0,-100,100);if(!value.contentEquals(display.getText()))display.setText(value);}
 private void apply(){syncDisplay();actions.applyDisplay();}
 private void changeZoom(int delta){setZoom(ModelDisplay.get(activity,key+"zoom",100,50,350)+delta);}
 private void setZoom(int value){prefs.edit().putInt(key+"zoom",StudioProperties.zoom(value)).apply();apply();}
 private ImageView picture(Bitmap bitmap,int side){ImageView iv=new ImageView(activity);iv.setImageBitmap(bitmap);iv.setScaleType(ImageView.ScaleType.FIT_CENTER);iv.setBackground(StudioStyle.shape(activity,StudioLayout.BG,8,StudioLayout.LINE));iv.setLayoutParams(new LayoutParams(dp(side),dp(side)));return iv;}
 private void drawLayers(){layerRows.removeAllViews();if(layerData.isEmpty()){layerRows.addView(label("ไม่มีข้อมูลเลเยอร์ Mesh ที่ตรวจสอบได้สำหรับโมเดลนี้",12,false));return;}int start=page*PAGE,end=Math.min(start+PAGE,layerData.size());layerRows.addView(label((start+1)+"–"+end+" / "+layerData.size()+" เลเยอร์",12,false));for(int i=start;i<end;i++){final int n=i;Layer l=layerData.get(i);LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(4),dp(4),dp(4),dp(4));row.setBackground(StudioStyle.shape(activity,n==selection?StudioLayout.PALE:StudioLayout.WHITE,8,n==selection?StudioLayout.PURPLE:StudioLayout.LINE));if(l.thumb!=null)row.addView(picture(l.thumb,40));TextView text=label(l.name,13,true);row.addView(text,new LayoutParams(0,-2,1));row.setOnClickListener(v->{selection=n;details.setText(l.detail);drawLayers();});row.setContentDescription("ดูข้อมูล "+l.name);LayoutParams lp=new LayoutParams(-1,-2);lp.bottomMargin=dp(4);layerRows.addView(row,lp);}}
 private void load(){
  ArrayList<Bitmap> bitmaps=new ArrayList<>();ArrayList<Layer> found=new ArrayList<>();ArrayList<Recent> recent=new ArrayList<>();ArrayList<Bitmap> expressions=new ArrayList<>();
  String info=ModelLibrary.label(model)+"\n"+(ModelLibrary.mesh(model)?"SBR Mesh":ModelLibrary.pngt(model)?"PNGTuber":"SVG");
  try{if(ModelLibrary.custom(model)&&ModelLibrary.mesh(model)){
   JSONObject mesh=new JSONObject(ModelLibrary.editableMesh(activity,model));JSONArray list=mesh.getJSONArray("layers");info+=" V"+mesh.getInt("version")+" · "+list.length()+" Layers";
   for(int i=0;i<list.length();i++){if(closed||Thread.currentThread().isInterrupted())break;JSONObject item=list.getJSONObject(i);Layer l=new Layer();l.name=item.optString("id",item.getString("kind"));l.detail=l.name+" · "+item.getString("kind")+"\n"+StudioProperties.bounds(item.getDouble("x"),item.getDouble("y"),item.getDouble("w"),item.getDouble("h"))+"\nOpacity "+Math.round(item.optDouble("opacity",1)*100)+"%";if(item.has("grid"))l.detail+=" · Grid "+item.getInt("grid")+"×"+item.getInt("grid");try{String png=item.getString("png");l.thumb=LibraryThumbnail.decode(Base64.getDecoder().decode(png.substring(PngLayer.PREFIX.length())),48);bitmaps.add(l.thumb);}catch(Exception ignored){}found.add(l);}
  }else if(ModelLibrary.pngt(model)){byte[][] png=ModelLibrary.expressionPngs(activity,model);for(byte[] bytes:png){if(closed)break;Bitmap b=LibraryThumbnail.decode(bytes,96);expressions.add(b);bitmaps.add(b);}}
  }catch(Exception|OutOfMemoryError e){info+="\nอ่านข้อมูลบางส่วนไม่สำเร็จ";}
  try{CreatorProjectStore store=new CreatorProjectStore(new File(activity.getFilesDir(),"rig-drafts-v1"),RigDraftArchive.MAX_ARCHIVE,128L*1024*1024);
   for(CreatorProjectStore.Revision row:store.projects()){if(closed)break;String name;try{name=new JSONObject(RigDraftArchive.load(row.file).meta).optString("name","Rig Draft");}catch(Exception e){continue;}for(Long revision:store.visualRevisions(row.id)){if(closed)break;Recent item=new Recent();item.id=row.id;item.name=name;item.revision=revision;item.time=store.visualModified(row.id,revision);recent.add(item);}}
   recent.sort(Comparator.comparingLong((Recent x)->x.time).reversed());while(recent.size()>4)recent.remove(recent.size()-1);
   Iterator<Recent> it=recent.iterator();while(it.hasNext()){Recent item=it.next();try{byte[] bytes=store.readVisual(item.id,item.revision);if(bytes==null){it.remove();continue;}item.thumb=LibraryThumbnail.decode(bytes,96);bitmaps.add(item.thumb);}catch(Exception e){it.remove();}}
  }catch(Exception|OutOfMemoryError ignored){}
  final String summary=info;activity.runOnUiThread(()->{if(closed){for(Bitmap b:bitmaps)if(!b.isRecycled())b.recycle();return;}owned.addAll(bitmaps);layerData.addAll(found);modelInfo.setText(summary);drawLayers();history.removeAllViews();if(recent.isEmpty())history.addView(label("ยังไม่มีภาพประวัติที่บันทึกไว้",12,false));for(Recent item:recent){if(item.thumb==null)continue;LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);row.addView(picture(item.thumb,56));row.addView(label(item.name+" · R"+item.revision+"\n"+java.text.DateFormat.getDateTimeInstance().format(new Date(item.time)),12,false),new LayoutParams(0,-2,1));row.setOnClickListener(v->actions.replay(item.id));history.addView(row);}
   if(expressions.size()==4){expressionRow.addView(label("ภาพสีหน้า PNGTuber ต้นฉบับ",15,true));String[] names={"ปกติ","หลับตา","พูด","พูด + หลับตา"};for(int i=0;i<4;i++){LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);row.addView(picture(expressions.get(i),56));row.addView(label(names[i],12,false));expressionRow.addView(row);}}
  });
 }
 void close(){closed=true;worker.shutdownNow();removeAllViews();for(Bitmap b:owned)if(!b.isRecycled())b.recycle();owned.clear();layerData.clear();}
}
