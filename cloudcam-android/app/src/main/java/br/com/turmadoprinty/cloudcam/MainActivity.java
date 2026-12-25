package br.com.turmadoprinty.cloudcam;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.util.Range;
import android.util.LruCache;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.app.AlertDialog;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.AspectRatio;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.DynamicRange;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.FileOutputOptions;
import androidx.camera.video.MediaStoreOutputOptions;
import androidx.camera.video.PendingRecording;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import com.google.common.util.concurrent.ListenableFuture;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

public class MainActivity extends AppCompatActivity {
    private static final String API = "https://www.turmadoprinty.com.br";
    private static final long MAX_VIDEO_DURATION_MS = 15L * 60 * 1000;
    // Encode at capture time so the private local file and the uploaded MP4 are compact.
    private static final int VIDEO_FRAME_RATE = 30;
    private static final int VIDEO_FHD_BITRATE = 4_000_000;
    private static final int VIDEO_HD_BITRATE = 2_500_000;
    private static final int VIDEO_SD_BITRATE = 1_000_000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newCachedThreadPool();
    private String token = "";
    private boolean registering = false;
    private boolean frontCamera = false;
    private boolean recording = false;
    private ProcessCameraProvider provider;
    private Camera camera;
    private PreviewView previewView;
    private ImageCapture imageCapture;
    private VideoCapture<Recorder> videoCapture;
    private Recording activeRecording;
    private long recordingStartedAt;
    private final Runnable stopAtVideoLimit = () -> {
        if (recording && activeRecording != null) {
            activeRecording.stop();
        }
    };
    private TextView elapsedTime;
    private ImageButton recordButton;
    private boolean videoMode = false;
    private final Set<String> thumbnailJobs = ConcurrentHashMap.newKeySet();
    private final Set<String> thumbnailAttempted = ConcurrentHashMap.newKeySet();
    private final Set<String> deletedCaptureIds = ConcurrentHashMap.newKeySet();
    private final Set<String> deletingCaptureIds = ConcurrentHashMap.newKeySet();
    private String viewedCaptureId = "";
    private final java.util.concurrent.ConcurrentMap<String, JSONObject> pendingCaptures = new ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<String, JSONObject> localCaptureItems = new ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<String, TextView> uploadProgressViews = new ConcurrentHashMap<>();
    private ExoPlayer activePlayer;
    private String playingLocalPath = "";
    private final Set<String> deferredMediaDeletes = ConcurrentHashMap.newKeySet();
    private SeekBar activeSeekBar;
    private TextView activePlaybackPosition;
    private TextView activePlaybackDuration;
    private TextView activePlayPause;
    private final Runnable playbackTicker = new Runnable() {
        @Override public void run() {
            if (activePlayer == null) return;
            long duration = Math.max(0, activePlayer.getDuration());
            long position = Math.max(0, activePlayer.getCurrentPosition());
            if (activePlaybackPosition != null) activePlaybackPosition.setText(formatPlaybackTime(position));
            if (activePlaybackDuration != null) activePlaybackDuration.setText(formatPlaybackTime(duration));
            if (activeSeekBar != null && duration > 0 && !activeSeekBar.isPressed()) activeSeekBar.setProgress((int) Math.min(1000, position * 1000 / duration));
            if (activePlayPause != null) activePlayPause.setText(activePlayer.isPlaying() ? "Ⅱ" : "▶");
            main.postDelayed(this, 400);
        }
    };
    private GalleryAdapter activeGalleryAdapter;
    private AlertDialog galleryDialog;
    private AlertDialog viewerDialog;
    private boolean cameraSuspendedForGallery;
    private boolean destroying;
    private final java.util.concurrent.atomic.AtomicBoolean galleryRefreshInFlight = new java.util.concurrent.atomic.AtomicBoolean();
    private final ExecutorService thumbnailIo = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> thumbnailCache = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getAllocationByteCount(); }
    };
    private final Runnable timerTick = new Runnable() {
        @Override public void run() {
            if (!recording || elapsedTime == null) return;
            long seconds = Math.max(0, (System.currentTimeMillis() - recordingStartedAt) / 1000);
            elapsedTime.setText(String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60));
            main.postDelayed(this, 1000);
        }
    };
    private ActivityResultLauncher<String[]> permissionRequest;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        deletedCaptureIds.addAll(getPreferences(MODE_PRIVATE).getStringSet("cloudcam_deleted_captures", java.util.Collections.emptySet()));
        loadLocalCaptureManifest();
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        token = getPreferences(MODE_PRIVATE).getString("cloudcam_token", "");
        permissionRequest = registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), results -> {
            if (hasCameraPermission()) showCamera();
            else showLogin("Libere o acesso à câmera para continuar.");
        });
        if (!token.isEmpty() && hasCameraPermission()) showCamera();
        else if (!token.isEmpty()) permissionRequest.launch(new String[]{Manifest.permission.CAMERA});
        else showLogin("");
    }

    private int dp(float value) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()); }
    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size); view.setTextColor(color); view.setGravity(Gravity.CENTER); return view;
    }
    private void iconButton(Button button, int drawableId, int textSize) {
        button.setCompoundDrawablesWithIntrinsicBounds(null, getDrawable(drawableId), null, null);
        button.setCompoundDrawablePadding(dp(1));
        button.setTextSize(textSize);
        button.setGravity(Gravity.CENTER);
    }
    private ImageButton imageButton(int drawableId, String description) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(drawableId);
        button.setBackgroundColor(Color.TRANSPARENT);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setContentDescription(description);
        button.setPadding(dp(10), dp(10), dp(10), dp(10));
        return button;
    }
    private ImageButton captureButton(int color, int drawableId, String description) {
        ImageButton button = imageButton(drawableId, description);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(color);
        button.setBackground(circle);
        button.setPadding(dp(16), dp(16), dp(16), dp(16));
        return button;
    }
    private Button button(String value) {
        Button button = new Button(this); button.setText(value); button.setAllCaps(false); button.setTextColor(Color.WHITE); button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff222633)); return button;
    }
    private boolean hasCameraPermission() { return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED; }

    private void showLogin(String message) {
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setGravity(Gravity.CENTER); root.setPadding(dp(28), dp(28), dp(28), dp(28)); root.setBackgroundColor(0xff10131b);
        TextView brand = text("CloudCam", 36, Color.WHITE); brand.setTypeface(null, Typeface.BOLD); root.addView(brand, new LinearLayout.LayoutParams(-1, dp(56)));
        TextView subtitle = text("Suas fotos e vídeos, seguros na nuvem", 15, 0xffc2c8d5); root.addView(subtitle, new LinearLayout.LayoutParams(-1, dp(48)));
        EditText name = new EditText(this); name.setSingleLine(true); name.setHint("Seu nome"); name.setTextColor(Color.WHITE); name.setHintTextColor(0xff9aa3b3); name.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff9099aa)); name.setVisibility(View.GONE); root.addView(name, new LinearLayout.LayoutParams(-1, dp(56)));
        EditText username = new EditText(this); username.setSingleLine(true); username.setHint("Usuário do site"); username.setTextColor(Color.WHITE); username.setHintTextColor(0xff9aa3b3); username.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff9099aa)); root.addView(username, new LinearLayout.LayoutParams(-1, dp(56)));
        EditText password = new EditText(this); password.setSingleLine(true); password.setHint("Senha"); password.setInputType(129); password.setTextColor(Color.WHITE); password.setHintTextColor(0xff9aa3b3); password.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff9099aa)); root.addView(password, new LinearLayout.LayoutParams(-1, dp(56)));
        TextView feedback = text(message, 13, 0xffffd275); LinearLayout.LayoutParams feedbackParams = new LinearLayout.LayoutParams(-1, dp(52)); feedbackParams.topMargin = dp(8); root.addView(feedback, feedbackParams);
        Button login = button("Entrar e abrir câmera"); login.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff2878f0)); LinearLayout.LayoutParams loginParams = new LinearLayout.LayoutParams(-1, dp(54)); loginParams.topMargin = dp(12); root.addView(login, loginParams);
        Button register = button("Criar conta nova"); register.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff303747)); root.addView(register, new LinearLayout.LayoutParams(-1, dp(50)));
        register.setOnClickListener(v -> {
            registering = !registering;
            name.setVisibility(registering ? View.VISIBLE : View.GONE);
            subtitle.setText(registering ? "Crie sua conta Turma do Printy" : "Suas fotos e vídeos, seguros na nuvem");
            login.setText(registering ? "Criar conta e abrir câmera" : "Entrar e abrir câmera");
            register.setText(registering ? "Já tenho uma conta" : "Criar conta nova");
            feedback.setText("");
        });
        login.setOnClickListener(v -> {
            login.setEnabled(false); feedback.setText("Conectando à sua conta…");
            io.execute(() -> {
                try {
                    JSONObject body = new JSONObject(); body.put("username", username.getText().toString().trim()); body.put("password", password.getText().toString());
                    String authPath = "/api/auth/login";
                    if (registering) {
                        body.put("name", name.getText().toString().trim());
                        body.put("app", "cloudcam");
                        authPath = "/api/auth/register";
                    }
                    JSONObject result = jsonRequest(authPath, "POST", body, null);
                    token = result.getString("token"); getPreferences(MODE_PRIVATE).edit().putString("cloudcam_token", token).apply();
                    main.post(() -> { if (hasCameraPermission()) showCamera(); else permissionRequest.launch(new String[]{Manifest.permission.CAMERA}); });
                } catch (Exception ex) { main.post(() -> { login.setEnabled(true); feedback.setText(ex.getMessage()); }); }
            });
        });
        setContentView(root);
    }

    private void showCamera() {
        FrameLayout root = new FrameLayout(this); root.setBackgroundColor(Color.BLACK);
        previewView = new PreviewView(this); previewView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE); previewView.setScaleType(PreviewView.ScaleType.FILL_CENTER); root.addView(previewView, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout top = new FrameLayout(this); top.setPadding(dp(10), dp(12), dp(10), dp(12));
        elapsedTime = text("00:00", 20, Color.WHITE); elapsedTime.setTypeface(null, Typeface.BOLD);
        elapsedTime.setGravity(Gravity.CENTER);
        top.addView(elapsedTime, new FrameLayout.LayoutParams(-1, dp(48), Gravity.CENTER));
        ImageButton cloud = imageButton(R.drawable.ic_cloud_white, "Abrir nuvem");
        FrameLayout.LayoutParams cloudParams = new FrameLayout.LayoutParams(dp(46), dp(46), Gravity.START | Gravity.CENTER_VERTICAL);
        cloudParams.leftMargin = dp(4);
        top.addView(cloud, cloudParams);
        ImageButton flash = imageButton(R.drawable.ic_flash_white, "Alternar flash");
        FrameLayout.LayoutParams flashParams = new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.END | Gravity.CENTER_VERTICAL);
        top.addView(flash, flashParams);
        FrameLayout.LayoutParams topParams = new FrameLayout.LayoutParams(-1, dp(72), Gravity.TOP); root.addView(top, topParams);
        LinearLayout bottom = new LinearLayout(this); bottom.setOrientation(LinearLayout.VERTICAL); bottom.setGravity(Gravity.CENTER); bottom.setPadding(dp(12), dp(10), dp(12), dp(20)); bottom.setBackgroundColor(Color.TRANSPARENT);
        FrameLayout controls = new FrameLayout(this);
        ImageButton mode = imageButton(videoMode ? R.drawable.ic_camera_white : R.drawable.ic_video_white, videoMode ? "Mudar para foto" : "Mudar para vídeo");
        controls.addView(mode, new FrameLayout.LayoutParams(dp(46), dp(46), Gravity.START | Gravity.CENTER_VERTICAL));
        recordButton = captureButton(videoMode ? 0xffe53935 : 0xff1976f3, videoMode ? R.drawable.ic_video_white : R.drawable.ic_camera_white, videoMode ? "Gravar vídeo" : "Capturar foto");
        controls.addView(recordButton, new FrameLayout.LayoutParams(dp(78), dp(78), Gravity.CENTER));
        ImageButton flip = imageButton(R.drawable.ic_switch_camera_white, "Trocar câmera frontal e traseira");
        FrameLayout.LayoutParams flipParams = new FrameLayout.LayoutParams(dp(46), dp(46), Gravity.END | Gravity.CENTER_VERTICAL);
        flipParams.rightMargin = dp(8);
        controls.addView(flip, flipParams);
        bottom.addView(controls, new LinearLayout.LayoutParams(-1, dp(88)));
        FrameLayout.LayoutParams bottomParams = new FrameLayout.LayoutParams(-1, dp(118), Gravity.BOTTOM); root.addView(bottom, bottomParams);
        recordButton.setOnClickListener(v -> { if (videoMode) toggleVideo(); else if (!recording) takePhoto(); });
        mode.setOnClickListener(v -> {
            if (recording) return;
            videoMode = !videoMode;
            mode.setImageResource(videoMode ? R.drawable.ic_camera_white : R.drawable.ic_video_white);
            mode.setContentDescription(videoMode ? "Mudar para foto" : "Mudar para vídeo");
            recordButton.setImageResource(videoMode ? R.drawable.ic_video_white : R.drawable.ic_camera_white);
            recordButton.setBackgroundTintList(null);
            GradientDrawable circle = new GradientDrawable(); circle.setShape(GradientDrawable.OVAL); circle.setColor(videoMode ? 0xffe53935 : 0xff1976f3);
            recordButton.setBackground(circle);
            recordButton.setContentDescription(videoMode ? "Gravar vídeo" : "Capturar foto");
        });
        flip.setOnClickListener(v -> { if (!recording) { frontCamera = !frontCamera; bindCamera(); } });
        flash.setOnClickListener(v -> { if (camera != null && camera.getCameraInfo().hasFlashUnit()) { Integer torchState = camera.getCameraInfo().getTorchState().getValue(); camera.getCameraControl().enableTorch(!Integer.valueOf(1).equals(torchState)); } });
        cloud.setOnClickListener(v -> openCloudGallery());
        setContentView(root); bindCamera(); retryPendingUploads(); refreshCloudGallery();
    }

    private void bindCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                if (isFinishing() || isDestroyed() || cameraSuspendedForGallery) return;
                provider = future.get(); provider.unbindAll();
                Preview preview = new Preview.Builder().build(); preview.setSurfaceProvider(previewView.getSurfaceProvider());
                imageCapture = new ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).setJpegQuality((byte) 90).build();
                CameraSelector selector = frontCamera ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA;
                CameraInfo cameraInfo = selector.filter(provider.getAvailableCameraInfos()).get(0);
                java.util.List<Quality> supportedQualities = Recorder.getVideoCapabilities(cameraInfo).getSupportedQualities(DynamicRange.SDR);
                Exception bindingFailure = null;
                // Explicit profiles also prevent fallback to an unexpectedly large 4K recording.
                for (Quality quality : new Quality[]{Quality.FHD, Quality.HD, Quality.SD}) {
                    if (!supportedQualities.contains(quality)) continue;
                    try {
                        int bitrate = quality == Quality.FHD ? VIDEO_FHD_BITRATE : quality == Quality.HD ? VIDEO_HD_BITRATE : VIDEO_SD_BITRATE;
                        Recorder recorder = new Recorder.Builder()
                            .setQualitySelector(QualitySelector.from(quality))
                            .setAspectRatio(AspectRatio.RATIO_16_9)
                            .setTargetVideoEncodingBitRate(bitrate)
                            .build();
                        VideoCapture<Recorder> candidate = new VideoCapture.Builder<>(recorder)
                            .setDynamicRange(DynamicRange.SDR)
                            .setTargetFrameRate(new Range<>(VIDEO_FRAME_RATE, VIDEO_FRAME_RATE))
                            .build();
                        camera = provider.bindToLifecycle(this, selector, preview, imageCapture, candidate);
                        videoCapture = candidate;
                        return;
                    } catch (Exception unsupportedCombination) {
                        bindingFailure = unsupportedCombination;
                        provider.unbindAll();
                    }
                }
                videoCapture = null;
                throw bindingFailure != null ? bindingFailure : new IllegalStateException("Esta câmera não suporta os perfis de gravação.");
            } catch (Exception e) { Toast.makeText(this, "Não consegui abrir esta câmera.", Toast.LENGTH_SHORT).show(); }
        }, ContextCompat.getMainExecutor(this));
    }

    private void takePhoto() {
        if (imageCapture == null) return;
        File file = newPendingCaptureFile(".jpg");
        imageCapture.takePicture(new ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(this), new ImageCapture.OnImageSavedCallback() {
            @Override public void onImageSaved(ImageCapture.OutputFileResults result) { upload(file, "image/jpeg"); }
            @Override public void onError(ImageCaptureException error) { Toast.makeText(MainActivity.this, "Falha ao capturar a foto.", Toast.LENGTH_SHORT).show(); }
        });
    }

    private void toggleVideo() {
        if (videoCapture == null) return;
        if (recording) { if (activeRecording != null) activeRecording.stop(); return; }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionRequest.launch(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}); return;
        }
        File file = newPendingCaptureFile(".mp4");
        FileOutputOptions output = new FileOutputOptions.Builder(file).build();
        PendingRecording pending = videoCapture.getOutput().prepareRecording(this, output).withAudioEnabled();
        activeRecording = pending.start(ContextCompat.getMainExecutor(this), event -> {
            if (event instanceof VideoRecordEvent.Start) {
                recording = true;
                recordingStartedAt = System.currentTimeMillis();
                recordButton.setImageResource(R.drawable.ic_stop_white);
                recordButton.setContentDescription("Parar gravação");
                elapsedTime.setText("00:00");
                main.post(timerTick);
                main.postDelayed(stopAtVideoLimit, MAX_VIDEO_DURATION_MS - 1000);
            }
            else if (event instanceof VideoRecordEvent.Finalize) {
                main.removeCallbacks(stopAtVideoLimit);
                main.removeCallbacks(timerTick);
                recording = false; activeRecording = null;
                elapsedTime.setText("00:00");
                recordButton.setImageResource(videoMode ? R.drawable.ic_video_white : R.drawable.ic_camera_white);
                recordButton.setContentDescription(videoMode ? "Gravar vídeo" : "Capturar foto");
                VideoRecordEvent.Finalize finalized = (VideoRecordEvent.Finalize) event;
                if (finalized.hasError()) { file.delete(); Toast.makeText(this, "Não foi possível concluir o vídeo.", Toast.LENGTH_SHORT).show(); }
                else upload(file, "video/mp4", Math.max(0, System.currentTimeMillis() - recordingStartedAt));
            }
        });
    }

    private File newPendingCaptureFile(String extension) {
        File directory = new File(getFilesDir(), "cloudcam-pending");
        if (!directory.exists()) directory.mkdirs();
        return new File(directory, "cloudcam-" + System.currentTimeMillis() + extension);
    }

    private File findPendingMediaFile(String captureId) {
        File[] files = new File(getFilesDir(), "cloudcam-pending").listFiles();
        if (files != null) for (File file : files) if (file.isFile() && stableCaptureId(file).equals(captureId)) return file;
        files = getCacheDir().listFiles();
        if (files != null) for (File file : files) if (file.isFile() && stableCaptureId(file).equals(captureId)) return file;
        return null;
    }

    private File localMediaFile(JSONObject item) {
        String path = item.optString("localPath", "");
        File file = path.isEmpty() ? null : new File(path);
        if (file != null && file.isFile()) return file;
        return findPendingMediaFile(item.optString("id", ""));
    }

    private void upload(File file, String type) {
        upload(file, type, 0);
    }

    private void upload(File file, String type, long durationMs) {
        io.execute(() -> {
            String captureId = stableCaptureId(file);
            try {
                if (type.startsWith("video/") && durationMs > MAX_VIDEO_DURATION_MS) throw new Exception("Cada vídeo pode ter no máximo 15 minutos.");
                JSONObject item = localCaptureItems.get(captureId);
                if (item == null || !thumbnailFile(captureId).isFile()) createLocalThumbnail(file, type, captureId);
                JSONObject pending = item == null ? new JSONObject() : new JSONObject(item.toString());
                pending.put("id", captureId);
                pending.put("kind", type.startsWith("video/") ? "video" : "photo");
                pending.put("title", type.startsWith("video/") ? "Vídeo" : "Foto");
                pending.put("mimeType", type);
                pending.put("uploading", true);
                pending.put("uploadPercent", 0);
                if (pending.optString("createdAt").isEmpty()) pending.put("createdAt", java.time.Instant.now().toString());
                pending.put("sizeBytes", file.length());
                pending.put("localPath", file.getAbsolutePath());
                localCaptureItems.put(captureId, pending);
                pendingCaptures.put(captureId, pending);
                saveLocalCaptureManifest();
                main.post(() -> addOrReplaceCaptureInOpenGallery(pending));
                JSONObject completed = uploadCaptureStream(file, type, durationMs, captureId);
                if (completed == null) throw new Exception("O servidor nao confirmou a captura.");
                JSONObject withPreview = uploadCapturePreview(captureId);
                if (withPreview != null) completed = withPreview;
                completed.put("uploading", false);
                completed.put("uploadPercent", 100);
                completed.put("localThumbnail", true);
                completed.put("localPath", "");
                localCaptureItems.put(captureId, completed);
                saveLocalCaptureManifest();
                deleteConfirmedLocalMedia(file);
                pendingCaptures.remove(captureId);
                final JSONObject finalCapture = completed;
                main.post(() -> addOrReplaceCaptureInOpenGallery(finalCapture));
            } catch (Exception ignored) {
                JSONObject failed = localCaptureItems.get(captureId);
                if (failed != null) {
                    try { failed.put("uploading", false); failed.put("localPath", file.getAbsolutePath()); localCaptureItems.put(captureId, failed); saveLocalCaptureManifest(); } catch (Exception ignoredJson) {}
                }
                pendingCaptures.remove(captureId);
                main.post(() -> { if (failed != null) addOrReplaceCaptureInOpenGallery(failed); });
            }
        });
    }

    private String stableCaptureId(File file) {
        byte[] name = (getPackageName() + ":" + file.getName()).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return java.util.UUID.nameUUIDFromBytes(name).toString();
    }

    private synchronized void deleteConfirmedLocalMedia(File file) {
        if (file.getAbsolutePath().equals(playingLocalPath)) deferredMediaDeletes.add(file.getAbsolutePath());
        else file.delete();
    }

    private synchronized File pinAvailablePlaybackFile(JSONObject item) {
        File file = localMediaFile(item);
        playingLocalPath = file == null ? "" : file.getAbsolutePath();
        return file;
    }

    private synchronized void releasePlaybackFile() {
        playingLocalPath = "";
        for (String path : deferredMediaDeletes) new File(path).delete();
        deferredMediaDeletes.clear();
    }

    private void updateUploadProgress(String captureId, int percent) {
        JSONObject item = localCaptureItems.get(captureId);
        if (item == null) return;
        int bounded = Math.max(0, Math.min(100, percent));
        try {
            item.put("uploadPercent", bounded);
            item.put("uploading", true);
            localCaptureItems.put(captureId, item);
            pendingCaptures.put(captureId, item);
        } catch (Exception ignored) {}
        main.post(() -> {
            TextView progress = uploadProgressViews.get(captureId);
            if (progress != null) progress.setText(bounded + "%");
        });
        if (bounded == 0 || bounded == 100 || bounded % 5 == 0) saveLocalCaptureManifest();
    }

    private synchronized void saveLocalCaptureManifest() {
        org.json.JSONArray saved = new org.json.JSONArray();
        for (JSONObject item : localCaptureItems.values()) saved.put(item);
        File manifest = new File(getFilesDir(), "cloudcam-captures.json");
        File temporary = new File(getFilesDir(), "cloudcam-captures.json.tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(saved.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            output.flush();
            try {
                Files.move(temporary.toPath(), manifest.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicMoveUnavailable) {
                Files.move(temporary.toPath(), manifest.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception ignored) { temporary.delete(); }
    }

    private void loadLocalCaptureManifest() {
        File manifest = new File(getFilesDir(), "cloudcam-captures.json");
        if (!manifest.isFile()) return;
        try {
            byte[] bytes = Files.readAllBytes(manifest.toPath());
            org.json.JSONArray saved = new org.json.JSONArray(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
            for (int i = 0; i < saved.length(); i++) {
                JSONObject item = saved.optJSONObject(i);
                if (item != null && !item.optString("id").isEmpty() && !deletedCaptureIds.contains(item.optString("id"))) {
                    localCaptureItems.put(item.optString("id"), item);
                    if (item.optBoolean("uploading")) pendingCaptures.put(item.optString("id"), item);
                }
            }
        } catch (Exception ignored) {}
    }

    private void addOrReplaceCaptureInOpenGallery(JSONObject capture) {
        if (activeGalleryAdapter == null || deletedCaptureIds.contains(capture.optString("id"))) return;
        org.json.JSONArray items = activeGalleryAdapter.items;
        for (int i = 0; i < items.length(); i++) {
            JSONObject existing = items.optJSONObject(i);
            if (existing != null && capture.optString("id").equals(existing.optString("id"))) {
                try { items.put(i, capture); } catch (Exception ignored) {}
                activeGalleryAdapter.notifyDataSetChanged();
                return;
            }
        }
        items.put(capture);
        activeGalleryAdapter.notifyDataSetChanged();
    }

    private JSONObject uploadCaptureStream(File file, String mimeType, long durationMs, String captureId) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(API + "/api/200/life-captures/upload").openConnection();
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setConnectTimeout(30000);
        connection.setReadTimeout(20 * 60 * 1000);
        connection.setFixedLengthStreamingMode(file.length());
        connection.setRequestProperty("Authorization", "Bearer " + token);
        connection.setRequestProperty("Content-Type", mimeType);
        connection.setRequestProperty("X-Project200-Stream-Encrypted", "2");
        connection.setRequestProperty("X-Capture-Mime-Type", mimeType);
        connection.setRequestProperty("X-Capture-Kind", mimeType.startsWith("video/") ? "video" : "photo");
        connection.setRequestProperty("X-Capture-Id", captureId);
        connection.setRequestProperty("X-Capture-Title", mimeType.startsWith("video/") ? "Vídeo" : "Foto");
        connection.setRequestProperty("X-Capture-Created-At", java.time.Instant.now().toString());
        connection.setRequestProperty("X-Capture-Duration-Ms", String.valueOf(durationMs));
        try (InputStream input = Files.newInputStream(file.toPath()); OutputStream output = connection.getOutputStream()) {
            byte[] buffer = new byte[128 * 1024];
            long sent = 0;
            int lastPercent = -1;
            long lastUpdateAt = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
                sent += count;
                int percent = (int) Math.min(100, sent * 100 / Math.max(1, file.length()));
                long now = System.currentTimeMillis();
                if (percent != lastPercent && (percent == 100 || now - lastUpdateAt >= 250)) {
                    updateUploadProgress(captureId, percent);
                    lastPercent = percent;
                    lastUpdateAt = now;
                }
            }
            output.flush();
        }
        int code = connection.getResponseCode();
        java.io.InputStream stream = code < 400 ? connection.getInputStream() : connection.getErrorStream();
        StringBuilder response = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) response.append(line);
        }
        connection.disconnect();
        JSONObject result;
        try { result = new JSONObject(response.toString()); }
        catch (Exception invalidJson) { throw new Exception("Resposta inesperada do servidor (HTTP " + code + "). Atualize o serviço do Turma do Printy e tente novamente."); }
        if (code < 200 || code >= 300) {
            String message = result.optString("error", "Não foi possível criptografar a captura.");
            if (message.toLowerCase(java.util.Locale.ROOT).contains("json invalido")) {
                if (file.length() <= 8L * 1024 * 1024) {
                    return uploadCaptureLegacyJson(file, mimeType, durationMs, captureId);
                }
                throw new Exception("O servidor ainda está na versão antiga para vídeos longos. A atualização do serviço do Turma do Printy é necessária para enviar vídeos de até 15 minutos.");
            }
            throw new Exception(message);
        }
        return result.optJSONObject("capture");
    }

    private JSONObject uploadCaptureLegacyJson(File file, String mimeType, long durationMs, String captureId) throws Exception {
        byte[] bytes = Files.readAllBytes(file.toPath());
        JSONObject body = new JSONObject();
        body.put("captureId", captureId);
        body.put("kind", mimeType.startsWith("video/") ? "video" : "photo");
        body.put("title", mimeType.startsWith("video/") ? "Vídeo" : "Foto");
        body.put("createdAt", java.time.Instant.now().toString());
        body.put("mimeType", mimeType);
        body.put("durationMs", durationMs);
        body.put("fileBase64", Base64.encodeToString(bytes, Base64.NO_WRAP));
        File thumbnail = thumbnailFile(captureId);
        body.put("previewBase64", thumbnail.isFile() ? Base64.encodeToString(Files.readAllBytes(thumbnail.toPath()), Base64.NO_WRAP) : "");
        return jsonRequest("/api/200/life-captures/upload", "POST", body, token).optJSONObject("capture");
    }

    private JSONObject uploadCapturePreview(String captureId) {
        File preview = thumbnailFile(captureId);
        if (!preview.isFile()) return null;
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(API + "/api/200/life-captures/" + captureId + "/preview").openConnection();
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(30000);
            connection.setFixedLengthStreamingMode(preview.length());
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Content-Type", "image/webp");
            try (OutputStream output = connection.getOutputStream()) { Files.copy(preview.toPath(), output); }
            int code = connection.getResponseCode();
            java.io.InputStream stream = code < 400 ? connection.getInputStream() : connection.getErrorStream();
            StringBuilder response = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8))) {
                String line; while ((line = reader.readLine()) != null) response.append(line);
            }
            if (code < 200 || code >= 300) return null;
            return new JSONObject(response.toString()).optJSONObject("capture");
        } catch (Exception ignored) { return null; }
        finally { if (connection != null) connection.disconnect(); }
    }

    private File thumbnailFile(String captureId) {
        File directory = new File(getFilesDir(), "cloudcam-thumbs");
        if (!directory.exists()) directory.mkdirs();
        String safeId = String.valueOf(captureId).replaceAll("[^A-Za-z0-9_-]", "_");
        return new File(directory, safeId + ".webp");
    }

    private void createLocalThumbnail(File mediaFile, String mimeType, String captureId) {
        Bitmap bitmap = null;
        if (mimeType.startsWith("video/")) {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(mediaFile.getAbsolutePath());
                String duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                long durationUs = duration == null ? 0 : Math.max(0, Long.parseLong(duration)) * 1000;
                for (long candidateUs : new long[]{500_000, 1_000_000, 2_000_000, 0}) {
                    long timeUs = Math.min(candidateUs, Math.max(0, durationUs - 1000));
                    Bitmap candidate = android.os.Build.VERSION.SDK_INT >= 27
                        ? retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, 360, 360)
                        : retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST);
                    if (candidate == null) continue;
                    if (bitmap != null) bitmap.recycle();
                    bitmap = candidate;
                    if (!isNearlyBlackThumbnail(bitmap)) break;
                }
            } catch (Exception ignored) {
            } finally {
                try { retriever.release(); } catch (Exception ignored) {}
            }
        } else {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(mediaFile.getAbsolutePath(), bounds);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 360);
            options.inPreferredConfig = Bitmap.Config.RGB_565;
            bitmap = BitmapFactory.decodeFile(mediaFile.getAbsolutePath(), options);
        }
        if (bitmap == null) return;
        writeLocalThumbnail(bitmap, captureId);
    }

    private boolean isNearlyBlackThumbnail(Bitmap bitmap) {
        long luminance = 0;
        int samples = 0;
        for (int y = 0; y < bitmap.getHeight(); y += Math.max(1, bitmap.getHeight() / 12)) {
            for (int x = 0; x < bitmap.getWidth(); x += Math.max(1, bitmap.getWidth() / 12)) {
                int pixel = bitmap.getPixel(x, y);
                luminance += (Color.red(pixel) * 3 + Color.green(pixel) * 6 + Color.blue(pixel)) / 10;
                samples++;
            }
        }
        return samples == 0 || luminance / samples < 8;
    }

    private int sampleSize(int width, int height, int target) {
        int sample = 1;
        int longest = Math.max(width, height);
        while (longest / (sample * 2) >= target) sample *= 2;
        return sample;
    }

    private void writeLocalThumbnail(Bitmap source, String captureId) {
        if (source == null) return;
        if (deletedCaptureIds.contains(captureId)) { source.recycle(); return; }
        Bitmap scaled = source;
        try {
            int longest = Math.max(source.getWidth(), source.getHeight());
            if (longest > 360) {
                float scale = 360f / longest;
                scaled = Bitmap.createScaledBitmap(source, Math.max(1, Math.round(source.getWidth() * scale)), Math.max(1, Math.round(source.getHeight() * scale)), true);
            }
            try (FileOutputStream output = new FileOutputStream(thumbnailFile(captureId))) {
                scaled.compress(Bitmap.CompressFormat.WEBP, 72, output);
            }
            thumbnailCache.remove(captureId);
        } catch (Exception ignored) {
        } finally {
            if (scaled != source) scaled.recycle();
            source.recycle();
        }
    }

    private void cacheRemoteThumbnail(byte[] bytes, String captureId) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 360);
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (bitmap != null) writeLocalThumbnail(bitmap, captureId);
    }

    private void retryPendingUploads() {
        java.util.ArrayList<File> pendingFiles = new java.util.ArrayList<>();
        File privateDirectory = new File(getFilesDir(), "cloudcam-pending");
        File[] privateFiles = privateDirectory.listFiles((directory, name) -> name.startsWith("cloudcam-") && (name.endsWith(".jpg") || name.endsWith(".mp4")));
        File[] legacyFiles = getCacheDir().listFiles((directory, name) -> name.startsWith("cloudcam-") && (name.endsWith(".jpg") || name.endsWith(".mp4")));
        if (privateFiles != null) java.util.Collections.addAll(pendingFiles, privateFiles);
        if (legacyFiles != null) java.util.Collections.addAll(pendingFiles, legacyFiles);
        if (pendingFiles.isEmpty()) return;
        io.execute(() -> {
            java.util.HashMap<String, JSONObject> remote = new java.util.HashMap<>();
            try {
                JSONObject response = jsonRequest("/api/200/life-captures?limit=500", "GET", null, token);
                org.json.JSONArray captures = response.optJSONArray("captures");
                if (captures != null) for (int i = 0; i < captures.length(); i++) {
                    JSONObject item = captures.optJSONObject(i);
                    if (item != null) remote.put(item.optString("id"), item);
                }
            } catch (Exception ignored) {}
            for (File file : pendingFiles) {
                String id = stableCaptureId(file);
                JSONObject saved = remote.get(id);
                if (saved != null) {
                    try {
                        JSONObject withPreview = uploadCapturePreview(id);
                        if (withPreview != null) saved = withPreview;
                        saved.put("uploading", false);
                        saved.put("uploadPercent", 100);
                        saved.put("localPath", "");
                        localCaptureItems.put(id, saved);
                        saveLocalCaptureManifest();
                        pendingCaptures.remove(id);
                        deleteConfirmedLocalMedia(file);
                    } catch (Exception ignored) {}
                } else {
                    upload(file, file.getName().endsWith(".mp4") ? "video/mp4" : "image/jpeg");
                }
            }
        });
    }

    private JSONObject jsonRequest(String path, String method, JSONObject body, String bearer) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(API + path).openConnection(); connection.setRequestMethod(method); connection.setConnectTimeout(20000); connection.setReadTimeout(path.equals("/api/200/life-captures/upload") ? 10 * 60 * 1000 : 30000); connection.setRequestProperty("Accept", "application/json");
        if (bearer != null) connection.setRequestProperty("Authorization", "Bearer " + bearer);
        if (body != null) { connection.setDoOutput(true); connection.setRequestProperty("Content-Type", "application/json"); try (OutputStream output = connection.getOutputStream()) { output.write(body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)); } }
        int code = connection.getResponseCode(); java.io.InputStream stream = code < 400 ? connection.getInputStream() : connection.getErrorStream(); StringBuilder response = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8))) { String line; while ((line = reader.readLine()) != null) response.append(line); }
        connection.disconnect();
        JSONObject result;
        try { result = new JSONObject(response.toString()); }
        catch (Exception invalidJson) { throw new Exception("O servidor respondeu sem JSON válido (HTTP " + code + "). Tente novamente quando a conexão estabilizar."); }
        if (code < 200 || code >= 300) throw new Exception(result.optString("error", "Não foi possível conectar à conta."));
        return result;
    }

    private org.json.JSONArray gallerySnapshot() {
        java.util.ArrayList<JSONObject> captures = new java.util.ArrayList<>();
        for (JSONObject item : localCaptureItems.values()) {
            if (deletedCaptureIds.contains(item.optString("id"))) continue;
            String kind = item.optString("kind", "");
            if (!kind.equals("photo") && !kind.equals("video")) continue;
            String id = item.optString("id", "");
            if (thumbnailFile(id).isFile() || !item.optString("localPath").isEmpty()
                || !item.optString("previewUrl", item.optString("previewRemoteUrl", "")).isEmpty()) captures.add(item);
        }
        captures.sort((left, right) -> {
            int byDate = right.optString("createdAt").compareTo(left.optString("createdAt"));
            return byDate != 0 ? byDate : left.optString("id").compareTo(right.optString("id"));
        });
        org.json.JSONArray items = new org.json.JSONArray();
        for (JSONObject item : captures) items.put(item);
        return items;
    }

    private void openCloudGallery() {
        if (destroying || isFinishing() || isDestroyed()) return;
        if (galleryDialog != null && galleryDialog.isShowing()) return;
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xff090b10);
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setPadding(dp(18), dp(10), dp(12), dp(10));
        TextView title = text("Nuvem", 22, Color.WHITE);
        title.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        heading.addView(title, new LinearLayout.LayoutParams(0, dp(52), 1));
        ImageButton close = imageButton(R.drawable.ic_close_white, "Fechar nuvem");
        heading.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
        page.addView(heading, new LinearLayout.LayoutParams(-1, dp(64)));
        GridView grid = new GridView(this);
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(dp(6));
        grid.setVerticalSpacing(dp(6));
        grid.setPadding(dp(8), dp(8), dp(8), dp(20));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        GalleryAdapter adapter = new GalleryAdapter(gallerySnapshot());
        activeGalleryAdapter = adapter;
        grid.setAdapter(adapter);
        page.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        AlertDialog dialog = new AlertDialog.Builder(this).setView(page).create();
        galleryDialog = dialog;
        close.setOnClickListener(v -> dialog.dismiss());
        dialog.setOnDismissListener(ignored -> {
            if (galleryDialog == dialog) galleryDialog = null;
            if (activeGalleryAdapter == adapter) activeGalleryAdapter = null;
            uploadProgressViews.clear();
            resumeCameraAfterGallery();
        });
        grid.setOnItemClickListener((parent, view, position, id) -> {
            // Keep the grid behind the viewer; dismissing it first flashes the camera.
            if (viewerDialog == null || !viewerDialog.isShowing()) openGalleryViewer(adapter.items, position);
        });
        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(-1, -1);
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.black);
            dialog.getWindow().setWindowAnimations(0);
            dialog.getWindow().getDecorView().requestLayout();
        }
        if (!recording) {
            cameraSuspendedForGallery = true;
            if (provider != null) provider.unbindAll();
        }
        refreshCloudGallery();
    }

    private void resumeCameraAfterGallery() {
        if (destroying || isFinishing() || isDestroyed()) return;
        if (galleryDialog != null || viewerDialog != null || !cameraSuspendedForGallery) return;
        cameraSuspendedForGallery = false;
        bindCamera();
    }

    private void refreshCloudGallery() {
        if (isFinishing() || isDestroyed() || !galleryRefreshInFlight.compareAndSet(false, true)) return;
        io.execute(() -> {
            try {
                JSONObject result = jsonRequest("/api/200/life-captures?limit=500", "GET", null, token);
                org.json.JSONArray captures = result.optJSONArray("captures");
                if (captures == null) return;
                for (int i = 0; i < captures.length(); i++) {
                    JSONObject remote = captures.optJSONObject(i);
                    if (remote == null || remote.optString("id").isEmpty()) continue;
                    String id = remote.optString("id");
                    if (deletedCaptureIds.contains(id)) continue;
                    String route = remote.optString("mediaUrl", remote.optString("remoteUrl", ""));
                    if (route.isEmpty()) continue;
                    JSONObject local = localCaptureItems.get(id);
                    if (local != null && remote.optString("previewUrl").isEmpty()) {
                        remote.put("previewUrl", local.optString("previewUrl", local.optString("previewRemoteUrl", "")));
                    }
                    remote.put("uploading", false);
                    remote.put("uploadPercent", 100);
                    remote.put("localPath", "");
                    localCaptureItems.put(id, remote);
                    pendingCaptures.remove(id);
                    File localFile = local == null ? null : localMediaFile(local);
                    if (localFile != null) deleteConfirmedLocalMedia(localFile);
                }
                saveLocalCaptureManifest();
                main.post(() -> {
                    if (activeGalleryAdapter != null) {
                        uploadProgressViews.clear();
                        activeGalleryAdapter.items = gallerySnapshot();
                        activeGalleryAdapter.notifyDataSetChanged();
                    }
                });
            } catch (Exception ignored) {
                // Cached captures stay visible and playable when the API is slow or offline.
            } finally {
                galleryRefreshInFlight.set(false);
            }
        });
    }

    private class GalleryAdapter extends BaseAdapter {
        private org.json.JSONArray items;
        GalleryAdapter(org.json.JSONArray items) { this.items = items; }
        @Override public int getCount() { return items.length(); }
        @Override public Object getItem(int position) { return items.optJSONObject(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            JSONObject item = items.optJSONObject(position);
            if (item == null) return new View(MainActivity.this);
            String captureId = item.optString("id", "");
            boolean video = item.optString("kind", "photo").equals("video");
            FrameLayout tile = new FrameLayout(MainActivity.this);
            tile.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, dp(124)));
            tile.setBackgroundColor(0xff202530);
            ImageView image = new ImageView(MainActivity.this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackgroundColor(0xff202530);
            Bitmap cachedBitmap = thumbnailCache.get(captureId);
            if (cachedBitmap != null) image.setImageBitmap(cachedBitmap);
            else queueThumbnailDownload(item, this);
            tile.addView(image, new FrameLayout.LayoutParams(-1, -1));
            if (video && (pendingCaptures.containsKey(captureId) || item.optBoolean("uploading"))) {
                int percent = item.optInt("uploadPercent", 0);
                TextView progress = text(percent + "%", 13, Color.WHITE);
                progress.setTypeface(null, Typeface.BOLD);
                progress.setShadowLayer(dp(4), 0, dp(1), Color.BLACK);
                FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(dp(56), dp(30), Gravity.TOP | Gravity.END);
                progressParams.setMargins(0, dp(4), dp(4), 0);
                tile.addView(progress, progressParams);
                uploadProgressViews.put(captureId, progress);
            }
            return tile;
        }
    }

    private void queueThumbnailDownload(JSONObject item, GalleryAdapter adapter) {
        String id = item.optString("id", "");
        String previewUrl = item.optString("previewUrl", item.optString("previewRemoteUrl", ""));
        if (id.isEmpty() || deletedCaptureIds.contains(id) || !thumbnailJobs.add(id)) return;
        thumbnailIo.execute(() -> {
            try {
                File local = thumbnailFile(id);
                if (!local.isFile() && !previewUrl.isEmpty() && thumbnailAttempted.add(id)) {
                    byte[] bytes = downloadPrivateBytes(previewUrl, 2 * 1024 * 1024);
                    if (bytes.length > 0) cacheRemoteThumbnail(bytes, id);
                }
                if (local.isFile()) {
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inPreferredConfig = Bitmap.Config.RGB_565;
                    Bitmap bitmap = BitmapFactory.decodeFile(local.getAbsolutePath(), options);
                    if (bitmap != null && !deletedCaptureIds.contains(id)) thumbnailCache.put(id, bitmap);
                }
            } catch (Exception ignored) {
            } finally {
                thumbnailJobs.remove(id);
                if (thumbnailCache.get(id) != null) main.post(() -> {
                    if (activeGalleryAdapter == adapter) adapter.notifyDataSetChanged();
                });
            }
        });
    }

    private byte[] downloadPrivateBytes(String route, int maximumBytes) throws Exception {
        String fullUrl = route.startsWith("http") ? route : API + route;
        HttpURLConnection connection = (HttpURLConnection) new URL(fullUrl).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(120000);
        connection.setRequestProperty("Authorization", "Bearer " + token);
        try {
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (output.size() + count > maximumBytes) throw new Exception("Arquivo muito grande para uma miniatura.");
                    output.write(buffer, 0, count);
                }
                return output.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }

    private void openGalleryViewer(org.json.JSONArray items, int initialIndex) {
        final int[] index = {initialIndex};
        final SwipeFrameLayout[] holder = new SwipeFrameLayout[1];
        final AlertDialog[] dialogHolder = new AlertDialog[1];
        Runnable previous = () -> { if (index[0] > 0) { index[0]--; renderGalleryItem(holder[0], dialogHolder[0], items, index[0]); } };
        Runnable next = () -> { if (index[0] + 1 < items.length()) { index[0]++; renderGalleryItem(holder[0], dialogHolder[0], items, index[0]); } };
        holder[0] = new SwipeFrameLayout(previous, next);
        dialogHolder[0] = new AlertDialog.Builder(this).setView(holder[0]).create();
        AlertDialog dialog = dialogHolder[0];
        viewerDialog = dialog;
        SwipeFrameLayout viewer = holder[0];
        viewer.setBackgroundColor(Color.BLACK);
        dialog.setOnDismissListener(ignored -> {
            stopActivePlayer();
            viewedCaptureId = "";
            if (viewerDialog == dialog) viewerDialog = null;
            resumeCameraAfterGallery();
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(-1, -1);
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.black);
            dialog.getWindow().setWindowAnimations(0);
        }
        renderGalleryItem(viewer, dialog, items, initialIndex);
    }

    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    private void renderGalleryItem(FrameLayout viewer, AlertDialog dialog, org.json.JSONArray items, int position) {
        JSONObject item = items.optJSONObject(position);
        if (item == null) return;
        if (deletedCaptureIds.contains(item.optString("id"))) { dialog.dismiss(); return; }
        viewedCaptureId = item.optString("id");
        stopActivePlayer();
        viewer.removeAllViews();
        viewer.setBackgroundColor(Color.BLACK);
        String route = item.optString("mediaUrl", item.optString("remoteUrl", ""));
        File localMedia = pinAvailablePlaybackFile(item);
        if (route.isEmpty() && localMedia == null) { Toast.makeText(this, "Essa captura não tem um endereço de mídia disponível.", Toast.LENGTH_SHORT).show(); dialog.dismiss(); return; }
        if (item.optString("kind", "photo").equals("video")) {
            LinearLayout videoColumn = new LinearLayout(this);
            videoColumn.setOrientation(LinearLayout.VERTICAL);
            videoColumn.setBackgroundColor(Color.BLACK);
            FrameLayout videoFrame = new FrameLayout(this);
            videoFrame.setBackgroundColor(Color.BLACK);
            PlayerView playerView = (PlayerView) getLayoutInflater().inflate(R.layout.cloudcam_video_player, videoFrame, false);
            playerView.setUseController(false);
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
            playerView.setShutterBackgroundColor(Color.BLACK);
            videoFrame.addView(playerView, new FrameLayout.LayoutParams(-1, -1));
            ImageView poster = new ImageView(this);
            poster.setScaleType(ImageView.ScaleType.FIT_CENTER);
            poster.setBackgroundColor(Color.BLACK);
            String captureId = item.optString("id");
            Bitmap initialPoster = thumbnailCache.get(captureId);
            if (initialPoster != null) poster.setImageBitmap(initialPoster);
            videoFrame.addView(poster, new FrameLayout.LayoutParams(-1, -1));
            final boolean[] firstFrameRendered = {false};
            if (initialPoster == null) thumbnailIo.execute(() -> {
                File posterFile = thumbnailFile(captureId);
                if (!posterFile.isFile() && localMedia != null) createLocalThumbnail(localMedia, "video/mp4", captureId);
                Bitmap bitmap = BitmapFactory.decodeFile(posterFile.getAbsolutePath());
                if (bitmap != null) {
                    thumbnailCache.put(captureId, bitmap);
                    main.post(() -> {
                        if (!firstFrameRendered[0] && poster.getParent() == videoFrame) poster.setImageBitmap(bitmap);
                    });
                }
            });
            ImageButton info = imageButton(R.drawable.ic_info_white, "Informações do vídeo");
            FrameLayout.LayoutParams infoParams = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.START);
            infoParams.setMargins(dp(8), dp(8), 0, 0);
            videoFrame.addView(info, infoParams);
            info.setOnClickListener(v -> showCaptureInfo(item, localMedia));
            ImageButton trash = imageButton(R.drawable.ic_trash_white, "Excluir vídeo da nuvem");
            trash.setAlpha(0.5f);
            FrameLayout.LayoutParams trashParams = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END);
            trashParams.setMargins(0, dp(8), dp(8), 0);
            videoFrame.addView(trash, trashParams);
            trash.setOnClickListener(v -> confirmDeleteVideo(item, dialog, trash));
            videoColumn.addView(videoFrame, new LinearLayout.LayoutParams(-1, 0, 1));

            LinearLayout controls = new LinearLayout(this);
            controls.setOrientation(LinearLayout.HORIZONTAL);
            controls.setGravity(Gravity.CENTER_VERTICAL);
            controls.setPadding(dp(10), dp(4), dp(10), dp(6));
            controls.setBackgroundColor(0xff10131a);
            activePlayPause = text("Ⅱ", 24, Color.WHITE);
            activePlayPause.setContentDescription("Pausar vídeo");
            controls.addView(activePlayPause, new LinearLayout.LayoutParams(dp(42), dp(48)));
            activePlaybackPosition = text("00:00", 11, Color.WHITE);
            controls.addView(activePlaybackPosition, new LinearLayout.LayoutParams(dp(48), dp(32)));
            activeSeekBar = new SeekBar(this);
            activeSeekBar.setMax(1000);
            activeSeekBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
            activeSeekBar.setThumbTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
            controls.addView(activeSeekBar, new LinearLayout.LayoutParams(0, dp(40), 1));
            activePlaybackDuration = text("00:00", 11, Color.WHITE);
            controls.addView(activePlaybackDuration, new LinearLayout.LayoutParams(dp(48), dp(32)));
            videoColumn.addView(controls, new LinearLayout.LayoutParams(-1, dp(58)));
            viewer.addView(videoColumn, new FrameLayout.LayoutParams(-1, -1));

            java.util.HashMap<String, String> headers = new java.util.HashMap<>();
            headers.put("Authorization", "Bearer " + token);
            DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setDefaultRequestProperties(headers)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(30000)
                .setAllowCrossProtocolRedirects(true);
            DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMsForStreaming(15000, 45000, 1500, 5000)
                .setBufferDurationsMsForLocalPlayback(1000, 5000, 100, 500)
                .setTargetBufferBytes(32 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build();
            final ExoPlayer player = new ExoPlayer.Builder(this, new DefaultRenderersFactory(this).setEnableDecoderFallback(true))
                .setLoadControl(loadControl)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(new androidx.media3.datasource.DefaultDataSource.Factory(this, httpFactory)))
                .build();
            activePlayer = player;
            playerView.setPlayer(player);
            player.addListener(new Player.Listener() {
                @Override public void onRenderedFirstFrame() {
                    if (activePlayer != player) return;
                    firstFrameRendered[0] = true;
                    videoFrame.removeView(poster);
                }
                @Override public void onPlaybackStateChanged(int playbackState) {
                    if (activePlayer == player && playbackState == Player.STATE_ENDED && activePlayPause != null) activePlayPause.setText("▶");
                }
                @Override public void onPlayerError(androidx.media3.common.PlaybackException error) {
                    if (activePlayer == player) Toast.makeText(MainActivity.this, "Não consegui reproduzir este vídeo. Tente novamente.", Toast.LENGTH_LONG).show();
                }
            });
            activePlayPause.setOnClickListener(v -> {
                if (activePlayer == null) return;
                if (activePlayer.getPlayWhenReady()) activePlayer.pause();
                else {
                    if (activePlayer.getPlaybackState() == Player.STATE_ENDED) activePlayer.seekTo(0);
                    activePlayer.play();
                }
                activePlayPause.setText(activePlayer.isPlaying() ? "Ⅱ" : "▶");
            });
            activeSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {}
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {
                    if (activePlayer != null && activePlayer.getDuration() > 0) activePlayer.seekTo(activePlayer.getDuration() * seekBar.getProgress() / 1000L);
                }
            });
            Uri playbackUri = localMedia == null ? privateMediaUri(route) : Uri.fromFile(localMedia);
            activePlayer.setMediaItem(MediaItem.fromUri(playbackUri));
            activePlayer.prepare();
            activePlayer.setPlayWhenReady(true);
            main.post(playbackTicker);
        } else {
            ImageView photo = new ImageView(this);
            photo.setBackgroundColor(Color.BLACK);
            photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            viewer.addView(photo, new FrameLayout.LayoutParams(-1, -1));
            io.execute(() -> {
                try {
                    byte[] bytes = localMedia != null ? Files.readAllBytes(localMedia.toPath()) : downloadPrivateBytes(route, 40 * 1024 * 1024);
                    BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                    int target = Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels) * 2;
                    BitmapFactory.Options options = new BitmapFactory.Options(); options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, target); options.inPreferredConfig = Bitmap.Config.RGB_565;
                    Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                    if (bitmap != null) main.post(() -> { if (photo.getParent() == viewer) photo.setImageBitmap(bitmap); });
                } catch (Exception ignored) {
                    main.post(() -> Toast.makeText(this, "Não consegui carregar esta foto.", Toast.LENGTH_SHORT).show());
                }
            });
        }
        ImageButton close = imageButton(R.drawable.ic_close_white, "Fechar visualização");
        FrameLayout.LayoutParams closeParams = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | (item.optString("kind").equals("video") ? Gravity.CENTER_HORIZONTAL : Gravity.END));
        closeParams.setMargins(0, dp(12), dp(12), 0);
        viewer.addView(close, closeParams);
        close.setOnClickListener(v -> dialog.dismiss());
    }

    private void stopActivePlayer() {
        main.removeCallbacks(playbackTicker);
        ExoPlayer player = activePlayer;
        activePlayer = null;
        if (player != null) player.release();
        releasePlaybackFile();
        activeSeekBar = null;
        activePlaybackPosition = null;
        activePlaybackDuration = null;
        activePlayPause = null;
    }

    private void confirmDeleteVideo(JSONObject displayedItem, AlertDialog viewer, ImageButton trash) {
        String id = displayedItem.optString("id");
        if (id.isEmpty() || deletingCaptureIds.contains(id)) return;
        JSONObject current = localCaptureItems.get(id);
        if (current == null) current = displayedItem;
        if (pendingCaptures.containsKey(id) || current.optBoolean("uploading")
            || current.optString("mediaUrl", current.optString("remoteUrl", "")).isEmpty()) {
            Toast.makeText(this, "Aguarde o envio terminar para excluir da nuvem.", Toast.LENGTH_SHORT).show();
            return;
        }
        final ExoPlayer player = activePlayer;
        final boolean resumeOnCancel = player != null && player.getPlayWhenReady();
        if (player != null) player.pause();
        Runnable resume = () -> { if (resumeOnCancel && activePlayer == player && viewer.isShowing()) player.play(); };
        new AlertDialog.Builder(this)
            .setTitle("Excluir vídeo?")
            .setMessage("O vídeo será excluído permanentemente da sua nuvem.")
            .setNegativeButton("Cancelar", (dialog, which) -> resume.run())
            .setOnCancelListener(dialog -> resume.run())
            .setPositiveButton("Excluir", (dialog, which) -> deleteVideoFromCloud(id, viewer, trash, resume))
            .show();
    }

    private void deleteVideoFromCloud(String id, AlertDialog viewer, ImageButton trash, Runnable resumeOnFailure) {
        if (!deletingCaptureIds.add(id)) return;
        trash.setEnabled(false);
        io.execute(() -> {
            try {
                JSONObject result = jsonRequest("/api/200/life-captures/" + Uri.encode(id), "DELETE", null, token);
                if (!result.optBoolean("ok") || !result.optBoolean("deleted")) throw new Exception("O servidor não confirmou a exclusão.");
                deletedCaptureIds.add(id);
                getPreferences(MODE_PRIVATE).edit().putStringSet("cloudcam_deleted_captures", new java.util.HashSet<>(deletedCaptureIds)).apply();
                JSONObject local = localCaptureItems.remove(id);
                pendingCaptures.remove(id);
                thumbnailCache.remove(id);
                thumbnailAttempted.remove(id);
                thumbnailFile(id).delete();
                File localMedia = local == null ? findPendingMediaFile(id) : localMediaFile(local);
                if (localMedia != null) deleteConfirmedLocalMedia(localMedia);
                saveLocalCaptureManifest();
                main.post(() -> {
                    uploadProgressViews.remove(id);
                    if (activeGalleryAdapter != null) {
                        activeGalleryAdapter.items = gallerySnapshot();
                        activeGalleryAdapter.notifyDataSetChanged();
                    }
                    if (viewedCaptureId.equals(id) && viewer.isShowing()) viewer.dismiss();
                });
            } catch (Exception error) {
                main.post(() -> {
                    trash.setEnabled(true);
                    if (!destroying) Toast.makeText(this, "Não foi possível excluir o vídeo. Tente novamente.", Toast.LENGTH_LONG).show();
                    resumeOnFailure.run();
                });
            } finally {
                deletingCaptureIds.remove(id);
            }
        });
    }

    private void showCaptureInfo(JSONObject item, File localMedia) {
        long size = localMedia != null ? localMedia.length() : Math.max(0, item.optLong("sizeBytes", 0));
        String date = item.optString("createdAt", item.optString("uploadedAt", "Data não informada"));
        new AlertDialog.Builder(this)
            .setTitle("Informações do vídeo")
            .setMessage("Tamanho: " + formatBytes(size) + "\nGravado: " + formatCaptureDate(date))
            .setPositiveButton("Fechar", null)
            .show();
    }

    private String formatCaptureDate(String value) {
        try {
            return java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.forLanguageTag("pt-BR"))
                .withZone(java.time.ZoneId.systemDefault())
                .format(java.time.Instant.parse(value));
        } catch (Exception ignored) { return value; }
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
        return String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    private String formatPlaybackTime(long milliseconds) {
        long seconds = Math.max(0, milliseconds / 1000);
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private class SwipeFrameLayout extends FrameLayout {
        private float downX;
        private float downY;
        private final Runnable previous;
        private final Runnable next;
        SwipeFrameLayout(Runnable previous, Runnable next) {
            super(MainActivity.this);
            this.previous = previous;
            this.next = next;
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_DOWN) { downX = event.getX(); downY = event.getY(); }
            else if (event.getAction() == MotionEvent.ACTION_UP) {
                float dx = event.getX() - downX, dy = event.getY() - downY;
                if (downY < getHeight() - dp(72) && Math.abs(dx) > dp(72) && Math.abs(dx) > Math.abs(dy) * 1.25f) { if (dx < 0) next.run(); else previous.run(); }
            }
            return super.dispatchTouchEvent(event);
        }
    }

    private Uri privateMediaUri(String route) {
        Uri parsed = Uri.parse(route.startsWith("http") ? route : API + route);
        return parsed.buildUpon().appendQueryParameter("token", token).build();
    }
    @Override protected void onStop() {
        if (activePlayer != null) activePlayer.pause();
        super.onStop();
    }
    @Override protected void onDestroy() {
        destroying = true;
        main.removeCallbacks(stopAtVideoLimit);
        main.removeCallbacks(timerTick);
        if (activeRecording != null) activeRecording.stop();
        if (viewerDialog != null) viewerDialog.dismiss();
        if (galleryDialog != null) galleryDialog.dismiss();
        stopActivePlayer();
        activeGalleryAdapter = null;
        io.shutdown();
        thumbnailIo.shutdown();
        super.onDestroy();
    }
}
