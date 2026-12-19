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
        if(result==null)dumpUi();assertNotNull("Button shown: "+title,result);return result;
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
        UiObject2 result=device.wait(Until.findObject(By.textContains("3 balls")),7000);
        if(result!=null)android.util.Log.i("PocketGuideTest","STATE "+result.getContentDescription());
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
    void expandControls(){
        for(int attempt=0;attempt<3;attempt++){
            device.waitForIdle();UiObject2 bubble=device.wait(Until.findObject(By.desc("Expand 8bp-EXT controls")),3000);
            if(bubble==null&&device.hasObject(By.text("Menu")))return;
            assertNotNull("Collapsed icon shown",bubble);SystemClock.sleep(350);
            android.graphics.Point point=bubble.getVisibleCenter();device.click(point.x,point.y);
            if(device.wait(Until.hasObject(By.text("Menu")),2000))return;
        }
        dumpUi();fail("Icon did not expand");
    }
    void startSession() {
        button("Start overlay").click();chooseConsent(true);waitRunning(true);expandControls();
    }
    @Test public void automaticLiveCueAimPowerSpinAndRestart() {
        startSession();
        assertFalse("Scan stays inside Menu",device.hasObject(By.text("Scan")));
        context.startActivity(new Intent().setClassName("app.pocketguide.test","app.pocketguide.TableFixtureActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        assertNotNull(device.wait(Until.findObject(By.desc("Synthetic table ready")),7000));
        waitForScan();
        UiObject2 initial=device.wait(Until.findObject(By.desc(java.util.regex.Pattern.compile(".*Cue (21|22) percent across.*"))),7000);
        assertNotNull("Cue acquired with no Scan tap",initial);
        assertNotNull("Initial aim read automatically",device.wait(Until.findObject(By.desc(java.util.regex.Pattern.compile(".*Aim (-1|0|1) degrees.*"))),7000));
        assertNotNull("Spin read automatically",device.wait(Until.findObject(By.textContains("Spin live")),7000));
        SystemClock.sleep(2000);waitForScan();assertNotNull("Cue remains stable while overlay draws",device.wait(Until.findObject(By.desc(java.util.regex.Pattern.compile(".*Cue (21|22) percent across.*"))),5000));
        device.click(device.getDisplayWidth()/2,device.getDisplayHeight()*4/5);
        assertNotNull("Touches pass through in live mode",device.wait(Until.findObject(By.desc("Synthetic table touched")),3000));
        assertNotNull("Cue reacquired automatically after movement",device.wait(Until.findObject(By.desc(java.util.regex.Pattern.compile(".*Cue (32|33|34) percent across.*"))),7000));
        assertNotNull("Aim rotation followed automatically",device.wait(Until.findObject(By.desc(java.util.regex.Pattern.compile(".*Aim (27|28|29|30) degrees.*"))),7000));
        assertNotNull("Power pull followed automatically",device.wait(Until.findObject(By.textContains("Power 8")),7000));
        button("Hide").click();UiObject2 bubble=device.wait(Until.findObject(By.desc("Expand 8bp-EXT controls")),3000);assertNotNull("Controls collapse to icon",bubble);expandControls();
        button("Pause").click();assertNotNull(device.wait(Until.findObject(By.textContains("PAUSED")),3000));
        button("Live").click();waitForScan();
        button("Menu").click();button("Scan").click();waitForScan();
        button("Edit").click();button("Menu").click();button("Spin").click();
        assertNotNull(device.wait(Until.findObject(By.text("Spin - estimated response")),3000));button("Cancel").click();
        button("Play").click();waitForScan();
        context.stopService(new Intent(context,OverlayService.class));waitRunning(false);
        assertTrue(device.wait(Until.gone(By.text("Menu")),3000));
        launch();startSession();
    }
}
