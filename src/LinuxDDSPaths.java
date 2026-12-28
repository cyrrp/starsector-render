package com.genir.renderer.overrides.loading.textures;

import java.io.*;
import java.nio.file.*;
import java.util.HashSet;
import org.json.*;

/** Adapt Windows metadata in memory, leaving FR's path resolution and texture loader intact. */
public final class LinuxDDSPaths {
    private final HashSet<Path> checked = new HashSet<>();
    private Path root;

    public static JSONArray prepare(JSONArray rows, File metadata) throws JSONException {
        Path folder = metadata.toPath().getParent();
        var paths = new LinuxDDSPaths();
        var result = new JSONArray();
        for (int i = 0; i < rows.length(); i++) {
            var row = rows.optJSONObject(i);
            if (row == null || paths.usable(row, folder)) result.put(rows.opt(i));
        }
        return result;
    }

    private boolean usable(JSONObject row, Path folder) throws JSONException {
        String image = row.optString("RelativeImagePath");
        String dds = row.optString("DDSFilePath");
        if (image.indexOf('\\') < 0 && dds.indexOf('\\') < 0) return true;

        image = image.replace('\\', '/');
        dds = dds.replace('\\', '/');
        String mod = folder.getFileName().toString();
        String prefix = "mods/DDSCache/" + mod + "/";
        String relative = dds.startsWith("/") ? dds.substring(1) : dds;
        if (!mod.equals(row.optString("ModFolderName")) || !relative.startsWith(prefix)
                || !relative.endsWith(".dds") || !safe(image) || !safe(relative)) return false;
        try {
            // Resolve the configured DDSCache root, never the drive or root from metadata.
            if (root == null) root = folder.getParent().toRealPath();
            Path file = root.resolve(mod).resolve(relative.substring(prefix.length()));
            Path parent = file.getParent();
            if (!checked.contains(parent)) {
                if (!parent.toRealPath().equals(parent)) return false;
                checked.add(parent);
            }
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return false;
        } catch (IOException e) {
            // A missing DDS is a cache miss. FR can still load the original image.
            return false;
        }
        row.put("RelativeImagePath", image);
        row.put("DDSFilePath", dds);
        return true;
    }

    private static boolean safe(String path) {
        if (path.isEmpty() || path.indexOf(':') >= 0 || path.indexOf('\0') >= 0) return false;
        String bounded = "/" + path + "/";
        return !bounded.contains("//") && !bounded.contains("/../") && !bounded.contains("/./");
    }
}
