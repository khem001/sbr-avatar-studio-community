package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
public final class DeformerGraphTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Run{void run()throws Exception;}
 static void reject(Run r)throws Exception{try{r.run();}catch(IOException expected){return;}throw new AssertionError("Invalid graph accepted");}
 static DeformerGraph.Node node(String id,String parent)throws Exception{return new DeformerGraph.Node(id,parent,"roll",10,20,10,0,0,0,0);}
 public static void main(String[] args)throws Exception{
  DeformerGraph.Node root=node("root",""),child=new DeformerGraph.Node("child","root","roll",10,20,0,0,45,0,0);
  ok(DeformerGraph.validate(Arrays.asList(root,child)).size()==2);
  double[] n=root.matrix(0);ok(n[0]==1&&n[3]==1&&n[4]==0&&n[5]==0);
  double[] m=DeformerGraph.compose(root.matrix(1),child.matrix(1));
  ok(Math.abs(m[0]*10+m[2]*20+m[4]-20)<1e-8&&Math.abs(m[1]*10+m[3]*20+m[5]-20)<1e-8);
  reject(()->DeformerGraph.validate(Arrays.asList(child,root)));reject(()->DeformerGraph.validate(Arrays.asList(root,root)));
  reject(()->DeformerGraph.validate(Arrays.asList(root,node("a","root"),node("b","a"),node("c","b"),node("d","c"))));
  reject(()->new DeformerGraph.Node("bad","","roll",10,20,0,0,46,0,0));
  LinkedHashMap<String,String> parents=new LinkedHashMap<>();parents.put("child","root");parents.put("root","");parents.put("other","");
  List<String> ordered=DeformerGraph.order(parents);ok(ordered.indexOf("root")<ordered.indexOf("child"));
  parents.put("root","child");reject(()->DeformerGraph.order(parents));
  parents.put("root","missing");reject(()->DeformerGraph.order(parents));
  parents.clear();parents.put("a","");parents.put("b","a");parents.put("c","b");parents.put("d","c");parents.put("e","d");reject(()->DeformerGraph.order(parents));
  System.out.println("Deformer hierarchy bounds, neutral, parent-child composition and reparent validation passed");
 }
}
