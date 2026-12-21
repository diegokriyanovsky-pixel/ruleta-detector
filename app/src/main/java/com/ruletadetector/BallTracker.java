package com.ruletadetector;

import android.graphics.Bitmap;
import android.graphics.Color;

/** Polar tracker for a compact moving bright object in a calibrated lane. */
final class BallTracker {
  static final class Result {
    final double angle;
    final double confidence;
    final int pixels;
    Result(double a,double c,int n){angle=a;confidence=c;pixels=n;}
  }

  static Result detect(Bitmap current,Bitmap prior,double cx,double cy,double radius,double tolerance,double previous) {
    return detect(current,prior,cx,cy,radius,tolerance,previous,1.0,Double.NaN);
  }
  static Result detect(Bitmap current,Bitmap prior,double cx,double cy,double radius,double tolerance,double previous,double verticalScale) {
    if(current==null||prior==null||current.getWidth()!=prior.getWidth()||current.getHeight()!=prior.getHeight())return null;
    int w=current.getWidth(),h=current.getHeight();
    return detect(current,prior,cx,cy,radius,tolerance,previous,verticalScale,Double.NaN);
  }

  static Result detect(Bitmap current,Bitmap prior,double cx,double cy,double radius,double tolerance,double previous,double verticalScale,double expectedAngle) {
    if(current==null||prior==null||current.getWidth()!=prior.getWidth()||current.getHeight()!=prior.getHeight())return null;
    int w=current.getWidth(),h=current.getHeight();
    return detectSource((x,y)->current.getPixel(x,y),(x,y)->prior.getPixel(x,y),w,h,cx,cy,radius,tolerance,previous,verticalScale,expectedAngle);
  }

  interface PixelSource { int get(int x,int y); }

  // Pure-Java entry point: the exact production detector is exercised by unit tests.
  static Result detectPixels(int[] now,int[] before,int width,int height,double cx,double cy,double radius,double tolerance,double previous) {
    return detectPixels(now,before,width,height,cx,cy,radius,tolerance,previous,1.0,Double.NaN);
  }
  static Result detectPixels(int[] now,int[] before,int width,int height,double cx,double cy,double radius,double tolerance,double previous,double verticalScale) {
    if(now==null||before==null||width<=0||height<=0||now.length!=width*height||before.length!=width*height)return null;
    return detectPixels(now,before,width,height,cx,cy,radius,tolerance,previous,verticalScale,Double.NaN);
  }

  static Result detectPixels(int[] now,int[] before,int width,int height,double cx,double cy,double radius,double tolerance,double previous,double verticalScale,double expectedAngle) {
    if(now==null||before==null||width<=0||height<=0||now.length!=width*height||before.length!=width*height)return null;
    return detectSource((x,y)->now[y*width+x],(x,y)->before[y*width+x],width,height,cx,cy,radius,tolerance,previous,verticalScale,expectedAngle);
  }

