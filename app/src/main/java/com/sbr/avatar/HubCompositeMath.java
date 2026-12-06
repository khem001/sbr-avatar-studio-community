package com.sbr.avatar;
import java.io.IOException;
import java.util.Base64;
/** Same-canvas externally generated PNG replacement and mask-weighted premultiplied interpolation. */
final class HubCompositeMath {
 private static byte[] png(String uri)throws IOException{
  if(uri==null||!uri.startsWith(PngLayer.PREFIX)||uri.length()>PngLayer.PREFIX.length()+((PngLayer.MAX_BYTES+2)/3)*4)throw new IOException("PNG bounds");
  byte[] b;try{b=Base64.getDecoder().decode(uri.substring(PngLayer.PREFIX.length()));}catch(IllegalArgumentException e){throw new IOException("PNG encoding");}
  PngLayer.inspect(b);return b;
 }
 static void requireSameSize(String original,String replacement)throws IOException{
  byte[] a=png(original),b=png(replacement);
  for(int i=16;i<24;i++)if(a[i]!=b[i])throw new IOException("Replacement requires same pixel canvas");
 }
 static int mix(int old,int replacement,int amount){
  if(amount<=0)return old;if(amount>=255)return replacement;
  int a=old>>>24,b=replacement>>>24,inv=255-amount,weighted=a*inv+b*amount;
  int alpha=(weighted+127)/255;if(alpha==0)return 0;
  int out=alpha<<24;
  for(int shift=0;shift<=16;shift+=8){int x=(old>>>shift)&255,y=(replacement>>>shift)&255;int v=(x*a*inv+y*b*amount+weighted/2)/weighted;out|=v<<shift;}
  return out;
 }
}
