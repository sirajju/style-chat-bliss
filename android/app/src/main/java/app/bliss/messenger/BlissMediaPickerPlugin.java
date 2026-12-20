package app.bliss.messenger;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import androidx.activity.result.ActivityResult;
import androidx.core.content.FileProvider;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.PermissionState;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.UUID;

/** Copies only explicitly chosen visual media into bounded, private transient cache. */
@CapacitorPlugin(name = "BlissMediaPicker", permissions = {
    @Permission(alias = "camera", strings = { Manifest.permission.CAMERA })
})
public class BlissMediaPickerPlugin extends Plugin {
    private static final long MAX_FILE = 25L * 1024 * 1024;
    private static final long MAX_BATCH = 100L * 1024 * 1024;
    private static final int MAX_ITEMS = 30;
    private boolean busy;
    private File cameraFile;
    private Uri cameraUri;
    private File batch;
    private String batchId;

    private File root() { return new File(getContext().getCacheDir(), "bliss-media-picker"); }
    private static void delete(File file) {
        if (file == null) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }
    @Override
    public void load() {
        // A process killed during capture/reading cannot leave a permanent draft.
        delete(root());
    }
    private synchronized boolean begin(PluginCall call) {
        if (busy) { call.reject("Another media selection is still in progress."); return false; }
        // A reloaded WebView may have lost the previous batch handle.
        if (batch != null) { delete(batch); batch = null; batchId = null; }
        busy = true;
        return true;
    }
    private synchronized void finish() { busy = false; }
    private void cancel(PluginCall call) {
        finish();
        if (call != null) {
            JSObject result = new JSObject();
            result.put("files", new JSArray());
            result.put("skipped", 0);
            call.resolve(result);
        }
    }

