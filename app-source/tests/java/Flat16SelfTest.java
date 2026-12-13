package com.jun1wata.astrocameravr;

import java.io.IOException;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.time.Instant;

public final class Flat16SelfTest {
    private static final int W=64, H=64, SIZE=W*H;
    private static final Flat16.Key K=new Flat16.Key(W,H,0,0,1,1,0,8);
    private interface Pixel { int get(int x,int y); }
    private static ByteBuffer frame(Pixel f) {
        ByteBuffer b=ByteBuffer.allocateDirect(SIZE*2).order(ByteOrder.LITTLE_ENDIAN);
        for(int y=0;y<H;y++) for(int x=0;x<W;x++) b.putShort((short)f.get(x,y));
        b.flip();
        return b;
    }
    private static void eq(long a,long b) {
        if(a!=b) throw new AssertionError(a+" != "+b);
    }
    private static int brightness(int x,int y){ return 7000+(x&1)*1600+(y&1)*2300; }
    private static void reject(Flat16.Stack s, ByteBuffer b, Flat16.Problem wanted) throws Exception {
        try { s.add(b); throw new AssertionError("accepted bad frame "+wanted); }
        catch(Flat16.Rejected e){ if(e.problem!=wanted) throw e; }
    }
    public static void main(String[] args) throws Exception {
        Flat16.Stack rejected=new Flat16.Stack(K);
        reject(rejected,frame((x,y)->600),Flat16.Problem.FLAT_DIM);
        reject(rejected,frame((x,y)->65520),Flat16.Problem.FLAT_CLIPPED);
        rejected.add(frame((x,y)->10000));
        reject(rejected,frame((x,y)->12500),Flat16.Problem.LIGHT_CHANGED);
        eq(rejected.count,1);
        Flat16.Stack uneven=new Flat16.Stack(K);
        for(int i=0;i<Flat16.FRAMES;i++) uneven.add(frame((x,y)-> x%4==2 ? 0 : 9000));
        try { uneven.buildFlat(); throw new AssertionError("pattern holes"); }
        catch(Flat16.Rejected e) { if(e.problem!=Flat16.Problem.FLAT_UNEVEN) throw e; }

        Flat16.Stack stack=new Flat16.Stack(K);
        eq(Flat16.FRAMES,20);
        for(int n=0;n<Flat16.FRAMES;n++){
            final int delta = n < 10 ? -100 : 100;
            stack.add(frame((x,y)->brightness(x,y)*(x<W/2?2:1)+delta));
            if (n==9) {
                try { stack.averageRaw(); throw new AssertionError("premature frame average"); }
                catch (IllegalStateException expected) {}
            }
        }
        eq(stack.count,20);
        Flat16 master=stack.buildFlat();
        if(!master.matches(new Flat16.Key(W,H,0,0,1,1,0,8))
                || master.matches(null)
                || master.matches(new Flat16.Key(W,H,2,0,1,1,0,8))
                || master.matches(new Flat16.Key(W-2,H,0,0,1,1,0,8))
                || master.matches(new Flat16.Key(W,H,0,0,2,2,0,8))
                || master.matches(new Flat16.Key(W,H,0,0,1,1,1,8))
                || master.matches(new Flat16.Key(W,H,0,0,1,1,0,9)))
            throw new AssertionError("flat compatibility");
        var cache = new java.io.ByteArrayOutputStream();
        String pngName = "2026-12-13/flat/FLAT_TEST.png";
        master.save(cache,"camera-A",pngName);
        byte[] encoded = cache.toByteArray();
        var reloaded = Flat16.load(new java.io.ByteArrayInputStream(encoded),"camera-A");
        if (reloaded == null || !reloaded.png().equals(pngName) || !reloaded.master().matches(K)
                || reloaded.master().matches(new Flat16.Key(W,H,2,0,1,1,0,8))
                || Flat16.load(new java.io.ByteArrayInputStream(encoded),"camera-B") != null)
            throw new AssertionError("reconnected flat compatibility");
        var matchingRoi = new RoiChoices.Option(new RoiChoices.Size(W,H),0,0,"last flat");
        var shiftedRoi = new RoiChoices.Option(new RoiChoices.Size(W,H),2,0,"different ROI");
        if (!reloaded.master().matchesRoi(matchingRoi,1,1,0)
                || reloaded.master().matchesRoi(shiftedRoi,1,1,0)
                || reloaded.master().matchesRoi(matchingRoi,2,2,0)
                || reloaded.master().matchesRoi(matchingRoi,1,1,1))
            throw new AssertionError("startup ROI matching");
        for (int capture = 0; capture < 2; capture++) {
            ByteBuffer originalCapture=frame((x,y)->(x<W/2?2000:1000));
            ByteBuffer reconnectedCapture=frame((x,y)->(x<W/2?2000:1000));
            master.new Applier().apply(originalCapture);
            reloaded.master().new Applier().apply(reconnectedCapture);
            if (!originalCapture.equals(reconnectedCapture))
                throw new AssertionError("restored flat differs from original");
        }
        byte[] damaged=encoded.clone();
        damaged[damaged.length-9]^=1;
        for (byte[] bad : new byte[][]{damaged,java.util.Arrays.copyOf(encoded,encoded.length-1)}) {
            try {
                Flat16.load(new java.io.ByteArrayInputStream(bad),"camera-A");
                throw new AssertionError("accepted damaged calibration");
            } catch (IOException expected) {}
        }
        System.out.println("PASS Flat16 cached master: camera and ROI gates, equal reopened corrections, rejects corrupt/truncated cache");
        ByteBuffer original=frame((x,y)->(x<W/2?2000:1000));
        ByteBuffer mean = ByteBuffer.wrap(stack.averageRaw()).order(ByteOrder.LITTLE_ENDIAN);
        eq(mean.getShort(0)&65535,14000);
        eq(mean.getShort((W/2)*2)&65535,7000);
        FrameFormat ff = FrameFormat.packed(W,H,16,1,new FrameFormat.Rect(0,0,W,H),1,1,
                BayerDetection.Pattern.RGGB,BayerDetection.Basis.OUTPUT,0);
        var png = new java.io.ByteArrayOutputStream();
        PngEncoder.write(png, new StillRgb(mean.array(), ff, "", true));
        var pngRead = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png.toByteArray()));
        eq(pngRead.getRaster().getSample(0,0,0),14000);
        eq(pngRead.getRaster().getSample(W/2,0,0),7000);
        ByteBuffer raw8 = ByteBuffer.allocateDirect(SIZE);
        for (int y=0;y<H;y++) for (int x=0;x<W;x++) raw8.put((byte)(x<W/2?80:40));
        raw8.flip();
        ByteBuffer projected = ByteBuffer.allocateDirect(SIZE);
        master.new Applier().display8(raw8, projected);
        for (int i=0;i<SIZE;i++) {
            eq(projected.get(i)&255,60);
            eq(raw8.get(i)&255,i%W<W/2?80:40);
        }
        ByteBuffer previewRaw16=frame((x,y)->x<W/2?16000:8000);
        master.new Applier().display16(previewRaw16,projected,6);
        for (int i=0;i<SIZE;i++) {
            eq(projected.get(i)&255,187);
            eq(previewRaw16.getShort(i*2)&65535,i%W<W/2?16000:8000);
        }
        Path home=Files.createTempDirectory("avr-flat-test");
        class Target implements Ser16.Target {
            Path part, complete;
            public FileChannel create(String name) throws IOException {
                part=home.resolve(name);
                return FileChannel.open(part,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
            }
            public long space(){return Long.MAX_VALUE;}
            public void complete(String name) throws IOException {
                if(name==null) throw new IOException("empty recording");
                complete=home.resolve(name); Files.move(part,complete);
            }
        }
        Target t=new Target();
        Ser16 writer=new Ser16(t,W,H,8,master);
        writer.offer(original,Instant.EPOCH);
        writer.stop();
        if(!writer.error.isEmpty() || !t.complete.toString().endsWith("_flat.ser")) throw new AssertionError(writer.error);
        ByteBuffer saved=ByteBuffer.wrap(Files.readAllBytes(t.complete)).order(ByteOrder.LITTLE_ENDIAN);
        eq(saved.capacity(),178L+2*SIZE+8);
        eq(saved.getInt(18),8); eq(saved.getInt(22),0); eq(saved.getInt(34),16); eq(saved.getInt(38),1);
        eq(saved.getLong(178+SIZE*2),621355968000000000L);
        for(int y=0;y<H;y++) for(int x=0;x<W;x++){
            int p=(y*W+x)*2;
            eq(saved.getShort(178+p)&65535,1500);
            eq(original.getShort(p)&65535,(x<W/2?2000:1000));
        }
        Files.delete(t.complete);
        // Monochrome trial camera: 20 vendor-format samples -> grayscale master and flat-corrected SER.
        var monoKey = new Flat16.Key(W,H,0,0,1,1,0,0);
        var mono = new Flat16.Stack(monoKey);
        for (int i=0;i<20;i++) mono.add(frame((x,y)->x<W/2?18000:9000));
        var monoMaster = mono.buildFlat();
        FrameFormat monoFormat = FrameFormat.packed(W,H,16,1,new FrameFormat.Rect(0,0,W,H),1,1,null,null,0);
        var monoPng = new java.io.ByteArrayOutputStream();
        PngEncoder.write(monoPng,new StillRgb(mono.averageRaw(),monoFormat,"QHY5III585M",true));
        var monoImage = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(monoPng.toByteArray()));
        eq(monoImage.getRaster().getNumBands(),1);
        eq(monoImage.getRaster().getSample(0,0,0),18000);
        eq(monoImage.getRaster().getSample(W/2,0,0),9000);
        Target mt=new Target();
        Ser16 mw=new Ser16(mt,W,H,0,monoMaster);
        mw.offer(frame((x,y)->x<W/2?8192:4096),Instant.EPOCH);
        mw.stop();
        if (!mw.error.isEmpty()) throw new AssertionError(mw.error);
        ByteBuffer mr=ByteBuffer.wrap(Files.readAllBytes(mt.complete)).order(ByteOrder.LITTLE_ENDIAN);
        eq(mr.getInt(18),0); eq(mr.getInt(34),16); eq(mr.getInt(38),1);
        for (int i=0;i<SIZE;i++) eq(mr.getShort(178+2*i)&65535,6144);
        Files.delete(mt.complete);
        Files.delete(home);
        System.out.println("PASS Flat16: twenty frames, flat-only normalization, four CFA planes, rejected flats, exact SER data/trailer, immutable source, lossless flat PNG and LIVE RAW8/16");
    }
}