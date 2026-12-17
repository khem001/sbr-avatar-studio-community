package com.sbr.avatar;
import android.content.Context;
import android.graphics.Typeface;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
/** Native dark monitor: actual queue events, no extra network traffic. */
final class LiveCreatorPanel extends LinearLayout {
 private final TextView state,current,history,reportHeading,summary;
 private final Button[] tabs=new Button[3];private int tab=0;
 private String eventText="",planText="",reviewText="";
 private final ProgressBar working;
 private final SimpleDateFormat clock=new SimpleDateFormat("HH:mm:ss",Locale.getDefault());
 LiveCreatorPanel(Context c,Runnable settings,Runnable stop,Runnable replay){
  super(c);setOrientation(VERTICAL);setPadding(dp(14),dp(12),dp(14),dp(12));setBackground(StudioStyle.shape(c,StudioLayout.DARK_PANEL,14,StudioLayout.DARK_LINE));
  ScrollView scroll=new ScrollView(c);scroll.setFillViewport(true);LinearLayout body=new LinearLayout(c);body.setOrientation(VERTICAL);scroll.addView(body,new ScrollView.LayoutParams(-1,-2));addView(scroll,new LayoutParams(-1,0,1));
  TextView title=text("Live Creator · ChatGPT",20,StudioLayout.DARK_TEXT);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);body.addView(title);
  state=text("",14,StudioLayout.DARK_MUTED);body.addView(state);current=text("",17,StudioLayout.DARK_TEXT);current.setTypeface(Typeface.DEFAULT,Typeface.BOLD);body.addView(current);
  summary=text("",12,StudioLayout.DARK_MUTED);body.addView(summary);
  working=new ProgressBar(c,null,android.R.attr.progressBarStyleHorizontal);working.setIndeterminate(true);working.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xffa66df7));body.addView(working,new LayoutParams(-1,dp(8)));working.setVisibility(GONE);
  LinearLayout bar=new LinearLayout(c);String[] names={"เหตุการณ์","แผนงาน","ตรวจคุณภาพ"};for(int i=0;i<tabs.length;i++){final int index=i;Button b=new Button(c);tabs[i]=b;b.setText(names[i]);StudioStyle.darkButton(b,i==0);b.setTextSize(12);b.setPadding(dp(4),dp(4),dp(4),dp(4));b.setOnClickListener(v->{tab=index;for(int j=0;j<tabs.length;j++){StudioStyle.darkButton(tabs[j],j==tab);tabs[j].setTextSize(12);tabs[j].setPadding(dp(4),dp(4),dp(4),dp(4));}showTab();});bar.addView(b,new LayoutParams(0,-2,1));}body.addView(bar);
  reportHeading=text("",12,0xffe1caff);body.addView(reportHeading);history=text("",13,0xffe9e1f7);history.setTextIsSelectable(true);

  body.addView(history,new LayoutParams(-1,-2));
  LinearLayout footer=new LinearLayout(c);footer.setOrientation(HORIZONTAL);addView(footer,new LayoutParams(-1,-2));
  Button options=new Button(c);options.setText("เครื่องมือ");StudioStyle.darkButton(options,false);
  options.setOnClickListener(v->new android.app.AlertDialog.Builder(c).setTitle("Live Creator").setItems(new String[]{"ตั้งค่า Connect","รับคำสั่งด้วยตนเอง","Replay / Time-lapse"},(d,index)->{if(index==0)settings.run();else if(index==1){if(HubQueueService.running)HubQueueService.signal();else settings.run();}else replay.run();}).show());
  footer.addView(options,new LayoutParams(0,-2,1));
  Button stopButton=new Button(c);stopButton.setText("หยุด Connect");StudioStyle.dangerButton(stopButton);stopButton.setOnClickListener(v->stop.run());footer.addView(stopButton,new LayoutParams(0,-2,1));
 }
 private int dp(int n){return StudioStyle.dp(getContext(),n);}
 private TextView text(String value,int size,int color){TextView t=new TextView(getContext());t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,dp(6),0,dp(6));return t;}
 private static void set(TextView view,String value){if(!value.contentEquals(view.getText()))view.setText(value);}
 static String label(String phase){switch(phase){
  case "received":return "รับคำสั่ง";case "running":return "กำลังประมวลผลในเครื่อง";case "cached":return "ใช้ผลเดิมจาก Replay Cache";
  case "local_ok":return "ประมวลผลสำเร็จ · รอ Hub";case "local_error":return "ประมวลผลไม่สำเร็จ · รอ Hub";
  case "acknowledged":return "Hub ยืนยันรับผล";case "unconfirmed":return "สิ้นสุดรอบ · ยังไม่ได้รับการยืนยัน";default:return "ยังไม่มีคำสั่ง";
 }}
 private void showTab(){set(history,tab==0?eventText:tab==1?planText:reviewText);reportHeading.setVisibility(tab==0?GONE:VISIBLE);}
 void render(LiveCreatorJournal.Snapshot s,String connection,boolean allowed,LiveCreatorReview report,LiveRevisionRef ref,boolean creator){
  HubTaskProgress.View task=HubTaskNotice.snapshot();set(state,allowed?connection:"ยังไม่ได้อนุญาตสิทธิ์อ่าน");working.setVisibility(allowed&&(task.visible?task.active:s.active)?VISIBLE:GONE);working.setIndeterminate(!task.determinate());if(task.determinate())working.setProgress(task.percent());
  long seconds=s.elapsed(System.currentTimeMillis())/1000;
  set(summary,!allowed?"":(s.operation.isEmpty()?"ยังไม่มีงานในเซสชันนี้":(s.active?"เวลาที่ผ่านไป ":"ระยะเวลางานล่าสุด ")+seconds+" วินาที")+"\nในประวัติที่แสดง: Hub รับผล "+s.acknowledged+" · ยังไม่ยืนยัน "+s.unconfirmed+" · Local error "+s.localErrors);
  set(current,allowed&&task.visible?task.title+"\n"+task.detail:allowed&&!s.operation.isEmpty()?s.operation+" · "+label(s.phase)+(s.detail.isEmpty()?"":"\n"+s.detail):"รอคำสั่งจาก Hub");
  StringBuilder rows=new StringBuilder();
  if(allowed)for(int i=s.events.size()-1;i>=0;i--){LiveCreatorJournal.Event e=s.events.get(i);rows.append(clock.format(new Date(e.time))).append("  ").append(e.operation).append("\n").append(label(e.phase)).append(e.detail.isEmpty()?"":"\n"+e.detail).append("\n\n");}
  eventText=rows.length()==0?"ยังไม่มีเหตุการณ์ในเซสชันนี้":rows.toString();
  if(!creator){set(reportHeading,"ต้องมีสิทธิ์ Creator");planText=reviewText="ยังไม่ได้อนุญาต Creator";}else{set(reportHeading,report.heading(ref));planText=report.plan.isEmpty()?"รอคำสั่ง draft.creator_plan จาก Hub":report.plan;reviewText=(report.quality.isEmpty()?"รอผล draft.quality_inspect":report.quality)+"\n\n"+(report.dryRun.isEmpty()?"":report.dryRun+"\n\n")+(report.preview.isEmpty()?"รอผล Pose Preview จริง":report.preview);}
  showTab();
 }
}
