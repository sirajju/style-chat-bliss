package app.bliss.messenger;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import java.util.Arrays;

/**
 * Native private view-once viewer (A3).
 *
 * Security safeguards:
 * - FLAG_SECURE is set before content inflation (blocks screenshots, screen
 *   recording, and recents thumbnails on supported Android devices).
 * - Image bytes are passed strictly in RAM via a single-read holder (never via
 *   Intent extras, temp files, gallery, or WebView cache).
 * - Backing byte buffer is zeroed immediately after decoding, and the Bitmap
 *   is cleared and recycled on close, background (onPause), or destroy.
 *
 * Note: FLAG_SECURE is a best-effort OS safeguard, not a guarantee against
 * external cameras or compromised/rooted devices.
 */
public class SecureViewOnceActivity extends AppCompatActivity {
    private static volatile byte[] pendingBytes;
    private ImageView imageView;
    private Bitmap bitmap;

    public static void stageBytes(byte[] bytes) {
        clearStaged();
        pendingBytes = bytes;
    }

    public static void clearStaged() {
        byte[] old = pendingBytes;
        pendingBytes = null;
        if (old != null) {
            Arrays.fill(old, (byte) 0);
        }
    }

    private static byte[] takeStaged() {
        byte[] bytes = pendingBytes;
        pendingBytes = null;
        return bytes;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        getWindow().setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        );
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        byte[] raw = takeStaged();
        if (raw != null && raw.length > 0) {
            try {
                bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.length);
            } finally {
                Arrays.fill(raw, (byte) 0);
            }
        }

        if (bitmap != null) {
            imageView = new ImageView(this);
            imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            imageView.setImageBitmap(bitmap);
            root.addView(imageView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ));
        } else {
            TextView empty = new TextView(this);
            empty.setText("Protected media is no longer available.");
            empty.setTextColor(Color.WHITE);
            empty.setGravity(Gravity.CENTER);
            root.addView(empty, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ));
        }

        Button close = new Button(this);
        close.setText("Close");
        close.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams closeParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        closeParams.gravity = Gravity.TOP | Gravity.END;
        closeParams.setMargins(24, 64, 24, 24);
        root.addView(close, closeParams);

        setContentView(root);
    }

    private void wipeMedia() {
        clearStaged();
        if (imageView != null) {
            imageView.setImageDrawable(null);
        }
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
        bitmap = null;
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Immediately wipe and close when leaving the foreground so recents
        // or background switches never retain view-once content.
        wipeMedia();
        if (!isFinishing()) {
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        wipeMedia();
        super.onDestroy();
    }
}
