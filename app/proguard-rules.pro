# R8 quita lo que no se usa y optimiza el código (Compose lo nota mucho). Sin renombrar nada: los nombres siguen saliendo
# en los registros y no se rompe lo que se busca por nombre.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*

# Respuestas de las APIs y copias de seguridad: kotlinx.serialization llega a ellas por el tipo genérico de Retrofit.
-keep class com.shieldstream.tv.network.dto.** { *; }
-keepclassmembers @kotlinx.serialization.Serializable class com.shieldstream.tv.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

# Room (WorkManager) crea su base de datos por el nombre de la clase, con el constructor vacío.
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# Puente de los tráileres (WebView) y código nativo que llama a clases de Java.
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }
-keep class com.konovalov.vad.** { *; }
-keep class androidx.media3.decoder.** { *; }
-keep class org.jellyfin.media3.** { *; }

# Anotaciones de Tink (security-crypto) y de NanoHTTPD que no van en el APK.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
