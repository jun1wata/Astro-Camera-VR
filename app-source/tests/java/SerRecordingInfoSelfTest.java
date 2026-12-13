package com.jun1wata.astrocameravr;

import java.io.IOException;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.time.*;
import java.util.Set;

public final class SerRecordingInfoSelfTest {
    static final class Target implements Ser16.Target {
        final Path root;
        final boolean failInfo;
        Path part;
        Target(Path root, boolean failInfo) { this.root = root; this.failInfo = failInfo; }
        public String reserveStem(String stem) {
            return SerRecordingInfo.unique(stem, name -> Files.exists(root.resolve(name)));
        }
        public FileChannel create(String name) throws IOException {
            part = root.resolve(name);
            return FileChannel.open(part, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        }
        public long space() { return Long.MAX_VALUE; }
        public void complete(String name) throws IOException {
            if (name == null) Files.delete(part);
            else Files.move(part, root.resolve(name));
        }
        public void metadata(String name, byte[] data) throws IOException {
            if (failInfo) throw new IOException("synthetic TXT failure");
            Files.write(root.resolve(name), data, StandardOpenOption.CREATE_NEW);
        }
    }

    static void check(boolean condition, Object detail) {
        if (!condition) throw new AssertionError(detail);
    }

    public static void main(String[] args) throws Exception {
        Instant pressed = Instant.parse("2026-12-13T07:26:28Z");
        var info = new SerRecordingInfo(pressed, ZoneId.of("Asia/Tokyo"), "0.2.10.16", "QHY5III585C",
                "2026-12-13/flat/test.png", true, 482, 0, 1, 1, 0,
                new SerRecordingInfo.Settings(21936.7,131,19,16));
        check(info.stem().equals("16_26_28"), info.stem());
        check(SerRecordingInfo.unique(info.stem(),Set.of("16_26_28.CameraSettings.txt","16_26_28_02.ser.part")::contains)
                .equals("16_26_28_03"), "collision");
        Path root=Files.createTempDirectory("ser-meta");
        ByteBuffer frame=ByteBuffer.allocateDirect(64*64*2).order(ByteOrder.LITTLE_ENDIAN);
        frame.putShort(0,(short)0xbf00);
        Instant f0=pressed.plusMillis(100);
        ByteBuffer flatSample=ByteBuffer.allocate(64*64*2).order(ByteOrder.LITTLE_ENDIAN);
        for(int i=0;i<64*64;i++) flatSample.putShort((short)12000);
        flatSample.flip();
        var stack=new Flat16.Stack(new Flat16.Key(64,64,482,0,1,1,0,8));
        for(int i=0;i<Flat16.FRAMES;i++) stack.add(flatSample);
        Flat16 master=stack.buildFlat();
        Target ok=new Target(root,false);
        Ser16 ser=new Ser16(ok,64,64,8,master,info);
        ser.offer(frame,f0);
        ser.settingsChanged(f0.plusMillis(50),1,new SerRecordingInfo.Settings(18000,146,20,16));
        ser.offer(frame,f0.plusMillis(100));
        ser.stop();
        String name=info.stem();
        check(!ser.writerRunning() && ser.serSaved && !ser.settingsFailed, "SER status");
        String txt=Files.readString(root.resolve(name+".CameraSettings.txt"));
        for(String line : new String[]{"[QHY5III585C]","Capture Area=64x64","ROI=482,0,64,64",
                "Colour Space=RAW16","Bayer Pattern=RGGB","Exposure=21.9367ms","Exposure=18.0000ms",
                "Gain=131","Gain=146","Offset=19","Offset=20","FlatCorrection=On","FlatFile=2026-12-13/flat/test.png",
                "StartCapture=2026-12-13T07:26:28.100Z","EndCapture=2026-12-13T07:26:28.200Z",
                "FramesCaptured=2","ActualFrameRate=10.0000fps"})
            check(txt.contains(line),line);
        ByteBuffer bytes=ByteBuffer.wrap(Files.readAllBytes(root.resolve(name+".ser"))).order(ByteOrder.LITTLE_ENDIAN);
        check(bytes.remaining()==178+2*(64*64*2+8) && bytes.getInt(38)==2
                && (bytes.getShort(178)&65535)==0xbf00,"SER payload/trailer");
        Ser16 fail=new Ser16(new Target(root,true),64,64,8,null,info);
        fail.offer(frame,f0);
        fail.stop();
        check(fail.serSaved && fail.settingsFailed && Files.isRegularFile(root.resolve(name+"_02.ser")),
                "TXT failure must not remove the SER");
        Ser16 empty=new Ser16(ok,64,64,8,null,info);
        empty.stop();
        check(!empty.serSaved && !Files.exists(root.resolve(name+"_03.ser"))
                && !Files.exists(root.resolve(name+"_03.CameraSettings.txt")), "no settings with empty SER");
        try (var files=Files.list(root)) {
            for(Path file:files.toList()) Files.delete(file);
        }
        Files.delete(root);
        System.out.println("PASS SER filename/timezone, collision handling, precise TXT, unchanged SER and TXT failure isolation");
    }
}