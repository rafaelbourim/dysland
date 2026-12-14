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
    private TextView summary, timerButton, playbackButton, pcButton, lyrics, lyricsButton;
    private MediaController controller;
    private android.animation.ValueAnimator morph;
    private LinearLayout details, player;
    private TextView previousButton, nextButton;
    private SeekBar progress;
    private ImageView tinyArt;
    private ArtPanel artwork;
    private WaveTrack wave;
    private TextView trackTitle, trackArtist, playedAt, lengthLabel, lyricPrevious, lyricNext, noticeBubble, outputName;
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
    private boolean expanded, timerFinished;
    private long endAt;
    private boolean receiveScreenEvents;
    private final BroadcastReceiver screenEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent event) {
            if (Intent.ACTION_SCREEN_OFF.equals(event.getAction())) {
                IslandNotifications.clear();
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
            IslandNotifications.clear();
            expanded = false;
            controller = null;
            return;
        }
        if (pill == null && !makePill()) return;
        long left = endAt - SystemClock.elapsedRealtime();
        if (endAt != 0 && left <= 0) {
            endAt = 0;
            timerFinished = true;
            announceTimer();
        }
        controller = findSession();
        if(!expanded&&!preparingMotion&&(morph==null||!morph.isRunning())){
            WindowManager.LayoutParams compactBounds=layout();
            if(compactBounds.width!=currentWidth)resize(pill,compactBounds,compactBounds.width);
        }
        String remaining = String.format(Locale.ROOT, "%d:%02d",
                Math.max(0, left + 999) / 60000, (Math.max(0, left + 999) / 1000) % 60);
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
        String label=controller!=null?track:endAt!=0?"Timer  "+remaining:timerFinished?"Tempo esgotado":"Luma";
        if(expanded&&controller!=null)label="Reprodução";
        compact.setVisibility(expanded&&controller!=null?View.GONE:View.VISIBLE);
        if(!TextUtils.equals(summary.getText(),label))summary.setText(label);
        updateBubble(appLabel);
        boolean hasMedia=controller!=null;
        nowPlaying.setVisibility(expanded&&hasMedia?View.VISIBLE:View.GONE);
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
            if(art==null){tinyArt.setImageResource(getResources().getIdentifier("luma","drawable",getPackageName()));}
            else {tinyArt.setImageBitmap(art);}
            artwork.setArt(art);
            int accent=art==null?0xffb4d2ff:artwork.accent();
            wave.tint=accent;wave.invalidateSelf();
            progress.setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
        }
        if(expanded&&controller!=null)outputName.setText(outputLabel());
        timerButton.setText(endAt!=0?remaining+" · cancelar":"Timer 5 min");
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
        if(seekVisible&&!scrubbing){
            progress.setProgress((int)Math.min(1000,played*1000d/trackDuration));
            playedAt.setText(time(played));lengthLabel.setText(time(trackDuration));
        }
        boolean lyricMode=expanded&&state!=null&&!TextUtils.isEmpty(realTrack);
        String[] rows=lyricMode ? LyricsStore.window(this,realTrack,played):null;
        lyrics.setVisibility(lyricMode ? View.VISIBLE : View.GONE);
        lyricPrevious.setVisibility(rows!=null&&!TextUtils.isEmpty(rows[0])?View.VISIBLE:View.GONE);
        lyricNext.setVisibility(rows!=null&&!TextUtils.isEmpty(rows[2])?View.VISIBLE:View.GONE);
        if(lyricMode){
            lyricPrevious.setText(rows==null?"":rows[0]);lyricNext.setText(rows==null?"":rows[2]);
            String shown=rows==null?"Adicione um .lrc para acompanhar a letra":TextUtils.isEmpty(rows[1])?"♪":rows[1];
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

    private void announceTimer() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null || !nm.areNotificationsEnabled()) return;
        try {
            String timerChannel = "luma_island_timer";
            nm.createNotificationChannel(new NotificationChannel(timerChannel, "Timer Luma",
                    NotificationManager.IMPORTANCE_DEFAULT));
            nm.notify(NOTICE + 1, new Notification.Builder(this, timerChannel)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Timer Luma").setContentText("Tempo esgotado.")
                    .setAutoCancel(true).build());
        } catch (RuntimeException ignored) { /* The capsule still shows completion. */ }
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
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(Color.BLACK);
        surface.setCornerRadius(dp(24));
        ui.setBackground(surface);
        ui.setElevation(dp(6));
        summary = text("Luma", 13);
        summary.setSingleLine();
        summary.setEllipsize(TextUtils.TruncateAt.END);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        summary.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tinyArt=art(28);tinyArt.setImageResource(getResources().getIdentifier("luma","drawable",getPackageName()));
        compact=new LinearLayout(this);compact.setGravity(Gravity.CENTER_VERTICAL);compact.setPadding(dp(3),0,dp(3),0);
        compact.setContentDescription("Ilha Luma. Toque ou segure para abrir.");
        compact.setFocusable(true);compact.setTooltipText("Toque ou segure para abrir a Ilha Luma");
        compact.addView(tinyArt,new LinearLayout.LayoutParams(dp(28),dp(28)));
        LinearLayout.LayoutParams titleLp=new LinearLayout.LayoutParams(0,dp(46),1);titleLp.leftMargin=dp(8);
        compact.addView(summary,titleLp);
        compact.setOnClickListener(v -> toggleExpanded());
        compact.setOnLongClickListener(v -> {if(!expanded)toggleExpanded();return true;});
        timerButton = text("Timer 5 min", 14);
        timerButton.setOnClickListener(v -> {
            endAt = endAt == 0 ? SystemClock.elapsedRealtime() + 5 * 60_000L : 0;
            timerFinished = false;
            update();
        });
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
        pcButton = text("Monitor do PC", 14);
        pcButton.setOnClickListener(v -> {
            try {
                Intent target = new Intent().setClassName(this, getPackageName() + ".RemoteActivity")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(target);
                expanded = false;
                adjust();
            } catch (RuntimeException unavailable) {
                Toast.makeText(this, "Monitor do PC indisponível nesta versão.", Toast.LENGTH_SHORT).show();
            }
        });
        pcButton.setVisibility(View.GONE);
        lyricsButton = text("Importar letra (.lrc)", 13);
        lyricsButton.setOnClickListener(v -> {
            try {
                Intent add=new Intent().setClassName(this, getPackageName()+".LyricsActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                MediaMetadata m=controller==null?null:controller.getMetadata();
                if(m!=null)add.putExtra("track",m.getString(MediaMetadata.METADATA_KEY_TITLE));
                startActivity(add);
                expanded = false;
                adjust();
            } catch (RuntimeException unavailable) {
                Toast.makeText(this, "Importação indisponível nesta versão.", Toast.LENGTH_SHORT).show();
            }
        });
        lyricsButton.setVisibility(View.GONE);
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
        artwork=new ArtPanel();mediaLane.setBackground(artwork);mediaLane.setClipToOutline(true);
        LinearLayout wordLane=new LinearLayout(this);wordLane.setOrientation(LinearLayout.VERTICAL);
        nowPlaying=new LinearLayout(this);nowPlaying.setOrientation(LinearLayout.VERTICAL);
        nowPlaying.setGravity(Gravity.START);nowPlaying.setPadding(0,0,0,dp(1));
        LinearLayout mediaTop=new LinearLayout(this);mediaTop.setGravity(Gravity.CENTER_VERTICAL);
        outputName=text("Mídia",12);outputName.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        outputName.setSingleLine(true);outputName.setEllipsize(TextUtils.TruncateAt.END);
        mediaTop.addView(outputName,new LinearLayout.LayoutParams(0,dp(38),1));
        TextView out=text("Saída de mídia",12);
        out.setPadding(dp(12),0,dp(12),0);out.setMinHeight(dp(38));out.setFocusable(true);
        GradientDrawable outBg=new GradientDrawable();outBg.setColor(0x80000000);outBg.setCornerRadius(dp(18));out.setBackground(outBg);
        out.setOnClickListener(v->{try{startActivity(new Intent(this,MediaOutputActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(RuntimeException ignored){}});
        mediaTop.addView(out,new LinearLayout.LayoutParams(-2,dp(38)));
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
        LinearLayout shortcuts=new LinearLayout(this);shortcuts.setGravity(Gravity.CENTER);timerButton.setTextSize(12);pcButton.setTextSize(12);lyricsButton.setTextSize(12);
        lyricsButton.setText("Adicionar letra");
        shortcuts.addView(timerButton,new LinearLayout.LayoutParams(0,-2,1));
        shortcuts.addView(pcButton,new LinearLayout.LayoutParams(0,-2,1));
        shortcuts.addView(lyricsButton,new LinearLayout.LayoutParams(0,-2,1));
        details.addView(shortcuts);
        ui.addView(details);
        timerButton.setVisibility(View.GONE);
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
        int width = Math.min(max, expanded ? (wide?452:354) : (shownNotice!=null?225:controller!=null ? 208 : 150));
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
        if (!expanded && timerFinished) timerFinished = false;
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
        panel.animate().cancel();
        timerButton.setVisibility(open?View.VISIBLE:View.GONE);
        pcButton.setVisibility(open?View.VISIBLE:View.GONE);
        lyricsButton.setVisibility(open?View.VISIBLE:View.GONE);
        panel.setVisibility(open?View.VISIBLE:View.GONE);
        preparingMotion=true;update();preparingMotion=false;
        final WindowManager.LayoutParams bounds=layout();
        final int finish=bounds.width;
        active.measure(View.MeasureSpec.makeMeasureSpec(finish,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        final int toHeight=Math.max(dp(46),active.getMeasuredHeight());
        if(!android.animation.ValueAnimator.areAnimatorsEnabled()){
            panel.setAlpha(1);resize(active,bounds,finish);return;
        }
        if(open){panel.setAlpha(0);panel.animate().alpha(1).setStartDelay(55).setDuration(170).start();}
        morph=android.animation.ValueAnimator.ofFloat(0,1);
        morph.setDuration(open?330:270);
        morph.setInterpolator(new android.view.animation.PathInterpolator(.2f,.78f,.24f,1f));
        morph.addUpdateListener(a->{
            if(active!=pill)return;
            float t=(Float)a.getAnimatedValue();
            bounds.height=Math.round(fromHeight+(toHeight-fromHeight)*t);
            resize(active,bounds,Math.round(fromWidth+(finish-fromWidth)*t));
        });
        morph.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a){
                if(active!=pill)return;
                panel.setAlpha(1);
                bounds.height=WindowManager.LayoutParams.WRAP_CONTENT;resize(active,bounds,finish);
            }
        });
        morph.start();
    }
    private void resize(LinearLayout active,WindowManager.LayoutParams bounds,int width){
        try {
            bounds.width=width;wm.updateViewLayout(active,bounds);currentWidth=width;
            GradientDrawable bg=(GradientDrawable)active.getBackground();
            bg.setCornerRadius(dp(24)+dp(14)*Math.max(0,Math.min(1,(width-dp(208))/(float)dp(146))));
        } catch(RuntimeException unavailable){stopSelf();}
    }

    private String outputLabel(){
        try {
            android.media.MediaRouter2 router=android.media.MediaRouter2.getInstance(this);
            java.util.List<android.media.MediaRoute2Info> routes=router.getSystemController().getSelectedRoutes();
            if(routes.size()==1){CharSequence name=routes.get(0).getName();if(name!=null&&name.length()>0)return name.toString();}
        }catch(RuntimeException ignored){}
        return "Mídia";
    }
    private class ArtPanel extends android.graphics.drawable.Drawable {
        final android.graphics.Paint paint=new android.graphics.Paint(3);
        android.graphics.Bitmap art;
        void setArt(android.graphics.Bitmap a){art=a;invalidateSelf();}
        int accent(){
            try{int c=art.getPixel(art.getWidth()/2,art.getHeight()/2);return Color.rgb((Color.red(c)+510)/3,(Color.green(c)+510)/3,(Color.blue(c)+510)/3);}
            catch(RuntimeException e){return 0xffb4d2ff;}
        }
        @Override public void draw(android.graphics.Canvas c){
            android.graphics.Rect b=getBounds();float rad=dp(24);android.graphics.RectF rect=new android.graphics.RectF(b);
            paint.setShader(null);paint.setColor(Color.BLACK);c.drawRoundRect(rect,rad,rad,paint);
            if(art==null||art.isRecycled()||b.isEmpty())return;
            android.graphics.Path cut=new android.graphics.Path();cut.addRoundRect(rect,rad,rad,android.graphics.Path.Direction.CW);
            int s=c.save();c.clipPath(cut);
            float scale=Math.max(b.width()/(float)art.getWidth(),b.height()/(float)art.getHeight());
            float x=b.exactCenterX()-art.getWidth()*scale/2f,y=b.exactCenterY()-art.getHeight()*scale/2f;
            paint.setColor(Color.WHITE);c.drawBitmap(art,null,new android.graphics.RectF(x,y,x+art.getWidth()*scale,y+art.getHeight()*scale),paint);
            paint.setShader(new android.graphics.LinearGradient(b.left,b.top,b.right,b.bottom,new int[]{0x90000000,0x68000000,0xbf000000},null,android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(rect,paint);paint.setShader(null);c.restoreToCount(s);
        }
        @Override public void getOutline(android.graphics.Outline outline){outline.setRoundRect(getBounds(),dp(24));}
        @Override public void setAlpha(int alpha){}
        @Override public void setColorFilter(android.graphics.ColorFilter filter){}
        @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    private class WaveTrack extends android.graphics.drawable.Drawable {
        final android.graphics.Paint ink=new android.graphics.Paint(3);
        int tint=0xffbbdcff;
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
            float peak=left+(end-left)*.42f;
            shape.cubicTo(left+(end-left)*.2f,y,peak-dp(9),y-dp(7),peak,y-dp(7));
            shape.cubicTo(peak+dp(12),y-dp(7),end-dp(10),y,end,y);shape.close();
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
        IslandNotifications.clear();
        removePill();
        controller = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
