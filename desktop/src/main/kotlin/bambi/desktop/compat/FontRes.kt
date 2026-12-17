package androidx.compose.ui.text.font

/** Font(R.font.x) de Android: la tipografía sale del classpath. */
fun Font(resId: Int, weight: FontWeight = FontWeight.Normal, style: FontStyle = FontStyle.Normal): Font =
    androidx.compose.ui.text.platform.Font(
        identity = "res$resId",
        data = androidx.compose.ui.res.ResIndex.bytes(resId),
        weight = weight,
        style = style,
    )
