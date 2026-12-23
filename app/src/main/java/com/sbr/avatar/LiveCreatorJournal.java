package com.sbr.avatar;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
/** Bounded in-memory lifecycle, no payloads or IDs. */
final class LiveCreatorJournal {
 static final int LIMIT=60;
 static final class Event {
  final long time;final String operation,phase,detail;
  Event(long t,String o,String p){this(t,o,p,"");}
  Event(long t,String o,String p,String d){time=t;operation=o;phase=p;detail=d;}
 }
 static final class Snapshot {
  final List<Event> events;final String operation,phase;final boolean active;
  final String detail;final long startedAt,updatedAt;final int acknowledged,unconfirmed,localErrors;
  Snapshot(List<Event> e,String o,String p,boolean a){this(e,o,p,a,0,0);}
  Snapshot(List<Event> e,String o,String p,boolean a,long started,long updated){
   events=e;operation=o;phase=p;active=a;startedAt=started;updatedAt=updated;detail=e.isEmpty()?"":e.get(e.size()-1).detail;
   int ack=0,uncertain=0,errors=0;
   for(Event event:e){if("acknowledged".equals(event.phase))ack++;else if("unconfirmed".equals(event.phase))uncertain++;else if("local_error".equals(event.phase))errors++;}
   acknowledged=ack;unconfirmed=uncertain;localErrors=errors;
  }
  long elapsed(long now){return startedAt<=0?0:Math.max(0,(active?now:updatedAt)-startedAt);}
 }
 private final ArrayDeque<Event> events=new ArrayDeque<>();
 private Snapshot cachedSnapshot;
 private long sequence,active,startedAt,updatedAt;private String operation="",phase="idle";
 synchronized long begin(String op,long now){if(active!=0)interrupt(now);operation=op!=null&&op.matches("[a-zA-Z0-9_.-]{1,64}")?op:"unknown";active=++sequence;startedAt=now;add("received",now);return active;}
 synchronized void running(long t,boolean cached,long now){if(t!=0&&t==active&&"received".equals(phase))add(cached?"cached":"running",now);}
 synchronized void step(long t,String type,String layer,int index,int total,boolean finished,long now){
  if(t==0||t!=active||!"running".equals(phase)||total<1||total>16||index<1||index>total||type==null||!type.matches("[a-z][a-z0-9_.-]{0,39}"))return;
  String safe=layer!=null&&layer.matches("[A-Za-z][A-Za-z0-9_-]{0,39}")?" · "+layer:"";
  String detail=index+"/"+total+" · "+type+safe+(finished?" · ประมวลผลแล้ว (ยังไม่บันทึก)":" · กำลังประมวลผล");
  cachedSnapshot=null;updatedAt=now;if(events.size()==LIMIT)events.removeFirst();events.addLast(new Event(now,operation,phase,detail));
 }
 synchronized void local(long t,boolean ok,long now){if(t!=0&&t==active)add(ok?"local_ok":"local_error",now);}
 synchronized void acknowledged(long t,long now){if(t!=0&&t==active){add("acknowledged",now);active=0;}}
 synchronized void interrupt(long now){if(active!=0){add("unconfirmed",now);active=0;}}
 synchronized void clear(){if(events.isEmpty()&&active==0&&startedAt==0&&updatedAt==0&&operation.isEmpty()&&"idle".equals(phase))return;cachedSnapshot=null;events.clear();active=0;startedAt=updatedAt=0;operation="";phase="idle";}
 synchronized Snapshot snapshot(){if(cachedSnapshot==null)cachedSnapshot=new Snapshot(java.util.Collections.unmodifiableList(new ArrayList<>(events)),operation,phase,active!=0,startedAt,updatedAt);return cachedSnapshot;}
 private void add(String value,long now){cachedSnapshot=null;phase=value;updatedAt=now;if(events.size()==LIMIT)events.removeFirst();events.addLast(new Event(now,operation,value));}
}
