package ai.aola.chat;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Region;
import android.graphics.RegionIterator;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.FrameLayout;
import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shows a business's Aola chat. Add it to a layout like any other view, then call {@link
 * #load(String)}.
 *
 * <p>Only the chat page itself is ever shown. A link to anything else opens outside your app (in
 * the browser, or the mail or phone app), never in your app itself, and only while the visitor can
 * see the chat: it is in front, at least half of it is on screen, it is not faded out and the
 * screen is on. Taps on cards go to the listener set with {@link AolaChat#setOnCardTapListener},
 * under the same conditions.
 *
 * <p>The view cannot always tell when another view of your own screen covers it: it notices views
 * with an opaque background drawn over it, but not, for example, a rounded or see-through sheet,
 * Compose content, or (before Android 10) a view that a layout with its own drawing order draws
 * over it. While your own screen covers the chat, make the view {@link #INVISIBLE} or {@link
 * #GONE}, or {@link #destroy()} it.
 *
 * <p>Call its methods on the main thread.
 */
public class AolaChatView extends FrameLayout {
    static final String BRIDGE_NAME = "AolaAndroid";
    /** Bridge messages allowed to wait for the main thread at once; more are dropped. */
    private static final int MAX_WAITING_MESSAGES = 16;
    /**
     * The narrowest and the lowest chat, in dp, that may act: below them the visitor can't read
     * it. The height floor is low enough for a phone held sideways with the keyboard open.
     */
    private static final int MIN_ACTIVE_WIDTH_DP = 100;
    private static final int MIN_ACTIVE_HEIGHT_DP = 48;
    /** Below this alpha (of the view and its parents together) the chat counts as faded out. */
    private static final float MIN_ACTIVE_ALPHA = 0.5f;
    /**
     * A switch still on its way after this long may have been dropped without an error (a refused
     * redirect, say): the retry button shows, while the load goes on, and a repeat load() starts
     * it again.
     */
    static final long STALE_SWITCH_MS = 10_000;
    private static final String BLANK = "about:blank";
    private static final ActionGate.Clock SYSTEM_CLOCK = new ActionGate.Clock() {
        @Override
        public long now() {
            return SystemClock.elapsedRealtime();
        }
    };

    private final ActionGate gate = new ActionGate(SYSTEM_CLOCK);
    /** Times how long a switch has been on its way. Tests replace it. */
    ActionGate.Clock clock = SYSTEM_CLOCK;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** Offers the retry once the switch on its way is {@link #STALE_SWITCH_MS} old, by {@link #clock}. */
    private final Runnable staleCheck = new Runnable() {
        @Override
        public void run() {
            if (!switching || destroyed) {
                return;
            }
            long left = STALE_SWITCH_MS - (clock.now() - switchStarted);
            if (left > 0) {
                main.postDelayed(this, left);
            } else {
                offerRetry(); // the load goes on: if the chat still arrives, it shows
            }
        }
    };
    private final AtomicInteger waitingMessages = new AtomicInteger();
    /**
     * Changes whenever a chat is asked for, a new chat page has drawn, or a new WebView is shown.
     * A bridge message keeps the value it was sent under and is dropped if the value changed.
     */
    private volatile int page;
    private Button retry;
    private WebView webView;
    private String address;
    private boolean destroyed;
    /**
     * True from the moment a chat is asked for until its own page has drawn. Meanwhile the WebView
     * is hidden, nothing can act, and the main frame may only make the switch's own loads.
     */
    private boolean switching;
    /** When the switch on its way started, by {@link #clock}. */
    private long switchStarted;
    /**
     * The chat's load failed (a network or certificate error): nothing it commits now, such as
     * WebView's error page, may show. Only a retry or another load starts again.
     */
    private boolean failed;
    /**
     * The WebView holds no page of a chat: it is new, or the empty page the library loaded over the
     * last one has committed. Set from the library's own steps only, never from what the WebView
     * reports as its address, which the page can change and which shows a load not yet committed.
     */
    private boolean blank;
    /**
     * The library has asked for the empty page over the page shown before, and it has not
     * committed yet: until it has, that page's script may still run.
     */
    private boolean clearing;
    /** During a switch: a new document of an accepted chat has started in the main frame. */
    private boolean newPageStarted;
    /**
     * A sign-out has closed this view's chat page, or a chat was asked for while one runs: when
     * the last sign-out is done, {@link #endSignOut} asks for the chat again.
     */
    private boolean waitingForSignOut;
    /** During a switch: the slugs that may end it (the requested chat, and where its server sent it). */
    private final Set<String> accepted = new HashSet<>();

    /** Creates the view. Nothing loads until {@link #load(String)} is called. */
    public AolaChatView(Context context) {
        super(context);
        init();
    }

    /** Creates the view from a layout file. Nothing loads until {@link #load(String)} is called. */
    public AolaChatView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        retry = new Button(getContext());
        retry.setText(R.string.aola_chat_retry);
        retry.setVisibility(GONE);
        retry.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                retry();
            }
        });
        addView(retry, new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        if (!isInEditMode()) {
            AolaChat.register(this);
            attachNewWebView();
        }
    }

    /**
     * Shows the chat with this slug. Calling {@code load} again with another slug switches to that
     * chat, and with other options (another {@code ref} or {@code userToken}) loads the chat
     * again. Calling it again with the same slug and the same options (none, for this method)
     * keeps the conversation as it is, and lets a chat still on its way keep loading (it starts it
     * again only after a failed load, or after 10 seconds). A chat that has not shown after 10
     * seconds gets a retry button, while it goes on loading.
     *
     * @param slug the chat's address name, as in {@code https://chat.aola.ai/c/<slug>}. An
     *     invalid slug stops the chat and shows nothing.
     */
    public void load(String slug) {
        show(slug, null, null);
    }

    /**
     * Shows the chat with this slug and tells the business where the visitor came from.
     *
     * @param slug the chat's address name, as in {@code https://chat.aola.ai/c/<slug>}. An
     *     invalid slug stops the chat and shows nothing.
     * @param ref a short label for where the chat was opened, 1 to 40 characters from {@code
     *     a-z}, {@code 0-9}, {@code _} and {@code -}; null or invalid means {@code "android"}
     */
    public void load(String slug, String ref) {
        show(slug, ref, null);
    }

    /**
     * Shows the chat with this slug, with the options given. A {@code userToken} signs the visitor
     * in. A new {@code userToken} reloads the chat, and the page starts as that customer; the same
     * slug and options again change nothing. Fetch a fresh token each time the chat opens, as a
     * token is short-lived. The values are read now: changing the {@code options} object later
     * changes nothing. Null {@code options} is the same as {@link #load(String)}.
     *
     * <p>No token, or one that is not JWT-shaped or is longer than 4096 characters, signs no one
     * in: the chat stored on the device shows (a guest chat if none is stored). To sign a customer
     * out, call {@link AolaChat#signOut(Context)}.
     *
     * @param slug the chat's address name, as in {@code https://chat.aola.ai/c/<slug>}. An
     *     invalid slug stops the chat and shows nothing.
     * @param options the {@code ref} and {@code userToken} to use; may be null
     */
    public void load(String slug, AolaChat.Options options) {
        String ref = options == null ? null : options.ref;
        String userToken = options == null ? null : options.userToken;
        show(slug, ref, userToken);
    }

    private void show(String slug, String ref, String userToken) {
        if (destroyed) {
            return;
        }
        String next = ChatAddress.build(slug, ref, Locale.getDefault().getLanguage(), userToken);
        if (next == null) {
            stopAndHide();
            return;
        }
        if (next.equals(address) && !isShowingRetry() && !isStaleSwitch()) {
            // Already showing this chat, or it is on its way: starting its load again would only
            // cancel it (an app calling load() from onResume or Compose's update would never see it).
            return;
        }
        // Another chat, a failed load, or a switch on its way so long that something may have
        // cancelled its load.
        address = next;
        showChat();
    }

    private boolean isStaleSwitch() {
        return switching && clock.now() - switchStarted >= STALE_SWITCH_MS;
    }

    private void stopAndHide() {
        address = null;
        page++;
        forgetSwitch();
        retry.setVisibility(GONE);
        if (webView != null) {
            webView.stopLoading();
            if (!blank) {
                clear();
            }
            webView.setVisibility(INVISIBLE);
        }
    }

    /**
     * Starts a switch to {@link #address}. The WebView stays hidden until the chat's own page has
     * drawn, so no taps reach the page shown before and nothing can act. Unless the WebView holds
     * no page (see {@link #blank}), the page there (the previous business's chat, perhaps) is first
     * replaced by an empty page, and the chat is asked for only once that has committed, so none of
     * its script is left to cancel the chat's load or to pass for the chat. The back list is
     * emptied before and after, so no page can go back to the old one, and messages sent before
     * the chat has drawn are dropped.
     */
    private void showChat() {
        page++;
        if (webView == null && !attachNewWebView()) {
            offerRetry();
            return;
        }
        retry.setVisibility(GONE);
        forgetSwitch();
        switching = true;
        failed = false;
        switchStarted = clock.now();
        main.postDelayed(staleCheck, STALE_SWITCH_MS);
        accepted.add(LinkPolicy.chatSlug(address));
        webView.setVisibility(INVISIBLE);
        webView.clearHistory();
        if (blank) {
            requestChat();
        } else {
            clear(); // also when a clear is on its way: the chat waits for it either way
        }
    }

    /** Replaces whatever the WebView holds by an empty page; {@link #onPageFinished} goes on. */
    private void clear() {
        clearing = true;
        webView.loadUrl(BLANK);
    }

    /**
     * The WebView holds no page (or only the empty one): ask for the chat. While a sign-out runs,
     * the chat waits for it, so it never reads what is being cleared.
     */
    private void requestChat() {
        if (AolaChat.isSigningOut()) {
            waitingForSignOut = true; // endSignOut asks again
            return;
        }
        blank = false; // from now on a page of the chat may commit at any time
        webView.clearHistory();
        webView.loadUrl(address);
    }

    /** Ends the switch. What the WebView holds ({@link #blank}, {@link #clearing}) stays as it is. */
    private void forgetSwitch() {
        switching = false;
        newPageStarted = false;
        accepted.clear();
        main.removeCallbacks(staleCheck);
    }

    /** A new document started in the main frame. WebView never says this for a same-page change. */
    void onPageStarted(WebView view, String url) {
        if (switching && !clearing && view == webView && isAccepted(url)) {
            newPageStarted = true;
        }
    }

    /**
     * The main frame finished loading {@code url}. This also comes for same-page changes, but no
     * page can change its own address to {@code about:blank}, so for that address it means the
     * empty page the library asked for has committed and the page before it is gone.
     */
    void onPageFinished(WebView view, String url) {
        if (clearing && view == webView && BLANK.equals(url)) {
            clearing = false;
            blank = true;
            if (switching) {
                requestChat();
            }
        }
    }

    /**
     * A new document of the main frame has drawn, and nothing of the page before is shown any
     * more. Only this ends a switch, and only for a new page of the requested chat (or of the chat
     * its server redirected to), and not after the load failed: then the WebView shows (and a
     * retry offered meanwhile goes away), messages sent before are dropped, and the back list is
     * emptied.
     */
    void onPageCommitVisible(WebView view, String url) {
        if (!switching || clearing || !newPageStarted || view != webView || destroyed || failed) {
            return;
        }
        if (!isAccepted(url)) {
            return; // url is the new document's own address; the page may have changed getUrl() since
        }
        forgetSwitch();
        page++;
        view.clearHistory();
        retry.setVisibility(GONE);
        view.setVisibility(VISIBLE);
    }

    /**
     * During a switch, the server answered the chat with a redirect to {@code url} (a chat whose
     * slug changed): a page there may end the switch too. Call it only for a navigation {@link
     * #isSwitchLoad} allows.
     */
    void onRedirect(String url) {
        accepted.add(LinkPolicy.chatSlug(url));
    }

    /**
     * While a switch is on its way, the main frame may make only the library's own loads (the
     * empty page, then the requested chat) and a server redirect of the chat's load. WebView never
     * asks the client about loads the library starts itself, so of the navigations it asks about,
     * this is true only for that redirect: a main-frame redirect to a chat page, once the page
     * before is gone. Every other navigation must be refused, even one to the requested chat's own
     * address or to the empty page, since the old page could start those itself.
     */
    boolean isSwitchLoad(String url, boolean redirect) {
        return switching && !clearing && redirect && LinkPolicy.isChatPage(url);
    }

    /**
     * True from the moment a chat is asked for until its own page has drawn, and while the view
     * waits for a sign-out: then the page closed by the sign-out may not navigate either.
     */
    boolean isSwitching() {
        return switching || waitingForSignOut;
    }

    /**
     * A sign-out starts: the chat page goes away (replaced by the empty page, as in a switch) and
     * the view keeps its chat without the token, to ask for it again when {@link #endSignOut}
     * comes. Until then nothing can act, and the page on its way out may not navigate.
     */
    void beginSignOut() {
        if (destroyed) {
            return;
        }
        address = ChatAddress.withoutUserToken(address);
        page++;
        forgetSwitch();
        retry.setVisibility(GONE);
        if (webView != null) {
            webView.stopLoading();
            if (!blank) {
                clear();
            }
            webView.setVisibility(INVISIBLE);
        }
        waitingForSignOut = true;
    }

    /** Every sign-out is done: a chat closed by one, or asked for during one, loads now. */
    void endSignOut() {
        if (!waitingForSignOut) {
            return;
        }
        waitingForSignOut = false;
        if (!destroyed && address != null) {
            showChat();
        }
    }

    /** True when no page of a chat is left that could still run: no WebView, or only the empty page. */
    boolean holdsNoPage() {
        return webView == null || (blank && !clearing);
    }

    private boolean isAccepted(String url) {
        String slug = LinkPolicy.chatSlug(url);
        return slug != null && accepted.contains(slug);
    }

    private void retry() {
        if (!destroyed && address != null) {
            showChat();
        }
    }

    /** The main frame failed to load: hide the WebView's error page and offer a retry. */
    void showRetry() {
        if (destroyed) {
            return;
        }
        failed = true;
        if (webView != null) {
            webView.stopLoading();
            webView.setVisibility(INVISIBLE);
        }
        offerRetry();
    }

    /** Shows the retry button, unless there is no chat to go back to. */
    private void offerRetry() {
        retry.setVisibility(address != null ? VISIBLE : GONE);
    }

    /**
     * The renderer of {@code gone} crashed or was killed. That WebView can never be used again, so
     * it is replaced by a fresh one, and the visitor can retry.
     */
    void onRendererGone(WebView gone) {
        if (gone != webView) {
            return; // a WebView this view already let go of
        }
        page++;
        forgetSwitch();
        webView = null;
        clearing = false;
        removeView(gone);
        gone.destroy();
        if (attachNewWebView()) {
            webView.setVisibility(INVISIBLE);
        }
        offerRetry();
    }

    /**
     * Frees the WebView for good. Call it from your screen's {@code onDestroy} when you embed the
     * view yourself ({@link AolaChatActivity} does it for you). After it, the view shows nothing,
     * ignores {@link #load(String)} and never calls your card listener. It is safe to call twice.
     */
    public void destroy() {
        destroyed = true;
        AolaChat.unregister(this);
        address = null;
        page++;
        forgetSwitch();
        retry.setVisibility(GONE);
        if (webView != null) {
            WebView w = webView;
            webView = null;
            removeView(w);
            w.destroy();
        }
    }

    private boolean attachNewWebView() {
        WebView w = createWebView();
        if (w == null) {
            return false;
        }
        webView = w;
        blank = true;
        clearing = false;
        addView(w, 0, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return true;
    }

    /**
     * JavaScript and the bridge are safe in this WebView because the only page it ever shows is the
     * chat page on {@code https://chat.aola.ai}: {@link ChatWebViewClient} and {@link RequestGuard}
     * refuse every other page in every frame, and the bridge checks the address again before it
     * acts on a message.
     */
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @SuppressWarnings("deprecation") // the file-URL settings are deprecated but still honoured
    private WebView createWebView() {
        WebView w;
        try {
            w = new WebView(getContext());
        } catch (RuntimeException e) {
            return null; // the system WebView is missing or being updated; the retry tries again
        }
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setGeolocationEnabled(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        if (Build.VERSION.SDK_INT >= 26) {
            s.setSafeBrowsingEnabled(true);
        }
        w.setWebViewClient(new ChatWebViewClient(this));
        w.setWebChromeClient(new ChatChromeClient());
        w.addJavascriptInterface(new Bridge(this), BRIDGE_NAME);
        return w;
    }

    /**
     * True while the visitor can see the chat: no other chat is on its way, the view is attached
     * and shown, its window is in front (no dialog, other screen or app over it), the screen is on,
     * the chat is not faded out, it is big enough to read, and at least half of it is on screen
     * and not under an opaque view of the same window.
     */
    private boolean canAct() {
        WebView w = webView;
        return w != null
                && !switching
                && isAttachedToWindow()
                && isShown()
                && w.getVisibility() == VISIBLE
                && hasWindowFocus()
                && effectiveAlpha(w) >= MIN_ACTIVE_ALPHA
                && mostlyInSight(w)
                && screenIsOn(); // last: it asks the system
    }

    private boolean screenIsOn() {
        PowerManager power = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
        return power != null && power.isInteractive();
    }

    /** The alpha the view is drawn with: its own times that of every parent. */
    private static float effectiveAlpha(View view) {
        float alpha = 1f;
        Object v = view;
        while (v instanceof View) {
            View current = (View) v;
            alpha *= drawnAlpha(current);
            v = current.getParent();
        }
        return alpha;
    }

    /** A view's own alpha, times the alpha a running fade transition gives it (API 29+). */
    private static float drawnAlpha(View v) {
        float alpha = v.getAlpha();
        return Build.VERSION.SDK_INT >= 29 ? alpha * v.getTransitionAlpha() : alpha;
    }

    /**
     * True when {@code w} is at least {@link #MIN_ACTIVE_WIDTH_DP} wide and {@link
     * #MIN_ACTIVE_HEIGHT_DP} high, and at least half of its area is inside the window, not clipped
     * away by a parent (scrolled out, off to the side), and not under an opaque view drawn above
     * it.
     */
    private static boolean mostlyInSight(WebView w) {
        int width = w.getWidth();
        int height = w.getHeight();
        float density = w.getResources().getDisplayMetrics().density;
        if (width < MIN_ACTIVE_WIDTH_DP * density || height < MIN_ACTIVE_HEIGHT_DP * density) {
            return false;
        }
        Rect chat = new Rect();
        if (!w.getGlobalVisibleRect(chat)) {
            return false;
        }
        Region seen = new Region(chat);
        Rect scratch = new Rect();
        removeOpaqueCovers(w, seen, chat, scratch);
        return 2 * area(seen, scratch) >= (long) width * height;
    }

    /**
     * Takes out of {@code seen} what views drawn above {@code view} in the same window hide: the
     * siblings of the view and of each of its parents that their parent draws after it (later in
     * its drawing order, or raised above it), and their children. A view hides what is under it
     * when it is shown, not faded below one half and opaque (an opaque background, or a view that
     * draws itself opaque). Rounded, see-through and custom-drawn covers are not detected; the
     * class documentation tells apps what to do.
     */
    private static void removeOpaqueCovers(View view, Region seen, Rect chat, Rect scratch) {
        View child = view;
        ViewParent parent = view.getParent();
        while (parent instanceof ViewGroup && !seen.isEmpty()) {
            ViewGroup group = (ViewGroup) parent;
            int count = group.getChildCount();
            int[] drawn = drawingPositions(group, count);
            int index = group.indexOfChild(child);
            float z = child.getZ();
            for (int i = 0; i < count && index >= 0; i++) {
                View sibling = group.getChildAt(i);
                float siblingZ = sibling.getZ();
                if (sibling != child && (siblingZ > z || (siblingZ == z && drawn[i] > drawn[index]))) {
                    removeCovers(sibling, 1f, seen, chat, scratch);
                }
            }
            child = group;
            parent = group.getParent();
        }
    }

    /**
     * For each child of {@code group}, by index, its place in the order the group draws its
     * children (Android then draws a child raised higher, by Z, after the others). That is the
     * child's index, unless the group sets its own order: Android tells that from Android 10 on,
     * through {@link ViewGroup#getChildDrawingOrder(int)}. On older versions, or when the group
     * gives no proper order, the index is used.
     */
    private static int[] drawingPositions(ViewGroup group, int count) {
        int[] byIndex = new int[count];
        for (int i = 0; i < count; i++) {
            byIndex[i] = i;
        }
        if (Build.VERSION.SDK_INT < 29 || count < 2) {
            return byIndex;
        }
        int[] custom = new int[count];
        boolean[] placed = new boolean[count];
        try {
            for (int position = 0; position < count; position++) {
                int index = group.getChildDrawingOrder(position);
                if (index < 0 || index >= count || placed[index]) {
                    return byIndex; // not an order of these children
                }
                placed[index] = true;
                custom[index] = position;
            }
        } catch (RuntimeException e) {
            return byIndex; // a group that only answers while its own order is on
        }
        return custom;
    }

    private static void removeCovers(View v, float alphaAbove, Region seen, Rect chat, Rect scratch) {
        if (v.getVisibility() != VISIBLE || seen.isEmpty()) {
            return;
        }
        float alpha = alphaAbove * drawnAlpha(v);
        if (alpha < MIN_ACTIVE_ALPHA) {
            return; // the chat shows through it
        }
        boolean onScreen = v.getGlobalVisibleRect(scratch);
        if (drawsInsideItsBounds(v) && (!onScreen || !Rect.intersects(scratch, chat))) {
            return; // nothing of it, or of its children, is drawn over the chat
        }
        Drawable background = v.getBackground();
        boolean opaque = v.isOpaque() || (background != null && background.getOpacity() == PixelFormat.OPAQUE);
        if (opaque) {
            if (onScreen) {
                seen.op(scratch, Region.Op.DIFFERENCE);
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                removeCovers(g.getChildAt(i), alpha, seen, chat, scratch);
            }
        }
    }

    /**
     * True when no cover can come from {@code v} outside its on-screen rect: it has no children
     * (the check uses its rect alone), or its parent clips it to its bounds ({@code clipChildren},
     * on by default), and with it all its children. A parent with {@code clipChildren} off lets
     * the children of its children draw anywhere.
     */
    private static boolean drawsInsideItsBounds(View v) {
        ViewParent parent = v.getParent();
        return !(v instanceof ViewGroup) || (parent instanceof ViewGroup && ((ViewGroup) parent).getClipChildren());
    }

    private static long area(Region region, Rect scratch) {
        long sum = 0;
        RegionIterator parts = new RegionIterator(region);
        while (parts.next(scratch)) {
            sum += (long) scratch.width() * scratch.height();
        }
        return sum;
    }

    /** True when {@code url} is a chat page with another slug than the chat shown here. */
    boolean isOtherChat(String url) {
        String slug = LinkPolicy.chatSlug(url);
        if (slug == null) {
            return false;
        }
        WebView w = webView;
        String pageSlug = w != null ? LinkPolicy.chatSlug(w.getUrl()) : null;
        String loadedSlug = LinkPolicy.chatSlug(address);
        if (pageSlug == null && loadedSlug == null) {
            return false; // no chat shown yet, so there is nothing to be "other" than
        }
        return !slug.equals(pageSlug) && !slug.equals(loadedSlug);
    }

    /**
     * A main-frame navigation away from the chat page that follows recent user activation
     * (Android's gesture flag). The flag can stay set for a short while after a tap, so the
     * one-second gate bounds how often this can open anything.
     */
    void openLinkOutside(String url) {
        // Checked before the gate, so a refused link never uses up the one-second window. The
        // visibility checks run only when the window is open, so at most once a second.
        if (LinkPolicy.canOpenOutside(url) && !gate.throttled() && gate.tryAcquire(canAct())) {
            openOutside(url);
        }
    }

    /** The bridge's main-thread step: act on a card message from the page. */
    void deliver(String json) {
        WebView w = webView;
        if (w == null || !LinkPolicy.isChatPage(w.getUrl())) {
            return;
        }
        CardMessage message = CardMessage.parse(json);
        if (message == null || gate.throttled() || !gate.tryAcquire(canAct())) {
            return;
        }
        boolean handled = false;
        AolaCardTapListener listener = AolaChat.cardTapListener();
        if (listener != null) {
            try {
                handled = listener.onCardTap(getContext(), new AolaCard(message));
            } catch (Exception e) {
                // Includes checked exceptions that Kotlin code can throw without declaring them.
                handled = false; // a bug in the app's listener must not take the chat down
            }
        }
        if (!handled) {
            openOutside(message.url);
        }
    }

    /**
     * Hands an already checked address to another app. Never throws. An address your own app
     * would open (one of its App Links, say) is dropped: the page must not start your app's own
     * screens with its parameters and your app as the sender. Card taps reach the listener, which
     * is where the app routes its own links.
     */
    private void openOutside(String url) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        Context context = getContext();
        if (opensThisApp(context, intent)) {
            return;
        }
        if (AolaChat.activityOf(context) == null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            // No app can open it, or the one that could refuses us: nothing to do.
        }
    }

    /**
     * True when one of the activities that could take {@code intent} belongs to this app, or when
     * that can't be found out. The app's own activities are always visible to it, so no
     * {@code <queries>} entry is needed.
     */
    @SuppressLint("QueryPermissionsNeeded")
    @SuppressWarnings("deprecation") // the int flags form works on every version
    private static boolean opensThisApp(Context context, Intent intent) {
        List<ResolveInfo> matches;
        try {
            matches = context.getPackageManager().queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY);
        } catch (RuntimeException e) {
            return true;
        }
        String own = context.getPackageName();
        for (ResolveInfo match : matches) {
            if (match.activityInfo != null && own.equals(match.activityInfo.packageName)) {
                return true;
            }
        }
        return false;
    }

    // Package-private, for tests.

    WebView webView() {
        return webView;
    }

    boolean isShowingRetry() {
        return retry.getVisibility() == VISIBLE;
    }

    View retryView() {
        return retry;
    }

    /**
     * The object the page calls as {@code window.AolaAndroid}. It runs on a WebView thread, holds
     * the view only weakly, and does nothing itself: it hands the text to the main thread, where
     * {@link #deliver} checks it. A message carries the page counter of the moment it was sent, so
     * one sent before a switch ended (by the old page) is dropped.
     */
    private static final class Bridge {
        private final WeakReference<AolaChatView> owner;
        private final Handler main = new Handler(Looper.getMainLooper());

        Bridge(AolaChatView view) {
            owner = new WeakReference<>(view);
        }

        @JavascriptInterface
        public void postMessage(final String message) {
            AolaChatView view = owner.get();
            if (view == null || message == null || message.length() > CardMessage.MAX_RAW) {
                return;
            }
            if (view.waitingMessages.incrementAndGet() > MAX_WAITING_MESSAGES) {
                view.waitingMessages.decrementAndGet();
                return; // the page is flooding; keep the main thread free
            }
            final int sentOnPage = view.page;
            main.post(new Runnable() {
                @Override
                public void run() {
                    AolaChatView v = owner.get();
                    if (v == null) {
                        return;
                    }
                    v.waitingMessages.decrementAndGet();
                    if (v.page == sentOnPage) {
                        v.deliver(message);
                    }
                }
            });
        }
    }
}
