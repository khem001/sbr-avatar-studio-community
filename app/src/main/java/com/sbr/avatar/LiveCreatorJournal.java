package com.sbr.avatar;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
/** Bounded in-memory lifecycle, no payloads or IDs. */
final class LiveCreatorJournal {
 static final int LIMIT=60;
 static final class Event {
  final long time;final String operation,phase;
  Event(long t,String o,String p){time=t;operation=o;phase=p;}
 }
 static final class Snapshot {
  final List<Event> events;final String operation,phase;final boolean active;
  Snapshot(List<Event> e,String o,String p,boolean a){events=e;operation=o;phase=p;active=a;}
 }
 private final ArrayDeque<Event> events=new ArrayDeque<>();
 private long sequence,active;private String operation="",phase="idle";
 synchronized long begin(String op,long now){if(active!=0)interrupt(now);operation=op!=null&&op.matches("[a-zA-Z0-9_.-]{1,64}")?op:"unknown";active=++sequence;add("received",now);return active;}
 synchronized void running(long t,boolean cached,long now){if(t!=0&&t==active&&"received".equals(phase))add(cached?"cached":"running",now);}
 synchronized void local(long t,boolean ok,long now){if(t!=0&&t==active)add(ok?"local_ok":"local_error",now);}
 synchronized void acknowledged(long t,long now){if(t!=0&&t==active){add("acknowledged",now);active=0;}}
 synchronized void interrupt(long now){if(active!=0){add("unconfirmed",now);active=0;}}
 synchronized void clear(){events.clear();active=0;operation="";phase="idle";}
 synchronized Snapshot snapshot(){return new Snapshot(new ArrayList<>(events),operation,phase,active!=0);}
 private void add(String value,long now){phase=value;if(events.size()==LIMIT)events.removeFirst();events.addLast(new Event(now,operation,value));}
}
