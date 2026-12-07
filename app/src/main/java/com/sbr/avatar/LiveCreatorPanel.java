package com.sbr.avatar;
import android.content.Context;
import android.graphics.Typeface;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
/** Native dark monitor: actual queue events, no extra network traffic. */
final class LiveCreatorPanel extends LinearLayout {
 private final TextView state,current,history;
 private final ProgressBar working;
 private final SimpleDateFormat clock=new SimpleDateFormat("HH:mm:ss",Locale.getDefault());
 LiveCreatorPanel(Context c,Runnable settings,Runnable stop){
  super(c);setOrientation(VERTICAL);setPadding(dp(14),dp(12),dp(14),dp(12));setBackground(StudioStyle.shape(c,0xff201c30,14,0xff41354f));
  TextView title=text("Live Creator · ChatGPT",21,0xfff8f4ff);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);addView(title);
  state=text("",14,0xffcbbbe7);addView(state);current=text("",17,0xfff8f4ff);current.setTypeface(Typeface.DEFAULT,Typeface.BOLD);addView(current);
  working=new ProgressBar(c,null,android.R.attr.progressBarStyleHorizontal);working.setIndeterminate(true);working.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xffa66df7));addView(working,new LayoutParams(-1,dp(8)));working.setVisibility(GONE);
  addView(text("บันทึกเหตุการณ์จริง",16,0xffe1caff));history=text("",13,0xffe9e1f7);history.setTextIsSelectable(true);
  ScrollView scroll=new ScrollView(c);scroll.addView(history);addView(scroll,new LayoutParams(-1,0,1));
  Button settingsButton=new Button(c);settingsButton.setText("ตั้งค่า Connect");StudioStyle.button(settingsButton,false);settingsButton.setOnClickListener(v->settings.run());addView(settingsButton);
  Button stopButton=new Button(c);stopButton.setText("ปิด Connect");StudioStyle.button(stopButton,true);stopButton.setOnClickListener(v->stop.run());addView(stopButton);
 }
 private int dp(int n){return StudioStyle.dp(getContext(),n);}
 private TextView text(String value,int size,int color){TextView t=new TextView(getContext());t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,dp(6),0,dp(6));return t;}
 private static void set(TextView view,String value){if(!value.contentEquals(view.getText()))view.setText(value);}
 static String label(String phase){switch(phase){
  case "received":return "รับคำสั่ง";case "running":return "กำลังประมวลผลในเครื่อง";case "cached":return "ใช้ผลเดิมจาก Replay Cache";
  case "local_ok":return "ประมวลผลสำเร็จ · รอ Hub";case "local_error":return "ประมวลผลไม่สำเร็จ · รอ Hub";
  case "acknowledged":return "Hub ยืนยันรับผล";case "unconfirmed":return "สิ้นสุดรอบ · ยังไม่ได้รับการยืนยัน";default:return "ยังไม่มีคำสั่ง";
 }}
 void render(LiveCreatorJournal.Snapshot s,String connection,boolean allowed){
  set(state,allowed?connection:"ยังไม่ได้อนุญาตสิทธิ์อ่าน");working.setVisibility(allowed&&s.active?VISIBLE:GONE);
  set(current,allowed&&!s.operation.isEmpty()?s.operation+" · "+label(s.phase):"รอคำสั่งจาก Hub");
  StringBuilder rows=new StringBuilder();
  if(allowed)for(int i=s.events.size()-1;i>=0;i--){LiveCreatorJournal.Event e=s.events.get(i);rows.append(clock.format(new Date(e.time))).append("  ").append(e.operation).append("\n").append(label(e.phase)).append("\n\n");}
  set(history,rows.length()==0?"ยังไม่มีเหตุการณ์ในเซสชันนี้":rows.toString());
 }
}
