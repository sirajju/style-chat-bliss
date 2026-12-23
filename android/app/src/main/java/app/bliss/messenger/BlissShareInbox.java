package app.bliss.messenger;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

/** One pending, expiring Android share. Never opens streams or sends a message. */
final class BlissShareInbox {
    private static final int MAX_ITEMS = 30;
    private static final int MAX_TEXT_BYTES = 16000;
    private static final long TTL = 5 * 60 * 1000L;
    private static Pending pending;

    static final class Pending {
        final String id = UUID.randomUUID().toString();
        final long expires = SystemClock.elapsedRealtime() + TTL;
        final LinkedHashSet<Uri> uris = new LinkedHashSet<>();
        String text = "";
        int skipped;
    }
    private BlissShareInbox() {}

    static boolean isShare(Intent intent) {
        return intent != null && (Intent.ACTION_SEND.equals(intent.getAction()) || Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction()));
    }

    static boolean readable(Context context, Uri uri) {
        return uri != null && "content".equals(uri.getScheme()) && uri.getAuthority() != null &&
            !uri.getAuthority().startsWith(context.getPackageName() + ".") &&
            !uri.getAuthority().equals(context.getPackageName()) &&
            context.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    private static void add(Context context, Pending next, Object value) {
        if (!(value instanceof Uri) || !readable(context, (Uri)value)) { next.skipped++; return; }
        Uri uri = (Uri)value;
        if (next.uris.contains(uri)) return;
        if (next.uris.size() >= MAX_ITEMS) { next.skipped++; return; }
        next.uris.add(uri);
    }

    private static void appendText(Pending next, Object value) {
        if (!(value instanceof CharSequence)) { if (value != null) next.skipped++; return; }
        CharSequence chars = (CharSequence)value;
        if (chars.length() > MAX_TEXT_BYTES) { next.skipped++; return; }
        String text = chars.toString();
        if (text.indexOf('\0') >= 0) { next.skipped++; return; }
        if (text.trim().isEmpty()) return;
        String joined = next.text.isEmpty() ? text : next.text + "\n" + text;
        if (joined.getBytes(StandardCharsets.UTF_8).length > MAX_TEXT_BYTES) { next.skipped++; return; }
        next.text = joined;
    }

    static synchronized void capture(Context context, Intent intent) {
        if (!isShare(intent)) return;
        Pending next = new Pending();
        try {
            Bundle extras = intent.getExtras();
            if (extras != null) {
                Object text = extras.get(Intent.EXTRA_TEXT);
                if (text instanceof List) {
                    List<?> items = (List<?>)text;
                    for (int i = 0; i < Math.min(MAX_ITEMS, items.size()); i++) appendText(next, items.get(i));
                    next.skipped += Math.max(0, items.size() - MAX_ITEMS);
                } else appendText(next, text);
                Object streams = extras.get(Intent.EXTRA_STREAM);
                if (streams instanceof List) {
                    List<?> items = (List<?>)streams;
                    for (int i = 0; i < Math.min(MAX_ITEMS, items.size()); i++) add(context, next, items.get(i));
                    next.skipped += Math.max(0, items.size() - MAX_ITEMS);
                } else if (streams != null) add(context, next, streams);
            }
            ClipData clips = intent.getClipData();
            if (clips != null) {
                boolean useClipText = next.text.isEmpty();
                for (int i = 0; i < Math.min(MAX_ITEMS, clips.getItemCount()); i++) {
                    ClipData.Item item = clips.getItemAt(i);
                    if (item.getUri() != null) add(context, next, item.getUri());
                    else if (useClipText) appendText(next, item.getText());
                }
                if (clips.getItemCount() > MAX_ITEMS) next.skipped += clips.getItemCount() - MAX_ITEMS;
            }
        } catch (RuntimeException malformed) { next.skipped++; }
        if (next.text.isEmpty() && next.uris.isEmpty() && next.skipped == 0) next.skipped = 1;
        pending = next; // Latest share replaces an unreviewed one, never an open preview.
        String id = next.id;
        new Handler(Looper.getMainLooper()).postDelayed(() -> discard(id), TTL);
    }

    static synchronized Pending peek() {
        if (pending != null && SystemClock.elapsedRealtime() >= pending.expires) pending = null;
        return pending;
    }
    static synchronized Pending claim(String id) {
        Pending item = peek();
        if (item == null || !item.id.equals(id)) return null;
        pending = null;
        return item;
    }
    static synchronized void discard(String id) {
        if (pending != null && pending.id.equals(id)) pending = null;
    }
    static synchronized void clear() { pending = null; }
}
