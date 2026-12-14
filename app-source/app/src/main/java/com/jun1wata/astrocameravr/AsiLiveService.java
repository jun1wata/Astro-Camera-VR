package com.jun1wata.astrocameravr;

import android.app.Service;
import android.content.Intent;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.*;
import android.util.Log;
import com.zwo.*;
import java.nio.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static com.jun1wata.astrocameravr.Wire.*;

/** Independent ZWO capture process. Shares the AVR preview protocol, not QHY SDK state. */
public final class AsiLiveService extends Service {
    static final int CLOSED = 101;
    private static final String TAG="AvrAsiLive";
    private static final int WIDTH_ALIGNMENT=8, HEIGHT_ALIGNMENT=2;
    private final AtomicReference<Bundle> roi = new AtomicReference<>(), controls = new AtomicReference<>();
    private volatile boolean running, color, acknowledged = true;
    private record HistogramVisibility(boolean visible, int epoch) {}
    private volatile HistogramVisibility histogram = new HistogramVisibility(false,0);
    private final AtomicReference<Bundle> trafficCommand = new AtomicReference<>();
    private static final int ASI_BANDWIDTHOVERLOAD=6;
    private int[] bandwidthChoices = new int[0];
    private int bandwidth = -1;
    private int latePacedFrames;
    private long lastUsbAdjustment;
    private volatile long format;
    private volatile int viewWidth, viewHeight, token;
    private Messenger ui;
    private long session;
    private Thread worker;
    private SharedMemory shared;
    private ByteBuffer mapped;
    private IntBuffer pixels;
    private PreviewLayout layout;
    private final PreviewGamma gamma = new PreviewGamma();
    private final int[] tone16 = new int[65536];
    private PreviewGamma.Settings tone16Key;
    private int[] raw16Tone(){
        var setting=gamma.settings();
        if(!setting.equals(tone16Key)){
            double exponent=100.0/setting.gamma();
            for(int i=0;i<tone16.length;i++)tone16[i]=setting.sample(i/257.0,exponent);
            tone16Key=setting;
        }
        return tone16;
    }
    private long sdkExposure=33_000, sdkGain=100;
    private double[] exposureRange,gainRange;
    private String failure;
    private static native String serialId(int cameraId);
    private static String identity(int id){
        try{System.loadLibrary("asi_avr");String v=serialId(id);return v==null||v.matches("0+|[fF]+")?"":v;}
        catch(LinkageError e){Log.w(TAG,"Serial number unavailable",e);return "";}
    }
    private AsiSaving saves;
    private record Zoom(double scale,int x,int y,long revision) {}
    private volatile Zoom zoom=null;
    private android.content.SharedPreferences prefs;
    private Flat16.Key liveFlatKey;
    private boolean raw16;
    private int asiType8=-1;
    private int captureBits = 8;
    private final AtomicReference<Bundle> captureBitsCommand=new AtomicReference<>();
    private String pendingStill;
    private final AtomicReference<Bundle> saveCommand=new AtomicReference<>();
    private final AtomicReference<Boolean> flatCommand=new AtomicReference<>();
    private volatile boolean removalRequested;
    private long saveDeadline;
    private String saveNotice="";
    private long saveNoticeUntil;
    private int formatWarmup;
    private double sdkOffset=Double.NaN;
    private double[] offsetRange;
    private boolean bayer;
    private final Messenger binder = new Messenger(new Handler(Looper.getMainLooper(), this::command));

    // USB VID identifies a candidate only. The Android ASI SDK validates the camera after permission.
    static boolean matches(UsbDevice d){return d!=null && d.getVendorId()==0x03c3;}
    static String label(UsbDevice d){
        String name=d.getProductName();
        if(name!=null)name=name.replaceAll("[\\p{Cntrl}]","").strip();
        if(name==null || name.isEmpty())return String.format(Locale.ROOT,"ZWO USB (%04x)",d.getProductId());
        return name.startsWith("ZWO ")?name:"ZWO "+name;
    }
    static String settingKey(String base,UsbDevice d){return d.getProductId()==0x533f?base:base+"_"+Integer.toHexString(d.getProductId());}

