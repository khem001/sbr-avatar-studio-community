package com.sbr.avatar;
import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.util.Base64;

public class PngLayerTest {
    static void check(boolean value){if(!value)throw new AssertionError();}
    static void reject(RunnableIO r)throws Exception{try{r.run();throw new AssertionError("expected rejection");}catch(IOException expected){}}
    interface RunnableIO{void run()throws Exception;}
    static byte[] png(int w,int h)throws Exception{ByteArrayOutputStream b=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB),"png",b);return b.toByteArray();}
    static String uri(byte[] b){return PngLayer.PREFIX+Base64.getEncoder().encodeToString(b);}
    public static void main(String[] a)throws Exception{
        byte[] good=png(8,8);check(PngLayer.inspect(good)==64);
        PngLayer.Budget b=new PngLayer.Budget();check(b.accept(uri(good)).equals(uri(good)));
        reject(()->b.accept("https://example.com/a.png"));reject(()->b.accept("data:image/svg+xml;base64,AAAA"));reject(()->b.accept(PngLayer.PREFIX+"!!!!"));
        byte[] bad=good.clone();bad[20]^=1;reject(()->PngLayer.inspect(bad));reject(()->PngLayer.inspect(java.util.Arrays.copyOf(good,good.length-1)));
        reject(()->PngLayer.inspect(png(2049,1)));
        for(int i=1;i<32;i++)b.accept(uri(good));reject(()->b.accept(uri(good)));
        PngLayer.Budget pixels=new PngLayer.Budget();String large=uri(png(2000,2000));pixels.accept(large);pixels.accept(large);reject(()->pixels.accept(large));
        System.out.println("PNG layer validation passed");
    }
}
