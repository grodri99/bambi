package com.shieldstream.tv.home

/** En Android, KeyEvent.repeatCount; aquí viene de bambi.desktop.input.KeyRepeat. */
val Any.repeatCount: Int get() = bambi.desktop.input.KeyRepeat.repeatCountOf(this)
