package br.com.turmadoprinty.cloudcam;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.app.AlertDialog;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.FileOutputOptions;
import androidx.camera.video.FallbackStrategy;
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
import com.google.common.util.concurrent.ListenableFuture;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

public class MainActivity extends AppCompatActivity {
    private static final String API = "https://www.turmadoprinty.com.br";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private String token = "";
    private boolean videoMode = false;
    private boolean frontCamera = false;
    private boolean recording = false;
    private ProcessCameraProvider provider;
    private Camera camera;
    private PreviewView previewView;
    private ImageCapture imageCapture;
    private VideoCapture<Recorder> videoCapture;
    private Recording activeRecording;
    private TextView status;
    private Button shutter;
    private Button modeButton;
    private ActivityResultLauncher<String[]> permissionRequest;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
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
    private Button button(String value) {
        Button button = new Button(this); button.setText(value); button.setAllCaps(false); button.setTextColor(Color.WHITE); button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff222633)); return button;
    }
    private boolean hasCameraPermission() { return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED; }

    private void showLogin(String message) {
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setGravity(Gravity.CENTER); root.setPadding(dp(28), dp(28), dp(28), dp(28)); root.setBackgroundColor(0xff10131b);
        TextView brand = text("CloudCam", 36, Color.WHITE); brand.setTypeface(null, 1); root.addView(brand, new LinearLayout.LayoutParams(-1, dp(56)));
        TextView subtitle = text("Suas fotos e vídeos, seguros na nuvem", 15, 0xffc2c8d5); root.addView(subtitle, new LinearLayout.LayoutParams(-1, dp(48)));
        EditText username = new EditText(this); username.setSingleLine(true); username.setHint("Usuário do site"); username.setTextColor(Color.WHITE); username.setHintTextColor(0xff9aa3b3); username.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff9099aa)); root.addView(username, new LinearLayout.LayoutParams(-1, dp(56)));
        EditText password = new EditText(this); password.setSingleLine(true); password.setHint("Senha"); password.setInputType(129); password.setTextColor(Color.WHITE); password.setHintTextColor(0xff9aa3b3); password.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff9099aa)); root.addView(password, new LinearLayout.LayoutParams(-1, dp(56)));
        TextView feedback = text(message, 13, 0xffffd275); LinearLayout.LayoutParams feedbackParams = new LinearLayout.LayoutParams(-1, dp(52)); feedbackParams.topMargin = dp(8); root.addView(feedback, feedbackParams);
        Button login = button("Entrar e abrir câmera"); login.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff2878f0)); LinearLayout.LayoutParams loginParams = new LinearLayout.LayoutParams(-1, dp(54)); loginParams.topMargin = dp(12); root.addView(login, loginParams);
        login.setOnClickListener(v -> {
            login.setEnabled(false); feedback.setText("Conectando à sua conta…");
            io.execute(() -> {
                try {
                    JSONObject body = new JSONObject(); body.put("username", username.getText().toString().trim()); body.put("password", password.getText().toString());
                    JSONObject result = jsonRequest("/api/auth/login", "POST", body, null);
                    token = result.getString("token"); getPreferences(MODE_PRIVATE).edit().putString("cloudcam_token", token).apply();
                    main.post(() -> { if (hasCameraPermission()) showCamera(); else permissionRequest.launch(new String[]{Manifest.permission.CAMERA}); });
                } catch (Exception ex) { main.post(() -> { login.setEnabled(true); feedback.setText(ex.getMessage()); }); }
            });
        });
        setContentView(root);
    }

    private void showCamera() {
        FrameLayout root = new FrameLayout(this); root.setBackgroundColor(Color.BLACK);
        previewView = new PreviewView(this); previewView.setScaleType(PreviewView.ScaleType.FILL_CENTER); root.addView(previewView, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); top.setPadding(dp(10), dp(12), dp(10), dp(12));
        Button cloud = button("☁"); cloud.setTextSize(22); Button flash = button("⚡"); Button flip = button("↻");
        top.addView(cloud, new LinearLayout.LayoutParams(dp(62), dp(52))); View spacer = new View(this); top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1)); top.addView(flash, new LinearLayout.LayoutParams(dp(62), dp(52))); top.addView(flip, new LinearLayout.LayoutParams(dp(62), dp(52)));
        FrameLayout.LayoutParams topParams = new FrameLayout.LayoutParams(-1, dp(72), Gravity.TOP); root.addView(top, topParams);
        LinearLayout bottom = new LinearLayout(this); bottom.setOrientation(LinearLayout.VERTICAL); bottom.setGravity(Gravity.CENTER); bottom.setPadding(dp(12), dp(10), dp(12), dp(20)); bottom.setBackgroundColor(0x88000000);
        status = text("CloudCam pronta", 13, 0xffeeeeee); bottom.addView(status, new LinearLayout.LayoutParams(-1, dp(30)));
        LinearLayout controls = new LinearLayout(this); controls.setGravity(Gravity.CENTER); modeButton = button("FOTO"); shutter = button("●"); Button gallery = button("Nuvem");
        modeButton.setTextSize(13); shutter.setTextSize(34); shutter.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xfff5f5f5)); shutter.setTextColor(0xff131722); gallery.setTextSize(13);
        controls.addView(modeButton, new LinearLayout.LayoutParams(dp(92), dp(64))); controls.addView(shutter, new LinearLayout.LayoutParams(dp(90), dp(74))); controls.addView(gallery, new LinearLayout.LayoutParams(dp(92), dp(64)));
        bottom.addView(controls); FrameLayout.LayoutParams bottomParams = new FrameLayout.LayoutParams(-1, dp(145), Gravity.BOTTOM); root.addView(bottom, bottomParams);
        modeButton.setOnClickListener(v -> { if (!recording) { videoMode = !videoMode; modeButton.setText(videoMode ? "VÍDEO" : "FOTO"); shutter.setText(videoMode ? "●" : "●"); } });
        shutter.setOnClickListener(v -> { if (videoMode) toggleVideo(); else takePhoto(); });
        flip.setOnClickListener(v -> { if (!recording) { frontCamera = !frontCamera; bindCamera(); } });
        flash.setOnClickListener(v -> { if (camera != null && camera.getCameraInfo().hasFlashUnit()) { Integer torchState = camera.getCameraInfo().getTorchState().getValue(); camera.getCameraControl().enableTorch(!Integer.valueOf(1).equals(torchState)); } });
        cloud.setOnClickListener(v -> { retryPendingUploads(); loadCloudCount(); });
        gallery.setOnClickListener(v -> openCloudGallery());
        setContentView(root); bindCamera(); loadCloudCount(); retryPendingUploads();
    }

    private void bindCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                provider = future.get(); provider.unbindAll();
                Preview preview = new Preview.Builder().build(); preview.setSurfaceProvider(previewView.getSurfaceProvider());
                imageCapture = new ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).setJpegQuality((byte) 90).build();
                Recorder recorder = new Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.HD))).build();
                videoCapture = VideoCapture.withOutput(recorder);
                CameraSelector selector = frontCamera ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA;
                camera = provider.bindToLifecycle(this, selector, preview, imageCapture, videoCapture);
            } catch (Exception e) { showStatus("Não consegui abrir esta câmera."); }
        }, ContextCompat.getMainExecutor(this));
    }

    private void takePhoto() {
        if (imageCapture == null) return;
        File file = new File(getCacheDir(), "cloudcam-" + System.currentTimeMillis() + ".jpg");
        imageCapture.takePicture(new ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(this), new ImageCapture.OnImageSavedCallback() {
            @Override public void onImageSaved(ImageCapture.OutputFileResults result) { upload(file, "image/jpeg"); }
            @Override public void onError(ImageCaptureException error) { showStatus("Falha ao capturar a foto."); }
        });
    }

    private void toggleVideo() {
        if (videoCapture == null) return;
        if (recording) { if (activeRecording != null) activeRecording.stop(); return; }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionRequest.launch(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}); return;
        }
        File file = new File(getCacheDir(), "cloudcam-" + System.currentTimeMillis() + ".mp4");
        FileOutputOptions output = new FileOutputOptions.Builder(file).build();
        PendingRecording pending = videoCapture.getOutput().prepareRecording(this, output).withAudioEnabled();
        activeRecording = pending.start(ContextCompat.getMainExecutor(this), event -> {
            if (event instanceof VideoRecordEvent.Start) { recording = true; showStatus("Gravando… toque para parar"); }
            else if (event instanceof VideoRecordEvent.Finalize) {
                recording = false; activeRecording = null;
                VideoRecordEvent.Finalize finalized = (VideoRecordEvent.Finalize) event;
                if (finalized.hasError()) { file.delete(); showStatus("Não foi possível concluir o vídeo."); }
                else upload(file, "video/mp4");
            }
        });
    }

    private void upload(File file, String type) {
        showStatus("Enviando para sua nuvem…");
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject(); body.put("contentType", type); body.put("size", file.length());
                JSONObject signed = jsonRequest("/api/cloudcam/upload-url", "POST", body, token);
                HttpURLConnection connection = (HttpURLConnection) new URL(signed.getString("uploadUrl")).openConnection();
                connection.setRequestMethod("PUT"); connection.setDoOutput(true); connection.setConnectTimeout(30000); connection.setReadTimeout(0); connection.setRequestProperty("Content-Type", type); connection.setFixedLengthStreamingMode(file.length());
                try (OutputStream output = connection.getOutputStream()) { Files.copy(file.toPath(), output); }
                int code = connection.getResponseCode(); connection.disconnect();
                if (code < 200 || code >= 300) throw new Exception("Envio ao R2 recusado (" + code + ").");
                JSONObject finalizeBody = new JSONObject(); finalizeBody.put("key", signed.getString("key")); finalizeBody.put("contentType", type);
                main.post(() -> showStatus("Aplicando compressão e salvando na nuvem…"));
                jsonRequest("/api/cloudcam/finalize", "POST", finalizeBody, token);
                file.delete(); main.post(() -> showStatus("Salvo e otimizado na nuvem ✓"));
            } catch (Exception error) { main.post(() -> showStatus("Sem envio. O arquivo ficou protegido no app para tentar de novo.")); }
        });
    }

    private void retryPendingUploads() {
        File[] pending = getCacheDir().listFiles((directory, name) -> name.startsWith("cloudcam-") && (name.endsWith(".jpg") || name.endsWith(".mp4")));
        if (pending == null || pending.length == 0) return;
        for (File file : pending) upload(file, file.getName().endsWith(".mp4") ? "video/mp4" : "image/jpeg");
    }

    private JSONObject jsonRequest(String path, String method, JSONObject body, String bearer) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(API + path).openConnection(); connection.setRequestMethod(method); connection.setConnectTimeout(20000); connection.setReadTimeout(path.equals("/api/cloudcam/finalize") ? 10 * 60 * 1000 : 30000); connection.setRequestProperty("Accept", "application/json");
        if (bearer != null) connection.setRequestProperty("Authorization", "Bearer " + bearer);
        if (body != null) { connection.setDoOutput(true); connection.setRequestProperty("Content-Type", "application/json"); try (OutputStream output = connection.getOutputStream()) { output.write(body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)); } }
        int code = connection.getResponseCode(); java.io.InputStream stream = code < 400 ? connection.getInputStream() : connection.getErrorStream(); StringBuilder response = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8))) { String line; while ((line = reader.readLine()) != null) response.append(line); }
        connection.disconnect(); JSONObject result = new JSONObject(response.toString()); if (code < 200 || code >= 300) throw new Exception(result.optString("error", "Não foi possível conectar à conta.")); return result;
    }

    private void loadCloudCount() {
        io.execute(() -> {
            try { JSONObject result = jsonRequest("/api/cloudcam/media", "GET", null, token); main.post(() -> showStatus(result.optJSONArray("items") != null ? result.optJSONArray("items").length() + " arquivos seguros na nuvem" : "CloudCam pronta")); }
            catch (Exception ignored) { main.post(() -> showStatus("CloudCam pronta")); }
        });
    }
    private void openCloudGallery() {
        showStatus("Carregando sua nuvem…");
        io.execute(() -> {
            try {
                JSONObject result = jsonRequest("/api/cloudcam/media", "GET", null, token);
                org.json.JSONArray items = result.optJSONArray("items");
                if (items == null || items.length() == 0) { main.post(() -> { showStatus("A nuvem ainda está vazia"); Toast.makeText(this, "Suas próximas capturas aparecem aqui.", Toast.LENGTH_SHORT).show(); }); return; }
                String[] labels = new String[items.length()]; String[] urls = new String[items.length()]; String[] types = new String[items.length()];
                for (int i = 0; i < items.length(); i++) {
                    JSONObject item = items.getJSONObject(i); String key = item.optString("key", "Arquivo");
                    labels[i] = key.substring(key.lastIndexOf('/') + 1) + " · " + android.text.format.Formatter.formatFileSize(this, item.optLong("size"));
                    urls[i] = item.optString("downloadUrl"); types[i] = key.endsWith(".mp4") ? "video/mp4" : "image/jpeg";
                }
                main.post(() -> {
                    showStatus(items.length() + " arquivos seguros na nuvem");
                    new AlertDialog.Builder(this).setTitle("CloudCam · Nuvem").setItems(labels, (dialog, which) -> {
                        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(urls[which])).setDataAndType(Uri.parse(urls[which]), types[which])); }
                        catch (Exception e) { Toast.makeText(this, "Não encontrei um app para abrir esse arquivo.", Toast.LENGTH_SHORT).show(); }
                    }).setNegativeButton("Fechar", null).show();
                });
            } catch (Exception error) { main.post(() -> showStatus("Não consegui carregar a nuvem.")); }
        });
    }
    private void showStatus(String value) { if (status != null) status.setText(value); }
    @Override protected void onDestroy() { if (activeRecording != null) activeRecording.stop(); io.shutdown(); super.onDestroy(); }
}
