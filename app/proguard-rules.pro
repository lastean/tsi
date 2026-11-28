# Optionale bzw. nur auf dem Server genutzte Abhängigkeiten des Anthropic-SDK, die auf Android fehlen.
-dontwarn java.beans.**
-dontwarn java.lang.invoke.StringConcatFactory
-dontwarn java.net.http.**
-dontwarn javax.annotation.**
-dontwarn javax.naming.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn io.swagger.v3.**
-dontwarn com.github.victools.**
-dontwarn io.opentelemetry.**
-dontwarn com.standardwebhooks.**
-dontwarn org.slf4j.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn kotlin.reflect.jvm.internal.**

# Lesbare Stacktraces im Absturzbericht
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
