package com.sbr.avatar;
import java.io.*;
/** Disk reserve, not a count limit. Already-staged files need only the reserve. */
final class LibraryStorage {
 static final long RESERVE=128L*1024*1024;
 static boolean enough(long free,long incoming){return free>=RESERVE&&incoming>=0&&incoming<=free-RESERVE;}
 static void require(File directory,long incoming)throws IOException{if(!enough(directory.getUsableSpace(),incoming))throw new IOException("พื้นที่ว่างไม่พอสำหรับโมเดล");}
}
