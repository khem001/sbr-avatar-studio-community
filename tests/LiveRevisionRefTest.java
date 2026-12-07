package com.sbr.avatar;
import java.util.*;
public final class LiveRevisionRefTest {
 private static void check(boolean yes){if(!yes)throw new AssertionError();}
 public static void main(String[] args){
  String id="12345678-1234-1234-1234-123456789abc";
  LiveRevisionRef ref=LiveRevisionRef.of(id,2,"draft.patch",Arrays.asList("hair","hair","eyes","bad id"));
  check(ref!=null&&ref.revision==2&&ref.requestedLayers.size()==2&&ref.requestedLayers.contains("hair"));
  check(LiveRevisionRef.of(id,0,"draft.patch",null)==null);check(LiveRevisionRef.of("../bad",1,"draft.patch",null)==null);
  check(LiveRevisionRef.of(id,1,"draft.patch_check",null)==null);check(LiveRevisionRef.of(id,1,"draft.preview",null)==null);
  check(LiveRevisionRef.of(id,1,"draft.create_asset",null)!=null);check(LiveRevisionRef.of(id,3,"draft.restore",null)!=null);
  List<String> many=new ArrayList<>();for(int i=0;i<100;i++)many.add("layer"+i);check(LiveRevisionRef.of(id,3,"draft.patch",many).requestedLayers.size()==32);
  System.out.println("LiveRevisionRefTest passed");
 }
}
