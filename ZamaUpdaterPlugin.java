package com.zamacity.updater;

import android.content.Context;

import org.godotengine.godot.Godot;
import org.godotengine.godot.plugin.GodotPlugin;
import org.godotengine.godot.plugin.SignalInfo;
import org.godotengine.godot.plugin.UsedByGodot;

import com.zama.common.Updater;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Godot 4 Android plugin that exposes the shared Zama updater to GDScript.
 *
 * GDScript side:
 *   var u = Engine.get_singleton("ZamaUpdater")
 *   u.checkForUpdate("https://zamacity.vercel.app/street-empire/version.json", u.getVersionCode())
 *   u.update_available.connect(func(code, name): ...)
 *   u.update_ready.connect(func(path): ...)
 *   u.update_failed.connect(func(reason): ...)
 *
 * The two rules live in com.zama.common.Updater, not here: a version.json whose package id is not
 * this app's is refused, and only a greater versionCode counts as an update.
 */
public class ZamaUpdaterPlugin extends GodotPlugin {

    public ZamaUpdaterPlugin(Godot godot) {
        super(godot);
    }

    @Override
    public String getPluginName() {
        return "ZamaUpdater";
    }

    @Override
    public Set<SignalInfo> getPluginSignals() {
        Set<SignalInfo> set = new HashSet<SignalInfo>();
        set.add(new SignalInfo("update_available", Integer.class, String.class));
        set.add(new SignalInfo("update_ready", String.class));
        set.add(new SignalInfo("update_failed", String.class));
        return set;
    }

    /** The versionCode of the installed build, so GDScript never has to hardcode it. */
    @UsedByGodot
    public int getVersionCode() {
        return Updater.installedVersionCode(getContext());
    }

    /**
     * Checks the site's version.json and, when a newer build for THIS package exists, downloads it,
     * verifies the sha256 and emits update_ready with the file path. Android still needs one user
     * tap to install; the plugin never installs anything by itself.
     */
    @UsedByGodot
    public void checkForUpdate(final String versionJsonUrl, final int currentVersionCode) {
        final Context ctx = getContext();
        Updater.checkHeadless(ctx, versionJsonUrl, currentVersionCode, new Updater.Listener() {
            public void onAvailable(int versionCode, String versionName, long sizeBytes,
                                    final String apkUrl, final String sha256) {
                emit("update_available", versionCode, versionName);
                Updater.downloadHeadless(ctx, apkUrl, sha256, new Updater.Listener() {
                    public void onAvailable(int vc, String vn, long size, String url, String sha) { }
                    public void onUpToDate(int vc) { }
                    public void onReady(final String path) { emit("update_ready", path); }
                    public void onFailed(final String reason) { emit("update_failed", reason); }
                });
            }

            public void onUpToDate(int vc) {
                // Nothing to say: silence is the correct answer when the app is current.
            }

            public void onReady(String path) { }

            public void onFailed(final String reason) { emit("update_failed", reason); }
        });
    }

    private void emit(final String signal, final Object... args) {
        runOnUiThread(new Runnable() {
            public void run() {
                emitSignal(signal, args);
            }
        });
    }
}
