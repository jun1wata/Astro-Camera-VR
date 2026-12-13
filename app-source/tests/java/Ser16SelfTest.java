package com.jun1wata.astrocameravr;

import java.nio.*;
import java.nio.file.*;
import java.time.Instant;

public class Ser16SelfTest {
    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory("ser16-test");
        ByteBuffer frame = ByteBuffer.allocateDirect(8192).order(ByteOrder.LITTLE_ENDIAN);
        for (int shift : new int[]{0,2,4}) {
            for (int i=0;i<4096;i++) frame.putShort(i*2,(short)(i<<shift));
            SerRange range = new SerRange();
            range.observe(frame,4096);
            if (range.shift != shift+4) throw new AssertionError(range.shift);
        }
        Ser16 recorder = new Ser16(temp.toFile(),64,64,8);
        for (int i=0;i<3;i++) {
            frame.putShort(0,(short)(0xabcd+i));
            recorder.offer(frame,Instant.EPOCH.plusMillis(i));
        }
        System.out.println(recorder.stop());
        Path file = temp.resolve(temp.toFile().list()[0]);
        ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(file)).order(ByteOrder.LITTLE_ENDIAN);
        if (!file.toString().endsWith(".ser") || b.capacity()!=178+8200*3 || b.getInt(18)!=8
                || b.getInt(22)!=0 || b.getInt(34)!=16 || b.getInt(38)!=3
                || b.getLong(170)!=621355968000000000L) throw new AssertionError();
        for(int i=0;i<3;i++) {
            if (b.getLong(178+8192*3+i*8)!=621355968000000000L+i*10000L) throw new AssertionError();
            for(int j=0;j<4096;j++)
                if ((b.getShort(178+i*8192+j*2)&65535)!=(j==0?0xabcd+i:j<<4)) throw new AssertionError();
        }
        Files.delete(file);
        Files.delete(temp);
        System.out.println("PASS 12/14/16, RAW pixels, header, UTC trailer");
    }
}
