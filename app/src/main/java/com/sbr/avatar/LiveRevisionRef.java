package com.sbr.avatar;
import java.util.*;
/** A validated, session-local pointer, never a copy of model data. */
final class LiveRevisionRef {
 final String project,operation;final long revision;final Set<String> requestedLayers;
 private LiveRevisionRef(String p,long r,String o,Set<String> layers){project=p;revision=r;operation=o;requestedLayers=Collections.unmodifiableSet(new LinkedHashSet<>(layers));}
 static LiveRevisionRef local(String project,long revision){
  if((project==null||!project.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))||revision<1)return null;
  return new LiveRevisionRef(project,revision,"local.revision",Collections.emptySet());
 }
 static boolean writes(String op){return Arrays.asList("draft.create","draft.create_image","draft.create_asset","draft.patch","draft.restore").contains(op);}
 static LiveRevisionRef of(String project,long revision,String operation,Collection<String> requested){
  if(!writes(operation)||project==null||!project.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")||revision<1)return null;
  Set<String> ids=new LinkedHashSet<>();if(requested!=null)for(String id:requested){if(id!=null&&id.matches("[A-Za-z][A-Za-z0-9_-]{0,39}"))ids.add(id);if(ids.size()>=32)break;}
  return new LiveRevisionRef(project,revision,operation,ids);
 }
}
