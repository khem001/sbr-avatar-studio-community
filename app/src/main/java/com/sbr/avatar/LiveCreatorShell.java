package com.sbr.avatar;
import android.app.Activity;
import android.content.res.Configuration;
import android.widget.*;
/** Native status and evidence panel; never creates a model renderer. */
final class LiveCreatorShell extends LinearLayout {
 final LiveCreatorPanel panel;
 LiveCreatorShell(Activity a,Runnable settings,Runnable stop,Runnable replay){
  super(a);setOrientation(VERTICAL);setPadding(StudioStyle.dp(a,8),StudioStyle.dp(a,4),StudioStyle.dp(a,8),StudioStyle.dp(a,6));
  LinearLayout bar=new LinearLayout(a);
  Button back=new Button(a);back.setText("‹");back.setContentDescription("กลับไปตั้งค่า Connect");StudioStyle.darkButton(back,false);back.setOnClickListener(v->settings.run());bar.addView(back,new LayoutParams(StudioStyle.dp(a,48),-2));
  TextView heading=new TextView(a);heading.setText("Connect · Iki Monitor");heading.setTextColor(StudioLayout.DARK_TEXT);heading.setTextSize(16);heading.setGravity(android.view.Gravity.CENTER_VERTICAL);bar.addView(heading,new LayoutParams(0,-1,1));addView(bar,new LayoutParams(-1,-2));
  panel=new LiveCreatorPanel(a,settings,stop,replay);addView(panel,new LayoutParams(-1,0,1));
 }
}
