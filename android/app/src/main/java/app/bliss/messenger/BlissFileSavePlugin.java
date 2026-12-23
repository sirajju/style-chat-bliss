package app.bliss.messenger;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Process;
import android.provider.DocumentsContract;
import android.util.Base64;
import androidx.activity.result.ActivityResult;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.OutputStream;
import java.util.UUID;

/** User-selected SAF destination only; no filesystem paths, network or broad storage access. */
@CapacitorPlugin(name = "BlissFileSave")
public class BlissFileSavePlugin extends Plugin {
    private static final int CHUNK_BYTES = 256 * 1024;
    private static final int MAX_BYTES = 600 * 1024 * 1024;
    private boolean choosing;
    private Uri destination;
    private String id;
    private int expected, written;
    private OutputStream output;

    @PluginMethod
    public synchronized void begin(PluginCall call) {
        int size = call.getInt("size", -1);
        if (size < 0 || size > MAX_BYTES) { call.reject("File exceeds the Android save limit."); return; }
        if (choosing || destination != null) { call.reject("Another Android save is in progress."); return; }
        String name = call.getString("name", "file").replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) name = "file";
        if (name.length() > 180) name = name.substring(0, 180);
        String mime = call.getString("mime", "application/octet-stream");
        if (!mime.matches("(?i)[a-z0-9.+_-]+/[a-z0-9.+_-]+")) mime = "application/octet-stream";
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        create.addCategory(Intent.CATEGORY_OPENABLE);
        create.setType(mime);
        create.putExtra(Intent.EXTRA_TITLE, name);
        create.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        choosing = true;
        try { startActivityForResult(call, create, "destinationResult"); }
        catch (RuntimeException error) { choosing = false; call.reject("Could not open Android save dialog."); }
    }

    private boolean writable(Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme()) || uri.getAuthority() == null ||
            uri.getAuthority().equals(getContext().getPackageName()) ||
            uri.getAuthority().startsWith(getContext().getPackageName() + ".")) return false;
        return DocumentsContract.isDocumentUri(getContext(), uri) &&
            getContext().checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    @ActivityCallback
    private synchronized void destinationResult(PluginCall call, ActivityResult result) {
        choosing = false;
        Uri uri = result.getData() == null ? null : result.getData().getData();
        if (call == null) {
            // Activity restoration without its JS caller must never resume the save.
            if (result.getResultCode() == Activity.RESULT_OK && writable(uri)) {
                new Thread(() -> remove(uri), "bliss-save-cleanup").start();
            }
            return;
        }
        JSObject response = new JSObject();
        if (result.getResultCode() != Activity.RESULT_OK) {
            response.put("cancelled", true); call.resolve(response); return;
        }
        if (!writable(uri)) { call.reject("Android did not grant a writable document."); return; }
        expected = call.getInt("size", -1);
        if (expected < 0 || expected > MAX_BYTES) { call.reject("Invalid save size."); return; }
        destination = uri; written = 0; id = UUID.randomUUID().toString();
        response.put("id", id);
        call.resolve(response);
    }

    private boolean matches(PluginCall call) {
        return id != null && destination != null && id.equals(call.getString("id", ""));
    }

    private void open() throws Exception {
        if (output == null) {
            output = getContext().getContentResolver().openOutputStream(destination, "w");
            if (output == null) throw new IllegalStateException();
        }
    }

    @PluginMethod
    public synchronized void write(PluginCall call) {
        if (!matches(call)) { call.reject("Save session expired."); return; }
        String data = call.getString("data", "");
        int offset = call.getInt("offset", -1);
        if (offset != written || data.isEmpty() || data.length() > ((CHUNK_BYTES + 2) / 3) * 4) {
            call.reject("Invalid save chunk."); return;
        }
        try {
            byte[] bytes = Base64.decode(data, Base64.NO_WRAP);
            if (bytes.length <= 0 || bytes.length > CHUNK_BYTES || bytes.length > expected - written) {
                call.reject("Invalid save chunk size."); return;
            }
            open();
            output.write(bytes);
            written += bytes.length;
            JSObject response = new JSObject(); response.put("written", written); call.resolve(response);
        } catch (Exception error) { call.reject("Could not write to the selected destination."); }
    }

    @PluginMethod
    public synchronized void finish(PluginCall call) {
        if (!matches(call) || written != expected) { call.reject("File save is incomplete."); return; }
        try {
            open(); output.flush(); output.close(); output = null;
            destination = null; id = null; expected = 0; written = 0;
            call.resolve();
        } catch (Exception error) { call.reject("Could not finish saving the file."); }
    }

    private boolean remove(Uri uri) {
        try { return DocumentsContract.deleteDocument(getContext().getContentResolver(), uri); }
        catch (Exception ignored) { return false; }
    }

    private synchronized boolean abandon() {
        if (output != null) { try { output.close(); } catch (Exception ignored) { } output = null; }
        Uri uri = destination;
        destination = null; id = null; expected = 0; written = 0;
        return uri == null || remove(uri);
    }

    @PluginMethod
    public synchronized void cancel(PluginCall call) {
        JSObject response = new JSObject();
        // A stale token cannot delete any other save or selected file.
        response.put("removed", matches(call) && abandon());
        call.resolve(response);
    }

    @Override
    protected void handleOnDestroy() {
        // Document provider I/O must not stall Activity teardown.
        new Thread(this::abandon, "bliss-save-cleanup").start();
        super.handleOnDestroy();
    }
}
