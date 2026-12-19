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
    static final int BG=0xff101c28,SURFACE=0xff1a2b39,TEXT=0xffeef5f7,MUTED=0xffb4c6d2,ACCENT=0xff67e8ce;
    TextView permission,status; Button start; boolean requestingCapture;
    int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle b){ super.onCreate(b);requestingCapture=b!=null && b.getBoolean("requestingCapture");build(); }
    @Override protected void onSaveInstanceState(Bundle state){state.putBoolean("requestingCapture",requestingCapture);super.onSaveInstanceState(state);}
    @Override public void onResume(){super.onResume();if(permission!=null){
        permission.setText(Settings.canDrawOverlays(this)?"01   Overlay access granted":"01   Allow display over other apps");
        status.setText(OverlayService.running?"Overlay is running. Return to your game.":getSharedPreferences("guide",0).getString("status","Ready when you are. Your screen stays on this device."));
    }}
    TextView text(String s,int size,int color){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);v.setPadding(0,dp(5),0,dp(5));return v;}
    GradientDrawable rounded(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(18));return d;}
    Button button(String title,boolean primary,Runnable action){Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextColor(primary?BG:TEXT);b.setTextSize(15);b.setMinHeight(dp(48));b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(primary?ACCENT:0xff2c4353));b.setOnClickListener(v->action.run());return b;}
    void build(){
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        LinearLayout root=new LinearLayout(this);root.setOrientation(getResources().getConfiguration().screenWidthDp<600?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);root.setPadding(dp(24),dp(18),dp(24),dp(18));scroll.addView(root);
        LinearLayout left=new LinearLayout(this);left.setOrientation(LinearLayout.VERTICAL);left.setPadding(0,0,dp(24),0);root.addView(left,getResources().getConfiguration().screenWidthDp<600?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1));
        left.addView(text("POCKET GUIDE  /  EARLY PREVIEW",12,ACCENT));
        left.addView(text("See the next angle.",30,TEXT));
        left.addView(text("A floating pool-table guide with local ball detection and estimated rebound paths.",16,MUTED));
        DemoView demo=new DemoView();left.addView(demo,new LinearLayout.LayoutParams(-1,dp(170)));
        left.addView(text("Drag on this table to try the guide.",12,MUTED));
        left.addView(text("Solid: cue path   •   Dashed: object path\nDotted: cue deflection after contact",12,MUTED));
        LinearLayout right=new LinearLayout(this);right.setOrientation(LinearLayout.VERTICAL);right.setPadding(dp(18),dp(14),dp(18),dp(14));right.setBackground(rounded(SURFACE));root.addView(right,getResources().getConfiguration().screenWidthDp<600?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1));
        right.addView(text("Set up your session",22,TEXT));
        permission=text("",16,TEXT);right.addView(permission);
        right.addView(button("Allow overlay",false,()->startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())))));
        right.addView(text("02   Start screen sharing",16,TEXT));
        right.addView(text("Start here, then open the game in landscape. Tap Scan after the balls stop. Verify the rings, set your aim, then tap Play to pass touches to the game.",14,MUTED));
        start=button("Start overlay",true,this::begin);right.addView(start);
        right.addView(button("Stop session",false,()->{stopService(new Intent(this,OverlayService.class));showStatus("Session stopped.");}));
        status=text("",13,ACCENT);right.addView(status);
        right.addView(text("Spin response is approximate; estimates omit speed and throw. Detection needs a clear teal/green table. Game rules may restrict overlays; no guarantee against detection or account penalties.",12,MUTED));
        scroll.setOnApplyWindowInsetsListener((v,insets)->{v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});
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
            startForegroundService(i);showStatus("Overlay started. Open the game, then tap Scan.");moveTaskToBack(true);
        }else if(req==42)showStatus("Screen sharing canceled. No session started.");
    }
    class DemoView extends View {
        Paint p=new Paint(3); V aim=new V(250,70);
        DemoView(){super(MainActivity.this);setContentDescription("Interactive preview of cue and rebound paths. Drag to change aim.");}
        @Override protected void onDraw(Canvas c){super.onDraw(c);float sx=getWidth()/400f,sy=getHeight()/180f;c.save();c.scale(sx,sy);
            p.setColor(0xff284555);c.drawRoundRect(0,5,400,178,16,16,p);p.setColor(0xff166b68);c.drawRoundRect(8,13,392,170,12,12,p);
            p.setColor(BG);for(int x:new int[]{12,200,388})for(int y:new int[]{17,166})c.drawCircle(x,y,7,p);
            Ball cue=new Ball(new V(85,115),6,"Cue",TEXT,1);Ball object=new Ball(new V(250,70),6,"Yellow",0xffffdf62,1);
            Prediction result=Geometry.predict(new Table(10,15,390,168),cue,aim,List.of(object),2);
            p.setStrokeWidth(1.5f);for(Segment line:result.segments()){
                p.setColor(line.kind()==0?TEXT:line.kind()==1?ACCENT:0xffe8ba73);
                p.setPathEffect(line.kind()==0?null:new DashPathEffect(new float[]{4,4},0));c.drawLine((float)line.from().x(),(float)line.from().y(),(float)line.to().x(),(float)line.to().y(),p);
            }p.setPathEffect(null);p.setColor(TEXT);c.drawCircle(85,115,6,p);p.setColor(0xffffdf62);c.drawCircle(250,70,6,p);c.restore();
        }
        @Override public boolean onTouchEvent(MotionEvent e){aim=new V(e.getX()/getWidth()*400,e.getY()/getHeight()*180);invalidate();if(e.getAction()==MotionEvent.ACTION_UP)performClick();return true;}
        @Override public boolean performClick(){super.performClick();return true;}
    }
}
