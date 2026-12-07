package com.sbr.avatar;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import java.io.ByteArrayInputStream;
import java.util.Collections;
/** Local embedded renderer: reject external resource requests. */
final class RendererResourceGuard {
 static WebResourceResponse intercept(WebResourceRequest request){
  if("data".equals(request.getUrl().getScheme()))return null;
  return new WebResourceResponse("text/plain","UTF-8",403,"Forbidden",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
 }
}
