package com.skigatehud.app

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.util.Log
import com.skigatehud.core.Mat4
import com.skigatehud.core.SceneBuilder
import com.skigatehud.core.SceneFrame
import com.skigatehud.core.SceneStyle
import com.skigatehud.core.geo.TerrainMesh
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Renders a [SceneFrame] with OpenGL ES 3.0 every display frame. The background
 * is pure black, which XREAL's optical see-through display shows as
 * transparent, so only the gates and markers appear to float in the world.
 * [frameSource] is called on the GL thread and must be thread-safe.
 */
class GateRenderer(private val frameSource: (animTimeSeconds: Double) -> SceneFrame) : GLSurfaceView.Renderer {

    /** Simulation mode: frames come from the latest [RunSnapshot][com.skigatehud.core.RunSnapshot]. */
    constructor(holder: SnapshotHolder) : this({ t -> SceneBuilder.build(holder.get(), t) })

    private var program = 0
    private var vao = 0
    private var uMvp = 0; private var uModel = 0; private var uView = 0
    private var uColor = 0; private var uIntensity = 0; private var uFog = 0
    private var aspect = 16f / 9f

    // Terrain: one mesh at a time, uploaded when the frame carries a different one.
    private var terrainProgram = 0
    private var tContourOn = -1
    private var tShade = -1
    /** Terrain contour lines on/off (map toggle). */
    @Volatile var terrainContours = true
    /** Slope shading and sun lighting on/off (off: flat light snow). */
    @Volatile var terrainShading = true
    /**
     * Background and fog colour for the map views (null: black, as the AR and glasses views need,
     * where black is see-through).
     */
    @Volatile var sky: FloatArray? = null
    private var tSky = -1
    private var tMvp = 0; private var tView = 0; private var tFog = 0; private var tOffset = 0; private var tContour = 0
    private var terrainVao = 0
    private val terrainBuffers = IntArray(2)
    private var terrainMesh: TerrainMesh? = null
    private var terrainIndexCount = 0

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val viewProj = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private val startMs = SystemClock.elapsedRealtime()

