package android.content.pm

class ApplicationInfo {
    var flags: Int = 0

    companion object {
        const val FLAG_DEBUGGABLE = 2
    }
}

class PackageInfo(val versionName: String?)

class PackageManager(private val context: android.content.Context) {
    @Suppress("UNUSED_PARAMETER")
    fun getPackageInfo(packageName: String, flags: Int) = PackageInfo(context.versionName)

    companion object {
        const val PERMISSION_GRANTED = 0
        const val PERMISSION_DENIED = -1
    }
}
