package com.ruletadetector;

import android.graphics.Bitmap;
import java.util.Arrays;

/** Estimates roulette center, horizontal radius and vertical compression from repeated rim edges. */
final class WheelCalibrator {
  static final class Geometry {
    final double cx,cy,rx,verticalScale,score;
    Geometry(double x,double y,double r,double v,double s){cx=x;cy=y;rx=r;verticalScale=v;score=s;}
  }
  private interface Pixels { int get(int x,int y); }

  static Geometry detect(Bitmap bitmap) {
    if(bitmap==null||bitmap.isRecycled())return null;
    int w=bitmap.getWidth(),h=bitmap.getHeight();
    int[] px=new int[w*h];bitmap.getPixels(px,0,w,0,0,w,h);
    return detect(w,h,px);
  }
  static Geometry detect(int w,int h,int[] pixels) {
    if(w<80||h<80||pixels==null||pixels.length!=w*h)return null;
    return detect(w,h,(x,y)->pixels[y*w+x]);
  }
  private static Geometry detect(int w,int h,Pixels p) {
    Geometry wide=search(w,h,p,.46,.54,.31,.40,.20,.29,.48,.72,.01,.015,.01,.03,false);
    Geometry close=search(w,h,p,.46,.54,.17,.30,.18,.45,.50,.78,.01,.015,.01,.03,false);
    Geometry coarse=wide==null?close:(close==null||wide.score>=close.score?wide:close);
    boolean cropped=false;
    // Some live providers cut to an extreme wheel close-up: the hub and only an arc
    // of the rim remain visible. Search a deliberately separate off-screen-center
    // geometry instead of discarding the whole round after the camera cut.
    if(coarse==null||coarse.score<17){
      Geometry zoom=search(w,h,p,.82,1.20,.18,.40,.55,.95,.45,.85,.03,.03,.03,.05,true);
      if(zoom!=null&&zoom.score>=17){coarse=zoom;cropped=true;}
    }
    if(coarse==null||coarse.score<17)return null;
    double cx=coarse.cx/w,cy=coarse.cy/h,rx=coarse.rx/w,vs=coarse.verticalScale;
    Geometry fine=search(w,h,p,Math.max(cropped?.72:.28,cx-.045),Math.min(cropped?1.30:.72,cx+.045),
      Math.max(.10,cy-.055),Math.min(.65,cy+.055),Math.max(cropped?.48:.12,rx-.055),
      Math.min(cropped?1.05:.54,rx+.055),Math.max(.40,vs-.10),Math.min(.92,vs+.10),
      .009,.012,.008,.025,cropped);
    Geometry g=fine!=null&&fine.score>coarse.score?fine:coarse;
    if(g.score<17)return null;
    if(!cropped&&(g.cx-g.rx<0||g.cx+g.rx>=w||
       g.cy-g.rx*g.verticalScale<0||g.cy+g.rx*g.verticalScale>=h))return null;
    return g;
  }
  private static Geometry search(int w,int h,Pixels p,double cxs,double cxe,double cys,double cye,
      double rxs,double rxe,double vss,double vse,double cstep,double ystep,double rstep,double vstep,boolean allowCrop) {
    Geometry best=null;final int angles=64;double[] edge=new double[angles];
    double[] scales={.94,.97,1.0,1.03,1.06};
    for(double cy=cys;cy<=cye+1e-8;cy+=ystep)
      for(double cx=cxs;cx<=cxe+1e-8;cx+=cstep)
        for(double rx=rxs;rx<=rxe+1e-8;rx+=rstep)
          for(double vs=vss;vs<=vse+1e-8;vs+=vstep) {
            double x0=cx*w,y0=cy*h,rad=rx*w,ry=rad*vs;
            if(!allowCrop&&(x0-rad<0||x0+rad>=w||y0-ry<0||y0+ry>=h))continue;
            int n=0,gold=0;double sum=0;
            for(int a=0;a<angles;a++) {
              double t=2*Math.PI*a/angles,co=Math.cos(t),si=Math.sin(t);
              boolean valid=true;
              int previousLum=0,maxEdge=0;
              for(int k=0;k<5;k++){
                int x=(int)Math.round(x0+co*rad*scales[k]);
                int y=(int)Math.round(y0+si*ry*scales[k]);
                if(x<1||y<1||x>=w-1||y>=h-1){valid=false;break;}
                int color=p.get(x,y),red=(color>>>16)&255,green=(color>>>8)&255,blue=color&255;
                int lum=(red+green+blue)/3;
                if(k==2){
                  if(red>100&&green>55&&red>green*1.08&&green>blue*1.15)gold++;
                }
                if(k>0)maxEdge=Math.max(maxEdge,Math.abs(lum-previousLum));
                previousLum=lum;
              }
              if(!valid)continue;
              edge[n++]=maxEdge;sum+=maxEdge;
            }
            if(n<angles*(allowCrop?.30:.72))continue;
            Arrays.sort(edge,0,n);
            double goldFraction=(double)gold/n;
            double score=edge[(int)(n*.72)]*.55+(sum/n)*.20+goldFraction*120.0+rx*8.0;
            if(best==null||score>best.score)best=new Geometry(x0,y0,rad,vs,score);
          }
    return best;
  }
  private WheelCalibrator(){}
}
