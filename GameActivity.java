package local.roblox.launcher;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** Full-screen WebView that shows the game page served by the PC (http://PC:8765/play?nick=..&map=..). */
public class GameActivity extends Activity {
    private WebView web;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedError(WebView v, int code, String desc, String url) {
                String html = "<html><body style='background:#1b2838;color:#fff;font:20px sans-serif;padding:24px'>"
                        + "<h3>Не удалось открыть игру</h3><p>" + desc + "</p>"
                        + "<p>Проверьте, что сервер на ПК запущен и планшет в той же сети Wi-Fi.</p></body></html>";
                v.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
            }
        });
        web.addJavascriptInterface(new Bridge(this), "AndroidBridge");
        setContentView(web);

        String url = getIntent().getStringExtra("url");
        if (url == null || url.length() == 0) { finish(); return; }
        web.loadUrl(url);
    }

    /** Called from game.js by the "Выйти" button. Public static: WebView calls it through reflection. */
    public static final class Bridge {
        private final Activity act;
        Bridge(Activity a) { act = a; }

        @JavascriptInterface
        public void close() {
            act.runOnUiThread(new Runnable() {
                public void run() { act.finish(); }
            });
        }
    }

    @Override
    public void onBackPressed() {
        // tell the page to leave the game, then close; the server also drops idle avatars after ~8 s
        if (web != null) web.loadUrl("javascript:if(window.leaveGame)leaveGame();");
        new Handler().postDelayed(new Runnable() {
            public void run() { finish(); }
        }, 250);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (web != null) web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (web != null) { web.destroy(); web = null; }
    }
}
