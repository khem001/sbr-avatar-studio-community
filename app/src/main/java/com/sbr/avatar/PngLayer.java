package com.sbr.avatar;
import java.io.IOException;
import java.util.Base64;
import java.util.zip.CRC32;

/** Bounded static PNG data URI. No external URI, animation, or compressed metadata. */
final class PngLayer {
    static final String PREFIX="data:image/png;base64,";
    static final int MAX_BYTES=2*1024*1024, MAX_DIM=2048;
    static final long MAX_PIXELS=8_000_000L;
    static final int MAX_LAYERS=32;
    static final long MAX_TOTAL_BYTES=3*1024*1024L;
    static final class Budget {
        private final int layerLimit;
        Budget(){this(MAX_LAYERS);}
        Budget(int limit){if(limit<1||limit>320)throw new IllegalArgumentException("Invalid PNG count");layerLimit=limit;}
        int layers; long pixels,bytes;
        String accept(String value)throws IOException {
            if(!value.startsWith(PREFIX)||value.length()>PREFIX.length()+((MAX_BYTES+2)/3)*4)throw invalid();
            final byte[] data;
            try{data=Base64.getDecoder().decode(value.substring(PREFIX.length()));}catch(IllegalArgumentException e){throw invalid();}
            long px=inspect(data);
            if(layers+1>layerLimit||pixels+px>MAX_PIXELS||bytes+data.length>MAX_TOTAL_BYTES)throw new IOException("ภาพหลายชิ้นเกินขีดจำกัดโมเดล");
            layers++;pixels+=px;bytes+=data.length;
            return PREFIX+Base64.getEncoder().encodeToString(data);
        }
    }
    private static IOException invalid(){return new IOException("รองรับเฉพาะ PNG แบบฝัง Base64 ที่ถูกต้อง ขนาดไม่เกิน 2048×2048 และ 2 MB ต่อภาพ");}
    private static long u32(byte[] d,int p){return ((d[p]&255L)<<24)|((d[p+1]&255L)<<16)|((d[p+2]&255L)<<8)|(d[p+3]&255L);}
    static long inspect(byte[] d)throws IOException{return inspect(d,MAX_BYTES,MAX_DIM);}
    static final int CREATOR_MAX_BYTES=16*1024*1024,CREATOR_MAX_DIM=4096;
    static long inspectCreator(byte[] d)throws IOException{try{return inspect(d,CREATOR_MAX_BYTES,CREATOR_MAX_DIM);}catch(IOException e){throw new IOException("Invalid creator PNG (max 4096 x 4096 / 16 MiB)",e);}}
    private static long inspect(byte[] d,int maxBytes,int maxDim)throws IOException{
        byte[] sig={(byte)137,80,78,71,13,10,26,10};if(d==null||d.length<45||d.length>maxBytes)throw invalid();
        for(int i=0;i<8;i++)if(d[i]!=sig[i])throw invalid();
        int p=8,chunks=0;long pixels=0;boolean idat=false,end=false;
        while(p<=d.length-12){
            long len=u32(d,p);if(len>d.length-p-12||++chunks>1024)throw invalid();
            int n=(int)len;String type=new String(d,p+4,4,java.nio.charset.StandardCharsets.US_ASCII);
            if(!type.matches("[A-Za-z]{4}"))throw invalid();
            CRC32 crc=new CRC32();crc.update(d,p+4,n+4);if(crc.getValue()!=u32(d,p+8+n))throw invalid();
            if(chunks==1){
                if(!type.equals("IHDR")||n!=13)throw invalid();
                long width=u32(d,p+8),height=u32(d,p+12);
                if(width<1||height<1||width>maxDim||height>maxDim)throw invalid();
                pixels=width*height;
            }else if(type.equals("IHDR"))throw invalid();
            if(type.equals("acTL")||type.equals("fcTL")||type.equals("fdAT")||type.equals("iCCP")||type.equals("zTXt")||type.equals("iTXt"))throw invalid();
            if(Character.isUpperCase(type.charAt(0))&&!type.equals("IHDR")&&!type.equals("PLTE")&&!type.equals("IDAT")&&!type.equals("IEND"))throw invalid();
            if(type.equals("IDAT"))idat=true;
            p+=n+12;
            if(type.equals("IEND")){if(n!=0||!idat||p!=d.length)throw invalid();end=true;break;}
        }
        if(!end||pixels==0)throw invalid();return pixels;
    }
}
