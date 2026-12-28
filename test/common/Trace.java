package org.lwjgl.opengl;

import java.util.*;

final public class Trace {
    public static final List<Integer> order = Collections.synchronizedList(new ArrayList<>());

    public static void push(int n) {
        if (!Thread.currentThread().getName().endsWith("-FR-Render"))
            throw new AssertionError(Thread.currentThread());
        order.add(n);
    }
}
