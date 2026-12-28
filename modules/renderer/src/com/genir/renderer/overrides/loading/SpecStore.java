package com.genir.renderer.overrides.loading;

import org.json.JSONException;

import java.io.IOException;

/**
 * OVERRIDES com.fs.starfarer.loading.SpecStore
 */
public class SpecStore {
    /**
     * STUB
     */
    public static void init_vanilla(ResourceLoaderState state) throws IOException, JSONException {
    }

    /**
     * STUB
     */
    private static void loadingSoundSets_vanilla(ResourceLoaderState state) throws IOException, JSONException {
    }

    /**
     * ADDED METHOD
     * <p>
     * Public wrapper around loadingSoundSets_vanilla.
     */
    public static void loadingSoundSets(ResourceLoaderState state) throws JSONException, IOException {
        loadingSoundSets_vanilla(state);
    }

    /**
     * REPLACED METHOD
     */
    public static void SpecStore_init(ResourceLoaderState state) throws Exception {
        // Skip a redundant section of ResourceLoaderState.init_vanilla()
        // and yield control to overriden ResourceLoaderState.init().
        throw new RuntimeException("Skip vanilla epilogue");
    }

    /**
     * REPLACED METHOD
     */
    private static void SpecStore_loadingSoundSets(ResourceLoaderState state) throws IOException, JSONException {
        // This method is called by vanilla init method.
        // Assume the sound loading was called earlier by overriden SpecStore_init.
    }

    /**
     * REPLACED METHOD
     * <p>
     * Performance optimization.
     */
    public static String SpecStore_normalizeQuotationMarks(String str) {
        // The two original regexes collapse each run of the same kind of curly quote.
        char[] chars = null;
        int length = 0;
        char previous = 0;
        for (int i = 0; i < str.length(); i++) {
            char c = str.charAt(i);
            char quote = switch (c) {
                case '“', '”' -> '"';
                case '‘', '’', '\ufffd' -> '\'';
                default -> 0;
            };
            if (quote != 0) {
                if (quote == previous) continue;
                if (chars == null) {
                    chars = str.toCharArray();
                    length = i;
                }
                c = quote;
            }
            previous = quote;
            if (chars != null) chars[length++] = c;
        }
        return chars == null ? str : new String(chars, 0, length);
    }
}
