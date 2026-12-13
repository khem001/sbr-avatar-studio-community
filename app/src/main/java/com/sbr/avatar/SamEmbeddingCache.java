package com.sbr.avatar;

/** One editor-local embedding. No native sessions or disk cache; epoch prevents late writes after eviction. */
final class SamEmbeddingCache {
 static final int ELEMENTS=256*64*64;
 private long epoch;
 private Object source;
 private String model;
 private float[] embedding;
 synchronized long ticket(){return epoch;}
 synchronized float[] get(long ticket,Object source,String model){
  return ticket==epoch&&this.source==source&&model!=null&&model.equals(this.model)?embedding:null;
 }
 synchronized boolean put(long ticket,Object source,String model,float[] value){
  if(ticket!=epoch||source==null||model==null||value==null||value.length!=ELEMENTS)return false;
  this.source=source;this.model=model;embedding=value;return true;
 }
 synchronized void clear(){epoch++;source=null;model=null;embedding=null;}
}