    @Override public IBinder onBind(Intent i) { return binder.getBinder(); }
    @Override public void onDestroy(){running=false;super.onDestroy();}
    private boolean command(Message m) {
        Bundle in=m.getData();
        if(m.what==OPEN && worker==null){
            ui=m.replyTo;session=in.getLong(GENERATION);running=true;color=in.getBoolean("asiColor");
            @SuppressWarnings("deprecation") UsbDevice device=in.getParcelable("device");
            worker=new Thread(()->loop(device,in),"AVR-ASI");worker.start();return true;
        }
        if(in.getLong(GENERATION)!=session) return true;
        switch(m.what){
            case DISCONNECT,ABANDON -> running=false;
            case ACK -> {if(in.getLong(FORMAT_GENERATION)==format && in.getInt("token")==token) acknowledged=true;}
            case PREVIEW_SIZE -> {viewWidth=in.getInt("viewWidth");viewHeight=in.getInt("viewHeight");}
            case ROI_CHANGE -> roi.set(in);
            case SAVE -> saveCommand.set(in);
            case CAPTURE_BITS -> captureBitsCommand.set(in);
            case ZOOM -> {
                if(in.getLong("trial")==session && in.getLong(FORMAT_GENERATION)==format){
                    Zoom next=new Zoom(in.getDouble("zoomScale",0.5),in.getInt("rawX"),in.getInt("rawY"),in.getLong("zoomRevision"));
                    zoom=next;
                    Bundle ack=new Bundle();ack.putLong(FORMAT_GENERATION,format);ack.putLong("trial",session);
                    ack.putLong("zoomRevision",next.revision());emit(ZOOM_ACK,ack);
                }
            }
            case FLAT_DISPLAY -> flatCommand.set(in.getBoolean("enabled"));
            case SSD_REMOVE -> removalRequested=true;
            case SET_TRAFFIC -> trafficCommand.set(in);

            case HISTOGRAM_VISIBLE -> histogram=new HistogramVisibility(in.getBoolean("visible"),in.getInt("epoch"));
            case LIVE_CONTROLS -> controls.set(in);
            case SELECT_CAMERA -> color=in.getBoolean("asiColor");
            default -> {}
        }
        return true;
    }
    private void emit(int action, Bundle data){
        data.putLong(GENERATION,session);
        if(!send(ui,action,data,null)) running=false;
    }
    private void notice(String detail){Log.i(TAG,detail);Bundle b=new Bundle();b.putString("text",detail);emit(NOTICE,b);}
    private void state(String detail,boolean live) {
        Bundle b=new Bundle();b.putString("text",detail);b.putString("diagnosticCaptureStatus",detail);
        b.putBoolean("interactive",live);b.putBoolean("live",live);b.putBoolean("bayerAvailable",bayer);
        b.putBoolean("monochrome",!color || !bayer);b.putLong("trial",session);
        b.putIntArray("trafficChoices",SLOWDOWN_CHOICES);b.putInt("trafficTarget",slowdown);
        b.putDouble("traffic",slowdown);b.putBoolean("trafficReady",true);

        CaptureService.writeTone(b,gamma.settings());
        b.putBoolean("raw16Available",raw16);
        b.putBoolean("raw8Available",asiType8>=0);
        b.putInt("captureBits",captureBits);
        b.putBoolean("offsetAvailable",offsetRange!=null);
        if(saves!=null)saves.state(b,liveFlatKey,true,pendingStill!=null);
        emit(STATE,b);
    }
    private void bitResult(boolean accepted){
        Bundle b=new Bundle();b.putBoolean("accepted",accepted);b.putInt("captureBits",captureBits);emit(CAPTURE_BITS_RESULT,b);
    }
    private static void check(int rc,String stage){if(rc!=0)throw new IllegalStateException(stage+" (ZWO "+rc+")");}
    private static int[] apply(ZwoCamera cam,int w,int h,int x,int y){return apply(cam,w,h,x,y,0);}
    private static int[] apply(ZwoCamera cam,int w,int h,int x,int y,int type){
        check(cam.setRoiFormat(w,h,1,type).intVal,"set ROI "+w+"x"+h);
        ASIReturnType r=cam.getROIFormat();check(r.getErrorCode().intVal,"read ROI");
        ASIROIFormat f=(ASIROIFormat)r.getObj();
        if(f.getImgWidth()!=w||f.getImgHeight()!=h||f.getiBin()!=1||f.getImgType()!=type)
            throw new IllegalStateException("ROI readback mismatch");
        check(cam.setStartPos(x,y).intVal,"set ROI origin");
        ASIReturnType p=cam.getStartPos();check(p.getErrorCode().intVal,"read ROI origin");
        ASIPosition pos=(ASIPosition)p.getObj();
        if(pos.getX()!=x || pos.getY()!=y) throw new IllegalStateException("ROI origin mismatch");
        return new int[]{x,y,w,h};
    }
    private int[] candidates(ZwoCamera cam,int fullW,int fullH,int type){
        int[][] proposed=fullW<2048
                ? new int[][]{{fullW,fullH},{1920,1080},{1600,900},{1280,960},{1280,720},{1024,768},{800,600},{640,480},{480,360},{320,240}}
                : new int[][]{{fullW,fullH},{2880,2880},{2560,2560},{2400,2400},{2160,2160},{2048,2048},{1920,1080},{1600,1200},{1280,960},{1280,720},{1024,768},{640,480}};
        // For high-resolution sensors add aspect-preserving candidates; the SDK verifies every choice.
        if((long)fullW*fullH>FrameFormat.MAX_PIXELS){
            int count=proposed.length;
            proposed=Arrays.copyOf(proposed,count+6);
            double scale=Math.sqrt((double)FrameFormat.MAX_PIXELS/((long)fullW*fullH));
            double[] factors={1,.95,.9,.8,.7,.6};
            for(int k=0;k<factors.length;k++){
                double ratio=scale*factors[k];
                proposed[count+k]=new int[]{((int)(fullW*ratio))&~7,((int)(fullH*ratio))&~1};
            }
        }
        Arrays.sort(proposed, Comparator.<int[]>comparingLong(p->(long)p[0]*p[1]).thenComparingInt(p->p[0]).thenComparingInt(p->p[1]).reversed());
        int[] values=new int[RoiChoices.BUTTON_COUNT*4];int n=0;
        Set<Long> seen=new HashSet<>();
        for(int[] p:proposed){
            if(!running || n==values.length) break;
            int w=p[0],h=p[1];
            if(w<=0||h<=0||w>fullW||h>fullH||w%WIDTH_ALIGNMENT!=0||h%HEIGHT_ALIGNMENT!=0
                    ||(long)w*h>FrameFormat.MAX_PIXELS || !seen.add(((long)w<<32)|h))continue;
            try{
                int[] r=apply(cam,w,h,((fullW-w)/2)&~1,((fullH-h)/2)&~1,type);
                System.arraycopy(r,0,values,n,4);n+=4;
            }catch(IllegalStateException e){Log.i(TAG,"ROI candidate rejected: "+e.getMessage());}
        }
        return Arrays.copyOf(values,n);
    }
    private void roiInfo(int[] active,int[] options){
        Bundle b=new Bundle();b.putIntArray("appliedRoi",active);b.putBoolean("restoreSelection",true);
        if(options!=null){b.putIntArray("roiOptions",options);b.putBoolean("useAppliedRoi",true);}
        emit(ROI_INFO,b);
    }
    private void resetMemory(){if(mapped!=null)SharedMemory.unmap(mapped);if(shared!=null)shared.close();mapped=null;shared=null;pixels=null;layout=null;}
    private void transport(PreviewLayout next,int rw,int rh) throws Exception {
        resetMemory();
        shared=SharedMemory.create("AVR ASI preview",next.bytes());
        mapped=shared.mapReadWrite();pixels=mapped.order(ByteOrder.nativeOrder()).asIntBuffer();layout=next;
        shared.setProtect(android.system.OsConstants.PROT_READ);
        format++;acknowledged=true;
        Bundle b=new Bundle();b.putParcelable("memory",shared);b.putLong(FORMAT_GENERATION,format);
        b.putInt("w",next.width());b.putInt("h",next.height());b.putInt("sourceWidth",rw);b.putInt("sourceHeight",rh);
        b.putInt("rowStrideBytes",next.width()*4);b.putInt("sharedMemoryBytes",next.bytes());emit(MEMORY,b);
    }
    private static int rgb(int pattern,boolean color,int[] lut,int a,int b,int c,int d){
        if(!color||pattern<0||pattern>3) {int y=lut[(a+b+c+d)/4];return 0xff000000|y*0x10101;}
        int red,green,blue;
        switch(pattern){
            case 0 -> {red=a;green=(b+c)/2;blue=d;}
            case 1 -> {red=d;green=(b+c)/2;blue=a;}
            case 2 -> {red=b;green=(a+d)/2;blue=c;}
            default -> {red=c;green=(a+d)/2;blue=b;}
        }
        return 0xff000000|lut[red]<<16|lut[green]<<8|lut[blue];
    }
    private void preview(ByteBuffer frame,int rw,int rh,int pattern,int bpp) {
        int pw=layout.width(),ph=layout.height();
        Zoom z=zoom;
        ZoomViewport crop=ZoomViewport.centered(z==null?0.5:z.scale(),z==null?rw/2:z.x(),z==null?rh/2:z.y(),rw,rh,pw,ph);
        pixels.clear();
        int[] lut=bpp==2?raw16Tone():gamma.lut();boolean colored=color;
        ShortBuffer raw16=bpp==2?frame.duplicate().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer():null;
        Flat16 flat=saves.applyFlat&&saves.ready(liveFlatKey)?saves.flat:null;
        for(int y=0;y<ph;y++){
            int sy=Math.min(rh-2,crop.rawPixelY(y)&~1),off=sy*rw;
            for(int x=0;x<pw;x++){
                int sx=Math.min(rw-2,crop.rawPixelX(x)&~1), i=off+sx;
                int a,b,c,d;
                if(raw16!=null){
                    a=raw16.get(i)&65535;b=raw16.get(i+1)&65535;c=raw16.get(i+rw)&65535;d=raw16.get(i+rw+1)&65535;
                    if(flat!=null){a=flat.sample16(i,a);b=flat.sample16(i+1,b);c=flat.sample16(i+rw,c);d=flat.sample16(i+rw+1,d);}
                }else{
                    a=frame.get(i)&255;b=frame.get(i+1)&255;c=frame.get(i+rw)&255;d=frame.get(i+rw+1)&255;
                    if(flat!=null){a=flat.sample8(i,a);b=flat.sample8(i+1,b);c=flat.sample8(i+rw,c);d=flat.sample8(i+rw+1,d);}
                }
                pixels.put(rgb(pattern,colored,lut,a,b,c,d));
            }
        }
        acknowledged=false;
        Bundle b=new Bundle();b.putLong(FORMAT_GENERATION,format);b.putInt("token",++token);
        b.putInt("w",pw);b.putInt("h",ph);b.putInt("viewWidth",layout.viewWidth());b.putInt("viewHeight",layout.viewHeight());
        b.putInt("sourceWidth",rw);b.putInt("sourceHeight",rh);b.putInt("gamma",gamma.setting());
        b.putBoolean("half",true);b.putDouble("zoomScale",crop.scale());
        b.putLong("zoomTrial",session);b.putLong("zoomRevision",z==null?0:z.revision());
        b.putDouble("zoomLeft",crop.left());b.putDouble("zoomTop",crop.top());
        b.putDouble("zoomWidth",crop.width());b.putDouble("zoomHeight",crop.height());
        emit(FRAME,b);
    }
    private void caps(ZwoCamera cam){
        ASIReturnType n=cam.getNumOfControls();
        if(n.getErrorCode().intVal!=0||!(n.getObj() instanceof Integer count)) return;
        for(int i=0;i<count;i++){
            ASIReturnType r=cam.getControlCapsByIndex(i);
            if(r.getErrorCode().intVal!=0||!(r.getObj() instanceof ASIControlCap c))continue;
            if(c.getControlType()==1)exposureRange=new double[]{c.getMinValue(),c.getMaxValue(),1};
            if(c.getControlType()==0)gainRange=new double[]{c.getMinValue(),c.getMaxValue(),1};
            if(c.getControlType()==5&&c.getIsWritable()!=0){
                offsetRange=new double[]{c.getMinValue(),c.getMaxValue(),1};
                ASIReturnType read=cam.getControlValue(5);
                if(read.getErrorCode().intVal==0)sdkOffset=read.getExtraLongVal1();
            }
            if(c.getControlType()==ASI_BANDWIDTHOVERLOAD && c.getIsWritable()!=0
                    && c.getMinValue()>=0 && c.getMaxValue()<=100 && c.getMinValue()<=c.getMaxValue())
                bandwidthChoices=java.util.stream.IntStream.rangeClosed((int)c.getMinValue(),(int)c.getMaxValue()).toArray();
        }
    }
    private int readBandwidth(ZwoCamera cam) {
        ASIReturnType r=cam.getControlValue(ASI_BANDWIDTHOVERLOAD);
        if(r.getErrorCode().intVal!=0)return -1;
        long value=r.getObj() instanceof Number n ? n.longValue() : r.getExtraLongVal1();
        return (value>=0 && value<=100 && Arrays.binarySearch(bandwidthChoices,(int)value)>=0) ? (int)value : -1;
    }
    private int slowdown=0;
    private static final int[] SLOWDOWN_CHOICES=java.util.stream.IntStream.rangeClosed(0,80).toArray();
    private record RateKey(int width,int height,long exposure,int bits) {}
    private final Map<RateKey,Double> freeRates=new java.util.LinkedHashMap<>(32,0.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<RateKey,Double> eldest){return size()>32;}
    };
    private boolean exposurePending;
    private long exposureStarted;
    private long singleTransferWaiting;
    private int singleRetries;

    private double targetFps(RateKey key) {
        return baseline(key)/Math.pow(10.0,slowdown/80.0);
    }
    private RateKey rateKey(int w,int h){return new RateKey(w,h,sdkExposure,captureBits);}
    private double baseline(RateKey key){
        double exposureLimit=1_000_000.0/Math.max(1,key.exposure());
        Double exact=freeRates.get(key);
        if(exact!=null)return Math.min(exposureLimit,exact);
        double best=Double.NaN;long nearest=Long.MAX_VALUE;
        for(var entry:freeRates.entrySet()){
            RateKey k=entry.getKey();long gap=Math.abs(k.exposure()-key.exposure());
            if(k.width()==key.width() && k.height()==key.height() && k.bits()==key.bits()  && gap<nearest){
                nearest=gap;best=entry.getValue();
            }
        }
        return Math.min(exposureLimit,Double.isFinite(best)?best:10.0);
    }
    private boolean writeBandwidth(ZwoCamera cam,int requested){
        if(Arrays.binarySearch(bandwidthChoices,requested)<0)return false;
        if(cam.setControlValue(ASI_BANDWIDTHOVERLOAD,requested,0)!=0)return false;
        return readBandwidth(cam)==requested;
    }
    private int bandwidthAt(double share) {
        if(bandwidthChoices.length==0)return -1;
        return bandwidthChoices[(int)Math.round((bandwidthChoices.length-1)*share)];
    }
    private boolean setAutoBandwidth(ZwoCamera cam,int wanted,String reason) {
        if(wanted<0 || wanted==bandwidth)return false;
        int before=bandwidth;
        boolean accepted=writeBandwidth(cam,wanted);
        if(!accepted&&before>=0)writeBandwidth(cam,before);
        bandwidth=readBandwidth(cam);
        lastUsbAdjustment=SystemClock.elapsedRealtime();
        Log.i(TAG,"ASI_USB_AUTO "+reason+" requested="+wanted+" applied="+bandwidth+" accepted="+accepted+" pace="+slowdown);
        return accepted;
    }
    private void applyPacedBandwidth(ZwoCamera cam,int pace) {
        // Leave time for transfer; the exposure scheduler, not USB bandwidth, sets the cadence.
        setAutoBandwidth(cam,bandwidthAt(pace==0?1.0:pace<=25?.75:pace<=55?.5:.33),"pace");
        latePacedFrames=0;
    }
    private void preparePacedBandwidth(ZwoCamera cam,ASIImageBuffer input,int bytes,RateKey key) throws InterruptedException {
        if(!freeRates.containsKey(key)){
            setAutoBandwidth(cam,bandwidthAt(1),"measure unpaced baseline");
            primeSlowStream(cam,input,bytes,key);
        }
        applyPacedBandwidth(cam,slowdown);
    }
    private void restartPacedFormat(ZwoCamera cam,ASIImageBuffer input,int bytes,RateKey key) throws InterruptedException {
        if(freeRates.containsKey(key))primeSlowStream(cam,input,bytes,key);
        preparePacedBandwidth(cam,input,bytes,key);
    }
    private boolean canTuneUsb(){return saves.ser==null&&!saves.busy()&&pendingStill==null;}
    private void increasePacedBandwidth(ZwoCamera cam,String reason) {
        if(!canTuneUsb()||bandwidth<0||bandwidth>=bandwidthAt(1)
                ||SystemClock.elapsedRealtime()-lastUsbAdjustment<2500)return;
        int wanted=TrafficSetting.nearest(bandwidthChoices,bandwidth+Math.max(1,bandwidthChoices.length/5));
        setAutoBandwidth(cam,wanted,reason);
        latePacedFrames=0;
    }
    private void cancelSingle(ZwoCamera cam){
        if(exposurePending){cam.stopExposure();exposurePending=false;}
        singleTransferWaiting=0;singleRetries=0;
    }
    private void speedResult(int requested,long token,boolean user) {
        Bundle b=new Bundle();b.putInt("requested",requested);b.putLong("trafficToken",token);
        b.putBoolean("accepted",requested==slowdown);b.putBoolean("ready",true);
        b.putDouble("readback",slowdown);b.putString("source",user?"user":"startup");
        Log.i(TAG,"ASI_PACE requested="+requested+" applied="+slowdown+" usbSdk="+bandwidth);
        emit(TRAFFIC_RESULT,b);
    }
    /** Nonblocking state machine: one requested exposure, one download, no discarded video frames. */
    private boolean single(ZwoCamera cam,ASIImageBuffer input,int bytes,long now,long due) throws InterruptedException {
        if(!exposurePending) {
            if(now<due){Thread.sleep(Math.min(12,due-now));return false;}
            check(cam.startExposure(false).intVal,"start single exposure");
            exposurePending=true;exposureStarted=SystemClock.elapsedRealtime();
        }
        ASIReturnType r=cam.getExpStatus();check(r.getErrorCode().intVal,"single exposure status");
        Object o=r.getObj();
        int state=o instanceof ASIConstants.ASI_EXPOSURE_STATUS e ? e.value : o instanceof Number n ? n.intValue() : -1;
        if(state==2){
            int rc=cam.getDataAfterExp(input,bytes).intVal;
            if(rc==0){exposurePending=false;singleTransferWaiting=0;singleRetries=0;return true;}
            if(rc==11){
                long t=SystemClock.elapsedRealtime();
                if(singleTransferWaiting==0)singleTransferWaiting=t;
                if(t-singleTransferWaiting>=350){
                    cam.stopExposure(); exposurePending=false;singleTransferWaiting=0;
                    increasePacedBandwidth(cam,"single transfer retry");
                    if(++singleRetries>3)check(rc,"download single exposure");
                    Log.w(TAG,"ASI single exposure transfer retry "+singleRetries);
                }
                Thread.sleep(15);return false;
            }
            check(rc,"download single exposure");
        }
        if(state<0 || state==3 || now-exposureStarted>Math.max(10000,sdkExposure/1000+5000))
            throw new IllegalStateException("Single exposure status="+state);
        Thread.sleep(7);return false;
    }
    private void sendHistogram(ByteBuffer pixels,int w,int h,int pattern,int bpp,int epoch,long frame,long interval,boolean first) {
        long started=SystemClock.elapsedRealtimeNanos();
        AsiRawHistogram.Result result=AsiRawHistogram.sample(pixels,w,h,pattern,bpp);
        Bundle b=new Bundle();b.putLong(FORMAT_GENERATION,format);
        b.putLong("trial",session);b.putInt("epoch",epoch);b.putLong("frame",frame);b.putInt("sampleBits",bpp*8);
        b.putBoolean("monochrome",pattern<0);b.putInt("cells",result.cells());b.putIntArray("bins",result.bins());
        b.putLong("intervalMs",interval);b.putLong("histogramNs",SystemClock.elapsedRealtimeNanos()-started);
        b.putLong("sentNs",SystemClock.elapsedRealtimeNanos());b.putBoolean("firstForMode",first);
        emit(HISTOGRAM,b);
    }
    private long restore(ZwoCamera cam,String key,int type,long fallback,double[] range){
        if(range==null)return fallback;
        long value=Math.max((long)range[0],Math.min((long)range[1],prefs.getLong(key,fallback)));
        if(cam.setControlValue(type,value,0)==0)return value;
        ASIReturnType r=cam.getControlValue(type);
        return r.getErrorCode().intVal==0?r.getExtraLongVal1():fallback;
    }
    private void settingsInfo(){
        Bundle b=new Bundle();b.putDouble("exposure",sdkExposure);b.putDouble("gain",sdkGain);
        if(exposureRange!=null)b.putDoubleArray("exposureRange",exposureRange);
        if(gainRange!=null)b.putDoubleArray("gainRange",gainRange);
        if(offsetRange!=null){b.putDoubleArray("offsetRange",offsetRange);b.putDouble("offset",sdkOffset);}
        emit(LIVE_CONTROL_INFO,b);
    }
    private void applyControls(ZwoCamera cam,Bundle in){
        gamma.update(CaptureService.readTone(in,gamma.settings()));
        if(in.containsKey("exposure") && exposureRange!=null){
            long v=Math.round(in.getDouble("exposure"));if(v>=exposureRange[0]&&v<=exposureRange[1]&&cam.setControlValue(1,v,0)==0){sdkExposure=v;prefs.edit().putLong("exposure",v).apply();}
        }
        if(in.containsKey("gain") && gainRange!=null){
            long v=Math.round(in.getDouble("gain"));if(v>=gainRange[0]&&v<=gainRange[1]&&cam.setControlValue(0,v,0)==0){sdkGain=v;prefs.edit().putLong("gain",v).apply();}
        }
        if(in.containsKey("offset") && offsetRange!=null){
            long v=Math.round(in.getDouble("offset"));
            if(v>=offsetRange[0]&&v<=offsetRange[1]&&cam.setControlValue(5,v,0)==0){sdkOffset=v;prefs.edit().putLong("offset",v).apply();}
        }
        Bundle b=new Bundle(in); b.remove("exposure");b.remove("gain");b.remove("offset");
        if(in.containsKey("offset")&&Double.isFinite(sdkOffset))b.putBundle("offset",controlResult(in.getDouble("offset"),(long)sdkOffset));
        if(in.containsKey("exposure"))b.putBundle("exposure", controlResult(in.getDouble("exposure"),sdkExposure));
        if(in.containsKey("gain"))b.putBundle("gain",controlResult(in.getDouble("gain"),sdkGain));
        b.putBoolean("gammaAccepted",true);CaptureService.writeTone(b,gamma.settings());emit(LIVE_CONTROL_RESULT,b);
    }
    private static Bundle controlResult(double request,long actual){
        Bundle b=new Bundle();b.putDouble("requested",request);b.putDouble("current",actual);
        b.putBoolean("accepted",Math.round(request)==actual);
        if(Math.round(request)!=actual)b.putString("reason","ZWO setting not applied");return b;
    }
    private void primeSlowStream(ZwoCamera cam,ASIImageBuffer input,int bytes,RateKey key) throws InterruptedException{
        check(cam.startVideoCapture().intVal,"start video warmup");
        try{
            boolean cached=freeRates.containsKey(key);
            long end=SystemClock.elapsedRealtime()+Math.min(5000,Math.max(cached?1800:3600,sdkExposure/1000+1200));
            int obtained=0;long first=0,last=0;
            while(running && obtained<(cached?2:8) && SystemClock.elapsedRealtime()<end){
                int rc=cam.getVideoData(input,bytes,Math.max(20,(int)Math.min(500,end-SystemClock.elapsedRealtime()))).intVal;
                if(rc==0){obtained++;last=SystemClock.elapsedRealtimeNanos();if(obtained==2)first=last;}
                else if(rc==11)Thread.sleep(12);else check(rc,"warmup video");
            }
            if(!cached && obtained>=4 && last>first)freeRates.put(key,(obtained-2)*1e9/(last-first));
            Log.i(TAG,"ASI baseline frames="+obtained+" RAW"+key.bits()+" USB="+bandwidth+" freeFps="+baseline(key)+" measured="+freeRates.containsKey(key));
        }finally{check(cam.stopVideoCapture().intVal,"stop video warmup");}
    }
    private void savingState(){
        Bundle b=new Bundle();saves.state(b,liveFlatKey,true,pendingStill!=null);emit(ROI_SAVING,b);
    }
    private void loop(UsbDevice expected,Bundle open) {
        ZwoCamera cam=null;boolean opened=false,streaming=false;
        try{
            UsbManager usb=getSystemService(UsbManager.class);
            UsbDevice current=expected==null?null:usb.getDeviceList().get(expected.getDeviceName());
            if(!matches(current)||!CaptureService.matches(expected,current)||!usb.hasPermission(current))
                throw new IllegalStateException("USB permission missing or device changed");
            if(usb.getDeviceList().values().stream().filter(d->d.getVendorId()==0x03c3).count()!=1)
                throw new IllegalStateException("Connect only one ZWO device for this trial");
            ASIUSBManager.initContext(getApplicationContext());
            int detected=ZwoCamera.getNumOfConnectedCameras();
            if(detected!=1)throw new IllegalStateException(detected==0
                    ?"This camera is not recognized by the bundled ZWO Android SDK"
                    :"The ZWO Android SDK found more than one camera. Connect only one.");
            cam=new ZwoCamera(0);check(cam.openCamera().intVal,"open");opened=true;
            ASIReturnType r=ZwoCamera.getCameraProperty(0);check(r.getErrorCode().intVal,"camera properties");
            ASICameraProperty prop=(ASICameraProperty)r.getObj();
            int fullW=Math.toIntExact(prop.getMaxWidth()),fullH=Math.toIntExact(prop.getMaxHeight()),pattern=prop.getBayerPattern();
            String actual=prop.getName().replace(String.valueOf((char)0),"").trim();
            if(actual.isEmpty()||fullW<=0||fullH<=0)
                throw new IllegalStateException("The ZWO SDK did not return valid camera geometry");
            bayer=prop.getIsColorCam()!=0;
            if(bayer&&(pattern<0||pattern>3))
                throw new IllegalStateException("Unrecognized Bayer layout reported by ZWO SDK: "+actual);
            Log.i(TAG,"ASI connected model="+actual+" max="+fullW+"x"+fullH+" color="+bayer+" USB3="+prop.getIsUSB3Host());
            check(cam.initCamera().intVal,"init");
            if(!bayer)pattern=-1;
            int[] formats=prop.getSupportedVideoFormat();
            raw16=formats!=null&&Arrays.stream(formats).anyMatch(t->t==2);
            if(formats!=null){
                if(Arrays.stream(formats).anyMatch(t->t==0))asiType8=0;
                else if(!bayer&&Arrays.stream(formats).anyMatch(t->t==3))asiType8=3;
            }
            if(!raw16&&asiType8<0)throw new IllegalStateException("The SDK reports no supported RAW8/RAW16 capture format: "+actual);
            saves=new AsiSaving(this,actual,identity(prop.getCameraID()),settingKey("asi_flat",current));
            Log.i(TAG,"RAW16 available="+raw16+" flat identity="+!saves.identity.isEmpty());
            caps(cam);
            prefs=getSharedPreferences(settingKey("asi_capture",current),MODE_PRIVATE);
            sdkExposure=restore(cam,"exposure",1,sdkExposure,exposureRange);
            sdkGain=restore(cam,"gain",0,sdkGain,gainRange);
            if(offsetRange!=null) sdkOffset=restore(cam,"offset",5,Double.isFinite(sdkOffset)?(long)sdkOffset:(long)offsetRange[0],offsetRange);
            bandwidth=readBandwidth(cam);
            setAutoBandwidth(cam,bandwidthAt(1),"initial unpaced reference");
            slowdown=Math.max(0,Math.min(80,open.getInt("asiTraffic",0)));
            gamma.update(CaptureService.readTone(open,gamma.settings()));
            captureBits = raw16 && (open.getInt("captureBits",16)==16 || asiType8<0) ? 16 : 8;
            int imageType=captureBits==16?2:asiType8;
            int previousBits=0;
            int[] options=candidates(cam,fullW,fullH,imageType);
            if(!running)return;
            if(options.length==0 && raw16 && asiType8>=0 && captureBits==16){
                captureBits=8;imageType=asiType8;options=candidates(cam,fullW,fullH,imageType);
            }
            if(options.length==0)throw new IllegalStateException("The SDK accepted no capture ROI: "+actual);
            int chosen=0;
            int restoreW=prefs.getInt("roiW",fullW),restoreH=prefs.getInt("roiH",fullH);
            for(int i=0;i+3<options.length;i+=4)if(restoreW==options[i+2]&&restoreH==options[i+3]){chosen=i;break;}
            int[] active=apply(cam,options[chosen+2],options[chosen+3],options[chosen],options[chosen+1],imageType);
            int rw=active[2],rh=active[3];
            // Largest SDK-validated ROI, not the physical sensor size.
            ASIImageBuffer input=ASIImageBuffer.allocate(Math.multiplyExact(Math.multiplyExact(options[2],options[3]),raw16?2:1));
            formatWarmup=2;
            Log.i(TAG,"ASI session format RAW"+captureBits+" "+rw+"x"+rh);
            liveFlatKey=AsiSaving.key(active,pattern);
            final Instant timeBase=Instant.now();
            final long nanoBase=SystemClock.elapsedRealtimeNanos();
            if(slowdown==0){check(cam.startVideoCapture().intVal,"start video");streaming=true;}
            else preparePacedBandwidth(cam,input,Math.multiplyExact(rw,rh)*(captureBits/8),rateKey(rw,rh));
            speedResult(slowdown,0,false);
            long lastGood=SystemClock.elapsedRealtime(),report=0,total=0,nextPreview=0,noFrame=0,nextSingle=0;
            RateKey rateKey=rateKey(rw,rh);
            ArrayDeque<Long> recent=new ArrayDeque<>();
            long lastHistogram=-1;
            int lastHistEpoch=-1;
            boolean lastColor=color;
            roiInfo(active,options);settingsInfo();
            while(running){
                if(!saves.writing&&!saves.outcome.isEmpty()){
                    saveNotice=saves.outcome;saveNoticeUntil=SystemClock.elapsedRealtime()+4500;saves.outcome="";saves.finishing=null;
                    savingState();notice(saveNotice);
                }
                if(removalRequested){
                    removalRequested=false;
                    Bundle answer=new Bundle();answer.putBoolean("ready",saves.ser==null&&!saves.busy()&&pendingStill==null);
                    emit(SSD_REMOVE_RESULT,answer);
                }
                Boolean flatFlag=flatCommand.getAndSet(null);
                if(flatFlag!=null){saves.toggle(flatFlag,liveFlatKey);savingState();}
                if((saves.stack!=null||pendingStill!=null)&&SystemClock.elapsedRealtime()>saveDeadline){
                    saves.stack=null;pendingStill=null;saves.flatResult=AppText.get(R.string.flat_frames);
                    saveNotice=saves.flatResult;saveNoticeUntil=SystemClock.elapsedRealtime()+4500;savingState();notice(saveNotice);
                }
                Bundle request=saveCommand.getAndSet(null);
                if(request!=null){
                    saveNotice="";
                    try {
                        if(request.getBoolean("serStop")){if(saves.ser!=null)notice(saves.stopSer());}
                        else if(request.getInt("saveBits")==captureBits && previousBits==0 && !saves.busy()&&saves.ser==null&&pendingStill==null){
                            String tree=request.getString("serTree","");
                            if(request.getBoolean("serStart")) {
                                saves.startSer(tree,active,pattern,request.getBoolean("applyFlat"),
                                        new SerRecordingInfo.Settings(sdkExposure,sdkGain,sdkOffset,bandwidth,slowdown),captureBits);
                            } else {
                                if(request.getBoolean("flatCapture"))saves.startFlat(tree,active,pattern);
                                else pendingStill=tree;
                                long exposureMillis=Math.max(1L,sdkExposure/1000);
                                saveDeadline=SystemClock.elapsedRealtime()+Math.min(3_600_000,Math.max(25_000,22*(Math.max(500,exposureMillis)+2000)));
                            }
                        } else notice("ZWO: capture storage busy or unavailable");
                    }catch(Exception|OutOfMemoryError ex){
                        saveNotice="ZWO SAVE: "+ex.getMessage();saveNoticeUntil=SystemClock.elapsedRealtime()+4500;Log.e(TAG,saveNotice,ex);notice(saveNotice);
                    }
                    savingState();
                }
                if(saves.ser!=null && !saves.ser.error.isEmpty()){notice(saves.stopSer());savingState();}
                Bundle pending=controls.getAndSet(null);
                if(pending!=null){
                    if(saves.stack==null){
                        if(pending.containsKey("exposure")||pending.containsKey("gain")||pending.containsKey("offset"))cancelSingle(cam);
                        applyControls(cam,pending);
                    }
                }
                Bundle newTraffic=trafficCommand.getAndSet(null);
                if(newTraffic!=null){
                    int requested=newTraffic.getInt("trafficRequested",-1);
                    long requestToken=newTraffic.getLong("trafficToken");
                    if(requested>=0&&requested<=80&&requested!=slowdown
                            && saves.ser==null&&!saves.busy()&&pendingStill==null){
                        if(streaming&&requested!=0){
                            check(cam.stopVideoCapture().intVal,"stop continuous video");streaming=false;
                        }
                        cancelSingle(cam);
                        slowdown=requested;
                        if(!streaming&&requested==0){
                            applyPacedBandwidth(cam,0);check(cam.startVideoCapture().intVal,"resume continuous video");streaming=true;
                        }else if(requested!=0)preparePacedBandwidth(cam,input,Math.multiplyExact(rw,rh)*(captureBits/8),rateKey(rw,rh));
                        recent.clear();lastGood=SystemClock.elapsedRealtime();report=0;nextSingle=0;
                    }
                    speedResult(requested,requestToken,true);
                }
                Bundle depth=captureBitsCommand.getAndSet(null);
                if(depth!=null){
                    int wanted=depth.getInt("captureBits");
                    if(((wanted==8 && asiType8>=0) || (wanted==16 && raw16)) && wanted!=captureBits && previousBits==0
                            && saves.ser==null && !saves.busy() && pendingStill==null){
                        if(streaming){check(cam.stopVideoCapture().intVal,"stop for capture depth");streaming=false;}
                        cancelSingle(cam);
                        try{
                            apply(cam,rw,rh,active[0],active[1],wanted==16?2:asiType8);
                            previousBits=captureBits;captureBits=wanted;imageType=wanted==16?2:asiType8;
                        }catch(IllegalStateException e){
                            apply(cam,rw,rh,active[0],active[1],imageType);
                            bitResult(false);
                            Log.w(TAG,"Capture depth unchanged",e);
                        }
                        if(slowdown==0){check(cam.startVideoCapture().intVal,"restart video at selected depth");streaming=true;}
                        else restartPacedFormat(cam,input,Math.multiplyExact(rw,rh)*(captureBits/8),rateKey(rw,rh));
                        recent.clear();lastHistogram=-1;lastGood=SystemClock.elapsedRealtime();nextSingle=0;formatWarmup=2;
                    }else bitResult(wanted==captureBits);
                }
                Bundle change=roi.getAndSet(null);
                if(change!=null){
                    int w=change.getInt("roiWidth"),h=change.getInt("roiHeight");int[] desired=null;
                    for(int i=0;i+3<options.length;i+=4)if(w==options[i+2]&&h==options[i+3])desired=Arrays.copyOfRange(options,i,i+4);
                    if(desired!=null&&saves.ser==null&&!saves.busy()&&pendingStill==null){
                        if(streaming){check(cam.stopVideoCapture().intVal,"stop for ROI");streaming=false;}
                        cancelSingle(cam);nextSingle=0;
                        try{
                            int[] accepted=apply(cam,w,h,desired[0],desired[1],imageType);
                            active=accepted;rw=w;rh=h;liveFlatKey=AsiSaving.key(active,pattern);Zoom prior=zoom;
                            zoom=prior==null?null:new Zoom(0.5,rw/2,rh/2,prior.revision());
                            prefs.edit().putInt("roiW",rw).putInt("roiH",rh).apply();
                        }catch(IllegalStateException|OutOfMemoryError e){
                            apply(cam,rw,rh,active[0],active[1],imageType);
                            Log.w(TAG,"ROI unchanged",e);notice("ZWO ROI rejected; previous ROI retained");
                        }
                        if(slowdown==0){check(cam.startVideoCapture().intVal,"restart video");streaming=true;}
                        else restartPacedFormat(cam,input,Math.multiplyExact(rw,rh)*(imageType==2?2:1),rateKey(rw,rh));
                        resetMemory();acknowledged=true;recent.clear();lastHistogram=-1;lastGood=SystemClock.elapsedRealtime();formatWarmup=2;
                    }
                    roiInfo(active,null);state("ZWO LIVE "+rw+"x"+rh,true);
                }
                RateKey updated=rateKey(rw,rh);
                if(!updated.equals(rateKey)){
                    boolean exposureChanged=rateKey.exposure()!=updated.exposure();
                    if(exposureChanged && slowdown!=0 && !freeRates.containsKey(updated)
                            && saves.ser==null && saves.stack==null && pendingStill==null)
                        preparePacedBandwidth(cam,input,Math.multiplyExact(rw,rh)*(captureBits/8),updated);
                    rateKey=updated;recent.clear();nextSingle=0;
                }
                int rc,bpp=captureBits/8,byteCount=Math.multiplyExact(Math.multiplyExact(rw,rh),bpp);
                if(slowdown==0)rc=cam.getVideoData(input,byteCount,1000).intVal;
                else{
                    if(!single(cam,input,byteCount,SystemClock.elapsedRealtime(),nextSingle))continue;
                    long period=Math.max(1,Math.round(1000.0/targetFps(rateKey)));
                    long readyAt=SystemClock.elapsedRealtime();
                    long latency=readyAt-exposureStarted;
                    if(latency>Math.max(period*115/100,period+20))latePacedFrames++;else latePacedFrames=0;
                    if(latePacedFrames>=3)increasePacedBandwidth(cam,"paced transfer exceeded frame period");
                    nextSingle=Math.max(exposureStarted+period,readyAt);
                    rc=0;
                }
                long now=SystemClock.elapsedRealtime();
                if(rc!=0){
                    if(previousBits!=0 && (rc!=11 || now-lastGood>Math.max(6000,sdkExposure/1000L*2+2000))){
                        if(streaming){check(cam.stopVideoCapture().intVal,"stop for capture depth rollback");streaming=false;}
                        cancelSingle(cam);
                        captureBits=previousBits;previousBits=0;imageType=captureBits==16?2:asiType8;
                        apply(cam,rw,rh,active[0],active[1],imageType);
                        if(slowdown==0){check(cam.startVideoCapture().intVal,"restore live video");streaming=true;}
                        else restartPacedFormat(cam,input,Math.multiplyExact(rw,rh)*(captureBits/8),rateKey(rw,rh));
                        lastGood=now;formatWarmup=2;bitResult(false);continue;
                    }
                    if(rc!=11 || now-lastGood>Math.max(10_000, sdkExposure/1000L*2+2500))check(rc,"read video");
                    noFrame++;Thread.sleep(15);continue;
                }
                lastGood=now;
                if(formatWarmup>0){
                    formatWarmup--;
                    if(formatWarmup==0 && bpp==2){
                        ByteBuffer samples=input.getmByteBuffer().duplicate().order(ByteOrder.LITTLE_ENDIAN);
                        int max=0,min=65535,or=0;
                        for(int i=0;i<byteCount;i+=128){int x=samples.getShort(i)&65535;min=Math.min(min,x);max=Math.max(max,x);or|=x;}
                        Log.i(TAG,"RAW16 capture verified "+rw+"x"+rh+" bytes="+byteCount+" min="+min+" max="+max+" lowBits="+(or&15));
                    }
                    continue;
                }
                if(previousBits!=0){previousBits=0;state("ZWO LIVE RAW"+captureBits+" "+rw+"x"+rh,true);bitResult(true);}
                total++;recent.addLast(now);
                ByteBuffer raw=input.getmByteBuffer();
                {
                    Instant acquired=timeBase.plusNanos(SystemClock.elapsedRealtimeNanos()-nanoBase);
                    if(saves.ser!=null){
                        saves.ser.settingsChanged(acquired,saves.ser.written,new SerRecordingInfo.Settings(sdkExposure,sdkGain,sdkOffset,bandwidth,slowdown));
                        saves.ser.offer(raw,acquired);
                    }else if(saves.stack!=null){
                        if(saves.flatFrame(raw,active,pattern,captureBits))savingState();
                    }else if(pendingStill!=null){
                        String tree=pendingStill;pendingStill=null;
                        try{saves.still(tree,raw,active,pattern,!color||!bayer,sdkExposure,sdkGain,sdkOffset,session,total,acquired,captureBits);}
                        catch(Exception|OutOfMemoryError e){saveNotice="ZWO still: "+e.getMessage();saveNoticeUntil=SystemClock.elapsedRealtime()+4500;notice(saveNotice);}
                        savingState();
                    }
                }
                while(recent.size()>2&&now-recent.peekFirst()>3000)recent.removeFirst();
                PreviewLayout fit=PreviewLayout.fit(rw,rh,Math.min(viewWidth,1024),Math.min(viewHeight,1024));
                if(fit!=null)fit=new PreviewLayout(viewWidth,viewHeight,fit.width(),fit.height());
                if(fit!=null&&!fit.equals(layout)&&acknowledged){
                    transport(fit,rw,rh);state("ZWO LIVE "+rw+"x"+rh,true);
                }
                if(layout!=null&&acknowledged&&now>=nextPreview){preview(raw,rw,rh,bayer?pattern:-1,bpp);nextPreview=now+55;}
                boolean currentColor=color;
                boolean colorChanged=currentColor!=lastColor;
                if(colorChanged && layout!=null){
                    lastColor=currentColor;lastHistogram=-1;
                    state("ZWO LIVE "+rw+"x"+rh,true);
                }
                HistogramVisibility hv=histogram;
                if(hv.visible() && layout!=null && (lastHistogram<0||hv.epoch()!=lastHistEpoch||now-lastHistogram>=1000)){
                    sendHistogram(raw,rw,rh,currentColor&&bayer?pattern:-1,bpp,
                            hv.epoch(),total,lastHistogram<0?0:now-lastHistogram,lastHistogram<0||hv.epoch()!=lastHistEpoch);
                    lastHistogram=now;lastHistEpoch=hv.epoch();
                }
                if(now-report>=1000){
                    double fps=recent.size()<2?0:(recent.size()-1)*1000.0/Math.max(1,now-recent.peekFirst());
                    if(slowdown==0 && fps>0 && recent.size()>=3 && saves.ser==null && !saves.busy()){
                        Double observed=freeRates.get(rateKey);
                        freeRates.put(rateKey,observed==null?fps:(.65*observed+.35*fps));
                    }
                    if(slowdown!=0)Log.i(TAG,String.format(Locale.ROOT,"ASI paced target=%.3f measured=%.3f baseline=%.3f",targetFps(rateKey),fps,baseline(rateKey)));
                    Bundle b=new Bundle();b.putString("text",String.format(Locale.ROOT,"ZWO RAW%d %dx%d | %d frames | %.1f fps | %.1f MB/s",bpp*8,rw,rh,total,fps,(long)byteCount*fps/1_000_000.0));emit(METRICS,b);
                    if(saves.ser!=null)notice(String.format(Locale.ROOT,"SER%d REC %d frames / drop %d / fps %.1f",saves.ser.bits,saves.ser.written,saves.ser.dropped,fps));
                    else if(!saveNotice.isEmpty() && now<saveNoticeUntil)notice(saveNotice+" / LIVE");
                    else notice(String.format(Locale.ROOT,"ZWO LIVE RAW%d %dx%d / %.1f fps",bpp*8,rw,rh,fps));
                    Log.i(TAG,String.format(Locale.ROOT,"frames=%d roi=%dx%d noFramePolls=%d bandwidth=%d pace=%d exposureUs=%d fps=%.2f payloadMBps=%.2f",
                            total,rw,rh,noFrame,bandwidth,slowdown,sdkExposure,fps,(long)byteCount*fps/1_000_000.0));
                    report=now;
                }
            }
        }catch(Exception|LinkageError|OutOfMemoryError e){failure="ZWO: "+e.getMessage();Log.e(TAG,"LIVE failed",e);}
        finally{
            if(cam!=null){if(streaming)try{cam.stopVideoCapture();}catch(RuntimeException ignored){}else try{cancelSingle(cam);}catch(RuntimeException ignored){}if(opened)try{cam.closeCamera();}catch(RuntimeException ignored){}}
            if(saves!=null){
                if(saves.ser!=null)saves.stopSer();
                long endAt=SystemClock.elapsedRealtime()+15_000;
                while(saves.writing&&SystemClock.elapsedRealtime()<endAt){
                    try{Thread.sleep(50);}catch(InterruptedException e){Thread.currentThread().interrupt();break;}
                }
            }
            resetMemory();
            Bundle end=new Bundle();end.putString("text",failure);emit(CLOSED,end);
        }
    }
}
