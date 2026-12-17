package com.nagham.best;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioAttributes;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.media.app.NotificationCompat.MediaStyle;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends AppCompatActivity {
    private static final int REQ_AUDIO = 1001;
    private static final int REQ_NOTIF = 1002;
    private static final String CHANNEL_ID = "nagham_playback_channel";
    private static final int NOTIF_ID = 77;
    private static final String ACTION_TOGGLE_PLAY = "com.nagham.best.ACTION_TOGGLE_PLAY";

    private WebView webView;
    private static MediaPlayer sharedPlayer;
    private static MediaSession mediaSession;
    private static String lastPlayedUrl = "";
    private static String lastPlayedTitle = "Nagham";
    private static long currentDurationMs = 0L;
    private static long currentPositionMs = 0L;
    private static boolean receiverRegistered = false;
    private static final Handler progressHandler = new Handler(Looper.getMainLooper());
    private static Runnable progressRunnable;

    private static final BroadcastReceiver mediaControlReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && ACTION_TOGGLE_PLAY.equals(intent.getAction())) {
                togglePlaybackFromNotification(context.getApplicationContext());
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        createNotificationChannel(this);
        initMediaSession(this);
        registerMediaReceiver(this);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);

        webView.addJavascriptInterface(new NativeBridge(), "NaghamBridge");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                requestPermissionsSequentially();
            }
        });

        webView.loadUrl("file:///android_asset/index.html");
    }

    private static void registerMediaReceiver(Context ctx) {
        if (!receiverRegistered) {
            IntentFilter filter = new IntentFilter(ACTION_TOGGLE_PLAY);
            Context appCtx = ctx.getApplicationContext();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(mediaControlReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                appCtx.registerReceiver(mediaControlReceiver, filter);
            }
            receiverRegistered = true;
        }
    }

    private static void initMediaSession(Context ctx) {
        final Context appCtx = ctx.getApplicationContext();
        if (mediaSession == null) {
            mediaSession = new MediaSession(appCtx, "NaghamMediaSession");
            mediaSession.setCallback(new MediaSession.Callback() {
                @Override
                public void onPlay() {
                    if (sharedPlayer == null || !sharedPlayer.isPlaying()) {
                        togglePlaybackFromNotification(appCtx);
                    }
                }

                @Override
                public void onPause() {
                    if (sharedPlayer != null && sharedPlayer.isPlaying()) {
                        togglePlaybackFromNotification(appCtx);
                    }
                }

                @Override
                public void onStop() {
                    if (sharedPlayer != null && sharedPlayer.isPlaying()) {
                        sharedPlayer.pause();
                    }
                    stopProgressUpdates();
                    updatePlaybackState(false, currentPositionMs);
                    showMediaNotification(appCtx, lastPlayedTitle, false);
                }

                @Override
                public void onSeekTo(long pos) {
                    currentPositionMs = Math.max(0L, pos);
                    if (sharedPlayer != null) {
                        try {
                            sharedPlayer.seekTo((int) currentPositionMs);
                            updatePlaybackState(sharedPlayer.isPlaying(), sharedPlayer.getCurrentPosition());
                        } catch (Exception ignored) {}
                    } else {
                        updatePlaybackState(false, currentPositionMs);
                    }
                }
            });
        }
        mediaSession.setActive(true);
    }

    private static void updateMetadata(String title, long durationMs) {
        if (mediaSession == null) return;
        MediaMetadata.Builder mb = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title != null && !title.isEmpty() ? title : "Nagham");
        if (durationMs > 0) {
            mb.putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs);
        }
        mediaSession.setMetadata(mb.build());
    }

    private static void updatePlaybackState(boolean isPlaying, long positionMs) {
        if (mediaSession == null) return;
        currentPositionMs = Math.max(0L, positionMs);
        int state = isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
        long actions = PlaybackState.ACTION_PLAY
                | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_STOP
                | PlaybackState.ACTION_SEEK_TO;

        PlaybackState pbState = new PlaybackState.Builder()
                .setActions(actions)
                .setState(state, currentPositionMs, isPlaying ? 1.0f : 0.0f)
                .build();
        mediaSession.setPlaybackState(pbState);
        mediaSession.setActive(true);
    }

    private static void startProgressUpdates(final Context appCtx) {
        stopProgressUpdates();
        progressRunnable = new Runnable() {
            @Override
            public void run() {
                if (sharedPlayer != null && sharedPlayer.isPlaying()) {
                    try {
                        currentPositionMs = sharedPlayer.getCurrentPosition();
                        long dur = sharedPlayer.getDuration();
                        if (dur > 0) currentDurationMs = dur;
                        updateMetadata(lastPlayedTitle, currentDurationMs);
                        updatePlaybackState(true, currentPositionMs);
                    } catch (Exception ignored) {}
                    progressHandler.postDelayed(this, 1000);
                }
            }
        };
        progressHandler.postDelayed(progressRunnable, 1000);
    }

    private static void stopProgressUpdates() {
        if (progressRunnable != null) {
            progressHandler.removeCallbacks(progressRunnable);
        }
    }

    private void requestPermissionsSequentially() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
                return;
            }
        }
        checkAndRequestAudioPermission();
    }

    private void checkAndRequestAudioPermission() {
        String perm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? Manifest.permission.READ_MEDIA_AUDIO
                : Manifest.permission.READ_EXTERNAL_STORAGE;

        if (ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED) {
            sendAudioFilesToWebView();
        } else {
            ActivityCompat.requestPermissions(this, new String[]{perm}, REQ_AUDIO);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIF) {
            checkAndRequestAudioPermission();
        } else if (requestCode == REQ_AUDIO) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                sendAudioFilesToWebView();
            }
        }
    }

    private void sendAudioFilesToWebView() {
        JSONArray arr = new JSONArray();
        Uri uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] proj = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATE_ADDED
        };
        String sortOrder = MediaStore.Audio.Media.DATE_ADDED + " DESC, " + MediaStore.Audio.Media._ID + " DESC";

        try (Cursor c = getContentResolver().query(uri, proj, null, null, sortOrder)) {
            if (c != null) {
                int idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
                int titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE);
                int nameCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME);
                int durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION);
                while (c.moveToNext()) {
                    long id = c.getLong(idCol);
                    Uri contentUri = ContentUris.withAppendedId(uri, id);
                    JSONObject item = new JSONObject();
                    item.put("id", id);
                    item.put("title", c.getString(titleCol));
                    item.put("name", c.getString(nameCol));
                    item.put("duration", c.getLong(durCol));
                    item.put("url", contentUri.toString());
                    arr.put(item);
                }
            }
        } catch (Exception ignored) {}

        final String js = "window.onNativeAudioLoaded && window.onNativeAudioLoaded(" + arr.toString() + ");";
        webView.post(new Runnable() {
            @Override
            public void run() {
                webView.evaluateJavascript(js, null);
            }
        });
    }

    private static void togglePlaybackFromNotification(Context ctx) {
        final Context appCtx = ctx.getApplicationContext();
        initMediaSession(appCtx);
        try {
            if (sharedPlayer != null && sharedPlayer.isPlaying()) {
                sharedPlayer.pause();
                currentPositionMs = sharedPlayer.getCurrentPosition();
                stopProgressUpdates();
                updatePlaybackState(false, currentPositionMs);
                showMediaNotification(appCtx, lastPlayedTitle, false);
                return;
            }
            if (sharedPlayer != null) {
                sharedPlayer.start();
                currentDurationMs = sharedPlayer.getDuration();
                updateMetadata(lastPlayedTitle, currentDurationMs);
                updatePlaybackState(true, sharedPlayer.getCurrentPosition());
                startProgressUpdates(appCtx);
                showMediaNotification(appCtx, lastPlayedTitle, true);
                return;
            }
            if (lastPlayedUrl != null && !lastPlayedUrl.isEmpty()) {
                MediaPlayer mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build());
                mp.setDataSource(appCtx, Uri.parse(lastPlayedUrl));
                mp.prepare();
                if (currentPositionMs > 0 && currentPositionMs < mp.getDuration()) {
                    mp.seekTo((int) currentPositionMs);
                }
                mp.start();
                sharedPlayer = mp;
                currentDurationMs = mp.getDuration();
                updateMetadata(lastPlayedTitle, currentDurationMs);
                updatePlaybackState(true, mp.getCurrentPosition());
                startProgressUpdates(appCtx);
                showMediaNotification(appCtx, lastPlayedTitle, true);
            }
        } catch (Exception ignored) {}
    }

    private static void showMediaNotification(Context ctx, String title, boolean isPlaying) {
        Context appCtx = ctx.getApplicationContext();
        initMediaSession(appCtx);

        Intent openAppIntent = new Intent(appCtx, MainActivity.class);
        openAppIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPi = PendingIntent.getActivity(
                appCtx, 0, openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent toggleIntent = new Intent(ACTION_TOGGLE_PLAY);
        toggleIntent.setPackage(appCtx.getPackageName());
        PendingIntent togglePi = PendingIntent.getBroadcast(
                appCtx, 1, toggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationCompat.Builder builder = new NotificationCompat.Builder(appCtx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title != null && !title.isEmpty() ? title : "Nagham")
                .setContentText(isPlaying ? "يعمل الآن" : "متوقف مؤقتاً")
                .setContentIntent(contentPi)
                .setOngoing(isPlaying)
                .setOnlyAlertOnce(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .addAction(
                        isPlaying ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        isPlaying ? "إيقاف مؤقت" : "تشغيل",
                        togglePi
                );

        NotificationManager nm = (NotificationManager) appCtx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID, builder.build());
        }
    }

    private static void createNotificationChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "تشغيل الصوتيات",
                    NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.createNotificationChannel(ch);
            }
        }
    }

    public class NativeBridge {
        @JavascriptInterface
        public void onTrackPlay(String url, String title, long durationMs, long positionMs) {
            if (url != null && !url.isEmpty()) {
                lastPlayedUrl = url;
                lastPlayedTitle = (title != null && !title.isEmpty()) ? title : "Nagham";
                if (durationMs > 0) currentDurationMs = durationMs;
                if (positionMs >= 0) currentPositionMs = positionMs;
                updateMetadata(lastPlayedTitle, currentDurationMs);
                updatePlaybackState(true, currentPositionMs);
                showMediaNotification(MainActivity.this, lastPlayedTitle, true);
            }
        }

        @JavascriptInterface
        public void onTrackPause(String title, long positionMs) {
            if (title != null && !title.isEmpty()) {
                lastPlayedTitle = title;
            }
            if (positionMs >= 0) currentPositionMs = positionMs;
            stopProgressUpdates();
            updatePlaybackState(false, currentPositionMs);
            showMediaNotification(MainActivity.this, lastPlayedTitle, false);
        }
    }
}
