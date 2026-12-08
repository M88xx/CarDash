package com.carplay.dash;

import android.os.Build;
import android.util.Log;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** يفعّل TLS 1.1/1.2 على أندرويد 4.1 – 4.4 (معطّل افتراضياً في sockets العميل). */
public class Tls12SocketFactory extends SSLSocketFactory {

    private final SSLSocketFactory delegate;

    public Tls12SocketFactory(SSLSocketFactory base) {
        this.delegate = base;
    }

    /** استدعِها مرة واحدة عند بدء التطبيق. */
    public static void enable() {
        if (Build.VERSION.SDK_INT >= 16 && Build.VERSION.SDK_INT < 22) {
            try {
                SSLContext sc = SSLContext.getInstance("TLSv1.2");
                sc.init(null, null, null);
                HttpsURLConnection.setDefaultSSLSocketFactory(
                        new Tls12SocketFactory(sc.getSocketFactory()));
            } catch (Exception e) {
                Log.w("Tls12", "TLS 1.2 enable failed", e);
            }
        }
    }

    @Override public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
    @Override public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }

    @Override
    public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
        return patch(delegate.createSocket(s, host, port, autoClose));
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        return patch(delegate.createSocket(host, port));
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress lh, int lp) throws IOException {
        return patch(delegate.createSocket(host, port, lh, lp));
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
        return patch(delegate.createSocket(host, port));
    }

    @Override
    public Socket createSocket(InetAddress a, int port, InetAddress local, int localPort) throws IOException {
        return patch(delegate.createSocket(a, port, local, localPort));
    }

    private Socket patch(Socket s) {
        if (s instanceof SSLSocket) {
            SSLSocket ssl = (SSLSocket) s;
            List<String> supported = Arrays.asList(ssl.getSupportedProtocols());
            List<String> enabled = new ArrayList<String>();
            for (String proto : new String[]{"TLSv1.2", "TLSv1.1"}) {
                if (supported.contains(proto)) enabled.add(proto);
            }
            if (!enabled.isEmpty()) {
                ssl.setEnabledProtocols(enabled.toArray(new String[enabled.size()]));
            }
        }
        return s;
    }
}