    @PluginMethod
    public void gallery(PluginCall call) {
        if (!begin(call)) return;
        boolean multiple = Boolean.TRUE.equals(call.getBoolean("multiple", false));
        if (Build.VERSION.SDK_INT >= 33) {
            Intent pick = new Intent(MediaStore.ACTION_PICK_IMAGES);
            // No MIME filter means both images and videos in the system photo picker.
            if (multiple) pick.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, Math.min(MAX_ITEMS, MediaStore.getPickImagesMaxLimit()));
            try { startActivityForResult(call, pick, "galleryResult"); return; }
            catch (android.content.ActivityNotFoundException ignored) { /* older/OEM device fallback */ }
            catch (RuntimeException error) { finish(); call.reject("Could not open photo picker."); return; }
        }
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("*/*");
        pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple);
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(call, pick, "galleryResult"); }
        catch (RuntimeException error) { finish(); call.reject("Could not open photo picker."); }
    }

    @PluginMethod
    public void documents(PluginCall call) {
        if (!begin(call)) return;
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType(Boolean.TRUE.equals(call.getBoolean("audio", false)) ? "audio/*" : "*/*");
        pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, Boolean.TRUE.equals(call.getBoolean("multiple", false)));
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(call, pick, "documentResult"); }
        catch (RuntimeException error) { finish(); call.reject("Could not open Android Files."); }
    }

    @ActivityCallback
    private void documentResult(PluginCall call, ActivityResult result) { collectResult(call, result, false); }

    @ActivityCallback
    private void galleryResult(PluginCall call, ActivityResult result) { collectResult(call, result, true); }

    private void collectResult(PluginCall call, ActivityResult result, boolean visualOnly) {
        if (call == null || result.getResultCode() != Activity.RESULT_OK || result.getData() == null) { cancel(call); return; }
        Intent data = result.getData();
        LinkedHashSet<Uri> uris = new LinkedHashSet<>();
        ClipData clips = data.getClipData();
        int maximum = Boolean.TRUE.equals(call.getBoolean("multiple", false)) ? MAX_ITEMS : 1;
        int skipped = 0;
        if (clips != null) {
            for (int i = 0; i < clips.getItemCount(); i++) {
                if (i >= maximum) { skipped = clips.getItemCount() - i; break; }
                Uri uri = clips.getItemAt(i).getUri();
                if (uri != null && "content".equals(uri.getScheme())) uris.add(uri);
                else skipped++;
            }
        } else if (data.getData() != null && "content".equals(data.getData().getScheme())) uris.add(data.getData());
        else skipped++;
        final int rejected = skipped;
        new Thread(() -> stage(call, uris, rejected, null, visualOnly, ""), "bliss-media-picker").start();
    }

    @PluginMethod
    public void camera(PluginCall call) {
        if (!begin(call)) return;
        if (getPermissionState("camera") != PermissionState.GRANTED) {
            requestPermissionForAlias("camera", call, "cameraPermission");
            return;
        }
        openCamera(call);
    }

    @PermissionCallback
    private void cameraPermission(PluginCall call) {
        if (getPermissionState("camera") != PermissionState.GRANTED) {
            finish(); call.reject("Allow camera access in Android settings to take a photo."); return;
        }
        openCamera(call);
    }

    private void openCamera(PluginCall call) {
        try {
            File dir = root();
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException();
            cameraFile = File.createTempFile("capture-", ".jpg", dir);
            cameraUri = FileProvider.getUriForFile(getContext(), getContext().getPackageName() + ".fileprovider", cameraFile);
            Intent capture = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            capture.putExtra(MediaStore.EXTRA_OUTPUT, cameraUri);
            capture.setClipData(ClipData.newRawUri("Bliss camera", cameraUri));
            capture.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            startActivityForResult(call, capture, "cameraResult");
        } catch (Exception error) {
            delete(cleanupCamera()); finish(); call.reject("Could not open the camera.");
        }
    }

    private File cleanupCamera() {
        if (cameraUri != null) getContext().revokeUriPermission(cameraUri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        File file = cameraFile;
        cameraFile = null; cameraUri = null;
        return file;
    }

    @ActivityCallback
    private void cameraResult(PluginCall call, ActivityResult result) {
        File file = cleanupCamera();
        if (call == null || result.getResultCode() != Activity.RESULT_OK || file == null) {
            delete(file); cancel(call); return;
        }
        new Thread(() -> stage(call, new LinkedHashSet<>(), 0, file, true, ""), "bliss-camera-import").start();
    }

    private void stage(PluginCall call, LinkedHashSet<Uri> uris, int skipped, File captured, boolean visualOnly, String sharedText) {
        File dir = new File(root(), UUID.randomUUID().toString());
        JSArray files = new JSArray();
        long total = 0;
        try {
            if (!dir.mkdirs()) throw new IllegalStateException();
            if (captured != null) {
                if (captured.length() <= 0 || captured.length() > MAX_FILE) skipped++;
                else {
                    File dest = new File(dir, "photo.jpg");
                    if (!captured.renameTo(dest)) throw new IllegalStateException();
                    files.put(descriptor(dest, "photo.jpg", "image/jpeg"));
                }
            } else for (Uri uri : uris) {
                File dest = new File(dir, UUID.randomUUID().toString());
                try {
                    if (!visualOnly && !BlissShareInbox.readable(getContext(), uri)) { skipped++; continue; }
                    String mime = getContext().getContentResolver().getType(uri);
                    if (mime == null || !mime.matches("(?i)[a-z0-9.+_-]+/[a-z0-9.+_-]+")) mime = "application/octet-stream";
                    if (visualOnly && !mime.matches("(?i)(image|video)/[a-z0-9.+_-]+")) { skipped++; continue; }
                    String name = displayName(uri, mime);
                    long size = 0;
                    try (InputStream in = getContext().getContentResolver().openInputStream(uri);
                         FileOutputStream out = new FileOutputStream(dest)) {
                        if (in == null) throw new IllegalStateException();
                        byte[] buffer = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(buffer)) != -1) {
                            size += n;
                            if (size > MAX_FILE || total + size > MAX_BATCH) throw new IllegalStateException();
                            out.write(buffer, 0, n);
                        }
                    }
                    if (size <= 0) throw new IllegalStateException();
                    total += size;
                    files.put(descriptor(dest, name, mime));
                } catch (Exception error) { delete(dest); skipped++; }
            }
            JSObject response = new JSObject();
            response.put("files", files);
            response.put("skipped", skipped);
            response.put("text", sharedText);
            synchronized (this) {
                if (files.length() > 0) {
                    batch = dir; batchId = dir.getName();
                    response.put("batch", batchId);
                } else delete(dir);
                busy = false;
            }
            call.resolve(response);
        } catch (Exception error) {
            delete(dir); finish(); call.reject("Could not prepare selected media.");
        } finally { delete(captured); }
    }

    private String displayName(Uri uri, String mime) {
        String name = null;
        try (Cursor cursor = getContext().getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
        } catch (Exception ignored) { }
        if (name == null || name.trim().isEmpty()) name = mime.startsWith("video/") ? "video" : mime.startsWith("image/") ? "photo" : "attachment";
        name = name.replaceAll("[\\\\/\\p{Cntrl}]", "_").trim();
        return name.substring(0, Math.min(name.length(), 180));
    }

    private JSObject descriptor(File file, String name, String mime) {
        JSObject item = new JSObject();
        item.put("uri", Uri.fromFile(file).toString());
        item.put("name", name);
        item.put("type", mime);
        item.put("size", file.length());
        return item;
    }

    @PluginMethod
    public void shareStatus(PluginCall call) {
        BlissShareInbox.Pending item = BlissShareInbox.peek();
        JSObject out = new JSObject();
        if (item != null) {
            out.put("id", item.id);
            out.put("count", item.uris.size());
            out.put("hasText", !item.text.isEmpty());
            out.put("skipped", item.skipped);
        }
        call.resolve(out);
    }

    @PluginMethod
    public void importShare(PluginCall call) {
        if (!begin(call)) return;
        BlissShareInbox.Pending item = BlissShareInbox.claim(call.getString("id", ""));
        if (item == null) { finish(); call.reject("This share expired or was replaced. Share it again."); return; }
        if (item.uris.isEmpty()) {
            JSObject out = new JSObject();
            out.put("files", new JSArray());
            out.put("skipped", item.skipped);
            out.put("text", item.text);
            finish(); call.resolve(out); return;
        }
        new Thread(() -> stage(call, item.uris, item.skipped, null, false, item.text), "bliss-share-import").start();
    }

    @PluginMethod
    public void discardShare(PluginCall call) {
        BlissShareInbox.discard(call.getString("id", ""));
        call.resolve();
    }

    @PluginMethod
    public void clearShares(PluginCall call) {
        BlissShareInbox.clear();
        call.resolve();
    }

    @PluginMethod
    public synchronized void release(PluginCall call) {
        // Not an arbitrary filesystem delete API: only this plugin's active batch.
        if (batch != null && batchId.equals(call.getString("batch", ""))) {
            delete(batch); batch = null; batchId = null;
        }
        call.resolve();
    }
}
