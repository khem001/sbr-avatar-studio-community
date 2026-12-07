package com.sbr.avatar;
public final class KeyformHistoryTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  KeyformHistory h=new KeyformHistory();ok(h.record("a",null,"one"));ok(h.record("b","x","y"));
  KeyformHistory.Edit e=h.peek(false);ok(e.id.equals("b"));h.applied(false,e);ok(h.redoCount()==1&&h.undoCount()==1);
  h.applied(true,e);ok(h.undoCount()==2&&h.redoCount()==0);
  h.applied(false,e);ok(!h.record("a","one","one")&&h.redoCount()==1);h.record("a","one","two");ok(h.redoCount()==0);
  for(int i=0;i<30;i++)h.record("a","a"+i,"b"+i);ok(h.undoCount()==20);
  h.record("a",null,"x".repeat(KeyformHistory.MAX_CHARS));ok(h.undoCount()==0);
  h.record("a",null,"x".repeat(600000));h.record("b",null,"y".repeat(600000));ok(h.undoCount()==1);h.clear();ok(h.undoCount()==0&&h.redoCount()==0);
  System.out.println("Keyform history limits, undo/redo and branch invalidation passed");
 }
}
