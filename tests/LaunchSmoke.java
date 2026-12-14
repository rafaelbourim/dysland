package com.bourim.lumapad;
import android.content.*;
import android.content.pm.*;
import android.view.*;
import android.widget.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowPackageManager;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public class LaunchSmoke {
  static void measure(MainActivity m, int w, int h) {
    View root=m.findViewById(android.R.id.content);
    root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
    root.layout(0,0,w,h);
  }
  static View find(View v,String label) {
    if(v instanceof TextView&&label.contentEquals(((TextView)v).getText()))return v;
    if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View n=find(g.getChildAt(i),label);if(n!=null)return n;}}
    return null;
  }
  static MainActivity open() {
    android.app.Application app=RuntimeEnvironment.getApplication();
    ShadowPackageManager pm=Shadows.shadowOf(app.getPackageManager());
    for(int i=0;i<9;i++){
      String p="com.bourim.fixture"+i;
      Intent target=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
      ResolveInfo resolve=new ResolveInfo();
      resolve.nonLocalizedLabel="App "+i;
      resolve.activityInfo=new ActivityInfo();
      resolve.activityInfo.applicationInfo=new ApplicationInfo();
      resolve.activityInfo.applicationInfo.packageName=p;
      resolve.activityInfo.packageName=p;
      resolve.activityInfo.name=p+".Main";
      resolve.activityInfo.exported=true;
      pm.addResolveInfoForIntent(target,resolve);
    }
    return Robolectric.buildActivity(MainActivity.class).setup().get();
  }
  @Test public void expandsPreviewOnLongPress() {
    RuntimeEnvironment.setQualifiers("w540dp-h864dp-port");
    MainActivity m=open();
    m.demo();
    android.app.AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
    View pill=find(dialog.getWindow().getDecorView(),"●   Ilha   ·   Toque para expandir");
    Assert.assertNotNull(pill);
    Assert.assertTrue(pill.performLongClick());
    Assert.assertNotNull(find(dialog.getWindow().getDecorView(),"Luma Pad\nTimer e controles de mídia"));
  }
  @Test public void launchesPortraitWithApps() {
    RuntimeEnvironment.setQualifiers("w540dp-h864dp-port");
    MainActivity m=open();measure(m,720,1152);
    Assert.assertNotNull(find(m.getWindow().getDecorView(),"Luma Pad") == null ? find(m.getWindow().getDecorView(),"◈  Luma Pad"):find(m.getWindow().getDecorView(),"Luma Pad"));
    Assert.assertNotNull(find(m.getWindow().getDecorView(),"App 0"));
    Assert.assertNotNull(find(m.getWindow().getDecorView(),"Ajustes"));
  }
  @Test public void launchesLandscapeAndSearches() {
    RuntimeEnvironment.setQualifiers("w864dp-h540dp-land");
    MainActivity m=open();measure(m,1152,720);
    Assert.assertNotNull(find(m.getWindow().getDecorView(),"◫   Monitor do PC"));
    find(m.getWindow().getDecorView(),"Buscar").performClick();
    measure(m,1152,720);
    m.search.setText("App 8");
    measure(m,1152,720);
    Assert.assertNotNull(find(m.getWindow().getDecorView(),"App 8"));
    Assert.assertNull(find(m.getWindow().getDecorView(),"App 0"));
  }
}