  private static Result detectSource(PixelSource now,PixelSource before,int width,int height,double cx,double cy,double radius,double tolerance,double previous,double verticalScale,double expectedAngle) {
    if(width<=0||height<=0||radius<=0||tolerance<3||!finite(cx)||!finite(cy)||!finite(radius)||!finite(tolerance)||!finite(verticalScale)||verticalScale<=0||verticalScale>2)return null;
    final int angles=720;
    // Scale radial sampling for the compressed ellipse axis. Oversampling creates artificially
    // wide connected components that are then rejected as non-compact.
    final int radial=Math.max(9,Math.min(241,(int)Math.ceil((2.0*tolerance*verticalScale)/1.2)+1));
    boolean[][] hit=new boolean[angles][radial];
    int[][] lum=new int[angles][radial];
    for(int a=0;a<angles;a++){
      if(finite(previous)&&angularDistance(Math.toRadians(a*0.5),previous)>Math.toRadians(95))continue;
      double ar=Math.toRadians(a*0.5),co=Math.cos(ar),si=Math.sin(ar);
      for(int r=0;r<radial;r++){
        double rr=radius-tolerance+(2.0*tolerance*r/(radial-1));
        int x=(int)Math.round(cx+co*rr),y=(int)Math.round(cy+si*rr*verticalScale);
        if(x<1||y<1||x>=width-1||y>=height-1)continue;
        int color=now.get(x,y),red=(color>>>16)&255,green=(color>>>8)&255,blue=color&255;
        int bright=(red+green+blue)/3;
        int sat=Math.max(red,Math.max(green,blue))-Math.min(red,Math.min(green,blue));
        int old=before.get(x,y);
        int oldLum=(((old>>>16)&255)+((old>>>8)&255)+(old&255))/3;
        int motion=Math.abs(bright-oldLum);
        lum[a][r]=bright+Math.min(70,motion);
        hit[a][r]=bright>=140&&sat<=125&&motion>=8;
      }
    }
    boolean[][] seen=new boolean[angles][radial];
    double best=-1,bestAngle=Double.NaN,bestConfidence=0;int bestCount=0;
    int[] qa=new int[angles*radial],qr=new int[angles*radial];
    for(int a0=0;a0<angles;a0++)for(int r0=0;r0<radial;r0++){
      if(!hit[a0][r0]||seen[a0][r0])continue;
      int head=0,tail=0,count=0,minR=radial,maxR=-1,minOffset=angles,maxOffset=-angles;
      double sx=0,sy=0,brightness=0;
      qa[tail]=a0;qr[tail++]=r0;seen[a0][r0]=true;
      while(head<tail){
        int a=qa[head],rr=qr[head++];count++;
        int offset=a-a0;if(offset>360)offset-=720;if(offset< -360)offset+=720;
        minOffset=Math.min(minOffset,offset);maxOffset=Math.max(maxOffset,offset);
        minR=Math.min(minR,rr);maxR=Math.max(maxR,rr);
        double weight=Math.max(1,lum[a][rr]-130);
        sx+=Math.cos(Math.toRadians(a*0.5))*weight;sy+=Math.sin(Math.toRadians(a*0.5))*weight;
        brightness+=lum[a][rr];
        for(int da=-1;da<=1;da++)for(int dr=-1;dr<=1;dr++){
          if(da==0&&dr==0)continue;
          int na=(a+da+angles)%angles,nr=rr+dr;
          if(nr<0||nr>=radial||seen[na][nr]||!hit[na][nr])continue;
          seen[na][nr]=true;qa[tail]=na;qr[tail++]=nr;
        }
      }
      int angularWidth=maxOffset-minOffset+1,radialWidth=maxR-minR+1;
      if(count<3||count>100||angularWidth>24||radialWidth>10||!compactShape((angularWidth+1)/2,radialWidth))continue;
      double angle=Math.atan2(sy,sx);if(angle<0)angle+=2*Math.PI;
      if(finite(previous)&&angularDistance(angle,previous)>Math.toRadians(95))continue;
      double mean=brightness/count;
      double compactness=1.0/(1.0+Math.max(0,angularWidth-8)*0.035+Math.max(0,radialWidth-7)*0.025);
      double confidence=Math.min(1.0,Math.max(0,(mean-135)/90.0))*Math.min(1.0,count/8.0)*compactness;
      double continuity=finite(expectedAngle)?1.0/(1.0+angularDistance(angle,expectedAngle)*1.8):1.0;
      double score=confidence*Math.sqrt(count)*compactness*continuity;
      if(score>best){best=score;bestAngle=angle;bestConfidence=confidence;bestCount=count;}
    }
    return finite(bestAngle)?new Result(bestAngle,bestConfidence,bestCount):null;
  }

  static boolean compactShape(int angularWidth,int radialWidth){
    if(angularWidth<1||radialWidth<1||angularWidth>12||radialWidth>10)return false;
    double ratio=(double)Math.max(angularWidth,radialWidth)/Math.min(angularWidth,radialWidth);
    return ratio<=3.0;
  }
  private static double angularDistance(double a,double b){return Math.abs(Math.atan2(Math.sin(a-b),Math.cos(a-b)));}
  private static boolean finite(double v){return !Double.isNaN(v)&&!Double.isInfinite(v);}
  private BallTracker(){}
}
