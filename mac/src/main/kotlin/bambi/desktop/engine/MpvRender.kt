package bambi.desktop.engine

import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.lang.ref.Reference

/** Lo que comparten el motor y las miniaturas para que mpv dibuje sin ventana. */
internal object MpvRender {
    /** Vive lo que la app: mpv la llama cuando quiere. */
    private val getProc = object : GetProc {
        override fun invoke(ctx: Pointer?, name: String): Pointer? =
            try { Cgl.lib.getFunction(name) as Pointer } catch (_: Throwable) { null }
    }

    /** Contexto OpenGL sin ventana, activo en el hilo que llama. */
    fun createGlContext(): Pointer {
        val c = Cgl.instance
        val attrs = intArrayOf(99, 0x3200, 73, 8, 24, 0) // perfil 3.2 core, acelerado, 24 bits
        val pix = PointerByReference()
        val n = IntByReference()
        check(c.CGLChoosePixelFormat(attrs, pix, n) == 0 && pix.value != null) { "CGL: sin formato de píxel" }
        val ctx = PointerByReference()
        check(c.CGLCreateContext(pix.value, null, ctx) == 0) { "CGL: no se pudo crear el contexto" }
        c.CGLDestroyPixelFormat(pix.value)
        c.CGLSetCurrentContext(ctx.value)
        return ctx.value
    }

    fun createRenderContext(mpv: Mpv, handle: Pointer): Pointer {
        val api = Memory(7).also { it.setString(0, "opengl") }
        val init = OpenGLInitParams().also { it.getProcAddress = getProc; it.write() }
        val params = params(Mpv.PARAM_API_TYPE to api, Mpv.PARAM_OPENGL_INIT to init.pointer)
        val rc = PointerByReference()
        check(mpv.mpv_render_context_create(rc, handle, params.first) >= 0) { "mpv_render_context_create falló" }
        Reference.reachabilityFence(params); Reference.reachabilityFence(api); Reference.reachabilityFence(init)
        return rc.value
    }

    /** Dibuja el fotograma actual en [fboId]. */
    fun render(mpv: Mpv, renderCtx: Pointer, fboId: Int, w: Int, h: Int) {
        val fbo = OpenGLFbo().also { it.fbo = fboId; it.w = w; it.h = h; it.internalFormat = Gl.RGBA8; it.write() }
        val flip = Memory(4).also { it.setInt(0, 0) } // con 0 la fila 0 del FBO queda arriba (comprobado en captura)
        val pr = params(Mpv.PARAM_OPENGL_FBO to fbo.pointer, Mpv.PARAM_FLIP_Y to flip)
        mpv.mpv_render_context_render(renderCtx, pr.first)
        Reference.reachabilityFence(pr); Reference.reachabilityFence(fbo); Reference.reachabilityFence(flip)
    }

    /** Textura y FBO de [w]×[h]: (fbo, textura). */
    fun createFbo(w: Int, h: Int): Pair<Int, Int> {
        val gl = Gl.instance
        val t = IntArray(1); gl.glGenTextures(1, t)
        gl.glBindTexture(Gl.TEXTURE_2D, t[0])
        gl.glTexImage2D(Gl.TEXTURE_2D, 0, Gl.RGBA8, w, h, 0, Gl.RGBA, Gl.UNSIGNED_BYTE, null)
        val f = IntArray(1); gl.glGenFramebuffers(1, f)
        gl.glBindFramebuffer(Gl.FRAMEBUFFER, f[0])
        gl.glFramebufferTexture2D(Gl.FRAMEBUFFER, Gl.COLOR_ATTACHMENT0, Gl.TEXTURE_2D, t[0], 0)
        return f[0] to t[0]
    }

    /** Array contiguo de `mpv_render_param` terminado en tipo 0. Devuelve también el array para mantenerlo vivo. */
    private fun params(vararg entries: Pair<Int, Pointer>): Pair<Pointer, Array<Structure>> {
        val arr = RenderParam().toArray(entries.size + 1)
        entries.forEachIndexed { i, (type, data) -> (arr[i] as RenderParam).also { it.type = type; it.data = data } }
        (arr[entries.size] as RenderParam).also { it.type = 0; it.data = null }
        arr.forEach { it.write() }
        return arr[0].pointer to arr
    }
}
