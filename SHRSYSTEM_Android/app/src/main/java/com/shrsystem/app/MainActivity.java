package com.shrsystem.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** One activity; the server enforces what each role may see. */
public class MainActivity extends Activity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private LinearLayout page;
    private Runnable back;
    private int screen; // drops replies that arrive after the user moved on

    interface Done { void run(Object data) throws Exception; }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("shr", MODE_PRIVATE);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        page.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        scroll.setOnApplyWindowInsetsListener((v, i) -> {
            v.setPadding(i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom());
            return i;
        });
        setContentView(scroll);
        if (prefs.contains("token")) home(); else login();
    }

    private boolean isAdmin() { return "admin".equals(prefs.getString("role", "")); }

    private void clear(String title, Runnable onBack) {
        screen++;
        back = onBack;
        page.removeAllViews();
        text(title, 24);
        if (onBack != null) button("Back", onBack);
    }

    private void text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setPadding(0, 12, 0, 12);
        page.addView(t);
    }

    private void button(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        page.addView(b);
    }

    private EditText input(String hint, int type, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT | type);
        e.setText(value);
        page.addView(e);
        return e;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void api(String route, JSONObject body, Done done) {
        final int from = screen;
        final String base = prefs.getString("url", "");
        final String token = prefs.getString("token", null);
        io.execute(() -> {
            String error = null;
            Object data = null;
            int code = 0;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(base + "/system/api_v1.php?r=" + route).openConnection();
                c.setConnectTimeout(10000);
                c.setReadTimeout(15000);
                c.setInstanceFollowRedirects(false);
                if (token != null) {
                    c.setRequestProperty("Authorization", "Bearer " + token);
                    c.setRequestProperty("X-Api-Token", token);
                }
                if (body != null) {
                    c.setRequestMethod("POST");
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json");
                    try (OutputStream o = c.getOutputStream()) {
                        o.write(body.toString().getBytes(StandardCharsets.UTF_8));
                    }
                }
                code = c.getResponseCode();
                if (code == 429) throw new IOException("Too many attempts. Try again in 15 minutes.");
                InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] chunk = new byte[4096];
                for (int n; (n = in.read(chunk)) > 0; ) buf.write(chunk, 0, n);
                JSONObject res = new JSONObject(buf.toString("UTF-8"));
                if (res.getBoolean("ok")) data = res.opt("data");
                else error = res.optString("error", "Request failed");
            } catch (JSONException e) {
                error = "The server reply was not valid. Check the server address.";
            } catch (Exception e) {
                error = "Could not connect: " + e.getMessage();
            }
            final String err = error;
            final Object result = data;
            final int status = code;
            runOnUiThread(() -> {
                if (isDestroyed() || from != screen) return;
                if (status == 401 && token != null) {
                    prefs.edit().remove("token").apply();
                    login();
                }
                if (err != null) { toast(err); return; }
                try { done.run(result); } catch (Exception e) { toast("Unexpected data from server"); }
            });
        });
    }

    private void login() {
        clear("SHRSYSTEM", null);
        EditText url = input("https://your-domain.com", InputType.TYPE_TEXT_VARIATION_URI, prefs.getString("url", ""));
        EditText user = input("Username", InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, "");
        EditText pass = input("Password", InputType.TYPE_TEXT_VARIATION_PASSWORD, "");
        CheckBox admin = new CheckBox(this);
        admin.setText("Log in as admin");
        page.addView(admin);
        button("Log in", () -> {
            String base = url.getText().toString().trim().replaceAll("/+$", "");
            if (!base.startsWith("https://")) { toast("The address must start with https://"); return; }
            prefs.edit().putString("url", base).apply();
            try {
                JSONObject body = new JSONObject()
                        .put("role", admin.isChecked() ? "admin" : "customer")
                        .put("username", user.getText().toString().trim())
                        .put("password", pass.getText().toString());
                api("login", body, d -> {
                    JSONObject o = (JSONObject) d;
                    prefs.edit().putString("token", o.getString("token")).putString("role", o.getString("role")).apply();
                    home();
                });
            } catch (JSONException e) { toast("Could not send the login"); }
        });
    }

    private void home() {
        clear(isAdmin() ? "Admin" : "My account", null);
        if (isAdmin()) {
            button("Dashboard", () -> object("Dashboard", "dashboard"));
            button("Customers", this::customers);
            button("Due invoices", () -> list("Due invoices", "invoices"));
            button("Routers", this::routers);
        } else {
            button("Account and package", () -> object("Account", "me"));
            button("Invoices", () -> list("Invoices", "invoices"));
            button("Payment history", () -> list("Payments", "payments"));
        }
        button("Log out", () -> api("logout", new JSONObject(), d -> {
            prefs.edit().remove("token").apply();
            login();
        }));
    }

    private String describe(JSONObject o) throws JSONException {
        StringBuilder s = new StringBuilder();
        for (java.util.Iterator<String> k = o.keys(); k.hasNext(); ) {
            String key = k.next();
            Object v = o.get(key);
            if (v instanceof JSONArray) {
                JSONArray a = (JSONArray) v;
                for (int i = 0; i < a.length(); i++) s.append("\n").append(describe(a.getJSONObject(i)));
            } else if (!key.equals("customer_id")) {
                s.append(key.replace('_', ' ')).append(": ").append(o.isNull(key) ? "-" : v).append('\n');
            }
        }
        return s.toString();
    }

    private void object(String title, String route) {
        clear(title, this::home);
        api(route, null, d -> text(describe((JSONObject) d), 16));
    }

    private void list(String title, String route) {
        clear(title, this::home);
        api(route, null, d -> {
            JSONArray a = (JSONArray) d;
            if (a.length() == 0) text("Nothing to show", 16);
            for (int i = 0; i < a.length(); i++) text(describe(a.getJSONObject(i)), 16);
        });
    }

    private void customers() {
        clear("Customers", this::home);
        EditText q = input("Name, username or phone", 0, "");
        button("Search", () -> {
            try {
                String route = "customers&search=" + URLEncoder.encode(q.getText().toString(), "UTF-8");
                api(route, null, d -> {
                    JSONArray a = (JSONArray) d;
                    StringBuilder s = new StringBuilder(a.length() == 0 ? "No customer found" : "");
                    for (int i = 0; i < a.length(); i++) s.append(describe(a.getJSONObject(i))).append('\n');
                    new AlertDialog.Builder(this).setTitle("Results").setMessage(s).setPositiveButton("Close", null).show();
                });
            } catch (UnsupportedEncodingException e) { toast("Could not search"); }
        });
    }

    private void routers() {
        clear("Routers", this::home);
        api("routers", null, d -> {
            JSONArray a = (JSONArray) d;
            for (int i = 0; i < a.length(); i++) {
                JSONObject r = a.getJSONObject(i);
                int id = r.getInt("id");
                button(r.getString("name"), () -> sessions(id));
            }
        });
    }

    private void sessions(int router) {
        clear("Online users", this::routers);
        api("sessions&router=" + router, null, d -> {
            JSONArray a = (JSONArray) d;
            if (a.length() == 0) text("No one is online", 16);
            for (int i = 0; i < a.length(); i++) {
                JSONObject s = a.getJSONObject(i);
                String type = s.getString("type"), id = s.getString("id"), name = s.optString("user");
                text(name + " (" + type + ")\n" + s.optString("address") + "  " + s.optString("uptime"), 16);
                button("Disconnect " + name, () -> new AlertDialog.Builder(this)
                        .setMessage("Disconnect " + name + "?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Disconnect", (dialog, which) -> {
                            try {
                                api("disconnect", new JSONObject().put("router", router).put("type", type).put("id", id), x -> sessions(router));
                            } catch (JSONException e) { toast("Could not disconnect"); }
                        }).show());
            }
        });
    }

    @Override
    public void onBackPressed() {
        if (back != null) back.run(); else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        io.shutdown();
        super.onDestroy();
    }
}
