package com.bourim.lumapad;
import android.content.Intent;
import android.view.*;
import android.widget.TextView;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public class IslandSettingsSmoke {
  MainActivity open(String q,int w,int h){
    RuntimeEnvironment.setQualifiers(q);
    MainActivity a=Robolectric.buildActivity(MainActivity.class).setup().get();
    View root=a.findViewById(android.R.id.content);
    root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
    root.layout(0,0,w,h);return a;
  }
  View find(View view,String label){
    if(view instanceof TextView&&label.contentEquals(((TextView)view).getText()))return view;
    if(view instanceof ViewGroup){ViewGroup g=(ViewGroup)view;for(int i=0;i<g.getChildCount();i++){View found=find(g.getChildAt(i),label);if(found!=null)return found;}}
    return null;
  }
  @Test public void startsSettingsWithoutLauncher(){MainActivity a=open("w540dp-h864dp-port",720,1152);
      Assert.assertNotNull(find(a.getWindow().getDecorView(),"Dysland"));
      Assert.assertNotNull(find(a.getWindow().getDecorView(),"Ativar ilha"));
      Assert.assertNull(find(a.getWindow().getDecorView(),"Tornar tela inicial padrão"));
      Assert.assertFalse(IslandService.isRunning());
  }
  @Test public void appearancePickerPersistsSelectableSystemMode(){
      MainActivity a=open("w540dp-h864dp-port",720,1152);
      find(a.getWindow().getDecorView(),"Aparência da Ilha").performClick();
      android.app.AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
      Assert.assertNotNull(dialog);
      android.widget.ListView list=dialog.getListView();
      list.performItemClick(list.getAdapter().getView(2,null,list),2,list.getAdapter().getItemId(2));
      Assert.assertEquals(IslandTheme.SYSTEM,IslandTheme.choice(a));
  }
  @Test public void expandsAndCollapsesPreview(){MainActivity a=open("w864dp-h540dp-land",1152,720);
      Assert.assertTrue(a.preview.performLongClick());
      Assert.assertEquals(View.VISIBLE,a.lab.getVisibility());
      a.preview.performClick();Assert.assertEquals(View.GONE,a.lab.getVisibility());
  }
  @Test public void opensMonitorOnlyOnTap(){MainActivity a=open("w864dp-h540dp-land",1152,720);
      Assert.assertNull(Shadows.shadowOf(a).getNextStartedActivity());
      find(a.getWindow().getDecorView(),"Monitor do PC").performClick();
      Intent started=Shadows.shadowOf(a).getNextStartedActivity();Assert.assertNotNull(started);
      Assert.assertEquals(RemoteActivity.class.getName(),started.getComponent().getClassName());
  }
  @Test public void doesNotRequestMediaUntilConfirmed(){MainActivity a=open("w540dp-h864dp-port",720,1152);
      find(a.getWindow().getDecorView(),"Permitir mídia e avisos").performClick();
      Assert.assertNull(Shadows.shadowOf(a).getNextStartedActivity());
      Assert.assertNotNull(ShadowAlertDialog.getLatestAlertDialog());
  }
  @Test
  @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
  public void oledSettingsFitBothOrientationsAndRetainReachableControls() throws Exception {
      for(boolean landscape:new boolean[]{false,true}){
          int w=landscape?1100:720,h=landscape?720:1060;
          MainActivity a=open(landscape?"w840dp-h540dp-land":"w540dp-h864dp-port",w,h);
          View root=a.findViewById(android.R.id.content);
          Assert.assertTrue(a.pane.getMeasuredWidth()<=w);
          Assert.assertNotNull(find(root,"Dysland"));
          Assert.assertNotNull(find(root,"Permitir mídia e avisos"));
          Assert.assertNotNull(find(root,"Monitor do PC"));
          String dir=System.getProperty("dysland.screenshots");
          if(dir!=null&& !landscape) {
              android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888);
              root.draw(new android.graphics.Canvas(bitmap));
              Assert.assertEquals(android.graphics.Color.BLACK,bitmap.getPixel(2,2));
              try(java.io.FileOutputStream out=new java.io.FileOutputStream(new java.io.File(dir,"Dysland-tela-inicial.png"))){
                  Assert.assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out));
              }
              bitmap.recycle();
          }
          a.finish();
      }
  }
}
