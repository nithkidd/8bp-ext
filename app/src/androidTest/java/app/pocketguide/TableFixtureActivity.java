package app.pocketguide;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** A stationary, synthetic table for testing actual projection frames. */
public class TableFixtureActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        setContentView(new View(this) {
            final Paint paint=new Paint();int phase;
            @Override public boolean onTouchEvent(android.view.MotionEvent event){
                if(event.getAction()==android.view.MotionEvent.ACTION_UP){phase++;setContentDescription("Synthetic table touched");invalidate();performClick();}
                return true;
            }
            @Override public boolean performClick(){super.performClick();return true;}
            @Override protected void onDraw(Canvas canvas) {
                if(getContentDescription()==null)setContentDescription("Synthetic table ready");
                canvas.drawColor(0xff101c28);
                float w=getWidth(),h=getHeight(),r=w*.01f;
                paint.setColor(0xff34b9ac);canvas.drawRect(w*.15f,h*.2f,w*.85f,h*.9f,paint);
                float cx=w*(phase%2==0?.3f:.38f),cy=h*.5f;
                paint.setColor(0xfff8f7ed);canvas.drawCircle(cx,cy,r,paint);
                paint.setStrokeWidth(Math.max(2,w*.002f));
                float angle=phase%2==0?0:.5f;
                canvas.drawLine(cx+(float)Math.cos(angle)*r*1.6f,cy+(float)Math.sin(angle)*r*1.6f,cx+(float)Math.cos(angle)*w*.15f,cy+(float)Math.sin(angle)*w*.15f,paint);
                paint.setColor(0xffffcc00);canvas.drawCircle(w*.6f,h*.5f,r,paint);
                paint.setColor(0xff194fd0);canvas.drawCircle(w*.7f,h*.7f,r,paint);
                float railTop=h*.28f,railBottom=h*.84f;
                paint.setColor(0xffe6a040);canvas.drawRect(w*.02f,railTop,w*.035f,railBottom,paint);
                float capY=railTop+w/640*7+(railBottom-railTop-w/640*14)*(phase%2==0?.25f:.8f);
                paint.setColor(0xffeeeeee);canvas.drawRect(w*.024f,capY-w*.002f,w*.031f,capY+w*.002f,paint);
                paint.setColor(0xffeeeeee);canvas.drawCircle(w*.95f,h*.1f,w*.035f,paint);
                paint.setColor(0xffef3045);canvas.drawCircle(w*(phase%2==0?.962f:.938f),h*.1f-w*.012f,w*.005f,paint);
            }
        });
    }
}
