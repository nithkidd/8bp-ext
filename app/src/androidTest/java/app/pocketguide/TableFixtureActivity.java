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
            final Paint paint=new Paint();
            @Override public boolean onTouchEvent(android.view.MotionEvent event){
                if(event.getAction()==android.view.MotionEvent.ACTION_UP){setContentDescription("Synthetic table touched");performClick();}
                return true;
            }
            @Override public boolean performClick(){super.performClick();return true;}
            @Override protected void onDraw(Canvas canvas) {
                if(getContentDescription()==null)setContentDescription("Synthetic table ready");
                canvas.drawColor(0xff101c28);
                float w=getWidth(),h=getHeight(),r=w*.01f;
                paint.setColor(0xff34b9ac);canvas.drawRect(w*.15f,h*.2f,w*.85f,h*.9f,paint);
                paint.setColor(0xfff8f7ed);canvas.drawCircle(w*.3f,h*.5f,r,paint);
                paint.setColor(0xffffcc00);canvas.drawCircle(w*.6f,h*.5f,r,paint);
                paint.setColor(0xff194fd0);canvas.drawCircle(w*.7f,h*.7f,r,paint);
            }
        });
    }
}
