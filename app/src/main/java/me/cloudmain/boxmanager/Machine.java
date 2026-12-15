package me.cloudmain.boxmanager;

import org.json.JSONObject;
import org.json.JSONException;

final class Machine {
    final String id, name, state, template, gpu;
    final int cores, memory, disk, idle;
    final boolean auto, main, free, mac, pending;

    Machine(JSONObject box) throws JSONException {
        id = box.getString("id");
        if (!id.matches("m_[a-zA-Z0-9_-]+")) throw new JSONException("Unexpected machine ID");
        name = box.getString("name");
        main = name.equals("cloud-main") || id.equals("m_agrhesybmmdaercwrtl2wrnf7y");
        state = box.getString("state");
        template = box.getJSONObject("template").getString("id");
        mac = !box.isNull("lease") || template.startsWith("macos");
        free = box.optBoolean("free");
        auto = !box.isNull("autoSuspendedAt");
        pending = !box.isNull("operationId");
        JSONObject spec = box.getJSONObject("spec");
        cores = spec.getInt("vcpus");
        memory = spec.getInt("memMiB");
        disk = spec.getInt("persistentDiskGiB");
        gpu = spec.optInt("gpus") > 0 ? spec.optInt("gpus") + " × " + spec.optString("gpuType","GPU") : "";
        idle = box.optInt("autoSuspendAfterSeconds", 0);
    }

    String label() {
        switch (state) {
            case "running": return "运行中";
            case "suspended": return auto ? "已休眠" : "已暂停";
            case "stopped": return "已关机";
            case "suspending": return "暂停中";
            case "starting": return "启动中";
            case "resuming": return "恢复中";
            case "creating": return "创建中";
            case "stopping": return "关机中";
            case "deleting": return "删除中";
            case "error": return "异常";
            default: return state;
        }
    }

    String action() {
        if (pending) return "";
        switch (state) {
            case "running": return mac ? "" : "suspend";
            case "suspended": return auto ? "wake" : "resume";
            case "stopped": return "start";
            default: return "";
        }
    }

    boolean editable() {
        return !free && !mac && !pending &&
                (state.equals("running") || state.equals("suspended") || state.equals("stopped"));
    }

    boolean deletable() {
        return !main && !pending && (state.equals("running") || state.equals("suspended")
                || state.equals("stopped") || state.equals("error"));
    }
}
