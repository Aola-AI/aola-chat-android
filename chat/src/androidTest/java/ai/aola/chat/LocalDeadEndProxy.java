package ai.aola.chat;

import android.os.SystemClock;
import androidx.webkit.ProxyConfig;
import androidx.webkit.ProxyController;
import androidx.webkit.WebViewFeature;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Test-only: sends every WebView request of this process to a local socket that reads the first
 * line and hangs up. Pages then fail to load, but nothing leaves the device. Needs a WebView that
 * supports {@code PROXY_OVERRIDE} (check {@link #isSupported()} first).
 */
final class LocalDeadEndProxy implements AutoCloseable {
    private final ServerSocket server;
    private final List<String> requests = new ArrayList<>();

    static boolean isSupported() {
        return WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE);
    }

    LocalDeadEndProxy() throws IOException, InterruptedException {
        server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        Thread accept = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!server.isClosed()) {
                    try (Socket s = server.accept()) {
                        BufferedReader r = new BufferedReader(
                                new InputStreamReader(s.getInputStream(), Charset.forName("US-ASCII")));
                        String first = r.readLine(); // e.g. "CONNECT chat.aola.ai:443 HTTP/1.1"
                        synchronized (requests) {
                            requests.add(String.valueOf(first));
                        }
                    } catch (IOException ignored) {
                        // closed, or the WebView gave up: either way, nothing to answer
                    }
                }
            }
        }, "dead-end-proxy");
        accept.setDaemon(true);
        accept.start();
        final CountDownLatch set = new CountDownLatch(1);
        final ProxyConfig config = new ProxyConfig.Builder()
                .addProxyRule("127.0.0.1:" + server.getLocalPort())
                .build();
        TestSupport.onMain(() -> ProxyController.getInstance().setProxyOverride(config, Runnable::run, set::countDown));
        if (!set.await(5, TimeUnit.SECONDS)) {
            server.close();
            throw new IllegalStateException("proxy override was not applied");
        }
    }

    /** The first line of every request that reached the proxy. */
    List<String> requests() {
        synchronized (requests) {
            return new ArrayList<>(requests);
        }
    }

    /** Waits until at least {@code n} requests arrived (or 10 s passed). */
    List<String> awaitRequests(int n) {
        long end = SystemClock.elapsedRealtime() + 10_000;
        while (requests().size() < n && SystemClock.elapsedRealtime() < end) {
            SystemClock.sleep(50);
        }
        return requests();
    }

    @Override
    public void close() throws IOException, InterruptedException {
        final CountDownLatch cleared = new CountDownLatch(1);
        TestSupport.onMain(() -> ProxyController.getInstance().clearProxyOverride(Runnable::run, cleared::countDown));
        cleared.await(5, TimeUnit.SECONDS);
        server.close();
    }
}
