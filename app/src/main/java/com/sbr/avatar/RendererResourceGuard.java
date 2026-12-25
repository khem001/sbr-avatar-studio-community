package com.sbr.avatar;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.util.Collections;
/** Local embedded renderer: reject external resource requests. */
final class RendererResourceGuard {
 /** For existing guarded callers; keep callback overrides in their original owners. */
 static class Client extends WebViewClient {
  @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){WebResourceResponse iki=IkiRuntimeRenderer.intercept(view,request);if(iki!=null)return iki;WebResourceResponse local=LargeRuntimeRenderer.intercept(view,request);return local==null?intercept(request):local;}
  @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){return LargeRuntimeRenderer.attached(view)||IkiRuntimeRenderer.attached(view);}
 }
 static WebResourceResponse blockedIki(){return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));}
 static WebResourceResponse intercept(WebResourceRequest request){
  if("data".equals(request.getUrl().getScheme()))return null;
  return new WebResourceResponse("text/plain","UTF-8",403,"Forbidden",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
 }
}
