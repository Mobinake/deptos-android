# ==============================================================================
# Reglas R8 / ProGuard — Deptos Android
# Auditado contra app/build.gradle.kts y gradle/libs.versions.toml
# ==============================================================================

# --- Atributos y trazas de pila ---
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions, SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

# --- kotlinx.serialization (DTOs, modelos y formularios en com.deptos.android.**) ---
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers @kotlinx.serialization.Serializable class com.deptos.android.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
    <init>(...);
}
-keep,includedescriptorclasses class com.deptos.android.**$$serializer { *; }

# --- Navigation Compose: rutas tipadas @Serializable (toRoute<T>() / SavedStateHandle) ---
-keepnames @kotlinx.serialization.Serializable class com.deptos.android.feature.shell.**
-keep @kotlinx.serialization.Serializable class com.deptos.android.feature.shell.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
    <init>(...);
    <fields>;
}

# --- Retrofit + converter-kotlinx-serialization ---
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-keep interface com.deptos.android.data.remote.DeptosApi { *; }
-dontwarn retrofit2.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement

# --- OkHttp 5 / Okio / HttpLoggingInterceptor ---
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# --- Room (DeptosDatabase, entidades y DAOs) ---
-keep class * extends androidx.room.RoomDatabase
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>(...);
}
-keep @androidx.room.Entity class com.deptos.android.** { *; }
-keep @androidx.room.Dao interface com.deptos.android.** { *; }
-dontwarn androidx.room.paging.**

# --- Hilt (Dagger / @HiltWorker / @HiltViewModel / @AndroidEntryPoint) ---
-keep class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}
-keepclassmembers class * {
    @javax.inject.Inject <init>(...);
}
-keep @dagger.hilt.android.AndroidEntryPoint class * { *; }
-keep @dagger.hilt.android.HiltAndroidApp class * { *; }
-keep @dagger.hilt.EntryPoint interface * { *; }
-keep class dagger.hilt.** { *; }

# --- WorkManager + HiltWorker (SyncWorker, NotificationWorker) ---
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep @androidx.hilt.work.HiltWorker class com.deptos.android.** {
    <init>(...);
}
-keep class * extends androidx.work.WorkerParameters
-keep class androidx.work.impl.WorkDatabase_Impl { *; }

# --- Coil 3 (io.coil-kt.coil3:coil-compose) ---
-keep class * implements coil3.util.DecoderServiceLoaderTarget { *; }
-keep class * implements coil3.util.FetcherServiceLoaderTarget { *; }
-dontwarn coil3.**
