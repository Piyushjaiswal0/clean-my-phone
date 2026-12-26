# CleanPhone R8 / ProGuard rules
-repackageclasses 'o'
-allowaccessmodification

# Keep libadb-android, Conscrypt, BouncyCastle, and native JNI bindings
-keep class io.github.muntashirakon.adb.** { *; }
-dontwarn io.github.muntashirakon.adb.**

-keep class org.conscrypt.** { *; }
-dontwarn org.conscrypt.**

-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# Keep Kotlin coroutines metadata used by Dispatchers.Main
-keepnames class kotlinx.coroutines.android.AndroidDispatcherFactory
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory
-dontwarn kotlinx.coroutines.**
