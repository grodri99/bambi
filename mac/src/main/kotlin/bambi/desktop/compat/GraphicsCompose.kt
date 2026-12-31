package androidx.compose.ui.graphics

import android.graphics.Bitmap

fun Bitmap.asImageBitmap(): ImageBitmap = skia.asComposeImageBitmap()

fun ImageBitmap.asAndroidBitmap(): Bitmap = Bitmap(asSkiaBitmap())
