package com.bourim.lumapad;
import android.content.*;
import android.app.Application;
import android.os.UserManager;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSettings;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public final class IslandStartupSmoke {
    @Test public void restoresAtBootAndAfterUpdateButRespectsPermissionAndStop(){
        Application app=RuntimeEnvironment.getApplication();
        UserManager user=app.getSystemService(UserManager.class);
        Shadows.shadowOf(user).setUserUnlocked(true);
        IslandStartup startup=new IslandStartup();
        ShadowSettings.setCanDrawOverlays(false);
        startup.onReceive(app,new Intent(Intent.ACTION_BOOT_COMPLETED));
        Assert.assertNull(Shadows.shadowOf(app).getNextStartedService());
        ShadowSettings.setCanDrawOverlays(true);
        Shadows.shadowOf(user).setUserUnlocked(false);
        startup.onReceive(app,new Intent(Intent.ACTION_BOOT_COMPLETED));
        Assert.assertNull(Shadows.shadowOf(app).getNextStartedService());
        Shadows.shadowOf(user).setUserUnlocked(true);
        startup.onReceive(app,new Intent(Intent.ACTION_LOCKED_BOOT_COMPLETED));
        Assert.assertNull(Shadows.shadowOf(app).getNextStartedService());
        startup.onReceive(app,new Intent(Intent.ACTION_BOOT_COMPLETED));
        Intent command=Shadows.shadowOf(app).getNextStartedService();
        Assert.assertNotNull(command);
        Assert.assertEquals(IslandService.class.getName(),command.getComponent().getClassName());
        startup.onReceive(app,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        Assert.assertNotNull(Shadows.shadowOf(app).getNextStartedService());
        IslandStartup.setWanted(app,false);
        startup.onReceive(app,new Intent(Intent.ACTION_BOOT_COMPLETED));
        startup.onReceive(app,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        Assert.assertNull(Shadows.shadowOf(app).getNextStartedService());
    }
    @Test public void stickyProcessRestartWorksButExplicitStopDisablesFutureRestarts(){
        Application app=RuntimeEnvironment.getApplication();
        ShadowSettings.setCanDrawOverlays(true);
        Shadows.shadowOf(app.getSystemService(UserManager.class)).setUserUnlocked(true);
        org.robolectric.android.controller.ServiceController<IslandService> own=Robolectric.buildService(IslandService.class).create();
        try{
            IslandService service=own.get();
            Assert.assertEquals(android.app.Service.START_STICKY,service.onStartCommand(null,0,1));
            Assert.assertEquals(android.app.Service.START_NOT_STICKY,service.onStartCommand(
                    new Intent().setAction("com.bourim.lumapad.action.STOP_ISLAND"),0,2));
            Assert.assertFalse(IslandStartup.wanted(app));
            Assert.assertEquals(android.app.Service.START_NOT_STICKY,service.onStartCommand(null,0,3));
        }finally{own.destroy();}
    }
}
