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
  @Test public void noticeRoutesKeepTheirGapThroughoutExpansionContractionAndReversal(){
    for(int[] size:new int[][]{{320,94,296,62},{452,208,386,118},{660,208,386,95},{864,208,500,126}}){
        int sw=size[0],small=size[1],large=size[2],n=size[3];
        int edge=sw/2+small/2;
        boolean smallSide=edge+5+n<=sw-8;
        int smallX=smallSide?edge+5:Math.max(8,Math.min(edge-n,sw-n-8));
        int smallY=smallSide?10:57;
        NoticeRoute open=new NoticeRoute(sw,8,5,6,n,10,small,46,large,176,smallX,smallY);
        verifyRoute(open,small,46,large,176,n);
        int[] end=open.position(1,large,176);
        verifyRoute(new NoticeRoute(sw,8,5,6,n,10,large,176,small,46,end[0],end[1]),large,176,small,46,n);
        for(float turn:new float[]{.1f,.24f,.4f,.8f}){
            int w=NoticeRoute.mix(small,large,open.shell(turn)),h=NoticeRoute.mix(46,176,open.shell(turn));
            int[] xy=open.position(turn,w,h);
            NoticeRoute reverse=new NoticeRoute(sw,8,5,6,n,10,w,h,small,46,xy[0],xy[1]);
            Assert.assertArrayEquals(xy,reverse.position(0,w,h));
            verifyRoute(reverse,w,h,small,46,n);
        }
    }
  }
  private void verifyRoute(NoticeRoute route,int a,int ah,int b,int bh,int noticeW){
    int[] last=null;
    for(int i=0;i<=1000;i++){
        float t=i/1000f;
        int w=NoticeRoute.mix(a,b,route.shell(t)), h=NoticeRoute.mix(ah,bh,route.shell(t));
        int[] xy=route.position(t,w,h);
        Assert.assertTrue(xy[0]>=8&&xy[0]+noticeW<=route.screen-8);
        Assert.assertTrue("overlap at "+t,xy[0]>=route.right(w)||xy[1]>=route.below(h));
        if(last!=null)Assert.assertTrue("visible jump at "+t,Math.abs(xy[0]-last[0])+Math.abs(xy[1]-last[1])<=5);
        last=xy;
    }
  }
  @Test public void usesRealSessionValuesAndSeparateNotice(){
    Context c=RuntimeEnvironment.getApplication();
    ShadowSettings.setCanDrawOverlays(true);
    MediaSession media=new MediaSession(c,"test");
    media.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,"Azul Noturno").putString(MediaMetadata.METADATA_KEY_ARTIST,"Banda Teste").putLong(MediaMetadata.METADATA_KEY_DURATION,120000).build());
    media.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING,2000,1f)
      .setActions(PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS|PlaybackState.ACTION_SEEK_TO).build());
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
      .setActions(PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS|PlaybackState.ACTION_SEEK_TO).build());
    Shadows.shadowOf(msm).addController(selected);
    Assert.assertEquals(1,msm.getActiveSessions(access).size());
    Assert.assertNotNull(msm.getActiveSessions(access).get(0).getPlaybackState());
    s.onStartCommand(new Intent(c,IslandService.class),0,1);
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
    Assert.assertTrue(IslandService.isRunning());
    TextView summary=ReflectionHelpers.getField(s,"summary");
    Assert.assertEquals("Azul Noturno",summary.getText().toString());
    android.app.Notification event=new android.app.Notification.Builder(c,"synthetic").setContentTitle("Aviso exemplo").setContentText("Mensagem que só aparece após o toque").build();
    IslandNotifications listener=Robolectric.buildService(IslandNotifications.class).create().get();
    listener.onNotificationPosted(new android.service.notification.StatusBarNotification("com.example.chat","com.example.chat",8,null,1000,0,0,event,android.os.Process.myUserHandle(),0));
    IslandNotifications.Cue recent=IslandNotifications.recent(s);
    Assert.assertNotNull(recent);
    NotificationPeek notice=ReflectionHelpers.getField(s,"notices");
    notice.sync(recent,180);
    Assert.assertNotNull(notice.bubble);
    Assert.assertEquals(View.GONE,notice.body.getVisibility());
    Assert.assertEquals(notice.dp(10),notice.bubble.getPaddingLeft());
    Assert.assertEquals(notice.dp(8),notice.bubble.getPaddingTop());
    Assert.assertEquals(notice.bubble.getPaddingLeft(),notice.bubble.getPaddingRight());
    Assert.assertEquals(notice.bubble.getPaddingTop(),notice.bubble.getPaddingBottom());
    notice.name.setText("SMS");
    int shortWidth=notice.layout().width;
    Assert.assertEquals(notice.naturalWidth(),shortWidth);
    notice.name.setText("Mensagens do Galaxy");
    Assert.assertTrue(notice.layout().width>shortWidth);
    notice.bubble.performClick();
    Assert.assertEquals(View.VISIBLE,notice.body.getVisibility());
    Assert.assertTrue(notice.body.getText().toString().contains("Mensagem que só aparece"));
    notice.body.setText("Olá");
    int expandedShort=notice.layout().width;
    Assert.assertEquals(notice.naturalWidth(),expandedShort);
    notice.body.setText(new String(new char[6]).replace("\0","Mensagem longa: este trecho deve quebrar linhas e não atravessar as margens da tela. "));
    Assert.assertTrue(notice.layout().width>expandedShort);
    Assert.assertTrue(notice.layout().width<=(int)(286*s.getResources().getDisplayMetrics().density+.5f));
    for(String field:new String[]{"mediaShell","wordLane","player","actionRail","trackTitle","spotifyButton","progress"}){
        View surface=ReflectionHelpers.getField(s,field);
        Assert.assertNull(surface.getBackground());Assert.assertNull(surface.getForeground());
    }
    Assert.assertEquals("Azul Noturno",summary.getText().toString());
    ReflectionHelpers.callInstanceMethod(s,"toggleExpanded");
    TextView title=ReflectionHelpers.getField(s,"trackTitle");
    TextView artist=ReflectionHelpers.getField(s,"trackArtist");
    Assert.assertEquals("Azul Noturno",title.getText().toString());
    Assert.assertEquals("Banda Teste",artist.getText().toString());
    android.animation.ValueAnimator settle=ReflectionHelpers.getField(s,"morph");
    if(settle!=null)settle.end();
    shim.setMetadata(new MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE,"essencia de ri$sco")
        .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE,"Essência de Risco")
        .putString(MediaMetadata.METADATA_KEY_ARTIST,"Banda Teste")
        .putLong(MediaMetadata.METADATA_KEY_DURATION,120000).build());
    ReflectionHelpers.callInstanceMethod(s,"update");
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
    Assert.assertEquals("Essência de Risco",summary.getText().toString());
    Assert.assertEquals("Essência de Risco",title.getText().toString());
    Assert.assertTrue(ReflectionHelpers.<String>getField(s,"mediaKey").contains("essencia de ri$sco"));
    shim.setMetadata(new MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE,"Céu & R$ — São João")
        .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE," ")
        .putString(MediaMetadata.METADATA_KEY_ARTIST,"Banda Teste")
        .putLong(MediaMetadata.METADATA_KEY_DURATION,120000).build());
    ReflectionHelpers.callInstanceMethod(s,"update");
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
    Assert.assertEquals("Céu & R$ — São João",summary.getText().toString());
    Assert.assertEquals("Céu & R$ — São João",title.getText().toString());
    {
        View shell=ReflectionHelpers.getField(s,"mediaShell");
        View closed=ReflectionHelpers.getField(s,"compact");
        View prev=ReflectionHelpers.getField(s,"previousButton");
        View play=ReflectionHelpers.getField(s,"playbackButton");
        View next=ReflectionHelpers.getField(s,"nextButton");
        float density=s.getResources().getDisplayMetrics().density;
        for(int dp:new int[]{354,452}){
            int w=Math.round(dp*density);
            shell.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                      View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
            shell.layout(0,0,w,shell.getMeasuredHeight());
            Assert.assertTrue(shell.getMeasuredHeight()>=Math.round(156*density));
            Assert.assertEquals(Math.round(48*density),play.getWidth());
            Assert.assertEquals(Math.round(48*density),play.getHeight());
            Assert.assertEquals(play.getWidth(),play.getLeft()-prev.getLeft());
            Assert.assertEquals(play.getWidth(),next.getLeft()-play.getLeft());
        }
        Assert.assertEquals(Math.round(46*density),closed.getLayoutParams().height);
    }
    {
        android.animation.ValueAnimator shellOpening=ReflectionHelpers.getField(s,"morph");
        if(shellOpening!=null)shellOpening.end();
        TextView current=ReflectionHelpers.getField(s,"lyrics");
        TextView previous=ReflectionHelpers.getField(s,"lyricPrevious");
        TextView outgoing=ReflectionHelpers.getField(s,"lyricOutgoing");
        android.widget.FrameLayout column=ReflectionHelpers.getField(s,"wordLane");
        ReflectionHelpers.callInstanceMethod(s,"setLyrics",
            ReflectionHelpers.ClassParameter.from(String[].class,new String[]{"Antes","Agora","Depois"}),
            ReflectionHelpers.ClassParameter.from(long.class,1000L));
        Assert.assertEquals(View.VISIBLE,current.getVisibility());
        Assert.assertEquals(View.VISIBLE,column.getVisibility());
        Assert.assertEquals(android.view.Gravity.CENTER,current.getGravity());
        Assert.assertTrue(current.getTextSize()>previous.getTextSize());
        Assert.assertEquals(android.graphics.Color.WHITE,current.getCurrentTextColor());
        android.animation.ValueAnimator widthShift=ReflectionHelpers.getField(s,"lyricColumnMotion");
        if(widthShift!=null)widthShift.end();
        View panel=ReflectionHelpers.getField(s,"mediaShell");
        int w=Math.round(386*s.getResources().getDisplayMetrics().density);
        panel.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        panel.layout(0,0,w,panel.getMeasuredHeight());
        ReflectionHelpers.callInstanceMethod(s,"setLyrics",
            ReflectionHelpers.ClassParameter.from(String[].class,new String[]{"Agora","Depois","Final"}),
            ReflectionHelpers.ClassParameter.from(long.class,2000L));
        android.animation.ValueAnimator motion=ReflectionHelpers.getField(s,"lyricMotion");
        Assert.assertNotNull(motion);
        motion.setCurrentPlayTime(120);
        panel.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        panel.layout(0,0,w,panel.getMeasuredHeight());
        Assert.assertEquals("Depois", current.getText().toString());
        Assert.assertTrue(current.getTranslationY()>0);
        Assert.assertTrue(outgoing.getTranslationY()<0);
        motion.end();
        Assert.assertEquals(0f,current.getTranslationY(),.01f);
        Assert.assertEquals(View.INVISIBLE,outgoing.getVisibility());
        android.animation.ValueAnimator entered=ReflectionHelpers.getField(s,"lyricPresence");
        entered.end();
        ReflectionHelpers.callInstanceMethod(s,"setLyrics",
            ReflectionHelpers.ClassParameter.from(String[].class,null),
            ReflectionHelpers.ClassParameter.from(long.class,-1L));
        android.animation.ValueAnimator leaving=ReflectionHelpers.getField(s,"lyricPresence");
        Assert.assertEquals(View.VISIBLE,column.getVisibility());
        leaving.setCurrentPlayTime(80);
        Assert.assertTrue(column.getAlpha()>0 && column.getAlpha()<1);
        leaving.end();
        Assert.assertEquals(View.INVISIBLE,column.getVisibility());
        ReflectionHelpers.callInstanceMethod(s,"setLyrics",
            ReflectionHelpers.ClassParameter.from(String[].class,new String[]{"Novo","Outros","Versos","0"}),
            ReflectionHelpers.ClassParameter.from(long.class,100L));
        android.animation.ValueAnimator arriving=ReflectionHelpers.getField(s,"lyricPresence");
        arriving.end();
        Assert.assertEquals(View.VISIBLE,column.getVisibility());
        Assert.assertEquals(1f,column.getAlpha(),.01f);
        Assert.assertEquals("Novo",previous.getText().toString());
        Assert.assertTrue(previous.getTextSize()>current.getTextSize());

    }
    {
        android.widget.ImageButton monitor=ReflectionHelpers.getField(s,"pcButton");monitor.performClick();
        IslandMonitorPanel panel=ReflectionHelpers.getField(s,"monitorPanel");
        Assert.assertEquals(View.VISIBLE,panel.getVisibility());
        Assert.assertNull(Shadows.shadowOf((android.app.Application)c).getNextStartedActivity());
        android.view.MotionEvent outside=android.view.MotionEvent.obtain(0,0,android.view.MotionEvent.ACTION_OUTSIDE,0,0,0);
        View pill=ReflectionHelpers.getField(s,"pill");Assert.assertFalse(pill.dispatchTouchEvent(outside));outside.recycle();
        Assert.assertFalse(ReflectionHelpers.<Boolean>getField(s,"expanded"));
    }
    owner.destroy();media.release();
  }
  @Test public void lyricShowsCurrentAndNeighbors(){
     String[] rows=LyricsStore.around(LyricsStore.parse("[00:01]A\n[00:02]B\n[00:03]C"),2500);
     Assert.assertArrayEquals(new String[]{"A","B","C"},rows);
  }
}
