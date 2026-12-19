package app.pocketguide;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.List;
import app.pocketguide.Geometry.*;

public class MainActivity extends Activity {
    static final int BG=0xff07111f,SURFACE=0xff102633,TEXT=0xffeef5f7,MUTED=0xffb4c6d2,ACCENT=0xff62f0d0;
    TextView permission,status; Button start,stopSession; boolean requestingCapture;
    int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle b){ super.onCreate(b);requestingCapture=b!=null && b.getBoolean("requestingCapture");build(); }
    @Override protected void onSaveInstanceState(Bundle state){state.putBoolean("requestingCapture",requestingCapture);super.onSaveInstanceState(state);}
    @Override public void onResume(){super.onResume();if(permission!=null){
        start.setVisibility(OverlayService.running?View.GONE:View.VISIBLE);stopSession.setVisibility(OverlayService.running?View.VISIBLE:View.GONE);
        permission.setText(Settings.canDrawOverlays(this)?"01   Overlay access granted":"01   Allow display over other apps");
        status.setText(OverlayService.running?"Overlay is running. Return to your game.":getSharedPreferences("guide",0).getString("status","Ready when you are. Your screen stays on this device."));
    }}
    TextView text(String s,int size,int color){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);v.setPadding(0,dp(5),0,dp(5));return v;}
    GradientDrawable rounded(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(18));return d;}
    Button button(String title,boolean primary,Runnable action){Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextColor(primary?BG:TEXT);b.setTextSize(15);b.setMinHeight(dp(48));b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x335ff0d0),rounded(primary?ACCENT:0xff1c3442),rounded(Color.WHITE)));b.setOnClickListener(v->action.run());return b;}
    void gap(LinearLayout parent,int height){View space=new View(this);parent.addView(space,new LinearLayout.LayoutParams(1,dp(height)));}
    TextView heading(String value,int size,int color){TextView view=text(value,size,color);view.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return view;}
    void build(){
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(24),dp(12),dp(24),dp(16));scroll.addView(root);
        LinearLayout brand=new LinearLayout(this);brand.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark=new ImageView(this);mark.setImageResource(R.drawable.ic_app);mark.setContentDescription("8bp-EXT app icon");brand.addView(mark,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout wordmark=new LinearLayout(this);wordmark.setOrientation(LinearLayout.VERTICAL);wordmark.setPadding(dp(12),0,0,0);brand.addView(wordmark,new LinearLayout.LayoutParams(0,-2,1));
        wordmark.addView(heading("8bp-EXT",22,TEXT));TextView subtitle=text("LIVE TABLE COMPANION",10,ACCENT);subtitle.setLetterSpacing(.12f);wordmark.addView(subtitle);
        TextView local=text("ON DEVICE",11,MUTED);local.setPadding(dp(12),dp(6),dp(12),dp(6));local.setBackground(rounded(SURFACE));brand.addView(local);root.addView(brand);gap(root,12);
        boolean narrow=getResources().getConfiguration().screenWidthDp<650;
        LinearLayout content=new LinearLayout(this);content.setOrientation(narrow?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);root.addView(content);
        LinearLayout hero=new LinearLayout(this);hero.setOrientation(LinearLayout.VERTICAL);hero.setPadding(0,0,narrow?0:dp(24),0);
        content.addView(hero,narrow?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1.15f));
        hero.addView(heading("Read the table.\nSee the next move.",getResources().getConfiguration().screenHeightDp<450?24:28,TEXT));
        hero.addView(text("Live cue tracking. Clearer color paths.\nAn estimate you can see as you aim.",14,MUTED));gap(hero,8);
        hero.addView(new DemoView(),new LinearLayout.LayoutParams(-1,dp(getResources().getConfiguration().screenHeightDp<450?112:180)));
        hero.addView(text("Drag to try the guide",12,ACCENT));hero.addView(text("Solid lines: paths    Dashed rings: estimated stops",11,MUTED));
        if(narrow)gap(hero,16);
        LinearLayout setup=new LinearLayout(this);setup.setOrientation(LinearLayout.VERTICAL);setup.setPadding(dp(18),dp(14),dp(18),dp(16));setup.setBackground(rounded(SURFACE));
        content.addView(setup,narrow?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1));
        setup.addView(heading("Your live session",21,TEXT));
        status=text("",12,ACCENT);status.setMaxLines(2);setup.addView(status);
        permission=text("",13,TEXT);setup.addView(permission);
        setup.addView(button("Allow overlay",false,()->startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())))));
        gap(setup,8);start=button("Start overlay",true,this::begin);setup.addView(start);gap(setup,6);
        stopSession=button("Stop session",false,()->{stopService(new Intent(this,OverlayService.class));start.setVisibility(View.VISIBLE);stopSession.setVisibility(View.GONE);showStatus("Session stopped.");});setup.addView(stopSession);stopSession.setVisibility(OverlayService.running?View.VISIBLE:View.GONE);gap(setup,8);
        setup.addView(text("Open the game after sharing. Tap the floating icon for controls. No Scan needed.",12,MUTED));
        gap(root,12);root.addView(text("Automatic readings depend on visible game controls. Paths and stopping positions are estimates; cue-specific physics are not verified. Game rules may restrict overlays.",11,MUTED));
        scroll.setOnApplyWindowInsetsListener((view,insets)->{view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});
        setContentView(scroll);
    }
    void showStatus(String message){status.setText(message);getSharedPreferences("guide",0).edit().putString("status",message).apply();}
    void begin(){
        if(requestingCapture)return;
        if(!Settings.canDrawOverlays(this)){showStatus("Allow overlay access first.");return;}
        if(OverlayService.running){showStatus("Already running. Stop the current session before starting another.");return;}
        requestingCapture=true;
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},31);
        else capture();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){super.onRequestPermissionsResult(code,permissions,results);if(code==31)capture();}
    void capture(){
        MediaProjectionManager m=getSystemService(MediaProjectionManager.class);
        Intent i=Build.VERSION.SDK_INT>=34?m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()):m.createScreenCaptureIntent();
        startActivityForResult(i,42);
    }
    @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);
        if(req==42)requestingCapture=false;
        if(req==42 && result==RESULT_OK && data!=null){
            Intent i=new Intent(this,OverlayService.class).putExtra("code",result).putExtra("data",data);
            startForegroundService(i);showStatus("Live overlay started. Open the game; no Scan needed.");moveTaskToBack(true);
        }else if(req==42)showStatus("Screen sharing canceled. No session started.");
    }
    class DemoView extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);V aim=new V(250,70);final Path path=new Path();
        final Table table=new Table(18,25,382,174);final Ball cue=new Ball(new V(85,118),6,"Cue",ACCENT,1);
        final List<Ball> objects=List.of(new Ball(new V(250,70),6,"Yellow",0xffffdf52,1),new Ball(new V(316,133),6,"Blue",0xff5b9fff,1));
        ShotPhysics.Result preview;
        DemoView(){super(MainActivity.this);setContentDescription("Interactive live-guide preview. Drag to change shot direction.");update();}
        void update(){preview=ShotPhysics.shot(table,cue,aim.sub(cue.center()).unit(),objects,.6,Spin.NONE,ShotPhysics.Model.estimated(table));invalidate();}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);canvas.save();float scale=Math.min(getWidth()/400f,getHeight()/190f);canvas.translate((getWidth()-400*scale)/2,(getHeight()-190*scale)/2);canvas.scale(scale,scale);
            p.setColor(0xff153c43);canvas.drawRoundRect(4,10,396,186,20,20,p);p.setColor(0xff0c5151);canvas.drawRoundRect(15,22,385,177,12,12,p);
            p.setColor(0xff07111f);for(int x=20;x<=380;x+=180){canvas.drawCircle(x,26,7,p);canvas.drawCircle(x,173,7,p);}
            p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);
            for(ShotPhysics.Trail trail:preview.trails()){
                path.reset();List<V> points=trail.points();if(points.isEmpty())continue;path.moveTo((float)points.get(0).x(),(float)points.get(0).y());for(int i=1;i<points.size();i++)path.lineTo((float)points.get(i).x(),(float)points.get(i).y());
                p.setColor(0xff07312f);p.setStrokeWidth(4);canvas.drawPath(path,p);p.setColor(trail.ball().color());p.setStrokeWidth(1.6f);canvas.drawPath(path,p);
                if(!trail.pocketed()){p.setPathEffect(new DashPathEffect(new float[]{3,3},0));canvas.drawCircle((float)trail.stop().x(),(float)trail.stop().y(),6,p);p.setPathEffect(null);}
            }
            p.setStyle(Paint.Style.FILL);p.setColor(TEXT);canvas.drawCircle(85,118,6,p);for(Ball b:objects){p.setColor(b.color());canvas.drawCircle((float)b.center().x(),(float)b.center().y(),6,p);}
            p.setTextSize(10);p.setTypeface(Typeface.DEFAULT);p.setColor(0xffb9ded7);canvas.drawText("LIVE PREVIEW",29,47,p);canvas.restore();
        }
        @Override public boolean onTouchEvent(MotionEvent event){if(getWidth()==0||getHeight()==0)return false;float scale=Math.min(getWidth()/400f,getHeight()/190f);aim=new V((event.getX()-(getWidth()-400*scale)/2)/scale,(event.getY()-(getHeight()-190*scale)/2)/scale);update();if(event.getAction()==MotionEvent.ACTION_UP)performClick();return true;}
        @Override public boolean performClick(){super.performClick();return true;}
    }
}
