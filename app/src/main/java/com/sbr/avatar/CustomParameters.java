package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
/** Model-defined normalized channels. No scripts or custom-to-custom dependency graph. */
final class CustomParameters {
 static final int MAX=147;
 static final Set<String> BUILTIN=Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList("yaw","pitch","roll","blinkL","blinkR","jaw","smile","gazeX","gazeY","browL","browR","pucker","funnel")));
 static boolean validId(String id){return id!=null&&id.matches("cp_[A-Za-z][A-Za-z0-9_-]{0,35}");}
 static final class Definition{
  final String id,source;final double gain;
  Definition(String id,String source,double gain)throws IOException{
   if(!validId(id)||source==null||(!source.isEmpty()&&!BUILTIN.contains(source))||!Double.isFinite(gain)||Math.abs(gain)>1)throw new IOException("Invalid custom parameter");
   this.id=id;this.source=source;this.gain=gain;
  }
  double value(double input){return source.isEmpty()?0:Math.max(-1,Math.min(1,input*gain));}
 }
 static Set<String> validate(List<Definition> defs)throws IOException{
  if(defs.size()>MAX)throw new IOException("Too many custom parameters");
  Set<String> names=new LinkedHashSet<>(BUILTIN);for(Definition d:defs)if(!names.add(d.id))throw new IOException("Duplicate parameter");return names;
 }
}
