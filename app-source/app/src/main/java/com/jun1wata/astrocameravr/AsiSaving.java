package com.jun1wata.astrocameravr;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.util.AtomicFile;
import android.util.Log;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.time.*;
import java.util.UUID;

final class AsiSaving {
    static final int FULL_FRAME_LIMIT=FrameFormat.MAX_PIXELS;
    final Context ctx;
    final String model, identity, flatPrefs;
    final AtomicFile cache;
    volatile boolean writing;
    volatile String outcome="";
    Ser16 ser, finishing;
    volatile Flat16 flat;
    Flat16.Stack stack;
    boolean applyFlat, recordFlat;
    volatile String flatPath="",flatResult="";
    String drive="";
    int warmup;
    long previousFlatCrc=-1;

    AsiSaving(Context ctx,String model,String identity,String flatPrefs){
        this.ctx=ctx;this.model=model;this.identity=identity;this.flatPrefs=flatPrefs;
        String filename=flatPrefs.equals("asi_flat")?"asi-last-flat.avf":flatPrefs+"-last-flat.avf";
        cache=new AtomicFile(new File(ctx.getFilesDir(),filename));
        if(!identity.isEmpty()){
            try(FileInputStream input=cache.openRead()){
                Flat16.Cached c=Flat16.load(input,identity,FULL_FRAME_LIMIT);
                if(c!=null){flat=c.master();flatPath=c.png();flatResult=AppText.get(R.string.flat_restored);
                    applyFlat=ctx.getSharedPreferences(flatPrefs,0).getBoolean("apply",false);}
            }catch(FileNotFoundException ignored){}catch(IOException|OutOfMemoryError e){Log.w("AvrAsiLive","Flat cache not loaded",e);}
        }
    }
    static int color(int pattern){return switch(pattern){case 0->8;case 1->11;case 2->9;case 3->10;default->0;};}
    static BayerDetection.Pattern bayer(int pattern){
        return switch(pattern){case 0->BayerDetection.Pattern.RGGB;case 1->BayerDetection.Pattern.BGGR;
            case 2->BayerDetection.Pattern.GRBG;case 3->BayerDetection.Pattern.GBRG;default->null;};
    }
    static Flat16.Key key(int[] active,int pattern){
        return new Flat16.Key(active[2],active[3],active[0],active[1],1,1,0,color(pattern));
    }
    static FrameFormat format(int[] active,int pattern){
        return format(active,pattern,16);
    }
    static FrameFormat format(int[] active,int pattern,int bits){
        return FrameFormat.packed(active[2],active[3],bits,1,
                new FrameFormat.Rect(active[0],active[1],active[2],active[3]),1,1,bayer(pattern),BayerDetection.Basis.OUTPUT,0);
    }
    private SerTree folder(String tree,Instant now,String sub) throws IOException {
        Uri u=Uri.parse(tree);
        if(!ctx.getContentResolver().getPersistedUriPermissions().stream()
                .anyMatch(p->u.equals(p.getUri())&&p.isReadPermission()&&p.isWritePermission()))
            throw new IOException("Select a writable external SSD using Drive.");
        return new SerTree(ctx.getContentResolver(),u,CaptureSaveLayout.folder(now,ZoneId.systemDefault()),sub);
    }
    boolean ready(Flat16.Key k){return flat!=null && flat.matches(k);}
    boolean busy(){return writing || stack!=null || finishing!=null;}
    void state(Bundle b,Flat16.Key key,boolean raw16,boolean pending){
        boolean ready=key!=null && ready(key);
        b.putBoolean("flatAvailable",raw16&&key!=null);
        b.putBoolean("flatReady",ready);
        b.putBoolean("flatChecked",ready&&applyFlat);
        b.putBoolean("serFlatActive",recordFlat && (ser!=null || finishing!=null));
        b.putBoolean("serRecording",ser!=null || finishing!=null);
        b.putBoolean("roiSaving",pending || busy());
        b.putString("flatResult",flat!=null&&!ready?AppText.get(R.string.flat_mismatch):flatResult);
    }
    void toggle(boolean enabled,Flat16.Key key){
        if(enabled&&!ready(key))return;
        applyFlat=enabled;
        ctx.getSharedPreferences(flatPrefs,0).edit().putBoolean("apply",enabled).apply();
    }
    void startSer(String path,int[] active,int pattern,boolean corrected,SerRecordingInfo.Settings settings,int bits) throws IOException {
        if(corrected&&!ready(key(active,pattern)))throw new IOException(AppText.get(R.string.flat_mismatch));
        Instant now=Instant.now();
        var info=new SerRecordingInfo(now,ZoneId.systemDefault(),AppText.get(R.string.release_version),
                model,corrected?flatPath:"",corrected,active[0],active[1],1,1,0,settings);
        ser=new Ser16(folder(path,now,null),active[2],active[3],color(pattern),corrected?flat:null,info,bits);
        recordFlat=corrected;
    }
    String stopSer(){
        if(ser==null)return "";
        Ser16 closing=ser;ser=null;finishing=closing;
        writing=true;
        new Thread(()->{
            String done=closing.stop();
            while(closing.writerRunning()){
                try{Thread.sleep(300);}catch(InterruptedException e){Thread.currentThread().interrupt();break;}
            }
            outcome=closing.writerRunning()?done:
                    "SER"+closing.bits+" "+closing.written+" frames / drop "+closing.dropped+" / "+
                      (closing.error.isEmpty()?(closing.serSaved?closing.filename(): "no valid frames"):closing.error)
                      +(closing.settingsFailed?" / settings TXT failed":"");
            writing=false;
        },"AVR-ASI-SER-finalize").start();
        return "SER"+closing.bits+": finalizing";
    }
    void startFlat(String tree,int[] active,int pattern) throws IOException {
        folder(tree,Instant.now(),"flat").probe();
        stack=new Flat16.Stack(key(active,pattern),FULL_FRAME_LIMIT);
        drive=tree;warmup=2;previousFlatCrc=-1;flatResult=AppText.get(R.string.flat_progress,0);
    }
    boolean flatFrame(ByteBuffer frame,int[] active,int pattern,int bits) {
        if(warmup>0){warmup--;return false;}
        try {
            long crc=FrameDiagnostics.crc32(frame,active[2]*active[3]*(bits/8));
            if(crc==previousFlatCrc)return false;
            previousFlatCrc=crc;
            stack.add(frame,bits);
            flatResult=AppText.get(R.string.flat_progress,stack.count);
            if(stack.count==Flat16.FRAMES){
                var finalized=stack;stack=null;writing=true;
                String destination=drive;
                new Thread(()->exportFlat(finalized,active.clone(),pattern,destination,bits),"AVR-ASI-flat-writer").start();
            }
        }catch(Flat16.Rejected r){
            int res=switch(r.problem){
                case FLAT_DIM->R.string.flat_dim;case FLAT_CLIPPED->R.string.flat_clip;
                case FLAT_UNEVEN->R.string.flat_uneven;case LIGHT_CHANGED->R.string.flat_unstable;};
            flatResult=AppText.get(res);stack=null;outcome=flatResult;
        }catch(OutOfMemoryError e){stack=null;flatResult=AppText.get(R.string.flat_mem);outcome=flatResult;}
        return true;
    }
    private void exportFlat(Flat16.Stack completed,int[] active,int pattern,String destination,int bits){
        try {
            var candidate=completed.buildFlat();
            Instant now=Instant.now();String day=CaptureSaveLayout.folder(now,ZoneId.systemDefault());
            String name="FLAT_"+now.toEpochMilli()+"_"+bayer(pattern)+"_"+active[2]+"x"+active[3]+"_RAW"+bits+"_20avg.png";
            folder(destination,now,"flat").writeFlat(name,completed.averageRaw(bits),format(active,pattern,bits));
            String saved=day+"/flat/"+name;
            if(!identity.isEmpty()){
                FileOutputStream stream=cache.startWrite();
                try{candidate.save(stream,identity,saved);cache.finishWrite(stream);}
                catch(Exception e){cache.failWrite(stream);Log.w("AvrAsiLive","Flat cache write",e);}
            }
            flat=candidate;flatPath=saved;flatResult=AppText.get(R.string.flat_saved,saved);
        }catch(Flat16.Rejected r){flatResult=AppText.get(r.problem==Flat16.Problem.FLAT_DIM?R.string.flat_dim:R.string.flat_uneven);}
        catch(Exception|OutOfMemoryError e){Log.e("AvrAsiLive","Flat export",e);flatResult="Flat: "+e.getMessage();}
        finally {outcome=flatResult;writing=false;}
    }
    void still(String tree,ByteBuffer frame,int[] active,int pattern,boolean mono,long exp,long gain,double offset,long session,long number,Instant capture,int bits) throws IOException {
        SerTree target=folder(tree,capture,null);
        FrameFormat fmt=format(active,pattern,bits);
        byte[] raw=new byte[fmt.payloadBytes()];
        ByteBuffer in=frame.duplicate();in.clear();in.get(raw);
        if(applyFlat && ready(key(active,pattern)))flat.new Applier().apply(ByteBuffer.wrap(raw),bits);
        writing=true;
        FrameFiles.save(ctx,raw,fmt,new FrameFiles.Capture(capture,model,exp,gain,offset,session,number,mono),
                text->Log.i("AvrAsiLive",text),(id,r,p,m)->{target.copyStill(id,r,p,m);return CaptureSaveLayout.folder(capture,ZoneId.systemDefault());},
                result->{outcome=result.complete()&&result.driveError().isEmpty()?"Still RAW"+bits+" saved: "+result.id()
                        :"Still RAW"+bits+": "+result.error()+" "+result.driveError();writing=false;});
    }
}