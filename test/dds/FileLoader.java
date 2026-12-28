package com.genir.renderer.overrides.loading;

import java.io.*;

/** Supply selected resources without starting the game or loading the agent. */
public class FileLoader {
    public static FileLoader FileLoader_getInstance() { return new FileLoader(); }

    public InputStream FileLoader_loadInputStream(String name, boolean required) {
        return new ResourceHandleAdapter(new ResourceHandle(new File(name), null, name));
    }
}
