package com.sbr.avatar;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.widget.Button;
import android.graphics.Typeface;
import android.view.Gravity;

/** Shared lightweight native styling. No renderer or session state. */
final class StudioStyle {
 static int dp(Context c,float value){return Math.round(value*c.getResources().getDisplayMetrics().density);}
 static GradientDrawable shape(Context c,int color,int radius,int stroke){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(c,radius));if(stroke!=0)d.setStroke(dp(c,1),stroke);return d;}
 static Drawable ripple(Context c,int color,int radius,int stroke){return new RippleDrawable(ColorStateList.valueOf(0x226545bd),shape(c,color,radius,stroke),shape(c,0xffffffff,radius,0));}
 static void button(Button b,boolean primary){
  Context c=b.getContext();b.setAllCaps(false);b.setTextSize(14);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);b.setGravity(Gravity.CENTER);
  b.setMinHeight(dp(c,48));b.setMinimumHeight(dp(c,48));b.setPadding(dp(c,10),dp(c,8),dp(c,10),dp(c,8));b.setBackgroundTintList(null);
  b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{primary?0xffddd5ef:0xff898393,primary?StudioLayout.WHITE:StudioLayout.PURPLE}));
  b.setBackground(new InsetDrawable(ripple(c,primary?StudioLayout.PURPLE:StudioLayout.WHITE,10,primary?0:StudioLayout.LINE),dp(c,2)));
 }
 static void darkButton(Button b,boolean primary){button(b,primary);Context c=b.getContext();b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{0xff898393,StudioLayout.DARK_TEXT}));b.setBackground(new InsetDrawable(ripple(c,primary?StudioLayout.PURPLE:StudioLayout.DARK_CONTROL,10,StudioLayout.DARK_LINE),dp(c,4)));}
 static void dangerButton(Button b){darkButton(b,false);b.setBackground(new InsetDrawable(ripple(b.getContext(),StudioLayout.DANGER,10,0xffbd536c),dp(b.getContext(),4)));}
 static void sectionButton(Button b,boolean primary){button(b,primary);android.view.ViewGroup.LayoutParams raw=b.getLayoutParams();if(raw instanceof android.widget.LinearLayout.LayoutParams){android.widget.LinearLayout.LayoutParams p=(android.widget.LinearLayout.LayoutParams)raw;p.bottomMargin=dp(b.getContext(),8);b.setLayoutParams(p);}}
 static void destructiveButton(Button b){button(b,false);b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{0xff898393,StudioLayout.DANGER}));}
 static void title(android.widget.TextView t){t.setTextColor(StudioLayout.INK);t.setTextSize(23);t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);}
 static void status(android.widget.TextView t){Context c=t.getContext();t.setTextColor(StudioLayout.INK);t.setTextSize(14);t.setPadding(dp(c,12),dp(c,8),dp(c,12),dp(c,8));t.setBackground(shape(c,StudioLayout.PALE,10,StudioLayout.LINE));}
 static void panel(android.view.View v){v.setBackground(shape(v.getContext(),StudioLayout.WHITE,14,StudioLayout.LINE));}
 /** Install a single inset owner before attaching the Activity content.
  * Existing design padding is captured once, never added repeatedly.
  * API 29 retains native decor fitting; API 30+ uses measured safe areas.
  * This does not alter secure-window flags or renderer/session ownership. */
 static void content(android.app.Activity activity,android.view.View root,boolean dark){
  android.view.Window window=activity.getWindow();
  if(root.getBackground()==null)root.setBackgroundColor(dark?StudioLayout.DARK_BG:StudioLayout.BG);
  if(android.os.Build.VERSION.SDK_INT>=30){
   window.setDecorFitsSystemWindows(false);
   final int l=root.getPaddingLeft(),t=root.getPaddingTop(),r=root.getPaddingRight(),b=root.getPaddingBottom();
   window.setSoftInputMode((window.getAttributes().softInputMode&~android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)|android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
   root.setOnApplyWindowInsetsListener((v,insets)->{
    android.graphics.Insets safe=insets.getInsets(android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout()|android.view.WindowInsets.Type.ime());
    int left=l+safe.left,top=t+safe.top,right=r+safe.right,bottom=b+safe.bottom;
    if(v.getPaddingLeft()!=left||v.getPaddingTop()!=top||v.getPaddingRight()!=right||v.getPaddingBottom()!=bottom)v.setPadding(left,top,right,bottom);
    return insets;
   });
  }
  activity.setContentView(root);systemBars(activity,dark);root.requestApplyInsets();
 }
 static void systemBars(android.app.Activity activity,boolean dark){
  android.view.Window window=activity.getWindow();int color=dark?StudioLayout.DARK_BG:StudioLayout.BG;
  window.setStatusBarColor(color);window.setNavigationBarColor(color);
  if(android.os.Build.VERSION.SDK_INT>=30){
   android.view.WindowInsetsController controller=window.getInsetsController();
   int mask=android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
   if(controller!=null)controller.setSystemBarsAppearance(dark?0:mask,mask);
  }else{
   android.view.View decor=window.getDecorView();
   int mask=android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
   decor.setSystemUiVisibility((decor.getSystemUiVisibility()&~mask)|(dark?0:mask));
  }
 }
 private StudioStyle(){}
}
