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
    WindowManager windows; GuideView guide; LinearLayout panel; TextView status; Button play,liveButton;
    WindowManager.LayoutParams guideParams,panelParams;
    MediaProjection projection;VirtualDisplay display;volatile ImageReader reader;
    Handler main=new Handler(Looper.getMainLooper()),worker;HandlerThread thread;
    record ScanRequest(int token,long after,long readyAfter,Table bounds,Table widget) {}
    Image heldFrame;ScanRequest heldRequest; // Accessed only on the analysis thread.
    final AtomicReference<ScanRequest> pendingScan=new AtomicReference<>();
    volatile boolean closed;int scanToken;Runnable scanTimeout;
    MediaProjection.Callback projectionCallback;
    final LiveAnalysis liveAnalyzer=new LiveAnalysis();
    LiveAnalysis.Scene scene;double sceneScale=1;boolean live=true,menuOpen;long lastFrameAt;String lastInfo="";
    final Runnable liveLoop=this::liveTick;
    void liveTick(){
        if(closed)return;
        if(live&&!editing&&!menuOpen&&(spinDialog==null||!spinDialog.isShowing())&&!scanning)scan();
        else if(live)scheduleLive(180);
    }
    void scheduleLive(long delay){main.removeCallbacks(liveLoop);if(!closed&&live)main.postDelayed(liveLoop,delay);}
    void cancelScan(){
        scanning=false;scanToken++;pendingScan.set(null);
        if(scanTimeout!=null){main.removeCallbacks(scanTimeout);scanTimeout=null;}
        if(guide!=null)guide.setVisibility(View.VISIBLE);
        if(worker!=null)worker.post(this::clearHeldFrame);
    }
    void toggleLive(){live=!live;cancelScan();if(liveButton!=null)liveButton.setText(live?"Pause":"Live");info(live?"LIVE | Looking for the table":"PAUSED | Current positions frozen");if(live)scheduleLive(0);else main.removeCallbacks(liveLoop);}

    int screenW,screenH;boolean editing=false,compact=true,scanning=false;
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
            Notification notification=new Notification.Builder(this,"session").setSmallIcon(app.pocketguide.R.drawable.ic_notification)
                    .setContentTitle("8bp-EXT is running").setContentText("Live screen analysis. Tap Stop to end sharing.")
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
            loadTable();createWindows();running=true;remember("Session running.");scheduleLive(300);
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
        guide=new GuideView();guideParams=params(-1,-1,WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);guideParams.alpha=.79f;windows.addView(guide,guideParams);
        panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(8),dp(3),dp(8),dp(3));
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xf5101c28);bg.setCornerRadius(dp(14));panel.setBackground(bg);
        panelParams=params(dp(56),-2,0);panelParams.x=dp(16);panelParams.y=safeTop();
        rebuildPanel();windows.addView(panel,panelParams);
        info("LIVE | Open your table. Aim, spin and power update automatically.");
    }
    Button action(String title,Runnable run){Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextSize(12);b.setMinWidth(dp(54));b.setMinimumWidth(dp(54));b.setMinHeight(dp(48));b.setTextColor(MainActivity.TEXT);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff284252));b.setOnClickListener(v->run.run());return b;}
    int safeTop(){
        if(Build.VERSION.SDK_INT>=30)return windows.getCurrentWindowMetrics().getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()|WindowInsets.Type.displayCutout()).top+dp(8);
        int resource=getResources().getIdentifier("status_bar_height","dimen","android");return (resource==0?dp(24):getResources().getDimensionPixelSize(resource))+dp(8);
    }
    void collapse(boolean value){
        compact=value;panelParams.width=compact?dp(56):Math.min(screenW-dp(24),dp(560));
        panelParams.x=Math.max(0,Math.min(panelParams.x,screenW-panelParams.width));rebuildPanel();windows.updateViewLayout(panel,panelParams);
    }
    void rebuildPanel(){
        panel.removeAllViews();
        if(compact){
            status=null;play=null;liveButton=null;panel.setPadding(0,0,0,0);panel.setBackgroundColor(Color.TRANSPARENT);
            ImageButton icon=new ImageButton(this);icon.setImageResource(R.drawable.ic_app);icon.setScaleType(ImageView.ScaleType.FIT_CENTER);icon.setPadding(0,0,0,0);icon.setBackgroundColor(Color.TRANSPARENT);icon.setContentDescription("Expand 8bp-EXT controls");icon.setOnClickListener(v->collapse(false));
            icon.setOnTouchListener(new View.OnTouchListener(){float x,y;int px,py;boolean dragged;
                public boolean onTouch(View v,MotionEvent e){
                    if(e.getAction()==MotionEvent.ACTION_DOWN){x=e.getRawX();y=e.getRawY();px=panelParams.x;py=panelParams.y;dragged=false;return true;}
                    if(e.getAction()==MotionEvent.ACTION_MOVE){if(Math.hypot(e.getRawX()-x,e.getRawY()-y)>dp(6))dragged=true;if(dragged){panelParams.x=Math.max(0,Math.min(screenW-dp(56),px+(int)(e.getRawX()-x)));panelParams.y=Math.max(safeTop(),Math.min(screenH-dp(56),py+(int)(e.getRawY()-y)));windows.updateViewLayout(panel,panelParams);}return true;}
                    if(e.getAction()==MotionEvent.ACTION_UP){if(!dragged)v.performClick();return true;}return true;
                }});
            panel.addView(icon,new LinearLayout.LayoutParams(dp(56),dp(56)));return;
        }
        panel.setPadding(dp(8),dp(3),dp(8),dp(3));GradientDrawable background=new GradientDrawable();background.setColor(0xf507111f);background.setCornerRadius(dp(16));background.setStroke(dp(1),0xff294451);panel.setBackground(background);
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);
        TextView grip=new TextView(this);grip.setText("8bp-EXT");grip.setTextColor(MainActivity.ACCENT);grip.setTypeface(Typeface.create(Typeface.DEFAULT,Typeface.BOLD));grip.setTextSize(13);grip.setMinHeight(dp(48));grip.setGravity(Gravity.CENTER);grip.setPadding(dp(8),0,dp(12),0);grip.setContentDescription("Drag floating controls");
        grip.setOnTouchListener(new View.OnTouchListener(){float x,y;int px,py;
            public boolean onTouch(View v,MotionEvent e){
                if(e.getAction()==MotionEvent.ACTION_DOWN){x=e.getRawX();y=e.getRawY();px=panelParams.x;py=panelParams.y;}
                if(e.getAction()==MotionEvent.ACTION_MOVE){panelParams.x=Math.max(0,Math.min(screenW-panel.getWidth(),px+(int)(e.getRawX()-x)));panelParams.y=Math.max(safeTop(),Math.min(screenH-panel.getHeight(),py+(int)(e.getRawY()-y)));windows.updateViewLayout(panel,panelParams);}
                if(e.getAction()==MotionEvent.ACTION_UP)v.performClick();return true;
            }});
        top.addView(grip);status=new TextView(this);status.setTextColor(MainActivity.TEXT);status.setTextSize(12);status.setMaxLines(2);status.setText(lastInfo);status.setVisibility(compact?View.GONE:View.VISIBLE);top.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        play=action(editing?"Play":"Edit",()->setEditing(!editing));top.addView(play);
        liveButton=action(live?"Pause":"Live",this::toggleLive);top.addView(liveButton);
        Button menu=action("Menu",()->{});menu.setOnClickListener(v->showMenu(menu));top.addView(menu);top.addView(action("Hide",()->collapse(true)));panel.addView(top);
    }
    void showMenu(View anchor){
        cancelScan();menuOpen=true;PopupMenu popup=new PopupMenu(this,anchor);
        String[] entries={"Scan","Table","Cue","Aim","Ball","Remove","Spin","Read spin","Size -","Size +",compact?"Expand":"Compact","Reset","Stop"};
        for(int i=0;i<entries.length;i++)popup.getMenu().add(0,i,i,entries[i]);
        popup.setOnMenuItemClickListener(item->{
            String name=entries[item.getItemId()];
            switch(name){
                case "Scan":scan();break;
                case "Spin":showSpin();break;
                case "Read spin":setEditing(true);mode="Spin widget";spinCorner=null;info("Tap the spin circle's top-left, then bottom-right.");break;
                case "Size -":resize(.92);break;case "Size +":resize(1.08);break;
                case "Compact":case "Expand":collapse(!compact);break;
                case "Reset":cancelScan();balls.clear();cue=null;aim=null;table=null;scene=null;calibrated=false;spin=Spin.NONE;spinWidget=null;firstCorner=null;spinCorner=null;mode="Aim";getSharedPreferences("guide",0).edit().remove("left").remove("spinLeft").apply();worker.post(liveAnalyzer::reset);guide.invalidate();info("LIVE | Reacquiring the table");break;
                case "Stop":stopSelf();break;
                default:setEditing(true);mode=name;firstCorner=null;info(switch(name){case "Table"->"Tap the top-left, then bottom-right inside felt edges.";case "Cue"->"Place the cue-ball center. Play returns to automatic tracking.";case "Ball"->"Tap to add a ball or drag its ring.";case "Remove"->"Tap a ball ring to remove it.";default->"Drag to adjust the manual aim direction.";});break;
            }
            return true;
        });
        popup.setOnDismissListener(p->{menuOpen=false;scheduleLive(180);});popup.show();
    }
    void info(String message){if(message.equals(lastInfo))return;lastInfo=message;if(status!=null)status.setText(message);}
    void setEditing(boolean enabled){
        cancelScan();editing=enabled;
        if(enabled)guideParams.flags&=~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;else guideParams.flags|=WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        windows.updateViewLayout(guide,guideParams);if(play!=null)play.setText(enabled?"Play":"Edit");guide.invalidate();
        info(enabled?"EDIT | Live updates paused while you make corrections.":live?"LIVE | Automatic tracking resumed. Touches pass through.":"PAUSED | Tap Live to resume automatic tracking.");if(!enabled)scheduleLive(100);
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
        TextView hint=new TextView(this);hint.setText("Match the red marker to the game's spin. Top = follow; bottom = draw. Automatic readings resume after closing this panel. Distances and spin response are estimates.");hint.setTextColor(0xffc4d4df);content.addView(hint);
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
            .setPositiveButton("Apply",(d,w)->{Spin value=spin;worker.post(()->liveAnalyzer.rememberSpin(value,System.nanoTime()));info(spinLabel()+" | approximate");guide.invalidate();})
            .setNeutralButton("Center",(d,w)->{spin=Spin.NONE;guide.invalidate();info("Spin centered.");})
            .setNegativeButton("Cancel",(d,w)->{spin=previous;guide.invalidate();}).create();
        spinDialog.setOnCancelListener(d->{spin=previous;guide.invalidate();});
        spinDialog.setOnDismissListener(d->scheduleLive(100));
        spinDialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);spinDialog.show();
    }

    void scan(){
        if(scanning || closed)return;
        scanning=true;int token=++scanToken;long now=System.nanoTime();
        ScanRequest request=new ScanRequest(token,now,now+30_000_000L,calibrated?table:null,spinWidget);
        pendingScan.set(request);
        guide.invalidate();
        // A redraw requests a fresh compositor frame without hiding the guide.
        // Colored paths plus morphology keep our own drawing out of the cue reader.
        worker.postDelayed(()->{
            if(heldRequest!=request)return;
            Image image=heldFrame;ScanRequest held=heldRequest;heldFrame=null;heldRequest=null;
            if(image!=null)analyze(image,held);
        },30);
        scanTimeout=()->{if(scanning && !closed && token==scanToken){if(SystemClock.uptimeMillis()-lastFrameAt>1000){scene=null;balls.clear();cue=null;aim=null;}finishScan("LIVE | Waiting for a screen frame");};};
        main.postDelayed(scanTimeout,1000);
    }
    void finishScan(String message){
        scanning=false;scanToken++;pendingScan.set(null);
        if(scanTimeout!=null){main.removeCallbacks(scanTimeout);scanTimeout=null;}
        if(closed)return;
        guide.setVisibility(View.VISIBLE);guide.invalidate();info(message);scheduleLive(60);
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
            main.post(()->{if(!closed&&active.token()==scanToken)guide.setVisibility(View.VISIBLE);});
            Image.Plane plane=image.getPlanes()[0];int stride=plane.getPixelStride(),row=plane.getRowStride();ByteBuffer buffer=plane.getBuffer();
            int rawWidth=image.getWidth(),rawHeight=image.getHeight(),offset=buffer.position();
            int w=Math.min(640,rawWidth),h=Math.max(1,(int)Math.round(rawHeight*w/(double)rawWidth));int[] pixels=new int[w*h];
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                int sx=x*rawWidth/w,sy=y*rawHeight/h,pos=offset+sy*row+sx*stride;
                pixels[y*w+x]=0xff000000|((buffer.get(pos)&255)<<16)|((buffer.get(pos+1)&255)<<8)|(buffer.get(pos+2)&255);
            }
            double scale=w/(double)rawWidth;Table bounds=active.bounds()==null?null:scaled(active.bounds(),scale);
            Table sw=active.widget()==null?null:scaled(active.widget(),scale);
            LiveAnalysis.Scene result=liveAnalyzer.update(pixels,w,h,bounds,sw,image.getTimestamp());
            main.post(()->{
                if(closed||!scanning||active.token()!=scanToken)return;
                scene=result;sceneScale=scale;lastFrameAt=SystemClock.uptimeMillis();
                if(result.table()==null){balls.clear();cue=null;aim=null;table=null;finishScan(result.message());return;}
                table=scaled(result.table(),1/scale);balls.clear();cue=null;aim=null;double total=0;
                for(Ball ball:result.balls()){
                    Ball converted=new Ball(ball.center().mul(1/scale),ball.radius()/scale,ball.label(),ball.color(),ball.confidence(),ball.identity());
                    if(ball==result.cue())cue=converted;else balls.add(converted);total+=converted.radius();
                }
                if(!result.balls().isEmpty())radius=total/result.balls().size();
                if(cue!=null&&result.direction()!=null)aim=cue.center().add(result.direction().mul(table.width()*.25));
                spin=result.spin();
                String details="Live guide. "+result.message();
                if(cue!=null)details+=". Cue "+Math.round((cue.center().x()-table.left())/table.width()*100)+" percent across";
                if(result.direction()!=null)details+=". Aim "+Math.round(Math.toDegrees(Math.atan2(result.direction().y(),result.direction().x())))+" degrees";
                if(result.power()!=null)details+=". Power "+Math.round(result.power()*100)+" percent";
                details+=". Spin side "+Math.round(result.spin().side()*100)+" follow "+Math.round(result.spin().follow()*100);
                guide.setContentDescription(details);if(status!=null)status.setContentDescription(details);finishScan(result.message());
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
        void line(Canvas c,V a,V b,int color,int kind){
            p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            p.setPathEffect(kind==2?new DashPathEffect(new float[]{dp(3),dp(6)},0):null);
            p.setStrokeWidth(dp(4));p.setColor(0xdd07111c);c.drawLine((float)a.x(),(float)a.y(),(float)b.x(),(float)b.y(),p);
            p.setStrokeWidth(dp(2));p.setColor(color);c.drawLine((float)a.x(),(float)a.y(),(float)b.x(),(float)b.y(),p);
            p.setPathEffect(null);p.setStyle(Paint.Style.FILL);
        }
        void label(Canvas c,String text,float x,float y,int color){p.setTextSize(dp(12));p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));p.setColor(0xee07111c);c.drawRoundRect(x-dp(5),y-dp(14),x+p.measureText(text)+dp(6),y+dp(6),dp(5),dp(5),p);p.setColor(color);c.drawText(text,x,y,p);}
        void ring(Canvas c,Ball b,String text){
            float x=(float)b.center().x(),y=(float)b.center().y(),r=(float)b.radius()+dp(5);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(2.5f));p.setColor(0xdd07111c);c.drawCircle(x,y,r,p);
            p.setStrokeWidth(dp(1.4f));p.setColor(b.color());c.drawCircle(x,y,r,p);
            p.setStyle(Paint.Style.FILL);
            if(b.identity().number()!=null&&b.identity().confidence()>=.7){
                String number=b.identity().number().toString();p.setTextSize((float)b.radius()*.95f);p.setTypeface(Typeface.create(Typeface.DEFAULT,Typeface.BOLD));p.setTextAlign(Paint.Align.CENTER);
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1));p.setColor(0xff07111f);c.drawText(number,x,y+(float)b.radius()*.32f,p);
                p.setStyle(Paint.Style.FILL);p.setColor(Color.WHITE);c.drawText(number,x,y+(float)b.radius()*.32f,p);p.setTextAlign(Paint.Align.LEFT);
            }else if(b==cue){p.setColor(Color.WHITE);c.drawCircle(x,y,dp(1.5f),p);}
            if(b.identity().kind()==BallIdentity.Kind.STRIPE){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1.5f));p.setColor(Color.WHITE);c.drawArc(x-r,y-r,x+r,y+r,65,50,false,p);c.drawArc(x-r,y-r,x+r,y+r,245,50,false,p);p.setStyle(Paint.Style.FILL);}
            if(b!=cue&&b.identity().number()==null&&!editing){p.setColor(b.color());p.setTextSize((float)b.radius());p.setTypeface(Typeface.DEFAULT);c.drawText("?",x+r+dp(2),y-r,p);}
            if(editing)label(c,text,x+r+dp(6),y-r-dp(2),b.color());
            else if(b==cue){p.setColor(0xee07111c);c.drawCircle(x-r-dp(7),y,dp(7),p);p.setColor(Color.WHITE);p.setTextSize(dp(10));p.setTypeface(Typeface.create(Typeface.DEFAULT,Typeface.BOLD));c.drawText("C",x-r-dp(10.5f),y+dp(3.5f),p);}
        }
        void traceLine(Canvas canvas,V from,V to,int color,int kind){
            V delta=to.sub(from);double length=delta.length();if(length<.5)return;V direction=delta.mul(1/length);
            double[] ranges=new double[(balls.size()+1)*2];int count=0;
            for(int index=-1;index<balls.size();index++){
                Ball ball=index<0?cue:balls.get(index);if(ball==null)continue;
                V relative=from.sub(ball.center());double radius=ball.radius()+dp(3),b=relative.dot(direction),disc=b*b-relative.dot(relative)+radius*radius;
                if(disc<0)continue;double root=Math.sqrt(disc),start=Math.max(0,-b-root),end=Math.min(length,-b+root);if(end<=start)continue;
                int at=count;while(at>0&&ranges[(at-1)*2]>start){ranges[at*2]=ranges[(at-1)*2];ranges[at*2+1]=ranges[(at-1)*2+1];at--;}
                ranges[at*2]=start;ranges[at*2+1]=end;count++;
            }
            double cursor=0;for(int i=0;i<count;i++){if(ranges[i*2]>cursor+.5)line(canvas,from.add(direction.mul(cursor)),from.add(direction.mul(ranges[i*2])),color,kind);cursor=Math.max(cursor,ranges[i*2+1]);}
            if(cursor<length-.5)line(canvas,from.add(direction.mul(cursor)),to,color,kind);
        }
        int pathColor(Ball ball){return ball.label().equals("Cue")?MainActivity.ACCENT:ball.color();}
        void drawLivePaths(Canvas c){
            if(scene==null)return;
            for(ShotPhysics.Trail trail:scene.prediction().trails()){
                List<V> points=trail.points();for(int i=1;i<points.size();i++)traceLine(c,points.get(i-1).mul(1/sceneScale),points.get(i).mul(1/sceneScale),pathColor(trail.ball()),trail.ball().label().equals("Cue")?2:0);
                if(!trail.pocketed()&&!scene.prediction().truncated()){
                    V end=trail.stop().mul(1/sceneScale);float r=(float)(trail.ball().radius()/sceneScale);
                    boolean overlaps=cue!=null&&end.sub(cue.center()).length()<r+cue.radius()+dp(3);
                    for(Ball ball:balls)if(end.sub(ball.center()).length()<r+ball.radius()+dp(3))overlaps=true;
                    if(overlaps)continue;
                    p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(4));p.setColor(0xcc07111c);c.drawCircle((float)end.x(),(float)end.y(),r,p);
                    p.setStrokeWidth(dp(1.5f));p.setColor(pathColor(trail.ball()));p.setPathEffect(new DashPathEffect(new float[]{dp(3),dp(4)},0));c.drawCircle((float)end.x(),(float)end.y(),r,p);p.setPathEffect(null);p.setStyle(Paint.Style.FILL);
                }
            }
            if(scene.prediction().trails().isEmpty()&&cue!=null&&aim!=null){
                if(scene.power()==null){
                    Prediction geometry=Geometry.predict(table,cue,aim,balls,2,spin);int objectColor=MainActivity.ACCENT;
                    if(geometry.contact()!=null){double nearest=Double.POSITIVE_INFINITY;for(Ball ball:balls){double distance=ball.center().sub(geometry.contact()).length();if(distance<nearest){nearest=distance;objectColor=pathColor(ball);}}}
                    for(Segment segment:geometry.segments())traceLine(c,segment.from(),segment.to(),segment.kind()==1?objectColor:MainActivity.ACCENT,2);
                }else traceLine(c,cue.center(),aim,MainActivity.ACCENT,2);
            }
        }
        @Override protected void onDraw(Canvas c){super.onDraw(c);
            if(table==null){if(editing)label(c,"Looking for the table. Use Menu for optional manual corrections.",dp(28),getHeight()-dp(32),MainActivity.TEXT);}
            else{
                if(editing){p.setColor(MainActivity.ACCENT);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1));c.drawRect((float)table.left(),(float)table.top(),(float)table.right(),(float)table.bottom(),p);p.setStyle(Paint.Style.FILL);}
                if(!editing)drawLivePaths(c);
                else if(cue!=null&&aim!=null)line(c,cue.center(),aim,MainActivity.ACCENT,2);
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
            worker.post(()->{clearHeldFrame();liveAnalyzer.reset();previous.close();});
            screenW=width;screenH=height;radius=width/95.0;
            scene=null;table=null;calibrated=false;spinWidget=null;spin=Spin.NONE;balls.clear();cue=null;aim=null;firstCorner=null;spinCorner=null;mode="Aim";loadTable();
            if(spinDialog!=null)spinDialog.dismiss();
            if(panel!=null){
                panelParams.width=compact?dp(56):Math.min(width-dp(24),dp(560));
                panelParams.x=Math.max(0,Math.min(panelParams.x,width-panelParams.width));panelParams.y=safeTop();
                windows.updateViewLayout(panel,panelParams);guide.setVisibility(View.VISIBLE);panel.setVisibility(View.VISIBLE);setEditing(false);
                info("LIVE | Display changed. Reacquiring the table.");guide.invalidate();scheduleLive(300);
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
        if(worker!=null)worker.post(()->{clearHeldFrame();liveAnalyzer.reset();if(reader!=null)reader.close();thread.quitSafely();});
        else if(reader!=null)reader.close();
        if(windows!=null){if(guide!=null&&guide.isAttachedToWindow())windows.removeView(guide);if(panel!=null&&panel.isAttachedToWindow())windows.removeView(panel);}
        if("Session running.".equals(getSharedPreferences("guide",0).getString("status","")))remember("Session stopped.");
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}
