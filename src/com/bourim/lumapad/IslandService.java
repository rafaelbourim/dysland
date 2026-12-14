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
    private android.widget.ProgressBar progress;
    private int currentWidth;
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
        String remaining = String.format(Locale.ROOT, "%d:%02d",
                Math.max(0, left + 999) / 60000, (Math.max(0, left + 999) / 1000) % 60);
        PlaybackState state = controller == null ? null : controller.getPlaybackState();
        boolean playing = state != null && state.getState() == PlaybackState.STATE_PLAYING;
        String realTrack = null;
        if (controller != null) {
            MediaMetadata metadata = controller.getMetadata();
            if (metadata != null) {
                realTrack = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
                if (TextUtils.isEmpty(realTrack)) realTrack = metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            }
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
        String label = appLabel != null ? "Notificação · " + appLabel
                : endAt != 0 ? "Timer   " + remaining
                : timerFinished ? "Tempo esgotado"
                : controller != null ? ((playing ? "Tocando  " : "Mídia  ") + track) : "Luma";
        if (!TextUtils.equals(summary.getText(), label)) summary.setText(label);
        timerButton.setText(endAt != 0 ? "Cancelar timer" : "Timer 5 min");
        long actions = state == null ? 0 : state.getActions();
        boolean canToggle = (actions & PlaybackState.ACTION_PLAY_PAUSE) != 0
                || (actions & (playing ? PlaybackState.ACTION_PAUSE : PlaybackState.ACTION_PLAY)) != 0;
        playbackButton.setVisibility(expanded && canToggle ? View.VISIBLE : View.GONE);
        previousButton.setVisibility(expanded && (actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0 ? View.VISIBLE : View.GONE);
        nextButton.setVisibility(expanded && (actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0 ? View.VISIBLE : View.GONE);
        player.setVisibility(expanded && (canToggle || previousButton.getVisibility()==View.VISIBLE || nextButton.getVisibility()==View.VISIBLE) ? View.VISIBLE : View.GONE);
        MediaMetadata current=controller==null?null:controller.getMetadata();
        long duration=current==null?0:current.getLong(MediaMetadata.METADATA_KEY_DURATION);
        progress.setVisibility(expanded && state!=null && duration>0 && state.getPosition()>=0?View.VISIBLE:View.GONE);
        if(progress.getVisibility()==View.VISIBLE) progress.setProgress((int)Math.min(1000, position(state,playing)*1000d/duration));
        playbackButton.setText(playing ? "Pausar" : "Reproduzir");
        lyrics.setVisibility(expanded && state != null && !TextUtils.isEmpty(realTrack)
                ? View.VISIBLE : View.GONE);
        if (lyrics.getVisibility() == View.VISIBLE) {
            long pos = position(state,playing);
            String line = pos < 0 ? null : LyricsStore.line(this, realTrack, pos);
            String shown = TextUtils.isEmpty(line) ? "Sem letra local neste trecho" : line;
            if (!TextUtils.equals(lyrics.getText(), shown)) lyrics.setText(shown);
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
        surface.setColor(0xF022252B);
        surface.setCornerRadius(dp(26));
        surface.setStroke(dp(1), 0x554F545E);
        ui.setBackground(surface);
        summary = text("Luma", 13);
        summary.setSingleLine();
        summary.setEllipsize(TextUtils.TruncateAt.END);
        summary.setTooltipText("Ilha Luma. Toque para abrir ou recolher.");
        summary.setOnClickListener(v -> toggleExpanded());
        summary.setOnLongClickListener(v -> {
            if (!expanded) toggleExpanded();
            return true;
        });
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
        ui.addView(summary);
        details=new LinearLayout(this);details.setOrientation(LinearLayout.VERTICAL);details.setVisibility(View.GONE);
        details.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        player=new LinearLayout(this);player.setGravity(Gravity.CENTER);
        previousButton=text("‹‹",19);previousButton.setContentDescription("Faixa anterior");
        nextButton=text("››",19);nextButton.setContentDescription("Próxima faixa");
        previousButton.setOnClickListener(v->skip(false));nextButton.setOnClickListener(v->skip(true));
        player.addView(previousButton,new LinearLayout.LayoutParams(dp(48),-2));
        player.addView(playbackButton,new LinearLayout.LayoutParams(0,-2,1));
        player.addView(nextButton,new LinearLayout.LayoutParams(dp(48),-2));
        progress=new android.widget.ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);progress.setContentDescription("Progresso da faixa");
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(0xffaedaff));
        details.addView(progress,new LinearLayout.LayoutParams(-1,dp(8)));
        details.addView(player);
        details.addView(lyrics);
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
            currentWidth = layout().width;
            return true;
        } catch (RuntimeException unavailable) { stopSelf(); return false; }
    }

    private WindowManager.LayoutParams layout() {
        int max = Math.max(48, getResources().getConfiguration().screenWidthDp - 24);
        int width = Math.min(max, expanded ? 340 : 150);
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
        if (pill == null) return;
        if(morph!=null){morph.removeAllListeners();morph.cancel();morph=null;}
        timerButton.setVisibility(expanded ? View.VISIBLE : View.GONE);
        pcButton.setVisibility(expanded ? View.VISIBLE : View.GONE);
        lyricsButton.setVisibility(expanded ? View.VISIBLE : View.GONE);
        final WindowManager.LayoutParams bounds=layout();
        final int finish=bounds.width;
        final boolean open=expanded;
        final LinearLayout active=pill, panel=details;
        panel.animate().cancel();
        if(open){panel.setVisibility(View.VISIBLE);panel.setAlpha(0f);}
        if(!android.animation.ValueAnimator.areAnimatorsEnabled()){
            panel.setVisibility(open?View.VISIBLE:View.GONE);panel.setAlpha(1f);resize(active,bounds,finish);return;
        }
        morph=android.animation.ValueAnimator.ofInt(currentWidth<=0?finish:currentWidth,finish);
        morph.setDuration(open?250:210);
        morph.setInterpolator(new android.view.animation.PathInterpolator(.22f,.80f,.25f,1f));
        morph.addUpdateListener(a->{if(active==pill)resize(active,bounds,(Integer)a.getAnimatedValue());});
        morph.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a){
                if(active!=pill)return;
                panel.setVisibility(open?View.VISIBLE:View.GONE);panel.setAlpha(1f);
            }
        });
        panel.animate().alpha(open?1f:0f).setStartDelay(open?55:0).setDuration(open?160:120).start();
        morph.start();
    }
    private void resize(LinearLayout active,WindowManager.LayoutParams bounds,int width){
        try {bounds.width=width;wm.updateViewLayout(active,bounds);currentWidth=width;}
        catch(RuntimeException unavailable){stopSelf();}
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
        adjust();
    }

    private void removePill() {
        if(morph!=null){morph.removeAllListeners();morph.cancel();morph=null;}
        if(details!=null)details.animate().cancel();
        if (pill != null) {
            try { wm.removeViewImmediate(pill); } catch (RuntimeException ignored) {}
            pill = null;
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
