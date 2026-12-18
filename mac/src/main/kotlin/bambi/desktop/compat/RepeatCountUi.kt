package com.shieldstream.tv.ui.component

/** En Android, KeyEvent.repeatCount; aquí viene de bambi.desktop.input.KeyRepeat. */
val Any.repeatCount: Int get() = bambi.desktop.input.KeyRepeat.repeatCountOf(this)
