package com.sbr.avatar;
import android.content.Context;
import android.graphics.Color;
import android.webkit.*;
import android.view.*;
/** Shared native WebView creation and disposal; lifecycle owners still control rendering. */
final class RendererHost {
 private RendererHost(){}
 static WebView create(Context context){
  WebView view=new WebView(context);view.setBackgroundColor(Color.TRANSPARENT);WebSettings settings=view.getSettings();
  settings.setJavaScriptEnabled(true);settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setBlockNetworkLoads(true);settings.setAllowFileAccessFromFileURLs(false);settings.setAllowUniversalAccessFromFileURLs(false);settings.setDomStorageEnabled(false);settings.setBuiltInZoomControls(false);settings.setSupportZoom(false);settings.setJavaScriptCanOpenWindowsAutomatically(false);
  return view;
 }
 // Explicit network-enabled presentation profile. Never used by local model
 // rendering; the offline create() defaults remain unchanged.
 static WebView createPresentation(Context context){
  WebView view=create(context);WebSettings settings=view.getSettings();
  settings.setBlockNetworkLoads(false);settings.setDomStorageEnabled(true);
  settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  settings.setSupportMultipleWindows(false);settings.setMediaPlaybackRequiresUserGesture(true);
  settings.setSafeBrowsingEnabled(true);
  CookieManager.getInstance().setAcceptThirdPartyCookies(view,false);
  view.setBackgroundColor(Color.WHITE);
  return view;
 }
 static void load(WebView view,String url,String html){view.loadDataWithBaseURL(url,html,"text/html","UTF-8",null);}
 static void release(WebView view){
  if(view==null)return;
  // One failing runtime owner must not prevent disposal of the other owner
  // or the WebView itself.
  try{LargeRuntimeRenderer.release(view);}catch(RuntimeException ignored){}
  try{IkiRuntimeRenderer.release(view);}catch(RuntimeException ignored){}
  // WindowManager overlays must be removed by their owner before release.
  ViewParent parent=view.getParent();if(parent instanceof ViewGroup)try{((ViewGroup)parent).removeView(view);}catch(RuntimeException ignored){}
  try{view.onPause();}catch(RuntimeException ignored){}
  try{view.stopLoading();}catch(RuntimeException ignored){}
  try{view.destroy();}catch(RuntimeException ignored){}
 }
}
