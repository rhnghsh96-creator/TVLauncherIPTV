package com.gathin.tvhome;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLExt;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * The picture drawn through a picture type: the decoder writes each frame into a texture, and one GPU pass draws
 * it to the screen through the type's tone curve and colour matrix. Used only while a type other than Normal is
 * chosen on an SDR stream up to 1080p; otherwise the player draws straight to its SurfaceView as before.
 *
 * Each frame keeps the time the player meant it to be shown, so the TV shows it then: motion stays as smooth as
 * the plain path. GLES 2.0 is enough, so it runs on any stick.
 */
final class PictureView extends GLSurfaceView implements GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {

    private static final String TAG = "PictureView";
    /** How often Dynamic measures the scene. */
    private static final long MEASURE_NS = 500_000_000L;
    private static final int PROBE_W = 32, PROBE_H = 18;

    /** Called on the main thread with the surface the player should draw into (null when it is gone). */
    interface Target {
        void surface(Surface s);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Target target;
    private volatile int mode = PictureMode.NORMAL;
    private volatile boolean dirtyLook = true;
    private final PictureMode.Dynamic dynamic = new PictureMode.Dynamic();
    private PictureMode.Look shown = PictureMode.PLAIN;

    private SurfaceTexture frames;
    private Surface out;
    private int program, oes, lut, probeFbo, probeTex;
    private int aPos, aTex, uTransform, uMatrix, uFrame, uLut;
    private final float[] transform = new float[16];
    private FloatBuffer quad;
    private long lastMeasure, lastProbeDrawn;
    private final ByteBuffer probe = ByteBuffer.allocateDirect(PROBE_W * PROBE_H * 4).order(ByteOrder.nativeOrder());
    private final ByteBuffer lutBuf = ByteBuffer.allocateDirect(256 * 4).order(ByteOrder.nativeOrder());

    // ---- the EGL probe: once per process, before any PictureView is made ----------------------------------------

    /** RGBA 8888, no depth, ES 2, usable for windows and pbuffers: what the probe asks for and the view then uses. */
    private static final int[] CONFIG = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT | EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE};
    private static final int EGL_CONTEXT_CLIENT_VERSION = 0x3098;

    /** null: not probed yet; then whether this TV can draw picture types at all. */
    private static volatile Boolean usable;
    private static boolean probing;
    private static final java.util.List<Runnable> waiting = new java.util.ArrayList<>();

    static Boolean usable() {
        return usable;
    }

    /**
     * Tries EGL once on a worker thread (display, an ES 2 config, a context on a 1x1 pbuffer, made current, then
     * all destroyed) and keeps the answer. `done` runs on the main thread once it is known.
     */
    static void probe(Runnable done) {
        final Handler main = new Handler(Looper.getMainLooper());
        synchronized (waiting) {
            if (usable != null) {
                main.post(done);
                return;
            }
            waiting.add(done);
            if (probing) return;
            probing = true;
        }
        new Thread(() -> {
            boolean ok = false;
            try {
                ok = tryEgl();
            } catch (Throwable t) {
                Log.w(TAG, "picture types unavailable: " + t.getClass().getSimpleName());
            }
            final java.util.List<Runnable> run;
            synchronized (waiting) {
                usable = ok;
                probing = false;
                run = new java.util.ArrayList<>(waiting);
                waiting.clear();
            }
            for (Runnable r : run) main.post(r);
        }, "picture-probe").start();
    }

