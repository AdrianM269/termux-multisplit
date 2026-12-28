package com.termux.multisplit.feature_file_manager;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Built-in zoomable image viewer for the File Manager split. */
public final class ImageViewerActivity extends Activity {
    static final String EXTRA_PATH = "path";

    private static final int COLOR_BG = 0xFF000000;
    private static final int COLOR_TEXT = 0xFFF5F5F7;
    private static final int COLOR_MUTED = 0xFF9CA3AF;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private File file;
    private TextView infoView;
    private TextView errorView;
    private ProgressBar progress;
    private ZoomableImageView imageView;

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        String path = getIntent().getStringExtra(EXTRA_PATH);
        if (path == null || path.isEmpty()) {
            finish();
            return;
        }
        file = new File(path);
        if (!file.exists() || file.isDirectory()) {
            Toast.makeText(this, "Image not found", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        setContentView(buildUi());
        loadImage();
    }

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(COLOR_BG);

        imageView = new ZoomableImageView(this);
        imageView.setBackgroundColor(COLOR_BG);
        root.addView(imageView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        progress = new ProgressBar(this);
        FrameLayout.LayoutParams progressLp = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER);
        root.addView(progress, progressLp);

        errorView = new TextView(this);
        errorView.setTextColor(COLOR_MUTED);
        errorView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        errorView.setGravity(Gravity.CENTER);
        errorView.setPadding(dp(24), dp(24), dp(24), dp(24));
        errorView.setVisibility(View.GONE);
        root.addView(errorView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(4), dp(4), dp(12), dp(4));
        GradientDrawable barBackground = new GradientDrawable();
        barBackground.setColor(0xCC000000);
        toolbar.setBackground(barBackground);

        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_file_back);
        back.setColorFilter(COLOR_TEXT);
        back.setBackground(null);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setContentDescription("Back");
        back.setOnClickListener(v -> finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        TextView nameView = new TextView(this);
        nameView.setText(file.getName());
        nameView.setTextColor(COLOR_TEXT);
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        nameView.setTypeface(Typeface.DEFAULT_BOLD);
        nameView.setSingleLine(true);
        nameView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        column.addView(nameView);
        infoView = new TextView(this);
        infoView.setText(FileUtils.formatSize(file.length()));
        infoView.setTextColor(COLOR_MUTED);
        infoView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        infoView.setSingleLine(true);
        column.addView(infoView);
        toolbar.addView(column, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP);
        root.addView(toolbar, barLp);
        return root;
    }

    private void loadImage() {
        final String path = file.getAbsolutePath();
        executor.execute(() -> {
            Bitmap bitmap = null;
            String error = null;
            int[] dimensions = new int[2];
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(path, bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    error = "This image could not be decoded.";
                } else {
                    dimensions[0] = bounds.outWidth;
                    dimensions[1] = bounds.outHeight;
                    int sample = 1;
                    while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) {
                        sample *= 2;
                    }
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inSampleSize = sample;
                    options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                    bitmap = BitmapFactory.decodeFile(path, options);
                    if (bitmap == null) {
                        error = "This image could not be decoded.";
                    }
                }
            } catch (OutOfMemoryError oom) {
                error = "Not enough memory to display this image.";
            } catch (Exception e) {
                error = "Unable to open image: " + e.getMessage();
            }
            final Bitmap result = bitmap;
            final String failure = error;
            main.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    if (result != null) result.recycle();
                    return;
                }
                progress.setVisibility(View.GONE);
                if (failure != null || result == null) {
                    errorView.setText(failure == null ? "Unable to open image." : failure);
                    errorView.setVisibility(View.VISIBLE);
                    return;
                }
                infoView.setText(dimensions[0] + " × " + dimensions[1] + "  •  "
                        + FileUtils.formatSize(file.length()));
                imageView.setImageBitmap(result);
            });
        });
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private static final class ZoomableImageView extends ImageView {
        private final Matrix matrix = new Matrix();
        private final ScaleGestureDetector scaleDetector;
        private final GestureDetector gestureDetector;
        private float minScale = 1f;
        private float maxScale = 8f;
        private float baseWidth;
        private float baseHeight;
        private float viewWidth;
        private float viewHeight;
        private boolean fitted = false;

        ZoomableImageView(Activity context) {
            super(context);
            setScaleType(ScaleType.MATRIX);
            scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override
                public boolean onScale(ScaleGestureDetector detector) {
                    float current = currentScale();
                    float factor = detector.getScaleFactor();
                    float target = current * factor;
                    if (target < minScale) {
                        factor = minScale / current;
                    } else if (target > maxScale) {
                        factor = maxScale / current;
                    }
                    matrix.postScale(factor, factor, detector.getFocusX(), detector.getFocusY());
                    setImageMatrix(matrix);
                    return true;
                }
            });
            gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                    matrix.postTranslate(-distanceX, -distanceY);
                    setImageMatrix(matrix);
                    return true;
                }

                @Override
                public boolean onDoubleTap(MotionEvent e) {
                    float current = currentScale();
                    if (current > minScale * 1.2f) {
                        fit();
                    } else {
                        matrix.postScale(2f, 2f, e.getX(), e.getY());
                        setImageMatrix(matrix);
                    }
                    return true;
                }
            });
        }

        private float currentScale() {
            float[] values = new float[9];
            matrix.getValues(values);
            return values[Matrix.MSCALE_X];
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            viewWidth = w;
            viewHeight = h;
            if (fitted && baseWidth > 0 && baseHeight > 0) {
                fit();
            }
        }

        @Override
        public void setImageBitmap(Bitmap bitmap) {
            super.setImageBitmap(bitmap);
            fitted = false;
            if (bitmap != null) {
                baseWidth = bitmap.getWidth();
                baseHeight = bitmap.getHeight();
                if (viewWidth > 0 && viewHeight > 0) {
                    fit();
                }
            }
        }

        private void fit() {
            if (baseWidth <= 0 || baseHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) {
                return;
            }
            float scale = Math.min(viewWidth / baseWidth, viewHeight / baseHeight);
            minScale = scale;
            maxScale = scale * 8f;
            matrix.reset();
            matrix.setScale(scale, scale);
            matrix.postTranslate((viewWidth - baseWidth * scale) / 2f,
                    (viewHeight - baseHeight * scale) / 2f);
            setImageMatrix(matrix);
            fitted = true;
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            if (!fitted && baseWidth > 0) {
                fit();
            }
            super.onDraw(canvas);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            scaleDetector.onTouchEvent(event);
            gestureDetector.onTouchEvent(event);
            return true;
        }
    }
}
