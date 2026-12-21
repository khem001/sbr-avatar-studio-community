package com.sbr.avatar;

import android.app.*;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.Locale;
import java.util.concurrent.*;

/** Foreground-only synthetic renderer test; no camera, mic or model-library writes. */
public final class BenchmarkActivity extends Activity {
 private final Handler main=new Handler(Looper.getMainLooper());private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private WebView web;private LinearLayout host;private TextView status,result;private Spinner counts,modes;private Button start,stop;
 private boolean running,closed,resumed;private int generation,phase,n,mode;private long deadline,phaseStart,firstFrame,lastFrame,loadMs,measureCpu,measureStart,ticket;private int thermalStart;private PowerManager power;
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private TextView label(LinearLayout l,String text,int size){TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setTextColor(StudioLayout.INK);if(size>=23)StudioStyle.title(t);t.setPadding(0,dp(5),0,dp(5));l.addView(t);return t;}
 private Spinner spin(LinearLayout l,String... names){Spinner s=new Spinner(this);s.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,names));l.addView(s);return s;}
 private Button button(LinearLayout l,String name,Runnable r){Button b=new Button(this);b.setText(name);StudioStyle.button(b,false);b.setOnClickListener(v->r.run());l.addView(b);return b;}
 @Override public void onCreate(Bundle b){
  super.onCreate(b);if(SbrApplication.redirectIfRecovery(this))return;power=getSystemService(PowerManager.class);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(dp(16),dp(12),dp(16),dp(12));l.setBackgroundColor(StudioLayout.BG);StudioStyle.content(this,l,false);
  label(l,"Renderer Benchmark",23);label(l,"โมเดลจำลอง 128×128 ต่อชิ้น · Grid 8 (24/64), 6 (128), 5 (198), Mixed Mesh (262/320) · 30 FPS เป้าหมาย · อุ่นเครื่อง 2 วินาที / วัด 10 วินาที · ไม่ใช้กล้องหรือเสียง",13);
  counts=spin(l,"24 เลเยอร์","64 เลเยอร์","128 เลเยอร์ (V5)","198 เลเยอร์ (V12)","262 เลเยอร์ (V13)","320 เลเยอร์ (V14)");modes=spin(l,"Texture แยก · Grid ต้นฉบับ","Atlas อัตโนมัติ · Grid ต้นฉบับ","Atlas อัตโนมัติ · Adaptive Mesh ระดับ 2");
  LinearLayout buttons=new LinearLayout(this);l.addView(buttons);start=button(buttons,"เริ่มทดสอบ",this::begin);stop=button(buttons,"หยุด",()->finishRun(DiagnosticLog.Outcome.CANCELLED,"หยุดโดยผู้ใช้"));StudioStyle.button(start,true);stop.setEnabled(false);
  status=label(l,"พร้อม · ควรทดสอบในอุณหภูมิและสภาพเครื่องใกล้เคียงกัน",14);result=label(l,"ผลจะปรากฏที่นี่ · เปิด Diagnostics ก่อนทดสอบเพื่อบันทึกลงรายงาน",13);
  host=new LinearLayout(this);l.addView(host,new LinearLayout.LayoutParams(-1,0,1));
 }
 private int thermal(){try{return power==null?-1:power.getCurrentThermalStatus();}catch(Exception e){return -1;}}
 private boolean conflict(){return AvatarService.running||AvatarService.streamFinalizing||BackgroundVoiceService.busy;}
 private void begin(){
  if(running||closed||!resumed)return;
  if(conflict()||thermal()>=PowerManager.THERMAL_STATUS_SEVERE){status.setText("หยุด Studio / Voice หรือรอเครื่องเย็นก่อน");return;}
  n=new int[]{24,64,128,198,262,320}[Math.max(0,counts.getSelectedItemPosition())];mode=modes.getSelectedItemPosition();running=true;phase=0;int token=++generation;
  counts.setEnabled(false);modes.setEnabled(false);start.setEnabled(false);stop.setEnabled(true);result.setText("");status.setText("กำลังสร้างโมเดลทดสอบในเครื่อง");
  ticket=DiagnosticLog.get(this).ticket();thermalStart=thermal();phaseStart=SystemClock.elapsedRealtime();deadline=phaseStart+25000;
  main.postDelayed(poll,250);
  final int fixtureCount=n;
  worker.execute(()->{String html=null;try{html=ModelLibrary.benchmarkHtml(this,BenchmarkFixture.model(fixtureCount));}catch(Exception|OutOfMemoryError ignored){}
   final String page=html;main.post(()->{if(!running||closed||token!=generation)return;if(page==null){finishRun(DiagnosticLog.Outcome.ERROR,"สร้างโมเดลทดสอบไม่ได้");return;}
    if(conflict()||thermal()>=PowerManager.THERMAL_STATUS_SEVERE){finishRun(DiagnosticLog.Outcome.CANCELLED,"หยุดเพราะเครื่องร้อนหรือ Studio ทำงาน");return;}
    try{web=RendererHost.create(this);web.setWebViewClient(new WebViewClient(){@Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){if(v==web)finishRun(DiagnosticLog.Outcome.ERROR,"WebView renderer หยุดทำงาน");return true;}});
     host.addView(web,new LinearLayout.LayoutParams(-1,-1));phase=1;phaseStart=SystemClock.elapsedRealtime();deadline=phaseStart+25000;status.setText("กำลังโหลด Renderer");
     RendererHost.load(web,"https://sbr.invalid/benchmark?fps=30&dpr=1&physics=1&frame=full&atlas="+(mode==0?0:1)+"&adaptiveMesh="+(mode==2?1:0),page);
    }catch(Exception|OutOfMemoryError e){finishRun(DiagnosticLog.Outcome.ERROR,"เปิด Renderer ไม่ได้");}
   });
  });
 }
 private boolean pending;
 private final Runnable poll=new Runnable(){public void run(){
  if(!running||closed)return;long now=SystemClock.elapsedRealtime();
  if(conflict()||thermal()>=PowerManager.THERMAL_STATUS_SEVERE){finishRun(DiagnosticLog.Outcome.CANCELLED,"หยุดเพื่อป้องกันเครื่องร้อนหรือใช้ทรัพยากรซ้อนกัน");return;}
  if(now>deadline){finishRun(DiagnosticLog.Outcome.ERROR,"หมดเวลารอ Renderer");return;}
  if(web!=null&&!pending){pending=true;final int token=generation;final WebView target=web;
   target.evaluateJavascript(RendererGate.READY_PROBE,value->{if(token!=generation||!running||web!=target)return;pending=false;int code=RendererGate.parse(value);if(code==-2||code==-3){finishRun(DiagnosticLog.Outcome.ERROR,"Renderer โหลดไม่สำเร็จ / Context lost");return;}if(code<=0)return;
    long t=SystemClock.elapsedRealtime();
    if(phase==1){
     loadMs=t-phaseStart;phase=2;phaseStart=t;deadline=t+15000;
     target.evaluateJavascript("window.sbrSetMeshPressure("+ (mode==2?2:0)+");window.sbrBenchmarkStart();",null);
     status.setText("อุ่นเครื่อง 2 วินาที");
    }else if(phase==2&&t-phaseStart>=BenchmarkFixture.WARMUP_MS){
     phase=3;pending=true;target.evaluateJavascript("window.sbrBenchmarkMeasure()",raw->{if(token!=generation||!running||web!=target)return;pending=false;int c=RendererGate.parse(raw);if(c<=0){finishRun(DiagnosticLog.Outcome.ERROR,"เริ่มวัดไม่ได้");return;}
      firstFrame=c;measureStart=SystemClock.elapsedRealtime();measureCpu=android.os.Process.getElapsedCpuTime();phase=4;deadline=measureStart+18000;});
    }else if(phase==4){
     lastFrame=code;long elapsed=t-measureStart;status.setText(String.format(Locale.US,"กำลังวัด %.1f / 10 วินาที",elapsed/1000.0));
     if(elapsed>=BenchmarkFixture.MEASURE_MS){phase=5;pending=true;final long duration=elapsed,cpu=Math.max(0,android.os.Process.getElapsedCpuTime()-measureCpu);
      target.evaluateJavascript("window.sbrBenchmarkFinish()",raw->{if(token!=generation||!running||web!=target)return;pending=false;
       int[] v=RendererMetrics.parse(raw);if(v==null||v[1]!=n||v[0]!=BenchmarkFixture.version(n)||v[2]!=BenchmarkFixture.vertices(n)||(v[8]!=BenchmarkFixture.maskCount(n))||v[12]<1||lastFrame<=firstFrame||(mode==0&&v[7]!=0)||(mode==2&&v[10]!=2)){finishRun(DiagnosticLog.Outcome.ERROR,"ผลทดสอบไม่ครบ");return;}
       int frames=(int)(lastFrame-firstFrame);int pss=(int)(Debug.getPss()/1024);
       DiagnosticLog.get(BenchmarkActivity.this).benchmark(ticket,n,mode,loadMs,duration,frames,cpu,pss,thermalStart,thermal(),v);
       result.setText(String.format(Locale.US,"ผล %d เลเยอร์ · %s\n%.1f render updates/s · โหลด %.2f s\nCPU draw P95 %.2f ms (ไม่ใช่ GPU)\nVertex %d → %d · Texture %d · Atlas %d\nTexels %d → %d · PSS แอป %d MiB\nThermal %d → %d\n%s",n,modes.getSelectedItem().toString(),frames*1000.0/duration,loadMs/1000.0,v[14]/1000.0,v[2],v[3],v[6],v[7],v[4],v[5],pss,thermalStart,thermal(),ticket<0?"Diagnostics ปิดอยู่ · ผลแสดงเฉพาะหน้านี้":"ส่งผลเข้าคิว Diagnostics แล้ว"));
       finishRun(DiagnosticLog.Outcome.OK,"ทดสอบเสร็จ");
      });
     }
    }
   });
  }
  if(running)main.postDelayed(this,250);
 }};
 private void finishRun(DiagnosticLog.Outcome outcome,String message){
  if(!running)return;running=false;generation++;pending=false;main.removeCallbacks(poll);
  if(outcome!=DiagnosticLog.Outcome.OK)DiagnosticLog.get(this).job(ticket,DiagnosticLog.Event.BENCHMARK_ABORT,outcome,phaseStart,0,0);
  WebView old=web;web=null;RendererHost.release(old);
  counts.setEnabled(true);modes.setEnabled(true);start.setEnabled(true);stop.setEnabled(false);status.setText(message);
 }
 @Override protected void onResume(){super.onResume();resumed=true;}
 @Override protected void onPause(){resumed=false;finishRun(DiagnosticLog.Outcome.CANCELLED,"หยุดเมื่อออกจากหน้า Benchmark");super.onPause();}
 @Override protected void onDestroy(){closed=true;finishRun(DiagnosticLog.Outcome.CANCELLED,"ปิด Benchmark");worker.shutdownNow();main.removeCallbacks(poll);super.onDestroy();}
}
