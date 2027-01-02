package com.genir.renderer.overrides.render.font;

import com.fs.graphics.font.Font;
import com.genir.renderer.bridge.context.Context;
import com.genir.renderer.bridge.context.ContextManager;
import com.genir.renderer.bridge.context.Matrix;
import com.genir.renderer.bridge.context.VertexInterceptor;
import com.genir.renderer.bridge.interfaces.GLCommand;
import com.genir.renderer.overrides.render.Clip;
import org.lwjgl.opengl.GL11;

import java.awt.*;

public class FontRendererImpl {
    private static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");
    private PerformanceHud hud;
    private final GeometryBuilder builder = new GeometryBuilder();
    private final Cache cache = new Cache();

    // Allocation avoidance.
    private final TextParams key = new TextParams();
    private final Matrix model = new Matrix();

    public void renderFont(
            Font font,
            String text,
            float textSize,
            int renderPassCount,
            boolean enableWordWrap,

            Color color,
            float colorAlpha,

            boolean applyHighlight,
            int highlightStart,
            int highlightEnd,
            Color highlightColor,
            float highlightColorAlpha,

            int outlineSize,
            float outlineExpansion
    ) {
        final Context context = ContextManager.getThreadContext();

        key.font = font;
        key.text = text;
        key.textSize = textSize;
        key.renderPasses = renderPassCount;
        key.enableWordWrap = enableWordWrap;
        key.outlineSize = outlineSize;
        key.outlineExpansion = outlineExpansion;

        if (applyHighlight) {
            key.red = color.getRed() / 255f;
            key.green = color.getGreen() / 255f;
            key.blue = color.getBlue() / 255f;
            key.alpha = colorAlpha;

            key.applyHighlight = true;
            key.highlightStart = highlightStart;
            key.highlightEnd = highlightEnd;

            key.highlightRed = highlightColor.getRed() / 255f;
            key.highlightGreen = highlightColor.getGreen() / 255f;
            key.highlightBlue = highlightColor.getBlue() / 255f;
            key.highlightAlpha = highlightColorAlpha;
        } else {
            key.red = context.colorTracker.r;
            key.green = context.colorTracker.g;
            key.blue = context.colorTracker.b;
            key.alpha = context.colorTracker.a;

            key.applyHighlight = false;
            key.highlightStart = 0;
            key.highlightRed = 0;

            key.highlightEnd = 0;
            key.highlightGreen = 0;
            key.highlightBlue = 0;
            key.highlightAlpha = 0;
        }

        boolean meter = false;
        if (text.startsWith("FPS:") && text.contains(", Idle:")) {
            var state = com.fs.starfarer.api.Global.getSettings() == null ? null : com.fs.starfarer.api.Global.getCurrentState();
            if (!PerformanceHud.visible(state == com.fs.starfarer.api.GameState.CAMPAIGN,
                    state == com.fs.starfarer.api.GameState.COMBAT)) return;
            meter = WINDOWS && PerformanceHud.hardware();
        }
        if (meter) {
            if (hud == null) hud = new PerformanceHud();
            key.text = hud.panel(text);
            key.textSize = 15;
            key.red = 0.60f;
            key.green = 0.96f;
            key.blue = 0.90f;
            key.alpha = 0.95f;
        }
        renderGlyphs(key, meter);
    }

    private void renderGlyphs(TextParams params, boolean meter) {
        final Context context = ContextManager.getThreadContext();
        Cache.Entry entry = cache.findEntry(params);
        if (entry == null) {
            entry = cache.addEntry(params, builder.buildText(params));
        }

        TextGeometry geometry = entry.geometry;

        model.set(context.matrixTracker.getModelView());
        // Anchor the combat block to the viewport instead of the original centred FPS label.
        if (meter && model.m13 < geometry.quadHeight() + params.textSize) {
            com.genir.renderer.bridge.commands.GL11.glPushMatrix();
            try {
                Matrix projection = context.matrixTracker.getProjection();
                float x = PerformanceHud.align(projection.m00, projection.m03, model.m00, model.m03,
                        geometry.quadX(), geometry.quadWidth(), true);
                float y = PerformanceHud.align(projection.m11, projection.m13, model.m11, model.m13,
                        geometry.quadY(), geometry.quadHeight(), false);
                PerformanceHud.placement(model.m03 + (x + geometry.quadX()) * model.m00,
                        model.m13 + (y + geometry.quadY()) * model.m11, geometry.quadWidth() * model.m00,
                        geometry.quadHeight() * model.m11);
                com.genir.renderer.bridge.commands.GL11.glTranslatef(x, y, 0);
                draw(entry);
            } finally {
                com.genir.renderer.bridge.commands.GL11.glPopMatrix();
            }
            return;
        }
        if (meter) {
            Matrix projection = context.matrixTracker.getProjection();
            com.genir.renderer.bridge.commands.GL11.glPushMatrix();
            try {
                com.genir.renderer.bridge.commands.GL11.glTranslatef(PerformanceHud.inset(projection.m00, projection.m03,
                        model.m00, model.m03, geometry.quadX(), geometry.quadWidth()), 0, 0);
                draw(entry);
            } finally {
                com.genir.renderer.bridge.commands.GL11.glPopMatrix();
            }
            return;
        }
        model.glTranslatef(geometry.quadX(), geometry.quadY(), 0);
        model.glScalef(geometry.quadWidth(), geometry.quadHeight(), 0);

        if (!Clip.rectangleTest(model, context.matrixTracker.getProjection())) {
            return;
        }

        draw(entry);
    }

    private void draw(Cache.Entry entry) {
        final Context context = ContextManager.getThreadContext();
        entry.lock.incrementAndGet();
        context.exec.execute(new FontRendererImpl$render(entry));
    }

    public void update() {
        cache.update();
    }

    private record FontRendererImpl$render(Cache.Entry entry) implements GLCommand {
        @Override
        public void run(Context context, float[] args, int argsOffset) {
            boolean prevMatrixCPUMode = context.matrixManager.setCPUMode(false);

            context.attribManager.applyDrawAttribs();

            TextGeometry geometry = entry.geometry;
            int flags = VertexInterceptor.VERTEX_FLAG | VertexInterceptor.COLOR_FLAG | VertexInterceptor.TEX0_FLAG;
            context.vertexInterceptor.drawExternalArray(GL11.GL_QUADS, geometry.vertices(), geometry.glyphsNum() * 4, flags);

            context.matrixManager.setCPUMode(prevMatrixCPUMode);

            entry.lock.decrementAndGet();
        }
    }
}
