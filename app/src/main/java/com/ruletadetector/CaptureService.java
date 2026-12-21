package com.ruletadetector;

import android.app.Service;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import java.nio.ByteBuffer;
import java.util.Arrays;

public class CaptureService extends Service {
  public static final String ACTION_START="com.ruletadetector.START_CAPTURE";
  public static final String ACTION_STOP="com.ruletadetector.STOP_CAPTURE";
  public static final String ACTION_DATA="com.ruletadetector.CAPTURE_DATA";
  private static final String CHANNEL="roulette_capture";
  private MediaProjection projection;
  private VirtualDisplay display;
  private ImageReader reader;
  private Handler handler;
  private int width,height,dpi,frames,ballSamples=0,wheelSamples=0,ballMisses=0,wheelMisses=0;
  private double cx,cy,outer,ballBand,wheelBand,verticalScale=0.68,lastBall=Double.NaN,lastWheel=Double.NaN,ballRpm=0,wheelRpm=0,ballAccel=0,wheelAccel=0,previousBallRpm=0,previousWheelRpm=0;
  private long lastBallNs=0,lastWheelNs=0;
  private int[] previousSignature=null;
  private Bitmap previousFrame=null;
  private boolean active=false,calibrationValid=false;
  @Override public void onCreate(){super.onCreate();handler=new Handler(Looper.getMainLooper());}
  @Override public int onStartCommand(Intent intent,int flags,int startId){
    if(intent==null)return START_NOT_STICKY;
    if(ACTION_STOP.equals(intent.getAction())){stopSelf();return START_NOT_STICKY;}
    if(!ACTION_START.equals(intent.getAction()))return START_NOT_STICKY;
    try{
      createChannel();
      Notification n=new Notification.Builder(this,CHANNEL).setContentTitle("Ruleta Tracker").setContentText("Captura de pantalla activa").setSmallIcon(android.R.drawable.ic_menu_camera).setOngoing(true).build();
      if(Build.VERSION.SDK_INT>=29)startForeground(41,n,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);else startForeground(41,n);
      int result=intent.getIntExtra("resultCode",0);
      Intent data;
      if(Build.VERSION.SDK_INT>=33)data=intent.getParcelableExtra("resultData",Intent.class);else data=(Intent)intent.getParcelableExtra("resultData");
      if(data==null)throw new IllegalStateException("Falta autorización de captura");
      DisplayMetrics dm=new DisplayMetrics();((WindowManager)getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
      width=dm.widthPixels;height=dm.heightPixels;dpi=dm.densityDpi;
      cx=width*intent.getDoubleExtra("centerX",50)/100.0;cy=height*intent.getDoubleExtra("centerY",36.5)/100.0;
      outer=width*intent.getDoubleExtra("outerRadius",24)/100.0;
      ballBand=intent.getDoubleExtra("ballBand",100)/100.0;wheelBand=intent.getDoubleExtra("wheelBand",83)/100.0;
      reader=ImageReader.newInstance(width,height,android.graphics.PixelFormat.RGBA_8888,3);
      projection=((MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE)).getMediaProjection(result,data);
      projection.registerCallback(new MediaProjection.Callback(){@Override public void onStop(){stopSelf();}},handler);
      display=projection.createVirtualDisplay("RuletaTrackerCapture",width,height,dpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader.getSurface(),null,handler);
      active=true;frames=0;ballSamples=0;wheelSamples=0;ballMisses=0;wheelMisses=0;lastBallNs=0;lastWheelNs=0;lastBall=Double.NaN;lastWheel=Double.NaN;ballRpm=0;wheelRpm=0;ballAccel=0;wheelAccel=0;previousBallRpm=0;previousWheelRpm=0;previousSignature=null;calibrationValid=false;if(previousFrame!=null){previousFrame.recycle();previousFrame=null;}handler.post(loop);
    }catch(Exception ex){android.util.Log.e("RuletaTracker","No se pudo iniciar captura",ex);stopSelf();}
    return START_NOT_STICKY;
  }
  private void createChannel(){if(Build.VERSION.SDK_INT>=26){NotificationChannel c=new NotificationChannel(CHANNEL,"Captura de ruleta",NotificationManager.IMPORTANCE_LOW);((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(c);}}
  private final Runnable loop=new Runnable(){@Override public void run(){
    if(!active||reader==null)return;Image im=null;
    try{
      im=reader.acquireLatestImage();
      if(im!=null){
        Image.Plane p=im.getPlanes()[0];ByteBuffer buf=p.getBuffer();int stride=p.getPixelStride(),row=p.getRowStride();
        // ImageReader rows may contain padding bytes. Keep the padded bitmap only
        // while copying, then crop to the actual display width so calibrated X
        // coordinates and polar tracking use the same coordinate system.
        Bitmap padded=Bitmap.createBitmap(row/stride,height,Bitmap.Config.ARGB_8888);
        padded.copyPixelsFromBuffer(buf);
        Bitmap bm;
        if(padded.getWidth()!=width){
          bm=Bitmap.createBitmap(padded,0,0,width,height);
          padded.recycle();
        }else{
          bm=padded;
        }
        int[] signature=signature(bm);
        boolean sceneChanged=previousSignature!=null && signatureDistance(previousSignature,signature)>42;
        previousSignature=signature;
        if(previousFrame==null||sceneChanged||(!calibrationValid&&frames%15==0)){
          WheelCalibrator.Geometry g=WheelCalibrator.detect(bm);
          calibrationValid=g!=null;
          if(g!=null){cx=g.cx;cy=g.cy;outer=g.rx;verticalScale=g.verticalScale;}
        }
        double ba=Double.NaN,wa=Double.NaN,ballConfidence=0;
        long now=System.nanoTime();
        if(sceneChanged||!calibrationValid){
          lastBall=Double.NaN;lastWheel=Double.NaN;lastBallNs=0;lastWheelNs=0;ballSamples=0;wheelSamples=0;ballRpm=0;wheelRpm=0;ballAccel=0;wheelAccel=0;previousBallRpm=0;previousWheelRpm=0;
        }else{
          double expectedBall=Double.NaN;
          if(lastBallNs>0&&!Double.isNaN(lastBall)){
            double dt=(now-lastBallNs)/1e9;
            double projected=lastBall+ballRpm*6.0*Math.max(0,Math.min(0.25,dt))*Math.PI/180.0;
            expectedBall=Math.atan2(Math.sin(projected),Math.cos(projected));
          }
          BallTracker.Result ball=BallTracker.detect(bm,previousFrame,cx,cy,outer*ballBand,Math.max(8,outer*.30),lastBall,verticalScale,expectedBall);
          if(ball!=null){ba=ball.angle;ballConfidence=ball.confidence;}
          wa=greenPeak(bm,cx,cy,outer*wheelBand,Math.max(3,outer*.035),lastWheel,verticalScale);
          if(!Double.isNaN(ba)){
            ballMisses=0;
            if(lastBallNs>0&&!Double.isNaN(lastBall)){
              double dt=(now-lastBallNs)/1e9;previousBallRpm=ballRpm;
              ballRpm=update(lastBall,ba,dt,ballRpm);ballSamples++;
              if(dt>0&&dt<1.5){double instant=(ballRpm-previousBallRpm)/dt;ballAccel=clamp(ballAccel*0.75+instant*0.25,-20,20);}
            }
            lastBall=ba;lastBallNs=now;
          }else if(++ballMisses>=3){lastBall=Double.NaN;lastBallNs=0;ballSamples=0;ballRpm=0;ballAccel=0;previousBallRpm=0;}
          if(!Double.isNaN(wa)){
            wheelMisses=0;
            if(lastWheelNs>0&&!Double.isNaN(lastWheel)){
              double dt=(now-lastWheelNs)/1e9;previousWheelRpm=wheelRpm;
              wheelRpm=update(lastWheel,wa,dt,wheelRpm);wheelSamples++;
              if(dt>0&&dt<1.5){double instant=(wheelRpm-previousWheelRpm)/dt;wheelAccel=clamp(wheelAccel*0.75+instant*0.25,-20,20);}
            }
            lastWheel=wa;lastWheelNs=now;
          }else if(++wheelMisses>=3){lastWheel=Double.NaN;lastWheelNs=0;wheelSamples=0;wheelRpm=0;wheelAccel=0;previousWheelRpm=0;}
        }
        frames++;
        if(previousFrame!=null)previousFrame.recycle();
        previousFrame=bm.copy(Bitmap.Config.ARGB_8888,false);
        bm.recycle();
        Intent out=new Intent(ACTION_DATA);out.setPackage(getPackageName());out.putExtra("sceneChanged",sceneChanged);out.putExtra("captureWidth",width);out.putExtra("captureHeight",height);out.putExtra("calibrationValid",calibrationValid);out.putExtra("centerX",cx);out.putExtra("centerY",cy);out.putExtra("outerRadius",outer);out.putExtra("verticalScale",verticalScale);out.putExtra("trackingValid",!sceneChanged&&!Double.isNaN(ba)&&!Double.isNaN(wa)&&ballConfidence>=0.20&&ballSamples>=4&&wheelSamples>=4);out.putExtra("ballSamples",ballSamples);out.putExtra("wheelSamples",wheelSamples);out.putExtra("ballConfidence",ballConfidence);out.putExtra("frames",frames);
        out.putExtra("ballAngle",Math.toDegrees(ba));out.putExtra("wheelAngle",Math.toDegrees(wa));out.putExtra("ballRpm",ballRpm);out.putExtra("wheelRpm",wheelRpm);out.putExtra("ballAccel",ballAccel);out.putExtra("wheelAccel",wheelAccel);sendBroadcast(out);
      }
    }catch(Exception ex){android.util.Log.w("RuletaTracker","Frame omitido",ex);}finally{if(im!=null)im.close();}
    if(active)handler.postDelayed(this,50);
  }};
  private int[] signature(Bitmap b){
    int[] s=new int[144];int k=0;
    for(int gy=0;gy<9;gy++)for(int gx=0;gx<16;gx++){
      int x=Math.min(b.getWidth()-1,(gx*b.getWidth())/16);
      int y=Math.min(height-1,(gy*height)/9);
      int color=b.getPixel(x,y);s[k++]=(Color.red(color)*3+Color.green(color)*6+Color.blue(color))/10;
    }
    return s;
  }
  private int signatureDistance(int[] a,int[] b){
    // Use a high percentile rather than the mean: the rotating wheel and ball
    // can change many pixels between frames without the camera changing scenes.
    // A real camera cut/zoom changes most of the sampled static and moving areas.
    int[] differences=new int[a.length];
    for(int i=0;i<a.length;i++)differences[i]=Math.abs(a[i]-b[i]);
    Arrays.sort(differences);
    return differences[Math.min(differences.length-1,(int)(differences.length*0.80))];
  }
  // Locate the green zero marker using color contrast rather than generic brightness.
  private double greenPeak(Bitmap b,double ox,double oy,double radius,double tolerance,double previous,double verticalScale){
    if(radius<=0||tolerance<2)return Double.NaN;
    // Score actual green pixels in a narrow radial band. Averaging the whole
    // circumference hid the small moving zero marker and favored green UI.
    double[] score=new double[360];int[] hits=new int[360];
    for(int deg=0;deg<360;deg++){
      if(!Double.isNaN(previous)){
        double delta=Math.abs(Math.atan2(Math.sin(Math.toRadians(deg)-previous),Math.cos(Math.toRadians(deg)-previous)));
        if(delta>Math.toRadians(85))continue;
      }
      double a=Math.toRadians(deg),co=Math.cos(a),si=Math.sin(a);
      for(double rr=radius-tolerance;rr<=radius+tolerance;rr+=Math.max(1,tolerance/5)){
        int x=(int)Math.round(ox+co*rr),y=(int)Math.round(oy+si*rr*verticalScale);
        if(x<2||y<2||x>=b.getWidth()-2||y>=b.getHeight()-2)continue;
        int localBest=0;
        for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
          int c=b.getPixel(x+dx,y+dy),r=Color.red(c),g=Color.green(c),bl=Color.blue(c);
          int excess=g-Math.max(r,bl);
          if(g>=105&&excess>=28)localBest=Math.max(localBest,excess);
        }
        if(localBest>0){score[deg]+=localBest;hits[deg]++;}
      }
      if(hits[deg]>0)score[deg]/=hits[deg];
    }
    int best=-1;double bestScore=0;
    for(int deg=0;deg<360;deg++){
      // A real marker occupies several adjacent angular samples, not one pixel.
      int neighbors=0;double cluster=0;
      for(int d=-2;d<=2;d++){int a=(deg+d+360)%360;if(hits[a]>=2){neighbors++;cluster+=score[a];}}
      if(neighbors>=2&&hits[deg]>=2){
        double candidate=cluster/neighbors;
        if(candidate>bestScore){bestScore=candidate;best=deg;}
      }
    }
    return best<0||bestScore<32?Double.NaN:Math.toRadians(best);
  }
  private double peak(Bitmap b,double ox,double oy,double radius,double tolerance,double previous){
    if(radius<=0)return Double.NaN;int best=-1;double bestScore=0;
    for(int deg=0;deg<360;deg+=2){
      if(!Double.isNaN(previous)){
        double delta=Math.abs(Math.atan2(Math.sin(Math.toRadians(deg)-previous),Math.cos(Math.toRadians(deg)-previous)));
        if(delta>Math.toRadians(55))continue;
      }
      double a=Math.toRadians(deg),score=0;int n=0;
      for(double rr=radius-tolerance;rr<=radius+tolerance;rr+=Math.max(1,tolerance/2)){
        int x=(int)Math.round(ox+Math.cos(a)*rr),y=(int)Math.round(oy+Math.sin(a)*rr);
        if(x<0||y<0||x>=width||y>=height||x>=b.getWidth())continue;
        int c=b.getPixel(x,y),r=Color.red(c),g=Color.green(c),bl=Color.blue(c),bright=(r+g+bl)/3,sat=Math.max(r,Math.max(g,bl))-Math.min(r,Math.min(g,bl));
        score+=Math.max(0,bright-95)*(1.0-Math.min(1,sat/255.0));n++;
      }
      if(n>0){score/=n;if(score>bestScore){bestScore=score;best=deg;}}
    }
    return best<0||bestScore<12?Double.NaN:Math.toRadians(best);
  }
  private double clamp(double value,double min,double max){return Math.max(min,Math.min(max,value));}
  private double update(double prev,double curr,double dt,double smooth){
    if(Double.isNaN(prev)||Double.isNaN(curr)||dt<=0)return smooth;
    double d=curr-prev;while(d>Math.PI)d-=2*Math.PI;while(d< -Math.PI)d+=2*Math.PI;
    double rpm=d/dt*60/(2*Math.PI);if(Math.abs(rpm)>300)return smooth;return smooth==0?rpm:smooth*.65+rpm*.35;
  }
  private void releaseCapture(){
    active=false;if(handler!=null)handler.removeCallbacks(loop);
    if(previousFrame!=null){previousFrame.recycle();previousFrame=null;}
    if(display!=null){display.release();display=null;}if(reader!=null){reader.close();reader=null;}
    if(projection!=null){MediaProjection old=projection;projection=null;try{old.stop();}catch(Exception ignored){}}
  }
  @Override public void onDestroy(){releaseCapture();stopForeground(true);super.onDestroy();}
  @Override public IBinder onBind(Intent intent){return null;}
}