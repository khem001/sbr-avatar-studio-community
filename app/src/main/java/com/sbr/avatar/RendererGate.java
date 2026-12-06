package com.sbr.avatar;
final class RendererGate {
 static final long TIMEOUT_MS=25000;
 static final String READY_PROBE="(function(){if(window.sbrState==='contextlost')return -3;if(window.sbrState==='error')return -2;if(window.sbrState!=='loaded'||typeof window.setPose!=='function')return -1;if(typeof window.sbrFrames==='number')return window.sbrFrames>0?window.sbrFrames:-1;return 0;})()";
 static int parse(String value){try{return Integer.parseInt(value);}catch(Exception e){return -1;}}
 static boolean ready(int code){return code>=0;}
 static boolean expired(long started,long now){return now-started>=TIMEOUT_MS;}
 static boolean retry(int code,int retries){return code==-3&&retries<1;}
}
