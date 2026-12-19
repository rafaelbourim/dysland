package com.bourim.lumapad;

import android.app.Activity;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ImageButton;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;
import java.util.Locale;

/** Owns just one user-initiated, touch-sized overlay, never a screen-wide window. */
public final class IslandService extends Service {
    private static final String STOP = "com.bourim.lumapad.action.STOP_ISLAND";
    private static final String CHANNEL = "luma_island_overlay";
    private static final int NOTICE = 1501;
    private static volatile boolean running;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private LinearLayout pill;
    private TextView summary, lyrics;
    private ImageButton playbackButton, shuffleButton, saveButton;
    private ImageButton pcButton, spotifyButton, reverseMonitorButton;
    private MediaController controller;
    private android.animation.ValueAnimator morph;
    private LinearLayout details, player;
    private ImageButton previousButton, nextButton;
    private SeekBar progress;
    private ImageView tinyArt;
    private ArtPanel artwork;
    private WaveTrack wave;
    private boolean lightIsland;
    private TextView trackTitle, trackArtist, playedAt, lengthLabel, lyricPrevious, lyricNext;
    private NotificationPeek notices;

    private boolean wide;
    private LinearLayout compact, nowPlaying, timeRow;
    private FrameLayout wordLane;
    private LinearLayout museRow;
    private ImageView museIcon;
    private MusePulse musePulse;
    private FrameLayout compactStack;
    private boolean compactMorphing, envelopeAnimating;
    private int pendingSettledWidth,pendingSettledHeight;
    private int waveformMode;
    private boolean micActive;
    private android.media.AudioManager microphoneManager;
    private final android.media.AudioManager.AudioRecordingCallback recordingStatus =
        new android.media.AudioManager.AudioRecordingCallback() {
            @Override public void onRecordingConfigChanged(java.util.List<android.media.AudioRecordingConfiguration> config){
                applyRecordingState(config);
            }
        };
    private void applyRecordingState(java.util.List<android.media.AudioRecordingConfiguration> config){
        boolean active=false;
        if(config!=null) for(android.media.AudioRecordingConfiguration item:config){
            if(item.isClientSilenced())continue;
            int source=item.getClientAudioSource();
            if(source==android.media.MediaRecorder.AudioSource.MIC
              ||source==android.media.MediaRecorder.AudioSource.DEFAULT
              ||source==android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION
              ||source==android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION
              ||source==android.media.MediaRecorder.AudioSource.CAMCORDER
              ||source==android.media.MediaRecorder.AudioSource.UNPROCESSED
              ||source==android.media.MediaRecorder.AudioSource.VOICE_PERFORMANCE){active=true;break;}
        }
        if(micActive!=active){
            micActive=active;
            if(active&&!MuseWindowIndicator.visible&&museSelected())holdGenericMic(420L);
            else if(!active)clearMicGrace();
            android.util.Log.d("DyslandMic",active?"microphone_active":"microphone_idle");
            if(running)update();
        }
    }
    private long genericMicAfter;
    private final Runnable micGraceExpired=()->{if(running)update();};
    private boolean museSelected(){
        try {
            android.content.ContentResolver cr=getContentResolver();
            ComponentName selected=ComponentName.unflattenFromString(
                    java.util.Objects.toString(android.provider.Settings.Secure.getString(cr,"assistant"),""));
            if(selected==null)selected=ComponentName.unflattenFromString(
                    java.util.Objects.toString(android.provider.Settings.Secure.getString(cr,"voice_interaction_service"),""));
            return selected!=null&&MuseWindowIndicator.PACKAGE.equals(selected.getPackageName());
        }catch(RuntimeException unavailable){return false;}
    }
    private void holdGenericMic(long delay){
        long deadline=SystemClock.uptimeMillis()+delay;
        if(deadline<=genericMicAfter)return;
        genericMicAfter=deadline;
        handler.removeCallbacks(micGraceExpired);
        handler.postAtTime(micGraceExpired,deadline+1);
    }
    private void clearMicGrace(){
        genericMicAfter=0L;
        handler.removeCallbacks(micGraceExpired);
    }
    private FocusIslandPanel focusPanel;
    private IslandIconAction focusAction, filesAction, textAction, sketchAction, musicAction;
    private UsbInboxPanel fileInbox;
    private IslandExchangePanel exchangePanel;
    private int exchangePage;
    private boolean switchingPanel;

