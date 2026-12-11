package com.espartano.lab;

import android.graphics.SurfaceTexture;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Desenha a imagem capturada da tela aplicando um efeito (P&B, feio...) na GPU. */
public class FilterRenderer implements GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {

    public interface Listener {
        void onSurface(Surface s);
    }

    static final String VS =
            "attribute vec4 aPos;\n"
                    + "attribute vec2 aTex;\n"
                    + "varying vec2 vRaw;\n"
                    + "void main() {\n"
                    + "  gl_Position = aPos;\n"
                    + "  vRaw = aTex;\n"
                    + "}\n";

    static final String FS =
            "#extension GL_OES_EGL_image_external : require\n"
                    + "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
                    + "precision highp float;\n"
                    + "#else\n"
                    + "precision mediump float;\n"
                    + "#endif\n"
                    + "varying vec2 vRaw;\n"
                    + "uniform samplerExternalOES uTex;\n"
                    + "uniform mat4 uMat;\n"
                    + "uniform float uMode;\n"
                    + "uniform vec2 uRes;\n"
                    + "void main() {\n"
                    + "  float block = 1.0;\n"
                    + "  float levels = 4.0;\n"
                    + "  if (uMode > 0.5 && uMode < 1.5) { block = 6.0; levels = 4.0; }\n"
                    + "  else if (uMode > 1.5 && uMode < 2.5) { block = 14.0; levels = 2.0; }\n"
                    + "  else if (uMode > 2.5) { block = 8.0; }\n"
                    + "  vec2 uv = vRaw;\n"
                    + "  if (block > 1.0) {\n"
                    + "    vec2 grid = uRes / block;\n"
                    + "    uv = (floor(vRaw * grid) + 0.5) / grid;\n"
                    + "  }\n"
                    + "  vec2 tc = (uMat * vec4(uv, 0.0, 1.0)).xy;\n"
                    + "  vec3 c = texture2D(uTex, tc).rgb;\n"
                    + "  if (uMode < 0.5) {\n"
                    + "    c = vec3(dot(c, vec3(0.299, 0.587, 0.114)));\n"
                    + "  } else if (uMode < 2.5) {\n"
                    + "    c = min(floor(c * levels), levels - 1.0) / (levels - 1.0);\n"
                    + "  } else {\n"
                    + "    float g = dot(c, vec3(0.299, 0.587, 0.114));\n"
                    + "    vec2 q = mod(floor(gl_FragCoord.xy / 2.0), 2.0);\n"
                    + "    float th = mix(mix(0.125, 0.625, q.x), mix(0.875, 0.375, q.x), q.y);\n"
                    + "    c = vec3(step(th, g));\n"
                    + "  }\n"
                    + "  gl_FragColor = vec4(c, 1.0);\n"
                    + "}\n";

    final GLSurfaceView view;
    final Listener listener;
    final FloatBuffer quad;
    final float[] mat = new float[16];

    public volatile int mode = 0;
    public volatile int minMs = 0;
    long lastMs = 0;
    volatile boolean pending = false;
    volatile int bufW = 1080;
    volatile int bufH = 2400;
    volatile SurfaceTexture st;
    Surface surface;

    int prog, tex, aPos, aTex, uMat, uMode, uRes, uTex;
    int vw = 1, vh = 1;

    public FilterRenderer(GLSurfaceView view, Listener listener) {
        this.view = view;
        this.listener = listener;
        float[] v = {
                -1f, -1f, 0f, 0f,
                1f, -1f, 1f, 0f,
                -1f, 1f, 0f, 1f,
                1f, 1f, 1f, 1f};
        quad = ByteBuffer.allocateDirect(v.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(v).position(0);
    }

    public void setBuffer(int w, int h) {
        bufW = w;
        bufH = h;
        SurfaceTexture t = st;
        if (t != null) t.setDefaultBufferSize(w, h);
    }

    public void release() {
        SurfaceTexture t = st;
        st = null;
        if (t != null) t.release();
        if (surface != null) surface.release();
        surface = null;
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GLES20.glClearColor(0f, 0f, 0f, 1f);
        prog = program(VS, FS);
        aPos = GLES20.glGetAttribLocation(prog, "aPos");
        aTex = GLES20.glGetAttribLocation(prog, "aTex");
        uMat = GLES20.glGetUniformLocation(prog, "uMat");
        uMode = GLES20.glGetUniformLocation(prog, "uMode");
        uRes = GLES20.glGetUniformLocation(prog, "uRes");
        uTex = GLES20.glGetUniformLocation(prog, "uTex");

        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        tex = t[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        release();
        SurfaceTexture s = new SurfaceTexture(tex);
        s.setDefaultBufferSize(bufW, bufH);
        s.setOnFrameAvailableListener(this);
        st = s;
        surface = new Surface(s);
        final Surface out = surface;
        view.post(() -> listener.onSurface(out));
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        vw = width;
        vh = height;
        GLES20.glViewport(0, 0, width, height);
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        SurfaceTexture s = st;
        if (s == null) return;
        try {
            s.updateTexImage();
            s.getTransformMatrix(mat);
        } catch (Exception e) {
            return;
        }
        int m = mode;
        GLES20.glUseProgram(prog);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex);
        int f = (m == 0) ? GLES20.GL_LINEAR : GLES20.GL_NEAREST;
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, f);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, f);
        GLES20.glUniform1i(uTex, 0);
        GLES20.glUniformMatrix4fv(uMat, 1, false, mat, 0);
        GLES20.glUniform1f(uMode, (float) m);
        GLES20.glUniform2f(uRes, (float) vw, (float) vh);

        quad.position(0);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glEnableVertexAttribArray(aPos);
        quad.position(2);
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glEnableVertexAttribArray(aTex);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    @Override
    public void onFrameAvailable(SurfaceTexture surfaceTexture) {
        if (minMs <= 0) {
            view.requestRender();
            return;
        }
        long now = SystemClock.uptimeMillis();
        long wait = minMs - (now - lastMs);
        if (wait <= 0) {
            lastMs = now;
            view.requestRender();
        } else if (!pending) {
            pending = true;
            view.postDelayed(() -> {
                pending = false;
                lastMs = SystemClock.uptimeMillis();
                view.requestRender();
            }, wait);
        }
    }

    // ---------- shaders ----------

    static int program(String vs, String fs) {
        int v = compile(GLES20.GL_VERTEX_SHADER, vs);
        int f = compile(GLES20.GL_FRAGMENT_SHADER, fs);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, v);
        GLES20.glAttachShader(p, f);
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) Log.e("Espartano", "link: " + GLES20.glGetProgramInfoLog(p));
        return p;
    }

    static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) Log.e("Espartano", "shader: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }
}
