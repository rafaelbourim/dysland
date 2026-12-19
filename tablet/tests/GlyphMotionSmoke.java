package com.bourim.lumapad;
import android.graphics.*;
import android.view.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class GlyphMotionSmoke {
  @Test public void drawsBlurOnlyAroundGlyphsAndReturnsSharp() {
    GlyphMotionText t=new GlyphMotionText(RuntimeEnvironment.getApplication());
    t.setText("A luz voltou");t.setTextColor(Color.WHITE);t.setTextSize(20);t.setGravity(Gravity.CENTER);
    t.measure(View.MeasureSpec.makeMeasureSpec(250,View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(68,View.MeasureSpec.EXACTLY));
    t.layout(0,0,250,68);
    Bitmap baseline=bitmap(t);t.motion(3,8);Bitmap blurred=bitmap(t);
    int count=0,trail=0;
    for(int y=0;y<68;y++)for(int x=0;x<250;x++){
      int p=Color.alpha(blurred.getPixel(x,y));
      if(x<22||x>229||y<3||y>64)Assert.assertEquals(0,p);
      if(p!=0)count++;
      if(p>0&&Color.alpha(baseline.getPixel(x,y))==0)trail++;
    }
    Assert.assertTrue(count>40);
    Assert.assertTrue(trail>10);
    t.motion(0,0);Bitmap again=bitmap(t);
    Assert.assertTrue(again.sameAs(baseline));
  }
  private Bitmap bitmap(GlyphMotionText t){Bitmap b=Bitmap.createBitmap(250,68,Bitmap.Config.ARGB_8888);t.draw(new Canvas(b));return b;}
}
