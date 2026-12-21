package com.ruletadetector;

import android.graphics.Bitmap;
import android.graphics.Color;

/** Polar tracker for a compact moving bright object in the calibrated ball lane. */
final class BallTracker {
  static final class Result {
    final double angle;
    final double confidence;
    final int pixels;
    Result(double a,double c,int n){angle=a;confidence=c;pixels=n;}
  }

  static Result detect(Bitmap b,Bitmap prior,double cx,double cy,double radius,double tolerance,double previous) {
    if(b==null||radius<=0||tolerance<3||!finite(cx)||!finite(cy)||!finite(radius)||!finite(tolerance))return null;
    final int angles=360,radial=17;
    boolean[][] hit=new boolean[angles][radial];
    int[][] lum=new int[angles][radial];
    boolean useMotion=prior!=null&&prior.getWidth()==b.getWidth()&&prior.getHeight()==b.getHeight();
    // Do not initialize from a single bright frame: stationary reflections can
    // win the first-frame search and then exclude the real ball by angle.
    // Wait for a prior frame so only newly moving bright objects are candidates.
    if(!useMotion)return null;
    for(int a=0;a<angles;a++){
      if(finite(previous)&&angularDistance(Math.toRadians(a),previous)>Math.toRadians(95))continue;
      double ar=Math.toRadians(a),co=Math.cos(ar),si=Math.sin(ar);
      for(int r=0;r<radial;r++){
        double rr=radius-tolerance+(2.0*tolerance*r/(radial-1));
        int x=(int)Math.round(cx+co*rr),y=(int)Math.round(cy+si*rr);
        if(x<0||y<0||x>=b.getWidth()||y>=b.getHeight())continue;
        int color=b.getPixel(x,y),red=Color.red(color),green=Color.green(color),blue=Color.blue(color);
        int bright=(red+green+blue)/3;
        int sat=Math.max(red,Math.max(green,blue))-Math.min(red,Math.min(green,blue));
        // Compare a small neighborhood, not only the exact same pixel. A ball
        // moves between frames, so same-pixel differencing mostly sees its edge
        // and can fragment the candidate into isolated one-pixel detections.
        int motion=0;
        for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
          int px=x+dx,py=y+dy;
          if(px<0||py<0||px>=b.getWidth()||py>=b.getHeight())continue;
          int old=prior.getPixel(px,py);
          int oldLum=(Color.red(old)+Color.green(old)+Color.blue(old))/3;
          motion=Math.max(motion,Math.abs(bright-oldLum));
        }
        lum[a][r]=bright+Math.min(70,motion);
        // Require a meaningful local frame change to reject static reflections.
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
        int offset=a-a0;if(offset>180)offset-=360;if(offset< -180)offset+=360;
        minOffset=Math.min(minOffset,offset);maxOffset=Math.max(maxOffset,offset);
        minR=Math.min(minR,rr);maxR=Math.max(maxR,rr);
        double w=Math.max(1,lum[a][rr]-130);
        sx+=Math.cos(Math.toRadians(a))*w;sy+=Math.sin(Math.toRadians(a))*w;
        brightness+=lum[a][rr];
        for(int da=-1;da<=1;da++)for(int dr=-1;dr<=1;dr++){
          if(da==0&&dr==0)continue;
          int na=(a+da+angles)%angles,nr=rr+dr;
          if(nr<0||nr>=radial||seen[na][nr]||!hit[na][nr])continue;
          seen[na][nr]=true;qa[tail]=na;qr[tail++]=nr;
        }
      }
      int angularWidth=maxOffset-minOffset+1,radialWidth=maxR-minR+1;
      // A real ball image should form a compact blob in polar coordinates.
      // Long radial/arc streaks and very thin reflections are rejected.
      if(count<3||count>80||angularWidth>12||radialWidth>10||!compactShape(angularWidth,radialWidth))continue;
      double angle=Math.atan2(sy,sx);if(angle<0)angle+=2*Math.PI;
      if(finite(previous)&&angularDistance(angle,previous)>Math.toRadians(95))continue;
      double mean=brightness/count;
      double compactness=1.0/(1.0+Math.max(0,angularWidth-8)*0.035+Math.max(0,radialWidth-7)*0.025);
      double confidence=Math.min(1.0,Math.max(0,(mean-135)/90.0))
          *Math.min(1.0,count/8.0)*compactness;
      double score=confidence*Math.sqrt(count)*compactness;
      if(score>best){best=score;bestAngle=angle;bestConfidence=confidence;bestCount=count;}
    }
    return finite(bestAngle)?new Result(bestAngle,bestConfidence,bestCount):null;
  }

  static boolean compactShape(int angularWidth,int radialWidth){
    if(angularWidth<1||radialWidth<1||angularWidth>12||radialWidth>10)return false;
    double ratio=(double)Math.max(angularWidth,radialWidth)/Math.min(angularWidth,radialWidth);
    return ratio<=3.0;
  }
  private static double angularDistance(double a,double b){
    return Math.abs(Math.atan2(Math.sin(a-b),Math.cos(a-b)));
  }
  private static boolean finite(double v){return !Double.isNaN(v)&&!Double.isInfinite(v);}
  private BallTracker(){}
}
