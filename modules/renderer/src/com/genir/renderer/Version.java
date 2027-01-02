package com.genir.renderer;

public class Version {
    public static String getVersion() {
        return "v1.2.0-rc.6";
    }

    // Let the packager check each built agent without starting the game.
    public static void main(String[] args) {
        System.out.println(getVersion());
    }
}
