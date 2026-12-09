package com.elohim777.player;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Audio containers the music library scans for.
 * WAV, MP3, FLAC, OGG, M4A, AAC and Opus play in the player.
 */
public final class Formats {

    private Formats() {}

    public static final String[] AUDIO = {
            "3ga", "669", "a52", "aac", "ac3", "adt", "adts", "aif", "aifc", "aiff",
            "amr", "aob", "ape", "au", "awb", "caf", "dts", "flac", "it", "m4a",
            "m4b", "m4p", "mid", "mka", "mlp", "mod", "mp1", "mp2", "mp3", "mpc",
            "mpga", "oga", "ogg", "oma", "opus", "ra", "ram", "rmi", "s3m", "spx",
            "tta", "voc", "vqf", "w64", "wav", "wma", "wv", "xa", "xm"
    };

    private static final Set<String> AUDIO_SET = set(AUDIO);

    public static boolean isAudio(String name, String mime) {
        if (mime != null && (mime.startsWith("audio/") || mime.equals("application/ogg"))) return true;
        if (mime != null && mime.startsWith("video/")) return false;
        return AUDIO_SET.contains(ext(name));
    }

    public static String audioList() {
        return String.join(" ", AUDIO);
    }

    private static String ext(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return "";
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static Set<String> set(String[] items) {
        return Collections.unmodifiableSet(new HashSet<>(Arrays.asList(items)));
    }
}
