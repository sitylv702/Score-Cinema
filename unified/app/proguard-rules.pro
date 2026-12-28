# --- Score Cinema Official Release R8 / ProGuard Rules ---
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*, Exceptions

# WebView JavaScript Bridge (TV & Mobile On Demand)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.niteowltv.ondemand.MainActivity$Bridge { *; }

# Google Cast OptionsProvider (loaded via AndroidManifest meta-data reflection on Mobile)
-keep class com.niteowltv.ondemand.LinkCastOptions { *; }

# Cross-module Activity / Application entry points & Class.forName targets
-keep class com.niteowltv.player.MainActivity { *; }
-keep class com.niteowltv.ondemand.MainActivity { *; }
-keep class com.niteowltv.ondemand.SignatureApplication { *; }

# Gson & Nuvio catalog/meta/stream models serialized to JSON for WebView
-keep class com.nuvio.app.** { *; }
-keep class com.niteowltv.nexus.** { *; }
-keepclassmembers class com.niteowltv.player.** { <fields>; }
-keepclassmembers class com.niteowltv.ondemand.** { <fields>; }
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# WorkManager & Room
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.room.RoomDatabase { *; }

# Kotlinx Serialization
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Suppress harmless optional-dependency warnings from OkHttp/Jsoup/Okio/Guava
-dontwarn org.jsoup.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
