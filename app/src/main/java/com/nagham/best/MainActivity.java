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
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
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
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;

public class MainActivity extends AppCompatActivity {
    private static final int REQ_AUDIO = 1001;
    private static final int REQ_NOTIF = 1002;
    private static final String CHANNEL_ID = "nagham_playback_channel";
    private static final int NOTIF_ID = 77;
    private static final String ACTION_TOGGLE_PLAY = "com.nagham.best.ACTION_TOGGLE_PLAY";

    private WebView webView;
    private static MediaPlayer sharedPlayer;
    private static String lastPlayedUrl = "";
    private static String lastPlayedTitle = "Nagham";
    private static boolean receiverRegistered = false;

    private final BroadcastReceiver mediaControlReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (ACTION_TOGGLE_PLAY.equals(intent.getAction())) {
                togglePlaybackFromNotification(context);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        createNotificationChannel();
        registerMediaReceiver();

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

    private void registerMediaReceiver() {
        if (!receiverRegistered) {
            IntentFilter filter = new IntentFilter(ACTION_TOGGLE_PLAY);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(mediaControlReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(mediaControlReceiver, filter);
            }
            receiverRegistered = true;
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
                MediaStore.Audio.Media.DATE_ADDED
        };
        String sortOrder = MediaStore.Audio.Media.DATE_ADDED + " DESC, " + MediaStore.Audio.Media._ID + " DESC";

        try (Cursor c = getContentResolver().query(uri, proj, null, null, sortOrder)) {
            if (c != null) {
                int idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
                int titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE);
                int nameCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME);
                while (c.moveToNext()) {
                    long id = c.getLong(idCol);
                    Uri contentUri = ContentUris.withAppendedId(uri, id);
                    JSONObject item = new JSONObject();
                    item.put("id", id);
                    item.put("title", c.getString(titleCol));
                    item.put("name", c.getString(nameCol));
                    item.put("url", contentUri.toString());
                    arr.put(item);
                }
            }
        } catch (Exception ignored) {}

        String js = "window.onNativeAudioLoaded && window.onNativeAudioLoaded(" + arr.toString() + ");";
        webView.post(() -> webView.evaluateJavascript(js, null));
    }

    private static void togglePlaybackFromNotification(Context ctx) {
        try {
            if (sharedPlayer != null && sharedPlayer.isPlaying()) {
                sharedPlayer.pause();
                showMediaNotification(ctx, lastPlayedTitle, false);
                return;
            }
            if (sharedPlayer != null) {
                sharedPlayer.start();
                showMediaNotification(ctx, lastPlayedTitle, true);
                return;
            }
            if (lastPlayedUrl != null && !lastPlayedUrl.isEmpty()) {
                MediaPlayer mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build());
                mp.setDataSource(ctx, Uri.parse(lastPlayedUrl));
                mp.prepare();
                mp.start();
                sharedPlayer = mp;
                showMediaNotification(ctx, lastPlayedTitle, true);
            }
        } catch (IOException | IllegalStateException ignored) {}
    }

    private static void showMediaNotification(Context ctx, String title, boolean isPlaying) {
        Intent openAppIntent = new Intent(ctx, MainActivity.class);
        openAppIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPi = PendingIntent.getActivity(
                ctx, 0, openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent toggleIntent = new Intent(ACTION_TOGGLE_PLAY);
        toggleIntent.setPackage(ctx.getPackageName());
        PendingIntent togglePi = PendingIntent.getBroadcast(
                ctx, 1, toggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationCompat.Builder builder = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title != null && !title.isEmpty() ? title : "Nagham")
                .setContentText(isPlaying ? "يعمل الآن" : "متوقف مؤقتاً")
                .setContentIntent(contentPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(
                        isPlaying ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        isPlaying ? "إيقاف مؤقت" : "تشغيل",
                        togglePi
                );

        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID, builder.build());
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "تشغيل الصوتيات",
                    NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(ch);
            }
        }
    }

    public class NativeBridge {
        @JavascriptInterface
        public void onTrackPlay(String url, String title) {
            if (url != null && !url.isEmpty()) {
                lastPlayedUrl = url;
                lastPlayedTitle = (title != null && !title.isEmpty()) ? title : "Nagham";
                showMediaNotification(MainActivity.this, lastPlayedTitle, true);
            }
        }

        @JavascriptInterface
        public void onTrackPause(String title) {
            if (title != null && !title.isEmpty()) {
                lastPlayedTitle = title;
            }
            showMediaNotification(MainActivity.this, lastPlayedTitle, false);
        }
    }
}
