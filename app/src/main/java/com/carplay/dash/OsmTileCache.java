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
import java.util.Arrays;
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
    private static final String[] TILE_HOSTS = {
            "tile.openstreetmap.org",
            "a.tile.openstreetmap.org",
            "b.tile.openstreetmap.org",
            "c.tile.openstreetmap.org"
    };
    private static volatile String lastError;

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
                    boolean fromDisk = bytes != null;
                    if (bytes == null) bytes = download(key);
                    if (bytes != null) {
                        bitmap = decode(bytes);
                        if (bitmap != null) {
                            memory.put(key, bitmap);
                            if (!fromDisk) writeDisk(key, bytes);
                        }
                    }
                } catch (Exception e) {
                    lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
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

    static String getLastError() {
        return lastError;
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
        int hostIndex = (key.hashCode() & 0x7fffffff) % TILE_HOSTS.length;
        IOException lastFailure = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            String host = attempt == 0 ? TILE_HOSTS[hostIndex] : TILE_HOSTS[0];
            if (attempt == 1 && host.equals(TILE_HOSTS[hostIndex])) break;
            try {
                return downloadFromHost(host, key.z, wrappedX, key.y);
            } catch (IOException e) {
                lastFailure = e;
            }
        }
        if (lastFailure != null) throw lastFailure;
        throw new IOException("Tile download failed");
    }

    private byte[] downloadFromHost(String host, int zoom, int x, int y) throws IOException {
        URL url = new URL("https://" + host + "/" + zoom + "/" + x + "/" + y + ".png");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(10000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", USER_AGENT);
        connection.setRequestProperty("Accept", "image/png,image/*;q=0.8");
        connection.setRequestProperty("Connection", "close");
        InputStream input = null;
        try {
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code + " from " + host);
            input = connection.getInputStream();
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
                if (output.size() > 1024 * 1024) throw new IOException("Tile too large");
            }
            return output.toByteArray();
        } finally {
            if (input != null) try { input.close(); } catch (IOException ignored) { }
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
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
                if (output.size() > 1024 * 1024) return null;
            }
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
        for (File file : files) total += file.length();
        if (total <= MAX_DISK_BYTES) return;
        Integer[] order = new Integer[files.length];
        for (int i = 0; i < files.length; i++) order[i] = i;
        Arrays.sort(order, new java.util.Comparator<Integer>() {
            @Override public int compare(Integer left, Integer right) {
                long a = files[left].lastModified();
                long b = files[right].lastModified();
                return a < b ? -1 : a > b ? 1 : 0;
            }
        });
        for (Integer index : order) {
            total -= files[index].length();
            files[index].delete();
            if (total <= MAX_DISK_BYTES * 8L / 10L) break;
        }
    }
}
