import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;

/** Exercise the game's remapped entry points with the merged FR agent installed. */
final class Loading {
    static void verify() throws Exception {
        Class<?> store = Class.forName("com.fs.starfarer.loading.SpecStore");
        var original = store.getMethod("SpecStore_normalizeQuotationMarks", String.class);
        var fast = Arrays.stream(store.getDeclaredMethods())
                .filter(m -> m.getReturnType() == String.class && m.getParameterCount() == 1
                        && m.getParameterTypes()[0] == String.class && !m.equals(original))
                .findFirst().orElseThrow();
        var samples = List.of("", "x", "“", "”", "‘", "’", "\ufffd", "'", "\"", "🌐");
        for (String a : samples) for (String b : samples) for (String c : samples) {
            String s = a + b + c;
            if (!original.invoke(null, s).equals(fast.invoke(null, s))) throw new AssertionError(s);
        }

        boolean linux = Loading.class.getResource("/com/fs/starfarer/loading/G.class") != null;
        var csv = Class.forName("com.fs.starfarer.loading." + (linux ? "G" : "void"));
        var load = csv.getMethod(linux ? "o00000" : "super", String.class);
        String text = "id,name\r\n#comment\r\n1,\"A, B\"\r\n2,final\r\n";
        JSONArray rows = (JSONArray) load.invoke(null, text);
        if (rows.length() != 2 || !rows.getJSONObject(0).getString("name").equals("A, B"))
            throw new AssertionError(rows);
        for (String prefix : List.of("id,name\n", text)) {
            try {
                load.invoke(null, prefix + "3,\"unfinished");
                throw new AssertionError("Unclosed quotation mark accepted");
            } catch (InvocationTargetException e) {
                String last = prefix.equals(text) ? rows.getJSONObject(1).toString(2) : "null";
                if (!(e.getCause() instanceof JSONException error)
                        || !error.getMessage().endsWith("], last added row:\n" + last)) throw e;
            }
        }
        System.out.println("PASS game CSV rows, malformed quotes and 1000 quotation combinations");
    }
}
