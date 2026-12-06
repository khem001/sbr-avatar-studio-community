package com.sbr.avatar;
public class RendererGateTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] a){
  check(!RendererGate.ready(-1));check(!RendererGate.ready(-2));check(!RendererGate.ready(-3));
  check(RendererGate.ready(0));check(RendererGate.ready(1));check(RendererGate.parse("null")==-1);
  check(!RendererGate.expired(1000,25999));check(RendererGate.expired(1000,26000));
  check(RendererGate.retry(-3,0));check(!RendererGate.retry(-3,1));check(!RendererGate.retry(-2,0));
  System.out.println("Renderer handshake policy tests passed");
 }
}