    private static boolean tryEgl() {
        android.opengl.EGLDisplay d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (d == EGL14.EGL_NO_DISPLAY) return false;
        int[] v = new int[2];
        if (!EGL14.eglInitialize(d, v, 0, v, 1)) return false;
        android.opengl.EGLContext ctx = EGL14.EGL_NO_CONTEXT;
        android.opengl.EGLSurface pb = EGL14.EGL_NO_SURFACE;
        try {
            android.opengl.EGLConfig[] cfg = new android.opengl.EGLConfig[1];
            int[] n = new int[1];
            if (!EGL14.eglChooseConfig(d, CONFIG, 0, cfg, 0, 1, n, 0) || n[0] < 1 || cfg[0] == null) return false;
            ctx = EGL14.eglCreateContext(d, cfg[0], EGL14.EGL_NO_CONTEXT, new int[]{EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) return false;
            pb = EGL14.eglCreatePbufferSurface(d, cfg[0], new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
            if (pb == null || pb == EGL14.EGL_NO_SURFACE) return false;
            return EGL14.eglMakeCurrent(d, pb, pb, ctx);
        } finally {
            EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (pb != null && pb != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(d, pb);
            if (ctx != null && ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(d, ctx);
            EGL14.eglTerminate(d);
        }
    }

    /** The probe's config, chosen the same way through GLSurfaceView's EGL10 interface. */
    private static final class ProvenConfig implements GLSurfaceView.EGLConfigChooser {
        @Override
        public javax.microedition.khronos.egl.EGLConfig chooseConfig(javax.microedition.khronos.egl.EGL10 egl,
                                                                      javax.microedition.khronos.egl.EGLDisplay display) {
            javax.microedition.khronos.egl.EGLConfig[] cfg = new javax.microedition.khronos.egl.EGLConfig[1];
            int[] n = new int[1];
            if (!egl.eglChooseConfig(display, CONFIG, cfg, 1, n) || n[0] < 1) throw new IllegalArgumentException("no config");
            return cfg[0];
        }
    }

    /** An ES 2 context, as the probe made. */
    private static final class Es2Context implements GLSurfaceView.EGLContextFactory {
        @Override
        public javax.microedition.khronos.egl.EGLContext createContext(javax.microedition.khronos.egl.EGL10 egl,
                                                                       javax.microedition.khronos.egl.EGLDisplay display,
                                                                       javax.microedition.khronos.egl.EGLConfig config) {
            return egl.eglCreateContext(display, config, javax.microedition.khronos.egl.EGL10.EGL_NO_CONTEXT,
                    new int[]{EGL_CONTEXT_CLIENT_VERSION, 2, javax.microedition.khronos.egl.EGL10.EGL_NONE});
        }

        @Override
        public void destroyContext(javax.microedition.khronos.egl.EGL10 egl, javax.microedition.khronos.egl.EGLDisplay display,
                                   javax.microedition.khronos.egl.EGLContext context) {
            egl.eglDestroyContext(display, context);
        }
    }

    /** Run on the main thread once if the GPU path fails in any way: the player goes back to its plain picture. */
    private volatile Runnable onFail;
    private volatile boolean failed;

    void onFail(Runnable r) {
        onFail = r;
    }

    /** Any GL or EGL trouble: said once (class name only), the player told, nothing more drawn here. */
    private void fail(Throwable t) {
        if (failed) return;
        failed = true;
        Log.w(TAG, "picture types off: " + (t == null ? "shader" : t.getClass().getSimpleName()));
        main.post(() -> {
            Runnable r = onFail;
            if (r != null) r.run();
        });
    }

    PictureView(Context c, Target target) {
        super(c);
        this.target = target;
        setEGLContextClientVersion(2);
        // The same config and context the probe proved, so the GL thread never meets an EGL failure of its own.
        setEGLConfigChooser(new ProvenConfig());
        setEGLContextFactory(new Es2Context());
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }

    /** Chooses the type; takes effect on the next frame. */
    void setMode(int m) {
        mode = m;
        dirtyLook = true;
    }

    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        if (failed) return;
        try {
            setUp();
        } catch (Throwable t) {
            fail(t);
        }
    }

    private void setUp() {
        program = link(VERTEX, FRAGMENT);
        if (program == 0) {
            fail(null);
            return;
        }
        aPos = GLES20.glGetAttribLocation(program, "aPos");
        aTex = GLES20.glGetAttribLocation(program, "aTex");
        uTransform = GLES20.glGetUniformLocation(program, "uTransform");
        uMatrix = GLES20.glGetUniformLocation(program, "uMatrix");
        uFrame = GLES20.glGetUniformLocation(program, "uFrame");
        uLut = GLES20.glGetUniformLocation(program, "uLut");
        float[] v = {-1, -1, 0, 0, 1, -1, 1, 0, -1, 1, 0, 1, 1, 1, 1, 1};
        quad = ByteBuffer.allocateDirect(v.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(v).position(0);

        int[] t = new int[3];
        GLES20.glGenTextures(3, t, 0);
        oes = t[0];
        lut = t[1];
        probeTex = t[2];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oes);
        linear(GLES11Ext.GL_TEXTURE_EXTERNAL_OES);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lut);
        linear(GLES20.GL_TEXTURE_2D);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, probeTex);
        linear(GLES20.GL_TEXTURE_2D);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, PROBE_W, PROBE_H, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        int[] f = new int[1];
        GLES20.glGenFramebuffers(1, f, 0);
        probeFbo = f[0];
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, probeFbo);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, probeTex, 0);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        dirtyLook = true;

