package com.ruletadetector;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.*;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.view.Gravity;
import android.view.WindowManager;
import android.util.DisplayMetrics;
import android.widget.*;
import java.nio.ByteBuffer;
import java.util.Locale;

public class MainActivity extends Activity {
  private static final int REQ=4102; // Build de seguimiento angular experimental
  private MediaProjection projection;
  private VirtualDisplay virtualDisplay;
  private ImageReader reader;
  private Handler handler;
  private int sw,sh,dpi,frames=0;
  private EditText cx,cy,rad,ballBand,wheelBand,zeroAngle;
  private TextView state,metrics;
  private long lastTime=0;
  private double lastBall=Double.NaN,lastWheel=Double.NaN;
  private double ballRpm=0,wheelRpm=0;
  private double ballAngle=Double.NaN,wheelAngle=Double.NaN;
  private boolean running=false;

  @Override public void onCreate(Bundle b){super.onCreate(b);handler=new Handler(Looper.getMainLooper());ui();}
  private EditText field(LinearLayout p,String hint,String value){
    EditText e=new EditText(this);e.setSingleLine(true);e.setHint(hint);e.setText(value);e.setTextColor(Color.WHITE);e.setHintTextColor(Color.GRAY);p.addView(e);return e;
  }
  private void ui(){
    ScrollView sc=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(22,24,22,24);root.setBackgroundColor(Color.rgb(12,18,27));sc.addView(root);
    TextView h=new TextView(this);h.setText("RULETA TRACKER · LAB");h.setTextSize(24);h.setTextColor(Color.WHITE);h.setGravity(Gravity.CENTER);root.addView(h);
    TextView desc=new TextView(this);desc.setText("Seguimiento visual experimental de ruleta europea. Ajustá el centro y los radios de la rueda en porcentaje del ancho/alto de pantalla.");desc.setTextColor(Color.LTGRAY);desc.setPadding(0,12,0,14);root.addView(desc);
    cx=field(root,"Centro X (% ancho)","50");cy=field(root,"Centro Y (% alto)","50");rad=field(root,"Radio exterior (% ancho)","35");
    ballBand=field(root,"Banda bola: radio relativo (%)","94");wheelBand=field(root,"Banda rueda: radio relativo (%)","78");zeroAngle=field(root,"Ángulo del cero (grados, calibrar)","0");
    Button go=new Button(this);go.setText("INICIAR CAPTURA");root.addView(go);go.setOnClickListener(v->requestCapture());
    Button stop=new Button(this);stop.setText("DETENER");root.addView(stop);stop.setOnClickListener(v->stopCapture());
    state=new TextView(this);state.setTextColor(Color.GREEN);state.setTextSize(18);state.setPadding(0,18,0,10);state.setText("Estado: detenido");root.addView(state);
    metrics=new TextView(this);metrics.setTextColor(Color.WHITE);metrics.setTextSize(15);root.addView(metrics);
    TextView note=new TextView(this);note.setTextColor(Color.LTGRAY);note.setPadding(0,20,0,0);note.setText("La app busca máximos luminosos en dos anillos configurables y estima velocidad angular si el seguimiento es estable. La identificación de bolsillos y el número de caída requieren calibrar la geometría, el cero y el sentido de giro. Las estimaciones no predicen con certeza resultados aleatorios y no realizan apuestas.");root.addView(note);
    setContentView(sc);refresh("Esperando autorización");
  }
  private double val(EditText e,double d){try{return Double.parseDouble(e.getText().toString().trim());}catch(Exception ex){return d;}}
  private void requestCapture(){MediaProjectionManager m=(MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE);startActivityForResult(m.createScreenCaptureIntent(),REQ);}
  @Override protected void onActivityResult(int r,int c,Intent data){super.onActivityResult(r,c,data);if(r!=REQ)return;if(c!=RESULT_OK||data==null){state.setText("Permiso cancelado");return;}
    try{DisplayMetrics dm=new DisplayMetrics();((WindowManager)getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);sw=dm.widthPixels;sh=dm.heightPixels;dpi=dm.densityDpi;
      reader=ImageReader.newInstance(sw,sh,PixelFormat.RGBA_8888,2);projection=((MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE)).getMediaProjection(c,data);
      projection.registerCallback(new MediaProjection.Callback(){@Override public void onStop(){runOnUiThread(()->stopCapture());}},handler);
      virtualDisplay=projection.createVirtualDisplay("RuletaTracker",sw,sh,dpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader.getSurface(),null,handler);
      running=true;lastTime=0;lastBall=Double.NaN;lastWheel=Double.NaN;frames=0;state.setText("Captura activa");handler.post(loop);
    }catch(Exception ex){state.setText("Error: "+ex.getMessage());}
  }
  private final Runnable loop=new Runnable(){public void run(){if(!running||reader==null)return;Image im=null;try{im=reader.acquireLatestImage();if(im!=null){Image.Plane pl=im.getPlanes()[0];ByteBuffer buf=pl.getBuffer();int stride=pl.getPixelStride(),row=pl.getRowStride();int pad=row-stride*sw;Bitmap bm=Bitmap.createBitmap(sw+pad/stride,sh,Bitmap.Config.ARGB_8888);bm.copyPixelsFromBuffer(buf);
    double x=sw*val(cx,50)/100.0,y=sh*val(cy,50)/100.0,R=sw*val(rad,35)/100.0;
    double ba=peak(bm,x,y,R*val(ballBand,94)/100.0,R*0.018),wa=peak(bm,x,y,R*val(wheelBand,78)/100.0,R*0.025);
    long now=System.nanoTime();if(lastTime>0){double dt=(now-lastTime)/1e9;ballRpm=updateRpm(lastBall,ba,dt,ballRpm);wheelRpm=updateRpm(lastWheel,wa,dt,wheelRpm);}
    lastBall=ba;lastWheel=wa;lastTime=now;ballAngle=ba;wheelAngle=wa;frames++;bm.recycle();
    final String out=String.format(Locale.US,"Fotogramas: %d\nBola: %s\nVelocidad bola: %.1f RPM\nMarcador rueda: %s\nVelocidad rueda: %.1f RPM\nSentido: estimado por variación angular\n\nCentro configurado: %.0f%%, %.0f%% · Radio: %.0f%%",frames,angle(ba),ballRpm,angle(wa),wheelRpm,val(cx,50),val(cy,50),val(rad,35));
    runOnUiThread(()->metrics.setText(out));
  }}catch(Exception ignored){}finally{if(im!=null)im.close();}if(running)handler.postDelayed(this,100);}};
  private String angle(double a){return Double.isNaN(a)?"sin objetivo estable":String.format(Locale.US,"%.1f°",Math.toDegrees(a));}
  private double peak(Bitmap b,double cx,double cy,double radius,double tolerance){
    if(radius<=0||tolerance<=0)return Double.NaN;int best=-1;double bestScore=0;
    for(int deg=0;deg<360;deg+=2){double a=Math.toRadians(deg),score=0;int n=0;
      for(double rr=radius-tolerance;rr<=radius+tolerance;rr+=Math.max(1,tolerance/2)){
        int px=(int)Math.round(cx+Math.cos(a)*rr),py=(int)Math.round(cy+Math.sin(a)*rr);
        if(px<0||py<0||px>=sw||py>=sh||px>=b.getWidth())continue;
        int c=b.getPixel(px,py),red=Color.red(c),green=Color.green(c),blue=Color.blue(c);
        int bright=(red+green+blue)/3;int saturation=Math.max(red,Math.max(green,blue))-Math.min(red,Math.min(green,blue));
        score+=Math.max(0,bright-95)*(1.0-Math.min(1,saturation/255.0));n++;
      }
      if(n>0){score/=n;if(score>bestScore){bestScore=score;best=deg;}}
    }
    return best<0||bestScore<12?Double.NaN:Math.toRadians(best);
  }
  private double updateRpm(double prev,double curr,double dt,double smooth){
    if(Double.isNaN(prev)||Double.isNaN(curr)||dt<=0)return smooth;
    double d=curr-prev;while(d>Math.PI)d-=2*Math.PI;while(d< -Math.PI)d+=2*Math.PI;
    double rpm=d/dt*60/(2*Math.PI);if(Math.abs(rpm)>300)return smooth;
    return smooth==0?rpm:smooth*0.65+rpm*0.35;
  }
  private void refresh(String s){state.setText("Estado: "+s);}
  private void stopCapture(){running=false;if(handler!=null)handler.removeCallbacks(loop);if(virtualDisplay!=null){virtualDisplay.release();virtualDisplay=null;}if(reader!=null){reader.close();reader=null;}if(projection!=null){projection.stop();projection=null;}if(state!=null)refresh("detenido");}
  @Override protected void onDestroy(){stopCapture();super.onDestroy();}
}