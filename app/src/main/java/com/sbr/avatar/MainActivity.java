package com.sbr.avatar;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.WebView;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int BG=StudioLayout.BG, INK=StudioLayout.INK, MUTED=StudioLayout.MUTED, WHITE=StudioLayout.WHITE, PURPLE=StudioLayout.PURPLE, PALE=StudioLayout.PALE, LINE=StudioLayout.LINE;
    private SharedPreferences prefs;
    private StudioInspector inspector;private ModelLibraryView catalog;private String libraryQuery="";private int libraryFilter,librarySort;private LinearLayout root, content, nav, shell;private ScrollView railScroll,pageScroll;private FrameLayout pageHost;private LinearLayout previewTools;private boolean fixedStudio;private TextView hubBadge,studioTask;private boolean wideRail,railCollapsed;private Button railToggle;
    private TextView state, modelTitle, permissions, streamInfo;private Button streamToggle;private static final int CAPTURE_REQUEST=61, EXPORT_STREAM=62;
    private Button start, stop, test, calibration, lockControl, hideControl, discordOpen, voiceStart, voiceStop, startBoth;
    private TextView gamingVoiceStatus;
    private Spinner gamingVoicePack;
    private WebView preview;private boolean studioWithOverlay=false,previewReleased=false;private LinearLayout previewHost;private TextView previewStatus;private long previewStarted;
    private ExpressionGallery expressionGallery;private int pendingExpression=-1;private final ArrayList<Button> expressionButtons=new ArrayList<>();private boolean demoPose=false, previewReady=false, resumed=false, previewBusy=false, previewProbePending=false; private float[] renderedPose=null;
    private int tab=StudioLayout.HOME;
    private TextView homeSession,homeConnection,homeVoice;
    private String previewModel="";
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService files=Executors.newSingleThreadExecutor();
    private boolean closed=false, fileBusy=false;
    private final Runnable refresh=new Runnable(){public void run(){if(closed)return;updateStatus();ui.postDelayed(this,500);}};
    private final Runnable animation=new Runnable(){public void run(){
        if(closed||!resumed||tab!=0||preview==null||!previewReady)return;
        if(AvatarService.running){
            float[] p=AvatarService.latestPose;
            if(p!=null&&p!=renderedPose&&!previewBusy&&previewModel.equals(AvatarService.activeModel)){
                StringBuilder js=new StringBuilder("window.setPose(");
                for(int i=0;i<p.length;i++){if(i>0)js.append(',');js.append(String.format(Locale.US,"%.3f",Float.isFinite(p[i])?p[i]:0f));}
                WebView target=preview;previewBusy=true;renderedPose=p;target.evaluateJavascript(js.append(')').toString(),result->{if(target==preview)previewBusy=false;});
            }
        }
        ui.postDelayed(this,100);
    }};
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable shape(int c,int radius,int stroke){return StudioStyle.shape(this,c,radius,stroke);}
    private TextView text(String value,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(value);t.setTextColor(color);t.setTextSize(size);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private void add(LinearLayout l,View v,int gap){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(gap);l.addView(v,p);}
    private void space(LinearLayout l,int h){l.addView(new View(this),new LinearLayout.LayoutParams(1,dp(h)));}
    private LinearLayout card(LinearLayout host){LinearLayout l=column();l.setPadding(dp(16),dp(16),dp(16),dp(16));l.setBackground(shape(WHITE,16,LINE));add(host,l,16);return l;}
    private void heading(LinearLayout l,String title,String sub){add(l,text(title,23,INK,true),4);add(l,text(sub,14,MUTED,false),16);}
    private Button button(String label,boolean primary,Runnable action){
        Button b=new Button(this);b.setText(label);StudioStyle.button(b,primary);b.setOnClickListener(v->action.run());return b;
    }
    private void action(LinearLayout l,String label,boolean primary,Runnable run){add(l,button(label,primary,run),8);}
    private LinearLayout advanced(LinearLayout host,String title){
        LinearLayout panel=column();panel.setVisibility(View.GONE);
        Button reveal=button(title+" +",false,()->{});reveal.setOnClickListener(v->{boolean opening=panel.getVisibility()!=View.VISIBLE;panel.setVisibility(opening?View.VISIBLE:View.GONE);reveal.setText(title+(opening?" −":" +"));});
        add(host,reveal,8);add(host,panel,0);return panel;
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);prefs=getSharedPreferences("avatar",MODE_PRIVATE);
        if(saved!=null){tab=saved.getInt("tab",StudioLayout.HOME);pendingRights=saved.getString("pendingRights","");libraryQuery=saved.getString("libraryQuery","");libraryFilter=saved.getInt("libraryFilter",0);librarySort=saved.getInt("librarySort",0);}
        root=column();root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,i)->{
            if(Build.VERSION.SDK_INT>=30){android.graphics.Insets z=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(z.left,z.top,z.right,z.bottom);}
            else v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(WHITE);getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        android.content.res.Configuration cfg=getResources().getConfiguration();wideRail=StudioLayout.rail(cfg.screenWidthDp,cfg.screenHeightDp);railCollapsed=prefs.getBoolean("studioRailCollapsed",false);
        LinearLayout header=row();header.setPadding(dp(16),dp(8),dp(16),dp(10));header.setBackgroundColor(WHITE);
        TextView brand=text(cfg.screenWidthDp<430?"SBR Avatar":"SBR Avatar Studio",20,INK,true);header.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        hubBadge=text("",11,MUTED,true);hubBadge.setPadding(dp(8),0,dp(8),0);header.addView(hubBadge);hubBadge.setOnClickListener(v->openHub());hubBadge.setVisibility(HubBootstrap.enabled()?View.VISIBLE:View.GONE);root.addView(header);
        shell=new LinearLayout(this);shell.setOrientation(wideRail?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);root.addView(shell,new LinearLayout.LayoutParams(-1,0,1));
        nav=wideRail?column():row();nav.setPadding(dp(8),dp(8),dp(8),dp(8));nav.setBackgroundColor(wideRail?StudioLayout.RAIL:WHITE);
        if(wideRail){railScroll=new ScrollView(this);railScroll.setFillViewport(true);railScroll.setBackgroundColor(StudioLayout.RAIL);railScroll.addView(nav,new ScrollView.LayoutParams(-1,-2));shell.addView(railScroll,new LinearLayout.LayoutParams(dp(StudioLayout.railWidth(railCollapsed)),-1));}
        pageScroll=new ScrollView(this);pageScroll.setFillViewport(true);content=column();content.setPadding(dp(16),dp(8),dp(16),dp(16));pageScroll.addView(content,new ScrollView.LayoutParams(-1,-2));pageHost=new FrameLayout(this);pageHost.addView(pageScroll,new FrameLayout.LayoutParams(-1,-1));shell.addView(pageHost,wideRail?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1));
        if(!wideRail){
            HorizontalScrollView mobileNav=new HorizontalScrollView(this);mobileNav.setFillViewport(true);mobileNav.setHorizontalScrollBarEnabled(false);
            mobileNav.addView(nav,new HorizontalScrollView.LayoutParams(-2,-2));shell.addView(mobileNav,new LinearLayout.LayoutParams(-1,-2));
        }
        setContentView(root);root.requestApplyInsets();showTab(tab);
    }
    private void showTab(int index){
        closeExpressionGallery();pendingExpression=-1;tab=StudioLayout.tab(index);homeSession=null;homeConnection=null;homeVoice=null;if(inspector!=null){inspector.close();inspector=null;}if(catalog!=null){libraryQuery=catalog.query();libraryFilter=catalog.selectedFilter();librarySort=catalog.selectedSort();catalog.close();catalog=null;}disposePreview();expressionButtons.clear();previewHost=null;previewTools=null;previewStatus=null;content.removeAllViews();studioTask=null;state=null;streamInfo=null;streamToggle=null;modelTitle=null;permissions=null;start=null;stop=null;test=null;calibration=null;lockControl=null;hideControl=null;discordOpen=null;voiceStart=null;voiceStop=null;startBoth=null;gamingVoiceStatus=null;gamingVoicePack=null;nav.removeAllViews();
        fixedStudio=wideRail&&tab==0&&!prefs.getBoolean("studioStream",false);
        if(fixedStudio&&content.getParent()!=pageHost){pageScroll.removeView(content);pageHost.removeView(pageScroll);pageHost.addView(content,new FrameLayout.LayoutParams(-1,-1));}
        else if(!fixedStudio&&content.getParent()!=pageScroll){pageHost.removeView(content);pageScroll.addView(content,new ScrollView.LayoutParams(-1,-2));pageHost.addView(pageScroll,new FrameLayout.LayoutParams(-1,-1));}
        renderNavigation();
        if(tab==0){if(prefs.getBoolean("studioStream",false))streamPage();else studio();}else if(tab==1)models();else if(tab==3)creator();else if(tab==StudioLayout.HOME)home();else settings();
        if(content.getParent() instanceof ScrollView)((ScrollView)content.getParent()).scrollTo(0,0);
        updateStatus();
    }
    private int workspaceWidth(){android.content.res.Configuration c=getResources().getConfiguration();return StudioLayout.available(c.screenWidthDp,c.screenHeightDp,railCollapsed);}
    private void renderNavigation(){
        nav.removeAllViews();
        if(wideRail){
            if(!railCollapsed){TextView brand=text("SBR / STUDIO",14,0xfff8f4ff,true);brand.setPadding(dp(8),dp(8),0,dp(12));nav.addView(brand);}
            railToggle=button(railCollapsed?"»":"«  ยุบเมนู",false,()->{railCollapsed=!railCollapsed;prefs.edit().putBoolean("studioRailCollapsed",railCollapsed).apply();railScroll.setLayoutParams(new LinearLayout.LayoutParams(dp(StudioLayout.railWidth(railCollapsed)),-1));renderNavigation();if(catalog!=null)catalog.resize(workspaceWidth());});
            StudioStyle.darkButton(railToggle,false);railToggle.setContentDescription(railCollapsed?"ขยายเมนู":"ยุบเมนู");add(nav,railToggle,10);
        }
        String[] names={"Home","Studio","Library","Creator","Record","ตั้งค่า"};
        int[] ids={10,0,1,2,7,3};
        for(int i=0;i<names.length;i++){
            final int kind=ids[i];boolean active=kind==StudioLayout.activeNav(tab,prefs.getBoolean("studioStream",false));
            Button b=button(wideRail&&railCollapsed?"":names[i],active,()->navigate(kind));
            int color=active?WHITE:wideRail?0xffe4dfee:MUTED;
            b.setBackground(StudioStyle.ripple(this,active?PURPLE:wideRail?StudioLayout.RAIL:WHITE,10,0));b.setTextColor(color);b.setSelected(active);b.setContentDescription(names[i]);b.setTextSize(wideRail?13:11);
            StudioNavIcon icon=new StudioNavIcon(kind,dp(22),color);
            if(wideRail&&!railCollapsed){b.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);b.setCompoundDrawables(icon,null,null,null);b.setCompoundDrawablePadding(dp(8));}
            else{b.setCompoundDrawables(null,icon,null,null);b.setGravity(Gravity.CENTER);b.setPadding(0,dp(8),0,dp(4));}
            LinearLayout.LayoutParams lp=wideRail?new LinearLayout.LayoutParams(-1,dp(48)):new LinearLayout.LayoutParams(dp(StudioLayout.mobileNavWidth(getResources().getConfiguration().screenWidthDp)),dp(60));lp.setMargins(dp(2),0,dp(2),wideRail?dp(6):0);nav.addView(b,lp);
        }
    }
    private void navigate(int kind){
        switch(kind){
            case 0:switchStudio(false);break;
            case 1:if(tab!=1)showTab(1);break;
            case 2:if(tab!=3)showTab(3);break;
            case 3:if(tab!=2)showTab(2);break;
            case 4:openSelectedEditor(EditorWorkspace.Tab.LAYERS);break;
            case 5:openImageCutout();break;
            case 6:openHub(true);break;
            case 7:switchStudio(true);break;
            case 8:openVoiceStudio();break;
            case 9:openHub();break;
            case 10:if(tab!=StudioLayout.HOME)showTab(StudioLayout.HOME);break;
        }
    }
    private void switchStudio(boolean stream){
        boolean changed=prefs.getBoolean("studioStream",false)!=stream;if(changed){if(AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){toast("หยุดตัวละครและเสียง AI ก่อนเปลี่ยนโหมด");return;}prefs.edit().putBoolean("studioStream",stream).apply();}
        if(changed||tab!=0)showTab(0);
    }
    private void openSelectedEditor(EditorWorkspace.Tab target){
        String id=selectedModel();openMeshEditor(ModelLibrary.custom(id)&&ModelLibrary.mesh(id)?id:null,target);
    }
    private String selectedModel(){String id=prefs.getString("model",ModelLibrary.MESH);return ModelLibrary.ids(this).contains(id)?id:ModelLibrary.DEFAULT;}
    private void home(){
        heading(content,"พื้นที่ทำงาน","สร้างตัวละคร · เปิด Studio · บันทึกวิดีโอ");
        LinearLayout left=content,right=content;
        if(StudioLayout.split(workspaceWidth())){
            LinearLayout split=row();split.setGravity(Gravity.TOP);add(content,split,0);left=column();right=column();
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1.25f);lp.rightMargin=dp(16);split.addView(left,lp);split.addView(right,new LinearLayout.LayoutParams(0,-2,1));
        }
        LinearLayout hero=card(left);hero.setBackground(shape(StudioLayout.RAIL,20,0));hero.setPadding(dp(20),dp(22),dp(20),dp(20));
        add(hero,text("ตัวละครที่เลือก",12,0xffcbbbe7,true),8);
        add(hero,text(ModelLibrary.label(selectedModel()),25,WHITE,true),12);
        homeSession=text("",14,0xffe4dfee,false);add(hero,homeSession,16);
        action(hero,"เปิด Studio",true,()->switchStudio(false));
        Button choose=button("เลือกตัวละคร",false,()->showTab(1));StudioStyle.darkButton(choose,false);add(hero,choose,0);
        LinearLayout create=card(left);add(create,text("Creator",20,INK,true),6);
        add(create,text("เตรียมภาพ สร้าง Rig และปรับการเคลื่อนไหว",14,MUTED,false),12);
        action(create,"เปิด Creator",true,()->showTab(3));
        LinearLayout recording=card(right);add(recording,text("Recording",20,INK,true),6);
        add(recording,text("บันทึกเกมพร้อมตัวละคร และส่งออก MP4",14,MUTED,false),12);
        action(recording,"เปิด Recording",false,()->switchStudio(true));
        LinearLayout connection=card(right);add(connection,text("ระบบพร้อมใช้งาน",18,INK,true),8);
        homeVoice=text("",14,MUTED,false);add(connection,homeVoice,8);
        homeConnection=text("",14,MUTED,false);add(connection,homeConnection,12);
        if(HubBootstrap.enabled())action(connection,"Connect Hub",false,this::openHub);
        action(connection,"จัดการเสียง AI",false,this::openVoiceStudio);
        add(connection,text("การตั้งค่าและข้อมูลสำรองอยู่ในหน้า ตั้งค่า",12,MUTED,false),0);
    }
    private void studio(){
        studioWithOverlay=AvatarService.running;previewReleased=false;
        heading(content,"Studio","เปิดตัวละคร กล้อง และเสียง AI");

        LinearLayout stage=content,controls=content;
        if(fixedStudio){LinearLayout split=row();split.setGravity(Gravity.TOP);content.addView(split,new LinearLayout.LayoutParams(-1,0,1));stage=column();controls=column();LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-1,1.7f);left.rightMargin=dp(16);split.addView(stage,left);ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.addView(controls,new ScrollView.LayoutParams(-1,-2));split.addView(scroll,new LinearLayout.LayoutParams(0,-1,1));}
        LinearLayout scene=card(stage);if(fixedStudio)scene.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1));LinearLayout top=row();modelTitle=text(ModelLibrary.label(selectedModel()),16,INK,true);top.addView(modelTitle,new LinearLayout.LayoutParams(0,-2,1));Button choose=button("เปลี่ยน",false,()->showTab(1));top.addView(choose);add(scene,top,10);
        previewHost=column();if(fixedStudio)scene.addView(previewHost,new LinearLayout.LayoutParams(-1,0,1));else add(scene,previewHost,0);
        previewTools=advanced(controls,"เฟรมและทดสอบสีหน้า");refreshPreview();
        
        LinearLayout statusCard=card(controls);add(statusCard,text("การทำงาน",17,INK,true),8);state=text("หยุดแล้ว",15,MUTED,false);add(statusCard,state,12);
        add(statusCard,text("โปรไฟล์: "+PerformanceBudget.NAMES[Math.max(0,Math.min(4,prefs.getInt("performanceProfile",2)))],13,MUTED,false),6);
        LinearLayout sessionBar=fixedStudio?row():statusCard;
        if(fixedStudio){sessionBar.setPadding(0,dp(8),0,0);content.addView(sessionBar,new LinearLayout.LayoutParams(-1,-2));}
        start=button("เริ่มตัวละครลอย + กล้อง",true,()->{if(AvatarService.running){if(!AvatarService.streamActive&&!AvatarService.streamFinalizing)stopService(new Intent(this,AvatarService.class));updateStatus();}else startAvatar(false);});
        if(fixedStudio)sessionBar.addView(start,new LinearLayout.LayoutParams(0,-2,1));else add(sessionBar,start,8);
        lockControl=button("ล็อกตัวละคร",false,()->sendControl("TOGGLE_LOCK"));add(statusCard,lockControl,8);
        hideControl=button("ซ่อนตัวละคร",false,()->sendControl("TOGGLE_VISIBILITY"));add(statusCard,hideControl,8);
        LinearLayout detail=advanced(statusCard,"ปรับเทียบและจัดตำแหน่ง");
        action(detail,"เริ่มใหม่ / ใช้ค่าล่าสุด",false,()->{if(AvatarService.running&&!AvatarService.streamActive&&!AvatarService.streamFinalizing)startAvatar(false);else toast("เริ่มตัวละครก่อน");});
        calibration=button("ปรับเทียบใบหน้า",false,()->sendControl("CALIBRATE"));add(detail,calibration,8);
        action(detail,"คืนค่าการปรับเทียบ",false,()->sendControl("RESET_CALIBRATION"));
        action(detail,"ติดขอบล่างจอ",false,()->sendControl("DOCK_BOTTOM"));
        action(detail,"คืนตำแหน่งตัวละคร",false,()->sendControl("RESET_POSITION"));
        action(detail,"ทดลองหน้าต่างลอย (ไม่เปิดกล้อง)",false,()->startAvatar(true));
        gamingVoiceCard(controls);
        // Model authoring and saved visual history belong to Creator/Library,
        // not the everyday live session controls.
        LinearLayout properties=advanced(controls,"รายละเอียดโมเดล");
        if(!ModelLibrary.iki(selectedModel())){inspector=new StudioInspector(this,selectedModel(),new StudioInspector.Actions(){public void applyDisplay(){if(previewReady&&preview!=null)ModelDisplay.apply(MainActivity.this,preview,selectedModel(),false);}public void edit(int layer){String id=selectedModel();if(ModelLibrary.custom(id)&&ModelLibrary.mesh(id))openMeshEditor(id,EditorWorkspace.Tab.LAYERS,layer);}public void replay(String id){openReplay(id);}});add(properties,inspector,8);}
        else add(properties,text("แก้ Layer, Keyform และ Physics ของ Iki ใน Creator",13,MUTED,false),8);
        action(properties,"เปิด Creator",false,()->showTab(3));
        LinearLayout setup=advanced(controls,"สิทธิ์และความเป็นส่วนตัว");permissions=text("",13,MUTED,false);add(setup,permissions,8);
        action(setup,"อนุญาตหน้าต่างลอย",false,this::overlayPermission);action(setup,"อนุญาตกล้อง",false,()->requestPermissions(new String[]{Manifest.permission.CAMERA},11));
        if(Build.VERSION.SDK_INT>=33)action(setup,"อนุญาตการแจ้งเตือน",false,()->requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},12));
        add(setup,text("กล้องประมวลผลบนเครื่อง · เปิดไมค์เฉพาะเมื่อเริ่มเสียง AI หรือบันทึกเสียงโดยผู้ใช้",13,MUTED,false),0);
        LinearLayout guide=advanced(controls,"คู่มือ Discord · แชร์หน้าจอ");
        add(guide,text("1. เริ่มตัวละครและกล้องใน Studio\n2. จัดตำแหน่งแล้วล็อกตัวละครเพื่อให้สัมผัสเกมได้\n3. เปิด Discord ปิดกล้องของ Discord แล้วเลือกแชร์ทั้งหน้าจอ\n4. เปิดเกม และให้ผู้รับยืนยันว่าเห็นตัวละคร",14,MUTED,false),10);
        discordOpen=button("เปิด Discord",true,this::openDiscord);add(guide,discordOpen,8);
        add(guide,text("เสียงปกติใช้ไมค์ Discord · เมื่อทดลองเสียง AI ให้ปิดไมค์ Discord และให้ผู้รับยืนยันเสียงจากการแชร์หน้าจอ · ยังไม่ใช่ไมโครโฟนเสมือน",13,MUTED,false),0);
    }
    private void gamingVoiceCard(LinearLayout host){
        LinearLayout panel=card(host);add(panel,text("เสียง AI ของตัวละคร",17,INK,true),6);
        gamingVoiceStatus=text(BackgroundVoiceService.status,13,MUTED,false);add(panel,gamingVoiceStatus,8);
        java.io.File[] packs=StreamVoice.list(getFilesDir());
        String[] names=new String[packs.length+1];names[0]="ไม่เลือกโมเดลเสียง";
        String chosen=prefs.getString("streamVoicePack","");int selected=0;
        for(int j=0;j<packs.length;j++){names[j+1]=VoicePack.label(packs[j]);if(chosen.equals(packs[j].getName()))selected=j+1;}
        gamingVoicePack=new Spinner(this);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,names);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);gamingVoicePack.setAdapter(adapter);
        gamingVoicePack.setSelection(selected);
        gamingVoicePack.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> v){}
            public void onItemSelected(AdapterView<?> v,View child,int n,long id){
                if(v!=gamingVoicePack||n!=gamingVoicePack.getSelectedItemPosition()||BackgroundVoiceService.busy)return;
                prefs.edit().putString("streamVoicePack",n>0&&n<=packs.length?packs[n-1].getName():"").apply();updateStatus();
            }
        });
        add(panel,gamingVoicePack,8);
        LinearLayout voiceOptions=advanced(panel,"ปรับเสียงและประสิทธิภาพ");
        slider(voiceOptions,"Pitch สำหรับครั้งถัดไป","streamVoicePitch",-12,12,0,-12," semitones");
        selector(voiceOptions,"โปรไฟล์ AI สำหรับครั้งถัดไป","voiceComputeProfile",new String[]{"ประหยัด RAM · 1 thread","สมดุล · 3 threads","เร็ว · 4 threads"},1,false);
        add(panel,text("เสียง AI ต่อเนื่องผ่านหูฟังสาย/USB",13,MUTED,false),8);
        startBoth=button("เริ่มตัวละคร + เสียง AI",true,()->startGamingVoice(true));add(panel,startBoth,8);
        voiceStop=button("หยุดเฉพาะเสียง AI",false,this::stopGamingVoice);add(panel,voiceStop,8);
        LinearLayout standalone=advanced(panel,"เสียงอย่างเดียว / จัดการเสียง");
        action(standalone,"คลังเสียงและทดสอบประสิทธิภาพ",false,this::openVoiceStudio);
        voiceStart=button("เริ่มเสียง AI อย่างเดียว",false,()->startGamingVoice(false));add(standalone,voiceStart,8);
        add(standalone,text("ฟังส่วนตัวเป็นค่าเริ่มต้น · การแชร์เสียงต้องยืนยัน · ไม่ใช่ไมโครโฟนเสมือน Discord",12,MUTED,false),0);
    }
    private boolean voicePackSelected(){
        try{StreamVoice.resolve(getFilesDir(),prefs.getString("streamVoicePack",""));return true;}catch(Exception e){return false;}
    }
    private boolean gamingVoiceReady(boolean withAvatar){
        if(!resumed||closed||fileBusy||BackgroundVoiceService.busy||AvatarService.streamActive||AvatarService.streamFinalizing){toast("หยุดงานหรือเซสชันอื่นก่อน");return false;}
        if(!voicePackSelected()){toast("เลือกหรือนำเข้าโมเดลเสียงก่อน");return false;}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},88);toast("อนุญาตไมค์แล้วกดเริ่มใหม่");return false;}
        if(!notificationsAllowed()){requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},89);toast("อนุญาตการแจ้งเตือนแล้วกดเริ่มใหม่");return false;}
        android.app.NotificationManager nm=getSystemService(android.app.NotificationManager.class);
        if(nm==null||!nm.areNotificationsEnabled()){toast("เปิดการแจ้งเตือนเพื่อหยุดเสียงได้");return false;}
        if(LiveVoiceEngine.wiredHeadset(this)==null){toast("ต่อหูฟังสายหรือ USB ก่อน");return false;}
        if(withAvatar&&AvatarService.running&&(!AvatarService.faceSession||AvatarService.overlayHidden||AvatarService.overlayVoiceToken.isEmpty())){toast("เปิดตัวละครและกล้องก่อนใช้เสียงร่วมกัน");return false;}
        if(withAvatar&&!AvatarService.running){
            if(!previewReady){toast("รอโมเดลตัวละครพร้อม");return false;}
            if(!Settings.canDrawOverlays(this)){overlayPermission();return false;}
            if(!cameraAllowed()){cameraPermission();return false;}
        }
        return true;
    }
    private void startGamingVoice(boolean withAvatar){
        if(!gamingVoiceReady(withAvatar))return;
        new AlertDialog.Builder(this).setTitle(withAvatar?"ตัวละคร + เสียง AI":"เสียง AI เบื้องหลัง")
            .setMessage("เปิดไมค์เพื่อแปลงเสียงในเครื่องและฟังทางหูฟัง · ไม่กำหนดระยะเวลา · หยุดได้จาก Studio หรือแถบแจ้งเตือน"+(withAvatar?" · เสียงจะหยุดเมื่อปิดตัวละคร":"")+"\n\nเลือกอนุญาตแชร์เสียงเฉพาะเมื่อจะทดสอบ Screen Share · ไม่ใช่ไมโครโฟนเสมือน")
            .setNegativeButton("ยกเลิก",null)
            .setNeutralButton("เริ่มและอนุญาตแชร์เสียง",(d,w)->launchGamingVoice(withAvatar,true))
            .setPositiveButton("เริ่มฟังในหูฟัง",(d,w)->launchGamingVoice(withAvatar,false)).show();
    }
    private void launchGamingVoice(boolean withAvatar,boolean share){
        if(!gamingVoiceReady(withAvatar))return;
        boolean newAvatar=withAvatar&&!AvatarService.running;
        String token=withAvatar?(newAvatar?java.util.UUID.randomUUID().toString():AvatarService.overlayVoiceToken):"";
        if(newAvatar&&!startAvatar(false,token))return;
        Intent i=new Intent(this,BackgroundVoiceService.class).setAction("START")
            .putExtra("pack",prefs.getString("streamVoicePack",""))
            .putExtra("pitch",Math.max(-12,Math.min(12,prefs.getInt("streamVoicePitch",0))))
            .putExtra("profile",VoiceMath.profile(prefs.getInt("voiceComputeProfile",1)))
            .putExtra("avatar_token",token).putExtra("share_capture",share);
        BackgroundVoiceService.busy=true;
        BackgroundVoiceService.status="กำลังเตรียมเสียง AI";
        try{startForegroundService(i);}
        catch(Exception e){BackgroundVoiceService.busy=false;BackgroundVoiceService.status="เริ่มไม่ได้: "+e.getMessage();if(newAvatar)stopService(new Intent(this,AvatarService.class));toast("เริ่มเสียง AI ไม่ได้");}
        updateStatus();
    }
    private void stopGamingVoice(){
        if(!BackgroundVoiceService.busy)return;
        try{startService(new Intent(this,BackgroundVoiceService.class).setAction("STOP"));}
        catch(Exception e){toast("หยุดจากแถบแจ้งเตือน");}
    }
    private boolean discordReady(){return AvatarService.running&&!AvatarService.streamActive&&!AvatarService.streamFinalizing&&!AvatarService.overlayHidden;}
    private void openDiscord(){
        if(!discordReady()){toast("เริ่มและแสดงตัวละครลอยก่อน");return;}
        if(!AvatarService.overlayLocked){
            new AlertDialog.Builder(this).setTitle("ยังไม่ได้ล็อกตัวละคร").setMessage("หน้าต่างลอยอาจบังการสัมผัสเกม แนะนำให้ล็อกก่อนเปิด Discord").setNegativeButton("กลับไปล็อก",null).setPositiveButton("เปิดต่อ",(d,w)->launchDiscord()).show();
        }else launchDiscord();
    }
    private void launchDiscord(){
        if(!discordReady()){toast("เซสชันตัวละครหยุดหรือถูกซ่อน");return;}
        try{
            Intent i=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage("com.discord");
            startActivity(i);
        }catch(android.content.ActivityNotFoundException|SecurityException e){toast("เปิด Discord ไม่ได้ · ตรวจสอบว่าติดตั้งแอปแล้ว");}
    }
    private void refreshPreview(){
        if(previewHost==null)return;disposePreview();previewHost.removeAllViews();if(previewTools!=null&&previewTools!=previewHost)previewTools.removeAllViews();previewStatus=null;test=null;expressionButtons.clear();
        studioWithOverlay=AvatarService.running;previewReleased=false;LinearLayout scene=previewHost;
        if(studioWithOverlay){add(scene,text("กำลังใช้ตัวละครลอย · หยุด Preview เพื่อประหยัด RAM และ GPU",15,INK,true),8);add(scene,text("หยุดตัวละครลอยเพื่อจัดเฟรมด้วยนิ้วอีกครั้ง",13,MUTED,false),8);}else{
        previewStatus=text("กำลังโหลดโมเดล…",13,MUTED,false);add(scene,previewStatus,6);
        previewStarted=android.os.SystemClock.uptimeMillis();preview=RendererHost.create(this);preview.setBackgroundColor(0xffeae7f0);preview.setContentDescription("ตัวอย่างตัวละคร");preview.setWebViewClient(new RendererResourceGuard.Client(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,android.webkit.WebResourceRequest request){return true;}
            @Override public void onPageFinished(WebView v,String url){if(v!=preview)return;pollPreview(v);}
            @Override public boolean onRenderProcessGone(WebView v,android.webkit.RenderProcessGoneDetail detail){if(v==preview){DiagnosticLog.get(MainActivity.this).event(DiagnosticLog.Event.PREVIEW_RENDER_EXIT,DiagnosticLog.Outcome.ERROR);disposePreview();if(previewStatus!=null)previewStatus.setText("ตัวอย่างหยุดทำงาน · กดลองเปิดใหม่");if(previewHost!=null)action(previewHost,"ลองเปิด Preview ใหม่",true,()->{if(resumed)refreshPreview();});}return true;}});
        int height=StudioLayout.previewHeight(getResources().getConfiguration().screenHeightDp,wideRail);
        scene.addView(preview,fixedStudio?new LinearLayout.LayoutParams(-1,0,1):new LinearLayout.LayoutParams(-1,dp(height)));
        ModelGestures gesture=new ModelGestures(this,preview,selectedModel());preview.setOnTouchListener((view,event)->previewReady&&gesture.onTouch(view,event));
        space(scene,6);add(scene,text("จีบสองนิ้วเพื่อซูม · ลากเพื่อจัดตำแหน่ง",12,MUTED,false),4);
        final LinearLayout tools=previewTools==null?previewHost:previewTools;
        LinearLayout zoom=row();for(int delta:new int[]{-25,0,25}){Button z=button(delta<0?"−":delta==0?"100%":"+",false,()->{String key=ModelDisplay.key(selectedModel(),false);int next=delta==0?100:StudioProperties.zoom(ModelDisplay.get(this,key+"zoom",100,50,350)+delta);prefs.edit().putInt(key+"zoom",next).apply();if(previewReady&&preview!=null)ModelDisplay.apply(this,preview,selectedModel(),false);});zoom.addView(z,new LinearLayout.LayoutParams(0,-2,1));}add(tools,zoom,8);
        String[] frameNames={"เต็มตัว","ครึ่งตัว","ช่วงอก","ใบหน้า"};
        action(tools,"เลือกเฟรมตัวละคร",false,()->new AlertDialog.Builder(this).setTitle("เลือกเฟรม").setItems(frameNames,(d,n)->quickFrame(n)).setNegativeButton("ปิด",null).show());
        action(tools,"คืนตำแหน่ง Preview",false,()->{String key=ModelDisplay.key(selectedModel(),false);prefs.edit().putInt(key+"x",0).putInt(key+"y",0).apply();if(previewReady&&preview!=null)ModelDisplay.apply(this,preview,selectedModel(),false);});
        action(tools,"ใช้เฟรมนี้กับหน้าต่างลอย",true,()->{String id=selectedModel();ModelDisplay.copyToOverlay(this,id);if(AvatarService.running&&id.equals(AvatarService.activeModel))sendControl("UPDATE_VIEW");toast("บันทึกเฟรมหน้าต่างลอยแล้ว");});
        add(tools,text("อารมณ์ / ทดสอบสีหน้า",15,INK,true),4);
        HorizontalScrollView expressionScroll=new HorizontalScrollView(this);expressionScroll.setHorizontalScrollBarEnabled(false);LinearLayout expressions=row();expressionScroll.addView(expressions,new HorizontalScrollView.LayoutParams(-2,-2));
        for(int i=0;i<ExpressionPresets.count();i++){final int index=i;Button b=button(ExpressionPresets.LABELS[i],i==0,()->applyExpression(index));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.rightMargin=dp(4);expressions.addView(b,lp);expressionButtons.add(b);b.setEnabled(previewReady);if(i==0)test=b;}add(tools,expressionScroll,6);add(tools,text("ทดสอบพารามิเตอร์จริง · การตอบสนองขึ้นกับ Rig ของโมเดล",12,MUTED,false),8);
        if(ModelLibrary.custom(selectedModel())&&ModelLibrary.mesh(selectedModel()))action(tools,"สร้างภาพตัวอย่างสีหน้าจริง",false,this::showExpressionGallery);
        if(ModelLibrary.mesh(selectedModel())||ModelLibrary.largeMesh(selectedModel()))action(tools,"Rig Lab · ทดสอบพารามิเตอร์",false,()->showRigLab(tools));
        action(tools,"ตั้งค่าขั้นสูง",false,this::customizeModel);
        try{previewModel=selectedModel();ModelLibrary.load(this,preview,previewModel,prefs.getBoolean("physics",true),false);}catch(Exception e){toast("เปิดตัวอย่างไม่ได้");}}
    }
    private void showRigLab(LinearLayout host){
        if(!previewReady||preview==null||AvatarService.running){toast("รอ Preview พร้อมและหยุดเซสชันก่อน");return;}
        View old=host.findViewWithTag("rigLab");if(old!=null){host.removeView(old);preview.evaluateJavascript("window.setPose()",null);return;}
        LinearLayout lab=column();lab.setTag("rigLab");add(host,lab,8);add(lab,text("Rig Lab · ทดลองกับตัวละครจริง (ไม่ใช้กล้อง)",15,INK,true),8);
        final int[] data={0,0,0,0,0,0,0,0,0,0,0,0,0};final SeekBar[] bars=new SeekBar[13];final TextView[] values=new TextView[13];
        final int[] min={-30,-25,-25,0,0,0,0,-100,-100,-100,-100,0,0},max={30,25,25,100,100,100,100,100,100,100,100,100,100};
        String[] names={"หันซ้าย–ขวา","ก้ม–เงย","เอียงศีรษะ","ปิดตาซ้าย","ปิดตาขวา","เปิดปาก","ยิ้ม","มองแนวนอน","มองแนวตั้ง","คิ้วซ้าย","คิ้วขวา","ห่อปาก","ปากกลม"};
        Runnable apply=()->{if(preview==null||!previewReady||AvatarService.running)return;StringBuilder js=new StringBuilder("window.setPose(");for(int i=0;i<13;i++){if(i>0)js.append(',');js.append(i<3?Integer.toString(data[i]):String.format(Locale.US,"%.3f",data[i]/100f));}preview.evaluateJavascript(js.append(')').toString(),null);};
        for(int i=0;i<13;i++){final int q=i;values[i]=text(names[i]+"  0",13,INK,true);add(lab,values[i],0);SeekBar bar=new SeekBar(this);bars[i]=bar;bar.setMax(max[i]-min[i]);bar.setProgress(-min[i]);bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}public void onProgressChanged(SeekBar b,int v,boolean user){data[q]=v+min[q];values[q].setText(names[q]+"  "+data[q]);if(user)apply.run();}});add(lab,bar,4);}
        String[] presets={"ปกติ","ยิ้ม","ประหลาดใจ","พูดเบา","หลับตา"};
        int[][] poses={{},{0,0,0,0,0,12,85},{0,0,0,0,0,85,0,0,0,80,80,0,70},{0,0,0,0,0,8},{0,0,0,100,100}};
        for(int k=0;k<presets.length;k++){final int index=k;action(lab,presets[k],false,()->{for(int q=0;q<data.length;q++){data[q]=q<poses[index].length?poses[index][q]:0;bars[q].setProgress(data[q]-min[q]);}apply.run();});}
        add(lab,text("ใช้ทดสอบการตอบสนองเท่านั้น ยังไม่ใช่เครื่องมือแก้ Vertex หรือบันทึก Keyform",12,MUTED,false),0);
    }
    private void applyExpression(int index){
        if(!previewReady||preview==null||AvatarService.running)return;
        demoPose=index!=0;preview.evaluateJavascript(ExpressionPresets.javascript(index),null);for(int n=0;n<expressionButtons.size();n++)StudioStyle.button(expressionButtons.get(n),n==index);
    }
    private void closeExpressionGallery(){ExpressionGallery old=expressionGallery;expressionGallery=null;if(old!=null)old.close();}
    private void showExpressionGallery(){
        if(expressionGallery!=null||!resumed||fileBusy||HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){toast("ปิด Connect และหยุดเซสชันก่อนสร้างภาพสีหน้า");return;}
        String id=selectedModel();if(!ModelLibrary.custom(id)||!ModelLibrary.mesh(id))return;
        disposePreview();previewReleased=true;if(previewStatus!=null)previewStatus.setText("พัก Preview ระหว่างสร้างภาพสีหน้า");
        expressionGallery=new ExpressionGallery(this,id,new ExpressionGallery.Callbacks(){
            public void finished(){boolean restore=expressionGallery!=null;expressionGallery=null;if(restore&&resumed&&!closed&&tab==0)refreshPreview();}
            public void select(int index){if(!closed&&resumed&&tab==0){pendingExpression=index;if(previewReady){applyExpression(index);pendingExpression=-1;}}}
        });expressionGallery.show();
    }
    private void previewFailure(String message){disposePreview();if(previewStatus!=null)previewStatus.setText(message+" · ลองเปิดใหม่");if(previewHost!=null)action(previewHost,"ลองเปิด Preview ใหม่",true,()->{if(resumed)refreshPreview();});}
    private void pollPreview(WebView target){
        if(closed||target!=preview||!resumed||previewReady||previewProbePending)return;
        if(RendererGate.expired(previewStarted,android.os.SystemClock.uptimeMillis())){previewFailure("หมดเวลาโหลดโมเดล");return;}
        previewProbePending=true;target.evaluateJavascript(RendererGate.READY_PROBE,value->{
            if(target!=preview)return;previewProbePending=false;if(closed||!resumed||previewReady)return;int code=RendererGate.parse(value);
            if(RendererGate.ready(code)){previewReady=true;if(previewStatus!=null)previewStatus.setText("พร้อมจัดเฟรม");ModelDisplay.apply(this,target,selectedModel(),false);if(pendingExpression>=0){applyExpression(pendingExpression);pendingExpression=-1;}ui.removeCallbacks(animation);ui.post(animation);}
            else if(code==-2||code==-3){previewFailure("โหลดตัวละครไม่สำเร็จ");}
            else ui.postDelayed(()->pollPreview(target),250);
        });
    }
    private void models(){
        heading(content,"คลังโมเดลและโปรเจกต์","ค้นหา · จัดรายการโปรด · เลือกตัวละคร");
        catalog=new ModelLibraryView(this,selectedModel(),workspaceWidth(),new ModelLibraryView.Actions(){
            public void select(String id){if(ModelLibrary.ids(MainActivity.this).contains(id)){prefs.edit().putString("model",id).apply();showTab(1);}}
            public void studio(){switchStudio(false);}public void creator(){showTab(3);}public void requestMeshImport(){pickOwned(47);}public void replay(){openReplay();}public void openProject(String id,boolean rig){openLibraryProject(id,rig);}
        });catalog.restoreQuery(libraryQuery,libraryFilter,librarySort);if(resumed)catalog.resume();add(content,catalog,12);
        String selected=selectedModel();LinearLayout library=advanced(content,"จัดการโมเดลที่เลือก · "+ModelLibrary.label(selected));

        if(ModelLibrary.custom(selected)&&ModelLibrary.mesh(selected))action(library,"ข้อมูลรุ่นและประวัติโมเดล",false,()->{String info=ModelLibrary.revisionInfo(this,selected);new AlertDialog.Builder(this).setTitle("ประวัติสำเนาในเครื่อง").setMessage(info.isEmpty()?"โมเดลเดิม · ไม่มีประวัติรุ่นที่บันทึกไว้":info).setPositiveButton("ปิด",null).show();});
        if(ModelLibrary.custom(selected))action(library,"ลบโมเดลที่เลือก",false,()->confirmDelete(selected));
        LinearLayout manage=advanced(content,"เครื่องมือนำเข้า / ส่งออกและข้อมูลไฟล์");
        action(manage,"นำเข้า SVG ของเรา",false,()->pickOwned(41));
        add(manage,text("SBR Mesh V1–V15 · PNG แยกชิ้นส่วน, Keyform, Mask และ Physics · ไม่มีสคริปต์จากโมเดล",13,MUTED,false),8);
        action(manage,"นำเข้า PNGTuber ของเรา",false,()->pickOwned(44));
        action(manage,"คู่มือจัดไฟล์ PNGTuber",false,()->new AlertDialog.Builder(this).setTitle("PNGTuber · 4 สีหน้า").setMessage("ตั้งชื่อภาพ PNG ให้ตรงตามนี้ แล้วบีบอัดเป็น ZIP:\n\nmouth_close_eyes_open.png\nmouth_close_eyes_close.png\nmouth_open_eyes_open.png\nmouth_open_eyes_close.png\n\nทุกภาพขนาดเท่ากัน สูงสุด 2048×2048, 2 MB ต่อภาพ และ 8 ล้านพิกเซลรวม ใช้ภาพโปร่งใสที่คุณมีสิทธิ์ใช้").setPositiveButton("ตกลง",null).show());
        action(manage,"ส่งออกแม่แบบ SVG",false,()->{if(fileBusy)return;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("image/svg+xml");i.putExtra(Intent.EXTRA_TITLE,"SBR-model.svg");startActivityForResult(i,42);});
        if(ModelLibrary.custom(selected))action(manage,"สำรองโมเดลที่เลือก",false,()->{if(fileBusy)return;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType((ModelLibrary.mesh(selected)||ModelLibrary.iki(selected))?"application/json":(ModelLibrary.pngt(selected)||ModelLibrary.largeMesh(selected))?"application/zip":"image/svg+xml");i.putExtra(Intent.EXTRA_TITLE,ModelLibrary.pngt(selected)?selected.substring(0,selected.length()-5)+".zip":selected);startActivityForResult(i,43);});
        add(manage,text("ภาพ PNG โปร่งใสต้องฝัง Base64 ในกลุ่มชิ้นส่วนที่ขยับได้ · สูงสุด 32 ภาพ / 2048×2048 ต่อภาพ / 8 ล้านพิกเซลรวม",13,MUTED,false),8);
        add(manage,text("รองรับ SVG ตามแม่แบบ SBR และภาพ PNG ฝังใน SVG (สูงสุด 5 MB ต่อโมเดล / 20 โมเดล) ยังไม่รองรับ .moc3, .model3.json · Iki สร้างจาก Creator Workspace และเลือกจาก Library (ทดลอง)",13,MUTED,false),8);
        add(manage,text("Foundation ไม่บรรจุ Cubism หรือโมเดลตัวอย่างบุคคลอื่น · นำเข้าเฉพาะงานที่มีสิทธิ์ใช้และดัดแปลงเชิงพาณิชย์",13,MUTED,false),8);
        if(ModelLibrary.custom(selected))action(manage,"ดูบันทึกสิทธิ์ของโมเดล",false,()->new AlertDialog.Builder(this).setTitle("บันทึกผู้ใช้ · ไม่ใช่การรับรองทางกฎหมาย").setMessage(ModelLibrary.rights(this,selected)).setPositiveButton("ปิด",null).show());
        add(manage,text("หลังเปลี่ยนโมเดล ให้กลับ Studio แล้วเริ่มตัวละครใหม่เพื่อใช้กับหน้าต่างลอย",13,MUTED,false),0);
    }
    private void openVoiceStudio(){if(fileBusy||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){toast("หยุดเซสชันก่อนจัดการโมเดลเสียง");return;}startActivityForResult(new Intent(this,VoiceStudioActivity.class),65);}
    private void creator(){
        heading(content,"Creator","เลือกเครื่องมือตามชนิดโมเดลที่ต้องการสร้างหรือแก้ไข");
        LinearLayout work=content,live=content;
        if(StudioLayout.split(workspaceWidth())){
            LinearLayout split=row();split.setGravity(Gravity.TOP);add(content,split,0);work=column();live=column();
            LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-2,1.4f);left.rightMargin=dp(16);split.addView(work,left);split.addView(live,new LinearLayout.LayoutParams(0,-2,1));
        }
        if(BuildConfig.IKI_CREATOR_ENABLED){
            LinearLayout automatic=card(work);
            add(automatic,text("Iki Creator",20,INK,true),6);
            add(automatic,text("นำเข้า PSD / PNG Layers · Auto Rig · แก้ Keyform และ Physics",14,MUTED,false),12);
            action(automatic,"เปิด Iki Creator",true,this::openIkiCreator);
            add(automatic,text("แยกภาพเดียวด้วย AI ผ่านบริการภายนอกใน Creator โดยสมัครใจ",12,MUTED,false),0);
        }
        LinearLayout image=card(work);
        add(image,text("Image Editor",18,INK,true),6);
        add(image,text("แยกภาพและเตรียมเลเยอร์โปร่งใส · Polygon / Mask / Brush",14,MUTED,false),12);
        action(image,"เปิด Image Editor",true,this::openImageCutout);
        LinearLayout model=card(work);
        add(model,text("SBR Mesh Editor",18,INK,true),6);
        add(model,text("สร้างและแก้ Layers, Mesh, Rig, Physics และทดสอบการเคลื่อนไหว",14,MUTED,false),12);
        String selected=selectedModel();
        if(ModelLibrary.mesh(selected)&&ModelLibrary.custom(selected)){
            add(model,text("โมเดลที่เลือก: "+ModelLibrary.label(selected),13,MUTED,false),8);
            action(model,"แก้ไขโมเดลที่เลือก",true,()->openMeshEditor(selected));
            action(model,"สร้างโปรเจกต์ใหม่ / นำเข้าเลเยอร์",false,()->openMeshEditor(null));
        }else action(model,"สร้างโปรเจกต์ / นำเข้าเลเยอร์",true,()->openMeshEditor(null));
        LinearLayout textureTools=advanced(model,"Texture V2 · งานภาพความละเอียดสูง");
        add(textureTools,text("โปรเจกต์ .sbrv2 และ Revision ในเครื่อง",13,MUTED,false),8);
        action(textureTools,"เปิด Texture V2 Editor",false,this::openLargeCreator);
        LinearLayout monitor=card(live);
        add(monitor,text("ประวัติงานและ Connect",18,INK,true),6);
        add(monitor,text("ดูคำสั่ง ผลงานที่บันทึกจริง และสถานะยืนยันจาก Hub",14,MUTED,false),8);
        add(monitor,text(HubQueueService.running?"Connect กำลังทำงาน":"Connect ยังไม่ได้เปิด",13,MUTED,false),12);
        if(HubBootstrap.enabled()){studioTask=text("",13,MUTED,false);add(monitor,studioTask,8);action(monitor,"เปิด Live Monitor",false,()->openHub(true));}
        action(monitor,"Replay / ส่งออก Time-lapse",false,this::openReplay);
        LinearLayout more=advanced(live,"ข้อมูลไฟล์และเครื่องมือเพิ่มเติม");
        add(more,text("PSD: Raster RGB 8-bit / RAW-RLE / Normal · ZIP: PNG โปร่งใสบนผืนภาพเดียวกัน · ไม่ดาวน์โหลด AI เพิ่ม",12,MUTED,false),8);
        add(more,text("นำเข้าโมเดลเป็นสำเนาใหม่ผ่านการตรวจสอบและยืนยันสิทธิ์เดิม",12,MUTED,false),0);
    }
    private void openLibraryProject(String id,boolean rig){
        if(!ProjectSelection.valid(id)){toast("รหัสโปรเจกต์ไม่ถูกต้อง");return;}
        if(fileBusy||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){toast("หยุด Studio ก่อนเปิดโปรเจกต์");return;}
        if(HubQueueService.running){
            if(!rig){toast("Image Editor ยังต้องหยุด Connect ก่อนแก้ไข");return;}
            if(!new HubCredentials(this).creatorGranted()){toast("ต้องมีสิทธิ์ Creator เพื่อดู Draft ระหว่าง Connect");return;}
            startActivity(new Intent(this,HubConnectActivity.class).putExtra("live_monitor",true).putExtra("live_project_id",id));return;
        }
        Intent intent=new Intent(this,rig?MeshEditorActivity.class:ImageCutoutActivity.class).putExtra("project_id",id);
        startActivityForResult(intent,rig?64:66);
    }
    private void openIkiCreator(){if(fileBusy||HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){toast("หยุด Connect และเซสชันก่อนเปิด Iki Creator");return;}startActivityForResult(new Intent(this,IkiCreatorActivity.class),64);}
    private void openLargeCreator(){if(fileBusy||HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){toast("ปิด Connect และหยุดเซสชันก่อนเปิด Creator V2");return;}startActivity(new Intent(this,LargeTexturePreviewActivity.class));}
    private void openImageCutout(){if(fileBusy||HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){toast("ปิด Connect และหยุดเซสชันก่อนเปิด Image Editor");return;}startActivityForResult(new Intent(this,ImageCutoutActivity.class),67);}
    private void openReplay(){openReplay(null);}
    private void openReplay(String project){if(fileBusy||HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){toast("ปิด Connect และ Studio ก่อนเปิด Replay");return;}Intent intent=new Intent(this,ReplayActivity.class);if(ProjectSelection.valid(project))intent.putExtra("project_id",project);startActivity(intent);}
    private void openHub(){openHub(false);}
    private void openHub(boolean monitor){if(!HubBootstrap.enabled()){toast("Connect ยังไม่ได้ตั้งค่าใน Build นี้ · Studio ออฟไลน์ใช้ได้ตามปกติ");return;}if(fileBusy||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){toast("หยุดเซสชันก่อนเปิด Connect Hub");return;}startActivity(new Intent(this,HubConnectActivity.class).putExtra("live_monitor",monitor));}
    private void openMeshEditor(String id){openMeshEditor(id,EditorWorkspace.Tab.LAYERS);}
    private void openMeshEditor(String id,EditorWorkspace.Tab target){openMeshEditor(id,target,-1);}
    private void openMeshEditor(String id,EditorWorkspace.Tab target,int layer){
        if(fileBusy||HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){toast("ปิด Connect และหยุดตัวละคร การบันทึก และเสียง AI ก่อนเปิด Creator");return;}
        Intent i=new Intent(this,MeshEditorActivity.class).putExtra("editor_tab",target.name()).putExtra("editor_layer",layer);if(id!=null)i.putExtra("model",id);startActivityForResult(i,64);
    }
    private String pendingRights="";
    private void pickOwned(int req){
        if(fileBusy||AvatarService.running){toast("หยุดเซสชันก่อนนำเข้า");return;}
        EditText evidence=new EditText(this);evidence.setHint("ชื่อผู้สร้าง / ที่มา / หลักฐานสิทธิ์");evidence.setMaxLines(4);
        LinearLayout wrapper=column();wrapper.setPadding(dp(18),dp(4),dp(18),dp(4));add(wrapper,evidence,8);
        CheckBox agree=new CheckBox(this);agree.setText("ยืนยันว่ามีสิทธิ์ใช้และดัดแปลงเชิงพาณิชย์");add(wrapper,agree,4);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("บันทึกที่มาของโมเดล").setView(wrapper).setNegativeButton("ยกเลิก",null).setPositiveButton("เลือกไฟล์",null).create();
        d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String note=evidence.getText().toString().trim();if(note.length()<5||note.length()>2000||!agree.isChecked()){toast("ระบุที่มาและยืนยันสิทธิ์ก่อน");return;}pendingRights=note;d.dismiss();Intent in=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);in.setType("*/*");startActivityForResult(in,req);}));
        d.show();
    }
    private void quickFrame(int frame){
        if(preview==null||!previewReady){toast("โมเดลยังไม่พร้อม");return;}
        String id=selectedModel(),key=ModelDisplay.key(id,false);prefs.edit().putInt(key+"frame",frame).putInt(key+"zoom",100).putInt(key+"x",0).putInt(key+"y",0).apply();ModelDisplay.apply(this,preview,id,false);
    }
    private void customizeModel(){
        String model=selectedModel();LinearLayout form=column();form.setPadding(dp(16),dp(4),dp(16),dp(8));ScrollView scroll=new ScrollView(this);scroll.addView(form);
        if(ModelLibrary.mesh(model)){selector(form,"ความละเอียดตาข่ายอัตโนมัติ","meshQuality",new String[]{"ประหยัด · 4×4","สมดุล · 4/8×8","ละเอียด · 6/12×12"},1,false);add(form,text("ใช้กับตัวทดสอบและแพ็ก V1 · V2/V3 ใช้ตาข่ายที่ผู้สร้างกำหนด",12,MUTED,false),8);}
        for(boolean overlay:new boolean[]{false,true}){
            String key=ModelDisplay.key(model,overlay);
            add(form,text(overlay?"หน้าต่างลอย":"ตัวอย่าง Studio",17,INK,true),12);
            
            
            if(!ModelLibrary.iki(model)){
                selector(form,"ความละเอียด Renderer",key+"dpr",ModelDisplay.QUALITY,2,false);
            }else add(form,text("Iki ใช้ความละเอียดตามจอของ Engine · ยังไม่รองรับการปรับ DPR",12,MUTED,false),8);
            selector(form,"เพดาน Render FPS",key+"fps",ModelDisplay.FPS_LABELS,1,false);
            if(!ModelLibrary.pngt(model)&&!ModelLibrary.mesh(model)&&!ModelLibrary.largeMesh(model)&&!ModelLibrary.iki(model))toggle(form,"ขยับแขนจาก Tracking (SVG)",key+"arms",false);
        }
        add(form,text("ปรับค่ารายโมเดล · FPS คือเพดาน ไม่รับประกันความเร็วจริง · โมเดลครึ่งตัวจะไม่สร้างส่วนขาที่ไม่มีอยู่",13,MUTED,false),8);
        new AlertDialog.Builder(this).setTitle(ModelLibrary.label(model)).setView(scroll).setNeutralButton("คืนค่า",(d,b)->{SharedPreferences.Editor e=prefs.edit();for(boolean o:new boolean[]{false,true})for(String f:new String[]{"frame","zoom","x","y","dpr","fps","arms"})e.remove(ModelDisplay.key(model,o)+f);e.apply();showTab(0);}).setPositiveButton("ใช้ค่า / เปิด Studio",(d,b)->{showTab(0);if(AvatarService.running)toast("กดเริ่มใหม่เพื่อใช้ค่ากับหน้าต่างลอย");}).show();
    }
    private void streamPage(){
        heading(content,"Stream Studio","บันทึกภาพหน้าจอและตัวละคร · ตั้งค่าเสียงได้ในหน้านี้");
        LinearLayout session=card(content);add(session,text("การบันทึก",18,INK,true),8);
        streamInfo=text(AvatarService.streamStatus,14,INK,true);add(session,streamInfo,10);
        streamToggle=button("เริ่มบันทึก",true,()->{if(AvatarService.streamActive)sendControl("STOP");else requestStream();});add(session,streamToggle,10);
        action(session,"ส่งออก MP4 ล่าสุด",false,this::exportStream);
        LinearLayout sessionMore=advanced(session,"เครื่องมือระหว่างบันทึก");
        action(sessionMore,"ปรับเทียบใบหน้า",false,()->{if(AvatarService.streamActive&&AvatarService.faceSession)sendControl("CALIBRATE");else toast("เริ่มบันทึกพร้อมกล้องก่อน");});
        LinearLayout scene=card(content);add(scene,text("Game Capture + Avatar",17,INK,true),10);
        add(scene,text("โมเดล: "+ModelLibrary.label(selectedModel()),15,INK,false),8);
        action(scene,"เลือกตัวละคร",false,()->showTab(1));
        add(scene,text("Output: H.264 · 30 FPS เป้าหมาย · MP4 · บันทึกต่อเนื่องตามพื้นที่และทรัพยากร",14,MUTED,false),12);
        LinearLayout video=advanced(scene,"คุณภาพและการจัดฉาก");
        selector(video,"สัดส่วนภาพ","streamAspect",new String[]{"อัตโนมัติตามจอ (แนะนำ)","16:9 · รักษาสัดส่วนภาพเกม"},0,false);
        selector(video,"คุณภาพ Output","streamQuality",new String[]{"720p · 4.5 Mbps · ประหยัด","960p · 6.5 Mbps · สมดุล","1080p · 10 Mbps · คมชัด"},0,false);
        selector(video,"เฟรมตัวละคร","streamFrame",ModelDisplay.FRAME_LABELS,1,false);
        selector(video,"การจับใบหน้า","streamTracking",new String[]{"15 FPS · ประหยัด","22 FPS · สมดุล","30 FPS · ตอบสนองเร็ว"},1,false);
        selector(video,"สีตัดพื้นหลัง (เลือกสีที่ไม่ตรงกับโมเดล)","streamKey",new String[]{"เขียว","ม่วงแดง","น้ำเงิน"},0,false);
        selector(video,"ตำแหน่งในวิดีโอ","streamCorner",new String[]{"ล่างขวา","ล่างซ้าย","บนขวา","บนซ้าย"},0,false);
        slider(video,"ขนาดตัวละครในวิดีโอ","streamSize",12,35,20,12,"%");
        action(video,"จัดตำแหน่งตัวละครใน Scene",false,()->{if(AvatarService.running||AvatarService.streamFinalizing){toast("หยุด Stream หรือตัวละครลอยก่อน");return;}startActivityForResult(new Intent(this,StreamSceneActivity.class).putExtra("model",selectedModel()),63);});
        action(video,"คืนตำแหน่งตามมุมที่เลือก",false,()->{prefs.edit().remove("streamX").remove("streamY").apply();toast("คืนตำแหน่งแล้ว");});
        toggle(video,"ทดสอบแบบไม่เปิดกล้อง","streamDemo",false);
        selector(scene,"เสียงในวิดีโอ","streamAudioMode",new String[]{"ไม่มีเสียง","เสียงไมโครโฟน","เสียง AI · แปลงหลังบันทึก"},0,false);
        LinearLayout sound=advanced(scene,"ตั้งค่าเสียงและโมเดล AI");
        java.io.File[] packs=StreamVoice.list(getFilesDir());String[] voices=new String[packs.length+1];voices[0]="ยังไม่ได้เลือก";
        for(int n=0;n<packs.length;n++)voices[n+1]=VoicePack.label(packs[n]);
        add(sound,text("โมเดลเสียง AI",14,INK,true),4);Spinner voiceSelect=new Spinner(this);ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,voices);voiceSelect.setAdapter(adapter);
        int choice=0;for(int n=0;n<packs.length;n++)if(packs[n].getName().equals(prefs.getString("streamVoicePack","")))choice=n+1;voiceSelect.setSelection(choice);
        voiceSelect.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> v){}public void onItemSelected(AdapterView<?> v,View child,int index,long id){prefs.edit().putString("streamVoicePack",index>0&&index<=packs.length?packs[index-1].getName():"").apply();}});add(sound,voiceSelect,8);
        selector(sound,"การประมวลผล AI","voiceComputeProfile",new String[]{"ประหยัด RAM · 1 thread","สมดุล · สูงสุด 3 threads","เร็ว · สูงสุด 4 threads"},1,false);
        add(sound,text("บันทึกต่อเนื่องจนหยุดเอง · ระบบกันพื้นที่สำหรับรวมเสียงและปิด MP4 · เสียง AI แปลงหลังหยุดบันทึก",13,MUTED,false),8);
        add(sound,text("คลิปยาวขึ้นใช้เวลาแปลงเสียงและพื้นที่เพิ่ม · ยังไม่ใช่การแปลงเสียงสด",13,MUTED,false),8);
        slider(sound,"Pitch เสียง AI","streamVoicePitch",-12,12,0,-12," semitones");
        action(sound,"จัดการและทดสอบโมเดลเสียง",false,this::openVoiceStudio);
        slider(sound,"ระดับเสียงไมค์ (เมื่อเปิดไมค์)","streamMicGain",0,200,100,0,"%");toggle(sound,"ลดเสียงรบกวน (หากเครื่องรองรับ)","streamNoise",true);
        add(sound,text("เสียง AI จะแปลงหลังหยุดบันทึกเท่านั้น · หากแปลงล้มเหลวจะเก็บวิดีโอไม่มีเสียง ไม่ใช้เสียงจริงแทน · ไม่บันทึกเสียงภายในเกม",13,MUTED,false),8);
        LinearLayout notes=advanced(scene,"ข้อมูลและข้อจำกัด");
        add(notes,text("Android จะถามสิทธิ์จับภาพทุกครั้ง เลือกเกมที่ต้องการเมื่อระบบรองรับ รุ่นนี้บันทึกเฉพาะในเครื่อง ยังไม่ส่งภาพเข้า Discord และไม่ใช่ไมโครโฟนเสมือน",13,MUTED,false),8);
        add(notes,text("การจัดเฟรมจะจำกัดความกว้างเพื่อป้องกันหมวกถูกตัด · PNGTuber ใช้เฟรมเต็มเพื่อรักษาขอบ · สีที่ตรงกับ Chroma Key อาจถูกตัดร่วมด้วย · หมุนจอหรือจับแอปที่สัดส่วนต่างกันอาจมีขอบดำ",13,MUTED,false),0);
    }
    private void requestStream(){
        if(BackgroundVoiceService.busy){toast("หยุดเสียง AI เบื้องหลังก่อนบันทึก");return;}
        if(AvatarService.running||AvatarService.streamFinalizing){toast("หยุดตัวละครลอยหรือ Stream เดิมก่อน");return;}
        if(!prefs.getBoolean("streamDemo",false)&&!cameraAllowed()){cameraPermission();toast("อนุญาตกล้องแล้วเริ่มใหม่");return;}
        int mode=prefs.getInt("streamAudioMode",0);if(mode==2)try{StreamVoice.resolve(getFilesDir(),prefs.getString("streamVoicePack",""));}catch(Exception e){toast("เลือกแพ็กเสียง AI ก่อน");return;}
        if(mode!=0&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},86);toast("อนุญาตไมค์แล้วเริ่มใหม่");return;}
        android.media.projection.MediaProjectionManager pm=getSystemService(android.media.projection.MediaProjectionManager.class);
        if(pm==null){toast("เครื่องไม่รองรับ MediaProjection");return;}
        try{startActivityForResult(pm.createScreenCaptureIntent(),CAPTURE_REQUEST);}catch(Exception e){toast("เปิดหน้าต่างขอสิทธิ์จับภาพไม่ได้");}
    }
    private java.io.File lastStream(){
        String name=prefs.getString("lastStreamFile","");if(!name.matches("SBR-[0-9]+\\.mp4"))return null;
        java.io.File f=new java.io.File(new java.io.File(getFilesDir(),"streams"),name);return f.isFile()?f:null;
    }
    private void exportStream(){
        if(lastStream()==null){toast("ยังไม่มี MP4 ที่บันทึกสำเร็จ");return;}
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/mp4").putExtra(Intent.EXTRA_TITLE,lastStream().getName());
        startActivityForResult(i,EXPORT_STREAM);
    }
    private void settings(){
        heading(content,"ตั้งค่า","บันทึกอัตโนมัติ · เริ่มตัวละครใหม่เมื่อเปลี่ยนค่า Tracking");
        LinearLayout sections=content;
        if(StudioLayout.split(workspaceWidth())){LinearLayout split=row();split.setGravity(Gravity.TOP);add(content,split,0);sections=column();LinearLayout quick=column();LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-2,1);left.rightMargin=dp(16);split.addView(quick,left);split.addView(sections,new LinearLayout.LayoutParams(0,-2,1));quick.setTag("settingsQuick");}
        LinearLayout quick=sections;
        if(sections!=content){LinearLayout split=(LinearLayout)sections.getParent();quick=(LinearLayout)split.getChildAt(0);}
        LinearLayout preset=card(quick);add(preset,text("ใช้งานทั่วไป",18,INK,true),8);
        action(preset,"โปรไฟล์: "+PerformanceBudget.NAMES[Math.max(0,Math.min(PerformanceBudget.NAMES.length-1,prefs.getInt("performanceProfile",2)))],false,()->new AlertDialog.Builder(this).setTitle("เลือกโปรไฟล์ประสิทธิภาพ").setSingleChoiceItems(PerformanceBudget.NAMES,Math.max(0,Math.min(PerformanceBudget.NAMES.length-1,prefs.getInt("performanceProfile",2))),(d,n)->{d.dismiss();applyPreset(n);}).setNegativeButton("ยกเลิก",null).show());
        add(preset,text("เลือกตามงานที่ใช้ · โปรไฟล์เปลี่ยนเพดาน Tracking / Render และค่า Physics กับแขนมือ",13,MUTED,false),12);
        LinearLayout track=preset;
        toggle(track,"การเคลื่อนไหวเส้นผม","physics",true);
        toggle(track,"ค้างท่าเมื่อไม่พบใบหน้า",TrackingContinuity.KEY,true);
        add(track,text("ค้างท่าจนกว่าจะกลับเข้ากล้อง",13,MUTED,false),0);
        LinearLayout categories=card(sections);add(categories,text("ตั้งค่าเพิ่มเติม",18,INK,true),10);
        if(HubBootstrap.enabled())action(categories,"Connect Hub · อุปกรณ์และสิทธิ์",false,this::openHub);
        action(categories,"คลังเสียง AI",false,this::openVoiceStudio);
        LinearLayout trackingAdvanced=advanced(categories,"การจับใบหน้าและประสิทธิภาพ");
        toggle(trackingAdvanced,"ปรับ FPS / Tracking อัตโนมัติ",PerformanceBudget.ADAPTIVE_KEY,false);
        add(trackingAdvanced,text("ปิดเป็นค่าเริ่มต้น · เปิดเมื่อยอมให้ลด FPS หรือความถี่ Tracking ตามภาระและความร้อน · เริ่มเซสชันใหม่เพื่อใช้ค่า",13,MUTED,false),8);
        toggle(trackingAdvanced,"ลดความละเอียด Mesh อัตโนมัติ (Adaptive Mesh)","adaptiveMeshV3",false);
        add(trackingAdvanced,text("แยกจาก FPS / Tracking · ลด Grid เมื่อเครื่องร้อนหรือใช้เสียง AI เฉพาะ Overlay · ไม่แตะ Keyform, Mask, Physics · เริ่มเซสชันใหม่เพื่อใช้ค่า",13,MUTED,false),8);
        toggle(trackingAdvanced,"จับไหล่และแขน","body",false);toggle(trackingAdvanced,"จับมือ / กำมือ","hands",false);
        slider(trackingAdvanced,"ความไวปาก","lipSensitivity",50,400,200,50,"%");
        add(trackingAdvanced,text("ใช้ค่าร่วมกันทั้งสองโหมด · ปรับเทียบโดยปิดปากตามธรรมชาติ · เริ่มเซสชันใหม่หลังเปลี่ยนค่า",13,MUTED,false),8);
        slider(trackingAdvanced,"ความไวของศีรษะ","head",50,150,100,50,"%");
        slider(trackingAdvanced,"ความไวของการกลอกตา","eye",50,150,100,50,"%");
        selector(trackingAdvanced,"โหมดประมวลผล","trackingQualityRC9",new String[]{"10 FPS","15 FPS","22 FPS","30 FPS","45 FPS (ทดลอง)","60 FPS (ทดลอง)"},3,false);
        action(trackingAdvanced,"ปรับ FPS ภาพและเฟรมรายโมเดล",false,this::customizeModel);
        add(trackingAdvanced,text("ขณะเล่นเกมแนะนำปิดไหล่และมือก่อน · FPS เป็นเพดานการวิเคราะห์ ไม่ใช่เฟรมจริงที่รับประกัน",13,MUTED,false),0);
        LinearLayout overlay=advanced(categories,"หน้าต่างลอย");
        slider(overlay,"ขนาดตัวละคร","size",20,40,30,20,"%");
        selector(overlay,"ตำแหน่งเริ่มต้น","corner",new String[]{"ล่างขวา","ล่างซ้าย","บนขวา","บนซ้าย"},0,true);
        toggle(overlay,"กรอบตามสัดส่วนโมเดล","smartBounds",true);
        add(overlay,text("ลากหน้าต่างลอยลงเลยขอบล่างได้บางส่วน · จีบสองนิ้วเพื่อซูมเมื่อปลดล็อก · กดติดขอบล่างใน Studio",13,MUTED,false),8);
        toggle(overlay,"ล็อกตำแหน่ง / ให้สัมผัสผ่าน","locked",false);
        add(overlay,text("โหมดสัมผัสผ่านจะลดความทึบตามข้อจำกัด Android",13,MUTED,false),10);
        action(overlay,"จัดกลางหน้าจอ",false,()->sendControl("CENTER_POSITION"));
        action(overlay,"คืนตำแหน่งเริ่มต้น",false,()->{SharedPreferences.Editor e=prefs.edit().remove("posX").remove("posY");for(String k:prefs.getAll().keySet())if(k.startsWith("overlay93:"+selectedModel()+":"))e.remove(k);e.apply();if(AvatarService.running)sendControl("RESET_POSITION");else toast("คืนตำแหน่งเริ่มต้นแล้ว");});
        LinearLayout other=advanced(categories,"สิทธิ์และการดูแลแอป");
        add(other,text("จัดการสิทธิ์ การสำรอง และตรวจสอบแอป",14,MUTED,false),10);
        action(other,"การตั้งค่าแอป Android",false,()->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))));
        LinearLayout backupSection=advanced(categories,"ข้อมูลและไฟล์สำรอง");
        action(backupSection,"พื้นที่จัดเก็บ / สำรอง / กู้คืน",false,()->{if(fileBusy||HubQueueService.running||AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy){toast("หยุดงานและเซสชันก่อนสำรอง");return;}startActivity(new Intent(this,WorkspaceBackupActivity.class));});
        action(other,"ตรวจประสิทธิภาพและปัญหา",false,()->startActivity(new Intent(this,DiagnosticsActivity.class)));
        add(other,text("HyperOS: หากหน้าต่างลอยหาย ให้ตรวจสิทธิ์แสดงทับแอปอื่นและการประหยัดแบตเตอรี่ของ SBR Avatar Studio โดยเฉพาะ · ไม่ต้องปิดระบบรักษาความปลอดภัย",13,MUTED,false),8);
        LinearLayout about=advanced(categories,"เกี่ยวกับแอป · V"+BuildConfig.VERSION_NAME);
        action(about,"ส่วนประกอบและสิทธิ์",false,()->{String notice;try(java.io.InputStream in=getAssets().open("licenses/COMPONENTS.txt")){java.io.ByteArrayOutputStream data=new java.io.ByteArrayOutputStream();byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1)data.write(buf,0,n);notice=new String(data.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);}catch(Exception e){notice="ไม่พบรายการส่วนประกอบ";}new AlertDialog.Builder(this).setTitle("SBR Avatar Studio · V"+BuildConfig.VERSION_NAME).setMessage(notice).setPositiveButton("ปิด",null).show();});

    }
    private void applyPreset(int mode){
        int[] tracking={0,1,3,3,5};String key=ModelDisplay.key(selectedModel(),true);
        prefs.edit().putInt("performanceProfile",mode).putInt("trackingQualityRC9",tracking[mode]).putBoolean("body",false).putBoolean("hands",false).putBoolean("physics",mode>1).putInt(key+"fps",PerformanceBudget.FPS_INDEX[mode]).putInt(key+"dpr",PerformanceBudget.QUALITY_INDEX[mode]).apply();
        showTab(2);toast("ใช้โปรไฟล์แล้ว · เริ่มใหม่ใน Studio");
    }
    private void sendControl(String action){
        if(!AvatarService.running){toast("เริ่มตัวละครก่อน");return;}
        if(("CALIBRATE".equals(action)||"RESET_CALIBRATION".equals(action))&&!AvatarService.faceSession){toast("ต้องใช้โหมดจับใบหน้า");return;}
        try{startService(new Intent(this,AvatarService.class).setAction(action));}catch(Exception e){toast("ส่งคำสั่งไม่สำเร็จ");}
    }
    private void toggle(LinearLayout l,String label,String key,boolean def){
        Switch v=new Switch(this);v.setText(label);v.setTextColor(INK);v.setTextSize(14);v.setMinHeight(dp(56));v.setPadding(dp(4),dp(8),dp(4),dp(8));v.setChecked(prefs.getBoolean(key,def));
        int[][] states={{android.R.attr.state_checked},{}};v.setThumbTintList(new ColorStateList(states,new int[]{PURPLE,0xffa7a3b2}));v.setTrackTintList(new ColorStateList(states,new int[]{0xffd2c3f4,LINE}));
        v.setOnCheckedChangeListener((b,value)->prefs.edit().putBoolean(key,value).apply());add(l,v,8);
    }
    private void slider(LinearLayout l,String label,String key,int min,int max,int def,int offset,String suffix){
        TextView title=text(label+"  "+prefs.getInt(key,def)+suffix,14,INK,true);add(l,title,2);SeekBar bar=new SeekBar(this);bar.setMax(max-min);bar.setProgress(Math.max(0,Math.min(max-min,prefs.getInt(key,def)-offset)));bar.setProgressTintList(ColorStateList.valueOf(PURPLE));bar.setThumbTintList(ColorStateList.valueOf(PURPLE));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}public void onProgressChanged(SeekBar b,int p,boolean user){int value=p+offset;title.setText(label+"  "+value+suffix);if(user)prefs.edit().putInt(key,value).apply();}});add(l,bar,12);
    }
    private void selector(LinearLayout l,String label,String key,String[] values,int def,boolean clearPosition){
        add(l,text(label,14,INK,true),4);Spinner sp=new Spinner(this);ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);sp.setAdapter(adapter);sp.setMinimumHeight(dp(48));sp.setSelection(Math.max(0,Math.min(values.length-1,prefs.getInt(key,def))));
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> v){}public void onItemSelected(AdapterView<?> v,View view,int pos,long id){if(prefs.getInt(key,def)==pos)return;SharedPreferences.Editor e=prefs.edit().putInt(key,pos);if(key.equals("streamCorner"))e.remove("streamX").remove("streamY");if(clearPosition){e.remove("posX").remove("posY");for(String k:prefs.getAll().keySet())if(k.startsWith("overlay93:"+selectedModel()+":"))e.remove(k);}e.apply();}});add(l,sp,12);
    }
    private void overlayPermission(){toast("เลือก SBR Avatar Studio แล้วเปิดอนุญาตแสดงทับแอปอื่น");try{startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())));}catch(Exception e){startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));}}
    private void cameraPermission(){if(Build.VERSION.SDK_INT>=33)requestPermissions(new String[]{Manifest.permission.CAMERA,Manifest.permission.POST_NOTIFICATIONS},10);else requestPermissions(new String[]{Manifest.permission.CAMERA},10);}
    private boolean cameraAllowed(){return checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED;}
    private boolean notificationsAllowed(){return Build.VERSION.SDK_INT<33||checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;}
    private void startAvatar(boolean demo){if(BackgroundVoiceService.linked()){toast("หยุดเสียง AI ที่ผูกกับตัวละครก่อนเริ่มใหม่");return;}startAvatar(demo,java.util.UUID.randomUUID().toString());}
    private boolean startAvatar(boolean demo,String voiceToken){
        if(AvatarService.streamActive||AvatarService.streamFinalizing){toast("หยุด Stream ก่อน");return false;}
        if(!AvatarService.running&&!previewReady){toast("โมเดลยังไม่พร้อม · ตรวจสอบตัวอย่างก่อน");return false;}
        if(!Settings.canDrawOverlays(this)){toast("อนุญาตหน้าต่างลอยก่อน");overlayPermission();return false;}
        if(!demo&&!cameraAllowed()){cameraPermission();toast("อนุญาตแล้วกดเริ่มอีกครั้ง");return false;}
        String model=selectedModel();prefs.edit().putString("model",model).apply();Intent i=new Intent(this,AvatarService.class);i.putExtra("demo",demo);i.putExtra("overlay_voice_token",voiceToken);i.putExtra("lipGain",prefs.getInt("lipSensitivity",200)/100f);i.putExtra("interval",new int[]{100,67,45,33,22,16}[Math.max(0,Math.min(5,prefs.getInt("trackingQualityRC9",3)))]);i.putExtra("size",prefs.getInt("size",30));i.putExtra("corner",prefs.getInt("corner",0));i.putExtra("locked",prefs.getBoolean("locked",false));
        try{startForegroundService(i);toast("ส่งคำสั่งเริ่มตัวละครแล้ว");updateStatus();return true;}catch(Exception e){toast("เริ่มไม่ได้ · ตรวจสอบสิทธิ์");updateStatus();return false;}
    }
    private static void updateText(TextView view,String value){if(!value.contentEquals(view.getText()))view.setText(value);}
    private void updateStatus(){
        if(inspector!=null)inspector.syncDisplay();
        if(homeSession!=null)updateText(homeSession,AvatarService.streamFinalizing?"กำลังปิดไฟล์วิดีโอ":AvatarService.streamActive?"กำลังบันทึก":AvatarService.running?"กำลังใช้งานตัวละคร":"พร้อมเลือกงาน");
        if(homeConnection!=null)updateText(homeConnection,HubBootstrap.enabled()?(HubQueueService.running?"Connect · เปิดอยู่":"Connect · ปิดอยู่"):"ทำงานออฟไลน์ในเครื่อง");
        if(homeVoice!=null)updateText(homeVoice,BackgroundVoiceService.busy?"เสียง AI · กำลังทำงาน":voicePackSelected()?"เสียง AI · เลือกโมเดลแล้ว":"เสียง AI · ยังไม่ได้เลือกโมเดล");
        if(hubBadge!=null){String status=HubBootstrap.enabled()?(HubQueueService.running?"Connect เปิดอยู่":"Connect ปิดอยู่"):"Local workspace";if(!status.contentEquals(hubBadge.getText()))hubBadge.setText(status);}
        if(studioTask!=null){String value="ยังไม่มีคำสั่งในเซสชันนี้";if(HubBootstrap.enabled()&&new HubCredentials(this).readGranted()){LiveCreatorJournal.Snapshot journal=HubQueueService.monitorSnapshot();if(!journal.operation.isEmpty())value=journal.operation+"\n"+LiveCreatorPanel.label(journal.phase);else if(HubQueueService.running)value="รอคำสั่งจาก Hub";}if(!value.contentEquals(studioTask.getText()))studioTask.setText(value);}
        if(streamToggle!=null){String next=AvatarService.streamFinalizing?"กำลังบันทึกไฟล์":AvatarService.streamActive?"หยุดและบันทึก":"เริ่มบันทึก";if(!next.contentEquals(streamToggle.getText()))streamToggle.setText(next);streamToggle.setEnabled(!AvatarService.streamFinalizing);}
        if(streamInfo!=null)updateText(streamInfo,AvatarService.streamStatus+(AvatarService.streamFinalizing?" · กำลังปิดไฟล์":"")+(AvatarService.streamActive&&AvatarService.faceSession?String.format(Locale.US,"\nTracking %.1f FPS · ปาก %.0f%%",AvatarService.actualFps,AvatarService.mouthOutput*100):"")+(AvatarService.calibrationStatus.isEmpty()?"":"\n"+AvatarService.calibrationStatus));

        if(tab==0&&previewHost!=null&&expressionGallery==null&&studioWithOverlay!=AvatarService.running){refreshPreview();}
        if(state!=null){String statusValue=AvatarService.status+(AvatarService.calibrationStatus.isEmpty()?"":"\n"+AvatarService.calibrationStatus)+(AvatarService.overlayHidden?(AvatarService.faceSession?"\nซ่อนตัวละคร · กล้องยังเปิด แต่พักการวิเคราะห์":"\nซ่อนตัวละคร · โหมดไม่ใช้กล้อง"):"")+(AvatarService.running&&AvatarService.actualFps>0?String.format(Locale.US,"\nTracking %.1f FPS · %.0f ms/เฟรม%s",AvatarService.actualFps,AvatarService.inferenceMs,AvatarService.heatLimited?" · จำกัดความร้อน":""):"")+(AvatarService.running&&!selectedModel().equals(AvatarService.activeModel)?"\nโมเดลที่เลือกเปลี่ยนแล้ว · กดเริ่มใหม่":"");if(AvatarService.running)statusValue+=("\n"+(AvatarService.renderFps<0?"Render: ยังไม่มีค่าที่วัดได้":String.format(Locale.US,"Render: %.1f updates/s",AvatarService.renderFps))+" · เพดาน "+AvatarService.renderCap+" FPS\nRAM กระบวนการหลัก "+AvatarService.appPssMb+" MB · Thermal "+AvatarService.thermalState+"\n"+(AvatarService.overlayHidden?"ซ่อน · พักการวิเคราะห์":"Renderer หลัก 1 ชุด"));updateText(state,statusValue);state.setTextColor(AvatarService.running?PURPLE:MUTED);}
        if(permissions!=null)updateText(permissions,"หน้าต่างลอย: "+(Settings.canDrawOverlays(this)?"อนุญาต":"ยังไม่อนุญาต")+"  ·  กล้อง: "+(cameraAllowed()?"อนุญาต":"ยังไม่อนุญาต")+"\nแจ้งเตือน: "+(notificationsAllowed()?"อนุญาต":"ยังไม่อนุญาต"));
        if(start!=null){start.setEnabled(expressionGallery==null&&!AvatarService.streamActive&&!AvatarService.streamFinalizing&&(AvatarService.running||previewReady));updateText(start,AvatarService.running?(BackgroundVoiceService.linked()?"หยุดตัวละคร + เสียง AI":"หยุดตัวละคร / ปิดกล้อง"):"เริ่มตัวละครลอย + กล้อง");}
        if(stop!=null)stop.setEnabled(AvatarService.running&&!AvatarService.streamActive&&!AvatarService.streamFinalizing);
        if(discordOpen!=null)discordOpen.setEnabled(discordReady());
        boolean voiceBusy=BackgroundVoiceService.busy, recording=AvatarService.streamActive||AvatarService.streamFinalizing;
        if(gamingVoiceStatus!=null){String value=BackgroundVoiceService.status;if(!value.contentEquals(gamingVoiceStatus.getText()))gamingVoiceStatus.setText(value);}
        if(gamingVoicePack!=null)gamingVoicePack.setEnabled(!voiceBusy&&!recording);
        if(voiceStart!=null)voiceStart.setEnabled(!voiceBusy&&!recording&&!fileBusy&&voicePackSelected());
        if(voiceStop!=null)voiceStop.setEnabled(voiceBusy);
        if(startBoth!=null){startBoth.setEnabled(!voiceBusy&&!recording&&!fileBusy&&voicePackSelected()&&(AvatarService.running?AvatarService.faceSession&&!AvatarService.overlayHidden:previewReady));updateText(startBoth,AvatarService.running?"เปิดเสียง AI ให้ตัวละคร":"เริ่มตัวละคร + เสียง AI");}
        if(test!=null)test.setEnabled(!AvatarService.running&&previewReady);for(Button b:expressionButtons)b.setEnabled(!AvatarService.running&&previewReady);
        if(calibration!=null)calibration.setEnabled(AvatarService.running&&AvatarService.faceSession);
        if(lockControl!=null){lockControl.setEnabled(AvatarService.running);updateText(lockControl,AvatarService.overlayLocked?"ปลดล็อกตัวละคร":"ล็อกตัวละคร");}
        if(hideControl!=null){hideControl.setEnabled(AvatarService.running);updateText(hideControl,AvatarService.overlayHidden?"แสดงตัวละคร":AvatarService.faceSession?"ซ่อนตัวละคร (กล้องยังเปิด)":"ซ่อนตัวละคร");}
    }
    private void confirmDelete(String id){
        if(AvatarService.running&&id.equals(AvatarService.activeModel)){toast("หยุดตัวละครก่อนลบโมเดลที่กำลังใช้งาน");return;}
        new AlertDialog.Builder(this).setTitle("ลบ "+ModelLibrary.label(id)+"?").setMessage("ลบเฉพาะสำเนาในแอป").setNegativeButton("ยกเลิก",null).setPositiveButton("ลบ",(d,v)->{try{if(!ModelLibrary.delete(this,id))throw new java.io.IOException("ลบไม่ได้");prefs.edit().putString("model",ModelLibrary.DEFAULT).apply();showTab(1);}catch(Exception e){toast(e.getMessage());}}).show();
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==66){showTab(1);return;}if(req==67){return;}
        if(req==63||req==65){if(tab==0)showTab(0);return;}
        if(req==64){boolean published=false;if(result==RESULT_OK&&data!=null){String id=data.getStringExtra("model");if(id!=null&&ModelLibrary.ids(this).contains(id)){prefs.edit().putString("model",id).apply();published=true;}}showTab(published?1:tab);return;}
        if(req==CAPTURE_REQUEST){if(BackgroundVoiceService.busy){toast("หยุดเสียง AI เบื้องหลังก่อนบันทึก");return;}if(result==RESULT_OK&&data!=null&&!AvatarService.running&&!AvatarService.streamFinalizing){Intent i=new Intent(this,AvatarService.class).setAction("START_STREAM").putExtra("projectionData",data).putExtra("projectionResult",result).putExtra("model",selectedModel()).putExtra("demo",prefs.getBoolean("streamDemo",false)).putExtra("streamCorner",prefs.getInt("streamCorner",0)).putExtra("streamSize",prefs.getInt("streamSize",20)).putExtra("streamQuality",prefs.getInt("streamQuality",0)).putExtra("streamAspect",prefs.getInt("streamAspect",0)).putExtra("streamFrame",prefs.getInt("streamFrame",1)).putExtra("streamKey",prefs.getInt("streamKey",0)).putExtra("streamX",prefs.getInt("streamX",-1)).putExtra("streamY",prefs.getInt("streamY",-1)).putExtra("streamAudioMode",prefs.getInt("streamAudioMode",0)).putExtra("streamVoicePack",prefs.getInt("streamAudioMode",0)==2?prefs.getString("streamVoicePack",""):"").putExtra("streamVoicePitch",prefs.getInt("streamVoicePitch",0)).putExtra("streamMicGain",prefs.getInt("streamMicGain",100)).putExtra("streamNoise",prefs.getBoolean("streamNoise",true)).putExtra("lipGain",prefs.getInt("lipSensitivity",200)/100f).putExtra("interval",new int[]{67,45,33}[StreamGeometry.clamp(prefs.getInt("streamTracking",1),0,2)]);try{startForegroundService(i);}catch(Exception e){toast("เริ่ม Stream ไม่ได้: "+e.getMessage());}}return;}
        if(req==EXPORT_STREAM){if(result==RESULT_OK&&data!=null&&data.getData()!=null){java.io.File src=lastStream();Uri dest=data.getData();if(src!=null)files.execute(()->{String message="ส่งออก MP4 สำเร็จ";try(java.io.InputStream in=new java.io.FileInputStream(src);java.io.OutputStream out=getContentResolver().openOutputStream(dest,"w")){if(out==null)throw new java.io.IOException();byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);}catch(Exception e){message="ส่งออกไม่สำเร็จ";}final String resultText=message;runOnUiThread(()->{if(!closed)toast(resultText);});});}return;}
        if(result!=RESULT_OK||data==null||data.getData()==null||(req!=41&&req!=42&&req!=43&&req!=44&&req!=47)||fileBusy)return;Uri uri=data.getData();String exporting=selectedModel();fileBusy=true;toast("กำลังอ่านไฟล์");
        final String declaration=pendingRights;pendingRights="";
        if((req==41||req==44||req==47)&&(declaration.length()<5||declaration.length()>2000)){fileBusy=false;toast("ต้องบันทึกสิทธิ์ก่อนนำเข้า");return;}
        if(req==47){reviewMeshImport(uri,declaration);return;}
        files.execute(()->{String selected=null,error=null;try{if(req==44)selected=ModelLibrary.importPngTuber(this,uri,declaration);else if(req==41)selected=ModelLibrary.importModel(this,uri,declaration);else if(req==43)ModelLibrary.exportModel(this,exporting,uri);else ModelLibrary.exportTemplate(this,uri);}catch(Exception e){error=e.getMessage();if(error==null)error="ไม่สามารถเปิดไฟล์";}
            final String id=selected,msg=error;runOnUiThread(()->{fileBusy=false;if(closed)return;if(msg!=null){new AlertDialog.Builder(this).setTitle("ดำเนินการไม่สำเร็จ").setMessage(msg).setPositiveButton("ตกลง",null).show();return;}if(id!=null){prefs.edit().putString("model",id).apply();showTab(1);}toast((req==41||req==44||req==47)?"นำเข้าโมเดลแล้ว":req==43?"สำรองโมเดลแล้ว":"บันทึกแม่แบบแล้ว");});});
    }
    private boolean meshImportIdle(){return !AvatarService.running&&!AvatarService.streamFinalizing&&!BackgroundVoiceService.busy;}
    private void reviewMeshImport(Uri uri,String declaration){
        if(!meshImportIdle()){fileBusy=false;toast("หยุดเซสชันก่อนนำเข้า");return;}
        files.execute(()->{
            MeshImportReview review=null;String error=null,duplicate=null;
            try{review=ModelLibrary.reviewMesh(this,uri);duplicate=ModelLibrary.duplicateMesh(this,review);}catch(Exception e){error=e.getMessage()==null?"ไฟล์ Mesh ไม่ผ่านการตรวจสอบ":e.getMessage();}
            final MeshImportReview result=review;final String message=error,existing=duplicate;
            runOnUiThread(()->{
                if(closed||isFinishing()){fileBusy=false;return;}
                if(result==null||message!=null){fileBusy=false;new AlertDialog.Builder(this).setTitle("ไฟล์ไม่ผ่านการตรวจสอบ").setMessage(message).setPositiveButton("ตกลง",null).show();return;}
                if(!meshImportIdle()){fileBusy=false;toast("หยุดเซสชันก่อนนำเข้า");return;}
                if(existing!=null){
                    AlertDialog duplicateDialog=new AlertDialog.Builder(this).setTitle("มีโมเดลเนื้อหาเดียวกันแล้ว")
                        .setMessage(ModelLibrary.label(existing)+"\nSHA-256 ตรงกับไฟล์ที่ตรวจสอบ · ไม่ต้องสร้างสำเนาซ้ำ")
                        .setNegativeButton("ยกเลิก",(dialog,which)->fileBusy=false)
                        .setPositiveButton("เลือกโมเดลเดิม",(dialog,which)->{fileBusy=false;if(meshImportIdle()&&ModelLibrary.ids(this).contains(existing)){prefs.edit().putString("model",existing).apply();showTab(1);}else toast("ไม่สามารถเลือกโมเดลได้");}).create();
                    duplicateDialog.setOnCancelListener(dialog->fileBusy=false);duplicateDialog.show();return;
                }
                AlertDialog reviewDialog=new AlertDialog.Builder(this).setTitle("ตรวจสอบ SBR Mesh ก่อนนำเข้า")
                    .setMessage(result.summary()+"\n\nผ่านการตรวจโครงสร้างข้อมูล · ยังไม่ได้ทดสอบการแสดงผลจริง\nบันทึกเป็นโมเดลใหม่ ไม่เขียนทับของเดิม")
                    .setNegativeButton("ยกเลิก",(dialog,which)->fileBusy=false)
                    .setNeutralButton("ระบุรุ่นก่อนหน้า",(dialog,which)->chooseMeshParent(result,declaration))
                    .setPositiveButton("นำเข้าสำเนา",(dialog,which)->commitMeshImport(result,declaration,null)).create();
                reviewDialog.setOnCancelListener(dialog->fileBusy=false);reviewDialog.show();
            });
        });
    }
    private void chooseMeshParent(MeshImportReview review,String declaration){
        List<String> parents=ModelLibrary.localMeshIds(this);
        if(parents.isEmpty()){fileBusy=false;toast("ยังไม่มีโมเดลรุ่นก่อนหน้า · นำเข้าใหม่โดยไม่ระบุรุ่น");return;}
        String[] labels=new String[parents.size()];for(int i=0;i<labels.length;i++)labels[i]=ModelLibrary.label(parents.get(i));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("เลือกโมเดลรุ่นก่อนหน้าในเครื่อง")
            .setItems(labels,(dlg,index)->confirmMeshParent(review,declaration,parents.get(index)))
            .setNegativeButton("ยกเลิก",(dlg,which)->fileBusy=false).create();
        dialog.setOnCancelListener(dlg->fileBusy=false);dialog.show();
    }
    private void confirmMeshParent(MeshImportReview review,String declaration,String parent){
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("ยืนยันบันทึกรุ่นใหม่")
            .setMessage("รุ่นก่อนหน้า: "+ModelLibrary.label(parent)+"\nรุ่นใหม่: "+review.name+"\nไม่แก้หรือเขียนทับรุ่นก่อนหน้า · ประวัตินี้ระบุโดยผู้ใช้ ไม่ใช่ Revision จาก Hub")
            .setNegativeButton("ยกเลิก",(dlg,which)->fileBusy=false)
            .setPositiveButton("บันทึกรุ่นใหม่",(dlg,which)->commitMeshImport(review,declaration,parent)).create();
        dialog.setOnCancelListener(dlg->fileBusy=false);dialog.show();
    }
    private void commitMeshImport(MeshImportReview review,String declaration,String parent){
        if(closed||!meshImportIdle()){fileBusy=false;toast("หยุดเซสชันก่อนนำเข้า");return;}
        files.execute(()->{
            String selected=null,error=null;
            try{selected=ModelLibrary.storeReviewedMesh(this,review,declaration,parent);}catch(Exception e){error=e.getMessage()==null?"บันทึกโมเดลไม่ได้":e.getMessage();}
            final String id=selected,msg=error;
            runOnUiThread(()->{fileBusy=false;if(closed)return;if(msg!=null){new AlertDialog.Builder(this).setTitle("นำเข้าไม่สำเร็จ").setMessage(msg).setPositiveButton("ตกลง",null).show();return;}prefs.edit().putString("model",id).apply();showTab(1);toast("นำเข้าสำเนาโมเดลแล้ว");});
        });
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    private void disposePreview(){ui.removeCallbacks(animation);previewProbePending=false;previewReady=false;demoPose=false;previewBusy=false;renderedPose=null;if(preview!=null){WebView old=preview;preview=null;RendererHost.release(old);}}
    @Override protected void onSaveInstanceState(Bundle b){b.putInt("tab",tab);b.putString("pendingRights",pendingRights);b.putString("libraryQuery",catalog!=null?catalog.query():libraryQuery);b.putInt("libraryFilter",catalog!=null?catalog.selectedFilter():libraryFilter);b.putInt("librarySort",catalog!=null?catalog.selectedSort():librarySort);super.onSaveInstanceState(b);}
    @Override protected void onResume(){super.onResume();DiagnosticLog.get(this).event(DiagnosticLog.Event.WORKSPACE_RESUME,DiagnosticLog.Outcome.OK);resumed=true;if(catalog!=null)catalog.resume();if(tab==0&&previewHost!=null&&(previewReleased||studioWithOverlay!=AvatarService.running))refreshPreview();if(preview!=null)preview.onResume();ui.removeCallbacks(refresh);ui.post(refresh);if(previewReady){ui.removeCallbacks(animation);ui.post(animation);}else if(preview!=null)pollPreview(preview);}
    @Override protected void onPause(){DiagnosticLog.get(this).event(DiagnosticLog.Event.WORKSPACE_PAUSE,DiagnosticLog.Outcome.OK);resumed=false;closeExpressionGallery();if(catalog!=null)catalog.pause();if(preview!=null){disposePreview();previewReleased=true;}ui.removeCallbacks(refresh);ui.removeCallbacks(animation);super.onPause();}
    @Override protected void onDestroy(){closed=true;closeExpressionGallery();if(inspector!=null){inspector.close();inspector=null;}if(catalog!=null){catalog.close();catalog=null;}ui.removeCallbacksAndMessages(null);disposePreview();files.shutdown();super.onDestroy();}
}
