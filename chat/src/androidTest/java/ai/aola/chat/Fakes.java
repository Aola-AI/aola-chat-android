package ai.aola.chat;

import android.net.Uri;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** Hand-made stand-ins for WebView callback arguments. */
final class Fakes {
    private Fakes() {}

    static WebResourceRequest request(final String url, final boolean mainFrame, final boolean gesture) {
        return request(url, mainFrame, gesture, false);
    }

    static WebResourceRequest request(final String url, final boolean mainFrame, final boolean gesture,
            final boolean redirect) {
        return new WebResourceRequest() {
            @Override public Uri getUrl() { return Uri.parse(url); }
            @Override public boolean isForMainFrame() { return mainFrame; }
            @Override public boolean isRedirect() { return redirect; }
            @Override public boolean hasGesture() { return gesture; }
            @Override public String getMethod() { return "GET"; }
            @Override public Map<String, String> getRequestHeaders() {
                Map<String, String> h = new HashMap<>();
                h.put("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
                return Collections.unmodifiableMap(h);
            }
        };
    }

    static RenderProcessGoneDetail rendererGone(final boolean crashed) {
        return new RenderProcessGoneDetail() {
            @Override public boolean didCrash() { return crashed; }
            @Override public int rendererPriorityAtExit() { return 0; }
        };
    }

    /** A permission request that remembers what the library answered. */
    static final class Permission extends PermissionRequest {
        volatile boolean denied;
        volatile boolean granted;

        @Override public Uri getOrigin() { return Uri.parse("https://chat.aola.ai/"); }
        @Override public String[] getResources() {
            return new String[] {RESOURCE_VIDEO_CAPTURE, RESOURCE_AUDIO_CAPTURE};
        }
        @Override public void grant(String[] resources) { granted = true; }
        @Override public void deny() { denied = true; }
    }
}
