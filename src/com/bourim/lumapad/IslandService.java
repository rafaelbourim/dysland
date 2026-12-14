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
import android.widget.ImageView;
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
    private TextView summary, playbackButton, pcButton, lyrics;
    private MediaController controller;
    private android.animation.ValueAnimator morph;
    private LinearLayout details, player;
    private TextView previousButton, nextButton;
    private SeekBar progress;
    private ImageView tinyArt;
    private ArtPanel artwork;
    private WaveTrack wave;
    private TextView trackTitle, trackArtist, playedAt, lengthLabel, lyricPrevious, lyricNext, noticeBubble;
    private View idleHandle;
    private String shownNotice;
    private boolean wide;
    private LinearLayout compact, nowPlaying, timeRow;
    private MediaSessionStamp pending;
    private boolean scrubbing;
    private long trackDuration;
    private MediaController seekController;
    private String mediaKey;
    private static final class MediaSessionStamp {
        final android.media.session.MediaSession.Token token;
        final long at, due;
        MediaSessionStamp(android.media.session.MediaSession.Token t,long x){token=t;at=x;due=SystemClock.elapsedRealtime()+6000;}
    }
    private int currentWidth;
    private boolean preparingMotion;
    private boolean expanded;
    private boolean receiveScreenEvents;
    private final BroadcastReceiver screenEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent event) {
            if (Intent.ACTION_SCREEN_OFF.equals(event.getAction())) {
                IslandNotifications.clear();AutoLyrics.cancelPending();
                controller = null;
                expanded = false;
                removePill();
            } else if (running) update();
        }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!Settings.canDrawOverlays(IslandService.this)) { stopSelf(); return; }
            update();
            handler.postDelayed(this, pill == null ? 1500 : 500);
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
            host.startForegroundService(new Intent(host, IslandService.class));
            return true;
        } catch (RuntimeException denied) {
            Toast.makeText(host, "Não foi possível abrir a Ilha neste momento.", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    public static void disable(Context context) {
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
        if (intent != null && STOP.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY; }
        if (running) return START_NOT_STICKY;
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Ilha Luma", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
            PendingIntent stop = PendingIntent.getService(this, NOTICE,
                    new Intent(this, IslandService.class).setAction(STOP),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification notification = new Notification.Builder(this, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Ilha Luma ativa")
                    .setContentText("Use Desativar para retirar a ilha da tela.")
                    .setOngoing(true).setVisibility(Notification.VISIBILITY_SECRET)
                    .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null,
                            "Desativar", stop).build()).build();
            startForeground(NOTICE, notification);
            wm = getSystemService(WindowManager.class);
            running = true;
            IntentFilter screen = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            screen.addAction(Intent.ACTION_USER_PRESENT);
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(screenEvents, screen, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(screenEvents, screen);
            receiveScreenEvents = true;
            handler.post(tick);
        } catch (RuntimeException unavailable) { stopSelf(); }
        return START_NOT_STICKY;
    }

    private void update() {
        PowerManager power = getSystemService(PowerManager.class);
        KeyguardManager lock = getSystemService(KeyguardManager.class);
        if ((power != null && !power.isInteractive()) || (lock != null && lock.isKeyguardLocked())) {
            removePill();
            IslandNotifications.clear();AutoLyrics.cancelPending();
            expanded = false;
            controller = null;
            return;
        }
        if (pill == null && !makePill()) return;
        controller = findSession();
        if(!expanded&&!preparingMotion&&(morph==null||!morph.isRunning())){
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
        String track = TextUtils.isEmpty(realTrack) ? "Mídia" : realTrack;
        String recent = IslandNotifications.recentPreviewPackage(this);
        String appLabel = null;
        if (recent != null) {
            try {
                appLabel = getPackageManager().getApplicationLabel(
                        getPackageManager().getApplicationInfo(recent, 0)).toString();
                if (appLabel.length() > 40) appLabel = appLabel.substring(0, 40);
            } catch (android.content.pm.PackageManager.NameNotFoundException hidden) {
                appLabel = "App escolhido";
            }
        }
        String label=controller!=null?track:"";
        if(expanded&&controller==null)label="Sem reprodução";
        idleHandle.setVisibility(!expanded&&controller==null?View.VISIBLE:View.GONE);
        summary.setVisibility(!expanded&&controller==null?View.GONE:View.VISIBLE);
        pcButton.setVisibility(expanded?View.VISIBLE:View.GONE);
        compact.setVisibility(expanded&&controller!=null?View.GONE:View.VISIBLE);
        if(!TextUtils.equals(summary.getText(),label))summary.setText(label);
        updateBubble(appLabel);
        boolean hasMedia=controller!=null;
        nowPlaying.setVisibility(expanded?View.VISIBLE:View.GONE);
        trackTitle.setVisibility(hasMedia?View.VISIBLE:View.GONE);trackArtist.setVisibility(hasMedia?View.VISIBLE:View.GONE);
        trackTitle.setText(track);
        String artist=metadata==null?null:metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if(TextUtils.isEmpty(artist)&&metadata!=null)artist=metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        trackArtist.setText(TextUtils.isEmpty(artist)?"":artist);
        String key=controller==null?"":controller.getSessionToken().hashCode()+"/"+track+"/"+artist;
        if(!key.equals(mediaKey)){
            mediaKey=key;
            android.graphics.Bitmap art=metadata==null?null:metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if(art==null&&metadata!=null)art=metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if(art==null&&metadata!=null)art=metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            if(art==null){tinyArt.setImageDrawable(null);}
            else {tinyArt.setImageBitmap(art);}
            artwork.setArt(art);
            int accent=art==null?0xffb4d2ff:artwork.accent();
            wave.tint=accent;wave.invalidateSelf();
            progress.setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
        }
        tinyArt.setVisibility(controller!=null&&tinyArt.getDrawable()!=null?View.VISIBLE:View.GONE);
        if(!preparingMotion&&(morph==null||!morph.isRunning()))artwork.setMix(expanded&&controller!=null?1f:0f);
        long actions = state == null ? 0 : state.getActions();
        boolean canToggle = (actions & PlaybackState.ACTION_PLAY_PAUSE) != 0
                || (actions & (playing ? PlaybackState.ACTION_PAUSE : PlaybackState.ACTION_PLAY)) != 0;
        playbackButton.setVisibility(expanded && canToggle ? View.VISIBLE : View.GONE);
        previousButton.setVisibility(expanded && (actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0 ? View.VISIBLE : View.GONE);
        nextButton.setVisibility(expanded && (actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0 ? View.VISIBLE : View.GONE);
        player.setVisibility(expanded && (canToggle || previousButton.getVisibility()==View.VISIBLE || nextButton.getVisibility()==View.VISIBLE) ? View.VISIBLE : View.GONE);
        playbackButton.setText(playing?"Ⅱ":"▶");
        playbackButton.setContentDescription(playing?"Pausar":"Reproduzir");
        trackDuration=metadata==null?0:metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
        long played=state==null?0:position(state,playing);
        if(pending!=null){
            if(controller==null||!pending.token.equals(controller.getSessionToken())||SystemClock.elapsedRealtime()>pending.due || Math.abs(played-pending.at)<1800){pending=null;}
            else played=pending.at;
        }
        boolean seekVisible=expanded&&state!=null&&trackDuration>0&&state.getPosition()>=0;
        progress.setVisibility(seekVisible?View.VISIBLE:View.GONE);
        timeRow.setVisibility(seekVisible?View.VISIBLE:View.GONE);
        progress.setEnabled(seekVisible&&(actions&PlaybackState.ACTION_SEEK_TO)!=0);
        wave.setMoving(seekVisible&&playing&&android.animation.ValueAnimator.areAnimatorsEnabled());
        if(seekVisible&&!scrubbing){
            progress.setProgress((int)Math.min(1000,played*1000d/trackDuration));
            playedAt.setText(time(played));lengthLabel.setText(time(trackDuration));
        }
        boolean lyricMode=expanded&&state!=null&&!TextUtils.isEmpty(realTrack);
        String[] rows=lyricMode ? LyricsStore.window(this,realTrack,played):null;
        if(lyricMode&&rows==null&&metadata!=null)rows=AutoLyrics.window(this,realTrack,artist,metadata.getString(MediaMetadata.METADATA_KEY_ALBUM),trackDuration,played);
        if(!lyricMode)AutoLyrics.cancelPending();
        boolean showLyric=rows!=null&&(!TextUtils.isEmpty(rows[0])||!TextUtils.isEmpty(rows[1])||!TextUtils.isEmpty(rows[2]));
        lyrics.setVisibility(showLyric ? View.VISIBLE : View.GONE);
        lyricPrevious.setVisibility(rows!=null&&!TextUtils.isEmpty(rows[0])?View.VISIBLE:View.GONE);
        lyricNext.setVisibility(rows!=null&&!TextUtils.isEmpty(rows[2])?View.VISIBLE:View.GONE);
        if(showLyric){
            lyricPrevious.setText(rows[0]);lyricNext.setText(rows[2]);
            String shown=rows[1];
            if(!TextUtils.equals(lyrics.getText(),shown)){
                lyrics.setText(shown);lyrics.animate().cancel();
                if(android.animation.ValueAnimator.areAnimatorsEnabled()){
                    lyrics.setAlpha(.42f);lyrics.setTranslationY(dp(5));
                    lyrics.animate().alpha(1f).translationY(0).setDuration(210)
                      .setInterpolator(new android.view.animation.PathInterpolator(.26f,.76f,.3f,1f)).start();
                }else {lyrics.setAlpha(1f);lyrics.setTranslationY(0);}
            }
        }
    }

    private long position(PlaybackState state, boolean playing) {
        long pos = state.getPosition(), updateAt = state.getLastPositionUpdateTime();
        if(pos>=0 && playing && updateAt>0)pos+=(long)(Math.max(0L,SystemClock.elapsedRealtime()-updateAt)*state.getPlaybackSpeed());
        return pos;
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

    private void updateBubble(String app){
        if(TextUtils.equals(shownNotice,app)||noticeBubble==null)return;
        shownNotice=app;
        TextView bubble=noticeBubble;
        bubble.animate().cancel();
        if(app==null){
            if(bubble.getVisibility()!=View.VISIBLE)return;
            if(android.animation.ValueAnimator.areAnimatorsEnabled()){
                bubble.animate().alpha(0f).translationY(-dp(6)).setDuration(150).withEndAction(()->{
                    if(shownNotice==null && noticeBubble==bubble){bubble.setVisibility(View.GONE);bubble.setAlpha(1f);bubble.setTranslationY(0);}
                }).start();
            }else bubble.setVisibility(View.GONE);
            return;
        }
        bubble.setText("●   "+app+"  ·  Nova notificação");
        bubble.setVisibility(View.VISIBLE);
        if(android.animation.ValueAnimator.areAnimatorsEnabled()){
            bubble.setAlpha(0f);bubble.setTranslationY(-dp(8));bubble.setScaleX(.9f);
            bubble.animate().alpha(1).translationY(0).scaleX(1).setDuration(240)
              .setInterpolator(new android.view.animation.PathInterpolator(.22f,.82f,.3f,1f)).start();
        }else{bubble.setAlpha(1);bubble.setScaleX(1);bubble.setTranslationY(0);}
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
            MediaController paused = null;
            for (MediaController c : active) {
                PlaybackState p = c.getPlaybackState();
                if (p == null) continue;
                if (p.getState() == PlaybackState.STATE_PLAYING) return c;
                if (paused == null && p.getState() == PlaybackState.STATE_PAUSED) paused = c;
            }
            return paused;
        } catch (RuntimeException unavailable) { return null; }
    }

    private boolean makePill() {
        LinearLayout ui = new LinearLayout(this);
        ui.setOrientation(LinearLayout.VERTICAL);
        ui.setGravity(Gravity.CENTER);
        ui.setPadding(dp(10), 0, dp(10), 0);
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
        compact.setContentDescription("Ilha Luma. Toque ou segure para abrir.");
        compact.setFocusable(true);compact.setTooltipText("Toque ou segure para abrir a Ilha Luma");
        compact.addView(tinyArt,new LinearLayout.LayoutParams(dp(28),dp(28)));
        LinearLayout.LayoutParams titleLp=new LinearLayout.LayoutParams(0,dp(46),1);titleLp.leftMargin=dp(8);
        compact.addView(summary,titleLp);
        idleHandle=new View(this);GradientDrawable idle=new GradientDrawable();idle.setColor(0x66ffffff);idle.setCornerRadius(dp(3));idleHandle.setBackground(idle);
        compact.addView(idleHandle,new LinearLayout.LayoutParams(dp(24),dp(3)));
        compact.setOnClickListener(v -> toggleExpanded());
        compact.setOnLongClickListener(v -> {if(!expanded)toggleExpanded();return true;});
        playbackButton = text("Reproduzir", 14);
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
        pcButton = text("▣",17);
        pcButton.setContentDescription("Monitor do Luma Remote");
        pcButton.setTooltipText("Monitor do Luma Remote");
        pcButton.setFocusable(true);
        pcButton.setOnClickListener(v -> {
            try {
                Intent target = new Intent().setClassName(this, getPackageName() + ".RemoteActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(target);expanded=false;adjust();
            } catch (RuntimeException unavailable) {
                Toast.makeText(this, "Não consegui abrir o Monitor do Luma Remote.", Toast.LENGTH_SHORT).show();
            }
        });
        lyrics = text("", 13);
        lyrics.setMaxLines(2);
        lyrics.setEllipsize(TextUtils.TruncateAt.END);
        lyrics.setVisibility(View.GONE);
        ui.addView(compact,new LinearLayout.LayoutParams(-1,dp(46)));
        noticeBubble=text("",12);noticeBubble.setMinHeight(dp(36));
        noticeBubble.setPadding(dp(12),0,dp(12),0);noticeBubble.setGravity(Gravity.CENTER_VERTICAL);
        noticeBubble.setSingleLine();noticeBubble.setEllipsize(TextUtils.TruncateAt.END);
        noticeBubble.setTextColor(0xffe0f1fd);
        GradientDrawable noticeBg=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xff14253b,0xff0b111a});
        noticeBg.setCornerRadius(dp(18));noticeBg.setStroke(dp(1),0xff35547a);noticeBubble.setBackground(noticeBg);
        noticeBubble.setVisibility(View.GONE);
        LinearLayout.LayoutParams noticeBounds=new LinearLayout.LayoutParams(-1,-2);
        noticeBounds.setMargins(dp(3),0,dp(3),dp(6));ui.addView(noticeBubble,noticeBounds);
        details=new LinearLayout(this);details.setOrientation(LinearLayout.VERTICAL);details.setVisibility(View.GONE);
        details.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        wide=getResources().getConfiguration().screenWidthDp>=700;
        LinearLayout mediaLane=new LinearLayout(this);mediaLane.setOrientation(LinearLayout.VERTICAL);
        mediaLane.setPadding(dp(14),dp(4),dp(14),dp(6));

        LinearLayout wordLane=new LinearLayout(this);wordLane.setOrientation(LinearLayout.VERTICAL);
        nowPlaying=new LinearLayout(this);nowPlaying.setOrientation(LinearLayout.VERTICAL);
        nowPlaying.setGravity(Gravity.START);nowPlaying.setPadding(0,0,0,dp(1));
        LinearLayout mediaTop=new LinearLayout(this);mediaTop.setGravity(Gravity.CENTER_VERTICAL);
        mediaTop.addView(new View(this),new LinearLayout.LayoutParams(0,dp(38),1));
        mediaTop.addView(pcButton,new LinearLayout.LayoutParams(dp(44),dp(44)));
        TextView close=text("×",19);close.setContentDescription("Recolher ilha");close.setMinHeight(dp(44));close.setOnClickListener(v->toggleExpanded());
        mediaTop.addView(close,new LinearLayout.LayoutParams(dp(37),dp(44)));
        nowPlaying.addView(mediaTop,new LinearLayout.LayoutParams(-1,dp(45)));
        trackTitle=text("",18);trackTitle.setMinHeight(0);trackTitle.setSingleLine();trackTitle.setEllipsize(TextUtils.TruncateAt.END);trackTitle.setGravity(Gravity.START);nowPlaying.addView(trackTitle,new LinearLayout.LayoutParams(-1,dp(26)));
        trackArtist=text("",14);trackArtist.setMinHeight(0);trackArtist.setTextColor(0xffd3d0d2);trackArtist.setSingleLine();trackArtist.setEllipsize(TextUtils.TruncateAt.END);trackArtist.setGravity(Gravity.START);nowPlaying.addView(trackArtist,new LinearLayout.LayoutParams(-1,dp(21)));
        mediaLane.addView(nowPlaying);
        player=new LinearLayout(this);player.setGravity(Gravity.CENTER);
        playbackButton.setTextSize(25);
        previousButton=text("‹‹",23);previousButton.setContentDescription("Faixa anterior");
        nextButton=text("››",23);nextButton.setContentDescription("Próxima faixa");
        previousButton.setOnClickListener(v->skip(false));nextButton.setOnClickListener(v->skip(true));
        player.addView(previousButton,new LinearLayout.LayoutParams(dp(48),-2));
        player.addView(playbackButton,new LinearLayout.LayoutParams(0,-2,1));
        player.addView(nextButton,new LinearLayout.LayoutParams(dp(48),-2));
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
        mediaLane.addView(progress,new LinearLayout.LayoutParams(-1,dp(36)));
        timeRow=new LinearLayout(this);timeRow.setPadding(dp(13),0,dp(13),0);
        playedAt=text("",11);playedAt.setMinHeight(0);playedAt.setTextColor(0xffa9c2d4);playedAt.setGravity(Gravity.START);
        lengthLabel=text("",11);lengthLabel.setMinHeight(0);lengthLabel.setTextColor(0xffa9c2d4);lengthLabel.setGravity(Gravity.END);
        timeRow.addView(playedAt,new LinearLayout.LayoutParams(0,dp(15),1));
        timeRow.addView(lengthLabel,new LinearLayout.LayoutParams(0,dp(15),1));
        mediaLane.addView(timeRow,new LinearLayout.LayoutParams(-1,dp(15)));
        mediaLane.addView(player);
        lyricPrevious=neighbor();lyricNext=neighbor();
        lyrics.setMinHeight(0);lyrics.setPadding(dp(14),dp(3),dp(14),dp(3));lyrics.setTextSize(15);
        wordLane.addView(lyricPrevious);
        wordLane.addView(lyrics);
        wordLane.addView(lyricNext);
        wordLane.setPadding(0,dp(7),0,dp(3));
        details.addView(mediaLane,new LinearLayout.LayoutParams(-1,-2));
        details.addView(wordLane,new LinearLayout.LayoutParams(-1,-2));
        ui.addView(details);
        playbackButton.setVisibility(View.GONE);
        try {
            wm.addView(ui, layout());
            pill = ui;
            mediaKey=null;shownNotice=null;
            currentWidth = layout().width;
            return true;
        } catch (RuntimeException unavailable) { stopSelf(); return false; }
    }

    private WindowManager.LayoutParams layout() {
        int max = Math.max(48, getResources().getConfiguration().screenWidthDp - 24);
        int width = Math.min(max, expanded ? (wide?452:354) : (shownNotice!=null?225:controller!=null ? 208 : 94));
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(dp(width),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = dp(6);
        return p;
    }

    private void toggleExpanded() {
        expanded = !expanded;
        adjust();
        update();
    }

    private void adjust() {
        if(pill==null)return;
        if(morph!=null){morph.removeAllListeners();morph.cancel();morph=null;}
        final LinearLayout active=pill, panel=details;
        final int fromHeight=Math.max(dp(46),active.getHeight());
        final int fromWidth=currentWidth<=0?layout().width:currentWidth;
        final boolean open=expanded;
        final float fromArt=artwork.mix,toArt=open&&controller!=null?1f:0f;
        panel.animate().cancel();
        panel.setVisibility(open?View.VISIBLE:View.GONE);
        preparingMotion=true;update();preparingMotion=false;
        final WindowManager.LayoutParams bounds=layout();
        final int finish=bounds.width;
        active.measure(View.MeasureSpec.makeMeasureSpec(finish,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        final int toHeight=Math.max(dp(46),active.getMeasuredHeight());
        if(!android.animation.ValueAnimator.areAnimatorsEnabled()){
            panel.setAlpha(1);artwork.setMix(toArt);resize(active,bounds,finish);return;
        }
        if(open){panel.setAlpha(0);panel.animate().alpha(1).setStartDelay(55).setDuration(170).start();}
        morph=android.animation.ValueAnimator.ofFloat(0,1);
        morph.setDuration(open?330:270);
        morph.setInterpolator(new android.view.animation.PathInterpolator(.2f,.78f,.24f,1f));
        morph.addUpdateListener(a->{
            if(active!=pill)return;
            float t=(Float)a.getAnimatedValue();
            artwork.setMix(fromArt+(toArt-fromArt)*t);
            bounds.height=Math.round(fromHeight+(toHeight-fromHeight)*t);
            resize(active,bounds,Math.round(fromWidth+(finish-fromWidth)*t));
        });
        morph.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a){
                if(active!=pill)return;
                panel.setAlpha(1);artwork.setMix(toArt);
                bounds.height=WindowManager.LayoutParams.WRAP_CONTENT;resize(active,bounds,finish);
            }
        });
        morph.start();
    }
    private void resize(LinearLayout active,WindowManager.LayoutParams bounds,int width){
        try {
            bounds.width=width;wm.updateViewLayout(active,bounds);currentWidth=width;
            artwork.radius=dp(23)+dp(13)*Math.max(0,Math.min(1,(width-dp(208))/(float)dp(146)));
            artwork.invalidateSelf();active.invalidateOutline();
        } catch(RuntimeException unavailable){stopSelf();}
    }

    private class ArtPanel extends android.graphics.drawable.Drawable {
        final android.graphics.Paint paint=new android.graphics.Paint(3);
        android.graphics.Bitmap art;
        float mix=0f, radius=dp(23);
        void setMix(float x){if(Math.abs(mix-x)<.005f)return;mix=x;invalidateSelf();}
        void setArt(android.graphics.Bitmap a){art=a;invalidateSelf();}
        int accent(){
            try{int c=art.getPixel(art.getWidth()/2,art.getHeight()/2);return Color.rgb((Color.red(c)+510)/3,(Color.green(c)+510)/3,(Color.blue(c)+510)/3);}
            catch(RuntimeException e){return 0xffb4d2ff;}
        }
        @Override public void draw(android.graphics.Canvas c){
            android.graphics.Rect b=getBounds();float rad=radius;android.graphics.RectF rect=new android.graphics.RectF(b);
            paint.setShader(null);paint.setColor(Color.BLACK);c.drawRoundRect(rect,rad,rad,paint);
            if(art==null||art.isRecycled()||b.isEmpty()||mix<=0)return;
            android.graphics.Path cut=new android.graphics.Path();cut.addRoundRect(rect,rad,rad,android.graphics.Path.Direction.CW);
            int s=c.save();c.clipPath(cut);
            float scale=Math.max(b.width()/(float)art.getWidth(),b.height()/(float)art.getHeight());
            float x=b.exactCenterX()-art.getWidth()*scale/2f,y=b.exactCenterY()-art.getHeight()*scale/2f;
            paint.setColor(Color.WHITE);paint.setAlpha(Math.round(mix*255));c.drawBitmap(art,null,new android.graphics.RectF(x,y,x+art.getWidth()*scale,y+art.getHeight()*scale),paint);
            paint.setAlpha(255);paint.setShader(new android.graphics.LinearGradient(b.left,b.top,b.right,b.bottom,new int[]{0x90000000,0x68000000,0xbf000000},null,android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(rect,paint);paint.setShader(null);c.restoreToCount(s);
        }
        @Override public void getOutline(android.graphics.Outline outline){outline.setRoundRect(getBounds(),radius);}
        @Override public void setAlpha(int alpha){}
        @Override public void setColorFilter(android.graphics.ColorFilter filter){}
        @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    private class WaveTrack extends android.graphics.drawable.Drawable {
        final android.graphics.Paint ink=new android.graphics.Paint(3);
        int tint=0xffbbdcff;
        private boolean moving;
        private final Runnable pulse=new Runnable(){public void run(){
            if(!moving)return;invalidateSelf();scheduleSelf(this,SystemClock.uptimeMillis()+42);
        }};
        void setMoving(boolean on){
            if(on==moving)return;moving=on;unscheduleSelf(pulse);invalidateSelf();
            if(on)scheduleSelf(pulse,SystemClock.uptimeMillis()+42);
        }
        @Override protected boolean onLevelChange(int level){invalidateSelf();return true;}
        @Override public int getIntrinsicHeight(){return dp(19);}
        @Override public void draw(android.graphics.Canvas c){
            android.graphics.Rect b=getBounds();float y=b.exactCenterY(),left=b.left+dp(1),right=b.right-dp(1);
            if(right<=left)return;
            ink.setColor(0x66ffffff);c.drawRoundRect(left,y-dp(2),right,y+dp(2),dp(2),dp(2),ink);
            float end=left+(right-left)*getLevel()/10000f;
            if(end<=left)return;ink.setColor(tint);
            c.drawRoundRect(left,y-dp(1),end,y+dp(2),dp(2),dp(2),ink);
            if(end-left<dp(32))return;
            android.graphics.Path shape=new android.graphics.Path();
            shape.moveTo(left,y);
            double phase=moving?SystemClock.uptimeMillis()*0.0048:0d;
            float span=end-left;
            for(int j=1;j<=40;j++){
                float t=j/40f;
                float envelope=(float)Math.pow(Math.sin(Math.PI*t),1.45);
                float height=dp(8)*envelope*(.64f+.36f*(float)Math.sin(t*12-phase));
                shape.lineTo(left+span*t,y-height);
            }
            shape.lineTo(end,y);shape.close();
            c.drawPath(shape,ink);
        }
        @Override public void setAlpha(int alpha){ink.setAlpha(alpha);}
        @Override public void setColorFilter(android.graphics.ColorFilter f){ink.setColorFilter(f);}
        @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    private TextView neighbor(){
        TextView t=text("",13);t.setMinHeight(0);t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTextColor(0xff8996a3);t.setPadding(dp(14),dp(2),dp(14),dp(2));t.setVisibility(View.GONE);return t;
    }

    private ImageView art(int edge){
        ImageView v=new ImageView(this);v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xff152e41);bg.setCornerRadius(dp(edge>=40?11:6));
        v.setBackground(bg);v.setClipToOutline(true);v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return v;
    }
    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setGravity(Gravity.CENTER);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setMinHeight(dp(48));
        t.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    private int dp(int d) { return Math.round(d * getResources().getDisplayMetrics().density); }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        boolean restore=expanded;
        removePill();
        expanded=restore;
        update();
        if(restore)adjust();
    }

    private void removePill() {
        if(morph!=null){morph.removeAllListeners();morph.cancel();morph=null;}
        if(details!=null)details.animate().cancel();
        if(noticeBubble!=null)noticeBubble.animate().cancel();
        if(wave!=null)wave.setMoving(false);
        if (pill != null) {
            try { wm.removeViewImmediate(pill); } catch (RuntimeException ignored) {}
            pill = null;
            scrubbing=false;seekController=null;pending=null;
        }
    }

    @Override public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        if (receiveScreenEvents) unregisterReceiver(screenEvents);
        IslandNotifications.clear();AutoLyrics.cancelPending();
        removePill();
        controller = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