    override fun onSurfaceCreated(unused: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0f, 0f, 0f, clearAlpha)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        uMvp = GLES30.glGetUniformLocation(program, "uMVP")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uView = GLES30.glGetUniformLocation(program, "uView")
        uColor = GLES30.glGetUniformLocation(program, "uColor")
        uIntensity = GLES30.glGetUniformLocation(program, "uIntensity")
        uFog = GLES30.glGetUniformLocation(program, "uFog")
        vao = createCubeVao()
        terrainProgram = buildProgram(TERRAIN_VERTEX_SHADER, TERRAIN_FRAGMENT_SHADER)
        tMvp = GLES30.glGetUniformLocation(terrainProgram, "uMVP")
        tView = GLES30.glGetUniformLocation(terrainProgram, "uView")
        tFog = GLES30.glGetUniformLocation(terrainProgram, "uFog")
        tOffset = GLES30.glGetUniformLocation(terrainProgram, "uElevOffset")
        tContour = GLES30.glGetUniformLocation(terrainProgram, "uContour")
        tContourOn = GLES30.glGetUniformLocation(terrainProgram, "uContourOn")
        tShade = GLES30.glGetUniformLocation(terrainProgram, "uShade")
        tSky = GLES30.glGetUniformLocation(terrainProgram, "uSky")
        terrainMesh = null; terrainVao = 0 // a new GL context: buffers are gone
        // As reported by the GL driver (shown on the AR diagnostics page).
        glRenderer = runCatching { GLES30.glGetString(GLES30.GL_RENDERER) }.getOrNull()
        glVersion = runCatching { GLES30.glGetString(GLES30.GL_VERSION) }.getOrNull()
    }

    /**
     * Alpha of the black clear colour: 1 = opaque black (default), 0 = fully transparent, for a
     * translucent surface (see [CourseGLView.makeTranslucent]). Set before the surface is created.
     */
    var clearAlpha = 1f

    /** Set to receive the next drawn frame, read back from the GL frame buffer (ARGB, top row first). */
    @Volatile var readback: ((argb: IntArray, w: Int, h: Int) -> Unit)? = null

    private fun doReadback() {
        val cb = readback ?: return
        readback = null
        val w = surfaceW; val h = surfaceH
        val buf = java.nio.ByteBuffer.allocateDirect(w * h * 4).order(java.nio.ByteOrder.nativeOrder())
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = ((h - 1 - y) * w + x) * 4
            val r = buf.get(i).toInt() and 255; val g = buf.get(i + 1).toInt() and 255
            val b = buf.get(i + 2).toInt() and 255; val a = buf.get(i + 3).toInt() and 255
            out[y * w + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        cb(out, w, h)
    }

    /** Frames drawn by this renderer (read from the UI thread for the diagnostics fps). */
    @Volatile var frameCount = 0L; private set
    val surfaceSize get() = surfaceW to surfaceH

    private var surfaceW = 1
    private var surfaceH = 1

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        surfaceW = width; surfaceH = height
        aspect = if (height > 0) width.toFloat() / height else 1f
    }

    override fun onDrawFrame(unused: GL10?) {
        GLES30.glViewport(0, 0, surfaceW, surfaceH)
        val sk = sky
        if (sk != null) GLES30.glClearColor(sk[0], sk[1], sk[2], 1f) else GLES30.glClearColor(0f, 0f, 0f, clearAlpha)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        val animTime = (SystemClock.elapsedRealtime() - startMs) / 1000.0
        val frame = frameSource(animTime)
        frameCount++
        val eyes = com.skigatehud.core.FrameProjection.eyes(frame)
        if (eyes.size == 1) { drawView(frame, frame.camera, aspect, 0); doReadback(); return }
        // Side by side: each eye gets half the width, the camera shifted half the eye distance sideways.
        val half = surfaceW / 2
        for ((k, e) in eyes.withIndex()) {
            GLES30.glViewport(k * half, 0, half, surfaceH)
            drawView(frame, e.second, if (surfaceH > 0) half.toFloat() / surfaceH else 1f, e.first)
        }
        GLES30.glViewport(0, 0, surfaceW, surfaceH)
        doReadback()
    }

    private fun drawView(frame: SceneFrame, c: com.skigatehud.core.CameraPose, aspect: Float, eye: Int) {
        com.skigatehud.core.FrameProjection.projection(frame, aspect, eye, proj)
        com.skigatehud.core.FrameProjection.view(frame, c, view)
        Mat4.multiply(proj, view, viewProj)

        frame.terrain?.let { drawTerrain(it, frame) }

        GLES30.glUseProgram(program)
        GLES30.glBindVertexArray(vao)
        GLES30.glUniformMatrix4fv(uView, 1, false, view, 0)
        GLES30.glUniform2f(uFog, frame.fogStart, frame.fogEnd)
        for (b in frame.boxes) {
            Mat4.boxModel(b, model)
            Mat4.multiply(viewProj, model, mvp)
            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0)
            GLES30.glUniform3f(uColor, b.r, b.g, b.b)
            GLES30.glUniform1f(uIntensity, b.intensity)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 36)
        }
        GLES30.glBindVertexArray(0)
    }

    private fun drawTerrain(mesh: TerrainMesh, frame: SceneFrame) {
        if (mesh !== terrainMesh) uploadTerrain(mesh)
        if (terrainIndexCount == 0) return
        GLES30.glUseProgram(terrainProgram)
        GLES30.glBindVertexArray(terrainVao)
        GLES30.glUniformMatrix4fv(tMvp, 1, false, viewProj, 0)
        GLES30.glUniformMatrix4fv(tView, 1, false, view, 0)
        GLES30.glUniform2f(tFog, frame.fogStart, frame.fogEnd)
        GLES30.glUniform1f(tOffset, mesh.elevationOffsetM)
        // Contour every 10 m (bold every 50 m); every 25 m on a big area, 5 m on a small hill.
        GLES30.glUniform1f(tContour, when { mesh.maxY - mesh.minY > 600f -> 25f; mesh.maxY - mesh.minY < 150f -> 5f; else -> 10f })
        GLES30.glUniform1f(tContourOn, if (terrainContours) 1f else 0f)
        GLES30.glUniform1f(tShade, if (terrainShading) 1f else 0f)
        val sk = sky
        GLES30.glUniform3f(tSky, sk?.get(0) ?: 0f, sk?.get(1) ?: 0f, sk?.get(2) ?: 0f)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, terrainIndexCount, GLES30.GL_UNSIGNED_INT, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun uploadTerrain(mesh: TerrainMesh) {
        if (terrainVao != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(terrainVao), 0)
            GLES30.glDeleteBuffers(2, terrainBuffers, 0)
        }
        val n = mesh.positions.size / 3
        val data = FloatArray(n * 6)
        for (i in 0 until n) {
            data[i * 6] = mesh.positions[i * 3]; data[i * 6 + 1] = mesh.positions[i * 3 + 1]; data[i * 6 + 2] = mesh.positions[i * 3 + 2]
            data[i * 6 + 3] = mesh.normals[i * 3]; data[i * 6 + 4] = mesh.normals[i * 3 + 1]; data[i * 6 + 5] = mesh.normals[i * 3 + 2]
        }
        val vb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(data); position(0) }
        val ib = ByteBuffer.allocateDirect(mesh.indices.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().apply { put(mesh.indices); position(0) }
        val ids = IntArray(1)
        GLES30.glGenVertexArrays(1, ids, 0); terrainVao = ids[0]
        GLES30.glBindVertexArray(terrainVao)
        GLES30.glGenBuffers(2, terrainBuffers, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, terrainBuffers[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, vb, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, terrainBuffers[1])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.size * 4, ib, GLES30.GL_STATIC_DRAW)
        GLES30.glBindVertexArray(0)
        terrainMesh = mesh
        terrainIndexCount = mesh.indices.size
        Log.i(TAG, "terrain mesh uploaded: ${mesh.cols}x${mesh.rows} cells ${"%.1f".format(mesh.cellM)} m, ${mesh.triangleCount} triangles")
    }

    private fun createCubeVao(): Int {
        val data = cubeVertices()
        val buffer: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(data); position(0) }
        val ids = IntArray(1)
        GLES30.glGenVertexArrays(1, ids, 0)
        GLES30.glBindVertexArray(ids[0])
        val vbo = IntArray(1)
        GLES30.glGenBuffers(1, vbo, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buffer, GLES30.GL_STATIC_DRAW)
        val stride = 6 * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glBindVertexArray(0)
        return ids[0]
    }

    companion object {
        /** GL_RENDERER / GL_VERSION of the last GL context created by any GateRenderer, or null if none yet. */
        @Volatile var glRenderer: String? = null; private set
        @Volatile var glVersion: String? = null; private set

        private const val TAG = "GateRenderer"

        private const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
uniform mat4 uMVP;
uniform mat4 uModel;
uniform mat4 uView;
out vec3 vNormal;
out float vDepth;
void main() {
    vec4 viewPos = uView * (uModel * vec4(aPos, 1.0));
    vDepth = -viewPos.z;
    vNormal = mat3(uModel) * aNormal; // rotation + axis scale: direction stays correct after normalize
    gl_Position = uMVP * vec4(aPos, 1.0);
}"""

        // Keep in sync with SceneShading in the core module.
        private const val FRAGMENT_SHADER = """#version 300 es
precision mediump float;
in vec3 vNormal;
in float vDepth;
uniform vec3 uColor;
uniform float uIntensity;
uniform vec2 uFog;
out vec4 fragColor;
void main() {
    vec3 L = vec3(0.3, 0.8, 0.52);
    float diffuse = max(dot(normalize(vNormal), L), 0.0);
    float t = clamp((vDepth - uFog.x) / (uFog.y - uFog.x), 0.0, 1.0);
    float fog = 1.0 - t * t * (3.0 - 2.0 * t);
    fragColor = vec4(uColor * (0.72 + 0.28 * diffuse) * uIntensity * fog, 1.0);
}"""

        private const val TERRAIN_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
uniform mat4 uMVP;
uniform mat4 uView;
out vec3 vNormal;
out float vDepth;
out float vElev;
uniform float uElevOffset;
void main() {
    vDepth = -(uView * vec4(aPos, 1.0)).z;
    vNormal = aNormal;
    vElev = aPos.y + uElevOffset;
    gl_Position = uMVP * vec4(aPos, 1.0);
}"""

        // Map-style terrain from the real elevation: bright snow lit from the north-west (the usual
        // cartographic hillshade direction) with cool blue shadows, a soft second light so shaded
        // slopes keep their detail, a blue-grey tint on steep ground, and contour lines (thin every
        // [uContour] m, bold every 5x) that fade out where they would crowd together.
        private const val TERRAIN_FRAGMENT_SHADER = """#version 300 es
precision highp float;
in vec3 vNormal;
in float vDepth;
in float vElev;
uniform vec2 uFog;
uniform float uContour;
uniform float uContourOn;
uniform float uShade;
uniform vec3 uSky;
out vec4 fragColor;
float line(float v, float k) {
    float w = fwidth(v);
    float d = abs(fract(v - 0.5) - 0.5);
    return 1.0 - smoothstep(0.0, w * k, d);
}
void main() {
    vec3 n = normalize(vNormal);
    float steep = 1.0 - n.y;                      // 0 flat, ~0.13 at 30 degrees
    vec3 snowLit = vec3(0.96, 0.97, 0.99);
    vec3 snowShade = vec3(0.50, 0.58, 0.72);
    // Scene axes: x east, y up, z south. North-west light, 45 degrees up; fill from the south-east, high.
    vec3 L1 = normalize(vec3(-0.5, 0.707, -0.5));
    vec3 L2 = normalize(vec3(0.35, 0.9, 0.25));
    float d1 = max(dot(n, L1), 0.0);
    float d2 = max(dot(n, L2), 0.0);
    float lit = clamp(d1 / 0.707 * 0.78 + d2 * 0.22, 0.0, 1.15);
    vec3 shaded = mix(snowShade, snowLit, smoothstep(0.15, 1.0, lit)) * (0.92 + 0.08 * lit);
    shaded = mix(shaded, shaded * vec3(0.82, 0.88, 0.97), smoothstep(0.06, 0.32, steep));
    vec3 col = mix(snowLit * 0.93, shaded, uShade);
    float minorV = vElev / uContour;
    float crowd = smoothstep(0.18, 0.45, fwidth(minorV));
    float minor = line(minorV, 1.0) * (1.0 - crowd);
    float major = line(vElev / (uContour * 5.0), 1.8);
    vec3 ink = vec3(0.36, 0.33, 0.36);
    col = mix(col, ink, max(minor * 0.30, major * 0.62) * uContourOn);
    float t = clamp((vDepth - uFog.x) / (uFog.y - uFog.x), 0.0, 1.0);
    float fog = 1.0 - t * t * (3.0 - 2.0 * t);
    fragColor = vec4(mix(uSky, col, fog), 1.0);
}"""

        private fun compile(type: Int, src: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, src)
            GLES30.glCompileShader(s)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES30.glGetShaderInfoLog(s)
                GLES30.glDeleteShader(s)
                throw IllegalStateException("Shader compile failed: $log")
            }
            return s
        }

        private fun buildProgram(vs: String, fs: String): Int {
            val p = GLES30.glCreateProgram()
            GLES30.glAttachShader(p, compile(GLES30.GL_VERTEX_SHADER, vs))
            GLES30.glAttachShader(p, compile(GLES30.GL_FRAGMENT_SHADER, fs))
            GLES30.glLinkProgram(p)
            val ok = IntArray(1)
            GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES30.glGetProgramInfoLog(p)
                Log.e(TAG, "Program link failed: $log")
                throw IllegalStateException("Program link failed: $log")
            }
            return p
        }

        /** Unit cube centred on the origin, 36 vertices, interleaved position + normal, CCW front faces. */
        fun cubeVertices(): FloatArray {
            val faces = arrayOf(
                // normal, then 4 corners in CCW order seen from outside
                floatArrayOf(0f, 0f, 1f, -.5f, -.5f, .5f, .5f, -.5f, .5f, .5f, .5f, .5f, -.5f, .5f, .5f),
                floatArrayOf(0f, 0f, -1f, .5f, -.5f, -.5f, -.5f, -.5f, -.5f, -.5f, .5f, -.5f, .5f, .5f, -.5f),
                floatArrayOf(1f, 0f, 0f, .5f, -.5f, .5f, .5f, -.5f, -.5f, .5f, .5f, -.5f, .5f, .5f, .5f),
                floatArrayOf(-1f, 0f, 0f, -.5f, -.5f, -.5f, -.5f, -.5f, .5f, -.5f, .5f, .5f, -.5f, .5f, -.5f),
                floatArrayOf(0f, 1f, 0f, -.5f, .5f, .5f, .5f, .5f, .5f, .5f, .5f, -.5f, -.5f, .5f, -.5f),
                floatArrayOf(0f, -1f, 0f, -.5f, -.5f, -.5f, .5f, -.5f, -.5f, .5f, -.5f, .5f, -.5f, -.5f, .5f),
            )
            val out = FloatArray(36 * 6)
            var i = 0
            for (f in faces) {
                for (corner in intArrayOf(0, 1, 2, 0, 2, 3)) {
                    out[i++] = f[3 + corner * 3]; out[i++] = f[4 + corner * 3]; out[i++] = f[5 + corner * 3]
                    out[i++] = f[0]; out[i++] = f[1]; out[i++] = f[2]
                }
            }
            return out
        }
    }
}