    private void selectIslandPanel(int page){
        final boolean visible=expanded;
        if(page!=1&&exchangePanel!=null)exchangePanel.clearText();
        if(editingMonitor)hideMonitorKeyboard();
        exchangePage=page>=1&&page<=3?page:0;
        focusMode=page==6;
        usbKeyboardMode=page==5;
        monitorMode=page!=0;
        expanded=true;
        if(page==4)monitorPanel.reload();
        if(page==2)fileInbox.reload();
        if(page==1||page==3)exchangePanel.showPage(page);
        switchingPanel=visible;
        adjust();
        switchingPanel=false;
        View target=page==0?mediaShell:page==1||page==3?exchangePanel:page==2?fileInbox:
                page==4?monitorPanel:page==5?usbKeyboardPanel:focusPanel;
        if(target!=null&&visible&&android.animation.ValueAnimator.areAnimatorsEnabled()){
            target.animate().cancel();target.setAlpha(.36f);target.setTranslationY(dp(4));
            target.animate().alpha(1f).translationY(0f).setDuration(260L).start();
        }
    }
    private void railButton(LinearLayout row,View button){
        row.addView(button,new LinearLayout.LayoutParams(dp(36),dp(44)));
    }
    private boolean focusMode;
    private final Runnable museChange = () -> {
        if(MuseWindowIndicator.visible)clearMicGrace();
        else if(micActive)holdGenericMic(420L);
        if(running)update();
    };
    private LinearLayout actionRail;
    private TextView lyricOutgoing;
    private TextView[] lyricGhosts;
    private VersePose[] verseStarts;
    private VersePose[] verseExits;
    private float verseMotionProgress, verseDirection, verseStep;
    private boolean openingShell;
    private static final class VersePose {
        final String text;
        final float x,y,size,alpha;
        final boolean active;
        VersePose(TextView line,boolean active){
            text=line.getText().toString();
            x=line.getTranslationX();y=(line.getTop()+line.getBottom())*.5f+line.getTranslationY();
            size=line.getTextSize()*line.getScaleY();alpha=line.getAlpha();this.active=active;
        }
    }
    private int activeLyricSlot=-1;
    private int mediaPanelHeight;
    private boolean lyricShown, lyricColumnWanted, fadingOldTrack;
    private String[] queuedLyricWindow;
    private long queuedLyricPosition;
    private android.animation.ValueAnimator lyricColumnMotion;
    private android.animation.ValueAnimator lyricPresence;
    private PlaybackState lyricAnchor;
    private java.util.function.LongFunction<String[]> lyricTimeline;
    private String lyricTrack="", lyricSourceKey="";
    private final Runnable lyricPulse=new Runnable(){
        @Override public void run(){
            if(!expanded||monitorMode||lyricAnchor==null||lyricTimeline==null)return;
            long now=SystemClock.elapsedRealtime();
            long pos=position(lyricAnchor,lyricAnchor.getState()==PlaybackState.STATE_PLAYING);
            if(pending!=null&&now<pending.due-5150)pos=pending.at;
            syncLyricWindow(lyricSourceKey,pos<0?null:lyricTimeline.apply(pos),pos);
            if(lyricAnchor.getState()==PlaybackState.STATE_PLAYING)handler.postDelayed(this,40);
        }
    };
    private MediaSessionStamp pending;
    private boolean scrubbing;
    private long trackDuration;
    private MediaController seekController;
    private String mediaKey, coverKey;
    private MediaController visualController, observedController;
    private final MediaController.Callback immediateMedia=new MediaController.Callback(){
        @Override public void onMetadataChanged(MediaMetadata meta){if(running)update();}
        @Override public void onPlaybackStateChanged(PlaybackState change){if(running)update();}
        @Override public void onSessionDestroyed(){bindController(null);if(running)update();}
    };
    private void bindController(MediaController target){
        if(observedController==target||observedController!=null&&target!=null&&observedController.getSessionToken().equals(target.getSessionToken()))return;
        if(observedController!=null){try{observedController.unregisterCallback(immediateMedia);}catch(RuntimeException ignored){}}
        observedController=target;
        if(target!=null){try{target.registerCallback(immediateMedia,handler);}catch(RuntimeException ignored){observedController=null;}}
    }
    private long lastSessionAt, missingCoverAt;
    private android.graphics.Bitmap recentCover;
    private CoverLoader coverLoader;
    private boolean closingPanel, monitorMode, editingMonitor;
    private IslandMonitorPanel monitorPanel;
    private boolean usbKeyboardMode;
    private LinearLayout usbKeyboardPanel;
    private ImageButton usbKeyboardButton;
    private IslandIconAction usbKeyboardConnect,usbKeyboardBack;
    private TextView usbKeyboardTitle;
    private FrameLayout mediaShell;
    private android.animation.ValueAnimator lyricMotion;
    private String lyricKey="";
    private long lastLyricPosition=-1;
    private static final class MediaSessionStamp {
        final android.media.session.MediaSession.Token token;
        final long at, due;
        MediaSessionStamp(android.media.session.MediaSession.Token t,long x){token=t;at=x;due=SystemClock.elapsedRealtime()+6000;}
    }
    private int currentWidth,currentOverlayHeight;
    private boolean preparingMotion;
    private boolean expanded;
    private boolean receiveScreenEvents;
    private final BroadcastReceiver screenEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent event) {
            if (Intent.ACTION_SCREEN_OFF.equals(event.getAction())) {
                IslandNotifications.clear();AutoLyrics.cancelPending();
                controller = null;visualController=null;bindController(null);
                expanded = false;
                removePill();
            } else if (running) update();
        }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!Settings.canDrawOverlays(IslandService.this)) { stopSelf(); return; }
            update();
            handler.postDelayed(this, pill == null ? 1500 : expanded ? 250 : 500);
        }
    };

    public static boolean isRunning() { return running; }

    /** Call from a user click while the host Activity is visible. */
    public static boolean enable(Activity host) {
        try {
            if (!Settings.canDrawOverlays(host)) {
                host.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + host.getPackageName())));
                return false;
            }
            IslandStartup.setWanted(host,true);
            host.startForegroundService(new Intent(host, IslandService.class));
            return true;
        } catch (RuntimeException denied) {
            Toast.makeText(host, "Não foi possível abrir a Ilha neste momento.", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    public static void disable(Context context) {
        IslandStartup.setWanted(context,false);
        context.stopService(new Intent(context, IslandService.class));
    }

    /** Optional. Label the Android dialog's wide permission scope before calling. */
    public static void openMediaSettings(Activity host) {
        try { host.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }
        catch (RuntimeException unavailable) {
            Toast.makeText(host, "Configuração de acesso indisponível.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) { IslandStartup.setWanted(this,false);stopSelf();return START_NOT_STICKY; }
        if (!IslandStartup.canRestore(this)) { stopSelf(); return START_NOT_STICKY; }
        final boolean shared=intent!=null&&SharePrintActivity.OPEN_FILES.equals(intent.getAction());
        if (running) {
            if(shared)showSharedPrint();
            return START_STICKY;
        }
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Dysland", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
            PendingIntent stop = PendingIntent.getService(this, NOTICE,
                    new Intent(this, IslandService.class).setAction(STOP),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification notification = new Notification.Builder(this, CHANNEL)
                    .setSmallIcon(iconId("dysland_mono"))
                    .setContentTitle("Dysland ativo")
                    .setContentText("Use Desativar para retirar a ilha da tela.")
                    .setOngoing(true).setVisibility(Notification.VISIBILITY_SECRET)
                    .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null,
                            "Desativar", stop).build()).build();
            startForeground(NOTICE, notification);
            wm = getSystemService(WindowManager.class);
            notices=new NotificationPeek(this,wm);
            coverLoader=new CoverLoader(this,(key,picture)->{
                if(running&&pill!=null&&key.equals(mediaKey)&&(!key.equals(coverKey)||pixelArea(picture)>pixelArea(recentCover))){
                    coverKey=key;setCover(picture);tinyArt.setVisibility(controller!=null?View.VISIBLE:View.GONE);
                }
            });
            running = true;
            MuseWindowIndicator.changed = museChange;
            microphoneManager=getSystemService(android.media.AudioManager.class);
            if(microphoneManager!=null) try{
                microphoneManager.registerAudioRecordingCallback(recordingStatus,handler);
                handler.post(()->{
                    if(running&&microphoneManager!=null) try{
                        applyRecordingState(microphoneManager.getActiveRecordingConfigurations());
                    } catch(RuntimeException ignored){}
                });
            }catch(RuntimeException ignored){microphoneManager=null;}
            IntentFilter screen = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            screen.addAction(Intent.ACTION_USER_PRESENT);
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(screenEvents, screen, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(screenEvents, screen);
            receiveScreenEvents = true;
            handler.post(tick);
            if(shared)handler.post(this::showSharedPrint);
        } catch (RuntimeException unavailable) { stopSelf(); }
        return running?START_STICKY:START_NOT_STICKY;
    }

    private void showSharedPrint(){
        if(SharePrintActivity.peek()==null)return;
        update();
        if(pill!=null&&fileInbox!=null)selectIslandPanel(2);
    }

    private void update() {
        PowerManager power = getSystemService(PowerManager.class);
        KeyguardManager lock = getSystemService(KeyguardManager.class);
        if ((power != null && !power.isInteractive()) || (lock != null && lock.isKeyguardLocked())) {
            removePill();
            IslandNotifications.clear();AutoLyrics.cancelPending();
            expanded = false;
            controller = null;visualController=null;bindController(null);
            return;
        }
        if (pill == null && !makePill()) return;
        if(lightIsland!=IslandTheme.light(this))applyPalette();
        final boolean emptyBefore=controller==null;
        MediaController newSession=findSession();
        if(newSession!=null){visualController=newSession;lastSessionAt=SystemClock.elapsedRealtime();}
        else if(SystemClock.elapsedRealtime()-lastSessionAt>1000 || !mediaGranted())visualController=null;
        controller=visualController;
        bindController(newSession);
        boolean panelOpen=expanded||closingPanel;
        final boolean idlePanel=controller==null&&!monitorMode;
        actionRail.setGravity((idlePanel?Gravity.CENTER_HORIZONTAL:Gravity.START)|Gravity.CENTER_VERTICAL);
        if(expanded&&!monitorMode&&!preparingMotion&&emptyBefore!=(controller==null)){
            handler.post(()->{
                if(!expanded||monitorMode||pill==null||(controller==null)==emptyBefore)return;
                switchingPanel=true;
                try{adjust();}finally{switchingPanel=false;}
            });
        }
        final boolean compactVisible=!expanded||compactMorphing;
        final int newWave=!compactVisible?0:MuseWindowIndicator.visible?1:micActive&&SystemClock.uptimeMillis()>=genericMicAfter?2:0;
        focusPanel.refresh();
        String focusLabel = !compactVisible || newWave!=0 ? null : focusPanel.compactLabel();
        String compactOverride = !compactVisible||newWave!=0?null:UsbInboxPanel.compactLabel();
        if(compactOverride==null&&compactVisible&&newWave==0)compactOverride=ConnectionIslandStatus.compactLabel();
        if(compactOverride==null)compactOverride=focusLabel;
        String keyboardLabel=ConnectionIslandStatus.keyboardLabel();
        if(!TextUtils.equals(usbKeyboardTitle.getText(),keyboardLabel))usbKeyboardTitle.setText(keyboardLabel);
        showWaveform(newWave,!compactVisible);
        compact.setEnabled(!expanded&&!compactMorphing&&newWave==0);
        compactStack.setImportantForAccessibility(expanded||compactMorphing?View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS:View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if(monitorPanel!=null){monitorPanel.setVisibility(panelOpen&&monitorMode&&!usbKeyboardMode&&!focusMode&&exchangePage==0?View.VISIBLE:View.GONE);
            usbKeyboardPanel.setVisibility(panelOpen&&monitorMode&&usbKeyboardMode?View.VISIBLE:View.GONE);
            focusPanel.setVisibility(panelOpen&&focusMode?View.VISIBLE:View.GONE);
            fileInbox.setVisibility(panelOpen&&exchangePage==2?View.VISIBLE:View.GONE);
            exchangePanel.setVisibility(panelOpen&&(exchangePage==1||exchangePage==3)?View.VISIBLE:View.GONE);
            musicAction.setSelected(!monitorMode);
            pcButton.setSelected(monitorMode&&!usbKeyboardMode&&!focusMode&&exchangePage==0);
            usbKeyboardButton.setSelected(usbKeyboardMode);focusAction.setSelected(focusMode);
            textAction.setSelected(exchangePage==1);filesAction.setSelected(exchangePage==2);sketchAction.setSelected(exchangePage==3);
            mediaShell.setVisibility(monitorMode||idlePanel?View.GONE:View.VISIBLE);}
        if(!expanded&&!preparingMotion&&!envelopeAnimating&&(morph==null||!morph.isRunning())){
            WindowManager.LayoutParams compactBounds=layout();
            if(compactBounds.width!=currentWidth)resize(pill,compactBounds,compactBounds.width);
        }
        PlaybackState state = controller == null ? null : controller.getPlaybackState();
        boolean playing = state != null && state.getState() == PlaybackState.STATE_PLAYING;
        MediaMetadata metadata=controller==null?null:controller.getMetadata();
        String realTrack=null;
        if(metadata!=null){
            realTrack=metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
            if(TextUtils.isEmpty(realTrack))realTrack=metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        }
        // The player may supply separate catalogue and presentation titles. Keep
        // the former for matching the recording, but honor the latter in both labels.
        String displayTrack=metadata==null?null:metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        String track=TextUtils.isEmpty(displayTrack)||displayTrack.trim().isEmpty()
                ? (TextUtils.isEmpty(realTrack)?"Mídia":realTrack) : displayTrack;
        syncMediaBacking();
        if(notices!=null)notices.sync(IslandNotifications.recent(this),currentWidth,Math.max(dp(46),currentOverlayHeight));
        String label=compactOverride!=null?compactOverride:(controller!=null?track:"");

        summary.setVisibility(compactVisible&&controller==null&&compactOverride==null?View.GONE:View.VISIBLE);
        pcButton.setVisibility(panelOpen?View.VISIBLE:View.GONE);
        spotifyButton.setVisibility(panelOpen&&!monitorMode&&controller!=null&&SpotifyLink.PACKAGE.equals(controller.getPackageName())?View.VISIBLE:View.GONE);

        if(!TextUtils.equals(summary.getText(),label))summary.setText(label);
        boolean hasMedia=controller!=null;
        nowPlaying.setVisibility(panelOpen?View.VISIBLE:View.GONE);
        trackTitle.setVisibility(hasMedia?View.VISIBLE:View.GONE);trackArtist.setVisibility(hasMedia?View.VISIBLE:View.GONE);
        String artist=metadata==null?null:metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if(TextUtils.isEmpty(artist)&&metadata!=null)artist=metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        smoothLabel(trackTitle,track);
        smoothLabel(trackArtist,TextUtils.isEmpty(artist)?"":artist);
        String key=controller==null?"":controller.getSessionToken().hashCode()+"/"+realTrack+"/"+artist;
        if(!key.equals(mediaKey)){mediaKey=key;missingCoverAt=SystemClock.elapsedRealtime();}
        android.graphics.Bitmap art=bestCover(metadata);
        if(art!=null&&(!key.equals(coverKey)||pixelArea(art)>pixelArea(recentCover)*1.32)){
            coverKey=key;
            setCover(art);
        }else if(art==null&&!key.equals(coverKey)&&SystemClock.elapsedRealtime()-missingCoverAt>1300&&recentCover!=null){
            coverKey=null;setCover(null);
        }
        if(coverLoader!=null&&metadata!=null&&(!key.equals(coverKey)||recentCover==null||pixelArea(recentCover)<720L*720L))coverLoader.request(key,metadata,key.equals(coverKey)&&recentCover!=null);
        tinyArt.setVisibility(compactOverride==null&&controller!=null&&recentCover!=null?View.VISIBLE:View.GONE);
        if(!preparingMotion&&!envelopeAnimating&&(morph==null||!morph.isRunning()))artwork.setMix(panelOpen&&controller!=null&&!monitorMode?1f:0f);
        long actions = state == null ? 0 : state.getActions();
        boolean canToggle = (actions & PlaybackState.ACTION_PLAY_PAUSE) != 0
                || (actions & (playing ? PlaybackState.ACTION_PAUSE : PlaybackState.ACTION_PLAY)) != 0;
        playbackButton.setVisibility(panelOpen && canToggle ? View.VISIBLE : View.GONE);
        previousButton.setVisibility(panelOpen && (actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0 ? View.VISIBLE : View.GONE);
        nextButton.setVisibility(panelOpen && (actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0 ? View.VISIBLE : View.GONE);
        player.setVisibility(panelOpen && (canToggle || previousButton.getVisibility()==View.VISIBLE || nextButton.getVisibility()==View.VISIBLE) ? View.VISIBLE : View.GONE);
        playbackButton.setImageResource(iconId(playing?"media_pause":"media_play"));
        playbackButton.setContentDescription(playing?"Pausar":"Reproduzir");
        boolean shuffle=customAction(state,true)!=null,save=customAction(state,false)!=null;
        shuffleButton.setVisibility(panelOpen&&shuffle?View.VISIBLE:View.GONE);
        saveButton.setVisibility(panelOpen&&save?View.VISIBLE:View.GONE);
        if(panelOpen&&(shuffle||save))player.setVisibility(View.VISIBLE);
        trackDuration=metadata==null?0:metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
        long played=state==null?0:position(state,playing);
        if(pending!=null){
            if(controller==null||!pending.token.equals(controller.getSessionToken())||SystemClock.elapsedRealtime()>pending.due || Math.abs(played-pending.at)<1800){pending=null;}
            else played=pending.at;
        }
        boolean seekVisible=panelOpen&&state!=null&&trackDuration>0&&state.getPosition()>=0;
        progress.setVisibility(seekVisible?View.VISIBLE:View.GONE);
        timeRow.setVisibility(seekVisible?View.VISIBLE:View.GONE);
        progress.setEnabled(seekVisible&&(actions&PlaybackState.ACTION_SEEK_TO)!=0);
        wave.setMoving(seekVisible&&playing&&android.animation.ValueAnimator.areAnimatorsEnabled());
        if(seekVisible&&!scrubbing){
            progress.setProgress((int)Math.min(1000,played*1000d/trackDuration));
            playedAt.setText(time(played));lengthLabel.setText(time(trackDuration));
        }
        handler.removeCallbacks(lyricPulse);
        boolean lyricMode=expanded&&!monitorMode&&state!=null&&state.getPosition()>=0&&!TextUtils.isEmpty(realTrack);
        if(!lyricMode){
            lyricAnchor=null;lyricTimeline=null;
            AutoLyrics.cancelPending();
            cancelLyricHandoff();
            if(!closingPanel){setLyrics(null,-1);setLyricColumn(false);}
        }else{
            java.util.TreeMap<Long,String> local=LyricsStore.source(this,realTrack);
            String album=metadata==null?null:metadata.getString(MediaMetadata.METADATA_KEY_ALBUM);
            SyncedLrc online=local==null&&metadata!=null?AutoLyrics.source(this,realTrack,artist,album,trackDuration):null;
            lyricSourceKey=key+"|"+album+"|"+trackDuration;
            lyricAnchor=state;
            lyricTimeline=local!=null?t->LyricCarousel.at(local,t):online!=null?online::rolling:null;
            if(lyricTimeline!=null)lyricPulse.run();
            // A lookup isn't a lyric window. Do not reserve layout space for any pending/missing result.
            else syncLyricWindow(lyricSourceKey,null,-1);
        }
    }

    private void cancelLyricHandoff(){
        fadingOldTrack=false;queuedLyricWindow=null;queuedLyricPosition=-1;
        lyricTrack="";lyricSourceKey="";
    }

    private void syncLyricWindow(String track,String[] rows,long position){
        boolean changed=!track.equals(lyricTrack);
        lyricTrack=track;
        if(fadingOldTrack){
            queuedLyricWindow=rows;queuedLyricPosition=position;
            return;
        }
        // Keep the previous words on-screen just long enough to leave cleanly. If a cached
        // next window arrives before the fade completes, retain the column and avoid a left/right twitch.
        if(changed&&lyricShown&&android.animation.ValueAnimator.areAnimatorsEnabled()){
            fadingOldTrack=true;
            queuedLyricWindow=rows;queuedLyricPosition=position;
            setLyrics(null,-1);
            return;
        }
        renderLyricWindow(rows,position);
    }

    private void completeLyricHandoff(){
        if(!fadingOldTrack)return;
        String[] next=queuedLyricWindow;
        long position=queuedLyricPosition;
        fadingOldTrack=false;queuedLyricWindow=null;queuedLyricPosition=-1;
        renderLyricWindow(next,position);
    }

    private void renderLyricWindow(String[] rows,long position){
        if(hasLyricWindow(rows))setLyrics(rows,position);
        else{setLyrics(null,-1);setLyricColumn(false);}
    }

    private boolean mediaGranted(){
        NotificationManager n=getSystemService(NotificationManager.class);
        return n!=null&&n.isNotificationListenerAccessGranted(new ComponentName(this,IslandNotifications.class));
    }
    private static long pixelArea(android.graphics.Bitmap b){return b==null||b.isRecycled()?0:(long)b.getWidth()*b.getHeight();}
    private android.graphics.Bitmap bestCover(MediaMetadata m){
        if(m==null)return null;android.graphics.Bitmap best=null;
        for(String k:new String[]{MediaMetadata.METADATA_KEY_ART,MediaMetadata.METADATA_KEY_ALBUM_ART,MediaMetadata.METADATA_KEY_DISPLAY_ICON}){
            android.graphics.Bitmap b=m.getBitmap(k);if(pixelArea(b)>pixelArea(best))best=b;
        }
        return best;
    }
    private void setCover(android.graphics.Bitmap next){
        android.graphics.Bitmap old=recentCover;recentCover=next;artwork.setArt(next);
        int accent=lightIsland?IslandTheme.LIGHT_ACCENT:next==null?0xffb4d2ff:artwork.accent();
        wave.tint=accent;wave.invalidateSelf();
        progress.setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
        if(next==null){tinyArt.setImageDrawable(null);return;}
        if(old==null||!android.animation.ValueAnimator.areAnimatorsEnabled()){tinyArt.setImageBitmap(next);return;}
        android.graphics.drawable.TransitionDrawable blend=new android.graphics.drawable.TransitionDrawable(new android.graphics.drawable.Drawable[]{
            new android.graphics.drawable.BitmapDrawable(getResources(),old),new android.graphics.drawable.BitmapDrawable(getResources(),next)});
        blend.setCrossFadeEnabled(false);tinyArt.setImageDrawable(blend);blend.startTransition(145);
    }
    private void smoothLabel(TextView label,String next){
        if(next.equals(label.getTag()))return;
        label.setTag(next);label.animate().cancel();
        if(label.getText().length()==0||!expanded||!android.animation.ValueAnimator.areAnimatorsEnabled()){
            label.setAlpha(1);label.setTranslationY(0);label.setText(next);return;
        }
        label.animate().alpha(.05f).translationY(-dp(5)).setDuration(146).withEndAction(()->{
            if(!next.equals(label.getTag()))return;
            label.setText(next);label.setTranslationY(dp(5));
            label.animate().alpha(1).translationY(0).setDuration(232).setInterpolator(new android.view.animation.PathInterpolator(.22f,.75f,.24f,1f)).start();
        }).start();
    }
    private void blur(View v,float strength){blur(v,strength,strength);}
    private void blur(View v,float x,float y){
        if(!(v instanceof GlyphMotionText))return;
        float d=getResources().getDisplayMetrics().density;
        ((GlyphMotionText)v).motion(d*x,d*y);
    }
    private static boolean hasLyricWindow(String[] rows){
        return rows!=null&&rows.length>=3&&(!TextUtils.isEmpty(rows[0])||!TextUtils.isEmpty(rows[1])||!TextUtils.isEmpty(rows[2]));
    }
    private void setLyrics(String[] rows,long pos){
        if(openingShell&&hasLyricWindow(rows))return;
        if(!hasLyricWindow(rows)){
            if(lyricMotion!=null)lyricMotion.cancel();
            lyricKey="";lastLyricPosition=-1;activeLyricSlot=-1;
            if(lyricShown)transitionLyricPresence(false);
            return;
        }
        setLyricColumn(true);
        if(!lyricShown)transitionLyricPresence(true);
        String key=String.join("\n",rows);
        if(key.equals(lyricKey))return;
        TextView[] slots={lyricPrevious,lyrics,lyricNext};
        int oldSlot=activeLyricSlot, target=rows.length>3?Integer.parseInt(rows[3]):1;
        boolean animate=!lyricKey.isEmpty()&&wordLane.getHeight()>0
                &&android.animation.ValueAnimator.areAnimatorsEnabled();
        VersePose[] old=new VersePose[3];
        for(int i=0;i<3;i++)old[i]=new VersePose(slots[i],i==oldSlot);
        float dir=lastLyricPosition>pos?-1f:1f;
        lastLyricPosition=pos;lyricKey=key;activeLyricSlot=target;
        if(lyricMotion!=null){lyricMotion.removeAllListeners();lyricMotion.cancel();lyricMotion=null;}
        for(int i=0;i<3;i++){
            slots[i].setText(rows[i]);styleLyric(slots[i],i==target);
        }
        resetLyricMotion();
        if(!animate)return;
        verseDirection=dir;
        float centerStep=Math.abs(old[2].y-old[0].y)*.5f;
        verseStep=Math.max(dp(24),Math.min(dp(58),centerStep));
        verseStarts=new VersePose[3];verseExits=new VersePose[3];
        boolean[] used=new boolean[3];
        // Infer an order-preserving shift, including repeated refrains.
        int shift=0, best=-1;
        for(int d=-2;d<=2;d++){
            int score=0;
            for(int i=0;i<3;i++){
                int j=i+d;
                if(j>=0&&j<3&&!rows[i].isEmpty()&&rows[i].equals(old[j].text))score+=10;
            }
            if(d==0||Integer.signum(d)==(int)dir)score++;
            if(d!=0&&Integer.signum(d)==(int)dir)score++;
            if(score>best){shift=d;best=score;}
        }
        for(int i=0;i<3;i++){
            int j=i+shift;
            if(j>=0&&j<3&&!rows[i].isEmpty()&&rows[i].equals(old[j].text)){
                verseStarts[i]=old[j];used[j]=true;
            }
        }
        for(int j=0;j<3;j++){
            if(used[j]||old[j].text.isEmpty())continue;
            verseExits[j]=old[j];TextView ghost=lyricGhosts[j];
            ghost.setText(old[j].text);styleLyric(ghost,old[j].active);
            ghost.setVisibility(View.VISIBLE);
        }
        verseMotionProgress=0f;
        applyVerseFrame();
        lyricMotion=android.animation.ValueAnimator.ofFloat(0f,1f);
        lyricMotion.setDuration(380);
        lyricMotion.setInterpolator(new android.view.animation.PathInterpolator(.22f,.74f,.28f,1f));
        lyricMotion.addUpdateListener(a->{verseMotionProgress=(Float)a.getAnimatedValue();applyVerseFrame();});
        lyricMotion.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a){resetLyricMotion();}
        });
        lyricMotion.start();
    }
    private void applyVerseFrame(){
        if(verseStarts==null)return;
        float u=verseMotionProgress, remaining=1f-u;
        TextView[] slots={lyricPrevious,lyrics,lyricNext};
        for(int i=0;i<3;i++){
            TextView line=slots[i];VersePose prior=verseStarts[i];
            boolean primary=i==activeLyricSlot;
            float endX=primary?0:dp(LyricMotionStyle.SECONDARY_X);
            float endY=(line.getTop()+line.getBottom())*.5f;
            float delta=prior==null?verseDirection*verseStep:prior.y-endY;
            float startX=prior==null?endX:prior.x;
            float endAlpha=primary?1f:LyricMotionStyle.SECONDARY_ALPHA;
            float startAlpha=prior==null?0f:prior.alpha;
            float ratio=prior==null?1f:prior.size/Math.max(1f,line.getTextSize());
            line.setTranslationY(delta*remaining);line.setTranslationX(startX+(endX-startX)*u);
            line.setAlpha(startAlpha+(endAlpha-startAlpha)*u);
            line.setScaleX(1+(ratio-1)*remaining);line.setScaleY(line.getScaleX());
            float streak=(float)Math.sin(Math.PI*u)*Math.min(1f,Math.abs(delta)/Math.max(1f,verseStep));
            float fromSoft=prior==null||!prior.active?1:0, toSoft=primary?0:1;
            float softness=fromSoft*remaining+toSoft*u;
            blur(line,softness*LyricMotionStyle.SECONDARY_BLUR_X+2.2f*streak,
                    softness*LyricMotionStyle.SECONDARY_BLUR_Y+8f*streak);
        }
        for(int j=0;j<3;j++){
            VersePose out=verseExits[j];if(out==null)continue;
            TextView ghost=lyricGhosts[j];
            float ownY=(ghost.getTop()+ghost.getBottom())*.5f;
            ghost.setTranslationX(out.x);
            ghost.setTranslationY(out.y-ownY-verseDirection*verseStep*u);
            ghost.setAlpha(out.alpha*remaining);
            float scale=out.size/Math.max(1f,ghost.getTextSize());
            ghost.setScaleX(scale);ghost.setScaleY(scale);
            float soft=out.active?0f:1f;
            blur(ghost,soft*LyricMotionStyle.SECONDARY_BLUR_X+2f*u,soft*LyricMotionStyle.SECONDARY_BLUR_Y+8f*u);
        }
    }
    private void setLyricColumn(boolean reserve){
        if(wordLane==null||lyricColumnWanted==reserve)return;
        lyricColumnWanted=reserve;
        if(lyricColumnMotion!=null){
            lyricColumnMotion.removeAllListeners();lyricColumnMotion.cancel();lyricColumnMotion=null;
        }
        final FrameLayout lane=wordLane;
        final LinearLayout.LayoutParams params=(LinearLayout.LayoutParams)lane.getLayoutParams();
        final float before=params.weight, after=reserve?1f:0f;
        if(reserve&&lane.getVisibility()==View.GONE)lane.setVisibility(View.INVISIBLE);
        if(!android.animation.ValueAnimator.areAnimatorsEnabled()||preparingMotion||!mediaShell.isLaidOut()&&before==0f){
            params.weight=after;lane.setLayoutParams(params);
            if(!reserve)lane.setVisibility(View.GONE);
            return;
        }
        lyricColumnMotion=android.animation.ValueAnimator.ofFloat(before,after);
        lyricColumnMotion.setDuration(reserve?285:315);
        lyricColumnMotion.setInterpolator(new android.view.animation.PathInterpolator(.22f,.68f,.30f,1f));
        lyricColumnMotion.addUpdateListener(a->{params.weight=(Float)a.getAnimatedValue();lane.requestLayout();});
        lyricColumnMotion.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a){
                params.weight=after;lane.requestLayout();
                if(!reserve)lane.setVisibility(View.GONE);
                lyricColumnMotion=null;
            }
        });
        lyricColumnMotion.start();
    }
    private void transitionLyricPresence(boolean visible){
        if(lyricPresence!=null){lyricPresence.removeAllListeners();lyricPresence.cancel();lyricPresence=null;}
        lyricShown=visible;
        if(!android.animation.ValueAnimator.areAnimatorsEnabled()){
            wordLane.setAlpha(visible?1f:0f);wordLane.setTranslationY(0);blur(wordLane,0);
            wordLane.setVisibility(visible?View.VISIBLE:View.INVISIBLE);
            return;
        }
        wordLane.setVisibility(View.VISIBLE);
        float from=wordLane.getAlpha(),to=visible?1f:0f;
        lyricPresence=android.animation.ValueAnimator.ofFloat(0f,1f);
        lyricPresence.setDuration(visible?345:230);
        lyricPresence.setInterpolator(new android.view.animation.PathInterpolator(.21f,.73f,.28f,1f));
        lyricPresence.addUpdateListener(a->{
            float u=(Float)a.getAnimatedValue(),alpha=from+(to-from)*u;
            wordLane.setAlpha(alpha);wordLane.setTranslationY((1-alpha)*dp(6)*(visible?1:-1));
            // Apply effects to text only: the column never becomes a visible compositing surface.
            for(TextView line:new TextView[]{lyricPrevious,lyrics,lyricNext}){
                boolean active=(line==lyricPrevious?0:line==lyrics?1:2)==activeLyricSlot;
                blur(line,(active?0:LyricMotionStyle.SECONDARY_BLUR_X)+(1-alpha)*1.7f,
                          (active?0:LyricMotionStyle.SECONDARY_BLUR_Y)+(1-alpha)*4.4f);
            }
        });
        lyricPresence.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a){
                wordLane.setTranslationY(0);blur(wordLane,0);
                if(!visible&&wordLane.getVisibility()!=View.GONE)wordLane.setVisibility(View.INVISIBLE);
                if(!visible)completeLyricHandoff();
            }
        });
        lyricPresence.start();
    }
    private void resetLyricMotion(){
        TextView[] slots={lyricPrevious,lyrics,lyricNext};
        for(int i=0;i<slots.length;i++){
            TextView line=slots[i];boolean active=i==activeLyricSlot;
            line.setTranslationX(active?0:dp(LyricMotionStyle.SECONDARY_X));line.setTranslationY(0);
            line.setAlpha(active?1f:LyricMotionStyle.SECONDARY_ALPHA);
            line.setScaleX(1);line.setScaleY(1);
            blur(line,active?0:LyricMotionStyle.SECONDARY_BLUR_X,active?0:LyricMotionStyle.SECONDARY_BLUR_Y);
        }
        verseStarts=null;verseExits=null;
        for(TextView ghost:lyricGhosts){
            ghost.setTranslationX(0);ghost.setTranslationY(0);ghost.setAlpha(1);
            ghost.setScaleX(1);ghost.setScaleY(1);blur(ghost,0);ghost.setVisibility(View.INVISIBLE);
        }
    }
    private float lyricBaseSp(boolean active){return active?(wide?20f:17.5f):(wide?13.5f:12.5f);}
    private void setLyricSp(TextView line,float size){
        float px=android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,size,getResources().getDisplayMetrics());
        if(Math.abs(line.getTextSize()-px)>.05f)line.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px);
    }
    private void styleLyric(TextView line,boolean active){
        line.setTextSize(lyricBaseSp(active));
        line.setTypeface(Typeface.DEFAULT,active?Typeface.BOLD:Typeface.NORMAL);
        line.setTextColor(active?(lightIsland?IslandTheme.INK:Color.WHITE):(lightIsland?IslandTheme.DARK_SECONDARY:0xffc3c1c7));
        line.setShadowLayer(0,0,0,0);
    }
    private long position(PlaybackState state,boolean playing){
        return MediaLyricClock.at(state.getPosition(),state.getLastPositionUpdateTime(),SystemClock.elapsedRealtime(),
                state.getPlaybackSpeed(),playing,trackDuration);
    }
    private int iconId(String key){return getResources().getIdentifier(key,"drawable",getPackageName());}
    private ImageButton mediaIcon(String path,String description){
        ImageButton b=new IslandIconAction(this,path,description);
        b.setBackgroundColor(Color.TRANSPARENT);b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(dp(6),dp(9),dp(6),dp(9));b.setFocusable(true);return b;
    }
    private PlaybackState.CustomAction customAction(PlaybackState state,boolean shuffle){
        if(state==null||state.getCustomActions()==null)return null;
        for(PlaybackState.CustomAction a:state.getCustomActions()){
            if(a==null||a.getName()==null)continue;
            String n=java.text.Normalizer.normalize(a.getName().toString().trim().toLowerCase(Locale.ROOT),java.text.Normalizer.Form.NFD).replaceAll("\\p{M}","");
            if(shuffle && (n.equals("shuffle")||n.equals("toggle shuffle")||n.equals("modo aleatorio")||n.equals("reproducao aleatoria")))return a;
            if(!shuffle && (n.equals("save track")||n.equals("add to library")||n.equals("adicionar a biblioteca")||n.equals("salvar faixa")||n.equals("curtir faixa")))return a;
        }
        return null;
    }
    private void sendCustom(boolean shuffle){
        MediaController active=findSession();if(active==null||controller==null||!active.getSessionToken().equals(controller.getSessionToken()))return;
        PlaybackState.CustomAction act=customAction(active.getPlaybackState(),shuffle);
        if(act==null)return;
        try{active.getTransportControls().sendCustomAction(act,null);}catch(RuntimeException ignored){}
    }
    private void openCurrentSpotify(){
        MediaController active=findSession();
        if(active==null||controller==null||!SpotifyLink.PACKAGE.equals(active.getPackageName())
                ||!active.getSessionToken().equals(controller.getSessionToken())){update();return;}
        try{
            PendingIntent session=active.getSessionActivity();
            if(session!=null&&session.isActivity()&&SpotifyLink.PACKAGE.equals(session.getCreatorPackage())){
                if(android.os.Build.VERSION.SDK_INT>=34){
                    android.app.ActivityOptions opts=android.app.ActivityOptions.makeBasic();
                    opts.setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                    session.send(this,0,null,null,null,null,opts.toBundle());
                }else session.send();
                if(expanded)toggleExpanded();
                return;
            }
        }catch(PendingIntent.CanceledException|RuntimeException unavailable){/* try a safe direct destination */}
        try{
            MediaMetadata m=active.getMetadata();
            String uri=null;
            if(m!=null)for(String k:new String[]{MediaMetadata.METADATA_KEY_MEDIA_URI,MediaMetadata.METADATA_KEY_MEDIA_ID}){
                uri=SpotifyLink.uri(m.getString(k));if(uri!=null)break;
            }
            if(uri!=null){
                Intent link=new Intent(Intent.ACTION_VIEW,Uri.parse(uri)).setPackage(SpotifyLink.PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try{startActivity(link);if(expanded)toggleExpanded();return;}catch(android.content.ActivityNotFoundException ignored){}
            }
            Intent app=getPackageManager().getLaunchIntentForPackage(SpotifyLink.PACKAGE);
            if(app!=null){
                startActivity(app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                if(expanded)toggleExpanded();
                return;
            }
        }catch(RuntimeException unavailable){/* no external fallback */}
        Toast.makeText(this,"Não consegui abrir o Spotify.",Toast.LENGTH_SHORT).show();
    }

    private void skip(boolean next) {
        MediaController active=findSession();
        if(active==null || controller==null || !active.getSessionToken().equals(controller.getSessionToken()))return;
        try {
            PlaybackState st=active.getPlaybackState();
            if(st==null || (st.getActions() & (next?PlaybackState.ACTION_SKIP_TO_NEXT:PlaybackState.ACTION_SKIP_TO_PREVIOUS))==0)return;
            if(next)active.getTransportControls().skipToNext();else active.getTransportControls().skipToPrevious();
        } catch(RuntimeException ignored) {}
    }

    private String time(long ms){long sec=Math.max(0,ms)/1000;return String.format(Locale.ROOT,"%d:%02d",sec/60,sec%60);}
    private void seekTo(MediaController target,long value){
        MediaController active=findSession();
        if(active==null||target==null||!active.getSessionToken().equals(target.getSessionToken()))return;
        try {
            PlaybackState state=active.getPlaybackState();
            if(state==null||(state.getActions()&PlaybackState.ACTION_SEEK_TO)==0)return;
            active.getTransportControls().seekTo(value);
            pending=new MediaSessionStamp(active.getSessionToken(),value);
        } catch(RuntimeException ignored) {}
    }

    private MediaController findSession() {
        if (android.os.Build.VERSION.SDK_INT < 27) return null;
        ComponentName grant = new ComponentName(this, IslandNotifications.class);
        NotificationManager notifications = getSystemService(NotificationManager.class);
        try {
            if (notifications == null || !notifications.isNotificationListenerAccessGranted(grant)) return null;
            MediaSessionManager sessions = getSystemService(MediaSessionManager.class);
            if (sessions == null) return null;
            List<MediaController> active = sessions.getActiveSessions(grant);
            MediaController paused = null, buffering=null;
            for (MediaController c : active) {
                PlaybackState p = c.getPlaybackState();
                if (p == null) continue;
                if (p.getState() == PlaybackState.STATE_PLAYING) return c;
                if (paused == null && p.getState() == PlaybackState.STATE_PAUSED) paused = c;
                if(buffering==null&&(p.getState()==PlaybackState.STATE_BUFFERING||p.getState()==PlaybackState.STATE_CONNECTING))buffering=c;
            }
            return buffering!=null?buffering:paused;
        } catch (RuntimeException unavailable) { return null; }
    }

    private boolean makePill() {
        compactMorphing=false;envelopeAnimating=false;pendingSettledWidth=0;pendingSettledHeight=0;
        LinearLayout ui = new LinearLayout(this){
            @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
                super.onSizeChanged(w,h,oldW,oldH);
                if(android.os.Build.VERSION.SDK_INT<33){
                    if(this==pill&&pendingSettledWidth>0){
                        final int expectedW=pendingSettledWidth,expectedH=pendingSettledHeight;
                        post(()->finishLegacySettledContent(this,expectedW,expectedH));
                    }else if(!envelopeAnimating&&this==pill&&artwork!=null){
                        artwork.visualWidth=0;artwork.visualHeight=0;
                        artwork.invalidateSelf();invalidateOutline();
                    }
                    return;
                }
                if(this==pill&&pendingSettledWidth>0){
                    final int expectedW=pendingSettledWidth,expectedH=pendingSettledHeight;
                    post(()->finishSettledContent(this,expectedW,expectedH));
                }
                if(this==pill&&!envelopeAnimating&&artwork!=null){
                    post(()->anchorTouch(this,currentWidth,currentOverlayHeight));
                }
            }
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){
                if(event.getActionMasked()==android.view.MotionEvent.ACTION_OUTSIDE){
                    if(expanded)toggleExpanded();
                    return false;
                }
                return super.dispatchTouchEvent(event);
            }
        };
        ui.setOrientation(LinearLayout.VERTICAL);
        ui.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        ui.setPadding(dp(10),0,dp(10),0);
        artwork=new ArtPanel();
        ui.setBackground(artwork);
        ui.setClipToOutline(true);
        ui.setElevation(dp(6));
        summary = text("", 13);
        summary.setSingleLine();
        summary.setEllipsize(TextUtils.TruncateAt.END);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        summary.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tinyArt=art(28);tinyArt.setVisibility(View.GONE);
        compact=new LinearLayout(this);compact.setGravity(Gravity.CENTER_VERTICAL);compact.setPadding(dp(3),0,dp(3),0);
        compact.setContentDescription("Ilha do Dysland. Toque para expandir ou segure para chamar o assistente.");
        compact.setFocusable(true);compact.setTooltipText("Segure para chamar o assistente");
        compact.addView(tinyArt,new LinearLayout.LayoutParams(dp(28),dp(28)));
        LinearLayout.LayoutParams titleLp=new LinearLayout.LayoutParams(0,dp(46),1);titleLp.leftMargin=dp(8);
        compact.addView(summary,titleLp);


        compact.setOnClickListener(v -> {
            if(!expanded&&UsbInboxPanel.compactLabel()!=null)selectIslandPanel(2);
            else toggleExpanded();
        });
        compact.setOnLongClickListener(this::summonAssistant);
        playbackButton = mediaIcon("media_play","Reproduzir");
        playbackButton.setOnClickListener(v -> {
            // Re-resolve the session so a revoked grant or ended session does not control stale media.
            MediaController active = findSession();
            if (active == null || controller == null
                    || !active.getSessionToken().equals(controller.getSessionToken())) { update(); return; }
            try {
                PlaybackState state = active.getPlaybackState();
                if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                    active.getTransportControls().pause();
                } else if (state != null) active.getTransportControls().play();
            } catch (RuntimeException unavailable) { update(); }
        });
        pcButton=new IslandIconAction(this,"monitor","Monitor USB");
        pcButton.setOnClickListener(v->{
            selectIslandPanel(4);
        });
        lyrics = text("", 19);
        compactStack=new FrameLayout(this);
        compactStack.addView(compact,new FrameLayout.LayoutParams(-1,-1));
        FrameLayout transitionStage=new FrameLayout(this);
        ui.addView(transitionStage,new LinearLayout.LayoutParams(-1,-2));
        waveformMode=0;
        museRow = new LinearLayout(this);
        museRow.setGravity(Gravity.CENTER_VERTICAL);
        museRow.setPadding(dp(4),0,dp(6),0);
        museRow.setVisibility(View.GONE);
        museRow.setContentDescription("Muse aberto");
        museIcon = new ImageView(this);
        museIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        museIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        museRow.addView(museIcon, new LinearLayout.LayoutParams(dp(26),dp(26)));
        musePulse = new MusePulse(this);
        LinearLayout.LayoutParams pulseBounds = new LinearLayout.LayoutParams(0,dp(27),1);
        pulseBounds.leftMargin = dp(8);
        museRow.addView(musePulse,pulseBounds);
        museRow.setAlpha(0f);
        compactStack.addView(museRow,new FrameLayout.LayoutParams(-1,-1));
        details=new LinearLayout(this);details.setOrientation(LinearLayout.VERTICAL);details.setVisibility(View.GONE);
        details.setLayoutParams(new FrameLayout.LayoutParams(-1,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        wide=getResources().getConfiguration().screenWidthDp>=700;
        LinearLayout mediaLane=new LinearLayout(this);mediaLane.setOrientation(LinearLayout.VERTICAL);
        mediaLane.setPadding(dp(4),0,dp(7),dp(2));
        mediaPanelHeight=dp(wide?176:170);
        wordLane=new FrameLayout(this){
            private int fitWidth=-1;
            private String fitKey;
            private float fitScale=1f;
            private int stackHeight(TextView[] views,int width,float scale){
                int total=0;
                int exact=View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY);
                int unrestricted=View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED);
                for(int i=0;i<views.length;i++){
                    TextView v=views[i];
                    setLyricSp(v,lyricBaseSp(i==activeLyricSlot)*scale);
                    v.measure(exact,unrestricted);
                    total+=v.getMeasuredHeight();
                }
                return total;
            }
            @Override protected void onMeasure(int wSpec,int hSpec){
                int room=mediaPanelHeight-dp(18);
                int exactH=View.MeasureSpec.makeMeasureSpec(room,View.MeasureSpec.EXACTLY);
                int width=View.MeasureSpec.getSize(wSpec)-getPaddingLeft()-getPaddingRight();
                if(width>0&&lyrics!=null&&lyricNext!=null&&lyricPrevious!=null){
                    TextView[] live={lyricPrevious,lyrics,lyricNext};
                    if(width!=fitWidth||!java.util.Objects.equals(lyricKey,fitKey)){
                        fitWidth=width;fitKey=lyricKey;
                        int budget=room-getPaddingTop()-getPaddingBottom()-dp(12)-dp(3);
                        fitScale=1f;
                        // Prefer the designed sizes; only fit unusually long groups of verses.
                        if(width>=dp(52)&&stackHeight(live,width,1f)>budget){
                            float lo=.40f,hi=1f;
                            for(int i=0;i<6;i++){
                                float mid=(lo+hi)*.5f;
                                if(stackHeight(live,width,mid)<=budget)lo=mid;else hi=mid;
                            }
                            fitScale=lo;
                        }
                    }
                    for(int i=0;i<live.length;i++)setLyricSp(live[i],lyricBaseSp(i==activeLyricSlot)*fitScale);
                    for(int i=0;i<lyricGhosts.length;i++){
                        VersePose old=verseExits==null?null:verseExits[i];
                        setLyricSp(lyricGhosts[i],lyricBaseSp(old!=null&&old.active)*fitScale);
                    }
                }
                super.onMeasure(wSpec,exactH);
            }
            @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
                TextView[] live={lyricPrevious,lyrics,lyricNext};
                if(lyrics==null||lyricNext==null||lyricPrevious==null){super.onLayout(changed,l,t,r,b);return;}
                int gap=dp(6), total=gap*2;
                for(TextView line:live)total+=line.getMeasuredHeight();
                int y=Math.max(getPaddingTop(),(getHeight()-total)/2);
                int left=getPaddingLeft();
                for(TextView line:live){
                    line.layout(left,y,left+line.getMeasuredWidth(),y+line.getMeasuredHeight());
                    y+=line.getMeasuredHeight()+gap;
                }
                for(TextView ghost:lyricGhosts){
                    int ghostY=(getHeight()-ghost.getMeasuredHeight())/2;
                    ghost.layout(left,ghostY,left+ghost.getMeasuredWidth(),ghostY+ghost.getMeasuredHeight());
                }
                applyVerseFrame();
            }
        };wordLane.setAlpha(0f);wordLane.setVisibility(View.GONE);
        wordLane.setPadding(dp(4),dp(4),dp(11),dp(4));wordLane.setClipChildren(true);wordLane.setClipToPadding(true);
        nowPlaying=new LinearLayout(this);nowPlaying.setOrientation(LinearLayout.VERTICAL);
        nowPlaying.setGravity(Gravity.START);nowPlaying.setPadding(0,dp(7),0,0);
        nowPlaying.setContentDescription("Reprodução. Toque para recolher.");
        nowPlaying.setOnClickListener(v->toggleExpanded());
        trackTitle=text("",15);trackTitle.setMinHeight(0);trackTitle.setSingleLine();trackTitle.setEllipsize(TextUtils.TruncateAt.END);trackTitle.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);nowPlaying.addView(trackTitle,new LinearLayout.LayoutParams(-1,dp(21)));
        trackArtist=text("",12);trackArtist.setMinHeight(0);trackArtist.setTextColor(0xffd3d0d2);trackArtist.setSingleLine();trackArtist.setEllipsize(TextUtils.TruncateAt.END);trackArtist.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);nowPlaying.addView(trackArtist,new LinearLayout.LayoutParams(-1,dp(17)));
        mediaLane.addView(nowPlaying);
        player=new LinearLayout(this){
            @Override protected void onMeasure(int wSpec,int hSpec){
                int n=0;
                for(int i=0;i<getChildCount();i++)if(getChildAt(i).getVisibility()!=View.GONE)n++;
                int offered=View.MeasureSpec.getSize(wSpec)-getPaddingLeft()-getPaddingRight();
                int slot=View.MeasureSpec.getMode(wSpec)==View.MeasureSpec.UNSPECIFIED?dp(48):
                        Math.min(dp(48),Math.max(1,offered/Math.max(1,n)));
                for(int i=0;i<getChildCount();i++)getChildAt(i).getLayoutParams().width=slot;
                super.onMeasure(wSpec,hSpec);
            }
        };
        player.setGravity(Gravity.CENTER);
        previousButton=mediaIcon("media_prev","Faixa anterior");
        nextButton=mediaIcon("media_next","Próxima faixa");
        shuffleButton=mediaIcon("media_shuffle","Modo aleatório");
        saveButton=mediaIcon("media_save","Salvar faixa");
        previousButton.setOnClickListener(v->skip(false));nextButton.setOnClickListener(v->skip(true));
        shuffleButton.setOnClickListener(v->sendCustom(true));saveButton.setOnClickListener(v->sendCustom(false));
        for(ImageButton control:new ImageButton[]{shuffleButton,previousButton,playbackButton,nextButton,saveButton})
            player.addView(control,new LinearLayout.LayoutParams(dp(48),dp(48)));
        progress=new SeekBar(this);
        progress.setMax(1000);progress.setContentDescription("Posição da faixa");
        wave=new WaveTrack();
        progress.setProgressDrawable(wave);
        progress.setPadding(0,0,0,0);
        progress.setThumbTintList(android.content.res.ColorStateList.valueOf(0xffe4f3ff));
        progress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar view){scrubbing=true;seekController=controller;}
            public void onProgressChanged(SeekBar view,int value,boolean user){
                if(user&&scrubbing)playedAt.setText(time((long)(trackDuration*value/1000d)));
            }
            public void onStopTrackingTouch(SeekBar view){
                scrubbing=false;seekTo(seekController,(long)(trackDuration*view.getProgress()/1000d));seekController=null;
            }
        });
        mediaLane.addView(progress,new LinearLayout.LayoutParams(-1,dp(27)));
        timeRow=new LinearLayout(this);timeRow.setPadding(dp(13),0,dp(13),0);
        playedAt=text("",10);playedAt.setMinHeight(0);playedAt.setTextColor(0xffa9c2d4);playedAt.setGravity(Gravity.START);
        lengthLabel=text("",10);lengthLabel.setMinHeight(0);lengthLabel.setTextColor(0xffa9c2d4);lengthLabel.setGravity(Gravity.END);
        timeRow.addView(playedAt,new LinearLayout.LayoutParams(0,dp(15),1));
        timeRow.addView(lengthLabel,new LinearLayout.LayoutParams(0,dp(15),1));
        mediaLane.addView(timeRow,new LinearLayout.LayoutParams(-1,dp(15)));
        LinearLayout.LayoutParams controls=new LinearLayout.LayoutParams(-1,-2);
        controls.topMargin=dp(5);
        mediaLane.addView(player,controls);
        lyricPrevious=neighbor();lyricNext=neighbor();lyricOutgoing=neighbor();
        lyricGhosts=new TextView[]{lyricOutgoing,neighbor(),neighbor()};
        for(TextView line:new TextView[]{lyrics,lyricPrevious,lyricNext,lyricGhosts[0],lyricGhosts[1],lyricGhosts[2]}){
            line.setMinHeight(0);line.setMaxLines(Integer.MAX_VALUE);line.setEllipsize(null);
            line.setHorizontallyScrolling(false);line.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
            line.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
            line.setGravity(Gravity.CENTER);line.setIncludeFontPadding(false);
            styleLyric(line,line==lyrics||line==lyricOutgoing);
        }

        wordLane.addView(lyricPrevious,new FrameLayout.LayoutParams(-1,-2));
        wordLane.addView(lyricNext,new FrameLayout.LayoutParams(-1,-2));
        for(TextView ghost:lyricGhosts){
            ghost.setVisibility(View.INVISIBLE);ghost.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            ghost.setBackground(null);ghost.setForeground(null);
            wordLane.addView(ghost,new FrameLayout.LayoutParams(-1,-2));
        }
        wordLane.addView(lyrics,new FrameLayout.LayoutParams(-1,-2));
        LinearLayout mainRow=new LinearLayout(this);mainRow.setGravity(Gravity.CENTER_VERTICAL);mainRow.setBaselineAligned(false);
        mainRow.addView(mediaLane,new LinearLayout.LayoutParams(0,-2,1.15f));
        mainRow.addView(wordLane,new LinearLayout.LayoutParams(0,-2,0f));
        FrameLayout shell=new FrameLayout(this);mediaShell=shell;shell.setPadding(0,dp(9),0,dp(9));shell.setMinimumHeight(mediaPanelHeight);
        spotifyButton=new IslandIconAction(this,"spotify_open","Abrir no Spotify");
        spotifyButton.setBackgroundColor(Color.TRANSPARENT);
        spotifyButton.setPadding(dp(7),dp(11),dp(7),dp(11));
        spotifyButton.setImageResource(iconId("spotify_open"));
        spotifyButton.setScaleType(ImageView.ScaleType.FIT_CENTER);
        spotifyButton.setContentDescription("Abrir reprodução no Spotify");
        spotifyButton.setTooltipText("Abrir reprodução no Spotify");
        spotifyButton.setFocusable(true);
        spotifyButton.setVisibility(View.GONE);
        spotifyButton.setOnClickListener(v->openCurrentSpotify());
        actionRail=new LinearLayout(this){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                int visible=0;
                for(int i=0;i<getChildCount();i++){
                    if(getChildAt(i).getVisibility()!=View.GONE)visible++;
                }
                int slot=dp(36);
                if(View.MeasureSpec.getMode(widthSpec)!=View.MeasureSpec.UNSPECIFIED){
                    int available=View.MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight();
                    slot=Math.max(1,Math.min(slot,available/Math.max(1,visible)));
                }
                for(int i=0;i<getChildCount();i++)getChildAt(i).getLayoutParams().width=slot;
                super.onMeasure(widthSpec,heightSpec);
            }
        };
        actionRail.setOrientation(LinearLayout.HORIZONTAL);
        actionRail.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        actionRail.setPaddingRelative(dp(8),dp(3),dp(8),dp(1));
        musicAction=new IslandIconAction(this,"island_exchange_music","Reprodução");
        musicAction.setOnClickListener(v->selectIslandPanel(0));
        railButton(actionRail,musicAction);
        railButton(actionRail,spotifyButton);
        railButton(actionRail,pcButton);
        reverseMonitorButton=new IslandIconAction(this,"island_reverse_monitor","Mostrar Galaxy no Windows");
        reverseMonitorButton.setOnClickListener(v->{
            if(ReverseMonitorLauncher.start(ok->{
                v.setEnabled(true);
                if(!ok)Toast.makeText(this,"Não foi possível abrir o Galaxy no PC. Confira o cabo USB.",Toast.LENGTH_SHORT).show();
            }))v.setEnabled(false);
        });
        railButton(actionRail,reverseMonitorButton);
        usbKeyboardButton=new IslandIconAction(this,"usb_keyboard","Teclado USB");
        usbKeyboardButton.setOnClickListener(v->selectIslandPanel(5));railButton(actionRail,usbKeyboardButton);
        focusAction=new IslandIconAction(this,"island_focus_clock","Timer e cronômetro");
        focusAction.setOnClickListener(v->selectIslandPanel(6));railButton(actionRail,focusAction);
        textAction=new IslandIconAction(this,"island_exchange_clipboard","Texto");
        textAction.setOnClickListener(v->selectIslandPanel(1));railButton(actionRail,textAction);
        filesAction=new IslandIconAction(this,"island_usb_files","Caixa de entrada USB");
        filesAction.setOnClickListener(v->selectIslandPanel(2));railButton(actionRail,filesAction);
        sketchAction=new IslandIconAction(this,"island_exchange_pencil","Rascunho");
        sketchAction.setOnClickListener(v->selectIslandPanel(3));railButton(actionRail,sketchAction);
        details.addView(actionRail,new LinearLayout.LayoutParams(-1,dp(48)));
        LinearLayout wholeRow=new LinearLayout(this);wholeRow.setOrientation(LinearLayout.HORIZONTAL);
        wholeRow.setGravity(Gravity.CENTER_VERTICAL);wholeRow.setBaselineAligned(false);
        wholeRow.addView(mainRow,new LinearLayout.LayoutParams(0,-2,1f));
        shell.addView(wholeRow,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER_VERTICAL));
        details.addView(shell,new LinearLayout.LayoutParams(-1,mediaPanelHeight));
        monitorPanel=new IslandMonitorPanel(this,new IslandMonitorPanel.Host(){
            public void back(){hideMonitorKeyboard();monitorMode=false;adjust();}
            public void editing(boolean yes){editingMonitor=yes;if(!yes)hideMonitorKeyboard();adjust();}
            public void open(Intent launch){hideMonitorKeyboard();monitorMode=false;expanded=false;adjust();
                try{startActivity(launch);}catch(RuntimeException e){Toast.makeText(IslandService.this,"Não consegui abrir a tela do monitor.",Toast.LENGTH_SHORT).show();}
            }
        });
        monitorPanel.setVisibility(View.GONE);details.addView(monitorPanel,new LinearLayout.LayoutParams(-1,-2));
        usbKeyboardPanel=new LinearLayout(this);
        usbKeyboardPanel.setOrientation(LinearLayout.HORIZONTAL);
        usbKeyboardPanel.setBaselineAligned(false);
        usbKeyboardPanel.setGravity(Gravity.CENTER);
        usbKeyboardPanel.setPadding(dp(7),dp(1),dp(7),dp(1));
        usbKeyboardBack=new IslandIconAction(this,"island_keyboard_back","Voltar");
        usbKeyboardBack.setOnClickListener(v->{usbKeyboardMode=false;monitorMode=false;adjust();});
        usbKeyboardPanel.addView(usbKeyboardBack,new LinearLayout.LayoutParams(dp(44),dp(44)));
        usbKeyboardTitle=new TextView(this);
        usbKeyboardTitle.setText("Teclado");usbKeyboardTitle.setTextSize(15);
        usbKeyboardTitle.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        usbKeyboardTitle.setGravity(Gravity.CENTER_VERTICAL);
        usbKeyboardTitle.setSingleLine(true);
        usbKeyboardPanel.addView(usbKeyboardTitle,new LinearLayout.LayoutParams(0,dp(44),1));
        usbKeyboardConnect=new IslandIconAction(this,"usb_keyboard","Conectar teclado");
        usbKeyboardConnect.setOnClickListener(v->{
            if(!UsbInputOfferReceiver.available()){
                Toast.makeText(this,"Conecte o cabo e aguarde o teclado USB do PC.",Toast.LENGTH_SHORT).show();
                return;
            }
            usbKeyboardMode=false;monitorMode=false;expanded=false;adjust();
            startActivity(new Intent(this,UsbKeyboardActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("connect_gesture",android.os.SystemClock.elapsedRealtime()));
        });
        LinearLayout.LayoutParams keyboardConnectSize=new LinearLayout.LayoutParams(dp(44),dp(44));
        keyboardConnectSize.setMarginStart(dp(4));
        usbKeyboardPanel.addView(usbKeyboardConnect,keyboardConnectSize);
        usbKeyboardPanel.setVisibility(View.GONE);
        details.addView(usbKeyboardPanel,new LinearLayout.LayoutParams(-1,-2));
        focusPanel=new FocusIslandPanel(this,()->{focusMode=false;monitorMode=false;adjust();},this::update);
        focusPanel.setVisibility(View.GONE);
        details.addView(focusPanel,new LinearLayout.LayoutParams(-1,-2));
        fileInbox=new UsbInboxPanel(this,()->selectIslandPanel(0),this::update);
        exchangePanel=new IslandExchangePanel(this,()->selectIslandPanel(2),(name,bytes)->{
            boolean started=fileInbox.sendBytes(name,bytes);
            if(started)handler.post(()->{if(pill!=null&&expanded)selectIslandPanel(2);});
            return started;
        });
        fileInbox.setVisibility(View.GONE);exchangePanel.setVisibility(View.GONE);
        details.addView(fileInbox,new LinearLayout.LayoutParams(-1,-2));
        details.addView(exchangePanel,new LinearLayout.LayoutParams(-1,-2));
        transitionStage.addView(details);
        transitionStage.addView(compactStack,new FrameLayout.LayoutParams(-1,dp(46),Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        // One background belongs to the root. Nothing inside it paints another plate or border.
        for(View clear:new View[]{details,mediaShell,mediaLane,wordLane,mainRow,wholeRow,actionRail,
                nowPlaying,player,timeRow,progress,trackTitle,trackArtist,lyrics,lyricPrevious,lyricNext,lyricOutgoing,
                playedAt,lengthLabel,shuffleButton,saveButton,previousButton,nextButton,playbackButton,spotifyButton,pcButton,reverseMonitorButton}){
            clear.setBackground(null);clear.setForeground(null);clear.setOutlineProvider(null);
            clear.setStateListAnimator(null);clear.setElevation(0f);clear.setDefaultFocusHighlightEnabled(false);
        }
        for(ImageButton button:new ImageButton[]{shuffleButton,saveButton,previousButton,nextButton,playbackButton,spotifyButton,pcButton,reverseMonitorButton}){
            button.setOnFocusChangeListener((v,focused)->v.setAlpha(focused&&!v.isInTouchMode()?.74f:1f));
        }
        playbackButton.setVisibility(View.GONE);
        applyPalette();
        try {
            attachMediaBacking();
            wm.addView(ui, android.os.Build.VERSION.SDK_INT>=33?anchored(layout()):layout());
            pill = ui;
            mediaKey=null;
            currentWidth = layout().width;currentOverlayHeight=layout().height;
            if(android.os.Build.VERSION.SDK_INT>=33){
            final int initialWidth=currentWidth,initialHeight=currentOverlayHeight;
            FrameLayout.LayoutParams initial=(FrameLayout.LayoutParams)compactStack.getLayoutParams();
            initial.width=Math.max(1,initialWidth-ui.getPaddingLeft()-ui.getPaddingRight());
            compactStack.setLayoutParams(initial);
            visualFrame(ui,initialWidth,initialHeight);
            }
            return true;
        } catch (RuntimeException unavailable) { stopSelf(); return false; }
    }

    private void applyPalette(){
        lightIsland=IslandTheme.light(this);
        int strong=lightIsland?IslandTheme.INK:Color.WHITE;
        int subtle=lightIsland?IslandTheme.DARK_SECONDARY:0xffd3d0d2;
        for(TextView label:new TextView[]{summary,trackTitle})label.setTextColor(strong);
        for(TextView label:new TextView[]{trackArtist,playedAt,lengthLabel})label.setTextColor(subtle);
        TextView[] slots={lyricPrevious,lyrics,lyricNext};
        for(int i=0;i<slots.length;i++)slots[i].setTextColor(i==activeLyricSlot?strong:lightIsland?subtle:0xffc3c1c7);
        for(TextView ghost:lyricGhosts)ghost.setTextColor(subtle);
        for(ImageButton button:new ImageButton[]{shuffleButton,saveButton,previousButton,nextButton,playbackButton,pcButton,reverseMonitorButton,spotifyButton}){
            button.setImageTintList(lightIsland?android.content.res.ColorStateList.valueOf(IslandTheme.INK):null);
        }

        int accent=lightIsland?IslandTheme.LIGHT_ACCENT:recentCover==null?0xffb4d2ff:artwork.accent();
        wave.tint=accent;wave.invalidateSelf();
        progress.setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
        monitorPanel.applyPalette(lightIsland);
                focusAction.setColorFilter(strong);filesAction.setColorFilter(strong);
        textAction.setColorFilter(strong);sketchAction.setColorFilter(strong);musicAction.setColorFilter(strong);
        exchangePanel.applyPalette(lightIsland);fileInbox.applyPalette(lightIsland);
        focusPanel.palette(lightIsland);
        usbKeyboardButton.setColorFilter(strong);
        usbKeyboardBack.setColorFilter(strong);
        usbKeyboardTitle.setTextColor(strong);
        usbKeyboardConnect.setColorFilter(strong);
        if(notices!=null)notices.applyPalette();
        artwork.invalidateSelf();
    }
    private void showWaveform(int mode,boolean panelOpen){
        int previous=waveformMode;
        boolean wasVisible=compactStack.getVisibility()==View.VISIBLE;
        if(panelOpen){
            compact.animate().cancel();museRow.animate().cancel();
            compactStack.setVisibility(View.GONE);waveformMode=-1;
            return;
        }
        if(wasVisible&&previous==mode)return;
        waveformMode=mode;
        android.util.Log.d("DyslandWave",mode==1?"muse":mode==2?"microphone":"clear");
        compactStack.setVisibility(View.VISIBLE);
        compact.animate().cancel();museRow.animate().cancel();
        if(mode!=0){
            museRow.setContentDescription(mode==1?"Muse aberto":"Microfone ativo");
            if(mode==1)try{
                museIcon.setImageDrawable(getPackageManager().getApplicationIcon(MuseWindowIndicator.PACKAGE));
            }catch(android.content.pm.PackageManager.NameNotFoundException unavailable){
                museIcon.setImageResource(iconId("island_microphone"));
            }
            else museIcon.setImageResource(iconId("island_microphone"));
            museIcon.setColorFilter(mode==2?(lightIsland?IslandTheme.INK:0xffc3dbff):android.graphics.Color.TRANSPARENT,android.graphics.PorterDuff.Mode.SRC_ATOP);
            if(mode==1)museIcon.clearColorFilter();
            musePulse.setTint(lightIsland?0xff265987:0xffc3dbff);
            museRow.setVisibility(View.VISIBLE);
            musePulse.invalidate();
        }
        compact.setEnabled(mode==0);
        compact.setImportantForAccessibility(mode==0?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO:View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        museRow.setImportantForAccessibility(mode!=0?View.IMPORTANT_FOR_ACCESSIBILITY_YES:View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        compact.setVisibility(View.VISIBLE);
        if(!wasVisible||!android.animation.ValueAnimator.areAnimatorsEnabled()){
            compact.setAlpha(mode==0?1f:0f);compact.setTranslationY(0f);
            museRow.setAlpha(mode==0?0f:1f);museRow.setTranslationY(0f);
            if(mode==0)museRow.setVisibility(View.GONE);
            return;
        }
        android.view.animation.PathInterpolator ease=new android.view.animation.PathInterpolator(.22f,.68f,.25f,1f);
        final LinearLayout outgoingWave=museRow;
        compact.animate().alpha(mode==0?1f:0f).translationY(mode==0?0f:-dp(3)).setInterpolator(ease).setDuration(220L).start();
        museRow.animate().alpha(mode==0?0f:1f).translationY(mode==0?dp(3):0f).setInterpolator(ease).setDuration(220L)
            .withEndAction(()->{if(museRow==outgoingWave&&waveformMode==0)outgoingWave.setVisibility(View.GONE);}).start();
    }

    private MediaBackingView mediaBacking;
    private int idleBackingLeadWidth,idleBackingLeadHeight;
    private void refreshBacking(){
        if(mediaBacking==null)return;
        mediaBacking.refresh(idleBackingLeadWidth>0?Math.min(currentWidth,idleBackingLeadWidth):currentWidth,
                idleBackingLeadHeight>0?Math.min(currentOverlayHeight,idleBackingLeadHeight):currentOverlayHeight);
    }
    // The fixed input envelope stays untouched. This paint-only layer is behind it
    // and strictly inside the settled music panel's already interactive rectangle.
    private WindowManager.LayoutParams mediaBackingLayout(int width,int height){
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(width,height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|(android.os.Build.VERSION.SDK_INT>=34?WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL:WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
            PixelFormat.TRANSLUCENT);
        p.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;
        p.y=android.os.Build.VERSION.SDK_INT>=34?dp(6)+1:dp(8);
        if(android.os.Build.VERSION.SDK_INT>=34){
            p.alpha=1f;
            p.setCanPlayMoveAnimation(false);
        }else p.alpha=.77f;
        p.windowAnimations=0;
        p.setTitle("Dysland island backing");
        p.setFitInsetsTypes(android.view.WindowInsets.Type.statusBars()|android.view.WindowInsets.Type.displayCutout());
        return p;
    }
    private void attachMediaBacking(){
        if(android.os.Build.VERSION.SDK_INT<33||mediaBacking!=null)return;
        MediaBackingView backing=new MediaBackingView();
        backing.setVisibility(View.GONE);
        backing.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int w=dp(Math.min(wide?500:386,Math.max(48,getResources().getConfiguration().screenWidthDp-24)));
        int h=mediaPanelHeight+dp(48);
        if(android.os.Build.VERSION.SDK_INT>=34){
            WindowManager.LayoutParams shape=layout();
            w=shape.width;h=shape.height>0?shape.height:dp(46);
        }
        try{wm.addView(backing,mediaBackingLayout(Math.max(1,w-dp(4)),Math.max(1,h-dp(4))));mediaBacking=backing;}
        catch(RuntimeException unavailable){mediaBacking=null;}
    }
    private void hideMediaBacking(){
        if(mediaBacking==null||mediaBacking.getVisibility()!=View.VISIBLE)return;
        mediaBacking.setVisibility(View.GONE);
    }
    private void syncMediaBacking(){
        if(mediaBacking==null)return;
        if(android.os.Build.VERSION.SDK_INT>=34){
            refreshBacking();
            if(currentWidth>0&&currentOverlayHeight>0&&mediaBacking.getVisibility()!=View.VISIBLE)
                mediaBacking.setVisibility(View.VISIBLE);
            return;
        }
        if((!expanded&&!closingPanel)||focusMode||monitorMode||exchangePage!=0
                ||controller==null||mediaShell.getVisibility()!=View.VISIBLE){
            hideMediaBacking();return;
        }
        refreshBacking();
        if(mediaBacking.getVisibility()!=View.VISIBLE){
            mediaBacking.loggedFirst=false;
            mediaBacking.setVisibility(View.VISIBLE);
        }
    }
    private final class MediaBackingView extends View {
        final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        int visualW,visualH,tint;
        float radial;
        boolean loggedFirst;
        MediaBackingView(){super(IslandService.this);}
        void refresh(int w,int h){
            boolean fitted=android.os.Build.VERSION.SDK_INT>=34;
            int inset=fitted?2:dp(4);
            int nw=Math.max(0,w-inset),nh=Math.max(0,h-inset),c=lightIsland?IslandTheme.PAPER:Color.BLACK;
            float r=Math.max(0f,artwork.radius-(fitted?1f:dp(2)));
            if(nw==visualW&&nh==visualH&&radial==r&&c==tint)return;
            visualW=nw;visualH=nh;radial=r;tint=c;
            if(fitted&&nw>0&&nh>0){
                WindowManager.LayoutParams bounds=(WindowManager.LayoutParams)getLayoutParams();
                if(bounds.width!=nw||bounds.height!=nh){
                    bounds.width=nw;bounds.height=nh;
                    try{wm.updateViewLayout(this,bounds);}catch(RuntimeException unavailable){
                        setVisibility(View.GONE);
                        return;
                    }
                }
            }
            invalidate();
        }
        @Override protected void onDraw(android.graphics.Canvas c){
            float w=Math.min(getWidth(),visualW),h=Math.min(getHeight(),visualH);
            if(w<=0||h<=0)return;
            paint.setColor(tint);
            float left=(getWidth()-w)*.5f;
            c.drawRoundRect(left,0,left+w,h,radial,radial,paint);
            if(!loggedFirst){
                loggedFirst=true;
                android.util.Log.d("DyslandMediaBg","first height="+Math.round(h)+" of "+getHeight());
            }
        }
    }

    private WindowManager.LayoutParams layout() {
        int max = Math.max(48, getResources().getConfiguration().screenWidthDp - 24);
        int width = Math.min(max, expanded ? (monitorMode?(usbKeyboardMode?192:(editingMonitor?(wide?452:354):236)):(wide?500:386)) : (controller!=null ? 246 : 132));
        if(expanded)width=Math.min(max,controller==null&&!monitorMode?316:wide?(exchangePage==3?520:500):386);
        else if(!expanded&&controller==null&&(ConnectionIslandStatus.compactLabel()!=null||UsbInboxPanel.compactLabel()!=null||(focusPanel!=null&&focusPanel.compactLabel()!=null)))width=Math.min(max,206);
        int pixels=dp(width);
        if(notices!=null)pixels=Math.min(pixels,notices.islandWidthLimit());
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(pixels,
                !expanded?dp(46):monitorMode?WindowManager.LayoutParams.WRAP_CONTENT:controller==null?dp(54):mediaPanelHeight+dp(48),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                (editingMonitor || (expanded&&(exchangePage==1||exchangePage==2)) ? 0 : WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = dp(6);
        p.setFitInsetsTypes(android.view.WindowInsets.Type.statusBars()|android.view.WindowInsets.Type.displayCutout());
        p.softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        return p;
    }

    private void hideMonitorKeyboard(){
        editingMonitor=false;
        if(pill!=null && pill.getWindowToken()!=null){
            android.view.inputmethod.InputMethodManager input=getSystemService(android.view.inputmethod.InputMethodManager.class);
            if(input!=null)input.hideSoftInputFromWindow(pill.getWindowToken(),0);
            pill.clearFocus();
        }
    }
    private long lastAssistantGesture;
    private boolean summonAssistant(View pressed) {
        if(expanded||pressed!=compact||pill==null)return true;
        KeyguardManager lock=getSystemService(KeyguardManager.class);
        if(lock!=null&&lock.isKeyguardLocked())return true;
        long now=SystemClock.uptimeMillis();
        if(now-lastAssistantGesture<900L)return true;
        lastAssistantGesture=now;
        if(museSelected())holdGenericMic(1050L);
        final View mark=compactStack;
        if(mark!=null&&android.animation.ValueAnimator.areAnimatorsEnabled()){
            final android.animation.ObjectAnimator cue=android.animation.ObjectAnimator.ofPropertyValuesHolder(mark,
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X,1f,.965f,1f),
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y,1f,.965f,1f));
            cue.setDuration(210L);
            cue.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
            cue.start();
        }
        try {
            startActivity(new Intent(this,AssistantGestureActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION));
        } catch(RuntimeException blocked){
            Toast.makeText(this,"Não consegui chamar o assistente do Android.",Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    private void toggleExpanded() {
        expanded = !expanded;
        if(!expanded){hideMonitorKeyboard();if(exchangePanel!=null)exchangePanel.clearText();if(!android.animation.ValueAnimator.areAnimatorsEnabled()){focusMode=false;monitorMode=false;exchangePage=0;}}
        adjust();
        update();
    }

    private void adjust() {
        if(android.os.Build.VERSION.SDK_INT<33){adjustLegacy();return;}

        if(pill==null)return;
        final boolean reversing=envelopeAnimating||(morph!=null&&morph.isRunning());
        pendingSettledWidth=0;pendingSettledHeight=0;
        final float carriedAlpha=details.getAlpha(),carriedY=details.getTranslationY();
        final float fromCompact=compactStack.getVisibility()==View.VISIBLE?compactStack.getAlpha():0f;
        final boolean compactWasMorphing=compactMorphing;
        if(morph!=null){morph.removeAllListeners();morph.cancel();morph=null;}
        final LinearLayout active=pill,panel=details;
        final int fromHeight=Math.max(dp(46),currentOverlayHeight>0?currentOverlayHeight:active.getHeight());
        final int fromWidth=currentWidth<=0?layout().width:currentWidth;
        final boolean open=expanded;
        final boolean idleMotion=controller==null&&!monitorMode&&!switchingPanel;
        final boolean leadIdleBacking=idleMotion&&!open&&android.os.Build.VERSION.SDK_INT>=34;
        idleBackingLeadWidth=idleBackingLeadHeight=0;
        final boolean smooth=android.animation.ValueAnimator.areAnimatorsEnabled();
        closingPanel=!open&&smooth;
        compactMorphing=smooth&&(!switchingPanel||compactWasMorphing);
        openingShell=open&&smooth&&!monitorMode&&!mediaShell.isShown();
        final float fromArt=artwork.mix,toArt=open&&controller!=null&&!monitorMode?1f:0f;
        panel.animate().cancel();compact.animate().cancel();
        panel.setVisibility(open||closingPanel?View.VISIBLE:View.GONE);
        preparingMotion=true;update();preparingMotion=false;
        final WindowManager.LayoutParams bounds=layout();
        final int finish=bounds.width;
        // Lay out at the settled width; the shell clips instead of reflowing content.
        FrameLayout.LayoutParams panelBounds=(FrameLayout.LayoutParams)panel.getLayoutParams();
        FrameLayout.LayoutParams compactBounds=(FrameLayout.LayoutParams)compactStack.getLayoutParams();
        if(compactMorphing){
            int closedWidth=open?(compactWasMorphing&&compactBounds.width>0?
                    compactBounds.width+active.getPaddingLeft()+active.getPaddingRight():fromWidth):finish;
            compactBounds.width=Math.max(1,closedWidth-active.getPaddingLeft()-active.getPaddingRight());
            compactStack.setLayoutParams(compactBounds);
            compactStack.setAlpha(fromCompact);
        }else compactStack.setAlpha(open?0f:1f);
        int contentWidth=open?finish:Math.max(fromWidth,panel.getWidth()+active.getPaddingLeft()+active.getPaddingRight());
        panelBounds.width=smooth?Math.max(1,contentWidth-active.getPaddingLeft()-active.getPaddingRight()):LinearLayout.LayoutParams.MATCH_PARENT;
        panelBounds.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;
        panel.setLayoutParams(panelBounds);
        active.measure(View.MeasureSpec.makeMeasureSpec(finish,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        final int settledHeight=bounds.height;
        final int toHeight=settledHeight>0?settledHeight:Math.max(dp(46),active.getMeasuredHeight());
        if(!smooth){
            panel.setAlpha(1);panel.setTranslationY(0);blur(trackTitle,0);blur(trackArtist,0);artwork.setMix(toArt);resize(active,bounds,finish);if(notices!=null)notices.finishMorph(finish,toHeight);return;
        }
        // Reserve a fixed compositor window for the motion, not one resize per frame.
        WindowManager.LayoutParams envelope=new WindowManager.LayoutParams();
        envelope.copyFrom(bounds);
        envelope.width=Math.max(fromWidth,finish);
        envelope.height=Math.max(fromHeight,toHeight);
        envelopeAnimating=true;
        visualFrame(active,fromWidth,fromHeight);

        if(notices!=null)notices.beginMorph(fromWidth,fromHeight);
        final float fromAlpha=switchingPanel?1f:reversing?carriedAlpha:open?0f:1f;
        final float toAlpha=open?1f:0f;
        final float startY=idleMotion||switchingPanel?0f:reversing?carriedY:open?-dp(7):0f;
        final float endY=idleMotion||open?0f:dp(7);
        panel.setAlpha(fromAlpha);panel.setTranslationY(startY);
        morph=android.animation.ValueAnimator.ofFloat(0,1);
        morph.setDuration(idleMotion?(reversing?235:open?315:255):reversing?270:switchingPanel?305:open?435:375);
        final android.view.animation.PathInterpolator shellEase=new android.view.animation.PathInterpolator(.25f,.66f,.24f,1f);
        morph.setInterpolator(new android.view.animation.LinearInterpolator());
        morph.addUpdateListener(a->{
            if(active!=pill)return;
            float clock=(Float)a.getAnimatedValue();
            float t=shellEase.getInterpolation(clock);
            artwork.setMix(fromArt+(toArt-fromArt)*t);
            float content=reversing||switchingPanel?t:open?
                    shellEase.getInterpolation(Math.max(0f,(clock-.14f)/.86f)):
                    shellEase.getInterpolation(Math.min(1f,clock/.78f));
            if(idleMotion){
                // Keep the icon row centered and reveal it after the capsule has room for it.
                float iconWidthRatio=(fromWidth+(finish-fromWidth)*t)/(float)Math.max(fromWidth,finish);
                float room=Math.max(0f,Math.min(1f,(iconWidthRatio-.84f)/.15f));
                content=open?Math.min(t,room*room*(3f-2f*room)):Math.max(t,1f-room);
            }
            float visible=fromAlpha+(toAlpha-fromAlpha)*content;
            panel.setAlpha(visible);
            if(compactMorphing){
                float blend=open?shellEase.getInterpolation(Math.min(1f,clock/.55f)):
                    shellEase.getInterpolation(Math.min(1f,Math.max(0f,(clock-.24f)/.58f)));
                compactStack.setAlpha(fromCompact+((open?0f:1f)-fromCompact)*blend);
            }
            panel.setTranslationY(startY+(endY-startY)*t);
            // Avoid allocating RenderEffects on every resize frame.
            int nextHeight=Math.round(fromHeight+(toHeight-fromHeight)*t);
            int nextWidth=Math.round(fromWidth+(finish-fromWidth)*t);
            // The solid backing is a different compositor window; its inset must lead the
            // fixed foreground during idle shrink so an older backing buffer stays internal.
            if(leadIdleBacking){
                float lead=shellEase.getInterpolation(Math.min(1f,clock+34f/a.getDuration()));
                idleBackingLeadWidth=Math.round(fromWidth+(finish-fromWidth)*lead);
                idleBackingLeadHeight=Math.round(fromHeight+(toHeight-fromHeight)*lead);
            }
            if(notices!=null)notices.morphFrame(nextWidth,nextHeight);
            visualFrame(active,nextWidth,nextHeight);
        });
        morph.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a){
                idleBackingLeadWidth=idleBackingLeadHeight=0;
                if(active!=pill)return;
                closingPanel=false;openingShell=false;compactMorphing=false;
                compactStack.setAlpha(open?0f:1f);
                panel.setAlpha(1);panel.setTranslationY(0);blur(trackTitle,0);blur(trackArtist,0);artwork.setMix(toArt);
                if(!open){
                    panel.setVisibility(View.GONE);monitorMode=false;focusMode=false;exchangePage=0;

                }
                envelopeAnimating=false;
                pendingSettledWidth=finish;pendingSettledHeight=toHeight;
                visualFrame(active,finish,toHeight);
                bounds.height=settledHeight;
                Runnable settled=()->{
                    finishSettledContent(active,finish,toHeight);
                    if(notices!=null)notices.finishMorph(finish,toHeight);
                    update();
                };
                resize(active,bounds,finish);
                settled.run();
            }
        });
        final android.animation.ValueAnimator starting=morph;
        applyAnchor(active,envelope);
        active.postOnAnimation(()->{
            if(pill==active&&morph==starting)starting.start();
        });
    }

    // Stable horizontal bounds: only the clipped scene changes width.
    private WindowManager.LayoutParams anchored(WindowManager.LayoutParams target){
        WindowManager.LayoutParams window=new WindowManager.LayoutParams();
        window.copyFrom(target);
        window.width=dp(Math.min(wide?520:386,Math.max(48,getResources().getConfiguration().screenWidthDp-24)));
        if(android.os.Build.VERSION.SDK_INT>=33){
            android.hardware.input.InputManager input=getSystemService(android.hardware.input.InputManager.class);
            window.alpha=input==null?.79f:Math.max(.01f,input.getMaximumObscuringOpacityForTouch()-.005f);
        }
        return window;
    }
    private void applyAnchor(LinearLayout active,WindowManager.LayoutParams target){
        WindowManager.LayoutParams fixed=anchored(target);
        WindowManager.LayoutParams existing=(WindowManager.LayoutParams)active.getLayoutParams();
        if(existing!=null&&existing.width==fixed.width&&existing.height==fixed.height&&existing.flags==fixed.flags
                &&existing.alpha==fixed.alpha)return;
        try{wm.updateViewLayout(active,fixed);}
        catch(RuntimeException e){stopSelf();}
    }
    private void anchorTouch(LinearLayout active,int width,int height){
        if(android.os.Build.VERSION.SDK_INT<33||active!=pill)return;
        android.view.AttachedSurfaceControl surface=active.getRootSurfaceControl();
        if(surface==null||active.getWidth()<=0||active.getHeight()<=0)return;
        int actual=Math.min(width,active.getWidth());
        int x=(active.getWidth()-actual)/2;
        surface.setTouchableRegion(new android.graphics.Region(x,0,x+actual,Math.min(height,active.getHeight())));
    }

    private void finishSettledContent(LinearLayout active,int width,int height){
        if(active!=pill||envelopeAnimating||pendingSettledWidth!=width||pendingSettledHeight!=height)return;
        pendingSettledWidth=0;pendingSettledHeight=0;
        anchorTouch(active,width,height);
    }
    private void visualFrame(LinearLayout active,int width,int height){
        currentWidth=width;currentOverlayHeight=height;
        artwork.visualWidth=width;artwork.visualHeight=height;

        artwork.radius=controller==null&&!monitorMode?height*.5f:dp(23)+dp(13)*Math.max(0,Math.min(1,(width-dp(208))/(float)dp(146)));
        if(mediaBacking!=null&&mediaBacking.getVisibility()==View.VISIBLE)refreshBacking();
        artwork.invalidateSelf();active.invalidateOutline();
    }
    private void resize(LinearLayout active,WindowManager.LayoutParams bounds,int width){
        if(android.os.Build.VERSION.SDK_INT<33){resizeLegacy(active,bounds,width);return;}
        int height=bounds.height>0?bounds.height:Math.max(dp(46),currentOverlayHeight);
        applyAnchor(active,bounds);
        if(!expanded){
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)compactStack.getLayoutParams();
            int content=Math.max(1,width-active.getPaddingLeft()-active.getPaddingRight());
            if(lp.width!=content){lp.width=content;compactStack.setLayoutParams(lp);}
        }
        visualFrame(active,width,height);
        anchorTouch(active,width,height);
    }

    private void adjustLegacy() {
        if(pill==null)return;
        final boolean reversing=envelopeAnimating||(morph!=null&&morph.isRunning());
        pendingSettledWidth=0;pendingSettledHeight=0;
        final float carriedAlpha=details.getAlpha(),carriedY=details.getTranslationY();
        final float fromCompact=compactStack.getVisibility()==View.VISIBLE?compactStack.getAlpha():0f;
        final boolean compactWasMorphing=compactMorphing;
        if(morph!=null){morph.removeAllListeners();morph.cancel();morph=null;}
        final LinearLayout active=pill,panel=details;
        final int fromHeight=Math.max(dp(46),currentOverlayHeight>0?currentOverlayHeight:active.getHeight());
        final int fromWidth=currentWidth<=0?layout().width:currentWidth;
        final boolean open=expanded;
        final boolean smooth=android.animation.ValueAnimator.areAnimatorsEnabled();
        closingPanel=!open&&smooth;
        compactMorphing=smooth&&(!switchingPanel||compactWasMorphing);
        openingShell=open&&smooth&&!monitorMode&&!mediaShell.isShown();
        final float fromArt=artwork.mix,toArt=open&&controller!=null&&!monitorMode?1f:0f;
        panel.animate().cancel();compact.animate().cancel();
        panel.setVisibility(open||closingPanel?View.VISIBLE:View.GONE);
        preparingMotion=true;update();preparingMotion=false;
        final WindowManager.LayoutParams bounds=layout();
        final int finish=bounds.width;
        // Lay out at the settled width; the shell clips instead of reflowing content.
        FrameLayout.LayoutParams panelBounds=(FrameLayout.LayoutParams)panel.getLayoutParams();
        FrameLayout.LayoutParams compactBounds=(FrameLayout.LayoutParams)compactStack.getLayoutParams();
        if(compactMorphing){
            int closedWidth=open?(compactWasMorphing&&compactBounds.width>0?
                    compactBounds.width+active.getPaddingLeft()+active.getPaddingRight():fromWidth):finish;
            compactBounds.width=Math.max(1,closedWidth-active.getPaddingLeft()-active.getPaddingRight());
            compactStack.setLayoutParams(compactBounds);
            compactStack.setAlpha(fromCompact);
        }else compactStack.setAlpha(open?0f:1f);
        int contentWidth=open?finish:Math.max(fromWidth,panel.getWidth()+active.getPaddingLeft()+active.getPaddingRight());
        panelBounds.width=smooth?Math.max(1,contentWidth-active.getPaddingLeft()-active.getPaddingRight()):LinearLayout.LayoutParams.MATCH_PARENT;
        panelBounds.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;
        panel.setLayoutParams(panelBounds);
        active.measure(View.MeasureSpec.makeMeasureSpec(finish,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        final int settledHeight=bounds.height;
        final int toHeight=settledHeight>0?settledHeight:Math.max(dp(46),active.getMeasuredHeight());
        if(!smooth){
            panel.setAlpha(1);panel.setTranslationY(0);blur(trackTitle,0);blur(trackArtist,0);artwork.setMix(toArt);resizeLegacy(active,bounds,finish);if(notices!=null)notices.finishMorph(finish,toHeight);return;
        }
        // Reserve a fixed compositor window for the motion, not one resize per frame.
        WindowManager.LayoutParams envelope=new WindowManager.LayoutParams();
        envelope.copyFrom(bounds);
        envelope.width=Math.max(fromWidth,finish);
        envelope.height=Math.max(fromHeight,toHeight);
        envelopeAnimating=true;
        visualFrame(active,fromWidth,fromHeight);
        try { wm.updateViewLayout(active,envelope); }
        catch(RuntimeException unavailable){envelopeAnimating=false;stopSelf();return;}
        if(notices!=null)notices.beginMorph(fromWidth,fromHeight);
        final float fromAlpha=switchingPanel?1f:reversing?carriedAlpha:open?0f:1f;
        final float toAlpha=open?1f:0f;
        final float startY=switchingPanel?0f:reversing?carriedY:open?-dp(7):0f;
        final float endY=open?0f:dp(7);
        panel.setAlpha(fromAlpha);panel.setTranslationY(startY);
        morph=android.animation.ValueAnimator.ofFloat(0,1);
        morph.setDuration(reversing?270:switchingPanel?305:open?435:375);
        final android.view.animation.PathInterpolator shellEase=new android.view.animation.PathInterpolator(.25f,.66f,.24f,1f);
        morph.setInterpolator(new android.view.animation.LinearInterpolator());
        morph.addUpdateListener(a->{
            if(active!=pill)return;
            float clock=(Float)a.getAnimatedValue();
            float t=shellEase.getInterpolation(clock);
            artwork.setMix(fromArt+(toArt-fromArt)*t);
            float content=reversing||switchingPanel?t:open?
                    shellEase.getInterpolation(Math.max(0f,(clock-.14f)/.86f)):
                    shellEase.getInterpolation(Math.min(1f,clock/.78f));
            float visible=fromAlpha+(toAlpha-fromAlpha)*content;
            panel.setAlpha(visible);
            if(compactMorphing){
                float blend=open?shellEase.getInterpolation(Math.min(1f,clock/.55f)):
                    shellEase.getInterpolation(Math.min(1f,Math.max(0f,(clock-.24f)/.58f)));
                compactStack.setAlpha(fromCompact+((open?0f:1f)-fromCompact)*blend);
            }
            panel.setTranslationY(startY+(endY-startY)*t);
            // Avoid allocating RenderEffects on every resize frame.
            int nextHeight=Math.round(fromHeight+(toHeight-fromHeight)*t);
            int nextWidth=Math.round(fromWidth+(finish-fromWidth)*t);
            if(notices!=null)notices.morphFrame(nextWidth,nextHeight);
            visualFrame(active,nextWidth,nextHeight);
        });
        morph.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a){
                if(active!=pill)return;
                closingPanel=false;openingShell=false;compactMorphing=false;
                compactStack.setAlpha(open?0f:1f);
                panel.setAlpha(1);panel.setTranslationY(0);blur(trackTitle,0);blur(trackArtist,0);artwork.setMix(toArt);
                if(!open){
                    panel.setVisibility(View.GONE);monitorMode=false;focusMode=false;exchangePage=0;

                }
                envelopeAnimating=false;
                pendingSettledWidth=finish;pendingSettledHeight=toHeight;
                visualFrame(active,finish,toHeight);
                bounds.height=settledHeight;
                resizeLegacy(active,bounds,finish);
                finishLegacySettledContent(active,finish,toHeight);
                if(notices!=null)notices.finishMorph(finish,toHeight);
                update();
            }
        });
        final android.animation.ValueAnimator starting=morph;
        active.postOnAnimation(()->{
            if(pill==active&&morph==starting)starting.start();
        });
    }
    private void finishLegacySettledContent(LinearLayout active,int width,int height){
        if(active!=pill||envelopeAnimating||pendingSettledWidth!=width||pendingSettledHeight!=height
                ||active.getWidth()!=width||active.getHeight()!=height)return;
        pendingSettledWidth=0;pendingSettledHeight=0;
        // Do not reflow centered content against the former, wider compositor envelope.
        FrameLayout.LayoutParams compactLp=(FrameLayout.LayoutParams)compactStack.getLayoutParams();
        compactLp.width=FrameLayout.LayoutParams.MATCH_PARENT;
        compactStack.setLayoutParams(compactLp);
        FrameLayout.LayoutParams detailLp=(FrameLayout.LayoutParams)details.getLayoutParams();
        detailLp.width=FrameLayout.LayoutParams.MATCH_PARENT;
        details.setLayoutParams(detailLp);
        artwork.visualWidth=0;artwork.visualHeight=0;
        if(mediaBacking!=null&&mediaBacking.getVisibility()==View.VISIBLE)refreshBacking();
        artwork.invalidateSelf();active.invalidateOutline();
    }
    private void resizeLegacy(LinearLayout active,WindowManager.LayoutParams bounds,int width){
        try {
            bounds.width=width;wm.updateViewLayout(active,bounds);currentWidth=width;currentOverlayHeight=bounds.height;
            artwork.radius=dp(23)+dp(13)*Math.max(0,Math.min(1,(width-dp(208))/(float)dp(146)));
            if(mediaBacking!=null&&mediaBacking.getVisibility()==View.VISIBLE)refreshBacking();
        artwork.invalidateSelf();active.invalidateOutline();
        } catch(RuntimeException unavailable){stopSelf();}
    }

    private class ArtPanel extends android.graphics.drawable.Drawable {
        final android.graphics.Paint paint=new android.graphics.Paint(3);
        android.graphics.Bitmap art, previous;
        android.animation.ValueAnimator fade;
        float mix=0f, radius=dp(23), cross=1f;
        int visualWidth,visualHeight;
        final android.graphics.Rect shellBounds=new android.graphics.Rect();
        android.graphics.Rect shell(){
            android.graphics.Rect host=getBounds();
            if(visualWidth<=0||visualHeight<=0)return host;
            int w=Math.min(visualWidth,host.width()),h=Math.min(visualHeight,host.height());
            int x=host.left+(host.width()-w)/2;
            shellBounds.set(x,host.top,x+w,host.top+h);
            return shellBounds;
        }
        void setMix(float x){if(Math.abs(mix-x)<.005f)return;mix=x;invalidateSelf();}
        void setArt(android.graphics.Bitmap a){
            if(fade!=null){fade.removeAllListeners();fade.cancel();}
            previous=art;art=a;cross=1f;
            if(!android.animation.ValueAnimator.areAnimatorsEnabled()){previous=null;invalidateSelf();return;}
            cross=0f;
            fade=android.animation.ValueAnimator.ofFloat(0f,1f);fade.setDuration(340);
            fade.addUpdateListener(v->{cross=(Float)v.getAnimatedValue();invalidateSelf();});
            fade.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator m){previous=null;invalidateSelf();}});
            fade.start();
        }
        void release(){if(fade!=null){fade.removeAllListeners();fade.cancel();}previous=null;art=null;}
        void drawCropped(android.graphics.Canvas c, android.graphics.Bitmap cover, android.graphics.Rect b, float opacity){
            if(cover==null||cover.isRecycled()||opacity<=0)return;
            float scale=Math.max(b.width()/(float)cover.getWidth(),b.height()/(float)cover.getHeight());
            float w=cover.getWidth()*scale,h=cover.getHeight()*scale;
            float x=b.left+(b.width()-w)*.5f,y=b.top+(b.height()-h)*.53f;
            paint.setColor(Color.WHITE);paint.setAlpha(Math.round(opacity*255));
            c.drawBitmap(cover,null,new android.graphics.RectF(x,y,x+w,y+h),paint);
        }
        int accent(){
            if(art==null||art.isRecycled())return 0xffb4d2ff;
            try{
                int[] hits=new int[24];float[] hues=new float[24],sats=new float[24],values=new float[24],hsv=new float[3];
                for(int y=1;y<=11;y++)for(int x=1;x<=11;x++){
                    int c=art.getPixel(x*art.getWidth()/12,y*art.getHeight()/12);
                    Color.colorToHSV(c,hsv);
                    if(hsv[1]<.27f||hsv[2]<.23f)continue;
                    int bin=Math.min(23,(int)(hsv[0]/15));
                    int w=2+(int)(3*hsv[1]+2*hsv[2]);
                    hits[bin]+=w;hues[bin]+=w*hsv[0];sats[bin]+=w*hsv[1];values[bin]+=w*hsv[2];
                }
                int k=0;for(int i=1;i<24;i++)if(hits[i]>hits[k])k=i;
                if(hits[k]==0)return 0xffb4d2ff;
                return Color.HSVToColor(new float[]{hues[k]/hits[k],Math.min(.91f,sats[k]/hits[k]*1.06f),Math.max(.86f,values[k]/hits[k])});
            }catch(RuntimeException e){return 0xffb4d2ff;}
        }
        @Override public void draw(android.graphics.Canvas c){
            android.graphics.Rect b=shell();float rad=radius;android.graphics.RectF rect=new android.graphics.RectF(b);
            boolean hasArt=(art!=null||previous!=null)&&!b.isEmpty()&&mix>0;
            paint.setShader(null);paint.setColor(lightIsland?IslandTheme.PAPER:Color.BLACK);
            if(!hasArt){c.drawRoundRect(rect,rad,rad,paint);edge(c,rect,rad);return;}
            android.graphics.Path cut=new android.graphics.Path();cut.addRoundRect(rect,rad,rad,android.graphics.Path.Direction.CW);
            int s=c.save();c.clipPath(cut);
            // Full, opaque base. Opacity belongs to the artwork over black, not to the window.
            c.drawRoundRect(rect,rad,rad,paint);
            // Keep the opaque shell and animate only the cover layer.
            int layer=c.saveLayerAlpha(rect,Math.round(mix*(lightIsland?174f:247f)));
            if(previous!=null)drawCropped(c,previous,b,art==null?1-cross:1f);
            if(art!=null)drawCropped(c,art,b,cross);
            // A single light veil preserves cover details and colored highlights without
            // individual plates. Even a black cover leaves a light base for dark letters.
            int[] veil=lightIsland?new int[]{0xb4ffffff,0x7dffffff,0xadffffff,0xb7ffffff}
                    :new int[]{0x94000000,0x58000000,0x80000000,0x92000000};
            paint.setAlpha(255);
            paint.setShader(new android.graphics.LinearGradient(b.left,b.top,b.left,b.bottom,veil,new float[]{0f,.43f,.68f,1f},android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(rect,paint);paint.setShader(null);
            c.restoreToCount(layer);c.restoreToCount(s);edge(c,rect,rad);
        }
        private void edge(android.graphics.Canvas c,android.graphics.RectF rect,float radius){
            float half=Math.max(1f,dp(1f))*.5f;
            rect.inset(half,half);
            if(rect.isEmpty())return;
            paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(half*2);
            paint.setColor(lightIsland?0x59273948:0x578ba7c0);
            c.drawRoundRect(rect,Math.max(0,radius-half),Math.max(0,radius-half),paint);
            paint.setStyle(android.graphics.Paint.Style.FILL);
        }
        @Override public void getOutline(android.graphics.Outline outline){outline.setRoundRect(shell(),radius);}
        @Override public void setAlpha(int alpha){}
        @Override public void setColorFilter(android.graphics.ColorFilter filter){}
        @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    private class WaveTrack extends android.graphics.drawable.Drawable {
        final android.graphics.Paint ink=new android.graphics.Paint(3);
        final android.graphics.Path contour=new android.graphics.Path();
        int tint=0xffbbdcff;
        private boolean moving;
        private long held, started;
        private final Runnable pulse=new Runnable(){public void run(){
            if(!moving)return;invalidateSelf();scheduleSelf(this,SystemClock.uptimeMillis()+33);
        }};
        void setMoving(boolean on){
            if(on==moving)return;
            long now=SystemClock.uptimeMillis();
            if(on)started=now;else held+=Math.max(0,now-started);
            moving=on;unscheduleSelf(pulse);invalidateSelf();
            if(on)scheduleSelf(pulse,now+33);
        }
        @Override protected boolean onLevelChange(int level){invalidateSelf();return true;}
        @Override public int getIntrinsicHeight(){return dp(19);}
        @Override public void draw(android.graphics.Canvas c){
            android.graphics.Rect b=getBounds();float y=b.exactCenterY()+dp(2),left=b.left+dp(1),right=b.right-dp(1);
            if(right<=left)return;
            ink.setColor(0x6bffffff);c.drawRoundRect(left,y-dp(1.5f),right,y+dp(1.5f),dp(2),dp(2),ink);
            float end=left+(right-left)*getLevel()/10000f;
            if(end<=left)return;ink.setColor(tint);
            c.drawRoundRect(left,y-dp(1.5f),end,y+dp(1.5f),dp(2),dp(2),ink);
            if(end-left<dp(24))return;
            double time=held+(moving?Math.max(0,SystemClock.uptimeMillis()-started):0);
            for(int layer=1;layer>=0;layer--){
                contour.reset();contour.moveTo(left,y);
                float span=end-left;
                for(int step=1;step<=54;step++){
                    double t=step/54.0;
                    double height=WaveMotion.height(t,time,layer)*dp(10);
                    contour.lineTo(left+span*(float)t,y-(float)height);
                }
                contour.lineTo(end,y);contour.close();
                ink.setColor((tint&0x00ffffff)|(layer==0?0xb8000000:0x70000000));
                c.drawPath(contour,ink);
            }
        }
        @Override public void setAlpha(int alpha){ink.setAlpha(alpha);}
        @Override public void setColorFilter(android.graphics.ColorFilter f){ink.setColorFilter(f);}
        @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    private TextView neighbor(){
        TextView t=text("",14);t.setMinHeight(0);
        t.setTextColor(0xffc3c1c7);t.setGravity(Gravity.CENTER);t.setIncludeFontPadding(false);t.setPadding(0,dp(2),0,dp(2));return t;
    }

    private ImageView art(int edge){
        ImageView v=new ImageView(this);v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xff152e41);bg.setCornerRadius(dp(edge>=40?11:6));
        v.setBackground(bg);v.setClipToOutline(true);v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return v;
    }
    private TextView text(String s, int size) {
        TextView t = new GlyphMotionText(this);
        t.setGravity(Gravity.CENTER);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setMinHeight(dp(48));
        t.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    private int dp(float d) { return Math.round(d * getResources().getDisplayMetrics().density); }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        boolean restore=expanded;
        removePill();
        expanded=restore;
        update();
        if(restore)adjust();
    }

    private void removePill() {
        idleBackingLeadWidth=idleBackingLeadHeight=0;
        if(mediaBacking!=null){
            try{wm.removeViewImmediate(mediaBacking);}catch(RuntimeException ignored){}
            mediaBacking=null;
        }
        openingShell=false;
        if(morph!=null){morph.removeAllListeners();morph.cancel();morph=null;}
        if(details!=null)details.animate().cancel();
        if(compact!=null)compact.animate().cancel();
        if(museRow!=null)museRow.animate().cancel();
        if(artwork!=null)artwork.release();
        if(coverLoader!=null)coverLoader.clear();
        handler.removeCallbacks(lyricPulse);lyricAnchor=null;lyricTimeline=null;lyricShown=false;
        cancelLyricHandoff();lyricColumnWanted=false;
        if(lyricColumnMotion!=null){lyricColumnMotion.removeAllListeners();lyricColumnMotion.cancel();lyricColumnMotion=null;}
        if(lyricPresence!=null){lyricPresence.removeAllListeners();lyricPresence.cancel();lyricPresence=null;}
        if(lyricMotion!=null)lyricMotion.cancel();
        recentCover=null;coverKey=null;lyricKey="";closingPanel=false;monitorMode=false;focusMode=false;exchangePage=0;editingMonitor=false;if(exchangePanel!=null)exchangePanel.clearText();
        if(notices!=null)notices.hide(false);
        if(wave!=null)wave.setMoving(false);
        if (pill != null) {
            try { wm.removeViewImmediate(pill); } catch (RuntimeException ignored) {}
            pill = null;
            scrubbing=false;seekController=null;pending=null;
        }
    }

    @Override public void onDestroy() {
        running = false;
        if (MuseWindowIndicator.changed == museChange) MuseWindowIndicator.changed = null;
        if(microphoneManager!=null){
            try{microphoneManager.unregisterAudioRecordingCallback(recordingStatus);}catch(RuntimeException ignored){}
            microphoneManager=null;
        }
        handler.removeCallbacksAndMessages(null);
        if (receiveScreenEvents) unregisterReceiver(screenEvents);
        IslandNotifications.clear();AutoLyrics.cancelPending();
        removePill();
        if(coverLoader!=null){coverLoader.close();coverLoader=null;}
        controller = null;visualController=null;bindController(null);
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
