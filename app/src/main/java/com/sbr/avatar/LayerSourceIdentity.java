package com.sbr.avatar;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/** Canonical source identity: dimensions and row-major Android ARGB bytes, not encoded PNG identity. */
final class LayerSourceIdentity {
 interface RowReader{void read(int y,int[] row);}
 private static void putInt(MessageDigest md,int v){md.update((byte)(v>>>24));md.update((byte)(v>>>16));md.update((byte)(v>>>8));md.update((byte)v);}
 private static String hex(MessageDigest md){StringBuilder b=new StringBuilder(64);for(byte v:md.digest())b.append(String.format(Locale.ROOT,"%02x",v&255));return b.toString();}
 static String pixels(int w,int h,RowReader reader,BooleanSupplier cancel)throws Exception{
  ImageMaskEngine.editorCount(w,h);MessageDigest md=MessageDigest.getInstance("SHA-256");putInt(md,w);putInt(md,h);
  int[] row=new int[w];byte[] bytes=new byte[w*4];
  for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);reader.read(y,row);for(int x=0;x<w;x++){int v=row[x],i=x*4;bytes[i]=(byte)(v>>>24);bytes[i+1]=(byte)(v>>>16);bytes[i+2]=(byte)(v>>>8);bytes[i+3]=(byte)v;}md.update(bytes);}
  ImageMaskEngine.check(cancel);return hex(md);
 }
 static String mask(int w,int h,byte[] mask,BooleanSupplier cancel)throws Exception{
  int n=ImageMaskEngine.editorCount(w,h);if(mask==null)return null;if(mask.length!=n)throw new IOException("Mask dimensions");
  MessageDigest md=MessageDigest.getInstance("SHA-256");putInt(md,w);putInt(md,h);
  for(int y=0;y<h;y++){ImageMaskEngine.check(cancel);md.update(mask,y*w,w);}ImageMaskEngine.check(cancel);return hex(md);
 }
}