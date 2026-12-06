package local.roblox.launcher;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.net.VpnService;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private static final int REQ_VPN = 1;
    private static final String ROBLOX_PKG = "com.roblox.client";

    private Prefs prefs;
    private EditText ipInput, portInput, nickInput;
    private TextView status, playersView, vpnState;
    private Spinner mapSpinner;
    private Button connectBtn, playBtn, vpnBtn;
    private ArrayAdapter<String> mapAdapter;
    private final List<String> mapNames = new ArrayList<String>();

    private volatile boolean connected = false;
    private volatile String base = "";
    private volatile String nick = "";
    private Thread beat;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);

        root.addView(label("Адрес ПК с сервером"));
        ipInput = field(prefs.host(), InputType.TYPE_CLASS_TEXT);
        portInput = field(prefs.port(), InputType.TYPE_CLASS_NUMBER);
        root.addView(ipInput);
        root.addView(label("Порт лобби"));
        root.addView(portInput);
        root.addView(label("Ник (A-Z, a-z, 0-9, _; до 20 символов)"));
        nickInput = field(prefs.nick(), InputType.TYPE_CLASS_TEXT);
        root.addView(nickInput);

        connectBtn = button("Подключиться", new View.OnClickListener() {
            public void onClick(View v) { onConnectClicked(); }
        });
        root.addView(connectBtn);
        status = label("Не подключено");
        root.addView(status);

        root.addView(label("Игроки на сервере:"));
        playersView = label("-");
        root.addView(playersView);

        root.addView(label("Карта:"));
        mapSpinner = new Spinner(this);
        mapAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, mapNames);
        mapAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mapSpinner.setAdapter(mapAdapter);
        root.addView(mapSpinner);

        playBtn = button("Играть", new View.OnClickListener() {
            public void onClick(View v) { onPlayClicked(); }
        });
        playBtn.setEnabled(false);
        root.addView(playBtn);

        root.addView(button("Запустить оригинальный клиент Roblox (только диагностика)", new View.OnClickListener() {
            public void onClick(View v) { startRoblox(); }
        }));

        root.addView(label("Перенаправление DNS (VPN) нужно только для эксперимента с оригинальным клиентом Roblox, для игры оно не требуется"));
        vpnState = label("");
        root.addView(vpnState);
        vpnBtn = button("Включить/выключить перенаправление", new View.OnClickListener() {
            public void onClick(View v) { onVpnClicked(); }
        });
        root.addView(vpnBtn);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);
        refreshVpnLabel();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshVpnLabel();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (connected) releaseAsync();
    }

    // ---------- UI helpers
    private TextView label(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(16);
        v.setPadding(0, 12, 0, 4);
        return v;
    }

    private EditText field(String text, int type) {
        EditText e = new EditText(this);
        e.setText(text);
        e.setSingleLine(true);
        e.setInputType(type);
        return e;
    }

    private Button button(String t, View.OnClickListener l) {
        Button x = new Button(this);
        x.setText(t);
        x.setOnClickListener(l);
        return x;
    }

    private void setStatus(final String s) {
        runOnUiThread(new Runnable() {
            public void run() { status.setText(s); }
        });
    }

    private void refreshVpnLabel() {
        vpnState.setText(DnsVpnService.running ? "Перенаправление ВКЛЮЧЕНО" : "Перенаправление выключено");
    }

    // ---------- connect / disconnect
    private void onConnectClicked() {
        if (connected) {
            disconnect("Отключено");
            return;
        }
        final String host = ipInput.getText().toString().trim();
        final String port = portInput.getText().toString().trim();
        final String n = nickInput.getText().toString().trim();
        if (host.length() == 0 || port.length() == 0) { setStatus("Укажите адрес и порт"); return; }
        if (!n.matches("[A-Za-z0-9_]{1,20}")) { setStatus("Ник: 1-20 символов, только A-Z a-z 0-9 _"); return; }
        prefs.save(host, port, n, prefs.map());
        connectBtn.setEnabled(false);
        setStatus("Подключение к " + host + ":" + port + " ...");
        final String b = "http://" + host + ":" + port;
        new Thread(new Runnable() {
            public void run() { doConnect(b, n); }
        }).start();
    }

    private void doConnect(String b, String n) {
        try {
            Api.Res st = Api.call("GET", b, "/api/status", null);
            if (st.code != 200) { fail("Сервер ответил HTTP " + st.code); return; }
            Api.Res cl = Api.call("POST", b, "/api/claim", Api.obj("nickname", n));
            if (cl.code != 200) {
                String m = cl.json.optString("message", cl.json.optString("error", "HTTP " + cl.code));
                fail(m);
                return;
            }
            base = b;
            nick = n;
            connected = true;
            loadMaps();
            runOnUiThread(new Runnable() {
                public void run() {
                    connectBtn.setText("Отключиться");
                    connectBtn.setEnabled(true);
                    playBtn.setEnabled(true);
                }
            });
            setStatus("Подключено как " + n + " (сервер " + b + ")");
            startBeat();
        } catch (IOException e) {
            fail("Нет связи с сервером: " + e.getMessage());
        }
    }

    private void fail(final String msg) {
        runOnUiThread(new Runnable() {
            public void run() { connectBtn.setEnabled(true); }
        });
        setStatus(msg);
    }

    private void loadMaps() throws IOException {
        Api.Res r = Api.call("GET", base, "/api/maps", null);
        JSONArray arr = r.json.optJSONArray("maps");
        final List<String> names = new ArrayList<String>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject m = arr.optJSONObject(i);
                if (m != null) names.add(m.optString("name"));
            }
        }
        final String saved = prefs.map();
        runOnUiThread(new Runnable() {
            public void run() {
                mapNames.clear();
                mapNames.addAll(names);
                mapAdapter.notifyDataSetChanged();
                int idx = mapNames.indexOf(saved);
                if (idx >= 0) mapSpinner.setSelection(idx);
            }
        });
        if (names.isEmpty()) setStatus("На сервере нет карт (папка Maps)");
    }

    private void startBeat() {
        beat = new Thread(new Runnable() {
            public void run() {
                int fails = 0;
                while (connected) {
                    try {
                        Api.Res hb = Api.call("POST", base, "/api/heartbeat", Api.obj("nickname", nick));
                        if (hb.code == 404) {
                            disconnect("Сервер освободил ваш ник (таймаут). Подключитесь снова.");
                            return;
                        }
                        fails = 0;
                        showPlayers(Api.call("GET", base, "/api/players", null).json);
                    } catch (IOException e) {
                        fails++;
                        setStatus("Нет связи с сервером (попытка " + fails + ")");
                    }
                    try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
                }
            }
        });
        beat.start();
    }

    private void showPlayers(JSONObject j) {
        JSONArray arr = j.optJSONArray("players");
        final StringBuilder sb = new StringBuilder();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.optJSONObject(i);
                if (p == null) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(p.optString("nickname"));
                String m = p.optString("map", "");
                if (m.length() > 0 && !"null".equals(m)) sb.append("  (").append(m).append(')');
            }
        }
        final String text = sb.length() == 0 ? "-" : sb.toString();
        runOnUiThread(new Runnable() {
            public void run() { playersView.setText(text); }
        });
    }

    private void disconnect(final String msg) {
        connected = false;
        releaseAsync();
        runOnUiThread(new Runnable() {
            public void run() {
                connectBtn.setText("Подключиться");
                connectBtn.setEnabled(true);
                playBtn.setEnabled(false);
                playersView.setText("-");
            }
        });
        setStatus(msg);
    }

    private void releaseAsync() {
        final String b = base, n = nick;
        new Thread(new Runnable() {
            public void run() {
                try { Api.call("POST", b, "/api/release", Api.obj("nickname", n)); }
                catch (IOException ignored) { }
            }
        }).start();
    }

    // ---------- play
    private void onPlayClicked() {
        final Object sel = mapSpinner.getSelectedItem();
        if (sel == null) { setStatus("Нет выбранной карты"); return; }
        final String map = sel.toString();
        prefs.save(prefs.host(), prefs.port(), nick, map);
        setStatus("Запрос сессии для карты " + map + " ...");
        new Thread(new Runnable() {
            public void run() { doPlay(map); }
        }).start();
    }

    private void doPlay(String map) {
        try {
            Api.Res r = Api.call("POST", base, "/api/play", Api.obj2("nickname", nick, "map", map));
            boolean started = r.json.optBoolean("game_started", false);
            String path = r.json.optString("play_path", "");
            if (r.code == 200 && started && path.length() > 0) {
                final String url = base + path;
                setStatus("Запускаю игру: " + map);
                runOnUiThread(new Runnable() { public void run() { startGame(url); } });
            } else if (r.code == 200 && started) {
                setStatus("Сессия готова, запускаю клиент Roblox");
                runOnUiThread(new Runnable() { public void run() { startRoblox(); } });
            } else if (r.code == 501) {
                setStatus(r.json.optString("message", "Игровой режим на сервере выключен."));
            } else {
                setStatus(r.json.optString("message", r.json.optString("error", "HTTP " + r.code)));
            }
        } catch (IOException e) {
            setStatus("Нет связи с сервером: " + e.getMessage());
        }
    }

    private void startGame(String url) {
        Intent i = new Intent(this, GameActivity.class);
        i.putExtra("url", url);
        startActivity(i);
    }

    private void startRoblox() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("robloxmobile://"));
            i.setPackage(ROBLOX_PKG);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            setStatus("Клиент Roblox (com.roblox.client) не установлен");
        }
    }

    // ---------- VPN (DNS redirect)
    private void onVpnClicked() {
        if (DnsVpnService.running) {
            Intent s = new Intent(this, DnsVpnService.class);
            s.setAction("stop");
            startService(s);
            vpnState.setText("Перенаправление выключено");
            return;
        }
        Intent prep = VpnService.prepare(this);
        if (prep != null) startActivityForResult(prep, REQ_VPN);
        else startVpn();
    }

    private void startVpn() {
        Intent s = new Intent(this, DnsVpnService.class);
        s.putExtra("ip", ipInput.getText().toString().trim());
        startService(s);
        vpnState.setText("Включаю перенаправление...");
        vpnState.postDelayed(new Runnable() {
            public void run() { refreshVpnLabel(); }
        }, 1500);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_VPN) {
            if (res == RESULT_OK) startVpn();
            else vpnState.setText("Разрешение на VPN не выдано");
        }
    }
}
