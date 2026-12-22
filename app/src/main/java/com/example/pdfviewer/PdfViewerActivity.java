package com.example.pdfviewer;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;

import java.io.InputStream;
import java.util.ArrayList;

public class PdfViewerActivity extends AppCompatActivity {

    private static final float MIN_SCALE = 1f;
    private static final float MAX_SCALE = 6f;

    private ImageView pageView;
    private TextView pageLabel;
    private PdfRenderer renderer;
    private PdfRenderer.Page current;
    private Bitmap bitmap;
    private String fileUri;

    private int pageNumber = 0;
    private int pageCount = 0;
    private float scale = 1f;
    private float rotation = 0f;
    private float tx = 0f, ty = 0f;
    private float renderScale = 2f;
    private int viewW = 0, viewH = 0;

    private final Matrix matrix = new Matrix();
    private final RectF rect = new RectF();
    private ScaleGestureDetector scaleDetector;
    private GestureDetector detector;

    @SuppressLint("ClickableViewAccessibility")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pdf);
        PDFBoxResourceLoader.init(getApplicationContext());

        pageView = findViewById(R.id.pageView);
        pageLabel = findViewById(R.id.pageLabel);
        pageView.setScaleType(ImageView.ScaleType.MATRIX);

        fileUri = getIntent().getStringExtra("uri");
        if (fileUri == null && getIntent().getData() != null) {
            fileUri = getIntent().getData().toString();
        }
        if (fileUri == null) {
            Toast.makeText(this, "Файл не выбран", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        try {
            ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(Uri.parse(fileUri), "r");
            renderer = new PdfRenderer(pfd);
            pageCount = renderer.getPageCount();
        } catch (Exception e) {
            Toast.makeText(this, "Не удалось открыть файл: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        scaleDetector = new ScaleGestureDetector(this, new ScaleListener());
        detector = new GestureDetector(this, new GestureListener());

        pageView.setOnTouchListener((v, ev) -> {
            scaleDetector.onTouchEvent(ev);
            detector.onTouchEvent(ev);
            if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                rerenderIfNeeded();
            }
            return true;
        });

        findViewById(R.id.btnPrev).setOnClickListener(v -> showPage(pageNumber - 1));
        findViewById(R.id.btnNext).setOnClickListener(v -> showPage(pageNumber + 1));
        findViewById(R.id.btnRotate).setOnClickListener(v -> {
            rotation = (rotation + 90f) % 360f;
            clampTxTy();
            applyMatrix();
        });
        findViewById(R.id.btnSearch).setOnClickListener(v -> showSearchDialog());

        pageView.post(() -> {
            viewW = pageView.getWidth();
            viewH = pageView.getHeight();
            showPage(0);
        });
    }

    private void showPage(int index) {
        if (index < 0 || index >= pageCount) return;
        pageNumber = index;
        tx = 0f;
        ty = 0f;
        scale = 1f;
        renderScale = 2f;
        renderPage();
        pageLabel.setText((pageNumber + 1) + " / " + pageCount);
    }

    private void renderPage() {
        try {
            if (current != null) current.close();
            current = renderer.openPage(pageNumber);
            int w = Math.round(current.getWidth() * renderScale);
            int h = Math.round(current.getHeight() * renderScale);
            Bitmap base = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            base.eraseColor(Color.WHITE);
            Matrix m = new Matrix();
            m.setScale(renderScale, renderScale);
            current.render(base, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            pageView.setImageBitmap(base);
            if (bitmap != null) bitmap.recycle();
            bitmap = base;
            applyMatrix();
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка отображения страницы", Toast.LENGTH_SHORT).show();
        }
    }

    private void rerenderIfNeeded() {
        if (bitmap == null || viewW == 0) return;
        float fit = Math.min((float) viewW / bitmap.getWidth(), (float) viewH / bitmap.getHeight());
        float visual = fit * scale;
        float want;
        if (visual > 2.4f && renderScale < 4f) {
            want = 4f;
        } else if (visual < 1.2f && renderScale > 2f) {
            want = 2f;
        } else {
            return;
        }
        renderScale = want;
        renderPage();
        float newFit = Math.min((float) viewW / bitmap.getWidth(), (float) viewH / bitmap.getHeight());
        scale = visual / newFit;
        clampTxTy();
        applyMatrix();
    }

    private void applyMatrix() {
        if (bitmap == null || viewW == 0) return;
        float bw = bitmap.getWidth();
        float bh = bitmap.getHeight();
        float fit = Math.min(viewW / bw, viewH / bh);
        matrix.reset();
        matrix.postScale(fit * scale, fit * scale);
        matrix.postRotate(rotation);
        rect.set(0, 0, bw, bh);
        matrix.mapRect(rect);
        matrix.postTranslate(viewW / 2f - rect.centerX() + tx, viewH / 2f - rect.centerY() + ty);
        pageView.setImageMatrix(matrix);
        pageView.invalidate();
    }

    private void clampTxTy() {
        if (bitmap == null || viewW == 0) return;
        float bw = bitmap.getWidth();
        float bh = bitmap.getHeight();
        float fit = Math.min(viewW / bw, viewH / bh);
        matrix.reset();
        matrix.postScale(fit * scale, fit * scale);
        matrix.postRotate(rotation);
        rect.set(0, 0, bw, bh);
        matrix.mapRect(rect);
        float limitX = Math.max(0f, (rect.width() - viewW) / 2f);
        float limitY = Math.max(0f, (rect.height() - viewH) / 2f);
        if (tx > limitX) tx = limitX;
        if (tx < -limitX) tx = -limitX;
        if (ty > limitY) ty = limitY;
        if (ty < -limitY) ty = -limitY;
    }

    private class GestureListener extends GestureDetector.SimpleOnGestureListener {
        @Override
        public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
            tx -= dx;
            ty -= dy;
            clampTxTy();
            applyMatrix();
            return true;
        }

        @Override
        public boolean onDoubleTap(MotionEvent e) {
            scale = scale > 1.2f ? 1f : 2.5f;
            tx = 0f;
            ty = 0f;
            clampTxTy();
            applyMatrix();
            rerenderIfNeeded();
            return true;
        }

        @Override
        public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
            if (Math.abs(vx) > Math.abs(vy) && Math.abs(vx) > 400) {
                if (scale <= 1.01f) {
                    if (vx < 0) {
                        showPage(pageNumber + 1);
                    } else {
                        showPage(pageNumber - 1);
                    }
                }
                return true;
            }
            return false;
        }
    }

    private class ScaleListener extends ScaleGestureDetector.SimpleOnScaleGestureListener {
        @Override
        public boolean onScale(ScaleGestureDetector d) {
            scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale * d.getScaleFactor()));
            clampTxTy();
            applyMatrix();
            return true;
        }
    }

    private void showSearchDialog() {
        final EditText input = new EditText(this);
        input.setHint("Что искать");
        new AlertDialog.Builder(this)
                .setTitle("Поиск по тексту")
                .setView(input)
                .setPositiveButton("Искать", (d, w) -> {
                    String q = input.getText().toString().trim();
                    if (!q.isEmpty()) doSearch(q);
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void doSearch(final String query) {
        Toast.makeText(this, "Ищу...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final String needle = query.toLowerCase();
            final ArrayList<String> results = new ArrayList<>();
            final ArrayList<Integer> pages = new ArrayList<>();
            try {
                InputStream is = getContentResolver().openInputStream(Uri.parse(fileUri));
                PDDocument doc = PDDocument.load(is);
                int count = doc.getNumberOfPages();
                for (int i = 0; i < count; i++) {
                    PDFTextStripper stripper = new PDFTextStripper();
                    stripper.setStartPage(i + 1);
                    stripper.setEndPage(i + 1);
                    String text = stripper.getText(doc).toLowerCase();
                    int n = 0;
                    int idx = 0;
                    while ((idx = text.indexOf(needle, idx)) != -1) {
                        n++;
                        idx += needle.length();
                    }
                    if (n > 0) {
                        pages.add(i);
                        results.add("Стр. " + (i + 1) + " — совпадений: " + n);
                    }
                }
                doc.close();
            } catch (Exception e) {
                results.clear();
                pages.clear();
                results.add("Ошибка поиска: " + e.getMessage());
            }
            runOnUiThread(() -> {
                if (results.isEmpty()) {
                    Toast.makeText(this, "Ничего не найдено (сканы без текстового слоя не ищутся)", Toast.LENGTH_LONG).show();
                    return;
                }
                new AlertDialog.Builder(this)
                        .setTitle("Результаты поиска")
                        .setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, results),
                                (d, pos) -> showPage(pages.get(pos)))
                        .setNegativeButton("Закрыть", null)
                        .show();
            });
        }).start();
    }

    @Override
    protected void onDestroy() {
        try {
            if (current != null) current.close();
            if (renderer != null) renderer.close();
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }
}
