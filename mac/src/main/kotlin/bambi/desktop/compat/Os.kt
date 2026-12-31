package android.os

object SystemClock {
    fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000
    fun uptimeMillis(): Long = System.nanoTime() / 1_000_000
}

object Build {
    const val MODEL = "Mac"

    object VERSION {
        const val SDK_INT = 35
    }

    object VERSION_CODES {
        const val UPSIDE_DOWN_CAKE = 34
    }
}
