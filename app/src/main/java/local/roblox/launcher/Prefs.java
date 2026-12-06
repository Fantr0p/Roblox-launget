package local.roblox.launcher;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {
    private final SharedPreferences sp;

    Prefs(Context c) {
        sp = c.getSharedPreferences("launcher", Context.MODE_PRIVATE);
    }

    String host() { return sp.getString("host", "192.168.1.3"); }
    String port() { return sp.getString("port", "8765"); }
    String nick() { return sp.getString("nick", ""); }
    String map() { return sp.getString("map", ""); }

    void save(String host, String port, String nick, String map) {
        sp.edit().putString("host", host).putString("port", port)
                .putString("nick", nick).putString("map", map).commit();
    }
}
