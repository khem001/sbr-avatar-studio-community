package com.sbr.avatar;
/** SAF copying has an independent generation: picker pause/resume is not a cancellation. */
final class ReplayCopyGate{
 private ReplayCopyGate(){}
 static boolean allowed(boolean closed,long ticket,long current,boolean interrupted){return !closed&&!interrupted&&ticket==current;}
}
