# Refugio — reglas R8/ProGuard
# libsignal (JNI): conservar clases nativas
-keep class org.signal.libsignal.internal.** { *; }
-keep class org.signal.libsignal.protocol.** { *; }
-keep class org.signal.libsignal.crypto.** { *; }

# SQLCipher (JNI)
-keep class net.zetetic.database.** { *; }
-keep class net.sqlcipher.** { *; }

# onionwrapper / Tor (JNI + reflexión mínima)
-keep class org.briarproject.** { *; }

# BouncyCastle: se usa por API directa (Argon2)
-keep class org.bouncycastle.crypto.generators.Argon2BytesGenerator { *; }
-keep class org.bouncycastle.crypto.params.Argon2Parameters** { *; }
-dontwarn org.bouncycastle.**

# zxing
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# No retirar anotaciones de nulabilidad usadas por onionwrapper
-dontwarn org.briarproject.nullsafety.**
