package com.carplay.dash;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.util.Log;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** ذاكرة مؤقتة صغيرة وحدوديّة لبلاطات OpenStreetMap. */
final class OsmTileCache {
    static final int TILE_SIZE = 256;
    private static final String TAG = "OsmTileCache";
    private static final String USER_AGENT =
            "CarDash/1.1 (personal Android navigation; OpenStreetMap)";
    private static final long MAX_DISK_BYTES = 32L * 1024L * 1024L;

    interface Listener {
        void onTileFinished(TileKey key, Bitmap bitmap);
    }

    static final class TileKey {
        final int z;
        final int x;
        final int y;

        TileKey(int z, int x, int y) {
            this.z = z;
            this.x = x;
            this.y = y;
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof TileKey)) return false;
            TileKey key = (TileKey) other;
            return z == key.z && x == key.x && y == key.y;
        }

        @Override public int hashCode() {
            int result = z;
            result = 31 * result + x;
            result = 31 * result + y;
            return result;
        }

        @Override public String toString() {
            return z + "/" + x + "/" + y;
        }
    }

    private final Context context;
    private final Handler handler = new Handler();
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final Set<TileKey> pending = Collections.synchronizedSet(new HashSet<TileKey>());
    private final LruCache<TileKey, Bitmap> memory;
    private final File directory;
    private final Object diskLock = new Object();
    private int writesSinceTrim;

    OsmTileCache(Context context) {
        this.context = context.getApplicationContext();
        int maxMemoryBytes = (int) Math.min(12L * 1024L * 1024L,
                Runtime.getRuntime().maxMemory() / 8L);
        memory = new LruCache<TileKey, Bitmap>(Math.max(2 * 1024 * 1024, maxMemoryBytes)) {
            @Override protected int sizeOf(TileKey key, Bitmap value) {
                return value.getRowBytes() * value.getHeight();
            }
        };
        directory = new File(this.context.getCacheDir(), "osm_tiles_v1");
        if (!directory.exists() && !directory.mkdirs()) {
            Log.w(TAG, "Unable to create tile cache directory");
        }
    }

    Bitmap getFromMemory(TileKey key) {
        return memory.get(key);
    }

    void load(final TileKey key, final Listener listener) {
        if (!pending.add(key)) return;
        executor.execute(new Runnable() {
            @Override public void run() {
                Bitmap bitmap = null;
                try {
                    byte[] bytes = readDisk(key);
                    if (bytes == null) bytes = download(key);
                    if (bytes != null) {
                        bitmap = decode(bytes);
                        if (bitmap != null) {
                            memory.put(key, bitmap);
                            writeDisk(key, bytes);
                        }
                    }
                } catch (Exception e) {
                    if (Log.isLoggable(TAG, Log.WARN)) {
                        Log.w(TAG, "Tile load failed: " + key, e);
                    }
                }
                final Bitmap result = bitmap;
                handler.post(new Runnable() {
                    @Override public void run() {
                        pending.remove(key);
                        if (listener != null) listener.onTileFinished(key, result);
                    }
                });
            }
        });
    }

    void shutdown() {
        executor.shutdownNow();
        memory.evictAll();
    }

    private Bitmap decode(byte[] bytes) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        options.inDither = false;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }

    private byte[] download(TileKey key) throws IOException {
        int tilesAtZoom = 1 << key.z;
        int wrappedX = ((key.x % tilesAtZoom) + tilesAtZoom) % tilesAtZoom;
        URL url = new URL("https://tile.openstreetmap.org/" + key.z + "/"
                + wrappedX + "/" + key.y + ".png");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(9000);
        connection.setReadTimeout(12000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", USER_AGENT);
        connection.setRequestProperty("Accept", "image/png,image/*;q=0.8");
        try {
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            InputStream input = connection.getInputStream();
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
                if (output.size() > 1024 * 1024) throw new IOException("Tile too large");
            }
            input.close();
            return output.toByteArray();
        } finally {
            connection.disconnect();
        }
    }

    private byte[] readDisk(TileKey key) {
        File file = new File(directory, key.z + "_" + key.x + "_" + key.y + ".png");
        if (!file.isFile()) return null;
        FileInputStream input = null;
        try {
            input = new FileInputStream(file);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toByteArray();
        } catch (IOException e) {
            return null;
        } finally {
            if (input != null) try { input.close(); } catch (IOException ignored) { }
        }
    }

    private void writeDisk(TileKey key, byte[] bytes) {
        synchronized (diskLock) {
            File target = new File(directory, key.z + "_" + key.x + "_" + key.y + ".png");
            File temporary = new File(directory, target.getName() + ".tmp");
            FileOutputStream output = null;
            try {
                output = new FileOutputStream(temporary);
                output.write(bytes);
                output.close();
                output = null;
                if (target.exists() && !target.delete()) target.deleteOnExit();
                if (!temporary.renameTo(target)) {
                    temporary.delete();
                    return;
                }
                writesSinceTrim++;
                if (writesSinceTrim >= 40) {
                    writesSinceTrim = 0;
                    trimDiskCache();
                }
            } catch (IOException e) {
                temporary.delete();
            } finally {
                if (output != null) try { output.close(); } catch (IOException ignored) { }
            }
        }
    }

    private void trimDiskCache() {
        File[] files = directory.listFiles();
        if (files == null) return;
        long total = 0L;
        long[] modified = new long[files.length];
        for (int i = 0; i < files.length; i++) {
            total += files[i].length();
            modified[i] = files[i].lastModified();
        }
        if (total <= MAX_DISK_BYTES) return;
        for (int i = 0; i < files.length; i++) {
            int oldest = -1;
            for (int j = 0; j < files.length; j++) {
                if (files[j] == null) continue;
                if (oldest == -1 || modified[j] < modified[oldest]) oldest = j;
            }
            if (oldest == -1) break;
            total -= files[oldest].length();
            files[oldest].delete();
            files[oldest] = null;
            if (total <= MAX_DISK_BYTES * 8L / 10L) break;
        }
    }
}
