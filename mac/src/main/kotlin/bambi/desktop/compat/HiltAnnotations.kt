package dagger.hilt.android.qualifiers

import javax.inject.Qualifier

// Marcador de Hilt; en escritorio Dagger lo trata como un calificador normal.
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class ApplicationContext
