package com.jun1wata.astrocameravr;
import java.nio.*;
import java.nio.file.*;
import java.io.*;
import java.time.*;
public class SerLongTest {
 public static void main(String[] args) throws Exception {
  int n=Integer.parseInt(args[0]), w=Integer.parseInt(args[1]), h=Integer.parseInt(args[2]);
  Path dir=Files.createTempDirectory("ser-long");
  int size=w*h*2;
  Ser16 ser=new Ser16(dir.toFile(),w,h,8);
  ByteBuffer pixels=ByteBuffer.allocateDirect(size).order(ByteOrder.LITTLE_ENDIAN);
  for(int i=0;i<n;i++) {
   while(i-ser.written>=3 && ser.error.isEmpty()) Thread.yield();
   if(!ser.error.isEmpty())throw new IOException(ser.error);
   pixels.putInt(0,i);
   pixels.putInt(size-4,~i);
   ser.offer(pixels,Instant.EPOCH.plusMillis(i));
  }
  System.out.println(ser.stop());
  File[] files=dir.toFile().listFiles();
  if(files.length!=1 || !files[0].getName().endsWith(".ser") || ser.dropped!=0) throw new AssertionError();
  try(RandomAccessFile f=new RandomAccessFile(files[0],"r")){
   if(f.length()!=178L+n*(size+8L))throw new AssertionError();
   f.seek(38);
   if(Integer.reverseBytes(f.readInt())!=n)throw new AssertionError();
   for(int i=0;i<n;i++){
    long offset=178L+(long)i*size;
    f.seek(offset);
    if(Integer.reverseBytes(f.readInt())!=i)throw new AssertionError();
    f.seek(offset+size-4);
    if(Integer.reverseBytes(f.readInt())!=~i)throw new AssertionError();
   }
   for(int i=0;i<n;i++)if(Long.reverseBytes(f.readLong())!=621355968000000000L+i*10000L)throw new AssertionError();
   System.out.println("PASS single file "+f.length()+" bytes");
  }
  Files.delete(files[0].toPath());Files.delete(dir);
 }
}
