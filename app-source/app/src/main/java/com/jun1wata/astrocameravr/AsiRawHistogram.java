package com.jun1wata.astrocameravr;
import java.nio.ByteBuffer;

/** Samples raw 2x2 CFA cells, before color conversion and preview tone. */
final class AsiRawHistogram {
    record Result(int[] bins,int cells) {}
    static Result sample(ByteBuffer bytes,int w,int h,int pattern){return sample(bytes,w,h,pattern,1);}
    static Result sample(ByteBuffer bytes,int w,int h,int pattern,int stride) {
        int[] bins=new int[768];int cells=0;
        int red=switch(pattern){case 0->0;case 1->3;case 2->1;case 3->2;default->-1;};
        int blue=3-red;
        for(int y=0;y+1<h;y+=16) for(int x=0;x+1<w;x+=16){
            int i=y*w+x;
            int a=bytes.get(i*stride+stride-1)&255,b=bytes.get((i+1)*stride+stride-1)&255,c=bytes.get((i+w)*stride+stride-1)&255,d=bytes.get((i+w+1)*stride+stride-1)&255;
            if(red<0)bins[(a+b+c+d)/4]++;
            else{
                bins[(red==0?a:red==1?b:red==2?c:d)]++;
                bins[(blue==0?a:blue==1?b:blue==2?c:d)+512]++;
                if(red!=0&&blue!=0)bins[a+256]++;if(red!=1&&blue!=1)bins[b+256]++;
                if(red!=2&&blue!=2)bins[c+256]++;if(red!=3&&blue!=3)bins[d+256]++;
            }
            cells++;
        }
        return new Result(bins,cells);
    }
    private AsiRawHistogram(){}
}
