package com.bourim.lumapad;
import android.app.NotificationManager;
import android.content.*;
import android.media.MediaMetadata;
import android.media.session.*;
import android.os.*;
import android.view.View;
import android.widget.TextView;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSettings;
import org.robolectric.util.ReflectionHelpers;
import java.time.Duration;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public class IslandPlaybackSmoke {
  @Test public void usesRealSessionValuesAndSeparateNotice(){
    Context c=RuntimeEnvironment.getApplication();
    ShadowSettings.setCanDrawOverlays(true);
    MediaSession media=new MediaSession(c,"test");
    media.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,"Azul Noturno").putString(MediaMetadata.METADATA_KEY_ARTIST,"Banda Teste").putLong(MediaMetadata.METADATA_KEY_DURATION,120000).build());
    media.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING,2000,1f)
      .setActions(PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SEEK_TO).build());
    media.setActive(true);
    org.robolectric.android.controller.ServiceController<IslandService> owner=Robolectric.buildService(IslandService.class).create();
    IslandService s=owner.get();
    android.app.NotificationManager manager=s.getSystemService(NotificationManager.class);
    ComponentName access=new ComponentName(s,IslandNotifications.class);
    Shadows.shadowOf(manager).setNotificationListenerAccessGranted(access,true);
    Assert.assertTrue(manager.isNotificationListenerAccessGranted(access));
    MediaSessionManager msm=s.getSystemService(MediaSessionManager.class);
    MediaController selected=media.getController();
    org.robolectric.shadows.ShadowMediaController shim=org.robolectric.shadow.api.Shadow.extract(selected);
    shim.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,"Azul Noturno").putString(MediaMetadata.METADATA_KEY_ARTIST,"Banda Teste").putLong(MediaMetadata.METADATA_KEY_DURATION,120000).build());
    shim.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING,2000,1f)
      .setActions(PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SEEK_TO).build());
    Shadows.shadowOf(msm).addController(selected);
    Assert.assertEquals(1,msm.getActiveSessions(access).size());
    Assert.assertNotNull(msm.getActiveSessions(access).get(0).getPlaybackState());
    s.onStartCommand(new Intent(c,IslandService.class),0,1);
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
    Assert.assertTrue(IslandService.isRunning());
    TextView summary=ReflectionHelpers.getField(s,"summary");
    Assert.assertEquals("Azul Noturno",summary.getText().toString());
    ReflectionHelpers.callInstanceMethod(s,"updateBubble",ReflectionHelpers.ClassParameter.from(String.class,"Recados"));
    TextView bubble=ReflectionHelpers.getField(s,"noticeBubble");
    Assert.assertEquals(View.VISIBLE,bubble.getVisibility());
    Assert.assertTrue(bubble.getText().toString().contains("Recados"));
    Assert.assertEquals("Azul Noturno",summary.getText().toString());
    ReflectionHelpers.callInstanceMethod(s,"toggleExpanded");
    TextView title=ReflectionHelpers.getField(s,"trackTitle");
    TextView artist=ReflectionHelpers.getField(s,"trackArtist");
    Assert.assertEquals("Azul Noturno",title.getText().toString());
    Assert.assertEquals("Banda Teste",artist.getText().toString());
    owner.destroy();media.release();
  }
  @Test public void lyricShowsCurrentAndNeighbors(){
     String[] rows=LyricsStore.around(LyricsStore.parse("[00:01]A\n[00:02]B\n[00:03]C"),2500);
     Assert.assertArrayEquals(new String[]{"A","B","C"},rows);
  }
}
