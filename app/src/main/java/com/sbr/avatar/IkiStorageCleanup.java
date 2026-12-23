package com.sbr.avatar;

import java.io.*;
import java.nio.file.*;

/** Cold-process cleanup of only known, noncommitted Iki staging files.
 * Never sweeps model files, source hashes, recovery markers or guided handoffs. */
final class IkiStorageCleanup {
 private static final String UUID="[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}";
 private static boolean directory(File f)throws IOException{
  return f.isDirectory()&&!Files.isSymbolicLink(f.toPath())&&f.getCanonicalFile().equals(f.getAbsoluteFile());
 }
 private static boolean regular(File f)throws IOException{
  return f.isFile()&&!Files.isSymbolicLink(f.toPath())&&f.getCanonicalFile().equals(f.getAbsoluteFile());
 }
 private static void files(File dir,String pattern,boolean split)throws IOException{
  if(!directory(dir))return;
  java.util.regex.Pattern names=java.util.regex.Pattern.compile(pattern);
  try(DirectoryStream<Path> entries=Files.newDirectoryStream(dir.toPath())){for(Path path:entries){File f=path.toFile();
   String name=f.getName();
   if(names.matcher(name).matches()&&regular(f))Files.deleteIfExists(f.toPath());
   else if(split&&name.matches("iki-split-stage-[0-9]+")&&directory(f)){
    File[] children=f.listFiles();if(children==null)continue;
    boolean owned=true;
    for(File c:children)if(!regular(c)||!c.getName().matches("model\\.json|[a-f0-9]{64}\\.png")){owned=false;break;}
    if(owned){for(File c:children)Files.deleteIfExists(c.toPath());Files.deleteIfExists(f.toPath());}
   }
  }}
 }
 static void coldStart(File files,File cache)throws IOException{
  File root=files.getCanonicalFile(),cacheRoot=cache.getCanonicalFile();
  files(new File(root,"models"),"iki-save-"+UUID+"\\.tmp|iki-import-[0-9]+\\.tmp|iki-remote-[0-9]+\\.tmp",true);
  File draft=new File(root,"iki-rig-draft-v1");
  files(draft,"receive-"+UUID+"\\.tmp|pointer-[0-9]+\\.tmp",true);
  if(directory(draft)){String[] children=draft.list();if(children!=null&&children.length==0)Files.deleteIfExists(draft.toPath());}
  files(new File(root,"iki-source-v1"),"iki-source-[0-9]+\\.tmp",false);
  files(cacheRoot,"iki-import-[0-9]+\\.tmp|iki-guided-stage-[0-9]+\\.tmp|iki-handoff-[0-9]+\\.tmp|iki-bundle-[0-9]+\\.tmp|iki-remote-[0-9]+\\.json|iki-role-[0-9]+\\.png",false);
  files(new File(cacheRoot,"direct-upload-v1"),"upload-[0-9]+\\.tmp",false);
  files(new File(cacheRoot,"catalog-neutral-v1"),"thumb-[0-9]+\\.tmp",false);
  files(new File(root,"pinned-sam-v1"),"sam-[0-9]+\\.tmp",false);
  files(new File(root,"layer-batch-recovery-v1"),"stage-[0-9]+\\.tmp",false);
  files(new File(root,"layer-extension-recovery-v1"),"stage-[0-9]+\\.tmp",false);
  if(!directory(cacheRoot))return;
  try(DirectoryStream<Path> cutouts=Files.newDirectoryStream(cacheRoot.toPath())){for(Path path:cutouts){File dir=path.toFile();if(dir.getName().matches("cutout-"+UUID))
   files(dir,"iki-bundle-[0-9]+\\.tmp",false);}}
 }
}