        frames = new SurfaceTexture(oes);
        frames.setOnFrameAvailableListener(this);
        final Surface s = new Surface(frames);
        out = s;
        main.post(() -> target.surface(s));
    }

    @Override
    public void onSurfaceChanged(GL10 unused, int w, int h) {
        GLES20.glViewport(0, 0, w, h);
    }

    @Override
    public void onFrameAvailable(SurfaceTexture st) {
        requestRender();
    }

    @Override
    public void onDrawFrame(GL10 unused) {
        if (frames == null || failed) return;
        try {
            drawFrame();
        } catch (Throwable t) {
            fail(t);
        }
    }

    private void drawFrame() {
        frames.updateTexImage();
        frames.getTransformMatrix(transform);
        long when = frames.getTimestamp();             // the moment the player chose for this frame
        boolean auto = mode == PictureMode.DYNAMIC;
        if (auto) measure(when);
        if (dirtyLook) {
            shown = auto ? dynamic.look() : PictureMode.of(mode);
            upload(shown);
            dirtyLook = false;
        }
        draw(getWidth(), getHeight(), 0);
        // Shown at the player's chosen moment, not as soon as drawn: keeps the frame pacing of the plain path.
        if (when > 0) EGLExt.eglPresentationTimeANDROID(EGL14.eglGetCurrentDisplay(), EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW), when);
    }

    /**
     * Dynamic's eye: the frame drawn plain into a 32x18 picture, read back one measure later (by then the GPU has
     * long finished it, so the read never waits). The middle rows only, so a film's black bars do not count.
     */
    private void measure(long now) {
        if (now - lastMeasure < MEASURE_NS) return;
        if (lastProbeDrawn > 0) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, probeFbo);
            probe.position(0);
            GLES20.glReadPixels(0, 0, PROBE_W, PROBE_H, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, probe);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            float sum = 0;
            int n = 0;
            for (int y = PROBE_H / 4; y < PROBE_H * 3 / 4; y++)
                for (int x = 0; x < PROBE_W; x++, n++) {
                    int i = (y * PROBE_W + x) * 4;
                    sum += PictureMode.luma(probe.get(i) & 255, probe.get(i + 1) & 255, probe.get(i + 2) & 255);
                }
            float dt = Math.min(2f, (now - lastMeasure) / 1e9f);
            PictureMode.Look before = dynamic.look();
            dynamic.update(sum / n, dt);
            if (PictureMode.Dynamic.changed(before, dynamic.look())) dirtyLook = true;
        }
        PictureMode.Look keep = shown;
        upload(PictureMode.PLAIN);                     // measure the picture as sent, not as already lifted
        draw(PROBE_W, PROBE_H, probeFbo);
        upload(keep);
        GLES20.glViewport(0, 0, getWidth(), getHeight());
        lastProbeDrawn = now;
        lastMeasure = now;
    }

    private void draw(int w, int h, int fbo) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
        GLES20.glViewport(0, 0, w, h);
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oes);
        GLES20.glUniform1i(uFrame, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lut);
        GLES20.glUniform1i(uLut, 1);
        GLES20.glUniformMatrix4fv(uTransform, 1, false, transform, 0);
        quad.position(0);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glEnableVertexAttribArray(aPos);
        quad.position(2);
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glEnableVertexAttribArray(aTex);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
    }

    /** The look into the GPU: the curve as a 256x1 table (1 KB), the matrix as a uniform. */
    private void upload(PictureMode.Look l) {
        byte[] t = PictureMode.table(l);
        lutBuf.clear();
        for (byte v : t) lutBuf.put(v).put(v).put(v).put((byte) 255);
        lutBuf.position(0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lut);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 256, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, lutBuf);
        GLES20.glUseProgram(program);
        GLES20.glUniformMatrix3fv(uMatrix, 1, false, PictureMode.matrix(l), 0);
    }

    /** Leaving: the player is told first, so it never draws into a surface that is gone. */
    void release() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            target.surface(null);
        } else {
            main.post(() -> target.surface(null));
        }
        queueEvent(() -> {
            if (frames != null) frames.release();
            if (out != null) out.release();
            // GL cleanup so the surface is fully detached before ExoPlayer/GL destroys it.
            if (program != 0) { GLES20.glDeleteProgram(program); program = 0; }
            if (oes != 0) { GLES20.glDeleteTextures(1, new int[]{oes}, 0); oes = 0; }
            if (lut != 0) { GLES20.glDeleteTextures(1, new int[]{lut}, 0); lut = 0; }
            if (probeTex != 0) { GLES20.glDeleteTextures(1, new int[]{probeTex}, 0); probeTex = 0; }
            if (probeFbo != 0) { GLES20.glDeleteFramebuffers(1, new int[]{probeFbo}, 0); probeFbo = 0; }
            frames = null;
            out = null;
        });
    }

    private static void linear(int kind) {
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    }

    private static int link(String vs, String fs) {
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs));
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs));
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) return 0;              // the caller turns picture types off
        return p;
    }

    private static int shader(int kind, String src) {
        int s = GLES20.glCreateShader(kind);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        return s;
    }

    private static final String VERTEX = "attribute vec4 aPos; attribute vec4 aTex; uniform mat4 uTransform;"
            + " varying vec2 vTex; void main() { gl_Position = aPos; vTex = (uTransform * aTex).xy; }";

    /** Per pixel: the curve on each of red, green and blue (three table lookups), then the matrix. */
    private static final String FRAGMENT = "#extension GL_OES_EGL_image_external : require\n"
            + "precision mediump float; varying vec2 vTex; uniform samplerExternalOES uFrame;"
            + " uniform sampler2D uLut; uniform mat3 uMatrix;"
            + " void main() { vec3 c = texture2D(uFrame, vTex).rgb;"
            + " c = vec3(texture2D(uLut, vec2(c.r * 0.99609 + 0.00195, 0.5)).r,"
            + " texture2D(uLut, vec2(c.g * 0.99609 + 0.00195, 0.5)).r,"
            + " texture2D(uLut, vec2(c.b * 0.99609 + 0.00195, 0.5)).r);"
            + " gl_FragColor = vec4(clamp(uMatrix * c, 0.0, 1.0), 1.0); }";
}
