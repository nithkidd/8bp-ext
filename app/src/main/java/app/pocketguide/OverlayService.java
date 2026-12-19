package app.pocketguide;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.*;
import android.os.*;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.*;
import android.widget.*;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import app.pocketguide.Geometry.*;

public class OverlayService extends Service {
    public static volatile boolean running;
    WindowManager windows; GuideView guide; LinearLayout panel; TextView status; Button play;
    WindowManager.LayoutParams guideParams,panelParams;
    MediaProjection projection;VirtualDisplay display;volatile ImageReader reader;
    Handler main=new Handler(Looper.getMainLooper()),worker;HandlerThread thread;
    record ScanRequest(int token,long after,long readyAfter,Table bounds,Table widget) {}
    Image heldFrame;ScanRequest heldRequest; // Accessed only on the analysis thread.
    final AtomicReference<ScanRequest> pendingScan=new AtomicReference<>();
    volatile boolean closed;int scanToken;Runnable scanTimeout;
    MediaProjection.Callback projectionCallback;
    int screenW,screenH;boolean editing=false,compact=false,scanning=false;
    Table table;Ball cue;V aim,firstCorner;List<Ball> balls=new ArrayList<>();
    double radius=0;String mode="Aim";int selected=-1; boolean calibrated=false;
    Spin spin=Spin.NONE;Table spinWidget;V spinCorner;AlertDialog spinDialog;
    int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null || "stop".equals(intent.getAction())){remember("Session stopped.");stopSelf();return START_NOT_STICKY;}
        if(running)return START_NOT_STICKY;
        try{
            if(!Settings.canDrawOverlays(this))throw new IllegalStateException("Overlay access is required.");
            NotificationManager nm=getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("session","Screen guide session",NotificationManager.IMPORTANCE_LOW));
            PendingIntent stop=PendingIntent.getService(this,0,new Intent(this,OverlayService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
            PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
            Notification notification=new Notification.Builder(this,"session").setSmallIcon(app.pocketguide.R.drawable.ic_app)
                    .setContentTitle("Pocket Guide is running").setContentText("Screen scanning on request. Tap Stop to end sharing.")
                    .setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"Stop",stop).build()).build();
            startForeground(10,notification);
            windows=getSystemService(WindowManager.class);DisplayMetrics dm=new DisplayMetrics();windows.getDefaultDisplay().getRealMetrics(dm);
            screenW=dm.widthPixels;screenH=dm.heightPixels;
            radius=screenW/95.0;
            thread=new HandlerThread("screen-analysis");thread.start();worker=new Handler(thread.getLooper());
            MediaProjectionManager manager=getSystemService(MediaProjectionManager.class);
            Intent data=Build.VERSION.SDK_INT>=33?intent.getParcelableExtra("data",Intent.class):intent.getParcelableExtra("data");
            projection=manager.getMediaProjection(intent.getIntExtra("code",Activity.RESULT_CANCELED),data);
            projectionCallback=new MediaProjection.Callback(){
                @Override public void onStop(){if(!closed){remember("Screen sharing ended. Start a new session to continue.");stopSelf();}}
                @Override public void onCapturedContentResize(int width,int height){if(!closed)resizeCapture(width,height);}
            };
            projection.registerCallback(projectionCallback,main);
            reader=ImageReader.newInstance(screenW,screenH,PixelFormat.RGBA_8888,3);
            reader.setOnImageAvailableListener(this::frame,worker);
            display=projection.createVirtualDisplay("PocketGuide",screenW,screenH,dm.densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader.getSurface(),null,worker);
            loadTable();createWindows();running=true;remember("Session running.");
        }catch(Exception e){android.util.Log.e("PocketGuide","Could not start capture",e);remember("Could not start: "+e.getClass().getSimpleName()+". Grant screen sharing again from Start overlay.");stopSelf();}
        return START_NOT_STICKY;
    }
    void remember(String message){getSharedPreferences("guide",0).edit().putString("status",message).apply();}
    void loadTable(){
        android.content.SharedPreferences p=getSharedPreferences("guide",0);
        float aspect=p.getFloat("aspect",0);
        if(Math.abs(aspect-screenW/(float)screenH)<.04 && p.contains("left")){
            table=new Table(p.getFloat("left",0)*screenW,p.getFloat("top",0)*screenH,p.getFloat("right",1)*screenW,p.getFloat("bottom",1)*screenH);calibrated=true;
        }
        if(Math.abs(p.getFloat("spinAspect",0)-screenW/(float)screenH)<.04 && p.contains("spinLeft"))
            spinWidget=new Table(p.getFloat("spinLeft",0)*screenW,p.getFloat("spinTop",0)*screenH,p.getFloat("spinRight",1)*screenW,p.getFloat("spinBottom",1)*screenH);
    }
    void saveTable(){getSharedPreferences("guide",0).edit().putFloat("aspect",screenW/(float)screenH)
        .putFloat("left",(float)table.left()/screenW).putFloat("right",(float)table.right()/screenW)
        .putFloat("top",(float)table.top()/screenH).putFloat("bottom",(float)table.bottom()/screenH).apply();}
    WindowManager.LayoutParams params(int w,int h,int flags){
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(w,h,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags|WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,PixelFormat.TRANSLUCENT);
        // Coordinates are absolute screen pixels, including in RTL locales.
        p.gravity=Gravity.TOP|Gravity.LEFT;
        if(Build.VERSION.SDK_INT>=28)p.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        return p;
    }
    void createWindows(){
        guide=new GuideView();guideParams=params(-1,-1,WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);guideParams.alpha=.75f;windows.addView(guide,guideParams);
        panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(8),dp(3),dp(8),dp(3));
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xf5101c28);bg.setCornerRadius(dp(14));panel.setBackground(bg);
        panelParams=params(Math.min(screenW-dp(32),dp(760)),-2,0);panelParams.x=dp(16);panelParams.y=dp(8);
        rebuildPanel();windows.addView(panel,panelParams);
        info("Open the game. Scan stationary balls. Drag GUIDE to move this panel.");
    }
    Button action(String title,Runnable run){Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextSize(12);b.setMinWidth(dp(54));b.setMinimumWidth(dp(54));b.setMinHeight(dp(48));b.setTextColor(MainActivity.TEXT);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff284252));b.setOnClickListener(v->run.run());return b;}
    void rebuildPanel(){
        panel.removeAllViews();
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);
        TextView grip=new TextView(this);grip.setText("GUIDE (drag)");grip.setTextColor(MainActivity.ACCENT);grip.setTextSize(13);grip.setPadding(dp(8),dp(6),dp(12),dp(6));grip.setContentDescription("Drag to move floating controls");
        grip.setOnTouchListener(new View.OnTouchListener(){float x,y;int px,py;
            public boolean onTouch(View v,MotionEvent e){if(e.getAction()==0){x=e.getRawX();y=e.getRawY();px=panelParams.x;py=panelParams.y;}
                if(e.getAction()==2){panelParams.x=Math.max(0,Math.min(screenW-panel.getWidth(),px+(int)(e.getRawX()-x)));panelParams.y=Math.max(0,Math.min(screenH-panel.getHeight(),py+(int)(e.getRawY()-y)));windows.updateViewLayout(panel,panelParams);}if(e.getAction()==MotionEvent.ACTION_UP)v.performClick();return true;}});
        top.addView(grip);status=new TextView(this);status.setTextColor(MainActivity.TEXT);status.setTextSize(12);status.setMaxLines(2);top.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        top.addView(action(compact?"Expand":"Hide",()->{compact=!compact;panelParams.width=compact?dp(240):Math.min(screenW-dp(32),dp(760));rebuildPanel();windows.updateViewLayout(panel,panelParams);info(compact?"Guide active":"Choose a control below.");}));
        panel.addView(top);
        if(compact)return;
        HorizontalScrollView scroll=new HorizontalScrollView(this);LinearLayout row=new LinearLayout(this);scroll.addView(row);
        row.addView(action("Scan",this::scan));
        play=action(editing?"Play":"Edit",()->setEditing(!editing));row.addView(play);
        row.addView(action("Spin",this::showSpin));
        row.addView(action("Read spin",()->{if(scanning)return;setEditing(true);mode="Spin widget";spinCorner=null;info("Tap top-left, then bottom-right of the white spin indicator. Include its full circle.");}));
        for(String name:new String[]{"Table","Cue","Aim","Ball","Remove"})row.addView(action(name,()->{
            if(scanning)return;setEditing(true);mode=name;firstCorner=null;
            info(switch(name){case "Table"->"Tap the top-left, then bottom-right inside edges of the felt.";case "Cue"->"Tap or drag the cue-ball center.";case "Ball"->"Tap to add a ball; drag a ring to move it.";case "Remove"->"Tap an incorrect ball ring to remove it.";default->"Drag from the cue toward your intended shot direction.";});guide.invalidate();
        }));
        row.addView(action("Size -",()->resize(.92)));row.addView(action("Size +",()->resize(1.08)));
        row.addView(action("Reset",()->{mode="Aim";firstCorner=null;spinCorner=null;selected=-1;balls.clear();cue=null;aim=null;table=null;calibrated=false;spin=Spin.NONE;spinWidget=null;getSharedPreferences("guide",0).edit().remove("left").remove("spinLeft").apply();guide.invalidate();info("Cleared. Scan or calibrate your table again.");}));
        row.addView(action("Stop",this::stopSelf));panel.addView(scroll);
    }
    void info(String message){android.util.Log.d("PocketGuide",message);if(status!=null)status.setText(message);}
    void setEditing(boolean enabled){
        if(scanning)return;editing=enabled;
        if(enabled)guideParams.flags&=~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;else guideParams.flags|=WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        windows.updateViewLayout(guide,guideParams);if(play!=null)play.setText(enabled?"Play":"Edit");guide.invalidate();
        info(enabled?"Editing: table touches adjust the guide.":"Play: touches pass through. Scan again after each shot.");
    }
    void resize(double factor){radius=Math.max(screenW/220.0,Math.min(screenW/35.0,radius*factor));
        for(int i=0;i<balls.size();i++){Ball b=balls.get(i);balls.set(i,new Ball(b.center(),radius,b.label(),b.color(),b.confidence()));}
        if(cue!=null)cue=new Ball(cue.center(),radius,"Cue",MainActivity.TEXT,1);guide.invalidate();info("Ball radius: "+Math.round(radius)+" px. Match the rings to the balls.");}

    String spinLabel(){return String.format(java.util.Locale.US,"Side %+.2f  Follow/draw %+.2f",spin.side(),spin.follow());}
    void showSpin(){
        if(scanning)return;
        Spin previous=spin;final SeekBar[] sliders=new SeekBar[2];
        LinearLayout content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(24),dp(8),dp(24),dp(8));
        TextView readout=new TextView(this);readout.setTextColor(Color.WHITE);readout.setText(spinLabel());readout.setTextSize(16);content.addView(readout);
        TextView hint=new TextView(this);hint.setText("Match the red marker to the game's spin. Top = follow; bottom = draw. Spin paths are approximate; shot speed is not modeled.");hint.setTextColor(0xffc4d4df);content.addView(hint);
        View pad=new View(this){Paint p=new Paint(3);
            @Override protected void onDraw(Canvas c){float cx=getWidth()/2f,cy=getHeight()/2f,r=Math.min(cx,cy)-dp(16);p.setColor(0xffedf3f4);c.drawCircle(cx,cy,r,p);p.setColor(0xff788995);p.setStrokeWidth(dp(1));c.drawLine(cx-r,cy,cx+r,cy,p);c.drawLine(cx,cy-r,cx,cy+r,p);p.setColor(0xffe34e61);c.drawCircle(cx+(float)spin.side()*r*.8f,cy-(float)spin.follow()*r*.8f,dp(8),p);}
            @Override public boolean onTouchEvent(MotionEvent e){float r=Math.min(getWidth(),getHeight())/2f-dp(16);double x=(e.getX()-getWidth()/2f)/(r*.8),y=(getHeight()/2f-e.getY())/(r*.8),n=Math.hypot(x,y);if(n>1){x/=n;y/=n;}spin=new Spin(x,y);if(sliders[0]!=null)sliders[0].setProgress(100+(int)(spin.side()*100));if(sliders[1]!=null)sliders[1].setProgress(100+(int)(spin.follow()*100));readout.setText(spinLabel());invalidate();guide.invalidate();if(e.getAction()==1)performClick();return true;}
            @Override public boolean performClick(){super.performClick();return true;}
        };
        pad.setContentDescription("Spin pad. Top is follow, bottom draw, left and right apply side spin.");content.addView(pad,new LinearLayout.LayoutParams(-1,dp(176)));
        // Accessible alternatives to the two-dimensional pad.
        for(boolean side:new boolean[]{true,false}){
            TextView label=new TextView(this);label.setText(side?"Left / right spin":"Draw / follow");label.setTextColor(Color.WHITE);content.addView(label);
            SeekBar bar=new SeekBar(this);sliders[side?0:1]=bar;bar.setMax(200);bar.setProgress(100+(int)((side?spin.side():spin.follow())*100));bar.setContentDescription(side?"Left to right side spin":"Draw to follow spin");
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}public void onProgressChanged(SeekBar s,int value,boolean user){if(user){spin=side?new Spin((value-100)/100.0,spin.follow()):new Spin(spin.side(),(value-100)/100.0);readout.setText(spinLabel());pad.invalidate();guide.invalidate();}}});content.addView(bar);
        }
        ScrollView scroll=new ScrollView(this);scroll.addView(content);
        spinDialog=new AlertDialog.Builder(this,android.R.style.Theme_Material_Dialog_Alert).setTitle("Spin - estimated response").setView(scroll)
            .setPositiveButton("Apply",(d,w)->{info(spinLabel()+" | approximate");guide.invalidate();})
            .setNeutralButton("Center",(d,w)->{spin=Spin.NONE;guide.invalidate();info("Spin centered.");})
            .setNegativeButton("Cancel",(d,w)->{spin=previous;guide.invalidate();}).create();
        spinDialog.setOnCancelListener(d->{spin=previous;guide.invalidate();});
        spinDialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);spinDialog.show();
    }

    void scan(){
        if(scanning || closed)return;
        scanning=true;int token=++scanToken;long now=System.nanoTime();
        ScanRequest request=new ScanRequest(token,now,now+350_000_000L,calibrated?table:null,spinWidget);
        pendingScan.set(request);
        info("Scanning...");guide.setVisibility(View.INVISIBLE);panel.setVisibility(View.INVISIBLE);
        // Keep the newest hidden frame during settling: a stationary screen may
        // produce no further frames after the overlays have disappeared.
        worker.postDelayed(()->{
            if(heldRequest!=request)return;
            Image image=heldFrame;ScanRequest held=heldRequest;heldFrame=null;heldRequest=null;
            if(image!=null)analyze(image,held);
        },350);
        scanTimeout=()->{if(scanning && !closed && token==scanToken)finishScan("No screen frame received. Stop and start screen sharing again.");};
        main.postDelayed(scanTimeout,4500);
    }
    void finishScan(String message){
        scanning=false;scanToken++;pendingScan.set(null);
        if(scanTimeout!=null){main.removeCallbacks(scanTimeout);scanTimeout=null;}
        if(closed)return;
        guide.setVisibility(View.VISIBLE);panel.setVisibility(View.VISIBLE);setEditing(true);guide.invalidate();info(message);
    }
    void clearHeldFrame(){if(heldFrame!=null)heldFrame.close();heldFrame=null;heldRequest=null;}
    void frame(ImageReader source){
        if(closed || source!=reader)return;
        try {
            Image image=source.acquireLatestImage();if(image==null)return;
            ScanRequest request=pendingScan.get();
            if(request==null || image.getTimestamp()<request.after()){image.close();return;}
            if(System.nanoTime()<request.readyAfter()){
                clearHeldFrame();heldFrame=image;heldRequest=request;return;
            }
            clearHeldFrame();analyze(image,request);
        }catch(Exception e){
            ScanRequest failed=pendingScan.getAndSet(null);scanFailed(failed,e);
        }
    }
    void scanFailed(ScanRequest failed,Exception e){
        if(failed!=null)main.post(()->{if(!closed && scanning && failed.token()==scanToken)finishScan("Scan failed. Stop and restart sharing: "+e.getClass().getSimpleName());});
    }
    void analyze(Image captured,ScanRequest active){
        try(Image image=captured){
            if(closed || active==null || !pendingScan.compareAndSet(active,null))return;
            Image.Plane plane=image.getPlanes()[0];int stride=plane.getPixelStride(),row=plane.getRowStride();ByteBuffer buffer=plane.getBuffer();
            int w=Math.min(640,image.getWidth()),h=Math.max(1,(int)Math.round(image.getHeight()*w/(double)image.getWidth()));int[] pixels=new int[w*h];
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                int sx=x*image.getWidth()/w,sy=y*image.getHeight()/h,pos=buffer.position()+sy*row+sx*stride;
                pixels[y*w+x]=0xff000000|((buffer.get(pos)&255)<<16)|((buffer.get(pos+1)&255)<<8)|(buffer.get(pos+2)&255);
            }
            double scale=w/(double)image.getWidth();Table bounds=active.bounds()==null?null:scaled(active.bounds(),scale);
            Vision.Result result=Vision.detect(pixels,w,h,bounds);
            Table sw=active.widget()==null?null:scaled(active.widget(),scale);
            Spin detectedSpin=SpinReader.read(pixels,w,h,sw);
            main.post(()->{
                if(closed || !scanning || active.token()!=scanToken)return;
                if(result.table()==null){balls.clear();cue=null;aim=null;finishScan(result.message());return;}
                Table t=result.table();table=new Table(t.left()/scale,t.top()/scale,t.right()/scale,t.bottom()/scale);
                balls.clear();cue=null;aim=null;double sum=0;int n=0;
                for(Ball b:result.balls()){
                    Ball converted=new Ball(new V(b.center().x()/scale,b.center().y()/scale),b.radius()/scale,b.label(),b.color(),b.confidence());
                    if("Cue".equals(b.label())){if(cue==null || b.confidence()>cue.confidence())cue=converted;}
                    else balls.add(converted);sum+=converted.radius();n++;
                }
                if(n>0)radius=sum/n;
                if(cue!=null)aim=cue.center().add(new V(table.width()*.25,0));
                String spinMessage="";
                if(sw!=null){spin=detectedSpin==null?Spin.NONE:detectedSpin;spinMessage=detectedSpin==null?" Spin unread; centered. Set it manually.":" Spin read: "+spinLabel();}
                finishScan(result.message()+(cue==null?" Set Cue manually.":" Set Aim, then Play.")+spinMessage);
            });
        }catch(Exception e){
            scanFailed(active,e);
        }
    }
    static Table scaled(Table t,double scale){return new Table(t.left()*scale,t.top()*scale,t.right()*scale,t.bottom()*scale);}
    /* Editor and rendered paths share full-display pixel coordinates. */

    class GuideView extends View {
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);V finger;
        GuideView(){super(OverlayService.this);setLayerType(View.LAYER_TYPE_SOFTWARE,null);setContentDescription("Aiming guide editor. Use the floating buttons to choose what to place.");}
        void line(Canvas c,V a,V b,int color,int kind){p.setColor(color);p.setStrokeWidth(dp(1.5f));p.setStyle(Paint.Style.STROKE);
            p.setPathEffect(kind==0?null:new DashPathEffect(kind==1?new float[]{dp(8),dp(5)}:new float[]{dp(2),dp(5)},0));
            c.drawLine((float)a.x(),(float)a.y(),(float)b.x(),(float)b.y(),p);p.setPathEffect(null);p.setStyle(Paint.Style.FILL);}
        void label(Canvas c,String s,float x,float y,int color){p.setTextSize(dp(12));p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));p.setColor(0xdd101c28);c.drawRoundRect(x-dp(4),y-dp(13),x+p.measureText(s)+dp(5),y+dp(5),dp(4),dp(4),p);p.setColor(color);c.drawText(s,x,y,p);}
        void ring(Canvas c,Ball b,String label){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1.5f));p.setColor(b.color());c.drawCircle((float)b.center().x(),(float)b.center().y(),(float)b.radius()+dp(2),p);p.setStyle(Paint.Style.FILL);
            if(editing)label(c,label,(float)b.center().x()+dp(12),(float)b.center().y()-dp(12),b.color());}
        @Override protected void onDraw(Canvas c){super.onDraw(c);
            if(table==null){if(editing)label(c,"Scan a stationary table, or use Table to mark its corners.",dp(28),getHeight()-dp(32),MainActivity.TEXT);}
            else{
                if(editing){p.setColor(MainActivity.ACCENT);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1));c.drawRect((float)table.left(),(float)table.top(),(float)table.right(),(float)table.bottom(),p);p.setStyle(Paint.Style.FILL);}
                if(cue!=null && aim!=null){
                    Prediction result=Geometry.predict(table,cue,aim,balls,3,spin);
                    for(Segment s:result.segments())line(c,s.from(),s.to(),s.kind()==0?Color.WHITE:s.kind()==1?MainActivity.ACCENT:0xffffc57a,s.kind());
                    if(result.contact()!=null){p.setStyle(Paint.Style.STROKE);p.setColor(Color.WHITE);c.drawCircle((float)result.contact().x(),(float)result.contact().y(),(float)cue.radius(),p);p.setStyle(Paint.Style.FILL);}
                }
                for(int i=0;i<balls.size();i++){
                    Ball b=balls.get(i);String range=cue==null?"":String.format(java.util.Locale.US," | %.1fD",b.center().sub(cue.center()).length()/(cue.radius()*2));
                    ring(c,b,(i+1)+" "+b.label()+range+" | "+Math.round(b.confidence()*100)+"%");
                }
                if(cue!=null)ring(c,cue,"Cue");
                if(editing)label(c,"EDIT / "+mode+" | D = cue-ball diameters | "+spinLabel()+" (approx.)",dp(24),getHeight()-dp(22),MainActivity.TEXT);
            }
            if(editing && spinWidget!=null){p.setStyle(Paint.Style.STROKE);p.setColor(0xffe34e61);c.drawRect((float)spinWidget.left(),(float)spinWidget.top(),(float)spinWidget.right(),(float)spinWidget.bottom(),p);p.setStyle(Paint.Style.FILL);}
            if(spinCorner!=null){p.setColor(0xffe34e61);c.drawCircle((float)spinCorner.x(),(float)spinCorner.y(),dp(6),p);}
            if(firstCorner!=null){p.setColor(MainActivity.ACCENT);c.drawCircle((float)firstCorner.x(),(float)firstCorner.y(),dp(7),p);}
            if(finger!=null && editing){p.setColor(Color.WHITE);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1));c.drawCircle((float)finger.x(),(float)finger.y(),dp(22),p);p.setStyle(Paint.Style.FILL);}
        }
        int nearest(V pos){int index=-1;double best=Math.max(dp(24),radius*2.5);for(int i=0;i<balls.size();i++){double d=balls.get(i).center().sub(pos).length();if(d<best){best=d;index=i;}}return index;}
        @Override public boolean onTouchEvent(MotionEvent e){
            if(!editing || scanning)return false;
            V pos=new V(e.getX(),e.getY());boolean down=e.getAction()==MotionEvent.ACTION_DOWN,up=e.getAction()==MotionEvent.ACTION_UP;
            finger=up?null:pos;
            if(mode.equals("Spin widget")){
                if(up){if(spinCorner==null){spinCorner=pos;info("Now tap the bottom-right of the full spin indicator circle.");}
                    else if(pos.x()>spinCorner.x()+dp(8)&&pos.y()>spinCorner.y()+dp(8)){
                        spinWidget=new Table(spinCorner.x(),spinCorner.y(),pos.x(),pos.y());spinCorner=null;mode="Aim";
                        getSharedPreferences("guide",0).edit().putFloat("spinAspect",screenW/(float)screenH).putFloat("spinLeft",(float)spinWidget.left()/screenW).putFloat("spinTop",(float)spinWidget.top()/screenH).putFloat("spinRight",(float)spinWidget.right()/screenW).putFloat("spinBottom",(float)spinWidget.bottom()/screenH).apply();
                        info("Spin region saved. Scan to read its red marker. Recalibrate if the widget moves.");
                    }else info("Choose a bottom-right point below and right of the first point.");}
            }else if(mode.equals("Table")){
                if(up){if(firstCorner==null){firstCorner=pos;info("Now tap the bottom-right inside edge of the felt.");}
                    else if(pos.x()>firstCorner.x()+dp(100) && pos.y()>firstCorner.y()+dp(50)){
                        table=new Table(firstCorner.x(),firstCorner.y(),pos.x(),pos.y());calibrated=true;saveTable();firstCorner=null;balls.clear();cue=null;aim=null;mode="Aim";info("Table saved. Scan to detect balls within these bounds.");
                    }else info("Choose a bottom-right corner below and to the right of the first point.");}
            }else if(table==null){info("Scan or set the table first.");}
            else if(table.contains(pos)){
                if(mode.equals("Cue")){
                    if(down){selected=nearest(pos);if(selected>=0)balls.remove(selected);}
                    cue=new Ball(pos,radius,"Cue",Color.WHITE,1);if(aim==null)aim=pos.add(new V(table.width()/4,0));
                }else if(mode.equals("Aim")){if(cue==null)info("Use Cue to place the cue-ball center first.");else aim=pos;}
                else if(mode.equals("Ball")){
                    if(down){selected=nearest(pos);if(selected<0&&balls.size()<15){balls.add(new Ball(pos,radius,"Manual",MainActivity.ACCENT,1));selected=balls.size()-1;}}
                    if(selected>=0 && selected<balls.size()){Ball b=balls.get(selected);balls.set(selected,new Ball(pos,b.radius(),b.label(),b.color(),b.confidence()));}
                }else if(mode.equals("Remove")&&up){int i=nearest(pos);if(i>=0)balls.remove(i);}
            }
            invalidate();if(up)performClick();return true;
        }
        @Override public boolean performClick(){super.performClick();return true;}
    }
    void resizeCapture(int width,int height){
        if(closed || display==null || width<=0 || height<=0 || (width==screenW && height==screenH))return;
        try{
            scanning=false;scanToken++;pendingScan.set(null);
            if(scanTimeout!=null){main.removeCallbacks(scanTimeout);scanTimeout=null;}
            ImageReader previous=reader;
            ImageReader replacement=ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,3);
            reader=replacement;
            replacement.setOnImageAvailableListener(this::frame,worker);
            display.setSurface(null);display.resize(width,height,getResources().getConfiguration().densityDpi);display.setSurface(replacement.getSurface());
            previous.setOnImageAvailableListener(null,null);
            worker.post(()->{clearHeldFrame();previous.close();});
            screenW=width;screenH=height;radius=width/95.0;
            table=null;calibrated=false;spinWidget=null;spin=Spin.NONE;balls.clear();cue=null;aim=null;firstCorner=null;spinCorner=null;mode="Aim";loadTable();
            if(spinDialog!=null)spinDialog.dismiss();
            if(panel!=null){
                panelParams.width=compact?Math.min(width,dp(240)):Math.min(width-dp(32),dp(760));
                panelParams.x=Math.max(0,Math.min(panelParams.x,width-panelParams.width));panelParams.y=dp(8);
                windows.updateViewLayout(panel,panelParams);guide.setVisibility(View.VISIBLE);panel.setVisibility(View.VISIBLE);setEditing(false);
                info("Display changed. Scan the stationary table again.");guide.invalidate();
            }
        }catch(Exception e){remember("Could not resize sharing. Start a new session.");stopSelf();}
    }
    @Override public void onConfigurationChanged(Configuration c){
        super.onConfigurationChanged(c);
        if(windows!=null){DisplayMetrics dm=new DisplayMetrics();windows.getDefaultDisplay().getRealMetrics(dm);resizeCapture(dm.widthPixels,dm.heightPixels);}
    }
    @Override public void onDestroy(){closed=true;running=false;pendingScan.set(null);main.removeCallbacksAndMessages(null);
        if(spinDialog!=null)spinDialog.dismiss();
        if(display!=null)display.release();
        if(projection!=null){if(projectionCallback!=null)projection.unregisterCallback(projectionCallback);projection.stop();}
        if(reader!=null)reader.setOnImageAvailableListener(null,null);
        // Close the reader on its own queue after any in-flight image has been released.
        if(worker!=null)worker.post(()->{clearHeldFrame();if(reader!=null)reader.close();thread.quitSafely();});
        else if(reader!=null)reader.close();
        if(windows!=null){if(guide!=null&&guide.isAttachedToWindow())windows.removeView(guide);if(panel!=null&&panel.isAttachedToWindow())windows.removeView(panel);}
        if("Session running.".equals(getSharedPreferences("guide",0).getString("status","")))remember("Session stopped.");
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}
