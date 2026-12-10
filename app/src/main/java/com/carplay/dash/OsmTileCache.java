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
    private static final String OSM_HOST = "tile.openstreetmap.org";
    private static final String ESRI_HOST = "server.arcgisonline.com";
    private static final String ESRI_PATH =
            "/ArcGIS/rest/services/World_Street_Map/MapServer/tile/";
    private static volatile String lastError;
    private static volatile long osmRetryAfter;

    interface Listener {
        void onTileFinished(TileKey key, Bitmap bitmap);
    }

    interface DiagnosticsCallback {
        void onResult(String report);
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
    private volatile int loadedCount;
    private volatile int failedCount;

    OsmTileCache(Context context) {
        this.context = context.getApplicationContext();
        int maxMemoryBytes = (int) Math.min(12L * 1024L * 1024L,
                Runtime.getRuntime().maxMemory() / 8L);
        memory = new LruCache<TileKey, Bitmap>(Math.max(2 * 1024 * 1024, maxMemoryBytes)) {
            @Override protected int sizeOf(TileKey key, Bitmap value) {
                return value.getRowBytes() * value.getHeight();
            }
        };
        directory = new File(this.context.getCacheDir(), "osm_tiles_v2");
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
                    if (fromDisk) {
                        bitmap = decode(bytes);
                        if (bitmap == null) {
                            deleteDisk(key);
                            bytes = null;
                            fromDisk = false;
                        }
                    }
                    if (bytes == null) bytes = download(key);
                    if (bytes != null) {
                        if (bitmap == null) bitmap = decode(bytes);
                        if (bitmap != null) {
                            memory.put(key, bitmap);
                            if (!fromDisk) writeDisk(key, bytes, lastProvider);
                        }
                    }
                } catch (Exception e) {
                    lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
                    if (Log.isLoggable(TAG, Log.WARN)) {
                        Log.w(TAG, "Tile load failed: " + key, e);
                    }
                }
                final Bitmap result = bitmap;
                if (bitmap != null) loadedCount++;
                else {
                    failedCount++;
                    if (lastError == null) lastError = "Bitmap decode returned null";
                }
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

    void diagnose(final int zoom, final int x, final int y,
                  final DiagnosticsCallback callback) {
        Thread thread = new Thread(new Runnable() {
            @Override public void run() {
                StringBuilder report = new StringBuilder();
                report.append("OSM sample: ").append(testUrl("https://" + OSM_HOST
                        + "/3/4/2.png")).append('\n');
                report.append("Esri sample: ").append(testUrl("https://" + ESRI_HOST
                        + ESRI_PATH + "3/2/4")).append('\n');
                report.append("Current OSM ").append(zoom).append('/').append(x).append('/')
                        .append(y).append(": ").append(testUrl("https://" + OSM_HOST + "/"
                        + zoom + "/" + x + "/" + y + ".png")).append('\n');
                report.append("Current Esri ").append(zoom).append('/').append(x).append('/')
                        .append(y).append(": ").append(testUrl("https://" + ESRI_HOST
                        + ESRI_PATH + zoom + "/" + y + "/" + x)).append('\n');
                report.append("Cache: ").append(getStats());
                final String result = report.toString();
                handler.post(new Runnable() {
                    @Override public void run() { callback.onResult(result); }
                });
            }
        }, "CarDash-map-diagnostics");
        thread.start();
    }

    String getStats() {
        return "loaded=" + loadedCount + ", failed=" + failedCount
                + ", pending=" + pending.size() + ", memory=" + memory.size()
                + "/" + memory.maxSize() + " bytes";
    }

    void clearCache() {
        memory.evictAll();
        synchronized (diskLock) {
            File[] files = directory.listFiles();
            if (files != null) for (File file : files) file.delete();
        }
        loadedCount = 0;
        failedCount = 0;
        lastError = null;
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

    private volatile String lastProvider = "osm";

    private byte[] download(TileKey key) throws IOException {
        int tilesAtZoom = 1 << key.z;
        int wrappedX = ((key.x % tilesAtZoom) + tilesAtZoom) % tilesAtZoom;
        IOException lastFailure = null;
        if (System.currentTimeMillis() >= osmRetryAfter) {
            try {
                byte[] bytes = downloadUrl("https://" + OSM_HOST + "/" + key.z + "/"
                        + wrappedX + "/" + key.y + ".png");
                lastProvider = "osm";
                osmRetryAfter = 0L;
                return bytes;
            } catch (IOException e) {
                lastFailure = e;
                // لا نكرر فشل TLS/HTTP على كل بلاطة؛ نجرّب OSM لاحقاً بعد خمس دقائق.
                osmRetryAfter = System.currentTimeMillis() + 5 * 60 * 1000L;
            }
        }
        try {
            byte[] bytes = downloadUrl("https://" + ESRI_HOST + ESRI_PATH + key.z + "/"
                    + key.y + "/" + wrappedX);
            lastProvider = "esri";
            return bytes;
        } catch (IOException e) {
            if (lastFailure != null) {
                IOException combined = new IOException(lastFailure.getMessage()
                        + "; Esri: " + e.getMessage());
                combined.initCause(e);
                throw combined;
            }
            throw e;
        }
    }

    private byte[] downloadUrl(String urlText) throws IOException {
        URL url = new URL(urlText);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(8000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", USER_AGENT);
        connection.setRequestProperty("Accept", "image/png,image/*;q=0.8");
        connection.setRequestProperty("Connection", "close");
        InputStream input = null;
        try {
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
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

    private String testUrl(String urlText) {
        HttpURLConnection connection = null;
        InputStream input = null;
        try {
            connection = (HttpURLConnection) new URL(urlText).openConnection();
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(8000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Connection", "close");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) return "فشل HTTP " + code;
            String contentType = connection.getContentType();
            input = connection.getInputStream();
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
                if (output.size() > 1024 * 1024) break;
            }
            byte[] bytes = output.toByteArray();
            Bitmap bitmap = decode(bytes);
            if (bitmap == null) return "HTTP " + code + " لكن فشل فك الصورة ("
                    + bytes.length + " bytes, " + contentType + ")";
            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            bitmap.recycle();
            return "HTTP " + code + ", " + contentType + ", " + bytes.length
                    + " bytes, decoded " + width + "x" + height;
        } catch (Exception e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        } finally {
            if (input != null) try { input.close(); } catch (IOException ignored) { }
            if (connection != null) connection.disconnect();
        }
    }

    private byte[] readDisk(TileKey key) {
        String name = key.z + "_" + key.x + "_" + key.y + ".png";
        File file = new File(directory, "osm_" + name);
        if (!file.isFile()) file = new File(directory, "esri_" + name);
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

    private void deleteDisk(TileKey key) {
        String name = key.z + "_" + key.x + "_" + key.y + ".png";
        new File(directory, "osm_" + name).delete();
        new File(directory, "esri_" + name).delete();
    }

    private void writeDisk(TileKey key, byte[] bytes, String provider) {
        synchronized (diskLock) {
            File target = new File(directory, provider + "_" + key.z + "_"
                    + key.x + "_" + key.y + ".png");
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
