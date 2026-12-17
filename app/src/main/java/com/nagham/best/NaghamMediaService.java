package com.nagham.best;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.media.app.NotificationCompat.MediaStyle;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;

public class NaghamMediaService extends Service {
    public static final String ACTION_UPDATE = "com.nagham.best.MEDIA_UPDATE";
    public static final String ACTION_PLAY = "com.nagham.best.MEDIA_PLAY";
    public static final String ACTION_PAUSE = "com.nagham.best.MEDIA_PAUSE";
    public static final String ACTION_PREVIOUS = "com.nagham.best.MEDIA_PREVIOUS";
    public static final String ACTION_NEXT = "com.nagham.best.MEDIA_NEXT";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_ARTIST = "artist";
    public static final String EXTRA_DURATION = "duration";
    public static final String EXTRA_POSITION = "position";
    public static final String EXTRA_PLAYING = "playing";

    private static final String CHANNEL_ID = "nagham_media_playback";
    private static final int NOTIFICATION_ID = 7302;
    private MediaSessionCompat mediaSession;
    private String title = "نغم الأفضل";
    private String artist = "مكتبتي الصوتية HD";
    private long duration;
    private long position;
    private boolean playing;

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        mediaSession = new MediaSessionCompat(this, "NaghamBestMediaSession");
        mediaSession.setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS |
                MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS);
        mediaSession.setCallback(new MediaSessionCompat.Callback() {
            @Override public void onPlay() { send(ACTION_PLAY, "play"); }
            @Override public void onPause() { send(ACTION_PAUSE, "pause"); }
            @Override public void onSkipToPrevious() { send(ACTION_PREVIOUS, "previous"); }
            @Override public void onSkipToNext() { send(ACTION_NEXT, "next"); }
            @Override public void onStop() { send(ACTION_PAUSE, "pause"); }
        });
        mediaSession.setActive(true);
    }

    private void send(String action, String jsAction) {
        MainActivity.dispatchMediaAction(jsAction);
        if (ACTION_PAUSE.equals(action)) playing = false;
        if (ACTION_PLAY.equals(action)) playing = true;
        updateSessionAndNotification();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String action = intent.getAction();
        if (ACTION_UPDATE.equals(action)) {
            title = intent.getStringExtra(EXTRA_TITLE) == null ? "نغم الأفضل" : intent.getStringExtra(EXTRA_TITLE);
            artist = intent.getStringExtra(EXTRA_ARTIST) == null ? "مكتبتي الصوتية HD" : intent.getStringExtra(EXTRA_ARTIST);
            duration = intent.getLongExtra(EXTRA_DURATION, 0);
            position = intent.getLongExtra(EXTRA_POSITION, 0);
            playing = intent.getBooleanExtra(EXTRA_PLAYING, false);
            updateSessionAndNotification();
        } else if (ACTION_PLAY.equals(action)) send(ACTION_PLAY, "play");
        else if (ACTION_PAUSE.equals(action)) send(ACTION_PAUSE, "pause");
        else if (ACTION_PREVIOUS.equals(action)) send(ACTION_PREVIOUS, "previous");
        else if (ACTION_NEXT.equals(action)) send(ACTION_NEXT, "next");
        return START_NOT_STICKY;
    }

    private void updateSessionAndNotification() {
        if (mediaSession == null) return;
        mediaSession.setMetadata(new MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration)
                .build());
        long actions = PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PAUSE |
                PlaybackStateCompat.ACTION_PLAY_PAUSE | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS |
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT | PlaybackStateCompat.ACTION_STOP;
        PlaybackStateCompat state = new PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(playing ? PlaybackStateCompat.STATE_PLAYING : PlaybackStateCompat.STATE_PAUSED,
                        position, 1.0f)
                .build();
        mediaSession.setPlaybackState(state);

        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_music)
                .setContentTitle(title)
                .setContentText(artist)
                .setContentIntent(content)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setOnlyAlertOnce(true)
                .setOngoing(playing)
                .setShowWhen(false)
                .addAction(new NotificationCompat.Action(android.R.drawable.ic_media_previous,
                        "السابق", actionPending(ACTION_PREVIOUS, 2)))
                .addAction(new NotificationCompat.Action(
                        playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        playing ? "إيقاف مؤقت" : "تشغيل",
                        actionPending(playing ? ACTION_PAUSE : ACTION_PLAY, 3)))
                .addAction(new NotificationCompat.Action(android.R.drawable.ic_media_next,
                        "التالي", actionPending(ACTION_NEXT, 4)))
                .setStyle(new MediaStyle().setMediaSession(mediaSession.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2));
        return builder.build();
    }

    private PendingIntent actionPending(String action, int requestCode) {
        Intent intent = new Intent(this, NaghamMediaService.class).setAction(action);
        return PendingIntent.getService(this, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    "تشغيل نغم الأفضل", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("أزرار التحكم بالمقطع الصوتي الجاري تشغيله");
            channel.setShowBadge(false);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    @Nullable @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        if (mediaSession != null) { mediaSession.setActive(false); mediaSession.release(); mediaSession = null; }
        MainActivity.onMediaServiceStopped();
        super.onDestroy();
    }
}
