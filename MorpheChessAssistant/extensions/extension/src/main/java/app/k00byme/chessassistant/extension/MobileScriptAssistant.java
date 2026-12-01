package app.k00byme.chessassistant.extension;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Android host for the original BEST Cheat 14.5.5 userscript.
 *
 * The script itself runs in a transparent WebView. This adapter supplies the
 * native Chess.com board FEN, player orientation, clocks and move input.
 * The WebView is click-through outside the script's own UI rectangles.
 */
public final class MobileScriptAssistant {
    private static final String TAG = "ChessAssistant.Script";
    private static final String BOARD_V2 = "com.chess.chessboard.v2.ChessBoardView";
    private static final String BOARD_V1 = "com.chess.chessboard.view.ChessBoardView";
    private static final String ASSET_PAGE = "file:///android_asset/chess-assistant/index.html";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<Activity, Session> SESSIONS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private MobileScriptAssistant() {}

    public static void install(Activity activity) {
        if (activity == null) return;
        MAIN.post(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            synchronized (SESSIONS) {
                Session current = SESSIONS.get(activity);
                if (current != null && !current.closed) return;
                Session session = new Session(activity);
                SESSIONS.put(activity, session);
                session.start();
            }
        });
    }

    public static void uninstall(Activity activity) {
        if (activity == null) return;
        MAIN.post(() -> {
            Session session;
            synchronized (SESSIONS) {
                session = SESSIONS.remove(activity);
            }
            if (session != null) session.close();
        });
    }

    private static final class Session {
        private final WeakReference<Activity> activityRef;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final ExecutorService httpExecutor = Executors.newFixedThreadPool(3, runnable -> {
            Thread thread = new Thread(runnable, "ChessAssistant-HTTP");
            thread.setDaemon(true);
            return thread;
        });
        private final ConcurrentHashMap<String, HttpURLConnection> requests = new ConcurrentHashMap<>();
        private final List<RectF> touchRegions = new ArrayList<>();
        private final Bridge bridge = new Bridge(this);

        private ViewGroup content;
        private FrameLayout host;
        private PassThroughWebView webView;
        private TextView bubble;
        private View board;
        private volatile String snapshotJson = "{\"fen\":null}";
        private String lastSnapshotKey = "";
        private volatile String lastFen = "";
        private volatile int lastPlayingAs = 1;
        private boolean pageReady;
        private boolean menuOpen;
        private boolean closed;
        private boolean bubbleMoved;
        private float bubbleDownX;
        private float bubbleDownY;
        private int bubbleStartLeft;
        private int bubbleStartTop;
        private int bubbleSizePx;

        private final Runnable pollRunnable = new Runnable() {
            @Override public void run() {
                if (closed) return;
                Activity activity = activityRef.get();
                if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
                    close();
                    return;
                }
                refreshSnapshot();
                handler.postDelayed(this, 120L);
            }
        };

        Session(Activity activity) {
            activityRef = new WeakReference<>(activity);
        }

        void start() {
            Activity activity = activityRef.get();
            if (activity == null) return;
            View root = activity.findViewById(android.R.id.content);
            if (!(root instanceof ViewGroup)) {
                Log.w(TAG, "Android content root is not a ViewGroup");
                return;
            }
            content = (ViewGroup) root;

            host = new FrameLayout(activity);
            host.setClipChildren(false);
            host.setClipToPadding(false);
            host.setClickable(false);
            host.setFocusable(false);
            host.setBackgroundColor(Color.TRANSPARENT);
            content.addView(host, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));

            webView = new PassThroughWebView(activity, this);
            webView.setBackgroundColor(Color.TRANSPARENT);
            webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            webView.setVerticalScrollBarEnabled(false);
            webView.setHorizontalScrollBarEnabled(false);
            webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
            WebSettings settings = webView.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setDatabaseEnabled(true);
            settings.setAllowFileAccess(true);
            settings.setAllowContentAccess(false);
            settings.setAllowFileAccessFromFileURLs(true);
            settings.setAllowUniversalAccessFromFileURLs(true);
            settings.setSupportZoom(false);
            settings.setBuiltInZoomControls(false);
            settings.setDisplayZoomControls(false);
            settings.setJavaScriptCanOpenWindowsAutomatically(false);
            settings.setLoadsImagesAutomatically(true);
            settings.setMediaPlaybackRequiresUserGesture(true);
            if (Build.VERSION.SDK_INT >= 21) {
                settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            }
            webView.addJavascriptInterface(bridge, "AndroidChessBridge");
            webView.setWebChromeClient(new WebChromeClient() {
                @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage message) {
                    Log.d(TAG, "JS " + message.message() + " (" + message.lineNumber() + ")");
                    return true;
                }
            });
            webView.setWebViewClient(new WebViewClient() {
                @Override public void onPageFinished(WebView view, String url) {
                    pageReady = true;
                    pushSnapshot(true);
                    view.evaluateJavascript(
                            "if(window.__nativeSyncMenuState)window.__nativeSyncMenuState();",
                            null
                    );
                }
                @Override public void onReceivedError(WebView view, WebResourceRequest request,
                                                      WebResourceError error) {
                    if (request != null && request.isForMainFrame()) {
                        Log.e(TAG, "WebView load error: " + error);
                    }
                }
            });
            host.addView(webView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));

            createBubble(activity);
            handler.post(pollRunnable);
            webView.loadUrl(ASSET_PAGE);
        }

        private void createBubble(Activity activity) {
            bubble = new TextView(activity);
            bubble.setText("♞");
            bubble.setTextColor(Color.WHITE);
            bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 27);
            bubble.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            bubble.setGravity(Gravity.CENTER);
            bubble.setContentDescription("Abrir Chess Assistant");
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(Color.rgb(25, 32, 43));
            bg.setStroke(dp(2), Color.rgb(67, 137, 225));
            bubble.setBackground(bg);
            bubble.setElevation(dp(8));
            bubbleSizePx = dp(54);

            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    bubbleSizePx, bubbleSizePx, Gravity.BOTTOM | Gravity.RIGHT
            );
            params.rightMargin = dp(18);
            params.bottomMargin = dp(24);
            SharedPreferences prefs = activity.getSharedPreferences("chess_assistant_mobile", Context.MODE_PRIVATE);
            int savedX = prefs.getInt("bubble_x", Integer.MIN_VALUE);
            int savedY = prefs.getInt("bubble_y", Integer.MIN_VALUE);
            if (savedX != Integer.MIN_VALUE && savedY != Integer.MIN_VALUE) {
                params.gravity = Gravity.TOP | Gravity.LEFT;
                params.leftMargin = savedX;
                params.topMargin = savedY;
                params.rightMargin = 0;
                params.bottomMargin = 0;
            }
            host.addView(bubble, params);
            bubble.setOnTouchListener((view, event) -> handleBubbleTouch(view, event));
            bubble.setVisibility(menuOpen ? View.GONE : View.VISIBLE);
        }

        private boolean handleBubbleTouch(View view, MotionEvent event) {
            if (host == null || bubble == null) return false;
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) bubble.getLayoutParams();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    bubbleDownX = event.getRawX();
                    bubbleDownY = event.getRawY();
                    bubbleStartLeft = bubble.getLeft();
                    bubbleStartTop = bubble.getTop();
                    bubbleMoved = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = event.getRawX() - bubbleDownX;
                    float dy = event.getRawY() - bubbleDownY;
                    if (Math.hypot(dx, dy) > dp(7)) bubbleMoved = true;
                    if (!bubbleMoved) return true;
                    int[] hostLocation = new int[2];
                    host.getLocationOnScreen(hostLocation);
                    int x = bubbleStartLeft + Math.round(dx);
                    int y = bubbleStartTop + Math.round(dy);
                    int maxX = Math.max(0, host.getWidth() - bubbleSizePx);
                    int maxY = Math.max(0, host.getHeight() - bubbleSizePx);
                    x = Math.max(0, Math.min(maxX, x));
                    y = Math.max(0, Math.min(maxY, y));
                    params.gravity = Gravity.TOP | Gravity.LEFT;
                    params.leftMargin = x;
                    params.topMargin = y;
                    params.rightMargin = 0;
                    params.bottomMargin = 0;
                    bubble.setLayoutParams(params);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (bubbleMoved) {
                        Activity activity = activityRef.get();
                        if (activity != null) {
                            activity.getSharedPreferences("chess_assistant_mobile", Context.MODE_PRIVATE)
                                    .edit().putInt("bubble_x", params.leftMargin)
                                    .putInt("bubble_y", params.topMargin).apply();
                        }
                    } else {
                        openPanel();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    return true;
                default:
                    return true;
            }
        }

        private int dp(int value) {
            Activity activity = activityRef.get();
            if (activity == null) return value;
            return Math.round(value * activity.getResources().getDisplayMetrics().density);
        }

        private void refreshSnapshot() {
            Activity activity = activityRef.get();
            if (activity == null || content == null || closed) return;

            if (board == null || board.getParent() == null || board.getWidth() <= 0 || board.getHeight() <= 0) {
                board = findBoard(content);
            }
            if (board == null || !board.isShown() || board.getWidth() <= 0 || board.getHeight() <= 0) {
                return;
            }

            String fen = readFen(board);
            if (!isFen(fen)) return;
            boolean flipped = isBoardFlipped(board);
            Boolean playerWhite = readPlayerWhite(activity, board);
            String activityName = activity.getClass().getName();
            boolean analysisOnly = activityName.contains("StandaloneAnalysisActivityV2");
            if (analysisOnly) {
                playerWhite = "w".equals(fen.split("\\s+")[1]);
            }
            if (playerWhite == null) playerWhite = !flipped;
            int playingAs = playerWhite ? 1 : 2;
            boolean gameOver = isGameOver(activity, board);

            int[] boardLocation = new int[2];
            int[] webLocation = new int[2];
            board.getLocationOnScreen(boardLocation);
            if (webView != null) webView.getLocationOnScreen(webLocation);
            float density = activity.getResources().getDisplayMetrics().density;
            float boardLeft = (boardLocation[0] - webLocation[0]) / density;
            float boardTop = (boardLocation[1] - webLocation[1]) / density;
            float boardWidth = board.getWidth() / density;
            float boardHeight = board.getHeight() / density;

            JSONObject snapshot = new JSONObject();
            try {
                snapshot.put("fen", fen);
                snapshot.put("turn", fen.split("\\s+")[1]);
                snapshot.put("playingAs", playingAs);
                snapshot.put("flipped", flipped);
                snapshot.put("playing", !gameOver && !analysisOnly);
                snapshot.put("gameOver", gameOver);
                snapshot.put("boardLeft", boardLeft);
                snapshot.put("boardTop", boardTop);
                snapshot.put("boardWidth", boardWidth);
                snapshot.put("boardHeight", boardHeight);
                long[] clocks = readClocks(content, flipped);
                snapshot.put("clockWhite", clocks == null ? JSONObject.NULL : clocks[0]);
                snapshot.put("clockBlack", clocks == null ? JSONObject.NULL : clocks[1]);
                snapshot.put("incrementMs", 0);
            } catch (JSONException ignored) {
                return;
            }

            String value = snapshot.toString();
            String key = value;
            if (!key.equals(lastSnapshotKey)) {
                lastSnapshotKey = key;
                lastFen = fen;
                snapshotJson = value;
                pushSnapshot(false);
            }
        }

        private void pushSnapshot(boolean force) {
            if (!pageReady || webView == null || closed) return;
            String json = snapshotJson;
            webView.evaluateJavascript(
                    "if(window.__nativeSetSnapshot)window.__nativeSetSnapshot(" + json + ");",
                    null
            );
        }

        private void setMenuOpen(boolean open) {
            menuOpen = open;
            if (bubble != null) bubble.setVisibility(open ? View.GONE : View.VISIBLE);
        }

        private boolean requestMove(String move) {
            if (closed || move == null
                    || !move.toLowerCase(Locale.US).matches("^[a-h][1-8][a-h][1-8][qrbn]?$")) {
                return false;
            }
            final String expectedFen = lastFen;
            if (!isFen(expectedFen)) return false;
            String[] fields = expectedFen.trim().split("\\s+");
            if (("w".equals(fields[1])) != (lastPlayingAs == 1)) return false;

            handler.post(() -> {
                if (closed) return;
                View target = board;
                Activity activity = activityRef.get();
                if (target == null || activity == null || !target.isShown()
                        || !expectedFen.equals(readFen(target))) return;
                boolean flipped = isBoardFlipped(target);
                float[] from = squareCenter(target, move.substring(0, 2), flipped);
                float[] to = squareCenter(target, move.substring(2, 4), flipped);
                if (from == null || to == null) return;

                final float fromX = from[0], fromY = from[1], toX = to[0], toY = to[1];
                dispatchTap(target, fromX, fromY);
                handler.postDelayed(() -> {
                    if (closed || target != board || !target.isShown()
                            || !expectedFen.equals(readFen(target))) return;
                    dispatchTap(target, toX, toY);
                    if (move.length() == 5) {
                        Toast.makeText(activity,
                                "Selecione a peça de promoção no tabuleiro.",
                                Toast.LENGTH_SHORT).show();
                    }
                }, 150L);
            });
            return true;
        }

        private float[] squareCenter(View target, String square, boolean flipped) {
            if (target == null || square == null || square.length() != 2) return null;
            char fileChar = square.charAt(0), rankChar = square.charAt(1);
            if (fileChar < 'a' || fileChar > 'h' || rankChar < '1' || rankChar > '8') return null;
            float size = Math.min(target.getWidth(), target.getHeight());
            if (size <= 0f) return null;
            float cell = size / 8f;
            int file = fileChar - 'a';
            int rank = rankChar - '1';
            int column = flipped ? 7 - file : file;
            int row = flipped ? rank : 7 - rank;
            float left = (target.getWidth() - size) / 2f;
            float top = (target.getHeight() - size) / 2f;
            return new float[]{left + (column + 0.5f) * cell, top + (row + 0.5f) * cell};
        }

        private void dispatchTap(View target, float x, float y) {
            long downTime = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(downTime, downTime,
                    MotionEvent.ACTION_DOWN, x, y, 0);
            try {
                target.dispatchTouchEvent(down);
            } finally {
                down.recycle();
            }
            handler.postDelayed(() -> {
                if (closed || target != board || !target.isShown()) return;
                long upTime = SystemClock.uptimeMillis();
                MotionEvent up = MotionEvent.obtain(downTime, upTime,
                        MotionEvent.ACTION_UP, x, y, 0);
                try {
                    target.dispatchTouchEvent(up);
                } finally {
                    up.recycle();
                }
            }, 55L);
        }

        private void openPanel() {
            if (closed || webView == null) return;
            setMenuOpen(true);
            webView.post(() -> webView.evaluateJavascript(
                    "if(window.__nativeOpenPanel)window.__nativeOpenPanel();",
                    null
            ));
        }

        private boolean updateTouchRegions(String json) {
            ArrayList<RectF> next = new ArrayList<>();
            Activity activity = activityRef.get();
            if (activity == null) return false;
            float density = activity.getResources().getDisplayMetrics().density;
            try {
                JSONArray array = new JSONArray(json);
                for (int i = 0; i < array.length(); i++) {
                    JSONObject item = array.optJSONObject(i);
                    if (item == null) continue;
                    float left = (float) item.optDouble("left", 0.0) * density;
                    float top = (float) item.optDouble("top", 0.0) * density;
                    float right = (float) item.optDouble("right", 0.0) * density;
                    float bottom = (float) item.optDouble("bottom", 0.0) * density;
                    if (right > left && bottom > top) next.add(new RectF(left, top, right, bottom));
                }
            } catch (JSONException error) {
                Log.w(TAG, "Invalid touch regions", error);
            }
            synchronized (touchRegions) {
                touchRegions.clear();
                touchRegions.addAll(next);
            }
            return true;
        }

        private boolean isTouchInside(float x, float y) {
            synchronized (touchRegions) {
                for (RectF rect : touchRegions) {
                    if (rect.contains(x, y)) return true;
                }
            }
            return false;
        }

        private void httpRequest(String id, String method, String url, String headersJson,
                                 String body, int requestedTimeout) {
            if (closed) return;
            httpExecutor.execute(() -> {
                HttpURLConnection connection = null;
                try {
                    URL parsed = new URL(url);
                    if (!"https".equalsIgnoreCase(parsed.getProtocol())) {
                        throw new IllegalArgumentException("Only HTTPS requests are allowed");
                    }
                    connection = (HttpURLConnection) parsed.openConnection();
                    int timeout = Math.max(1500, Math.min(240000, requestedTimeout <= 0 ? 15000 : requestedTimeout));
                    connection.setConnectTimeout(Math.min(timeout, 20000));
                    connection.setReadTimeout(timeout);
                    connection.setRequestMethod(method == null ? "GET" : method.toUpperCase(Locale.US));
                    connection.setInstanceFollowRedirects(true);
                    connection.setRequestProperty("User-Agent", "ChessAssistant-Android/14.5.5");
                    connection.setRequestProperty("Accept", "*/*");
                    JSONObject headers = new JSONObject(headersJson == null ? "{}" : headersJson);
                    java.util.Iterator<String> headerKeys = headers.keys();
                    while (headerKeys.hasNext()) {
                        String key = headerKeys.next();
                        connection.setRequestProperty(key, headers.optString(key, ""));
                    }
                    if (body != null && !body.isEmpty()
                            && !"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
                        connection.setDoOutput(true);
                        byte[] data = body.getBytes(StandardCharsets.UTF_8);
                        connection.setFixedLengthStreamingMode(data.length);
                        try (java.io.OutputStream output = connection.getOutputStream()) {
                            output.write(data);
                            output.flush();
                        }
                    }
                    requests.put(id, connection);
                    int status = connection.getResponseCode();
                    InputStream input = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
                    if (input == null) input = new java.io.ByteArrayInputStream(new byte[0]);
                    ByteArrayOutputStream output = new ByteArrayOutputStream();
                    byte[] buffer = new byte[32768];
                    int count;
                    int total = 0;
                    while ((count = input.read(buffer)) != -1) {
                        if (closed || requests.get(id) != connection) throw new InterruptedException("aborted");
                        total += count;
                        if (total > 32 * 1024 * 1024) throw new IllegalStateException("HTTP response exceeded 32 MB");
                        output.write(buffer, 0, count);
                    }
                    input.close();
                    String response = new String(output.toByteArray(), StandardCharsets.UTF_8);
                    String finalUrl = connection.getURL().toString();
                    String responseHeaders = connection.getHeaderFields().toString();
                    deliverHttpResult(id, status, response, finalUrl, responseHeaders);
                } catch (InterruptedException aborted) {
                    deliverHttpAbort(id);
                } catch (Throwable error) {
                    deliverHttpResult(id, 0, error.getMessage() == null ? "Network error" : error.getMessage(), url, "");
                } finally {
                    requests.remove(id);
                    if (connection != null) connection.disconnect();
                }
            });
        }

        private void abortHttpRequest(String id) {
            HttpURLConnection connection = requests.remove(id);
            if (connection != null) connection.disconnect();
            deliverHttpAbort(id);
        }

        private void deliverHttpResult(String id, int status, String response, String finalUrl, String headers) {
            PassThroughWebView view = webView;
            if (view == null || closed) return;
            String js = "window.__nativeHttpResult&&window.__nativeHttpResult("
                    + JSONObject.quote(id) + "," + status + ","
                    + JSONObject.quote(response == null ? "" : response) + ","
                    + JSONObject.quote(finalUrl == null ? "" : finalUrl) + ","
                    + JSONObject.quote(headers == null ? "" : headers) + ");";
            MAIN.post(() -> {
                if (!closed && webView != null) webView.evaluateJavascript(js, null);
            });
        }

        private void deliverHttpAbort(String id) {
            String js = "window.__nativeHttpAbort&&window.__nativeHttpAbort(" + JSONObject.quote(id) + ");";
            MAIN.post(() -> {
                if (!closed && webView != null) webView.evaluateJavascript(js, null);
            });
        }

        private String readResourceText(String name) {
            Activity activity = activityRef.get();
            if (activity == null) return "";
            String path;
            if ("stockfish.js".equals(name) || "stockfish".equals(name)) {
                path = "chess-assistant/stockfish-19-lite-single.js";
            } else {
                return "";
            }
            try (InputStream input = activity.getAssets().open(path);
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16384];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                return output.toString("UTF-8");
            } catch (Throwable error) {
                Log.w(TAG, "Unable to load bundled resource " + path, error);
                return "";
            }
        }

        private String readResourceBase64(String name) {
            Activity activity = activityRef.get();
            if (activity == null) return "";
            if (!"stockfish-19-lite-single.wasm".equals(name)) return "";
            String path = "chess-assistant/stockfish-19-lite-single.wasm";
            try (InputStream input = activity.getAssets().open(path);
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16384];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP);
            } catch (Throwable error) {
                Log.w(TAG, "Unable to load bundled binary resource " + path, error);
                return "";
            }
        }

        private void close() {
            if (closed) return;
            closed = true;
            handler.removeCallbacks(pollRunnable);
            for (Map.Entry<String, HttpURLConnection> entry : requests.entrySet()) {
                try { entry.getValue().disconnect(); } catch (Throwable ignored) {}
            }
            requests.clear();
            httpExecutor.shutdownNow();
            if (webView != null) {
                try {
                    webView.stopLoading();
                    webView.removeJavascriptInterface("AndroidChessBridge");
                    webView.destroy();
                } catch (Throwable ignored) {}
                webView = null;
            }
            if (host != null && host.getParent() instanceof ViewGroup) {
                ((ViewGroup) host.getParent()).removeView(host);
            }
            host = null;
            bubble = null;
            board = null;
        }

        private int dpStatic(Context context, int value) {
            return Math.round(value * context.getResources().getDisplayMetrics().density);
        }
    }

    public static final class Bridge {
        private final Session session;
        Bridge(Session session) { this.session = session; }

        @JavascriptInterface public String getSnapshot() {
            return session == null ? "{\"fen\":null}" : session.snapshotJson;
        }

        @JavascriptInterface public boolean playUci(String move) {
            return session != null && session.requestMove(move);
        }

        @JavascriptInterface public void setMenuOpen(boolean open) {
            if (session == null) return;
            MAIN.post(() -> session.setMenuOpen(open));
        }

        @JavascriptInterface public void setTouchRegions(String json) {
            if (session != null && json != null) session.updateTouchRegions(json);
        }

        @JavascriptInterface public String getResourceText(String name) {
            return session == null ? "" : session.readResourceText(name);
        }

        @JavascriptInterface public String getResourceBase64(String name) {
            return session == null ? "" : session.readResourceBase64(name);
        }

        @JavascriptInterface public void httpRequest(String id, String method, String url,
                                                     String headers, String body, int timeoutMs) {
            if (session != null && id != null && url != null) {
                session.httpRequest(id, method, url, headers, body, timeoutMs);
            }
        }

        @JavascriptInterface public void abortRequest(String id) {
            if (session != null && id != null) session.abortHttpRequest(id);
        }

        @JavascriptInterface public void log(String message) {
            Log.d(TAG, message == null ? "" : message);
        }
    }

    private static final class PassThroughWebView extends WebView {
        private final Session session;
        private boolean capturedTouch;

        PassThroughWebView(Context context, Session session) {
            super(context);
            this.session = session;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                capturedTouch = session != null && session.isTouchInside(event.getX(), event.getY());
                if (!capturedTouch) return false;
            }
            if (!capturedTouch) return false;
            boolean handled = super.onTouchEvent(event);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                capturedTouch = false;
            }
            return handled || true;
        }
    }

    private static View findBoard(View view) {
        if (view == null) return null;
        String name = view.getClass().getName();
        if (BOARD_V2.equals(name) || BOARD_V1.equals(name) || name.endsWith(".ChessBoardView")) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findBoard(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String readFen(View board) {
        if (board == null) return "";
        try {
            Object position = invokeNoArg(board, "getPosition");
            String direct = invokeFen(position);
            if (isFen(direct)) return direct;
            Object nested = readField(position, "a");
            String nestedFen = invokeFen(nested);
            if (isFen(nestedFen)) return nestedFen;
        } catch (Throwable ignored) {}
        return "";
    }

    private static String invokeFen(Object position) {
        if (position == null) return "";
        String[] names = {"o", "toFen", "getFen", "getFEN", "fen"};
        for (String name : names) {
            Object value = invokeNoArg(position, name);
            if (value instanceof String && isFen((String) value)) return ((String) value).trim();
        }
        Object value = readField(position, "fen");
        return value instanceof String && isFen((String) value) ? ((String) value).trim() : "";
    }

    private static Object invokeNoArg(Object target, String name) {
        if (target == null) return null;
        try {
            Method method = target.getClass().getMethod(name);
            if (method.getParameterTypes().length == 0) {
                method.setAccessible(true);
                return method.invoke(target);
            }
        } catch (Throwable ignored) {}
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Method method = type.getDeclaredMethod(name);
                if (method.getParameterTypes().length == 0) {
                    method.setAccessible(true);
                    return method.invoke(target);
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static Object readField(Object target, String name) {
        if (target == null) return null;
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static boolean isBoardFlipped(View board) {
        if (board == null) return false;
        String[] getters = {"getFlipBoard", "isBoardFlipped", "getBoardFlipped", "getIsBoardFlipped"};
        for (String getter : getters) {
            Object value = invokeNoArg(board, getter);
            Boolean parsed = readBooleanValue(value);
            if (parsed != null) return parsed;
        }
        Object delegate = readField(board, "isBoardFlipped");
        if (delegate != null) {
            for (Method method : delegate.getClass().getMethods()) {
                if (!"getValue".equals(method.getName()) || method.getParameterTypes().length != 2) continue;
                try {
                    Object value = method.invoke(delegate, board, null);
                    Boolean parsed = readBooleanValue(value);
                    if (parsed != null) return parsed;
                } catch (Throwable ignored) {}
            }
            Boolean value = readBooleanValue(readField(delegate, "c"));
            if (value != null) return value;
        }
        return false;
    }

    private static Boolean readBooleanValue(Object value) {
        if (value instanceof Boolean) return (Boolean) value;
        for (String getter : new String[]{"getValue", "get", "isValue", "a"}) {
            Object result = invokeNoArg(value, getter);
            if (result instanceof Boolean) return (Boolean) result;
        }
        if (value != null) {
            for (Class<?> type = value.getClass(); type != null; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    try {
                        if (field.getType() == boolean.class || field.getType() == Boolean.class) {
                            field.setAccessible(true);
                            Object result = field.get(value);
                            if (result instanceof Boolean) return (Boolean) result;
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }
        return null;
    }

    private static Boolean readPlayerWhite(Activity activity, View board) {
        Boolean value = colorFromObject(activity);
        if (value != null) return value;
        value = colorFromObject(board);
        if (value != null) return value;
        return board == null ? null : !isBoardFlipped(board);
    }

    private static Boolean colorFromObject(Object target) {
        if (target == null) return null;
        String[] getters = {
                "getPlayerColor", "getUserColor", "getMyColor", "getPlayerSide",
                "getUserSide", "getPlayingColor", "getCurrentPlayerColor"
        };
        for (String getter : getters) {
            Boolean value = parsePlayerColor(invokeNoArg(target, getter));
            if (value != null) return value;
        }
        for (String getter : new String[]{"isWhitePlayer", "isPlayerWhite", "getIsWhitePlayer", "isWhiteSide"}) {
            Object value = invokeNoArg(target, getter);
            if (value instanceof Boolean) return (Boolean) value;
        }
        for (String getter : new String[]{"isBlackPlayer", "isPlayerBlack", "getIsBlackPlayer", "isBlackSide"}) {
            Object value = invokeNoArg(target, getter);
            if (value instanceof Boolean) return !((Boolean) value);
        }
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                String name = field.getName().toLowerCase(Locale.US);
                if (!(name.contains("playercolor") || name.contains("usercolor")
                        || name.contains("mycolor") || name.contains("playerside")
                        || name.contains("userside") || name.equals("iswhiteplayer")
                        || name.equals("isblackplayer"))) continue;
                try {
                    field.setAccessible(true);
                    Object raw = field.get(target);
                    if (raw instanceof Boolean && name.contains("white")) return (Boolean) raw;
                    if (raw instanceof Boolean && name.contains("black")) return !((Boolean) raw);
                    Boolean parsed = parsePlayerColor(raw);
                    if (parsed != null) return parsed;
                } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    private static Boolean parsePlayerColor(Object value) {
        if (value == null) return null;
        String text = String.valueOf(value).trim().toLowerCase(Locale.US);
        if ("white".equals(text) || "w".equals(text) || "light".equals(text) || text.endsWith(".white")) {
            return true;
        }
        if ("black".equals(text) || "b".equals(text) || "dark".equals(text) || text.endsWith(".black")) {
            return false;
        }
        return null;
    }

    private static boolean isGameOver(Activity activity, View board) {
        for (String name : new String[]{"isGameOver", "getIsGameOver", "isFinished", "isGameFinished", "hasEnded"}) {
            Object value = invokeNoArg(activity, name);
            if (value instanceof Boolean && (Boolean) value) return true;
            value = invokeNoArg(board, name);
            if (value instanceof Boolean && (Boolean) value) return true;
        }
        return false;
    }

    private static long[] readClocks(View root, boolean flipped) {
        ArrayList<ClockView> clocks = new ArrayList<>();
        collectClocks(root, clocks);
        if (clocks.size() < 2) return null;
        Collections.sort(clocks, (a, b) -> Float.compare(a.top, b.top));
        Long top = parseClock(clocks.get(0).text);
        Long bottom = parseClock(clocks.get(clocks.size() - 1).text);
        if (top == null || bottom == null) return null;
        boolean whiteAtBottom = !flipped;
        return whiteAtBottom ? new long[]{bottom, top} : new long[]{top, bottom};
    }

    private static final class ClockView {
        final String text;
        final float top;
        ClockView(String text, float top) { this.text = text; this.top = top; }
    }

    private static void collectClocks(View view, List<ClockView> out) {
        if (view == null || !view.isShown()) return;
        if (view instanceof TextView) {
            String text = ((TextView) view).getText() == null ? "" : ((TextView) view).getText().toString().trim();
            if (parseClock(text) != null) {
                int[] location = new int[2];
                view.getLocationOnScreen(location);
                out.add(new ClockView(text, location[1]));
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collectClocks(group.getChildAt(i), out);
        }
    }

    private static Long parseClock(String text) {
        if (text == null) return null;
        Matcher matcher = Pattern.compile("^(?:(\\d+):)?(\\d{1,2}):(\\d{2}(?:\\.\\d+)?)$").matcher(text.replaceAll("\\s+", ""));
        if (matcher.matches()) {
            long hours = matcher.group(1) == null ? 0 : Long.parseLong(matcher.group(1));
            long minutes = Long.parseLong(matcher.group(2));
            double seconds = Double.parseDouble(matcher.group(3));
            return Math.max(100L, Math.round((hours * 3600L + minutes * 60L + seconds) * 1000.0));
        }
        Matcher seconds = Pattern.compile("^\\d{1,2}\\.\\d$").matcher(text.trim());
        if (seconds.matches()) return Math.max(100L, Math.round(Double.parseDouble(text.trim()) * 1000.0));
        return null;
    }

    private static boolean isFen(String fen) {
        if (fen == null || fen.length() > 120) return false;
        String[] fields = fen.trim().split("\\s+");
        return fields.length == 6 && fields[1].matches("[wb]")
                && fields[2].matches("(-|[KQkq]+)")
                && fields[3].matches("(-|[a-h][36])")
                && fields[0].matches("[rnbqkpRNBQKP1-8/]+")
                && fields[4].matches("\\d+") && fields[5].matches("\\d+");
    }
}
