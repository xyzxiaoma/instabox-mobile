package me.cloudmain.boxmanager;

import android.net.Uri;
import android.os.SystemClock;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Api {
    private static final String BASE = "https://api.instabox.sh/v1";
    private final Session session;
    Api(Session session) { this.session = session; }

    static final class Failure extends Exception {
        final int status;
        final String code;
        Failure(int status, String code) { this.status = status; this.code = code; }
        String message() {
            switch (code) {
                case "access_denied": return "授权已拒绝，请重新登录";
                case "expired_token": return "授权码已过期，请重新登录";
                case "machine_cooldown": return "机器处于冷却期，请稍后重试";
                case "metrics_unavailable": return "监控服务暂不可用，请稍后刷新";
                case "operation_conflict": return "机器正在执行其他操作，请稍后刷新";
                case "delete_failed": return "删除失败，请刷新查看机器状态";
                case "spec_not_allowed": return "当前套餐不支持这个设置";
                case "changed": return "机器状态已变化，请刷新后再操作";
                case "pending": return "操作结果尚未确认，请稍后刷新";
            }
            if (status == 401) return "登录已过期，请重新授权";
            if (status == 403) return "账号权限或套餐不支持此操作";
            if (status == 429) return "请求过于频繁，请稍后重试";
            return "请求失败（HTTP " + status + "），请刷新后重试";
        }
    }

    private JSONObject send(String method, String path, JSONObject body, String token, String key) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + path).openConnection();
        try {
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setConnectTimeout(12000);
            c.setReadTimeout(path.endsWith("/wake") ? 55000 : 20000);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent", "InstaBox-Android/" + BuildConfig.VERSION_NAME);
            if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
            if (!method.equals("GET")) c.setRequestProperty("Idempotency-Key", key);
            if (method.equals("DELETE")) c.setRequestProperty("X-Confirm-Delete", path.substring(path.lastIndexOf('/') + 1));
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = c.getOutputStream()) { out.write(body.toString().getBytes(UTF_8)); }
            }
            int status = c.getResponseCode();
            boolean ok = status >= 200 && status < 300;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = ok ? c.getInputStream() : c.getErrorStream()) {
                byte[] buf = new byte[8192];
                for (int n; in != null && (n = in.read(buf)) != -1;) {
                    if (bytes.size() + n > 8 * 1024 * 1024) throw new java.io.IOException();
                    bytes.write(buf, 0, n);
                }
            }
            String text = bytes.toString("UTF-8").trim();
            JSONObject result = text.startsWith("{") ? new JSONObject(text) : new JSONObject();
            if (!ok) {
                JSONObject error = result.optJSONObject("error");
                throw new Failure(status, error == null ? "" : error.optString("code"));
            }
            return result;
        } finally { c.disconnect(); }
    }

    private JSONObject auth(String path, JSONObject data) throws Exception {
        return send("POST", "/auth/" + path, data, null, UUID.randomUUID().toString());
    }

    JSONObject begin() throws Exception { return auth("device", new JSONObject()); }

    void authorize(String device) throws Exception {
        session.save(auth("device/token", new JSONObject().put("deviceCode", device).put("providerChoice", true)));
    }

    private synchronized JSONObject call(String method, String path, JSONObject body) throws Exception {
        JSONObject tokens = session.load();
        if (tokens == null) throw new Failure(401, "");
        String key = UUID.randomUUID().toString();
        try {
            return send(method, path, body, tokens.getString("accessToken"), key);
        } catch (Failure e) {
            if (e.status != 401) throw e;
            JSONObject fresh = auth("refresh", new JSONObject().put("refreshToken", tokens.getString("refreshToken")));
            session.save(fresh);
            return send(method, path, body, fresh.getString("accessToken"), key);
        }
    }

    JSONObject usage() throws Exception { return call("GET", "/usage", null); }
    JSONObject profile() throws Exception { return call("GET", "/me", null); }

    Machine machine(Machine box) throws Exception {
        Machine current = new Machine(call("GET", "/machines/" + box.id, null));
        if (!current.id.equals(box.id)) throw new Failure(409, "changed");
        return current;
    }

    JSONArray metrics(Machine box) throws Exception {
        return call("GET", "/machines/" + box.id + "/metrics", null).getJSONArray("metrics");
    }

    List<Machine> list() throws Exception {
        List<Machine> boxes = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        String cursor = "";
        do {
            if (!seen.add(cursor)) throw new java.io.IOException();
            JSONObject page = call("GET", "/machines?limit=100" +
                    (cursor.isEmpty() ? "" : "&cursor=" + Uri.encode(cursor)), null);
            JSONArray items = page.getJSONArray("machines");
            for (int i=0; i<items.length(); i++) {
                Machine box = new Machine(items.getJSONObject(i));
                if (!box.state.equals("deleted")) boxes.add(box);
            }
            cursor = page.isNull("nextCursor") ? "" : page.getString("nextCursor");
        } while (!cursor.isEmpty());
        boxes.sort((a,b) -> Boolean.compare(b.main, a.main));
        return boxes;
    }

    private Machine delete(Machine box) throws Exception {
        JSONObject operation = call("DELETE", "/machines/" + box.id, null);
        String id = operation.getString("id");
        long deadline = SystemClock.elapsedRealtime() + 65000;
        while (id.matches("[a-zA-Z0-9_-]+") && id.equals(operation.getString("id"))
                && box.id.equals(operation.getString("machineId")) && "delete".equals(operation.getString("type"))) {
            switch (operation.getString("state")) {
                case "succeeded": return operation.isNull("scheduledAt") ? null : machine(box);
                case "failed": throw new Failure(409, "delete_failed");
            }
            if (SystemClock.elapsedRealtime() >= deadline) break;
            Thread.sleep(2000);
            operation = call("GET", "/operations/" + id, null);
        }
        throw new Failure(409, "pending");
    }

    Machine change(Machine box, String action, int seconds) throws Exception {
        String path = "/machines/" + box.id;
        Machine current = machine(box);
        if (!current.name.equals(box.name)) throw new Failure(409, "changed");
        if (action.equals("delete")) {
            if (!box.deletable() || !current.deletable() || !current.state.equals(box.state))
                throw new Failure(409, "changed");
            return delete(current);
        }
        boolean idle = action.equals("idle");
        if (idle ? !current.editable() || current.idle != box.idle :
                action.isEmpty() || !action.equals(current.action())) throw new Failure(409, "changed");
        if (idle) {
            if (seconds != 0 && (seconds < 300 || seconds > 1800 || seconds % 60 != 0))
                throw new IllegalArgumentException();
            call("PATCH", path, new JSONObject().put("autoSuspendAfterSeconds", seconds));
        } else {
            call("POST", path + "/" + action, new JSONObject());
        }
        String target = action.equals("suspend") ? "suspended" : "running";
        long deadline = SystemClock.elapsedRealtime() + 65000;
        do {
            Machine next = machine(box);
            if (!next.pending && (idle ? next.idle == seconds : next.state.equals(target))) return next;
            if (next.state.equals("error")) break;
            Thread.sleep(2000);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new Failure(409, "pending");
    }
}
