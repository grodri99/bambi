package bambi.desktop.engine

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.io.File
import java.nio.ByteBuffer

/** Enlaces JNA a libmpv. Todas las llamadas salen del hilo de render del motor. */
interface Mpv : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(h: Pointer): Int
    fun mpv_terminate_destroy(h: Pointer)
    fun mpv_set_option_string(h: Pointer, name: String, value: String): Int
    fun mpv_set_property_string(h: Pointer, name: String, value: String): Int
    fun mpv_get_property_string(h: Pointer, name: String): Pointer?
    fun mpv_command(h: Pointer, args: Array<String?>): Int
    fun mpv_wait_event(h: Pointer, timeout: Double): Pointer
    fun mpv_free(data: Pointer?)
    fun mpv_error_string(error: Int): String
    fun mpv_render_context_create(res: PointerByReference, h: Pointer, params: Pointer): Int
    fun mpv_render_context_render(ctx: Pointer, params: Pointer): Int
    fun mpv_render_context_update(ctx: Pointer): Long
    fun mpv_render_context_free(ctx: Pointer)

    companion object {
        const val EVENT_SHUTDOWN = 1
        const val EVENT_END_FILE = 7
        const val EVENT_FILE_LOADED = 8
        const val EVENT_SEEK = 20
        const val EVENT_PLAYBACK_RESTART = 21
        const val END_EOF = 0
        const val END_ERROR = 4
        const val PARAM_API_TYPE = 1
        const val PARAM_OPENGL_INIT = 2
        const val PARAM_OPENGL_FBO = 3
        const val PARAM_FLIP_Y = 4
        const val UPDATE_FRAME = 1L

        private val dirs = listOf("/opt/homebrew/lib", "/usr/local/lib")

        fun libraryFile(): File? = dirs.map { File(it, "libmpv.dylib") }.firstOrNull { it.exists() }

        fun available(): Boolean = libraryFile() != null

        fun load(): Mpv {
            val f = libraryFile() ?: error("No se encuentra libmpv (brew install mpv)")
            return Native.load(f.absolutePath, Mpv::class.java)
        }
    }
}

interface LibC : Library {
    fun setlocale(category: Int, locale: String): String?

    companion object {
        const val LC_NUMERIC = 4
        val instance: LibC by lazy { Native.load("c", LibC::class.java) }
    }
}

/** `mpv_render_param`: tipo + puntero. Se usa como array contiguo. */
@Structure.FieldOrder("type", "data")
open class RenderParam : Structure() {
    @JvmField var type: Int = 0
    @JvmField var data: Pointer? = null
}

@Structure.FieldOrder("fbo", "w", "h", "internalFormat")
open class OpenGLFbo : Structure() {
    @JvmField var fbo: Int = 0
    @JvmField var w: Int = 0
    @JvmField var h: Int = 0
    @JvmField var internalFormat: Int = 0
}

@Structure.FieldOrder("getProcAddress", "ctx")
open class OpenGLInitParams : Structure() {
    @JvmField var getProcAddress: GetProc? = null
    @JvmField var ctx: Pointer? = null
}

interface GetProc : Callback {
    fun invoke(ctx: Pointer?, name: String): Pointer?
}

/** CGL (contexto sin ventana) y las pocas funciones de OpenGL 3.2 que hacen falta. */
interface Cgl : Library {
    fun CGLChoosePixelFormat(attrs: IntArray, pix: PointerByReference, npix: IntByReference): Int
    fun CGLCreateContext(pix: Pointer, share: Pointer?, ctx: PointerByReference): Int
    fun CGLSetCurrentContext(ctx: Pointer?): Int
    fun CGLDestroyContext(ctx: Pointer): Int
    fun CGLDestroyPixelFormat(pix: Pointer): Int

    companion object {
        const val PATH = "/System/Library/Frameworks/OpenGL.framework/OpenGL"
        val instance: Cgl by lazy { Native.load(PATH, Cgl::class.java) }
        val lib: NativeLibrary by lazy { NativeLibrary.getInstance(PATH) }
    }
}

interface Gl : Library {
    fun glGenFramebuffers(n: Int, ids: IntArray)
    fun glBindFramebuffer(target: Int, id: Int)
    fun glGenTextures(n: Int, ids: IntArray)
    fun glBindTexture(target: Int, id: Int)
    fun glTexImage2D(target: Int, level: Int, internal: Int, w: Int, h: Int, border: Int, format: Int, type: Int, data: Pointer?)
    fun glFramebufferTexture2D(target: Int, attachment: Int, textarget: Int, tex: Int, level: Int)
    fun glDeleteFramebuffers(n: Int, ids: IntArray)
    fun glDeleteTextures(n: Int, ids: IntArray)
    fun glReadPixels(x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, data: ByteBuffer)
    fun glReadPixels(x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, offset: Pointer?)
    fun glGenBuffers(n: Int, ids: IntArray)
    fun glDeleteBuffers(n: Int, ids: IntArray)
    fun glBindBuffer(target: Int, id: Int)
    fun glBufferData(target: Int, size: Long, data: Pointer?, usage: Int)
    fun glMapBuffer(target: Int, access: Int): Pointer?
    fun glUnmapBuffer(target: Int): Byte
    fun glViewport(x: Int, y: Int, w: Int, h: Int)
    fun glFinish()

    companion object {
        const val FRAMEBUFFER = 0x8D40
        const val PIXEL_PACK_BUFFER = 0x88EB
        const val STREAM_READ = 0x88E1
        const val READ_ONLY = 0x88B8
        const val COLOR_ATTACHMENT0 = 0x8CE0
        const val TEXTURE_2D = 0x0DE1
        const val RGBA8 = 0x8058
        const val RGBA = 0x1908
        const val BGRA = 0x80E1
        const val UNSIGNED_BYTE = 0x1401
        const val UNSIGNED_INT_8_8_8_8_REV = 0x8367
        val instance: Gl by lazy { Native.load(Cgl.PATH, Gl::class.java) }
    }
}
