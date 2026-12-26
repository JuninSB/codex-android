import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import android.graphics.*;
import android.view.*;
import android.app.*;
import java.io.*;
import java.time.Duration;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, shadows={AndroidCheck.Storage.class}, qualifiers="w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AndroidCheck {
  @Implements(android.os.Environment.class) public static class Storage extends org.robolectric.shadows.ShadowEnvironment { @Implementation public static boolean isExternalStorageManager(){return false;} }
  @Test public void launch() throws Exception {
    Class<? extends Activity> cls=Class.forName("local.codex.mobile.MainActivity").asSubclass(Activity.class);
    try(var ctl=Robolectric.buildActivity(cls).setup()){
        View decor=ctl.get().getWindow().getDecorView();
        var looper=Shadows.shadowOf(android.os.Looper.getMainLooper());
        looper.idleFor(Duration.ofMillis(700));
        capture(decor, "welcome.png");
        var info=decor.findViewById(android.R.id.content);
        Assert.assertTrue(info.isShown());
        tap(decor,390,1150);
        looper.idleFor(Duration.ofMillis(850));
        capture(decor,"permissions.png");
        for(String screen : new String[]{"files","settings","chat"}) {
            local.codex.mobile.ui.ReviewKt.review((androidx.activity.ComponentActivity)ctl.get(),screen);
            looper.idleFor(Duration.ofMillis(700));
            Thread.sleep(350);
            looper.idleFor(Duration.ofMillis(400));
            if(screen.equals("chat")){
                for(int n=0;n<3;n++){
                    Thread.sleep(900);
                    looper.idleFor(Duration.ofMillis(350));
                }
            }
            capture(decor,screen+".png");
            if(screen.equals("chat")){
                tap(decor,320,535);
                looper.idleFor(Duration.ofMillis(850));
                capture(decor,"diff.png");
                Assert.assertFalse(java.util.Arrays.equals(java.nio.file.Files.readAllBytes(java.nio.file.Path.of("chat.png")),java.nio.file.Files.readAllBytes(java.nio.file.Path.of("diff.png"))));
            }
        }
    }
  }
  private void tap(View v,int x,int y) {
      long now=android.os.SystemClock.uptimeMillis();
      for(int action:new int[]{0,1}){
        MotionEvent event=MotionEvent.obtain(now,now+action*40,action,x,y,0);
        v.dispatchTouchEvent(event);
        event.recycle();
      }
  }
  private void capture(View decor, String name) throws Exception {
        Bitmap shot=Bitmap.createBitmap(decor.getWidth(),decor.getHeight(),Bitmap.Config.ARGB_8888);
        decor.draw(new Canvas(shot));
        try(var stream=new FileOutputStream(name)){Assert.assertTrue(shot.compress(Bitmap.CompressFormat.PNG,100,stream));}
  }
}
