package com.sbr.avatar;
import java.util.*;
/** In-memory keyform gesture history; no PNG or Bitmap snapshots. */
final class KeyformHistory {
 static final int MAX_STEPS=20, MAX_CHARS=1024*1024;
 static final class Edit {
  final String id,before,after;
  Edit(String id,String before,String after){this.id=id;this.before=before;this.after=after;}
  int chars(){return id.length()+(before==null?0:before.length())+(after==null?0:after.length());}
 }
 private final Deque<Edit> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
 private int chars;
 void clear(){undo.clear();redo.clear();chars=0;}
 int undoCount(){return undo.size();}int redoCount(){return redo.size();}
 Edit peek(boolean reverse){return (reverse?redo:undo).peekLast();}
 boolean record(String id,String before,String after){
  if(Objects.equals(before,after))return false;
  while(!redo.isEmpty())chars-=redo.removeLast().chars();
  Edit e=new Edit(id,before,after);
  if(e.chars()>MAX_CHARS){clear();return false;}
  undo.addLast(e);chars+=e.chars();
  while(undo.size()>MAX_STEPS||chars>MAX_CHARS)chars-=undo.removeFirst().chars();
  return true;
 }
 void applied(boolean reverse,Edit expected){
  Deque<Edit> from=reverse?redo:undo,to=reverse?undo:redo;
  if(from.peekLast()!=expected)throw new IllegalStateException("History changed");
  to.addLast(from.removeLast());
 }
}
