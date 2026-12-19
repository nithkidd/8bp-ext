package app.pocketguide;

import android.content.Context;
import android.content.Intent;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.*;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.FileInputStream;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class OverlaySmokeTest {
    UiDevice device;Context context;
    @Rule public org.junit.rules.TestWatcher diagnostics=new org.junit.rules.TestWatcher(){
        @Override protected void failed(Throwable error,org.junit.runner.Description description){
            if(device==null)return;
            try{java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();device.dumpWindowHierarchy(out);android.util.Log.e("PocketGuideTest",out.toString("UTF-8"));}catch(Exception ignored){}
        }
    };
    void shell(String command) throws Exception {
        try(ParcelFileDescriptor fd=InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command);
            FileInputStream input=new FileInputStream(fd.getFileDescriptor())) { byte[] buffer=new byte[1024];while(input.read(buffer)!=-1){} }
    }
    void launch() {
        context.startActivity(new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        assertNotNull("Setup shown",device.wait(Until.findObject(By.text("Start overlay")),10000));
    }
    UiObject2 button(String title) {
        UiObject2 result=device.wait(Until.findObject(By.text(java.util.regex.Pattern.compile("(?i)"+java.util.regex.Pattern.quote(title)))),5000);
        assertNotNull("Button shown: "+title,result);return result;
    }
    void dumpUi(){
        try{java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();device.dumpWindowHierarchy(out);android.util.Log.e("PocketGuideConsent",out.toString("UTF-8"));}catch(Exception ignored){}
    }
    UiObject2 consent(boolean allow){
        UiObject2 dialog=device.wait(Until.findObject(By.res("com.android.systemui","screen_share_permission_dialog")),5000);
        if(dialog!=null && dialog.isScrollable()){dialog.scroll(Direction.DOWN,1f);device.waitForIdle();}
        UiObject2 result=device.wait(Until.findObject(By.text(java.util.regex.Pattern.compile(allow?"(?i)start now|start|share screen|share":"(?i)cancel"))),5000);
        if(result==null)dumpUi();assertNotNull("Capture consent displayed",result);return result;
    }
    void chooseConsent(boolean allow){
        UiObject2 result=consent(allow);
        // SystemUI can ignore a tap while its dialog/scroll animation is settling.
        for(int attempt=0;attempt<3;attempt++){
            SystemClock.sleep(750);android.graphics.Point point=result.getVisibleCenter();device.click(point.x,point.y);
            if(device.wait(Until.gone(By.res("com.android.systemui","screen_share_permission_dialog")),2500))return;
            result=consent(allow);
        }
        dumpUi();fail("Capture dialog did not dismiss");
    }
    void waitRunning(boolean expected) {
        long deadline=SystemClock.uptimeMillis()+7000;
        while(OverlayService.running!=expected && SystemClock.uptimeMillis()<deadline)SystemClock.sleep(50);
        if(OverlayService.running!=expected)dumpUi();
        assertEquals("Session running: "+context.getSharedPreferences("guide",0).getString("status","none"),expected,OverlayService.running);
    }
    void waitForScan(){
        UiObject2 result=device.wait(Until.findObject(By.textContains("3 candidates.")),7000);
        if(result==null){dumpUi();device.takeScreenshot(new java.io.File(context.getExternalFilesDir(null),"failed-scan.png"));}assertNotNull("Stationary frame scanned",result);
    }
    @Before public void setup() throws Exception {
        context=InstrumentationRegistry.getInstrumentation().getTargetContext();device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        context.stopService(new Intent(context,OverlayService.class));waitRunning(false);
        shell("appops set app.pocketguide SYSTEM_ALERT_WINDOW allow");
        shell("pm grant app.pocketguide android.permission.POST_NOTIFICATIONS");
        context.getSharedPreferences("guide",0).edit().clear().commit();
        device.wakeUp();device.pressHome();launch();
    }
    @After public void cleanup() {
        context.stopService(new Intent(context,OverlayService.class));waitRunning(false);device.pressHome();
    }
    @Test public void captureCancellationDoesNotStartSession() {
        button("Start overlay").click();
        chooseConsent(false);
        assertNotNull(device.wait(Until.findObject(By.text("Screen sharing canceled. No session started.")),5000));
        assertFalse(OverlayService.running);
    }
    void startSession() {
        button("Start overlay").click();
        chooseConsent(true);waitRunning(true);
        assertNotNull(device.wait(Until.findObject(By.text("Scan")),5000));
    }
    @Test public void scanStationaryTableEditSpinPlayAndRestart() {
        startSession();
        context.startActivity(new Intent().setClassName("app.pocketguide.test","app.pocketguide.TableFixtureActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        assertNotNull(device.wait(Until.findObject(By.desc("Synthetic table ready")),7000));
        device.waitForIdle();SystemClock.sleep(1000);button("Scan").click();
        waitForScan();
        button("Play").click();assertNotNull(device.wait(Until.findObject(By.text("Edit")),2000));
        device.click(device.getDisplayWidth()/2,device.getDisplayHeight()*3/4);
        assertNotNull("Play passes actual touches through",device.wait(Until.findObject(By.desc("Synthetic table touched")),3000));
        button("Edit").click();button("Spin").click();
        assertNotNull(device.wait(Until.findObject(By.text("Spin - estimated response")),3000));
        button("Cancel").click();
        // A second scan must survive the first request's old timeout.
        button("Scan").click();waitForScan();
        context.stopService(new Intent(context,OverlayService.class));waitRunning(false);
        assertTrue(device.wait(Until.gone(By.text("Scan")),3000));
        launch();startSession();
    }
}
