package app.winstonpub.companion;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ResultPoint;
import com.google.zxing.common.DecoderResult;
import com.google.zxing.common.DetectorResult;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.common.PerspectiveTransform;
import com.google.zxing.qrcode.decoder.Decoder;
import com.google.zxing.qrcode.detector.Detector;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressWarnings("deprecation")
public final class ScanActivity extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {
    private static final int ACCENT = 0xff62e6d0;
    private FrameLayout root;
    private SurfaceView preview;
    private TextView hint;
    private CodeOutline outline;
    private Camera camera;
    private boolean resumed, finished, decoding, mirrored;
    private int width, height, rotation, generation;
    private long lastFrame;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setClipChildren(true);
        preview = new SurfaceView(this);
        root.addView(preview, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        preview.getHolder().addCallback(this);
        outline = new CodeOutline();
        root.addView(outline, new FrameLayout.LayoutParams(-1, -1));

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(Color.WHITE);
        close.setTextSize(24);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("Закрыть сканер");
        close.setBackground(panel(0xcc101821, 24));
        FrameLayout.LayoutParams closeParams = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.START);
        closeParams.setMargins(dp(20), dp(20), 0, 0);
        root.addView(close, closeParams);
        close.setOnClickListener(v -> finish());

        TextView title = new TextView(this);
        title.setText("QR-код телевизора");
        title.setTextSize(17);
        title.setTextColor(Color.WHITE);
        title.setGravity(Gravity.CENTER);
        title.setBackground(panel(0xbb101821, 24));
        title.setPadding(dp(18), 0, dp(18), 0);
        FrameLayout.LayoutParams titleParams = new FrameLayout.LayoutParams(-2, dp(48), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        titleParams.topMargin = dp(20);
        root.addView(title, titleParams);

        hint = new TextView(this);
        hint.setText("Покажите QR-код камере\nРаспознавание происходит автоматически");
        hint.setTextColor(Color.WHITE);
        hint.setTextSize(16);
        hint.setGravity(Gravity.CENTER);
        hint.setLineSpacing(dp(4), 1f);
        hint.setBackground(panel(0xd91a2230, 22));
        hint.setPadding(dp(24), dp(15), dp(24), dp(15));
        FrameLayout.LayoutParams hintParams = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hintParams.setMargins(dp(16), 0, dp(16), dp(36));
        root.addView(hint, hintParams);
        root.addOnLayoutChangeListener((v, l, t, r, bottom, ol, ot, or, ob) -> resizePreview());
        setContentView(root);
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 10);
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private GradientDrawable panel(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }
    @Override protected void onResume() { super.onResume(); resumed = true; start(); }
    @Override protected void onPause() { resumed = false; stop(); super.onPause(); }
    @Override protected void onDestroy() { worker.shutdownNow(); super.onDestroy(); }
    @Override public void onRequestPermissionsResult(int request, String[] p, int[] r) {
        super.onRequestPermissionsResult(request, p, r);
        if (request == 10 && r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) start();
        else { setResult(RESULT_CANCELED); finish(); }
    }
    @Override public void surfaceCreated(SurfaceHolder h) { start(); }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int he) {}
    @Override public void surfaceDestroyed(SurfaceHolder h) { stop(); }

    private void start() {
        if (!resumed || camera != null || finished || !preview.getHolder().getSurface().isValid()
                || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        try {
            int id = 0;
            Camera.CameraInfo info = new Camera.CameraInfo();
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) { id = i; break; }
            }
            Camera.getCameraInfo(id, info);
            mirrored = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT;
            int display = getWindowManager().getDefaultDisplay().getRotation();
            int degrees = display == Surface.ROTATION_90 ? 90 : display == Surface.ROTATION_180 ? 180 : display == Surface.ROTATION_270 ? 270 : 0;
            rotation = mirrored ? (info.orientation + degrees) % 360 : (info.orientation - degrees + 360) % 360;
            camera = Camera.open(id);
            Camera.Parameters p = camera.getParameters();
            Camera.Size best = null;
            double bestScore = Double.MAX_VALUE;
            double screenRatio = root.getWidth() > 0 && root.getHeight() > 0
                    ? Math.max(root.getWidth(), root.getHeight()) / (double)Math.min(root.getWidth(), root.getHeight()) : 16.0 / 9;
            for (Camera.Size s : p.getSupportedPreviewSizes()) {
                double ratio = Math.max(s.width, s.height) / (double)Math.min(s.width, s.height);
                double score = Math.abs(ratio - screenRatio) * 2 + Math.abs(s.width - 1280) / 1280.0;
                if (score < bestScore) { bestScore = score; best = s; }
            }
            if (best != null) p.setPreviewSize(best.width, best.height);
            java.util.List<String> modes = p.getSupportedFocusModes();
            if (modes != null && modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            else if (modes != null && modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO);
            camera.setParameters(p);
            Camera.Size size = camera.getParameters().getPreviewSize();
            width = size.width; height = size.height;
            camera.setDisplayOrientation(mirrored ? (360 - rotation) % 360 : rotation);
            resizePreview();
            camera.setPreviewDisplay(preview.getHolder());
            camera.setPreviewCallback(this);
            camera.startPreview();
        } catch (Exception e) {
            stop(); hint.setText("Камера недоступна. Вернитесь и подключитесь по коду.");
        }
    }

    private void resizePreview() {
        if (width == 0 || height == 0 || root.getWidth() == 0 || root.getHeight() == 0) return;
        boolean sideways = rotation == 90 || rotation == 270;
        int rw = sideways ? height : width, rh = sideways ? width : height;
        float scale = Math.max(root.getWidth() / (float)rw, root.getHeight() / (float)rh);
        int targetWidth = Math.round(rw * scale), targetHeight = Math.round(rh * scale);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams)preview.getLayoutParams();
        if (params.width == targetWidth && params.height == targetHeight) return;
        params.width = targetWidth; params.height = targetHeight; params.gravity = Gravity.CENTER;
        preview.setLayoutParams(params);
    }
    private void stop() {
        generation++;
        decoding = false;
        if (camera == null) return;
        try { camera.setPreviewCallback(null); camera.stopPreview(); } catch (RuntimeException ignored) {}
        camera.release(); camera = null;
    }
    @Override public void onPreviewFrame(byte[] data, Camera c) {
        long now = SystemClock.elapsedRealtime();
        if (finished || decoding || data == null || now - lastFrame < 180) return;
        lastFrame = now;
        decoding = true;
        final int frameWidth = width, frameHeight = height, frameGeneration = generation;
        final byte[] frame = data.clone();
        worker.execute(() -> {
            String value = null;
            float[] corners = null;
            try {
                PlanarYUVLuminanceSource source = new PlanarYUVLuminanceSource(frame, frameWidth, frameHeight, 0, 0, frameWidth, frameHeight, false);
                BinaryBitmap binary = new BinaryBitmap(new HybridBinarizer(source));
                DetectorResult detected = new Detector(binary.getBlackMatrix()).detect();
                corners = corners(detected);
                DecoderResult result = new Decoder().decode(detected.getBits());
                value = result.getText();
            } catch (Exception ignored) {}
            final String decoded = value;
            final float[] bounds = corners;
            runOnUiThread(() -> {
                if (frameGeneration != generation || !resumed || finished) return;
                decoding = false;
                boolean valid = decoded != null && decoded.startsWith("winstonpub://connect?");
                outline.show(bounds, valid);
                if (valid) {
                    finished = true;
                    hint.setText("QR-код распознан");
                    hint.setTextColor(ACCENT);
                    outline.postDelayed(() -> {
                        if (isFinishing()) return;
                        setResult(RESULT_OK, new Intent().setData(Uri.parse(decoded)));
                        finish();
                    }, 700);
                } else if (decoded != null) hint.setText("Это QR-код другого приложения");
                else if (bounds != null) hint.setText("QR-код найден • распознаём…");
                else if (!outline.visible()) hint.setText("Покажите QR-код камере\nРаспознавание происходит автоматически");
            });
        });
    }

    /** Project the QR module grid back onto the unrotated camera frame, including its outer edges. */
    private static float[] corners(DetectorResult result) {
        ResultPoint[] p = result.getPoints();
        if (p.length < 3) return null;
        ResultPoint bottomLeft = p[0], topLeft = p[1], topRight = p[2];
        int dimension = result.getBits().getWidth();
        float far = dimension - 3.5f;
        float brX, brY, sourceFar;
        if (p.length > 3 && p[3] != null) {
            brX = p[3].getX(); brY = p[3].getY(); sourceFar = far - 3;
        } else {
            brX = topRight.getX() - topLeft.getX() + bottomLeft.getX();
            brY = topRight.getY() - topLeft.getY() + bottomLeft.getY(); sourceFar = far;
        }
        PerspectiveTransform transform = PerspectiveTransform.quadrilateralToQuadrilateral(
                3.5f, 3.5f, far, 3.5f, sourceFar, sourceFar, 3.5f, far,
                topLeft.getX(), topLeft.getY(), topRight.getX(), topRight.getY(),
                brX, brY, bottomLeft.getX(), bottomLeft.getY());
        float[] resultCorners = {0, 0, dimension, 0, dimension, dimension, 0, dimension};
        transform.transformPoints(resultCorners);
        return resultCorners;
    }

    private final class CodeOutline extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private float[] points;
        private long seen;
        private boolean accepted;
        CodeOutline() { super(ScanActivity.this); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        boolean visible() { return points != null && (accepted || SystemClock.elapsedRealtime() - seen < 550); }
        void show(float[] detected, boolean valid) {
            if (detected != null) { points = detected; seen = SystemClock.elapsedRealtime(); accepted = valid; }
            invalidate();
            if (!accepted) postInvalidateDelayed(580);
        }
        @Override protected void onDraw(Canvas c) {
            if (!visible() || width == 0 || height == 0) return;
            path.reset();
            for (int i = 0; i < points.length; i += 2) {
                float x = points[i], y = points[i+1], rx, ry;
                switch (rotation) {
                    case 90: rx = height - y; ry = x; break;
                    case 180: rx = width - x; ry = height - y; break;
                    case 270: rx = y; ry = width - x; break;
                    default: rx = x; ry = y; break;
                }
                boolean sideways = rotation == 90 || rotation == 270;
                float rw = sideways ? height : width, rh = sideways ? width : height;
                if (mirrored) rx = rw - rx;
                float scale = Math.max(getWidth() / rw, getHeight() / rh);
                float sx = (getWidth() - rw*scale) / 2 + rx*scale;
                float sy = (getHeight() - rh*scale) / 2 + ry*scale;
                if (i == 0) path.moveTo(sx, sy); else path.lineTo(sx, sy);
            }
            path.close();
            paint.setStyle(Paint.Style.FILL); paint.setColor(accepted ? 0x2262e6d0 : 0x22ffffff);
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(dp(3));
            paint.setStrokeJoin(Paint.Join.ROUND); paint.setColor(accepted ? ACCENT : Color.WHITE);
            c.drawPath(path, paint);
        }
    }
}
