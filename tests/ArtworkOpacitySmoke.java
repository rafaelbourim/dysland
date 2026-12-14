package com.bourim.lumapad;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class ArtworkOpacitySmoke {
  @Test public void noAppBackgroundLeaksThroughCoverOrDuringTransition() throws Exception {
    org.robolectric.android.controller.ServiceController<IslandService> hook=Robolectric.buildService(IslandService.class).create();
    try{
      Class<?> type=Class.forName("com.bourim.lumapad.IslandService$ArtPanel");
      Drawable panel=(Drawable)ReflectionHelpers.callConstructor(type,ReflectionHelpers.ClassParameter.from(IslandService.class,hook.get()));
      panel.setBounds(0,0,300,150);
      Bitmap fresh=Bitmap.createBitmap(30,30,Bitmap.Config.ARGB_8888);fresh.eraseColor(0xffd26b52);
      Bitmap old=Bitmap.createBitmap(30,30,Bitmap.Config.ARGB_8888);old.eraseColor(0xff4775a8);
      ReflectionHelpers.setField(panel,"art",fresh);
      for(float mix:new float[]{0f,.22f,.50f,.77f,1f}){
        ReflectionHelpers.setField(panel,"mix",mix);
        for(float cross:new float[]{0f,.25f,.5f,1f}) {
          ReflectionHelpers.setField(panel,"previous",cross==1f?null:old);
          ReflectionHelpers.setField(panel,"cross",cross);
          int p=pixel(panel,Color.TRANSPARENT),red=pixel(panel,Color.RED),green=pixel(panel,Color.GREEN);
          Assert.assertEquals(255,Color.alpha(p));Assert.assertEquals(red,green);
          if(mix==1f&&cross==1f){Assert.assertTrue(Color.red(p)>35);Assert.assertTrue(Color.red(p)<210);}
        }
      }
    }finally{hook.destroy();}
  }
  @Test public void systemChoiceAndSubtleCapsuleEdgeWorkInBothThemes() throws Exception {
    int day=android.content.res.Configuration.UI_MODE_NIGHT_NO, night=android.content.res.Configuration.UI_MODE_NIGHT_YES;
    Assert.assertTrue(IslandTheme.light(IslandTheme.LIGHT,night));
    Assert.assertFalse(IslandTheme.light(IslandTheme.OLED,day));
    Assert.assertTrue(IslandTheme.light(IslandTheme.SYSTEM,day));
    Assert.assertFalse(IslandTheme.light(IslandTheme.SYSTEM,night));
    org.robolectric.android.controller.ServiceController<IslandService> hook=Robolectric.buildService(IslandService.class).create();
    try{
      Drawable panel=(Drawable)ReflectionHelpers.callConstructor(Class.forName("com.bourim.lumapad.IslandService$ArtPanel"),
          ReflectionHelpers.ClassParameter.from(IslandService.class,hook.get()));
      panel.setBounds(0,0,300,150);
      for(boolean light:new boolean[]{false,true}){
        ReflectionHelpers.setField(hook.get(),"lightIsland",light);
        int base=light?IslandTheme.PAPER:Color.BLACK;
        Bitmap b=Bitmap.createBitmap(300,150,Bitmap.Config.ARGB_8888);
        panel.draw(new Canvas(b));
        Assert.assertEquals(base,b.getPixel(150,70));
        Assert.assertNotEquals(base,b.getPixel(150,0));
        Assert.assertEquals(Color.TRANSPARENT,b.getPixel(0,0));
        Assert.assertEquals(255,Color.alpha(b.getPixel(150,70)));
      }
    }finally{hook.destroy();}
  }
  private int pixel(Drawable panel,int backing){
    Bitmap b=Bitmap.createBitmap(300,150,Bitmap.Config.ARGB_8888);b.eraseColor(backing);
    panel.draw(new Canvas(b));return b.getPixel(144,80);
  }
}
