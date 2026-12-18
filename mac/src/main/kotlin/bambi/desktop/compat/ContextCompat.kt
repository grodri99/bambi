package androidx.core.content

object ContextCompat {
    @Suppress("UNUSED_PARAMETER")
    fun checkSelfPermission(context: android.content.Context, permission: String): Int =
        android.content.pm.PackageManager.PERMISSION_GRANTED
}
