package ai.aola.chat;

import android.graphics.Bitmap;
import android.net.http.SslError;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * Test-only wrapper around the library's own WebViewClient. Every call goes to the library
 * unchanged, so its policy makes every decision; subclasses only see what the library answered
 * for each request, and may answer a request the library let through.
 */
@SuppressWarnings("deprecation")
abstract class ForwardingClient extends WebViewClient {
    final WebViewClient library;

    ForwardingClient(WebViewClient library) {
        this.library = library;
    }

    /**
     * Called for every request after the library. {@code fromLibrary} is the library's answer
     * (null: let through). The return value is what the WebView gets.
     */
    abstract WebResourceResponse afterLibrary(WebResourceRequest request, WebResourceResponse fromLibrary);

    @Override
    public final WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        return afterLibrary(request, library.shouldInterceptRequest(view, request));
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        return library.shouldOverrideUrlLoading(view, request);
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, String url) {
        return library.shouldOverrideUrlLoading(view, url);
    }

    @Override
    public void onPageStarted(WebView view, String url, Bitmap favicon) {
        library.onPageStarted(view, url, favicon);
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        library.onPageFinished(view, url);
    }

    @Override
    public void onPageCommitVisible(WebView view, String url) {
        library.onPageCommitVisible(view, url);
    }

    @Override
    public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
        library.doUpdateVisitedHistory(view, url, isReload);
    }

    @Override
    public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
        library.onReceivedError(view, request, error);
    }

    @Override
    public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
        library.onReceivedError(view, errorCode, description, failingUrl);
    }

    @Override
    public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
        library.onReceivedHttpError(view, request, response);
    }

    @Override
    public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
        library.onReceivedSslError(view, handler, error);
    }

    @Override
    public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
        return library.onRenderProcessGone(view, detail);
    }
}
